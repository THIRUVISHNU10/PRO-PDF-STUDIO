package com.propdfstudio.app.conversion;

import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;

public class ConversionOptions {
    public enum PageSize {
        A4("A4", PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight()),
        A3("A3", PDRectangle.A3.getWidth(), PDRectangle.A3.getHeight()),
        LETTER("Letter", PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight()),
        ORIGINAL("Original", 0f, 0f);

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
        PORTRAIT("Portrait"),
        LANDSCAPE("Landscape");

        public final String label;

        Orientation(String label) {
            this.label = label;
        }
    }

    public PageSize pageSize = PageSize.A4;
    public Orientation orientation = Orientation.PORTRAIT;
    public float marginPt = 36f; // None=0, Small=18, Normal=36, Wide=54

    public PDRectangle resolvePageRect(float fallbackWidthPt, float fallbackHeightPt) {
        if (pageSize == PageSize.ORIGINAL && fallbackWidthPt > 0 && fallbackHeightPt > 0) {
            return new PDRectangle(fallbackWidthPt, fallbackHeightPt);
        }
        float w = pageSize == PageSize.ORIGINAL ? PDRectangle.A4.getWidth() : pageSize.widthPt;
        float h = pageSize == PageSize.ORIGINAL ? PDRectangle.A4.getHeight() : pageSize.heightPt;
        float shortSide = Math.min(w, h);
        float longSide = Math.max(w, h);
        if (orientation == Orientation.LANDSCAPE) {
            return new PDRectangle(longSide, shortSide);
        }
        return new PDRectangle(shortSide, longSide);
    }
}
