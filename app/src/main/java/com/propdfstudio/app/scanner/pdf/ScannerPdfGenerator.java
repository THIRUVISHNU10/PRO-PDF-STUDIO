package com.propdfstudio.app.scanner.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.scanner.models.OcrPageResult;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.models.ScanPdfOptions;
import com.propdfstudio.app.scanner.ocr.OcrEngine;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Generates high-quality PDFs from scanned pages with exact aspect preservation,
 * configurable page size/orientation/margins/quality, and an optional aligned
 * invisible searchable OCR text layer (RenderingMode.NEITHER).
 */
public final class ScannerPdfGenerator {

    public interface ProgressListener {
        void onProgress(String message, int percent);
    }

    public static class GenerationResult {
        public final File outputFile;
        public final int pageCount;
        public final long fileSizeBytes;
        public final boolean ocrApplied;
        public final int totalOcrCharacters;
        public final String ocrCombinedText;

        GenerationResult(File outputFile, int pageCount, long fileSizeBytes,
                         boolean ocrApplied, int totalOcrCharacters, String ocrCombinedText) {
            this.outputFile = outputFile;
            this.pageCount = pageCount;
            this.fileSizeBytes = fileSizeBytes;
            this.ocrApplied = ocrApplied;
            this.totalOcrCharacters = totalOcrCharacters;
            this.ocrCombinedText = ocrCombinedText;
        }
    }

    private ScannerPdfGenerator() {
    }

    public static GenerationResult generate(Context context, List<ScanPageModel> pages,
                                            File outFile, ScanPdfOptions opts,
                                            AtomicBoolean cancelled, ProgressListener listener) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (pages == null || pages.isEmpty()) {
            throw new IOException("No scanned pages to export.");
        }

        StringBuilder allOcrText = new StringBuilder();
        int totalChars = 0;

        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
            PDFont ocrFont = opts.enableOcr ? PdfEngine.loadBestFont(doc) : null;
            int total = pages.size();

            for (int i = 0; i < total; i++) {
                if (cancelled != null && cancelled.get()) {
                    throw new IOException("PDF generation cancelled.");
                }
                ScanPageModel pm = pages.get(i);
                String imgPath = (pm.processedImagePath != null && new File(pm.processedImagePath).exists())
                        ? pm.processedImagePath : pm.originalImagePath;
                if (imgPath == null || !new File(imgPath).exists()) {
                    throw new IOException("Missing image for page " + (i + 1));
                }

                if (listener != null) {
                    listener.onProgress("Processing page " + (i + 1) + " of " + total + "…",
                            (int) ((i * 85.0) / total));
                }

                Bitmap bmp = decodeScaled(new File(imgPath), opts.quality.maxDimensionPx);
                if (bmp == null) {
                    throw new IOException("Could not decode image for page " + (i + 1));
                }
                try {
                    // Run OCR if enabled & not already cached for this page
                    List<OcrPageResult.OcrLine> ocrLines = null;
                    if (opts.enableOcr) {
                        if (listener != null) {
                            listener.onProgress("Recognizing text on page " + (i + 1) + " of " + total + "…",
                                    (int) (((i + 0.35) * 85.0) / total));
                        }
                        if (pm.ocrLinesJson != null && !pm.ocrLinesJson.isEmpty() && pm.ocrText != null) {
                            ocrLines = OcrPageResult.parseLines(pm.ocrLinesJson);
                        } else {
                            try {
                                OcrPageResult res = OcrEngine.recognizeSync(bmp);
                                pm.ocrText = res.fullText;
                                pm.ocrLinesJson = res.toJson();
                                ocrLines = res.lines;
                            } catch (Exception ignored) {
                                // Keep generating page visually even if OCR fails on one blank/blurry page
                            }
                        }
                        if (pm.ocrText != null && !pm.ocrText.trim().isEmpty()) {
                            if (allOcrText.length() > 0) allOcrText.append("\n\n--- Page ").append(i + 1).append(" ---\n");
                            allOcrText.append(pm.ocrText.trim());
                            totalChars += pm.ocrText.trim().length();
                        }
                    }

                    PDRectangle rect = opts.resolvePageRect(bmp.getWidth(), bmp.getHeight());
                    float margin = opts.pageSize == ScanPdfOptions.PageSize.ORIGINAL
                            ? 0f
                            : Math.max(0f, Math.min(opts.marginPt, Math.min(rect.getWidth(), rect.getHeight()) * 0.2f));

                    PDPage page = new PDPage(rect);
                    doc.addPage(page);

                    float availW = Math.max(10f, rect.getWidth() - margin * 2f);
                    float availH = Math.max(10f, rect.getHeight() - margin * 2f);
                    float scale = Math.min(availW / bmp.getWidth(), availH / bmp.getHeight());
                    float drawW = bmp.getWidth() * scale;
                    float drawH = bmp.getHeight() * scale;
                    float drawX = (rect.getWidth() - drawW) / 2f;
                    float drawY = (rect.getHeight() - drawH) / 2f;

                    PDImageXObject pdImg = JPEGFactory.createFromImage(doc, bmp, opts.quality.jpegQuality / 100f);

                    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                        cs.drawImage(pdImg, drawX, drawY, drawW, drawH);

                        // Embed aligned invisible searchable text layer (preserves original appearance!)
                        if (opts.enableOcr && ocrFont != null && ocrLines != null && !ocrLines.isEmpty()) {
                            cs.setRenderingMode(RenderingMode.NEITHER);
                            for (OcrPageResult.OcrLine line : ocrLines) {
                                String safe = PdfEngine.safeText(ocrFont, line.text);
                                if (safe.trim().isEmpty()) continue;
                                float boxW = Math.max(4f, (line.right - line.left) * drawW);
                                float boxH = Math.max(4f, (line.bottom - line.top) * drawH);
                                float x = drawX + line.left * drawW;
                                float y = drawY + drawH - line.bottom * drawH + boxH * 0.12f;

                                float fontSize = Math.max(4f, Math.min(72f, boxH * 0.85f));
                                try {
                                    float measured = ocrFont.getStringWidth(safe) / 1000f * fontSize;
                                    if (measured > 1f) {
                                        float hScale = (boxW / measured) * 100f;
                                        cs.beginText();
                                        cs.setFont(ocrFont, fontSize);
                                        cs.setHorizontalScaling(Math.max(30f, Math.min(250f, hScale)));
                                        cs.newLineAtOffset(x, y);
                                        cs.showText(safe);
                                        cs.endText();
                                    }
                                } catch (Exception ignored) {
                                }
                            }
                            cs.setHorizontalScaling(100f);
                            cs.setRenderingMode(RenderingMode.FILL);
                        }
                    }
                } finally {
                    if (!bmp.isRecycled()) bmp.recycle();
                }
            }

            if (listener != null) listener.onProgress("Saving final PDF…", 94);
            doc.save(outFile);
            if (listener != null) listener.onProgress("Complete", 100);
        }

        return new GenerationResult(outFile, pages.size(), outFile.length(),
                opts.enableOcr, totalChars, allOcrText.toString());
    }

    private static Bitmap decodeScaled(File file, int maxDim) {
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

        int curMax = Math.max(bmp.getWidth(), bmp.getHeight());
        if (curMax > maxDim) {
            float ratio = (float) maxDim / curMax;
            Bitmap scaled = Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(bmp.getWidth() * ratio)),
                    Math.max(1, Math.round(bmp.getHeight() * ratio)), true);
            if (scaled != bmp) bmp.recycle();
            return scaled;
        }
        return bmp;
    }
}
