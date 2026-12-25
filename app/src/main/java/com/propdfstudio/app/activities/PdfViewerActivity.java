package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.propdfstudio.app.R;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.views.ZoomableImageView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PdfViewerActivity extends AppCompatActivity {
    public static final String EXTRA_URI = "extra_uri";
    public static final String EXTRA_FILE_PATH = "extra_file_path";
    public static final String EXTRA_DOC_NAME = "extra_doc_name";
    public static final String EXTRA_READ_ONLY = "extra_read_only";

    private ZoomableImageView pageView;
    private ProgressBar loading;
    private SeekBar seekPage;
    private TextView pageIndicator;
    private TextView zoomBadge;
    private View searchContainer;
    private EditText searchInput;
    private TextView searchCount;
    private MaterialToolbar toolbar;

    private File pdfFile;
    private String sourceUriStr;
    private String docName = "Document.pdf";
    private String password;
    private int totalPages = 0;
    private int currentPage = 0;

    private final List<PdfEngine.SearchHit> searchHits = new ArrayList<>();
    private int currentHitIdx = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf_viewer);

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.getMenu().add(0, 1, 0, "Search").setIcon(R.drawable.ic_search).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        toolbar.getMenu().add(0, 2, 1, "Share").setIcon(R.drawable.ic_share).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        toolbar.getMenu().add(0, 3, 2, "Print").setIcon(R.drawable.ic_print).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.getMenu().add(0, 4, 3, "Document Info").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.setOnMenuItemClickListener(item -> {
            if (pdfFile == null) return false;
            switch (item.getItemId()) {
                case 1:
                    searchContainer.setVisibility(View.VISIBLE);
                    searchInput.requestFocus();
                    return true;
                case 2:
                    FileUtils.sharePdf(this, pdfFile, docName);
                    return true;
                case 3:
                    DialogUtils.printPdf(this, pdfFile, docName);
                    return true;
                case 4:
                    DialogUtils.showInfo(this, docName,
                            "Pages: " + totalPages + "\nSize: " + FormatUtils.formatFileSize(pdfFile.length()));
                    return true;
            }
            return false;
        });

        pageView = findViewById(R.id.pdf_page_view);
        loading = findViewById(R.id.progress_loading);
        seekPage = findViewById(R.id.seek_page);
        pageIndicator = findViewById(R.id.tv_page_indicator);
        zoomBadge = findViewById(R.id.tv_zoom_badge);
        searchContainer = findViewById(R.id.search_bar_container);
        searchInput = findViewById(R.id.et_search_query);
        searchCount = findViewById(R.id.tv_search_count);

        pageView.setOnZoomChangeListener(scale ->
                zoomBadge.setText(String.format(Locale.US, "%d%%", Math.round(scale * 100))));

        findViewById(R.id.btn_viewer_zoom_in).setOnClickListener(v -> pageView.zoomBy(1.35f));
        findViewById(R.id.btn_viewer_zoom_out).setOnClickListener(v -> pageView.zoomBy(0.75f));
        findViewById(R.id.btn_prev_page).setOnClickListener(v -> goToPage(currentPage - 1));
        findViewById(R.id.btn_next_page).setOnClickListener(v -> goToPage(currentPage + 1));

        View editBtn = findViewById(R.id.btn_viewer_edit);
        if (getIntent().getBooleanExtra(EXTRA_READ_ONLY, false)) {
            editBtn.setVisibility(View.GONE);
        }
        editBtn.setOnClickListener(v -> {
            if (pdfFile == null) return;
            Intent i = new Intent(this, PdfEditorActivity.class);
            i.putExtra(PdfEditorActivity.EXTRA_FILE_PATH, pdfFile.getAbsolutePath());
            i.putExtra(PdfEditorActivity.EXTRA_DOC_NAME, docName);
            startActivity(i);
        });

        seekPage.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) pageIndicator.setText((progress + 1) + " / " + totalPages);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                goToPage(seekBar.getProgress());
            }
        });

        pageIndicator.setOnClickListener(v -> {
            if (totalPages <= 1) return;
            DialogUtils.promptFilename(this, "Jump to page (1-" + totalPages + ")", String.valueOf(currentPage + 1), txt -> {
                try {
                    int p = Integer.parseInt(txt.replaceAll("\\D+", ""));
                    goToPage(Math.max(0, Math.min(totalPages - 1, p - 1)));
                } catch (NumberFormatException ignored) {
                }
            });
        });

        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runTextSearch(searchInput.getText().toString());
                return true;
            }
            return false;
        });
        findViewById(R.id.btn_search_next).setOnClickListener(v -> {
            if (searchHits.isEmpty()) {
                runTextSearch(searchInput.getText().toString());
            } else {
                currentHitIdx = (currentHitIdx + 1) % searchHits.size();
                jumpToSearchHit(currentHitIdx);
            }
        });
        findViewById(R.id.btn_search_close).setOnClickListener(v -> {
            searchContainer.setVisibility(View.GONE);
            searchHits.clear();
            searchCount.setText("");
        });

        loadInitialDocument();
    }

    private void loadInitialDocument() {
        loading.setVisibility(View.VISIBLE);
        String filePath = getIntent().getStringExtra(EXTRA_FILE_PATH);
        sourceUriStr = getIntent().getStringExtra(EXTRA_URI);
        String passedName = getIntent().getStringExtra(EXTRA_DOC_NAME);

        AppExecutors.io().execute(() -> {
            try {
                if (filePath != null && new File(filePath).exists()) {
                    pdfFile = new File(filePath);
                    docName = passedName != null ? passedName : pdfFile.getName();
                } else if (sourceUriStr != null) {
                    Uri uri = Uri.parse(sourceUriStr);
                    docName = FileUtils.getFileName(this, uri);
                    pdfFile = FileUtils.copyUriToTempFile(this, uri, "view");
                } else {
                    AppExecutors.main(() -> {
                        loading.setVisibility(View.GONE);
                        DialogUtils.showError(this, "No Document", "No PDF document was provided.");
                        finish();
                    });
                    return;
                }
                inspectAndOpen(null);
            } catch (Exception e) {
                AppExecutors.main(() -> {
                    loading.setVisibility(View.GONE);
                    DialogUtils.showError(this, "Unable to Open PDF", e.getMessage());
                });
            }
        });
    }

    private void inspectAndOpen(String pwd) {
        PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, pdfFile, pwd);
        if (info.encrypted) {
            AppExecutors.main(() -> {
                loading.setVisibility(View.GONE);
                DialogUtils.promptPassword(this, "Password Required",
                        "Enter the password to open \"" + docName + "\".",
                        entered -> {
                            loading.setVisibility(View.VISIBLE);
                            AppExecutors.io().execute(() -> {
                                try {
                                    // Decrypt into a temp working copy so PdfRenderer can display pages
                                    File unlocked = FileUtils.createTempFile(this, "unlocked_view", "pdf");
                                    PdfEngine.unlockPdf(this, pdfFile, entered, unlocked);
                                    password = entered;
                                    pdfFile = unlocked;
                                    inspectAndOpen(null);
                                } catch (Exception ex) {
                                    AppExecutors.main(() -> {
                                        loading.setVisibility(View.GONE);
                                        DialogUtils.showError(this, "Incorrect Password", ex.getMessage());
                                    });
                                }
                            });
                        },
                        this::finish);
            });
            return;
        }
        if (!info.valid || info.pageCount <= 0) {
            AppExecutors.main(() -> {
                loading.setVisibility(View.GONE);
                DialogUtils.showError(this, "Invalid PDF", info.error != null ? info.error : "Cannot read PDF.");
            });
            return;
        }

        totalPages = info.pageCount;
        new DocumentRepository(this).recordDocumentOpened(docName, sourceUriStr, pdfFile.getAbsolutePath(),
                pdfFile.length(), totalPages);

        AppExecutors.main(() -> {
            toolbar.setTitle(docName);
            toolbar.setSubtitle(FormatUtils.formatPageCount(totalPages) + "  •  " + FormatUtils.formatFileSize(pdfFile.length()));
            seekPage.setMax(Math.max(0, totalPages - 1));
            goToPage(0);
        });
    }

    private void goToPage(int index) {
        if (pdfFile == null || totalPages == 0) return;
        currentPage = Math.max(0, Math.min(totalPages - 1, index));
        seekPage.setProgress(currentPage);
        pageIndicator.setText((currentPage + 1) + " / " + totalPages);
        loading.setVisibility(View.VISIBLE);

        final int targetIdx = currentPage;
        int widthPx = Math.max(900, Math.min(1800, getResources().getDisplayMetrics().widthPixels * 2));
        AppExecutors.thumbnails().execute(() -> {
            Bitmap bmp = PdfThumbnailLoader.getInstance().renderPage(pdfFile.getAbsolutePath(), targetIdx, widthPx, 0);
            AppExecutors.main(() -> {
                loading.setVisibility(View.GONE);
                if (targetIdx == currentPage && bmp != null) {
                    pageView.setImageBitmap(bmp);
                } else if (bmp == null) {
                    Toast.makeText(this, "Failed to render page " + (targetIdx + 1), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void runTextSearch(String query) {
        if (pdfFile == null || query == null || query.trim().isEmpty()) return;
        searchCount.setText("…");
        AppExecutors.pdf().execute(() -> {
            try {
                List<PdfEngine.SearchHit> hits = PdfEngine.searchTextInPdf(this, pdfFile, query, null);
                AppExecutors.main(() -> {
                    searchHits.clear();
                    searchHits.addAll(hits);
                    if (hits.isEmpty()) {
                        searchCount.setText("0 matches");
                        Toast.makeText(this, "No matches found (or PDF is scanned image-only).", Toast.LENGTH_SHORT).show();
                    } else {
                        currentHitIdx = 0;
                        jumpToSearchHit(0);
                    }
                });
            } catch (Exception e) {
                AppExecutors.main(() -> searchCount.setText("Error"));
            }
        });
    }

    private void jumpToSearchHit(int idx) {
        if (idx < 0 || idx >= searchHits.size()) return;
        PdfEngine.SearchHit hit = searchHits.get(idx);
        searchCount.setText((idx + 1) + "/" + searchHits.size() + " (p." + (hit.pageIndex + 1) + ")");
        goToPage(hit.pageIndex);
    }
}
