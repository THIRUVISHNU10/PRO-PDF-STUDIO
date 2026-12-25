package com.propdfstudio.app.scanner.adapters;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.propdfstudio.app.R;
import com.propdfstudio.app.scanner.models.ScanFilter;

import java.util.EnumMap;
import java.util.Map;

public class FilterPreviewAdapter extends RecyclerView.Adapter<FilterPreviewAdapter.VH> {
    public interface Listener {
        void onFilterSelected(ScanFilter filter);
    }

    private final ScanFilter[] filters = ScanFilter.values();
    private final Map<ScanFilter, Bitmap> thumbnails = new EnumMap<>(ScanFilter.class);
    private ScanFilter selected = ScanFilter.DOCUMENT_COLOR;
    private final Listener listener;

    public FilterPreviewAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setThumbnail(ScanFilter filter, Bitmap bitmap) {
        thumbnails.put(filter, bitmap);
        for (int i = 0; i < filters.length; i++) {
            if (filters[i] == filter) {
                notifyItemChanged(i);
                break;
            }
        }
    }

    public void setSelected(ScanFilter filter) {
        this.selected = filter;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_filter_preview, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Context ctx = h.itemView.getContext();
        ScanFilter f = filters[position];
        h.label.setText(f.shortLabel);
        Bitmap bmp = thumbnails.get(f);
        h.thumb.setImageBitmap(bmp);

        boolean active = f == selected;
        h.card.setStrokeColor(ContextCompat.getColor(ctx, active ? R.color.accent_primary : R.color.border_default));
        h.label.setTextColor(ContextCompat.getColor(ctx, active ? R.color.accent_primary : R.color.text_secondary));
        h.itemView.setOnClickListener(v -> {
            selected = f;
            notifyDataSetChanged();
            listener.onFilterSelected(f);
        });
    }

    @Override
    public int getItemCount() {
        return filters.length;
    }

    static class VH extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView thumb;
        final TextView label;

        VH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.filter_card);
            thumb = v.findViewById(R.id.filter_thumb);
            label = v.findViewById(R.id.filter_label);
        }
    }
}
