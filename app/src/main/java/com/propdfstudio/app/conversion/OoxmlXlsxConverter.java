package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Color;
import android.util.Xml;

import com.propdfstudio.app.ProPdfApp;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java offline XLSX (OOXML) spreadsheet to PDF converter.
 * Parses workbook sheets, sharedStrings, inline strings, cached formula values,
 * and renders styled paginated tables with wide-sheet horizontal chunking.
 */
public final class OoxmlXlsxConverter {
    private OoxmlXlsxConverter() {
    }

    private static class SheetRef {
        final String name;
        final String targetPath;

        SheetRef(String name, String targetPath) {
            this.name = name;
            this.targetPath = targetPath;
        }
    }

    public static void convert(Context context, File xlsxFile, File outFile, ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (ZipFile zip = new ZipFile(xlsxFile);
             PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {

            List<String> sharedStrings = parseSharedStrings(zip);
            List<SheetRef> sheets = parseSheetRefs(zip);
            if (sheets.isEmpty()) {
                throw new IOException("Invalid XLSX file: no worksheets found.");
            }

            boolean firstSheet = true;
            for (SheetRef ref : sheets) {
                ZipEntry entry = zip.getEntry(ref.targetPath);
                if (entry == null) continue;
                List<List<String>> rows = parseWorksheet(zip, entry, sharedStrings);
                if (rows.isEmpty()) continue;

                if (!firstSheet) writer.newPage();
                firstSheet = false;

                writer.writeParagraph(ref.name, 14f, true, Color.parseColor("#172033"), 8f, 0);
                // Fit up to 7-8 cols comfortably in portrait, 11 in landscape
                int maxCols = opts.orientation == ConversionOptions.Orientation.LANDSCAPE ? 11 : 7;
                writer.writeTable(rows, true, maxCols);
            }
            writer.close();
            doc.save(outFile);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to parse XLSX spreadsheet: " + e.getMessage(), e);
        }
    }

    private static List<String> parseSharedStrings(ZipFile zip) {
        List<String> list = new ArrayList<>();
        ZipEntry entry = zip.getEntry("xl/sharedStrings.xml");
        if (entry == null) return list;
        try {
            byte[] xml = OoxmlDocxConverter.readZipBytes(zip, entry);
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            boolean inSi = false;
            boolean inT = false;
            StringBuilder sb = new StringBuilder();
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = OoxmlDocxConverter.localName(p.getName());
                    if ("si".equals(tag)) {
                        inSi = true;
                        sb.setLength(0);
                    } else if ("t".equals(tag) && inSi) {
                        inT = true;
                    }
                } else if (ev == XmlPullParser.TEXT && inT) {
                    String t = p.getText();
                    if (t != null) sb.append(t);
                } else if (ev == XmlPullParser.END_TAG) {
                    String tag = OoxmlDocxConverter.localName(p.getName());
                    if ("t".equals(tag)) inT = false;
                    else if ("si".equals(tag)) {
                        list.add(sb.toString());
                        inSi = false;
                    }
                }
                ev = p.next();
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static List<SheetRef> parseSheetRefs(ZipFile zip) {
        List<SheetRef> result = new ArrayList<>();
        Map<String, String> rels = OoxmlDocxConverter.parseRelationships(zip, "xl/_rels/workbook.xml.rels");
        ZipEntry wb = zip.getEntry("xl/workbook.xml");
        if (wb == null) return result;
        try {
            byte[] xml = OoxmlDocxConverter.readZipBytes(zip, wb);
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && "sheet".equals(OoxmlDocxConverter.localName(p.getName()))) {
                    String name = OoxmlDocxConverter.getAttr(p, "name");
                    String rId = OoxmlDocxConverter.getAttr(p, "id");
                    String target = rId != null ? rels.get(rId) : null;
                    if (target != null) {
                        String path = target.startsWith("/") ? target.substring(1) : "xl/" + target;
                        path = path.replace("xl/xl/", "xl/");
                        result.add(new SheetRef(name != null ? name : "Sheet", path));
                    }
                }
                ev = p.next();
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static List<List<String>> parseWorksheet(ZipFile zip, ZipEntry entry, List<String> sharedStrings) throws Exception {
        byte[] xml = OoxmlDocxConverter.readZipBytes(zip, entry);
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        p.setInput(new ByteArrayInputStream(xml), "UTF-8");

        TreeMap<Integer, TreeMap<Integer, String>> grid = new TreeMap<>();
        int maxCol = 0;
        int curRow = -1;
        int curCol = -1;
        String cellType = null;
        boolean inVal = false;
        boolean inInlineT = false;
        StringBuilder valBuf = new StringBuilder();

        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = OoxmlDocxConverter.localName(p.getName());
                if ("row".equals(tag)) {
                    String rAttr = OoxmlDocxConverter.getAttr(p, "r");
                    if (rAttr != null) {
                        try {
                            curRow = Integer.parseInt(rAttr) - 1;
                        } catch (NumberFormatException e) {
                            curRow++;
                        }
                    } else {
                        curRow++;
                    }
                    curCol = -1;
                } else if ("c".equals(tag)) {
                    String ref = OoxmlDocxConverter.getAttr(p, "r");
                    cellType = OoxmlDocxConverter.getAttr(p, "t");
                    if (ref != null) {
                        curCol = colIndexFromRef(ref);
                    } else {
                        curCol++;
                    }
                    valBuf.setLength(0);
                } else if ("v".equals(tag)) {
                    inVal = true;
                } else if ("t".equals(tag) && "inlineStr".equals(cellType)) {
                    inInlineT = true;
                }
            } else if (ev == XmlPullParser.TEXT && (inVal || inInlineT)) {
                String t = p.getText();
                if (t != null) valBuf.append(t);
            } else if (ev == XmlPullParser.END_TAG) {
                String tag = OoxmlDocxConverter.localName(p.getName());
                if ("v".equals(tag)) inVal = false;
                else if ("t".equals(tag)) inInlineT = false;
                else if ("c".equals(tag) && curRow >= 0 && curCol >= 0) {
                    String raw = valBuf.toString();
                    String display = raw;
                    if ("s".equals(cellType)) {
                        try {
                            int idx = Integer.parseInt(raw.trim());
                            if (idx >= 0 && idx < sharedStrings.size()) display = sharedStrings.get(idx);
                        } catch (NumberFormatException ignored) {
                        }
                    } else if ("b".equals(cellType)) {
                        display = "1".equals(raw.trim()) ? "TRUE" : "FALSE";
                    }
                    if (!display.isEmpty()) {
                        grid.computeIfAbsent(curRow, k -> new TreeMap<>()).put(curCol, display);
                        if (curCol > maxCol) maxCol = curCol;
                    }
                    cellType = null;
                }
            }
            ev = p.next();
        }

        List<List<String>> rows = new ArrayList<>();
        int colCount = Math.min(maxCol + 1, 60);
        for (Map.Entry<Integer, TreeMap<Integer, String>> rowEntry : grid.entrySet()) {
            List<String> row = new ArrayList<>(colCount);
            TreeMap<Integer, String> cells = rowEntry.getValue();
            for (int c = 0; c < colCount; c++) {
                String v = cells.get(c);
                row.add(v != null ? v : "");
            }
            rows.add(row);
            if (rows.size() >= 1500) break; // safety cap for huge exports
        }
        return rows;
    }

    private static int colIndexFromRef(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') col = col * 26 + (c - 'A' + 1);
            else if (c >= 'a' && c <= 'z') col = col * 26 + (c - 'a' + 1);
            else break;
        }
        return Math.max(0, col - 1);
    }
}
