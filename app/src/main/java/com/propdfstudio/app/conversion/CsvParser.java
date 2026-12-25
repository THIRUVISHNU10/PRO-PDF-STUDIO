package com.propdfstudio.app.conversion;

import java.util.ArrayList;
import java.util.List;

/**
 * RFC-4180 compliant CSV parser supporting quoted fields, escaped quotes, and embedded newlines.
 */
public final class CsvParser {
    private CsvParser() {
    }

    public static List<List<String>> parse(String content) {
        List<List<String>> rows = new ArrayList<>();
        if (content == null || content.isEmpty()) return rows;
        // Strip UTF-8 BOM if present
        if (content.charAt(0) == '\uFEFF') {
            content = content.substring(1);
        }
        char delimiter = detectDelimiter(content);

        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int len = content.length();

        for (int i = 0; i < len; i++) {
            char c = content.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && content.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"' && field.length() == 0) {
                    inQuotes = true;
                } else if (c == delimiter) {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                } else if (c == '\r') {
                    if (i + 1 < len && content.charAt(i + 1) == '\n') i++;
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    if (!isRowEmpty(currentRow)) rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else if (c == '\n') {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    if (!isRowEmpty(currentRow)) rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else {
                    field.append(c);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString().trim());
            if (!isRowEmpty(currentRow)) rows.add(currentRow);
        }
        return rows;
    }

    private static char detectDelimiter(String sample) {
        int end = sample.indexOf('\n');
        String firstLine = end >= 0 ? sample.substring(0, end) : sample;
        int commas = countChar(firstLine, ',');
        int semis = countChar(firstLine, ';');
        int tabs = countChar(firstLine, '\t');
        if (tabs > commas && tabs >= semis) return '\t';
        if (semis > commas) return ';';
        return ',';
    }

    private static int countChar(String s, char target) {
        int count = 0;
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') q = !q;
            else if (!q && c == target) count++;
        }
        return count;
    }

    private static boolean isRowEmpty(List<String> row) {
        for (String cell : row) {
            if (!cell.isEmpty()) return false;
        }
        return true;
    }
}
