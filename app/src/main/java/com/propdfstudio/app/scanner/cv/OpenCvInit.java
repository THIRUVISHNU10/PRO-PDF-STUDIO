package com.propdfstudio.app.scanner.cv;

import android.util.Log;

import org.opencv.android.OpenCVLoader;

/**
 * Thread-safe initializer for OpenCV Android native libraries bundled via org.opencv:opencv.
 */
public final class OpenCvInit {
    private static final String TAG = "OpenCvInit";
    private static volatile Boolean initialized = null;

    private OpenCvInit() {
    }

    public static boolean ensureInitialized() {
        if (Boolean.TRUE.equals(initialized)) return true;
        synchronized (OpenCvInit.class) {
            if (Boolean.TRUE.equals(initialized)) return true;
            try {
                boolean ok = OpenCVLoader.initLocal();
                initialized = ok;
                if (!ok) Log.w(TAG, "OpenCVLoader.initLocal() returned false");
                return ok;
            } catch (Throwable t) {
                Log.e(TAG, "Failed to load OpenCV native library", t);
                initialized = false;
                return false;
            }
        }
    }

    public static boolean isAvailable() {
        return ensureInitialized();
    }
}
