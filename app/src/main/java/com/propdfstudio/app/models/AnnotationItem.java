package com.propdfstudio.app.models;

import android.graphics.PointF;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class AnnotationItem {
    public enum Type {
        HIGHLIGHT,
        UNDERLINE,
        FREEHAND,
        COMMENT
    }

    public final String id;
    public final int pageIndex; // 0-based
    public final Type type;
    public int color;           // ARGB color (opaque base; alpha applied per type)
    public float strokeWidth;   // normalized fraction of page width (~0.004 - 0.02)

    // For HIGHLIGHT & UNDERLINE: normalized [0..1] top-left origin coordinates
    public float left;
    public float top;
    public float right;
    public float bottom;

    // For FREEHAND: list of normalized [0..1] points
    public final List<PointF> points = new ArrayList<>();

    // For COMMENT: normalized position (left, top) + text
    public String text;

    public AnnotationItem(int pageIndex, Type type, int color, float strokeWidth) {
        this.id = UUID.randomUUID().toString();
        this.pageIndex = pageIndex;
        this.type = type;
        this.color = color;
        this.strokeWidth = strokeWidth;
    }
}
