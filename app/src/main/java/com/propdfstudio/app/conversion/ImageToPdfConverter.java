package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import androidx.exifinterface.media.ExifInterface;

import com.propdfstudio.app.ProPdfApp;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Converts JPG, JPEG, PNG, WEBP, and BMP images into PDF with EXIF orientation support,
 * memory-safe downsampling, configurable page sizes, orientations, and margins.
 */
public final class ImageToPdfConverter {
    private static final int MAX_IMAGE_DIM = 2400;

    private ImageToPdfConverter() {
    }

    public static void convertImages(Context context, List<File> imageFiles, File outFile,
                                     ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
            for (File imgFile : imageFiles) {
                addImagePage(doc, imgFile, opts);
            }
            if (doc.getNumberOfPages() == 0) {
                throw new IOException("No valid images could be decoded.");
            }
            doc.save(outFile);
        }
    }

    public static void addImagePage(PDDocument doc, File imgFile, ConversionOptions opts) throws IOException {
        Bitmap bmp = decodeSampledWithExif(imgFile, MAX_IMAGE_DIM);
        if (bmp == null) {
            throw new IOException("Failed to decode image: " + imgFile.getName());
        }
        try {
            // Convert image pixels into reasonable point dimensions for ORIGINAL mode
            float imgPtW = bmp.getWidth() * 0.75f;
            float imgPtH = bmp.getHeight() * 0.75f;
            PDRectangle rect = opts.resolvePageRect(imgPtW, imgPtH);
            float margin = opts.pageSize == ConversionOptions.PageSize.ORIGINAL
                    ? 0f
                    : Math.max(0f, Math.min(opts.marginPt, Math.min(rect.getWidth(), rect.getHeight()) * 0.25f));

            PDPage page = new PDPage(rect);
            doc.addPage(page);

            float availW = Math.max(10f, rect.getWidth() - margin * 2f);
            float availH = Math.max(10f, rect.getHeight() - margin * 2f);
            float scale = Math.min(availW / bmp.getWidth(), availH / bmp.getHeight());
            float drawW = bmp.getWidth() * scale;
            float drawH = bmp.getHeight() * scale;
            float x = (rect.getWidth() - drawW) / 2f;
            float y = (rect.getHeight() - drawH) / 2f;

            boolean isPng = imgFile.getName().toLowerCase().endsWith(".png") && bmp.hasAlpha();
            PDImageXObject pdImg = isPng
                    ? LosslessFactory.createFromImage(doc, bmp)
                    : JPEGFactory.createFromImage(doc, bmp, 0.88f);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(pdImg, x, y, drawW, drawH);
            }
        } finally {
            if (!bmp.isRecycled()) bmp.recycle();
        }
    }

    public static Bitmap decodeSampledWithExif(File file, int maxDim) {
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

        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int deg = 0;
            if (orient == ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) bmp.recycle();
                return rotated;
            }
        } catch (Exception ignored) {
        }
        return bmp;
    }
}
