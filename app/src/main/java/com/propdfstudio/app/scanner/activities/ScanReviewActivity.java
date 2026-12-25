package com.propdfstudio.app.scanner.activities;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.scanner.adapters.ScanPageAdapter;
import com.propdfstudio.app.scanner.cv.DocumentDetector;
import com.propdfstudio.app.scanner.cv.ImageEnhancer;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.OcrPageResult;
import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.models.ScanPdfOptions;
import com.propdfstudio.app.scanner.ocr.OcrEngine;
import com.propdfstudio.app.scanner.pdf.ScannerPdfGenerator;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-page review studio with drag-and-drop reordering, multi-select, filter/crop/rotate/retake/
 * duplicate/delete actions, offline English OCR preview/copy/export, and rich PDF generation settings.
 */
public class ScanReviewActivity extends AppCompatActivity {
    public static final String EXTRA_SESSION_ID = "extra_session_id";

    private String sessionId;
    private String docName = ScannerStorage.defaultScanName();
    private final List<ScanPageModel> pages = new ArrayList<>();
    private final Set<String> selectedIds = new LinkedHashSet<>();

    private ScanPageAdapter adapter;
    private ItemTouchHelper touchHelper;
    private TextView summaryTv;
    private MaterialToolbar toolbar;

    private final ActivityResultLauncher<String[]> galleryAddLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris != null && !uris.isEmpty()) addGalleryPages(uris);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan_review);

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        sessionId = getIntent().getStringExtra(EXTRA_SESSION_ID);
        if (sessionId == null || sessionId.isEmpty()) {
            finish();
            return;
        }
        summaryTv = findViewById(R.id.tv_review_summary);

        RecyclerView rv = findViewById(R.id.rv_scan_pages);
        rv.setLayoutManager(new GridLayoutManager(this, 2));
        adapter = new ScanPageAdapter(pages, selectedIds, new ScanPageAdapter.Listener() {
            @Override
            public void onClick(int position, ScanPageModel page) {
                if (selectedIds.contains(page.id)) selectedIds.remove(page.id);
                else selectedIds.add(page.id);
                adapter.notifyItemChanged(position);
                updateSummary();
            }

            @Override
            public void onLongClick(int position, ScanPageModel page) {
                showFullPreview(position, page);
            }

            @Override
            public void onStartDrag(RecyclerView.ViewHolder holder) {
                touchHelper.startDrag(holder);
            }
        });
        rv.setAdapter(adapter);

        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0) {
            @Override public boolean isLongPressDragEnabled() { return false; }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                Collections.swap(pages, from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }

            @Override public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                adapter.notifyDataSetChanged();
                persistDraft();
            }
        });
        touchHelper.attachToRecyclerView(rv);

        findViewById(R.id.act_scan_add_cam).setOnClickListener(v -> {
            Intent cam = new Intent(this, DocumentScanCameraActivity.class);
            cam.putExtra(DocumentScanCameraActivity.EXTRA_SESSION_ID, sessionId);
            startActivity(cam);
        });
        findViewById(R.id.act_scan_add_gal).setOnClickListener(v -> galleryAddLauncher.launch(new String[]{"image/*"}));
        findViewById(R.id.act_scan_filter).setOnClickListener(v -> openSelectedFilter());
        findViewById(R.id.act_scan_crop).setOnClickListener(v -> openSelectedCrop());
        findViewById(R.id.act_scan_rotate).setOnClickListener(v -> rotateSelected());
        findViewById(R.id.act_scan_retake).setOnClickListener(v -> retakeSelected());
        findViewById(R.id.act_scan_dup).setOnClickListener(v -> duplicateSelected());
        findViewById(R.id.act_scan_del).setOnClickListener(v -> deleteSelected());
        findViewById(R.id.btn_review_ocr).setOnClickListener(v -> runOcrPreviewDialog());
        findViewById(R.id.btn_review_generate_pdf).setOnClickListener(v -> showExportDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadFromDb();
    }

    private void reloadFromDb() {
        AppExecutors.io().execute(() -> {
            ScanSessionEntity ent = ProPdfDatabase.getInstance(this).scanSessionDao().findByIdSync(sessionId);
            if (ent == null) return;
            docName = ent.documentName;
            List<ScanPageModel> loaded = ScanPageModel.listFromJson(ent.pagesJson);
            AppExecutors.main(() -> {
                pages.clear();
                pages.addAll(loaded);
                Set<String> valid = new LinkedHashSet<>();
                for (ScanPageModel p : pages) valid.add(p.id);
                selectedIds.retainAll(valid);
                adapter.notifyDataSetChanged();
                toolbar.setTitle(docName);
                updateSummary();
            });
        });
    }

    private void persistDraft() {
        List<ScanPageModel> copy = new ArrayList<>(pages);
        AppExecutors.io().execute(() -> ScannerStorage.saveDraftSessionSync(this, sessionId, docName, copy));
    }

    private void updateSummary() {
        if (selectedIds.isEmpty()) {
            summaryTv.setText(FormatUtils.formatPageCount(pages.size()) + " • Drag ⋮⋮ to reorder • Hold to preview");
        } else {
            summaryTv.setText(selectedIds.size() + " selected of " + pages.size());
        }
    }

    private ScanPageModel getFirstSelectedOrWarn() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "Tap a page first to select it.", Toast.LENGTH_SHORT).show();
            return null;
        }
        String first = selectedIds.iterator().next();
        for (ScanPageModel p : pages) {
            if (first.equals(p.id)) return p;
        }
        return null;
    }

    private void openSelectedFilter() {
        ScanPageModel p = getFirstSelectedOrWarn();
        if (p == null) return;
        Intent i = new Intent(this, ScanEnhanceActivity.class);
        i.putExtra(ScanEnhanceActivity.EXTRA_SESSION_ID, sessionId);
        i.putExtra(ScanEnhanceActivity.EXTRA_PAGE_ID, p.id);
        startActivity(i);
    }

    private void openSelectedCrop() {
        ScanPageModel p = getFirstSelectedOrWarn();
        if (p == null) return;
        Intent i = new Intent(this, ScanCropActivity.class);
        i.putExtra(ScanCropActivity.EXTRA_SESSION_ID, sessionId);
        i.putExtra(ScanCropActivity.EXTRA_PAGE_ID, p.id);
        startActivity(i);
    }

    private void retakeSelected() {
        ScanPageModel p = getFirstSelectedOrWarn();
        if (p == null) return;
        Intent cam = new Intent(this, DocumentScanCameraActivity.class);
        cam.putExtra(DocumentScanCameraActivity.EXTRA_SESSION_ID, sessionId);
        cam.putExtra(DocumentScanCameraActivity.EXTRA_RETAKE_PAGE_ID, p.id);
        startActivity(cam);
    }

    private void rotateSelected() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "Select one or more pages to rotate.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<ScanPageModel> targets = new ArrayList<>();
        for (ScanPageModel p : pages) if (selectedIds.contains(p.id)) targets.add(p);
        DialogUtils.ProgressHandle prog = DialogUtils.showProgress(this, "Rotating", "Updating pages…", false);
        AppExecutors.pdf().execute(() -> {
            for (ScanPageModel p : targets) {
                p.rotationDeg = (p.rotationDeg + 90) % 360;
                p.ocrText = null;
                p.ocrLinesJson = null;
                reRenderPage(p);
            }
            ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);
            prog.dismiss();
            AppExecutors.main(() -> adapter.notifyDataSetChanged());
        });
    }

    private void duplicateSelected() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "Select one or more pages to duplicate.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<ScanPageModel> next = new ArrayList<>();
        for (ScanPageModel p : pages) {
            next.add(p);
            if (selectedIds.contains(p.id)) next.add(p.duplicate());
        }
        pages.clear();
        pages.addAll(next);
        adapter.notifyDataSetChanged();
        updateSummary();
        persistDraft();
    }

    private void deleteSelected() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "Select one or more pages to delete.", Toast.LENGTH_SHORT).show();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + selectedIds.size() + " Page(s)?")
                .setMessage("Remove selected scanned pages from this document?")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) -> {
                    pages.removeIf(p -> selectedIds.contains(p.id));
                    selectedIds.clear();
                    adapter.notifyDataSetChanged();
                    updateSummary();
                    persistDraft();
                })
                .show();
    }

    private void reRenderPage(ScanPageModel p) {
        try {
            Bitmap full = PerspectiveCorrector.decodeUprightSampled(new File(p.originalImagePath), 2200);
            if (full == null) return;
            Bitmap warped = PerspectiveCorrector.warpPerspective(full, p.corners, p.rotationDeg);
            full.recycle();
            Bitmap enh = ImageEnhancer.applyFilter(warped, p.filter, p);
            warped.recycle();
            File proc = ScannerStorage.createProcessedImageFile(this, sessionId);
            try (FileOutputStream fos = new FileOutputStream(proc)) {
                enh.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            }
            File thumb = ScannerStorage.createThumbnailFile(this, sessionId);
            Bitmap t = Bitmap.createScaledBitmap(enh, 320, Math.max(1, Math.round(enh.getHeight() * 320f / enh.getWidth())), true);
            try (FileOutputStream fos = new FileOutputStream(thumb)) {
                t.compress(Bitmap.CompressFormat.JPEG, 78, fos);
            }
            t.recycle();
            enh.recycle();
            p.processedImagePath = proc.getAbsolutePath();
            p.thumbnailPath = thumb.getAbsolutePath();
        } catch (Exception ignored) {
        }
    }

    private void addGalleryPages(List<Uri> uris) {
        DialogUtils.ProgressHandle prog = DialogUtils.showProgress(this, "Adding Images", "Detecting pages…", false);
        AppExecutors.pdf().execute(() -> {
            for (int i = 0; i < uris.size(); i++) {
                try {
                    prog.update("Processing " + (i + 1) + " of " + uris.size(), (int) (((i + 1) * 100.0) / uris.size()));
                    File raw = FileUtils.copyUriToTempFile(this, uris.get(i), "rev_gal");
                    File orig = ScannerStorage.createOriginalImageFile(this, sessionId);
                    PerspectiveCorrector.normalizeToUprightJpeg(raw, orig, 2400);
                    //noinspection ResultOfMethodCallIgnored
                    raw.delete();
                    Bitmap sample = PerspectiveCorrector.decodeUprightSampled(orig, 1200);
                    if (sample == null) continue;
                    DocumentDetector.DetectionResult det = DocumentDetector.detect(sample);
                    sample.recycle();
                    ScanPageModel pm = new ScanPageModel(orig.getAbsolutePath());
                    pm.corners = det.corners.clone();
                    pm.autoDetected = det.found;
                    pm.detectionConfidence = det.confidence;
                    pm.detectionWarning = det.warning;
                    pm.filter = ScanFilter.DOCUMENT_COLOR;
                    pm.resetAdjustmentsToFilterDefault();
                    reRenderPage(pm);
                    pages.add(pm);
                } catch (Exception ignored) {
                }
            }
            ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);
            prog.dismiss();
            AppExecutors.main(() -> {
                adapter.notifyDataSetChanged();
                updateSummary();
            });
        });
    }

    private void showFullPreview(int position, ScanPageModel page) {
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        String path = (page.processedImagePath != null && new File(page.processedImagePath).exists())
                ? page.processedImagePath : page.originalImagePath;
        Bitmap b = BitmapFactory.decodeFile(path);
        if (b != null) iv.setImageBitmap(b);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Page " + (position + 1) + " — " + page.filter.fullLabel)
                .setView(iv)
                .setPositiveButton("Close", null)
                .show();
    }

    private void runOcrPreviewDialog() {
        if (pages.isEmpty()) return;
        DialogUtils.ProgressHandle prog = DialogUtils.showProgress(this, "Running Offline OCR", "Recognizing English / Latin text…", false);
        AppExecutors.pdf().execute(() -> {
            StringBuilder combined = new StringBuilder();
            for (int i = 0; i < pages.size(); i++) {
                ScanPageModel p = pages.get(i);
                prog.update("Page " + (i + 1) + " of " + pages.size(), (int) (((i + 1) * 100.0) / pages.size()));
                String path = (p.processedImagePath != null && new File(p.processedImagePath).exists())
                        ? p.processedImagePath : p.originalImagePath;
                Bitmap bmp = PerspectiveCorrector.decodeUprightSampled(new File(path), 1800);
                if (bmp == null) continue;
                try {
                    OcrPageResult res = OcrEngine.recognizeSync(bmp);
                    p.ocrText = res.fullText;
                    p.ocrLinesJson = res.toJson();
                    if (!res.fullText.trim().isEmpty()) {
                        if (combined.length() > 0) combined.append("\n\n--- Page ").append(i + 1).append(" ---\n");
                        combined.append(res.fullText.trim());
                    }
                } catch (Exception ignored) {
                } finally {
                    bmp.recycle();
                }
            }
            ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);
            prog.dismiss();

            final String text = combined.toString();
            AppExecutors.main(() -> {
                String msg = (text.isEmpty() ? "(No English/Latin text detected.)" : text)
                        + "\n\n---\n" + OcrEngine.ENGLISH_STATUS + "\n" + OcrEngine.TAMIL_STATUS;
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Extracted OCR Text")
                        .setMessage(msg)
                        .setPositiveButton("Copy Text", (d, w) -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("OCR Text", text));
                                Toast.makeText(this, "Copied recognized text.", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNeutralButton("Export .txt", (d, w) -> {
                            try {
                                File txt = FileUtils.createExportFile(this, docName + "_ocr", "txt");
                                OcrEngine.exportTextFile(text, txt);
                                Toast.makeText(this, "Saved " + txt.getName(), Toast.LENGTH_LONG).show();
                            } catch (Exception e) {
                                DialogUtils.showError(this, "Export Failed", e.getMessage());
                            }
                        })
                        .setNegativeButton("Close", null)
                        .show();
            });
        });
    }

    private void showExportDialog() {
        if (pages.isEmpty()) {
            Toast.makeText(this, "Add at least one page before generating a PDF.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(this, 20);
        wrap.setPadding(pad, DialogUtils.dp(this, 8), pad, 0);

        EditText etName = new EditText(this);
        etName.setHint("Output filename");
        etName.setSingleLine(true);
        etName.setText(ThemeManager.getDefaultExportPrefix(this) + docName);
        wrap.addView(etName);

        Spinner spSize = new Spinner(this);
        spSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"A4 (210×297 mm)", "A3 (297×420 mm)", "Letter (8.5×11 in)", "Original Dimensions", "Custom (mm)"}));
        wrap.addView(spSize);

        LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setVisibility(View.GONE);
        EditText etCw = new EditText(this);
        etCw.setHint("Width mm");
        etCw.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCw.setText("210");
        etCw.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        EditText etCh = new EditText(this);
        etCh.setHint("Height mm");
        etCh.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCh.setText("297");
        etCh.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        customRow.addView(etCw);
        customRow.addView(etCh);
        wrap.addView(customRow);

        spSize.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                customRow.setVisibility(pos == 4 ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        Spinner spOrient = new Spinner(this);
        spOrient.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Orientation: Auto (match page)", "Orientation: Portrait", "Orientation: Landscape"}));
        wrap.addView(spOrient);

        Spinner spMargin = new Spinner(this);
        spMargin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Margins: Small (16 pt)", "Margins: None (0 pt)", "Margins: Normal (30 pt)", "Margins: Wide (48 pt)"}));
        wrap.addView(spMargin);

        Spinner spQuality = new Spinner(this);
        spQuality.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Quality: Balanced (recommended)", "Quality: High Quality", "Quality: Small File Size"}));
        wrap.addView(spQuality);

        CheckBox cbOcr = new CheckBox(this);
        cbOcr.setText("Enable searchable OCR layer (English/Latin offline)");
        cbOcr.setChecked(false);
        wrap.addView(cbOcr);

        TextView tamilNote = new TextView(this);
        tamilNote.setText(OcrEngine.TAMIL_STATUS);
        tamilNote.setTextSize(11f);
        tamilNote.setTextColor(getColor(R.color.text_secondary));
        wrap.addView(tamilNote);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Generate Scanned PDF")
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Generate PDF", (d, w) -> {
                    ScanPdfOptions opts = new ScanPdfOptions();
                    String nm = etName.getText().toString().trim();
                    opts.outputFilename = FileUtils.ensurePdfExtension(nm.isEmpty() ? docName : nm);
                    int ps = spSize.getSelectedItemPosition();
                    opts.pageSize = ps == 1 ? ScanPdfOptions.PageSize.A3
                            : (ps == 2 ? ScanPdfOptions.PageSize.LETTER
                            : (ps == 3 ? ScanPdfOptions.PageSize.ORIGINAL
                            : (ps == 4 ? ScanPdfOptions.PageSize.CUSTOM : ScanPdfOptions.PageSize.A4)));
                    if (opts.pageSize == ScanPdfOptions.PageSize.CUSTOM) {
                        try { opts.customWidthMm = Float.parseFloat(etCw.getText().toString()); } catch (Exception ignored) {}
                        try { opts.customHeightMm = Float.parseFloat(etCh.getText().toString()); } catch (Exception ignored) {}
                    }
                    int or = spOrient.getSelectedItemPosition();
                    opts.orientation = or == 1 ? ScanPdfOptions.Orientation.PORTRAIT
                            : (or == 2 ? ScanPdfOptions.Orientation.LANDSCAPE : ScanPdfOptions.Orientation.AUTO);
                    int mg = spMargin.getSelectedItemPosition();
                    opts.marginPt = mg == 1 ? 0f : (mg == 2 ? 30f : (mg == 3 ? 48f : 16f));
                    int q = spQuality.getSelectedItemPosition();
                    opts.quality = q == 1 ? ScanPdfOptions.Quality.HIGH
                            : (q == 2 ? ScanPdfOptions.Quality.SMALL : ScanPdfOptions.Quality.BALANCED);
                    opts.enableOcr = cbOcr.isChecked();

                    runPdfGeneration(opts);
                })
                .show();
    }

    private void runPdfGeneration(ScanPdfOptions opts) {
        File outFile = FileUtils.createExportFile(this, opts.outputFilename, "pdf");
        DialogUtils.ProgressHandle prog = DialogUtils.showProgress(this, "Generating PDF", "Preparing pages…", true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        List<ScanPageModel> snapshot = new ArrayList<>(pages);
        AppExecutors.pdf().execute(() -> {
            try {
                ScannerPdfGenerator.GenerationResult res = ScannerPdfGenerator.generate(
                        this, snapshot, outFile, opts, cancelled, (msg, pct) -> {
                            if (prog.isCancelled()) cancelled.set(true);
                            prog.update(msg, pct);
                        });
                ScannerStorage.markSessionCompletedSync(this, sessionId, outFile.getName(),
                        snapshot, outFile, res.ocrApplied, opts.describeDimensions());
                new DocumentRepository(this).recordDocumentEdited(
                        outFile.getName(), null, outFile.getAbsolutePath(),
                        0, res.fileSizeBytes, res.pageCount,
                        res.ocrApplied ? "Scanned + OCR" : "Scanned PDF",
                        opts.describeDimensions() + " • " + opts.quality.label);
                prog.dismiss();

                AppExecutors.main(() -> {
                    Intent done = new Intent(this, ScanCompleteActivity.class);
                    done.putExtra(ScanCompleteActivity.EXTRA_PDF_PATH, outFile.getAbsolutePath());
                    done.putExtra(ScanCompleteActivity.EXTRA_DOC_NAME, outFile.getName());
                    done.putExtra(ScanCompleteActivity.EXTRA_PAGE_COUNT, res.pageCount);
                    done.putExtra(ScanCompleteActivity.EXTRA_DIMENSIONS, opts.describeDimensions());
                    done.putExtra(ScanCompleteActivity.EXTRA_OCR_APPLIED, res.ocrApplied);
                    done.putExtra(ScanCompleteActivity.EXTRA_OCR_TEXT, res.ocrCombinedText);
                    startActivity(done);
                });
            } catch (Exception e) {
                prog.dismiss();
                DialogUtils.showError(this, "PDF Generation Failed", e.getMessage());
            }
        });
    }
}
