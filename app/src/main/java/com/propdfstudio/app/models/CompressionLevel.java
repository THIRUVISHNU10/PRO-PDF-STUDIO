package com.propdfstudio.app.models;

public enum CompressionLevel {
    LOW(
            "Low Compression",
            "Prioritizes original quality with safe object cleanup and gentle image optimization.",
            85,
            2200,
            false
    ),
    MEDIUM(
            "Medium Compression",
            "Recommended balance between file size reduction and visual clarity.",
            65,
            1500,
            false
    ),
    HIGH(
            "High Compression",
            "Maximum file size reduction with stronger image downsampling and compression.",
            40,
            1000,
            true
    );

    public final String title;
    public final String description;
    public final int jpegQuality;
    public final int maxImageDimension;
    public final boolean stripMetadata;

    CompressionLevel(String title, String description, int jpegQuality, int maxImageDimension, boolean stripMetadata) {
        this.title = title;
        this.description = description;
        this.jpegQuality = jpegQuality;
        this.maxImageDimension = maxImageDimension;
        this.stripMetadata = stripMetadata;
    }
}
