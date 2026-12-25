package com.propdfstudio.app.scanner.adapters;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.database.ScanSessionEntity;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.FormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ScanSessionAdapter extends RecyclerView.Adapter<ScanSessionAdapter.VH> {
    public interface Listener {
        void onClick(ScanSessionEntity entity);
        void onMore(ScanSessionEntity entity, View anchor);
    }

    private final List<ScanSessionEntity> items = new ArrayList<>();
    private final Listener listener;

    public ScanSessionAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<ScanSessionEntity> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_scan_session, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        ScanSessionEntity e = items.get(position);
        h.name.setText(e.documentName);
        String meta = FormatUtils.formatPageCount(e.pageCount) + "  •  "
                + FormatUtils.formatFileSize(e.fileSizeBytes) + "  •  "
                + FormatUtils.formatTimestamp(e.updatedAt);
        h.meta.setText(meta);
        h.ocrBadge.setVisibility(e.ocrEnabled ? View.VISIBLE : View.GONE);

        h.thumb.setImageBitmap(null);
        h.thumb.setTag(e.previewThumbPath);
        if (e.previewThumbPath != null && new File(e.previewThumbPath).exists()) {
            final String path = e.previewThumbPath;
            AppExecutors.thumbnails().execute(() -> {
                Bitmap b = BitmapFactory.decodeFile(path);
                if (b != null) AppExecutors.main(() -> {
                    if (path.equals(h.thumb.getTag())) h.thumb.setImageBitmap(b);
                });
            });
        }
        h.itemView.setOnClickListener(v -> listener.onClick(e));
        h.more.setOnClickListener(v -> listener.onMore(e, h.more));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView thumb;
        final TextView name, meta, ocrBadge;
        final ImageButton more;

        VH(@NonNull View v) {
            super(v);
            thumb = v.findViewById(R.id.scan_thumb);
            name = v.findViewById(R.id.scan_name);
            meta = v.findViewById(R.id.scan_meta);
            ocrBadge = v.findViewById(R.id.scan_ocr_badge);
            more = v.findViewById(R.id.scan_more);
        }
    }
}
