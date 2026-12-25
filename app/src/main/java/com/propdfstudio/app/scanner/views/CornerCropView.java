package com.propdfstudio.app.scanner.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * High-precision 4-corner manual document crop view with edge midpoint indicators,
 * darkened outer mask, and a floating magnifier loupe while dragging any corner
 * so your finger never hides the document edge.
 */
public class CornerCropView extends View {
    public interface OnCornersChangedListener {
        void onCornersChanged(float[] corners);
    }

    private Bitmap imageBitmap;
    private final RectF imageRect = new RectF();
    private float[] corners = new float[]{0.05f, 0.05f, 0.95f, 0.05f, 0.95f, 0.95f, 0.05f, 0.95f};
    private int activeCorner = -1; // 0..3
    private float dragTouchX, dragTouchY;
    private OnCornersChangedListener listener;

    private final Paint scrimPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loupeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loupeBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path quadPath = new Path();
    private final Path outerPath = new Path();

    public CornerCropView(Context context) {
        this(context, null);
    }

    public CornerCropView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        scrimPaint.setColor(Color.argb(128, 15, 23, 42));
        borderPaint.setColor(Color.parseColor("#2563EB"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(5f);
        borderPaint.setStrokeJoin(Paint.Join.ROUND);

        handleFill.setColor(Color.WHITE);
        handleFill.setStyle(Paint.Style.FILL);
        handleStroke.setColor(Color.parseColor("#2563EB"));
        handleStroke.setStyle(Paint.Style.STROKE);
        handleStroke.setStrokeWidth(6f);

        loupeBg.setColor(Color.WHITE);
        loupeBorder.setColor(Color.parseColor("#2563EB"));
        loupeBorder.setStyle(Paint.Style.STROKE);
        loupeBorder.setStrokeWidth(5f);

        crossPaint.setColor(Color.parseColor("#2563EB"));
        crossPaint.setStrokeWidth(3f);
    }

    public void setListener(OnCornersChangedListener listener) {
        this.listener = listener;
    }

    public void setImageBitmap(Bitmap bmp) {
        this.imageBitmap = bmp;
        computeImageRect();
        invalidate();
    }

    public void setCorners(float[] normCorners) {
        if (normCorners != null && normCorners.length == 8) {
            this.corners = normCorners.clone();
            invalidate();
        }
    }

    public float[] getCorners() {
        return corners.clone();
    }

    public void resetFull() {
        corners = new float[]{0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        invalidate();
        if (listener != null) listener.onCornersChanged(getCorners());
    }

    private void computeImageRect() {
        if (imageBitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float pad = 42f;
        float availW = Math.max(1f, getWidth() - pad * 2f);
        float availH = Math.max(1f, getHeight() - pad * 2f);
        float s = Math.min(availW / imageBitmap.getWidth(), availH / imageBitmap.getHeight());
        float dw = imageBitmap.getWidth() * s;
        float dh = imageBitmap.getHeight() * s;
        float l = (getWidth() - dw) / 2f;
        float t = (getHeight() - dh) / 2f;
        imageRect.set(l, t, l + dw, t + dh);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeImageRect();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (imageBitmap == null) return;
        if (imageRect.isEmpty()) computeImageRect();

        canvas.drawBitmap(imageBitmap, null, imageRect, null);

        float x0 = imageRect.left + corners[0] * imageRect.width();
        float y0 = imageRect.top + corners[1] * imageRect.height();
        float x1 = imageRect.left + corners[2] * imageRect.width();
        float y1 = imageRect.top + corners[3] * imageRect.height();
        float x2 = imageRect.left + corners[4] * imageRect.width();
        float y2 = imageRect.top + corners[5] * imageRect.height();
        float x3 = imageRect.left + corners[6] * imageRect.width();
        float y3 = imageRect.top + corners[7] * imageRect.height();

        quadPath.reset();
        quadPath.moveTo(x0, y0);
        quadPath.lineTo(x1, y1);
        quadPath.lineTo(x2, y2);
        quadPath.lineTo(x3, y3);
        quadPath.close();

        // Darken outside crop region using even-odd fill
        outerPath.reset();
        outerPath.setFillType(Path.FillType.EVEN_ODD);
        outerPath.addRect(imageRect, Path.Direction.CW);
        outerPath.addPath(quadPath);
        canvas.drawPath(outerPath, scrimPaint);

        canvas.drawPath(quadPath, borderPaint);

        // Edge midpoint ticks
        float[][] pts = new float[][]{{x0, y0}, {x1, y1}, {x2, y2}, {x3, y3}};
        for (int i = 0; i < 4; i++) {
            float[] a = pts[i];
            float[] b = pts[(i + 1) % 4];
            canvas.drawCircle((a[0] + b[0]) / 2f, (a[1] + b[1]) / 2f, 8f, handleFill);
            canvas.drawCircle((a[0] + b[0]) / 2f, (a[1] + b[1]) / 2f, 8f, borderPaint);
        }

        // Draggable corner handles
        for (int i = 0; i < 4; i++) {
            float r = (i == activeCorner) ? 24f : 19f;
            canvas.drawCircle(pts[i][0], pts[i][1], r, handleFill);
            canvas.drawCircle(pts[i][0], pts[i][1], r, handleStroke);
        }

        // Live Magnifier Loupe when dragging a corner
        if (activeCorner >= 0 && activeCorner < 4) {
            drawLoupe(canvas, corners[activeCorner * 2], corners[activeCorner * 2 + 1]);
        }
    }

    private void drawLoupe(Canvas canvas, float normX, float normY) {
        float loupeR = 92f;
        float lx = (dragTouchX < getWidth() / 2f) ? getWidth() - loupeR - 24f : loupeR + 24f;
        float ly = loupeR + 24f;

        canvas.save();
        Path clip = new Path();
        clip.addCircle(lx, ly, loupeR, Path.Direction.CW);
        canvas.drawCircle(lx, ly, loupeR, loupeBg);
        canvas.clipPath(clip);

        int bx = Math.round(normX * imageBitmap.getWidth());
        int by = Math.round(normY * imageBitmap.getHeight());
        int srcHalf = Math.max(40, Math.min(imageBitmap.getWidth(), imageBitmap.getHeight()) / 10);
        android.graphics.Rect src = new android.graphics.Rect(bx - srcHalf, by - srcHalf, bx + srcHalf, by + srcHalf);
        RectF dst = new RectF(lx - loupeR, ly - loupeR, lx + loupeR, ly + loupeR);
        canvas.drawBitmap(imageBitmap, src, dst, null);

        // Crosshair at exact corner point
        canvas.drawLine(lx - 22f, ly, lx + 22f, ly, crossPaint);
        canvas.drawLine(lx, ly - 22f, lx, ly + 22f, crossPaint);
        canvas.restore();
        canvas.drawCircle(lx, ly, loupeR, loupeBorder);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (imageBitmap == null || imageRect.isEmpty()) return false;
        float x = event.getX();
        float y = event.getY();
        dragTouchX = x;
        dragTouchY = y;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int closest = -1;
                float minD = 96f; // generous touch target
                for (int i = 0; i < 4; i++) {
                    float cx = imageRect.left + corners[i * 2] * imageRect.width();
                    float cy = imageRect.top + corners[i * 2 + 1] * imageRect.height();
                    float d = (float) Math.hypot(x - cx, y - cy);
                    if (d < minD) {
                        minD = d;
                        closest = i;
                    }
                }
                activeCorner = closest;
                if (activeCorner >= 0) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (activeCorner >= 0) {
                    float nx = Math.max(0f, Math.min(1f, (x - imageRect.left) / imageRect.width()));
                    float ny = Math.max(0f, Math.min(1f, (y - imageRect.top) / imageRect.height()));
                    corners[activeCorner * 2] = nx;
                    corners[activeCorner * 2 + 1] = ny;
                    invalidate();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (activeCorner >= 0) {
                    activeCorner = -1;
                    invalidate();
                    if (listener != null) listener.onCornersChanged(getCorners());
                    return true;
                }
                break;
        }
        return super.onTouchEvent(event);
    }
}
