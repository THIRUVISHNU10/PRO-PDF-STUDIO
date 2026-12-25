package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import com.propdfstudio.app.views.OverlayPlacementView;
import com.propdfstudio.app.views.SignaturePadView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class SignatureActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int totalPages = 0;
    private int currentPage = 0;
    private File lastOutputFile;

    private TextView docTv, pageTv;
    private SignaturePadView pad;
    private OverlayPlacementView placementView;
    private CheckBox cbAllPages;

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
        setContentView(R.layout.activity_signature);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_sig_doc);
        pageTv = findViewById(R.id.tv_sig_page);
        pad = findViewById(R.id.signature_pad);
        placementView = findViewById(R.id.sig_placement_view);
        cbAllPages = findViewById(R.id.cb_sig_all_pages);

        pad.setOnChangeListener(() -> {
            Bitmap sig = pad.exportTrimmedTransparentBitmap();
            placementView.setOverlayBitmap(sig);
        });

        findViewById(R.id.btn_sig_color_black).setOnClickListener(v -> pad.setInkColor(Color.parseColor("#172033")));
        findViewById(R.id.btn_sig_color_blue).setOnClickListener(v -> pad.setInkColor(Color.parseColor("#2563EB")));
        findViewById(R.id.btn_sig_undo).setOnClickListener(v -> pad.undoStroke());
        findViewById(R.id.btn_sig_clear).setOnClickListener(v -> pad.clear());

        findViewById(R.id.btn_sig_prev).setOnClickListener(v -> loadPage(currentPage - 1));
        findViewById(R.id.btn_sig_next).setOnClickListener(v -> loadPage(currentPage + 1));
        findViewById(R.id.btn_sig_pick).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_sig_save).setOnClickListener(v -> saveSignedPdf());
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "sig_in");
                PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, tmp, null);
                if (!info.valid) {
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                    return;
                }
                sourceFile = tmp;
                docName = name;
                totalPages = info.pageCount;
                AppExecutors.main(() -> {
                    docTv.setText(docName + " (" + FormatUtils.formatPageCount(totalPages) + ")");
                    loadPage(0);
                });
            } catch (Exception e) {
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void loadPage(int index) {
        if (sourceFile == null || totalPages == 0) return;
        currentPage = Math.max(0, Math.min(totalPages - 1, index));
        pageTv.setText((currentPage + 1) + " / " + totalPages);
        AppExecutors.thumbnails().execute(() -> {
            Bitmap b = PdfThumbnailLoader.getInstance().renderPage(sourceFile.getAbsolutePath(), currentPage, 900, 0);
            if (b != null) AppExecutors.main(() -> placementView.setPageBitmap(b));
        });
    }

    private void saveSignedPdf() {
        if (sourceFile == null) {
            Toast.makeText(this, "Select a PDF file first.", Toast.LENGTH_SHORT).show();
            return;
        }
        Bitmap sigBmp = pad.exportTrimmedTransparentBitmap();
        if (sigBmp == null) {
            Toast.makeText(this, "Draw your signature first.", Toast.LENGTH_SHORT).show();
            return;
        }
        float[] norm = placementView.getNormalizedRect();
        Set<Integer> targetPages = new HashSet<>();
        if (cbAllPages.isChecked()) {
            for (int i = 0; i < totalPages; i++) targetPages.add(i);
        } else {
            targetPages.addAll(Collections.singletonList(currentPage));
        }

        File out = FileUtils.createExportFile(this,
                ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_signed.pdf", "pdf");
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Saving Signed PDF", "Embedding visual signature…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                File sigPng = FileUtils.createTempFile(this, "signature", "png");
                try (FileOutputStream fos = new FileOutputStream(sigPng)) {
                    sigBmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                } finally {
                    sigBmp.recycle();
                }

                PdfEngine.SignaturePlacement p = new PdfEngine.SignaturePlacement();
                p.signaturePng = sigPng;
                p.targetPages = targetPages;
                p.normLeft = norm[0];
                p.normTop = norm[1];
                p.normWidth = norm[2];
                p.normHeight = norm[3];

                PdfEngine.applySignature(this, sourceFile, out, p, progress::update);
                progress.dismiss();
                lastOutputFile = out;
                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        sourceFile.length(), out.length(), totalPages,
                        "Signed (Visual)", "Placed visual signature on " + targetPages.size() + " page(s)");

                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Signed PDF Saved")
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
                DialogUtils.showError(this, "Signing Failed", e.getMessage());
            }
        });
    }
}
