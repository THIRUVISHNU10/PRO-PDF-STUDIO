package com.propdfstudio.app.conversion;

import android.content.Context;
import android.graphics.Color;
import android.text.Html;
import android.text.Spanned;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.pdf.PdfDocument;

import com.propdfstudio.app.ProPdfApp;
import com.propdfstudio.app.utils.AppExecutors;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Offline-safe HTML to PDF converter.
 * Uses a sandboxed WebView with network loading, JavaScript, and file access disabled
 * to render full CSS/HTML tables/headings cleanly onto paginated PDF pages,
 * with a pure-Java fallback if WebView rendering is unavailable.
 */
public final class HtmlToPdfConverter {
    private HtmlToPdfConverter() {
    }

    public static void convert(Context context, File htmlFile, File outFile, ConversionOptions opts) throws IOException {
        ProPdfApp.ensurePdfBoxInitialized(context);
        String html = DocumentConverter.readTextFileUtf8(htmlFile);
        if (html == null || html.trim().isEmpty()) {
            throw new IOException("HTML file is empty.");
        }

        // Attempt rich offline WebView rendering first
        try {
            if (renderViaOfflineWebView(context, html, outFile, opts)) {
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to pure-Java structured text converter
        }

        // Pure-Java fallback (always offline, selectable text)
        Spanned spanned = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY);
        String plain = spanned.toString();
        try (PDDocument doc = new PDDocument(MemoryUsageSetting.setupTempFileOnly());
             TextTablePdfWriter writer = new TextTablePdfWriter(doc, opts)) {
            for (String line : plain.split("\\r?\\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) writer.addSpacing(6f);
                else writer.writeParagraph(trimmed, 10.5f, false, Color.parseColor("#172033"), 4f, 0);
            }
            writer.close();
            doc.save(outFile);
        }
    }

    private static boolean renderViaOfflineWebView(Context context, String html, File outFile, ConversionOptions opts) throws InterruptedException {
        PDRectangle rect = opts.resolvePageRect(PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
        final int pageW = Math.round(rect.getWidth());
        final int pageH = Math.round(rect.getHeight());
        final int marginPx = Math.round(opts.marginPt);
        final int contentW = Math.max(120, pageW - marginPx * 2);
        final int contentH = Math.max(120, pageH - marginPx * 2);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Boolean> success = new AtomicReference<>(false);

        AppExecutors.main(() -> {
            WebView webView = null;
            try {
                webView = new WebView(context.getApplicationContext());
                WebSettings ws = webView.getSettings();
                ws.setBlockNetworkLoads(true);
                ws.setBlockNetworkImage(true);
                ws.setJavaScriptEnabled(false);
                ws.setAllowFileAccess(false);
                ws.setAllowContentAccess(false);
                ws.setDefaultTextEncodingName(StandardCharsets.UTF_8.name());

                final WebView wv = webView;
                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        AppExecutors.mainDelayed(() -> {
                            try {
                                int widthSpec = View.MeasureSpec.makeMeasureSpec(contentW, View.MeasureSpec.EXACTLY);
                                int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
                                wv.measure(widthSpec, heightSpec);
                                int measuredH = Math.max(contentH, wv.getMeasuredHeight());
                                wv.layout(0, 0, contentW, measuredH);

                                PdfDocument pdfDoc = new PdfDocument();
                                int pageCount = Math.max(1, (int) Math.ceil((double) measuredH / contentH));
                                pageCount = Math.min(pageCount, 80); // safe ceiling
                                for (int i = 0; i < pageCount; i++) {
                                    PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create();
                                    PdfDocument.Page page = pdfDoc.startPage(info);
                                    page.getCanvas().drawColor(Color.WHITE);
                                    page.getCanvas().save();
                                    page.getCanvas().clipRect(marginPx, marginPx, marginPx + contentW, marginPx + contentH);
                                    page.getCanvas().translate(marginPx, marginPx - i * contentH);
                                    wv.draw(page.getCanvas());
                                    page.getCanvas().restore();
                                    pdfDoc.finishPage(page);
                                }
                                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                    pdfDoc.writeTo(fos);
                                }
                                pdfDoc.close();
                                success.set(outFile.exists() && outFile.length() > 0);
                            } catch (Throwable ignored) {
                            } finally {
                                try {
                                    wv.destroy();
                                } catch (Throwable ignored) {
                                }
                                latch.countDown();
                            }
                        }, 180);
                    }
                });
                wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
            } catch (Throwable t) {
                if (webView != null) {
                    try {
                        webView.destroy();
                    } catch (Throwable ignored) {
                    }
                }
                latch.countDown();
            }
        });

        boolean completed = latch.await(15, TimeUnit.SECONDS);
        return completed && Boolean.TRUE.equals(success.get());
    }
}
