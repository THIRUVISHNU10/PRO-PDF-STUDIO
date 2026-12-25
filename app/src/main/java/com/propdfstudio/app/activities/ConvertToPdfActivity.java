package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.ConvertFileAdapter;
import com.propdfstudio.app.conversion.ConversionOptions;
import com.propdfstudio.app.conversion.DocumentConverter;
import com.propdfstudio.app.conversion.ImageToPdfConverter;
import com.propdfstudio.app.models.ConvertFileItem;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ConvertToPdfActivity extends AppCompatActivity {
    public static final String EXTRA_IMAGES_ONLY = "extra_images_only";

    private final List<ConvertFileItem> items = new ArrayList<>();
    private ConvertFileAdapter adapter;
    private ItemTouchHelper touchHelper;
    private View emptyView;
    private Spinner spPageSize, spOrientation, spMargins;
    private TextInputEditText filenameInput;
    private boolean imagesOnly;
    private File lastOutputFile;

    private final ActivityResultLauncher<String[]> pickFilesLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris != null && !uris.isEmpty()) addUris(uris);
            });

    private final ActivityResultLauncher<String> saveCopyLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && lastOutputFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, lastOutputFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved to chosen location.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Save Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_convert_to_pdf);

        imagesOnly = getIntent().getBooleanExtra(EXTRA_IMAGES_ONLY, false);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.setTitle(imagesOnly ? R.string.tool_image_to_pdf : R.string.tool_convert);

        if (imagesOnly) {
            TextView info = findViewById(R.id.tv_convert_info);
            info.setText("Supported images: JPG, JPEG, PNG, WEBP, BMP");
        }

        emptyView = findViewById(R.id.empty_conv);
        spPageSize = findViewById(R.id.sp_page_size);
        spOrientation = findViewById(R.id.sp_orientation);
        spMargins = findViewById(R.id.sp_margins);
        filenameInput = findViewById(R.id.et_conv_filename);
        filenameInput.setText(ThemeManager.getDefaultExportPrefix(this) + (imagesOnly ? "images" : "converted"));

        spPageSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"A4", "A3", "Letter", "Original"}));
        spOrientation.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Portrait", "Landscape"}));
        spMargins.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Normal", "Small", "None", "Wide"}));

        RecyclerView rv = findViewById(R.id.rv_conv_files);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ConvertFileAdapter(items, new ConvertFileAdapter.Listener() {
            @Override
            public void onPreview(ConvertFileItem item) {
                previewItem(item);
            }

            @Override
            public void onRemove(int position) {
                items.remove(position);
                adapter.notifyItemRemoved(position);
                updateEmpty();
            }

            @Override
            public void onStartDrag(RecyclerView.ViewHolder holder) {
                touchHelper.startDrag(holder);
            }
        });
        rv.setAdapter(adapter);

        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return false;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                Collections.swap(items, from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}
        });
        touchHelper.attachToRecyclerView(rv);

        findViewById(R.id.btn_conv_add).setOnClickListener(v -> {
            if (imagesOnly) {
                pickFilesLauncher.launch(new String[]{"image/*"});
            } else {
                pickFilesLauncher.launch(new String[]{"*/*"});
            }
        });
        findViewById(R.id.btn_convert_now).setOnClickListener(v -> startConversion());
        updateEmpty();
    }

    private void addUris(List<Uri> uris) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Adding Files", "Inspecting formats…", false);
        AppExecutors.io().execute(() -> {
            for (int i = 0; i < uris.size(); i++) {
                Uri uri = uris.get(i);
                try {
                    String name = FileUtils.getFileName(this, uri);
                    String ext = FileUtils.getExtension(this, uri, name);
                    File temp = FileUtils.copyUriToTempFile(this, uri, "conv_in");
                    boolean ok = DocumentConverter.isSupportedOffline(ext, temp);
                    String note = DocumentConverter.describeFormatSupport(ext, temp);
                    ConvertFileItem item = new ConvertFileItem(uri, name, temp.getAbsolutePath(), ext, temp.length(), ok, note);
                    AppExecutors.main(() -> {
                        items.add(item);
                        adapter.notifyItemInserted(items.size() - 1);
                        updateEmpty();
                    });
                } catch (Exception e) {
                    AppExecutors.main(() -> Toast.makeText(this, "Failed to read file: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
                progress.update("Added " + (i + 1) + " of " + uris.size(), (int) (((i + 1) * 100.0) / uris.size()));
            }
            progress.dismiss();
        });
    }

    private void previewItem(ConvertFileItem item) {
        if (DocumentConverter.isImageExtension(item.extension)) {
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            int pad = DialogUtils.dp(this, 12);
            iv.setPadding(pad, pad, pad, pad);
            AppExecutors.thumbnails().execute(() -> {
                Bitmap b = ImageToPdfConverter.decodeSampledWithExif(new File(item.localPath), 1000);
                if (b != null) AppExecutors.main(() -> iv.setImageBitmap(b));
            });
            new MaterialAlertDialogBuilder(this)
                    .setTitle(item.fileName)
                    .setView(iv)
                    .setPositiveButton("Close", null)
                    .show();
        } else if ("pdf".equalsIgnoreCase(item.extension)) {
            Intent i = new Intent(this, PdfViewerActivity.class);
            i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, item.localPath);
            i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, item.fileName);
            i.putExtra(PdfViewerActivity.EXTRA_READ_ONLY, true);
            startActivity(i);
        } else {
            AppExecutors.io().execute(() -> {
                String msg;
                try {
                    if ("txt".equalsIgnoreCase(item.extension) || "csv".equalsIgnoreCase(item.extension) || "html".equalsIgnoreCase(item.extension)) {
                        String text = DocumentConverter.readTextFileUtf8(new File(item.localPath));
                        msg = text.length() > 1000 ? text.substring(0, 1000) + "\n…" : text;
                    } else {
                        msg = item.statusNote + "\nSize: " + FormatUtils.formatFileSize(item.fileSizeBytes);
                    }
                } catch (Exception e) {
                    msg = item.statusNote;
                }
                final String finalMsg = msg;
                AppExecutors.main(() -> DialogUtils.showInfo(this, item.fileName, finalMsg));
            });
        }
    }

    private void updateEmpty() {
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private ConversionOptions buildOptions() {
        ConversionOptions o = new ConversionOptions();
        int ps = spPageSize.getSelectedItemPosition();
        if (ps == 1) o.pageSize = ConversionOptions.PageSize.A3;
        else if (ps == 2) o.pageSize = ConversionOptions.PageSize.LETTER;
        else if (ps == 3) o.pageSize = ConversionOptions.PageSize.ORIGINAL;
        else o.pageSize = ConversionOptions.PageSize.A4;

        o.orientation = spOrientation.getSelectedItemPosition() == 1
                ? ConversionOptions.Orientation.LANDSCAPE : ConversionOptions.Orientation.PORTRAIT;

        int m = spMargins.getSelectedItemPosition();
        if (m == 1) o.marginPt = 18f;
        else if (m == 2) o.marginPt = 0f;
        else if (m == 3) o.marginPt = 54f;
        else o.marginPt = 36f;
        return o;
    }

    private void startConversion() {
        if (items.isEmpty()) {
            Toast.makeText(this, "Add one or more files to convert.", Toast.LENGTH_SHORT).show();
            return;
        }
        // Check for unsupported items upfront with honest offline notice
        for (ConvertFileItem it : items) {
            if (!it.supportedOffline) {
                DialogUtils.showError(this, "Cannot Convert Offline: " + it.fileName,
                        it.statusNote + "\n\nRemove this file or replace it with a supported format (.docx, .xlsx, .pptx, .rtf, .txt, .csv, .html, JPG, PNG, WEBP, BMP).");
                return;
            }
        }
        String rawName = filenameInput.getText() == null ? "" : filenameInput.getText().toString().trim();
        if (rawName.isEmpty()) rawName = ThemeManager.getDefaultExportPrefix(this) + "converted";
        File outFile = FileUtils.createExportFile(this, FileUtils.ensurePdfExtension(rawName), "pdf");
        ConversionOptions opts = buildOptions();

        List<File> files = new ArrayList<>();
        List<String> exts = new ArrayList<>();
        long inputBytes = 0;
        for (ConvertFileItem it : items) {
            files.add(new File(it.localPath));
            exts.add(it.extension);
            inputBytes += it.fileSizeBytes;
        }
        final long fIn = inputBytes;

        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(this, "Converting to PDF", "Starting offline conversion…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                DocumentConverter.convertMultipleToSinglePdf(this, files, exts, outFile, opts, progress::update);
                int pages = PdfEngine.getPageCount(this, outFile, null);
                progress.dismiss();
                lastOutputFile = outFile;
                new DocumentRepository(this).recordDocumentEdited(
                        outFile.getName(), null, outFile.getAbsolutePath(),
                        fIn, outFile.length(), pages, "Converted to PDF",
                        "Converted " + files.size() + " file(s) offline");
                AppExecutors.main(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Conversion Complete")
                        .setMessage(outFile.getName() + "\n" + FormatUtils.formatPageCount(pages)
                                + "  •  " + FormatUtils.formatFileSize(outFile.length()))
                        .setPositiveButton("Open PDF", (d, w) -> {
                            Intent i = new Intent(this, PdfViewerActivity.class);
                            i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, outFile.getAbsolutePath());
                            i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, outFile.getName());
                            startActivity(i);
                        })
                        .setNeutralButton("Save Copy To…", (d, w) -> saveCopyLauncher.launch(outFile.getName()))
                        .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, outFile, outFile.getName()))
                        .show());
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Conversion Failed", e.getMessage());
            }
        });
    }
}
