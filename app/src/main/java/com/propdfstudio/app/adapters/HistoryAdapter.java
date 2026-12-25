package com.propdfstudio.app.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.database.EditingHistoryEntity;
import com.propdfstudio.app.utils.FormatUtils;

import java.util.ArrayList;
import java.util.List;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.VH> {
    public interface Listener {
        void onHistoryClick(EditingHistoryEntity entry);
    }

    private final List<EditingHistoryEntity> items = new ArrayList<>();
    private final Listener listener;

    public HistoryAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<EditingHistoryEntity> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_history_row, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        EditingHistoryEntity e = items.get(position);
        h.op.setText(e.operationType);
        h.time.setText(FormatUtils.formatTimestamp(e.timestamp));
        h.docName.setText(e.documentName);
        StringBuilder details = new StringBuilder();
        if (e.details != null && !e.details.isEmpty()) details.append(e.details);
        if (e.outputSizeBytes > 0) {
            if (details.length() > 0) details.append("  •  ");
            details.append(FormatUtils.formatFileSize(e.outputSizeBytes));
        }
        if (e.pageCount > 0) {
            if (details.length() > 0) details.append("  •  ");
            details.append(FormatUtils.formatPageCount(e.pageCount));
        }
        h.details.setText(details.toString());
        h.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onHistoryClick(e);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView op, time, docName, details;

        VH(@NonNull View v) {
            super(v);
            op = v.findViewById(R.id.history_op);
            time = v.findViewById(R.id.history_time);
            docName = v.findViewById(R.id.history_doc_name);
            details = v.findViewById(R.id.history_details);
        }
    }
}
