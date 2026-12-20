package com.myplyr.mobile;

import android.content.Context;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import com.myplyr.mobile.i18n.T;

@OptIn(markerClass = UnstableApi.class)
public class LocalMediaAdapter extends RecyclerView.Adapter<LocalMediaAdapter.ViewHolder> {

    public interface Listener {
        void onMediaClick(LocalMediaItem item);
        void onMediaShare(LocalMediaItem item);
    }

    private final List<LocalMediaItem> allItems;
    private final List<LocalMediaItem> displayedItems;
    private final Listener listener;
    private int currentSort = 0;

    public LocalMediaAdapter(List<LocalMediaItem> items, Listener listener) {
        this.allItems = new ArrayList<>(items);
        this.displayedItems = new ArrayList<>(items);
        this.listener = listener;
    }

    public void setCurrentSort(int sort) {
        this.currentSort = sort;
    }

    public int getCurrentSort() {
        return currentSort;
    }

    public void updateData(List<LocalMediaItem> newItems) {
        this.allItems.clear();
        this.allItems.addAll(newItems);
        this.displayedItems.clear();
        this.displayedItems.addAll(newItems);
        notifyDataSetChanged();
    }

    public static String normalizeSearch(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.getDefault())
                .replace('أ', 'ا')
                .replace('إ', 'ا')
                .replace('آ', 'ا')
                .replace('ة', 'ه')
                .replace('ى', 'ي')
                .trim();
    }

    public void filter(String query) {
        displayedItems.clear();
        if (query == null || query.trim().isEmpty()) {
            displayedItems.addAll(allItems);
        } else {
            String normQ = normalizeSearch(query);
            for (LocalMediaItem item : allItems) {
                boolean matchesTitle = item.title != null && normalizeSearch(item.title).contains(normQ);
                boolean matchesFolder = item.folderName != null && normalizeSearch(item.folderName).contains(normQ);
                boolean matchesArtist = item.artist != null && normalizeSearch(item.artist).contains(normQ);
                if (matchesTitle || matchesFolder || matchesArtist) {
                    displayedItems.add(item);
                }
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_local_media, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LocalMediaItem item = displayedItems.get(position);
        Context ctx = holder.itemView.getContext();

        holder.tvTitle.setText(item.title);

        // Source folder badge in theme color
        String folder = item.folderName;
        if (folder != null && !folder.trim().isEmpty()) {
            holder.tvFolderBadge.setText(folder);
            holder.tvFolderBadge.setVisibility(View.VISIBLE);
        } else {
            holder.tvFolderBadge.setText(item.isVideo ? T.tr("فيديو", "Video") : T.tr("صوت", "Audio"));
            holder.tvFolderBadge.setVisibility(View.VISIBLE);
        }

        // Subtitle info: duration and artist
        StringBuilder info = new StringBuilder();
        if (item.durationMs > 0) {
            info.append(PlayerActivity.formatTime(item.durationMs));
        }
        if (!item.isVideo && item.artist != null && !item.artist.isEmpty() && !"<unknown>".equalsIgnoreCase(item.artist)) {
            if (info.length() > 0) info.append(" • ");
            info.append(item.artist);
        }

        String formattedSize = (item.sizeBytes > 0) ? DownloadHelper.formatFileSize(item.sizeBytes) : "";

        // Prominent size on largest size sort
        if (currentSort == LocalMediaActivity.SORT_SIZE_DESC || currentSort == LocalMediaActivity.SORT_SIZE_ASC) {
            if (!formattedSize.isEmpty()) {
                holder.tvSizeProminent.setText(formattedSize);
                holder.tvSizeProminent.setVisibility(View.VISIBLE);
            } else {
                holder.tvSizeProminent.setVisibility(View.GONE);
            }
        } else {
            holder.tvSizeProminent.setVisibility(View.GONE);
            if (!formattedSize.isEmpty()) {
                if (info.length() > 0) info.append(" • ");
                info.append(formattedSize);
            }
        }

        holder.tvInfo.setText(info.toString());
        holder.tvInfo.setVisibility(info.length() > 0 ? View.VISIBLE : View.GONE);

        // Duration overlay badge on thumbnail
        if (item.durationMs > 0) {
            holder.tvDuration.setText(PlayerActivity.formatTime(item.durationMs));
            holder.tvDuration.setVisibility(View.VISIBLE);
        } else {
            holder.tvDuration.setVisibility(View.GONE);
        }

        // Thumbnail loading
        LocalMediaScanner.loadThumbnail(ctx, item, holder.ivThumbnail);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onMediaClick(item);
        });

        holder.btnPlay.setOnClickListener(v -> {
            if (listener != null) listener.onMediaClick(item);
        });

        holder.btnShare.setOnClickListener(v -> {
            if (listener != null) listener.onMediaShare(item);
        });
    }

    @Override
    public int getItemCount() {
        return displayedItems.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivThumbnail;
        final TextView tvDuration;
        final TextView tvTitle;
        final TextView tvFolderBadge;
        final TextView tvInfo;
        final TextView tvSizeProminent;
        final ImageButton btnShare;
        final ImageButton btnPlay;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivThumbnail = itemView.findViewById(R.id.iv_thumbnail);
            tvDuration = itemView.findViewById(R.id.tv_duration);
            tvTitle = itemView.findViewById(R.id.tv_title);
            tvFolderBadge = itemView.findViewById(R.id.tv_folder_badge);
            tvInfo = itemView.findViewById(R.id.tv_info);
            tvSizeProminent = itemView.findViewById(R.id.tv_size_prominent);
            btnShare = itemView.findViewById(R.id.btn_share);
            btnPlay = itemView.findViewById(R.id.btn_play);
        }
    }
}
