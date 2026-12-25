package com.propdfstudio.app.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

public final class ThemeManager {
    private static final String PREFS_NAME = "pro_pdf_studio_prefs";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_EXPORT_PREFIX = "export_prefix";

    public static final int MODE_LIGHT = 0;  // Default
    public static final int MODE_DARK = 1;
    public static final int MODE_SYSTEM = 2;

    private ThemeManager() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static int getThemeMode(Context context) {
        return prefs(context).getInt(KEY_THEME_MODE, MODE_LIGHT);
    }

    public static void setThemeMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_THEME_MODE, mode).apply();
        applyMode(mode);
    }

    public static void applySavedTheme(Context context) {
        applyMode(getThemeMode(context));
    }

    private static void applyMode(int mode) {
        switch (mode) {
            case MODE_DARK:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            case MODE_SYSTEM:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
            case MODE_LIGHT:
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
        }
    }

    public static String getThemeLabel(Context context) {
        int mode = getThemeMode(context);
        if (mode == MODE_DARK) return "Dark";
        if (mode == MODE_SYSTEM) return "Follow System";
        return "Light (Default)";
    }

    public static String getDefaultExportPrefix(Context context) {
        return prefs(context).getString(KEY_EXPORT_PREFIX, "ProPDF_");
    }

    public static void setDefaultExportPrefix(Context context, String prefix) {
        prefs(context).edit().putString(KEY_EXPORT_PREFIX, prefix == null ? "" : prefix.trim()).apply();
    }
}
