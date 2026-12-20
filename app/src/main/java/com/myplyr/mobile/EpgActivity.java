package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.EpgActions;
import com.myplyr.mobile.compose.EpgChannelUi;
import com.myplyr.mobile.compose.EpgComposeController;
import com.myplyr.mobile.compose.EpgComposeHost;
import com.myplyr.mobile.compose.EpgScheduleEntryUi;
import com.myplyr.mobile.compose.EpgScheduleSheetData;
import com.myplyr.mobile.compose.EpgUiState;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import kotlin.Pair;
import com.myplyr.mobile.i18n.T;

/**
 * شاشة دليل البرامج (EPG) — مستضافة الآن عبر Jetpack Compose + Material 3.
 */
public class EpgActivity extends AppCompatActivity {

    private static final String TAG = "EpgActivity";

    private static final long TICK_MS = 30_000L;
    private static final long STALE_MS = 6L * 60L * 60L * 1000L;
    private static final int SCHEDULE_COUNT = 14;
    private static final String PREFS_EPG_META = "myplyr_epg_meta";
    private static final String PREF_EPG_URL = "last_epg_url";

    private SettingsStore settingsStore;
    private EpgStore epgStore;
    private IptvApiClient api;
    private EpgComposeController composeController;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tickRunnable = this::onTick;
    private final ExecutorService uiWorkExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-epg-ui");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong uiRefreshSeq = new AtomicLong(0L);
    private static final ThreadLocal<SimpleDateFormat> TIME_FMT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("HH:mm", Locale.US));

    private long subId = -1L;
    private String server = "";
    private String workingServer = "";
    private String username = "";
    private String password = "";
    private String subName = "";
    private boolean isM3uSub = false;
    private String m3uUrl = "";
    private boolean autoDetectAttempted = false;
    private List<String> mirrors = new ArrayList<>();

    private boolean subscriptionReady = false;
    private boolean onlyWithEpg = false;
    private String query = "";
    private boolean isLoading = false;
    private String loadingMessage = "";
    private String customEmptyMessage = null;
    private String statusText = "";

    private volatile List<Channel> channels = Collections.emptyList();
    private volatile Map<String, Channel> channelById = Collections.emptyMap();
    private volatile Set<String> epgChannelIds = Collections.emptySet();
    private volatile Map<String, List<EpgParser.Program>> pastByChannel = Collections.emptyMap();

    private List<Pair<JSONObject, String>> subscriptionPickerChoices = null;
    private Channel activeScheduleChannel = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        try {
            setTheme(settingsStore.getThemeResId());
        } catch (Throwable t) {
            Log.w(TAG, "تعذّر تطبيق الثيم، نكمل بالافتراضي", t);
        }
        super.onCreate(savedInstanceState);

        epgStore = EpgStore.get(this);
        api = new IptvApiClient();

        composeController = EpgComposeHost.attach(
                this,
                buildInitialUiState(),
                createActions()
        );

        resolveSubscription();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tickRunnable);
        handler.postDelayed(tickRunnable, TICK_MS);
        refreshUiAsync(subscriptionReady);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tickRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tickRunnable);
        uiWorkExecutor.shutdownNow();
    }

    private EpgUiState buildInitialUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return new EpgUiState(
                themeId,
                subName,
                statusText,
                query,
                onlyWithEpg,
                isLoading,
                loadingMessage,
                customEmptyMessage,
                subscriptionReady,
                Collections.emptyList(),
                subscriptionPickerChoices,
                null
        );
    }

    private EpgUiState buildUiState(
            long seq,
            String themeId,
            String subNameSnap,
            String querySnap,
            boolean onlyWithEpgSnap,
            boolean isLoadingSnap,
            String loadingMessageSnap,
            String customEmptyMessageSnap,
            boolean subscriptionReadySnap,
            List<Pair<JSONObject, String>> pickerChoicesSnap,
            Channel activeScheduleChannelSnap,
            List<Channel> channelsSnap,
            Set<String> epgIdsSnap,
            Map<String, List<EpgParser.Program>> pastSnap,
            String statusTextSnap
    ) {
        long now = System.currentTimeMillis();
        String q = querySnap.trim().toLowerCase(Locale.ROOT);
        List<EpgChannelUi> filteredUi = new ArrayList<>();

        for (int i = 0; i < channelsSnap.size(); i++) {
            if ((i & 0xFF) == 0 && (isGone() || uiRefreshSeq.get() != seq)) {
                return null;
            }
            Channel ch = channelsSnap.get(i);
            if (onlyWithEpgSnap && !epgIdsSnap.contains(ch.id)) continue;
            if (!q.isEmpty() && !ch.name.toLowerCase(Locale.ROOT).contains(q)) continue;

            List<EpgParser.Program> nowList = nowFor(ch, now);
            EpgParser.Program cur = nowList.isEmpty() ? null : nowList.get(0);
            List<EpgParser.Program> nxList = nextFor(ch, now, 1);
            EpgParser.Program next = nxList.isEmpty() ? null : nxList.get(0);

            String catchUpBadge = ch.hasCatchUp() ? getString(R.string.epg_catchup_badge, ch.tvArchiveDuration) : null;

            String nowTitle = null;
            String nowMeta = null;
            int progressPct = 0;
            String nowDesc = null;
            String nextLine = null;
            boolean hasNextProgram = false;
            boolean isReminderSet = false;
            String noEpgHint = null;
            boolean noEpgHighlight = false;

            if (cur == null && next == null) {
                if (ch.hasCatchUp() && hasPastFor(ch, now, pastSnap)) {
                    noEpgHint = getString(R.string.epg_catchup_channel_hint, ch.tvArchiveDuration);
                    noEpgHighlight = true;
                } else {
                    noEpgHint = getString(R.string.ui_epg_programs_channel);
                }
            } else {
                if (cur != null) {
                    nowTitle = T.tr("يُبثّ الآن: ", "Now playing: ") + safe(cur.title);
                    long left = Math.max(0L, cur.endMs - now);
                    String leftTxt = left >= 60000L ? (T.tr("متبقٍ ", "Left ") + (left / 60000L) + T.tr(" د", "m")) : T.tr("ينتهي الآن", "Ending now");
                    nowMeta = fmtTime(cur.startMs) + " - " + fmtTime(cur.endMs) + " • " + leftTxt;
                    long total = Math.max(1L, cur.endMs - cur.startMs);
                    progressPct = (int) Math.max(0L, Math.min(100L, (now - cur.startMs) * 100L / total));
                    String d = safe(cur.description);
                    if (d.isEmpty() && !safe(cur.subTitle).isEmpty()) d = safe(cur.subTitle);
                    nowDesc = d;
                } else {
                    nowTitle = getString(R.string.ui_epg_no_current_program);
                }

                if (next != null) {
                    long mins = Math.max(1L, (next.startMs - now) / 60000L);
                    nextLine = T.tr("التالي: ", "Next: ") + safe(next.title) + " • " + fmtTime(next.startMs) + T.tr(" (بعد ", " (in ") + mins + T.tr(" د)", "m)");
                    hasNextProgram = true;
                    isReminderSet = EpgReminder.isSet(this, ch.id, next.startMs);
                } else {
                    nextLine = getString(R.string.ui_epg_no_next_program);
                }
            }

            filteredUi.add(new EpgChannelUi(
                    ch.id,
                    ch.name,
                    catchUpBadge,
                    nowTitle,
                    nowMeta,
                    progressPct,
                    nowDesc,
                    nextLine,
                    hasNextProgram,
                    isReminderSet,
                    noEpgHint,
                    noEpgHighlight
            ));
        }

        String resolvedEmpty = null;
        if (filteredUi.isEmpty() && !isLoadingSnap) {
            if (channelsSnap.isEmpty()) {
                resolvedEmpty = customEmptyMessageSnap != null ? customEmptyMessageSnap : T.tr("لا نتائج مطابقة.", "No matching results.");
            } else if (onlyWithEpgSnap) {
                resolvedEmpty = T.tr("لا توجد قنوات عليها دليل برامج.\nاضغط «تحديث الدليل» أو أعد المحاولة لاحقًا.", "No channels have a program guide.\nTap “Refresh guide” or try again later.");
            } else {
                resolvedEmpty = T.tr("لا نتائج مطابقة للبحث.", "No results match your search.");
            }
        }

        EpgScheduleSheetData scheduleSheet = null;
        if (activeScheduleChannelSnap != null) {
            scheduleSheet = buildScheduleSheetData(activeScheduleChannelSnap, now);
        }

        return new EpgUiState(
                themeId,
                subNameSnap,
                statusTextSnap,
                querySnap,
                onlyWithEpgSnap,
                isLoadingSnap,
                loadingMessageSnap,
                resolvedEmpty,
                subscriptionReadySnap,
                filteredUi,
                pickerChoicesSnap,
                scheduleSheet
        );
    }

    private void refreshUi() {
        refreshUiAsync(false);
    }

    private void refreshUiAsync(final boolean rebuildIndexFirst) {
        if (composeController == null || isGone()) return;
        final long seq = uiRefreshSeq.incrementAndGet();
        final String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        final String subNameSnap = subName;
        final String querySnap = query;
        final boolean onlyWithEpgSnap = onlyWithEpg;
        final boolean isLoadingSnap = isLoading;
        final String loadingMessageSnap = loadingMessage;
        final String customEmptyMessageSnap = customEmptyMessage;
        final boolean subscriptionReadySnap = subscriptionReady;
        final List<Pair<JSONObject, String>> pickerChoicesSnap = subscriptionPickerChoices;
        final Channel activeScheduleChannelSnap = activeScheduleChannel;
        final List<Channel> channelsSnap = channels;

        if (channelsSnap.isEmpty()) {
            composeController.updateState(buildInitialUiState());
            return;
        }

        try {
            uiWorkExecutor.execute(() -> {
                if (isGone() || uiRefreshSeq.get() != seq) return;
                if (rebuildIndexFirst) {
                    rebuildEpgIndexSync(channelsSnap);
                }
                if (isGone() || uiRefreshSeq.get() != seq) return;
                Set<String> epgIdsSnap = epgChannelIds;
                Map<String, List<EpgParser.Program>> pastSnap = pastByChannel;
                String computedStatus = computeStatusText(channelsSnap, epgIdsSnap);
                if (isGone() || uiRefreshSeq.get() != seq) return;
                EpgUiState uiState = buildUiState(
                        seq,
                        themeId,
                        subNameSnap,
                        querySnap,
                        onlyWithEpgSnap,
                        isLoadingSnap,
                        loadingMessageSnap,
                        customEmptyMessageSnap,
                        subscriptionReadySnap,
                        pickerChoicesSnap,
                        activeScheduleChannelSnap,
                        channelsSnap,
                        epgIdsSnap,
                        pastSnap,
                        computedStatus
                );
                if (uiState == null || isGone() || uiRefreshSeq.get() != seq) return;
                handler.post(() -> {
                    if (!isGone() && composeController != null && uiRefreshSeq.get() == seq) {
                        statusText = computedStatus;
                        composeController.updateState(uiState);
                    }
                });
            });
        } catch (Throwable t) {
            Log.w(TAG, "refreshUiAsync failed: " + t.getMessage());
        }
    }

    private EpgActions createActions() {
        return new EpgActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onQueryChange(@NonNull String q) {
                query = q;
                refreshUi();
            }

            @Override
            public void onFilterChange(boolean onlyEpg) {
                onlyWithEpg = onlyEpg;
                updateStatus();
                refreshUi();
            }

            @Override
            public void onRefreshEpg() {
                if (!subscriptionReady) {
                    toast(T.tr("لا يوجد اشتراك محمّل", "No subscription loaded"));
                    return;
                }
                maybeLoadEpg(true);
            }

            @NonNull
            @Override
            public List<String> onOpenReminders() {
                List<EpgReminder.Reminder> list = EpgReminder.pending(EpgActivity.this);
                List<String> lines = new ArrayList<>();
                int max = Math.min(list.size(), 20);
                for (int i = 0; i < max; i++) {
                    EpgReminder.Reminder r = list.get(i);
                    String line = "• " + fmtTime(r.startMs) + " — " + safe(r.title)
                            + (!safe(r.channelName).isEmpty() ? " (" + safe(r.channelName) + ")" : "");
                    lines.add(line);
                }
                if (list.size() > max) {
                    lines.add(T.tr("… و", "… and ") + (list.size() - max) + T.tr(" تذكيرًا آخر", " more reminders"));
                }
                return lines;
            }

            @Override
            public void onCancelAllReminders() {
                int n = EpgReminder.cancelAll(EpgActivity.this);
                toast(T.tr("أُلغي ", "Canceled ") + n + T.tr(" تذكير", " reminders"));
                updateStatus();
                refreshUi();
            }

            @Override
            public void onConfirmClearEpg() {
                try {
                    epgStore.clear();
                    getSharedPreferences(PREFS_EPG_META, MODE_PRIVATE).edit().remove(PREF_EPG_URL).apply();
                } catch (Throwable t) {
                    Log.w(TAG, "clear failed", t);
                }
                epgChannelIds = Collections.emptySet();
                pastByChannel = Collections.emptyMap();
                updateStatus();
                refreshUiAsync(true);
                toast(T.tr("تم تفريغ الدليل", "Guide cleared"));
            }

            @Override
            public void onChannelClick(@NonNull String channelId) {
                Channel ch = findChannelById(channelId);
                if (ch == null) return;
                EpgScheduleSheetData data = buildScheduleSheetData(ch, System.currentTimeMillis());
                if (data == null || data.getEntries().isEmpty()) {
                    toast(T.tr("لا يوجد دليل برامج لهذه القناة", "No program guide for this channel"));
                    return;
                }
                activeScheduleChannel = ch;
                refreshUi();
            }

            @Override
            public void onReminderToggle(@NonNull String channelId) {
                Channel ch = findChannelById(channelId);
                if (ch != null) {
                    onReminderClick(ch);
                }
            }

            @Override
            public void onPlayChannel(@NonNull String channelId) {
                activeScheduleChannel = null;
                refreshUi();
                Channel ch = findChannelById(channelId);
                if (ch != null) {
                    playChannel(ch);
                }
            }

            @Override
            public void onScheduleRowClick(@NonNull String channelId, @NonNull EpgScheduleEntryUi entry) {
                Channel ch = findChannelById(channelId);
                if (ch == null) return;
                EpgParser.Program p = entry.getProgram();
                if (entry.isCatchUpPlayable()) {
                    activeScheduleChannel = null;
                    refreshUi();
                    playCatchUp(ch, p);
                    return;
                }
                if (entry.isPast()) {
                    toast(getString(R.string.epg_catchup_unavailable_toast));
                    return;
                }
                if (!entry.isFuture()) {
                    toast(T.tr("البرنامج بدأ بالفعل — اختر برنامجًا قادمًا", "The program has already started — pick an upcoming one"));
                    return;
                }
                if (EpgReminder.isSet(EpgActivity.this, ch.id, p.startMs)) {
                    EpgReminder.cancel(EpgActivity.this, ch.id, p.startMs);
                    toast(T.tr("أُلغي التذكير", "Reminder canceled"));
                } else {
                    boolean ok = EpgReminder.set(EpgActivity.this, ch.id, ch.name, p.title,
                            p.startMs, p.endMs, ch.streamUrl);
                    toast(ok ? T.tr("سنذكّرك قبل 5 دقائق من بداية البرنامج", "We'll remind you 5 minutes before the program starts") : T.tr("لا يمكن جدولة التذكير", "Couldn't schedule the reminder"));
                }
                updateStatus();
                refreshUi();
            }

            @Override
            public void onDismissScheduleSheet() {
                activeScheduleChannel = null;
                refreshUi();
            }

            @Override
            public void onPickSubscription(@NonNull JSONObject subJson) {
                subscriptionPickerChoices = null;
                fillFromSub(subJson);
                startWithSubscription();
            }

            @Override
            public void onCancelSubscriptionPicker() {
                finish();
            }
        };
    }

    private Channel findChannelById(String id) {
        if (id == null) return null;
        return channelById.get(id);
    }

    private void resolveSubscription() {
        try {
            Intent it = getIntent();
            String passedUrl = "";
            String passedType = "";
            if (it != null) {
                subId = it.getLongExtra("id", -1L);
                server = safe(it.getStringExtra("server"));
                username = safe(it.getStringExtra("username"));
                password = safe(it.getStringExtra("password"));
                subName = safe(it.getStringExtra("name"));
                passedUrl = safe(it.getStringExtra("url"));
                passedType = safe(it.getStringExtra("type"));
                ArrayList<String> passed = it.getStringArrayListExtra("mirrors");
                if (passed != null && !passed.isEmpty()) {
                    mirrors = new ArrayList<>(passed);
                }
            }
            mirrors = new ArrayList<>(IptvStore.resolveSubscriptionMirrors(server, mirrors));

            IptvStore store = new IptvStore(this);
            if (subId > 0) {
                JSONObject sub = store.get(subId);
                if (sub != null) {
                    fillFromSub(sub);
                } else if (IptvStore.TYPE_M3U.equalsIgnoreCase(passedType) && !passedUrl.isEmpty()) {
                    isM3uSub = true;
                    m3uUrl = passedUrl;
                }
            } else if (IptvStore.TYPE_M3U.equalsIgnoreCase(passedType) && !passedUrl.isEmpty()) {
                isM3uSub = true;
                m3uUrl = passedUrl;
            }

            if (isM3uSub ? !m3uUrl.isEmpty() : !server.isEmpty()) {
                startWithSubscription();
                return;
            }

            List<JSONObject> subs = epgCapableSubs(store);
            if (subs.isEmpty()) {
                showNoSubscription();
                return;
            }
            if (subs.size() == 1) {
                fillFromSub(subs.get(0));
                startWithSubscription();
                return;
            }
            List<Pair<JSONObject, String>> choices = new ArrayList<>(subs.size());
            for (JSONObject sub : subs) {
                String nm = safe(sub.optString("name", ""));
                String fallback = IptvStore.isM3u(sub)
                        ? safe(sub.optString("url", "M3U"))
                        : safe(sub.optString("server", T.tr("اشتراك", "Subscription")));
                String label = nm.isEmpty() ? fallback : nm;
                choices.add(new Pair<>(sub, label));
            }
            subscriptionPickerChoices = choices;
            refreshUi();
        } catch (Throwable t) {
            Log.e(TAG, "resolveSubscription failed", t);
            showNoSubscription();
        }
    }

    private List<JSONObject> epgCapableSubs(IptvStore store) {
        List<JSONObject> out = new ArrayList<>();
        try {
            List<JSONObject> all = store.getAll();
            if (all == null) return out;
            for (JSONObject o : all) {
                if (o == null) continue;
                if (IptvStore.isM3u(o)) {
                    if (!safe(o.optString("url", "")).isEmpty()) out.add(o);
                    continue;
                }
                String type = safe(o.optString("type", IptvStore.TYPE_XTREAM));
                if (!type.isEmpty() && !IptvStore.TYPE_XTREAM.equalsIgnoreCase(type)) continue;
                if (safe(o.optString("server", "")).isEmpty()) continue;
                out.add(o);
            }
        } catch (Throwable t) {
            Log.w(TAG, "epgCapableSubs: " + t.getMessage());
        }
        return out;
    }

    private void fillFromSub(JSONObject sub) {
        if (sub == null) return;
        subId = sub.optLong("id", -1L);
        String nm = safe(sub.optString("name", ""));
        if (!nm.isEmpty()) subName = nm;
        autoDetectAttempted = false;
        isM3uSub = IptvStore.isM3u(sub);
        if (isM3uSub) {
            m3uUrl = safe(sub.optString("url", ""));
            server = "";
            workingServer = "";
            username = "";
            password = "";
            mirrors.clear();
        } else {
            m3uUrl = "";
            server = IptvStore.normalizeServerUrl(sub.optString("server", ""));
            username = safe(sub.optString("username", ""));
            password = safe(sub.optString("password", ""));
            List<String> m = IptvStore.getMirrors(sub);
            if (m != null && !m.isEmpty()) mirrors = new ArrayList<>(m);
        }
    }

    private void startWithSubscription() {
        subscriptionReady = true;
        refreshUi();
        loadChannels();
    }

    private void showNoSubscription() {
        customEmptyMessage = T.tr("لا يوجد اشتراك IPTV أو قائمة M3U محفوظة.\nأضف اشتراكًا أو مصدرًا من قسم IPTV ثم افتح دليل البرامج.", "No saved IPTV subscription or M3U playlist.\nAdd a subscription or source from the IPTV section, then open the program guide.");
        statusText = "";
        isLoading = false;
        refreshUi();
    }

    private void loadChannels() {
        if (isM3uSub) {
            if (m3uUrl.isEmpty()) {
                showNoSubscription();
                return;
            }
            isLoading = true;
            loadingMessage = T.tr("جارٍ تحميل القنوات…", "Loading channels…");
            refreshUi();

            try {
                api.parseM3uPlaylist(m3uUrl, new IptvApiClient.Callback<Map<IptvModels.Category, List<IptvModels.Item>>>() {
                    @Override
                    public void onSuccess(Map<IptvModels.Category, List<IptvModels.Item>> result) {
                        List<IptvModels.Item> items = extractM3uAllItems(result);
                        applyLoadedChannels(items);
                    }

                    @Override
                    public void onError(String error) {
                        handleLoadChannelsError(error);
                    }
                });
            } catch (Throwable t) {
                Log.e(TAG, "loadChannels(M3U) failed", t);
                isLoading = false;
                customEmptyMessage = T.tr("تعذّر تحميل القنوات.", "Couldn't load channels.");
                refreshUi();
            }
            return;
        }

        if (server.isEmpty() || username.isEmpty()) {
            showNoSubscription();
            return;
        }
        isLoading = true;
        loadingMessage = T.tr("جارٍ تحميل القنوات…", "Loading channels…");
        refreshUi();

        try {
            api.getItems(server, mirrors, username, password, "live", "all",
                    newServer -> {
                        String ns = safe(newServer);
                        if (!ns.isEmpty()) workingServer = ns;
                    },
                    new IptvApiClient.Callback<List<IptvModels.Item>>() {
                        @Override
                        public void onSuccess(List<IptvModels.Item> result) {
                            applyLoadedChannels(result);
                        }

                        @Override
                        public void onError(String error) {
                            handleLoadChannelsError(error);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "loadChannels failed", t);
            isLoading = false;
            customEmptyMessage = T.tr("تعذّر تحميل القنوات.", "Couldn't load channels.");
            refreshUi();
        }
    }

    private static List<IptvModels.Item> extractM3uAllItems(Map<IptvModels.Category, List<IptvModels.Item>> result) {
        if (result == null || result.isEmpty()) return Collections.emptyList();
        for (Map.Entry<IptvModels.Category, List<IptvModels.Item>> entry : result.entrySet()) {
            if (entry.getKey() != null && "all".equalsIgnoreCase(entry.getKey().id) && entry.getValue() != null) {
                return entry.getValue();
            }
        }
        List<IptvModels.Item> combined = new ArrayList<>();
        for (List<IptvModels.Item> part : result.values()) {
            if (part != null) combined.addAll(part);
        }
        return combined;
    }

    private void applyLoadedChannels(List<IptvModels.Item> result) {
        if (isGone()) return;
        List<Channel> built = (result != null) ? new ArrayList<>(result.size()) : Collections.emptyList();
        Map<String, Channel> byId = (result != null) ? new HashMap<>(result.size()) : Collections.emptyMap();
        if (result != null) {
            for (IptvModels.Item item : result) {
                if (item == null) continue;
                String id = safe(item.id);
                String nm = safe(item.name);
                if (id.isEmpty() || nm.isEmpty()) continue;
                Channel ch = new Channel(id, nm, safe(item.streamUrl),
                        safe(item.epgChannelId), safe(item.containerExt),
                        item.tvArchive, item.tvArchiveDuration);
                built.add(ch);
                byId.put(id, ch);
            }
        }
        channels = Collections.unmodifiableList(built);
        channelById = Collections.unmodifiableMap(byId);
        isLoading = false;
        loadingMessage = "";
        if (channels.isEmpty()) {
            customEmptyMessage = isM3uSub ? T.tr("لم يتم العثور على قنوات في القائمة.", "No channels found in the playlist.") : T.tr("لم يرجع السيرفر أي قناة مباشرة.", "The server returned no live channels.");
            updateStatus();
            refreshUi();
        } else {
            refreshUiAsync(true);
            maybeLoadEpg(false);
        }
    }

    private void handleLoadChannelsError(String error) {
        if (isGone()) return;
        isLoading = false;
        loadingMessage = "";
        customEmptyMessage = T.tr("تعذّر تحميل القنوات: ", "Couldn't load channels: ") + safe(error)
                + T.tr("\nاضغط التحديث في الأعلى للمحاولة مرة أخرى.", "\nPress Refresh at the top to try again.");
        updateStatus();
        refreshUi();
    }

    private String buildXmltvUrl() {
        // v7.23.0: قوائم M3U تعتمد رابط دليل مخزّناً، لا xmltv.php
        JSONObject m3uSub = m3uSubscription();
        if (IptvStore.isM3u(m3uSub)) {
            String stored = IptvStore.getEpgUrl(m3uSub);
            if (!stored.isEmpty()) return stored;
            return "";
        }
        if (isM3uSub) return "";
        String base = !workingServer.isEmpty() ? workingServer : IptvStore.normalizeServerUrl(server);
        if (base.isEmpty() || username.isEmpty()) return "";
        try {
            return base + "/xmltv.php?username=" + URLEncoder.encode(username, "UTF-8")
                    + "&password=" + URLEncoder.encode(password, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    /** اشتراك M3U الحالي (أو null). */
    private JSONObject m3uSubscription() {
        try {
            IptvStore store = new IptvStore(this);
            if (subId > 0) {
                JSONObject sub = store.get(subId);
                return IptvStore.isM3u(sub) ? sub : null;
            }
            if (isM3uSub && !m3uUrl.isEmpty()) {
                return store.findM3uByUrl(m3uUrl);
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** يجرّب استخراج دليل من ترويسة القائمة نفسها ثم يعيد المحاولة. */
    private void autoDetectEpgThenLoad() {
        if (autoDetectAttempted) {
            refreshUiAsync(true);
            return;
        }
        autoDetectAttempted = true;
        JSONObject sub = m3uSubscription();
        if (sub == null) {
            refreshUiAsync(true);
            return;
        }
        final long id = sub.optLong("id", -1L);
        String url = sub.optString("url", "");
        if (id <= 0L || url.isEmpty()) {
            refreshUiAsync(true);
            return;
        }
        isLoading = true;
        loadingMessage = T.tr("جارٍ البحث عن دليل برامج للقائمة…", "Searching the playlist for a program guide…");
        refreshUiAsync(false);
        api.detectPlaylistEpg(url, new IptvApiClient.Callback<String>() {
            @Override
            public void onSuccess(String detected) {
                if (isGone()) return;
                isLoading = false;
                loadingMessage = "";
                if (detected != null && !detected.isEmpty()) {
                    new IptvStore(EpgActivity.this).setEpgUrl(id, detected);
                    toast(T.tr("تم العثور على دليل برامج في القائمة وربطه", "Found a program guide in the playlist and linked it"));
                    maybeLoadEpg(true);
                } else {
                    toast(T.tr("هذه القائمة بلا دليل برامج — أضف رابط EPG بالضغط المطوّل على الاشتراك", "This playlist has no program guide — add an EPG URL by long-pressing the subscription"));
                    refreshUiAsync(true);
                }
            }

            @Override
            public void onError(String error) {
                if (isGone()) return;
                isLoading = false;
                loadingMessage = "";
                toast(T.tr("تعذّر فحص القائمة بحثاً عن دليل برامج", "Couldn't scan the playlist for a program guide"));
                refreshUiAsync(true);
            }
        });
    }

    private void maybeLoadEpg(boolean force) {
        if (isGone() || channels.isEmpty()) return;
        String url = buildXmltvUrl();
        if (url.isEmpty()) {
            if (isM3uSub || IptvStore.isM3u(m3uSubscription())) {
                statusText = T.tr("قائمة M3U بلا رابط دليل برامج (EPG)", "M3U playlist has no program guide (EPG) URL");
                refreshUi();
                autoDetectEpgThenLoad();
                return;
            }
            statusText = getString(R.string.ui_can_build_link_for_this_sub);
            refreshUi();
            toast(T.tr("هذا الاشتراك لا يدعم دليل البرامج عبر xmltv.php", "This subscription doesn't support the program guide via xmltv.php"));
            return;
        }

        String lastUrl = getSharedPreferences(PREFS_EPG_META, MODE_PRIVATE).getString(PREF_EPG_URL, "");
        boolean urlChanged = !url.equals(lastUrl);

        long fetched = epgStore.fetchedAt();
        long age = fetched > 0L ? System.currentTimeMillis() - fetched : Long.MAX_VALUE;
        if (!force && !urlChanged && !epgStore.isEmpty() && age < STALE_MS) {
            refreshUiAsync(true);
            return;
        }

        isLoading = true;
        loadingMessage = T.tr("جارٍ تحديث دليل البرامج…", "Refreshing the program guide…");
        refreshUiAsync(false);

        final long prevFetched = epgStore.fetchedAt();
        EpgStore.fetchAndSave(this, url, () -> {
            if (isGone()) return;
            isLoading = false;
            loadingMessage = "";
            int n = epgStore.programCount();
            boolean succeeded = n > 0 && epgStore.fetchedAt() != prevFetched;
            if (succeeded) {
                getSharedPreferences(PREFS_EPG_META, MODE_PRIVATE)
                        .edit()
                        .putString(PREF_EPG_URL, url)
                        .apply();
                toast(T.tr("تم تحديث الدليل (", "Guide updated (") + n + T.tr(" برنامج)", " programs)"));
            } else {
                toast(isM3uSub
                        ? T.tr("تعذّر تحديث دليل البرامج — تأكد من رابط EPG للقائمة", "Couldn't refresh the program guide — check the playlist's EPG URL")
                        : T.tr("تعذّر تحديث دليل البرامج — تأكد أن السيرفر يوفّر xmltv.php", "Couldn't refresh the program guide — make sure the server provides xmltv.php"));
            }
            refreshUiAsync(true);
        });
    }

    private List<EpgParser.Program> nowFor(Channel ch, long now) {
        for (String key : ch.epgKeys()) {
            List<EpgParser.Program> l = epgStore.nowPlaying(key, now);
            if (l != null && !l.isEmpty()) return l;
        }
        return Collections.emptyList();
    }

    private List<EpgParser.Program> nextFor(Channel ch, long now, int count) {
        for (String key : ch.epgKeys()) {
            List<EpgParser.Program> l = epgStore.nextUp(key, now, count);
            if (l != null && !l.isEmpty()) return l;
        }
        return Collections.emptyList();
    }

    private boolean hasPastFor(Channel ch, long now, Map<String, List<EpgParser.Program>> pastMap) {
        if (ch == null || pastMap == null || pastMap.isEmpty()) return false;
        for (String key : ch.epgKeys()) {
            List<EpgParser.Program> list = pastMap.get(key);
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    EpgParser.Program p = list.get(i);
                    if (p != null && p.endMs <= now) return true;
                }
            }
        }
        return false;
    }

    private List<EpgParser.Program> pastFor(Channel ch, long now) {
        Map<String, List<EpgParser.Program>> pastMap = pastByChannel;
        if (ch == null || pastMap.isEmpty()) return Collections.emptyList();
        for (String key : ch.epgKeys()) {
            List<EpgParser.Program> list = pastMap.get(key);
            if (list != null && !list.isEmpty()) {
                List<EpgParser.Program> out = new ArrayList<>();
                for (int i = 0; i < list.size(); i++) {
                    EpgParser.Program p = list.get(i);
                    if (p != null && p.endMs <= now) out.add(p);
                }
                if (!out.isEmpty()) return out;
            }
        }
        return Collections.emptyList();
    }

    private void rebuildEpgIndexSync(List<Channel> channelsSnap) {
        try {
            Set<String> newIds = new HashSet<>();
            Map<String, List<EpgParser.Program>> newPast = new HashMap<>();
            long now = System.currentTimeMillis();
            List<EpgParser.Program> allProgs = epgStore.all();
            if (allProgs != null && !allProgs.isEmpty()) {
                for (int i = 0; i < allProgs.size(); i++) {
                    EpgParser.Program p = allProgs.get(i);
                    if (p == null || p.endMs > now || p.channelId == null || p.channelId.isEmpty()) continue;
                    List<EpgParser.Program> bucket = newPast.get(p.channelId);
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        newPast.put(p.channelId, bucket);
                    }
                    bucket.add(p);
                }
                for (List<EpgParser.Program> bucket : newPast.values()) {
                    Collections.sort(bucket, (a, b) -> Long.compare(a.startMs, b.startMs));
                }
            }
            for (int i = 0; i < channelsSnap.size(); i++) {
                Channel ch = channelsSnap.get(i);
                try {
                    if (!nowFor(ch, now).isEmpty()
                            || !nextFor(ch, now, 1).isEmpty()
                            || hasPastFor(ch, now, newPast)) {
                        newIds.add(ch.id);
                    }
                } catch (Throwable ignored) {
                }
            }
            epgChannelIds = Collections.unmodifiableSet(newIds);
            pastByChannel = Collections.unmodifiableMap(newPast);
        } catch (Throwable t) {
            Log.w(TAG, "rebuildEpgIndex: " + t.getMessage());
        }
    }

    private void updateStatus() {
        statusText = computeStatusText(channels, epgChannelIds);
    }

    private String computeStatusText(List<Channel> channelsSnap, Set<String> epgIdsSnap) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(channelsSnap.isEmpty() ? T.tr("لا قنوات", "No channels") : (channelsSnap.size() + T.tr(" قناة", " channels")));
            int catchUpCount = 0;
            for (int i = 0; i < channelsSnap.size(); i++) {
                if (channelsSnap.get(i).hasCatchUp()) catchUpCount++;
            }
            if (catchUpCount > 0) {
                sb.append(" • ").append(getString(R.string.epg_status_catchup_count, catchUpCount));
            }
            int programs = epgStore.programCount();
            if (programs > 0) {
                sb.append(" • ").append(programs).append(T.tr(" برنامج", " programs"));
                sb.append(" • ").append(epgIdsSnap.size()).append(T.tr(" عليها دليل", " with a guide"));
                long fetched = epgStore.fetchedAt();
                if (fetched > 0L) sb.append(T.tr(" • آخر تحديث ", " • Last updated ")).append(fmtTime(fetched));
                int rem = EpgReminder.pendingCount(this);
                if (rem > 0) sb.append(T.tr(" • تذكيرات: ", " • Reminders: ")).append(rem);
            } else {
                sb.append(T.tr(" • لا دليل برامج بعد", " • No program guide yet"));
            }
            return sb.toString();
        } catch (Throwable t) {
            Log.w(TAG, "updateStatus: " + t.getMessage());
            return "";
        }
    }

    private void onTick() {
        try {
            if (!isGone()) {
                refreshUiAsync(false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "tick: " + t.getMessage());
        }
        handler.removeCallbacks(tickRunnable);
        if (!isGone()) handler.postDelayed(tickRunnable, TICK_MS);
    }

    private void onReminderClick(Channel ch) {
        if (ch == null) return;
        try {
            long now = System.currentTimeMillis();
            List<EpgParser.Program> nx = nextFor(ch, now, 1);
            if (nx.isEmpty()) {
                toast(T.tr("لا يوجد برنامج قادم معروف لهذه القناة", "No known upcoming program for this channel"));
                return;
            }
            EpgParser.Program p = nx.get(0);
            if (EpgReminder.isSet(this, ch.id, p.startMs)) {
                EpgReminder.cancel(this, ch.id, p.startMs);
                toast(T.tr("أُلغي التذكير", "Reminder canceled"));
            } else {
                boolean ok = EpgReminder.set(this, ch.id, ch.name, p.title, p.startMs, p.endMs, ch.streamUrl);
                toast(ok
                        ? (T.tr("سنذكّرك قبل 5 دقائق: ", "We'll remind you 5 minutes before: ") + safe(p.title))
                        : T.tr("لا يمكن جدولة التذكير (البرنامج بدأ أو المنبّهات محجوبة)", "Couldn't schedule the reminder (the program has started or notifications are blocked)"));
            }
            updateStatus();
            refreshUi();
        } catch (Throwable t) {
            Log.e(TAG, "onReminderClick failed", t);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private EpgScheduleSheetData buildScheduleSheetData(Channel ch, long now) {
        List<EpgParser.Program> items = new ArrayList<>();
        List<EpgParser.Program> past = pastFor(ch, now);
        if (!past.isEmpty()) {
            int startIdx = Math.max(0, past.size() - SCHEDULE_COUNT);
            items.addAll(past.subList(startIdx, past.size()));
        }
        items.addAll(nowFor(ch, now));
        items.addAll(nextFor(ch, now, SCHEDULE_COUNT));
        if (items.isEmpty()) return null;

        Collections.sort(items, (a, b) -> Long.compare(a.startMs, b.startMs));
        int rowCap = Math.min(items.size(), 40);
        List<EpgScheduleEntryUi> rows = new ArrayList<>(rowCap);

        for (int i = 0; i < rowCap; i++) {
            EpgParser.Program p = items.get(i);
            boolean future = p.startMs > now;
            boolean pastFlag = p.endMs <= now;
            boolean catchUpPlayable = pastFlag && ch.isWithinArchiveWindow(p, now);
            String stLabel = catchUpPlayable ? getString(R.string.epg_catchup_available_state) : stateLabel(p, now);
            String timeLine = fmtTime(p.startMs) + " - " + fmtTime(p.endMs) + (stLabel.isEmpty() ? "" : " • " + stLabel);

            String actionLbl;
            boolean actionActive = false;
            if (catchUpPlayable) {
                actionLbl = getString(R.string.epg_catchup_play_action);
                actionActive = true;
            } else if (pastFlag) {
                actionLbl = ch.hasCatchUp()
                        ? getString(R.string.epg_catchup_expired_action)
                        : getString(R.string.ui_loading_now_ended);
            } else if (!future) {
                actionLbl = getString(R.string.ui_loading_now_ended);
            } else {
                boolean set = EpgReminder.isSet(this, ch.id, p.startMs);
                actionLbl = set ? T.tr("تذكير مُفعّل — اضغط للإلغاء", "Reminder on — tap to cancel") : T.tr("تذكير قبل 5 دقائق", "Remind 5 minutes before");
                actionActive = set;
            }

            rows.add(new EpgScheduleEntryUi(
                    p,
                    timeLine,
                    PlayerActivity.sanitizeDialogField(safe(p.title), 200),
                    PlayerActivity.sanitizeDialogField(safe(p.description), 400),
                    future,
                    pastFlag,
                    catchUpPlayable,
                    actionLbl,
                    actionActive
            ));
        }

        String safeChannelName = PlayerActivity.sanitizeDialogField(ch.name, 120);
        String dlgTitle = ch.hasCatchUp()
                ? (safeChannelName + " • " + getString(R.string.epg_catchup_badge, ch.tvArchiveDuration))
                : safeChannelName;
        return new EpgScheduleSheetData(ch.id, dlgTitle, rows);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playChannel(Channel ch) {
        if (ch == null || ch.streamUrl == null || ch.streamUrl.trim().isEmpty()) {
            toast(T.tr("رابط القناة غير متوفر — جرّب تحديث القنوات", "Channel link unavailable — try refreshing the channels"));
            return;
        }
        try {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", ch.streamUrl);
            intent.putExtra("name", ch.name);
            if (subId > 0L) intent.putExtra("sub_id", subId);
            intent.putExtra("channel_id", ch.id);
            if (!ch.epgId.isEmpty()) intent.putExtra("epg_id", ch.epgId);
            startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "playChannel: " + t.getMessage());
            toast(T.tr("تعذّر فتح القناة", "Couldn't open the channel"));
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playCatchUp(Channel ch, EpgParser.Program p) {
        if (ch == null || p == null) return;
        if (!ch.isWithinArchiveWindow(p, System.currentTimeMillis())) {
            toast(getString(R.string.epg_catchup_unavailable_toast));
            return;
        }
        String base = !workingServer.isEmpty() ? workingServer : IptvStore.normalizeServerUrl(server);
        String ext = "m3u8".equalsIgnoreCase(ch.containerExt) ? "m3u8" : "ts";
        String timeshiftUrl = IptvApiClient.buildTimeshiftUrl(
                base, username, password, ch.id, p.startMs, p.endMs, ext);
        if (timeshiftUrl == null || timeshiftUrl.trim().isEmpty()) {
            toast(getString(R.string.epg_catchup_url_error));
            return;
        }
        try {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", timeshiftUrl);
            String title = safe(p.title).isEmpty() ? ch.name : (ch.name + " • " + safe(p.title));
            intent.putExtra("name", title);
            intent.putExtra("key", "iptv:catchup:" + ch.id + ":" + (p.startMs / 1000L));
            if (subId > 0L) intent.putExtra("sub_id", subId);
            intent.putExtra("channel_id", ch.id);
            if (!ch.epgId.isEmpty()) intent.putExtra("epg_id", ch.epgId);
            startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "playCatchUp: " + t.getMessage());
            toast(T.tr("تعذّر فتح الإعادة", "Couldn't open catch-up"));
        }
    }

    private String stateLabel(EpgParser.Program p, long now) {
        try {
            if (p == null) return "";
            if (now >= p.startMs && now < p.endMs) return T.tr("يُبثّ الآن", "Now playing");
            if (p.startMs > now) {
                long mins = Math.max(1L, (p.startMs - now) / 60000L);
                return T.tr("بعد ", "In ") + mins + T.tr(" د", "m");
            }
            return T.tr("انتهى", "Ended");
        } catch (Throwable t) {
            return "";
        }
    }

    private static final class Channel {
        final String id;
        final String name;
        final String streamUrl;
        final String epgId;
        final String containerExt;
        final int tvArchive;
        final int tvArchiveDuration;

        Channel(String id, String name, String streamUrl, String epgId,
                String containerExt, int tvArchive, int tvArchiveDuration) {
            this.id = id;
            this.name = name;
            this.streamUrl = streamUrl;
            this.epgId = epgId == null ? "" : epgId.trim();
            this.containerExt = (containerExt == null || containerExt.trim().isEmpty()) ? "ts" : containerExt.trim();
            this.tvArchive = tvArchive;
            this.tvArchiveDuration = tvArchiveDuration;
        }

        boolean hasCatchUp() {
            return tvArchive > 0 && tvArchiveDuration > 0;
        }

        long archiveWindowMs() {
            return tvArchiveDuration > 0 ? tvArchiveDuration * 24L * 60L * 60L * 1000L : 0L;
        }

        boolean isWithinArchiveWindow(EpgParser.Program p, long now) {
            if (!hasCatchUp() || p == null) return false;
            if (p.endMs > now || p.endMs <= p.startMs) return false;
            return p.startMs >= (now - archiveWindowMs());
        }

        String[] epgKeys() {
            if (epgId.isEmpty() || epgId.equals(id)) return new String[]{id};
            return new String[]{epgId, id};
        }
    }

    private String fmtTime(long ms) {
        try {
            if (ms <= 0L) return "--:--";
            SimpleDateFormat fmt = TIME_FMT.get();
            if (fmt == null) return "--:--";
            return fmt.format(new Date(ms));
        } catch (Throwable t) {
            return "--:--";
        }
    }

    private boolean isGone() {
        try {
            return isFinishing() || isDestroyed();
        } catch (Throwable t) {
            return true;
        }
    }

    private void toast(String msg) {
        try {
            if (msg == null || msg.isEmpty() || isGone()) return;
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    public static void openWith(Context ctx, long id2, String name, String server, String username, String password, List<String> mirrors) {
        try {
            Intent it = new Intent(ctx, EpgActivity.class);
            it.putExtra("id", id2);
            if (name != null) it.putExtra("name", name);
            if (server != null) it.putExtra("server", server);
            if (username != null) it.putExtra("username", username);
            if (password != null) it.putExtra("password", password);
            if (mirrors != null && !mirrors.isEmpty()) {
                it.putStringArrayListExtra("mirrors", new ArrayList<>(mirrors));
            }
            if (!(ctx instanceof Activity)) {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(it);
        } catch (Throwable t) {
            Log.w(TAG, "openWith: " + t.getMessage());
        }
    }
}
