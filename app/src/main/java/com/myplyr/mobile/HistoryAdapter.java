package com.myplyr.mobile;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import com.myplyr.mobile.i18n.T;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {

    public interface Listener {
        void onResumeGroup(HistoryGroupingHelper.HistoryGroup group);
        void onShowEpisodes(HistoryGroupingHelper.HistoryGroup group);
        void onDeleteGroup(HistoryGroupingHelper.HistoryGroup group);
    }

    private final List<HistoryGroupingHelper.HistoryGroup> items;
    private final Listener listener;
    private final SimpleDateFormat fullDateFormat = new SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.getDefault());
    private final SimpleDateFormat timeOnlyFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    public HistoryAdapter(List<HistoryGroupingHelper.HistoryGroup> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_history, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        HistoryGroupingHelper.HistoryGroup group = items.get(position);
        Context ctx = holder.itemView.getContext();
        JSONObject item = group.latestItem;

        String rawTitle = item != null ? item.optString("title", T.tr("فيديو", "Video")) : group.displayTitle;
        String url = item != null ? item.optString("url", "") : "";
        String iconUrl = item != null ? item.optString("iconUrl", "") : "";

        holder.tvTitle.setText(group.displayTitle);

        // 1. Episode / Live badge
        String badge = group.badgeText();
        if (!badge.isEmpty()) {
            holder.tvEpisodeBadge.setText(badge);
            holder.tvEpisodeBadge.setVisibility(View.VISIBLE);
        } else {
            holder.tvEpisodeBadge.setVisibility(View.GONE);
        }

        // 2. Downloaded badge
        boolean downloaded = MediaPlayResolver.isDownloaded(ctx, url, rawTitle)
                || MediaPlayResolver.isDownloaded(ctx, url, group.displayTitle);
        holder.tvBadgeDownloaded.setVisibility(downloaded ? View.VISIBLE : View.GONE);

        // 3. Clear "where left off" line
        String progressLine = group.progressText();
        if (!progressLine.isEmpty()) {
            holder.tvWhereStopped.setText(progressLine);
            holder.tvWhereStopped.setVisibility(View.VISIBLE);
        } else {
            holder.tvWhereStopped.setVisibility(View.GONE);
        }

        // 4. Relative date & expandable series episodes count pill
        holder.tvTimeAndDate.setText(formatRelativeDate(group.lastWatchedTs));
        if (group.watchedCount > 1) {
            holder.tvEpisodesCount.setText(ctx.getString(R.string.history_episodes_count_chip, group.watchedCount));
            holder.tvEpisodesCount.setVisibility(View.VISIBLE);
            holder.tvEpisodesCount.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onShowEpisodes(group);
            });
        } else {
            holder.tvEpisodesCount.setVisibility(View.GONE);
            holder.tvEpisodesCount.setOnClickListener(null);
        }

        // 5. Progress bar & Continue/Replay button
        if (!group.isLive && group.dur > 0L && group.pos > 0L) {
            holder.pbProgress.setVisibility(View.VISIBLE);
            holder.pbProgress.setProgress((int) Math.min(1000L, group.pos * 1000L / group.dur));
        } else {
            holder.pbProgress.setVisibility(View.GONE);
        }
        holder.btnContinue.setText(group.isCompleted
                ? R.string.history_replay_btn
                : R.string.history_continue_btn);

        // 6. Poster / Icon
        int placeholder = group.isLive
                ? R.drawable.bg_poster_placeholder
                : R.drawable.bg_poster_placeholder;
        if (iconUrl != null && !iconUrl.isEmpty()) {
            IptvImageLoader.getInstance().load(holder.ivIcon, iconUrl, placeholder);
        } else if (!group.isLive && !group.displayTitle.isEmpty()) {
            PosterResolver.get(ctx).loadInto(holder.ivIcon, group.displayTitle, placeholder);
        } else {
            holder.ivIcon.setImageResource(group.isLive ? R.drawable.ic_tv : R.drawable.ic_movie);
        }

        // 7. Click actions
        holder.itemView.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onResumeGroup(group);
        });
        holder.btnContinue.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onResumeGroup(group);
        });
        holder.btnDelete.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onDeleteGroup(group);
        });
    }

    private String formatRelativeDate(long ts) {
        if (ts <= 0) return "";
        Calendar now = Calendar.getInstance();
        Calendar itemCal = Calendar.getInstance();
        itemCal.setTimeInMillis(ts);

        boolean isToday = now.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == itemCal.get(Calendar.DAY_OF_YEAR);

        now.add(Calendar.DAY_OF_YEAR, -1);
        boolean isYesterday = now.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == itemCal.get(Calendar.DAY_OF_YEAR);

        if (isToday) {
            return T.tr("اليوم • ", "Today • ") + timeOnlyFormat.format(new Date(ts));
        } else if (isYesterday) {
            return T.tr("أمس • ", "Yesterday • ") + timeOnlyFormat.format(new Date(ts));
        } else {
            return fullDateFormat.format(new Date(ts));
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvTitle;
        final TextView tvEpisodeBadge;
        final TextView tvBadgeDownloaded;
        final TextView tvWhereStopped;
        final TextView tvTimeAndDate;
        final TextView tvEpisodesCount;
        final ProgressBar pbProgress;
        final MaterialButton btnContinue;
        final ImageButton btnDelete;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.iv_icon);
            tvTitle = itemView.findViewById(R.id.tv_title);
            tvEpisodeBadge = itemView.findViewById(R.id.tv_episode_badge);
            tvBadgeDownloaded = itemView.findViewById(R.id.tv_badge_downloaded);
            tvWhereStopped = itemView.findViewById(R.id.tv_where_stopped);
            tvTimeAndDate = itemView.findViewById(R.id.tv_time_and_date);
            tvEpisodesCount = itemView.findViewById(R.id.tv_episodes_count);
            pbProgress = itemView.findViewById(R.id.pb_progress);
            btnContinue = itemView.findViewById(R.id.btn_continue_history);
            btnDelete = itemView.findViewById(R.id.btn_delete);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.attachSpringTouch(btnContinue);
            UiPolish.attachSpringTouch(btnDelete);
            UiPolish.attachSpringTouch(tvEpisodesCount);
            UiPolish.enableTabularNums(tvWhereStopped, tvTimeAndDate, tvEpisodesCount);
        }
    }
}
