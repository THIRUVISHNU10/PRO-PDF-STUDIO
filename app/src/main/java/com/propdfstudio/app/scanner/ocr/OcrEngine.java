package com.propdfstudio.app.scanner.ocr;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.propdfstudio.app.scanner.models.OcrPageResult;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Offline OCR engine using bundled Google ML Kit Text Recognition (Latin / English script).
 * Zero network access required.
 *
 * Language Status:
 * - English / Latin script: BUILT-IN and 100% offline.
 * - Tamil script: NOT supported by ML Kit Text Recognition offline. Requires bundling
 *   Tesseract4Android + tam.traineddata + a Tamil Unicode TTF font separately.
 */
public final class OcrEngine {
    public static final String ENGLISH_STATUS = "English / Latin OCR (Offline, bundled ML Kit)";
    public static final String TAMIL_STATUS = "Tamil OCR is not bundled in this build (ML Kit has no offline Tamil recognizer).";

    private OcrEngine() {
    }

    public static OcrPageResult recognizeSync(Bitmap bitmap) throws IOException {
        if (bitmap == null || bitmap.getWidth() < 16 || bitmap.getHeight() < 16) {
            return new OcrPageResult("", new ArrayList<>());
        }
        TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        try {
            InputImage image = InputImage.fromBitmap(bitmap, 0);
            Text result = Tasks.await(recognizer.process(image), 30, TimeUnit.SECONDS);
            int w = bitmap.getWidth();
            int h = bitmap.getHeight();
            List<OcrPageResult.OcrLine> lines = new ArrayList<>();
            for (Text.TextBlock block : result.getTextBlocks()) {
                for (Text.Line line : block.getLines()) {
                    Rect box = line.getBoundingBox();
                    if (box == null || line.getText().trim().isEmpty()) continue;
                    lines.add(new OcrPageResult.OcrLine(
                            line.getText(),
                            Math.max(0f, (float) box.left / w),
                            Math.max(0f, (float) box.top / h),
                            Math.min(1f, (float) box.right / w),
                            Math.min(1f, (float) box.bottom / h)));
                }
            }
            return new OcrPageResult(result.getText(), lines);
        } catch (Exception e) {
            throw new IOException("OCR failed: " + (e.getMessage() != null ? e.getMessage() : "Unable to recognize text"), e);
        } finally {
            recognizer.close();
        }
    }

    public static void exportTextFile(String combinedText, File outFile) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write((combinedText != null ? combinedText : "").getBytes(StandardCharsets.UTF_8));
        }
    }
}
