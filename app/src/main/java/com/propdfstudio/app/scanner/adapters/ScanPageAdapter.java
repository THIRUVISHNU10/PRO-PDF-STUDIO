package com.propdfstudio.app.scanner.adapters;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import com.propdfstudio.app.scanner.models.ScanPageModel;
import com.propdfstudio.app.utils.AppExecutors;

import java.io.File;
import java.util.List;
import java.util.Set;

public class ScanPageAdapter extends RecyclerView.Adapter<ScanPageAdapter.VH> {
    public interface Listener {
        void onClick(int position, ScanPageModel page);
        void onLongClick(int position, ScanPageModel page);
        void onStartDrag(RecyclerView.ViewHolder holder);
    }

    private final List<ScanPageModel> pages;
    private final Set<String> selectedIds;
    private final Listener listener;

    public ScanPageAdapter(List<ScanPageModel> pages, Set<String> selectedIds, Listener listener) {
        this.pages = pages;
        this.selectedIds = selectedIds;
        this.listener = listener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        return pages.get(position).id.hashCode();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_scan_page, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Context ctx = h.itemView.getContext();
        ScanPageModel p = pages.get(position);
        boolean selected = selectedIds.contains(p.id);

        if (selected) {
            h.card.setStrokeColor(ContextCompat.getColor(ctx, R.color.accent_primary));
            h.card.setStrokeWidth(Math.round(2.5f * ctx.getResources().getDisplayMetrics().density));
            h.card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_container));
            h.check.setVisibility(View.VISIBLE);
        } else {
            h.card.setStrokeColor(ContextCompat.getColor(ctx, R.color.border_default));
            h.card.setStrokeWidth(Math.round(1.0f * ctx.getResources().getDisplayMetrics().density));
            h.card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card));
            h.check.setVisibility(View.GONE);
        }

        h.num.setText("Page " + (position + 1));
        h.filterBadge.setText(p.filter.shortLabel);

        String path = (p.thumbnailPath != null && new File(p.thumbnailPath).exists())
                ? p.thumbnailPath
                : (p.processedImagePath != null && new File(p.processedImagePath).exists() ? p.processedImagePath : p.originalImagePath);
        h.img.setTag(path);
        h.img.setImageBitmap(null);
        if (path != null && new File(path).exists()) {
            AppExecutors.thumbnails().execute(() -> {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, o);
                int sample = 1;
                while (o.outWidth / sample > 480 || o.outHeight / sample > 640) sample *= 2;
                o.inJustDecodeBounds = false;
                o.inSampleSize = sample;
                Bitmap b = BitmapFactory.decodeFile(path, o);
                if (b != null) AppExecutors.main(() -> {
                    if (path.equals(h.img.getTag())) h.img.setImageBitmap(b);
                });
            });
        }

        h.drag.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                listener.onStartDrag(h);
                return true;
            }
            return false;
        });
        h.card.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onClick(pos, pages.get(pos));
        });
        h.card.setOnLongClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                listener.onLongClick(pos, pages.get(pos));
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return pages.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView img, drag;
        final FrameLayout check;
        final TextView num, filterBadge;

        VH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.scan_page_card);
            img = v.findViewById(R.id.scan_page_img);
            check = v.findViewById(R.id.scan_page_check);
            num = v.findViewById(R.id.scan_page_num);
            filterBadge = v.findViewById(R.id.scan_page_filter_badge);
            drag = v.findViewById(R.id.scan_page_drag);
        }
    }
}
