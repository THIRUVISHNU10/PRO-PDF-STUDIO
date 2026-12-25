package com.propdfstudio.app.models;

import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

public class ToolItem {
    public enum ToolId {
        SCAN_TO_PDF, MERGE, SPLIT, DELETE_PAGES, DUPLICATE_PAGES, REORDER_PAGES,
        ROTATE_PAGES, COMPRESS, CONVERT_TO_PDF, EXTRACT_PAGES,
        PDF_TO_IMAGES, WATERMARK, PAGE_NUMBERS, PROTECT,
        SIGNATURE, ANNOTATE, CROP, INSERT_BLANK, IMAGE_TO_PDF, UNLOCK
    }

    public final ToolId id;
    @StringRes
    public final int titleRes;
    @StringRes
    public final int descRes;
    @DrawableRes
    public final int iconRes;
    @ColorRes
    public final int bgTintRes;
    @ColorRes
    public final int fgTintRes;
    public final String category;

    public ToolItem(ToolId id, @StringRes int titleRes, @StringRes int descRes,
                    @DrawableRes int iconRes, @ColorRes int bgTintRes,
                    @ColorRes int fgTintRes, String category) {
        this.id = id;
        this.titleRes = titleRes;
        this.descRes = descRes;
        this.iconRes = iconRes;
        this.bgTintRes = bgTintRes;
        this.fgTintRes = fgTintRes;
        this.category = category;
    }
}
