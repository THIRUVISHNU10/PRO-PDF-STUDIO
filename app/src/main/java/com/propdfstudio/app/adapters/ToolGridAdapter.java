package com.propdfstudio.app.adapters;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.models.ToolItem;

import java.util.ArrayList;
import java.util.List;

public class ToolGridAdapter extends RecyclerView.Adapter<ToolGridAdapter.VH> {
    public interface OnToolClickListener {
        void onToolClick(ToolItem item);
    }

    private final List<ToolItem> items = new ArrayList<>();
    private final OnToolClickListener listener;

    public ToolGridAdapter(List<ToolItem> initial, OnToolClickListener listener) {
        if (initial != null) items.addAll(initial);
        this.listener = listener;
    }

    public void submitList(List<ToolItem> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tool_card, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Context ctx = h.itemView.getContext();
        ToolItem item = items.get(position);
        h.title.setText(item.titleRes);
        h.desc.setText(item.descRes);
        h.icon.setImageResource(item.iconRes);
        h.iconBg.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, item.bgTintRes)));
        ImageViewCompat.setImageTintList(h.icon, ColorStateList.valueOf(ContextCompat.getColor(ctx, item.fgTintRes)));
        h.itemView.setOnClickListener(v -> listener.onToolClick(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final FrameLayout iconBg;
        final ImageView icon;
        final TextView title;
        final TextView desc;

        VH(@NonNull View v) {
            super(v);
            iconBg = v.findViewById(R.id.tool_icon_bg);
            icon = v.findViewById(R.id.tool_icon);
            title = v.findViewById(R.id.tool_title);
            desc = v.findViewById(R.id.tool_desc);
        }
    }
}
