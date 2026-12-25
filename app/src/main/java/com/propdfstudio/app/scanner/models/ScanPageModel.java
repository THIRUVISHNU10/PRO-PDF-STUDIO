package com.propdfstudio.app.scanner.models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Represents a single scanned page in a multi-page session.
 * Always retains originalImagePath untouched so users can re-crop or restore original anytime.
 */
public class ScanPageModel {
    public String id;
    public String originalImagePath;
    public String processedImagePath;
    public String thumbnailPath;

    // Normalized [0..1] corners in upright originalImagePath space: TL(0,1), TR(2,3), BR(4,5), BL(6,7)
    public float[] corners = new float[]{0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
    public boolean autoDetected;
    public float detectionConfidence;
    public String detectionWarning;

    public int rotationDeg; // 0, 90, 180, 270 applied after perspective warp
    public ScanFilter filter = ScanFilter.DOCUMENT_COLOR;

    // Fine-tune adjustments
    public int brightness = 0;          // -100..100
    public int contrast = 0;            // -100..100
    public int sharpness = 18;          // 0..100
    public int saturation = 0;          // -100..100
    public int noiseReduction = 15;     // 0..100
    public int shadowReduction = 35;    // 0..100
    public int backgroundWhitening = 25;// 0..100

    public String ocrText;
    public String ocrLinesJson;

    public ScanPageModel(String originalImagePath) {
        this.id = UUID.randomUUID().toString();
        this.originalImagePath = originalImagePath;
    }

    public void resetAdjustmentsToFilterDefault() {
        brightness = 0;
        contrast = 0;
        saturation = 0;
        if (filter == ScanFilter.ORIGINAL) {
            sharpness = 0;
            noiseReduction = 0;
            shadowReduction = 0;
            backgroundWhitening = 0;
        } else if (filter == ScanFilter.NATURAL) {
            sharpness = 12;
            noiseReduction = 10;
            shadowReduction = 25;
            backgroundWhitening = 12;
        } else if (filter == ScanFilter.RECEIPT_MODE || filter == ScanFilter.ADAPTIVE_BW) {
            sharpness = 22;
            noiseReduction = 25;
            shadowReduction = 60;
            backgroundWhitening = 55;
        } else if (filter == ScanFilter.TEXT_CLARITY) {
            sharpness = 35;
            noiseReduction = 20;
            shadowReduction = 45;
            backgroundWhitening = 40;
        } else {
            sharpness = 18;
            noiseReduction = 15;
            shadowReduction = 35;
            backgroundWhitening = 25;
        }
    }

    public void resetCornersToFull() {
        corners = new float[]{0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
    }

    public ScanPageModel duplicate() {
        ScanPageModel c = new ScanPageModel(this.originalImagePath);
        c.processedImagePath = this.processedImagePath;
        c.thumbnailPath = this.thumbnailPath;
        c.corners = this.corners.clone();
        c.autoDetected = this.autoDetected;
        c.detectionConfidence = this.detectionConfidence;
        c.detectionWarning = this.detectionWarning;
        c.rotationDeg = this.rotationDeg;
        c.filter = this.filter;
        c.brightness = this.brightness;
        c.contrast = this.contrast;
        c.sharpness = this.sharpness;
        c.saturation = this.saturation;
        c.noiseReduction = this.noiseReduction;
        c.shadowReduction = this.shadowReduction;
        c.backgroundWhitening = this.backgroundWhitening;
        c.ocrText = this.ocrText;
        c.ocrLinesJson = this.ocrLinesJson;
        return c;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("orig", originalImagePath);
            o.put("proc", processedImagePath);
            o.put("thumb", thumbnailPath);
            JSONArray ca = new JSONArray();
            for (float v : corners) ca.put(v);
            o.put("corners", ca);
            o.put("auto", autoDetected);
            o.put("conf", detectionConfidence);
            o.put("warn", detectionWarning);
            o.put("rot", rotationDeg);
            o.put("filter", filter.name());
            o.put("bri", brightness);
            o.put("con", contrast);
            o.put("shp", sharpness);
            o.put("sat", saturation);
            o.put("nr", noiseReduction);
            o.put("sr", shadowReduction);
            o.put("bw", backgroundWhitening);
            o.put("ocr", ocrText);
            o.put("ocrLines", ocrLinesJson);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static ScanPageModel fromJson(JSONObject o) {
        ScanPageModel p = new ScanPageModel(o.optString("orig", ""));
        p.id = o.optString("id", UUID.randomUUID().toString());
        p.processedImagePath = o.optString("proc", null);
        p.thumbnailPath = o.optString("thumb", null);
        JSONArray ca = o.optJSONArray("corners");
        if (ca != null && ca.length() == 8) {
            for (int i = 0; i < 8; i++) p.corners[i] = (float) ca.optDouble(i, p.corners[i]);
        }
        p.autoDetected = o.optBoolean("auto", false);
        p.detectionConfidence = (float) o.optDouble("conf", 0);
        p.detectionWarning = o.optString("warn", null);
        p.rotationDeg = o.optInt("rot", 0);
        p.filter = ScanFilter.fromName(o.optString("filter", ScanFilter.DOCUMENT_COLOR.name()));
        p.brightness = o.optInt("bri", 0);
        p.contrast = o.optInt("con", 0);
        p.sharpness = o.optInt("shp", 18);
        p.saturation = o.optInt("sat", 0);
        p.noiseReduction = o.optInt("nr", 15);
        p.shadowReduction = o.optInt("sr", 35);
        p.backgroundWhitening = o.optInt("bw", 25);
        p.ocrText = o.optString("ocr", null);
        p.ocrLinesJson = o.optString("ocrLines", null);
        return p;
    }

    public static String listToJson(List<ScanPageModel> pages) {
        JSONArray arr = new JSONArray();
        if (pages != null) {
            for (ScanPageModel p : pages) arr.put(p.toJson());
        }
        return arr.toString();
    }

    public static List<ScanPageModel> listFromJson(String json) {
        List<ScanPageModel> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                out.add(fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
