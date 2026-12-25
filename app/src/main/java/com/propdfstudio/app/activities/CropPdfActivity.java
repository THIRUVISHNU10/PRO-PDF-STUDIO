package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.propdfstudio.app.views.CropOverlayView;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class CropPdfActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int totalPages = 0;
    private int currentPage = 0;
    private File lastOutputFile;

    private TextView docTv, marginsTv, pageTv;
    private CropOverlayView cropOverlay;
    private CheckBox cbAll;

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
        setContentView(R.layout.activity_crop_pdf);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_crop_doc);
        marginsTv = findViewById(R.id.tv_crop_margins);
        pageTv = findViewById(R.id.tv_crop_page);
        cropOverlay = findViewById(R.id.crop_overlay);
        cbAll = findViewById(R.id.cb_crop_all);

        cropOverlay.setListener((l, t, r, b) -> marginsTv.setText(String.format(Locale.US,
                "Margins: L %d%% • T %d%% • R %d%% • B %d%%",
                Math.round(l * 100), Math.round(t * 100), Math.round(r * 100), Math.round(b * 100))));

        findViewById(R.id.btn_crop_pick).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_crop_prev).setOnClickListener(v -> loadPage(currentPage - 1));
        findViewById(R.id.btn_crop_next).setOnClickListener(v -> loadPage(currentPage + 1));
        findViewById(R.id.btn_crop_save).setOnClickListener(v -> applyCrop());

        String fp = getIntent().getStringExtra("extra_file_path");
        String dn = getIntent().getStringExtra("extra_doc_name");
        if (fp != null && new File(fp).exists()) setSource(new File(fp), dn != null ? dn : new File(fp).getName());
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "crop_in");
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
            totalPages = info.pageCount;
            AppExecutors.main(() -> {
                docTv.setText(docName + " (" + FormatUtils.formatPageCount(totalPages) + ")");
                loadPage(0);
            });
        });
    }

    private void loadPage(int index) {
        if (sourceFile == null || totalPages == 0) return;
        currentPage = Math.max(0, Math.min(totalPages - 1, index));
        pageTv.setText((currentPage + 1) + " / " + totalPages);
        AppExecutors.thumbnails().execute(() -> {
            Bitmap b = PdfThumbnailLoader.getInstance().renderPage(sourceFile.getAbsolutePath(), currentPage, 900, 0);
            if (b != null) AppExecutors.main(() -> cropOverlay.setPageBitmap(b));
        });
    }

    private void applyCrop() {
        if (sourceFile == null) {
            Toast.makeText(this, "Choose a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        float[] c = cropOverlay.getCropInsets();
        Set<Integer> pages = cbAll.isChecked() ? null : new HashSet<>(Collections.singletonList(currentPage));
        File out = FileUtils.createExportFile(this,
                ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_cropped.pdf", "pdf");
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Cropping PDF", "Adjusting page boundaries…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                PdfEngine.applyCrop(this, sourceFile, out, pages, c[0], c[1], c[2], c[3]);
                progress.dismiss();
                lastOutputFile = out;
                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        sourceFile.length(), out.length(), totalPages, "Cropped",
                        cbAll.isChecked() ? "Cropped all pages" : "Cropped page " + (currentPage + 1));
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Cropped PDF Saved")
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
                DialogUtils.showError(this, "Crop Failed", e.getMessage());
            }
        });
    }
}
