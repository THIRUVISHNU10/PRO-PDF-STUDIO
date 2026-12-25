package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Xml;

import com.propdfstudio.app.ProPdfApp;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java offline DOCX (OOXML) to PDF converter using ZipFile + XmlPullParser + PDFBox-Android.
 * Preserves headings, bold/italic runs, font sizes/colors, lists, tables, page breaks, and embedded images.
 */
public final class OoxmlDocxConverter {
    private OoxmlDocxConverter() {
    }

    public static void convert(Context context, File docxFile, File outFile, ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (ZipFile zip = new ZipFile(docxFile);
             PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {

            Map<String, String> rels = parseRelationships(zip, "word/_rels/document.xml.rels");
            Map<String, Float> headingSizes = parseHeadingStyles(zip);

            ZipEntry docEntry = zip.getEntry("word/document.xml");
            if (docEntry == null) {
                throw new IOException("Invalid DOCX structure: missing word/document.xml.");
            }
            byte[] docXml = readZipBytes(zip, docEntry);
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            parser.setInput(new ByteArrayInputStream(docXml), "UTF-8");

            boolean inParagraph = false;
            boolean inRun = false;
            boolean inText = false;
            boolean inTable = false;
            boolean inRow = false;
            boolean inCell = false;

            boolean runBold = false;
            float runFontSize = 10.5f;
            int runColor = Color.parseColor("#172033");
            String paraStyle = null;
            boolean isListItem = false;
            boolean pageBreakPending = false;

            List<TextTablePdfWriter.Span> currentSpans = new ArrayList<>();
            List<List<String>> currentTableRows = new ArrayList<>();
            List<String> currentRowCells = new ArrayList<>();
            StringBuilder currentCellText = new StringBuilder();
            StringBuilder runText = new StringBuilder();

            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = localName(parser.getName());
                    switch (tag) {
                        case "tbl":
                            inTable = true;
                            currentTableRows.clear();
                            break;
                        case "tr":
                            if (inTable) {
                                inRow = true;
                                currentRowCells.clear();
                            }
                            break;
                        case "tc":
                            if (inRow) {
                                inCell = true;
                                currentCellText.setLength(0);
                            }
                            break;
                        case "p":
                            inParagraph = true;
                            paraStyle = null;
                            isListItem = false;
                            pageBreakPending = false;
                            currentSpans.clear();
                            break;
                        case "pStyle":
                            if (inParagraph) paraStyle = getAttr(parser, "val");
                            break;
                        case "numPr":
                            if (inParagraph) isListItem = true;
                            break;
                        case "r":
                            if (inParagraph) {
                                inRun = true;
                                runBold = false;
                                runFontSize = 10.5f;
                                runColor = Color.parseColor("#172033");
                                runText.setLength(0);
                            }
                            break;
                        case "b":
                            if (inRun) {
                                String v = getAttr(parser, "val");
                                runBold = (v == null || (!"0".equals(v) && !"false".equalsIgnoreCase(v)));
                            }
                            break;
                        case "sz":
                            if (inRun) {
                                String v = getAttr(parser, "val");
                                if (v != null) {
                                    try {
                                        float halfPt = Float.parseFloat(v);
                                        if (halfPt > 8 && halfPt < 160) runFontSize = halfPt / 2f;
                                    } catch (NumberFormatException ignored) {
                                    }
                                }
                            }
                            break;
                        case "color":
                            if (inRun) {
                                String hex = getAttr(parser, "val");
                                if (hex != null && hex.matches("[0-9A-Fa-f]{6}")) {
                                    try {
                                        runColor = Color.parseColor("#" + hex);
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                            break;
                        case "t":
                            if (inParagraph) inText = true;
                            break;
                        case "tab":
                            if (inCell) currentCellText.append("  ");
                            else if (inRun) runText.append("    ");
                            break;
                        case "br":
                            String brType = getAttr(parser, "type");
                            if ("page".equalsIgnoreCase(brType)) {
                                pageBreakPending = true;
                            } else {
                                if (inCell) currentCellText.append(" ");
                                else if (inRun) runText.append("\n");
                            }
                            break;
                        case "blip":
                            // Embedded image inside paragraph
                            String rId = getAttr(parser, "embed");
                            if (rId != null && rels.containsKey(rId)) {
                                String target = rels.get(rId);
                                if (target != null && !target.startsWith("http")) {
                                    String mediaPath = target.startsWith("/") ? target.substring(1) : "word/" + target;
                                    ZipEntry imgEntry = zip.getEntry(mediaPath);
                                    if (imgEntry != null) {
                                        renderEmbeddedImage(zip, imgEntry, writer);
                                    }
                                }
                            }
                            break;
                        default:
                            break;
                    }
                } else if (event == XmlPullParser.TEXT) {
                    if (inText) {
                        String t = parser.getText();
                        if (t != null) {
                            if (inCell) currentCellText.append(t);
                            else if (inRun) runText.append(t);
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String tag = localName(parser.getName());
                    switch (tag) {
                        case "t":
                            inText = false;
                            break;
                        case "r":
                            if (inRun && !inCell && runText.length() > 0) {
                                String text = runText.toString();
                                boolean heading = isHeadingStyle(paraStyle);
                                float size = heading ? resolveHeadingSize(paraStyle, headingSizes, runFontSize) : runFontSize;
                                boolean bold = runBold || heading;
                                currentSpans.add(new TextTablePdfWriter.Span(text, bold, size, runColor));
                            }
                            inRun = false;
                            runText.setLength(0);
                            break;
                        case "p":
                            if (pageBreakPending) {
                                writer.newPage();
                            }
                            if (inCell) {
                                if (currentCellText.length() > 0) currentCellText.append(" ");
                            } else if (inParagraph) {
                                if (!currentSpans.isEmpty()) {
                                    if (isListItem) {
                                        currentSpans.add(0, new TextTablePdfWriter.Span("• ", true, 10.5f, Color.parseColor("#2563EB")));
                                        writer.writeRichParagraph(currentSpans, 3.5f, 14f);
                                    } else {
                                        float spaceAfter = isHeadingStyle(paraStyle) ? 6f : 4.5f;
                                        if (isHeadingStyle(paraStyle)) writer.addSpacing(4f);
                                        writer.writeRichParagraph(currentSpans, spaceAfter, 0f);
                                    }
                                } else {
                                    writer.addSpacing(5f);
                                }
                            }
                            inParagraph = false;
                            break;
                        case "tc":
                            if (inCell) {
                                currentRowCells.add(currentCellText.toString().trim());
                                inCell = false;
                            }
                            break;
                        case "tr":
                            if (inRow) {
                                if (!currentRowCells.isEmpty()) {
                                    currentTableRows.add(new ArrayList<>(currentRowCells));
                                }
                                inRow = false;
                            }
                            break;
                        case "tbl":
                            if (inTable) {
                                if (!currentTableRows.isEmpty()) {
                                    writer.addSpacing(4f);
                                    writer.writeTable(currentTableRows, currentTableRows.size() > 1, 8);
                                    writer.addSpacing(6f);
                                }
                                inTable = false;
                            }
                            break;
                        default:
                            break;
                    }
                }
                event = parser.next();
            }

            writer.close();
            doc.save(outFile);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to parse DOCX document: " + e.getMessage(), e);
        }
    }

    private static void renderEmbeddedImage(ZipFile zip, ZipEntry entry, TextTablePdfWriter writer) {
        Bitmap bmp = null;
        try {
            byte[] bytes = readZipBytes(zip, entry);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp != null) {
                writer.writeImage(bmp, 0.85f);
            }
        } catch (Exception ignored) {
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }

    private static boolean isHeadingStyle(String style) {
        if (style == null) return false;
        String lower = style.toLowerCase();
        return lower.startsWith("heading") || lower.equals("title") || lower.equals("subtitle");
    }

    private static float resolveHeadingSize(String style, Map<String, Float> headingSizes, float fallback) {
        if (style != null && headingSizes.containsKey(style)) {
            return headingSizes.get(style);
        }
        if (style == null) return fallback;
        String l = style.toLowerCase();
        if (l.equals("title")) return 22f;
        if (l.equals("heading1") || l.equals("heading 1")) return 18f;
        if (l.equals("heading2") || l.equals("heading 2")) return 15f;
        if (l.equals("heading3") || l.equals("heading 3")) return 13f;
        return Math.max(12f, fallback);
    }

    private static Map<String, Float> parseHeadingStyles(ZipFile zip) {
        Map<String, Float> map = new HashMap<>();
        ZipEntry entry = zip.getEntry("word/styles.xml");
        if (entry == null) return map;
        try {
            byte[] xml = readZipBytes(zip, entry);
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            String styleId = null;
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = localName(p.getName());
                    if ("style".equals(tag)) styleId = getAttr(p, "styleId");
                    else if ("sz".equals(tag) && styleId != null) {
                        String v = getAttr(p, "val");
                        if (v != null) {
                            try {
                                map.put(styleId, Float.parseFloat(v) / 2f);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                } else if (ev == XmlPullParser.END_TAG && "style".equals(localName(p.getName()))) {
                    styleId = null;
                }
                ev = p.next();
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    static Map<String, String> parseRelationships(ZipFile zip, String relsPath) {
        Map<String, String> map = new HashMap<>();
        ZipEntry entry = zip.getEntry(relsPath);
        if (entry == null) return map;
        try {
            byte[] xml = readZipBytes(zip, entry);
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && "Relationship".equals(localName(p.getName()))) {
                    String id = getAttr(p, "Id");
                    String target = getAttr(p, "Target");
                    if (id != null && target != null) map.put(id, target);
                }
                ev = p.next();
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    static byte[] readZipBytes(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            return out.toByteArray();
        }
    }

    static String localName(String name) {
        if (name == null) return "";
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    static String getAttr(XmlPullParser p, String local) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            String n = localName(p.getAttributeName(i));
            if (local.equals(n)) return p.getAttributeValue(i);
        }
        return null;
    }
}
