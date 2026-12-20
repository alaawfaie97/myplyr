package com.myplyr.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * RecyclerView adapters for MyPlyr's Stremio cinema UI:
 * - PosterAdapter (responsive Grid + horizontal Shelf cards + Trakt watched badge)
 * - ContinueWatchingAdapter (horizontal Continue Watching cards with progress bar & remove)
 * - DiscoverShelfAdapter (vertical list with Continue Watching header shelf + horizontal catalog shelves)
 * - ChipAdapter (Catalog, Genre, and Season pill selectors)
 * - EpisodeAdapter (Series episode cards with thumbnail, S01E01 badge, Trakt watched badge, active state)
 * - StreamAdapter (Stream source cards with quality / Debrid / P2P / seeders badges + offline download button)
 * - InstalledAddonAdapter (Addon manager rows with enable switch, health status pill, priority up/down, delete)
 * - PresetAddonAdapter (Recommended built-in addon cards)
 */
public final class StremioAdapters {

    private StremioAdapters() {
    }

    // =========================================================================
    // 1. Poster Adapter (Grid & Shelf)
    // =========================================================================

    public static final class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.PosterViewHolder> {

        public interface OnPosterClickListener {
            void onPosterClick(@NonNull StremioModels.MetaPreview item);
        }

        private final List<StremioModels.MetaPreview> items = new ArrayList<>();
        private final Set<String> seenKeys = new HashSet<>();
        private final boolean shelfStyle;
        private boolean showTypeBadge;
        @Nullable private final OnPosterClickListener listener;

        public PosterAdapter(boolean shelfStyle, boolean showTypeBadge,
                             @Nullable OnPosterClickListener listener) {
            this.shelfStyle = shelfStyle;
            this.showTypeBadge = showTypeBadge;
            this.listener = listener;
        }

        public void setShowTypeBadge(boolean show) {
            if (this.showTypeBadge != show) {
                this.showTypeBadge = show;
                notifyDataSetChanged();
            }
        }

        public void setItems(@Nullable List<StremioModels.MetaPreview> newItems) {
            items.clear();
            seenKeys.clear();
            if (newItems != null) {
                for (StremioModels.MetaPreview m : newItems) {
                    if (m == null) continue;
                    String key = keyOf(m);
                    if (seenKeys.add(key)) {
                        items.add(m);
                    }
                }
            }
            notifyDataSetChanged();
        }

        public int appendItems(@Nullable List<StremioModels.MetaPreview> more) {
            if (more == null || more.isEmpty()) return 0;
            int start = items.size();
            int added = 0;
            for (StremioModels.MetaPreview m : more) {
                if (m == null) continue;
                String key = keyOf(m);
                if (seenKeys.add(key)) {
                    items.add(m);
                    added++;
                }
            }
            if (added > 0) {
                notifyItemRangeInserted(start, added);
            }
            return added;
        }

        public int getLoadedCount() {
            return items.size();
        }

        @NonNull
        private static String keyOf(@NonNull StremioModels.MetaPreview m) {
            return m.type.toLowerCase(Locale.ROOT) + ":" + m.id;
        }

        @NonNull
        @Override
        public PosterViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layout = shelfStyle ? R.layout.item_stremio_poster_shelf : R.layout.item_stremio_poster;
            View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
            return new PosterViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull PosterViewHolder holder, int position) {
            StremioModels.MetaPreview item = items.get(position);
            Context ctx = holder.itemView.getContext();

            holder.tvTitle.setText(item.name);

            String year = item.extractYear();
            if (!year.isEmpty()) {
                holder.tvYear.setText(year);
                holder.tvYear.setVisibility(View.VISIBLE);
            } else {
                holder.tvYear.setVisibility(View.GONE);
            }

            String rating = item.imdbRating.trim();
            if (!rating.isEmpty() && !"0".equals(rating) && !"0.0".equals(rating)
                    && !"n/a".equalsIgnoreCase(rating)) {
                holder.tvRating.setText("★ " + rating);
                holder.tvRating.setVisibility(View.VISIBLE);
            } else {
                holder.tvRating.setVisibility(View.GONE);
            }

            if (showTypeBadge) {
                boolean isSeries = "series".equalsIgnoreCase(item.type);
                holder.tvTypeBadge.setText(isSeries ? R.string.stremio_type_series : R.string.stremio_type_movie);
                holder.tvTypeBadge.setVisibility(View.VISIBLE);
            } else {
                holder.tvTypeBadge.setVisibility(View.GONE);
            }

            if (holder.tvWatchedBadge != null) {
                TraktClient trakt = TraktClient.get(ctx);
                boolean watched = trakt.isConnected() && trakt.isWatched(item.type, item.id);
                holder.tvWatchedBadge.setVisibility(watched ? View.VISIBLE : View.GONE);
            }

            int placeholder = "series".equalsIgnoreCase(item.type) ? R.drawable.ic_series : R.drawable.ic_movie;
            IptvImageLoader.getInstance().load(holder.ivPoster, item.poster, placeholder);

            holder.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onPosterClick(item);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class PosterViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivPoster;
            final TextView tvRating;
            final TextView tvTypeBadge;
            @Nullable final TextView tvWatchedBadge;
            final TextView tvTitle;
            final TextView tvYear;

            PosterViewHolder(@NonNull View itemView) {
                super(itemView);
                ivPoster = itemView.findViewById(R.id.iv_poster);
                tvRating = itemView.findViewById(R.id.tv_rating);
                tvTypeBadge = itemView.findViewById(R.id.tv_type_badge);
                tvWatchedBadge = itemView.findViewById(R.id.tv_watched_badge);
                tvTitle = itemView.findViewById(R.id.tv_title);
                tvYear = itemView.findViewById(R.id.tv_year);
                UiPolish.attachSpringTouch(itemView);
            }
        }
    }

    // =========================================================================
    // 1b. Continue Watching Adapter (Horizontal Shelf)
    // =========================================================================

    public static final class ContinueWatchingAdapter
            extends RecyclerView.Adapter<ContinueWatchingAdapter.ContinueViewHolder> {

        public interface Listener {
            void onContinueClick(@NonNull StremioModels.ContinueWatchingItem item);

            void onContinueRemove(@NonNull StremioModels.ContinueWatchingItem item, boolean requireConfirm);
        }

        private final List<StremioModels.ContinueWatchingItem> items = new ArrayList<>();
        @Nullable private final Listener listener;

        public ContinueWatchingAdapter(@Nullable Listener listener) {
            this.listener = listener;
        }

        public void setItems(@Nullable List<StremioModels.ContinueWatchingItem> list) {
            items.clear();
            if (list != null) {
                items.addAll(list);
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public ContinueViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_stremio_continue, parent, false);
            return new ContinueViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ContinueViewHolder holder, int position) {
            StremioModels.ContinueWatchingItem item = items.get(position);
            String title = !item.title.isEmpty() ? item.title : item.stremioId;
            holder.tvTitle.setText(title);

            String epCode = item.shortEpisodeCode();
            if (!epCode.isEmpty()) {
                holder.tvEpBadge.setText(epCode);
                holder.tvEpBadge.setVisibility(View.VISIBLE);
            } else {
                holder.tvEpBadge.setVisibility(View.GONE);
            }

            int pct = item.progressPercent();
            holder.tvPct.setText(pct + "%");
            holder.pbProgress.setProgress(pct);

            int placeholder = "series".equalsIgnoreCase(item.type) ? R.drawable.ic_series : R.drawable.ic_movie;
            IptvImageLoader.getInstance().load(holder.ivPoster, item.poster, placeholder);

            holder.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onContinueClick(item);
                }
            });
            holder.itemView.setOnLongClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onContinueRemove(item, true);
                    return true;
                }
                return false;
            });
            holder.btnRemove.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onContinueRemove(item, false);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class ContinueViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivPoster;
            final TextView tvEpBadge;
            final ImageButton btnRemove;
            final TextView tvTitle;
            final TextView tvPct;
            final ProgressBar pbProgress;

            ContinueViewHolder(@NonNull View itemView) {
                super(itemView);
                ivPoster = itemView.findViewById(R.id.iv_cw_poster);
                tvEpBadge = itemView.findViewById(R.id.tv_cw_ep_badge);
                btnRemove = itemView.findViewById(R.id.btn_cw_remove);
                tvTitle = itemView.findViewById(R.id.tv_cw_title);
                tvPct = itemView.findViewById(R.id.tv_cw_pct);
                pbProgress = itemView.findViewById(R.id.pb_cw_progress);
                UiPolish.attachSpringTouch(itemView);
                UiPolish.attachSpringTouch(btnRemove);
            }
        }
    }

    // =========================================================================
    // 2. Discover Shelf Adapter (Continue Watching Shelf + Catalog Shelves)
    // =========================================================================

    public static final class ShelfItem {
        public final int orderIndex;
        @NonNull public final StremioModels.AddonManifest addon;
        @NonNull public final StremioModels.CatalogDef catalog;
        @NonNull public final String title;
        @NonNull public final String subtitle;
        @NonNull public final List<StremioModels.MetaPreview> items;

        public ShelfItem(int orderIndex,
                         @NonNull StremioModels.AddonManifest addon,
                         @NonNull StremioModels.CatalogDef catalog,
                         @NonNull String title,
                         @NonNull String subtitle,
                         @NonNull List<StremioModels.MetaPreview> items) {
            this.orderIndex = orderIndex;
            this.addon = addon;
            this.catalog = catalog;
            this.title = title;
            this.subtitle = subtitle;
            this.items = items;
        }
    }

    public static final class DiscoverShelfAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int VIEW_TYPE_CONTINUE = 0;
        private static final int VIEW_TYPE_CATALOG = 1;

        public interface Listener {
            void onPosterClick(@NonNull StremioModels.MetaPreview item);
            void onSeeAllClick(@NonNull ShelfItem shelf);
        }

        private final List<StremioModels.ContinueWatchingItem> continueItems = new ArrayList<>();
        private final List<ShelfItem> shelves = new ArrayList<>();
        private final RecyclerView.RecycledViewPool sharedPool = new RecyclerView.RecycledViewPool();
        @Nullable private final Listener listener;
        @Nullable private ContinueWatchingAdapter.Listener continueListener;

        public DiscoverShelfAdapter(@Nullable Listener listener) {
            this.listener = listener;
        }

        public void setContinueWatchingListener(@Nullable ContinueWatchingAdapter.Listener continueListener) {
            this.continueListener = continueListener;
        }

        public void setContinueWatching(@Nullable List<StremioModels.ContinueWatchingItem> list) {
            continueItems.clear();
            if (list != null) {
                continueItems.addAll(list);
            }
            notifyDataSetChanged();
        }

        public boolean hasContinueWatching() {
            return !continueItems.isEmpty();
        }

        public void setShelves(@Nullable List<ShelfItem> newShelves) {
            shelves.clear();
            if (newShelves != null) {
                shelves.addAll(newShelves);
            }
            notifyDataSetChanged();
        }

        public void upsertShelf(@NonNull ShelfItem shelf) {
            int offset = continueItems.isEmpty() ? 0 : 1;
            String key = shelfKey(shelf);
            for (int i = 0; i < shelves.size(); i++) {
                if (key.equals(shelfKey(shelves.get(i)))) {
                    shelves.set(i, shelf);
                    notifyItemChanged(i + offset);
                    return;
                }
            }
            int insertPos = shelves.size();
            for (int i = 0; i < shelves.size(); i++) {
                if (shelf.orderIndex < shelves.get(i).orderIndex) {
                    insertPos = i;
                    break;
                }
            }
            shelves.add(insertPos, shelf);
            notifyItemInserted(insertPos + offset);
        }

        public void clear() {
            shelves.clear();
            notifyDataSetChanged();
        }

        @NonNull
        private static String shelfKey(@NonNull ShelfItem s) {
            return s.addon.transportUrl + "|" + s.catalog.type + "|" + s.catalog.id;
        }

        @Override
        public int getItemViewType(int position) {
            if (!continueItems.isEmpty() && position == 0) {
                return VIEW_TYPE_CONTINUE;
            }
            return VIEW_TYPE_CATALOG;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == VIEW_TYPE_CONTINUE) {
                View v = inflater.inflate(R.layout.item_stremio_continue_shelf, parent, false);
                ContinueShelfViewHolder holder = new ContinueShelfViewHolder(v);
                holder.recyclerItems.setLayoutManager(
                        new LinearLayoutManager(parent.getContext(), LinearLayoutManager.HORIZONTAL, false));
                holder.recyclerItems.setHasFixedSize(false);
                holder.recyclerItems.setNestedScrollingEnabled(false);
                return holder;
            }
            View v = inflater.inflate(R.layout.item_stremio_shelf, parent, false);
            ShelfViewHolder holder = new ShelfViewHolder(v);
            holder.recyclerItems.setLayoutManager(
                    new LinearLayoutManager(parent.getContext(), LinearLayoutManager.HORIZONTAL, false));
            holder.recyclerItems.setRecycledViewPool(sharedPool);
            holder.recyclerItems.setHasFixedSize(false);
            holder.recyclerItems.setNestedScrollingEnabled(false);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder rawHolder, int position) {
            if (rawHolder instanceof ContinueShelfViewHolder) {
                ContinueShelfViewHolder cwHolder = (ContinueShelfViewHolder) rawHolder;
                ContinueWatchingAdapter cwAdapter = new ContinueWatchingAdapter(continueListener);
                cwAdapter.setItems(continueItems);
                cwHolder.recyclerItems.setAdapter(cwAdapter);
                return;
            }

            ShelfViewHolder holder = (ShelfViewHolder) rawHolder;
            int offset = continueItems.isEmpty() ? 0 : 1;
            int shelfIndex = position - offset;
            if (shelfIndex < 0 || shelfIndex >= shelves.size()) return;

            ShelfItem shelf = shelves.get(shelfIndex);
            holder.tvTitle.setText(shelf.title);
            if (!shelf.subtitle.isEmpty()) {
                holder.tvSubtitle.setText(shelf.subtitle);
                holder.tvSubtitle.setVisibility(View.VISIBLE);
            } else {
                holder.tvSubtitle.setVisibility(View.GONE);
            }

            PosterAdapter rowAdapter = new PosterAdapter(true, false, item -> {
                if (listener != null) listener.onPosterClick(item);
            });
            rowAdapter.setItems(shelf.items);
            holder.recyclerItems.setAdapter(rowAdapter);

            holder.btnSeeAll.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) listener.onSeeAllClick(shelf);
            });
        }

        @Override
        public int getItemCount() {
            return shelves.size() + (continueItems.isEmpty() ? 0 : 1);
        }

        static final class ContinueShelfViewHolder extends RecyclerView.ViewHolder {
            final RecyclerView recyclerItems;

            ContinueShelfViewHolder(@NonNull View itemView) {
                super(itemView);
                recyclerItems = itemView.findViewById(R.id.recycler_continue_items);
            }
        }

        static final class ShelfViewHolder extends RecyclerView.ViewHolder {
            final TextView tvTitle;
            final TextView tvSubtitle;
            final TextView btnSeeAll;
            final RecyclerView recyclerItems;

            ShelfViewHolder(@NonNull View itemView) {
                super(itemView);
                tvTitle = itemView.findViewById(R.id.tv_shelf_title);
                tvSubtitle = itemView.findViewById(R.id.tv_shelf_subtitle);
                btnSeeAll = itemView.findViewById(R.id.btn_see_all);
                recyclerItems = itemView.findViewById(R.id.recycler_shelf_items);
                UiPolish.attachSpringTouch(btnSeeAll);
            }
        }
    }

    // =========================================================================
    // 3. Selectable Pill Chip Adapter (Catalogs, Genres, Seasons)
    // =========================================================================

    public static final class ChipOption {
        @NonNull public final String id;
        @NonNull public final String label;

        public ChipOption(@NonNull String id, @NonNull String label) {
            this.id = id;
            this.label = label;
        }
    }

    public static final class ChipAdapter extends RecyclerView.Adapter<ChipAdapter.ChipViewHolder> {

        public interface OnChipSelectedListener {
            void onChipSelected(@NonNull ChipOption chip, int position);
        }

        private final List<ChipOption> chips = new ArrayList<>();
        @NonNull private String selectedId = "";
        @Nullable private final OnChipSelectedListener listener;

        public ChipAdapter(@Nullable OnChipSelectedListener listener) {
            this.listener = listener;
        }

        public void setChips(@Nullable List<ChipOption> list, @Nullable String activeId) {
            chips.clear();
            if (list != null) {
                chips.addAll(list);
            }
            this.selectedId = activeId != null ? activeId : (chips.isEmpty() ? "" : chips.get(0).id);
            notifyDataSetChanged();
        }

        public void setSelectedId(@Nullable String activeId) {
            this.selectedId = activeId != null ? activeId : "";
            notifyDataSetChanged();
        }

        @NonNull
        public String getSelectedId() {
            return selectedId;
        }

        @NonNull
        @Override
        public ChipViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stremio_chip, parent, false);
            return new ChipViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ChipViewHolder holder, int position) {
            ChipOption chip = chips.get(position);
            Context ctx = holder.itemView.getContext();
            boolean active = chip.id.equals(selectedId);

            holder.tvLabel.setText(chip.label);
            if (active) {
                holder.tvLabel.setBackgroundResource(R.drawable.bg_hold_indicator);
                int primary = UiPolish.resolveThemeColor(ctx,
                        com.google.android.material.R.attr.colorPrimary,
                        ContextCompat.getColor(ctx, R.color.accent));
                holder.tvLabel.setTextColor(primary);
            } else {
                holder.tvLabel.setBackgroundResource(R.drawable.bg_pill_indicator);
                holder.tvLabel.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            }

            holder.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                int pos = holder.getAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                ChipOption clicked = chips.get(pos);
                if (!clicked.id.equals(selectedId)) {
                    selectedId = clicked.id;
                    notifyDataSetChanged();
                }
                if (listener != null) {
                    listener.onChipSelected(clicked, pos);
                }
            });
        }

        @Override
        public int getItemCount() {
            return chips.size();
        }

        static final class ChipViewHolder extends RecyclerView.ViewHolder {
            final TextView tvLabel;

            ChipViewHolder(@NonNull View itemView) {
                super(itemView);
                tvLabel = itemView.findViewById(R.id.tv_chip_label);
                UiPolish.attachSpringTouch(itemView);
            }
        }
    }

    // =========================================================================
    // 4. Series Episode Adapter
    // =========================================================================

    public static final class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.EpisodeViewHolder> {

        public interface OnEpisodeClickListener {
            void onEpisodeClick(@NonNull StremioModels.VideoEpisode episode);
        }

        private final List<StremioModels.VideoEpisode> episodes = new ArrayList<>();
        @NonNull private String selectedEpisodeId = "";
        @NonNull private String seriesImdbId = "";
        @Nullable private final OnEpisodeClickListener listener;

        public EpisodeAdapter(@Nullable OnEpisodeClickListener listener) {
            this.listener = listener;
        }

        public void setSeriesId(@Nullable String seriesId) {
            this.seriesImdbId = seriesId != null ? seriesId.trim() : "";
        }

        public void setEpisodes(@Nullable List<StremioModels.VideoEpisode> list, @Nullable String activeId) {
            episodes.clear();
            if (list != null) {
                episodes.addAll(list);
            }
            this.selectedEpisodeId = activeId != null ? activeId : "";
            notifyDataSetChanged();
        }

        public void setSelectedEpisodeId(@Nullable String activeId) {
            this.selectedEpisodeId = activeId != null ? activeId : "";
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public EpisodeViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stremio_episode, parent, false);
            return new EpisodeViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull EpisodeViewHolder holder, int position) {
            StremioModels.VideoEpisode ep = episodes.get(position);
            Context ctx = holder.itemView.getContext();

            String code = ep.shortCode();
            if (code.isEmpty() && ep.episode > 0) {
                code = ctx.getString(R.string.stremio_episode_code, Math.max(0, ep.season), ep.episode);
            }
            holder.tvCode.setText(code);
            holder.tvCode.setVisibility(code.isEmpty() ? View.GONE : View.VISIBLE);

            String title = !ep.title.isEmpty()
                    ? ep.title
                    : ctx.getString(R.string.stremio_episode_default_title, Math.max(1, ep.episode));
            holder.tvTitle.setText(title);

            String date = ep.releasedDateShort();
            if (!date.isEmpty()) {
                holder.tvDate.setText(date);
                holder.tvDate.setVisibility(View.VISIBLE);
            } else {
                holder.tvDate.setVisibility(View.GONE);
            }

            if (holder.tvWatched != null) {
                String epKey = !ep.id.isEmpty()
                        ? ep.id
                        : (!seriesImdbId.isEmpty() && ep.episode > 0
                        ? (seriesImdbId + ":" + ep.season + ":" + ep.episode)
                        : "");
                TraktClient trakt = TraktClient.get(ctx);
                boolean watched = !epKey.isEmpty() && trakt.isConnected() && trakt.isWatched("series", epKey);
                holder.tvWatched.setVisibility(watched ? View.VISIBLE : View.GONE);
            }

            if (!ep.overview.isEmpty()) {
                holder.tvOverview.setText(ep.overview);
                holder.tvOverview.setVisibility(View.VISIBLE);
            } else {
                holder.tvOverview.setVisibility(View.GONE);
            }

            IptvImageLoader.getInstance().load(holder.ivThumb, ep.thumbnail, R.drawable.ic_series);

            boolean isSelected = !selectedEpisodeId.isEmpty() && selectedEpisodeId.equals(ep.id);
            holder.card.setSelected(isSelected);

            holder.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                selectedEpisodeId = ep.id;
                notifyDataSetChanged();
                if (listener != null) {
                    listener.onEpisodeClick(ep);
                }
            });
        }

        @Override
        public int getItemCount() {
            return episodes.size();
        }

        static final class EpisodeViewHolder extends RecyclerView.ViewHolder {
            final MaterialCardView card;
            final ImageView ivThumb;
            final TextView tvCode;
            final TextView tvTitle;
            final TextView tvDate;
            @Nullable final TextView tvWatched;
            final TextView tvOverview;

            EpisodeViewHolder(@NonNull View itemView) {
                super(itemView);
                card = itemView.findViewById(R.id.card_episode);
                ivThumb = itemView.findViewById(R.id.iv_ep_thumb);
                tvCode = itemView.findViewById(R.id.tv_ep_code);
                tvTitle = itemView.findViewById(R.id.tv_ep_title);
                tvDate = itemView.findViewById(R.id.tv_ep_date);
                tvWatched = itemView.findViewById(R.id.tv_ep_watched);
                tvOverview = itemView.findViewById(R.id.tv_ep_overview);
                UiPolish.attachSpringTouch(itemView);
            }
        }
    }

    // =========================================================================
    // 5. Stream Source Adapter
    // =========================================================================

    public static final class StreamAdapter extends RecyclerView.Adapter<StreamAdapter.StreamViewHolder> {

        public interface OnStreamClickListener {
            void onStreamClick(@NonNull StremioModels.StreamItem stream);
        }

        public interface OnStreamDownloadListener {
            void onStreamDownload(@NonNull StremioModels.StreamItem stream);
        }

        private final List<StremioModels.StreamItem> streams = new ArrayList<>();
        @Nullable private final OnStreamClickListener listener;
        @Nullable private OnStreamDownloadListener downloadListener;

        public StreamAdapter(@Nullable OnStreamClickListener listener) {
            this.listener = listener;
        }

        public void setOnDownloadClickListener(@Nullable OnStreamDownloadListener downloadListener) {
            this.downloadListener = downloadListener;
            notifyDataSetChanged();
        }

        public void setStreams(@Nullable List<StremioModels.StreamItem> list) {
            streams.clear();
            if (list != null) {
                streams.addAll(list);
            }
            notifyDataSetChanged();
        }

        public void appendStreams(@Nullable List<StremioModels.StreamItem> more) {
            if (more == null || more.isEmpty()) return;
            int start = streams.size();
            streams.addAll(more);
            notifyItemRangeInserted(start, more.size());
        }

        public void clear() {
            streams.clear();
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public StreamViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stremio_stream, parent, false);
            return new StreamViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull StreamViewHolder holder, int position) {
            StremioModels.StreamItem stream = streams.get(position);
            Context ctx = holder.itemView.getContext();

            int primaryColor = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));

            if (stream.isDirectPlayable()) {
                holder.ivIcon.setImageResource(R.drawable.ic_stremio_bolt);
                ImageViewCompat.setImageTintList(holder.ivIcon,
                        ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_ok_text)));
                holder.tvSourceTypeBadge.setText(R.string.stremio_badge_direct);
                holder.tvSourceTypeBadge.setBackgroundResource(R.drawable.bg_status_ok);
                holder.tvSourceTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_ok_text));
            } else if (stream.isTorrent()) {
                holder.ivIcon.setImageResource(R.drawable.ic_stremio_torrent);
                ImageViewCompat.setImageTintList(holder.ivIcon,
                        ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_auth_text)));
                holder.tvSourceTypeBadge.setText(R.string.stremio_badge_torrent);
                holder.tvSourceTypeBadge.setBackgroundResource(R.drawable.bg_status_auth);
                holder.tvSourceTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_auth_text));
            } else if (stream.isYoutube()) {
                holder.ivIcon.setImageResource(R.drawable.ic_play);
                ImageViewCompat.setImageTintList(holder.ivIcon,
                        ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_blocked_text)));
                holder.tvSourceTypeBadge.setText(R.string.stremio_badge_youtube);
                holder.tvSourceTypeBadge.setBackgroundResource(R.drawable.bg_status_blocked);
                holder.tvSourceTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_blocked_text));
            } else {
                holder.ivIcon.setImageResource(R.drawable.ic_stremio_external);
                ImageViewCompat.setImageTintList(holder.ivIcon, ColorStateList.valueOf(primaryColor));
                holder.tvSourceTypeBadge.setText(R.string.stremio_badge_external);
                holder.tvSourceTypeBadge.setBackgroundResource(R.drawable.bg_badge_glass);
                holder.tvSourceTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            }

            String qualityBadge = stream.extractQualityBadge();
            if (!qualityBadge.isEmpty()) {
                holder.tvQualityBadge.setText(qualityBadge);
                holder.tvQualityBadge.setVisibility(View.VISIBLE);
            } else {
                holder.tvQualityBadge.setVisibility(View.GONE);
            }

            if (holder.tvSeedersBadge != null) {
                int seeders = stream.extractSeeders();
                if (seeders > 0) {
                    holder.tvSeedersBadge.setText("👤 " + seeders);
                    holder.tvSeedersBadge.setVisibility(View.VISIBLE);
                } else {
                    holder.tvSeedersBadge.setVisibility(View.GONE);
                }
            }

            holder.tvAddonName.setText(stream.addonName);
            holder.tvTitle.setText(stream.displayTitle());

            String sub = stream.displaySubtitle();
            String sizeStr = stream.formatFileSize();
            if (!sizeStr.isEmpty() && !sub.contains(sizeStr)) {
                sub = sub.isEmpty() ? sizeStr : (sub + "\n💾 " + sizeStr);
            }
            if (!sub.isEmpty()) {
                holder.tvSubtitle.setText(sub);
                holder.tvSubtitle.setVisibility(View.VISIBLE);
            } else {
                holder.tvSubtitle.setVisibility(View.GONE);
            }

            if (holder.btnDownload != null) {
                if (downloadListener != null && stream.isDirectPlayable()) {
                    holder.btnDownload.setVisibility(View.VISIBLE);
                    holder.btnDownload.setOnClickListener(v -> {
                        performLightHaptic(v);
                        downloadListener.onStreamDownload(stream);
                    });
                } else {
                    holder.btnDownload.setVisibility(View.GONE);
                    holder.btnDownload.setOnClickListener(null);
                }
            }

            holder.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onStreamClick(stream);
                }
            });
        }

        @Override
        public int getItemCount() {
            return streams.size();
        }

        static final class StreamViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivIcon;
            final TextView tvQualityBadge;
            final TextView tvSourceTypeBadge;
            @Nullable final TextView tvSeedersBadge;
            final TextView tvAddonName;
            final TextView tvTitle;
            final TextView tvSubtitle;
            @Nullable final ImageButton btnDownload;

            StreamViewHolder(@NonNull View itemView) {
                super(itemView);
                ivIcon = itemView.findViewById(R.id.iv_stream_icon);
                tvQualityBadge = itemView.findViewById(R.id.tv_quality_badge);
                tvSourceTypeBadge = itemView.findViewById(R.id.tv_source_type_badge);
                tvSeedersBadge = itemView.findViewById(R.id.tv_seeders_badge);
                tvAddonName = itemView.findViewById(R.id.tv_addon_name);
                tvTitle = itemView.findViewById(R.id.tv_stream_title);
                tvSubtitle = itemView.findViewById(R.id.tv_stream_subtitle);
                btnDownload = itemView.findViewById(R.id.btn_download_stream);
                UiPolish.attachSpringTouch(itemView);
                if (btnDownload != null) {
                    UiPolish.attachSpringTouch(btnDownload);
                }
            }
        }
    }

    // =========================================================================
    // 6. Installed Addon Adapter (Addons Manager)
    // =========================================================================

    public static final class InstalledAddonAdapter
            extends RecyclerView.Adapter<InstalledAddonAdapter.AddonViewHolder> {

        public interface Listener {
            void onToggleEnabled(@NonNull StremioModels.AddonManifest addon, boolean enabled);
            void onMoveUp(int position);
            void onMoveDown(int position);
            void onDelete(@NonNull StremioModels.AddonManifest addon);
        }

        private final List<StremioModels.AddonManifest> addons = new ArrayList<>();
        private final Map<String, StremioModels.AddonHealthResult> healthByUrl = new HashMap<>();
        @Nullable private final Listener listener;

        public InstalledAddonAdapter(@Nullable Listener listener) {
            this.listener = listener;
        }

        public void setAddons(@Nullable List<StremioModels.AddonManifest> list) {
            addons.clear();
            if (list != null) {
                addons.addAll(list);
            }
            notifyDataSetChanged();
        }

        public void setHealthResults(@Nullable List<StremioModels.AddonHealthResult> results) {
            healthByUrl.clear();
            if (results != null) {
                for (StremioModels.AddonHealthResult r : results) {
                    if (r == null || r.transportUrl.isEmpty()) continue;
                    String key = StremioClient.normalizeManifestUrl(r.transportUrl)
                            .toLowerCase(Locale.ROOT);
                    healthByUrl.put(key, r);
                }
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public AddonViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stremio_addon, parent, false);
            return new AddonViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull AddonViewHolder holder, int position) {
            StremioModels.AddonManifest addon = addons.get(position);
            Context ctx = holder.itemView.getContext();

            holder.tvName.setText(addon.name);
            holder.tvVersion.setText(addon.version.isEmpty() ? "" : ("v" + addon.version));
            holder.tvVersion.setVisibility(addon.version.isEmpty() ? View.GONE : View.VISIBLE);

            if (holder.tvHealth != null) {
                String urlKey = StremioClient.normalizeManifestUrl(addon.transportUrl)
                        .toLowerCase(Locale.ROOT);
                StremioModels.AddonHealthResult health = healthByUrl.get(urlKey);
                if (health != null) {
                    bindHealthBadge(ctx, holder.tvHealth, health);
                    holder.tvHealth.setVisibility(View.VISIBLE);
                } else {
                    holder.tvHealth.setVisibility(View.GONE);
                }
            }

            if (!addon.description.isEmpty()) {
                holder.tvDesc.setText(addon.description);
                holder.tvDesc.setVisibility(View.VISIBLE);
            } else {
                holder.tvDesc.setVisibility(View.GONE);
            }

            int primaryColor = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));

            if (!addon.logo.isEmpty()) {
                ImageViewCompat.setImageTintList(holder.ivLogo, null);
                IptvImageLoader.getInstance().load(holder.ivLogo, addon.logo, R.drawable.ic_stremio_addon);
            } else {
                holder.ivLogo.setTag(null);
                holder.ivLogo.setImageResource(R.drawable.ic_stremio_addon);
                ImageViewCompat.setImageTintList(holder.ivLogo, ColorStateList.valueOf(primaryColor));
            }

            // Build resource capability pills
            holder.containerPills.removeAllViews();
            if (addon.supportsCatalogs()) {
                addResourcePill(ctx, holder.containerPills, ctx.getString(R.string.stremio_res_catalog));
            }
            if (addon.supportsStreams()) {
                addResourcePill(ctx, holder.containerPills, ctx.getString(R.string.stremio_res_stream));
            }
            if (addon.supportsSubtitles()) {
                addResourcePill(ctx, holder.containerPills, ctx.getString(R.string.stremio_res_subtitles));
            }
            if (addon.supportsMeta()) {
                addResourcePill(ctx, holder.containerPills, ctx.getString(R.string.stremio_res_meta));
            }

            holder.switchEnabled.setOnCheckedChangeListener(null);
            holder.switchEnabled.setChecked(addon.enabled);
            holder.itemView.setAlpha(addon.enabled ? 1.0f : 0.65f);
            holder.switchEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
                performLightHaptic(btn);
                if (listener != null) {
                    listener.onToggleEnabled(addon, isChecked);
                }
            });

            boolean canUp = position > 0;
            boolean canDown = position < addons.size() - 1;
            holder.btnMoveUp.setEnabled(canUp);
            holder.btnMoveUp.setAlpha(canUp ? 1.0f : 0.3f);
            holder.btnMoveDown.setEnabled(canDown);
            holder.btnMoveDown.setAlpha(canDown ? 1.0f : 0.3f);

            holder.btnMoveUp.setOnClickListener(v -> {
                performLightHaptic(v);
                int pos = holder.getAdapterPosition();
                if (pos > 0 && listener != null) {
                    listener.onMoveUp(pos);
                }
            });
            holder.btnMoveDown.setOnClickListener(v -> {
                performLightHaptic(v);
                int pos = holder.getAdapterPosition();
                if (pos >= 0 && pos < addons.size() - 1 && listener != null) {
                    listener.onMoveDown(pos);
                }
            });
            holder.btnDelete.setOnClickListener(v -> {
                performLightHaptic(v);
                if (listener != null) {
                    listener.onDelete(addon);
                }
            });
        }

        private static void bindHealthBadge(@NonNull Context ctx,
                                            @NonNull TextView tv,
                                            @NonNull StremioModels.AddonHealthResult health) {
            if (StremioModels.AddonHealthResult.STATUS_OK.equals(health.status)) {
                tv.setText(ctx.getString(R.string.stremio_health_status_ok, health.latencyMs));
                tv.setBackgroundResource(R.drawable.bg_status_ok);
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.status_ok_text));
            } else if (StremioModels.AddonHealthResult.STATUS_SLOW.equals(health.status)) {
                String latencyStr = health.latencyMs >= 1000L
                        ? String.format(Locale.US, "%.1fs", health.latencyMs / 1000.0)
                        : (health.latencyMs + "ms");
                tv.setText(ctx.getString(R.string.stremio_health_status_slow, latencyStr));
                tv.setBackgroundResource(R.drawable.bg_status_auth);
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.status_auth_text));
            } else if (StremioModels.AddonHealthResult.STATUS_DEPRECATED.equals(health.status)) {
                tv.setText(R.string.stremio_health_status_deprecated);
                tv.setBackgroundResource(R.drawable.bg_status_auth);
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.status_auth_text));
            } else {
                tv.setText(R.string.stremio_health_status_dead);
                tv.setBackgroundResource(R.drawable.bg_status_blocked);
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.status_blocked_text));
            }
        }

        private static void addResourcePill(@NonNull Context ctx,
                                            @NonNull LinearLayout container,
                                            @NonNull String label) {
            TextView pill = new TextView(ctx);
            pill.setText(label);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            pill.setLetterSpacing(0f);
            pill.setIncludeFontPadding(false);
            pill.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            pill.setBackgroundResource(R.drawable.bg_badge_glass);
            float d = ctx.getResources().getDisplayMetrics().density;
            int padH = Math.round(7f * d);
            int padV = Math.round(2f * d);
            pill.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Math.round(5f * d));
            pill.setLayoutParams(lp);
            container.addView(pill);
        }

        @Override
        public int getItemCount() {
            return addons.size();
        }

        static final class AddonViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivLogo;
            final TextView tvName;
            final TextView tvVersion;
            @Nullable final TextView tvHealth;
            final TextView tvDesc;
            final SwitchMaterial switchEnabled;
            final LinearLayout containerPills;
            final ImageButton btnMoveUp;
            final ImageButton btnMoveDown;
            final ImageButton btnDelete;

            AddonViewHolder(@NonNull View itemView) {
                super(itemView);
                ivLogo = itemView.findViewById(R.id.iv_addon_logo);
                tvName = itemView.findViewById(R.id.tv_addon_name);
                tvVersion = itemView.findViewById(R.id.tv_addon_version);
                tvHealth = itemView.findViewById(R.id.tv_addon_health);
                tvDesc = itemView.findViewById(R.id.tv_addon_desc);
                switchEnabled = itemView.findViewById(R.id.switch_addon_enabled);
                containerPills = itemView.findViewById(R.id.container_resource_pills);
                btnMoveUp = itemView.findViewById(R.id.btn_move_up);
                btnMoveDown = itemView.findViewById(R.id.btn_move_down);
                btnDelete = itemView.findViewById(R.id.btn_delete_addon);
                int primaryColor = UiPolish.resolveThemeColor(itemView.getContext(),
                        com.google.android.material.R.attr.colorPrimary,
                        ContextCompat.getColor(itemView.getContext(), R.color.accent));
                UiPolish.enableTabularNums(tvVersion, tvHealth);
                UiPolish.attachSpringTouch(btnMoveUp);
                UiPolish.attachSpringTouch(btnMoveDown);
                UiPolish.attachSpringTouch(btnDelete);
                UiPolish.attachFocusRing(switchEnabled, primaryColor, 16f);
                UiPolish.attachFocusRing(btnMoveUp, primaryColor, 20f);
                UiPolish.attachFocusRing(btnMoveDown, primaryColor, 20f);
                UiPolish.attachFocusRing(btnDelete, primaryColor, 20f);
            }
        }
    }

    // =========================================================================
    // 7. Recommended Preset Addon Adapter
    // =========================================================================

    public static final class PresetAddonAdapter
            extends RecyclerView.Adapter<PresetAddonAdapter.PresetViewHolder> {

        public interface Listener {
            void onInstallPreset(@NonNull StremioModels.AddonPreset preset);
        }

        private final List<StremioModels.AddonPreset> presets = new ArrayList<>();
        private final Set<String> installedUrls = new HashSet<>();
        @Nullable private final Listener listener;

        public PresetAddonAdapter(@Nullable Listener listener) {
            this.listener = listener;
        }

        public void update(@Nullable List<StremioModels.AddonPreset> list,
                           @Nullable List<StremioModels.AddonManifest> installed) {
            presets.clear();
            if (list != null) {
                presets.addAll(list);
            }
            installedUrls.clear();
            if (installed != null) {
                for (StremioModels.AddonManifest m : installed) {
                    if (m != null) {
                        installedUrls.add(StremioClient.normalizeManifestUrl(m.transportUrl)
                                .toLowerCase(Locale.ROOT));
                    }
                }
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public PresetViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stremio_preset, parent, false);
            return new PresetViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull PresetViewHolder holder, int position) {
            StremioModels.AddonPreset preset = presets.get(position);
            Context ctx = holder.itemView.getContext();

            holder.tvName.setText(preset.name);
            holder.tvDesc.setText(preset.description);

            String catLabel = localizeCategory(ctx, preset.category);
            if (!catLabel.isEmpty()) {
                holder.tvCategory.setText(catLabel);
                holder.tvCategory.setVisibility(View.VISIBLE);
            } else {
                holder.tvCategory.setVisibility(View.GONE);
            }

            String key = StremioClient.normalizeManifestUrl(preset.manifestUrl).toLowerCase(Locale.ROOT);
            boolean isInstalled = installedUrls.contains(key);
            if (isInstalled) {
                holder.btnInstall.setText(R.string.stremio_addon_installed_badge);
                holder.btnInstall.setBackgroundResource(R.drawable.bg_status_ok);
                holder.btnInstall.setTextColor(ContextCompat.getColor(ctx, R.color.status_ok_text));
                holder.btnInstall.setEnabled(false);
                holder.btnInstall.setOnClickListener(null);
            } else {
                int primaryColor = UiPolish.resolveThemeColor(ctx,
                        com.google.android.material.R.attr.colorPrimary,
                        ContextCompat.getColor(ctx, R.color.accent));
                holder.btnInstall.setText(R.string.stremio_addon_install);
                holder.btnInstall.setBackgroundResource(R.drawable.bg_hold_indicator);
                holder.btnInstall.setTextColor(primaryColor);
                holder.btnInstall.setEnabled(true);
                holder.btnInstall.setOnClickListener(v -> {
                    performLightHaptic(v);
                    if (listener != null) {
                        listener.onInstallPreset(preset);
                    }
                });
            }
        }

        @NonNull
        private static String localizeCategory(@NonNull Context ctx, @NonNull String cat) {
            String lower = cat.trim().toLowerCase(Locale.ROOT);
            if ("catalog".equals(lower)) return ctx.getString(R.string.stremio_res_catalog);
            if ("subtitles".equals(lower)) return ctx.getString(R.string.stremio_res_subtitles);
            if ("streams".equals(lower) || "stream".equals(lower)) return ctx.getString(R.string.stremio_res_stream);
            if ("meta".equals(lower)) return ctx.getString(R.string.stremio_res_meta);
            return cat;
        }

        @Override
        public int getItemCount() {
            return presets.size();
        }

        static final class PresetViewHolder extends RecyclerView.ViewHolder {
            final TextView tvName;
            final TextView tvCategory;
            final TextView tvDesc;
            final TextView btnInstall;

            PresetViewHolder(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tv_preset_name);
                tvCategory = itemView.findViewById(R.id.tv_preset_category);
                tvDesc = itemView.findViewById(R.id.tv_preset_desc);
                btnInstall = itemView.findViewById(R.id.btn_install_preset);
                int primaryColor = UiPolish.resolveThemeColor(itemView.getContext(),
                        com.google.android.material.R.attr.colorPrimary,
                        ContextCompat.getColor(itemView.getContext(), R.color.accent));
                UiPolish.attachSpringTouch(btnInstall);
                UiPolish.attachFocusRing(btnInstall, primaryColor, 18f);
            }
        }
    }

    static void performLightHaptic(@Nullable View v) {
        if (v == null) return;
        try {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        } catch (Throwable ignored) {
        }
    }
}
