package com.myplyr.mobile;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.myplyr.mobile.i18n.T;

public class LinkAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {
        void onContinue(JSONObject entry);
        void onRestart(JSONObject entry);
        void onDelete(JSONObject entry);
        void onRename(JSONObject entry);
        void onSummary(JSONObject entry);

        /** v7.9.2: «احذف كل شيء إلا هذا المسلسل» — يستقبل كل حلقات المسلسل المطلوب الاحتفاظ بها. */
        void onKeepOnlySeries(java.util.List<JSONObject> episodes);
    }

    public static final int VIEW_TYPE_SINGLE = 0;
    public static final int VIEW_TYPE_SERIES_HEADER = 1;
    public static final int VIEW_TYPE_SERIES_EPISODE = 2;

    public static class SeriesGroup {
        public final String key;
        public final String title;
        public final List<JSONObject> episodes = new ArrayList<>();

        public SeriesGroup(String key, String title) {
            this.key = key;
            this.title = title;
        }
    }

    public static class DisplayItem {
        public final int type;
        public final JSONObject linkEntry;
        public final SeriesGroup seriesGroup;
        public final int episodeIndex;

        public DisplayItem(int type, JSONObject linkEntry, SeriesGroup seriesGroup, int episodeIndex) {
            this.type = type;
            this.linkEntry = linkEntry;
            this.seriesGroup = seriesGroup;
            this.episodeIndex = episodeIndex;
        }
    }

    private final List<JSONObject> rawItems;
    private final Listener listener;
    private final List<DisplayItem> displayItems = new ArrayList<>();
    private final Set<String> expandedSeries = new HashSet<>();
    private long lastDeleteClick = 0;

    public LinkAdapter(List<JSONObject> items, Listener listener) {
        this.rawItems = items != null ? items : new ArrayList<>();
        this.listener = listener;
        rebuildDisplayItems();
    }

    public void updateItems(List<JSONObject> newItems) {
        this.rawItems.clear();
        if (newItems != null) {
            this.rawItems.addAll(newItems);
        }
        rebuildDisplayItems();
        notifyDataSetChanged();
    }

    private void rebuildDisplayItems() {
        displayItems.clear();

        // 1. Group items by series key
        Map<String, SeriesGroup> groups = new LinkedHashMap<>();
        for (JSONObject item : rawItems) {
            if (item == null) continue;
            String name = item.optString("name", "");
            SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
            String key = (info != null && info.seriesKey != null) ? info.seriesKey : "";
            if (key.isEmpty()) {
                key = item.optString("url", "");
            }
            SeriesGroup g = groups.get(key);
            if (g == null) {
                String groupTitle = (info != null && info.seriesTitle != null && !info.seriesTitle.isEmpty())
                        ? info.seriesTitle : name;
                g = new SeriesGroup(key, groupTitle);
                groups.put(key, g);
            }
            g.episodes.add(item);
        }

        // 2. Build display list
        for (SeriesGroup g : groups.values()) {
            if (g == null || g.episodes == null) continue;
            if (g.episodes.size() >= 2) {
                // Sort episodes in ascending order
                Collections.sort(g.episodes, (a, b) -> {
                    if (a == null && b == null) return 0;
                    if (a == null) return 1;
                    if (b == null) return -1;
                    SeriesUtil.ExtractedInfo ia = SeriesUtil.extract(a.optString("name"));
                    SeriesUtil.ExtractedInfo ib = SeriesUtil.extract(b.optString("name"));
                    if (ia != null && ib != null && ia.episodeNum > 0 && ib.episodeNum > 0) {
                        if (ia.seasonNum > 0 && ib.seasonNum > 0 && ia.seasonNum != ib.seasonNum) {
                            return Integer.compare(ia.seasonNum, ib.seasonNum);
                        }
                        return Integer.compare(ia.episodeNum, ib.episodeNum);
                    }
                    return Long.compare(a.optLong("ts"), b.optLong("ts"));
                });

                displayItems.add(new DisplayItem(VIEW_TYPE_SERIES_HEADER, null, g, -1));

                if (g.key != null && expandedSeries.contains(g.key)) {
                    for (int i = 0; i < g.episodes.size(); i++) {
                        JSONObject ep = g.episodes.get(i);
                        if (ep != null) {
                            displayItems.add(new DisplayItem(VIEW_TYPE_SERIES_EPISODE, ep, g, i + 1));
                        }
                    }
                }
            } else if (g.episodes.size() == 1) {
                JSONObject single = g.episodes.get(0);
                if (single != null) {
                    displayItems.add(new DisplayItem(VIEW_TYPE_SINGLE, single, null, -1));
                }
            }
        }
    }

    @Override
    public int getItemViewType(int position) {
        if (position >= 0 && position < displayItems.size()) {
            DisplayItem item = displayItems.get(position);
            if (item != null) return item.type;
        }
        return VIEW_TYPE_SINGLE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_SERIES_HEADER) {
            View v = inflater.inflate(R.layout.item_series_header, parent, false);
            return new SeriesHeaderVH(v);
        } else if (viewType == VIEW_TYPE_SERIES_EPISODE) {
            View v = inflater.inflate(R.layout.item_series_episode, parent, false);
            return new SeriesEpisodeVH(v);
        } else {
            View v = inflater.inflate(R.layout.item_link, parent, false);
            return new SingleLinkVH(v);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        try {
            if (position < 0 || position >= displayItems.size()) return;
            DisplayItem dItem = displayItems.get(position);
            if (dItem == null) return;
            Context ctx = holder.itemView.getContext();

            if (holder instanceof SeriesHeaderVH) {
                bindSeriesHeader((SeriesHeaderVH) holder, dItem.seriesGroup, ctx);
            } else if (holder instanceof SeriesEpisodeVH) {
                bindSeriesEpisode((SeriesEpisodeVH) holder, dItem.linkEntry, dItem.episodeIndex, ctx);
            } else if (holder instanceof SingleLinkVH) {
                bindSingleLink((SingleLinkVH) holder, dItem.linkEntry, ctx);
            }
        } catch (Exception e) {
            android.util.Log.e("LinkAdapter", "Error binding view holder at position " + position, e);
        }
    }

    private void bindSeriesHeader(SeriesHeaderVH h, SeriesGroup group, Context ctx) {
        if (h == null || group == null || group.episodes == null || ctx == null) return;
        if (h.tvTitle != null) h.tvTitle.setText(group.title != null ? group.title : "");
        if (h.tvEpCount != null) h.tvEpCount.setText(ctx.getString(R.string.series_episodes_count, group.episodes.size()));

        if (group.episodes.isEmpty()) return;

        // Find last watched / next candidate episode
        JSONObject targetEp = null;
        long maxTs = -1;
        for (int i = 0; i < group.episodes.size(); i++) {
            JSONObject ep = group.episodes.get(i);
            if (ep == null) continue;
            long pos = ep.optLong("pos", 0);
            long dur = ep.optLong("dur", 0);
            long ts = ep.optLong("ts", 0);
            boolean done = (dur > 0 && pos >= (dur * 0.95));
            if (pos > 0 && !done && ts > maxTs) {
                maxTs = ts;
                targetEp = ep;
            }
        }
        if (targetEp == null) {
            for (int i = 0; i < group.episodes.size(); i++) {
                JSONObject ep = group.episodes.get(i);
                if (ep != null && ep.optLong("pos", 0) <= 0) {
                    targetEp = ep;
                    break;
                }
            }
        }
        if (targetEp == null && !group.episodes.isEmpty()) {
            targetEp = group.episodes.get(0);
        }

        final JSONObject epToPlay = targetEp;
        if (epToPlay != null) {
            long pos = epToPlay.optLong("pos", 0);
            long dur = epToPlay.optLong("dur", 0);
            int pct = (dur > 0) ? (int) Math.min(100, Math.round((pos * 100.0) / dur)) : 0;

            SeriesUtil.ExtractedInfo info = SeriesUtil.extract(epToPlay.optString("name"));
            String epLabel = (info != null && info.episodeNum > 0) ? (T.tr("الحلقة ", "Episode ") + info.episodeNum) : epToPlay.optString("name");
            if (h.tvLastWatched != null) {
                h.tvLastWatched.setText(ctx.getString(R.string.series_last_watched_fmt, epLabel, pct));
            }
            if (h.progressBar != null) {
                h.progressBar.setProgress((int) Math.min(1000, dur > 0 ? (pos * 1000 / dur) : 0));
            }

            if (h.btnContinue != null) {
                if (info != null && info.episodeNum > 0) {
                    h.btnContinue.setText(ctx.getString(R.string.series_continue_ep, info.episodeNum));
                } else {
                    h.btnContinue.setText(ctx.getString(R.string.series_continue_btn));
                }

                h.btnContinue.setOnClickListener(v -> {
                    UiPolish.performLightHaptic(v);
                    if (listener != null) listener.onContinue(epToPlay);
                });
            }
        }

        // Expand / collapse state
        boolean isExpanded = group.key != null && expandedSeries.contains(group.key);
        if (h.ivChevron != null) {
            h.ivChevron.animate().rotation(isExpanded ? 180f : 0f).setDuration(200).start();
        }

        // Apply theme gradient
        if (h.bgGradient != null) {
            int accent = MaterialColors.getColor(h.itemView, com.google.android.material.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            int cardBase = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorSurfaceContainerLow,
                    ContextCompat.getColor(ctx, R.color.card));
            int startColor = ColorUtils.blendARGB(cardBase, accent, 0.25f);
            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{startColor, cardBase});
            gd.setCornerRadius(dpToPx(ctx, 20));
            h.bgGradient.setBackground(gd);
        }

        // Long press: keep only this series (v7.9.2)
        if (h.card != null) {
            h.card.setOnLongClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null && group.episodes != null && !group.episodes.isEmpty()) {
                    listener.onKeepOnlySeries(new java.util.ArrayList<>(group.episodes));
                }
                return true;
            });
        }

        // Clicking card toggles expansion
        if (h.card != null) {
            h.card.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (group.key == null) return;
                if (expandedSeries.contains(group.key)) {
                    expandedSeries.remove(group.key);
                } else {
                    expandedSeries.add(group.key);
                }
                rebuildDisplayItems();
                notifyDataSetChanged();
            });
        }
    }

    private void bindSeriesEpisode(SeriesEpisodeVH h, JSONObject ep, int fallbackIndex, Context ctx) {
        if (h == null || ep == null || ctx == null) return;
        String name = ep.optString("name", "");
        String url = ep.optString("url", "");
        long pos = ep.optLong("pos", 0);
        long dur = ep.optLong("dur", 0);

        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
        String titleStr;
        if (info != null && info.episodeNum > 0) {
            titleStr = T.tr("الحلقة ", "Episode ") + info.episodeNum;
        } else {
            titleStr = !name.isEmpty() ? name : (T.tr("الحلقة ", "Episode ") + fallbackIndex);
        }
        if (h.tvTitle != null) h.tvTitle.setText(titleStr);

        // Smart info
        String smartInfo = formatSmartInfo(ctx, name, pos, dur);
        if (h.tvInfo != null) h.tvInfo.setText(smartInfo);

        int pct = (dur > 0) ? (int) Math.min(100, Math.round((pos * 100.0) / dur)) : 0;
        if (h.tvPct != null) {
            if (pct > 0 && pct < 100) {
                h.tvPct.setText(pct + "%");
                h.tvPct.setVisibility(View.VISIBLE);
            } else {
                h.tvPct.setVisibility(View.GONE);
            }
        }

        // Download badge
        if (h.badgeDownloaded != null) {
            boolean downloaded = MediaPlayResolver.isDownloaded(ctx, url, name);
            h.badgeDownloaded.setVisibility(downloaded ? View.VISIBLE : View.GONE);
        }

        // Progress bar
        if (h.progressBar != null) {
            if (dur > 0 && pos > 0) {
                h.progressBar.setProgress((int) Math.min(1000, pos * 1000 / dur));
                h.progressBar.setVisibility(View.VISIBLE);
            } else {
                h.progressBar.setVisibility(View.GONE);
            }
        }

        if (h.card != null) {
            h.card.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onContinue(ep);
            });

            h.card.setOnLongClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onRename(ep);
                return true;
            });
        }

        if (h.btnRestart != null) {
            h.btnRestart.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onRestart(ep);
            });
        }

        if (h.btnDelete != null) {
            h.btnDelete.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                long now = System.currentTimeMillis();
                if (now - lastDeleteClick < 300) return;
                lastDeleteClick = now;
                if (listener != null) listener.onDelete(ep);
            });
        }
    }

    private void bindSingleLink(SingleLinkVH h, JSONObject e, Context ctx) {
        if (h == null || e == null || ctx == null) return;
        String name = e.optString("name", "");
        String url = e.optString("url", "");
        long pos = e.optLong("pos", 0);
        long dur = e.optLong("dur", 0);

        if (h.tvTitle != null) h.tvTitle.setText(name);

        // Smart info line
        if (h.tvSmartInfo != null) h.tvSmartInfo.setText(formatSmartInfo(ctx, name, pos, dur));

        int pct = (dur > 0) ? (int) Math.min(100, Math.round((pos * 100.0) / dur)) : 0;
        if (h.tvPct != null) {
            if (pct > 0 && pct < 100) {
                h.tvPct.setText(pct + "%");
                h.tvPct.setVisibility(View.VISIBLE);
            } else {
                h.tvPct.setVisibility(View.GONE);
            }
        }

        // Download badge
        if (h.badgeDownloaded != null) {
            boolean downloaded = MediaPlayResolver.isDownloaded(ctx, url, name);
            h.badgeDownloaded.setVisibility(downloaded ? View.VISIBLE : View.GONE);
        }

        // Quality badge
        if (h.badgeQuality != null) {
            String quality = getQualityBadge(name, url);
            if (quality != null) {
                h.badgeQuality.setText(quality);
                h.badgeQuality.setVisibility(View.VISIBLE);
            } else {
                h.badgeQuality.setVisibility(View.GONE);
            }
        }

        // Watermark icon
        if (h.ivWatermark != null) {
            h.ivWatermark.setImageResource(getWatermarkIcon(name, url));
        }

        // Progress bar
        boolean done = dur > 0 && pos >= dur - 1000;
        if (h.progressBar != null && h.tvTitle != null) {
            if (done) {
                h.progressBar.setProgress(1000);
                h.tvTitle.setAlpha(0.65f);
            } else if (pos > 0 && dur > 0) {
                h.progressBar.setProgress((int) Math.min(1000, pos * 1000 / dur));
                h.tvTitle.setAlpha(1f);
            } else {
                h.progressBar.setProgress(0);
                h.tvTitle.setAlpha(1f);
            }
        }

        // Apply theme gradient background & rounded accent indicator
        int accent = MaterialColors.getColor(h.itemView, com.google.android.material.R.attr.colorPrimary,
                ContextCompat.getColor(ctx, R.color.accent));
        if (h.bgGradient != null) {
            int cardBase = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    ContextCompat.getColor(ctx, R.color.card));
            int startColor = ColorUtils.blendARGB(cardBase, accent, 0.18f);
            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{startColor, cardBase});
            gd.setCornerRadius(dpToPx(ctx, 20));
            h.bgGradient.setBackground(gd);
        }
        if (h.accentBar != null) {
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(ColorUtils.setAlphaComponent(accent, 0xCC));
            pill.setCornerRadius(dpToPx(ctx, 2));
            h.accentBar.setBackground(pill);
        }

        if (h.card != null) {
            h.card.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onContinue(e);
            });

            h.card.setOnLongClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onRename(e);
                return true;
            });
        }

        if (h.btnRestart != null) {
            h.btnRestart.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onRestart(e);
            });
        }

        if (h.btnDelete != null) {
            h.btnDelete.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                long now = System.currentTimeMillis();
                if (now - lastDeleteClick < 300) return;
                lastDeleteClick = now;
                if (listener != null) listener.onDelete(e);
            });
        }

        if (h.btnSummary != null) {
            h.btnSummary.setOnClickListener(v -> {
                UiPolish.performLightHaptic(v);
                if (listener != null) listener.onSummary(e);
            });
        }
    }

    @Override
    public int getItemCount() {
        return displayItems.size();
    }

    public static String formatSmartInfo(Context ctx, String name, long pos, long dur) {
        long p = Math.max(0, pos);
        long d = Math.max(0, dur);

        if (d > 0 && p >= d - 1000) {
            return ctx.getString(R.string.done);
        }

        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
        if (info.isEpisode && info.episodeNum > 0) {
            if (p > 0 && d > 0) {
                long remMs = Math.max(0, d - p);
                long remMin = Math.max(1, remMs / 60000);
                return ctx.getString(R.string.smart_info_series_ep_remaining, info.episodeNum, remMin);
            } else {
                return ctx.getString(R.string.smart_info_series_ep, info.episodeNum);
            }
        }

        if (p > 0 && d > 0) {
            long remMs = Math.max(0, d - p);
            long remMin = Math.max(1, remMs / 60000);
            long totalMin = Math.max(1, d / 60000);
            return ctx.getString(R.string.smart_info_remaining_of_total, remMin, totalMin);
        }

        if (p > 0) {
            return ctx.getString(R.string.smart_info_watched_time, fmtTime(p));
        }

        return ctx.getString(R.string.not_started);
    }

    public static String getQualityBadge(String name, String url) {
        String lower = (name + " " + (url != null ? url : "")).toLowerCase(Locale.ROOT);
        if (lower.contains("4k") || lower.contains("2160")) return "4K";
        if (lower.contains("1080") || lower.contains("fhd")) return "1080p";
        if (lower.contains("720") || lower.contains("hd")) return "720p";
        if (lower.contains("m3u8") || lower.contains("live")) return "HLS";
        if (lower.contains("mp4")) return "MP4";
        return null;
    }

    public static int getWatermarkIcon(String name, String url) {
        String lower = (name + " " + (url != null ? url : "")).toLowerCase(Locale.ROOT);
        if (lower.contains("m3u8") || lower.contains("live") || lower.contains("/live/")) {
            return R.drawable.ic_tv;
        }
        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
        if (info.isEpisode) {
            return R.drawable.ic_series;
        }
        return R.drawable.ic_movie;
    }

    public static String fmtTime(long ms) {
        if (ms <= 0) return "00:00";
        long s = ms / 1000;
        if (s >= 3600) {
            return String.format(Locale.getDefault(), "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
        } else {
            return String.format(Locale.getDefault(), "%02d:%02d", s / 60, s % 60);
        }
    }

    private static int dpToPx(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    static class SingleLinkVH extends RecyclerView.ViewHolder {
        final View card;
        final View bgGradient;
        final View accentBar;
        final ImageView ivWatermark;
        final TextView tvTitle;
        final TextView tvSmartInfo;
        final TextView tvPct;
        final TextView badgeDownloaded;
        final TextView badgeQuality;
        final ProgressBar progressBar;
        final MaterialButton btnRestart;
        final ImageButton btnDelete;
        final ImageButton btnSummary;

        SingleLinkVH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.card);
            bgGradient = v.findViewById(R.id.card_bg_gradient);
            accentBar = v.findViewById(R.id.card_accent_bar);
            ivWatermark = v.findViewById(R.id.iv_watermark_icon);
            tvTitle = v.findViewById(R.id.tv_title);
            tvSmartInfo = v.findViewById(R.id.tv_smart_info);
            tvPct = v.findViewById(R.id.tv_pct);
            badgeDownloaded = v.findViewById(R.id.tv_badge_downloaded);
            badgeQuality = v.findViewById(R.id.tv_badge);
            progressBar = v.findViewById(R.id.pb_pos);
            btnRestart = v.findViewById(R.id.btn_restart);
            btnDelete = v.findViewById(R.id.btn_delete);
            btnSummary = v.findViewById(R.id.btn_summary_link);
            UiPolish.attachSpringTouch(card);
            UiPolish.attachSpringTouch(btnRestart);
            UiPolish.attachSpringTouch(btnSummary);
            UiPolish.attachSpringTouch(btnDelete);
            UiPolish.enableTabularNums(tvPct, tvSmartInfo);
        }
    }

    static class SeriesHeaderVH extends RecyclerView.ViewHolder {
        final View card;
        final View bgGradient;
        final TextView tvTitle;
        final TextView tvEpCount;
        final TextView tvLastWatched;
        final ImageView ivChevron;
        final MaterialButton btnContinue;
        final ProgressBar progressBar;

        SeriesHeaderVH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.card_series);
            bgGradient = v.findViewById(R.id.card_series_bg_gradient);
            tvTitle = v.findViewById(R.id.tv_series_title);
            tvEpCount = v.findViewById(R.id.tv_series_ep_count);
            tvLastWatched = v.findViewById(R.id.tv_series_last_watched);
            ivChevron = v.findViewById(R.id.iv_series_chevron);
            btnContinue = v.findViewById(R.id.btn_series_continue);
            progressBar = v.findViewById(R.id.pb_series_pos);
            UiPolish.attachSpringTouch(card);
            UiPolish.attachSpringTouch(btnContinue);
            UiPolish.enableTabularNums(tvEpCount, tvLastWatched);
        }
    }

    static class SeriesEpisodeVH extends RecyclerView.ViewHolder {
        final View card;
        final TextView tvTitle;
        final TextView tvInfo;
        final TextView tvPct;
        final TextView badgeDownloaded;
        final ProgressBar progressBar;
        final MaterialButton btnRestart;
        final ImageButton btnDelete;

        SeriesEpisodeVH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.card_episode);
            tvTitle = v.findViewById(R.id.tv_episode_title);
            tvInfo = v.findViewById(R.id.tv_episode_info);
            tvPct = v.findViewById(R.id.tv_episode_pct);
            badgeDownloaded = v.findViewById(R.id.tv_episode_badge_downloaded);
            progressBar = v.findViewById(R.id.pb_episode_pos);
            btnRestart = v.findViewById(R.id.btn_episode_restart);
            btnDelete = v.findViewById(R.id.btn_episode_delete);
            UiPolish.attachSpringTouch(card);
            UiPolish.attachSpringTouch(btnRestart);
            UiPolish.attachSpringTouch(btnDelete);
            UiPolish.enableTabularNums(tvPct, tvInfo);
        }
    }
}
