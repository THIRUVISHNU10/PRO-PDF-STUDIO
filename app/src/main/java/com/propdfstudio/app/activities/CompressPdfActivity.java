package com.propdfstudio.app.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.propdfstudio.app.R;
import com.propdfstudio.app.models.CompressionLevel;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.propdfstudio.app.workers.PdfProcessingWorker;

import java.io.File;
import java.util.Locale;

public class CompressPdfActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int pageCount = 0;
    private File outputFile;

    private TextView nameTv, origSizeTv, resultTitleTv, resultStatsTv, resultNoteTv;
    private View resultCard;
    private RadioGroup levelGroup;

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    FileUtils.tryPersistReadPermission(this, uri);
                    loadUri(uri);
                }
            });

    private final ActivityResultLauncher<String> saveAsLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && outputFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, outputFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Compressed PDF saved.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_compress_pdf);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        nameTv = findViewById(R.id.tv_comp_name);
        origSizeTv = findViewById(R.id.tv_comp_orig_size);
        resultCard = findViewById(R.id.card_comp_result);
        resultTitleTv = findViewById(R.id.tv_result_title);
        resultStatsTv = findViewById(R.id.tv_result_stats);
        resultNoteTv = findViewById(R.id.tv_result_note);
        levelGroup = findViewById(R.id.rg_compression_level);

        findViewById(R.id.btn_comp_pick).setOnClickListener(v ->
                pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_compress_now).setOnClickListener(v -> runCompression());
        findViewById(R.id.btn_comp_preview).setOnClickListener(v -> {
            if (outputFile == null) return;
            Intent i = new Intent(this, PdfViewerActivity.class);
            i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, outputFile.getAbsolutePath());
            i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, outputFile.getName());
            startActivity(i);
        });
        findViewById(R.id.btn_comp_save_as).setOnClickListener(v -> {
            if (outputFile != null) saveAsLauncher.launch(outputFile.getName());
        });
        findViewById(R.id.btn_comp_share).setOnClickListener(v -> {
            if (outputFile != null) FileUtils.sharePdf(this, outputFile, outputFile.getName());
        });
    }

    private void loadUri(Uri uri) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Loading PDF", "Checking size and structure…", false);
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File temp = FileUtils.copyUriToTempFile(this, uri, "compress_in");
                PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, temp, null);
                progress.dismiss();
                if (!info.valid) {
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                    return;
                }
                sourceFile = temp;
                docName = name;
                pageCount = info.pageCount;
                AppExecutors.main(() -> {
                    nameTv.setText(docName);
                    origSizeTv.setText("Original size: " + FormatUtils.formatFileSize(temp.length())
                            + "  •  " + FormatUtils.formatPageCount(pageCount));
                    resultCard.setVisibility(View.GONE);
                });
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private CompressionLevel selectedLevel() {
        int id = levelGroup.getCheckedRadioButtonId();
        if (id == R.id.rb_low) return CompressionLevel.LOW;
        if (id == R.id.rb_high) return CompressionLevel.HIGH;
        return CompressionLevel.MEDIUM;
    }

    private void runCompression() {
        if (sourceFile == null) {
            Toast.makeText(this, "Select a PDF file first.", Toast.LENGTH_SHORT).show();
            return;
        }
        CompressionLevel level = selectedLevel();
        String desiredName = ThemeManager.getDefaultExportPrefix(this)
                + FormatUtils.stripExtension(docName) + "_compressed_" + level.name().toLowerCase(Locale.US) + ".pdf";
        File out = FileUtils.createExportFile(this, desiredName, "pdf");

        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Compressing PDF", "Starting " + level.title + "…", true);
        Data input = new Data.Builder()
                .putString(PdfProcessingWorker.KEY_OP, PdfProcessingWorker.OP_COMPRESS)
                .putString(PdfProcessingWorker.KEY_INPUT_PATH, sourceFile.getAbsolutePath())
                .putString(PdfProcessingWorker.KEY_OUTPUT_PATH, out.getAbsolutePath())
                .putString(PdfProcessingWorker.KEY_LEVEL, level.name())
                .build();

        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(PdfProcessingWorker.class)
                .setInputData(input)
                .build();
        WorkManager wm = WorkManager.getInstance(this);
        wm.enqueue(req);

        wm.getWorkInfoByIdLiveData(req.getId()).observe(this, info -> {
            if (info == null) return;
            if (progress.isCancelled() && !info.getState().isFinished()) {
                wm.cancelWorkById(req.getId());
                progress.dismiss();
                return;
            }
            if (info.getState() == WorkInfo.State.RUNNING) {
                String msg = info.getProgress().getString(PdfProcessingWorker.KEY_PROGRESS_MSG);
                int pct = info.getProgress().getInt(PdfProcessingWorker.KEY_PROGRESS_PCT, -1);
                if (msg != null) progress.update(msg, pct);
            } else if (info.getState() == WorkInfo.State.SUCCEEDED) {
                progress.dismiss();
                Data d = info.getOutputData();
                long orig = d.getLong(PdfProcessingWorker.KEY_ORIG_SIZE, sourceFile.length());
                long comp = d.getLong(PdfProcessingWorker.KEY_NEW_SIZE, out.length());
                boolean cannot = d.getBoolean(PdfProcessingWorker.KEY_CANNOT_COMPRESS, false);
                String explanation = d.getString(PdfProcessingWorker.KEY_EXPLANATION);

                outputFile = out;
                resultCard.setVisibility(View.VISIBLE);
                long saved = Math.max(0, orig - comp);
                double pct = FormatUtils.calculateReductionPercent(orig, comp);

                if (cannot) {
                    resultTitleTv.setText("Already Well Optimized");
                    resultTitleTv.setTextColor(getColor(R.color.status_warning));
                } else {
                    resultTitleTv.setText("Compression Complete");
                    resultTitleTv.setTextColor(getColor(R.color.status_success));
                }

                String stats = String.format(Locale.US,
                        "Original size: %s\nCompressed size: %s\nSpace saved: %s\nReduction: %.1f%%",
                        FormatUtils.formatFileSize(orig),
                        FormatUtils.formatFileSize(comp),
                        FormatUtils.formatFileSize(saved),
                        pct);
                resultStatsTv.setText(stats);
                resultNoteTv.setText(explanation != null ? explanation : "");

                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        orig, comp, pageCount, "Compressed (" + level.name() + ")",
                        String.format(Locale.US, "%.1f%% reduction", pct));
            } else if (info.getState() == WorkInfo.State.FAILED) {
                progress.dismiss();
                String err = info.getOutputData().getString(PdfProcessingWorker.KEY_ERROR);
                DialogUtils.showError(this, "Compression Failed", err != null ? err : "Could not compress PDF.");
            }
        });
    }
}
