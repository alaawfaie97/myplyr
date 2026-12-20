package com.myplyr.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.myplyr.mobile.i18n.T;

public class IptvEpisodeAdapter extends RecyclerView.Adapter<IptvEpisodeAdapter.ViewHolder> {

    public interface Listener {
        void onEpisodeClick(IptvModels.Episode episode);
        void onEpisodeLinkClick(IptvModels.Episode episode);
        void onEpisodeDownloadClick(IptvModels.Episode episode);
    }

    private static final class HistoryProgress {
        final long pos;
        final long dur;

        HistoryProgress(long pos, long dur) {
            this.pos = pos;
            this.dur = dur;
        }
    }

    private final List<IptvModels.Episode> episodes;
    private final Listener listener;
    private final String seriesName;
    /** v7.18.0: الموسم — بدونه كانت الحلقة 1 من الموسم 1 تُظهر «شوهدت» في كل المواسم. */
    private final String seasonNumber;

    private SyncManager syncManager;
    private IptvStore iptvStore;
    private final Map<String, HistoryProgress> historyByUrl = new HashMap<>();
    private final Map<String, HistoryProgress> historyByEpisodeKey = new HashMap<>();
    private boolean stateInitialized = false;

    public IptvEpisodeAdapter(List<IptvModels.Episode> episodes, Listener listener) {
        this(episodes, null, null, listener);
    }

    public IptvEpisodeAdapter(List<IptvModels.Episode> episodes, String seriesName, Listener listener) {
        this(episodes, seriesName, null, listener);
    }

    public IptvEpisodeAdapter(List<IptvModels.Episode> episodes, String seriesName,
                              String seasonNumber, Listener listener) {
        this.episodes = episodes;
        this.seriesName = seriesName;
        this.seasonNumber = seasonNumber;
        this.listener = listener;
    }

    public void refreshWatchState(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (syncManager == null) syncManager = new SyncManager(app);
        if (iptvStore == null) iptvStore = new IptvStore(app);
        historyByUrl.clear();
        historyByEpisodeKey.clear();

        String cleanTargetSeries = EpisodeTitleHelper.resolve("", seriesName, null, null).seriesName;
        String targetSeriesNorm = SeriesUtil.cleanForMatch(!cleanTargetSeries.isEmpty() ? cleanTargetSeries : seriesName);

        List<JSONObject> items = HistoryStore.getInstance(app).getAll();
        for (JSONObject item : items) {
            if (item == null) continue;
            long pos = Math.max(0L, item.optLong("pos", 0L));
            long dur = Math.max(0L, item.optLong("dur", 0L));
            if (pos <= 0L && dur <= 0L) continue;
            HistoryProgress hp = new HistoryProgress(pos, dur);

            String url = item.optString("url", "").trim();
            if (!url.isEmpty() && !historyByUrl.containsKey(url)) {
                historyByUrl.put(url, hp);
            }

            EpisodeTitleHelper.EpisodeDisplay d = HistoryGroupingHelper.resolveItem(item);
            if (d.isEpisode && d.seasonNum > 0 && d.episodeNum > 0) {
                String sNorm = SeriesUtil.cleanForMatch(d.seriesName);
                if (!sNorm.isEmpty() && (targetSeriesNorm.isEmpty() || sNorm.equals(targetSeriesNorm))) {
                    String epKey = sNorm + "|S" + d.seasonNum + "E" + d.episodeNum;
                    if (!historyByEpisodeKey.containsKey(epKey)) {
                        historyByEpisodeKey.put(epKey, hp);
                    }
                }
            }
        }
        stateInitialized = true;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (!stateInitialized) {
            refreshWatchState(parent.getContext());
        }
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_iptv_episode, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        IptvModels.Episode ep = episodes.get(position);
        Context ctx = holder.itemView.getContext();
        if (!stateInitialized) {
            refreshWatchState(ctx);
        }

        EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(
                ep.title, seriesName, seasonNumber, ep.episodeNum);

        int sNum = EpisodeTitleHelper.parsePositiveInt(seasonNumber);
        if (sNum <= 0) sNum = disp.seasonNum;
        int eNum = disp.episodeNum > 0 ? disp.episodeNum : EpisodeTitleHelper.parsePositiveInt(ep.episodeNum);

        HistoryProgress hp = null;
        if (ep.streamUrl != null && !ep.streamUrl.trim().isEmpty()) {
            hp = historyByUrl.get(ep.streamUrl.trim());
        }
        if (hp == null && sNum > 0 && eNum > 0) {
            String baseSeries = !disp.seriesName.isEmpty() ? disp.seriesName : seriesName;
            String sNorm = SeriesUtil.cleanForMatch(baseSeries);
            if (!sNorm.isEmpty()) {
                hp = historyByEpisodeKey.get(sNorm + "|S" + sNum + "E" + eNum);
            }
        }

        boolean historyCompleted = hp != null && HistoryGroupingHelper.isItemCompleted(hp.pos, hp.dur);
        boolean historyInProgress = hp != null && !historyCompleted && hp.dur > 0L && hp.pos > 0L;
        boolean syncWatched = (seriesName != null && syncManager.isWatched(seriesName, seasonNumber, ep.episodeNum))
                || (!disp.seriesName.isEmpty() && syncManager.isWatched(disp.seriesName, seasonNumber, ep.episodeNum));
        boolean watched = historyCompleted || (!historyInProgress && syncWatched);

        final String cleanEpLabel = disp.episodeNum > 0
                ? (T.tr("الحلقة ", "Episode ") + disp.episodeNum + (!disp.episodeName.isEmpty() ? " — " + disp.episodeName : ""))
                : (!disp.episodeName.isEmpty() ? disp.episodeName : (!disp.playerTitle().isEmpty() ? disp.playerTitle() : ep.title));
        holder.tvEpisodeTitle.setText(cleanEpLabel);

        String subBadge = !disp.shortCode().isEmpty()
                ? disp.shortCode()
                : ctx.getString(R.string.iptv_episode_number, ep.episodeNum, cleanEpLabel);

        int primaryColor = UiPolish.resolveThemeColor(ctx,
                com.google.android.material.R.attr.colorPrimary,
                ContextCompat.getColor(ctx, R.color.accent));
        int dimColor = ContextCompat.getColor(ctx, R.color.dim);

        if (watched) {
            holder.ivEpisodeIcon.setImageResource(R.drawable.ic_check);
            holder.ivEpisodeIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.status_ok_text));
            holder.ivEpisodeIcon.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_ok_bg)));
            holder.tvEpisodeTitle.setAlpha(0.78f);
            holder.tvEpisodeNum.setText(subBadge + T.tr(" · مكتمل", " · completed"));
            if (holder.pbProgress != null) holder.pbProgress.setVisibility(View.GONE);
        } else if (historyInProgress) {
            holder.ivEpisodeIcon.setImageResource(R.drawable.ic_play);
            holder.ivEpisodeIcon.setColorFilter(primaryColor);
            holder.ivEpisodeIcon.setBackgroundTintList(null);
            holder.tvEpisodeTitle.setAlpha(1f);
            int pct = (int) Math.min(99, Math.round(hp.pos * 100.0 / hp.dur));
            holder.tvEpisodeNum.setText(subBadge + " · " + pct + "%");
            if (holder.pbProgress != null) {
                holder.pbProgress.setVisibility(View.VISIBLE);
                holder.pbProgress.setProgress(pct);
            }
        } else {
            holder.ivEpisodeIcon.setImageResource(R.drawable.ic_play);
            holder.ivEpisodeIcon.setColorFilter(primaryColor);
            holder.ivEpisodeIcon.setBackgroundTintList(null);
            holder.tvEpisodeTitle.setAlpha(1f);
            holder.tvEpisodeNum.setText(subBadge);
            if (holder.pbProgress != null) holder.pbProgress.setVisibility(View.GONE);
        }

        boolean isFav = iptvStore.isFavorite(ep.streamUrl);
        holder.btnFavorite.setImageResource(isFav ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
        holder.btnFavorite.setColorFilter(isFav ? primaryColor : dimColor);

        holder.btnFavorite.setOnClickListener(v -> {
            Context c = holder.itemView.getContext();
            boolean nowFav = iptvStore.isFavorite(ep.streamUrl);
            if (nowFav) {
                String ck = iptvStore.getFavoriteCkey(ep.streamUrl);
                iptvStore.removeFavorite(ep.streamUrl);
                if (ck != null && !ck.isEmpty()) syncManager.pushFav(ck, null, true);
                holder.btnFavorite.setImageResource(R.drawable.ic_star_outline);
                holder.btnFavorite.setColorFilter(dimColor);
            } else {
                IptvStore.addFavoriteResolved(c, ep.title, ep.streamUrl, "ep_" + ep.id, ep.iconUrl);
                syncManager.pushFav("ep_" + ep.id, ep.title, false);
                holder.btnFavorite.setImageResource(R.drawable.ic_star_filled);
                holder.btnFavorite.setColorFilter(primaryColor);
            }
        });

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                final CharSequence orig = holder.tvEpisodeTitle.getText();
                holder.tvEpisodeTitle.setText("⋯ " + cleanEpLabel);
                v.postDelayed(() -> {
                    if (holder.getAdapterPosition() != androidx.recyclerview.widget.RecyclerView.NO_POSITION) {
                        holder.tvEpisodeTitle.setText(orig);
                    }
                }, 1200);
                listener.onEpisodeClick(ep);
            }
        });

        holder.btnDownload.setOnClickListener(v -> {
            if (listener != null) listener.onEpisodeDownloadClick(ep);
        });

        holder.btnCopyLink.setOnClickListener(v -> {
            if (listener != null) listener.onEpisodeLinkClick(ep);
        });
    }

    @Override
    public int getItemCount() {
        return episodes.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvEpisodeTitle;
        final TextView tvEpisodeNum;
        final ImageView ivEpisodeIcon;
        final ImageButton btnDownload;
        final ImageButton btnFavorite;
        final ImageButton btnCopyLink;
        final ProgressBar pbProgress;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvEpisodeTitle = itemView.findViewById(R.id.tv_episode_title);
            tvEpisodeNum = itemView.findViewById(R.id.tv_episode_num);
            ivEpisodeIcon = itemView.findViewById(R.id.iv_episode_icon);
            btnDownload = itemView.findViewById(R.id.btn_download);
            btnFavorite = itemView.findViewById(R.id.btn_favorite);
            btnCopyLink = itemView.findViewById(R.id.btn_copy_link);
            pbProgress = itemView.findViewById(R.id.pb_episode_progress);
        }
    }
}
