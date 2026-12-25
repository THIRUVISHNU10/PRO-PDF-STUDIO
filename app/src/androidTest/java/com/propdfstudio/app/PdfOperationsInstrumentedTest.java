package com.propdfstudio.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.propdfstudio.app.compression.PdfCompressionEngine;
import com.propdfstudio.app.conversion.ConversionOptions;
import com.propdfstudio.app.conversion.DocumentConverter;
import com.propdfstudio.app.models.AnnotationItem;
import com.propdfstudio.app.models.CompressionLevel;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.models.PageRange;
import com.propdfstudio.app.pdf.PdfEngine;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RunWith(AndroidJUnit4.class)
public class PdfOperationsInstrumentedTest {
    private Context ctx;
    private File workDir;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ProPdfApp.ensurePdfBoxInitialized(ctx);
        workDir = new File(ctx.getCacheDir(), "inst_tests");
        if (!workDir.exists()) workDir.mkdirs();
    }

    private File makeSamplePdf(String name, int pageCount, boolean includeLargeImage) throws Exception {
        File f = new File(workDir, name);
        try (PDDocument doc = new PDDocument()) {
            for (int i = 1; i <= pageCount; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 20);
                    cs.newLineAtOffset(50, 760);
                    cs.showText("Sample " + name + " Page " + i);
                    cs.endText();
                    if (includeLargeImage && i == 1) {
                        // Photographic-style rich gradient + noise texture so Flate isn't trivially tiny
                        Bitmap bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888);
                        int[] pixels = new int[1200 * 900];
                        java.util.Random rng = new java.util.Random(42);
                        for (int y = 0; y < 900; y++) {
                            for (int x = 0; x < 1200; x++) {
                                int r = (int) ((x * 255.0 / 1200) * 0.7 + rng.nextInt(70));
                                int g = (int) ((y * 255.0 / 900) * 0.7 + rng.nextInt(70));
                                int b = (int) (((x + y) * 255.0 / 2100) * 0.6 + rng.nextInt(90));
                                pixels[y * 1200 + x] = Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
                            }
                        }
                        bmp.setPixels(pixels, 0, 1200, 0, 0, 1200, 900);
                        PDImageXObject img = LosslessFactory.createFromImage(doc, bmp);
                        cs.drawImage(img, 50, 300, 480, 360);
                        bmp.recycle();
                    }
                }
            }
            doc.save(f);
        }
        return f;
    }

    private String readPdfText(File f) throws Exception {
        try (PDDocument doc = PDDocument.load(f)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    public void testMergeSplitExtractDeleteDuplicateRotateReorderInsert() throws Exception {
        File p1 = makeSamplePdf("docA.pdf", 3, false);
        File p2 = makeSamplePdf("docB.pdf", 2, false);

        // Merge
        File merged = new File(workDir, "merged.pdf");
        PdfEngine.mergePdfs(ctx, Arrays.asList(p1, p2), merged, null);
        assertEquals(5, PdfEngine.getPageCount(ctx, merged, null));

        // Search text inside merged PDF
        List<PdfEngine.SearchHit> hits = PdfEngine.searchTextInPdf(ctx, merged, "docB.pdf", null);
        assertEquals(2, hits.size());

        // Split by ranges
        File splitDir = new File(workDir, "split_out");
        List<File> splitFiles = PdfEngine.splitByRanges(ctx, merged,
                Arrays.asList(new PageRange(1, 2), new PageRange(3, 5)), splitDir, "out", null, null);
        assertEquals(2, splitFiles.size());
        assertEquals(2, PdfEngine.getPageCount(ctx, splitFiles.get(0), null));
        assertEquals(3, PdfEngine.getPageCount(ctx, splitFiles.get(1), null));

        // Extract
        File extracted = new File(workDir, "extracted.pdf");
        PdfEngine.extractPages(ctx, merged, Arrays.asList(0, 4), extracted, null);
        assertEquals(2, PdfEngine.getPageCount(ctx, extracted, null));

        // Duplicate + Rotate + Delete + Reorder + Insert Blank via PageModels
        List<PageModel> session = new ArrayList<>();
        for (int i = 0; i < 4; i++) session.add(new PageModel(merged.getAbsolutePath(), i, 0, "Page " + (i + 1), false));
        // Duplicate page 2 right after page 2
        session.add(2, session.get(1).duplicate("Page 2 Copy"));
        // Rotate ONLY the copy 90 degrees
        session.get(2).rotationOffset = 90;
        // Delete page 4 (now index 4)
        session.remove(4);
        // Insert blank page at start
        session.add(0, PageModel.createBlank(595f, 842f));
        File edited = new File(workDir, "edited.pdf");
        PdfEngine.buildFromPageModels(ctx, session, edited, null, null);
        assertEquals(5, PdfEngine.getPageCount(ctx, edited, null));
        try (PDDocument d = PDDocument.load(edited)) {
            // Verify copy rotation didn't leak onto original page 2!
            assertEquals(0, d.getPage(2).getRotation());
            assertEquals(90, d.getPage(3).getRotation());
        }
    }

    @Test
    public void testCompressionPresets() throws Exception {
        File heavy = makeSamplePdf("heavy.pdf", 2, true);
        PdfCompressionEngine engine = new PdfCompressionEngine();
        File low = new File(workDir, "comp_low.pdf");
        File high = new File(workDir, "comp_high.pdf");

        PdfCompressionEngine.CompressionResult rLow = engine.compress(ctx, heavy, low, CompressionLevel.LOW, null, null);
        PdfCompressionEngine.CompressionResult rHigh = engine.compress(ctx, heavy, high, CompressionLevel.HIGH, null, null);
        assertTrue("LOW should shrink noisy photo PDF (" + rLow.compressedSizeBytes + " vs " + heavy.length()
                        + ", inspected=" + rLow.imagesInspected + ", opt=" + rLow.imagesOptimized + ", note=" + rLow.explanation + ")",
                rLow.compressedSizeBytes < heavy.length());
        assertTrue("HIGH should be <= LOW (" + rHigh.compressedSizeBytes + " vs " + rLow.compressedSizeBytes + ")",
                rHigh.compressedSizeBytes <= rLow.compressedSizeBytes);
        assertTrue(readPdfText(high).contains("Sample heavy.pdf Page 1")); // selectable text preserved!
    }

    @Test
    public void testWatermarkNumbersProtectUnlockAnnotateSignatureCrop() throws Exception {
        File src = makeSamplePdf("base.pdf", 2, false);

        // Watermark
        File wm = new File(workDir, "wm.pdf");
        PdfEngine.WatermarkOptions wOpts = new PdfEngine.WatermarkOptions();
        wOpts.text = "DRAFT";
        PdfEngine.applyWatermark(ctx, src, wm, wOpts, null);
        assertTrue(wm.length() > src.length());

        // Page numbers
        File num = new File(workDir, "num.pdf");
        PdfEngine.applyPageNumbers(ctx, src, num, new PdfEngine.PageNumberOptions(), null);
        assertTrue(readPdfText(num).contains("Page 1 of 2"));

        // Protect & Unlock
        File locked = new File(workDir, "locked.pdf");
        PdfEngine.protectPdf(ctx, src, locked, "secret123", "owner456", true, false, false, true);
        assertTrue(PdfEngine.inspectPdf(ctx, locked, null).encrypted);
        assertTrue(PdfEngine.inspectPdf(ctx, locked, "secret123").valid);
        File unlocked = new File(workDir, "unlocked.pdf");
        PdfEngine.unlockPdf(ctx, locked, "secret123", unlocked);
        assertFalse(PdfEngine.inspectPdf(ctx, unlocked, null).encrypted);

        // Annotation
        AnnotationItem hl = new AnnotationItem(0, AnnotationItem.Type.HIGHLIGHT, Color.YELLOW, 0.006f);
        hl.left = 0.1f; hl.top = 0.1f; hl.right = 0.5f; hl.bottom = 0.15f;
        AnnotationItem ink = new AnnotationItem(0, AnnotationItem.Type.FREEHAND, Color.BLUE, 0.006f);
        ink.points.add(new PointF(0.2f, 0.3f)); ink.points.add(new PointF(0.4f, 0.35f));
        AnnotationItem note = new AnnotationItem(0, AnnotationItem.Type.COMMENT, Color.RED, 0.005f);
        note.left = 0.1f; note.top = 0.5f; note.text = "Check this clause";
        File annotated = new File(workDir, "annotated.pdf");
        PdfEngine.applyAnnotations(ctx, src, annotated, Arrays.asList(hl, ink, note), null);
        assertEquals(2, PdfEngine.getPageCount(ctx, annotated, null));

        // Signature
        Bitmap sigBmp = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(sigBmp);
        Paint p = new Paint(); p.setColor(Color.BLUE); p.setStrokeWidth(5f);
        c.drawLine(10, 60, 190, 20, p);
        File sigPng = new File(workDir, "sig.png");
        try (FileOutputStream fos = new FileOutputStream(sigPng)) {
            sigBmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        }
        sigBmp.recycle();
        PdfEngine.SignaturePlacement sp = new PdfEngine.SignaturePlacement();
        sp.signaturePng = sigPng;
        sp.targetPages = new HashSet<>(Collections.singletonList(0));
        sp.normLeft = 0.5f; sp.normTop = 0.7f; sp.normWidth = 0.3f; sp.normHeight = 0.1f;
        File signed = new File(workDir, "signed.pdf");
        PdfEngine.applySignature(ctx, src, signed, sp, null);
        assertEquals(2, PdfEngine.getPageCount(ctx, signed, null));

        // Crop
        File cropped = new File(workDir, "cropped.pdf");
        PdfEngine.applyCrop(ctx, src, cropped, null, 0.1f, 0.1f, 0.1f, 0.1f);
        assertEquals(2, PdfEngine.getPageCount(ctx, cropped, null));
    }

    @Test
    public void testConversionsTxtCsvRtfHtmlDocxXlsxPptxImages() throws Exception {
        ConversionOptions opts = new ConversionOptions();

        // Images (JPG, PNG, WEBP)
        Bitmap b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.rgb(37, 99, 235));
        for (String ext : new String[]{"jpg", "png", "webp"}) {
            File img = new File(workDir, "test." + ext);
            try (FileOutputStream fos = new FileOutputStream(img)) {
                Bitmap.CompressFormat cf = "png".equals(ext) ? Bitmap.CompressFormat.PNG
                        : ("webp".equals(ext) ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG);
                b.compress(cf, 90, fos);
            }
            File out = new File(workDir, "img_" + ext + ".pdf");
            DocumentConverter.convertSingleFile(ctx, img, ext, out, opts);
            assertEquals(1, PdfEngine.getPageCount(ctx, out, null));
        }
        b.recycle();

        // TXT
        File txt = writeText("sample.txt", "Hello offline Pro PDF Studio!\nSecond paragraph.");
        File txtPdf = new File(workDir, "txt.pdf");
        DocumentConverter.convertSingleFile(ctx, txt, "txt", txtPdf, opts);
        assertTrue(readPdfText(txtPdf).contains("Pro PDF Studio"));

        // CSV
        File csv = writeText("sample.csv", "Product,Qty,Price\nNotebook,5,10\nPen,20,2");
        File csvPdf = new File(workDir, "csv.pdf");
        DocumentConverter.convertSingleFile(ctx, csv, "csv", csvPdf, opts);
        assertTrue(readPdfText(csvPdf).contains("Notebook"));

        // RTF
        File rtf = writeText("sample.rtf", "{\\rtf1\\ansi\\b Bold Header\\b0\\par Body text here}");
        File rtfPdf = new File(workDir, "rtf.pdf");
        DocumentConverter.convertSingleFile(ctx, rtf, "rtf", rtfPdf, opts);
        assertTrue(readPdfText(rtfPdf).contains("Bold Header"));

        // HTML
        File html = writeText("sample.html", "<html><body><h1>Offline HTML</h1><p>Works without internet.</p></body></html>");
        File htmlPdf = new File(workDir, "html.pdf");
        DocumentConverter.convertSingleFile(ctx, html, "html", htmlPdf, opts);
        assertTrue(htmlPdf.length() > 0 && PdfEngine.getPageCount(ctx, htmlPdf, null) >= 1);

        // Minimal valid DOCX
        File docx = createZip("sample.docx",
                "word/document.xml",
                "<?xml version=\"1.0\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                        + "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>DOCX Title</w:t></w:r></w:p>"
                        + "<w:p><w:r><w:t>Paragraph inside DOCX.</w:t></w:r></w:p>"
                        + "</w:body></w:document>");
        File docxPdf = new File(workDir, "docx.pdf");
        DocumentConverter.convertSingleFile(ctx, docx, "docx", docxPdf, opts);
        assertTrue(readPdfText(docxPdf).contains("DOCX Title"));

        // Minimal valid XLSX
        File xlsx = createZip("sample.xlsx",
                "xl/workbook.xml",
                "<?xml version=\"1.0\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Sales\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels",
                "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
                "xl/sharedStrings.xml",
                "<?xml version=\"1.0\"?><sst><si><t>Region</t></si><si><t>North</t></si></sst>",
                "xl/worksheets/sheet1.xml",
                "<?xml version=\"1.0\"?><worksheet><sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c></row><row r=\"2\"><c r=\"A2\" t=\"s\"><v>1</v></c></row></sheetData></worksheet>");
        File xlsxPdf = new File(workDir, "xlsx.pdf");
        DocumentConverter.convertSingleFile(ctx, xlsx, "xlsx", xlsxPdf, opts);
        assertTrue(readPdfText(xlsxPdf).contains("North"));

        // Minimal valid PPTX
        File pptx = createZip("sample.pptx",
                "ppt/presentation.xml",
                "<?xml version=\"1.0\"?><p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"><p:sldSz cx=\"9144000\" cy=\"5143500\"/></p:presentation>",
                "ppt/slides/slide1.xml",
                "<?xml version=\"1.0\"?><p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><p:cSld><p:spTree><p:sp><p:spPr><a:xfrm><a:off x=\"500000\" y=\"500000\"/><a:ext cx=\"6000000\" cy=\"1000000\"/></a:xfrm></p:spPr><p:txBody><a:p><a:r><a:rPr sz=\"3200\" b=\"1\"/><a:t>Slide One Title</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>");
        File pptxPdf = new File(workDir, "pptx.pdf");
        DocumentConverter.convertSingleFile(ctx, pptx, "pptx", pptxPdf, opts);
        assertTrue(readPdfText(pptxPdf).contains("Slide One Title"));
    }

    private File writeText(String name, String text) throws Exception {
        File f = new File(workDir, name);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return f;
    }

    private File createZip(String name, String... pairs) throws Exception {
        File f = new File(workDir, name);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < pairs.length; i += 2) {
                zos.putNextEntry(new ZipEntry(pairs[i]));
                zos.write(pairs[i + 1].getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return f;
    }
}
