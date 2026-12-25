package com.propdfstudio.app.scanner.cv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import androidx.exifinterface.media.ExifInterface;

import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Four-point projective perspective transformation preserving natural document aspect ratio
 * and preventing text stretching. Also normalizes EXIF orientation for camera/gallery captures.
 */
public final class PerspectiveCorrector {
    private PerspectiveCorrector() {
    }

    /**
     * Applies 4-point warp using normalized [0..1] corners ordered TL(0,1), TR(2,3), BR(4,5), BL(6,7).
     */
    public static Bitmap warpPerspective(Bitmap source, float[] normCorners, int rotationDeg) {
        if (source == null) return null;
        int w = source.getWidth();
        int h = source.getHeight();
        if (normCorners == null || normCorners.length != 8) {
            return rotateBitmap(source, rotationDeg);
        }

        // Skip warp if corners are effectively the full image
        boolean isFull = Math.abs(normCorners[0]) < 0.01f && Math.abs(normCorners[1]) < 0.01f
                && Math.abs(normCorners[2] - 1f) < 0.01f && Math.abs(normCorners[3]) < 0.01f
                && Math.abs(normCorners[4] - 1f) < 0.01f && Math.abs(normCorners[5] - 1f) < 0.01f
                && Math.abs(normCorners[6]) < 0.01f && Math.abs(normCorners[7] - 1f) < 0.01f;
        if (isFull || !OpenCvInit.ensureInitialized()) {
            return rotateBitmap(source, rotationDeg);
        }

        Point tl = new Point(clamp(normCorners[0]) * w, clamp(normCorners[1]) * h);
        Point tr = new Point(clamp(normCorners[2]) * w, clamp(normCorners[3]) * h);
        Point br = new Point(clamp(normCorners[4]) * w, clamp(normCorners[5]) * h);
        Point bl = new Point(clamp(normCorners[6]) * w, clamp(normCorners[7]) * h);

        double topW = Math.hypot(tr.x - tl.x, tr.y - tl.y);
        double botW = Math.hypot(br.x - bl.x, br.y - bl.y);
        double leftH = Math.hypot(bl.x - tl.x, bl.y - tl.y);
        double rightH = Math.hypot(br.x - tr.x, br.y - tr.y);

        // Balanced geometric aspect preserving natural proportions against perspective foreshortening
        double outWd = Math.max(topW, botW);
        double outHd = Math.max(leftH, rightH);
        double minDim = Math.min(outWd, outHd);
        if (minDim < 64) {
            return rotateBitmap(source, rotationDeg);
        }

        // Clamp max dimension to keep high sharpness without exhausting device RAM
        double maxSide = 2400.0;
        double scale = Math.min(1.0, maxSide / Math.max(outWd, outHd));
        int dstW = Math.max(64, (int) Math.round(outWd * scale));
        int dstH = Math.max(64, (int) Math.round(outHd * scale));

        Mat srcMat = new Mat();
        Mat dstMat = new Mat();
        Mat transform = null;
        MatOfPoint2f srcPts = new MatOfPoint2f(tl, tr, br, bl);
        MatOfPoint2f dstPts = new MatOfPoint2f(
                new Point(0, 0),
                new Point(dstW - 1, 0),
                new Point(dstW - 1, dstH - 1),
                new Point(0, dstH - 1));
        try {
            Utils.bitmapToMat(source, srcMat);
            transform = Imgproc.getPerspectiveTransform(srcPts, dstPts);
            Imgproc.warpPerspective(srcMat, dstMat, transform, new Size(dstW, dstH),
                    Imgproc.INTER_CUBIC, org.opencv.core.Core.BORDER_REPLICATE);

            Bitmap warped = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(dstMat, warped);
            int rot = ((rotationDeg % 360) + 360) % 360;
            if (rot != 0) {
                Bitmap rotated = rotateBitmap(warped, rot);
                if (rotated != warped) warped.recycle();
                return rotated;
            }
            return warped;
        } catch (Throwable t) {
            return rotateBitmap(source, rotationDeg);
        } finally {
            srcMat.release();
            dstMat.release();
            if (transform != null) transform.release();
            srcPts.release();
            dstPts.release();
        }
    }

    public static Bitmap rotateBitmap(Bitmap src, int degrees) {
        int rot = ((degrees % 360) + 360) % 360;
        if (rot == 0 || src == null) return src;
        Matrix m = new Matrix();
        m.postRotate(rot);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    /**
     * Decodes a camera/gallery image upright (EXIF normalized) within maxDim to keep memory safe.
     */
    public static Bitmap decodeUprightSampled(File file, int maxDim) {
        if (file == null || !file.exists()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int sample = 1;
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) return null;

        int deg = readExifRotation(file);
        if (deg != 0) {
            Bitmap rotated = rotateBitmap(bmp, deg);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        }
        return bmp;
    }

    /**
     * Normalizes an imported photo into an upright JPEG file (EXIF cleared) so coordinates stay exact.
     */
    public static void normalizeToUprightJpeg(File srcFile, File dstFile, int maxDim) throws IOException {
        Bitmap bmp = decodeUprightSampled(srcFile, maxDim);
        if (bmp == null) throw new IOException("Unable to decode image file: " + srcFile.getName());
        try (FileOutputStream fos = new FileOutputStream(dstFile)) {
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
        } finally {
            if (!bmp.isRecycled()) bmp.recycle();
        }
    }

    public static int readExifRotation(File file) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
