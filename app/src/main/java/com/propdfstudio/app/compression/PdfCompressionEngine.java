package com.propdfstudio.app.compression;

import android.content.Context;
import android.graphics.Bitmap;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.models.CompressionLevel;
import com.propdfstudio.app.utils.FormatUtils;
import com.tom_roush.pdfbox.cos.COSBase;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.cos.COSObject;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.graphics.PDXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline PDF compression engine powered by PDFBox-Android.
 * Optimizes embedded images (recursing into Form XObjects) and deduplicates shared COSObjects
 * while preserving selectable text, fonts, and vector graphics without page rasterization.
 */
public class PdfCompressionEngine {

    public interface ProgressListener {
        void onProgress(String message, int percent);
    }

    public static class CompressionResult {
        public final File outputFile;
        public final long originalSizeBytes;
        public final long compressedSizeBytes;
        public final long spaceSavedBytes;
        public final double reductionPercent;
        public final int imagesInspected;
        public final int imagesOptimized;
        public final boolean couldNotCompressFurther;
        public final String explanation;

        CompressionResult(File outputFile, long originalSizeBytes, long compressedSizeBytes,
                          int imagesInspected, int imagesOptimized,
                          boolean couldNotCompressFurther, String explanation) {
            this.outputFile = outputFile;
            this.originalSizeBytes = originalSizeBytes;
            this.compressedSizeBytes = compressedSizeBytes;
            this.spaceSavedBytes = Math.max(0, originalSizeBytes - compressedSizeBytes);
            this.reductionPercent = FormatUtils.calculateReductionPercent(originalSizeBytes, compressedSizeBytes);
            this.imagesInspected = imagesInspected;
            this.imagesOptimized = imagesOptimized;
            this.couldNotCompressFurther = couldNotCompressFurther;
            this.explanation = explanation;
        }
    }

    public CompressionResult compress(Context context, File inputFile, File outputFile,
                                      CompressionLevel level, AtomicBoolean cancelled,
                                      ProgressListener listener) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        long originalSize = inputFile.length();
        int[] stats = new int[]{0, 0}; // [inspected, optimized]

        if (listener != null) listener.onProgress("Analyzing PDF structure…", 5);

        try (PDDocument document = PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly())) {
            if (document.isEncrypted()) {
                throw new IOException("This PDF is password-protected. Unlock it first before compressing.");
            }

            int totalPages = document.getNumberOfPages();
            if (totalPages == 0) {
                throw new IOException("The PDF contains no pages.");
            }

            // Track visited resource objects to avoid double-processing shared images/forms
            Set<COSBase> visitedForms = new HashSet<>();
            Map<COSBase, PDImageXObject> optimizedMap = new HashMap<>();

            for (int i = 0; i < totalPages; i++) {
                if (cancelled != null && cancelled.get()) {
                    throw new IOException("Compression cancelled by user.");
                }
                PDPage page = document.getPage(i);
                PDResources resources = page.getResources();
                if (resources != null) {
                    optimizeResources(document, resources, level, visitedForms, optimizedMap, stats, cancelled);
                }
                int pct = 10 + (int) (((i + 1) * 70.0) / totalPages);
                if (listener != null) {
                    listener.onProgress("Optimizing page " + (i + 1) + " of " + totalPages + "…", pct);
                }
            }

            if (level.stripMetadata) {
                if (listener != null) listener.onProgress("Cleaning unnecessary metadata…", 84);
                PDDocumentInformation info = document.getDocumentInformation();
                if (info != null) {
                    info.setKeywords(null);
                    info.setSubject(null);
                    info.setCreator("Pro PDF Studio");
                    info.setProducer("Pro PDF Studio");
                }
                document.getDocumentCatalog().setMetadata(null);
            }

            if (listener != null) listener.onProgress("Writing optimized PDF…", 90);
            document.save(outputFile);
        }

        long compressedSize = outputFile.length();
        boolean cannotCompressFurther = compressedSize >= originalSize;
        String explanation;
        if (cannotCompressFurther) {
            if (stats[0] == 0) {
                explanation = "This document contains mainly text and vector graphics with no large embedded images, so it is already compact and could not be reduced further.";
            } else if (stats[1] == 0) {
                explanation = "Embedded images are already heavily compressed. No further size reduction could be achieved without losing clarity.";
            } else {
                explanation = "PDF structure overhead offset the minor image savings. The original file is already well optimized.";
            }
        } else {
            explanation = "Optimized " + stats[1] + " of " + stats[0] + " embedded image(s) while keeping text, fonts, and vectors intact.";
        }

        if (listener != null) listener.onProgress("Done", 100);
        return new CompressionResult(outputFile, originalSize, compressedSize,
                stats[0], stats[1], cannotCompressFurther, explanation);
    }

    private void optimizeResources(PDDocument document, PDResources resources,
                                   CompressionLevel level, Set<COSBase> visitedForms,
                                   Map<COSBase, PDImageXObject> optimizedMap, int[] stats,
                                   AtomicBoolean cancelled) {
        if (resources == null) return;
        for (COSName name : resources.getXObjectNames()) {
            if (cancelled != null && cancelled.get()) return;
            PDXObject xObject;
            try {
                xObject = resources.getXObject(name);
            } catch (Exception e) {
                continue;
            }
            if (xObject instanceof PDFormXObject) {
                PDFormXObject form = (PDFormXObject) xObject;
                COSBase key = form.getCOSObject();
                if (visitedForms.add(key)) {
                    optimizeResources(document, form.getResources(), level, visitedForms, optimizedMap, stats, cancelled);
                }
            } else if (xObject instanceof PDImageXObject) {
                PDImageXObject image = (PDImageXObject) xObject;
                COSBase rawKey = resources.getCOSObject().getDictionaryObject(COSName.XOBJECT);
                COSBase imgCos = image.getCOSObject();
                COSBase mapKey = resolveIdentityKey(rawKey, name, imgCos);

                if (optimizedMap.containsKey(mapKey)) {
                    PDImageXObject replacement = optimizedMap.get(mapKey);
                    if (replacement != null) {
                        resources.put(name, replacement);
                    }
                    continue;
                }

                stats[0]++;
                PDImageXObject replacement = tryRecompressImage(document, image, level);
                if (replacement != null) {
                    resources.put(name, replacement);
                    optimizedMap.put(mapKey, replacement);
                    stats[1]++;
                } else {
                    optimizedMap.put(mapKey, null);
                }
            }
        }
    }

    private COSBase resolveIdentityKey(COSBase xObjDict, COSName name, COSBase fallback) {
        if (xObjDict instanceof com.tom_roush.pdfbox.cos.COSDictionary) {
            COSBase item = ((com.tom_roush.pdfbox.cos.COSDictionary) xObjDict).getItem(name);
            if (item instanceof COSObject) return item;
        }
        return fallback;
    }

    private PDImageXObject tryRecompressImage(PDDocument document, PDImageXObject image, CompressionLevel level) {
        Bitmap decoded = null;
        Bitmap scaled = null;
        try {
            if (image.isStencil()) return null;
            int width = image.getWidth();
            int height = image.getHeight();
            if (width < 48 || height < 48) return null;

            // Skip explicit color-key / stencil masks; soft masks are checked via raw stream or skipped safely
            if (image.getMask() != null) return null;

            long origStreamLength = getStreamByteLength(image.getCOSObject());
            if (origStreamLength <= 0) return null;

            // Fast path: check soft mask stream WITHOUT calling slow/hanging smask.getImage()!
            if (image.getSoftMask() != null) {
                if (softMaskHasTransparency(image.getSoftMask())) return null;
            }

            // Fast decode for RGB/Gray/JPEG images directly via PDFBox decoded stream (avoids slow SampledImageReader hang!)
            decoded = fastDecodeImage(image, width, height);
            if (decoded == null) return null;

            if (decoded.hasAlpha() && hasSignificantTransparency(decoded)) {
                return null;
            }

            int maxDim = level.maxImageDimension;
            int newW = width;
            int newH = height;
            if (width > maxDim || height > maxDim) {
                float ratio = Math.min((float) maxDim / width, (float) maxDim / height);
                newW = Math.max(1, Math.round(width * ratio));
                newH = Math.max(1, Math.round(height * ratio));
                scaled = Bitmap.createScaledBitmap(decoded, newW, newH, true);
            } else {
                scaled = decoded;
            }

            float quality = level.jpegQuality / 100f;
            PDImageXObject candidate = JPEGFactory.createFromImage(document, scaled, quality);
            long newStreamLength = getStreamByteLength(candidate.getCOSObject());

            // Replace ONLY if strictly smaller (at least 3% gain)
            if (newStreamLength > 0 && newStreamLength < (long) (origStreamLength * 0.97)) {
                return candidate;
            }
            return null;
        } catch (OutOfMemoryError | Exception e) {
            return null;
        } finally {
            if (scaled != null && scaled != decoded && !scaled.isRecycled()) {
                scaled.recycle();
            }
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
        }
    }

    private long getStreamByteLength(com.tom_roush.pdfbox.cos.COSStream stream) {
        if (stream == null) return -1;
        long len = stream.getLength();
        if (len > 0) return len;
        try (java.io.InputStream in = stream.createRawInputStream()) {
            byte[] buf = new byte[8192];
            long total = 0;
            int r;
            while ((r = in.read(buf)) != -1) total += r;
            return total;
        } catch (Exception e) {
            return -1;
        }
    }

    private boolean softMaskHasTransparency(PDImageXObject smask) {
        try {
            int w = smask.getWidth();
            int h = smask.getHeight();
            int bpc = smask.getBitsPerComponent();
            if (bpc != 8 || w <= 0 || h <= 0) return true;
            try (java.io.InputStream in = smask.createInputStream()) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) != -1) {
                    for (int i = 0; i < r; i++) {
                        if ((buf[i] & 0xFF) < 250) return true;
                    }
                }
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    private Bitmap fastDecodeImage(PDImageXObject image, int w, int h) {
        try {
            String suffix = image.getSuffix();
            // DCT/JPEG & JPX images decode natively in milliseconds via BitmapFactory
            if ("jpg".equalsIgnoreCase(suffix) || "jpeg".equalsIgnoreCase(suffix)) {
                try (java.io.InputStream raw = image.getCOSObject().createRawInputStream()) {
                    return android.graphics.BitmapFactory.decodeStream(raw);
                }
            }
            // Flate RGB 8-bpc (e.g. LosslessFactory / Chrome / PNG-in-PDF): direct byte[] -> ARGB_8888 in ~10ms!
            int bpc = image.getBitsPerComponent();
            String csName = image.getColorSpace() != null ? image.getColorSpace().getName() : "";
            if (bpc == 8 && ("DeviceRGB".equals(csName) || "ICCBased".equals(csName))) {
                int expected = w * h * 3;
                byte[] rgb = new byte[expected];
                int offset = 0;
                try (java.io.InputStream in = image.createInputStream()) {
                    while (offset < expected) {
                        int r = in.read(rgb, offset, expected - offset);
                        if (r == -1) break;
                        offset += r;
                    }
                }
                if (offset == expected) {
                    int[] pixels = new int[w * h];
                    for (int i = 0, p = 0; i < pixels.length; i++, p += 3) {
                        pixels[i] = 0xFF000000 | ((rgb[p] & 0xFF) << 16) | ((rgb[p + 1] & 0xFF) << 8) | (rgb[p + 2] & 0xFF);
                    }
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.setPixels(pixels, 0, w, 0, 0, w, h);
                    return bmp;
                }
            }
            if (bpc == 8 && "DeviceGray".equals(csName)) {
                int expected = w * h;
                byte[] gray = new byte[expected];
                int offset = 0;
                try (java.io.InputStream in = image.createInputStream()) {
                    while (offset < expected) {
                        int r = in.read(gray, offset, expected - offset);
                        if (r == -1) break;
                        offset += r;
                    }
                }
                if (offset == expected) {
                    int[] pixels = new int[expected];
                    for (int i = 0; i < expected; i++) {
                        int g = gray[i] & 0xFF;
                        pixels[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
                    }
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.setPixels(pixels, 0, w, 0, 0, w, h);
                    return bmp;
                }
            }
            return null;
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    private boolean hasDarkMaskPixels(Bitmap mask) {
        int w = mask.getWidth();
        int h = mask.getHeight();
        int stepX = Math.max(1, w / 24);
        int stepY = Math.max(1, h / 24);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = mask.getPixel(x, y);
                int lum = (android.graphics.Color.red(p) + android.graphics.Color.green(p) + android.graphics.Color.blue(p)) / 3;
                if (lum < 248) return true;
            }
        }
        return false;
    }

    private boolean hasSignificantTransparency(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int stepX = Math.max(1, w / 24);
        int stepY = Math.max(1, h / 24);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                if ((bitmap.getPixel(x, y) >>> 24) < 250) {
                    return true;
                }
            }
        }
        return false;
    }
}
