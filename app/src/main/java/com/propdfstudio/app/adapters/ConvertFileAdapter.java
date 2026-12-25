package com.propdfstudio.app.adapters;

import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.propdfstudio.app.R;
import com.propdfstudio.app.conversion.DocumentConverter;
import com.propdfstudio.app.conversion.ImageToPdfConverter;
import com.propdfstudio.app.models.ConvertFileItem;
import com.propdfstudio.app.utils.AppExecutors;
import com.propdfstudio.app.utils.FormatUtils;

import java.io.File;
import java.util.List;
import java.util.Locale;

public class ConvertFileAdapter extends RecyclerView.Adapter<ConvertFileAdapter.VH> {
    public interface Listener {
        void onPreview(ConvertFileItem item);
        void onRemove(int position);
        void onStartDrag(RecyclerView.ViewHolder holder);
    }

    private final List<ConvertFileItem> items;
    private final Listener listener;

    public ConvertFileAdapter(List<ConvertFileItem> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_convert_file, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        ConvertFileItem item = items.get(position);
        h.name.setText(item.fileName);
        h.status.setText(FormatUtils.formatFileSize(item.fileSizeBytes) + "  •  " + item.statusNote);
        h.status.setTextColor(ContextCompat.getColor(h.itemView.getContext(),
                item.supportedOffline ? R.color.text_secondary : R.color.status_warning));
        h.extBadge.setText(item.extension.toUpperCase(Locale.US));

        if (DocumentConverter.isImageExtension(item.extension)) {
            h.thumb.setVisibility(View.VISIBLE);
            h.extBadge.setVisibility(View.GONE);
            String path = item.localPath;
            h.thumb.setTag(path);
            h.thumb.setImageBitmap(null);
            AppExecutors.thumbnails().execute(() -> {
                Bitmap b = ImageToPdfConverter.decodeSampledWithExif(new File(path), 160);
                if (b != null) {
                    AppExecutors.main(() -> {
                        if (path.equals(h.thumb.getTag())) h.thumb.setImageBitmap(b);
                    });
                }
            });
        } else {
            h.thumb.setVisibility(View.GONE);
            h.extBadge.setVisibility(View.VISIBLE);
        }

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
        final TextView extBadge, name, status;
        final ImageButton preview, remove;

        VH(@NonNull View v) {
            super(v);
            drag = v.findViewById(R.id.conv_drag_handle);
            thumb = v.findViewById(R.id.conv_thumb);
            extBadge = v.findViewById(R.id.conv_ext_badge);
            name = v.findViewById(R.id.conv_name);
            status = v.findViewById(R.id.conv_status);
            preview = v.findViewById(R.id.conv_preview);
            remove = v.findViewById(R.id.conv_remove);
        }
    }
}
