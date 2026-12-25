package com.propdfstudio.app;

import android.app.Application;

import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

public class ProPdfApp extends Application {
    private static ProPdfApp instance;
    private static volatile boolean pdfBoxInitialized = false;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        ThemeManager.applySavedTheme(this);
        ensurePdfBoxInitialized(this);
        FileUtils.pruneOldTempFiles(this);
    }

    public static ProPdfApp getInstance() {
        return instance;
    }

    public static void ensurePdfBoxInitialized(android.content.Context context) {
        if (!pdfBoxInitialized) {
            synchronized (ProPdfApp.class) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.getApplicationContext());
                    pdfBoxInitialized = true;
                }
            }
        }
    }
}
