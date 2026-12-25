package com.propdfstudio.app.utils;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;
import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.UUID;

public final class FileUtils {
    private static final String TEMP_DIR_NAME = "pdf_temp";
    private static final String EXPORTS_DIR_NAME = "exports";
    private static final long MAX_TEMP_AGE_MS = 7L * 24L * 60L * 60L * 1000L;

    private FileUtils() {
    }

    public static File getTempDir(Context context) {
        File dir = new File(context.getCacheDir(), TEMP_DIR_NAME);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getExportsDir(Context context) {
        File dir = new File(context.getFilesDir(), EXPORTS_DIR_NAME);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File createTempFile(Context context, String prefix, String extension) {
        String ext = extension.startsWith(".") ? extension : "." + extension;
        String safe = sanitizeFileName(prefix);
        return new File(getTempDir(context), safe + "_" + UUID.randomUUID().toString().substring(0, 8) + ext);
    }

    public static File createExportFile(Context context, String desiredName, String extension) {
        String ext = extension.startsWith(".") ? extension : "." + extension;
        String base = FormatUtils.stripExtension(sanitizeFileName(desiredName));
        if (base.isEmpty()) base = "ProPDF_Output";
        File dir = getExportsDir(context);
        File target = new File(dir, base + ext);
        int idx = 1;
        while (target.exists()) {
            target = new File(dir, base + "_" + idx + ext);
            idx++;
        }
        return target;
    }

    public static String sanitizeFileName(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "document";
        String cleaned = raw.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_");
        cleaned = cleaned.replaceAll("\\s+", " ");
        if (cleaned.length() > 120) cleaned = cleaned.substring(0, 120);
        return cleaned.isEmpty() ? "document" : cleaned;
    }

    public static String ensurePdfExtension(String name) {
        String safe = sanitizeFileName(name);
        if (!safe.toLowerCase(Locale.US).endsWith(".pdf")) {
            safe = safe + ".pdf";
        }
        return safe;
    }

    public static String getFileName(Context context, Uri uri) {
        if (uri == null) return "document.pdf";
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).getName();
        }
        ContentResolver cr = context.getContentResolver();
        try (Cursor cursor = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (col >= 0 && !cursor.isNull(col)) {
                    String name = cursor.getString(col);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null && !last.isEmpty() ? last : "document";
    }

    public static long getFileSize(Context context, Uri uri) {
        if (uri == null) return 0;
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).length();
        }
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int col = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (col >= 0 && !cursor.isNull(col)) {
                    return cursor.getLong(col);
                }
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    public static String getExtension(Context context, Uri uri, String fileName) {
        if (fileName != null) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                return fileName.substring(dot + 1).toLowerCase(Locale.US);
            }
        }
        if (uri != null) {
            String mime = context.getContentResolver().getType(uri);
            if (mime != null) {
                String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
                if (ext != null) return ext.toLowerCase(Locale.US);
            }
        }
        return "";
    }

    public static File copyUriToTempFile(Context context, Uri uri, String prefix) throws IOException {
        String name = getFileName(context, uri);
        String ext = getExtension(context, uri, name);
        if (ext.isEmpty()) ext = "bin";
        File dest = createTempFile(context, prefix + "_" + FormatUtils.stripExtension(name), ext);
        copyUriToFile(context, uri, dest);
        return dest;
    }

    public static void copyUriToFile(Context context, Uri uri, File dest) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Unable to open selected file stream.");
            copyStreamToFile(in, dest);
        }
    }

    public static void copyFileToUri(Context context, File source, Uri destUri) throws IOException {
        try (InputStream in = new FileInputStream(source);
             OutputStream out = context.getContentResolver().openOutputStream(destUri, "w")) {
            if (out == null) throw new IOException("Unable to open destination file for writing.");
            copyStream(in, out);
        }
    }

    public static void copyFile(File source, File dest) throws IOException {
        try (InputStream in = new FileInputStream(source);
             OutputStream out = new FileOutputStream(dest)) {
            copyStream(in, out);
        }
    }

    public static void copyStreamToFile(InputStream in, File dest) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (OutputStream out = new FileOutputStream(dest)) {
            copyStream(in, out);
        }
    }

    public static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    public static Uri saveFileToTreeUri(Context context, Uri treeUri, File source, String fileName, String mimeType) throws IOException {
        DocumentFile dir = DocumentFile.fromTreeUri(context, treeUri);
        if (dir == null || !dir.canWrite()) {
            throw new IOException("Cannot write to the selected folder.");
        }
        String safe = sanitizeFileName(fileName);
        DocumentFile target = dir.createFile(mimeType, safe);
        if (target == null) {
            throw new IOException("Failed to create file in selected folder.");
        }
        copyFileToUri(context, source, target.getUri());
        return target.getUri();
    }

    public static Uri saveImageToGallery(Context context, File imageFile, String displayName, String mimeType) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, sanitizeFileName(displayName));
        values.put(MediaStore.Images.Media.MIME_TYPE, mimeType);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ProPdfStudio");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        ContentResolver resolver = context.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Unable to create image entry in gallery.");
        try (InputStream in = new FileInputStream(imageFile);
             OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) throw new IOException("Unable to write image to gallery.");
            copyStream(in, out);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
        }
        return uri;
    }

    public static void tryPersistReadPermission(Context context, Uri uri) {
        try {
            context.getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
    }

    public static Uri getShareUri(Context context, File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
    }

    public static void sharePdf(Context context, File pdfFile, String title) {
        Uri uri = getShareUri(context, pdfFile);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/pdf");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT, title != null ? title : pdfFile.getName());
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(intent, "Share PDF"));
    }

    public static void shareImage(Context context, File imageFile, String mimeType) {
        Uri uri = getShareUri(context, imageFile);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeType);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(intent, "Share Image"));
    }

    public static long getDirSize(File dir) {
        if (dir == null || !dir.exists()) return 0;
        long total = 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            total += f.isDirectory() ? getDirSize(f) : f.length();
        }
        return total;
    }

    public static void clearTempFiles(Context context) {
        deleteContents(getTempDir(context));
    }

    public static void pruneOldTempFiles(Context context) {
        AppExecutors.io().execute(() -> {
            long cutoff = System.currentTimeMillis() - MAX_TEMP_AGE_MS;
            File[] files = getTempDir(context).listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f.lastModified() < cutoff) {
                    deleteRecursive(f);
                }
            }
        });
    }

    private static void deleteContents(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            deleteRecursive(f);
        }
    }

    private static void deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
