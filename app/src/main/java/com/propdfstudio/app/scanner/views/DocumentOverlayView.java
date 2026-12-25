package com.propdfstudio.app.scanner.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Live translucent quadrilateral overlay drawn directly atop CameraX PreviewView,
 * highlighting detected document boundaries, corners, confidence color, and focus ring.
 */
public class DocumentOverlayView extends View {
    private float[] corners; // normalized [0..1] in preview view space
    private float confidence = 0f;
    private float stabilityProgress = 0f;
    private boolean hasDetection = false;

    private float focusX = -1f, focusY = -1f;
    private long focusShowUntil = 0L;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public DocumentOverlayView(Context context) {
        this(context, null);
    }

    public DocumentOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(6f);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        cornerPaint.setStyle(Paint.Style.FILL);
        cornerPaint.setColor(Color.WHITE);
        cornerStrokePaint.setStyle(Paint.Style.STROKE);
        cornerStrokePaint.setStrokeWidth(5f);

        focusPaint.setStyle(Paint.Style.STROKE);
        focusPaint.setColor(Color.WHITE);
        focusPaint.setStrokeWidth(4f);
    }

    public void updateDetection(boolean found, float[] normCorners, float confidence, float stabilityProgress) {
        this.hasDetection = found && normCorners != null && normCorners.length == 8;
        this.corners = this.hasDetection ? normCorners.clone() : null;
        this.confidence = confidence;
        this.stabilityProgress = stabilityProgress;
        postInvalidateOnAnimation();
    }

    public void showFocusRing(float x, float y) {
        this.focusX = x;
        this.focusY = y;
        this.focusShowUntil = System.currentTimeMillis() + 900L;
        invalidate();
        postDelayed(this::invalidate, 950L);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();

        if (hasDetection && corners != null) {
            int accent;
            if (confidence >= 0.68f) accent = Color.parseColor("#16A34A");      // Strong green
            else if (confidence >= 0.50f) accent = Color.parseColor("#2563EB"); // Confident blue
            else accent = Color.parseColor("#F59E0B");                          // Uncertain amber

            fillPaint.setColor(Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent)));
            strokePaint.setColor(accent);
            strokePaint.setStrokeWidth(5f + stabilityProgress * 4f);
            cornerStrokePaint.setColor(accent);

            path.reset();
            path.moveTo(corners[0] * w, corners[1] * h);
            path.lineTo(corners[2] * w, corners[3] * h);
            path.lineTo(corners[4] * w, corners[5] * h);
            path.lineTo(corners[6] * w, corners[7] * h);
            path.close();

            canvas.drawPath(path, fillPaint);
            canvas.drawPath(path, strokePaint);

            for (int i = 0; i < 8; i += 2) {
                float cx = corners[i] * w;
                float cy = corners[i + 1] * h;
                canvas.drawCircle(cx, cy, 13f, cornerPaint);
                canvas.drawCircle(cx, cy, 13f, cornerStrokePaint);
            }
        }

        // Tap-to-focus ring
        if (focusX >= 0 && focusY >= 0 && System.currentTimeMillis() < focusShowUntil) {
            canvas.drawCircle(focusX, focusY, 44f, focusPaint);
        }
    }
}
