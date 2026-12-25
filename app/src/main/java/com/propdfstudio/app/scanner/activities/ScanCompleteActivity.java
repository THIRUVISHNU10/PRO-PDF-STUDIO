package com.propdfstudio.app.scanner.activities;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.propdfstudio.app.R;
import com.propdfstudio.app.activities.PdfViewerActivity;
import com.propdfstudio.app.scanner.ocr.OcrEngine;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;

import java.io.File;

public class ScanCompleteActivity extends AppCompatActivity {
    public static final String EXTRA_PDF_PATH = "extra_pdf_path";
    public static final String EXTRA_DOC_NAME = "extra_doc_name";
    public static final String EXTRA_PAGE_COUNT = "extra_page_count";
    public static final String EXTRA_DIMENSIONS = "extra_dimensions";
    public static final String EXTRA_OCR_APPLIED = "extra_ocr_applied";
    public static final String EXTRA_OCR_TEXT = "extra_ocr_text";

    private File pdfFile;
    private String ocrText;

    private final ActivityResultLauncher<String> saveSafLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && pdfFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, pdfFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "PDF saved to selected folder.", Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan_complete);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        String path = getIntent().getStringExtra(EXTRA_PDF_PATH);
        String name = getIntent().getStringExtra(EXTRA_DOC_NAME);
        int pages = getIntent().getIntExtra(EXTRA_PAGE_COUNT, 0);
        String dims = getIntent().getStringExtra(EXTRA_DIMENSIONS);
        boolean ocr = getIntent().getBooleanExtra(EXTRA_OCR_APPLIED, false);
        ocrText = getIntent().getStringExtra(EXTRA_OCR_TEXT);

        if (path == null || !new File(path).exists()) {
            finish();
            return;
        }
        pdfFile = new File(path);

        ImageView preview = findViewById(R.id.iv_complete_preview);
        TextView nameTv = findViewById(R.id.tv_complete_name);
        TextView metaTv = findViewById(R.id.tv_complete_meta);
        MaterialButton ocrBtn = findViewById(R.id.btn_complete_ocr_txt);

        nameTv.setText(name != null ? name : pdfFile.getName());
        metaTv.setText(FormatUtils.formatPageCount(pages) + "  •  "
                + FormatUtils.formatFileSize(pdfFile.length()) + "\n"
                + "Page Size: " + (dims != null ? dims : "A4") + "\n"
                + "OCR: " + (ocr ? "Searchable English/Latin text layer embedded" : "Disabled (image PDF)"));

        AppExecutors.thumbnails().execute(() -> {
            Bitmap b = PdfThumbnailLoader.getInstance().renderPage(pdfFile.getAbsolutePath(), 0, 560, 0);
            if (b != null) AppExecutors.main(() -> preview.setImageBitmap(b));
        });

        if (ocr && ocrText != null && !ocrText.trim().isEmpty()) {
            ocrBtn.setVisibility(View.VISIBLE);
            ocrBtn.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("OCR Text", ocrText));
                }
                try {
                    File txt = FileUtils.createExportFile(this, FormatUtils.stripExtension(pdfFile.getName()) + "_ocr", "txt");
                    OcrEngine.exportTextFile(ocrText, txt);
                    Toast.makeText(this, "Copied text & saved " + txt.getName(), Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Copied OCR text to clipboard.", Toast.LENGTH_SHORT).show();
                }
            });
        }

        findViewById(R.id.btn_complete_open).setOnClickListener(v -> {
            Intent i = new Intent(this, PdfViewerActivity.class);
            i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, pdfFile.getAbsolutePath());
            i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, pdfFile.getName());
            startActivity(i);
        });
        findViewById(R.id.btn_complete_save).setOnClickListener(v -> saveSafLauncher.launch(pdfFile.getName()));
        findViewById(R.id.btn_complete_share).setOnClickListener(v -> FileUtils.sharePdf(this, pdfFile, pdfFile.getName()));
        findViewById(R.id.btn_complete_scan_another).setOnClickListener(v -> {
            Intent cam = new Intent(this, DocumentScanCameraActivity.class);
            cam.putExtra(DocumentScanCameraActivity.EXTRA_SESSION_ID, ScannerStorage.newSessionId());
            startActivity(cam);
            finish();
        });
    }
}
