package com.propdfstudio.app.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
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
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;

public class PageNumbersActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int pageCount = 10;
    private File lastOutputFile;

    private TextView docTv, sizeLbl, previewTv;
    private TextInputEditText startInput;
    private Spinner spPosition, spFormat;
    private SeekBar seekSize;
    private CheckBox cbSkipFirst;

    private final String[] FORMATS = new String[]{"{n}", "Page {n}", "{n} / {t}", "Page {n} of {t}", "- {n} -"};
    private final int[] POS_MAP = new int[]{7, 6, 8, 1, 0, 2}; // BC, BL, BR, TC, TL, TR

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) loadPdf(uri);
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
        setContentView(R.layout.activity_page_numbers);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_pn_doc);
        sizeLbl = findViewById(R.id.tv_pn_size_lbl);
        previewTv = findViewById(R.id.tv_pn_preview);
        startInput = findViewById(R.id.et_pn_start);
        spPosition = findViewById(R.id.sp_pn_position);
        spFormat = findViewById(R.id.sp_pn_format);
        seekSize = findViewById(R.id.seek_pn_size);
        cbSkipFirst = findViewById(R.id.cb_pn_skip_first);

        spPosition.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Bottom Center", "Bottom Left", "Bottom Right", "Top Center", "Top Left", "Top Right"}));
        spFormat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"1, 2, 3…", "Page 1, Page 2…", "1 / 10", "Page 1 of 10", "- 1 -"}));
        spFormat.setSelection(3);

        startInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updatePreview(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        spFormat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) { updatePreview(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        seekSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                sizeLbl.setText("Font size: " + Math.max(7, p) + " pt");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        findViewById(R.id.btn_pn_pick).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_pn_apply).setOnClickListener(v -> applyNumbers());

        String fp = getIntent().getStringExtra("extra_file_path");
        String dn = getIntent().getStringExtra("extra_doc_name");
        if (fp != null && new File(fp).exists()) setSource(new File(fp), dn != null ? dn : new File(fp).getName());
        updatePreview();
    }

    private void updatePreview() {
        int start = 1;
        try {
            start = Math.max(1, Integer.parseInt(startInput.getText().toString().trim()));
        } catch (Exception ignored) {
        }
        String fmt = FORMATS[Math.max(0, Math.min(FORMATS.length - 1, spFormat.getSelectedItemPosition()))];
        String label = fmt.replace("{n}", String.valueOf(start)).replace("{t}", String.valueOf(start + Math.max(1, pageCount) - 1));
        previewTv.setText("Preview: " + label);
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "pn_in");
                setSource(tmp, name);
            } catch (Exception e) {
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void setSource(File file, String name) {
        AppExecutors.io().execute(() -> {
            PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, file, null);
            if (!info.valid) {
                DialogUtils.showError(this, "Invalid PDF", info.error);
                return;
            }
            sourceFile = file;
            docName = name;
            pageCount = info.pageCount;
            AppExecutors.main(() -> {
                docTv.setText(docName + " (" + FormatUtils.formatPageCount(pageCount) + ")");
                updatePreview();
            });
        });
    }

    private void applyNumbers() {
        if (sourceFile == null) {
            Toast.makeText(this, "Choose a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        PdfEngine.PageNumberOptions opts = new PdfEngine.PageNumberOptions();
        try {
            opts.startNumber = Math.max(1, Integer.parseInt(startInput.getText().toString().trim()));
        } catch (Exception ignored) {
        }
        opts.position = POS_MAP[Math.max(0, Math.min(POS_MAP.length - 1, spPosition.getSelectedItemPosition()))];
        opts.format = FORMATS[Math.max(0, Math.min(FORMATS.length - 1, spFormat.getSelectedItemPosition()))];
        opts.fontSize = Math.max(7, seekSize.getProgress());
        opts.skipFirstPage = cbSkipFirst.isChecked();

        File out = FileUtils.createExportFile(this,
                ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_numbered.pdf", "pdf");
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Adding Page Numbers", "Updating pages…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                PdfEngine.applyPageNumbers(this, sourceFile, out, opts, progress::update);
                progress.dismiss();
                lastOutputFile = out;
                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        sourceFile.length(), out.length(), pageCount,
                        "Page Numbers", "Added numbering starting at " + opts.startNumber);
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Page Numbers Added")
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
                DialogUtils.showError(this, "Failed", e.getMessage());
            }
        });
    }
}
