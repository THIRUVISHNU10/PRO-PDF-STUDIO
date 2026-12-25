package com.propdfstudio.app.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.propdfstudio.app.models.AnnotationItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive PDF Annotation overlay supporting Highlight, Underline, Freehand ink,
 * sticky Text Comments, and tap-to-delete selection.
 */
public class AnnotationCanvasView extends View {
    public enum Tool {
        HIGHLIGHT, UNDERLINE, FREEHAND, COMMENT, ERASE
    }

    public interface Listener {
        void onRequestComment(float normX, float normY);
        void onAnnotationsChanged();
    }

    private Bitmap pageBitmap;
    private int currentPageIndex = 0;
    private final RectF pageRect = new RectF();
    private Tool activeTool = Tool.HIGHLIGHT;
    private int activeColor = Color.parseColor("#F59E0B");
    private float activeStrokeNorm = 0.006f;

    private final List<AnnotationItem> pageAnnotations = new ArrayList<>();
    private AnnotationItem inProgress;
    private Listener listener;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint whitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public AnnotationCanvasView(Context context) {
        this(context, null);
    }

    public AnnotationCanvasView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        whitePaint.setColor(Color.WHITE);
        whitePaint.setStyle(Paint.Style.FILL);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setPageBitmap(Bitmap bmp, int pageIndex) {
        this.pageBitmap = bmp;
        this.currentPageIndex = pageIndex;
        computePageRect();
        invalidate();
    }

    public void setActiveTool(Tool tool) {
        this.activeTool = tool;
    }

    public void setActiveColor(int color) {
        this.activeColor = color;
    }

    public void setActiveStrokeNorm(float strokeNorm) {
        this.activeStrokeNorm = strokeNorm;
    }

    public void setPageAnnotations(List<AnnotationItem> items) {
        pageAnnotations.clear();
        if (items != null) pageAnnotations.addAll(items);
        invalidate();
    }

    public List<AnnotationItem> getPageAnnotations() {
        return pageAnnotations;
    }

    private void computePageRect() {
        if (pageBitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float pad = 16f;
        float availW = Math.max(1f, getWidth() - pad * 2f);
        float availH = Math.max(1f, getHeight() - pad * 2f);
        float s = Math.min(availW / pageBitmap.getWidth(), availH / pageBitmap.getHeight());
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
        canvas.drawRect(pageRect, whitePaint);
        canvas.drawBitmap(pageBitmap, null, pageRect, null);

        for (AnnotationItem a : pageAnnotations) {
            drawItem(canvas, a);
        }
        if (inProgress != null) {
            drawItem(canvas, inProgress);
        }
    }

    private void drawItem(Canvas canvas, AnnotationItem a) {
        if (a.type == AnnotationItem.Type.HIGHLIGHT) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(95, Color.red(a.color), Color.green(a.color), Color.blue(a.color)));
            canvas.drawRect(
                    pageRect.left + a.left * pageRect.width(),
                    pageRect.top + a.top * pageRect.height(),
                    pageRect.left + a.right * pageRect.width(),
                    pageRect.top + a.bottom * pageRect.height(),
                    paint);
        } else if (a.type == AnnotationItem.Type.UNDERLINE) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(a.color);
            paint.setStrokeWidth(Math.max(3f, a.strokeWidth * pageRect.width() * 0.6f));
            float y = pageRect.top + a.bottom * pageRect.height();
            canvas.drawLine(
                    pageRect.left + a.left * pageRect.width(), y,
                    pageRect.left + a.right * pageRect.width(), y, paint);
        } else if (a.type == AnnotationItem.Type.FREEHAND && a.points.size() >= 2) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(a.color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Math.max(2.5f, a.strokeWidth * pageRect.width()));
            Path path = new Path();
            PointF p0 = a.points.get(0);
            path.moveTo(pageRect.left + p0.x * pageRect.width(), pageRect.top + p0.y * pageRect.height());
            for (int i = 1; i < a.points.size(); i++) {
                PointF pt = a.points.get(i);
                path.lineTo(pageRect.left + pt.x * pageRect.width(), pageRect.top + pt.y * pageRect.height());
            }
            canvas.drawPath(path, paint);
        } else if (a.type == AnnotationItem.Type.COMMENT) {
            float x = pageRect.left + a.left * pageRect.width();
            float y = pageRect.top + a.top * pageRect.height();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(a.color);
            canvas.drawRoundRect(x, y, x + 36f, y + 36f, 8f, 8f, paint);
            Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
            txt.setColor(Color.WHITE);
            txt.setTextSize(22f);
            txt.setFakeBoldText(true);
            canvas.drawText("!", x + 14f, y + 26f, txt);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (pageBitmap == null || pageRect.isEmpty()) return false;
        float nx = Math.max(0f, Math.min(1f, (event.getX() - pageRect.left) / pageRect.width()));
        float ny = Math.max(0f, Math.min(1f, (event.getY() - pageRect.top) / pageRect.height()));

        if (activeTool == Tool.COMMENT) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP && pageRect.contains(event.getX(), event.getY())) {
                if (listener != null) listener.onRequestComment(nx, ny);
            }
            return true;
        }
        if (activeTool == Tool.ERASE) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                eraseAt(nx, ny);
            }
            return true;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!pageRect.contains(event.getX(), event.getY())) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                if (activeTool == Tool.HIGHLIGHT) {
                    inProgress = new AnnotationItem(currentPageIndex, AnnotationItem.Type.HIGHLIGHT, activeColor, activeStrokeNorm);
                    inProgress.left = nx;
                    inProgress.right = nx;
                    inProgress.top = Math.max(0f, ny - 0.015f);
                    inProgress.bottom = Math.min(1f, ny + 0.015f);
                } else if (activeTool == Tool.UNDERLINE) {
                    inProgress = new AnnotationItem(currentPageIndex, AnnotationItem.Type.UNDERLINE, activeColor, activeStrokeNorm);
                    inProgress.left = nx;
                    inProgress.right = nx;
                    inProgress.top = ny;
                    inProgress.bottom = ny;
                } else {
                    inProgress = new AnnotationItem(currentPageIndex, AnnotationItem.Type.FREEHAND, activeColor, activeStrokeNorm);
                    inProgress.points.add(new PointF(nx, ny));
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (inProgress != null) {
                    if (inProgress.type == AnnotationItem.Type.FREEHAND) {
                        inProgress.points.add(new PointF(nx, ny));
                    } else if (inProgress.type == AnnotationItem.Type.HIGHLIGHT) {
                        inProgress.right = nx;
                        float dy = Math.abs(ny - ((inProgress.top + inProgress.bottom) / 2f));
                        if (dy > 0.025f) {
                            inProgress.bottom = Math.max(inProgress.top + 0.025f, ny);
                        }
                    } else {
                        inProgress.right = nx;
                    }
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (inProgress != null) {
                    if (inProgress.type == AnnotationItem.Type.HIGHLIGHT || inProgress.type == AnnotationItem.Type.UNDERLINE) {
                        if (inProgress.right < inProgress.left) {
                            float tmp = inProgress.left;
                            inProgress.left = inProgress.right;
                            inProgress.right = tmp;
                        }
                        if (inProgress.right - inProgress.left < 0.01f) {
                            inProgress.right = Math.min(1f, inProgress.left + 0.12f);
                        }
                    }
                    boolean valid = inProgress.type != AnnotationItem.Type.FREEHAND || inProgress.points.size() >= 2;
                    if (valid) {
                        pageAnnotations.add(inProgress);
                        if (listener != null) listener.onAnnotationsChanged();
                    }
                    inProgress = null;
                    invalidate();
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void eraseAt(float nx, float ny) {
        for (int i = pageAnnotations.size() - 1; i >= 0; i--) {
            AnnotationItem a = pageAnnotations.get(i);
            boolean hit = false;
            if (a.type == AnnotationItem.Type.HIGHLIGHT || a.type == AnnotationItem.Type.UNDERLINE) {
                hit = nx >= a.left - 0.03f && nx <= a.right + 0.03f
                        && ny >= a.top - 0.03f && ny <= a.bottom + 0.03f;
            } else if (a.type == AnnotationItem.Type.COMMENT) {
                hit = Math.hypot(nx - a.left, ny - a.top) <= 0.07f;
            } else if (a.type == AnnotationItem.Type.FREEHAND) {
                for (PointF p : a.points) {
                    if (Math.hypot(nx - p.x, ny - p.y) <= 0.04f) {
                        hit = true;
                        break;
                    }
                }
            }
            if (hit) {
                pageAnnotations.remove(i);
                invalidate();
                if (listener != null) listener.onAnnotationsChanged();
                return;
            }
        }
    }
}
