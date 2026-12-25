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

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.activities.ConvertToPdfActivity;
import com.propdfstudio.app.activities.HistoryActivity;
import com.propdfstudio.app.activities.MainActivity;
import com.propdfstudio.app.activities.PdfEditorActivity;
import com.propdfstudio.app.activities.PdfViewerActivity;
import com.propdfstudio.app.scanner.activities.ScannerDashboardActivity;
import com.propdfstudio.app.adapters.DocumentListAdapter;
import com.propdfstudio.app.adapters.ToolGridAdapter;
import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.services.ToolRegistry;
import com.propdfstudio.app.utils.DialogUtils;
import com.propdfstudio.app.utils.FileUtils;
import com.propdfstudio.app.viewmodels.HomeViewModel;

import java.io.File;

public class HomeFragment extends Fragment {
    private HomeViewModel viewModel;
    private DocumentListAdapter recentAdapter;
    private DocumentListAdapter editedAdapter;
    private View emptyRecentCard;
    private View editedSection;
    private TextView recentHeader;

    private final ActivityResultLauncher<String[]> openPdfLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && getContext() != null) {
                    FileUtils.tryPersistReadPermission(requireContext(), uri);
                    Intent i = new Intent(requireContext(), PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_URI, uri.toString());
                    startActivity(i);
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(HomeViewModel.class);

        emptyRecentCard = view.findViewById(R.id.card_empty_recent);
        editedSection = view.findViewById(R.id.section_edited_container);
        recentHeader = view.findViewById(R.id.tv_recent_header);

        view.findViewById(R.id.btn_scan_pdf).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ScannerDashboardActivity.class)));
        view.findViewById(R.id.btn_open_pdf).setOnClickListener(v ->
                openPdfLauncher.launch(new String[]{"application/pdf"}));
        view.findViewById(R.id.btn_quick_convert).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ConvertToPdfActivity.class)));
        view.findViewById(R.id.btn_history).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), HistoryActivity.class)));
        view.findViewById(R.id.tv_open_history).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), HistoryActivity.class)));
        view.findViewById(R.id.btn_settings).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToTab(R.id.nav_settings);
            }
        });
        view.findViewById(R.id.tv_see_all_tools).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToTab(R.id.nav_tools);
            }
        });
        view.findViewById(R.id.tv_see_all_recent).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToTab(R.id.nav_recent);
            }
        });

        RecyclerView rvTools = view.findViewById(R.id.rv_home_tools);
        rvTools.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        ToolGridAdapter toolAdapter = new ToolGridAdapter(ToolRegistry.getMainTools(), item ->
                ToolRegistry.launchTool(requireContext(), item.id));
        rvTools.setAdapter(toolAdapter);

        RecyclerView rvRecent = view.findViewById(R.id.rv_recent_docs);
        rvRecent.setLayoutManager(new LinearLayoutManager(requireContext()));
        recentAdapter = new DocumentListAdapter(docListener);
        rvRecent.setAdapter(recentAdapter);

        RecyclerView rvEdited = view.findViewById(R.id.rv_recently_edited);
        rvEdited.setLayoutManager(new LinearLayoutManager(requireContext()));
        editedAdapter = new DocumentListAdapter(docListener);
        rvEdited.setAdapter(editedAdapter);

        EditText search = view.findViewById(R.id.et_home_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s == null ? "" : s.toString().trim();
                viewModel.setSearchQuery(q);
                recentHeader.setText(q.isEmpty() ? getString(R.string.section_recent_docs) : "Search Results");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        viewModel.getSearchResults().observe(getViewLifecycleOwner(), docs -> {
            recentAdapter.submitList(docs);
            emptyRecentCard.setVisibility(docs == null || docs.isEmpty() ? View.VISIBLE : View.GONE);
        });

        viewModel.getRecentlyEditedDocuments().observe(getViewLifecycleOwner(), docs -> {
            if (docs == null || docs.isEmpty()) {
                editedSection.setVisibility(View.GONE);
            } else {
                editedSection.setVisibility(View.VISIBLE);
                editedAdapter.submitList(docs);
            }
        });
    }

    private final DocumentListAdapter.Listener docListener = new DocumentListAdapter.Listener() {
        @Override
        public void onDocumentClick(DocumentEntity doc) {
            openDocument(doc, false);
        }

        @Override
        public void onDocumentMoreClick(DocumentEntity doc, View anchor) {
            PopupMenu menu = new PopupMenu(requireContext(), anchor);
            menu.getMenu().add(0, 1, 0, "Open in Viewer");
            menu.getMenu().add(0, 2, 1, "Edit Pages");
            menu.getMenu().add(0, 3, 2, "Share");
            menu.getMenu().add(0, 4, 3, "Print");
            menu.getMenu().add(0, 5, 4, "Remove from Recent");
            menu.setOnMenuItemClickListener(item -> {
                switch (item.getItemId()) {
                    case 1:
                        openDocument(doc, false);
                        return true;
                    case 2:
                        openDocument(doc, true);
                        return true;
                    case 3:
                        shareDoc(doc);
                        return true;
                    case 4:
                        printDoc(doc);
                        return true;
                    case 5:
                        viewModel.getRepository().deleteDocument(doc);
                        return true;
                }
                return false;
            });
            menu.show();
        }
    };

    private void openDocument(DocumentEntity doc, boolean editMode) {
        Intent i = new Intent(requireContext(), editMode ? PdfEditorActivity.class : PdfViewerActivity.class);
        if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_FILE_PATH : PdfViewerActivity.EXTRA_FILE_PATH, doc.cachedPath);
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_DOC_NAME : PdfViewerActivity.EXTRA_DOC_NAME, doc.displayName);
            startActivity(i);
        } else if (doc.uriString != null && !doc.uriString.isEmpty()) {
            i.putExtra(editMode ? PdfEditorActivity.EXTRA_URI : PdfViewerActivity.EXTRA_URI, doc.uriString);
            startActivity(i);
        } else {
            Toast.makeText(requireContext(), "This document is no longer available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareDoc(DocumentEntity doc) {
        if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
            FileUtils.sharePdf(requireContext(), new File(doc.cachedPath), doc.displayName);
        } else if (doc.uriString != null) {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, Uri.parse(doc.uriString));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share PDF"));
        }
    }

    private void printDoc(DocumentEntity doc) {
        if (doc.cachedPath != null && new File(doc.cachedPath).exists()) {
            DialogUtils.printPdf(requireContext(), new File(doc.cachedPath), doc.displayName);
        } else {
            Toast.makeText(requireContext(), "Open the PDF first to print it.", Toast.LENGTH_SHORT).show();
        }
    }
}
