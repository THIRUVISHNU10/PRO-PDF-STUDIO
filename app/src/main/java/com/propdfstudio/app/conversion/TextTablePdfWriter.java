package com.propdfstudio.app.conversion;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.propdfstudio.app.pdf.PdfEngine;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reusable PDFBox paginated writer for styled paragraphs, headings, lists, images, and tables.
 * Produces clean selectable vector PDFs offline.
 */
public class TextTablePdfWriter implements Closeable {
    public final PDDocument document;
    public final PDFont regularFont;
    public final PDFont boldFont;
    private final PDRectangle pageRect;
    private final float margin;
    private final float contentWidth;
    private final float topY;
    private final float bottomY;

    private PDPage currentPage;
    private PDPageContentStream cs;
    private float cursorY;

    public static class Span {
        public final String text;
        public final boolean bold;
        public final float fontSize;
        public final int color;

        public Span(String text, boolean bold, float fontSize, int color) {
            this.text = text;
            this.bold = bold;
            this.fontSize = fontSize;
            this.color = color;
        }
    }

    public TextTablePdfWriter(PDDocument document, ConversionOptions opts) throws IOException {
        this.document = document;
        this.regularFont = PdfEngine.loadBestFont(document);
        this.boldFont = PdfEngine.loadBestBoldFont(document);
        this.pageRect = opts.resolvePageRect(PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
        this.margin = Math.max(0f, Math.min(opts.marginPt, Math.min(pageRect.getWidth(), pageRect.getHeight()) * 0.25f));
        this.contentWidth = Math.max(100f, pageRect.getWidth() - this.margin * 2f);
        this.topY = pageRect.getHeight() - this.margin;
        this.bottomY = this.margin;
        newPage();
    }

    public float getContentWidth() {
        return contentWidth;
    }

    public void newPage() throws IOException {
        closeCurrentStream();
        currentPage = new PDPage(new PDRectangle(pageRect.getWidth(), pageRect.getHeight()));
        document.addPage(currentPage);
        cs = new PDPageContentStream(document, currentPage);
        cursorY = topY;
    }

    public void addSpacing(float pts) throws IOException {
        cursorY -= pts;
        if (cursorY < bottomY + 12f) newPage();
    }

    public void writeParagraph(String text, float fontSize, boolean bold, int color,
                               float spaceAfter, int align) throws IOException {
        if (text == null) return;
        PDFont font = bold ? boldFont : regularFont;
        String safe = PdfEngine.safeText(font, text);
        List<String> lines = wrapLines(safe, font, fontSize, contentWidth);
        if (lines.isEmpty()) {
            addSpacing(fontSize * 0.8f);
            return;
        }
        float lineHeight = fontSize * 1.38f;
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);

        for (String line : lines) {
            if (cursorY - lineHeight < bottomY) {
                newPage();
            }
            float x = margin;
            if (align == 1 || align == 2) {
                float w = measureWidth(line, font, fontSize);
                if (align == 1) x = margin + (contentWidth - w) / 2f;
                else x = margin + contentWidth - w;
            }
            cs.beginText();
            cs.setNonStrokingColor(r, g, b);
            cs.setFont(font, fontSize);
            cs.newLineAtOffset(x, cursorY - fontSize);
            cs.showText(line);
            cs.endText();
            cursorY -= lineHeight;
        }
        cursorY -= spaceAfter;
    }

    public void writeRichParagraph(List<Span> spans, float spaceAfter, float indentLeft) throws IOException {
        if (spans == null || spans.isEmpty()) {
            addSpacing(6f);
            return;
        }
        float maxW = Math.max(40f, contentWidth - indentLeft);
        // Word-wrap spans into visual lines
        List<List<Span>> lines = new ArrayList<>();
        List<Span> currentLine = new ArrayList<>();
        float currentLineW = 0f;

        for (Span span : spans) {
            PDFont font = span.bold ? boldFont : regularFont;
            String safe = PdfEngine.safeText(font, span.text);
            if (safe.isEmpty()) continue;
            String[] words = safe.split("(?<=\\s)|(?=\\s)");
            for (String word : words) {
                if (word.isEmpty()) continue;
                float w = measureWidth(word, font, span.fontSize);
                if (currentLineW + w > maxW && !currentLine.isEmpty() && !word.trim().isEmpty()) {
                    lines.add(currentLine);
                    currentLine = new ArrayList<>();
                    currentLineW = 0f;
                    if (word.trim().isEmpty()) continue;
                }
                if (w > maxW && word.length() > 1) {
                    // Hard-break super-long token
                    StringBuilder chunk = new StringBuilder();
                    for (int i = 0; i < word.length(); i++) {
                        String ch = String.valueOf(word.charAt(i));
                        float cw = measureWidth(chunk + ch, font, span.fontSize);
                        if (cw > maxW && chunk.length() > 0) {
                            currentLine.add(new Span(chunk.toString(), span.bold, span.fontSize, span.color));
                            lines.add(currentLine);
                            currentLine = new ArrayList<>();
                            currentLineW = 0f;
                            chunk.setLength(0);
                        }
                        chunk.append(ch);
                    }
                    if (chunk.length() > 0) {
                        currentLine.add(new Span(chunk.toString(), span.bold, span.fontSize, span.color));
                        currentLineW += measureWidth(chunk.toString(), font, span.fontSize);
                    }
                } else {
                    currentLine.add(new Span(word, span.bold, span.fontSize, span.color));
                    currentLineW += w;
                }
            }
        }
        if (!currentLine.isEmpty()) lines.add(currentLine);

        for (List<Span> line : lines) {
            float maxFont = 10.5f;
            for (Span s : line) if (s.fontSize > maxFont) maxFont = s.fontSize;
            float lh = maxFont * 1.4f;
            if (cursorY - lh < bottomY) newPage();
            float x = margin + indentLeft;
            for (Span s : line) {
                PDFont f = s.bold ? boldFont : regularFont;
                cs.beginText();
                cs.setNonStrokingColor(Color.red(s.color), Color.green(s.color), Color.blue(s.color));
                cs.setFont(f, s.fontSize);
                cs.newLineAtOffset(x, cursorY - maxFont);
                cs.showText(s.text);
                cs.endText();
                x += measureWidth(s.text, f, s.fontSize);
            }
            cursorY -= lh;
        }
        cursorY -= spaceAfter;
    }

    public void writeImage(Bitmap bmp, float maxWidthFraction) throws IOException {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return;
        float maxW = contentWidth * Math.max(0.1f, Math.min(1f, maxWidthFraction));
        float maxH = (topY - bottomY) * 0.72f;
        float scale = Math.min(maxW / bmp.getWidth(), maxH / bmp.getHeight());
        if (scale > 1f) scale = 1f;
        float drawW = bmp.getWidth() * scale;
        float drawH = bmp.getHeight() * scale;

        if (cursorY - drawH < bottomY) newPage();
        PDImageXObject img = JPEGFactory.createFromImage(document, bmp, 0.85f);
        float x = margin + (contentWidth - drawW) / 2f;
        cs.drawImage(img, x, cursorY - drawH, drawW, drawH);
        cursorY -= (drawH + 10f);
    }

    /**
     * Writes a clean vector table with optional horizontal column chunking for wide spreadsheets,
     * repeating header row on page breaks, alternating row shading, and selectable wrapped text.
     */
    public void writeTable(List<List<String>> rows, boolean firstRowIsHeader, int maxColsPerChunk) throws IOException {
        if (rows == null || rows.isEmpty()) return;
        int totalCols = 0;
        for (List<String> row : rows) {
            if (row.size() > totalCols) totalCols = row.size();
        }
        if (totalCols == 0) return;

        int colsPerChunk = Math.max(1, Math.min(totalCols, maxColsPerChunk));
        for (int startCol = 0; startCol < totalCols; startCol += colsPerChunk) {
            int endCol = Math.min(totalCols, startCol + colsPerChunk);
            if (startCol > 0) {
                newPage();
                writeParagraph("Columns " + (startCol + 1) + " – " + endCol, 9f, true,
                        Color.parseColor("#64748B"), 6f, 0);
            }
            writeTableChunk(rows, startCol, endCol, firstRowIsHeader);
        }
        cursorY -= 8f;
    }

    private void writeTableChunk(List<List<String>> rows, int startCol, int endCol, boolean firstRowIsHeader) throws IOException {
        int colCount = endCol - startCol;
        float fontSize = colCount > 8 ? 7.2f : (colCount > 5 ? 8.2f : 9f);
        float padX = 4.5f;
        float padY = 4f;
        float lineH = fontSize * 1.32f;

        // Estimate proportional column widths from content length
        float[] weights = new float[colCount];
        float sum = 0f;
        int sampleRows = Math.min(rows.size(), 60);
        for (int c = 0; c < colCount; c++) {
            int maxLen = 4;
            for (int r = 0; r < sampleRows; r++) {
                List<String> row = rows.get(r);
                int srcC = startCol + c;
                if (srcC < row.size() && row.get(srcC) != null) {
                    maxLen = Math.max(maxLen, Math.min(36, row.get(srcC).length()));
                }
            }
            weights[c] = maxLen + 2f;
            sum += weights[c];
        }
        float[] colWidths = new float[colCount];
        for (int c = 0; c < colCount; c++) {
            colWidths[c] = (weights[c] / sum) * contentWidth;
        }

        List<String> headerRow = firstRowIsHeader && !rows.isEmpty() ? rows.get(0) : null;
        for (int r = 0; r < rows.size(); r++) {
            boolean isHeader = firstRowIsHeader && r == 0;
            List<String> row = rows.get(r);
            List<List<String>> wrappedCells = new ArrayList<>(colCount);
            int maxLines = 1;
            PDFont font = isHeader ? boldFont : regularFont;
            for (int c = 0; c < colCount; c++) {
                int srcC = startCol + c;
                String cell = (srcC < row.size() && row.get(srcC) != null) ? row.get(srcC) : "";
                String safe = PdfEngine.safeText(font, cell);
                List<String> cellLines = wrapLines(safe, font, fontSize, Math.max(12f, colWidths[c] - padX * 2f));
                if (cellLines.size() > 8) cellLines = cellLines.subList(0, 8);
                wrappedCells.add(cellLines);
                if (cellLines.size() > maxLines) maxLines = cellLines.size();
            }
            float rowH = Math.max(fontSize + padY * 2f, maxLines * lineH + padY * 2f);

            if (cursorY - rowH < bottomY) {
                newPage();
                if (headerRow != null && r > 0) {
                    drawTableRow(headerRow, startCol, endCol, colWidths, fontSize, padX, padY, lineH, true, false);
                }
            }
            drawTableRow(row, startCol, endCol, colWidths, fontSize, padX, padY, lineH, isHeader, (!isHeader && r % 2 == 0));
        }
    }

    private void drawTableRow(List<String> row, int startCol, int endCol, float[] colWidths,
                              float fontSize, float padX, float padY, float lineH,
                              boolean isHeader, boolean shaded) throws IOException {
        int colCount = endCol - startCol;
        PDFont font = isHeader ? boldFont : regularFont;
        List<List<String>> wrapped = new ArrayList<>(colCount);
        int maxLines = 1;
        for (int c = 0; c < colCount; c++) {
            int srcC = startCol + c;
            String cell = (srcC < row.size() && row.get(srcC) != null) ? row.get(srcC) : "";
            List<String> lines = wrapLines(PdfEngine.safeText(font, cell), font, fontSize, Math.max(12f, colWidths[c] - padX * 2f));
            if (lines.size() > 8) lines = lines.subList(0, 8);
            wrapped.add(lines);
            if (lines.size() > maxLines) maxLines = lines.size();
        }
        float rowH = Math.max(fontSize + padY * 2f, maxLines * lineH + padY * 2f);
        float rowBottom = cursorY - rowH;

        if (isHeader) {
            cs.setNonStrokingColor(239, 246, 255);
            cs.addRect(margin, rowBottom, contentWidth, rowH);
            cs.fill();
        } else if (shaded) {
            cs.setNonStrokingColor(248, 250, 252);
            cs.addRect(margin, rowBottom, contentWidth, rowH);
            cs.fill();
        }

        float x = margin;
        cs.setStrokingColor(226, 232, 240);
        cs.setLineWidth(0.5f);
        for (int c = 0; c < colCount; c++) {
            float cw = colWidths[c];
            cs.addRect(x, rowBottom, cw, rowH);
            cs.stroke();

            List<String> lines = wrapped.get(c);
            float ty = cursorY - padY - fontSize;
            cs.setNonStrokingColor(isHeader ? 23 : 51, isHeader ? 32 : 65, isHeader ? 51 : 85);
            for (String line : lines) {
                cs.beginText();
                cs.setFont(font, fontSize);
                cs.newLineAtOffset(x + padX, ty);
                cs.showText(line);
                cs.endText();
                ty -= lineH;
            }
            x += cw;
        }
        cursorY = rowBottom;
    }

    public List<String> wrapLines(String text, PDFont font, float fontSize, float maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            String candidate = current.length() == 0 ? w : current + " " + w;
            if (measureWidth(candidate, font, fontSize) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
            } else {
                if (current.length() > 0) {
                    lines.add(current.toString());
                    current.setLength(0);
                }
                if (measureWidth(w, font, fontSize) <= maxWidth) {
                    current.append(w);
                } else {
                    // Break oversized word
                    StringBuilder part = new StringBuilder();
                    for (int i = 0; i < w.length(); i++) {
                        char ch = w.charAt(i);
                        if (measureWidth(part.toString() + ch, font, fontSize) > maxWidth && part.length() > 0) {
                            lines.add(part.toString());
                            part.setLength(0);
                        }
                        part.append(ch);
                    }
                    if (part.length() > 0) current.append(part);
                }
            }
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    private float measureWidth(String text, PDFont font, float fontSize) {
        try {
            return font.getStringWidth(text) / 1000f * fontSize;
        } catch (Exception e) {
            return text.length() * fontSize * 0.52f;
        }
    }

    private void closeCurrentStream() throws IOException {
        if (cs != null) {
            cs.close();
            cs = null;
        }
    }

    @Override
    public void close() throws IOException {
        closeCurrentStream();
    }
}
