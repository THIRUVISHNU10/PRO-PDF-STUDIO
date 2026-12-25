package com.propdfstudio.app.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.propdfstudio.app.R;
import com.propdfstudio.app.adapters.HistoryAdapter;
import com.propdfstudio.app.repository.DocumentRepository;

import java.io.File;

public class HistoryActivity extends AppCompatActivity {
    private DocumentRepository repo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.getMenu().add(0, 1, 0, "Clear Log").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Clear History Log")
                        .setMessage("Remove all recorded editing history entries?")
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.action_clear, (d, w) -> repo.clearHistory())
                        .show();
                return true;
            }
            return false;
        });

        repo = new DocumentRepository(this);
        RecyclerView rv = findViewById(R.id.rv_history);
        TextView empty = findViewById(R.id.tv_empty_history);
        rv.setLayoutManager(new LinearLayoutManager(this));

        HistoryAdapter adapter = new HistoryAdapter(entry -> {
            if (entry.outputPath != null && new File(entry.outputPath).exists()) {
                Intent i = new Intent(this, PdfViewerActivity.class);
                i.putExtra(PdfViewerActivity.EXTRA_FILE_PATH, entry.outputPath);
                i.putExtra(PdfViewerActivity.EXTRA_DOC_NAME, entry.documentName);
                startActivity(i);
            } else {
                Toast.makeText(this, "Output file is no longer in local exports.", Toast.LENGTH_SHORT).show();
            }
        });
        rv.setAdapter(adapter);

        repo.getAllHistory().observe(this, list -> {
            adapter.submitList(list);
            empty.setVisibility(list == null || list.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }
}
