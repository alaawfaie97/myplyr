package com.myplyr.mobile;

import android.content.Context;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.List;

/**
 * قائمة حلقات مسلسل واحد داخل BottomSheet (v7.7).
 * تبني المكتبة من جديد عند الفتح حتى تكون الحالة محدّثة دائمًا.
 */
public class SeriesEpisodesSheet extends BottomSheetDialogFragment {

    public interface Host {
        void onPlayEpisode(SeriesLibrary.Series series, SeriesLibrary.Episode episode);

        void onToggleEpisodeWatched(SeriesLibrary.Series series, SeriesLibrary.Episode episode);
    }

    private static final String ARG_KEY = "series_key";

    private SeriesLibrary.Series series;
    private EpisodeRowAdapter adapter;

    public static SeriesEpisodesSheet newInstance(String seriesKey) {
        SeriesEpisodesSheet sheet = new SeriesEpisodesSheet();
        Bundle args = new Bundle();
        args.putString(ARG_KEY, seriesKey);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_series_episodes, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        String key = getArguments() != null ? getArguments().getString(ARG_KEY) : null;

        List<SeriesLibrary.Series> all = SeriesLibrary.build(requireContext());
        for (SeriesLibrary.Series s : all) {
            if (s.key != null && s.key.equals(key)) {
                series = s;
                break;
            }
        }
        if (series == null) {
            dismiss();
            return;
        }

        ImageView poster = view.findViewById(R.id.iv_sheet_poster);
        TextView title = view.findViewById(R.id.tv_sheet_title);
        TextView meta = view.findViewById(R.id.tv_sheet_meta);

        title.setText(series.title);
        meta.setText(getString(R.string.series_sheet_meta, series.watchedCount, series.total(), series.percent()));
        UiPolish.enableTabularNums(meta);
        PosterResolver.get(requireContext()).loadInto(poster, series.title, R.drawable.bg_poster_placeholder);

        RecyclerView recycler = view.findViewById(R.id.recycler_episodes);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new EpisodeRowAdapter(requireContext(), series, new EpisodeRowAdapter.Listener() {
            @Override
            public void onPlay(SeriesLibrary.Episode episode) {
                Host host = host();
                if (host != null) host.onPlayEpisode(series, episode);
                dismiss();
            }

            @Override
            public void onToggleWatched(SeriesLibrary.Episode episode) {
                Host host = host();
                if (host != null) host.onToggleEpisodeWatched(series, episode);
            }
        });
        recycler.setAdapter(adapter);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null) {
            View bottom = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottom != null) {
                bottom.setBackgroundResource(android.R.color.transparent);
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottom);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                int maxSheetWidth = getResources().getDimensionPixelSize(R.dimen.sheet_max_width);
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                if (screenWidth > maxSheetWidth) {
                    ViewGroup.LayoutParams bLp = bottom.getLayoutParams();
                    if (bLp != null) {
                        bLp.width = maxSheetWidth;
                        bottom.setLayoutParams(bLp);
                    }
                }
            }
        }
    }

    private Host host() {
        if (getActivity() instanceof Host) {
            return (Host) getActivity();
        }
        return null;
    }

    // ------------------------------------------------------------- rows

    static class EpisodeRowAdapter extends RecyclerView.Adapter<EpisodeRowAdapter.VH> {

        interface Listener {
            void onPlay(SeriesLibrary.Episode episode);

            void onToggleWatched(SeriesLibrary.Episode episode);
        }

        private final SeriesLibrary.Series series;
        private final Listener listener;
        private final int accentColor;
        private final int dimColor;

        EpisodeRowAdapter(Context ctx, SeriesLibrary.Series series, Listener listener) {
            this.series = series;
            this.listener = listener;
            this.accentColor = UiPolish.resolveThemeColor(ctx,
                    androidx.appcompat.R.attr.colorPrimary, ContextCompat.getColor(ctx, R.color.accent));
            this.dimColor = ContextCompat.getColor(ctx, R.color.dim);
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_series_episode_row, parent, false);
            return new VH(v, accentColor);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            final SeriesLibrary.Episode ep = series.episodes.get(position);
            holder.label.setText(ep.label());
            holder.name.setText(ep.name);
            holder.pb.setProgress(ep.watched ? 100 : ep.percent());
            holder.watchedBadge.setVisibility(ep.watched ? View.VISIBLE : View.GONE);
            holder.toggle.setImageResource(ep.watched ? R.drawable.ic_check : R.drawable.ic_play);
            holder.toggle.setColorFilter(ep.watched ? accentColor : dimColor);

            holder.itemView.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onPlay(ep);
            });
            holder.toggle.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onToggleWatched(ep);
            });
        }

        @Override
        public int getItemCount() {
            return series.episodes.size();
        }

        static class VH extends RecyclerView.ViewHolder {
            final TextView label;
            final TextView name;
            final TextView watchedBadge;
            final ProgressBar pb;
            final android.widget.ImageButton toggle;

            VH(@NonNull View itemView, int accentColor) {
                super(itemView);
                label = itemView.findViewById(R.id.tv_ep_label);
                name = itemView.findViewById(R.id.tv_ep_name);
                watchedBadge = itemView.findViewById(R.id.tv_ep_watched);
                pb = itemView.findViewById(R.id.pb_ep_row);
                toggle = itemView.findViewById(R.id.btn_ep_toggle);
                UiPolish.attachSpringTouch(itemView);
                UiPolish.attachFocusRing(itemView, accentColor, 14f);
                UiPolish.attachSpringTouch(toggle);
                UiPolish.attachFocusRing(toggle, accentColor, 22f);
                UiPolish.enableTabularNums(label);
            }
        }
    }
}
