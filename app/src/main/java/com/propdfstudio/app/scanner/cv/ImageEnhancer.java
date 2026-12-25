package com.propdfstudio.app.scanner.cv;

import android.graphics.Bitmap;

import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/**
 * Production OpenCV document enhancement pipeline supporting 10 curated scan filters
 * and 7 fine-tune sliders. Preserves faint text, handwriting, signatures, and natural edges
 * while removing uneven lighting, shadows, and grey paper tint.
 */
public final class ImageEnhancer {
    private ImageEnhancer() {
    }

    public static Bitmap applyFilter(Bitmap source, ScanFilter filter, ScanPageModel params) {
        if (source == null) return null;
        if (!OpenCvInit.ensureInitialized()) {
            return source.copy(Bitmap.Config.ARGB_8888, false);
        }

        int brightness = params != null ? params.brightness : 0;
        int contrast = params != null ? params.contrast : 0;
        int sharpness = params != null ? params.sharpness : 0;
        int saturation = params != null ? params.saturation : 0;
        int noise = params != null ? params.noiseReduction : 0;
        int shadow = params != null ? params.shadowReduction : 0;
        int whitening = params != null ? params.backgroundWhitening : 0;

        Mat rgba = new Mat();
        Mat bgr = new Mat();
        Mat working = new Mat();
        Mat outRgba = new Mat();
        try {
            Utils.bitmapToMat(source, rgba);
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR);

            // Optional light denoising before filtering (preserves strokes/edges via bilateral)
            if (noise > 10 && filter != ScanFilter.ORIGINAL) {
                int d = noise > 60 ? 7 : 5;
                double sigma = 15 + noise * 0.45;
                Imgproc.bilateralFilter(bgr, working, d, sigma, sigma);
            } else {
                bgr.copyTo(working);
            }

            // Apply primary filter preset
            Mat filtered;
            switch (filter) {
                case ORIGINAL:
                    filtered = working.clone();
                    break;
                case ENHANCED_COLOR:
                    filtered = applyEnhancedColor(working);
                    break;
                case DOCUMENT_COLOR:
                    filtered = applyDocumentColor(working, Math.max(30, shadow));
                    break;
                case GRAYSCALE:
                    filtered = applyGrayscale(working, shadow);
                    break;
                case BLACK_AND_WHITE:
                    filtered = applyBlackAndWhite(working, false);
                    break;
                case ADAPTIVE_BW:
                    filtered = applyBlackAndWhite(working, true);
                    break;
                case HIGH_CONTRAST:
                    filtered = applyHighContrast(working);
                    break;
                case RECEIPT_MODE:
                    filtered = applyReceiptMode(working);
                    break;
                case TEXT_CLARITY:
                    filtered = applyTextClarity(working);
                    break;
                case NATURAL:
                default:
                    filtered = applyNatural(working);
                    break;
            }

            // Apply fine-tune adjustments on top of preset (skip heavy ones on pure Original unless user moved sliders)
            if (shadow > 0 && filter != ScanFilter.BLACK_AND_WHITE && filter != ScanFilter.ADAPTIVE_BW
                    && filter != ScanFilter.RECEIPT_MODE && filter != ScanFilter.DOCUMENT_COLOR && filter != ScanFilter.ORIGINAL) {
                Mat shadowFixed = reduceShadowsColor(filtered, shadow * 0.006);
                filtered.release();
                filtered = shadowFixed;
            }

            if (whitening > 0 && filter != ScanFilter.ORIGINAL && filter != ScanFilter.BLACK_AND_WHITE
                    && filter != ScanFilter.ADAPTIVE_BW && filter != ScanFilter.RECEIPT_MODE) {
                whitenBackground(filtered, whitening);
            }

            if (saturation != 0 && filter != ScanFilter.GRAYSCALE && filter != ScanFilter.BLACK_AND_WHITE
                    && filter != ScanFilter.ADAPTIVE_BW && filter != ScanFilter.RECEIPT_MODE) {
                adjustSaturation(filtered, saturation);
            }

            if (brightness != 0 || contrast != 0) {
                double alpha = 1.0 + (contrast / 100.0) * 0.65;
                double beta = brightness * 0.85;
                filtered.convertTo(filtered, -1, alpha, beta);
            }

            if (sharpness > 0 && filter != ScanFilter.ORIGINAL) {
                Mat sharp = unsharpMask(filtered, sharpness / 100.0 * 1.15);
                filtered.release();
                filtered = sharp;
            }

            Imgproc.cvtColor(filtered, outRgba, Imgproc.COLOR_BGR2RGBA);
            filtered.release();
            Bitmap out = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(outRgba, out);
            return out;
        } catch (Throwable t) {
            return source.copy(Bitmap.Config.ARGB_8888, false);
        } finally {
            rgba.release();
            bgr.release();
            working.release();
            outRgba.release();
        }
    }

    private static Mat applyEnhancedColor(Mat bgr) {
        Mat lab = new Mat();
        List<Mat> ch = new ArrayList<>();
        try {
            Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab);
            Core.split(lab, ch);
            CLAHE clahe = Imgproc.createCLAHE(2.0, new Size(8, 8));
            clahe.apply(ch.get(0), ch.get(0));
            Core.merge(ch, lab);
            Mat out = new Mat();
            Imgproc.cvtColor(lab, out, Imgproc.COLOR_Lab2BGR);
            adjustSaturation(out, 18);
            return out;
        } finally {
            lab.release();
            for (Mat m : ch) m.release();
        }
    }

    /**
     * Illumination-normalized color filter: removes shadows & warm/grey paper cast
     * while preserving vivid blue ink, colored stamps, logos, highlights, and signatures.
     */
    private static Mat applyDocumentColor(Mat bgr, int strengthPct) {
        Mat normalized = reduceShadowsColor(bgr, 0.55 + strengthPct * 0.004);
        Mat out = new Mat();
        normalized.convertTo(out, -1, 1.12, 4);
        normalized.release();
        adjustSaturation(out, 12);
        return out;
    }

    private static Mat applyNatural(Mat bgr) {
        Mat soft = reduceShadowsColor(bgr, 0.35);
        soft.convertTo(soft, -1, 1.06, 3);
        return soft;
    }

    private static Mat applyGrayscale(Mat bgr, int shadowStrength) {
        Mat gray = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        if (shadowStrength > 0) {
            Mat norm = normalizeGrayIllumination(gray, 0.45 + shadowStrength * 0.004);
            gray.release();
            gray = norm;
        }
        Mat out = new Mat();
        Imgproc.cvtColor(gray, out, Imgproc.COLOR_GRAY2BGR);
        gray.release();
        return out;
    }

    private static Mat applyBlackAndWhite(Mat bgr, boolean adaptive) {
        Mat gray = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        Mat norm = normalizeGrayIllumination(gray, 0.92);
        gray.release();

        Mat bw = new Mat();
        if (adaptive) {
            int blockSize = Math.max(15, (Math.min(norm.cols(), norm.rows()) / 28) | 1);
            if (blockSize > 51) blockSize = 51;
            Imgproc.adaptiveThreshold(norm, bw, 255, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY, blockSize, 11);
        } else {
            // Soft Otsu-like stretch keeps anti-aliased faint strokes smooth instead of jagged
            Imgproc.threshold(norm, bw, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
        }
        norm.release();
        Mat out = new Mat();
        Imgproc.cvtColor(bw, out, Imgproc.COLOR_GRAY2BGR);
        bw.release();
        return out;
    }

    private static Mat applyHighContrast(Mat bgr) {
        Mat norm = reduceShadowsColor(bgr, 0.72);
        Mat out = new Mat();
        norm.convertTo(out, -1, 1.38, -28);
        norm.release();
        return out;
    }

    /**
     * Tuned for thermal receipts & faded ink: heavy illumination flattening + dark ink boost.
     */
    private static Mat applyReceiptMode(Mat bgr) {
        Mat gray = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        Mat norm = normalizeGrayIllumination(gray, 1.0);
        gray.release();

        // Boost faint ink strokes smoothly without destroying paper background
        norm.convertTo(norm, -1, 1.45, -72);
        Mat out = new Mat();
        Imgproc.cvtColor(norm, out, Imgproc.COLOR_GRAY2BGR);
        norm.release();
        return out;
    }

    private static Mat applyTextClarity(Mat bgr) {
        Mat norm = reduceShadowsColor(bgr, 0.80);
        Mat sharpened = unsharpMask(norm, 0.95);
        norm.release();
        sharpened.convertTo(sharpened, -1, 1.18, -6);
        return sharpened;
    }

    private static Mat reduceShadowsColor(Mat bgr, double blend) {
        List<Mat> channels = new ArrayList<>();
        List<Mat> normChannels = new ArrayList<>();
        Mat out = new Mat();
        try {
            Core.split(bgr, channels);
            for (Mat c : channels) {
                normChannels.add(normalizeGrayIllumination(c, blend));
            }
            Core.merge(normChannels, out);
            return out;
        } finally {
            for (Mat m : channels) m.release();
            for (Mat m : normChannels) m.release();
        }
    }

    /**
     * Divides channel by blurred large-kernel background estimate to flatten uneven lighting & shadows.
     */
    private static Mat normalizeGrayIllumination(Mat gray, double blend) {
        int dim = Math.max(gray.cols(), gray.rows());
        int k = Math.max(25, (dim / 18) | 1);
        if (k > 91) k = 91;

        Mat bg = new Mat();
        Mat dilated = new Mat();
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(k / 3 * 2 + 1, k / 3 * 2 + 1));
        Mat divided = new Mat();
        Mat blended = new Mat();
        try {
            // Downscale background estimation for fast mobile performance
            int dw = Math.max(32, gray.cols() / 4);
            int dh = Math.max(32, gray.rows() / 4);
            Mat small = new Mat();
            Imgproc.resize(gray, small, new Size(dw, dh), 0, 0, Imgproc.INTER_AREA);
            Imgproc.dilate(small, dilated, kernel);
            Imgproc.medianBlur(dilated, bg, Math.max(7, (k / 4) | 1));
            small.release();
            Mat fullBg = new Mat();
            Imgproc.resize(bg, fullBg, gray.size(), 0, 0, Imgproc.INTER_LINEAR);

            Core.divide(gray, fullBg, divided, 250.0, CvType.CV_8U);
            fullBg.release();

            double b = Math.max(0.0, Math.min(1.0, blend));
            Core.addWeighted(divided, b, gray, 1.0 - b, 0.0, blended);
            return blended;
        } finally {
            bg.release();
            dilated.release();
            kernel.release();
            divided.release();
        }
    }

    private static void whitenBackground(Mat bgr, int whiteningPct) {
        // Gentle highlight shoulder pushes off-white paper toward pure white while leaving dark ink alone
        double strength = Math.max(0.0, Math.min(1.0, whiteningPct / 100.0));
        double threshold = 225.0 - strength * 52.0;
        double alpha = 255.0 / Math.max(80.0, threshold);
        Mat boosted = new Mat();
        bgr.convertTo(boosted, -1, alpha, 0);
        // Only apply strongly where pixels are already bright paper (avoids clipping shadows/photos)
        Mat gray = new Mat();
        Mat mask = new Mat();
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY);
        Imgproc.threshold(gray, mask, Math.max(135, 210 - strength * 60), 255, Imgproc.THRESH_BINARY);
        Mat softMask = new Mat();
        Imgproc.GaussianBlur(mask, softMask, new Size(9, 9), 0);
        gray.release();
        mask.release();

        boosted.copyTo(bgr, softMask);
        boosted.release();
        softMask.release();
    }

    private static void adjustSaturation(Mat bgr, int satDelta) {
        Mat hsv = new Mat();
        List<Mat> ch = new ArrayList<>();
        try {
            Imgproc.cvtColor(bgr, hsv, Imgproc.COLOR_BGR2HSV);
            Core.split(hsv, ch);
            double scale = Math.max(0.0, 1.0 + satDelta / 100.0);
            ch.get(1).convertTo(ch.get(1), -1, scale, 0);
            Core.merge(ch, hsv);
            Imgproc.cvtColor(hsv, bgr, Imgproc.COLOR_HSV2BGR);
        } finally {
            hsv.release();
            for (Mat m : ch) m.release();
        }
    }

    private static Mat unsharpMask(Mat bgr, double amount) {
        Mat blur = new Mat();
        Mat out = new Mat();
        try {
            Imgproc.GaussianBlur(bgr, blur, new Size(0, 0), 1.4);
            Core.addWeighted(bgr, 1.0 + amount, blur, -amount, 0.0, out);
            return out;
        } finally {
            blur.release();
        }
    }
}
