package com.propdfstudio.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.database.ScanSessionDao;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.scanner.cv.DocumentDetector;
import com.propdfstudio.app.scanner.cv.ImageEnhancer;
import com.propdfstudio.app.scanner.cv.OpenCvInit;
import com.propdfstudio.app.scanner.cv.PerspectiveCorrector;
import com.propdfstudio.app.scanner.models.OcrPageResult;
import com.propdfstudio.app.scanner.models.ScanFilter;
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.scanner.models.ScanPdfOptions;
import com.propdfstudio.app.scanner.ocr.OcrEngine;
import com.propdfstudio.app.scanner.pdf.ScannerPdfGenerator;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class DocumentScannerInstrumentedTest {
    private Context ctx;
    private File workDir;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ProPdfApp.ensurePdfBoxInitialized(ctx);
        workDir = new File(ctx.getCacheDir(), "scanner_tests");
        if (!workDir.exists()) workDir.mkdirs();
    }

    private Bitmap makeAngledDocBitmap(int bgColor, int docColor, boolean drawText) {
        Bitmap bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(bgColor);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(docColor);
        Path quad = new Path();
        quad.moveTo(150, 160);
        quad.lineTo(760, 190);
        quad.lineTo(790, 1020);
        quad.lineTo(120, 990);
        quad.close();
        c.drawPath(quad, p);

        if (drawText) {
            p.setColor(Color.rgb(20, 25, 35));
            p.setTextSize(46f);
            p.setFakeBoldText(true);
            c.drawText("PRO PDF STUDIO", 210, 340, p);
            p.setFakeBoldText(false);
            p.setTextSize(32f);
            c.drawText("Offline Document Scanner", 210, 420, p);
            c.drawText("Searchable PDF Layer Test", 210, 490, p);
            c.drawText("Invoice Number 2026-0042", 210, 560, p);
        }
        return bmp;
    }

    @Test
    public void testOpenCvDetectionAndWarp() {
        assertTrue("OpenCV native library must initialize", OpenCvInit.ensureInitialized());

        // 1. White document on dark desk
        Bitmap whiteOnDark = makeAngledDocBitmap(Color.rgb(45, 50, 60), Color.WHITE, true);
        DocumentDetector.DetectionResult det1 = DocumentDetector.detect(whiteOnDark);
        assertTrue("Should detect white doc on dark background", det1.found);
        assertTrue("Confidence should be meaningful: " + det1.confidence, det1.confidence >= 0.45f);

        // 2. Dark document on light surface
        Bitmap darkOnLight = makeAngledDocBitmap(Color.rgb(240, 242, 245), Color.rgb(35, 45, 65), false);
        DocumentDetector.DetectionResult det2 = DocumentDetector.detect(darkOnLight);
        assertTrue("Should detect dark doc on light background", det2.found);

        // 3. Colored paper
        Bitmap colored = makeAngledDocBitmap(Color.rgb(55, 55, 60), Color.rgb(255, 240, 175), true);
        DocumentDetector.DetectionResult det3 = DocumentDetector.detect(colored);
        assertTrue("Should detect colored document", det3.found);

        // 4. Perspective warp preserves valid dimensions
        Bitmap warped = PerspectiveCorrector.warpPerspective(whiteOnDark, det1.corners, 0);
        assertNotNull(warped);
        assertTrue(warped.getWidth() > 300 && warped.getHeight() > 400);

        whiteOnDark.recycle();
        darkOnLight.recycle();
        colored.recycle();
        warped.recycle();
    }

    @Test
    public void testAllTenEnhancementFilters() {
        Bitmap doc = makeAngledDocBitmap(Color.rgb(50, 50, 50), Color.rgb(245, 242, 232), true);
        ScanPageModel params = new ScanPageModel("dummy");
        params.brightness = 5;
        params.contrast = 10;
        params.sharpness = 20;
        params.shadowReduction = 40;
        params.backgroundWhitening = 30;

        for (ScanFilter f : ScanFilter.values()) {
            Bitmap out = ImageEnhancer.applyFilter(doc, f, params);
            assertNotNull("Filter failed: " + f.name(), out);
            assertEquals(doc.getWidth(), out.getWidth());
            assertEquals(doc.getHeight(), out.getHeight());
            out.recycle();
        }
        doc.recycle();
    }

    @Test
    public void testOfflineOcrAndSearchablePdfGeneration() throws Exception {
        Bitmap doc = makeAngledDocBitmap(Color.WHITE, Color.WHITE, true);
        OcrPageResult ocr = OcrEngine.recognizeSync(doc);
        assertFalse("OCR should extract text from rendered bitmap", ocr.fullText.trim().isEmpty());
        assertTrue("OCR text should recognize header, got: " + ocr.fullText,
                ocr.fullText.toUpperCase().contains("PDF") || ocr.fullText.toUpperCase().contains("STUDIO"));
        assertFalse("OCR lines should include bounding boxes", ocr.lines.isEmpty());

        File imgFile = new File(workDir, "scan_ocr.jpg");
        try (FileOutputStream fos = new FileOutputStream(imgFile)) {
            doc.compress(Bitmap.CompressFormat.JPEG, 92, fos);
        }
        doc.recycle();

        ScanPageModel pm = new ScanPageModel(imgFile.getAbsolutePath());
        pm.processedImagePath = imgFile.getAbsolutePath();
        ScanPdfOptions opts = new ScanPdfOptions();
        opts.pageSize = ScanPdfOptions.PageSize.A4;
        opts.quality = ScanPdfOptions.Quality.BALANCED;
        opts.enableOcr = true;
        File outPdf = new File(workDir, "searchable_scan.pdf");

        ScannerPdfGenerator.GenerationResult res = ScannerPdfGenerator.generate(
                ctx, Collections.singletonList(pm), outPdf, opts, null, null);
        assertTrue(res.outputFile.exists() && res.fileSizeBytes > 1000);
        assertEquals(1, res.pageCount);
        assertTrue(res.ocrApplied);
        assertEquals(1, PdfEngine.getPageCount(ctx, outPdf, null));

        // Verify the invisible searchable text layer is actually embedded in the PDF!
        try (PDDocument pd = PDDocument.load(outPdf)) {
            String pdfText = new PDFTextStripper().getText(pd);
            assertTrue("Embedded PDF text layer should be searchable, got: " + pdfText,
                    pdfText.toUpperCase().contains("SCANNER") || pdfText.toUpperCase().contains("STUDIO")
                            || pdfText.toUpperCase().contains("INVOICE"));
        }
    }

    @Test
    public void testRoomScanSessionPersistence() {
        ScanSessionDao dao = ProPdfDatabase.getInstance(ctx).scanSessionDao();
        ScanSessionEntity ent = new ScanSessionEntity("test_sess_1", "Test Scan");
        ent.pageCount = 2;
        ent.isCompleted = false;
        dao.upsert(ent);
        ScanSessionEntity loaded = dao.findByIdSync("test_sess_1");
        assertNotNull(loaded);
        assertEquals("Test Scan", loaded.documentName);
        assertEquals(2, loaded.pageCount);
        dao.deleteById("test_sess_1");
    }
}
