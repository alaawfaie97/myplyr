package com.myplyr.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class IptvItemAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public static final int VIEW_TYPE_LIST = 1;
    public static final int VIEW_TYPE_GRID = 2;

    private static final int DIFF_MAX_SIZE = 1200;
    private static final int DIFF_DETECT_MOVES_MAX_SIZE = 400;
    private static final int DISPLAY_CACHE_MAX_SIZE = 512;
    private static final Object PAYLOAD_BADGES = new Object();

    public interface Listener {
        void onItemClick(IptvModels.Item item);
    }

    public interface LongClickListener {
        boolean onItemLongClick(IptvModels.Item item);
    }

    private final List<IptvModels.Item> allItems;
    private final List<IptvModels.Item> displayedItems;
    private final Listener listener;
    private final LongClickListener longClickListener;
    private boolean isGridMode = false;
    private String activeFilterQuery = "";

    // Cached user badge state (refreshed via refreshUserBadges; O(1) lookups during 120Hz scroll)
    private final Set<String> favoriteUrls = new HashSet<>();
    private final Set<String> favoriteSeriesIds = new HashSet<>();
    private final Set<String> favoriteCkeys = new HashSet<>();
    private final Map<String, Integer> watchProgressPct = new HashMap<>();
    private final Map<String, String> categoryArabicBadges = new HashMap<>();
    private boolean hasSeriesProgress = false;
    private boolean badgesInitialized = false;

    // Lazily resolved theme/metric values (resolved once; zero per-bind theme lookups)
    private boolean themeResolved = false;
    private int accentColor = 0;
    private int dimColor = 0;
    private ColorStateList accentColorList = null;
    private int padPlaceholderPx = 0;
    private int padLogoPx = 0;

    // Bounded LRU cache for formatted title metadata so fling/scroll-back avoids re-running regexes
    private final LinkedHashMap<String, IptvTitleFormatter.DisplayInfo> displayCache =
            new LinkedHashMap<String, IptvTitleFormatter.DisplayInfo>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, IptvTitleFormatter.DisplayInfo> eldest) {
                    return size() > DISPLAY_CACHE_MAX_SIZE;
                }
            };

    public IptvItemAdapter(List<IptvModels.Item> items, Listener listener) {
        this(items, listener, null);
    }

    public IptvItemAdapter(List<IptvModels.Item> items, Listener listener, LongClickListener longClickListener) {
        this.allItems = new ArrayList<>();
        this.displayedItems = new ArrayList<>();
        if (items != null) {
            for (IptvModels.Item it : items) {
                if (it != null) {
                    this.allItems.add(it);
                    this.displayedItems.add(it);
                }
            }
        }
        this.listener = listener;
        this.longClickListener = longClickListener;
    }

    /**
     * Loads a fresh snapshot of user favorites ({@link IptvStore}) and watch progress
     * ({@link HistoryStore}) into in-memory O(1) structures so {@code onBindViewHolder}
     * never allocates stores or touches storage while scrolling.
     */
    public void refreshUserBadges(Context ctx) {
        if (ctx == null) return;
        boolean changed = loadUserBadgesInternal(ctx);
        if (changed && !displayedItems.isEmpty() && hasObservers()) {
            notifyItemRangeChanged(0, displayedItems.size(), PAYLOAD_BADGES);
        }
    }

    /**
     * Precomputes category-level Arabic/subbed badges once per category list so item binding
     * remains O(1) while scrolling at 120Hz.
     */
    public void setCategories(@Nullable List<IptvModels.Category> categories) {
        Map<String, String> newMap = new HashMap<>();
        if (categories != null) {
            for (IptvModels.Category c : categories) {
                if (c == null || c.id == null) continue;
                String id = c.id.trim();
                if (id.isEmpty() || "all".equalsIgnoreCase(id)) continue;
                String badge = IptvTitleFormatter.classifyCategoryArabicBadge(c.name);
                if (!badge.isEmpty()) {
                    newMap.put(id, badge);
                }
            }
        }
        if (!newMap.equals(categoryArabicBadges)) {
            categoryArabicBadges.clear();
            categoryArabicBadges.putAll(newMap);
            if (!displayedItems.isEmpty() && hasObservers()) {
                notifyItemRangeChanged(0, displayedItems.size(), PAYLOAD_BADGES);
            }
        }
    }

    private boolean loadUserBadgesInternal(@NonNull Context ctx) {
        Context app = ctx.getApplicationContext();
        if (app == null) app = ctx;

        Set<String> newFavUrls = new HashSet<>();
        Set<String> newFavSeriesIds = new HashSet<>();
        Set<String> newFavCkeys = new HashSet<>();
        Map<String, Integer> newProgress = new HashMap<>();
        boolean newHasSeriesProgress = false;

        try {
            IptvStore store = new IptvStore(app);
            List<JSONObject> favs = store.getFavorites();
            if (favs != null) {
                for (JSONObject fav : favs) {
                    if (fav == null) continue;
                    String url = fav.optString("url", "").trim();
                    String directUrl = fav.optString("direct_url", "").trim();
                    String ckey = fav.optString("ckey", "").trim();
                    String seriesId = fav.optString("series_id", "").trim();

                    if (!url.isEmpty()) {
                        if (url.startsWith("series:")) {
                            String sid = url.substring("series:".length()).trim();
                            if (!sid.isEmpty()) newFavSeriesIds.add(sid);
                        } else {
                            newFavUrls.add(url);
                        }
                    }
                    if (!directUrl.isEmpty()) {
                        newFavUrls.add(directUrl);
                    }
                    if (!seriesId.isEmpty()) {
                        newFavSeriesIds.add(seriesId);
                    }
                    if (!ckey.isEmpty()) {
                        newFavCkeys.add(ckey);
                        newFavCkeys.add(ckey.toLowerCase(Locale.ROOT));
                        if (ckey.startsWith("series_")) {
                            String sid = ckey.substring("series_".length()).trim();
                            if (!sid.isEmpty()) newFavSeriesIds.add(sid);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            List<JSONObject> history = HistoryStore.getInstance(app).getAll();
            if (history != null) {
                // HistoryStore.getAll() is sorted newest-first, so put-if-absent keeps the latest watch state.
                for (JSONObject h : history) {
                    if (h == null) continue;
                    String hType = h.optString("type", "").trim();
                    if ("live".equalsIgnoreCase(hType)) continue;
                    long pos = h.optLong("pos", 0L);
                    long dur = h.optLong("dur", 0L);
                    if (pos <= 0L || dur <= 0L) continue;

                    int pct = (int) Math.min(100L, Math.max(0L, Math.round((pos * 100.0) / dur)));
                    if (pct <= 0) continue;

                    String hUrl = h.optString("url", "").trim();
                    if (!hUrl.isEmpty() && !newProgress.containsKey(hUrl)) {
                        newProgress.put(hUrl, pct);
                    }

                    String hKey = h.optString("key", "").trim();
                    if (!hKey.isEmpty() && !newProgress.containsKey(hKey)) {
                        newProgress.put(hKey, pct);
                    }

                    String hSeries = h.optString("series", "").trim();
                    if (!hSeries.isEmpty()) {
                        newHasSeriesProgress = true;
                        String rawSeriesKey = "series:" + hSeries.toLowerCase(Locale.ROOT);
                        if (!newProgress.containsKey(rawSeriesKey)) {
                            newProgress.put(rawSeriesKey, pct);
                        }
                        String cleanSeries = IptvTitleFormatter.format(hSeries, null, null).cleanTitle
                                .trim().toLowerCase(Locale.ROOT);
                        if (!cleanSeries.isEmpty()) {
                            String cleanSeriesKey = "series_clean:" + cleanSeries;
                            if (!newProgress.containsKey(cleanSeriesKey)) {
                                newProgress.put(cleanSeriesKey, pct);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        boolean changed = !badgesInitialized
                || !favoriteUrls.equals(newFavUrls)
                || !favoriteSeriesIds.equals(newFavSeriesIds)
                || !favoriteCkeys.equals(newFavCkeys)
                || !watchProgressPct.equals(newProgress);

        favoriteUrls.clear();
        favoriteUrls.addAll(newFavUrls);
        favoriteSeriesIds.clear();
        favoriteSeriesIds.addAll(newFavSeriesIds);
        favoriteCkeys.clear();
        favoriteCkeys.addAll(newFavCkeys);
        watchProgressPct.clear();
        watchProgressPct.putAll(newProgress);
        hasSeriesProgress = newHasSeriesProgress;
        badgesInitialized = true;
        return changed;
    }

    private void ensureThemeCache(@NonNull Context ctx) {
        if (themeResolved) return;
        accentColor = UiPolish.resolveThemeColor(ctx, androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(ctx, R.color.accent));
        dimColor = ContextCompat.getColor(ctx, R.color.dim);
        accentColorList = ColorStateList.valueOf(accentColor);
        float density = ctx.getResources().getDisplayMetrics().density;
        padPlaceholderPx = Math.round(8f * density);
        padLogoPx = Math.round(3f * density);
        themeResolved = true;
    }

    public void setGridMode(boolean gridMode) {
        if (this.isGridMode != gridMode) {
            this.isGridMode = gridMode;
            notifyDataSetChanged();
        }
    }

    public boolean isGridMode() {
        return isGridMode;
    }

    /**
     * Appends an additional page of items using {@link #notifyItemRangeInserted(int, int)} so
     * infinite local pagination never flashes or rebinds already-visible cards.
     */
    public void appendItems(List<IptvModels.Item> moreItems) {
        if (moreItems == null || moreItems.isEmpty()) return;
        List<IptvModels.Item> toAdd = new ArrayList<>(moreItems.size());
        String query = activeFilterQuery;
        for (IptvModels.Item item : moreItems) {
            if (item == null) continue;
            allItems.add(item);
            if (query.isEmpty() || matchesQuery(item, query)) {
                toAdd.add(item);
            }
        }
        if (!toAdd.isEmpty()) {
            int startPos = displayedItems.size();
            displayedItems.addAll(toAdd);
            notifyItemRangeInserted(startPos, toAdd.size());
        }
    }

    public void updateData(List<IptvModels.Item> newItems) {
        List<IptvModels.Item> incoming = new ArrayList<>(newItems != null ? newItems.size() : 0);
        if (newItems != null) {
            for (IptvModels.Item it : newItems) {
                if (it != null) incoming.add(it);
            }
        }

        activeFilterQuery = "";
        this.allItems.clear();
        this.allItems.addAll(incoming);

        int oldSize = this.displayedItems.size();
        int newSize = incoming.size();
        boolean useDiff = oldSize > 0 && newSize > 0
                && oldSize <= DIFF_MAX_SIZE && newSize <= DIFF_MAX_SIZE;

        if (useDiff) {
            final List<IptvModels.Item> oldSnapshot = new ArrayList<>(this.displayedItems);
            boolean detectMoves = oldSize <= DIFF_DETECT_MOVES_MAX_SIZE
                    && newSize <= DIFF_DETECT_MOVES_MAX_SIZE;
            DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override
                public int getOldListSize() {
                    return oldSnapshot.size();
                }

                @Override
                public int getNewListSize() {
                    return incoming.size();
                }

                @Override
                public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                    return areItemsSame(oldSnapshot.get(oldItemPosition), incoming.get(newItemPosition));
                }

                @Override
                public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                    return areContentsSame(oldSnapshot.get(oldItemPosition), incoming.get(newItemPosition));
                }
            }, detectMoves);
            this.displayedItems.clear();
            this.displayedItems.addAll(incoming);
            diff.dispatchUpdatesTo(this);
        } else {
            this.displayedItems.clear();
            this.displayedItems.addAll(incoming);
            notifyDataSetChanged();
        }
    }

    public void filter(String query) {
        displayedItems.clear();
        if (query == null || query.trim().isEmpty()) {
            activeFilterQuery = "";
            displayedItems.addAll(allItems);
        } else {
            String lower = query.toLowerCase(Locale.getDefault()).trim();
            activeFilterQuery = lower;
            for (IptvModels.Item item : allItems) {
                if (matchesQuery(item, lower)) {
                    displayedItems.add(item);
                }
            }
        }
        notifyDataSetChanged();
    }

    private static boolean matchesQuery(IptvModels.Item item, String lowerQuery) {
        return item != null && item.name != null
                && item.name.toLowerCase(Locale.getDefault()).contains(lowerQuery);
    }

    private static boolean areItemsSame(IptvModels.Item a, IptvModels.Item b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (!safeEquals(a.type, b.type)) return false;
        boolean aHasId = a.id != null && !a.id.isEmpty();
        boolean bHasId = b.id != null && !b.id.isEmpty();
        if (aHasId && bHasId) {
            if (!a.id.equals(b.id)) return false;
            if (a.streamUrl != null && !a.streamUrl.isEmpty()
                    && b.streamUrl != null && !b.streamUrl.isEmpty()) {
                return a.streamUrl.equals(b.streamUrl);
            }
            return safeEquals(a.name, b.name);
        }
        if (a.streamUrl != null && !a.streamUrl.isEmpty()
                && b.streamUrl != null && !b.streamUrl.isEmpty()) {
            return a.streamUrl.equals(b.streamUrl);
        }
        return safeEquals(a.name, b.name) && a.num == b.num;
    }

    private static boolean areContentsSame(IptvModels.Item a, IptvModels.Item b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.num == b.num
                && a.tvArchive == b.tvArchive
                && a.tvArchiveDuration == b.tvArchiveDuration
                && safeEquals(a.id, b.id)
                && safeEquals(a.name, b.name)
                && safeEquals(a.type, b.type)
                && safeEquals(a.iconUrl, b.iconUrl)
                && safeEquals(a.streamUrl, b.streamUrl)
                && safeEquals(a.year, b.year)
                && safeEquals(a.rating, b.rating)
                && safeEquals(a.epgChannelId, b.epgChannelId);
    }

    private static boolean safeEquals(@Nullable String a, @Nullable String b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.equals(b);
    }

    @Override
    public int getItemViewType(int position) {
        return isGridMode ? VIEW_TYPE_GRID : VIEW_TYPE_LIST;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context ctx = parent.getContext();
        ensureThemeCache(ctx);
        if (viewType == VIEW_TYPE_GRID) {
            View v = LayoutInflater.from(ctx).inflate(R.layout.item_iptv_poster, parent, false);
            return new PosterViewHolder(v);
        } else {
            View v = LayoutInflater.from(ctx).inflate(R.layout.item_iptv_item, parent, false);
            return new ListViewHolder(v);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder rawHolder, int position,
                                 @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_BADGES)) {
            IptvModels.Item item = displayedItems.get(position);
            Context ctx = rawHolder.itemView.getContext();
            ensureThemeCache(ctx);
            if (!badgesInitialized) loadUserBadgesInternal(ctx);
            boolean isLive = "live".equalsIgnoreCase(item.type);
            IptvTitleFormatter.DisplayInfo info = isLive ? null : formatCached(item);
            if (rawHolder instanceof PosterViewHolder) {
                bindPosterUserBadges((PosterViewHolder) rawHolder, item, info, isLive);
            } else if (rawHolder instanceof ListViewHolder) {
                bindListUserBadges((ListViewHolder) rawHolder, item, info, isLive);
            }
            return;
        }
        onBindViewHolder(rawHolder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder rawHolder, int position) {
        IptvModels.Item item = displayedItems.get(position);
        Context ctx = rawHolder.itemView.getContext();
        ensureThemeCache(ctx);
        if (!badgesInitialized) {
            loadUserBadgesInternal(ctx);
        }

        final boolean isLive = "live".equalsIgnoreCase(item.type);
        final boolean isSeries = "series".equalsIgnoreCase(item.type);

        int placeholderRes = R.drawable.ic_tv;
        if ("vod".equalsIgnoreCase(item.type) || "movie".equalsIgnoreCase(item.type)) {
            placeholderRes = R.drawable.ic_movie;
        } else if (isSeries) {
            placeholderRes = R.drawable.ic_series;
        }

        IptvTitleFormatter.DisplayInfo info = isLive ? null : formatCached(item);

        if (rawHolder instanceof PosterViewHolder) {
            PosterViewHolder holder = (PosterViewHolder) rawHolder;

            if (isLive) {
                holder.tvTitle.setText(item.name != null ? item.name : "");
                String rating = IptvTitleFormatter.formatRating(item.rating);
                if (!rating.isEmpty()) {
                    holder.tvRating.setText("★ " + rating);
                    holder.tvRating.setVisibility(View.VISIBLE);
                } else {
                    holder.tvRating.setVisibility(View.GONE);
                }
                if (holder.tvTagBadge != null) {
                    holder.tvTagBadge.setVisibility(View.GONE);
                }
                String yr = item.year != null ? item.year.trim() : "";
                if (!yr.isEmpty()) {
                    holder.tvYear.setText(yr);
                    holder.tvYear.setVisibility(View.VISIBLE);
                } else {
                    holder.tvYear.setVisibility(View.GONE);
                }
            } else {
                holder.tvTitle.setText(info.cleanTitle);

                if (!info.formattedRating.isEmpty()) {
                    holder.tvRating.setText("★ " + info.formattedRating);
                    holder.tvRating.setVisibility(View.VISIBLE);
                } else {
                    holder.tvRating.setVisibility(View.GONE);
                }

                if (holder.tvTagBadge != null) {
                    if (!info.tagBadge.isEmpty()) {
                        holder.tvTagBadge.setText(info.tagBadge);
                        holder.tvTagBadge.setVisibility(View.VISIBLE);
                    } else {
                        holder.tvTagBadge.setVisibility(View.GONE);
                    }
                }

                if (!info.year.isEmpty()) {
                    holder.tvYear.setText(info.year);
                    holder.tvYear.setVisibility(View.VISIBLE);
                } else {
                    holder.tvYear.setVisibility(View.GONE);
                }
            }

            IptvImageLoader.getInstance().load(holder.ivPoster, item.iconUrl, placeholderRes);
            bindPosterUserBadges(holder, item, info, isLive);

            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onItemClick(item);
            });

            holder.itemView.setOnLongClickListener(v -> {
                if (longClickListener != null) {
                    return longClickListener.onItemLongClick(item);
                }
                return false;
            });

        } else if (rawHolder instanceof ListViewHolder) {
            ListViewHolder holder = (ListViewHolder) rawHolder;

            // Keep live channel names verbatim; format VOD & series titles cleanly
            holder.tvTitle.setText(isLive ? (item.name != null ? item.name : "") : info.cleanTitle);

            if (isSeries) {
                holder.ivActionArrow.setImageResource(R.drawable.ic_iptv_chevron);
                if (!info.year.isEmpty()) {
                    holder.tvSubtitle.setText(info.year);
                    holder.tvSubtitle.setVisibility(View.VISIBLE);
                } else {
                    holder.tvSubtitle.setVisibility(View.GONE);
                }
            } else {
                holder.ivActionArrow.setImageResource(R.drawable.ic_play);
                if (item.num > 0 && isLive) {
                    holder.tvSubtitle.setText(String.format(Locale.US, "#%d", item.num));
                    holder.tvSubtitle.setVisibility(View.VISIBLE);
                } else if (info != null && !info.year.isEmpty()) {
                    holder.tvSubtitle.setText(info.year);
                    holder.tvSubtitle.setVisibility(View.VISIBLE);
                } else if (item.year != null && !item.year.trim().isEmpty()) {
                    holder.tvSubtitle.setText(item.year.trim());
                    holder.tvSubtitle.setVisibility(View.VISIBLE);
                } else {
                    holder.tvSubtitle.setVisibility(View.GONE);
                }
            }

            if (holder.tvRating != null) {
                if (!isLive && info != null && !info.formattedRating.isEmpty()) {
                    holder.tvRating.setText("★ " + info.formattedRating);
                    holder.tvRating.setVisibility(View.VISIBLE);
                } else {
                    holder.tvRating.setVisibility(View.GONE);
                }
            }

            if (holder.tvTagBadge != null) {
                if (!isLive && info != null && !info.tagBadge.isEmpty()) {
                    holder.tvTagBadge.setText(info.tagBadge);
                    holder.tvTagBadge.setVisibility(View.VISIBLE);
                } else {
                    holder.tvTagBadge.setVisibility(View.GONE);
                }
            }

            if (isLive) {
                boolean hasEpg = item.epgChannelId != null && !item.epgChannelId.trim().isEmpty();
                if (holder.tvEpgBadge != null) {
                    holder.tvEpgBadge.setVisibility(hasEpg ? View.VISIBLE : View.GONE);
                }
                if (holder.tvCatchupBadge != null) {
                    if (item.hasCatchUp()) {
                        holder.tvCatchupBadge.setText(ctx.getString(R.string.epg_catchup_badge, item.tvArchiveDuration));
                        holder.tvCatchupBadge.setVisibility(View.VISIBLE);
                    } else {
                        holder.tvCatchupBadge.setVisibility(View.GONE);
                    }
                }
            } else {
                if (holder.tvEpgBadge != null) holder.tvEpgBadge.setVisibility(View.GONE);
                if (holder.tvCatchupBadge != null) holder.tvCatchupBadge.setVisibility(View.GONE);
            }

            // Placeholder uses themed tint + generous padding; real channel logos render crisp & un-tinted.
            holder.ivIcon.setPadding(padPlaceholderPx, padPlaceholderPx, padPlaceholderPx, padPlaceholderPx);
            ImageViewCompat.setImageTintList(holder.ivIcon, accentColorList);
            IptvImageLoader.getInstance().load(holder.ivIcon, item.iconUrl, placeholderRes, (bmp, fromMem) -> {
                holder.ivIcon.setPadding(padLogoPx, padLogoPx, padLogoPx, padLogoPx);
                ImageViewCompat.setImageTintList(holder.ivIcon, null);
            });

            bindListUserBadges(holder, item, info, isLive);

            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onItemClick(item);
            });

            holder.itemView.setOnLongClickListener(v -> {
                if (longClickListener != null) {
                    return longClickListener.onItemLongClick(item);
                }
                return false;
            });
        }
    }

    private void bindPosterUserBadges(PosterViewHolder holder, IptvModels.Item item,
                                      @Nullable IptvTitleFormatter.DisplayInfo info, boolean isLive) {
        if (holder.tvArabicBadge != null) {
            if (!isLive && info != null && !info.arabicBadge.isEmpty()) {
                holder.tvArabicBadge.setText(info.arabicBadge);
                holder.tvArabicBadge.setVisibility(View.VISIBLE);
            } else {
                holder.tvArabicBadge.setVisibility(View.GONE);
            }
        }

        boolean isFav = isItemFavorite(item);
        if (isFav) {
            holder.btnFavorite.setImageResource(R.drawable.ic_star_filled);
            holder.btnFavorite.setColorFilter(accentColor);
            holder.btnFavorite.setVisibility(View.VISIBLE);
        } else {
            holder.btnFavorite.setVisibility(View.GONE);
        }

        int pct = isLive ? -1 : resolveWatchProgress(item, info);
        boolean watched = pct >= 90;
        if (holder.tvWatchedBadge != null) {
            holder.tvWatchedBadge.setVisibility(watched ? View.VISIBLE : View.GONE);
        }
        if (holder.layoutPosterMeta != null) {
            boolean showMeta = holder.tvYear.getVisibility() == View.VISIBLE || watched;
            holder.layoutPosterMeta.setVisibility(showMeta ? View.VISIBLE : View.GONE);
        }
        if (holder.pbWatchProgress != null) {
            if (pct >= 5 && pct < 90) {
                holder.pbWatchProgress.setProgress(pct);
                holder.pbWatchProgress.setVisibility(View.VISIBLE);
            } else {
                holder.pbWatchProgress.setVisibility(View.GONE);
            }
        }
    }

    private void bindListUserBadges(ListViewHolder holder, IptvModels.Item item,
                                    @Nullable IptvTitleFormatter.DisplayInfo info, boolean isLive) {
        if (holder.tvArabicBadge != null) {
            if (!isLive && info != null && !info.arabicBadge.isEmpty()) {
                holder.tvArabicBadge.setText(info.arabicBadge);
                holder.tvArabicBadge.setVisibility(View.VISIBLE);
            } else {
                holder.tvArabicBadge.setVisibility(View.GONE);
            }
        }
        int pct = isLive ? -1 : resolveWatchProgress(item, info);
        boolean watched = pct >= 90;
        if (holder.tvWatchedBadge != null) {
            holder.tvWatchedBadge.setVisibility(watched ? View.VISIBLE : View.GONE);
        }
        if (holder.pbWatchProgress != null) {
            if (pct >= 5 && pct < 90) {
                holder.pbWatchProgress.setProgress(pct);
                holder.pbWatchProgress.setVisibility(View.VISIBLE);
            } else {
                holder.pbWatchProgress.setVisibility(View.GONE);
            }
        }
        if (holder.layoutMetaRow != null) {
            boolean anyMeta = holder.tvSubtitle.getVisibility() == View.VISIBLE
                    || (holder.tvRating != null && holder.tvRating.getVisibility() == View.VISIBLE)
                    || (holder.tvArabicBadge != null && holder.tvArabicBadge.getVisibility() == View.VISIBLE)
                    || (holder.tvTagBadge != null && holder.tvTagBadge.getVisibility() == View.VISIBLE)
                    || (holder.tvWatchedBadge != null && holder.tvWatchedBadge.getVisibility() == View.VISIBLE)
                    || (holder.tvEpgBadge != null && holder.tvEpgBadge.getVisibility() == View.VISIBLE)
                    || (holder.tvCatchupBadge != null && holder.tvCatchupBadge.getVisibility() == View.VISIBLE);
            holder.layoutMetaRow.setVisibility(anyMeta ? View.VISIBLE : View.GONE);
        }

        boolean hasStreamUrl = item.streamUrl != null && !item.streamUrl.trim().isEmpty()
                && !"series".equalsIgnoreCase(item.type);
        if (hasStreamUrl) {
            holder.btnFavorite.setVisibility(View.VISIBLE);
            boolean isFav = isItemFavorite(item);
            holder.btnFavorite.setImageResource(isFav ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
            holder.btnFavorite.setColorFilter(isFav ? accentColor : dimColor);

            final String trimmedUrl = item.streamUrl.trim();
            final String itemCkey = (item.type != null ? item.type : "") + "_" + (item.id != null ? item.id.trim() : "");
            holder.btnFavorite.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                Context c = holder.itemView.getContext();
                IptvStore iptvStore = new IptvStore(c);
                boolean nowFav = iptvStore.isFavorite(trimmedUrl);
                if (nowFav) {
                    String ck = iptvStore.getFavoriteCkey(trimmedUrl);
                    iptvStore.removeFavorite(trimmedUrl);
                    favoriteUrls.remove(trimmedUrl);
                    favoriteCkeys.remove(itemCkey);
                    favoriteCkeys.remove(itemCkey.toLowerCase(Locale.ROOT));
                    if (ck != null && !ck.isEmpty()) {
                        favoriteCkeys.remove(ck);
                        favoriteCkeys.remove(ck.toLowerCase(Locale.ROOT));
                        new SyncManager(c).pushFav(ck, null, true);
                    }
                    holder.btnFavorite.setImageResource(R.drawable.ic_star_outline);
                    holder.btnFavorite.setColorFilter(dimColor);
                } else {
                    IptvStore.addFavoriteResolved(c, item.name, trimmedUrl, itemCkey, item.iconUrl);
                    favoriteUrls.add(trimmedUrl);
                    favoriteCkeys.add(itemCkey);
                    favoriteCkeys.add(itemCkey.toLowerCase(Locale.ROOT));
                    new SyncManager(c).pushFav(itemCkey, item.name, false);
                    holder.btnFavorite.setImageResource(R.drawable.ic_star_filled);
                    holder.btnFavorite.setColorFilter(accentColor);
                }
            });
        } else {
            holder.btnFavorite.setVisibility(View.GONE);
            holder.btnFavorite.setOnClickListener(null);
        }
    }

    private boolean isItemFavorite(IptvModels.Item item) {
        if (item == null) return false;
        if ("series".equalsIgnoreCase(item.type)) {
            return item.id != null && !item.id.trim().isEmpty()
                    && favoriteSeriesIds.contains(item.id.trim());
        }
        if (item.streamUrl != null && !item.streamUrl.trim().isEmpty()
                && favoriteUrls.contains(item.streamUrl.trim())) {
            return true;
        }
        if (item.id != null && !item.id.trim().isEmpty() && item.type != null) {
            String keyLower = item.type.toLowerCase(Locale.ROOT) + "_" + item.id.trim();
            if (favoriteCkeys.contains(keyLower)) {
                return true;
            }
        }
        return false;
    }

    private int resolveWatchProgress(IptvModels.Item item, @Nullable IptvTitleFormatter.DisplayInfo info) {
        if (item == null || watchProgressPct.isEmpty()) return -1;
        if (item.streamUrl != null && !item.streamUrl.trim().isEmpty()) {
            Integer pct = watchProgressPct.get(item.streamUrl.trim());
            if (pct != null) return pct;
        }
        if (item.id != null && !item.id.trim().isEmpty() && item.type != null) {
            String cleanId = item.id.trim();
            String typeLower = item.type.toLowerCase(Locale.ROOT);
            Integer pct = watchProgressPct.get("iptv:" + typeLower + ":" + cleanId);
            if (pct != null) return pct;
            if ("movie".equals(typeLower)) {
                pct = watchProgressPct.get("iptv:vod:" + cleanId);
                if (pct != null) return pct;
            }
        }
        if (hasSeriesProgress && "series".equalsIgnoreCase(item.type)) {
            if (item.name != null && !item.name.trim().isEmpty()) {
                Integer pct = watchProgressPct.get("series:" + item.name.trim().toLowerCase(Locale.ROOT));
                if (pct != null) return pct;
            }
            if (info != null && !info.cleanTitle.isEmpty()) {
                Integer pct = watchProgressPct.get("series_clean:" + info.cleanTitle.toLowerCase(Locale.ROOT));
                if (pct != null) return pct;
            }
        }
        return -1;
    }

    private IptvTitleFormatter.DisplayInfo formatCached(IptvModels.Item item) {
        String rawName = item.name != null ? item.name : "";
        String rawYear = item.year != null ? item.year : "";
        String rawRating = item.rating != null ? item.rating : "";
        String catBadge = "";
        if (item.categoryId != null && !categoryArabicBadges.isEmpty()) {
            String found = categoryArabicBadges.get(item.categoryId.trim());
            if (found != null) catBadge = found;
        }
        String cacheKey = rawName + '\0' + rawYear + '\0' + rawRating + '\0' + catBadge;
        IptvTitleFormatter.DisplayInfo cached = displayCache.get(cacheKey);
        if (cached != null) return cached;
        IptvTitleFormatter.DisplayInfo formatted =
                IptvTitleFormatter.formatWithCategoryBadge(rawName, rawYear, rawRating, catBadge);
        displayCache.put(cacheKey, formatted);
        return formatted;
    }

    @Override
    public int getItemCount() {
        return displayedItems.size();
    }

    static class ListViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvTitle;
        final View layoutMetaRow;
        final TextView tvSubtitle;
        final TextView tvRating;
        final TextView tvArabicBadge;
        final TextView tvTagBadge;
        final TextView tvWatchedBadge;
        final TextView tvEpgBadge;
        final TextView tvCatchupBadge;
        final ImageButton btnFavorite;
        final ImageView ivActionArrow;
        final ProgressBar pbWatchProgress;

        ListViewHolder(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.iv_icon);
            tvTitle = itemView.findViewById(R.id.tv_title);
            layoutMetaRow = itemView.findViewById(R.id.layout_meta_row);
            tvSubtitle = itemView.findViewById(R.id.tv_subtitle);
            tvRating = itemView.findViewById(R.id.tv_rating);
            tvArabicBadge = itemView.findViewById(R.id.tv_arabic_badge);
            tvTagBadge = itemView.findViewById(R.id.tv_tag_badge);
            tvWatchedBadge = itemView.findViewById(R.id.tv_watched_badge);
            tvEpgBadge = itemView.findViewById(R.id.tv_epg_badge);
            tvCatchupBadge = itemView.findViewById(R.id.tv_catchup_badge);
            btnFavorite = itemView.findViewById(R.id.btn_favorite);
            ivActionArrow = itemView.findViewById(R.id.iv_action_arrow);
            pbWatchProgress = itemView.findViewById(R.id.pb_watch_progress);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.attachSpringTouch(btnFavorite);
            UiPolish.enableTabularNums(tvSubtitle, tvRating, tvCatchupBadge);
        }
    }

    static class PosterViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivPoster;
        final TextView tvTitle;
        final TextView tvRating;
        final TextView tvArabicBadge;
        final TextView tvTagBadge;
        final View layoutPosterMeta;
        final TextView tvYear;
        final TextView tvWatchedBadge;
        final ImageButton btnFavorite;
        final ProgressBar pbWatchProgress;

        PosterViewHolder(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.iv_poster);
            tvTitle = itemView.findViewById(R.id.tv_title);
            tvRating = itemView.findViewById(R.id.tv_rating);
            tvArabicBadge = itemView.findViewById(R.id.tv_arabic_badge);
            tvTagBadge = itemView.findViewById(R.id.tv_tag_badge);
            layoutPosterMeta = itemView.findViewById(R.id.layout_poster_meta);
            tvYear = itemView.findViewById(R.id.tv_year);
            tvWatchedBadge = itemView.findViewById(R.id.tv_watched_badge);
            btnFavorite = itemView.findViewById(R.id.btn_favorite);
            pbWatchProgress = itemView.findViewById(R.id.pb_watch_progress);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.enableTabularNums(tvRating, tvYear);
        }
    }
}
