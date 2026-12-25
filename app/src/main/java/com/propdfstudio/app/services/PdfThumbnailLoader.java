package com.propdfstudio.app.services;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.widget.ImageView;

import com.propdfstudio.app.utils.AppExecutors;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Memory-efficient, thread-safe PDF page thumbnail & page renderer built on Android PdfRenderer.
 * Never loads all full-resolution pages simultaneously.
 */
public class PdfThumbnailLoader {
    private static PdfThumbnailLoader instance;

    private final LruCache<String, Bitmap> memoryCache;
    private final Map<String, RendererEntry> openRenderers = new LinkedHashMap<>(8, 0.75f, true);
    private static final int MAX_OPEN_RENDERERS = 4;

    private static class RendererEntry {
        final ParcelFileDescriptor pfd;
        final PdfRenderer renderer;
        final Object lock = new Object();
        final long fileLastModified;

        RendererEntry(ParcelFileDescriptor pfd, PdfRenderer renderer, long fileLastModified) {
            this.pfd = pfd;
            this.renderer = renderer;
            this.fileLastModified = fileLastModified;
        }

        void closeQuietly() {
            synchronized (lock) {
                try {
                    renderer.close();
                } catch (Exception ignored) {
                }
                try {
                    pfd.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private PdfThumbnailLoader() {
        long maxMemoryKb = Runtime.getRuntime().maxMemory() / 1024;
        int cacheSizeKb = (int) Math.min(32 * 1024, maxMemoryKb / 8);
        memoryCache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
    }

    public static synchronized PdfThumbnailLoader getInstance() {
        if (instance == null) {
            instance = new PdfThumbnailLoader();
        }
        return instance;
    }

    public void loadThumbnailInto(ImageView target, String filePath, int pageIndex,
                                  int rotationOffset, int targetWidthPx) {
        String baseKey = filePath + "#" + pageIndex + "@" + targetWidthPx + "r" + ((rotationOffset % 360 + 360) % 360);
        target.setTag(baseKey);

        Bitmap cached = memoryCache.get(baseKey);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageBitmap(null);

        AppExecutors.thumbnails().execute(() -> {
            if (!baseKey.equals(target.getTag())) return;
            Bitmap bmp;
            if (pageIndex < 0 || filePath == null || filePath.isEmpty()) {
                bmp = createBlankThumbnail(targetWidthPx);
            } else {
                bmp = renderPage(filePath, pageIndex, targetWidthPx, rotationOffset);
            }
            if (bmp != null) {
                memoryCache.put(baseKey, bmp);
                AppExecutors.main(() -> {
                    if (baseKey.equals(target.getTag())) {
                        target.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    public Bitmap renderPage(String filePath, int pageIndex, int targetWidthPx, int rotationOffset) {
        RendererEntry entry = getOrOpenRenderer(filePath);
        if (entry == null) return null;
        synchronized (entry.lock) {
            if (pageIndex < 0 || pageIndex >= entry.renderer.getPageCount()) return null;
            PdfRenderer.Page page = null;
            try {
                page = entry.renderer.openPage(pageIndex);
                int srcW = page.getWidth();
                int srcH = page.getHeight();
                if (srcW <= 0 || srcH <= 0) return null;

                float scale = (float) targetWidthPx / Math.max(1, srcW);
                int outW = Math.max(1, Math.round(srcW * scale));
                int outH = Math.max(1, Math.round(srcH * scale));

                // Clamp memory safely for huge posters or zoomed requests
                long pixels = (long) outW * outH;
                long maxPixels = 2600L * 3600L;
                if (pixels > maxPixels) {
                    double down = Math.sqrt((double) maxPixels / pixels);
                    outW = Math.max(1, (int) (outW * down));
                    outH = Math.max(1, (int) (outH * down));
                }

                Bitmap bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);

                int rot = ((rotationOffset % 360) + 360) % 360;
                if (rot != 0) {
                    Matrix matrix = new Matrix();
                    matrix.postRotate(rot);
                    Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                    if (rotated != bitmap) bitmap.recycle();
                    bitmap = rotated;
                }
                return bitmap;
            } catch (OutOfMemoryError | Exception e) {
                return null;
            } finally {
                if (page != null) {
                    try {
                        page.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    public int getPageCount(String filePath) {
        RendererEntry entry = getOrOpenRenderer(filePath);
        if (entry == null) return 0;
        synchronized (entry.lock) {
            return entry.renderer.getPageCount();
        }
    }

    public Bitmap createBlankThumbnail(int widthPx) {
        int h = Math.max(1, Math.round(widthPx * 1.414f));
        Bitmap bmp = Bitmap.createBitmap(Math.max(1, widthPx), h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.WHITE);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.parseColor("#E5E7EB"));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        c.drawRect(1, 1, bmp.getWidth() - 1, bmp.getHeight() - 1, p);
        return bmp;
    }

    private synchronized RendererEntry getOrOpenRenderer(String filePath) {
        File file = new File(filePath);
        if (!file.exists() || file.length() == 0) return null;
        long mtime = file.lastModified();
        RendererEntry existing = openRenderers.get(filePath);
        if (existing != null) {
            if (existing.fileLastModified == mtime) return existing;
            openRenderers.remove(filePath);
            existing.closeQuietly();
        }
        if (openRenderers.size() >= MAX_OPEN_RENDERERS) {
            String oldestKey = openRenderers.keySet().iterator().next();
            RendererEntry oldest = openRenderers.remove(oldestKey);
            if (oldest != null) oldest.closeQuietly();
        }
        try {
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer renderer = new PdfRenderer(pfd);
            RendererEntry entry = new RendererEntry(pfd, renderer, mtime);
            openRenderers.put(filePath, entry);
            return entry;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    public synchronized void evictFile(String filePath) {
        RendererEntry entry = openRenderers.remove(filePath);
        if (entry != null) entry.closeQuietly();
        memoryCache.evictAll();
    }

    public synchronized void clearCache() {
        memoryCache.evictAll();
    }

    public synchronized void releaseAll() {
        for (RendererEntry e : openRenderers.values()) {
            e.closeQuietly();
        }
        openRenderers.clear();
        memoryCache.evictAll();
    }
}
