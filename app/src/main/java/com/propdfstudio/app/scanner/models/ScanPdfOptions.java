package com.propdfstudio.app.scanner.models;

import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;

public class ScanPdfOptions {
    private static final float MM_TO_PT = 72f / 25.4f;

    public enum PageSize {
        A4("A4 (210×297 mm)", PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight()),
        A3("A3 (297×420 mm)", PDRectangle.A3.getWidth(), PDRectangle.A3.getHeight()),
        LETTER("Letter (8.5×11 in)", PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight()),
        ORIGINAL("Original Dimensions", 0f, 0f),
        CUSTOM("Custom (mm)", 210f * MM_TO_PT, 297f * MM_TO_PT);

        public final String label;
        public final float widthPt;
        public final float heightPt;

        PageSize(String label, float widthPt, float heightPt) {
            this.label = label;
            this.widthPt = widthPt;
            this.heightPt = heightPt;
        }
    }

    public enum Orientation {
        AUTO("Auto (match page)"),
        PORTRAIT("Portrait"),
        LANDSCAPE("Landscape");

        public final String label;

        Orientation(String label) {
            this.label = label;
        }
    }

    public enum Quality {
        HIGH("High Quality", 2400, 90),
        BALANCED("Balanced", 1750, 76),
        SMALL("Small File Size", 1250, 56);

        public final String label;
        public final int maxDimensionPx;
        public final int jpegQuality;

        Quality(String label, int maxDimensionPx, int jpegQuality) {
            this.label = label;
            this.maxDimensionPx = maxDimensionPx;
            this.jpegQuality = jpegQuality;
        }
    }

    public PageSize pageSize = PageSize.A4;
    public Orientation orientation = Orientation.AUTO;
    public Quality quality = Quality.BALANCED;
    public float marginPt = 16f;
    public float customWidthMm = 210f;
    public float customHeightMm = 297f;
    public boolean enableOcr = false;
    public String outputFilename = "Scan.pdf";

    public PDRectangle resolvePageRect(int imgW, int imgH) {
        if (pageSize == PageSize.ORIGINAL && imgW > 0 && imgH > 0) {
            // Convert pixels assuming 200 DPI baseline (clean printable dimensions)
            float ptW = Math.max(144f, (imgW / 200f) * 72f);
            float ptH = Math.max(144f, (imgH / 200f) * 72f);
            return new PDRectangle(ptW, ptH);
        }
        float w = pageSize == PageSize.CUSTOM ? Math.max(50f, customWidthMm) * MM_TO_PT : pageSize.widthPt;
        float h = pageSize == PageSize.CUSTOM ? Math.max(50f, customHeightMm) * MM_TO_PT : pageSize.heightPt;
        if (w <= 0 || h <= 0) {
            w = PDRectangle.A4.getWidth();
            h = PDRectangle.A4.getHeight();
        }
        float shortSide = Math.min(w, h);
        float longSide = Math.max(w, h);

        boolean landscape;
        if (orientation == Orientation.LANDSCAPE) landscape = true;
        else if (orientation == Orientation.PORTRAIT) landscape = false;
        else landscape = imgW > imgH; // AUTO matches scan aspect

        return landscape ? new PDRectangle(longSide, shortSide) : new PDRectangle(shortSide, longSide);
    }

    public String describeDimensions() {
        if (pageSize == PageSize.CUSTOM) {
            return Math.round(customWidthMm) + "×" + Math.round(customHeightMm) + " mm";
        }
        return pageSize.label;
    }
}
