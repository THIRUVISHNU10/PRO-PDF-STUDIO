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
 * Interactive PDF crop frame overlay returning normalized left/top/right/bottom insets [0..0.45].
 */
public class CropOverlayView extends View {
    public interface OnCropChangedListener {
        void onCropChanged(float left, float top, float right, float bottom);
    }

    private Bitmap pageBitmap;
    private final RectF pageRect = new RectF();
    private float cropL = 0.05f, cropT = 0.05f, cropR = 0.05f, cropB = 0.05f;
    private int dragEdge = 0; // 1=L, 2=T, 3=R, 4=B
    private OnCropChangedListener listener;

    private final Paint scrimPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CropOverlayView(Context context) {
        this(context, null);
    }

    public CropOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        scrimPaint.setColor(Color.argb(115, 15, 23, 42));
        borderPaint.setColor(Color.parseColor("#2563EB"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4f);
        handlePaint.setColor(Color.parseColor("#2563EB"));
        handlePaint.setStyle(Paint.Style.FILL);
    }

    public void setListener(OnCropChangedListener listener) {
        this.listener = listener;
    }

    public void setPageBitmap(Bitmap bmp) {
        this.pageBitmap = bmp;
        computePageRect();
        invalidate();
    }

    public void setCropInsets(float left, float top, float right, float bottom) {
        this.cropL = clamp(left);
        this.cropT = clamp(top);
        this.cropR = clamp(right);
        this.cropB = clamp(bottom);
        invalidate();
    }

    public float[] getCropInsets() {
        return new float[]{cropL, cropT, cropR, cropB};
    }

    private float clamp(float v) {
        return Math.max(0f, Math.min(0.42f, v));
    }

    private void computePageRect() {
        if (pageBitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float pad = 24f;
        float s = Math.min((getWidth() - pad * 2f) / pageBitmap.getWidth(), (getHeight() - pad * 2f) / pageBitmap.getHeight());
        float dw = pageBitmap.getWidth() * s;
        float dh = pageBitmap.getHeight() * s;
        float l = (getWidth() - dw) / 2f;
        float t = (getHeight() - dh) / 2f;
        pageRect.set(l, t, l + dw, t + dh);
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

        canvas.drawBitmap(pageBitmap, null, pageRect, null);
        float cl = pageRect.left + cropL * pageRect.width();
        float ct = pageRect.top + cropT * pageRect.height();
        float cr = pageRect.right - cropR * pageRect.width();
        float cb = pageRect.bottom - cropB * pageRect.height();

        // Darkened trimmed margins
        canvas.drawRect(pageRect.left, pageRect.top, pageRect.right, ct, scrimPaint);
        canvas.drawRect(pageRect.left, cb, pageRect.right, pageRect.bottom, scrimPaint);
        canvas.drawRect(pageRect.left, ct, cl, cb, scrimPaint);
        canvas.drawRect(cr, ct, pageRect.right, cb, scrimPaint);

        canvas.drawRect(cl, ct, cr, cb, borderPaint);
        float midX = (cl + cr) / 2f;
        float midY = (ct + cb) / 2f;
        canvas.drawRoundRect(midX - 24f, ct - 7f, midX + 24f, ct + 7f, 7f, 7f, handlePaint);
        canvas.drawRoundRect(midX - 24f, cb - 7f, midX + 24f, cb + 7f, 7f, 7f, handlePaint);
        canvas.drawRoundRect(cl - 7f, midY - 24f, cl + 7f, midY + 24f, 7f, 7f, handlePaint);
        canvas.drawRoundRect(cr - 7f, midY - 24f, cr + 7f, midY + 24f, 7f, 7f, handlePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (pageRect.isEmpty()) return false;
        float x = event.getX();
        float y = event.getY();
        float cl = pageRect.left + cropL * pageRect.width();
        float ct = pageRect.top + cropT * pageRect.height();
        float cr = pageRect.right - cropR * pageRect.width();
        float cb = pageRect.bottom - cropB * pageRect.height();

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float tol = 42f;
                if (Math.abs(x - cl) < tol) dragEdge = 1;
                else if (Math.abs(y - ct) < tol) dragEdge = 2;
                else if (Math.abs(x - cr) < tol) dragEdge = 3;
                else if (Math.abs(y - cb) < tol) dragEdge = 4;
                else dragEdge = 0;
                if (dragEdge != 0) getParent().requestDisallowInterceptTouchEvent(true);
                return dragEdge != 0;
            case MotionEvent.ACTION_MOVE:
                if (dragEdge == 1) cropL = clamp((x - pageRect.left) / pageRect.width());
                else if (dragEdge == 2) cropT = clamp((y - pageRect.top) / pageRect.height());
                else if (dragEdge == 3) cropR = clamp((pageRect.right - x) / pageRect.width());
                else if (dragEdge == 4) cropB = clamp((pageRect.bottom - y) / pageRect.height());
                invalidate();
                if (listener != null) listener.onCropChanged(cropL, cropT, cropR, cropB);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragEdge = 0;
                return true;
        }
        return super.onTouchEvent(event);
    }
}
