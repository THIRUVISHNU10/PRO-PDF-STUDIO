package com.propdfstudio.app.scanner.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.propdfstudio.app.R;
import com.propdfstudio.app.activities.PdfViewerActivity;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionDao;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.scanner.adapters.ScanSessionAdapter;
import com.propdfstudio.app.scanner.cv.DocumentDetector;
import com.propdfstudio.app.scanner.cv.ImageEnhancer;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;

import android.graphics.Bitmap;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

public class ScannerDashboardActivity extends AppCompatActivity {
    private ScanSessionDao dao;
    private ScanSessionAdapter adapter;
    private View draftCard;
    private TextView draftInfo;
    private TextView emptyView;
    private ScanSessionEntity latestDraft;

    private final ActivityResultLauncher<String[]> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris != null && !uris.isEmpty()) importGalleryImages(uris);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scanner_dashboard);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        dao = ProPdfDatabase.getInstance(this).scanSessionDao();
        draftCard = findViewById(R.id.card_continue_draft);
        draftInfo = findViewById(R.id.tv_draft_info);
        emptyView = findViewById(R.id.tv_empty_scans);

        findViewById(R.id.btn_scan_camera).setOnClickListener(v -> {
            String sessionId = ScannerStorage.newSessionId();
            Intent i = new Intent(this, DocumentScanCameraActivity.class);
            i.putExtra(DocumentScanCameraActivity.EXTRA_SESSION_ID, sessionId);
            startActivity(i);
        });

        findViewById(R.id.btn_scan_gallery).setOnClickListener(v ->
                galleryLauncher.launch(new String[]{"image/*"}));

        findViewById(R.id.btn_resume_draft).setOnClickListener(v -> {
            if (latestDraft != null) {
                Intent i = new Intent(this, ScanReviewActivity.class);
                i.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, latestDraft.sessionId);
                startActivity(i);
            }
        });

        RecyclerView rv = findViewById(R.id.rv_recent_scans);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ScanSessionAdapter(new ScanSessionAdapter.Listener() {
            @Override
            public void onClick(ScanSessionEntity entity) {
                if (entity.exportedPdfPath != null && new File(entity.exportedPdfPath).exists()) {
                    Intent i = new Intent(ScannerDashboardActivity.this, PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, entity.exportedPdfPath);
                    i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, entity.documentName);
                    startActivity(i);
                } else {
                    Intent i = new Intent(ScannerDashboardActivity.this, ScanReviewActivity.class);
                    i.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, entity.sessionId);
                    startActivity(i);
                }
            }

            @Override
            public void onMore(ScanSessionEntity entity, View anchor) {
                PopupMenu menu = new PopupMenu(ScannerDashboardActivity.this, anchor);
                menu.getMenu().add(0, 1, 0, "Open PDF");
                menu.getMenu().add(0, 2, 1, "Edit Pages");
                menu.getMenu().add(0, 3, 2, "Share PDF");
                menu.getMenu().add(0, 4, 3, "Delete Scan Record");
                menu.setOnMenuItemClickListener(item -> {
                    switch (item.getItemId()) {
                        case 1:
                            if (entity.exportedPdfPath != null && new File(entity.exportedPdfPath).exists()) {
                                Intent i = new Intent(ScannerDashboardActivity.this, PdfViewerActivity.class);
                                i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, entity.exportedPdfPath);
                                i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, entity.documentName);
                                startActivity(i);
                            }
                            return true;
                        case 2:
                            Intent edit = new Intent(ScannerDashboardActivity.this, ScanReviewActivity.class);
                            edit.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, entity.sessionId);
                            startActivity(edit);
                            return true;
                        case 3:
                            if (entity.exportedPdfPath != null && new File(entity.exportedPdfPath).exists()) {
                                FileUtils.sharePdf(ScannerDashboardActivity.this, new File(entity.exportedPdfPath), entity.documentName);
                            }
                            return true;
                        case 4:
                            AppExecutors.io().execute(() -> {
                                dao.delete(entity);
                                ScannerStorage.deleteSessionFiles(ScannerDashboardActivity.this, entity.sessionId);
                            });
                            return true;
                    }
                    return false;
                });
                menu.show();
            }
        });
        rv.setAdapter(adapter);

        dao.getLatestDraftScan().observe(this, draft -> {
            latestDraft = draft;
            if (draft != null && draft.pageCount > 0) {
                draftCard.setVisibility(View.VISIBLE);
                draftInfo.setText(draft.documentName + " • " + FormatUtils.formatPageCount(draft.pageCount)
                        + " • " + FormatUtils.formatTimestamp(draft.updatedAt));
            } else {
                draftCard.setVisibility(View.GONE);
            }
        });

        dao.getCompletedScans().observe(this, list -> {
            adapter.submitList(list);
            emptyView.setVisibility(list == null || list.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }

    private void importGalleryImages(List<Uri> uris) {
        String sessionId = ScannerStorage.newSessionId();
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Importing Images", "Detecting document edges…", false);
        AppExecutors.pdf().execute(() -> {
            List<ScanPageModel> imported = new ArrayList<>();
            for (int i = 0; i < uris.size(); i++) {
                Uri uri = uris.get(i);
                try {
                    progress.update("Processing image " + (i + 1) + " of " + uris.size() + "…",
                            (int) (((i + 1) * 100.0) / uris.size()));
                    File rawTmp = FileUtils.copyUriToTempFile(this, uri, "gal_raw");
                    File origFile = ScannerStorage.createOriginalImageFile(this, sessionId);
                    PerspectiveCorrector.normalizeToUprightJpeg(rawTmp, origFile, 2400);
                    //noinspection ResultOfMethodCallIgnored
                    rawTmp.delete();

                    Bitmap upright = PerspectiveCorrector.decodeUprightSampled(origFile, 1200);
                    if (upright == null) continue;
                    DocumentDetector.DetectionResult det = DocumentDetector.detect(upright);
                    ScanPageModel pm = new ScanPageModel(origFile.getAbsolutePath());
                    pm.corners = det.corners.clone();
                    pm.autoDetected = det.found;
                    pm.detectionConfidence = det.confidence;
                    pm.detectionWarning = det.warning;
                    pm.filter = ScanFilter.DOCUMENT_COLOR;
                    pm.resetAdjustmentsToFilterDefault();

                    // Generate initial warped & enhanced preview/thumbnail
                    Bitmap warped = PerspectiveCorrector.warpPerspective(upright, pm.corners, 0);
                    upright.recycle();
                    Bitmap enhanced = ImageEnhancer.applyFilter(warped, pm.filter, pm);
                    warped.recycle();

                    File procFile = ScannerStorage.createProcessedImageFile(this, sessionId);
                    try (FileOutputStream fos = new FileOutputStream(procFile)) {
                        enhanced.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                    }
                    File thumbFile = ScannerStorage.createThumbnailFile(this, sessionId);
                    Bitmap thumb = Bitmap.createScaledBitmap(enhanced, 320,
                            Math.max(1, Math.round(enhanced.getHeight() * 320f / enhanced.getWidth())), true);
                    try (FileOutputStream fos = new FileOutputStream(thumbFile)) {
                        thumb.compress(Bitmap.CompressFormat.JPEG, 78, fos);
                    }
                    thumb.recycle();
                    enhanced.recycle();

                    pm.processedImagePath = procFile.getAbsolutePath();
                    pm.thumbnailPath = thumbFile.getAbsolutePath();
                    imported.add(pm);
                } catch (Exception ignored) {
                }
            }
            if (imported.isEmpty()) {
                progress.dismiss();
                DialogUtils.showError(this, "Import Failed", "No valid images could be decoded.");
                return;
            }
            ScannerStorage.saveDraftSessionSync(this, sessionId, ScannerStorage.defaultScanName(), imported);
            progress.dismiss();

            AppExecutors.main(() -> {
                if (imported.size() == 1) {
                    Intent crop = new Intent(this, ScanCropActivity.class);
                    crop.putExtra(ScanCropActivity.EXTRA_SESSION_ID, sessionId);
                    crop.putExtra(ScanCropActivity.EXTRA_PAGE_ID, imported.get(0).id);
                    startActivity(crop);
                } else {
                    Intent review = new Intent(this, ScanReviewActivity.class);
                    review.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, sessionId);
                    startActivity(review);
                }
            });
        });
    }
}
