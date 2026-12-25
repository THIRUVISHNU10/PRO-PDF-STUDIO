package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Color;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.utils.FileUtils;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Unified offline Multi-Format to PDF conversion orchestrator.
 * Supports: JPG, JPEG, PNG, WEBP, BMP, TXT, CSV, RTF, HTML, DOCX, XLSX, PPTX, and PDF pass-through.
 * Detects legacy binary OLE2 Office files (.doc/.xls/.ppt) honestly without uploading or faking extensions.
 */
public final class DocumentConverter {
    public static final Set<String> IMAGE_EXTENSIONS = new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "webp", "bmp"));
    public static final Set<String> TEXT_EXTENSIONS = new HashSet<>(Arrays.asList("txt", "log", "md"));
    public static final Set<String> SUPPORTED_OFFLINE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "bmp",
            "txt", "log", "md", "csv", "rtf", "html", "htm",
            "docx", "xlsx", "pptx", "pdf"
    ));
    public static final Set<String> LEGACY_BINARY_OFFICE = new HashSet<>(Arrays.asList("doc", "xls", "ppt"));

    public interface ProgressListener {
        void onProgress(String message, int percent);
    }

    private DocumentConverter() {
    }

    public static boolean isImageExtension(String ext) {
        return ext != null && IMAGE_EXTENSIONS.contains(ext.toLowerCase(Locale.US));
    }

    public static boolean isSupportedOffline(String ext, File file) {
        if (ext == null) return false;
        String lower = ext.toLowerCase(Locale.US);
        if (SUPPORTED_OFFLINE_EXTENSIONS.contains(lower)) return true;
        if (LEGACY_BINARY_OFFICE.contains(lower) && file != null && isZipFile(file)) {
            return true; // Actually OOXML file with legacy extension
        }
        return false;
    }

    public static String describeFormatSupport(String ext, File file) {
        if (ext == null || ext.isEmpty()) return "Unknown format";
        String lower = ext.toLowerCase(Locale.US);
        if (IMAGE_EXTENSIONS.contains(lower)) return "Image → PDF (offline)";
        if ("txt".equals(lower) || "log".equals(lower) || "md".equals(lower)) return "Text → PDF (selectable)";
        if ("csv".equals(lower)) return "Spreadsheet Table → PDF (offline)";
        if ("rtf".equals(lower)) return "Rich Text → PDF (offline)";
        if ("html".equals(lower) || "htm".equals(lower)) return "Web HTML → PDF (offline WebView)";
        if ("docx".equals(lower)) return "Word OOXML → PDF (offline)";
        if ("xlsx".equals(lower)) return "Excel OOXML → PDF (offline)";
        if ("pptx".equals(lower)) return "PowerPoint OOXML → PDF (offline)";
        if ("pdf".equals(lower)) return "PDF document";
        if (LEGACY_BINARY_OFFICE.contains(lower)) {
            if (file != null && isZipFile(file)) return "OOXML detected → PDF (offline)";
            return "Legacy binary Office (." + lower + "): save as ." + lower + "x for accurate offline conversion.";
        }
        return "Unsupported format (." + lower + ")";
    }

    public static void convertMultipleToSinglePdf(Context context, List<File> inputs,
                                                  List<String> extensions, File outFile,
                                                  ConversionOptions opts, ProgressListener listener) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        if (inputs == null || inputs.isEmpty()) {
            throw new IOException("No files selected for conversion.");
        }

        List<File> tempPdfs = new ArrayList<>();
        try {
            for (int i = 0; i < inputs.size(); i++) {
                File src = inputs.get(i);
                String ext = (extensions != null && i < extensions.size())
                        ? extensions.get(i).toLowerCase(Locale.US)
                        : extensionOf(src.getName());
                if (listener != null) {
                    listener.onProgress("Converting " + src.getName() + " (" + (i + 1) + "/" + inputs.size() + ")…",
                            (int) (((i) * 80.0) / inputs.size()));
                }
                if ("pdf".equals(ext)) {
                    tempPdfs.add(src);
                } else {
                    File singleOut = FileUtils.createTempFile(context, "conv_part_" + i, "pdf");
                    convertSingleFile(context, src, ext, singleOut, opts);
                    tempPdfs.add(singleOut);
                }
            }
            if (tempPdfs.size() == 1) {
                File only = tempPdfs.get(0);
                if (!only.equals(outFile)) {
                    FileUtils.copyFile(only, outFile);
                }
            } else {
                if (listener != null) listener.onProgress("Combining into final PDF…", 88);
                PdfEngine.mergePdfs(context, tempPdfs, outFile, null);
            }
            if (listener != null) listener.onProgress("Conversion complete", 100);
        } finally {
            for (File f : tempPdfs) {
                if (f != null && !inputs.contains(f) && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
    }

    public static void convertSingleFile(Context context, File src, String ext, File outFile,
                                         ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        String lower = ext == null ? extensionOf(src.getName()) : ext.toLowerCase(Locale.US);

        if (IMAGE_EXTENSIONS.contains(lower)) {
            ImageToPdfConverter.convertImages(context, Collections.singletonList(src), outFile, opts);
            return;
        }
        if (TEXT_EXTENSIONS.contains(lower)) {
            convertTxtToPdf(src, outFile, opts);
            return;
        }
        if ("csv".equals(lower)) {
            convertCsvToPdf(src, outFile, opts);
            return;
        }
        if ("rtf".equals(lower)) {
            convertRtfToPdf(src, outFile, opts);
            return;
        }
        if ("html".equals(lower) || "htm".equals(lower)) {
            HtmlToPdfConverter.convert(context, src, outFile, opts);
            return;
        }
        if ("docx".equals(lower)) {
            OoxmlDocxConverter.convert(context, src, outFile, opts);
            return;
        }
        if ("xlsx".equals(lower)) {
            OoxmlXlsxConverter.convert(context, src, outFile, opts);
            return;
        }
        if ("pptx".equals(lower)) {
            OoxmlPptxConverter.convert(context, src, outFile, opts);
            return;
        }
        if (LEGACY_BINARY_OFFICE.contains(lower)) {
            if (isZipFile(src)) {
                if ("doc".equals(lower)) OoxmlDocxConverter.convert(context, src, outFile, opts);
                else if ("xls".equals(lower)) OoxmlXlsxConverter.convert(context, src, outFile, opts);
                else OoxmlPptxConverter.convert(context, src, outFile, opts);
                return;
            }
            throw new IOException(
                    "Legacy binary Office 97-2003 (." + lower + ") cannot be converted accurately offline "
                            + "without uploading your private file to an external server.\n\n"
                            + "Pro PDF Studio is strictly offline-first to protect your privacy. "
                            + "Please re-save the file as ." + lower + "x (using Word, Excel, PowerPoint, or LibreOffice) "
                            + "and convert it here offline.");
        }
        throw new IOException("Unsupported format (." + lower + "). Supported offline formats: JPG, JPEG, PNG, WEBP, BMP, TXT, CSV, RTF, HTML, DOCX, XLSX, PPTX.");
    }

    private static void convertTxtToPdf(File txtFile, File outFile, ConversionOptions opts) throws IOException {
        String text = readTextFileUtf8(txtFile);
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {
            String[] lines = text.split("\\r?\\n", -1);
            for (String line : lines) {
                if (line.isEmpty()) {
                    writer.addSpacing(7f);
                } else {
                    writer.writeParagraph(line, 10.5f, false, Color.parseColor("#172033"), 2.5f, 0);
                }
            }
            writer.close();
            doc.save(outFile);
        }
    }

    private static void convertCsvToPdf(File csvFile, File outFile, ConversionOptions opts) throws IOException {
        String raw = readTextFileUtf8(csvFile);
        List<List<String>> rows = CsvParser.parse(raw);
        if (rows.isEmpty()) {
            throw new IOException("CSV file appears to be empty.");
        }
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {
            writer.writeParagraph(csvFile.getName(), 13f, true, Color.parseColor("#172033"), 8f, 0);
            int maxCols = opts.orientation == ConversionOptions.Orientation.LANDSCAPE ? 11 : 7;
            writer.writeTable(rows, true, maxCols);
            writer.close();
            doc.save(outFile);
        }
    }

    private static void convertRtfToPdf(File rtfFile, File outFile, ConversionOptions opts) throws IOException {
        String raw = readTextFileUtf8(rtfFile);
        List<RtfParser.RtfParagraph> paras = RtfParser.parse(raw);
        if (paras.isEmpty()) {
            throw new IOException("Could not extract readable content from RTF file.");
        }
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {
            int defaultColor = Color.parseColor("#172033");
            for (RtfParser.RtfParagraph p : paras) {
                if (p.runs.isEmpty()) {
                    writer.addSpacing(6f);
                } else {
                    List<TextTablePdfWriter.Span> spans = new ArrayList<>(p.runs.size());
                    for (RtfParser.StyledRun r : p.runs) {
                        spans.add(new TextTablePdfWriter.Span(r.text, r.bold, r.fontSizePt, defaultColor));
                    }
                    writer.writeRichParagraph(spans, 4f, 0f);
                }
            }
            writer.close();
            doc.save(outFile);
        }
    }

    public static String readTextFileUtf8(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file)) {
            long len = file.length();
            if (len > 15L * 1024 * 1024) {
                throw new IOException("Text file is too large (> 15 MB) for direct conversion.");
            }
            byte[] bytes = new byte[(int) len];
            int offset = 0;
            while (offset < bytes.length) {
                int r = fis.read(bytes, offset, bytes.length - offset);
                if (r == -1) break;
                offset += r;
            }
            // Strip UTF-16 BOM gracefully
            if (offset >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
                return new String(bytes, 2, offset - 2, StandardCharsets.UTF_16LE);
            }
            if (offset >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
                return new String(bytes, 2, offset - 2, StandardCharsets.UTF_16BE);
            }
            if (offset >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
                return new String(bytes, 3, offset - 3, StandardCharsets.UTF_8);
            }
            return new String(bytes, 0, offset, StandardCharsets.UTF_8);
        }
    }

    public static boolean isZipFile(File file) {
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] hdr = new byte[4];
            if (fis.read(hdr) != 4) return false;
            return hdr[0] == 0x50 && hdr[1] == 0x4B && hdr[2] == 0x03 && hdr[3] == 0x04;
        } catch (Exception e) {
            return false;
        }
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1).toLowerCase(Locale.US) : "";
    }
}
