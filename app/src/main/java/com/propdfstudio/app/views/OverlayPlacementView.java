package com.propdfstudio.app.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Displays a PDF page bitmap with a draggable, resizable signature overlay
 * and exposes normalized [0..1] placement coordinates for PDF embedding.
 */
public class OverlayPlacementView extends View {
    private Bitmap pageBitmap;
    private Bitmap overlayBitmap;
    private final RectF pageRect = new RectF();
    private final RectF overlayRect = new RectF();

    // Normalized relative to pageRect [0..1]
    private float normL = 0.55f;
    private float normT = 0.72f;
    private float normW = 0.32f;
    private float aspect = 0.42f; // height / width

    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int dragMode = 0; // 0=none, 1=move, 2=resize BR corner
    private float lastX, lastY;

    public OverlayPlacementView(Context context) {
        this(context, null);
    }

    public OverlayPlacementView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        borderPaint.setColor(Color.parseColor("#2563EB"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4f);
        handlePaint.setColor(Color.parseColor("#2563EB"));
        handlePaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Color.WHITE);
        shadowPaint.setStyle(Paint.Style.FILL);
    }

    public void setPageBitmap(Bitmap bmp) {
        this.pageBitmap = bmp;
        computePageRect();
        invalidate();
    }

    public void setOverlayBitmap(Bitmap bmp) {
        this.overlayBitmap = bmp;
        if (bmp != null && bmp.getWidth() > 0) {
            this.aspect = (float) bmp.getHeight() / bmp.getWidth();
        }
        invalidate();
    }

    public float[] getNormalizedRect() {
        if (pageRect.width() <= 0 || pageRect.height() <= 0) {
            return new float[]{normL, normT, normW, Math.min(0.4f, normW * aspect)};
        }
        float normH = (normW * pageRect.width() * aspect) / pageRect.height();
        return new float[]{normL, normT, normW, normH};
    }

    private void computePageRect() {
        if (pageBitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float pad = 20f;
        float availW = Math.max(1f, getWidth() - pad * 2f);
        float availH = Math.max(1f, getHeight() - pad * 2f);
        float s = Math.min(availW / pageBitmap.getWidth(), availH / pageBitmap.getHeight());
        float dw = pageBitmap.getWidth() * s;
        float dh = pageBitmap.getHeight() * s;
        float left = (getWidth() - dw) / 2f;
        float top = (getHeight() - dh) / 2f;
        pageRect.set(left, top, left + dw, top + dh);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computePageRect();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (pageBitmap == null) return;
        if (pageRect.isEmpty()) computePageRect();

        canvas.drawRect(pageRect, shadowPaint);
        canvas.drawBitmap(pageBitmap, null, pageRect, null);

        if (overlayBitmap != null) {
            float ow = normW * pageRect.width();
            float oh = ow * aspect;
            float ox = pageRect.left + normL * pageRect.width();
            float oy = pageRect.top + normT * pageRect.height();
            // Clamp inside page bounds
            if (ox + ow > pageRect.right) ox = pageRect.right - ow;
            if (oy + oh > pageRect.bottom) oy = pageRect.bottom - oh;
            if (ox < pageRect.left) ox = pageRect.left;
            if (oy < pageRect.top) oy = pageRect.top;
            normL = (ox - pageRect.left) / pageRect.width();
            normT = (oy - pageRect.top) / pageRect.height();

            overlayRect.set(ox, oy, ox + ow, oy + oh);
            canvas.drawBitmap(overlayBitmap, null, overlayRect, null);
            canvas.drawRect(overlayRect, borderPaint);
            canvas.drawCircle(overlayRect.right, overlayRect.bottom, 16f, handlePaint);
            Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
            inner.setColor(Color.WHITE);
            canvas.drawCircle(overlayRect.right, overlayRect.bottom, 6f, inner);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (overlayBitmap == null || pageRect.isEmpty()) return false;
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float distCorner = (float) Math.hypot(x - overlayRect.right, y - overlayRect.bottom);
                if (distCorner <= 48f) {
                    dragMode = 2;
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else if (overlayRect.contains(x, y)) {
                    dragMode = 1;
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else {
                    dragMode = 0;
                }
                lastX = x;
                lastY = y;
                return dragMode != 0;
            case MotionEvent.ACTION_MOVE:
                if (dragMode == 1) {
                    float dx = (x - lastX) / pageRect.width();
                    float dy = (y - lastY) / pageRect.height();
                    normL = Math.max(0f, Math.min(1f - normW, normL + dx));
                    float normH = (normW * pageRect.width() * aspect) / pageRect.height();
                    normT = Math.max(0f, Math.min(1f - normH, normT + dy));
                    lastX = x;
                    lastY = y;
                    invalidate();
                    return true;
                } else if (dragMode == 2) {
                    float newW = (x - overlayRect.left) / pageRect.width();
                    float maxW = Math.min(0.95f - normL, ((1f - normT) * pageRect.height()) / Math.max(1f, pageRect.width() * aspect));
                    normW = Math.max(0.08f, Math.min(maxW, newW));
                    lastX = x;
                    lastY = y;
                    invalidate();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragMode = 0;
                return true;
        }
        return super.onTouchEvent(event);
    }
}
