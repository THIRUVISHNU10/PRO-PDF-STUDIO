package com.propdfstudio.app.utils;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppExecutors {
    private static final ExecutorService IO_EXECUTOR = Executors.newFixedThreadPool(2);
    private static final ExecutorService PDF_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService THUMB_EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private AppExecutors() {
    }

    public static ExecutorService io() {
        return IO_EXECUTOR;
    }

    public static ExecutorService pdf() {
        return PDF_EXECUTOR;
    }

    public static ExecutorService thumbnails() {
        return THUMB_EXECUTOR;
    }

    public static void main(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            MAIN_HANDLER.post(runnable);
        }
    }

    public static void mainDelayed(Runnable runnable, long delayMs) {
        MAIN_HANDLER.postDelayed(runnable, delayMs);
    }
}
