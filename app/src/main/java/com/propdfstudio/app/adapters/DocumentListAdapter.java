package com.propdfstudio.app.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.utils.FormatUtils;

import java.util.ArrayList;
import java.util.List;

public class DocumentListAdapter extends RecyclerView.Adapter<DocumentListAdapter.VH> {
    public interface Listener {
        void onDocumentClick(DocumentEntity doc);
        void onDocumentMoreClick(DocumentEntity doc, View anchor);
    }

    private final List<DocumentEntity> items = new ArrayList<>();
    private final Listener listener;

    public DocumentListAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<DocumentEntity> docs) {
        items.clear();
        if (docs != null) items.addAll(docs);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_document_row, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        DocumentEntity doc = items.get(position);
        h.name.setText(doc.displayName);
        String meta = FormatUtils.formatPageCount(doc.pageCount) + "  •  "
                + FormatUtils.formatFileSize(doc.fileSizeBytes) + "  •  "
                + FormatUtils.formatTimestamp(doc.isEdited ? doc.lastModifiedAt : doc.lastOpenedAt);
        h.meta.setText(meta);
        if (doc.isEdited && doc.lastOperation != null && !doc.lastOperation.isEmpty()) {
            h.badge.setVisibility(View.VISIBLE);
            h.badge.setText(doc.lastOperation);
        } else {
            h.badge.setVisibility(View.GONE);
        }
        h.itemView.setOnClickListener(v -> listener.onDocumentClick(doc));
        h.more.setOnClickListener(v -> listener.onDocumentMoreClick(doc, h.more));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final TextView badge;
        final ImageButton more;

        VH(@NonNull View v) {
            super(v);
            name = v.findViewById(R.id.doc_name);
            meta = v.findViewById(R.id.doc_meta);
            badge = v.findViewById(R.id.doc_badge);
            more = v.findViewById(R.id.doc_more);
        }
    }
}
