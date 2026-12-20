package com.myplyr.mobile;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class IptvFavoriteAdapter extends RecyclerView.Adapter<IptvFavoriteAdapter.ViewHolder> {

    public interface Listener {
        void onFavoriteClick(JSONObject item);
        void onFavoriteLongClick(JSONObject item);
        void onFavoriteDelete(JSONObject item);
    }

    private final List<JSONObject> items = new ArrayList<>();
    private final Listener listener;
    private List<JSONObject> historyCache;

    public IptvFavoriteAdapter(List<JSONObject> items, Listener listener) {
        this(items, listener, null);
    }

    public IptvFavoriteAdapter(List<JSONObject> items, Listener listener, Context context) {
        if (items != null) {
            this.items.addAll(items);
        }
        this.listener = listener;
        if (context != null) {
            this.historyCache = HistoryStore.getInstance(context).getAll();
        }
    }

    public void setItems(List<JSONObject> newItems, Context context) {
        this.items.clear();
        if (newItems != null) {
            this.items.addAll(newItems);
        }
        if (context != null) {
            this.historyCache = HistoryStore.getInstance(context).getAll();
        }
        notifyDataSetChanged();
    }

    public static String getItemType(JSONObject item) {
        if (item == null) return "live";
        String type = item.optString("type", "");
        if ("series".equalsIgnoreCase(type)) return "series";
        String ckey = item.optString("ckey", "");
        if (ckey.startsWith("series_")) return "series";
        if (ckey.startsWith("ep_")) return "episode";
        if (ckey.startsWith("vod_")) return "movie";
        if (ckey.startsWith("live_")) return "live";
        String url = item.optString("url", "");
        if (url.startsWith("series:")) return "series";
        if (url.contains("/series/")) return "episode";
        if (url.contains("/movie/")) return "movie";
        if (url.contains("/live/")) return "live";
        return "live";
    }

    public static String formatRelativeTime(Context ctx, long ts) {
        if (ts <= 0) return "";
        long diff = System.currentTimeMillis() - ts;
        if (diff < 0) diff = 0;
        long minutes = diff / (60 * 1000);
        long hours = diff / (60 * 60 * 1000);
        long days = diff / (24 * 60 * 60 * 1000);

        if (minutes < 1) {
            return ctx.getString(R.string.fav_added_just_now);
        } else if (minutes < 60) {
            return ctx.getString(R.string.fav_added_ago_minutes, minutes);
        } else if (hours < 24) {
            return ctx.getString(R.string.fav_added_ago_hours, hours);
        } else if (days == 1) {
            return ctx.getString(R.string.fav_added_yesterday);
        } else if (days < 7) {
            return ctx.getString(R.string.fav_added_ago_days, days);
        } else if (days < 14) {
            return ctx.getString(R.string.fav_added_week_ago);
        } else {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy/MM/dd", Locale.getDefault());
            return sdf.format(new Date(ts));
        }
    }

    public static int getWatchPercent(Context context, JSONObject favItem, List<JSONObject> historyCache) {
        if (favItem == null) return -1;
        String url = favItem.optString("url", "").trim();
        String directUrl = favItem.optString("direct_url", "").trim();
        String ckey = favItem.optString("ckey", "").trim();

        List<JSONObject> history = historyCache != null ? historyCache : HistoryStore.getInstance(context).getAll();
        for (JSONObject h : history) {
            String hUrl = h.optString("url", "").trim();
            String hKey = h.optString("key", "").trim();

            boolean match = false;
            if (!url.isEmpty() && (url.equals(hUrl) || url.equals(hKey))) {
                match = true;
            } else if (!directUrl.isEmpty() && (directUrl.equals(hUrl) || directUrl.equals(hKey))) {
                match = true;
            } else if (!ckey.isEmpty()) {
                if (ckey.equals(hKey)) {
                    match = true;
                } else if (ckey.startsWith("ep_") && ("iptv:ep:" + ckey.substring(3)).equals(hKey)) {
                    match = true;
                } else if (ckey.startsWith("vod_") && ("iptv:vod:" + ckey.substring(4)).equals(hKey)) {
                    match = true;
                } else if (ckey.startsWith("series_") && hKey.contains(ckey.substring(7))) {
                    match = true;
                }
            }

            if (match) {
                long pos = h.optLong("pos", 0);
                long dur = h.optLong("dur", 0);
                if (pos > 0 && dur > 0) {
                    int pct = (int) ((pos * 100) / dur);
                    return Math.min(100, Math.max(0, pct));
                }
            }
        }
        return -1;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_iptv_favorite, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Context context = holder.itemView.getContext();
        JSONObject item = items.get(position);
        String name = item.optString("name");
        String cover = item.optString("cover");
        long ts = item.optLong("ts", 0);
        String type = getItemType(item);

        holder.tvTitle.setText(name);

        // Relative addition time
        String timeAgo = formatRelativeTime(context, ts);
        if (!timeAgo.isEmpty()) {
            holder.tvTimeAgo.setText(timeAgo);
            holder.tvTimeAgo.setVisibility(View.VISIBLE);
        } else {
            holder.tvTimeAgo.setVisibility(View.GONE);
        }

        // Type badge setup
        int badgeBg;
        int badgeTextColor;
        int badgeTextRes;
        int placeholderRes;

        switch (type) {
            case "series":
                badgeBg = R.drawable.bg_badge_series;
                badgeTextColor = ContextCompat.getColor(context, R.color.theme_cyberpunk);
                badgeTextRes = R.string.fav_type_series;
                placeholderRes = R.drawable.ic_series;
                break;
            case "movie":
                badgeBg = R.drawable.bg_badge_movie;
                badgeTextColor = ContextCompat.getColor(context, R.color.accent);
                badgeTextRes = R.string.fav_type_movie;
                placeholderRes = R.drawable.ic_movie;
                break;
            case "episode":
                badgeBg = R.drawable.bg_badge_episode;
                badgeTextColor = ContextCompat.getColor(context, R.color.theme_ocean);
                badgeTextRes = R.string.fav_type_episode;
                placeholderRes = R.drawable.ic_movie;
                break;
            case "live":
            default:
                badgeBg = R.drawable.bg_badge_live;
                badgeTextColor = ContextCompat.getColor(context, R.color.status_blocked_text);
                badgeTextRes = R.string.fav_type_live;
                placeholderRes = R.drawable.ic_live;
                break;
        }

        holder.tvBadge.setBackgroundResource(badgeBg);
        holder.tvBadge.setTextColor(badgeTextColor);
        holder.tvBadge.setText(badgeTextRes);

        // Poster / Logo sizing
        boolean isLive = "live".equals(type);
        ViewGroup.LayoutParams lp = holder.cardThumb.getLayoutParams();
        float density = context.getResources().getDisplayMetrics().density;
        if (isLive) {
            lp.width = (int) (44 * density + 0.5f);
            lp.height = (int) (44 * density + 0.5f);
            holder.cardThumb.setLayoutParams(lp);
            holder.ivCover.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = (int) (4 * density + 0.5f);
            holder.ivCover.setPadding(pad, pad, pad, pad);
        } else {
            lp.width = (int) (64 * density + 0.5f);
            lp.height = (int) (96 * density + 0.5f);
            holder.cardThumb.setLayoutParams(lp);
            holder.ivCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            holder.ivCover.setPadding(0, 0, 0, 0);
        }

        if (cover != null && !cover.trim().isEmpty()) {
            holder.ivCover.clearColorFilter();
            IptvImageLoader.getInstance().load(holder.ivCover, cover, placeholderRes);
        } else {
            // Backward compatibility for items with no cover
            holder.ivCover.setImageResource(placeholderRes);
            if (!isLive) {
                holder.ivCover.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                int pad = (int) (14 * density + 0.5f);
                holder.ivCover.setPadding(pad, pad, pad, pad);
            }
            holder.ivCover.setColorFilter(ContextCompat.getColor(context, R.color.dim));
        }

        // Subtitle: informative watch progress or live stream indicator
        if (isLive) {
            holder.tvSubtitle.setText(R.string.fav_live_now);
            holder.tvSubtitle.setTextColor(ContextCompat.getColor(context, R.color.status_ok_text));
        } else {
            int pct = getWatchPercent(context, item, historyCache);
            if (pct >= 0) {
                holder.tvSubtitle.setText(context.getString(R.string.fav_watch_pct, pct));
                holder.tvSubtitle.setTextColor(ContextCompat.getColor(context, R.color.status_ok_text));
            } else {
                holder.tvSubtitle.setText(R.string.fav_not_watched);
                holder.tvSubtitle.setTextColor(ContextCompat.getColor(context, R.color.dim));
            }
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onFavoriteClick(item);
        });

        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onFavoriteLongClick(item);
                return true;
            }
            return false;
        });

        holder.btnDelete.setOnClickListener(v -> {
            if (listener != null) listener.onFavoriteDelete(item);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final MaterialCardView cardThumb;
        final ImageView ivCover;
        final TextView tvBadge;
        final TextView tvTimeAgo;
        final TextView tvTitle;
        final TextView tvSubtitle;
        final ImageButton btnDelete;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            cardThumb = itemView.findViewById(R.id.card_thumb);
            ivCover = itemView.findViewById(R.id.iv_cover);
            tvBadge = itemView.findViewById(R.id.tv_badge);
            tvTimeAgo = itemView.findViewById(R.id.tv_time_ago);
            tvTitle = itemView.findViewById(R.id.tv_title);
            tvSubtitle = itemView.findViewById(R.id.tv_subtitle);
            btnDelete = itemView.findViewById(R.id.btn_delete);
        }
    }
}
