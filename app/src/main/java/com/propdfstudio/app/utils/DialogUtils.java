package com.propdfstudio.app.utils;

import android.app.Activity;
import android.content.Context;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.propdfstudio.app.R;
import com.propdfstudio.app.services.PdfPrintDocumentAdapter;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DialogUtils {
    private DialogUtils() {
    }

    public interface TextCallback {
        void onResult(String text);
    }

    public interface FilenameCallback {
        void onConfirm(String fileName);
    }

    public static class ProgressHandle {
        private final AlertDialog dialog;
        private final TextView messageView;
        private final ProgressBar progressBar;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        ProgressHandle(AlertDialog dialog, TextView messageView, ProgressBar progressBar) {
            this.dialog = dialog;
            this.messageView = messageView;
            this.progressBar = progressBar;
        }

        public void update(String message, int percent) {
            AppExecutors.main(() -> {
                if (messageView != null && message != null) messageView.setText(message);
                if (progressBar != null) {
                    if (percent >= 0) {
                        progressBar.setIndeterminate(false);
                        progressBar.setMax(100);
                        progressBar.setProgress(Math.min(100, percent));
                    } else {
                        progressBar.setIndeterminate(true);
                    }
                }
            });
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        void markCancelled() {
            cancelled.set(true);
        }

        public void dismiss() {
            AppExecutors.main(() -> {
                try {
                    if (dialog.isShowing()) dialog.dismiss();
                } catch (Exception ignored) {
                }
            });
        }
    }

    public static ProgressHandle showProgress(Activity activity, String title, String initialMessage, boolean cancellable) {
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 24);
        container.setPadding(pad, dp(activity, 12), pad, dp(activity, 12));

        TextView msgView = new TextView(activity);
        msgView.setText(initialMessage);
        msgView.setTextSize(14f);
        msgView.setTextColor(activity.getColor(R.color.text_secondary));
        container.addView(msgView);

        ProgressBar pb = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 16);
        pb.setLayoutParams(lp);
        container.addView(pb);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(container)
                .setCancelable(false);

        final ProgressHandle[] holder = new ProgressHandle[1];
        if (cancellable) {
            builder.setNegativeButton(R.string.action_cancel, (d, w) -> {
                if (holder[0] != null) holder[0].markCancelled();
            });
        }
        AlertDialog dialog = builder.create();
        holder[0] = new ProgressHandle(dialog, msgView, pb);
        dialog.show();
        return holder[0];
    }

    public static void showError(Context context, String title, String message) {
        AppExecutors.main(() -> {
            try {
                new MaterialAlertDialogBuilder(context)
                        .setTitle(title != null ? title : "Something went wrong")
                        .setMessage(message != null ? message : "An unexpected error occurred.")
                        .setPositiveButton("OK", null)
                        .show();
            } catch (Exception ignored) {
            }
        });
    }

    public static void showInfo(Context context, String title, String message) {
        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    public static void promptFilename(Context context, String title, String defaultName, FilenameCallback callback) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 20);
        wrap.setPadding(pad, dp(context, 8), pad, 0);

        TextInputLayout til = new TextInputLayout(context);
        til.setHint("Output filename");
        til.setSuffixText(".pdf");
        TextInputEditText et = new TextInputEditText(context);
        et.setSingleLine(true);
        et.setText(FormatUtils.stripExtension(defaultName));
        if (et.getText() != null) et.setSelection(et.getText().length());
        til.addView(et);
        wrap.addView(til);

        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    String name = et.getText() == null ? "" : et.getText().toString().trim();
                    if (name.isEmpty()) name = FormatUtils.stripExtension(defaultName);
                    callback.onConfirm(FileUtils.ensurePdfExtension(name));
                })
                .show();
    }

    public static void promptPassword(Context context, String title, String message, TextCallback onSubmit, Runnable onCancel) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 20);
        wrap.setPadding(pad, dp(context, 8), pad, 0);

        TextInputLayout til = new TextInputLayout(context);
        til.setHint("Password");
        til.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        TextInputEditText et = new TextInputEditText(context);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        til.addView(et);
        wrap.addView(til);

        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setMessage(message)
                .setView(wrap)
                .setCancelable(false)
                .setNegativeButton(R.string.action_cancel, (d, w) -> {
                    if (onCancel != null) onCancel.run();
                })
                .setPositiveButton("Unlock", (d, w) -> {
                    String pwd = et.getText() == null ? "" : et.getText().toString();
                    onSubmit.onResult(pwd);
                })
                .show();
    }

    public static void printPdf(Context context, File pdfFile, String jobName) {
        PrintManager printManager = (PrintManager) context.getSystemService(Context.PRINT_SERVICE);
        if (printManager == null) {
            Toast.makeText(context, "Printing service unavailable.", Toast.LENGTH_SHORT).show();
            return;
        }
        PrintAttributes attributes = new PrintAttributes.Builder()
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build();
        printManager.print(jobName != null ? jobName : pdfFile.getName(),
                new PdfPrintDocumentAdapter(pdfFile, pdfFile.getName()), attributes);
    }

    public static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}
