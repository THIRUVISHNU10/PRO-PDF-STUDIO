package com.propdfstudio.app.scanner.cv;

import android.graphics.Bitmap;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDouble;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi-pass adaptive OpenCV document detection engine.
 * Handles white-on-dark, dark-on-light, colored paper, receipts, books, uneven lighting,
 * shadows, and complex backgrounds using color-channel Canny, morphological background closure,
 * adaptive thresholding, quadrilateral validation, and perimeter edge-gradient scoring.
 */
public final class DocumentDetector {

    public static class DetectionResult {
        public final boolean found;
        public final boolean reliable;
        public final float[] corners; // normalized [0..1] TL(0,1), TR(2,3), BR(4,5), BL(6,7)
        public final float confidence; // 0..1
        public final String instruction;
        public final String warning;

        public DetectionResult(boolean found, boolean reliable, float[] corners,
                               float confidence, String instruction, String warning) {
            this.found = found;
            this.reliable = reliable;
            this.corners = corners != null ? corners : fullFrame();
            this.confidence = confidence;
            this.instruction = instruction;
            this.warning = warning;
        }

        public static float[] fullFrame() {
            return new float[]{0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        }

        public static DetectionResult fallback(String instruction, String warning) {
            return new DetectionResult(false, false, fullFrame(), 0f, instruction, warning);
        }
    }

    /**
     * Temporal stability filter for reliable, non-repeating automatic camera capture.
     */
    public static class StabilityTracker {
        private float[] lastCorners;
        private int stableFrames = 0;
        private long lastCaptureTimeMs = 0;
        private static final int REQUIRED_STABLE_FRAMES = 6;
        private static final float MAX_CORNER_DRIFT = 0.028f;
        private static final float MIN_AUTO_CONFIDENCE = 0.68f;
        private static final long COOLDOWN_MS = 2200L;

        public void reset() {
            lastCorners = null;
            stableFrames = 0;
        }

        public void markCaptured() {
            lastCaptureTimeMs = System.currentTimeMillis();
            reset();
        }

        public boolean updateAndShouldCapture(DetectionResult res) {
            long now = System.currentTimeMillis();
            if (now - lastCaptureTimeMs < COOLDOWN_MS) {
                stableFrames = 0;
                return false;
            }
            if (!res.reliable || res.confidence < MIN_AUTO_CONFIDENCE) {
                lastCorners = null;
                stableFrames = 0;
                return false;
            }
            if (lastCorners == null) {
                lastCorners = res.corners.clone();
                stableFrames = 1;
                return false;
            }
            float maxDelta = 0f;
            for (int i = 0; i < 8; i += 2) {
                float dx = res.corners[i] - lastCorners[i];
                float dy = res.corners[i + 1] - lastCorners[i + 1];
                float d = (float) Math.hypot(dx, dy);
                if (d > maxDelta) maxDelta = d;
            }
            if (maxDelta <= MAX_CORNER_DRIFT) {
                stableFrames++;
                // Smooth EMA tracking
                for (int i = 0; i < 8; i++) {
                    lastCorners[i] = lastCorners[i] * 0.45f + res.corners[i] * 0.55f;
                }
            } else {
                lastCorners = res.corners.clone();
                stableFrames = 1;
            }
            return stableFrames >= REQUIRED_STABLE_FRAMES;
        }

        public float getStabilityProgress() {
            return Math.min(1f, (float) stableFrames / REQUIRED_STABLE_FRAMES);
        }
    }

    private static final int WORK_MAX_DIM = 720;

    private DocumentDetector() {
    }

    public static DetectionResult detect(Bitmap input) {
        if (input == null || input.getWidth() < 32 || input.getHeight() < 32) {
            return DetectionResult.fallback("Unable to read image frame", "Image is too small.");
        }
        if (!OpenCvInit.ensureInitialized()) {
            return DetectionResult.fallback("Manual crop ready",
                    "OpenCV failed to initialize. Please adjust the four corners manually.");
        }

        Mat rgba = new Mat();
        Mat bgr = new Mat();
        Mat scaled = new Mat();
        try {
            Utils.bitmapToMat(input, rgba);
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR);

            int w = bgr.cols();
            int h = bgr.rows();
            double scale = Math.min(1.0, (double) WORK_MAX_DIM / Math.max(w, h));
            if (scale < 1.0) {
                Imgproc.resize(bgr, scaled, new Size(Math.round(w * scale), Math.round(h * scale)), 0, 0, Imgproc.INTER_AREA);
            } else {
                bgr.copyTo(scaled);
            }

            return detectFromBgrMat(scaled);
        } catch (Throwable t) {
            return DetectionResult.fallback("Adjust corners manually",
                    "Automatic detection encountered an issue. Please position corners manually.");
        } finally {
            rgba.release();
            bgr.release();
            scaled.release();
        }
    }

    public static DetectionResult detectFromBgrMat(Mat bgr) {
        int workW = bgr.cols();
        int workH = bgr.rows();
        double frameArea = (double) workW * workH;

        Mat gray = new Mat();
        Mat blurred = new Mat();
        Mat hsv = new Mat();
        Mat gradMag = new Mat();
        List<Mat> hsvChannels = new ArrayList<>();
        List<Mat> bgrChannels = new ArrayList<>();
        try {
            Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
            Imgproc.GaussianBlur(gray, blurred, new Size(5, 5), 0);

            // Measure scene brightness for live guidance
            Scalar meanLum = Core.mean(gray);
            double avgBrightness = meanLum.val[0];

            // Compute gradient magnitude map once for strong edge-support perimeter scoring
            Mat gx = new Mat();
            Mat gy = new Mat();
            Mat absX = new Mat();
            Mat absY = new Mat();
            Imgproc.Sobel(blurred, gx, org.opencv.core.CvType.CV_16S, 1, 0, 3);
            Imgproc.Sobel(blurred, gy, org.opencv.core.CvType.CV_16S, 0, 1, 3);
            Core.convertScaleAbs(gx, absX);
            Core.convertScaleAbs(gy, absY);
            Core.addWeighted(absX, 0.5, absY, 0.5, 0, gradMag);
            gx.release(); gy.release(); absX.release(); absY.release();

            // Build diverse candidate binary edge maps
            List<Mat> edgeMaps = new ArrayList<>();

            // Pass 1: Auto-Canny on CLAHE-enhanced grayscale (white-on-dark, dark-on-light, uneven light)
            CLAHE clahe = Imgproc.createCLAHE(2.0, new Size(8, 8));
            Mat claheGray = new Mat();
            clahe.apply(gray, claheGray);
            Mat claheBlur = new Mat();
            Imgproc.GaussianBlur(claheGray, claheBlur, new Size(5, 5), 0);
            edgeMaps.add(autoCanny(claheBlur, 0.33));
            claheGray.release();
            claheBlur.release();

            // Pass 2: Morphological close background suppression + auto-Canny (removes text clutter!)
            Mat morphKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(9, 9));
            Mat morphed = new Mat();
            Imgproc.morphologyEx(blurred, morphed, Imgproc.MORPH_CLOSE, morphKernel, new Point(-1, -1), 2);
            edgeMaps.add(autoCanny(morphed, 0.38));
            morphed.release();
            morphKernel.release();

            // Pass 3: Adaptive thresholding + dilate (handles shadows & thermal receipts!)
            Mat adapt = new Mat();
            Imgproc.adaptiveThreshold(blurred, adapt, 255, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY_INV, 21, 6);
            Mat dilateK = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(3, 3));
            Imgproc.morphologyEx(adapt, adapt, Imgproc.MORPH_CLOSE, dilateK);
            edgeMaps.add(adapt);
            dilateK.release();

            // Pass 4: HSV Saturation & B/G/R max-edge pass (catches colored paper on neutral desk!)
            Imgproc.cvtColor(bgr, hsv, Imgproc.COLOR_BGR2HSV);
            Core.split(hsv, hsvChannels);
            if (hsvChannels.size() == 3) {
                Mat sBlur = new Mat();
                Imgproc.GaussianBlur(hsvChannels.get(1), sBlur, new Size(5, 5), 0);
                edgeMaps.add(autoCanny(sBlur, 0.35));
                sBlur.release();
            }

            Core.split(bgr, bgrChannels);
            if (bgrChannels.size() == 3) {
                Mat rBlur = new Mat();
                Imgproc.GaussianBlur(bgrChannels.get(2), rBlur, new Size(5, 5), 0);
                edgeMaps.add(autoCanny(rBlur, 0.30));
                rBlur.release();
            }

            // Pass 5: Otsu binary threshold (excels at bright A4 sheets & screens on dark desks!)
            Mat otsu = new Mat();
            Imgproc.threshold(blurred, otsu, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
            Mat otsuClean = new Mat();
            Mat otsuK = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(7, 7));
            Imgproc.morphologyEx(otsu, otsuClean, Imgproc.MORPH_CLOSE, otsuK);
            edgeMaps.add(otsuClean);
            otsu.release();
            otsuK.release();

            // Pass 5b: Inverted Otsu (excels at dark documents on light desks!)
            Mat otsuInv = new Mat();
            Imgproc.threshold(blurred, otsuInv, 0, 255, Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);
            edgeMaps.add(otsuInv);

            // Dilate Canny maps lightly so slightly broken borders form closed loops
            Mat bridgeK = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(5, 5));
            Candidate best = null;
            for (Mat edges : edgeMaps) {
                Mat closed = new Mat();
                Imgproc.dilate(edges, closed, bridgeK);
                Imgproc.morphologyEx(closed, closed, Imgproc.MORPH_CLOSE, bridgeK);

                Candidate c = findBestQuadInEdges(closed, gradMag, workW, workH, frameArea);
                if (c != null && (best == null || c.score > best.score)) {
                    best = c;
                }
                closed.release();
                edges.release();
            }
            bridgeK.release();

            if (best == null) {
                String hint;
                if (avgBrightness < 55) hint = "Improve lighting";
                else hint = "Make sure all four corners are visible";
                return DetectionResult.fallback(hint,
                        "Document boundaries could not be detected reliably. Adjust the four corners manually.");
            }

            // Convert pixel corners to normalized [0..1]
            float[] norm = new float[8];
            boolean touchesEdge = false;
            for (int i = 0; i < 4; i++) {
                float nx = clamp01((float) (best.ordered[i].x / workW));
                float ny = clamp01((float) (best.ordered[i].y / workH));
                norm[i * 2] = nx;
                norm[i * 2 + 1] = ny;
                if (nx < 0.015f || nx > 0.985f || ny < 0.015f || ny > 0.985f) touchesEdge = true;
            }

            float areaRatio = (float) (best.area / frameArea);
            float confidence = Math.max(0f, Math.min(1f, best.score));
            boolean reliable = confidence >= 0.56f && areaRatio >= 0.10f;

            String instruction;
            String warning = null;
            if (avgBrightness < 50) {
                instruction = "Improve lighting";
                warning = "Low lighting detected. Please verify corners carefully.";
            } else if (areaRatio < 0.18f) {
                instruction = "Move closer to the document";
                warning = "Document appears far away. Move closer for sharper text.";
            } else if (touchesEdge && areaRatio < 0.88f) {
                instruction = "Make sure all four corners are visible";
                warning = "One or more corners are close to the frame edge.";
            } else if (confidence >= 0.68f) {
                instruction = "Ready to capture";
            } else if (confidence >= 0.50f) {
                instruction = "Document detected • Hold steady";
            } else {
                instruction = "Hold your device steady";
                warning = "Low confidence detection. Please review or adjust the four corners manually.";
            }

            return new DetectionResult(true, reliable, norm, confidence, instruction, warning);
        } finally {
            gray.release();
            blurred.release();
            hsv.release();
            gradMag.release();
            for (Mat m : hsvChannels) m.release();
            for (Mat m : bgrChannels) m.release();
        }
    }

    private static class Candidate {
        final Point[] ordered;
        final double area;
        final float score;

        Candidate(Point[] ordered, double area, float score) {
            this.ordered = ordered;
            this.area = area;
            this.score = score;
        }
    }

    private static Candidate findBestQuadInEdges(Mat edges, Mat gradMag, int w, int h, double frameArea) {
        List<MatOfPoint> contours = new ArrayList<>();
        Mat hierarchy = new Mat();
        try {
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
            contours.sort((a, b) -> Double.compare(Imgproc.contourArea(b), Imgproc.contourArea(a)));

            Candidate best = null;
            int limit = Math.min(contours.size(), 15);
            double[] epsFactors = new double[]{0.02, 0.032, 0.045};

            for (int i = 0; i < limit; i++) {
                MatOfPoint contour = contours.get(i);
                double area = Imgproc.contourArea(contour);
                if (area < frameArea * 0.08 || area > frameArea * 0.96) continue;

                MatOfPoint2f curve = new MatOfPoint2f(contour.toArray());
                double peri = Imgproc.arcLength(curve, true);

                for (double eps : epsFactors) {
                    MatOfPoint2f approx = new MatOfPoint2f();
                    Imgproc.approxPolyDP(curve, approx, eps * peri, true);
                    Point[] pts = approx.toArray();
                    approx.release();

                    if (pts.length == 4) {
                        Point[] ordered = orderCorners(pts);
                        float score = evaluateQuad(ordered, area, frameArea, gradMag, w, h);
                        if (score > 0.35f && (best == null || score > best.score)) {
                            best = new Candidate(ordered, area, score);
                        }
                        break;
                    }
                }
                curve.release();
            }
            return best;
        } finally {
            hierarchy.release();
            for (MatOfPoint c : contours) c.release();
        }
    }

    private static float evaluateQuad(Point[] q, double area, double frameArea, Mat gradMag, int w, int h) {
        // 1. Convexity check via cross-product sign consistency
        double sign = 0;
        for (int i = 0; i < 4; i++) {
            Point a = q[i];
            Point b = q[(i + 1) % 4];
            Point c = q[(i + 2) % 4];
            double cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x);
            if (Math.abs(cross) < 1e-3) return 0f;
            if (sign == 0) sign = Math.signum(cross);
            else if (Math.signum(cross) != sign) return 0f;
        }

        // 2. Corner angles check (reject needle/collapsed quads)
        double anglePenalty = 0;
        for (int i = 0; i < 4; i++) {
            Point prev = q[(i + 3) % 4];
            Point curr = q[i];
            Point next = q[(i + 1) % 4];
            double ang = cornerAngleDeg(prev, curr, next);
            if (ang < 42 || ang > 142) return 0f;
            anglePenalty += Math.abs(ang - 90.0) / 90.0;
        }
        double angleScore = Math.max(0.0, 1.0 - (anglePenalty / 4.0) * 1.4);

        // 3. Aspect ratio check (handles cards, receipts, A4, legal, landscape sheets)
        double topW = dist(q[0], q[1]);
        double botW = dist(q[3], q[2]);
        double leftH = dist(q[0], q[3]);
        double rightH = dist(q[1], q[2]);
        double avgW = (topW + botW) / 2.0;
        double avgH = (leftH + rightH) / 2.0;
        if (avgW < 30 || avgH < 30) return 0f;
        double aspect = Math.max(avgW / avgH, avgH / avgW);
        if (aspect > 5.5) return 0f;

        // 4. Opposite edge length ratio (perspective consistency)
        double wRatio = Math.min(topW, botW) / Math.max(topW, botW);
        double hRatio = Math.min(leftH, rightH) / Math.max(leftH, rightH);
        double parallelScore = (wRatio + hRatio) / 2.0;
        if (parallelScore < 0.45) return 0f;

        // 5. Area framing score (sweet spot: 25%..85% of frame)
        double ratio = area / frameArea;
        double areaScore;
        if (ratio >= 0.25 && ratio <= 0.85) areaScore = 1.0;
        else if (ratio < 0.25) areaScore = Math.max(0.25, ratio / 0.25);
        else areaScore = Math.max(0.45, (0.98 - ratio) / 0.13);

        // 6. Real edge-gradient support along the 4 perimeter lines
        double edgeSupport = samplePerimeterEdgeSupport(q, gradMag, w, h);

        double total = areaScore * 0.28 + angleScore * 0.24 + parallelScore * 0.18 + edgeSupport * 0.30;
        return (float) Math.max(0.0, Math.min(1.0, total));
    }

    private static double samplePerimeterEdgeSupport(Point[] q, Mat gradMag, int w, int h) {
        int hits = 0;
        int samples = 0;
        int perSide = 16;
        for (int s = 0; s < 4; s++) {
            Point a = q[s];
            Point b = q[(s + 1) % 4];
            for (int k = 1; k < perSide; k++) {
                double t = (double) k / perSide;
                int x = (int) Math.round(a.x + (b.x - a.x) * t);
                int y = (int) Math.round(a.y + (b.y - a.y) * t);
                if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
                // Check small 3x3 neighborhood for edge strength
                double maxG = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        double[] v = gradMag.get(y + dy, x + dx);
                        if (v != null && v[0] > maxG) maxG = v[0];
                    }
                }
                samples++;
                if (maxG >= 22) hits++;
            }
        }
        return samples == 0 ? 0.5 : (double) hits / samples;
    }

    private static Mat autoCanny(Mat singleChannel, double sigma) {
        MatOfDouble mean = new MatOfDouble();
        MatOfDouble std = new MatOfDouble();
        Core.meanStdDev(singleChannel, mean, std);
        double m = mean.toArray()[0];
        double s = std.toArray()[0];
        mean.release();
        std.release();

        double low = Math.max(12.0, (1.0 - sigma) * Math.max(40.0, m - 0.35 * s));
        double high = Math.min(240.0, Math.max(low + 30.0, (1.0 + sigma) * (m + 0.35 * s)));
        Mat out = new Mat();
        Imgproc.Canny(singleChannel, out, low, high);
        return out;
    }

    /**
     * Orders 4 arbitrary points into [TL, TR, BR, BL].
     */
    public static Point[] orderCorners(Point[] pts) {
        Point[] ordered = new Point[4];
        double minSum = Double.MAX_VALUE, maxSum = -Double.MAX_VALUE;
        double minDiff = Double.MAX_VALUE, maxDiff = -Double.MAX_VALUE;
        for (Point p : pts) {
            double sum = p.x + p.y;
            double diff = p.y - p.x;
            if (sum < minSum) {
                minSum = sum;
                ordered[0] = p; // TL
            }
            if (sum > maxSum) {
                maxSum = sum;
                ordered[2] = p; // BR
            }
            if (diff < minDiff) {
                minDiff = diff;
                ordered[1] = p; // TR
            }
            if (diff > maxDiff) {
                maxDiff = diff;
                ordered[3] = p; // BL
            }
        }
        // Fallback safety if degenerate duplicate assignment happened
        for (int i = 0; i < 4; i++) {
            if (ordered[i] == null) ordered[i] = pts[i];
        }
        return ordered;
    }

    private static double cornerAngleDeg(Point a, Point b, Point c) {
        double v1x = a.x - b.x, v1y = a.y - b.y;
        double v2x = c.x - b.x, v2y = c.y - b.y;
        double denom = Math.hypot(v1x, v1y) * Math.hypot(v2x, v2y);
        if (denom < 1e-5) return 0;
        double cos = Math.max(-1.0, Math.min(1.0, (v1x * v2x + v1y * v2y) / denom));
        return Math.toDegrees(Math.acos(cos));
    }

    private static double dist(Point a, Point b) {
        return Math.hypot(b.x - a.x, b.y - a.y);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
