package com.propdfstudio.app.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * Smooth pinch-to-zoom, double-tap zoom, and pan ImageView for PDF page previewing.
 */
public class ZoomableImageView extends AppCompatImageView {
    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private float minScale = 1f;
    private float maxScale = 5f;
    private float currentScale = 1f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final PointF lastTouch = new PointF();
    private boolean dragging = false;

    public interface OnZoomChangeListener {
        void onZoomChanged(float scale);
    }

    private OnZoomChangeListener zoomListener;

    public ZoomableImageView(@NonNull Context context) {
        this(context, null);
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(context, new ScaleListener());
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                float target = currentScale > 1.5f ? 1f : 2.5f;
                setZoomCentered(target, e.getX(), e.getY());
                return true;
            }
        });
    }

    public void setOnZoomChangeListener(OnZoomChangeListener listener) {
        this.zoomListener = listener;
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        post(this::fitToView);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) fitToView();
    }

    public void fitToView() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0 || getHeight() == 0) return;
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;

        float sx = (float) getWidth() / dw;
        float sy = (float) getHeight() / dh;
        float s = Math.min(sx, sy);
        minScale = 1f;
        currentScale = 1f;

        matrix.reset();
        matrix.postScale(s, s);
        float tx = (getWidth() - dw * s) / 2f;
        float ty = (getHeight() - dh * s) / 2f;
        matrix.postTranslate(tx, ty);
        setImageMatrix(matrix);
        if (zoomListener != null) zoomListener.onZoomChanged(1f);
    }

    public void zoomBy(float factor) {
        setZoomCentered(currentScale * factor, getWidth() / 2f, getHeight() / 2f);
    }

    public float getCurrentScale() {
        return currentScale;
    }

    private void setZoomCentered(float targetScale, float focusX, float focusY) {
        float clamped = Math.max(minScale, Math.min(maxScale, targetScale));
        if (Math.abs(clamped - currentScale) < 0.01f) return;
        if (clamped <= 1.01f) {
            fitToView();
            return;
        }
        float factor = clamped / currentScale;
        currentScale = clamped;
        matrix.postScale(factor, factor, focusX, focusY);
        constrainBounds();
        setImageMatrix(matrix);
        if (zoomListener != null) zoomListener.onZoomChanged(currentScale);
    }

    private void constrainBounds() {
        RectF r = getMappedDrawableRect();
        if (r == null) return;
        float dx = 0f, dy = 0f;
        int vw = getWidth(), vh = getHeight();
        if (r.width() <= vw) dx = (vw - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < vw) dx = vw - r.right;

        if (r.height() <= vh) dy = (vh - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < vh) dy = vh - r.bottom;

        matrix.postTranslate(dx, dy);
    }

    private RectF getMappedDrawableRect() {
        Drawable d = getDrawable();
        if (d == null) return null;
        RectF rect = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        matrix.mapRect(rect);
        return rect;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        PointF cur = new PointF(event.getX(), event.getY());
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouch.set(cur);
                dragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress() && currentScale > 1.02f) {
                    float dx = cur.x - lastTouch.x;
                    float dy = cur.y - lastTouch.y;
                    matrix.postTranslate(dx, dy);
                    constrainBounds();
                    setImageMatrix(matrix);
                    lastTouch.set(cur);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
        }
        return true;
    }

    private class ScaleListener extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        @Override
        public boolean onScale(@NonNull ScaleGestureDetector detector) {
            setZoomCentered(currentScale * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
            return true;
        }
    }
}
