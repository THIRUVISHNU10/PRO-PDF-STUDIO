package com.propdfstudio.app.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.BuildConfig;
import com.propdfstudio.app.R;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

public class SettingsFragment extends Fragment {
    private TextView themeValue;
    private TextView exportPrefixValue;
    private TextView storageUsage;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        themeValue = view.findViewById(R.id.tv_theme_value);
        exportPrefixValue = view.findViewById(R.id.tv_export_prefix);
        storageUsage = view.findViewById(R.id.tv_storage_usage);
        TextView version = view.findViewById(R.id.tv_version);
        version.setText("Version " + BuildConfig.VERSION_NAME);

        updateLabels();
        refreshStorageUsage();

        view.findViewById(R.id.row_theme).setOnClickListener(v -> showThemeDialog());
        view.findViewById(R.id.row_export_prefix).setOnClickListener(v -> showPrefixDialog());
        view.findViewById(R.id.row_clear_temp).setOnClickListener(v -> confirmClearTemp());
        view.findViewById(R.id.row_clear_recent).setOnClickListener(v -> confirmClearRecent());
        view.findViewById(R.id.row_help).setOnClickListener(v ->
                DialogUtils.showInfo(requireContext(), "Help & Support",
                        "Pro PDF Studio processes all files locally on your device.\n\n"
                                + "• Use 'Open PDF' to preview, search text, zoom, share, or print.\n"
                                + "• Use 'Duplicate Pages', 'Delete Pages', 'Reorder Pages', or 'Rotate Pages' to open the Undo/Redo workspace.\n"
                                + "• Original documents are never overwritten automatically.\n"
                                + "• For Office conversion (.docx, .xlsx, .pptx), files are parsed offline. Legacy .doc/.xls/.ppt files should be re-saved as modern OOXML (.docx/.xlsx/.pptx) first."));
        view.findViewById(R.id.row_about).setOnClickListener(v ->
                DialogUtils.showInfo(requireContext(), "About Pro PDF Studio",
                        "Pro PDF Studio v" + BuildConfig.VERSION_NAME + "\n\n"
                                + "Offline-first Android PDF Editor & Document Management Suite built with Java, XML Material Design 3, Room Database, Android PdfRenderer, and PDFBox-Android (Apache 2.0).\n\n"
                                + "Zero cloud uploads. Zero account required. Zero tracking."));
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStorageUsage();
    }

    private void updateLabels() {
        themeValue.setText(ThemeManager.getThemeLabel(requireContext()));
        String prefix = ThemeManager.getDefaultExportPrefix(requireContext());
        exportPrefixValue.setText(prefix.isEmpty() ? "(None)" : prefix);
    }

    private void refreshStorageUsage() {
        if (getContext() == null) return;
        AppExecutors.io().execute(() -> {
            long tempBytes = FileUtils.getDirSize(FileUtils.getTempDir(requireContext()));
            long exportBytes = FileUtils.getDirSize(FileUtils.getExportsDir(requireContext()));
            AppExecutors.main(() -> {
                if (storageUsage != null && isAdded()) {
                    storageUsage.setText("Temp cache: " + FormatUtils.formatFileSize(tempBytes)
                            + "  •  Saved exports: " + FormatUtils.formatFileSize(exportBytes));
                }
            });
        });
    }

    private void showThemeDialog() {
        String[] options = new String[]{"Light (Default)", "Dark", "Follow System"};
        int current = ThemeManager.getThemeMode(requireContext());
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Choose Theme")
                .setSingleChoiceItems(options, current, (dialog, which) -> {
                    dialog.dismiss();
                    ThemeManager.setThemeMode(requireContext(), which);
                    updateLabels();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showPrefixDialog() {
        LinearLayout wrap = new LinearLayout(requireContext());
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(requireContext(), 20);
        wrap.setPadding(pad, DialogUtils.dp(requireContext(), 8), pad, 0);
        EditText et = new EditText(requireContext());
        et.setSingleLine(true);
        et.setHint("e.g. ProPDF_");
        et.setText(ThemeManager.getDefaultExportPrefix(requireContext()));
        wrap.addView(et);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Default Export Prefix")
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    ThemeManager.setDefaultExportPrefix(requireContext(), et.getText().toString());
                    updateLabels();
                })
                .show();
    }

    private void confirmClearTemp() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Temporary Files")
                .setMessage("This deletes cached thumbnails and temporary working copies. Your saved PDFs and original files will not be touched.")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_clear, (d, w) -> {
                    AppExecutors.io().execute(() -> {
                        PdfThumbnailLoader.getInstance().releaseAll();
                        FileUtils.clearTempFiles(requireContext());
                        AppExecutors.main(() -> {
                            refreshStorageUsage();
                            Toast.makeText(requireContext(), "Temporary files cleared.", Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .show();
    }

    private void confirmClearRecent() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Recent Files & History")
                .setMessage("This removes entries from Recent Documents and the editing history log. Actual PDF files on your device will not be deleted.")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_clear, (d, w) -> {
                    DocumentRepository repo = new DocumentRepository(requireContext());
                    repo.clearRecentDocuments();
                    repo.clearHistory();
                    Toast.makeText(requireContext(), "Recent history cleared.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }
}
