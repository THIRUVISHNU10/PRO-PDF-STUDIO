package com.propdfstudio.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.PageThumbnailAdapter;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.pdf.PdfEngine;
import com.propdfstudio.app.pdf.UndoRedoManager;
import com.propdfstudio.app.repository.DocumentRepository;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.ThemeManager;
import com.propdfstudio.app.viewmodels.PdfEditorViewModel;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PdfEditorActivity extends AppCompatActivity {
    public static final String EXTRA_FILE_PATH = "extra_file_path";
    public static final String EXTRA_URI = "extra_uri";
    public static final String EXTRA_DOC_NAME = "extra_doc_name";
    public static final String EXTRA_INITIAL_MODE = "extra_initial_mode";

    private PdfEditorViewModel viewModel;
    private MaterialToolbar toolbar;
    private MenuItem undoItem, redoItem, saveItem;
    private RecyclerView rvPages;
    private View pickPdfLayout;
    private View selectionBar;
    private TextView selectionSummary;
    private TextView gridColsBtn;
    private ProgressBar progressEditor;
    private PageThumbnailAdapter adapter;
    private ItemTouchHelper touchHelper;
    private List<PageModel> dragBeforeSnapshot;
    private int gridCols = 2;

    private File pendingSaveFile;
    private String pendingSaveName;

    private final ActivityResultLauncher<String[]> openPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    FileUtils.tryPersistReadPermission(this, uri);
                    loadFromUri(uri);
                }
            });

    private final ActivityResultLauncher<String> createPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), uri -> {
                if (uri != null && pendingSaveFile != null) {
                    AppExecutors.io().execute(() -> {
                        try {
                            FileUtils.copyFileToUri(this, pendingSaveFile, uri);
                            AppExecutors.main(() -> Toast.makeText(this, "Saved to chosen location.", Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            DialogUtils.showError(this, "Export Failed", e.getMessage());
                        }
                    });
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf_editor);

        viewModel = new ViewModelProvider(this).get(PdfEditorViewModel.class);

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> confirmExit());
        undoItem = toolbar.getMenu().add(0, 1, 0, R.string.action_undo);
        undoItem.setIcon(R.drawable.ic_undo).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        redoItem = toolbar.getMenu().add(0, 2, 1, R.string.action_redo);
        redoItem.setIcon(R.drawable.ic_redo).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        saveItem = toolbar.getMenu().add(0, 3, 2, R.string.action_save);
        saveItem.setIcon(R.drawable.ic_save).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        toolbar.getMenu().add(0, 4, 3, "Preview Result").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.getMenu().add(0, 5, 4, "Open Different PDF").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.getMenu().add(0, 6, 5, "Watermark This PDF").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.getMenu().add(0, 7, 6, "Add Page Numbers").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.getMenu().add(0, 8, 7, "Crop Pages").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.setOnMenuItemClickListener(this::onToolbarAction);

        rvPages = findViewById(R.id.rv_pages);
        pickPdfLayout = findViewById(R.id.layout_pick_pdf);
        selectionBar = findViewById(R.id.selection_bar);
        selectionSummary = findViewById(R.id.tv_selection_summary);
        gridColsBtn = findViewById(R.id.btn_grid_cols);
        progressEditor = findViewById(R.id.progress_editor);

        String mode = getIntent().getStringExtra(EXTRA_INITIAL_MODE);
        TextView pickTitle = findViewById(R.id.tv_pick_title);
        if ("DUPLICATE".equals(mode)) pickTitle.setText("Choose a PDF to duplicate pages");
        else if ("DELETE".equals(mode)) pickTitle.setText("Choose a PDF to delete pages");
        else if ("REORDER".equals(mode)) pickTitle.setText("Choose a PDF to reorder pages");
        else if ("ROTATE".equals(mode)) pickTitle.setText("Choose a PDF to rotate pages");
        else if ("INSERT".equals(mode)) pickTitle.setText("Choose a PDF to insert blank pages");

        findViewById(R.id.btn_pick_pdf).setOnClickListener(v ->
                openPdfLauncher.launch(new String[]{"application/pdf"}));

        adapter = new PageThumbnailAdapter(viewModel.getPages(), viewModel.getSelectedIds(),
                new PageThumbnailAdapter.Listener() {
                    @Override
                    public void onPageClick(int position, PageModel page) {
                        viewModel.toggleSelection(page.uniqueId);
                        adapter.notifyItemChanged(position);
                        refreshUiState();
                    }

                    @Override
                    public void onPageLongClick(int position, PageModel page) {
                        showPagePreviewDialog(position, page);
                    }

                    @Override
                    public void onStartDrag(RecyclerView.ViewHolder holder) {
                        dragBeforeSnapshot = UndoRedoManager.SnapshotCommand.cloneList(viewModel.getPages());
                        touchHelper.startDrag(holder);
                    }
                });

        rvPages.setLayoutManager(new GridLayoutManager(this, gridCols));
        rvPages.setAdapter(adapter);
        setupDragAndDrop();

        findViewById(R.id.btn_select_all).setOnClickListener(v -> {
            viewModel.selectAll();
            adapter.notifyDataSetChanged();
            refreshUiState();
        });
        findViewById(R.id.btn_deselect_all).setOnClickListener(v -> {
            viewModel.deselectAll();
            adapter.notifyDataSetChanged();
            refreshUiState();
        });
        gridColsBtn.setOnClickListener(v -> {
            gridCols = gridCols == 2 ? 3 : (gridCols == 3 ? 4 : 2);
            gridColsBtn.setText(gridCols + "×");
            rvPages.setLayoutManager(new GridLayoutManager(this, gridCols));
            adapter.setThumbWidthPx(getResources().getDisplayMetrics().widthPixels / gridCols);
            adapter.notifyDataSetChanged();
        });

        findViewById(R.id.act_delete).setOnClickListener(v -> onDeleteAction());
        findViewById(R.id.act_duplicate).setOnClickListener(v -> onDuplicateAction());
        findViewById(R.id.act_rotate).setOnClickListener(v -> onRotateAction());
        findViewById(R.id.act_reorder).setOnClickListener(v -> onReorderAction());
        findViewById(R.id.act_extract).setOnClickListener(v -> onExtractAction());
        findViewById(R.id.act_insert).setOnClickListener(v -> onInsertBlankAction());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                confirmExit();
            }
        });

        // Initial document if passed
        String fp = getIntent().getStringExtra(EXTRA_FILE_PATH);
        String uriStr = getIntent().getStringExtra(EXTRA_URI);
        String docName = getIntent().getStringExtra(EXTRA_DOC_NAME);
        if (fp != null && new File(fp).exists()) {
            loadLocalFile(new File(fp), docName != null ? docName : new File(fp).getName(), null);
        } else if (uriStr != null) {
            loadFromUri(Uri.parse(uriStr));
        } else {
            showPickerState(true);
        }
        refreshUiState();
    }

    private void setupDragAndDrop() {
        ItemTouchHelper.SimpleCallback cb = new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return false;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                Collections.swap(viewModel.getPages(), from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                if (dragBeforeSnapshot != null) {
                    viewModel.commitReorder(dragBeforeSnapshot, viewModel.getPages());
                    dragBeforeSnapshot = null;
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                }
            }
        };
        touchHelper = new ItemTouchHelper(cb);
        touchHelper.attachToRecyclerView(rvPages);
    }

    private boolean onToolbarAction(MenuItem item) {
        if (viewModel.getPages().isEmpty() && item.getItemId() != 5) {
            Toast.makeText(this, "Open a PDF first.", Toast.LENGTH_SHORT).show();
            return true;
        }
        switch (item.getItemId()) {
            case 1:
                String u = viewModel.undo();
                if (u != null) {
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                    Toast.makeText(this, "Undid: " + u, Toast.LENGTH_SHORT).show();
                }
                return true;
            case 2:
                String r = viewModel.redo();
                if (r != null) {
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                    Toast.makeText(this, "Redid: " + r, Toast.LENGTH_SHORT).show();
                }
                return true;
            case 3:
                exportCurrentSession(false);
                return true;
            case 4:
                exportCurrentSession(true);
                return true;
            case 5:
                openPdfLauncher.launch(new String[]{"application/pdf"});
                return true;
            case 6:
                launchToolWithCurrent(WatermarkActivity.class);
                return true;
            case 7:
                launchToolWithCurrent(PageNumbersActivity.class);
                return true;
            case 8:
                launchToolWithCurrent(CropPdfActivity.class);
                return true;
        }
        return false;
    }

    private void launchToolWithCurrent(Class<?> cls) {
        if (viewModel.getSourceFilePath() == null) return;
        Intent i = new Intent(this, cls);
        i.putExtra("extra_file_path", viewModel.getSourceFilePath());
        i.putExtra("extra_doc_name", viewModel.getDocumentName());
        startActivity(i);
    }

    private void loadFromUri(Uri uri) {
        progressEditor.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            try {
                String name = FileUtils.getFileName(this, uri);
                File temp = FileUtils.copyUriToTempFile(this, uri, "edit");
                loadLocalFile(temp, name, null);
            } catch (Exception e) {
                AppExecutors.main(() -> {
                    progressEditor.setVisibility(View.GONE);
                    DialogUtils.showError(this, "Failed to Import PDF", e.getMessage());
                });
            }
        });
    }

    private void loadLocalFile(File file, String name, String pwd) {
        progressEditor.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            PdfEngine.PdfInfo info = PdfEngine.inspectPdf(this, file, pwd);
            if (info.encrypted) {
                AppExecutors.main(() -> {
                    progressEditor.setVisibility(View.GONE);
                    DialogUtils.promptPassword(this, "Encrypted PDF",
                            "Enter the password to edit \"" + name + "\".",
                            entered -> {
                                progressEditor.setVisibility(View.VISIBLE);
                                AppExecutors.io().execute(() -> {
                                    try {
                                        File dec = FileUtils.createTempFile(this, "edit_dec", "pdf");
                                        PdfEngine.unlockPdf(this, file, entered, dec);
                                        loadLocalFile(dec, name, null);
                                    } catch (Exception ex) {
                                        AppExecutors.main(() -> {
                                            progressEditor.setVisibility(View.GONE);
                                            DialogUtils.showError(this, "Incorrect Password", ex.getMessage());
                                        });
                                    }
                                });
                            }, null);
                });
                return;
            }
            if (!info.valid || info.pageCount <= 0) {
                AppExecutors.main(() -> {
                    progressEditor.setVisibility(View.GONE);
                    DialogUtils.showError(this, "Invalid PDF", info.error);
                });
                return;
            }
            AppExecutors.main(() -> {
                progressEditor.setVisibility(View.GONE);
                viewModel.startSession(file.getAbsolutePath(), name, null, file.length(), info.pageCount);
                showPickerState(false);
                adapter.notifyDataSetChanged();
                refreshUiState();
            });
        });
    }

    private void showPickerState(boolean showPicker) {
        pickPdfLayout.setVisibility(showPicker ? View.VISIBLE : View.GONE);
        rvPages.setVisibility(showPicker ? View.GONE : View.VISIBLE);
        selectionBar.setVisibility(showPicker ? View.GONE : View.VISIBLE);
    }

    private void refreshUiState() {
        int total = viewModel.getPages().size();
        int sel = viewModel.getSelectedIds().size();

        if (total > 0) {
            toolbar.setTitle(viewModel.getDocumentName());
            toolbar.setSubtitle(FormatUtils.formatPageCount(total)
                    + (viewModel.hasUnsavedChanges() ? " • Unsaved edits" : ""));
        } else {
            toolbar.setTitle("PDF Editor");
            toolbar.setSubtitle(null);
        }

        if (undoItem != null) {
            undoItem.setEnabled(viewModel.canUndo());
            if (undoItem.getIcon() != null) undoItem.getIcon().setAlpha(viewModel.canUndo() ? 255 : 90);
        }
        if (redoItem != null) {
            redoItem.setEnabled(viewModel.canRedo());
            if (redoItem.getIcon() != null) redoItem.getIcon().setAlpha(viewModel.canRedo() ? 255 : 90);
        }
        if (saveItem != null) {
            saveItem.setEnabled(total > 0);
            if (saveItem.getIcon() != null) saveItem.getIcon().setAlpha(total > 0 ? 255 : 90);
        }

        if (sel == 0) {
            selectionSummary.setText("Tap pages to select • Drag ⋮⋮ to reorder");
            selectionSummary.setTextColor(getColor(R.color.text_secondary));
        } else {
            String nums = FormatUtils.formatSelectedPages(viewModel.getSelectedOneBasedPositions());
            selectionSummary.setText(sel + " selected (" + nums + ")");
            selectionSummary.setTextColor(getColor(R.color.accent_primary));
        }
    }

    private void onDeleteAction() {
        int sel = viewModel.getSelectedIds().size();
        if (sel == 0) {
            Toast.makeText(this, "Select one or more pages to delete.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (sel >= viewModel.getPages().size()) {
            DialogUtils.showError(this, "Cannot Delete All Pages",
                    "A PDF must contain at least one page. Deselect at least one page before deleting.");
            return;
        }
        String nums = FormatUtils.formatSelectedPages(viewModel.getSelectedOneBasedPositions());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + sel + (sel == 1 ? " Page?" : " Pages?"))
                .setMessage("Pages " + nums + " will be removed from this editing session. You can undo this action anytime, and your original file stays untouched.")
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) -> {
                    viewModel.deleteSelected();
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                    Toast.makeText(this, "Deleted " + sel + " page(s). Tap Undo to revert.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void onDuplicateAction() {
        int sel = viewModel.getSelectedIds().size();
        if (sel == 0) {
            Toast.makeText(this, "Select one or more pages to duplicate.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(this, 20);
        container.setPadding(pad, DialogUtils.dp(this, 10), pad, 0);

        TextView lblCopies = new TextView(this);
        lblCopies.setText("Number of copies per selected page:");
        lblCopies.setTextColor(getColor(R.color.text_primary));
        container.addView(lblCopies);

        EditText etCopies = new EditText(this);
        etCopies.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCopies.setText("1");
        container.addView(etCopies);

        TextView lblPos = new TextView(this);
        lblPos.setText("Insertion position:");
        lblPos.setPadding(0, DialogUtils.dp(this, 14), 0, DialogUtils.dp(this, 6));
        lblPos.setTextColor(getColor(R.color.text_primary));
        container.addView(lblPos);

        RadioGroup rg = new RadioGroup(this);
        RadioButton rbAfter = new RadioButton(this);
        rbAfter.setText("Immediately after each original page");
        rbAfter.setId(View.generateViewId());
        rbAfter.setChecked(true);
        RadioButton rbEnd = new RadioButton(this);
        rbEnd.setText("At the end of the document");
        rbEnd.setId(View.generateViewId());
        RadioButton rbCustom = new RadioButton(this);
        rbCustom.setText("At custom position (1-" + (viewModel.getPages().size() + 1) + ")");
        rbCustom.setId(View.generateViewId());
        rg.addView(rbAfter);
        rg.addView(rbEnd);
        rg.addView(rbCustom);
        container.addView(rg);

        EditText etPos = new EditText(this);
        etPos.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPos.setHint("Insert at page number");
        etPos.setText(String.valueOf(viewModel.getPages().size() + 1));
        etPos.setVisibility(View.GONE);
        container.addView(etPos);

        rg.setOnCheckedChangeListener((g, id) ->
                etPos.setVisibility(id == rbCustom.getId() ? View.VISIBLE : View.GONE));

        new MaterialAlertDialogBuilder(this)
                .setTitle("Duplicate " + sel + (sel == 1 ? " Page" : " Pages"))
                .setView(container)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_duplicate, (d, w) -> {
                    int copies = 1;
                    try {
                        copies = Integer.parseInt(etCopies.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                    }
                    copies = Math.max(1, Math.min(50, copies));

                    int mode = 0;
                    int customPos = viewModel.getPages().size() + 1;
                    if (rg.getCheckedRadioButtonId() == rbEnd.getId()) mode = 1;
                    else if (rg.getCheckedRadioButtonId() == rbCustom.getId()) {
                        mode = 2;
                        try {
                            customPos = Integer.parseInt(etPos.getText().toString().trim());
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    viewModel.duplicateSelected(copies, mode, customPos);
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                    Toast.makeText(this, "Duplicated " + sel + " page(s) × " + copies, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void onRotateAction() {
        int sel = viewModel.getSelectedIds().size();
        if (sel == 0) {
            Toast.makeText(this, "Select one or more pages to rotate.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] options = new String[]{"Rotate 90° Clockwise", "Rotate 180°", "Rotate 270° Clockwise (90° Left)"};
        int[] angles = new int[]{90, 180, 270};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Rotate " + sel + (sel == 1 ? " Page" : " Pages"))
                .setItems(options, (d, which) -> {
                    viewModel.rotateSelected(angles[which]);
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void onReorderAction() {
        int sel = viewModel.getSelectedIds().size();
        if (sel == 0) {
            Toast.makeText(this, "Drag the ⋮⋮ handle on any page to reorder, or select pages to move together.", Toast.LENGTH_LONG).show();
            return;
        }
        int maxPos = Math.max(1, viewModel.getPages().size() - sel + 1);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(this, 20);
        wrap.setPadding(pad, DialogUtils.dp(this, 10), pad, 0);
        TextView hint = new TextView(this);
        hint.setText("Move " + sel + " selected page(s) to position (1–" + maxPos + "):");
        hint.setTextColor(getColor(R.color.text_secondary));
        wrap.addView(hint);
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText("1");
        wrap.addView(et);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Move Selected Pages")
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton("Move", (d, w) -> {
                    int pos = 1;
                    try {
                        pos = Integer.parseInt(et.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                    }
                    viewModel.moveSelectedToPosition(pos);
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                })
                .show();
    }

    private void onExtractAction() {
        int sel = viewModel.getSelectedIds().size();
        if (sel == 0) {
            Toast.makeText(this, "Select one or more pages to extract.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<PageModel> subset = new ArrayList<>();
        for (PageModel p : viewModel.getPages()) {
            if (viewModel.getSelectedIds().contains(p.uniqueId)) subset.add(p.deepCopyWithSameId());
        }
        String defaultName = ThemeManager.getDefaultExportPrefix(this)
                + FormatUtils.stripExtension(viewModel.getDocumentName()) + "_extracted.pdf";
        DialogUtils.promptFilename(this, "Extract " + sel + " Page(s)", defaultName, fileName ->
                runBuild(subset, fileName, false, "Extracted Pages"));
    }

    private void onInsertBlankAction() {
        if (viewModel.getPages().isEmpty()) {
            Toast.makeText(this, "Open a PDF first.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = DialogUtils.dp(this, 20);
        wrap.setPadding(pad, DialogUtils.dp(this, 10), pad, 0);

        Spinner spSize = new Spinner(this);
        spSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"A4 (210 × 297 mm)", "A3 (297 × 420 mm)", "Letter (8.5 × 11 in)"}));
        wrap.addView(spSize);

        RadioGroup rgOrient = new RadioGroup(this);
        rgOrient.setOrientation(RadioGroup.HORIZONTAL);
        rgOrient.setPadding(0, DialogUtils.dp(this, 10), 0, DialogUtils.dp(this, 10));
        RadioButton rbP = new RadioButton(this);
        rbP.setText("Portrait");
        rbP.setChecked(true);
        rbP.setId(View.generateViewId());
        RadioButton rbL = new RadioButton(this);
        rbL.setText("Landscape");
        rbL.setId(View.generateViewId());
        rgOrient.addView(rbP);
        rgOrient.addView(rbL);
        wrap.addView(rgOrient);

        TextView lbl = new TextView(this);
        lbl.setText("Insert at page position (1–" + (viewModel.getPages().size() + 1) + "):");
        wrap.addView(lbl);
        EditText etPos = new EditText(this);
        etPos.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPos.setText(String.valueOf(viewModel.getPages().size() + 1));
        wrap.addView(etPos);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Insert Blank Page")
                .setView(wrap)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_insert, (d, w) -> {
                    PDRectangle rect = spSize.getSelectedItemPosition() == 1 ? PDRectangle.A3
                            : (spSize.getSelectedItemPosition() == 2 ? PDRectangle.LETTER : PDRectangle.A4);
                    boolean landscape = rgOrient.getCheckedRadioButtonId() == rbL.getId();
                    float width = landscape ? Math.max(rect.getWidth(), rect.getHeight()) : Math.min(rect.getWidth(), rect.getHeight());
                    float height = landscape ? Math.min(rect.getWidth(), rect.getHeight()) : Math.max(rect.getWidth(), rect.getHeight());
                    int pos = viewModel.getPages().size() + 1;
                    try {
                        pos = Integer.parseInt(etPos.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                    }
                    viewModel.insertBlankPage(width, height, pos);
                    adapter.notifyDataSetChanged();
                    refreshUiState();
                })
                .show();
    }

    private void showPagePreviewDialog(int position, PageModel page) {
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        int pad = DialogUtils.dp(this, 16);
        iv.setPadding(pad, pad, pad, pad);
        iv.setBackgroundColor(getColor(R.color.pdf_canvas_bg));
        int w = Math.min(1200, getResources().getDisplayMetrics().widthPixels);
        if (page.isBlank) {
            iv.setImageBitmap(PdfThumbnailLoader.getInstance().createBlankThumbnail(w));
        } else {
            AppExecutors.thumbnails().execute(() -> {
                Bitmap b = PdfThumbnailLoader.getInstance().renderPage(page.sourceFilePath, page.sourcePageIndex, w, page.rotationOffset);
                if (b != null) AppExecutors.main(() -> iv.setImageBitmap(b));
            });
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Page " + (position + 1) + (page.isCopy ? " (Copy)" : ""))
                .setView(iv)
                .setPositiveButton("Close", null)
                .show();
    }

    private void exportCurrentSession(boolean previewOnly) {
        if (viewModel.getPages().isEmpty()) {
            DialogUtils.showError(this, "Empty Document", "Cannot export an empty PDF.");
            return;
        }
        List<PageModel> snapshot = UndoRedoManager.SnapshotCommand.cloneList(viewModel.getPages());
        if (previewOnly) {
            File tmp = FileUtils.createTempFile(this, "preview_edit", "pdf");
            runBuild(snapshot, tmp.getName(), true, "Preview");
        } else {
            String defaultName = ThemeManager.getDefaultExportPrefix(this)
                    + FormatUtils.stripExtension(viewModel.getDocumentName()) + "_edited.pdf";
            DialogUtils.promptFilename(this, "Export Modified PDF", defaultName, fileName ->
                    runBuild(snapshot, fileName, false, "Edited Pages"));
        }
    }

    private void runBuild(List<PageModel> pages, String fileName, boolean previewOnly, String opLabel) {
        DialogUtils.ProgressHandle progress = DialogUtils.showProgress(
                this, previewOnly ? "Preparing Preview" : "Exporting PDF", "Starting…", false);
        AppExecutors.pdf().execute(() -> {
            try {
                File out = previewOnly
                        ? FileUtils.createTempFile(this, "preview", "pdf")
                        : FileUtils.createExportFile(this, fileName, "pdf");
                PdfEngine.buildFromPageModels(this, pages, out, null, progress::update);
                progress.dismiss();

                if (previewOnly) {
                    AppExecutors.main(() -> {
                        Intent i = new Intent(this, PdfViewerActivity.class);
                        i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, out.getAbsolutePath());
                        i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, "Preview — " + viewModel.getDocumentName());
                        i.putExtra(PdfViewerActivity.EXTRA_READ_ONLY, true);
                        startActivity(i);
                    });
                } else {
                    if ("Edited Pages".equals(opLabel)) viewModel.markSaved();
                    new DocumentRepository(this).recordDocumentEdited(
                            out.getName(), null, out.getAbsolutePath(),
                            viewModel.getOriginalSizeBytes(), out.length(), pages.size(),
                            opLabel, pages.size() + " page(s) exported");
                    AppExecutors.main(() -> showExportCompleteDialog(out, pages.size(), opLabel));
                }
            } catch (Exception e) {
                progress.dismiss();
                DialogUtils.showError(this, "Export Failed", e.getMessage());
            }
        });
    }

    private void showExportCompleteDialog(File out, int pageCount, String opLabel) {
        pendingSaveFile = out;
        pendingSaveName = out.getName();
        String msg = out.getName() + "\n"
                + FormatUtils.formatPageCount(pageCount) + "  •  "
                + FormatUtils.formatFileSize(out.length());
        new MaterialAlertDialogBuilder(this)
                .setTitle(opLabel + " Saved")
                .setMessage(msg)
                .setPositiveButton("Open PDF", (d, w) -> {
                    Intent i = new Intent(this, PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, out.getAbsolutePath());
                    i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, out.getName());
                    startActivity(i);
                })
                .setNeutralButton("Save Copy To…", (d, w) -> createPdfLauncher.launch(out.getName()))
                .setNegativeButton("Share", (d, w) -> FileUtils.sharePdf(this, out, out.getName()))
                .show();
        refreshUiState();
    }

    private void confirmExit() {
        if (!viewModel.hasUnsavedChanges()) {
            finish();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Unsaved Changes")
                .setMessage("You have unsaved page edits. Export before leaving?")
                .setPositiveButton("Export", (d, w) -> exportCurrentSession(false))
                .setNegativeButton("Discard", (d, w) -> finish())
                .setNeutralButton(R.string.action_cancel, null)
                .show();
    }
}
