package com.myplyr.mobile;

import android.content.Context;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import org.json.JSONObject;

import java.util.List;
import java.util.WeakHashMap;
import com.myplyr.mobile.i18n.T;

public class ContinueWatchingAdapter extends RecyclerView.Adapter<ContinueWatchingAdapter.VH> {

    public interface Listener {
        void onContinueClick(JSONObject item);
    }

    private final List<JSONObject> items;
    private final Listener listener;
    private final WeakHashMap<ImageView, ViewTreeObserver.OnPreDrawListener> pendingFades = new WeakHashMap<>();

    public ContinueWatchingAdapter(List<JSONObject> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_continue_watching, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        JSONObject item = items.get(position);
        Context ctx = h.itemView.getContext();

        String title = item.optString("title", T.tr("فيديو", "Video"));
        String url = item.optString("url", "");
        long pos = item.optLong("pos", 0);
        long dur = item.optLong("dur", 0);
        EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(
                title,
                item.optString("series", null),
                item.optString("season", null),
                item.optString("epNum", null)
        );

        int pct = (dur > 0) ? (int) Math.min(100, Math.round((pos * 100.0) / dur)) : 0;

        String cardTitle = (disp.isEpisode && !disp.seriesName.isEmpty())
                ? disp.seriesName
                : (!disp.playerTitle().isEmpty() ? disp.playerTitle() : title);
        h.tvTitle.setText(cardTitle);
        h.tvPct.setText(pct + "%");
        h.progressBar.setProgress((int) Math.min(1000, dur > 0 ? (pos * 1000 / dur) : 0));

        // استخرج عنوان المسلسل لتحميل البوستر
        String seriesKey = !disp.seriesName.isEmpty() ? disp.seriesName : cardTitle;
        if (h.ivPoster != null) {
            clearPendingFade(h.ivPoster);
            h.ivPoster.animate().cancel();
            h.ivPoster.setAlpha(1f);
            PosterResolver.get(ctx).loadInto(h.ivPoster, seriesKey, R.drawable.bg_poster_placeholder);
            if (!(h.ivPoster.getDrawable() instanceof BitmapDrawable)) {
                attachPosterFadeIn(h.ivPoster);
            }
        }

        // Determine source
        String sourceText;
        if (MediaPlayResolver.isDownloaded(ctx, url, title)) {
            sourceText = ctx.getString(R.string.continue_watching_source_download);
        } else if (disp.isEpisode) {
            String badge = disp.arabicBadge();
            if (badge.isEmpty()) badge = disp.shortCode();
            sourceText = pos > 0 ? (badge + " · " + EpisodeTitleHelper.formatTimeCompact(pos)) : badge;
        } else {
            sourceText = ctx.getString(R.string.continue_watching_source_link);
        }
        h.tvSource.setText(sourceText);

        // Apply theme gradient background
        if (h.bgView != null) {
            int accent = MaterialColors.getColor(h.itemView, com.google.android.material.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            int cardBase = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    ContextCompat.getColor(ctx, R.color.card_elevated));
            int startColor = ColorUtils.blendARGB(cardBase, accent, 0.22f);
            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{startColor, cardBase});
            gd.setCornerRadius(dpToPx(ctx, 20));
            h.bgView.setBackground(gd);
        }

        h.card.setOnClickListener(v -> {
            UiPolish.performLightHaptic(v);
            if (listener != null) {
                listener.onContinueClick(item);
            }
        });
    }

    private void clearPendingFade(ImageView iv) {
        ViewTreeObserver.OnPreDrawListener prev = pendingFades.remove(iv);
        if (prev != null) {
            ViewTreeObserver vto = iv.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.removeOnPreDrawListener(prev);
            }
        }
    }

    private void attachPosterFadeIn(final ImageView iv) {
        final ViewTreeObserver vto = iv.getViewTreeObserver();
        if (vto == null || !vto.isAlive()) {
            return;
        }
        final ViewTreeObserver.OnPreDrawListener[] ref = new ViewTreeObserver.OnPreDrawListener[1];
        ref[0] = () -> {
            if (iv.getDrawable() instanceof BitmapDrawable) {
                clearPendingFade(iv);
                if (iv.getAlpha() >= 0.99f) {
                    UiPolish.fadeInImage(iv, 180L);
                }
            }
            return true;
        };
        pendingFades.put(iv, ref[0]);
        vto.addOnPreDrawListener(ref[0]);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static int dpToPx(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    static class VH extends RecyclerView.ViewHolder {
        final View card;
        final View bgView;
        final ImageView ivPoster;
        final TextView tvTitle;
        final TextView tvSource;
        final TextView tvPct;
        final ProgressBar progressBar;

        VH(@NonNull View v) {
            super(v);
            card = v.findViewById(R.id.card_continue);
            bgView = v.findViewById(R.id.card_continue_bg);
            ivPoster = v.findViewById(R.id.iv_continue_poster);
            tvTitle = v.findViewById(R.id.tv_continue_title);
            tvSource = v.findViewById(R.id.tv_continue_source);
            tvPct = v.findViewById(R.id.tv_continue_pct);
            progressBar = v.findViewById(R.id.pb_continue_pos);
            UiPolish.attachSpringTouch(card);
            UiPolish.enableTabularNums(tvPct, tvSource);
        }
    }
}
