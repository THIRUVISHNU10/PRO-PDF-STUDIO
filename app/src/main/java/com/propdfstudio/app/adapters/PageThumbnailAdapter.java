package com.propdfstudio.app.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.propdfstudio.app.R;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.services.PdfThumbnailLoader;

import java.util.List;
import java.util.Set;

public class PageThumbnailAdapter extends RecyclerView.Adapter<PageThumbnailAdapter.VH> {
    public interface Listener {
        void onPageClick(int position, PageModel page);
        void onPageLongClick(int position, PageModel page);
        void onStartDrag(RecyclerView.ViewHolder holder);
    }

    private final List<PageModel> pages;
    private final Set<String> selectedIds;
    private final Listener listener;
    private int thumbWidthPx = 280;
    private boolean showDragHandle = true;

    public PageThumbnailAdapter(List<PageModel> pages, Set<String> selectedIds, Listener listener) {
        this.pages = pages;
        this.selectedIds = selectedIds;
        this.listener = listener;
        setHasStableIds(true);
    }

    public void setThumbWidthPx(int widthPx) {
        this.thumbWidthPx = Math.max(180, widthPx);
    }

    public void setShowDragHandle(boolean show) {
        this.showDragHandle = show;
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return pages.get(position).uniqueId.hashCode();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_page_thumbnail, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Context ctx = h.itemView.getContext();
        PageModel p = pages.get(position);
        boolean selected = selectedIds.contains(p.uniqueId);

        if (selected) {
            h.card.setStrokeColor(ContextCompat.getColor(ctx, R.color.accent_primary));
            h.card.setStrokeWidth(Math.round(2.5f * ctx.getResources().getDisplayMetrics().density));
            h.card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_container));
            h.checkBadge.setVisibility(View.VISIBLE);
        } else {
            h.card.setStrokeColor(ContextCompat.getColor(ctx, R.color.border_default));
            h.card.setStrokeWidth(Math.round(1.0f * ctx.getResources().getDisplayMetrics().density));
            h.card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card));
            h.checkBadge.setVisibility(View.GONE);
        }

        if (p.isBlank) {
            h.tag.setVisibility(View.VISIBLE);
            h.tag.setText("Blank");
            h.number.setText((position + 1) + " • Blank");
        } else if (p.isCopy) {
            h.tag.setVisibility(View.VISIBLE);
            h.tag.setText("Copy");
            h.number.setText((position + 1) + " • " + p.label);
        } else {
            h.tag.setVisibility(View.GONE);
            h.number.setText("Page " + (position + 1));
        }

        int rot = ((p.rotationOffset % 360) + 360) % 360;
        if (rot != 0) {
            h.rotBadge.setVisibility(View.VISIBLE);
            h.rotBadge.setText(rot + "°");
        } else {
            h.rotBadge.setVisibility(View.GONE);
        }

        PdfThumbnailLoader.getInstance().loadThumbnailInto(
                h.image, p.sourceFilePath, p.sourcePageIndex, p.rotationOffset, thumbWidthPx);

        h.dragHandle.setVisibility(showDragHandle ? View.VISIBLE : View.GONE);
        h.dragHandle.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && listener != null) {
                listener.onStartDrag(h);
                return true;
            }
            return false;
        });

        h.card.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onPageClick(pos, pages.get(pos));
            }
        });
        h.card.setOnLongClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onPageLongClick(pos, pages.get(pos));
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return pages.size();
    }

    public static class VH extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final FrameLayout checkBadge;
        final TextView tag;
        final TextView rotBadge;
        final TextView number;
        final ImageView dragHandle;

        VH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.thumb_card);
            image = v.findViewById(R.id.thumb_image);
            checkBadge = v.findViewById(R.id.thumb_check_badge);
            tag = v.findViewById(R.id.thumb_tag);
            rotBadge = v.findViewById(R.id.thumb_rot_badge);
            number = v.findViewById(R.id.thumb_number);
            dragHandle = v.findViewById(R.id.thumb_drag_handle);
        }
    }
}
