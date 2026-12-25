package com.propdfstudio.app.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.MergeFileAdapter;
import com.propdfstudio.app.models.MergeFileItem;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.propdfstudio.app.workers.PdfProcessingWorker;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MergePdfActivity extends AppCompatActivity {
    private final List<MergeFileItem> items = new ArrayList<>();
    private MergeFileAdapter adapter;
    private ItemTouchHelper touchHelper;
    private TextView summaryView;
    private View emptyView;
    private TextInputEditText filenameInput;
    private File lastMergedFile;

    private final ActivityResultLauncher<String[]> pickPdfsLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris != null && !uris.isEmpty()) addSelectedUris(uris);
            });

    private final ActivityResultLauncher<String> saveCopyLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && lastMergedFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, lastMergedFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved to chosen location.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_merge_pdf);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        summaryView = findViewById(R.id.tv_merge_summary);
        emptyView = findViewById(R.id.empty_merge);
        filenameInput = findViewById(R.id.et_merge_filename);
        filenameInput.setText(ThemeManager.getDefaultExportPrefix(this) + "merged");

        RecyclerView rv = findViewById(R.id.rv_merge_files);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new MergeFileAdapter(items, new MergeFileAdapter.Listener() {
            @Override
            public void onPreview(MergeFileItem item) {
                Intent i = new Intent(MergePdfActivity.this, PdfViewerActivity.class);
                i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, item.localPath);
                i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, item.fileName);
                i.putExtra(PdfViewerActivity.EXTRA_READ_ONLY, true);
                startActivity(i);
            }

            @Override
            public void onRemove(int position) {
                items.remove(position);
                adapter.notifyItemRemoved(position);
                updateSummary();
            }

            @Override
            public void onStartDrag(RecyclerView.ViewHolder holder) {
                touchHelper.startDrag(holder);
            }
        });
        rv.setAdapter(adapter);

        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return false;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                Collections.swap(items, from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}
        });
        touchHelper.attachToRecyclerView(rv);

        findViewById(R.id.btn_add_pdfs).setOnClickListener(v ->
                pickPdfsLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_merge_now).setOnClickListener(v -> startMerge());
        updateSummary();
    }

    private void addSelectedUris(List<Uri> uris) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Adding PDFs", "Validating files…", false);
        AppExecutors.io().execute(() -> {
            int added = 0;
            StringBuilder errors = new StringBuilder();
            for (int idx = 0; idx < uris.size(); idx++) {
                Uri uri = uris.get(idx);
                try {
                    String name = FileUtils.getFileName(this, uri);
                    progress.update("Reading " + name + "…", (int) (((idx + 1) * 100.0) / uris.size()));
                    File temp = FileUtils.copyUriToTempFile(this, uri, "merge_in");
                    PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, temp, null);
                    if (!info.valid) {
                        errors.append("• ").append(name).append(": ").append(info.error).append("\n");
                        continue;
                    }
                    MergeFileItem item = new MergeFileItem(uri, name, temp.getAbsolutePath(), temp.length(), info.pageCount);
                    AppExecutors.main(() -> {
                        items.add(item);
                        adapter.notifyItemInserted(items.size() - 1);
                        updateSummary();
                    });
                    added++;
                } catch (Exception e) {
                    errors.append("• Failed to load file: ").append(e.getMessage()).append("\n");
                }
            }
            progress.dismiss();
            if (errors.length() > 0) {
                DialogUtils.showError(this, "Some Files Skipped", errors.toString().trim());
            } else if (added > 0) {
                AppExecutors.main(() -> Toast.makeText(this, "Added " + uris.size() + " PDF(s).", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void updateSummary() {
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        if (items.isEmpty()) {
            summaryView.setText("Select 2 or more PDF files • Drag ⋮⋮ to reorder");
        } else {
            int totalPages = 0;
            long totalBytes = 0;
            for (MergeFileItem m : items) {
                totalPages += m.pageCount;
                totalBytes += m.fileSizeBytes;
            }
            summaryView.setText(items.size() + " file(s) • " + FormatUtils.formatPageCount(totalPages)
                    + " • " + FormatUtils.formatFileSize(totalBytes));
        }
    }

    private void startMerge() {
        if (items.size() < 2) {
            DialogUtils.showError(this, "Select More PDFs", "Please add at least two PDF documents to merge.");
            return;
        }
        String rawName = filenameInput.getText() == null ? "" : filenameInput.getText().toString().trim();
        if (rawName.isEmpty()) rawName = ThemeManager.getDefaultExportPrefix(this) + "merged";
        String outName = FileUtils.ensurePdfExtension(rawName);
        File outFile = FileUtils.createExportFile(this, outName, "pdf");

        String[] paths = new String[items.size()];
        long totalInputSize = 0;
        int totalPages = 0;
        for (int i = 0; i < items.size(); i++) {
            paths[i] = items.get(i).localPath;
            totalInputSize += items.get(i).fileSizeBytes;
            totalPages += items.get(i).pageCount;
        }
        final long fInputSize = totalInputSize;
        final int fPages = totalPages;

        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Merging PDFs", "Queuing merge task…", true);
        Data data = new Data.Builder()
                .putString(PdfProcessingWorker.KEY_OP, PdfProcessingWorker.OP_MERGE)
                .putStringArray(PdfProcessingWorker.KEY_INPUT_PATHS, paths)
                .putString(PdfProcessingWorker.KEY_OUTPUT_PATH, outFile.getAbsolutePath())
                .build();

        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(PdfProcessingWorker.class)
                .setInputData(data)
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
                lastMergedFile = outFile;
                new DocumentRepository(this).recordDocumentEdited(
                        outFile.getName(), null, outFile.getAbsolutePath(),
                        fInputSize, outFile.length(), fPages,
                        "Merged", "Merged " + items.size() + " PDFs");
                showSuccessDialog(outFile, fPages);
            } else if (info.getState() == WorkInfo.State.FAILED) {
                progress.dismiss();
                String err = info.getOutputData().getString(PdfProcessingWorker.KEY_ERROR);
                DialogUtils.showError(this, "Merge Failed", err != null ? err : "Could not merge selected PDFs.");
            } else if (info.getState() == WorkInfo.State.CANCELLED) {
                progress.dismiss();
                Toast.makeText(this, "Merge cancelled.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showSuccessDialog(File out, int pages) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("PDF Merged Successfully")
                .setMessage(out.getName() + "\n" + FormatUtils.formatPageCount(pages)
                        + "  •  " + FormatUtils.formatFileSize(out.length()))
                .setPositiveButton("Open PDF", (d, w) -> {
                    Intent i = new Intent(this, PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, out.getAbsolutePath());
                    i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, out.getName());
                    startActivity(i);
                })
                .setNeutralButton("Save Copy To…", (d, w) -> saveCopyLauncher.launch(out.getName()))
                .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, out, out.getName()))
                .show();
    }
}
