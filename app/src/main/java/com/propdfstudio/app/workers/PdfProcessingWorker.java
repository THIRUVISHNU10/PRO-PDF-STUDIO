package com.propdfstudio.app.workers;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.propdfstudio.app.compression.PdfCompressionEngine;
import com.propdfstudio.app.models.CompressionLevel;
import com.propdfstudio.app.pdf.PdfEngine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WorkManager worker for executing long-running PDF compression and merging tasks
 * reliably off the UI thread.
 */
public class PdfProcessingWorker extends Worker {
    public static final String KEY_OP = "op";
    public static final String OP_COMPRESS = "compress";
    public static final String OP_MERGE = "merge";

    public static final String KEY_INPUT_PATH = "input_path";
    public static final String KEY_INPUT_PATHS = "input_paths";
    public static final String KEY_OUTPUT_PATH = "output_path";
    public static final String KEY_LEVEL = "level";

    public static final String KEY_PROGRESS_MSG = "progress_msg";
    public static final String KEY_PROGRESS_PCT = "progress_pct";
    public static final String KEY_ERROR = "error";
    public static final String KEY_ORIG_SIZE = "orig_size";
    public static final String KEY_NEW_SIZE = "new_size";
    public static final String KEY_IMAGES_INSPECTED = "images_inspected";
    public static final String KEY_IMAGES_OPTIMIZED = "images_optimized";
    public static final String KEY_CANNOT_COMPRESS = "cannot_compress";
    public static final String KEY_EXPLANATION = "explanation";

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public PdfProcessingWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @Override
    public void onStopped() {
        cancelled.set(true);
        super.onStopped();
    }

    @NonNull
    @Override
    public Result doWork() {
        Data input = getInputData();
        String op = input.getString(KEY_OP);
        String outPath = input.getString(KEY_OUTPUT_PATH);
        if (op == null || outPath == null) {
            return Result.failure(new Data.Builder().putString(KEY_ERROR, "Missing task arguments.").build());
        }
        File outFile = new File(outPath);
        try {
            if (OP_COMPRESS.equals(op)) {
                String inPath = input.getString(KEY_INPUT_PATH);
                String levelName = input.getString(KEY_LEVEL);
                CompressionLevel level = CompressionLevel.MEDIUM;
                if (levelName != null) {
                    try {
                        level = CompressionLevel.valueOf(levelName);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                PdfCompressionEngine engine = new PdfCompressionEngine();
                PdfCompressionEngine.CompressionResult res = engine.compress(
                        getApplicationContext(), new File(inPath), outFile, level, cancelled,
                        (msg, pct) -> setProgressAsync(new Data.Builder()
                                .putString(KEY_PROGRESS_MSG, msg)
                                .putInt(KEY_PROGRESS_PCT, pct)
                                .build()));
                return Result.success(new Data.Builder()
                        .putString(KEY_OUTPUT_PATH, res.outputFile.getAbsolutePath())
                        .putLong(KEY_ORIG_SIZE, res.originalSizeBytes)
                        .putLong(KEY_NEW_SIZE, res.compressedSizeBytes)
                        .putInt(KEY_IMAGES_INSPECTED, res.imagesInspected)
                        .putInt(KEY_IMAGES_OPTIMIZED, res.imagesOptimized)
                        .putBoolean(KEY_CANNOT_COMPRESS, res.couldNotCompressFurther)
                        .putString(KEY_EXPLANATION, res.explanation)
                        .build());
            } else if (OP_MERGE.equals(op)) {
                String[] paths = input.getStringArray(KEY_INPUT_PATHS);
                if (paths == null || paths.length < 2) {
                    return Result.failure(new Data.Builder().putString(KEY_ERROR, "Select at least two PDF files.").build());
                }
                List<File> files = new ArrayList<>();
                for (String p : paths) files.add(new File(p));
                PdfEngine.mergePdfs(getApplicationContext(), files, outFile,
                        (msg, pct) -> setProgressAsync(new Data.Builder()
                                .putString(KEY_PROGRESS_MSG, msg)
                                .putInt(KEY_PROGRESS_PCT, pct)
                                .build()));
                return Result.success(new Data.Builder()
                        .putString(KEY_OUTPUT_PATH, outFile.getAbsolutePath())
                        .build());
            }
            return Result.failure(new Data.Builder().putString(KEY_ERROR, "Unsupported operation.").build());
        } catch (Exception e) {
            return Result.failure(new Data.Builder()
                    .putString(KEY_ERROR, e.getMessage() != null ? e.getMessage() : "PDF task failed.")
                    .build());
        }
    }
}
