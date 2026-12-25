package com.propdfstudio.app.views;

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

import java.util.ArrayList;
import java.util.List;

/**
 * Smooth touch-drawing signature pad with undo stroke, color, thickness,
 * and tightly-cropped transparent PNG bitmap export.
 */
public class SignaturePadView extends View {
    private static class Stroke {
        final Path path;
        final int color;
        final float width;

        Stroke(Path path, int color, float width) {
            this.path = path;
            this.color = color;
            this.width = width;
        }
    }

    private final List<Stroke> strokes = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Path currentPath;
    private float lastX, lastY;
    private int inkColor = Color.parseColor("#172033");
    private float strokeWidthPx = 7f;
    private Runnable onChangeListener;

    public SignaturePadView(Context context) {
        this(context, null);
    }

    public SignaturePadView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setInkColor(int color) {
        this.inkColor = color;
    }

    public void setStrokeWidthPx(float widthPx) {
        this.strokeWidthPx = Math.max(2f, Math.min(20f, widthPx));
    }

    public void setOnChangeListener(Runnable listener) {
        this.onChangeListener = listener;
    }

    public boolean isEmpty() {
        return strokes.isEmpty();
    }

    public void clear() {
        strokes.clear();
        currentPath = null;
        invalidate();
        if (onChangeListener != null) onChangeListener.run();
    }

    public void undoStroke() {
        if (!strokes.isEmpty()) {
            strokes.remove(strokes.size() - 1);
            invalidate();
            if (onChangeListener != null) onChangeListener.run();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        // Subtle baseline guide
        Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
        guide.setColor(Color.parseColor("#E5E7EB"));
        guide.setStrokeWidth(2f);
        float baseY = getHeight() * 0.78f;
        canvas.drawLine(32f, baseY, getWidth() - 32f, baseY, guide);

        for (Stroke s : strokes) {
            paint.setColor(s.color);
            paint.setStrokeWidth(s.width);
            canvas.drawPath(s.path, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                currentPath = new Path();
                currentPath.moveTo(x, y);
                strokes.add(new Stroke(currentPath, inkColor, strokeWidthPx));
                lastX = x;
                lastY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (currentPath != null) {
                    float midX = (x + lastX) / 2f;
                    float midY = (y + lastY) / 2f;
                    currentPath.quadTo(lastX, lastY, midX, midY);
                    lastX = x;
                    lastY = y;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (currentPath != null) {
                    currentPath.lineTo(x, y);
                    currentPath = null;
                    invalidate();
                    if (onChangeListener != null) onChangeListener.run();
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    public Bitmap exportTrimmedTransparentBitmap() {
        if (strokes.isEmpty() || getWidth() <= 0 || getHeight() <= 0) return null;
        Bitmap raw = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(raw);
        for (Stroke s : strokes) {
            paint.setColor(s.color);
            paint.setStrokeWidth(s.width);
            c.drawPath(s.path, paint);
        }

        RectF bounds = new RectF();
        RectF union = new RectF();
        boolean first = true;
        for (Stroke s : strokes) {
            s.path.computeBounds(bounds, true);
            bounds.inset(-s.width, -s.width);
            if (first) {
                union.set(bounds);
                first = false;
            } else {
                union.union(bounds);
            }
        }
        int left = Math.max(0, (int) Math.floor(union.left) - 12);
        int top = Math.max(0, (int) Math.floor(union.top) - 12);
        int right = Math.min(raw.getWidth(), (int) Math.ceil(union.right) + 12);
        int bottom = Math.min(raw.getHeight(), (int) Math.ceil(union.bottom) + 12);
        if (right <= left || bottom <= top) return raw;
        Bitmap cropped = Bitmap.createBitmap(raw, left, top, right - left, bottom - top);
        if (cropped != raw) raw.recycle();
        return cropped;
    }
}
