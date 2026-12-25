package com.propdfstudio.app.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PointF;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.models.AnnotationItem;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.models.PageRange;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.tom_roush.pdfbox.cos.COSArray;
import com.tom_roush.pdfbox.cos.COSDictionary;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Core offline PDF manipulation engine powered by PDFBox-Android 2.0.27.0.
 */
public final class PdfEngine {

    public interface ProgressCallback {
        void onProgress(String message, int percent);
    }

    public static class PdfInfo {
        public final boolean valid;
        public final boolean encrypted;
        public final int pageCount;
        public final long fileSizeBytes;
        public final String title;
        public final String author;
        public final String error;

        public PdfInfo(boolean valid, boolean encrypted, int pageCount, long fileSizeBytes,
                       String title, String author, String error) {
            this.valid = valid;
            this.encrypted = encrypted;
            this.pageCount = pageCount;
            this.fileSizeBytes = fileSizeBytes;
            this.title = title;
            this.author = author;
            this.error = error;
        }
    }

    public static class SearchHit {
        public final int pageIndex; // 0-based
        public final int matchCount;
        public final String snippet;

        public SearchHit(int pageIndex, int matchCount, String snippet) {
            this.pageIndex = pageIndex;
            this.matchCount = matchCount;
            this.snippet = snippet;
        }
    }

    public static class WatermarkOptions {
        public boolean isImage = false;
        public String text = "CONFIDENTIAL";
        public File imageFile;
        public float fontSize = 42f;
        public int color = Color.parseColor("#64748B");
        public float opacity = 0.28f; // 0.05..1.0
        public float rotationDeg = -35f;
        public int position = 4; // 0..8 grid (4=center), 9=tile/repeat
        public float imageScaleFraction = 0.35f; // fraction of page width
        public Set<Integer> targetPages; // 0-based, null = all pages
    }

    public static class PageNumberOptions {
        public int startNumber = 1;
        public int position = 7; // 0=TL,1=TC,2=TR,6=BL,7=BC,8=BR
        public float fontSize = 11f;
        public int color = Color.parseColor("#172033");
        public String format = "Page {n} of {t}"; // {n}=number, {t}=total
        public float marginPt = 28f;
        public boolean skipFirstPage = false;
    }

    public static class SignaturePlacement {
        public File signaturePng;
        public Set<Integer> targetPages; // 0-based
        public float normLeft;   // 0..1 displayed top-left origin
        public float normTop;
        public float normWidth;
        public float normHeight;
    }

    private PdfEngine() {
    }

    public static PdfInfo inspectPdf(Context context, File file, String password) {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (file == null || !file.exists() || file.length() == 0) {
            return new PdfInfo(false, false, 0, 0, null, null, "File is empty or does not exist.");
        }
        try (PDDocument doc = (password == null || password.isEmpty())
                ? PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                : PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())) {
            int pages = doc.getNumberOfPages();
            String title = doc.getDocumentInformation() != null ? doc.getDocumentInformation().getTitle() : null;
            String author = doc.getDocumentInformation() != null ? doc.getDocumentInformation().getAuthor() : null;
            return new PdfInfo(true, false, pages, file.length(), title, author, null);
        } catch (InvalidPasswordException e) {
            return new PdfInfo(false, true, 0, file.length(), null, null, "This PDF is password-protected.");
        } catch (IOException | RuntimeException e) {
            return new PdfInfo(false, false, 0, file.length(), null, null,
                    "Unable to open PDF. The file may be corrupted or unsupported.");
        }
    }

    public static int getPageCount(Context context, File file, String password) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = (password == null || password.isEmpty())
                ? PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                : PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())) {
            return doc.getNumberOfPages();
        }
    }

    public static float[] getPageDisplaySizePt(Context context, File file, int pageIndex) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())) {
            if (pageIndex < 0 || pageIndex >= doc.getNumberOfPages()) {
                return new float[]{595.28f, 841.89f};
            }
            PDPage page = doc.getPage(pageIndex);
            PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
            int rot = normalizeRotation(page.getRotation());
            if (rot == 90 || rot == 270) {
                return new float[]{box.getHeight(), box.getWidth()};
            }
            return new float[]{box.getWidth(), box.getHeight()};
        }
    }

    /**
     * Builds a fresh PDF from a list of PageModel session entries.
     * Supports independent duplicates, blank pages, per-page rotation, and per-page crop.
     * Never modifies any source PDF.
     */
    public static void buildFromPageModels(Context context, List<PageModel> pages, File outFile,
                                           String password, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (pages == null || pages.isEmpty()) {
            throw new IOException("Cannot export an empty PDF. Please keep at least one page.");
        }

        Map<String, PDDocument> openSources = new HashMap<>();
        try (PDDocument destDoc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                PageModel pm = pages.get(i);
                if (pm.isBlank) {
                    float w = pm.blankWidthPt > 0 ? pm.blankWidthPt : PDRectangle.A4.getWidth();
                    float h = pm.blankHeightPt > 0 ? pm.blankHeightPt : PDRectangle.A4.getHeight();
                    PDPage blank = new PDPage(new PDRectangle(w, h));
                    blank.setRotation(normalizeRotation(pm.rotationOffset));
                    destDoc.addPage(blank);
                } else {
                    PDDocument srcDoc = openSources.get(pm.sourceFilePath);
                    if (srcDoc == null) {
                        File srcFile = new File(pm.sourceFilePath);
                        if (!srcFile.exists()) {
                            throw new IOException("Source PDF file is no longer available.");
                        }
                        srcDoc = (password == null || password.isEmpty())
                                ? PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly())
                                : PDDocument.load(srcFile, password, MemoryUsageSetting.setupTempFileOnly());
                        openSources.put(pm.sourceFilePath, srcDoc);
                    }
                    if (pm.sourcePageIndex < 0 || pm.sourcePageIndex >= srcDoc.getNumberOfPages()) {
                        continue;
                    }
                    PDPage srcPage = srcDoc.getPage(pm.sourcePageIndex);
                    // Fresh shallow COSDictionary copy guarantees independent rotation/crop per duplicate
                    COSDictionary clonedDict = new COSDictionary(srcPage.getCOSObject());
                    clonedDict.removeItem(COSName.PARENT);
                    PDPage independentPage = new PDPage(clonedDict);
                    PDPage imported = destDoc.importPage(independentPage);

                    int baseRot = normalizeRotation(srcPage.getRotation());
                    imported.setRotation(normalizeRotation(baseRot + pm.rotationOffset));

                    // Copy boxes cleanly so duplicated pages never share mutable PDRectangle arrays
                    PDRectangle srcMedia = srcPage.getMediaBox();
                    if (srcMedia != null) {
                        imported.setMediaBox(new PDRectangle(srcMedia.getLowerLeftX(), srcMedia.getLowerLeftY(),
                                srcMedia.getWidth(), srcMedia.getHeight()));
                    }
                    PDRectangle srcCrop = srcPage.getCropBox();
                    if (srcCrop != null) {
                        imported.setCropBox(new PDRectangle(srcCrop.getLowerLeftX(), srcCrop.getLowerLeftY(),
                                srcCrop.getWidth(), srcCrop.getHeight()));
                    }

                    if (pm.hasCrop()) {
                        applyCropInsetsToPage(imported, pm.cropLeft, pm.cropTop, pm.cropRight, pm.cropBottom);
                    }
                }
                if (cb != null) {
                    cb.onProgress("Building page " + (i + 1) + " of " + total + "…",
                            5 + (int) (((i + 1) * 80.0) / total));
                }
            }
            if (destDoc.getNumberOfPages() == 0) {
                throw new IOException("Cannot export an empty PDF.");
            }
            if (cb != null) cb.onProgress("Saving PDF…", 92);
            destDoc.save(outFile);
            if (cb != null) cb.onProgress("Complete", 100);
        } finally {
            for (PDDocument d : openSources.values()) {
                try {
                    d.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * Merges two or more PDF files preserving original text, fonts, images, vector graphics, and links.
     */
    public static void mergePdfs(Context context, List<File> inputs, File outFile, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (inputs == null || inputs.size() < 2) {
            throw new IOException("Select at least two PDF files to merge.");
        }
        if (cb != null) cb.onProgress("Preparing merge…", 5);
        PDFMergerUtility merger = new PDFMergerUtility();
        merger.setDestinationFileName(outFile.getAbsolutePath());
        for (int i = 0; i < inputs.size(); i++) {
            File f = inputs.get(i);
            if (!f.exists()) throw new IOException("Missing file: " + f.getName());
            merger.addSource(f);
            if (cb != null) {
                cb.onProgress("Queued " + f.getName() + " (" + (i + 1) + "/" + inputs.size() + ")",
                        5 + (int) (((i + 1) * 35.0) / inputs.size()));
            }
        }
        if (cb != null) cb.onProgress("Merging documents…", 55);
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly());
        if (cb != null) cb.onProgress("Merge complete", 100);
    }

    public static List<File> splitIndividualPages(Context context, File src, File outDir, String baseName,
                                                  AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (!outDir.exists()) outDir.mkdirs();
        List<File> outputs = new ArrayList<>();
        String cleanBase = FileUtils.sanitizeFileName(FormatUtils.stripExtension(baseName));
        try (PDDocument srcDoc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            int total = srcDoc.getNumberOfPages();
            if (total == 0) throw new IOException("Document contains no pages.");
            for (int i = 0; i < total; i++) {
                if (cancelled != null && cancelled.get()) {
                    throw new IOException("Split cancelled.");
                }
                File target = new File(outDir, cleanBase + "_page_" + (i + 1) + ".pdf");
                try (PDDocument single = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
                    single.importPage(srcDoc.getPage(i));
                    single.save(target);
                }
                outputs.add(target);
                if (cb != null) {
                    cb.onProgress("Created page " + (i + 1) + " of " + total,
                            (int) (((i + 1) * 100.0) / total));
                }
            }
        }
        return outputs;
    }

    public static List<File> splitByRanges(Context context, File src, List<PageRange> ranges,
                                           File outDir, String baseName,
                                           AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (ranges == null || ranges.isEmpty()) {
            throw new IOException("No valid page ranges provided.");
        }
        if (!outDir.exists()) outDir.mkdirs();
        List<File> outputs = new ArrayList<>();
        String cleanBase = FileUtils.sanitizeFileName(FormatUtils.stripExtension(baseName));
        try (PDDocument srcDoc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            int total = srcDoc.getNumberOfPages();
            for (int rIdx = 0; rIdx < ranges.size(); rIdx++) {
                if (cancelled != null && cancelled.get()) {
                    throw new IOException("Split cancelled.");
                }
                PageRange r = ranges.get(rIdx);
                String label = r.startPage == r.endPage
                        ? ("p" + r.startPage)
                        : ("p" + r.startPage + "-" + r.endPage);
                File target = new File(outDir, cleanBase + "_" + label + ".pdf");
                try (PDDocument chunk = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
                    for (int p = r.startPage; p <= r.endPage; p++) {
                        if (p >= 1 && p <= total) {
                            chunk.importPage(srcDoc.getPage(p - 1));
                        }
                    }
                    if (chunk.getNumberOfPages() > 0) {
                        chunk.save(target);
                        outputs.add(target);
                    }
                }
                if (cb != null) {
                    cb.onProgress("Created range " + r + " (" + (rIdx + 1) + "/" + ranges.size() + ")",
                            (int) (((rIdx + 1) * 100.0) / ranges.size()));
                }
            }
        }
        return outputs;
    }

    public static void extractPages(Context context, File src, List<Integer> zeroBasedIndices,
                                    File outFile, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (zeroBasedIndices == null || zeroBasedIndices.isEmpty()) {
            throw new IOException("Select at least one page to extract.");
        }
        try (PDDocument srcDoc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly());
             PDDocument outDoc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {
            int total = srcDoc.getNumberOfPages();
            for (int i = 0; i < zeroBasedIndices.size(); i++) {
                int idx = zeroBasedIndices.get(i);
                if (idx >= 0 && idx < total) {
                    outDoc.importPage(srcDoc.getPage(idx));
                }
                if (cb != null) {
                    cb.onProgress("Extracting page " + (i + 1) + " of " + zeroBasedIndices.size(),
                            (int) (((i + 1) * 90.0) / zeroBasedIndices.size()));
                }
            }
            if (outDoc.getNumberOfPages() == 0) {
                throw new IOException("None of the selected pages exist in the PDF.");
            }
            outDoc.save(outFile);
            if (cb != null) cb.onProgress("Done", 100);
        }
    }

    public static List<SearchHit> searchTextInPdf(Context context, File src, String query, String password) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        List<SearchHit> hits = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return hits;
        String needle = query.trim().toLowerCase(Locale.ROOT);
        try (PDDocument doc = (password == null || password.isEmpty())
                ? PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())
                : PDDocument.load(src, password, MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper stripper = new PDFTextStripper();
            int total = doc.getNumberOfPages();
            for (int p = 1; p <= total; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String text = stripper.getText(doc);
                if (text == null || text.isEmpty()) continue;
                String lower = text.toLowerCase(Locale.ROOT);
                int idx = lower.indexOf(needle);
                if (idx >= 0) {
                    int count = 0;
                    int pos = idx;
                    while (pos >= 0) {
                        count++;
                        pos = lower.indexOf(needle, pos + needle.length());
                    }
                    int start = Math.max(0, idx - 32);
                    int end = Math.min(text.length(), idx + needle.length() + 48);
                    String snippet = text.substring(start, end).replaceAll("\\s+", " ").trim();
                    if (start > 0) snippet = "…" + snippet;
                    if (end < text.length()) snippet = snippet + "…";
                    hits.add(new SearchHit(p - 1, count, snippet));
                }
            }
        }
        return hits;
    }

    public static List<File> exportPagesToImages(Context context, File src, List<Integer> zeroBasedIndices,
                                                 String format, int dpi, File outDir, String baseName,
                                                 AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        if (!outDir.exists()) outDir.mkdirs();
        List<File> outputs = new ArrayList<>();
        boolean isPng = "PNG".equalsIgnoreCase(format);
        String ext = isPng ? ".png" : ".jpg";
        Bitmap.CompressFormat cf = isPng ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
        int quality = isPng ? 100 : 92;
        String cleanBase = FileUtils.sanitizeFileName(FormatUtils.stripExtension(baseName));

        PdfThumbnailLoader loader = PdfThumbnailLoader.getInstance();
        // PDF page width is typically ~8.27 inches (A4); convert DPI cleanly
        int targetWidthPx = Math.max(720, Math.min(2600, Math.round(dpi * 8.27f)));

        for (int i = 0; i < zeroBasedIndices.size(); i++) {
            if (cancelled != null && cancelled.get()) throw new IOException("Export cancelled.");
            int pageIdx = zeroBasedIndices.get(i);
            Bitmap bmp = loader.renderPage(src.getAbsolutePath(), pageIdx, targetWidthPx, 0);
            if (bmp == null) continue;
            File out = new File(outDir, cleanBase + "_page_" + (pageIdx + 1) + ext);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                bmp.compress(cf, quality, fos);
            } finally {
                if (!bmp.isRecycled()) bmp.recycle();
            }
            outputs.add(out);
            if (cb != null) {
                cb.onProgress("Exported page " + (pageIdx + 1) + " (" + (i + 1) + "/" + zeroBasedIndices.size() + ")",
                        (int) (((i + 1) * 100.0) / zeroBasedIndices.size()));
            }
        }
        return outputs;
    }

    public static void applyWatermark(Context context, File src, File outFile,
                                      WatermarkOptions opts, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            PDFont font = opts.isImage ? null : loadBestFont(doc);
            PDImageXObject wmImage = null;
            if (opts.isImage && opts.imageFile != null && opts.imageFile.exists()) {
                Bitmap bmp = BitmapFactory.decodeFile(opts.imageFile.getAbsolutePath());
                if (bmp == null) throw new IOException("Could not decode watermark image.");
                wmImage = LosslessFactory.createFromImage(doc, bmp);
                bmp.recycle();
            }

            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(Math.max(0.05f, Math.min(1f, opts.opacity)));
            gs.setStrokingAlphaConstant(Math.max(0.05f, Math.min(1f, opts.opacity)));

            int total = doc.getNumberOfPages();
            int r = Color.red(opts.color);
            int g = Color.green(opts.color);
            int b = Color.blue(opts.color);

            for (int i = 0; i < total; i++) {
                if (opts.targetPages != null && !opts.targetPages.contains(i)) continue;
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                int rot = normalizeRotation(page.getRotation());
                float dispW = (rot == 90 || rot == 270) ? box.getHeight() : box.getWidth();
                float dispH = (rot == 90 || rot == 270) ? box.getWidth() : box.getHeight();

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setGraphicsStateParameters(gs);
                    // Transform into upright display coordinate space (origin bottom-left)
                    applyDisplayTransform(cs, box, rot);

                    double rad = Math.toRadians(opts.rotationDeg);
                    if (opts.isImage && wmImage != null) {
                        float drawW = dispW * Math.max(0.08f, Math.min(0.95f, opts.imageScaleFraction));
                        float aspect = (float) wmImage.getHeight() / Math.max(1, wmImage.getWidth());
                        float drawH = drawW * aspect;
                        if (opts.position == 9) {
                            int cols = 3, rows = 4;
                            for (int rr = 0; rr < rows; rr++) {
                                for (int cc = 0; cc < cols; cc++) {
                                    float cx = (cc + 0.5f) * (dispW / cols);
                                    float cy = (rr + 0.5f) * (dispH / rows);
                                    drawRotatedImage(cs, wmImage, cx, cy, drawW * 0.6f, drawH * 0.6f, rad);
                                }
                            }
                        } else {
                            float[] anchor = computeAnchor(opts.position, dispW, dispH, 36f);
                            drawRotatedImage(cs, wmImage, anchor[0], anchor[1], drawW, drawH, rad);
                        }
                    } else if (font != null && opts.text != null && !opts.text.trim().isEmpty()) {
                        String safe = safeText(font, opts.text.trim());
                        cs.setNonStrokingColor(r, g, b);
                        cs.setFont(font, opts.fontSize);
                        float textW = font.getStringWidth(safe) / 1000f * opts.fontSize;
                        float textH = opts.fontSize * 0.72f;
                        if (opts.position == 9) {
                            float stepX = Math.max(textW + 60f, dispW / 3f);
                            float stepY = Math.max(opts.fontSize * 3.5f, dispH / 5f);
                            for (float y = stepY * 0.5f; y < dispH; y += stepY) {
                                for (float x = stepX * 0.4f; x < dispW; x += stepX) {
                                    drawRotatedText(cs, font, opts.fontSize, safe, x, y, textW, textH, rad);
                                }
                            }
                        } else {
                            float[] anchor = computeAnchor(opts.position, dispW, dispH, 48f);
                            drawRotatedText(cs, font, opts.fontSize, safe, anchor[0], anchor[1], textW, textH, rad);
                        }
                    }
                }
                if (cb != null) {
                    cb.onProgress("Watermarking page " + (i + 1) + " of " + total,
                            (int) (((i + 1) * 90.0) / total));
                }
            }
            doc.save(outFile);
            if (cb != null) cb.onProgress("Done", 100);
        }
    }

    public static void applyPageNumbers(Context context, File src, File outFile,
                                        PageNumberOptions opts, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            PDFont font = loadBestFont(doc);
            int total = doc.getNumberOfPages();
            int r = Color.red(opts.color);
            int g = Color.green(opts.color);
            int b = Color.blue(opts.color);
            String template = (opts.format == null || opts.format.trim().isEmpty()) ? "{n}" : opts.format;

            for (int i = 0; i < total; i++) {
                if (opts.skipFirstPage && i == 0) continue;
                int displayNum = opts.startNumber + i - (opts.skipFirstPage ? 1 : 0);
                int displayTotal = opts.startNumber + total - 1 - (opts.skipFirstPage ? 1 : 0);
                String label = safeText(font, template
                        .replace("{n}", String.valueOf(displayNum))
                        .replace("{t}", String.valueOf(displayTotal)));

                PDPage page = doc.getPage(i);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                int rot = normalizeRotation(page.getRotation());
                float dispW = (rot == 90 || rot == 270) ? box.getHeight() : box.getWidth();
                float dispH = (rot == 90 || rot == 270) ? box.getWidth() : box.getHeight();
                float textW = font.getStringWidth(label) / 1000f * opts.fontSize;

                float x, y;
                int col = opts.position % 3;
                int row = opts.position / 3;
                if (col == 0) x = opts.marginPt;
                else if (col == 2) x = dispW - opts.marginPt - textW;
                else x = (dispW - textW) / 2f;

                if (row == 0) y = dispH - opts.marginPt - opts.fontSize * 0.7f;
                else y = opts.marginPt;

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    applyDisplayTransform(cs, box, rot);
                    cs.setNonStrokingColor(r, g, b);
                    cs.beginText();
                    cs.setFont(font, opts.fontSize);
                    cs.newLineAtOffset(x, y);
                    cs.showText(label);
                    cs.endText();
                }
                if (cb != null) {
                    cb.onProgress("Numbering page " + (i + 1) + " of " + total,
                            (int) (((i + 1) * 90.0) / total));
                }
            }
            doc.save(outFile);
            if (cb != null) cb.onProgress("Done", 100);
        }
    }

    public static void protectPdf(Context context, File src, File outFile,
                                  String userPassword, String ownerPassword,
                                  boolean allowPrint, boolean allowCopy, boolean allowModify,
                                  boolean useAes256) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (userPassword == null || userPassword.isEmpty()) {
            throw new IOException("Please enter a user password to protect this PDF.");
        }
        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            AccessPermission ap = new AccessPermission();
            ap.setCanPrint(allowPrint);
            ap.setCanPrintDegraded(allowPrint);
            ap.setCanExtractContent(allowCopy);
            ap.setCanExtractForAccessibility(true);
            ap.setCanModify(allowModify);
            ap.setCanModifyAnnotations(allowModify);
            ap.setCanFillInForm(allowModify);
            ap.setCanAssembleDocument(allowModify);

            String owner = (ownerPassword == null || ownerPassword.isEmpty()) ? userPassword : ownerPassword;
            StandardProtectionPolicy policy = new StandardProtectionPolicy(owner, userPassword, ap);
            policy.setEncryptionKeyLength(useAes256 ? 256 : 128);
            policy.setPreferAES(true);
            doc.protect(policy);
            doc.save(outFile);
        }
    }

    public static void unlockPdf(Context context, File src, String currentPassword, File outFile) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new IOException("Please enter the current password to unlock this PDF.");
        }
        try (PDDocument doc = PDDocument.load(src, currentPassword, MemoryUsageSetting.setupTempFileOnly())) {
            doc.setAllSecurityToBeRemoved(true);
            doc.save(outFile);
        } catch (InvalidPasswordException e) {
            throw new IOException("Incorrect password. Please double-check the password and try again.");
        }
    }

    public static void applySignature(Context context, File src, File outFile,
                                      SignaturePlacement placement, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (placement == null || placement.signaturePng == null || !placement.signaturePng.exists()) {
            throw new IOException("No signature image provided.");
        }
        Bitmap sigBmp = BitmapFactory.decodeFile(placement.signaturePng.getAbsolutePath());
        if (sigBmp == null) throw new IOException("Could not read drawn signature.");

        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            PDImageXObject sigImg = LosslessFactory.createFromImage(doc, sigBmp);
            int total = doc.getNumberOfPages();
            for (int i = 0; i < total; i++) {
                if (placement.targetPages != null && !placement.targetPages.contains(i)) continue;
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                int rot = normalizeRotation(page.getRotation());
                float dispW = (rot == 90 || rot == 270) ? box.getHeight() : box.getWidth();
                float dispH = (rot == 90 || rot == 270) ? box.getWidth() : box.getHeight();

                float drawW = placement.normWidth * dispW;
                float drawH = placement.normHeight * dispH;
                float x = placement.normLeft * dispW;
                float y = dispH - (placement.normTop * dispH) - drawH;

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    applyDisplayTransform(cs, box, rot);
                    cs.drawImage(sigImg, x, y, drawW, drawH);
                }
                if (cb != null) {
                    cb.onProgress("Signing page " + (i + 1) + " of " + total,
                            (int) (((i + 1) * 90.0) / total));
                }
            }
            doc.save(outFile);
            if (cb != null) cb.onProgress("Signed", 100);
        } finally {
            if (!sigBmp.isRecycled()) sigBmp.recycle();
        }
    }

    /**
     * Saves annotations as BOTH standard PDF annotation objects (for Acrobat/Chrome)
     * AND visible appearance graphics in the page content stream (so Android PdfRenderer renders them identically).
     */
    public static void applyAnnotations(Context context, File src, File outFile,
                                        List<AnnotationItem> annotations, ProgressCallback cb) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        Map<Integer, List<AnnotationItem>> byPage = new HashMap<>();
        if (annotations != null) {
            for (AnnotationItem a : annotations) {
                byPage.computeIfAbsent(a.pageIndex, k -> new ArrayList<>()).add(a);
            }
        }
        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            PDFont font = loadBestFont(doc);
            int processed = 0;
            int totalPagesToModify = Math.max(1, byPage.size());
            for (Map.Entry<Integer, List<AnnotationItem>> entry : byPage.entrySet()) {
                int pIdx = entry.getKey();
                if (pIdx < 0 || pIdx >= doc.getNumberOfPages()) continue;
                PDPage page = doc.getPage(pIdx);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                int rot = normalizeRotation(page.getRotation());
                float dispW = (rot == 90 || rot == 270) ? box.getHeight() : box.getWidth();
                float dispH = (rot == 90 || rot == 270) ? box.getWidth() : box.getHeight();
                List<PDAnnotation> pageAnnots = page.getAnnotations();

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    applyDisplayTransform(cs, box, rot);
                    for (AnnotationItem item : entry.getValue()) {
                        int r = Color.red(item.color);
                        int g = Color.green(item.color);
                        int b = Color.blue(item.color);
                        PDColor pdColor = new PDColor(new float[]{r / 255f, g / 255f, b / 255f}, PDDeviceRGB.INSTANCE);

                        if (item.type == AnnotationItem.Type.HIGHLIGHT) {
                            float x = item.left * dispW;
                            float w = Math.max(4f, (item.right - item.left) * dispW);
                            float h = Math.max(6f, (item.bottom - item.top) * dispH);
                            float y = dispH - item.bottom * dispH;

                            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
                            gs.setNonStrokingAlphaConstant(0.35f);
                            cs.saveGraphicsState();
                            cs.setGraphicsStateParameters(gs);
                            cs.setNonStrokingColor(r, g, b);
                            cs.addRect(x, y, w, h);
                            cs.fill();
                            cs.restoreGraphicsState();

                            // Also attach native highlight annotation metadata
                            PDAnnotationTextMarkup hl = new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT);
                            PDRectangle rect = displayRectToPdfRect(box, rot, x, y, w, h);
                            hl.setRectangle(rect);
                            hl.setQuadPoints(rectToQuadPoints(rect));
                            hl.setColor(pdColor);
                            hl.setConstantOpacity(0.35f);
                            pageAnnots.add(hl);
                        } else if (item.type == AnnotationItem.Type.UNDERLINE) {
                            float x = item.left * dispW;
                            float w = Math.max(4f, (item.right - item.left) * dispW);
                            float y = dispH - item.bottom * dispH;
                            float lw = Math.max(1.5f, item.strokeWidth * dispW * 0.5f);

                            cs.saveGraphicsState();
                            cs.setStrokingColor(r, g, b);
                            cs.setLineWidth(lw);
                            cs.moveTo(x, y);
                            cs.lineTo(x + w, y);
                            cs.stroke();
                            cs.restoreGraphicsState();

                            PDAnnotationTextMarkup ul = new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE);
                            PDRectangle rect = displayRectToPdfRect(box, rot, x, y - lw, w, Math.max(8f, (item.bottom - item.top) * dispH));
                            ul.setRectangle(rect);
                            ul.setQuadPoints(rectToQuadPoints(rect));
                            ul.setColor(pdColor);
                            pageAnnots.add(ul);
                        } else if (item.type == AnnotationItem.Type.FREEHAND && item.points.size() >= 2) {
                            float lw = Math.max(1.2f, item.strokeWidth * dispW);
                            cs.saveGraphicsState();
                            cs.setStrokingColor(r, g, b);
                            cs.setLineWidth(lw);
                            cs.setLineCapStyle(1);
                            cs.setLineJoinStyle(1);
                            PointF p0 = item.points.get(0);
                            cs.moveTo(p0.x * dispW, dispH - p0.y * dispH);
                            float[] coords = new float[item.points.size() * 2];
                            coords[0] = p0.x * dispW;
                            coords[1] = dispH - p0.y * dispH;
                            for (int k = 1; k < item.points.size(); k++) {
                                PointF pt = item.points.get(k);
                                float px = pt.x * dispW;
                                float py = dispH - pt.y * dispH;
                                cs.lineTo(px, py);
                                coords[k * 2] = px;
                                coords[k * 2 + 1] = py;
                            }
                            cs.stroke();
                            cs.restoreGraphicsState();

                            PDAnnotationMarkup ink = new PDAnnotationMarkup();
                            ink.getCOSObject().setName(COSName.SUBTYPE, "Ink");
                            COSArray inkList = new COSArray();
                            COSArray stroke = new COSArray();
                            for (float v : coords) stroke.add(new com.tom_roush.pdfbox.cos.COSFloat(v));
                            inkList.add(stroke);
                            ink.getCOSObject().setItem(COSName.INKLIST, inkList);
                            ink.setColor(pdColor);
                            pageAnnots.add(ink);
                        } else if (item.type == AnnotationItem.Type.COMMENT && item.text != null && !item.text.trim().isEmpty()) {
                            float cx = item.left * dispW;
                            float cy = dispH - item.top * dispH;
                            float badgeR = 8f;
                            String safe = safeText(font, item.text.trim());
                            if (safe.length() > 80) safe = safe.substring(0, 77) + "...";

                            // Draw neat comment pill directly so PdfRenderer shows it clearly
                            cs.saveGraphicsState();
                            cs.setNonStrokingColor(r, g, b);
                            cs.addRect(cx, cy - badgeR * 2f, badgeR * 2f, badgeR * 2f);
                            cs.fill();
                            cs.setNonStrokingColor(255, 255, 255);
                            cs.beginText();
                            cs.setFont(font, 9f);
                            cs.newLineAtOffset(cx + 5f, cy - 12f);
                            cs.showText("!");
                            cs.endText();

                            float fontSize = 8.5f;
                            float textW = font.getStringWidth(safe) / 1000f * fontSize;
                            float boxW = Math.min(dispW - cx - 22f, textW + 10f);
                            if (boxW > 20f) {
                                cs.setNonStrokingColor(255, 251, 235);
                                cs.addRect(cx + badgeR * 2f + 3f, cy - badgeR * 2f, boxW, badgeR * 2f);
                                cs.fill();
                                cs.setStrokingColor(r, g, b);
                                cs.setLineWidth(0.6f);
                                cs.addRect(cx + badgeR * 2f + 3f, cy - badgeR * 2f, boxW, badgeR * 2f);
                                cs.stroke();
                                cs.setNonStrokingColor(23, 32, 51);
                                cs.beginText();
                                cs.setFont(font, fontSize);
                                cs.newLineAtOffset(cx + badgeR * 2f + 8f, cy - 11.5f);
                                cs.showText(fitText(font, safe, fontSize, boxW - 10f));
                                cs.endText();
                            }
                            cs.restoreGraphicsState();

                            PDAnnotationText note = new PDAnnotationText();
                            note.setContents(item.text);
                            note.setName(PDAnnotationText.NAME_COMMENT);
                            note.setColor(pdColor);
                            note.setRectangle(displayRectToPdfRect(box, rot, cx, cy - 18f, 18f, 18f));
                            pageAnnots.add(note);
                        }
                    }
                }
                processed++;
                if (cb != null) {
                    cb.onProgress("Saving annotations (" + processed + "/" + totalPagesToModify + ")…",
                            (int) ((processed * 90.0) / totalPagesToModify));
                }
            }
            doc.save(outFile);
            if (cb != null) cb.onProgress("Saved", 100);
        }
    }

    public static void applyCrop(Context context, File src, File outFile,
                                 Set<Integer> targetPages,
                                 float cropLeft, float cropTop, float cropRight, float cropBottom) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())) {
            int total = doc.getNumberOfPages();
            for (int i = 0; i < total; i++) {
                if (targetPages != null && !targetPages.contains(i)) continue;
                applyCropInsetsToPage(doc.getPage(i), cropLeft, cropTop, cropRight, cropBottom);
            }
            doc.save(outFile);
        }
    }

    private static void applyCropInsetsToPage(PDPage page, float dispLeft, float dispTop, float dispRight, float dispBottom) {
        PDRectangle base = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
        if (base == null) return;
        float l = clamp(dispLeft, 0f, 0.45f);
        float t = clamp(dispTop, 0f, 0.45f);
        float r = clamp(dispRight, 0f, 0.45f);
        float b = clamp(dispBottom, 0f, 0.45f);
        int rot = normalizeRotation(page.getRotation());

        float pdfL, pdfT, pdfR, pdfB;
        switch (rot) {
            case 90:
                pdfL = t;
                pdfR = b;
                pdfT = r;
                pdfB = l;
                break;
            case 180:
                pdfL = r;
                pdfR = l;
                pdfT = b;
                pdfB = t;
                break;
            case 270:
                pdfL = b;
                pdfR = t;
                pdfT = l;
                pdfB = r;
                break;
            case 0:
            default:
                pdfL = l;
                pdfR = r;
                pdfT = t;
                pdfB = b;
                break;
        }
        float llx = base.getLowerLeftX() + base.getWidth() * pdfL;
        float lly = base.getLowerLeftY() + base.getHeight() * pdfB;
        float newW = Math.max(36f, base.getWidth() * (1f - pdfL - pdfR));
        float newH = Math.max(36f, base.getHeight() * (1f - pdfT - pdfB));
        page.setCropBox(new PDRectangle(llx, lly, newW, newH));
    }

    private static void applyDisplayTransform(PDPageContentStream cs, PDRectangle box, int rot) throws IOException {
        float x0 = box.getLowerLeftX();
        float y0 = box.getLowerLeftY();
        float w = box.getWidth();
        float h = box.getHeight();
        switch (rot) {
            case 90:
                cs.transform(new Matrix(0, 1, -1, 0, x0 + w, y0));
                break;
            case 180:
                cs.transform(new Matrix(-1, 0, 0, -1, x0 + w, y0 + h));
                break;
            case 270:
                cs.transform(new Matrix(0, -1, 1, 0, x0, y0 + h));
                break;
            case 0:
            default:
                if (x0 != 0f || y0 != 0f) {
                    cs.transform(Matrix.getTranslateInstance(x0, y0));
                }
                break;
        }
    }

    private static PDRectangle displayRectToPdfRect(PDRectangle box, int rot, float x, float y, float w, float h) {
        if (rot == 0) {
            return new PDRectangle(box.getLowerLeftX() + x, box.getLowerLeftY() + y, w, h);
        }
        return new PDRectangle(box.getLowerLeftX() + x, box.getLowerLeftY() + y, Math.max(4f, w), Math.max(4f, h));
    }

    private static float[] rectToQuadPoints(PDRectangle r) {
        return new float[]{
                r.getLowerLeftX(), r.getUpperRightY(),
                r.getUpperRightX(), r.getUpperRightY(),
                r.getLowerLeftX(), r.getLowerLeftY(),
                r.getUpperRightX(), r.getLowerLeftY()
        };
    }

    private static float[] computeAnchor(int pos, float w, float h, float pad) {
        int col = pos % 3;
        int row = pos / 3;
        float cx = col == 0 ? pad + w * 0.12f : (col == 2 ? w - pad - w * 0.12f : w / 2f);
        float cy = row == 0 ? h - pad - h * 0.08f : (row == 2 ? pad + h * 0.08f : h / 2f);
        return new float[]{cx, cy};
    }

    private static void drawRotatedText(PDPageContentStream cs, PDFont font, float fontSize, String text,
                                        float cx, float cy, float textW, float textH, double rad) throws IOException {
        cs.saveGraphicsState();
        cs.transform(Matrix.getTranslateInstance(cx, cy));
        cs.transform(Matrix.getRotateInstance(rad, 0, 0));
        cs.beginText();
        cs.setFont(font, fontSize);
        cs.newLineAtOffset(-textW / 2f, -textH / 2f);
        cs.showText(text);
        cs.endText();
        cs.restoreGraphicsState();
    }

    private static void drawRotatedImage(PDPageContentStream cs, PDImageXObject img,
                                         float cx, float cy, float drawW, float drawH, double rad) throws IOException {
        cs.saveGraphicsState();
        cs.transform(Matrix.getTranslateInstance(cx, cy));
        cs.transform(Matrix.getRotateInstance(rad, 0, 0));
        cs.drawImage(img, -drawW / 2f, -drawH / 2f, drawW, drawH);
        cs.restoreGraphicsState();
    }

    public static PDFont loadBestFont(PDDocument doc) {
        String[] paths = new String[]{
                "/system/fonts/Roboto-Regular.ttf",
                "/system/fonts/NotoSans-Regular.ttf",
                "/system/fonts/DroidSans.ttf"
        };
        for (String p : paths) {
            File f = new File(p);
            if (f.exists() && f.canRead()) {
                try {
                    return PDType0Font.load(doc, f);
                } catch (Exception ignored) {
                }
            }
        }
        return PDType1Font.HELVETICA;
    }

    public static PDFont loadBestBoldFont(PDDocument doc) {
        String[] paths = new String[]{
                "/system/fonts/Roboto-Bold.ttf",
                "/system/fonts/Roboto-Medium.ttf",
                "/system/fonts/NotoSans-Bold.ttf",
                "/system/fonts/DroidSans-Bold.ttf"
        };
        for (String p : paths) {
            File f = new File(p);
            if (f.exists() && f.canRead()) {
                try {
                    return PDType0Font.load(doc, f);
                } catch (Exception ignored) {
                }
            }
        }
        return PDType1Font.HELVETICA_BOLD;
    }

    public static String safeText(PDFont font, String input) {
        if (input == null || input.isEmpty()) return "";
        String normalized = input.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
        StringBuilder sb = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); ) {
            int cp = normalized.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 32) continue;
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                sb.append(ch);
            } catch (Exception e) {
                // Common typographic fallbacks
                if (cp == 0x2018 || cp == 0x2019) sb.append('\'');
                else if (cp == 0x201C || cp == 0x201D) sb.append('"');
                else if (cp == 0x2013 || cp == 0x2014) sb.append('-');
                else if (cp == 0x2022) sb.append('*');
                else if (cp == 0x2026) sb.append("...");
                else if (cp == 0x00A0) sb.append(' ');
                else sb.append('?');
            }
        }
        return sb.toString();
    }

    public static String fitText(PDFont font, String text, float fontSize, float maxWidth) {
        try {
            if (font.getStringWidth(text) / 1000f * fontSize <= maxWidth) return text;
            String s = text;
            while (s.length() > 3 && font.getStringWidth(s + "...") / 1000f * fontSize > maxWidth) {
                s = s.substring(0, s.length() - 1);
            }
            return s + "...";
        } catch (Exception e) {
            return text;
        }
    }

    public static Set<Integer> buildPageSet(int totalPages, String mode, String customRange) {
        Set<Integer> set = new HashSet<>();
        if ("ODD".equalsIgnoreCase(mode)) {
            for (int i = 0; i < totalPages; i++) if ((i + 1) % 2 == 1) set.add(i);
        } else if ("EVEN".equalsIgnoreCase(mode)) {
            for (int i = 0; i < totalPages; i++) if ((i + 1) % 2 == 0) set.add(i);
        } else if ("CUSTOM".equalsIgnoreCase(mode) && customRange != null && !customRange.trim().isEmpty()) {
            com.propdfstudio.app.utils.PageRangeParser.ParseResult pr =
                    com.propdfstudio.app.utils.PageRangeParser.parseRanges(customRange, totalPages);
            if (pr.isValid()) {
                set.addAll(com.propdfstudio.app.utils.PageRangeParser.expandToZeroBasedIndices(pr.ranges));
            }
        } else {
            for (int i = 0; i < totalPages; i++) set.add(i);
        }
        return set;
    }

    public static int normalizeRotation(int deg) {
        int r = ((deg % 360) + 360) % 360;
        return (r / 90) * 90;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
