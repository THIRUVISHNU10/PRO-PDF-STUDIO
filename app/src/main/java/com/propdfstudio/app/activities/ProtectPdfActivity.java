package com.propdfstudio.app.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.propdfstudio.app.R;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;

public class ProtectPdfActivity extends AppCompatActivity {
    public static final String EXTRA_UNLOCK_MODE = "extra_unlock_mode";

    private boolean unlockMode = false;
    private File sourceFile;
    private String docName = "document.pdf";
    private File lastOutputFile;

    private TextView docTv;
    private View panelLock, panelUnlock;
    private TextInputEditText etPwd, etConfirm, etOwner, etUnlockPwd;
    private CheckBox cbPrint, cbCopy, cbModify, cbAes256, cbConfirmPerm;
    private MaterialButton execBtn;

    private final ActivityResultLauncher<String[]> pickPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) loadPdf(uri);
            });

    private final ActivityResultLauncher<String> saveCopyLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && lastOutputFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, lastOutputFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved copy.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_protect_pdf);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        docTv = findViewById(R.id.tv_prot_doc);
        panelLock = findViewById(R.id.panel_lock);
        panelUnlock = findViewById(R.id.panel_unlock);
        etPwd = findViewById(R.id.et_prot_password);
        etConfirm = findViewById(R.id.et_prot_confirm);
        etOwner = findViewById(R.id.et_prot_owner);
        etUnlockPwd = findViewById(R.id.et_unlock_password);
        cbPrint = findViewById(R.id.cb_allow_print);
        cbCopy = findViewById(R.id.cb_allow_copy);
        cbModify = findViewById(R.id.cb_allow_modify);
        cbAes256 = findViewById(R.id.cb_aes256);
        cbConfirmPerm = findViewById(R.id.cb_confirm_permission);
        execBtn = findViewById(R.id.btn_prot_execute);

        ChipGroup group = findViewById(R.id.chip_protect_mode);
        group.setOnCheckedStateChangeListener((g, ids) -> {
            unlockMode = ids.contains(R.id.chip_unlock);
            updateModeUi(toolbar);
        });

        unlockMode = getIntent().getBooleanExtra(EXTRA_UNLOCK_MODE, false);
        group.check(unlockMode ? R.id.chip_unlock : R.id.chip_lock);
        updateModeUi(toolbar);

        findViewById(R.id.btn_prot_pick).setOnClickListener(v -> pickPdfLauncher.launch(new String[]{"application/pdf"}));
        execBtn.setOnClickListener(v -> execute());
    }

    private void updateModeUi(MaterialToolbar toolbar) {
        toolbar.setTitle(unlockMode ? R.string.tool_unlock : R.string.tool_protect);
        panelLock.setVisibility(unlockMode ? View.GONE : View.VISIBLE);
        panelUnlock.setVisibility(unlockMode ? View.VISIBLE : View.GONE);
        execBtn.setText(unlockMode ? "Unlock & Save PDF" : "Protect & Save PDF");
    }

    private void loadPdf(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File tmp = FileUtils.copyUriToTempFile(this, uri, "prot_in");
                sourceFile = tmp;
                docName = name;
                AppExecutors.main(() -> docTv.setText(docName + " (" + FormatUtils.formatFileSize(tmp.length()) + ")"));
            } catch (Exception e) {
                DialogUtils.showError(this, "Import Failed", e.getMessage());
            }
        });
    }

    private void execute() {
        if (sourceFile == null) {
            Toast.makeText(this, "Select a PDF file first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (unlockMode) {
            String pwd = etUnlockPwd.getText() == null ? "" : etUnlockPwd.getText().toString();
            if (pwd.isEmpty()) {
                Toast.makeText(this, "Enter the current PDF password.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!cbConfirmPerm.isChecked()) {
                Toast.makeText(this, "Please confirm you have permission to unlock this document.", Toast.LENGTH_SHORT).show();
                return;
            }
            File out = FileUtils.createExportFile(this,
                    ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_unlocked.pdf", "pdf");
            DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Unlocking PDF", "Removing password…", false);
            AppExecutors.pdf().execute(() -> {
                try {
                    PdfEngine.unlockPdf(this, sourceFile, pwd, out);
                    progress.dismiss();
                    lastOutputFile = out;
                    new DocumentRepository(this).recordDocumentEdited(
                            out.getName(), null, out.getAbsolutePath(),
                            sourceFile.length(), out.length(), 0, "Unlocked", "Password removed");
                    AppExecutors.main(() -> showDone("PDF Unlocked", out));
                } catch (Exception e) {
                    progress.dismiss();
                    DialogUtils.showError(this, "Unlock Failed", e.getMessage());
                }
            });
        } else {
            String pwd = etPwd.getText() == null ? "" : etPwd.getText().toString();
            String confirm = etConfirm.getText() == null ? "" : etConfirm.getText().toString();
            String owner = etOwner.getText() == null ? "" : etOwner.getText().toString();
            if (pwd.length() < 4) {
                Toast.makeText(this, "Use a password of at least 4 characters.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!pwd.equals(confirm)) {
                Toast.makeText(this, "Passwords do not match.", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean allowP = cbPrint.isChecked();
            boolean allowC = cbCopy.isChecked();
            boolean allowM = cbModify.isChecked();
            boolean aes256 = cbAes256.isChecked();

            File out = FileUtils.createExportFile(this,
                    ThemeManager.getDefaultExportPrefix(this) + FormatUtils.stripExtension(docName) + "_protected.pdf", "pdf");
            DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Protecting PDF", "Encrypting document…", false);
            AppExecutors.pdf().execute(() -> {
                try {
                    PdfEngine.protectPdf(this, sourceFile, out, pwd, owner, allowP, allowC, allowM, aes256);
                    progress.dismiss();
                    lastOutputFile = out;
                    new DocumentRepository(this).recordDocumentEdited(
                            out.getName(), null, out.getAbsolutePath(),
                            sourceFile.length(), out.length(), 0, "Protected",
                            aes256 ? "AES-256 encrypted" : "AES-128 encrypted");
                    AppExecutors.main(() -> showDone("PDF Protected", out));
                } catch (Exception e) {
                    progress.dismiss();
                    DialogUtils.showError(this, "Protection Failed", e.getMessage());
                }
            });
        }
    }

    private void showDone(String title, File out) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(out.getName() + "\n" + FormatUtils.formatFileSize(out.length()))
                .setPositiveButton("Open PDF", (d, w) -> {
                    Intent i = new Intent(this, PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, out.getAbsolutePath());
                    i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, out.getName());
                    startActivity(i);
                })
                .setNeutralButton("Save Copy To…", (d, w) -> saveCopyLauncher.launch(out.getName()))
                .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, out, out.getName()))
                .show();
    }
}
