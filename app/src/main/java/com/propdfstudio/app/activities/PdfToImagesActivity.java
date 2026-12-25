package com.propdfstudio.app.activities;

import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.PageThumbnailAdapter;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class PdfToImagesActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private final List<PageModel> pages = new ArrayList<>();
    private final Set<String> selectedIds = new LinkedHashSet<>();
    private PageThumbnailAdapter adapter;
    private TextView docTv, allBtn;
    private Spinner spFormat, spDpi;

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    FileUtils.tryPersistReadPermission(this, uri);
                    loadUri(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf_to_images);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_p2i_doc);
        allBtn = findViewById(R.id.btn_p2i_all);
        spFormat = findViewById(R.id.sp_p2i_format);
        spDpi = findViewById(R.id.sp_p2i_dpi);

        spFormat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"JPG", "PNG"}));
        spDpi.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Standard (150 DPI)", "High (220 DPI)", "Print (300 DPI)"}));

        RecyclerView rv = findViewById(R.id.rv_p2i_pages);
        rv.setLayoutManager(new GridLayoutManager(this, 3));
        adapter = new PageThumbnailAdapter(pages, selectedIds, new PageThumbnailAdapter.Listener() {
            @Override
            public void onPageClick(int position, PageModel page) {
                if (selectedIds.contains(page.uniqueId)) selectedIds.remove(page.uniqueId);
                else selectedIds.add(page.uniqueId);
                adapter.notifyItemChanged(position);
                updateAllToggle();
            }

            @Override
            public void onPageLongClick(int position, PageModel page) {}

            @Override
            public void onStartDrag(RecyclerView.ViewHolder holder) {}
        });
        adapter.setShowDragHandle(false);
        rv.setAdapter(adapter);

        allBtn.setOnClickListener(v -> {
            if (selectedIds.size() == pages.size()) {
                selectedIds.clear();
            } else {
                selectedIds.clear();
                for (PageModel p : pages) selectedIds.add(p.uniqueId);
            }
            adapter.notifyDataSetChanged();
            updateAllToggle();
        });

        findViewById(R.id.btn_p2i_pick).setOnClickListener(v ->
                pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_p2i_export).setOnClickListener(v -> exportImages());
    }

    private void updateAllToggle() {
        allBtn.setText(selectedIds.size() == pages.size() && !pages.isEmpty() ? "Clear" : "All");
    }

    private void loadUri(Uri uri) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Loading PDF", "Reading pages…", false);
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File temp = FileUtils.copyUriToTempFile(this, uri, "p2i");
                PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, temp, null);
                progress.dismiss();
                if (!info.valid) {
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                    return;
                }
                sourceFile = temp;
                docName = name;
                AppExecutors.main(() -> {
                    docTv.setText(docName + " (" + FormatUtils.formatPageCount(info.pageCount) + ")");
                    pages.clear();
                    selectedIds.clear();
                    for (int i = 0; i < info.pageCount; i++) {
                        PageModel pm = new PageModel(sourceFile.getAbsolutePath(), i, 0, "Page " + (i + 1), false);
                        pages.add(pm);
                        selectedIds.add(pm.uniqueId);
                    }
                    adapter.notifyDataSetChanged();
                    updateAllToggle();
                });
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void exportImages() {
        if (sourceFile == null || selectedIds.isEmpty()) {
            Toast.makeText(this, "Select a PDF and at least one page.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            if (selectedIds.contains(pages.get(i).uniqueId)) indices.add(i);
        }
        String format = spFormat.getSelectedItemPosition() == 1 ? "PNG" : "JPG";
        String mime = "PNG".equals(format) ? "image/png" : "image/jpeg";
        int dpi = spDpi.getSelectedItemPosition() == 2 ? 300 : (spDpi.getSelectedItemPosition() == 1 ? 220 : 150);

        File outDir = new File(FileUtils.getExportsDir(this), "images_" + System.currentTimeMillis());
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Exporting Images", "Rendering pages…", true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AppExecutors.pdf().execute(() -> {
            try {
                List<File> exported = PdfEngine.exportPagesToImages(this, sourceFile, indices, format, dpi,
                        outDir, docName, cancelled, progress::update);
                int savedToGallery = 0;
                for (File img : exported) {
                    try {
                        FileUtils.saveImageToGallery(this, img, img.getName(), mime);
                        savedToGallery++;
                    } catch (Exception ignored) {
                    }
                }
                progress.dismiss();
                final int galleryCount = savedToGallery;
                new DocumentRepository(this).recordDocumentEdited(
                        docName, null, sourceFile.getAbsolutePath(),
                        sourceFile.length(), 0, exported.size(),
                        "PDF to " + format, "Exported " + exported.size() + " image(s)");
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Exported " + exported.size() + " Image(s)")
                        .setMessage("Saved " + galleryCount + " " + format + " image(s) to Pictures/ProPdfStudio.")
                        .setPositiveButton("Done", null)
                        .setNeutralButton("Share First Image", (d, w) -> {
                            if (!exported.isEmpty()) FileUtils.shareImage(this, exported.get(0), mime);
                        })
                        .show());
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Export Failed", e.getMessage());
            }
        });
    }
}
