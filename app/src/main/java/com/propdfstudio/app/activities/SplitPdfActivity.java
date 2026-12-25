package com.propdfstudio.app.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.PageThumbnailAdapter;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.models.PageRange;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.PageRangeParser;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class SplitPdfActivity extends AppCompatActivity {
    public static final String EXTRA_MODE = "extra_mode";
    public static final int MODE_RANGES = 0;
    public static final int MODE_INDIVIDUAL = 1;
    public static final int MODE_EXTRACT = 2;

    private int mode = MODE_RANGES;
    private File sourceFile;
    private String docName = "document.pdf";
    private int totalPages = 0;

    private final List<PageModel> pages = new ArrayList<>();
    private final Set<String> selectedIds = new LinkedHashSet<>();
    private PageThumbnailAdapter adapter;

    private TextView docLabel, rangePreview;
    private View panelRanges;
    private TextInputEditText rangesInput, filenameInput;
    private MaterialButton executeBtn;

    private List<File> lastSplitFiles = new ArrayList<>();
    private File lastExtractFile;

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    FileUtils.tryPersistReadPermission(this, uri);
                    loadUri(uri);
                }
            });

    private final ActivityResultLauncher<Uri> pickOutputTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), treeUri -> {
                if (treeUri != null && !lastSplitFiles.isEmpty()) {
                    DialogUtils.ProgressHandle p = DialogUtils.showProgress(this, "Saving Split Files", "Copying to folder…", false);
                    AppExecutors.io().execute(() -> {
                        try {
                            int saved = 0;
                            for (File f : lastSplitFiles) {
                                FileUtils.saveFileToTreeUri(this, treeUri, f, f.getName(), "application/pdf");
                                saved++;
                                p.update("Saved " + saved + " of " + lastSplitFiles.size(), (int) ((saved * 100.0) / lastSplitFiles.size()));
                            }
                            p.dismiss();
                            AppExecutors.main(() -> Toast.makeText(this, "Saved " + lastSplitFiles.size() + " PDF(s) to selected folder.", Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            p.dismiss();
                            DialogUtils.showError(this, "Folder Save Failed", e.getMessage());
                        }
                    });
                }
            });

    private final ActivityResultLauncher<String> saveSingleLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && lastExtractFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, lastExtractFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved successfully.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_split_pdf);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docLabel = findViewById(R.id.tv_split_doc);
        rangePreview = findViewById(R.id.tv_range_preview);
        panelRanges = findViewById(R.id.panel_ranges);
        rangesInput = findViewById(R.id.et_split_ranges);
        filenameInput = findViewById(R.id.et_split_filename);
        executeBtn = findViewById(R.id.btn_split_execute);

        RecyclerView rv = findViewById(R.id.rv_split_pages);
        rv.setLayoutManager(new GridLayoutManager(this, 3));
        adapter = new PageThumbnailAdapter(pages, selectedIds, new PageThumbnailAdapter.Listener() {
            @Override
            public void onPageClick(int position, PageModel page) {
                if (mode != MODE_EXTRACT) return;
                if (selectedIds.contains(page.uniqueId)) selectedIds.remove(page.uniqueId);
                else selectedIds.add(page.uniqueId);
                adapter.notifyItemChanged(position);
                updateExecuteLabel();
            }

            @Override
            public void onPageLongClick(int position, PageModel page) {}

            @Override
            public void onStartDrag(RecyclerView.ViewHolder holder) {}
        });
        adapter.setShowDragHandle(false);
        rv.setAdapter(adapter);

        ChipGroup group = findViewById(R.id.chip_split_mode);
        group.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.contains(R.id.chip_mode_individual)) mode = MODE_INDIVIDUAL;
            else if (ids.contains(R.id.chip_mode_extract)) mode = MODE_EXTRACT;
            else mode = MODE_RANGES;
            applyModeUi();
        });

        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_RANGES);
        if (mode == MODE_EXTRACT) {
            toolbar.setTitle(R.string.tool_extract);
            group.check(R.id.chip_mode_extract);
        } else if (mode == MODE_INDIVIDUAL) {
            group.check(R.id.chip_mode_individual);
        } else {
            group.check(R.id.chip_mode_ranges);
        }

        rangesInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                previewRanges();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        findViewById(R.id.btn_split_pick).setOnClickListener(v ->
                pickPdfLauncher.launch(new String[]{"application/pdf"}));
        executeBtn.setOnClickListener(v -> executeSplit());

        applyModeUi();
    }

    private void applyModeUi() {
        panelRanges.setVisibility(mode == MODE_RANGES ? View.VISIBLE : View.GONE);
        updateExecuteLabel();
    }

    private void updateExecuteLabel() {
        if (mode == MODE_INDIVIDUAL) {
            executeBtn.setText(totalPages > 0 ? "Split into " + totalPages + " PDFs" : "Split Individual Pages");
        } else if (mode == MODE_EXTRACT) {
            executeBtn.setText(selectedIds.isEmpty() ? "Select Pages to Extract" : "Extract " + selectedIds.size() + " Page(s)");
        } else {
            executeBtn.setText("Split by Ranges");
        }
    }

    private void previewRanges() {
        if (totalPages <= 0) {
            rangePreview.setText("Select a PDF first.");
            return;
        }
        String raw = rangesInput.getText() == null ? "" : rangesInput.getText().toString();
        PageRangeParser.ParseResult pr = PageRangeParser.parseRanges(raw, totalPages);
        if (!pr.isValid()) {
            rangePreview.setText(pr.errorMessage);
            rangePreview.setTextColor(getColor(R.color.status_error));
        } else {
            StringBuilder sb = new StringBuilder("Will create ").append(pr.ranges.size()).append(" PDF(s): ");
            for (int i = 0; i < pr.ranges.size(); i++) {
                if (i > 0) sb.append(" • ");
                sb.append("PDF ").append(i + 1).append(" (p.").append(pr.ranges.get(i)).append(")");
            }
            rangePreview.setText(sb.toString());
            rangePreview.setTextColor(getColor(R.color.accent_primary));
        }
    }

    private void loadUri(Uri uri) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Loading PDF", "Inspecting pages…", false);
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File temp = FileUtils.copyUriToTempFile(this, uri, "split");
                PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, temp, null);
                progress.dismiss();
                if (!info.valid) {
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                    return;
                }
                sourceFile = temp;
                docName = name;
                totalPages = info.pageCount;
                AppExecutors.main(() -> {
                    docLabel.setText(docName + " (" + FormatUtils.formatPageCount(totalPages) + ")");
                    filenameInput.setText(ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_split");
                    pages.clear();
                    selectedIds.clear();
                    for (int i = 0; i < totalPages; i++) {
                        pages.add(new PageModel(sourceFile.getAbsolutePath(), i, 0, "Page " + (i + 1), false));
                    }
                    adapter.notifyDataSetChanged();
                    if (totalPages >= 4 && (rangesInput.getText() == null || rangesInput.getText().toString().isEmpty())) {
                        int mid = totalPages / 2;
                        rangesInput.setText("1-" + mid + ", " + (mid + 1) + "-" + totalPages);
                    }
                    previewRanges();
                    updateExecuteLabel();
                });
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void executeSplit() {
        if (sourceFile == null) {
            Toast.makeText(this, "Choose a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String baseName = filenameInput.getText() == null ? "" : filenameInput.getText().toString().trim();
        if (baseName.isEmpty()) baseName = FormatUtils.stripExtension(docName) + "_split";
        final String fBase = baseName;

        if (mode == MODE_EXTRACT) {
            List<Integer> indices = new ArrayList<>();
            for (int i = 0; i < pages.size(); i++) {
                if (selectedIds.contains(pages.get(i).uniqueId)) indices.add(i);
            }
            if (indices.isEmpty()) {
                Toast.makeText(this, "Tap one or more page thumbnails to extract.", Toast.LENGTH_SHORT).show();
                return;
            }
            File outFile = FileUtils.createExportFile(this, FileUtils.ensurePdfExtension(fBase + "_extracted"), "pdf");
            DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Extracting Pages", "Creating PDF…", false);
            AppExecutors.pdf().execute(() -> {
                try {
                    PdfEngine.extractPages(this, sourceFile, indices, outFile, progress::update);
                    progress.dismiss();
                    lastExtractFile = outFile;
                    new DocumentRepository(this).recordDocumentEdited(
                            outFile.getName(), null, outFile.getAbsolutePath(),
                            sourceFile.length(), outFile.length(), indices.size(),
                            "Extracted", "Extracted " + indices.size() + " page(s)");
                    AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                            .setTitle("Pages Extracted")
                            .setMessage(outFile.getName() + "\n" + FormatUtils.formatPageCount(indices.size())
                                    + "  •  " + FormatUtils.formatFileSize(outFile.length()))
                            .setPositiveButton("Open PDF", (d, w) -> {
                                Intent i = new Intent(this, PdfViewerActivity.class);
                                i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, outFile.getAbsolutePath());
                                i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, outFile.getName());
                                startActivity(i);
                            })
                            .setNeutralButton("Save Copy To…", (d, w) -> saveSingleLauncher.launch(outFile.getName()))
                            .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, outFile, outFile.getName()))
                            .show());
                } catch (Exception e) {
                    progress.dismiss();
                    DialogUtils.showError(this, "Extract Failed", e.getMessage());
                }
            });
            return;
        }

        List<PageRange> ranges = null;
        if (mode == MODE_RANGES) {
            PageRangeParser.ParseResult pr = PageRangeParser.parseRanges(
                    rangesInput.getText() == null ? "" : rangesInput.getText().toString(), totalPages);
            if (!pr.isValid()) {
                DialogUtils.showError(this, "Invalid Ranges", pr.errorMessage);
                return;
            }
            ranges = pr.ranges;
        }
        final List<PageRange> fRanges = ranges;
        File outDir = new File(FileUtils.getExportsDir(this), "split_" + System.currentTimeMillis());
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Splitting PDF", "Starting…", true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AppExecutors.pdf().execute(() -> {
            try {
                List<File> outputs = (mode == MODE_INDIVIDUAL)
                        ? PdfEngine.splitIndividualPages(this, sourceFile, outDir, fBase, cancelled, progress::update)
                        : PdfEngine.splitByRanges(this, sourceFile, fRanges, outDir, fBase, cancelled, progress::update);
                progress.dismiss();
                lastSplitFiles = outputs;
                if (!outputs.isEmpty()) {
                    new DocumentRepository(this).recordDocumentEdited(
                            outputs.get(0).getName(), null, outputs.get(0).getAbsolutePath(),
                            sourceFile.length(), outputs.get(0).length(), 0,
                            "Split PDF", "Created " + outputs.size() + " PDF file(s)");
                }
                StringBuilder summary = new StringBuilder("Created " + outputs.size() + " PDF file(s):\n\n");
                for (int i = 0; i < Math.min(8, outputs.size()); i++) {
                    summary.append("• ").append(outputs.get(i).getName())
                            .append(" (").append(FormatUtils.formatFileSize(outputs.get(i).length())).append(")\n");
                }
                if (outputs.size() > 8) summary.append("…and ").append(outputs.size() - 8).append(" more.");
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Split Complete")
                        .setMessage(summary.toString().trim())
                        .setPositiveButton("Save All to Folder…", (d, w) -> pickOutputTreeLauncher.launch(null))
                        .setNeutralButton("Open First PDF", (d, w) -> {
                            if (!outputs.isEmpty()) {
                                Intent i = new Intent(this, PdfViewerActivity.class);
                                i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, outputs.get(0).getAbsolutePath());
                                i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, outputs.get(0).getName());
                                startActivity(i);
                            }
                        })
                        .setNegativeButton("Done", null)
                        .show());
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Split Failed", e.getMessage());
            }
        });
    }
}
