package com.propdfstudio.app.utils;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class FormatUtils {
    private FormatUtils() {
    }

    public static String formatFileSize(long bytes) {
        if (bytes < 0) bytes = 0;
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String formatPageCount(int count) {
        if (count == 1) return "1 page";
        return count + " pages";
    }

    public static String formatTimestamp(long millis) {
        long now = System.currentTimeMillis();
        long diff = now - millis;
        if (diff >= 0 && diff < 60_000) return "Just now";
        if (diff >= 0 && diff < 3_600_000) return (diff / 60_000) + " min ago";
        if (diff >= 0 && diff < 86_400_000) return (diff / 3_600_000) + " hr ago";
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault());
        return df.format(new Date(millis));
    }

    public static String formatSelectedPages(List<Integer> oneBasedPages) {
        if (oneBasedPages == null || oneBasedPages.isEmpty()) return "None";
        List<Integer> sorted = new ArrayList<>(oneBasedPages);
        sorted.sort(Integer::compareTo);
        StringBuilder sb = new StringBuilder();
        int start = sorted.get(0);
        int prev = start;
        for (int i = 1; i < sorted.size(); i++) {
            int curr = sorted.get(i);
            if (curr == prev) continue;
            if (curr == prev + 1) {
                prev = curr;
            } else {
                appendRange(sb, start, prev);
                start = curr;
                prev = curr;
            }
        }
        appendRange(sb, start, prev);
        return sb.toString();
    }

    private static void appendRange(StringBuilder sb, int start, int end) {
        if (sb.length() > 0) sb.append(", ");
        if (start == end) sb.append(start);
        else sb.append(start).append("-").append(end);
    }

    public static String stripExtension(String name) {
        if (name == null) return "document";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    public static double calculateReductionPercent(long originalBytes, long compressedBytes) {
        if (originalBytes <= 0 || compressedBytes >= originalBytes) return 0.0;
        return ((originalBytes - compressedBytes) * 100.0) / originalBytes;
    }
}
