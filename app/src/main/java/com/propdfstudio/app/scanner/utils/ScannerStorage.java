package com.propdfstudio.app.scanner.utils;

import android.content.Context;

import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionDao;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.scanner.models.ScanPageModel;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Persistent local storage for scanner sessions and captured/processed page files.
 * Keeps original images intact so interrupted scans can always resume without data loss.
 */
public final class ScannerStorage {
    private static final String SCANS_DIR = "scans";

    private ScannerStorage() {
    }

    public static String newSessionId() {
        return "scan_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 6);
    }

    public static String defaultScanName() {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        return "Scan_" + ts;
    }

    public static File getSessionDir(Context context, String sessionId) {
        File dir = new File(new File(context.getFilesDir(), SCANS_DIR), sessionId);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File createOriginalImageFile(Context context, String sessionId) {
        return new File(getSessionDir(context, sessionId), "orig_" + UUID.randomUUID().toString().substring(0, 8) + ".jpg");
    }

    public static File createProcessedImageFile(Context context, String sessionId) {
        return new File(getSessionDir(context, sessionId), "proc_" + UUID.randomUUID().toString().substring(0, 8) + ".jpg");
    }

    public static File createThumbnailFile(Context context, String sessionId) {
        return new File(getSessionDir(context, sessionId), "thumb_" + UUID.randomUUID().toString().substring(0, 8) + ".jpg");
    }

    public static void saveDraftSessionSync(Context context, String sessionId, String name, List<ScanPageModel> pages) {
        ScanSessionDao dao = ProPdfDatabase.getInstance(context).scanSessionDao();
        ScanSessionEntity entity = dao.findByIdSync(sessionId);
        long now = System.currentTimeMillis();
        if (entity == null) {
            entity = new ScanSessionEntity(sessionId, name != null ? name : defaultScanName());
            entity.createdAt = now;
        }
        entity.documentName = name != null && !name.trim().isEmpty() ? name.trim() : entity.documentName;
        entity.pagesJson = ScanPageModel.listToJson(pages);
        entity.pageCount = pages == null ? 0 : pages.size();
        entity.previewThumbPath = (pages != null && !pages.isEmpty())
                ? (pages.get(0).thumbnailPath != null ? pages.get(0).thumbnailPath : pages.get(0).processedImagePath)
                : null;
        entity.isCompleted = false;
        entity.updatedAt = now;
        dao.upsert(entity);
    }

    public static void markSessionCompletedSync(Context context, String sessionId, String docName,
                                                List<ScanPageModel> pages, File pdfFile,
                                                boolean ocrEnabled, String pageSizeLabel) {
        ScanSessionDao dao = ProPdfDatabase.getInstance(context).scanSessionDao();
        ScanSessionEntity entity = dao.findByIdSync(sessionId);
        long now = System.currentTimeMillis();
        if (entity == null) {
            entity = new ScanSessionEntity(sessionId, docName);
            entity.createdAt = now;
        }
        entity.documentName = docName;
        entity.pagesJson = ScanPageModel.listToJson(pages);
        entity.pageCount = pages == null ? 0 : pages.size();
        entity.fileSizeBytes = pdfFile != null ? pdfFile.length() : 0;
        entity.previewThumbPath = (pages != null && !pages.isEmpty())
                ? (pages.get(0).thumbnailPath != null ? pages.get(0).thumbnailPath : pages.get(0).processedImagePath)
                : null;
        entity.exportedPdfPath = pdfFile != null ? pdfFile.getAbsolutePath() : null;
        entity.isCompleted = true;
        entity.ocrEnabled = ocrEnabled;
        entity.pageSizeLabel = pageSizeLabel;
        entity.updatedAt = now;
        dao.upsert(entity);
    }

    public static void deleteSessionFiles(Context context, String sessionId) {
        File dir = new File(new File(context.getFilesDir(), SCANS_DIR), sessionId);
        deleteRecursive(dir);
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
