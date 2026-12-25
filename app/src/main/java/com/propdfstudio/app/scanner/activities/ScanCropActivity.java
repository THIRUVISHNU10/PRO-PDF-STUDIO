package com.propdfstudio.app.scanner.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.propdfstudio.app.R;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.scanner.cv.DocumentDetector;
import com.propdfstudio.app.scanner.cv.ImageEnhancer;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.scanner.views.CornerCropView;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * Interactive 4-point manual crop & perspective-correction screen with live magnifier loupe,
 * uncertainty warnings, Auto re-detect, Full Page reset, and 90° rotation.
 */
public class ScanCropActivity extends AppCompatActivity {
    public static final String EXTRA_SESSION_ID = "extra_session_id";
    public static final String EXTRA_PAGE_ID = "extra_page_id";

    private String sessionId;
    private String pageId;
    private List<ScanPageModel> pages;
    private ScanPageModel pageModel;
    private String docName;
    private Bitmap originalPreview;

    private CornerCropView cropView;
    private TextView warningTv;
    private ProgressBar progress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan_crop);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        sessionId = getIntent().getStringExtra(EXTRA_SESSION_ID);
        pageId = getIntent().getStringExtra(EXTRA_PAGE_ID);

        cropView = findViewById(R.id.corner_crop_view);
        warningTv = findViewById(R.id.tv_crop_warning);
        progress = findViewById(R.id.progress_crop);

        findViewById(R.id.btn_crop_auto).setOnClickListener(v -> reRunAutoDetect());
        findViewById(R.id.btn_crop_reset).setOnClickListener(v -> {
            cropView.resetFull();
            warningTv.setVisibility(View.GONE);
        });
        findViewById(R.id.btn_crop_rotate).setOnClickListener(v -> {
            if (pageModel == null) return;
            pageModel.rotationDeg = (pageModel.rotationDeg + 90) % 360;
            Toast.makeText(this, "Rotation set to " + pageModel.rotationDeg + "°", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btn_crop_cancel).setOnClickListener(v -> finish());
        findViewById(R.id.btn_crop_confirm).setOnClickListener(v -> applyCropAndContinue());

        loadPage();
    }

    private void loadPage() {
        progress.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            ScanSessionEntity ent = ProPdfDatabase.getInstance(this).scanSessionDao().findByIdSync(sessionId);
            if (ent == null) {
                AppExecutors.main(() -> {
                    progress.setVisibility(View.GONE);
                    finish();
                });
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
            if (pageModel == null && !pages.isEmpty()) {
                pageModel = pages.get(pages.size() - 1);
                pageId = pageModel.id;
            }
            if (pageModel == null) {
                AppExecutors.main(this::finish);
                return;
            }

            Bitmap bmp = PerspectiveCorrector.decodeUprightSampled(new File(pageModel.originalImagePath), 1600);
            originalPreview = bmp;
            AppExecutors.main(() -> {
                progress.setVisibility(View.GONE);
                if (bmp != null) {
                    cropView.setImageBitmap(bmp);
                    cropView.setCorners(pageModel.corners);
                }
                if (pageModel.detectionWarning != null && !pageModel.detectionWarning.isEmpty()) {
                    warningTv.setVisibility(View.VISIBLE);
                    warningTv.setText(pageModel.detectionWarning + " (Drag handles to refine.)");
                } else {
                    warningTv.setVisibility(View.GONE);
                }
            });
        });
    }

    private void reRunAutoDetect() {
        if (originalPreview == null) return;
        progress.setVisibility(View.VISIBLE);
        AppExecutors.pdf().execute(() -> {
            DocumentDetector.DetectionResult res = DocumentDetector.detect(originalPreview);
            AppExecutors.main(() -> {
                progress.setVisibility(View.GONE);
                cropView.setCorners(res.corners);
                if (res.warning != null && !res.warning.isEmpty()) {
                    warningTv.setVisibility(View.VISIBLE);
                    warningTv.setText(res.warning);
                } else {
                    warningTv.setVisibility(View.GONE);
                    Toast.makeText(this, "Corners detected (" + Math.round(res.confidence * 100) + "% confidence)", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void applyCropAndContinue() {
        if (pageModel == null) return;
        pageModel.corners = cropView.getCorners();
        progress.setVisibility(View.VISIBLE);
        AppExecutors.pdf().execute(() -> {
            try {
                Bitmap full = PerspectiveCorrector.decodeUprightSampled(new File(pageModel.originalImagePath), 2400);
                if (full == null) throw new IllegalStateException("Original image could not be decoded.");
                Bitmap warped = PerspectiveCorrector.warpPerspective(full, pageModel.corners, pageModel.rotationDeg);
                full.recycle();
                Bitmap enhanced = ImageEnhancer.applyFilter(warped, pageModel.filter, pageModel);
                warped.recycle();

                File proc = ScannerStorage.createProcessedImageFile(this, sessionId);
                try (FileOutputStream fos = new FileOutputStream(proc)) {
                    enhanced.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                }
                File thumb = ScannerStorage.createThumbnailFile(this, sessionId);
                int tw = 320;
                int th = Math.max(1, Math.round(enhanced.getHeight() * 320f / enhanced.getWidth()));
                Bitmap tBmp = Bitmap.createScaledBitmap(enhanced, tw, th, true);
                try (FileOutputStream fos = new FileOutputStream(thumb)) {
                    tBmp.compress(Bitmap.CompressFormat.JPEG, 78, fos);
                }
                tBmp.recycle();
                enhanced.recycle();

                pageModel.processedImagePath = proc.getAbsolutePath();
                pageModel.thumbnailPath = thumb.getAbsolutePath();
                pageModel.ocrText = null;
                pageModel.ocrLinesJson = null; // invalidate OCR after re-crop

                ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);
                AppExecutors.main(() -> {
                    progress.setVisibility(View.GONE);
                    Intent enhance = new Intent(this, ScanEnhanceActivity.class);
                    enhance.putExtra(ScanEnhanceActivity.EXTRA_SESSION_ID, sessionId);
                    enhance.putExtra(ScanEnhanceActivity.EXTRA_PAGE_ID, pageModel.id);
                    startActivity(enhance);
                    finish();
                });
            } catch (Exception e) {
                AppExecutors.main(() -> progress.setVisibility(View.GONE));
                DialogUtils.showError(this, "Crop Failed", e.getMessage());
            }
        });
    }
}
