package com.propdfstudio.app.scanner.models;

public enum ScanFilter {
    ORIGINAL("Original", "Original Color"),
    ENHANCED_COLOR("Enhanced", "Enhanced Color"),
    DOCUMENT_COLOR("Doc Color", "Document Color"),
    GRAYSCALE("Grayscale", "Grayscale"),
    BLACK_AND_WHITE("B&W", "Black and White"),
    ADAPTIVE_BW("Adaptive B&W", "Adaptive Black and White"),
    HIGH_CONTRAST("Contrast+", "High Contrast"),
    RECEIPT_MODE("Receipt", "Receipt Mode"),
    TEXT_CLARITY("Text Clear", "Text Clarity"),
    NATURAL("Natural", "Natural Enhancement");

    public final String shortLabel;
    public final String fullLabel;

    ScanFilter(String shortLabel, String fullLabel) {
        this.shortLabel = shortLabel;
        this.fullLabel = fullLabel;
    }

    public static ScanFilter fromName(String name) {
        if (name == null) return DOCUMENT_COLOR;
        try {
            return ScanFilter.valueOf(name);
        } catch (IllegalArgumentException e) {
            return DOCUMENT_COLOR;
        }
    }
}
