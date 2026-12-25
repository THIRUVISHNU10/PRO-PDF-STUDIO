package com.propdfstudio.app.scanner.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.propdfstudio.app.R;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.scanner.adapters.FilterPreviewAdapter;
import com.propdfstudio.app.scanner.cv.ImageEnhancer;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * High-resolution image enhancement studio with 10 live OpenCV filter previews,
 * 7 fine-tune sliders, press-and-hold Before/After original comparison,
 * Restore Original, and Re-Crop controls.
 */
public class ScanEnhanceActivity extends AppCompatActivity {
    public static final String EXTRA_SESSION_ID = "extra_session_id";
    public static final String EXTRA_PAGE_ID = "extra_page_id";

    private String sessionId;
    private String pageId;
    private String docName;
    private List<ScanPageModel> pages;
    private ScanPageModel pageModel;

    private Bitmap warpedPreviewBase; // warped upright image at preview resolution (max ~1100px)
    private Bitmap currentEnhancedPreview;
    private FilterPreviewAdapter filterAdapter;

    private ImageView previewIv;
    private TextView compareBadge, toggleAdjustBtn;
    private View slidersPanel;
    private ProgressBar progress;

    private SeekBar seekBri, seekCon, seekShp, seekSat, seekNr, seekSr, seekBw;
    private TextView lblBri, lblCon, lblShp, lblSat, lblNr, lblSr, lblBw;

    private final Handler debounceHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingRender;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan_enhance);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        sessionId = getIntent().getStringExtra(EXTRA_SESSION_ID);
        pageId = getIntent().getStringExtra(EXTRA_PAGE_ID);

        previewIv = findViewById(R.id.iv_enhance_preview);
        compareBadge = findViewById(R.id.tv_compare_badge);
        toggleAdjustBtn = findViewById(R.id.btn_toggle_adjust);
        slidersPanel = findViewById(R.id.panel_sliders);
        progress = findViewById(R.id.progress_enhance);

        seekBri = findViewById(R.id.seek_bri); lblBri = findViewById(R.id.lbl_bri);
        seekCon = findViewById(R.id.seek_con); lblCon = findViewById(R.id.lbl_con);
        seekShp = findViewById(R.id.seek_shp); lblShp = findViewById(R.id.lbl_shp);
        seekSat = findViewById(R.id.seek_sat); lblSat = findViewById(R.id.lbl_sat);
        seekNr = findViewById(R.id.seek_nr); lblNr = findViewById(R.id.lbl_nr);
        seekSr = findViewById(R.id.seek_sr); lblSr = findViewById(R.id.lbl_sr);
        seekBw = findViewById(R.id.seek_bw); lblBw = findViewById(R.id.lbl_bw);

        // Press-and-hold Before/After original comparison
        previewIv.setOnTouchListener((v, e) -> {
            if (warpedPreviewBase == null) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                previewIv.setImageBitmap(warpedPreviewBase);
                compareBadge.setText("Showing: ORIGINAL");
                return true;
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (currentEnhancedPreview != null) previewIv.setImageBitmap(currentEnhancedPreview);
                compareBadge.setText("Hold image to compare Original");
                return true;
            }
            return false;
        });

        RecyclerView rvFilters = findViewById(R.id.rv_filters);
        rvFilters.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        filterAdapter = new FilterPreviewAdapter(filter -> {
            if (pageModel == null) return;
            pageModel.filter = filter;
            pageModel.resetAdjustmentsToFilterDefault();
            syncSlidersFromModel();
            schedulePreviewRender(false);
        });
        rvFilters.setAdapter(filterAdapter);

        toggleAdjustBtn.setOnClickListener(v -> {
            boolean show = slidersPanel.getVisibility() != View.VISIBLE;
            slidersPanel.setVisibility(show ? View.VISIBLE : View.GONE);
            toggleAdjustBtn.setText(show ? "Fine-Tune Sliders ▴" : "Fine-Tune Sliders ▾");
        });

        findViewById(R.id.btn_enhance_restore).setOnClickListener(v -> {
            if (pageModel == null) return;
            pageModel.filter = ScanFilter.ORIGINAL;
            pageModel.resetAdjustmentsToFilterDefault();
            filterAdapter.setSelected(ScanFilter.ORIGINAL);
            syncSlidersFromModel();
            schedulePreviewRender(false);
            Toast.makeText(this, "Restored original unenhanced image.", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.btn_enhance_recrop).setOnClickListener(v -> {
            Intent crop = new Intent(this, ScanCropActivity.class);
            crop.putExtra(ScanCropActivity.EXTRA_SESSION_ID, sessionId);
            crop.putExtra(ScanCropActivity.EXTRA_PAGE_ID, pageId);
            startActivity(crop);
            finish();
        });

        findViewById(R.id.btn_enhance_add_more).setOnClickListener(v -> saveAndNavigate(true));
        findViewById(R.id.btn_enhance_done).setOnClickListener(v -> saveAndNavigate(false));

        bindSliderListeners();
        loadPage();
    }

    private void bindSliderListeners() {
        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser || pageModel == null) return;
                pageModel.brightness = seekBri.getProgress() - 100;
                pageModel.contrast = seekCon.getProgress() - 100;
                pageModel.sharpness = seekShp.getProgress();
                pageModel.saturation = seekSat.getProgress() - 100;
                pageModel.noiseReduction = seekNr.getProgress();
                pageModel.shadowReduction = seekSr.getProgress();
                pageModel.backgroundWhitening = seekBw.getProgress();
                updateSliderLabels();
                schedulePreviewRender(true);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        };
        seekBri.setOnSeekBarChangeListener(l);
        seekCon.setOnSeekBarChangeListener(l);
        seekShp.setOnSeekBarChangeListener(l);
        seekSat.setOnSeekBarChangeListener(l);
        seekNr.setOnSeekBarChangeListener(l);
        seekSr.setOnSeekBarChangeListener(l);
        seekBw.setOnSeekBarChangeListener(l);
    }

    private void syncSlidersFromModel() {
        if (pageModel == null) return;
        seekBri.setProgress(pageModel.brightness + 100);
        seekCon.setProgress(pageModel.contrast + 100);
        seekShp.setProgress(pageModel.sharpness);
        seekSat.setProgress(pageModel.saturation + 100);
        seekNr.setProgress(pageModel.noiseReduction);
        seekSr.setProgress(pageModel.shadowReduction);
        seekBw.setProgress(pageModel.backgroundWhitening);
        updateSliderLabels();
    }

    private void updateSliderLabels() {
        if (pageModel == null) return;
        lblBri.setText("Brightness: " + pageModel.brightness);
        lblCon.setText("Contrast: " + pageModel.contrast);
        lblShp.setText("Sharpness: " + pageModel.sharpness);
        lblSat.setText("Saturation: " + pageModel.saturation);
        lblNr.setText("Noise Reduction: " + pageModel.noiseReduction);
        lblSr.setText("Shadow Reduction: " + pageModel.shadowReduction);
        lblBw.setText("Background Whitening: " + pageModel.backgroundWhitening);
    }

    private void loadPage() {
        progress.setVisibility(View.VISIBLE);
        AppExecutors.pdf().execute(() -> {
            ScanSessionEntity ent = ProPdfDatabase.getInstance(this).scanSessionDao().findByIdSync(sessionId);
            if (ent == null) {
                AppExecutors.main(this::finish);
                return;
            }
            docName = ent.documentName;
            pages = ScanPageModel.listFromJson(ent.pagesJson);
            for (ScanPageModel p : pages) {
                if (pageId != null && pageId.equals(p.id)) {
                    pageModel = p;
                    break;
                }
            }
            if (pageModel == null) {
                AppExecutors.main(this::finish);
                return;
            }

            Bitmap orig = PerspectiveCorrector.decodeUprightSampled(new File(pageModel.originalImagePath), 1300);
            if (orig == null) {
                AppExecutors.main(() -> {
                    progress.setVisibility(View.GONE);
                    DialogUtils.showError(this, "Image Error", "Could not read original page image.");
                });
                return;
            }
            warpedPreviewBase = PerspectiveCorrector.warpPerspective(orig, pageModel.corners, pageModel.rotationDeg);
            orig.recycle();

            Bitmap enhanced = ImageEnhancer.applyFilter(warpedPreviewBase, pageModel.filter, pageModel);
            currentEnhancedPreview = enhanced;

            AppExecutors.main(() -> {
                progress.setVisibility(View.GONE);
                filterAdapter.setSelected(pageModel.filter);
                syncSlidersFromModel();
                previewIv.setImageBitmap(enhanced);
            });

            // Build crisp 10-filter thumbnail strip in background
            int tw = 140;
            int th = Math.max(1, Math.round(warpedPreviewBase.getHeight() * 140f / warpedPreviewBase.getWidth()));
            Bitmap miniBase = Bitmap.createScaledBitmap(warpedPreviewBase, tw, th, true);
            for (ScanFilter f : ScanFilter.values()) {
                Bitmap fThumb = ImageEnhancer.applyFilter(miniBase, f, null);
                AppExecutors.main(() -> filterAdapter.setThumbnail(f, fThumb));
            }
            miniBase.recycle();
        });
    }

    private void schedulePreviewRender(boolean debounce) {
        if (pendingRender != null) debounceHandler.removeCallbacks(pendingRender);
        pendingRender = () -> {
            if (warpedPreviewBase == null || pageModel == null) return;
            final ScanFilter f = pageModel.filter;
            final ScanPageModel snapshot = pageModel.duplicate();
            AppExecutors.pdf().execute(() -> {
                Bitmap out = ImageEnhancer.applyFilter(warpedPreviewBase, f, snapshot);
                AppExecutors.main(() -> {
                    currentEnhancedPreview = out;
                    previewIv.setImageBitmap(out);
                });
            });
        };
        debounceHandler.postDelayed(pendingRender, debounce ? 140L : 10L);
    }

    private void saveAndNavigate(boolean addAnotherPage) {
        if (pageModel == null) return;
        DialogUtils.ProgressHandle prog = DialogUtils.showProgress(this, "Saving Page", "Applying full-resolution enhancement…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                Bitmap full = PerspectiveCorrector.decodeUprightSampled(new File(pageModel.originalImagePath), 2400);
                if (full == null) throw new IllegalStateException("Original image missing.");
                Bitmap warped = PerspectiveCorrector.warpPerspective(full, pageModel.corners, pageModel.rotationDeg);
                full.recycle();
                Bitmap finalImg = ImageEnhancer.applyFilter(warped, pageModel.filter, pageModel);
                warped.recycle();

                File proc = ScannerStorage.createProcessedImageFile(this, sessionId);
                try (FileOutputStream fos = new FileOutputStream(proc)) {
                    finalImg.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                }
                File thumb = ScannerStorage.createThumbnailFile(this, sessionId);
                Bitmap tBmp = Bitmap.createScaledBitmap(finalImg, 320,
                        Math.max(1, Math.round(finalImg.getHeight() * 320f / finalImg.getWidth())), true);
                try (FileOutputStream fos = new FileOutputStream(thumb)) {
                    tBmp.compress(Bitmap.CompressFormat.JPEG, 78, fos);
                }
                tBmp.recycle();
                finalImg.recycle();

                pageModel.processedImagePath = proc.getAbsolutePath();
                pageModel.thumbnailPath = thumb.getAbsolutePath();
                ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);
                prog.dismiss();

                AppExecutors.main(() -> {
                    if (addAnotherPage) {
                        Intent cam = new Intent(this, DocumentScanCameraActivity.class);
                        cam.putExtra(DocumentScanCameraActivity.EXTRA_SESSION_ID, sessionId);
                        startActivity(cam);
                    } else {
                        Intent review = new Intent(this, ScanReviewActivity.class);
                        review.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, sessionId);
                        startActivity(review);
                    }
                    finish();
                });
            } catch (Exception e) {
                prog.dismiss();
                DialogUtils.showError(this, "Save Failed", e.getMessage());
            }
        });
    }
}
