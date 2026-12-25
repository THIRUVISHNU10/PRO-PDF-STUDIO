package com.propdfstudio.app.models;

import java.util.UUID;

public class PageModel {
    public final String uniqueId;
    public final String sourceFilePath;
    public final int sourcePageIndex; // 0-based; -1 indicates blank page
    public int rotationOffset;        // 0, 90, 180, 270 added on top of source rotation
    public String label;              // e.g. "Page 2", "Page 2 Copy", "Blank"
    public boolean isCopy;
    public boolean isBlank;
    public float blankWidthPt;
    public float blankHeightPt;

    // Optional normalized crop insets [0..0.45] relative to displayed page bounds
    public float cropLeft;
    public float cropTop;
    public float cropRight;
    public float cropBottom;

    public PageModel(String sourceFilePath, int sourcePageIndex, int rotationOffset, String label, boolean isCopy) {
        this.uniqueId = UUID.randomUUID().toString();
        this.sourceFilePath = sourceFilePath;
        this.sourcePageIndex = sourcePageIndex;
        this.rotationOffset = ((rotationOffset % 360) + 360) % 360;
        this.label = label;
        this.isCopy = isCopy;
        this.isBlank = sourcePageIndex < 0;
        this.blankWidthPt = 595.28f;
        this.blankHeightPt = 841.89f;
    }

    public static PageModel createBlank(float widthPt, float heightPt) {
        PageModel p = new PageModel("", -1, 0, "Blank", false);
        p.isBlank = true;
        p.blankWidthPt = widthPt;
        p.blankHeightPt = heightPt;
        return p;
    }

    public PageModel duplicate(String copyLabel) {
        PageModel copy = new PageModel(this.sourceFilePath, this.sourcePageIndex, this.rotationOffset, copyLabel, true);
        copy.isBlank = this.isBlank;
        copy.blankWidthPt = this.blankWidthPt;
        copy.blankHeightPt = this.blankHeightPt;
        copy.cropLeft = this.cropLeft;
        copy.cropTop = this.cropTop;
        copy.cropRight = this.cropRight;
        copy.cropBottom = this.cropBottom;
        return copy;
    }

    public PageModel deepCopyWithSameId() {
        PageModel clone = new PageModel(this.uniqueId, this.sourceFilePath, this.sourcePageIndex,
                this.rotationOffset, this.label, this.isCopy, this.isBlank,
                this.blankWidthPt, this.blankHeightPt,
                this.cropLeft, this.cropTop, this.cropRight, this.cropBottom);
        return clone;
    }

    private PageModel(String uniqueId, String sourceFilePath, int sourcePageIndex,
                      int rotationOffset, String label, boolean isCopy, boolean isBlank,
                      float blankWidthPt, float blankHeightPt,
                      float cropLeft, float cropTop, float cropRight, float cropBottom) {
        this.uniqueId = uniqueId;
        this.sourceFilePath = sourceFilePath;
        this.sourcePageIndex = sourcePageIndex;
        this.rotationOffset = rotationOffset;
        this.label = label;
        this.isCopy = isCopy;
        this.isBlank = isBlank;
        this.blankWidthPt = blankWidthPt;
        this.blankHeightPt = blankHeightPt;
        this.cropLeft = cropLeft;
        this.cropTop = cropTop;
        this.cropRight = cropRight;
        this.cropBottom = cropBottom;
    }

    public boolean hasCrop() {
        return cropLeft > 0.001f || cropTop > 0.001f || cropRight > 0.001f || cropBottom > 0.001f;
    }

    public String thumbnailCacheKey(int targetWidth) {
        return sourceFilePath + "#" + sourcePageIndex + "@" + targetWidth;
    }
}
