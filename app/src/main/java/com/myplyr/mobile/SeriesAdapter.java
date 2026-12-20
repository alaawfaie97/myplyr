package com.myplyr.mobile;

import android.content.Context;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.List;

/**
 * كروت «مسلسلاتي» (v7.7) — بوستر + نسبة تقدّم + آخر حلقة + زر متابعة.
 */
public class SeriesAdapter extends RecyclerView.Adapter<SeriesAdapter.VH> {

    public interface Listener {
        void onSeriesContinue(SeriesLibrary.Series series);

        void onSeriesEpisodes(SeriesLibrary.Series series);

        void onSeriesLongPress(SeriesLibrary.Series series, View anchor);
    }

    private List<SeriesLibrary.Series> items;
    private final Listener listener;

    public SeriesAdapter(List<SeriesLibrary.Series> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    /** تحديث عناصر المحوّل نفسه بدل إنشاء محوّل جديد (يحفظ موضع التمرير). */
    public void setItems(List<SeriesLibrary.Series> items) {
        this.items = items;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_series_card, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final SeriesLibrary.Series series = items.get(position);
        final Context ctx = holder.itemView.getContext();

        holder.title.setText(series.title);

        // شارة النوع (أنمي)
        holder.kind.setVisibility(series.isAnime() ? View.VISIBLE : View.GONE);
        if (series.isAnime()) holder.kind.setText(R.string.series_kind_anime);

        // شارة الحالة
        if (series.status == SeriesLibrary.STATUS_COMPLETED) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(R.string.series_badge_completed);
        } else if (series.inWatchlist) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(R.string.series_badge_watchlist);
        } else if (series.status == SeriesLibrary.STATUS_NOT_STARTED) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(R.string.series_badge_new);
        } else {
            holder.badge.setVisibility(View.GONE);
        }

        // سطر الميتا: آخر حلقة + آخر مشاهدة
        String lastLabel = series.lastEpisode != null ? series.lastEpisode.label() : "";
        String rel = SeriesLibrary.relativeTime(series.lastWatchedTs);
        if (!lastLabel.isEmpty() && !rel.isEmpty()) {
            holder.meta.setText(ctx.getString(R.string.series_meta_last, lastLabel, rel));
        } else if (!lastLabel.isEmpty()) {
            holder.meta.setText(lastLabel);
        } else if (series.nextEpisode != null) {
            holder.meta.setText(ctx.getString(R.string.series_meta_next, series.nextEpisode.label()));
        } else if (series.seeded) {
            holder.meta.setText(series.status == SeriesLibrary.STATUS_COMPLETED
                    ? R.string.series_watched_badge : R.string.series_meta_seeded);
        } else {
            holder.meta.setText("");
        }

        // العدّاد: نسبة إن كان العدد معروفًا، وإلا عدد الحلقات المشاهدة فقط
        int percent = series.percent();
        if (percent < 0) {
            holder.count.setText(series.watchedCount > 0
                    ? ctx.getString(R.string.series_count_unknown, series.watchedCount)
                    : ctx.getString(R.string.series_meta_seeded));
            holder.pb.setVisibility(View.GONE);
            holder.pbPoster.setVisibility(View.GONE);
        } else {
            holder.count.setText(ctx.getString(R.string.series_count_fmt,
                    series.watchedCount, series.total(), percent));
            holder.pb.setVisibility(View.VISIBLE);
            holder.pbPoster.setVisibility(View.VISIBLE);
            holder.pb.setProgress(percent);
            holder.pbPoster.setProgress(percent);
        }

        PosterResolver.get(ctx).loadInto(holder.poster, series.title, R.drawable.bg_poster_placeholder);

        // زر المتابعة: يظهر فقط إذا في حلقة قابلة للتشغيل (القائمة الأولية بلا روابط)
        SeriesLibrary.Episode playNext = series.playableNext();
        SeriesLibrary.Episode playAny = playNext != null ? playNext : series.playableAny();
        if (playAny == null) {
            holder.btnContinue.setVisibility(View.GONE);
        } else {
            holder.btnContinue.setVisibility(View.VISIBLE);
            holder.btnContinue.setText(playNext != null
                    ? ctx.getString(R.string.series_continue_ep_label, playNext.label())
                    : ctx.getString(R.string.series_watch_again));
        }
        holder.btnContinue.setMaxLines(1);
        holder.btnContinue.setEllipsize(TextUtils.TruncateAt.END);

        holder.btnContinue.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onSeriesContinue(series);
        });
        holder.btnEpisodes.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onSeriesEpisodes(series);
        });
        holder.itemView.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onSeriesEpisodes(series);
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) listener.onSeriesLongPress(series, v);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items == null ? 0 : items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView poster;
        final TextView title;
        final TextView meta;
        final TextView count;
        final TextView badge;
        final TextView kind;
        final ProgressBar pb;
        final ProgressBar pbPoster;
        final MaterialButton btnContinue;
        final MaterialButton btnEpisodes;

        VH(@NonNull View itemView) {
            super(itemView);
            poster = itemView.findViewById(R.id.iv_series_poster);
            title = itemView.findViewById(R.id.tv_series_title);
            meta = itemView.findViewById(R.id.tv_series_meta);
            count = itemView.findViewById(R.id.tv_series_count);
            badge = itemView.findViewById(R.id.tv_series_status_badge);
            kind = itemView.findViewById(R.id.tv_series_kind);
            pb = itemView.findViewById(R.id.pb_series);
            pbPoster = itemView.findViewById(R.id.pb_series_poster);
            btnContinue = itemView.findViewById(R.id.btn_series_continue);
            btnEpisodes = itemView.findViewById(R.id.btn_series_episodes);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.attachSpringTouch(btnContinue);
            UiPolish.attachSpringTouch(btnEpisodes);
            UiPolish.enableTabularNums(count, meta);
        }
    }
}
