package com.propdfstudio.app.scanner.models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds OCR full text and normalized [0..1] line bounding boxes for embedding
 * an aligned invisible searchable text layer into generated PDFs.
 */
public class OcrPageResult {
    public static class OcrLine {
        public final String text;
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;

        public OcrLine(String text, float left, float top, float right, float bottom) {
            this.text = text;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
    }

    public final String fullText;
    public final List<OcrLine> lines;

    public OcrPageResult(String fullText, List<OcrLine> lines) {
        this.fullText = fullText == null ? "" : fullText;
        this.lines = lines == null ? new ArrayList<>() : lines;
    }

    public String toJson() {
        try {
            JSONArray arr = new JSONArray();
            for (OcrLine l : lines) {
                JSONObject o = new JSONObject();
                o.put("t", l.text);
                o.put("l", l.left);
                o.put("tp", l.top);
                o.put("r", l.right);
                o.put("b", l.bottom);
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public static List<OcrLine> parseLines(String json) {
        List<OcrLine> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new OcrLine(
                        o.optString("t", ""),
                        (float) o.optDouble("l", 0),
                        (float) o.optDouble("tp", 0),
                        (float) o.optDouble("r", 0),
                        (float) o.optDouble("b", 0)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
