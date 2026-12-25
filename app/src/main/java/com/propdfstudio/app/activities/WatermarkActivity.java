package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.propdfstudio.app.R;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;

public class WatermarkActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int pageCount = 0;
    private File watermarkImageFile;
    private File lastOutputFile;

    private TextView docTv, liveOverlay, imgNameTv, sizeLbl, opacityLbl, rotLbl;
    private ImageView pagePreview;
    private TextInputEditText textInput;
    private SeekBar seekSize, seekOpacity, seekRot;
    private Spinner spPosition, spColor, spScope;
    private RadioGroup rgType;
    private View panelText, panelImage;

    private final int[] COLORS = new int[]{
            Color.parseColor("#64748B"), Color.parseColor("#2563EB"),
            Color.parseColor("#DC2626"), Color.parseColor("#16A34A"),
            Color.parseColor("#172033")
    };

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) loadPdf(uri);
            });

    private final ActivityResultLauncher<String[]> pickImgLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            String name = FileUtils.getFileName(this, uri);
                            File tmp = FileUtils.copyUriToTempFile(this, uri, "wm_img");
                            watermarkImageFile = tmp;
                            AppExecutors.main(() -> imgNameTv.setText(name));
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Image Error", e.getMessage());
                        }
                    });
                }
            });

    private final ActivityResultLauncher<String> saveCopyLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && lastOutputFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, lastOutputFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved copy.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_watermark);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_wm_doc);
        liveOverlay = findViewById(R.id.tv_wm_live_overlay);
        pagePreview = findViewById(R.id.iv_wm_page_preview);
        imgNameTv = findViewById(R.id.tv_wm_img_name);
        sizeLbl = findViewById(R.id.tv_wm_size_lbl);
        opacityLbl = findViewById(R.id.tv_wm_opacity_lbl);
        rotLbl = findViewById(R.id.tv_wm_rot_lbl);
        textInput = findViewById(R.id.et_wm_text);
        seekSize = findViewById(R.id.seek_wm_size);
        seekOpacity = findViewById(R.id.seek_wm_opacity);
        seekRot = findViewById(R.id.seek_wm_rotation);
        spPosition = findViewById(R.id.sp_wm_position);
        spColor = findViewById(R.id.sp_wm_color);
        spScope = findViewById(R.id.sp_wm_scope);
        rgType = findViewById(R.id.rg_wm_type);
        panelText = findViewById(R.id.panel_wm_text);
        panelImage = findViewById(R.id.panel_wm_image);

        spPosition.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Center", "Top Left", "Top Center", "Top Right", "Bottom Left", "Bottom Center", "Bottom Right", "Tile / Repeat"}));
        spColor.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Slate Grey", "Primary Blue", "Red", "Green", "Dark Charcoal"}));
        spScope.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"All Pages", "Odd Pages Only", "Even Pages Only"}));

        rgType.setOnCheckedChangeListener((g, id) -> {
            boolean isImg = id == R.id.rb_wm_image;
            panelText.setVisibility(isImg ? View.GONE : View.VISIBLE);
            panelImage.setVisibility(isImg ? View.VISIBLE : View.GONE);
            liveOverlay.setVisibility(isImg ? View.GONE : View.VISIBLE);
        });

        textInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                liveOverlay.setText(s);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        SeekBar.OnSeekBarChangeListener sl = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { updatePreview(); }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        };
        seekSize.setOnSeekBarChangeListener(sl);
        seekOpacity.setOnSeekBarChangeListener(sl);
        seekRot.setOnSeekBarChangeListener(sl);

        findViewById(R.id.btn_wm_pick_pdf).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_wm_pick_img).setOnClickListener(v -> pickImgLauncher.launch(new String[]{"image/*"}));
        findViewById(R.id.btn_wm_apply).setOnClickListener(v -> applyWatermark());

        String passedPath = getIntent().getStringExtra("extra_file_path");
        String passedName = getIntent().getStringExtra("extra_doc_name");
        if (passedPath != null && new File(passedPath).exists()) {
            setSourceFile(new File(passedPath), passedName != null ? passedName : new File(passedPath).getName());
        }
        updatePreview();
    }

    private void updatePreview() {
        int size = Math.max(12, seekSize.getProgress());
        int opacity = Math.max(5, seekOpacity.getProgress());
        int rot = seekRot.getProgress() - 90;
        sizeLbl.setText("Font size: " + size + " pt");
        opacityLbl.setText("Opacity: " + opacity + "%");
        rotLbl.setText("Rotation: " + rot + "°");
        liveOverlay.setAlpha(opacity / 100f);
        liveOverlay.setRotation(rot);
        liveOverlay.setTextSize(Math.max(10f, size * 0.45f));
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "wm_in");
                setSourceFile(tmp, name);
            } catch (Exception e) {
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void setSourceFile(File file, String name) {
        AppExecutors.io().execute(() -> {
            PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, file, null);
            if (!info.valid) {
                DialogUtils.showError(this, "Invalid PDF", info.error);
                return;
            }
            sourceFile = file;
            docName = name;
            pageCount = info.pageCount;
            Bitmap thumb = PdfThumbnailLoader.getInstance().renderPage(file.getAbsolutePath(), 0, 640, 0);
            AppExecutors.main(() -> {
                docTv.setText(docName + " (" + FormatUtils.formatPageCount(pageCount) + ")");
                if (thumb != null) pagePreview.setImageBitmap(thumb);
            });
        });
    }

    private void applyWatermark() {
        if (sourceFile == null) {
            Toast.makeText(this, "Choose a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        PdfEngine.WatermarkOptions opts = new PdfEngine.WatermarkOptions();
        opts.isImage = rgType.getCheckedRadioButtonId() == R.id.rb_wm_image;
        if (opts.isImage) {
            if (watermarkImageFile == null || !watermarkImageFile.exists()) {
                Toast.makeText(this, "Choose a watermark image first.", Toast.LENGTH_SHORT).show();
                return;
            }
            opts.imageFile = watermarkImageFile;
        } else {
            opts.text = textInput.getText() == null ? "" : textInput.getText().toString().trim();
            if (opts.text.isEmpty()) {
                Toast.makeText(this, "Enter watermark text.", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        opts.fontSize = Math.max(12, seekSize.getProgress());
        opts.opacity = Math.max(0.05f, seekOpacity.getProgress() / 100f);
        opts.rotationDeg = seekRot.getProgress() - 90;
        opts.color = COLORS[Math.max(0, Math.min(COLORS.length - 1, spColor.getSelectedItemPosition()))];

        int[] posMap = new int[]{4, 0, 1, 2, 6, 7, 8, 9};
        opts.position = posMap[Math.max(0, Math.min(posMap.length - 1, spPosition.getSelectedItemPosition()))];

        String scopeMode = spScope.getSelectedItemPosition() == 1 ? "ODD"
                : (spScope.getSelectedItemPosition() == 2 ? "EVEN" : "ALL");
        opts.targetPages = PdfEngine.buildPageSet(pageCount, scopeMode, null);

        File out = FileUtils.createExportFile(this,
                ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_watermarked.pdf", "pdf");
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Applying Watermark", "Processing pages…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                PdfEngine.applyWatermark(this, sourceFile, out, opts, progress::update);
                progress.dismiss();
                lastOutputFile = out;
                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        sourceFile.length(), out.length(), pageCount, "Watermarked",
                        opts.isImage ? "Image watermark applied" : "Text watermark: " + opts.text);
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Watermark Saved")
                        .setMessage(out.getName() + "\n" + FormatUtils.formatFileSize(out.length()))
                        .setPositiveButton("Open PDF", (d, w) -> {
                            Intent i = new Intent(this, PdfViewerActivity.class);
                            i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, out.getAbsolutePath());
                            i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, out.getName());
                            startActivity(i);
                        })
                        .setNeutralButton("Save Copy To…", (d, w) -> saveCopyLauncher.launch(out.getName()))
                        .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, out, out.getName()))
                        .show());
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Watermark Failed", e.getMessage());
            }
        });
    }
}
