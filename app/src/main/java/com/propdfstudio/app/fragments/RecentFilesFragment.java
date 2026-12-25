package com.propdfstudio.app.fragments;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.propdfstudio.app.R;
import com.propdfstudio.app.activities.HistoryActivity;
import com.propdfstudio.app.activities.PdfEditorActivity;
import com.propdfstudio.app.activities.PdfViewerActivity;
import com.propdfstudio.app.adapters.DocumentListAdapter;
import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.viewmodels.RecentFilesViewModel;

import java.io.File;
import java.util.List;

public class RecentFilesFragment extends Fragment {
    private RecentFilesViewModel viewModel;
    private DocumentListAdapter adapter;
    private View emptyView;
    private List<DocumentEntity> latestDocs;
    private TextView sortBtn;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_recent_files, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(RecentFilesViewModel.class);

        emptyView = view.findViewById(R.id.layout_empty_recent);
        sortBtn = view.findViewById(R.id.btn_sort);

        view.findViewById(R.id.btn_recent_history).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), HistoryActivity.class)));

        RecyclerView rv = view.findViewById(R.id.rv_recent_list);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new DocumentListAdapter(new DocumentListAdapter.Listener() {
            @Override
            public void onDocumentClick(DocumentEntity doc) {
                openDoc(doc, false);
            }

            @Override
            public void onDocumentMoreClick(DocumentEntity doc, View anchor) {
                showDocMenu(doc, anchor);
            }
        });
        rv.setAdapter(adapter);

        ChipGroup group = view.findViewById(R.id.chip_group_filter);
        group.setOnCheckedStateChangeListener((g, checkedIds) -> {
            if (checkedIds.contains(R.id.chip_opened)) viewModel.setFilterMode(RecentFilesViewModel.FILTER_OPENED);
            else if (checkedIds.contains(R.id.chip_edited)) viewModel.setFilterMode(RecentFilesViewModel.FILTER_EDITED);
            else viewModel.setFilterMode(RecentFilesViewModel.FILTER_ALL);
            refreshList();
        });

        sortBtn.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(requireContext(), sortBtn);
            menu.getMenu().add(0, RecentFilesViewModel.SORT_RECENT, 0, "Most Recent");
            menu.getMenu().add(0, RecentFilesViewModel.SORT_NAME, 1, "Name (A–Z)");
            menu.getMenu().add(0, RecentFilesViewModel.SORT_SIZE, 2, "Largest First");
            menu.setOnMenuItemClickListener(item -> {
                viewModel.setSortMode(item.getItemId());
                if (item.getItemId() == RecentFilesViewModel.SORT_NAME) sortBtn.setText("Sort: Name");
                else if (item.getItemId() == RecentFilesViewModel.SORT_SIZE) sortBtn.setText("Sort: Size");
                else sortBtn.setText("Sort: Recent");
                refreshList();
                return true;
            });
            menu.show();
        });

        EditText search = view.findViewById(R.id.et_recent_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                viewModel.setSearchQuery(s == null ? "" : s.toString());
                refreshList();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        viewModel.getAllDocuments().observe(getViewLifecycleOwner(), docs -> {
            latestDocs = docs;
            refreshList();
        });
    }

    private void refreshList() {
        List<DocumentEntity> filtered = viewModel.applyFilterAndSort(latestDocs);
        adapter.submitList(filtered);
        emptyView.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openDoc(DocumentEntity doc, boolean editMode) {
        Intent i = new Intent(requireContext(), editMode ? PdfEditorActivity.class : PdfViewerActivity.class);
        if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_FILE_PATH : PdfViewerActivity.EXTRA_FILE_PATH, doc.cachedPath);
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_DOC_NAME : PdfViewerActivity.EXTRA_DOC_NAME, doc.displayName);
            startActivity(i);
        } else if (doc.uriString != null && !doc.uriString.isEmpty()) {
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_URI : PdfViewerActivity.EXTRA_URI, doc.uriString);
            startActivity(i);
        } else {
            Toast.makeText(requireContext(), "File is no longer available on device.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showDocMenu(DocumentEntity doc, View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenu().add(0, 1, 0, "Open in Viewer");
        menu.getMenu().add(0, 2, 1, "Edit Pages");
        menu.getMenu().add(0, 3, 2, "Share");
        menu.getMenu().add(0, 4, 3, "Print");
        menu.getMenu().add(0, 5, 4, "Document Info");
        menu.getMenu().add(0, 6, 5, "Remove from History");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    openDoc(doc, false);
                    return true;
                case 2:
                    openDoc(doc, true);
                    return true;
                case 3:
                    if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
                        FileUtils.sharePdf(requireContext(), new File(doc.cachedPath), doc.displayName);
                    } else if (doc.uriString != null) {
                        Intent s = new Intent(Intent.ACTION_SEND);
                        s.setType("application/pdf");
                        s.putExtra(Intent.EXTRA_STREAM, Uri.parse(doc.uriString));
                        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(s, "Share PDF"));
                    }
                    return true;
                case 4:
                    if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
                        DialogUtils.printPdf(requireContext(), new File(doc.cachedPath), doc.displayName);
                    } else {
                        Toast.makeText(requireContext(), "Open the PDF first to print it.", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                case 5:
                    DialogUtils.showInfo(requireContext(), doc.displayName,
                            "Pages: " + doc.pageCount
                                    + "\nSize: " + FormatUtils.formatFileSize(doc.fileSizeBytes)
                                    + "\nLast Action: " + (doc.lastOperation != null ? doc.lastOperation : "Opened")
                                    + "\nUpdated: " + FormatUtils.formatTimestamp(doc.lastModifiedAt));
                    return true;
                case 6:
                    viewModel.deleteDocument(doc);
                    return true;
            }
            return false;
        });
        menu.show();
    }
}
