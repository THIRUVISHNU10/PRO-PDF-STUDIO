package com.propdfstudio.app.adapters;

import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.models.MergeFileItem;
import com.propdfstudio.app.services.PdfThumbnailLoader;
import com.propdfstudio.app.utils.FormatUtils;

import java.util.List;

public class MergeFileAdapter extends RecyclerView.Adapter<MergeFileAdapter.VH> {
    public interface Listener {
        void onPreview(MergeFileItem item);
        void onRemove(int position);
        void onStartDrag(RecyclerView.ViewHolder holder);
    }

    private final List<MergeFileItem> items;
    private final Listener listener;

    public MergeFileAdapter(List<MergeFileItem> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_merge_file, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        MergeFileItem item = items.get(position);
        h.name.setText(item.fileName);
        h.meta.setText(FormatUtils.formatPageCount(item.pageCount) + "  •  "
                + FormatUtils.formatFileSize(item.fileSizeBytes));
        PdfThumbnailLoader.getInstance().loadThumbnailInto(h.thumb, item.localPath, 0, 0, 120);

        h.drag.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                listener.onStartDrag(h);
                return true;
            }
            return false;
        });
        h.preview.setOnClickListener(v -> listener.onPreview(item));
        h.remove.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onRemove(pos);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView drag, thumb;
        final TextView name, meta;
        final ImageButton preview, remove;

        VH(@NonNull View v) {
            super(v);
            drag = v.findViewById(R.id.file_drag_handle);
            thumb = v.findViewById(R.id.file_thumb);
            name = v.findViewById(R.id.file_name);
            meta = v.findViewById(R.id.file_meta);
            preview = v.findViewById(R.id.file_preview);
            remove = v.findViewById(R.id.file_remove);
        }
    }
}
