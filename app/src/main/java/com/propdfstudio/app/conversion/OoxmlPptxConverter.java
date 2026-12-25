package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Xml;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.pdf.PdfEngine;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java offline PPTX (OOXML) presentation to PDF converter.
 * Renders one PDF page per slide preserving slide aspect ratio, background fills,
 * positioned shapes, text boxes, styling, bullet lists, and embedded slide images.
 */
public final class OoxmlPptxConverter {
    private static final float EMU_PER_POINT = 12700f;

    private OoxmlPptxConverter() {
    }

    private static class SlideElement {
        float x, y, w, h; // in PDF points (top-left origin)
        int fillColor = 0;
        boolean hasFill = false;
        String imageRelId;
        final List<Para> paragraphs = new ArrayList<>();
    }

    private static class Para {
        String text = "";
        boolean bold;
        float fontSizePt = 16f;
        int color = Color.parseColor("#172033");
        boolean isBullet;
    }

    public static void convert(Context context, File pptxFile, File outFile, ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        try (ZipFile zip = new ZipFile(pptxFile);
             PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly())) {

            float[] slideDimPt = parseSlideSizePt(zip);
            float slideW = slideDimPt[0];
            float slideH = slideDimPt[1];

            List<String> slidePaths = parseSlidePaths(zip);
            if (slidePaths.isEmpty()) {
                throw new IOException("Invalid PPTX file: no slides found.");
            }

            PDFont regular = PdfEngine.loadBestFont(doc);
            PDFont bold = PdfEngine.loadBestBoldFont(doc);

            for (String slidePath : slidePaths) {
                ZipEntry entry = zip.getEntry(slidePath);
                if (entry == null) continue;
                String relsPath = slidePath.replace("ppt/slides/", "ppt/slides/_rels/") + ".rels";
                Map<String, String> rels = OoxmlDocxConverter.parseRelationships(zip, relsPath);

                int[] bgColor = new int[]{Color.WHITE};
                List<SlideElement> elements = parseSlide(zip, entry, bgColor);

                PDRectangle pageRect = opts.pageSize == ConversionOptions.PageSize.ORIGINAL
                        ? new PDRectangle(slideW, slideH)
                        : opts.resolvePageRect(slideW, slideH);
                PDPage page = new PDPage(pageRect);
                doc.addPage(page);

                float margin = opts.pageSize == ConversionOptions.PageSize.ORIGINAL ? 0f : opts.marginPt;
                float availW = Math.max(10f, pageRect.getWidth() - margin * 2f);
                float availH = Math.max(10f, pageRect.getHeight() - margin * 2f);
                float scale = Math.min(availW / slideW, availH / slideH);
                float offsetX = (pageRect.getWidth() - slideW * scale) / 2f;
                float offsetY = (pageRect.getHeight() - slideH * scale) / 2f;

                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    // Slide background
                    cs.setNonStrokingColor(Color.red(bgColor[0]), Color.green(bgColor[0]), Color.blue(bgColor[0]));
                    cs.addRect(offsetX, offsetY, slideW * scale, slideH * scale);
                    cs.fill();

                    for (SlideElement el : elements) {
                        float ex = offsetX + el.x * scale;
                        float ew = el.w * scale;
                        float eh = el.h * scale;
                        float ey = offsetY + (slideH - el.y - el.h) * scale;

                        if (el.hasFill && ew > 1f && eh > 1f) {
                            cs.setNonStrokingColor(Color.red(el.fillColor), Color.green(el.fillColor), Color.blue(el.fillColor));
                            cs.addRect(ex, ey, ew, eh);
                            cs.fill();
                        }
                        if (el.imageRelId != null && rels.containsKey(el.imageRelId)) {
                            String target = rels.get(el.imageRelId);
                            if (target != null && !target.startsWith("http")) {
                                String mediaPath = target.startsWith("../") ? "ppt/" + target.substring(3) : "ppt/slides/" + target;
                                ZipEntry imgEntry = zip.getEntry(mediaPath);
                                if (imgEntry != null) {
                                    drawSlideImage(doc, cs, zip, imgEntry, ex, ey, ew, eh);
                                }
                            }
                        }
                        if (!el.paragraphs.isEmpty()) {
                            float padX = 6f * scale;
                            float cursorY = ey + eh - 6f * scale;
                            float boxW = Math.max(16f, ew - padX * 2f);
                            for (Para para : el.paragraphs) {
                                if (para.text.trim().isEmpty()) {
                                    cursorY -= para.fontSizePt * scale * 0.6f;
                                    continue;
                                }
                                PDFont f = para.bold ? bold : regular;
                                float fs = Math.max(6f, para.fontSizePt * scale);
                                String display = para.isBullet ? "• " + para.text.trim() : para.text.trim();
                                List<String> lines = wrapText(PdfEngine.safeText(f, display), f, fs, boxW);
                                cs.setNonStrokingColor(Color.red(para.color), Color.green(para.color), Color.blue(para.color));
                                for (String line : lines) {
                                    if (cursorY - fs < ey - 4f) break;
                                    cs.beginText();
                                    cs.setFont(f, fs);
                                    cs.newLineAtOffset(ex + padX, cursorY - fs);
                                    cs.showText(line);
                                    cs.endText();
                                    cursorY -= fs * 1.28f;
                                }
                                cursorY -= fs * 0.25f;
                            }
                        }
                    }
                }
            }
            doc.save(outFile);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to parse PPTX presentation: " + e.getMessage(), e);
        }
    }

    private static float[] parseSlideSizePt(ZipFile zip) {
        ZipEntry pres = zip.getEntry("ppt/presentation.xml");
        if (pres == null) return new float[]{720f, 405f}; // 16:9 default
        try {
            byte[] xml = OoxmlDocxConverter.readZipBytes(zip, pres);
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && "sldSz".equals(OoxmlDocxConverter.localName(p.getName()))) {
                    String cx = OoxmlDocxConverter.getAttr(p, "cx");
                    String cy = OoxmlDocxConverter.getAttr(p, "cy");
                    if (cx != null && cy != null) {
                        return new float[]{Float.parseFloat(cx) / EMU_PER_POINT, Float.parseFloat(cy) / EMU_PER_POINT};
                    }
                }
                ev = p.next();
            }
        } catch (Exception ignored) {
        }
        return new float[]{720f, 405f};
    }

    private static List<String> parseSlidePaths(ZipFile zip) {
        List<String> paths = new ArrayList<>();
        Map<String, String> rels = OoxmlDocxConverter.parseRelationships(zip, "ppt/_rels/presentation.xml.rels");
        ZipEntry pres = zip.getEntry("ppt/presentation.xml");
        if (pres != null) {
            try {
                byte[] xml = OoxmlDocxConverter.readZipBytes(zip, pres);
                XmlPullParser p = Xml.newPullParser();
                p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
                p.setInput(new ByteArrayInputStream(xml), "UTF-8");
                int ev = p.getEventType();
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && "sldId".equals(OoxmlDocxConverter.localName(p.getName()))) {
                        String rId = OoxmlDocxConverter.getAttr(p, "id");
                        // Prefer r:id attribute if separate from numeric id
                        for (int i = 0; i < p.getAttributeCount(); i++) {
                            if (p.getAttributeName(i).contains(":id")) {
                                rId = p.getAttributeValue(i);
                            }
                        }
                        if (rId != null && rels.containsKey(rId)) {
                            String t = rels.get(rId);
                            String path = t.startsWith("/") ? t.substring(1) : "ppt/" + t;
                            paths.add(path);
                        }
                    }
                    ev = p.next();
                }
            } catch (Exception ignored) {
            }
        }
        if (paths.isEmpty()) {
            // Fallback: enumerate slides in numeric order
            List<ZipEntry> entries = new ArrayList<>(Collections.list(zip.entries()));
            for (ZipEntry e : entries) {
                if (e.getName().matches("ppt/slides/slide\\d+\\.xml")) {
                    paths.add(e.getName());
                }
            }
            paths.sort((a, b) -> {
                int na = Integer.parseInt(a.replaceAll("\\D+", ""));
                int nb = Integer.parseInt(b.replaceAll("\\D+", ""));
                return Integer.compare(na, nb);
            });
        }
        return paths;
    }

    private static List<SlideElement> parseSlide(ZipFile zip, ZipEntry slideEntry, int[] bgColorOut) throws Exception {
        List<SlideElement> elements = new ArrayList<>();
        byte[] xml = OoxmlDocxConverter.readZipBytes(zip, slideEntry);
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        p.setInput(new ByteArrayInputStream(xml), "UTF-8");

        boolean inBg = false;
        boolean inSp = false;
        boolean inPic = false;
        boolean inSpPr = false;
        boolean inPara = false;
        boolean inRun = false;
        boolean inT = false;
        SlideElement cur = null;
        Para curPara = null;
        StringBuilder textBuf = new StringBuilder();
        boolean firstRunInPara = true;
        boolean hasAnyShapeOffset = false;

        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = OoxmlDocxConverter.localName(p.getName());
                switch (tag) {
                    case "bg":
                        inBg = true;
                        break;
                    case "sp":
                        inSp = true;
                        cur = new SlideElement();
                        hasAnyShapeOffset = false;
                        break;
                    case "pic":
                        inPic = true;
                        cur = new SlideElement();
                        hasAnyShapeOffset = false;
                        break;
                    case "spPr":
                        inSpPr = true;
                        break;
                    case "off":
                        if (cur != null && inSpPr) {
                            cur.x = parseEmuPt(OoxmlDocxConverter.getAttr(p, "x"));
                            cur.y = parseEmuPt(OoxmlDocxConverter.getAttr(p, "y"));
                            hasAnyShapeOffset = true;
                        }
                        break;
                    case "ext":
                        if (cur != null && inSpPr) {
                            cur.w = parseEmuPt(OoxmlDocxConverter.getAttr(p, "cx"));
                            cur.h = parseEmuPt(OoxmlDocxConverter.getAttr(p, "cy"));
                        }
                        break;
                    case "srgbClr":
                        String hex = OoxmlDocxConverter.getAttr(p, "val");
                        if (hex != null && hex.matches("[0-9A-Fa-f]{6}")) {
                            int col = Color.parseColor("#" + hex);
                            if (inBg) {
                                bgColorOut[0] = col;
                            } else if (cur != null && inSpPr && !inPara) {
                                cur.fillColor = col;
                                cur.hasFill = true;
                            } else if (curPara != null && inRun && firstRunInPara) {
                                curPara.color = col;
                            }
                        }
                        break;
                    case "blip":
                        if (inPic && cur != null) {
                            cur.imageRelId = OoxmlDocxConverter.getAttr(p, "embed");
                        }
                        break;
                    case "p":
                        if (inSp && cur != null) {
                            inPara = true;
                            curPara = new Para();
                            textBuf.setLength(0);
                            firstRunInPara = true;
                        }
                        break;
                    case "buChar":
                    case "buAutoNum":
                        if (curPara != null) curPara.isBullet = true;
                        break;
                    case "r":
                        if (inPara) inRun = true;
                        break;
                    case "rPr":
                        if (inRun && curPara != null) {
                            String sz = OoxmlDocxConverter.getAttr(p, "sz");
                            if (sz != null && firstRunInPara) {
                                try {
                                    float pt = Float.parseFloat(sz) / 100f;
                                    if (pt >= 6f && pt <= 96f) curPara.fontSizePt = pt;
                                } catch (NumberFormatException ignored) {
                                }
                            }
                            String b = OoxmlDocxConverter.getAttr(p, "b");
                            if ("1".equals(b) || "true".equalsIgnoreCase(b)) curPara.bold = true;
                        }
                        break;
                    case "t":
                        if (inPara) inT = true;
                        break;
                    default:
                        break;
                }
            } else if (ev == XmlPullParser.TEXT && inT) {
                String t = p.getText();
                if (t != null) textBuf.append(t);
            } else if (ev == XmlPullParser.END_TAG) {
                String tag = OoxmlDocxConverter.localName(p.getName());
                switch (tag) {
                    case "bg":
                        inBg = false;
                        break;
                    case "spPr":
                        inSpPr = false;
                        break;
                    case "t":
                        inT = false;
                        break;
                    case "r":
                        inRun = false;
                        firstRunInPara = false;
                        break;
                    case "p":
                        if (inPara && cur != null && curPara != null) {
                            curPara.text = textBuf.toString();
                            cur.paragraphs.add(curPara);
                        }
                        inPara = false;
                        curPara = null;
                        break;
                    case "sp":
                    case "pic":
                        if (cur != null) {
                            if (!hasAnyShapeOffset && !cur.paragraphs.isEmpty()) {
                                // Default layout box for inherited placeholder shapes
                                cur.x = 40f;
                                cur.y = elements.isEmpty() ? 40f : 120f + elements.size() * 60f;
                                cur.w = 640f;
                                cur.h = elements.isEmpty() ? 65f : 180f;
                            }
                            if (cur.w > 0 && cur.h > 0 && (cur.hasFill || cur.imageRelId != null || !cur.paragraphs.isEmpty())) {
                                elements.add(cur);
                            }
                        }
                        cur = null;
                        inSp = false;
                        inPic = false;
                        break;
                    default:
                        break;
                }
            }
            ev = p.next();
        }
        return elements;
    }

    private static void drawSlideImage(PDDocument doc, PDPageContentStream cs, ZipFile zip,
                                       ZipEntry entry, float x, float y, float w, float h) {
        Bitmap bmp = null;
        try {
            byte[] bytes = OoxmlDocxConverter.readZipBytes(zip, entry);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = bytes.length > 2_000_000 ? 2 : 1;
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp == null) return;
            PDImageXObject pdImg = JPEGFactory.createFromImage(doc, bmp, 0.85f);
            cs.drawImage(pdImg, x, y, w, h);
        } catch (Exception ignored) {
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }

    private static float parseEmuPt(String val) {
        if (val == null) return 0f;
        try {
            return Float.parseFloat(val) / EMU_PER_POINT;
        } catch (NumberFormatException e) {
            return 0f;
        }
    }

    private static List<String> wrapText(String text, PDFont font, float fontSize, float maxW) {
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            String cand = cur.length() == 0 ? w : cur + " " + w;
            float cw;
            try {
                cw = font.getStringWidth(cand) / 1000f * fontSize;
            } catch (Exception e) {
                cw = cand.length() * fontSize * 0.5f;
            }
            if (cw <= maxW || cur.length() == 0) {
                cur.setLength(0);
                cur.append(cand);
            } else {
                lines.add(cur.toString());
                cur.setLength(0);
                cur.append(w);
            }
        }
        if (cur.length() > 0) lines.add(cur.toString());
        return lines;
    }
}
