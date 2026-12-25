package com.propdfstudio.app.scanner.activities;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Range;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExposureState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;
import com.propdfstudio.app.R;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.scanner.cv.DocumentDetector;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.utils.ScannerStorage;
import com.propdfstudio.app.scanner.views.DocumentOverlayView;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Live CameraX document scanner with real-time OpenCV 4-corner detection,
 * temporal stability auto-capture, manual shutter, flash modes, camera switching,
 * tap-to-focus, exposure adjustment, and instant gallery fallback.
 */
public class DocumentScanCameraActivity extends AppCompatActivity {
    public static final String EXTRA_SESSION_ID = "extra_session_id";
    public static final String EXTRA_RETAKE_PAGE_ID = "extra_retake_page_id";

    private String sessionId;
    private String retakePageId;

    private PreviewView previewView;
    private DocumentOverlayView overlayView;
    private View flashView;
    private TextView instructionTv;
    private TextView autoToggleBtn;
    private ImageButton flashBtn;
    private MaterialButton doneBtn;
    private SeekBar exposureSeek;

    private ProcessCameraProvider cameraProvider;
    private Camera camera;
    private ImageCapture imageCapture;
    private int lensFacing = CameraSelector.LENS_FACING_BACK;
    private int flashMode = ImageCapture.FLASH_MODE_OFF;
    private boolean autoCaptureEnabled = true;

    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor();
    private final DocumentDetector.StabilityTracker stabilityTracker = new DocumentDetector.StabilityTracker();
    private final AtomicBoolean capturing = new AtomicBoolean(false);
    private volatile long lastAnalyzeMs = 0;

    private final ActivityResultLauncher<String> camPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    startCamera();
                } else {
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("Camera Permission Required")
                            .setMessage("Pro PDF Studio needs camera access to scan documents locally on your device. You can also import photos from Gallery.")
                            .setPositiveButton("Open Settings", (d, w) -> {
                                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", getPackageName(), null));
                                startActivity(i);
                            })
                            .setNegativeButton("Close", (d, w) -> finish())
                            .show();
                }
            });

    private final ActivityResultLauncher<String[]> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) handleGalleryImage(uri);
            });

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_document_scan_camera);

        sessionId = getIntent().getStringExtra(EXTRA_SESSION_ID);
        if (sessionId == null || sessionId.isEmpty()) sessionId = ScannerStorage.newSessionId();
        retakePageId = getIntent().getStringExtra(EXTRA_RETAKE_PAGE_ID);

        previewView = findViewById(R.id.camera_preview);
        overlayView = findViewById(R.id.doc_overlay);
        flashView = findViewById(R.id.capture_flash_view);
        instructionTv = findViewById(R.id.tv_scan_instruction);
        autoToggleBtn = findViewById(R.id.btn_auto_capture_toggle);
        flashBtn = findViewById(R.id.btn_flash_toggle);
        doneBtn = findViewById(R.id.btn_cam_done);
        exposureSeek = findViewById(R.id.seek_exposure);

        findViewById(R.id.btn_cam_close).setOnClickListener(v -> finish());
        findViewById(R.id.btn_shutter).setOnClickListener(v -> captureNow());
        findViewById(R.id.btn_cam_gallery).setOnClickListener(v -> galleryLauncher.launch(new String[]{"image/*"}));
        doneBtn.setOnClickListener(v -> {
            Intent review = new Intent(this, ScanReviewActivity.class);
            review.putExtra(ScanReviewActivity.EXTRA_SESSION_ID, sessionId);
            startActivity(review);
            finish();
        });

        autoToggleBtn.setOnClickListener(v -> {
            autoCaptureEnabled = !autoCaptureEnabled;
            autoToggleBtn.setText(autoCaptureEnabled ? "Auto: ON" : "Auto: OFF");
            stabilityTracker.reset();
        });

        flashBtn.setOnClickListener(v -> cycleFlashMode());
        findViewById(R.id.btn_camera_switch).setOnClickListener(v -> {
            lensFacing = (lensFacing == CameraSelector.LENS_FACING_BACK)
                    ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK;
            stabilityTracker.reset();
            startCamera();
        });

        // Tap-to-focus
        previewView.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP && camera != null) {
                MeteringPoint pt = previewView.getMeteringPointFactory().createPoint(event.getX(), event.getY());
                FocusMeteringAction action = new FocusMeteringAction.Builder(pt).build();
                camera.getCameraControl().startFocusAndMetering(action);
                overlayView.showFocusRing(event.getX(), event.getY());
                return true;
            }
            return true;
        });

        exposureSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || camera == null) return;
                ExposureState es = camera.getCameraInfo().getExposureState();
                if (!es.isExposureCompensationSupported()) return;
                Range<Integer> range = es.getExposureCompensationRange();
                int idx = range.getLower() + Math.round((progress / 100f) * (range.getUpper() - range.getLower()));
                camera.getCameraControl().setExposureCompensationIndex(idx);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            camPermLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        capturing.set(false);
        stabilityTracker.reset();
        refreshPageCount();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        analysisExecutor.shutdown();
    }

    private void refreshPageCount() {
        AppExecutors.io().execute(() -> {
            ScanSessionEntity ent = ProPdfDatabase.getInstance(this).scanSessionDao().findByIdSync(sessionId);
            int count = ent != null ? ent.pageCount : 0;
            AppExecutors.main(() -> doneBtn.setText("Done (" + count + ")"));
        });
    }

    private void cycleFlashMode() {
        if (flashMode == ImageCapture.FLASH_MODE_OFF) {
            flashMode = ImageCapture.FLASH_MODE_ON;
            flashBtn.setImageResource(R.drawable.ic_flash_on);
            Toast.makeText(this, "Flash: ON", Toast.LENGTH_SHORT).show();
        } else if (flashMode == ImageCapture.FLASH_MODE_ON) {
            flashMode = ImageCapture.FLASH_MODE_AUTO;
            flashBtn.setImageResource(R.drawable.ic_flash_on);
            Toast.makeText(this, "Flash: AUTO", Toast.LENGTH_SHORT).show();
        } else {
            flashMode = ImageCapture.FLASH_MODE_OFF;
            flashBtn.setImageResource(R.drawable.ic_flash_off);
            Toast.makeText(this, "Flash: OFF", Toast.LENGTH_SHORT).show();
        }
        if (imageCapture != null) {
            imageCapture.setFlashMode(flashMode);
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setFlashMode(flashMode)
                        .build();

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analysis.setAnalyzer(analysisExecutor, this::analyzeFrame);

                CameraSelector selector = new CameraSelector.Builder().requireLensFacing(lensFacing).build();
                cameraProvider.unbindAll();
                camera = cameraProvider.bindToLifecycle(this, selector, preview, imageCapture, analysis);
            } catch (Exception e) {
                DialogUtils.showError(this, "Camera Unavailable",
                        "Could not start camera preview: " + e.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void analyzeFrame(@NonNull ImageProxy imageProxy) {
        try {
            if (capturing.get()) return;
            long now = System.currentTimeMillis();
            if (now - lastAnalyzeMs < 140L) return; // ~7 fps keeps CPU cool & battery happy
            lastAnalyzeMs = now;

            Bitmap raw = imageProxy.toBitmap();
            int rot = imageProxy.getImageInfo().getRotationDegrees();
            Bitmap upright = PerspectiveCorrector.rotateBitmap(raw, rot);
            if (upright != raw) raw.recycle();

            DocumentDetector.DetectionResult res = DocumentDetector.detect(upright);
            upright.recycle();

            boolean shouldAuto = autoCaptureEnabled && stabilityTracker.updateAndShouldCapture(res);
            float stab = stabilityTracker.getStabilityProgress();

            AppExecutors.main(() -> {
                overlayView.updateDetection(res.found, res.corners, res.confidence, stab);
                instructionTv.setText(res.instruction);
                if (shouldAuto && !capturing.get()) {
                    captureNow();
                }
            });
        } catch (Throwable ignored) {
        } finally {
            imageProxy.close();
        }
    }

    private void captureNow() {
        if (imageCapture == null || !capturing.compareAndSet(false, true)) return;
        stabilityTracker.markCaptured();

        // Crisp visual shutter feedback
        flashView.setAlpha(0.85f);
        flashView.animate().alpha(0f).setDuration(220).start();
        instructionTv.setText("Capturing…");

        File rawFile = FileUtils.createTempFile(this, "cam_raw", "jpg");
        ImageCapture.OutputFileOptions outputOptions = new ImageCapture.OutputFileOptions.Builder(rawFile).build();
        imageCapture.takePicture(outputOptions, AppExecutors.io(), new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onImageSaved(@NonNull ImageCapture.OutputFileResults results) {
                processCapturedFile(rawFile, true);
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                capturing.set(false);
                DialogUtils.showError(DocumentScanCameraActivity.this, "Capture Failed", exception.getMessage());
            }
        });
    }

    private void handleGalleryImage(Uri uri) {
        if (!capturing.compareAndSet(false, true)) return;
        AppExecutors.io().execute(() -> {
            try {
                File tmp = FileUtils.copyUriToTempFile(this, uri, "cam_gal");
                processCapturedFile(tmp, true);
            } catch (Exception e) {
                capturing.set(false);
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void processCapturedFile(File rawFile, boolean deleteRaw) {
        try {
            File origFile = ScannerStorage.createOriginalImageFile(this, sessionId);
            PerspectiveCorrector.normalizeToUprightJpeg(rawFile, origFile, 2400);
            if (deleteRaw) //noinspection ResultOfMethodCallIgnored
                rawFile.delete();

            Bitmap sample = PerspectiveCorrector.decodeUprightSampled(origFile, 1200);
            DocumentDetector.DetectionResult det = sample != null
                    ? DocumentDetector.detect(sample)
                    : DocumentDetector.DetectionResult.fallback("Adjust corners manually", "Unable to analyze frame.");
            if (sample != null) sample.recycle();

            ScanSessionEntity session = ProPdfDatabase.getInstance(this).scanSessionDao().findByIdSync(sessionId);
            List<ScanPageModel> pages = session != null
                    ? ScanPageModel.listFromJson(session.pagesJson)
                    : new java.util.ArrayList<>();

            ScanPageModel target;
            if (retakePageId != null) {
                target = null;
                for (ScanPageModel p : pages) {
                    if (retakePageId.equals(p.id)) {
                        target = p;
                        break;
                    }
                }
                if (target != null) {
                    target.originalImagePath = origFile.getAbsolutePath();
                    target.processedImagePath = null;
                    target.thumbnailPath = null;
                    target.rotationDeg = 0;
                    target.ocrText = null;
                    target.ocrLinesJson = null;
                } else {
                    target = new ScanPageModel(origFile.getAbsolutePath());
                    pages.add(target);
                }
            } else {
                target = new ScanPageModel(origFile.getAbsolutePath());
                pages.add(target);
            }

            target.corners = det.corners.clone();
            target.autoDetected = det.found;
            target.detectionConfidence = det.confidence;
            target.detectionWarning = det.warning;
            target.filter = ScanFilter.DOCUMENT_COLOR;
            target.resetAdjustmentsToFilterDefault();

            String docName = session != null ? session.documentName : ScannerStorage.defaultScanName();
            ScannerStorage.saveDraftSessionSync(this, sessionId, docName, pages);

            final String pageId = target.id;
            AppExecutors.main(() -> {
                Intent crop = new Intent(this, ScanCropActivity.class);
                crop.putExtra(ScanCropActivity.EXTRA_SESSION_ID, sessionId);
                crop.putExtra(ScanCropActivity.EXTRA_PAGE_ID, pageId);
                startActivity(crop);
                if (retakePageId != null) finish();
            });
        } catch (Exception e) {
            capturing.set(false);
            DialogUtils.showError(this, "Processing Error", e.getMessage());
        }
    }
}
