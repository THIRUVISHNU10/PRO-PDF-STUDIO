package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.models.AnnotationItem;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.propdfstudio.app.views.AnnotationCanvasView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AnnotateActivity extends AppCompatActivity {
    private File sourceFile;
    private String docName = "document.pdf";
    private int totalPages = 0;
    private int currentPage = 0;
    private File lastOutputFile;

    private final Map<Integer, List<AnnotationItem>> annotationsByPage = new HashMap<>();
    private AnnotationCanvasView canvas;
    private TextView pageTv;
    private MaterialToolbar toolbar;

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
        setContentView(R.layout.activity_annotate);

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        canvas = findViewById(R.id.annotation_canvas);
        pageTv = findViewById(R.id.tv_annot_page);

        ChipGroup toolGroup = findViewById(R.id.chip_annot_tools);
        toolGroup.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.contains(R.id.chip_underline)) canvas.setActiveTool(AnnotationCanvasView.Tool.UNDERLINE);
            else if (ids.contains(R.id.chip_freehand)) canvas.setActiveTool(AnnotationCanvasView.Tool.FREEHAND);
            else if (ids.contains(R.id.chip_comment)) canvas.setActiveTool(AnnotationCanvasView.Tool.COMMENT);
            else if (ids.contains(R.id.chip_erase)) canvas.setActiveTool(AnnotationCanvasView.Tool.ERASE);
            else canvas.setActiveTool(AnnotationCanvasView.Tool.HIGHLIGHT);
        });

        findViewById(R.id.color_yellow).setOnClickListener(v -> selectColor("#F59E0B", "Amber"));
        findViewById(R.id.color_blue).setOnClickListener(v -> selectColor("#2563EB", "Blue"));
        findViewById(R.id.color_green).setOnClickListener(v -> selectColor("#16A34A", "Green"));
        findViewById(R.id.color_red).setOnClickListener(v -> selectColor("#DC2626", "Red"));
        findViewById(R.id.color_dark).setOnClickListener(v -> selectColor("#172033", "Dark"));

        canvas.setListener(new AnnotationCanvasView.Listener() {
            @Override
            public void onRequestComment(float normX, float normY) {
                promptCommentText(normX, normY);
            }

            @Override
            public void onAnnotationsChanged() {
                annotationsByPage.put(currentPage, new ArrayList<>(canvas.getPageAnnotations()));
            }
        });

        findViewById(R.id.btn_annot_undo).setOnClickListener(v -> {
            List<AnnotationItem> cur = canvas.getPageAnnotations();
            if (!cur.isEmpty()) {
                cur.remove(cur.size() - 1);
                annotationsByPage.put(currentPage, new ArrayList<>(cur));
                canvas.invalidate();
            }
        });
        findViewById(R.id.btn_annot_pick).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        findViewById(R.id.btn_annot_prev).setOnClickListener(v -> goToPage(currentPage - 1));
        findViewById(R.id.btn_annot_next).setOnClickListener(v -> goToPage(currentPage + 1));
        findViewById(R.id.btn_annot_save).setOnClickListener(v -> saveAnnotatedPdf());
    }

    private void selectColor(String hex, String label) {
        canvas.setActiveColor(Color.parseColor(hex));
        Toast.makeText(this, "Color: " + label, Toast.LENGTH_SHORT).show();
    }

    private void promptCommentText(float nx, float ny) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(this, 20);
        wrap.setPadding(pad, DialogUtils.dp(this, 8), pad, 0);
        EditText et = new EditText(this);
        et.setHint("Type comment note…");
        wrap.addView(et);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Add Text Comment")
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Add", (d, w) -> {
                    String txt = et.getText().toString().trim();
                    if (txt.isEmpty()) return;
                    AnnotationItem note = new AnnotationItem(currentPage, AnnotationItem.Type.COMMENT,
                            Color.parseColor("#2563EB"), 0.005f);
                    note.left = nx;
                    note.top = ny;
                    note.text = txt;
                    List<AnnotationItem> list = canvas.getPageAnnotations();
                    list.add(note);
                    annotationsByPage.put(currentPage, new ArrayList<>(list));
                    canvas.invalidate();
                })
                .show();
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "annot_in");
                PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, tmp, null);
                if (!info.valid) {
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                    return;
                }
                sourceFile = tmp;
                docName = name;
                totalPages = info.pageCount;
                annotationsByPage.clear();
                AppExecutors.main(() -> {
                    toolbar.setTitle(docName);
                    goToPage(0);
                });
            } catch (Exception e) {
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void goToPage(int index) {
        if (sourceFile == null || totalPages == 0) return;
        currentPage = Math.max(0, Math.min(totalPages - 1, index));
        pageTv.setText((currentPage + 1) + " / " + totalPages);
        List<AnnotationItem> existing = annotationsByPage.getOrDefault(currentPage, new ArrayList<>());
        canvas.setPageAnnotations(existing);
        AppExecutors.thumbnails().execute(() -> {
            Bitmap b = PdfThumbnailLoader.getInstance().renderPage(sourceFile.getAbsolutePath(), currentPage, 1000, 0);
            if (b != null) AppExecutors.main(() -> canvas.setPageBitmap(b, currentPage));
        });
    }

    private void saveAnnotatedPdf() {
        if (sourceFile == null) {
            Toast.makeText(this, "Choose a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<AnnotationItem> all = new ArrayList<>();
        for (List<AnnotationItem> list : annotationsByPage.values()) all.addAll(list);
        if (all.isEmpty()) {
            Toast.makeText(this, "Add at least one highlight, drawing, underline, or comment first.", Toast.LENGTH_SHORT).show();
            return;
        }
        File out = FileUtils.createExportFile(this,
                ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_annotated.pdf", "pdf");
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Saving Annotations", "Embedding markups…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                PdfEngine.applyAnnotations(this, sourceFile, out, all, progress::update);
                progress.dismiss();
                lastOutputFile = out;
                new DocumentRepository(this).recordDocumentEdited(
                        out.getName(), null, out.getAbsolutePath(),
                        sourceFile.length(), out.length(), totalPages,
                        "Annotated", "Saved " + all.size() + " annotation(s)");
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Annotated PDF Saved")
                        .setMessage(out.getName() + "\n" + all.size() + " annotation(s) • " + FormatUtils.formatFileSize(out.length()))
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
                DialogUtils.showError(this, "Save Failed", e.getMessage());
            }
        });
    }
}
