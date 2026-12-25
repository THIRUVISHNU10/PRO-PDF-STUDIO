package com.propdfstudio.app.fragments;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.ToolGridAdapter;
import com.propdfstudio.app.models.ToolItem;
import com.propdfstudio.app.services.ToolRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ToolsFragment extends Fragment {
    private List<ToolItem> allTools;
    private ToolGridAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_tools, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        allTools = ToolRegistry.getAllTools();

        RecyclerView rv = view.findViewById(R.id.rv_all_tools);
        rv.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        adapter = new ToolGridAdapter(allTools, item -> ToolRegistry.launchTool(requireContext(), item.id));
        rv.setAdapter(adapter);

        EditText search = view.findViewById(R.id.et_tools_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                if (q.isEmpty()) {
                    adapter.submitList(allTools);
                    return;
                }
                List<ToolItem> filtered = new ArrayList<>();
                for (ToolItem t : allTools) {
                    String title = getString(t.titleRes).toLowerCase(Locale.ROOT);
                    String desc = getString(t.descRes).toLowerCase(Locale.ROOT);
                    if (title.contains(q) || desc.contains(q) || t.category.toLowerCase(Locale.ROOT).contains(q)) {
                        filtered.add(t);
                    }
                }
                adapter.submitList(filtered);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
    }
}
