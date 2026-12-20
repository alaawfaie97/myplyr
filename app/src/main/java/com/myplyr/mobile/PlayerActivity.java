/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.annotation.TargetApi
 *  android.app.NotificationManager
 *  android.app.PendingIntent
 *  android.app.PictureInPictureParams$Builder
 *  android.app.RemoteAction
 *  android.content.ClipData
 *  android.content.ClipboardManager
 *  android.content.ContentResolver
 *  android.content.Context
 *  android.content.DialogInterface
 *  android.content.Intent
 *  android.content.SharedPreferences
 *  android.content.res.ColorStateList
 *  android.content.res.Configuration
 *  android.database.Cursor
 *  android.graphics.Color
 *  android.graphics.drawable.Drawable
 *  android.graphics.drawable.GradientDrawable
 *  android.graphics.drawable.Icon
 *  android.media.AudioManager
 *  android.media.audiofx.Equalizer
 *  android.media.audiofx.LoudnessEnhancer
 *  android.net.Uri
 *  android.os.Build$VERSION
 *  android.os.Bundle
 *  android.os.Handler
 *  android.os.Looper
 *  android.os.SystemClock
 *  android.provider.Settings$System
 *  android.text.Editable
 *  android.text.TextUtils$TruncateAt
 *  android.text.TextWatcher
 *  android.util.DisplayMetrics
 *  android.util.Log
 *  android.view.GestureDetector
 *  android.view.GestureDetector$OnGestureListener
 *  android.view.GestureDetector$SimpleOnGestureListener
 *  android.view.KeyEvent
 *  android.view.MotionEvent
 *  android.view.ScaleGestureDetector
 *  android.view.ScaleGestureDetector$OnScaleGestureListener
 *  android.view.ScaleGestureDetector$SimpleOnScaleGestureListener
 *  android.view.View
 *  android.view.ViewConfiguration
 *  android.view.ViewGroup
 *  android.view.ViewGroup$LayoutParams
 *  android.view.ViewGroup$MarginLayoutParams
 *  android.view.Window
 *  android.view.WindowManager$LayoutParams
 *  android.widget.EditText
 *  android.widget.FrameLayout
 *  android.widget.FrameLayout$LayoutParams
 *  android.widget.ImageButton
 *  android.widget.ImageView
 *  android.widget.LinearLayout
 *  android.widget.LinearLayout$LayoutParams
 *  android.widget.ProgressBar
 *  android.widget.ScrollView
 *  android.widget.SeekBar
 *  android.widget.SeekBar$OnSeekBarChangeListener
 *  android.widget.TextView
 *  android.widget.Toast
 *  androidx.activity.result.ActivityResultLauncher
 *  androidx.activity.result.contract.ActivityResultContract
 *  androidx.activity.result.contract.ActivityResultContracts$OpenDocument
 *  androidx.annotation.NonNull
 *  androidx.annotation.Nullable
 *  androidx.appcompat.app.AlertDialog
 *  androidx.appcompat.app.AppCompatActivity
 *  androidx.core.content.ContextCompat
 *  androidx.core.view.WindowCompat
 *  androidx.core.view.WindowInsetsCompat$Type
 *  androidx.core.view.WindowInsetsControllerCompat
 *  androidx.media3.common.AudioAttributes$Builder
 *  androidx.media3.common.Format
 *  androidx.media3.common.MediaItem
 *  androidx.media3.common.MediaItem$SubtitleConfiguration
 *  androidx.media3.common.MediaItem$SubtitleConfiguration$Builder
 *  androidx.media3.common.PlaybackException
 *  androidx.media3.common.Player
 *  androidx.media3.common.Player$Listener
 *  androidx.media3.common.Player$PositionInfo
 *  androidx.media3.common.TrackSelectionOverride
 *  androidx.media3.common.Tracks
 *  androidx.media3.common.Tracks$Group
 *  androidx.media3.common.VideoSize
 *  androidx.media3.common.util.UnstableApi
 *  androidx.media3.exoplayer.DefaultRenderersFactory
 *  androidx.media3.exoplayer.ExoPlayer
 *  androidx.media3.exoplayer.ExoPlayer$Builder
 *  androidx.media3.exoplayer.RenderersFactory
 *  androidx.media3.exoplayer.analytics.AnalyticsListener
 *  androidx.media3.exoplayer.analytics.AnalyticsListener$EventTime
 *  androidx.media3.exoplayer.trackselection.DefaultTrackSelector
 *  androidx.media3.exoplayer.trackselection.TrackSelector
 *  androidx.media3.exoplayer.upstream.BandwidthMeter
 *  androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
 *  androidx.media3.exoplayer.upstream.DefaultBandwidthMeter$Builder
 *  androidx.media3.ui.PlayerView
 *  androidx.mediarouter.app.MediaRouteButton
 *  androidx.recyclerview.widget.LinearLayoutManager
 *  androidx.recyclerview.widget.RecyclerView
 *  androidx.recyclerview.widget.RecyclerView$Adapter
 *  androidx.recyclerview.widget.RecyclerView$LayoutManager
 *  androidx.recyclerview.widget.RecyclerView$ViewHolder
 *  com.google.android.material.appbar.MaterialToolbar
 *  com.google.android.material.button.MaterialButton
 *  com.google.android.material.dialog.MaterialAlertDialogBuilder
 *  com.google.android.material.progressindicator.CircularProgressIndicator
 *  com.google.android.material.snackbar.Snackbar
 *  com.myplyr.mobile.R$color
 *  com.myplyr.mobile.R$drawable
 *  com.myplyr.mobile.R$id
 *  com.myplyr.mobile.R$layout
 *  com.myplyr.mobile.R$string
 *  org.json.JSONObject
 */
package com.myplyr.mobile;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentCallbacks2;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.trackselection.TrackSelector;
import androidx.media3.exoplayer.upstream.BandwidthMeter;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.text.SubtitleParser;
import androidx.media3.extractor.ts.TsExtractor;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import androidx.mediarouter.app.MediaRouteButton;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.myplyr.mobile.ArabicContent;
import com.myplyr.mobile.AutoSubtitleController;
import com.myplyr.mobile.CastController;
import com.myplyr.mobile.DownloadHelper;
import com.myplyr.mobile.DownloadStore;
import com.myplyr.mobile.EpgActivity;
import com.myplyr.mobile.EpgParser;
import com.myplyr.mobile.EpgStore;
import com.myplyr.mobile.EpisodeSummarySheet;
import com.myplyr.mobile.EpisodeTitleHelper;
import com.myplyr.mobile.EqualizerSheet;
import com.myplyr.mobile.HistoryStore;
import com.myplyr.mobile.IptvApiClient;
import com.myplyr.mobile.IptvCatalogCache;
import com.myplyr.mobile.IptvFtsStore;
import com.myplyr.mobile.IptvModels;
import com.myplyr.mobile.IptvSeriesActivity;
import com.myplyr.mobile.IptvStore;
import com.myplyr.mobile.LinkStore;
import com.myplyr.mobile.MediaPlayResolver;
import com.myplyr.mobile.MediaSessionManager;
import com.myplyr.mobile.MultiViewActivity;
import com.myplyr.mobile.PlaybackPrefs;
import com.myplyr.mobile.R;
import com.myplyr.mobile.SeriesUtil;
import com.myplyr.mobile.SettingsActivity;
import com.myplyr.mobile.SettingsStore;
import com.myplyr.mobile.StreamDiagnosticSheet;
import com.myplyr.mobile.SubSpeedTest;
import com.myplyr.mobile.SubtitleStore;
import com.myplyr.mobile.SubtitleTextUtil;
import com.myplyr.mobile.SyncManager;
import com.myplyr.mobile.UnifiedLoadingHelper;
import com.myplyr.mobile.WatchPartyManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;
import com.myplyr.mobile.i18n.T;

@UnstableApi
public class PlayerActivity
extends AppCompatActivity {
    private static final long CONTROLLER_TIMEOUT_MS = 3000L;
    private static final int GESTURE_NONE = 0;
    private static final int GESTURE_BRIGHTNESS = 1;
    private static final int GESTURE_VOLUME = 2;
    private static final int GESTURE_SCRUB = 3;
    private static final int GESTURE_ZOOM = 4;
    private static final int GESTURE_ZAP = 5;
    private ImageButton btnAudioQuickSwitch;
    private ImageButton btnChannelDrawer;
    private ImageButton btnMultiView;
    private View layoutEpgBanner;
    private TextView tvEpgNowTitle;
    private TextView tvEpgRemaining;
    private ProgressBar pbEpgProgress;
    private TextView tvEpgNextTitle;
    private FrameLayout layoutChannelDrawerContainer;
    private View cardChannelDrawer;
    private boolean channelDrawerOpen = false;
    private View viewDrawerScrim;
    private EditText etDrawerSearch;
    private RecyclerView recyclerDrawerChannels;
    private ChannelDrawerAdapter channelDrawerAdapter;
    private long m1SubId = -1L;
    private String m1CatId = null;
    private String m1ChannelId = null;
    private String m1EpgId = null;
    private final List<IptvModels.Item> liveChannelList = new ArrayList<IptvModels.Item>();
    private int currentChannelIndex = -1;
    private int zapTargetIndex = -1;
    private float touchDownInitialX = 0.0f;
    private float touchDownInitialY = 0.0f;
    private ExoPlayer player;
    private LinkStore store;
    private SettingsStore settingsStore;
    private long entryId = -1L;
    private float currentPlaybackSpeed = 1.0f;
    private float speedBeforeHold = 1.0f;
    private boolean isLongPressActive = false;
    private boolean isSpeedBoostActive = false;
    private boolean gestureIndicatorVisible = false;
    private String currentDisplayTitle = null;
    private EpisodeTitleHelper.EpisodeDisplay currentEpisodeDisplay = null;
    private boolean isUserSeeking = false;
    private boolean isControlsVisible = true;
    private boolean isApplyingRemoteSync = false;
    private String currentUrl = null;
    private String syncSeries = null;
    private String syncEp = null;
    private String posKey = null;
    private boolean watchedSynced = false;
    private boolean directRetryAttempted = false;
    private View topBar;
    private View topBarHeaderRow;
    private HorizontalScrollView scrollTopActions;
    private View bottomControls;
    private View touchOverlay;
    private MaterialToolbar toolbar;
    private TextView tvPosition;
    private TextView tvDuration;
    private View layoutBubbleContainer;
    private View layoutSeekPreviewCard;
    private View seekPreviewFrameBox;
    private ImageView ivSeekPreview;
    private ProgressBar pbSeekPreview;
    private TextView tvPreviewBubble;
    private TextView tvPreviewDelta;
    private View cardGesturePreview;
    private ImageView ivGesturePreview;
    private SeekBar seekBar;
    private long seekStartPosMs = 0L;
    private String seekPreviewBoundUrl = null;
    private final SeekPreviewLoader seekPreviewLoader = new SeekPreviewLoader();
    private ImageButton btnPlayPause;
    private MaterialButton btnSpeed;
    private ImageButton btnSettings;
    private ImageButton btnSubtitle;
    private ImageButton btnEqualizer;
    private TextView tvSleepTimerPill;
    private TextView tvBitratePill;
    private ImageButton btnPrevEpisode;
    private ImageButton btnNextEpisode;
    private ImageButton btnSleep;
    private ImageButton btnPip;
    private ImageButton btnWatchParty;
    private View layoutPartyReactions;
    private TextView tvPartyBadge;
    private FrameLayout flyingEmojiContainer;
    private final WatchPartyManager partyManager = WatchPartyManager.getInstance();
    private View layoutErrorPanel;
    private TextView tvErrorMessage;
    private MaterialButton btnErrorRetry;
    private MaterialButton btnErrorBack;
    private TextView tvIndicatorSeek;
    private TextView tvIndicatorGesture;
    private TextView tvIndicatorSpeed;
    private ImageView ivIndicatorPlayPause;
    private TextView tvIndicatorHold;
    private AudioManager audioManager;
    private int maxVolume = 15;
    private int initialVolume = 0;
    private float initialBrightness = 0.5f;
    private long scrubStartPos = 0L;
    private long targetScrubPos = 0L;
    private int activeGesture = 0;
    private boolean hasDecidedAxis = false;
    private JSONObject nextCandidate = null;
    private JSONObject prevCandidate = null;
    private ArrayList<String> iptvEpUrls = null;
    private ArrayList<String> iptvEpNames = null;
    private ArrayList<String> iptvEpIds = null;
    private ArrayList<String> iptvEpNums = null;
    private int iptvEpIndex = -1;
    private String syncSeason = null;
    private long sleepTimerEndTimeMs = 0L;
    private int sleepTimerChoice = -1;
    private Equalizer equalizer;
    private LoudnessEnhancer loudnessEnhancer;
    private final NightModeAudioHelper nightModeAudioHelper = new NightModeAudioHelper();
    private int currentAudioSessionId = 0;
    private static final String ACTION_PIP_PLAY_PAUSE = "com.myplyr.mobile.PIP_PLAY_PAUSE";
    private static final String ACTION_PIP_NEXT = "com.myplyr.mobile.PIP_NEXT";
    private static final String ACTION_PIP_REWIND = "com.myplyr.mobile.PIP_REWIND";
    private static final String ACTION_PIP_FORWARD = "com.myplyr.mobile.PIP_FORWARD";
    private boolean pipReceiverRegistered = false;
    private final BroadcastReceiver pipActionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null || PlayerActivity.this.player == null) {
                return;
            }
            String action = intent.getAction();
            if (ACTION_PIP_PLAY_PAUSE.equals(action)) {
                PlayerActivity.this.togglePlayPause();
                PlayerActivity.this.updatePipActions();
            } else if (ACTION_PIP_REWIND.equals(action)) {
                long target = Math.max(0L, PlayerActivity.this.player.getCurrentPosition() - 10_000L);
                PlayerActivity.this.player.seekTo(target);
            } else if (ACTION_PIP_FORWARD.equals(action)) {
                long dur = PlayerActivity.this.player.getDuration();
                long target = PlayerActivity.this.player.getCurrentPosition() + 10_000L;
                if (dur > 0L) target = Math.min(dur, target);
                PlayerActivity.this.player.seekTo(target);
            } else if (ACTION_PIP_NEXT.equals(action)) {
                PlayerActivity.this.playNextEpisode();
            }
        }
    };
    private ActivityResultLauncher<String[]> openSubtitleLauncher;
    private Uri currentSubtitleUri = null;
    private String currentSubtitleName = null;
    private long subtitleOffsetMs = 0L;
    private final SubtitleAutoSync subtitleAutoSync = new SubtitleAutoSync();
    private boolean autoSyncToastShownThisSession = false;
    private long speedBoostStartRealtimeMs = 0L;
    @Nullable
    private TextView btnSubSyncAuto = null;
    private double subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
    private long bakedExternalSubtitleOffsetMs = 0L;
    private boolean subtitleOffsetIsEmbedded = false;
    @Nullable
    private File currentEmbeddedSubtitleOffsetFile = null;
    private String currentEmbeddedSubtitleOffsetIdentity = "";
    private final SubtitleOffsetRenderersFactory.SubtitleOffsetState subtitleOffsetState =
            new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
    private static final long SUBTITLE_OFFSET_STEP_MS = 250L;
    private static final long SUBTITLE_OFFSET_MAX_MS = SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS;
    private MaterialButton btnSkipIntro;
    private ImageButton btnLock;
    private TextView tvLockPill;
    private boolean isControlsLocked = false;
    private TextView tvFinishTime;
    private TextView tvAbLoopPill;
    private ImageButton btnAbLoop;
    private ImageButton btnBookmark;
    private ImageButton btnScreenshot;
    private View eyeCareOverlay;
    private boolean skipSilenceEnabled = false;
    private boolean repeatOneActive = false;
    private boolean mirrorFlipActive = false;
    private int eyeCareLevel = 0;
    @Nullable
    private PlayerProControlSheet activeProControlSheet = null;
    @Nullable
    private VideoBookmarkSheet activeBookmarkSheet = null;
    private ImageButton btnAudioOnly;
    private ImageButton btnChannelRecall;
    private View layoutAudioOnlyOverlay;
    private TextView tvAudioOnlyTitle;
    private ImageButton btnAudioOnlyPlayPause;
    private ImageButton btnAudioOnlySleep;
    private MaterialButton btnExitAudioOnly;
    private boolean isAudioOnlyMode = false;
    private final PlayerExtrasHelper.AbLoopState abLoopState = new PlayerExtrasHelper.AbLoopState();
    private long lastAbLoopSeekRealtimeMs = 0L;
    private final PlayerExtrasHelper.ChannelRecallTracker channelRecallTracker = new PlayerExtrasHelper.ChannelRecallTracker();
    private Map<String, String> customHttpHeaders = Collections.emptyMap();
    @Nullable
    private String currentLocalPath = null;
    private String sidecarSubtitleUrl = null;
    private String sidecarSubtitleName = null;
    private String sidecarSubtitleMime = null;
    private boolean isSleepFadingOut = false;
    private Runnable sleepFadeRunnable = null;
    @Nullable
    private SrtAiTranslator.TranslationTask activeTranslationTask = null;
    @Nullable
    private EmbeddedSubtitleExtractor.ExtractionTask activeExtractionTask = null;
    @Nullable
    private SubtitleView liveAiSubtitleView = null;
    @Nullable
    private MaterialButton btnSubtitleSyncQuick = null;
    @Nullable
    private View layoutSubtitleSyncBar = null;
    private boolean subtitleSyncBarVisible = false;
    @Nullable
    private TextView tvSubSyncBadge = null;
    @Nullable
    private TextView tvSubSyncDetail = null;
    @Nullable
    private TextView tvSubSyncReadout = null;
    private long subAnchor1MediaUs = 0L;
    private long subAnchor1QueryUs = 0L;
    private boolean hasExplicitSubAnchor1 = false;
    private boolean justMuxedCleanEmbeddedTrack = false;
    private long subSyncFeedbackHoldUntilRealtimeMs = 0L;
    @Nullable
    private String subSyncFeedbackBadge = null;
    private int subSyncFeedbackBadgeColorRes = 0;
    @Nullable
    private String subSyncFeedbackDetail = null;
    private boolean backKeyConsumedOnDown = false;
    private final OnBackPressedCallback overlayBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (!PlayerActivity.this.handlePlayerOverlayBackPress()) {
                this.setEnabled(false);
                PlayerActivity.this.getOnBackPressedDispatcher().onBackPressed();
            }
        }
    };
    @Nullable
    private SubtitleSyncEngine.MuxTask activeMuxTask = null;
    private final Handler subSyncRefreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable subSyncRefreshRunnable = this::refreshSubtitleSyncBarLive;
    @Nullable
    private String audioDecoderName = null;
    @Nullable
    private LiveSubtitleTranslator liveSubtitleTranslator = null;
    @Nullable
    private LiveSubtitleTranslator.CueGroupSession liveAiCueSession = null;
    private boolean liveAiSubEnabled = false;
    private long liveAiCueGen = 0L;
    private boolean liveAiErrorToasted = false;
    private boolean autoLoadSubtitleTriggeredForCurrentMedia = false;

    // Stremio playback, P2P torrent streamer & unified subtitle sheet state
    @Nullable private String stremioId = null;
    @Nullable private String stremioType = null;
    @Nullable private String stremioTitle = null;
    private int stremioSeason = 0;
    private int stremioEpisode = 0;
    @Nullable private String stremioVideoHash = null;
    private long stremioVideoSize = 0L;
    @Nullable private String stremioFilename = null;
    @NonNull private List<StremioModels.StremioSubtitle> stremioInlineSubs = Collections.emptyList();
    @Nullable private String stremioInfoHash = null;
    private int stremioFileIdx = -1;
    @Nullable private ArrayList<String> stremioSources = null;
    @Nullable private String stremioStreamName = null;
    @Nullable private String stremioPoster = null;
    @Nullable private String stremioBingeGroup = null;
    @Nullable private String stremioAddonId = null;
    @Nullable private String stremioResolution = null;
    private long stremioResumeMs = -1L;
    @Nullable private String stremioNextId = null;
    @Nullable private String stremioNextTitle = null;
    private int stremioNextSeason = 0;
    private int stremioNextEpisode = 0;
    @Nullable private String stremioActiveStreamUrl = null;
    private boolean stremioTraktMarkedWatched = false;
    private boolean stremioNextPromptDismissed = false;
    private boolean stremioNextFetching = false;
    private final AtomicInteger stremioMetaNextGen = new AtomicInteger(0);
    private final AtomicInteger stremioBingeFetchGen = new AtomicInteger(0);
    @Nullable private DefaultHttpDataSource.Factory playerHttpDataSourceFactory = null;
    private boolean stremioTorrentMode = false;
    private boolean stremioTorrentStarted = false;
    private long pendingTorrentSeekPos = -1L;

    @Nullable private View layoutTorrentLoading = null;
    @Nullable private TextView tvTorrentTitle = null;
    @Nullable private TextView tvTorrentStatus = null;
    @Nullable private ProgressBar pbTorrentBuffer = null;
    @Nullable private TextView tvTorrentStats = null;
    @Nullable private MaterialButton btnTorrentCancel = null;
    @Nullable private TextView tvSubtitleStremioBadge = null;
    @Nullable private MaterialButton btnStremioStreams = null;
    @Nullable private TextView tvTorrentStatsPill = null;
    @Nullable private View layoutStremioNextPrompt = null;
    @Nullable private ProgressBar pbStremioNextLoading = null;
    @Nullable private TextView tvStremioNextLabel = null;
    @Nullable private TextView tvStremioNextSubtitle = null;
    @Nullable private StremioStreamSwitchSheet activeStremioStreamSheet = null;
    private final Handler torrentStatsHandler = new Handler(Looper.getMainLooper());
    private final Runnable torrentStatsTask = new Runnable() {
        @Override
        public void run() {
            if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                return;
            }
            if (PlayerActivity.this.updateTorrentStatsPill()) {
                PlayerActivity.this.torrentStatsHandler.postDelayed(this, 2000L);
            }
        }
    };

    @Nullable private String activeStremioSubUrl = null;
    @Nullable private StremioSubtitleSheet activeStremioSubtitleSheet = null;
    private final Map<String, StremioSubtitleSheet.SessionCacheEntry> stremioSubSessionCache = new HashMap<>();
    private final AtomicInteger stremioSubFetchGen = new AtomicInteger(0);
    private volatile boolean stremioSubPrefetchInFlight = false;
    @Nullable private String stremioSubPrefetchCacheKey = null;
    private final List<Runnable> stremioSubPendingListeners = new ArrayList<>();
    private static final ExecutorService STREMIO_SUB_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "myplyr-player-stremio-sub");
        t.setDaemon(true);
        return t;
    });
    private View layoutCenterTransport;
    private MaterialButton btnRewind;
    private MaterialButton btnForward;
    private TextView tvClockBatteryPill;
    private String lastClockBatteryText = "";
    private long lastClockUpdateRealtimeMs = 0L;
    private float zoomScale = 1.0f;
    private ScaleGestureDetector scaleDetector;
    private int skipIntroSec = 0;
    private UnifiedLoadingHelper loadingHelper;
    private ImageButton btnSubtitleAuto;
    private ImageButton btnDownloadPlayer;
    private JSONObject currentEntry = null;
    private int liveRetryCount = 0;
    private boolean isLiveRecovering = false;
    private boolean hasLiveStarted = false;
    private final Handler liveRecoveryHandler = new Handler(Looper.getMainLooper());
    private Runnable liveReconnectRunnable = null;
    private Runnable liveBufferingTimeoutRunnable = null;
    private AlertDialog liveFailedDialog = null;
    @Nullable private String iptvServer = null;
    @Nullable private ArrayList<String> iptvMirrors = null;
    private final List<String> liveFallbackCandidates = new ArrayList<String>();
    private int liveFallbackCursor = 0;
    private static final long LIVE_BUFFERING_TIMEOUT_MS = 12000L;
    private MediaRouteButton btnCast;
    private DefaultBandwidthMeter bandwidthMeter;
    private final Handler bitrateHandler = new Handler(Looper.getMainLooper());
    private final Runnable bitrateUpdateTask = new Runnable(){

        @Override
        public void run() {
            PlayerActivity.this.updateBitratePill();
            PlayerActivity.this.bitrateHandler.postDelayed((Runnable)this, 2000L);
        }
    };
    private MaterialButton btnAspectRatio;
    private int currentAspectMode = 0;
    private static final String[] ASPECT_BUTTON_LABELS = new String[]{"FIT", "ZOOM", "FILL", "21:9", "16:9"};
    private static final String[] ASPECT_HUD_LABELS = new String[]{"\u0627\u0644\u0645\u0644\u0627\u0621\u0645\u0629", "\u062a\u0643\u0628\u064a\u0631", "\u062a\u0645\u062f\u064a\u062f", "21:9", "16:9"};
    private int overboostGainMb = 0;
    private int initialGestureVolumePct = 0;
    private boolean wasInOverboost = false;
    private View layoutIndicatorVolume = null;
    private TextView tvVolumeHudIcon = null;
    private TextView tvVolumeHudText = null;
    private ProgressBar pbVolumeHud = null;
    private TextView tvVolumeHudBadge = null;
    private boolean volumeHudVisible = false;
    private final Handler volumeHudHandler = new Handler(Looper.getMainLooper());
    private final Runnable volumeHudHideTask = this::hideVolumeHud;
    private static final int AUTO_NEXT_SECONDS = 12;
    private static final long AUTO_NEXT_TICK_MS = 100L;
    private int safeTopInsetPx = 0;
    private int safeStartInsetPx = 0;
    private int safeEndInsetPx = 0;
    private int safeBottomInsetPx = 0;
    private View autoNextChip = null;
    private TextView tvAutoNextName = null;
    private TextView tvAutoNextCount = null;
    private CircularProgressIndicator pbAutoNext = null;
    private int autoNextRemainingSeconds = 12;
    private int autoNextCountdownDuration = 12;
    private boolean autoNextTriggered = false;
    private boolean autoNextDismissed = false;
    private long autoNextStartTimeMs = 0L;
    private final Handler autoNextHandler = new Handler(Looper.getMainLooper());
    private final Runnable autoNextRunnable = new Runnable(){

        @Override
        public void run() {
            int remaining;
            if (PlayerActivity.this.autoNextChip == null || PlayerActivity.this.autoNextChip.getVisibility() != 0) {
                return;
            }
            if (PlayerActivity.this.player != null && !PlayerActivity.this.player.isPlaying()) {
                PlayerActivity.this.autoNextStartTimeMs += 100L;
                PlayerActivity.this.autoNextHandler.postDelayed((Runnable)this, 100L);
                return;
            }
            long totalMs = (long)PlayerActivity.this.autoNextCountdownDuration * 1000L;
            long elapsed = SystemClock.elapsedRealtime() - PlayerActivity.this.autoNextStartTimeMs;
            if (elapsed >= totalMs) {
                if (PlayerActivity.this.pbAutoNext != null) {
                    PlayerActivity.this.pbAutoNext.setProgressCompat(1000, false);
                }
                PlayerActivity.this.cancelAutoNextCountdown();
                PlayerActivity.this.playNextEpisode();
                return;
            }
            if (PlayerActivity.this.pbAutoNext != null) {
                PlayerActivity.this.pbAutoNext.setProgressCompat((int)Math.min(1000L, elapsed * 1000L / totalMs), false);
            }
            if ((remaining = (int)Math.ceil((double)(totalMs - elapsed) / 1000.0)) != PlayerActivity.this.autoNextRemainingSeconds) {
                PlayerActivity.this.autoNextRemainingSeconds = remaining;
                PlayerActivity.this.updateAutoNextCountdownText();
            }
            PlayerActivity.this.autoNextHandler.postDelayed((Runnable)this, 100L);
        }
    };
    private int previousDndFilter = -1;
    private boolean isDndActivated = false;
    private static final String PREF_DND_PROMPT_SHOWN = "dnd_prompt_shown";
    private long hostBasePositionMs = 0L;
    private long hostBaseLocalTimeMs = 0L;
    private boolean hostStateIsPlaying = false;
    private long lastResyncRequestTime = 0L;
    private long bufferingStartTime = 0L;
    private DefaultTrackSelector trackSelector;
    private MaterialButton btnQuality;
    private static final int QUALITY_AUTO = -1;
    private static final int QUALITY_MAX = -2;
    private int qualityMode = -1;
    private static final String KEY_QUALITY_MODE = "quality_mode";
    private final Handler saveHandler = new Handler(Looper.getMainLooper());
    private final Runnable saveTask = new Runnable(){

        @Override
        public void run() {
            PlayerActivity.this.savePosition();
            PlayerActivity.this.updateNextCandidate();
            PlayerActivity.this.saveHandler.postDelayed((Runnable)this, 5000L);
        }
    };
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressTask = new Runnable(){

        @Override
        public void run() {
            PlayerActivity.this.updateProgress();
            PlayerActivity.this.checkAbLoop();
            if (PlayerActivity.this.isControlsVisible) {
                PlayerActivity.this.updateClockAndBatteryPill(false);
            }
            PlayerActivity.this.updateSkipIntroVisibility();
            PlayerActivity.this.checkOutroAndAutoNext();
            PlayerActivity.this.maybeRunSubtitleAutoSync();
            if (PlayerActivity.this.partyManager.isPartyActive() && !PlayerActivity.this.partyManager.isHost() && PlayerActivity.this.player != null && PlayerActivity.this.player.getPlaybackState() == 3) {
                long nowMonotonic = SystemClock.elapsedRealtime();
                long expectedHostPos = PlayerActivity.this.hostStateIsPlaying ? PlayerActivity.this.hostBasePositionMs + (nowMonotonic - PlayerActivity.this.hostBaseLocalTimeMs) : PlayerActivity.this.hostBasePositionMs;
                long currentPos = PlayerActivity.this.player.getCurrentPosition();
                long drift = currentPos - expectedHostPos;
                long absDrift = Math.abs(drift);
                if (absDrift <= 250L) {
                    PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed);
                } else if (absDrift <= 1200L) {
                    if (drift > 0L) {
                        PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed * 0.96f);
                    } else {
                        PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed * 1.04f);
                    }
                } else if (absDrift <= 5000L) {
                    PlayerActivity.this.player.seekTo(expectedHostPos);
                    PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed);
                } else {
                    PlayerActivity.this.player.seekTo(expectedHostPos);
                    PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed);
                    if (nowMonotonic - PlayerActivity.this.lastResyncRequestTime > 5000L) {
                        PlayerActivity.this.lastResyncRequestTime = nowMonotonic;
                        PlayerActivity.this.partyManager.requestSync();
                    }
                }
            }
            PlayerActivity.this.progressHandler.postDelayed((Runnable)this, 250L);
        }
    };
    private final Handler controlsHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideControlsTask = this::hideControls;
    private final Handler longPressHandler = new Handler(Looper.getMainLooper());
    private static final long GESTURE_INDICATOR_LINGER_MS = 450L;
    private final Handler gestureIndicatorHandler = new Handler(Looper.getMainLooper());
    private final Runnable gestureIndicatorHideTask = this::hideGestureIndicator;
    private final Runnable longPressRunnable = new Runnable(){

        @Override
        public void run() {
            if (!PlayerActivity.this.settingsStore.isLongPressEnabled() || PlayerActivity.this.player == null) {
                return;
            }
            boolean sticky = PlayerActivity.this.settingsStore.isLongPressSticky();
            if (PlayerActivity.this.isSpeedBoostActive) {
                PlayerActivity.this.clearSpeedBoost();
                return;
            }
            PlayerActivity.this.isLongPressActive = !sticky;
            PlayerActivity.this.speedBeforeHold = PlayerActivity.this.currentPlaybackSpeed;
            float holdSpeed = PlayerActivity.this.settingsStore.getLongPressSpeed();
            PlayerActivity.this.player.setPlaybackSpeed(holdSpeed);
            PlayerActivity.this.isSpeedBoostActive = true;
            PlayerActivity.this.speedBoostStartRealtimeMs = SystemClock.elapsedRealtime();
            if (sticky && PlayerActivity.this.btnSpeed != null) {
                PlayerActivity.this.btnSpeed.setText((CharSequence)SettingsStore.formatSpeed(holdSpeed));
            }
            PlayerActivity.this.updateFinishTimeDisplay();
            PlayerActivity.this.updateMediaSessionState();
            String text = SettingsStore.formatSpeed(holdSpeed) + " \u23e9";
            PlayerActivity.this.tvIndicatorHold.setText((CharSequence)text);
            PlayerActivity.this.tvIndicatorHold.setAlpha(1.0f);
            PlayerActivity.this.tvIndicatorHold.setVisibility(0);
            try {
                PlayerActivity.this.touchOverlay.performHapticFeedback(0);
            }
            catch (Exception exception) {
                // empty catch block
            }
            PlayerActivity.this.tvIndicatorHold.removeCallbacks(PlayerActivity.this.hideHoldIndicatorRunnable);
            PlayerActivity.this.tvIndicatorHold.postDelayed(PlayerActivity.this.hideHoldIndicatorRunnable, 700L);
        }
    };
    private final Runnable hideHoldIndicatorRunnable = new Runnable(){

        @Override
        public void run() {
            PlayerActivity.this.tvIndicatorHold.animate().alpha(0.0f).setDuration(300L).withEndAction(() -> PlayerActivity.this.tvIndicatorHold.setVisibility(8)).start();
        }
    };
    private final Handler sleepTimerHandler = new Handler(Looper.getMainLooper());
    private final Runnable sleepTimerRunnable = new Runnable(){

        @Override
        public void run() {
            if (PlayerActivity.this.sleepTimerEndTimeMs <= 0L) {
                if (PlayerActivity.this.tvSleepTimerPill != null) {
                    PlayerActivity.this.tvSleepTimerPill.setVisibility(8);
                }
                return;
            }
            long remainingMs = PlayerActivity.this.sleepTimerEndTimeMs - SystemClock.elapsedRealtime();
            if (remainingMs <= 0L) {
                PlayerActivity.this.expireSleepTimerWithFadeOut();
            } else {
                String text;
                long totalSec = (remainingMs + 999L) / 1000L;
                long h = totalSec / 3600L;
                long m = totalSec % 3600L / 60L;
                long s = totalSec % 60L;
                String string2 = text = h > 0L ? String.format(Locale.US, "\ud83c\udf19 %02d:%02d:%02d", h, m, s) : String.format(Locale.US, "\ud83c\udf19 %02d:%02d", m, s);
                if (PlayerActivity.this.tvSleepTimerPill != null) {
                    PlayerActivity.this.tvSleepTimerPill.setText((CharSequence)text);
                    PlayerActivity.this.tvSleepTimerPill.setVisibility(0);
                }
                PlayerActivity.this.sleepTimerHandler.postDelayed((Runnable)this, 1000L);
            }
        }
    };
    private float touchDownX = 0.0f;
    private float touchDownY = 0.0f;
    private int touchSlop = 0;
    private GestureDetector gestureDetector;
    @Nullable
    private MediaSessionManager mediaSessionManager;
    private boolean audioPrefApplied = false;
    private boolean embeddedSubPrefApplied = false;
    private String lastVideoInfoText = "";
    @Nullable
    private AlertDialog activeVideoInfoDialog = null;
    static final int MAX_VIDEO_INFO_DISPLAY_CHARS = 3500;
    static final int MAX_VIDEO_INFO_COPY_CHARS = 24000;
    static final int MAX_VIDEO_INFO_FIELD_CHARS = 240;
    static final int MAX_VIDEO_INFO_LIST_ITEMS = 16;
    static final String VIDEO_INFO_TRUNCATED_FOOTER = T.tr("\n\n… (تم اختصار العرض — اضغط «نسخ» لنسخ كامل التفاصيل)", "\n\n… (display shortened — tap «Copy» to copy the full details)");
    private static final ExecutorService SIZE_PROBE_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-size-probe");
        t.setDaemon(true);
        return t;
    });
    private static final String PREFS_SPEEDTEST = "speedtest_prefs";
    private static final String KEY_ST_MBPS = "last_mbps";
    private static final String KEY_ST_HOST = "last_host";
    private long lastKnownSize = -1L;
    private String videoDecoderName = null;
    private int droppedVideoFrames = 0;
    @Nullable
    private EqualizerSheet equalizerSheet;
    private final AutoSubtitleController.Host subtitleHost = new AutoSubtitleController.Host(){

        @Override
        public boolean isHostAlive() {
            return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
        }

        @Override
        @NonNull
        public Context hostContext() {
            return PlayerActivity.this;
        }

        @Override
        @NonNull
        public String currentTitle() {
            String t = PlayerActivity.this.currentDisplayTitle != null ? PlayerActivity.this.currentDisplayTitle : "";
            if (t.isEmpty() && PlayerActivity.this.toolbar != null && PlayerActivity.this.toolbar.getTitle() != null) {
                t = PlayerActivity.this.toolbar.getTitle().toString();
            }
            if (t.isEmpty() && PlayerActivity.this.currentEntry != null) {
                t = PlayerActivity.this.currentEntry.optString("name", "");
            }
            if (t.isEmpty() && PlayerActivity.this.currentUrl != null) {
                t = LinkStore.autoName(PlayerActivity.this.currentUrl);
            }
            return t;
        }

        @Override
        public long entryId() {
            return PlayerActivity.this.entryId;
        }

        @Override
        public void setLoading(boolean visible, String message) {
            if (PlayerActivity.this.loadingHelper != null) {
                if (visible) {
                    PlayerActivity.this.loadingHelper.show(message != null ? message : "", false);
                } else {
                    PlayerActivity.this.loadingHelper.hide();
                }
            }
        }

        @Override
        public void onSubtitleApplied(File srtFile, File vttFile, String releaseName) {
            PlayerActivity.this.activeStremioSubUrl = null;
            PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
            PlayerActivity.this.resetSubtitleAutoSyncSession();
            PlayerActivity.this.clearEmbeddedSubtitleOffset();
            PlayerActivity.this.subtitleOffsetMs = 0L;
            PlayerActivity.this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            PlayerActivity.this.bakedExternalSubtitleOffsetMs = 0L;
            PlayerActivity.this.subtitleOffsetState.resetAll();
            PlayerActivity.this.writeSubtitleSrcFileFrom(srtFile);
            PlayerActivity.this.persistSubtitleOffset();
            PlayerActivity.this.persistSubtitleScaleFactor();
            boolean isAss = SubtitleTextUtil.isAssName(srtFile.getName())
                    || SubtitleTextUtil.isAssName(releaseName);
            String effectiveName = releaseName;
            if (isAss && !SubtitleTextUtil.isAssName(effectiveName)) {
                effectiveName = effectiveName + ".ass";
            }
            String saveKey = PlayerActivity.this.currentSavedSubtitleKey();
            File persistentFile = SavedSubtitleStore.get(PlayerActivity.this)
                    .saveFromFile(saveKey, srtFile, effectiveName);
            File finalSub = (persistentFile != null && persistentFile.exists()) ? persistentFile : srtFile;
            PlayerActivity.this.currentSubtitleUri = Uri.fromFile(finalSub);
            PlayerActivity.this.currentSubtitleName = effectiveName;
            if (PlayerActivity.this.entryId > 0L && PlayerActivity.this.store != null) {
                PlayerActivity.this.store.updateSubtitle(
                        PlayerActivity.this.entryId,
                        PlayerActivity.this.currentSubtitleUri.toString(),
                        effectiveName);
            }
            File fileToApply = vttFile;
            if (isAss || fileToApply == null || !fileToApply.exists()) {
                File prepared = PlayerActivity.this.prepareSubtitleCache(
                        PlayerActivity.this.currentSubtitleUri, effectiveName);
                fileToApply = (prepared != null && prepared.exists()) ? prepared : finalSub;
            }
            PlayerActivity.this.applySubtitleFile(fileToApply, effectiveName);
            PlayerActivity.this.updateSubtitleButtonUI();
        }

        @Override
        public void onSubtitleError(String reason) {
        }

        @Override
        @Nullable
        public EpisodeTitleHelper.EpisodeDisplay currentEpisodeDisplay() {
            return PlayerActivity.this.currentEpisodeDisplay;
        }

        @Override
        @Nullable
        public String currentMediaUrl() {
            return PlayerActivity.this.currentUrl;
        }

        @Override
        public boolean canAiTranslate() {
            return !ArabicContent.enabled() && SrtAiTranslator.hasApiKey(PlayerActivity.this);
        }

        @Override
        public void onSubtitleReadyForAiTranslation(File srtFile, String releaseName) {
            PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
            PlayerActivity.this.writeSubtitleSrcFileFrom(srtFile);
            PlayerActivity.this.currentSubtitleUri = Uri.fromFile(srtFile);
            PlayerActivity.this.currentSubtitleName = releaseName;
            PlayerActivity.this.translateCurrentSubtitleWithAi();
        }
    };
    @Nullable
    private AutoSubtitleController subtitleController;
    @Nullable
    private CastController castController;
    private boolean brightnessBoostActive = false;
    private float brightnessBeforeBoost = -1.0f;
    private TextView statsOverlay = null;
    private final Runnable hideStatsOverlayTask = () -> {
        if (this.statsOverlay != null) {
            this.statsOverlay.setVisibility(8);
        }
    };
    private final Handler m1Handler = new Handler(Looper.getMainLooper());
    private final Runnable epgTickerRunnable = new Runnable(){

        @Override
        public void run() {
            if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                PlayerActivity.this.updateEpgTimeline();
                PlayerActivity.this.m1Handler.postDelayed((Runnable)this, 15000L);
            }
        }
    };

    private float effectivePlaybackSpeed() {
        if (this.isSpeedBoostActive && this.settingsStore != null) {
            return this.settingsStore.getLongPressSpeed();
        }
        return this.currentPlaybackSpeed;
    }

    private void clearSpeedBoost() {
        if (!this.isSpeedBoostActive) {
            return;
        }
        this.isSpeedBoostActive = false;
        this.isLongPressActive = false;
        this.tvIndicatorHold.removeCallbacks(this.hideHoldIndicatorRunnable);
        this.tvIndicatorHold.animate().cancel();
        this.tvIndicatorHold.setAlpha(1.0f);
        this.tvIndicatorHold.setVisibility(8);
        if (this.player != null) {
            this.player.setPlaybackSpeed(this.speedBeforeHold);
            this.currentPlaybackSpeed = this.speedBeforeHold;
            // إعادة محاذاة فورية للعارضين بعد فترة تسريع طويلة لضمان تطابق الترجمة مع الصوت
            if (!this.isCurrentStreamLive()
                    && this.player.getPlaybackState() == Player.STATE_READY
                    && SystemClock.elapsedRealtime() - this.speedBoostStartRealtimeMs >= 1500L) {
                this.player.seekTo(this.player.getCurrentPosition());
            }
        }
        if (this.btnSpeed != null) {
            this.btnSpeed.setText((CharSequence)PlayerProControlSheet.formatProSpeed(this.currentPlaybackSpeed));
        }
        this.updateFinishTimeDisplay();
        this.updateMediaSessionState();
    }

    protected void onCreate(Bundle savedInstanceState) {
        String localPlayUrl;
        long id2;
        this.settingsStore = new SettingsStore((Context)this);
        if (this.settingsStore.isLightTheme()) {
            this.getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        }
        this.setTheme(this.settingsStore.getPlayerThemeResId());
        super.onCreate(savedInstanceState);
        this.getOnBackPressedDispatcher().addCallback(this, this.overlayBackCallback);
        this.openSubtitleLauncher = this.registerForActivityResult((ActivityResultContract)new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri != null) {
                this.handleSubtitleSelected((Uri)uri);
            }
        });
        this.setContentView(R.layout.activity_player);
        this.getWindow().addFlags(128);
        this.applyFullscreen();
        this.store = new LinkStore((Context)this);
        this.touchSlop = ViewConfiguration.get((Context)this).getScaledTouchSlop();
        this.audioManager = (AudioManager)this.getSystemService("audio");
        this.currentPlaybackSpeed = this.settingsStore.getDefaultSpeed();
        PlaybackPrefs proPrefs = PlaybackPrefs.get((Context)this);
        this.skipSilenceEnabled = proPrefs.isSkipSilenceEnabled();
        this.eyeCareLevel = proPrefs.getEyeCareLevel();
        String url = null;
        String customName = this.getIntent().getStringExtra("name");
        this.parseStremioIntentExtras();
        if ((customName == null || customName.trim().isEmpty())
                && this.stremioTitle != null && !this.stremioTitle.isEmpty()) {
            if (this.stremioSeason > 0 && this.stremioEpisode > 0) {
                customName = this.stremioTitle + String.format(Locale.US, " S%02dE%02d", this.stremioSeason, this.stremioEpisode);
            } else {
                customName = this.stremioTitle;
            }
        }
        JSONObject entry = null;
        if (this.getIntent().hasExtra("id") && (entry = this.store.get(id2 = this.getIntent().getLongExtra("id", -1L))) != null) {
            url = entry.optString("url");
        }
        if (this.getIntent().getStringExtra("url") != null) {
            url = this.getIntent().getStringExtra("url");
        }
        if (url == null && this.getIntent().getData() != null) {
            url = this.getIntent().getData().toString();
        }
        String explicitIntentLocalPath = PlayerActivity.nonEmpty(this.getIntent().getStringExtra("local_path"));
        if (url != null && !url.isEmpty()
                && (localPlayUrl = MediaPlayResolver.resolveLocalPlayUrl((Context)this, url, customName)) != null
                && !localPlayUrl.isEmpty()) {
            url = localPlayUrl;
            explicitIntentLocalPath = null;
        }
        if (url != null && !url.isEmpty()) {
            String sanitizedLiveUrl = LiveStreamHelper.sanitizeXtreamLiveUrl(url);
            if (sanitizedLiveUrl != null && !sanitizedLiveUrl.equals(url)) {
                url = sanitizedLiveUrl;
                if (entry != null) {
                    long entryIdToFix = entry.optLong("id", -1L);
                    if (entryIdToFix >= 0L) {
                        this.store.updateUrl(entryIdToFix, url);
                    }
                }
            }
        }
        boolean hasTorrentHash = this.stremioInfoHash != null && !this.stremioInfoHash.isEmpty();
        if ((url == null || url.isEmpty()) && !hasTorrentHash) {
            this.finish();
            return;
        }
        this.stremioTorrentMode = (url == null || url.isEmpty()) && hasTorrentHash;
        this.currentUrl = this.stremioTorrentMode ? null : url;
        this.stremioActiveStreamUrl = (!this.stremioTorrentMode && this.currentUrl != null
                && !StremioClient.isLoopbackUrl(this.currentUrl)) ? this.currentUrl : null;
        this.currentLocalPath = explicitIntentLocalPath;
        this.customHttpHeaders = PlayerExtrasHelper.extractHttpHeaders(this.getIntent());
        this.sidecarSubtitleUrl = PlayerExtrasHelper.extractSidecarSubtitleUrl(this.getIntent());
        this.sidecarSubtitleName = PlayerExtrasHelper.extractSidecarSubtitleName(this.getIntent());
        this.sidecarSubtitleMime = PlayerExtrasHelper.extractSidecarSubtitleMime(this.getIntent());
        this.syncSeries = this.getIntent().getStringExtra("series");
        this.syncEp = this.getIntent().getStringExtra("ep_num");
        this.posKey = this.getIntent().getStringExtra("key");
        this.syncSeason = this.getIntent().getStringExtra("season");
        if (PlayerActivity.nonEmpty(this.syncSeries) == null && this.stremioTitle != null
                && (this.stremioSeason > 0 || this.stremioEpisode > 0)) {
            this.syncSeries = this.stremioTitle;
        }
        if (PlayerActivity.nonEmpty(this.syncSeason) == null && this.stremioSeason > 0) {
            this.syncSeason = String.valueOf(this.stremioSeason);
        }
        if (PlayerActivity.nonEmpty(this.syncEp) == null && this.stremioEpisode > 0) {
            this.syncEp = String.valueOf(this.stremioEpisode);
        }
        if (PlayerActivity.nonEmpty(this.posKey) == null && this.stremioId != null && !this.stremioId.isEmpty()) {
            this.posKey = "stremio:" + this.effectiveStremioType() + ":" + this.stremioId;
        }
        this.iptvEpUrls = this.getIntent().getStringArrayListExtra("ep_urls");
        this.iptvEpNames = this.getIntent().getStringArrayListExtra("ep_names");
        this.iptvEpIds = this.getIntent().getStringArrayListExtra("ep_ids");
        this.iptvEpNums = this.getIntent().getStringArrayListExtra("ep_nums");
        this.iptvEpIndex = this.getIntent().getIntExtra("ep_index", -1);
        this.m1SubId = this.getIntent().getLongExtra("sub_id", -1L);
        if (this.m1SubId <= 0L) {
            this.m1SubId = IptvStore.currentSubId();
        }
        this.m1CatId = this.getIntent().getStringExtra("cat_id");
        this.m1ChannelId = this.getIntent().getStringExtra("channel_id");
        this.m1EpgId = this.getIntent().getStringExtra("epg_id");
        if (this.m1ChannelId == null && this.posKey != null && this.posKey.startsWith("iptv:live:")) {
            this.m1ChannelId = this.posKey.substring("iptv:live:".length());
        }
        this.loadLiveSubscriptionContext();
        this.deriveEpisodeIdentity(customName, this.currentUrl != null ? this.currentUrl : "", this.syncSeries, this.syncEp, this.syncSeason, this.posKey);
        if (entry == null && !this.stremioTorrentMode && url != null && !url.isEmpty()) {
            String nameToSave = customName != null && !customName.trim().isEmpty() ? customName.trim() : LinkStore.autoName(url);
            long id3 = this.store.add(nameToSave, url);
            entry = this.store.get(id3);
        }
        this.entryId = entry != null ? entry.optLong("id") : -1L;
        long seekPos = this.getIntent().getLongExtra("pos", -1L);
        if (seekPos <= 0L && this.stremioResumeMs > 0L) {
            seekPos = this.stremioResumeMs;
        }
        if (seekPos < 0L && entry != null) {
            seekPos = entry.optLong("pos");
        }
        long localTs = entry != null ? entry.optLong("ts", 0L) : 0L;
        SyncManager syncMgr = new SyncManager((Context)this);
        JSONObject remotePos = syncMgr.getPos(this.posKey);
        if (remotePos != null) {
            long rPos = remotePos.optLong("pos", -1L);
            long rTs = remotePos.optLong("ts", 0L);
            if (rPos > 0L && rTs >= localTs) {
                seekPos = rPos;
            }
        }
        this.currentEntry = entry;
        View loadingContainer = this.findViewById(R.id.layout_unified_loading);
        TextView tvLoadingText = (TextView)this.findViewById(R.id.unified_loading_text);
        if (loadingContainer != null && tvLoadingText != null) {
            this.loadingHelper = new UnifiedLoadingHelper(loadingContainer, tvLoadingText, new View[0]);
        }
        this.initViews(entry, this.currentUrl != null ? this.currentUrl : "", customName);
        this.initGestures();
        this.initMediaSession();
        if (this.stremioTorrentMode) {
            this.pendingTorrentSeekPos = seekPos;
            this.startStremioTorrentStream();
        } else {
            this.initPlayer(url, seekPos);
            this.checkAndApplyRememberedSubtitle(this.entryId);
            if (this.currentSubtitleUri == null && this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty()) {
                this.currentSubtitleName = this.sidecarSubtitleName != null ? this.sidecarSubtitleName : T.tr("ترجمة خارجية", "External subtitle");
                this.bakedExternalSubtitleOffsetMs = 0L;
                this.subtitleOffsetMs = this.loadSavedSubtitleOffset();
                this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
                this.syncExternalSubtitleLiveOffset();
                if (this.btnSubtitle != null) {
                    this.btnSubtitle.setColorFilter(this.activePrimaryColor());
                }
            }
        }
        this.maybePrefetchStremioSubtitlesInBackground();
        this.maybeResolveNextStremioEpisodeInBackground();
        this.updateNavigationCandidates();
        this.loadSkipIntroPref();
        this.initM1LiveFeatures();
        this.registerPipActionReceiver();
    }

    private void registerPipActionReceiver() {
        if (this.pipReceiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(ACTION_PIP_PLAY_PAUSE);
            filter.addAction(ACTION_PIP_REWIND);
            filter.addAction(ACTION_PIP_FORWARD);
            filter.addAction(ACTION_PIP_NEXT);
            ContextCompat.registerReceiver((Context)this, this.pipActionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
            this.pipReceiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private static void performLightHaptic(@Nullable View v) {
        if (v != null) {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    private void applyFullscreen() {
        WindowCompat.setDecorFitsSystemWindows((Window)this.getWindow(), (boolean)false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = this.getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            this.getWindow().setAttributes(lp);
        }
        WindowInsetsControllerCompat insetsController = WindowCompat.getInsetsController((Window)this.getWindow(), (View)this.getWindow().getDecorView());
        if (insetsController != null) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars());
            insetsController.setSystemBarsBehavior(2);
        }
        View root = this.findViewById(R.id.player_root);
        if (root != null) {
            ViewCompat.requestApplyInsets(root);
        }
    }

    private void initViews(JSONObject entry, String url, String customName) {
        View btnPopcorn;
        View btnLaugh;
        View btnHeart;
        View btnFire;
        View btnStats;
        this.topBar = this.findViewById(R.id.top_bar);
        this.topBarHeaderRow = this.findViewById(R.id.top_bar_header_row);
        this.scrollTopActions = this.findViewById(R.id.scroll_top_actions);
        this.bottomControls = this.findViewById(R.id.bottom_controls);
        this.touchOverlay = this.findViewById(R.id.touch_overlay);
        this.tvPosition = (TextView)this.findViewById(R.id.tv_position);
        this.tvDuration = (TextView)this.findViewById(R.id.tv_duration);
        this.layoutBubbleContainer = this.findViewById(R.id.layout_bubble_container);
        this.layoutSeekPreviewCard = this.findViewById(R.id.layout_seek_preview_card);
        this.seekPreviewFrameBox = this.findViewById(R.id.seek_preview_frame_box);
        this.ivSeekPreview = (ImageView)this.findViewById(R.id.iv_seek_preview);
        this.pbSeekPreview = (ProgressBar)this.findViewById(R.id.pb_seek_preview);
        this.tvPreviewBubble = (TextView)this.findViewById(R.id.tv_preview_bubble);
        this.tvPreviewDelta = (TextView)this.findViewById(R.id.tv_preview_delta);
        this.cardGesturePreview = this.findViewById(R.id.card_gesture_preview);
        this.ivGesturePreview = (ImageView)this.findViewById(R.id.iv_gesture_preview);
        this.seekBar = (SeekBar)this.findViewById(R.id.seek_bar);
        this.btnPlayPause = (ImageButton)this.findViewById(R.id.btn_play_pause);
        this.btnSpeed = (MaterialButton)this.findViewById(R.id.btn_speed);
        this.btnSettings = (ImageButton)this.findViewById(R.id.btn_settings);
        this.btnSubtitle = (ImageButton)this.findViewById(R.id.btn_subtitle);
        this.tvSubtitleStremioBadge = (TextView)this.findViewById(R.id.tv_subtitle_stremio_badge);
        this.btnSubtitleSyncQuick = (MaterialButton)this.findViewById(R.id.btn_subtitle_sync_quick);
        this.btnSubtitleAuto = (ImageButton)this.findViewById(R.id.btn_subtitle_auto);
        this.layoutTorrentLoading = this.findViewById(R.id.layout_torrent_loading);
        this.tvTorrentTitle = (TextView)this.findViewById(R.id.tv_torrent_title);
        this.tvTorrentStatus = (TextView)this.findViewById(R.id.tv_torrent_status);
        this.pbTorrentBuffer = (ProgressBar)this.findViewById(R.id.pb_torrent_buffer);
        this.tvTorrentStats = (TextView)this.findViewById(R.id.tv_torrent_stats);
        this.btnTorrentCancel = (MaterialButton)this.findViewById(R.id.btn_torrent_cancel);
        if (this.btnTorrentCancel != null) {
            UiPolish.attachSpringTouch(this.btnTorrentCancel);
            this.btnTorrentCancel.setOnClickListener(v -> {
                performLightHaptic(v);
                this.stopStremioTorrentIfActive();
                this.finish();
            });
        }
        this.liveAiSubtitleView = (SubtitleView)this.findViewById(R.id.live_ai_subtitle_view);
        if (this.btnSubtitleAuto != null) {
            this.btnSubtitleAuto.setVisibility(8);
        }
        this.btnEqualizer = (ImageButton)this.findViewById(R.id.btn_equalizer);
        this.btnAudioQuickSwitch = (ImageButton)this.findViewById(R.id.btn_audio_quick_switch);
        if (this.btnAudioQuickSwitch != null) {
            UiPolish.attachSpringTouch(this.btnAudioQuickSwitch);
            this.btnAudioQuickSwitch.setOnClickListener(v -> {
                performLightHaptic(v);
                this.cycleAudioTrack();
            });
            this.btnAudioQuickSwitch.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showAudioTrackDialog();
                return true;
            });
        }
        this.btnChannelDrawer = (ImageButton)this.findViewById(R.id.btn_channel_drawer);
        if (this.btnChannelDrawer != null) {
            UiPolish.attachSpringTouch(this.btnChannelDrawer);
            this.btnChannelDrawer.setOnClickListener(v -> {
                performLightHaptic(v);
                this.toggleChannelDrawer();
            });
        }
        this.btnMultiView = (ImageButton)this.findViewById(R.id.btn_multiview);
        if (this.btnMultiView != null) {
            UiPolish.attachSpringTouch(this.btnMultiView);
            this.btnMultiView.setOnClickListener(v -> {
                performLightHaptic(v);
                this.openMultiView();
            });
        }
        this.layoutEpgBanner = this.findViewById(R.id.layout_epg_banner);
        this.tvEpgNowTitle = (TextView)this.findViewById(R.id.tv_epg_now_title);
        this.tvEpgRemaining = (TextView)this.findViewById(R.id.tv_epg_remaining);
        this.pbEpgProgress = (ProgressBar)this.findViewById(R.id.pb_epg_progress);
        this.tvEpgNextTitle = (TextView)this.findViewById(R.id.tv_epg_next_title);
        if (this.layoutEpgBanner != null) {
            this.layoutEpgBanner.setOnClickListener(v -> this.openEpgActivity());
        }
        this.layoutChannelDrawerContainer = (FrameLayout)this.findViewById(R.id.layout_channel_drawer_container);
        this.cardChannelDrawer = this.findViewById(R.id.card_channel_drawer);
        this.viewDrawerScrim = this.findViewById(R.id.view_drawer_scrim);
        this.etDrawerSearch = (EditText)this.findViewById(R.id.et_drawer_search);
        this.recyclerDrawerChannels = (RecyclerView)this.findViewById(R.id.recycler_drawer_channels);
        View btnCloseDrawer = this.findViewById(R.id.btn_close_drawer);
        if (this.viewDrawerScrim != null) {
            this.viewDrawerScrim.setOnClickListener(v -> this.hideChannelDrawer());
        }
        if (btnCloseDrawer != null) {
            UiPolish.attachSpringTouch(btnCloseDrawer);
            btnCloseDrawer.setOnClickListener(v -> {
                performLightHaptic(v);
                this.hideChannelDrawer();
            });
        }
        this.btnSkipIntro = (MaterialButton)this.findViewById(R.id.btn_skip_intro);
        this.btnLock = (ImageButton)this.findViewById(R.id.btn_lock);
        this.tvLockPill = (TextView)this.findViewById(R.id.tv_lock_pill);
        this.tvSleepTimerPill = (TextView)this.findViewById(R.id.tv_sleep_timer_pill);
        this.tvClockBatteryPill = (TextView)this.findViewById(R.id.tv_clock_battery_pill);
        this.layoutCenterTransport = this.findViewById(R.id.layout_center_transport);
        this.btnRewind = (MaterialButton)this.findViewById(R.id.btn_rewind);
        this.btnForward = (MaterialButton)this.findViewById(R.id.btn_forward);
        this.tvFinishTime = (TextView)this.findViewById(R.id.tv_finish_time);
        this.tvAbLoopPill = (TextView)this.findViewById(R.id.tv_ab_loop_pill);
        this.btnAbLoop = (ImageButton)this.findViewById(R.id.btn_ab_loop);
        this.btnBookmark = (ImageButton)this.findViewById(R.id.btn_bookmark);
        this.btnScreenshot = (ImageButton)this.findViewById(R.id.btn_screenshot);
        this.eyeCareOverlay = this.findViewById(R.id.eye_care_overlay);
        this.applyEyeCareOverlay();
        this.btnAudioOnly = (ImageButton)this.findViewById(R.id.btn_audio_only);
        this.btnChannelRecall = (ImageButton)this.findViewById(R.id.btn_channel_recall);
        this.layoutAudioOnlyOverlay = this.findViewById(R.id.layout_audio_only_overlay);
        this.tvAudioOnlyTitle = (TextView)this.findViewById(R.id.tv_audio_only_title);
        this.btnAudioOnlyPlayPause = (ImageButton)this.findViewById(R.id.btn_audio_only_play_pause);
        this.btnAudioOnlySleep = (ImageButton)this.findViewById(R.id.btn_audio_only_sleep);
        this.btnExitAudioOnly = (MaterialButton)this.findViewById(R.id.btn_exit_audio_only);
        this.tvBitratePill = (TextView)this.findViewById(R.id.tv_bitrate_pill);
        this.tvTorrentStatsPill = (TextView)this.findViewById(R.id.tv_torrent_stats_pill);
        this.btnStremioStreams = (MaterialButton)this.findViewById(R.id.btn_stremio_streams);
        this.layoutStremioNextPrompt = this.findViewById(R.id.layout_stremio_next_prompt);
        this.pbStremioNextLoading = (ProgressBar)this.findViewById(R.id.pb_stremio_next_loading);
        this.tvStremioNextLabel = (TextView)this.findViewById(R.id.tv_stremio_next_label);
        this.tvStremioNextSubtitle = (TextView)this.findViewById(R.id.tv_stremio_next_subtitle);
        View btnStremioNextPlay = this.findViewById(R.id.btn_stremio_next_play);
        View btnStremioNextDismiss = this.findViewById(R.id.btn_stremio_next_dismiss);
        if (this.btnStremioStreams != null) {
            this.btnStremioStreams.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showStremioStreamSwitchSheet();
                this.resetAutoHideControls();
            });
            UiPolish.attachSpringTouch(this.btnStremioStreams);
        }
        if (this.tvTorrentStatsPill != null) {
            this.tvTorrentStatsPill.setOnClickListener(v -> {
                performLightHaptic(v);
                if (this.stremioId != null && !this.stremioId.isEmpty()) {
                    this.showStremioStreamSwitchSheet();
                } else {
                    this.showVideoInfoDialog();
                }
                this.resetAutoHideControls();
            });
            UiPolish.enableTabularNums(this.tvTorrentStatsPill);
        }
        if (btnStremioNextPlay != null) {
            UiPolish.attachSpringTouch(btnStremioNextPlay);
            btnStremioNextPlay.setOnClickListener(v -> {
                performLightHaptic(v);
                this.triggerStremioBingeNextEpisode();
            });
        }
        if (this.layoutStremioNextPrompt != null) {
            this.layoutStremioNextPrompt.setOnClickListener(v -> {
                performLightHaptic(v);
                this.triggerStremioBingeNextEpisode();
            });
        }
        if (btnStremioNextDismiss != null) {
            UiPolish.attachSpringTouch(btnStremioNextDismiss);
            btnStremioNextDismiss.setOnClickListener(v -> {
                performLightHaptic(v);
                this.hideStremioNextPrompt(true);
            });
        }
        this.updateStremioStreamsButtonVisibility();
        this.btnPrevEpisode = (ImageButton)this.findViewById(R.id.btn_prev_episode);
        this.btnNextEpisode = (ImageButton)this.findViewById(R.id.btn_next_episode);
        this.btnSleep = (ImageButton)this.findViewById(R.id.btn_sleep);
        this.btnWatchParty = (ImageButton)this.findViewById(R.id.btn_watch_party);
        if (!ArabicContent.enabled()) {
            // empty if block
        }
        if (this.btnWatchParty != null) {
            this.btnWatchParty.setVisibility(8);
        }
        this.btnPip = (ImageButton)this.findViewById(R.id.btn_pip);
        this.btnDownloadPlayer = (ImageButton)this.findViewById(R.id.btn_download_player);
        this.btnCast = (MediaRouteButton)this.findViewById(R.id.btn_cast);
        this.layoutPartyReactions = this.findViewById(R.id.layout_party_reactions);
        this.tvPartyBadge = (TextView)this.findViewById(R.id.tv_party_badge);
        this.flyingEmojiContainer = (FrameLayout)this.findViewById(R.id.flying_emoji_container);
        this.layoutErrorPanel = this.findViewById(R.id.layout_error_panel);
        this.tvErrorMessage = (TextView)this.findViewById(R.id.tv_error_message);
        this.btnErrorRetry = (MaterialButton)this.findViewById(R.id.btn_error_retry);
        this.btnErrorBack = (MaterialButton)this.findViewById(R.id.btn_error_back);
        this.autoNextChip = this.findViewById(R.id.layout_auto_next_chip);
        this.tvAutoNextName = (TextView)this.findViewById(R.id.tv_auto_next_name);
        this.tvAutoNextCount = (TextView)this.findViewById(R.id.tv_auto_next_count);
        this.pbAutoNext = (CircularProgressIndicator)this.findViewById(R.id.pb_auto_next);
        View btnAutoNextPlay = this.findViewById(R.id.btn_auto_next_play);
        View btnAutoNextClose = this.findViewById(R.id.btn_auto_next_close);
        if (btnAutoNextPlay != null) {
            UiPolish.attachSpringTouch(btnAutoNextPlay);
            btnAutoNextPlay.setOnClickListener(v -> {
                performLightHaptic(v);
                this.cancelAutoNextCountdown();
                this.playNextEpisode();
            });
        }
        if (btnAutoNextClose != null) {
            UiPolish.attachSpringTouch(btnAutoNextClose);
            btnAutoNextClose.setOnClickListener(v -> {
                performLightHaptic(v);
                this.cancelAutoNextCountdown();
                this.autoNextDismissed = true;
            });
        }
        this.tvIndicatorSeek = (TextView)this.findViewById(R.id.tv_indicator_seek);
        this.tvIndicatorGesture = (TextView)this.findViewById(R.id.tv_indicator_gesture);
        this.tvIndicatorSpeed = (TextView)this.findViewById(R.id.tv_indicator_speed);
        this.ivIndicatorPlayPause = (ImageView)this.findViewById(R.id.iv_indicator_play_pause);
        this.tvIndicatorHold = (TextView)this.findViewById(R.id.tv_indicator_hold);
        this.layoutIndicatorVolume = this.findViewById(R.id.layout_indicator_volume);
        this.tvVolumeHudIcon = (TextView)this.findViewById(R.id.tv_volume_hud_icon);
        this.tvVolumeHudText = (TextView)this.findViewById(R.id.tv_volume_hud_text);
        this.pbVolumeHud = (ProgressBar)this.findViewById(R.id.pb_volume_hud);
        this.tvVolumeHudBadge = (TextView)this.findViewById(R.id.tv_volume_hud_badge);
        this.toolbar = (MaterialToolbar)this.findViewById(R.id.toolbar);
        String title = customName != null && !customName.isEmpty() ? customName : (entry != null ? entry.optString("name") : LinkStore.autoName(url));
        this.applyToolbarHeader(title, url);
        ImageButton btnSummary = (ImageButton)this.findViewById(R.id.btn_summary);
        if (btnSummary != null) {
            UiPolish.attachSpringTouch(btnSummary);
            btnSummary.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showEpisodeSummary(this.currentDisplayTitle);
            });
        }
        this.toolbar.setNavigationOnClickListener(v -> {
            performLightHaptic(v);
            this.finish();
        });
        this.btnSpeed.setText((CharSequence)PlayerProControlSheet.formatProSpeed(this.currentPlaybackSpeed));
        this.btnSpeed.setOnClickListener(v -> {
            performLightHaptic(v);
            this.cycleSpeed();
        });
        this.btnSpeed.setOnLongClickListener(v -> {
            performLightHaptic(v);
            this.showPlayerProControlSheet();
            this.resetAutoHideControls();
            return true;
        });
        this.btnQuality = (MaterialButton)this.findViewById(R.id.btn_quality);
        this.qualityMode = this.getSharedPreferences("myplyr_settings", 0).getInt(KEY_QUALITY_MODE, -1);
        this.updateQualityLabel();
        this.btnQuality.setOnClickListener(v -> {
            performLightHaptic(v);
            this.showQualityDialog();
        });
        this.btnQuality.setOnLongClickListener(v -> {
            performLightHaptic(v);
            this.showVideoInfoDialog();
            return true;
        });
        this.initAspectRatioControl();
        this.loadAspectRatioPref();
        if (this.tvBitratePill != null) {
            this.tvBitratePill.setOnClickListener(v -> {
                this.showVideoInfoDialog();
                this.resetAutoHideControls();
            });
            this.tvBitratePill.setOnLongClickListener(v -> {
                this.showSpeedTestDialog();
                this.resetAutoHideControls();
                return true;
            });
        }
        this.btnPlayPause.setOnClickListener(v -> {
            performLightHaptic(v);
            this.togglePlayPause();
        });
        if (this.btnRewind != null) {
            this.btnRewind.setOnClickListener(v -> {
                performLightHaptic(v);
                this.seekRelative(-10);
                this.resetAutoHideControls();
            });
        }
        if (this.btnForward != null) {
            this.btnForward.setOnClickListener(v -> {
                performLightHaptic(v);
                this.seekRelative(10);
                this.resetAutoHideControls();
            });
        }
        UiPolish.enableTabularNums(this.tvPosition, this.tvDuration, this.tvFinishTime,
                this.tvClockBatteryPill, this.tvSleepTimerPill, this.tvAbLoopPill, this.tvBitratePill,
                this.tvPreviewBubble, this.tvPreviewDelta, this.tvIndicatorSeek, this.tvIndicatorGesture,
                this.tvIndicatorSpeed, this.tvVolumeHudText, this.tvAutoNextCount, this.tvEpgRemaining);
        UiPolish.attachSpringTouch(this.btnSpeed);
        UiPolish.attachSpringTouch(this.btnQuality);
        UiPolish.attachSpringTouch(this.btnAspectRatio);
        UiPolish.attachSpringTouch(this.btnSkipIntro);
        UiPolish.attachSpringTouch(this.btnPlayPause);
        UiPolish.attachSpringTouch(this.btnRewind);
        UiPolish.attachSpringTouch(this.btnForward);
        UiPolish.attachSpringTouch(this.tvLockPill);
        UiPolish.attachSpringTouch(this.btnAbLoop);
        UiPolish.attachSpringTouch(this.btnBookmark);
        UiPolish.attachSpringTouch(this.btnScreenshot);
        UiPolish.attachSpringTouch(this.btnAudioOnly);
        UiPolish.attachSpringTouch(this.btnChannelRecall);
        UiPolish.attachSpringTouch(this.btnSubtitle);
        UiPolish.attachSpringTouch(this.btnSubtitleSyncQuick);
        UiPolish.attachSpringTouch(this.btnEqualizer);
        UiPolish.attachSpringTouch(this.btnLock);
        UiPolish.attachSpringTouch(this.btnSleep);
        UiPolish.attachSpringTouch(this.btnPip);
        UiPolish.attachSpringTouch(this.btnAudioOnlyPlayPause);
        UiPolish.attachSpringTouch(this.btnExitAudioOnly);
        int focusColor = this.activePrimaryColor();
        for (View iconCtrl : new View[]{
                this.btnPlayPause, this.btnRewind, this.btnForward, this.btnSubtitle,
                this.btnSubtitleAuto, this.btnEqualizer, this.btnAudioQuickSwitch,
                this.btnAbLoop, this.btnBookmark, this.btnScreenshot, this.btnAudioOnly, this.btnChannelRecall,
                this.btnLock, this.btnSleep, this.btnPip, this.btnSettings,
                this.btnPrevEpisode, this.btnNextEpisode, this.btnWatchParty,
                this.btnDownloadPlayer, this.btnCast, this.btnChannelDrawer,
                this.btnMultiView, this.btnAudioOnlyPlayPause, this.btnAudioOnlySleep,
                this.findViewById(R.id.btn_back), this.findViewById(R.id.btn_close_drawer),
                this.findViewById(R.id.btn_summary), this.findViewById(R.id.btn_brightness_boost),
                this.findViewById(R.id.btn_stats)}) {
            UiPolish.attachFocusRing(iconCtrl, focusColor, 24.0f);
        }
        for (View pillCtrl : new View[]{
                this.btnSpeed, this.btnQuality, this.btnAspectRatio, this.btnSkipIntro,
                this.btnSubtitleSyncQuick, this.btnStremioStreams, this.btnExitAudioOnly,
                this.tvLockPill, this.tvSleepTimerPill, this.btnTorrentCancel,
                this.btnErrorRetry, this.btnErrorBack}) {
            UiPolish.attachFocusRing(pillCtrl, focusColor, 20.0f);
        }
        this.updateClockAndBatteryPill(true);
        this.updateCenterTransportButtonsVisibility();
        this.updateActiveControlTints();
        this.btnSettings.setOnClickListener(v -> {
            performLightHaptic(v);
            this.startActivity(new Intent((Context)this, SettingsActivity.class));
            this.resetAutoHideControls();
        });
        this.tvSleepTimerPill.setOnClickListener(v -> {
            performLightHaptic(v);
            this.showSleepTimerDialog();
            this.resetAutoHideControls();
        });
        this.btnSleep.setOnClickListener(v -> {
            performLightHaptic(v);
            this.showSleepTimerDialog();
            this.resetAutoHideControls();
        });
        View btnBrightnessBoost = this.findViewById(R.id.btn_brightness_boost);
        if (btnBrightnessBoost != null) {
            UiPolish.attachSpringTouch(btnBrightnessBoost);
            btnBrightnessBoost.setOnClickListener(v -> {
                performLightHaptic(v);
                this.toggleBrightnessBoost();
            });
        }
        if ((btnStats = this.findViewById(R.id.btn_stats)) != null) {
            UiPolish.attachSpringTouch(btnStats);
            btnStats.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showStatsForNerds();
                this.resetAutoHideControls();
            });
            btnStats.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showSpeedTestDialog();
                this.resetAutoHideControls();
                return true;
            });
        }
        this.compactControlsIfNarrow();
        if (this.btnWatchParty != null) {
            this.btnWatchParty.setOnClickListener(v -> {});
        }
        if ((btnFire = this.findViewById(R.id.btn_emoji_fire)) != null) {
            btnFire.setOnClickListener(v -> this.onEmojiClicked("\ud83d\udd25"));
        }
        if ((btnHeart = this.findViewById(R.id.btn_emoji_heart)) != null) {
            btnHeart.setOnClickListener(v -> this.onEmojiClicked("\u2764\ufe0f"));
        }
        if ((btnLaugh = this.findViewById(R.id.btn_emoji_laugh)) != null) {
            btnLaugh.setOnClickListener(v -> this.onEmojiClicked("\ud83d\ude02"));
        }
        if ((btnPopcorn = this.findViewById(R.id.btn_emoji_popcorn)) != null) {
            btnPopcorn.setOnClickListener(v -> this.onEmojiClicked("\ud83c\udf7f"));
        }
        if (this.layoutPartyReactions != null) {
            this.layoutPartyReactions.setVisibility(8);
        }
        if (this.tvPartyBadge != null) {
            this.tvPartyBadge.setVisibility(8);
        }
        if (this.btnPrevEpisode != null) {
            UiPolish.attachSpringTouch(this.btnPrevEpisode);
            this.btnPrevEpisode.setOnClickListener(v -> {
                performLightHaptic(v);
                this.playPrevEpisode();
                this.resetAutoHideControls();
            });
        }
        UiPolish.attachSpringTouch(this.btnNextEpisode);
        this.btnNextEpisode.setOnClickListener(v -> {
            performLightHaptic(v);
            this.playNextEpisode();
            this.resetAutoHideControls();
        });
        if (this.btnSubtitle != null) {
            this.btnSubtitle.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showStremioSubtitleSheet();
                this.resetAutoHideControls();
            });
            this.btnSubtitle.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.toggleSubtitleSyncBar();
                return true;
            });
        }
        if (this.btnSubtitleSyncQuick != null) {
            this.btnSubtitleSyncQuick.setOnClickListener(v -> {
                performLightHaptic(v);
                this.toggleSubtitleSyncBar();
            });
            this.btnSubtitleSyncQuick.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showSubtitleSyncBar();
                this.performOneTapVoiceSync();
                return true;
            });
        }
        this.initSubtitleSyncBar();
        this.setupTopHeaderResponsiveWidth();
        this.setupPlayerWindowInsets();
        if (this.btnSubtitleAuto != null) {
            this.btnSubtitleAuto.setOnClickListener(v -> {
                this.searchAutoSubtitles();
                this.resetAutoHideControls();
            });
        }
        if (this.btnDownloadPlayer != null) {
            UiPolish.attachSpringTouch(this.btnDownloadPlayer);
            this.btnDownloadPlayer.setOnClickListener(v -> {
                performLightHaptic(v);
                this.startDownloadFromPlayer();
                this.resetAutoHideControls();
            });
        }
        this.updateDownloadButtonVisibility();
        this.initCast();
        if (this.btnEqualizer != null) {
            this.btnEqualizer.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showEqualizerBottomSheet();
                this.resetAutoHideControls();
            });
            this.btnEqualizer.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showAudioTrackDialog();
                return true;
            });
        }
        if (this.btnLock != null) {
            this.btnLock.setOnClickListener(v -> {
                performLightHaptic(v);
                this.setControlsLocked(true);
            });
        }
        if (this.btnAbLoop != null) {
            this.btnAbLoop.setOnClickListener(v -> {
                performLightHaptic(v);
                this.onAbLoopQuickAction();
                this.resetAutoHideControls();
            });
            this.btnAbLoop.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showAbLoopDialog();
                this.resetAutoHideControls();
                return true;
            });
        }
        if (this.btnBookmark != null) {
            this.btnBookmark.setOnClickListener(v -> {
                performLightHaptic(v);
                this.onQuickAddBookmarkClicked();
                this.resetAutoHideControls();
            });
            this.btnBookmark.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showVideoBookmarkSheet();
                this.resetAutoHideControls();
                return true;
            });
        }
        if (this.tvAbLoopPill != null) {
            this.tvAbLoopPill.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showAbLoopDialog();
                this.resetAutoHideControls();
            });
        }
        if (this.btnScreenshot != null) {
            this.btnScreenshot.setOnClickListener(v -> {
                performLightHaptic(v);
                this.captureCleanScreenshot();
                this.resetAutoHideControls();
            });
        }
        if (this.btnAudioOnly != null) {
            this.btnAudioOnly.setOnClickListener(v -> {
                performLightHaptic(v);
                this.setAudioOnlyMode(!this.isAudioOnlyMode);
            });
        }
        if (this.btnAudioOnlyPlayPause != null) {
            this.btnAudioOnlyPlayPause.setOnClickListener(v -> {
                performLightHaptic(v);
                this.togglePlayPause();
            });
        }
        if (this.btnAudioOnlySleep != null) {
            UiPolish.attachSpringTouch(this.btnAudioOnlySleep);
            this.btnAudioOnlySleep.setOnClickListener(v -> {
                performLightHaptic(v);
                this.showSleepTimerDialog();
            });
        }
        if (this.btnExitAudioOnly != null) {
            this.btnExitAudioOnly.setOnClickListener(v -> {
                performLightHaptic(v);
                this.setAudioOnlyMode(false);
            });
        }
        if (this.btnChannelRecall != null) {
            this.btnChannelRecall.setOnClickListener(v -> {
                performLightHaptic(v);
                this.recallPreviousChannel();
                this.resetAutoHideControls();
            });
        }
        if (this.tvLockPill != null) {
            this.tvLockPill.setOnClickListener(v -> {
                performLightHaptic(v);
                Toast.makeText((Context)this, (CharSequence)"\u0627\u0644\u0634\u0627\u0634\u0629 \u0645\u0642\u0641\u0644\u0629 \u2014 \u0627\u0636\u063a\u0637 \u0645\u0637\u0648\u0644\u0627\u064b \u0639\u0644\u0649 \u0627\u0644\u0634\u0627\u0631\u0629 \u0644\u0644\u0641\u062a\u062d", (int)0).show();
            });
            this.tvLockPill.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.setControlsLocked(false);
                return true;
            });
        }
        if (this.btnSkipIntro != null) {
            this.btnSkipIntro.setOnClickListener(v -> {
                performLightHaptic(v);
                if (this.player != null && this.skipIntroSec > 0) {
                    this.player.seekTo((long)this.skipIntroSec * 1000L);
                    Toast.makeText((Context)this, (CharSequence)("\u062a\u0645 \u062a\u062e\u0637\u064a " + this.skipIntroSec + " \u062b\u0627\u0646\u064a\u0629"), (int)0).show();
                    this.updateSkipIntroVisibility();
                }
            });
            this.btnSkipIntro.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showSkipIntroSettings();
                return true;
            });
        }
        if (Build.VERSION.SDK_INT >= 26) {
            this.btnPip.setVisibility(0);
            this.btnPip.setOnClickListener(v -> {
                performLightHaptic(v);
                this.enterPipMode();
            });
        } else {
            this.btnPip.setVisibility(8);
        }
        UiPolish.attachSpringTouch(this.btnErrorRetry);
        this.btnErrorRetry.setOnClickListener(v -> {
            performLightHaptic(v);
            if (this.layoutErrorPanel != null) {
                this.layoutErrorPanel.setVisibility(8);
            }
            this.hideSubtitleSyncBar();
            if (this.stremioTorrentMode && this.player == null) {
                this.startStremioTorrentStream();
                return;
            }
            this.directRetryAttempted = false;
            this.audioPrefApplied = false;
            this.embeddedSubPrefApplied = false;
            if (this.player != null) {
                this.player.prepare();
                this.player.play();
            }
        });
        UiPolish.attachSpringTouch(this.btnErrorBack);
        this.btnErrorBack.setOnClickListener(v -> {
            performLightHaptic(v);
            this.finish();
        });
        this.seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){

            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && PlayerActivity.this.player != null) {
                    long dur = PlayerActivity.this.player.getDuration();
                    if (dur > 0L) {
                        long pos = (long)((double)progress * (double)dur / 1000.0);
                        String timeStr = PlayerActivity.formatTime(pos);
                        PlayerActivity.this.tvPosition.setText((CharSequence)timeStr);
                        PlayerActivity.this.updateFinishTimeDisplay(pos, dur);
                        PlayerActivity.this.updateSeekBarPreview(sb, progress, pos, dur);
                    }
                    PlayerActivity.this.resetAutoHideControls();
                }
            }

            public void onStartTrackingTouch(SeekBar sb) {
                PlayerActivity.this.isUserSeeking = true;
                PlayerActivity.this.cancelAutoHideControls();
                PlayerActivity.this.seekStartPosMs = PlayerActivity.this.player != null
                        ? Math.max(0L, PlayerActivity.this.player.getCurrentPosition()) : 0L;
                if (PlayerActivity.this.player != null) {
                    long dur = PlayerActivity.this.player.getDuration();
                    if (dur > 0L) {
                        long pos = (long)((double)sb.getProgress() * (double)dur / 1000.0);
                        PlayerActivity.this.updateSeekBarPreview(sb, sb.getProgress(), pos, dur);
                        return;
                    }
                }
                if (PlayerActivity.this.layoutSeekPreviewCard != null) {
                    PlayerActivity.this.layoutSeekPreviewCard.setVisibility(View.VISIBLE);
                }
            }

            public void onStopTrackingTouch(SeekBar sb) {
                long dur;
                if (PlayerActivity.this.player != null && (dur = PlayerActivity.this.player.getDuration()) > 0L) {
                    long targetPos = (long)((double)sb.getProgress() * (double)dur / 1000.0);
                    PlayerActivity.this.player.seekTo(targetPos);
                    PlayerActivity.this.tvPosition.setText((CharSequence)PlayerActivity.formatTime(targetPos));
                }
                PlayerActivity.this.hideSeekBarPreview();
                PlayerActivity.this.isUserSeeking = false;
                PlayerActivity.this.scheduleAutoHideControls();
            }
        });
    }

    private void syncSeekPreviewSource(long durationMs) {
        String url = this.currentUrl;
        if (!TextUtils.equals(url, this.seekPreviewBoundUrl)) {
            this.seekPreviewBoundUrl = url;
            if (this.ivSeekPreview != null) {
                this.ivSeekPreview.setImageDrawable(null);
            }
            if (this.ivGesturePreview != null) {
                this.ivGesturePreview.setImageDrawable(null);
            }
        }
        Map<String, String> headers = (this.customHttpHeaders != null && !this.customHttpHeaders.isEmpty())
                ? new LinkedHashMap<>(this.customHttpHeaders)
                : new LinkedHashMap<>();
        boolean hasUa = false;
        for (String key : headers.keySet()) {
            if ("User-Agent".equalsIgnoreCase(key)) {
                hasUa = true;
                break;
            }
        }
        if (!hasUa) {
            headers.put("User-Agent", LiveStreamHelper.selectInitialLiveUserAgent(url, this.customHttpHeaders));
        }
        this.seekPreviewLoader.configureSource(this, url, headers, durationMs, this.isCurrentStreamLive());
    }

    private void updateSeekBarPreview(@NonNull SeekBar sb, int progress, long pos, long dur) {
        if (this.tvPreviewBubble != null) {
            this.tvPreviewBubble.setText((CharSequence)PlayerActivity.formatTime(pos));
            this.tvPreviewBubble.setVisibility(View.VISIBLE);
        }
        if (this.tvPreviewDelta != null) {
            String delta = SeekPreviewLoader.formatSignedDelta(pos - this.seekStartPosMs);
            if (!delta.isEmpty()) {
                this.tvPreviewDelta.setText((CharSequence)delta);
                this.tvPreviewDelta.setVisibility(View.VISIBLE);
            } else {
                this.tvPreviewDelta.setVisibility(View.GONE);
            }
        }
        if (this.layoutSeekPreviewCard != null && this.layoutSeekPreviewCard.getVisibility() != View.VISIBLE) {
            this.layoutSeekPreviewCard.animate().cancel();
            this.layoutSeekPreviewCard.setAlpha(0.0f);
            this.layoutSeekPreviewCard.setScaleX(0.95f);
            this.layoutSeekPreviewCard.setScaleY(0.95f);
            this.layoutSeekPreviewCard.setVisibility(View.VISIBLE);
            this.layoutSeekPreviewCard.animate()
                    .alpha(1.0f)
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(140L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }
        this.syncSeekPreviewSource(dur);
        if (this.seekPreviewFrameBox != null && this.ivSeekPreview != null) {
            if (this.seekPreviewLoader.isPreviewAvailable()) {
                this.seekPreviewFrameBox.setVisibility(View.VISIBLE);
                android.graphics.Bitmap cached = this.seekPreviewLoader.getCachedFrame(pos, dur);
                if (cached != null && !cached.isRecycled()) {
                    this.ivSeekPreview.setImageBitmap(cached);
                    if (this.pbSeekPreview != null) {
                        this.pbSeekPreview.setVisibility(View.GONE);
                    }
                } else if (this.pbSeekPreview != null) {
                    this.pbSeekPreview.setVisibility(this.ivSeekPreview.getDrawable() == null ? View.VISIBLE : View.GONE);
                }
                this.seekPreviewLoader.requestFrame(pos, dur, (framePos, bmp) -> {
                    if (this.isFinishing() || this.isDestroyed() || !this.isUserSeeking) {
                        return;
                    }
                    if (this.pbSeekPreview != null) {
                        this.pbSeekPreview.setVisibility(View.GONE);
                    }
                    if (bmp != null && !bmp.isRecycled() && this.ivSeekPreview != null) {
                        this.ivSeekPreview.setImageBitmap(bmp);
                    } else if (!this.seekPreviewLoader.isPreviewAvailable() && this.seekPreviewFrameBox != null) {
                        this.seekPreviewFrameBox.setVisibility(View.GONE);
                        this.positionSeekPreviewCard(sb, progress);
                    }
                });
            } else {
                this.seekPreviewFrameBox.setVisibility(View.GONE);
                if (this.pbSeekPreview != null) {
                    this.pbSeekPreview.setVisibility(View.GONE);
                }
            }
        }
        this.positionSeekPreviewCard(sb, progress);
    }

    private void positionSeekPreviewCard(@NonNull SeekBar sb, int progress) {
        if (this.layoutSeekPreviewCard == null || this.layoutBubbleContainer == null) {
            return;
        }
        int containerW = this.layoutBubbleContainer.getWidth();
        int cardW = this.layoutSeekPreviewCard.getWidth();
        if (cardW <= 0) {
            this.layoutSeekPreviewCard.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            cardW = this.layoutSeekPreviewCard.getMeasuredWidth();
        }
        if (containerW <= 0 || sb.getWidth() <= 0 || cardW <= 0) {
            this.layoutSeekPreviewCard.post(() -> {
                if (this.isUserSeeking) {
                    this.positionSeekPreviewCard(sb, sb.getProgress());
                }
            });
            return;
        }
        boolean isRtl = sb.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float x = SeekPreviewLoader.computeClampedPreviewX(
                (float)sb.getLeft(),
                sb.getPaddingStart(),
                sb.getPaddingEnd(),
                sb.getWidth(),
                progress,
                sb.getMax(),
                cardW,
                containerW,
                isRtl);
        this.layoutSeekPreviewCard.setTranslationX(x);
    }

    private void hideSeekBarPreview() {
        this.seekPreviewLoader.cancelPending();
        if (this.pbSeekPreview != null) {
            this.pbSeekPreview.setVisibility(View.GONE);
        }
        if (this.layoutSeekPreviewCard != null) {
            this.layoutSeekPreviewCard.animate().cancel();
            this.layoutSeekPreviewCard.setAlpha(1.0f);
            this.layoutSeekPreviewCard.setScaleX(1.0f);
            this.layoutSeekPreviewCard.setScaleY(1.0f);
            this.layoutSeekPreviewCard.setVisibility(View.GONE);
        }
        if (this.tvPreviewBubble != null) {
            this.tvPreviewBubble.setVisibility(View.GONE);
        }
    }

    private void updateGestureScrubPreview(long pos, long dur) {
        if (this.cardGesturePreview == null || this.ivGesturePreview == null) {
            return;
        }
        this.syncSeekPreviewSource(dur);
        if (!this.seekPreviewLoader.isPreviewAvailable()) {
            this.cardGesturePreview.setVisibility(View.GONE);
            return;
        }
        android.graphics.Bitmap cached = this.seekPreviewLoader.getCachedFrame(pos, dur);
        if (cached != null && !cached.isRecycled()) {
            this.ivGesturePreview.setImageBitmap(cached);
            this.cardGesturePreview.setVisibility(View.VISIBLE);
        }
        this.seekPreviewLoader.requestFrame(pos, dur, (framePos, bmp) -> {
            if (this.isFinishing() || this.isDestroyed()
                    || this.activeGesture != 3 || !this.isUserSeeking) {
                return;
            }
            if (bmp != null && !bmp.isRecycled() && this.ivGesturePreview != null && this.cardGesturePreview != null) {
                this.ivGesturePreview.setImageBitmap(bmp);
                this.cardGesturePreview.setVisibility(View.VISIBLE);
            } else if (!this.seekPreviewLoader.isPreviewAvailable() && this.cardGesturePreview != null) {
                this.cardGesturePreview.setVisibility(View.GONE);
            }
        });
    }

    private void hideGesturePreview() {
        this.seekPreviewLoader.cancelPending();
        if (this.cardGesturePreview != null) {
            this.cardGesturePreview.setVisibility(View.GONE);
        }
    }

    private void showSleepTimerDialog() {
        CharSequence[] labels = new String[]{this.getString(R.string.sleep_timer_off), this.getString(R.string.sleep_until_end), this.getString(R.string.sleep_timer_15m), this.getString(R.string.sleep_timer_30m), this.getString(R.string.sleep_timer_45m), this.getString(R.string.sleep_timer_60m), this.getString(R.string.sleep_timer_90m)};
        int[] choices = new int[]{-1, 0, 15, 30, 45, 60, 90};
        new MaterialAlertDialogBuilder((Context)this).setTitle(R.string.sleep_timer).setItems(labels, (arg_0, arg_1) -> this.lambda$showSleepTimerDialog$45(choices, (String[])labels, arg_0, arg_1)).setNegativeButton(R.string.cancel, null).show();
    }

    private void updateNextCandidate() {
        this.updateNavigationCandidates();
    }

    private void updateNavigationCandidates() {
        String currentName = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                ? this.currentDisplayTitle
                : (this.toolbar != null && this.toolbar.getTitle() != null ? this.toolbar.getTitle().toString() : "");
        if (this.iptvEpUrls != null && !this.iptvEpUrls.isEmpty() && this.iptvEpIndex >= 0) {
            this.nextCandidate = this.iptvCandidateAt(this.iptvEpIndex + 1);
            this.prevCandidate = this.iptvCandidateAt(this.iptvEpIndex - 1);
        } else if (this.stremioId != null && !this.stremioId.isEmpty()) {
            this.nextCandidate = null;
            this.prevCandidate = null;
        } else {
            this.nextCandidate = this.store != null ? this.store.getNextCandidate(this.entryId, currentName) : null;
            JSONObject jSONObject = this.prevCandidate = this.store != null ? this.store.getPrevCandidate(this.entryId, currentName) : null;
        }
        if (this.btnNextEpisode != null) {
            if (this.nextCandidate != null) {
                String nextName = this.nextCandidate.optString("name", "");
                if (nextName.contains(" - ") && currentName.contains(" - ") && nextName.split(" - ")[0].trim().equalsIgnoreCase(currentName.split(" - ")[0].trim())) {
                    this.btnNextEpisode.setContentDescription((CharSequence)(this.getString(R.string.next_episode) + " \u23ed"));
                } else {
                    this.btnNextEpisode.setContentDescription((CharSequence)this.getString(R.string.exo_controls_next));
                }
                this.btnNextEpisode.setVisibility(0);
            } else if (this.hasStremioNextEpisode()) {
                this.btnNextEpisode.setContentDescription((CharSequence)(this.getString(R.string.next_episode) + " \u23ed"));
                this.btnNextEpisode.setVisibility(0);
            } else {
                this.btnNextEpisode.setVisibility(8);
            }
        }
        if (this.btnPrevEpisode != null) {
            if (this.prevCandidate != null) {
                String prevName = this.prevCandidate.optString("name", "");
                if (prevName.contains(" - ") && currentName.contains(" - ") && prevName.split(" - ")[0].trim().equalsIgnoreCase(currentName.split(" - ")[0].trim())) {
                    this.btnPrevEpisode.setContentDescription((CharSequence)(this.getString(R.string.previous_episode) + " \u23ee"));
                } else {
                    this.btnPrevEpisode.setContentDescription((CharSequence)this.getString(R.string.previous_episode));
                }
                this.btnPrevEpisode.setVisibility(0);
            } else {
                this.btnPrevEpisode.setVisibility(8);
            }
        }
        this.updatePipActions();
    }

    private void deriveEpisodeIdentity(String displayName, String url, String explicitSeries, String explicitEp, String explicitSeason, String explicitKey) {
        String rawTitle = PlayerActivity.nonEmpty(displayName);
        if (rawTitle == null) {
            rawTitle = LinkStore.autoName(url);
        }
        EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(
                rawTitle, explicitSeries, explicitSeason, explicitEp);
        this.currentEpisodeDisplay = disp;

        String expSeries = PlayerActivity.nonEmpty(explicitSeries);
        this.syncSeries = expSeries != null ? expSeries : PlayerActivity.nonEmpty(disp.seriesName);
        this.syncEp = disp.episodeNum > 0 ? String.valueOf(disp.episodeNum) : PlayerActivity.nonEmpty(explicitEp);
        this.syncSeason = disp.seasonNum > 0 ? String.valueOf(disp.seasonNum) : PlayerActivity.nonEmpty(explicitSeason);

        String key = PlayerActivity.nonEmpty(explicitKey);
        if (key == null && url != null) {
            Matcher m;
            if (url.contains("/series/")) {
                Matcher m2 = Pattern.compile("/series/[^/]+/[^/]+/(\\d+)").matcher(url);
                if (m2.find()) {
                    key = "iptv:ep:" + m2.group(1);
                }
            } else if (url.contains("/movie/") && (m = Pattern.compile("/movie/[^/]+/[^/]+/(\\d+)").matcher(url)).find()) {
                key = "iptv:vod:" + m.group(1);
            }
        }
        if (key == null) {
            String cleanSeriesKey = !disp.seriesName.isEmpty() ? disp.seriesName : this.syncSeries;
            key = cleanSeriesKey != null && this.syncEp != null ? cleanSeriesKey + "|" + this.syncEp : url;
        }
        this.posKey = key;
    }

    private void setupTopHeaderResponsiveWidth() {
        if (this.topBarHeaderRow == null || this.scrollTopActions == null) {
            return;
        }
        final Runnable syncWidth = () -> {
            int rowWidth = this.topBarHeaderRow.getWidth()
                    - ViewCompat.getPaddingStart(this.topBarHeaderRow)
                    - ViewCompat.getPaddingEnd(this.topBarHeaderRow);
            if (rowWidth <= 0) {
                return;
            }
            View actionsChild = this.scrollTopActions.getChildCount() > 0
                    ? this.scrollTopActions.getChildAt(0)
                    : null;
            if (actionsChild == null) {
                return;
            }
            int neededWidth = actionsChild.getMeasuredWidth()
                    + ViewCompat.getPaddingStart(this.scrollTopActions)
                    + ViewCompat.getPaddingEnd(this.scrollTopActions);
            int maxAllowed = Math.max(this.dpToPx(120.0f), Math.round(rowWidth * 0.46f));
            int targetWidth = neededWidth > maxAllowed ? maxAllowed : ViewGroup.LayoutParams.WRAP_CONTENT;
            ViewGroup.LayoutParams lp = this.scrollTopActions.getLayoutParams();
            if (lp != null && lp.width != targetWidth) {
                lp.width = targetWidth;
                this.scrollTopActions.setLayoutParams(lp);
            }
        };
        this.topBarHeaderRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                this.scrollTopActions.post(syncWidth));
        if (this.scrollTopActions.getChildCount() > 0) {
            this.scrollTopActions.getChildAt(0).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                    this.scrollTopActions.post(syncWidth));
        }
    }

    private void setupPlayerWindowInsets() {
        View root = this.findViewById(R.id.player_root);
        if (root == null) {
            return;
        }
        final int topBaseStart = this.topBar != null ? ViewCompat.getPaddingStart(this.topBar) : 0;
        final int topBaseTop = this.topBar != null ? this.topBar.getPaddingTop() : 0;
        final int topBaseEnd = this.topBar != null ? ViewCompat.getPaddingEnd(this.topBar) : 0;
        final int topBaseBottom = this.topBar != null ? this.topBar.getPaddingBottom() : 0;

        final int bottomBaseStart = this.bottomControls != null ? ViewCompat.getPaddingStart(this.bottomControls) : 0;
        final int bottomBaseTop = this.bottomControls != null ? this.bottomControls.getPaddingTop() : 0;
        final int bottomBaseEnd = this.bottomControls != null ? ViewCompat.getPaddingEnd(this.bottomControls) : 0;
        final int bottomBaseBottom = this.bottomControls != null ? this.bottomControls.getPaddingBottom() : 0;

        final int drawerBaseStart = this.cardChannelDrawer != null ? ViewCompat.getPaddingStart(this.cardChannelDrawer) : 0;
        final int drawerBaseTop = this.cardChannelDrawer != null ? this.cardChannelDrawer.getPaddingTop() : 0;
        final int drawerBaseEnd = this.cardChannelDrawer != null ? ViewCompat.getPaddingEnd(this.cardChannelDrawer) : 0;
        final int drawerBaseBottom = this.cardChannelDrawer != null ? this.cardChannelDrawer.getPaddingBottom() : 0;

        final int lockBaseTopMargin = (this.tvLockPill != null && this.tvLockPill.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.tvLockPill.getLayoutParams()).topMargin : 0;
        final int lockBaseEndMargin = (this.tvLockPill != null && this.tvLockPill.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.tvLockPill.getLayoutParams()).getMarginEnd() : 0;

        final int syncBaseTopMargin = (this.layoutSubtitleSyncBar != null && this.layoutSubtitleSyncBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutSubtitleSyncBar.getLayoutParams()).topMargin : 0;
        final int syncBaseStartMargin = (this.layoutSubtitleSyncBar != null && this.layoutSubtitleSyncBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutSubtitleSyncBar.getLayoutParams()).getMarginStart() : 0;
        final int syncBaseEndMargin = (this.layoutSubtitleSyncBar != null && this.layoutSubtitleSyncBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutSubtitleSyncBar.getLayoutParams()).getMarginEnd() : 0;

        final int autoNextBaseLeft = (this.autoNextChip != null && this.autoNextChip.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.autoNextChip.getLayoutParams()).leftMargin : 0;
        final int autoNextBaseBottom = (this.autoNextChip != null && this.autoNextChip.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.autoNextChip.getLayoutParams()).bottomMargin : 0;

        final int stremioBaseLeft = (this.layoutStremioNextPrompt != null && this.layoutStremioNextPrompt.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutStremioNextPrompt.getLayoutParams()).leftMargin : 0;
        final int stremioBaseBottom = (this.layoutStremioNextPrompt != null && this.layoutStremioNextPrompt.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutStremioNextPrompt.getLayoutParams()).bottomMargin : 0;

        final int partyBaseEnd = (this.layoutPartyReactions != null && this.layoutPartyReactions.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutPartyReactions.getLayoutParams()).getMarginEnd() : 0;
        final int partyBaseBottom = (this.layoutPartyReactions != null && this.layoutPartyReactions.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                ? ((ViewGroup.MarginLayoutParams) this.layoutPartyReactions.getLayoutParams()).bottomMargin : 0;

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            boolean isRtl = ViewCompat.getLayoutDirection(v) == ViewCompat.LAYOUT_DIRECTION_RTL
                    || this.getResources().getConfiguration().getLayoutDirection() == ViewCompat.LAYOUT_DIRECTION_RTL;
            int insetStart = isRtl ? safe.right : safe.left;
            int insetEnd = isRtl ? safe.left : safe.right;
            this.safeTopInsetPx = safe.top;
            this.safeStartInsetPx = insetStart;
            this.safeEndInsetPx = insetEnd;
            this.safeBottomInsetPx = safe.bottom;

            if (this.topBar != null) {
                ViewCompat.setPaddingRelative(
                        this.topBar,
                        topBaseStart + insetStart,
                        topBaseTop + safe.top,
                        topBaseEnd + insetEnd,
                        topBaseBottom);
            }
            if (this.bottomControls != null) {
                ViewCompat.setPaddingRelative(
                        this.bottomControls,
                        bottomBaseStart + insetStart,
                        bottomBaseTop,
                        bottomBaseEnd + insetEnd,
                        bottomBaseBottom + safe.bottom);
            }
            if (this.cardChannelDrawer != null) {
                ViewCompat.setPaddingRelative(
                        this.cardChannelDrawer,
                        drawerBaseStart,
                        drawerBaseTop + safe.top,
                        drawerBaseEnd + insetEnd,
                        drawerBaseBottom + safe.bottom);
            }
            if (this.tvLockPill != null && this.tvLockPill.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.tvLockPill.getLayoutParams();
                lp.topMargin = lockBaseTopMargin + safe.top;
                lp.setMarginEnd(lockBaseEndMargin + insetEnd);
                this.tvLockPill.setLayoutParams(lp);
            }
            if (this.layoutSubtitleSyncBar != null && this.layoutSubtitleSyncBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.layoutSubtitleSyncBar.getLayoutParams();
                lp.topMargin = syncBaseTopMargin + safe.top;
                lp.setMarginStart(syncBaseStartMargin + insetStart);
                lp.setMarginEnd(syncBaseEndMargin + insetEnd);
                this.layoutSubtitleSyncBar.setLayoutParams(lp);
            }
            if (this.autoNextChip != null && this.autoNextChip.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.autoNextChip.getLayoutParams();
                lp.leftMargin = autoNextBaseLeft + safe.left;
                lp.bottomMargin = autoNextBaseBottom + safe.bottom;
                this.autoNextChip.setLayoutParams(lp);
            }
            if (this.layoutStremioNextPrompt != null && this.layoutStremioNextPrompt.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.layoutStremioNextPrompt.getLayoutParams();
                lp.leftMargin = stremioBaseLeft + safe.left;
                lp.bottomMargin = stremioBaseBottom + safe.bottom;
                this.layoutStremioNextPrompt.setLayoutParams(lp);
            }
            if (this.layoutPartyReactions != null && this.layoutPartyReactions.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.layoutPartyReactions.getLayoutParams();
                lp.setMarginEnd(partyBaseEnd + insetEnd);
                lp.bottomMargin = partyBaseBottom + safe.bottom;
                this.layoutPartyReactions.setLayoutParams(lp);
            }
            if (this.statsOverlay != null && this.statsOverlay.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.statsOverlay.getLayoutParams();
                lp.topMargin = this.dpToPx(16.0f) + safe.top;
                lp.setMarginStart(this.dpToPx(14.0f) + insetStart);
                this.statsOverlay.setLayoutParams(lp);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void applyToolbarHeader(String rawTitle, String url) {
        EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(
                rawTitle, this.syncSeries, this.syncSeason, this.syncEp);
        this.currentEpisodeDisplay = disp;
        String canonical = disp.canonicalTitle();
        this.currentDisplayTitle = !canonical.isEmpty()
                ? canonical
                : (rawTitle != null && !rawTitle.isEmpty() ? rawTitle : LinkStore.autoName(url));

        String host = null;
        try {
            if (url != null && !url.isEmpty()) {
                host = Uri.parse(url).getHost();
            }
        } catch (Exception ignored) {
        }

        if (this.toolbar != null) {
            String titleText = disp.playerTitle();
            if (titleText.isEmpty()) {
                titleText = this.currentDisplayTitle;
            }
            this.toolbar.setTitle((CharSequence) titleText);
            String sub = disp.playerSubtitle(host);
            this.toolbar.setSubtitle((CharSequence) sub);
            this.toolbar.setSubtitleTextColor(disp.isEpisode
                    ? this.activeSecondaryColor()
                    : ContextCompat.getColor((Context) this, R.color.dim));
            for (int i = 0; i < this.toolbar.getChildCount(); i++) {
                View child = this.toolbar.getChildAt(i);
                if (child instanceof TextView) {
                    TextView tv = (TextView) child;
                    tv.setSingleLine(true);
                    tv.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                    tv.setMarqueeRepeatLimit(-1);
                    tv.setSelected(true);
                }
            }
            this.toolbar.setOnClickListener(v -> this.showVideoInfoDialog());
        }
    }

    private static String nonEmpty(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private JSONObject iptvCandidateAt(int index) {
        if (this.iptvEpUrls == null || index < 0 || index >= this.iptvEpUrls.size()) {
            return null;
        }
        String candidateUrl = PlayerActivity.nonEmpty(this.iptvEpUrls.get(index));
        if (candidateUrl == null) {
            return null;
        }
        JSONObject o = new JSONObject();
        try {
            String candidateId;
            String candidateName = this.iptvEpNames != null && index < this.iptvEpNames.size() ? this.iptvEpNames.get(index) : LinkStore.autoName(candidateUrl);
            o.put("url", (Object)candidateUrl);
            o.put("name", (Object)candidateName);
            o.put("ep_index", index);
            if (this.syncSeries != null) {
                o.put("series", (Object)this.syncSeries);
            }
            if (this.syncSeason != null) {
                o.put("season", (Object)this.syncSeason);
            }
            if (this.iptvEpNums != null && index < this.iptvEpNums.size()) {
                o.put("ep_num", (Object)this.iptvEpNums.get(index));
            }
            if (this.iptvEpIds != null && index < this.iptvEpIds.size() && (candidateId = PlayerActivity.nonEmpty(this.iptvEpIds.get(index))) != null) {
                o.put("ep_id", (Object)candidateId);
                o.put("key", (Object)("iptv:ep:" + candidateId));
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return o;
    }

    private void playNextEpisode() {
        if (this.nextCandidate == null) {
            if (this.hasStremioNextEpisode()) {
                this.triggerStremioBingeNextEpisode();
            }
            return;
        }
        if (this.player == null) {
            return;
        }
        this.switchToEntry(this.nextCandidate);
    }

    private void playPrevEpisode() {
        if (this.prevCandidate == null || this.player == null) {
            return;
        }
        this.switchToEntry(this.prevCandidate);
    }

    private void switchToEntry(JSONObject cand) {
        JSONObject localEntry;
        long candId;
        if (cand == null || this.player == null) {
            return;
        }
        String nextUrl = PlayerActivity.nonEmpty(cand.optString("url", ""));
        if (nextUrl == null) {
            return;
        }
        String nextName = PlayerActivity.nonEmpty(cand.optString("name", ""));
        if (nextName == null) {
            nextName = LinkStore.autoName(nextUrl);
        }
        this.savePosition();
        this.cancelAutoNextCountdown();
        this.autoNextTriggered = false;
        this.autoNextDismissed = false;
        String candKey = PlayerActivity.nonEmpty(cand.optString("key", ""));
        this.deriveEpisodeIdentity(nextName, nextUrl, cand.optString("series", null), cand.optString("ep_num", null), cand.optString("season", null), candKey);
        this.watchedSynced = false;
        this.audioPrefApplied = false;
        this.embeddedSubPrefApplied = false;
        int idx = cand.optInt("ep_index", -1);
        if (idx >= 0 && this.iptvEpUrls != null) {
            this.iptvEpIndex = idx;
        }
        if ((candId = cand.optLong("id", 0L)) <= 0L) {
            candId = this.store.add(nextName, nextUrl);
        }
        this.entryId = candId;
        JSONObject jSONObject = this.currentEntry = this.entryId > 0L ? this.store.get(this.entryId) : null;
        if (this.currentEntry == null) {
            this.currentEntry = cand;
        }
        String resolvedNextPlayUrl = MediaPlayResolver.resolveLocalPlayUrl((Context)this, nextUrl, nextName);
        String effectiveNextUrl = (resolvedNextPlayUrl != null && !resolvedNextPlayUrl.isEmpty())
                ? resolvedNextPlayUrl
                : nextUrl;
        this.currentUrl = effectiveNextUrl;
        this.currentLocalPath = null;
        this.lastKnownSize = -1L;
        this.applyToolbarHeader(nextName, effectiveNextUrl);
        this.updateDownloadButtonVisibility();
        this.resetLiveRecovery();
        this.resetPlayerProSessionToggles();
        this.resetZoom();
        this.clearAbLoop(false);
        this.sidecarSubtitleUrl = null;
        this.sidecarSubtitleName = null;
        this.sidecarSubtitleMime = null;
        this.currentSubtitleUri = null;
        this.currentSubtitleName = null;
        this.activeStremioSubUrl = null;
        this.clearStremioPlaybackContext();
        this.autoLoadSubtitleTriggeredForCurrentMedia = false;
        if (this.activeExtractionTask != null) {
            this.activeExtractionTask.cancel();
            this.activeExtractionTask = null;
        }
        if (this.activeTranslationTask != null) {
            this.activeTranslationTask.cancel();
            this.activeTranslationTask = null;
        }
        if (this.activeMuxTask != null) {
            this.activeMuxTask.cancel();
            this.activeMuxTask = null;
        }
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        this.clearSpeedBoost();
        this.clearEmbeddedSubtitleOffset();
        this.subtitleOffsetMs = 0L;
        this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        this.bakedExternalSubtitleOffsetMs = 0L;
        this.resetSubtitleSyncEpisodeState();
        long seekPos = cand.optLong("pos", -1L);
        JSONObject jSONObject2 = localEntry = this.entryId > 0L ? this.store.get(this.entryId) : null;
        if (seekPos < 0L && localEntry != null) {
            seekPos = localEntry.optLong("pos", -1L);
        }
        long localTs = localEntry != null ? localEntry.optLong("ts", 0L) : 0L;
        JSONObject remotePos = new SyncManager((Context)this).getPos(this.posKey);
        if (remotePos != null) {
            long rPos = remotePos.optLong("pos", -1L);
            long rTs = remotePos.optLong("ts", 0L);
            if (rPos > 0L && rTs >= localTs) {
                seekPos = rPos;
            }
        }
        this.player.stop();
        this.player.setMediaItem(MediaItem.fromUri((String)effectiveNextUrl));
        this.player.setPlaybackSpeed(this.effectivePlaybackSpeed());
        this.applySkipSilenceState();
        this.applyRepeatModeState();
        this.player.prepare();
        if (seekPos > 3000L) {
            this.player.seekTo(seekPos - 3000L);
        }
        this.player.play();
        this.checkAndApplyRememberedSubtitle(this.entryId);
        this.maybePrefetchStremioSubtitlesInBackground();
        this.loadSkipIntroPref();
        this.updateBookmarkButtonTint();
        if (this.layoutErrorPanel != null) {
            this.layoutErrorPanel.setVisibility(8);
        }
        this.updateProgress();
        this.updateNavigationCandidates();
        this.updatePipActions();
        this.resetAutoHideControls();
    }

    @NonNull
    private MediaSessionManager mediaSessions() {
        if (this.mediaSessionManager == null) {
            this.mediaSessionManager = new MediaSessionManager(new MediaSessionManager.Host(){

                @Override
                @NonNull
                public Context context() {
                    return PlayerActivity.this;
                }

                @Override
                @Nullable
                public Player player() {
                    return PlayerActivity.this.player;
                }

                @Override
                public void updatePipActions() {
                    PlayerActivity.this.updatePipActions();
                }

                @Override
                public void togglePlayPause() {
                    PlayerActivity.this.togglePlayPause();
                }

                @Override
                public void playNextEpisode() {
                    PlayerActivity.this.playNextEpisode();
                }

                @Override
                public void playPrevEpisode() {
                    PlayerActivity.this.playPrevEpisode();
                }
            });
        }
        return this.mediaSessionManager;
    }

    private void initMediaSession() {
        this.mediaSessions().init();
    }

    @TargetApi(26)
    private PictureInPictureParams buildPipParams() {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
        ArrayList<RemoteAction> actions = new ArrayList<RemoteAction>();
        int maxActions = Math.max(3, this.getMaxNumPictureInPictureActions());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        boolean isLive = this.isCurrentStreamLive();

        if (!isLive && (maxActions >= 4 || this.nextCandidate == null)) {
            Intent rewIntent = new Intent(ACTION_PIP_REWIND);
            rewIntent.setPackage(this.getPackageName());
            PendingIntent rewPending = PendingIntent.getBroadcast((Context)this, 103, rewIntent, flags);
            String rewLabel = "-10s";
            actions.add(new RemoteAction(Icon.createWithResource((Context)this, R.drawable.ic_rewind_10), rewLabel, rewLabel, rewPending));
        }

        boolean isPlaying = this.player != null && this.player.isPlaying();
        int iconRes = isPlaying ? R.drawable.ic_pause : R.drawable.ic_play;
        String title = this.getString(isPlaying ? R.string.exo_controls_pause : R.string.exo_controls_play);
        Intent playPauseIntent = new Intent(ACTION_PIP_PLAY_PAUSE);
        playPauseIntent.setPackage(this.getPackageName());
        PendingIntent playPausePending = PendingIntent.getBroadcast((Context)this, 101, playPauseIntent, flags);
        actions.add(new RemoteAction(Icon.createWithResource((Context)this, iconRes), title, title, playPausePending));

        if (!isLive && (maxActions >= 4 || this.nextCandidate == null)) {
            Intent fwdIntent = new Intent(ACTION_PIP_FORWARD);
            fwdIntent.setPackage(this.getPackageName());
            PendingIntent fwdPending = PendingIntent.getBroadcast((Context)this, 104, fwdIntent, flags);
            String fwdLabel = "+10s";
            actions.add(new RemoteAction(Icon.createWithResource((Context)this, R.drawable.ic_forward_10), fwdLabel, fwdLabel, fwdPending));
        }

        if (this.nextCandidate != null && actions.size() < maxActions) {
            Intent nextIntent = new Intent(ACTION_PIP_NEXT);
            nextIntent.setPackage(this.getPackageName());
            PendingIntent nextPending = PendingIntent.getBroadcast((Context)this, 102, nextIntent, flags);
            actions.add(new RemoteAction(Icon.createWithResource((Context)this, R.drawable.ic_next_episode), this.getString(R.string.next_episode), this.getString(R.string.next_episode), nextPending));
        }
        builder.setActions(actions);
        if (this.player != null) {
            VideoSize vs = this.player.getVideoSize();
            if (vs != null && vs.width > 0 && vs.height > 0) {
                float ratio = (float)vs.width / (float)vs.height;
                if (ratio < 0.42f) {
                    builder.setAspectRatio(new Rational(42, 100));
                } else if (ratio > 2.38f) {
                    builder.setAspectRatio(new Rational(238, 100));
                } else {
                    builder.setAspectRatio(new Rational(vs.width, vs.height));
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setSeamlessResizeEnabled(true);
        }
        return builder.build();
    }

    private void updatePipActions() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                this.setPictureInPictureParams(this.buildPipParams());
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        this.updateMediaSessionState();
    }

    private void updateMediaSessionState() {
        if (this.mediaSessionManager == null) {
            return;
        }
        boolean isPlaying = this.player != null && this.player.isPlaying();
        long pos = this.player != null ? this.player.getCurrentPosition() : 0L;
        this.mediaSessionManager.updatePlaybackState(isPlaying, pos, this.effectivePlaybackSpeed(), this.nextCandidate != null, this.prevCandidate != null);
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PictureInPictureParams params = this.buildPipParams();
                this.hideControls();
                this.enterPictureInPictureMode(params);
            }
            catch (Exception e) {
                try {
                    this.enterPictureInPictureMode();
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
        }
    }

    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!this.isAudioOnlyMode && Build.VERSION.SDK_INT >= 26 && this.settingsStore != null && this.settingsStore.isPipEnabled() && this.player != null && this.player.isPlaying()) {
            this.enterPipMode();
        }
    }

    @TargetApi(value=26)
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            PlayerView pv;
            View indicators;
            this.dismissPlayerProSheets();
            this.restoreDndMode();
            this.hideControls();
            if (this.topBar != null) {
                this.topBar.animate().cancel();
                this.topBar.setVisibility(8);
            }
            if (this.bottomControls != null) {
                this.bottomControls.animate().cancel();
                this.bottomControls.setVisibility(8);
            }
            if (this.layoutCenterTransport != null) {
                this.layoutCenterTransport.animate().cancel();
                this.layoutCenterTransport.setVisibility(8);
            }
            if ((indicators = this.findViewById(R.id.center_indicators_container)) != null) {
                indicators.setVisibility(8);
            }
            if (this.layoutErrorPanel != null) {
                this.layoutErrorPanel.setVisibility(8);
            }
            this.hideSubtitleSyncBar();
            if ((pv = (PlayerView)this.findViewById(R.id.player_view)) != null) {
                pv.setScaleX(1.0f);
                pv.setScaleY(1.0f);
                pv.setTranslationX(0.0f);
                pv.setTranslationY(0.0f);
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1, 17));
                pv.setResizeMode(0);
            }
        } else {
            View indicators = this.findViewById(R.id.center_indicators_container);
            if (indicators != null) {
                indicators.setVisibility(0);
            }
            this.showControls();
            this.applyFullscreen();
            this.applyAspectRatioGeometry(this.currentAspectMode);
            this.applyZoomState();
            if (this.player != null && this.player.isPlaying()) {
                this.checkAndApplyDnd();
            }
        }
    }

    private float getScreenBrightness() {
        float brightness = this.getWindow().getAttributes().screenBrightness;
        if (brightness < 0.0f) {
            try {
                int sysBrightness = Settings.System.getInt((ContentResolver)this.getContentResolver(), (String)"screen_brightness");
                brightness = (float)sysBrightness / 255.0f;
            }
            catch (Exception e) {
                brightness = 0.5f;
            }
        }
        return Math.max(0.01f, Math.min(1.0f, brightness));
    }

    private void showGestureIndicator(String text) {
        if (this.gestureIndicatorVisible) {
            this.tvIndicatorGesture.setText((CharSequence)text);
            return;
        }
        this.gestureIndicatorVisible = true;
        this.tvIndicatorGesture.animate().cancel();
        this.tvIndicatorGesture.setText((CharSequence)text);
        this.tvIndicatorGesture.setAlpha(1.0f);
        this.tvIndicatorGesture.setVisibility(0);
        this.gestureIndicatorHandler.removeCallbacks(this.gestureIndicatorHideTask);
        this.gestureIndicatorHandler.postDelayed(this.gestureIndicatorHideTask, 450L);
    }

    private void hideGestureIndicator() {
        this.gestureIndicatorHandler.removeCallbacks(this.gestureIndicatorHideTask);
        this.gestureIndicatorVisible = false;
        this.tvIndicatorGesture.animate().cancel();
        this.tvIndicatorGesture.animate().alpha(0.0f).setDuration(350L).withEndAction(() -> this.tvIndicatorGesture.setVisibility(8)).start();
        if (this.activeGesture != 3 || !this.isUserSeeking) {
            this.hideGesturePreview();
        }
    }

    private void initGestures() {
        this.scaleDetector = new ScaleGestureDetector((Context)this, (ScaleGestureDetector.OnScaleGestureListener)new ScaleGestureDetector.SimpleOnScaleGestureListener(){

            public boolean onScale(ScaleGestureDetector detector) {
                float next = PlayerActivity.this.zoomScale * detector.getScaleFactor();
                PlayerActivity.this.zoomScale = Math.max(1.0f, Math.min(4.0f, next));
                PlayerActivity.this.applyZoomState();
                return true;
            }

            public void onScaleEnd(ScaleGestureDetector detector) {
                if (PlayerActivity.this.zoomScale <= 1.02f) {
                    PlayerActivity.this.resetZoom();
                }
            }
        });
        this.gestureDetector = new GestureDetector((Context)this, (GestureDetector.OnGestureListener)new GestureDetector.SimpleOnGestureListener(){

            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                PlayerActivity.this.toggleControls();
                return true;
            }

            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (PlayerActivity.this.zoomScale > 1.02f) {
                    PlayerActivity.this.resetZoom();
                    Toast.makeText((Context)PlayerActivity.this, (CharSequence)"\u0625\u0639\u0627\u062f\u0629 \u0627\u0644\u0635\u0648\u0631\u0629 \u0644\u062d\u062c\u0645\u0647\u0627", (int)0).show();
                    return true;
                }
                return PlayerActivity.this.handleDoubleTap(e);
            }
        });
        this.touchOverlay.setOnTouchListener((v, event) -> {
            if (this.isControlsLocked) {
                return true;
            }
            if (this.scaleDetector != null) {
                this.scaleDetector.onTouchEvent(event);
            }
            int action = event.getActionMasked();
            switch (action) {
                case 0: {
                    this.cancelAutoNextCountdown();
                    this.touchDownX = event.getX();
                    this.touchDownY = event.getY();
                    this.touchDownInitialX = this.touchDownX;
                    this.touchDownInitialY = this.touchDownY;
                    this.hasDecidedAxis = false;
                    this.activeGesture = 0;
                    this.isLongPressActive = false;
                    if (this.settingsStore.isLongPressEnabled()) {
                        this.longPressHandler.postDelayed(this.longPressRunnable, 350L);
                    }
                    this.gestureDetector.onTouchEvent(event);
                    return true;
                }
                case 2: {
                    float height;
                    float width;
                    float currentX = event.getX();
                    float currentY = event.getY();
                    if (this.scaleDetector != null && this.scaleDetector.isInProgress()) {
                        return true;
                    }
                    if (this.zoomScale > 1.02f) {
                        this.panZoomedView(event);
                        return true;
                    }
                    float dx = Math.abs(currentX - this.touchDownX);
                    float dy = Math.abs(currentY - this.touchDownY);
                    if (this.isSpeedBoostActive && !this.settingsStore.isLongPressSticky() && (dx > (float)this.touchSlop * 6.0f || dy > (float)this.touchSlop * 6.0f)) {
                        this.longPressHandler.removeCallbacks(this.longPressRunnable);
                        this.clearSpeedBoost();
                    }
                    if (!this.hasDecidedAxis && (dx > (float)this.touchSlop * 1.5f || dy > (float)this.touchSlop * 1.5f)) {
                        boolean isLive;
                        this.hasDecidedAxis = true;
                        this.longPressHandler.removeCallbacks(this.longPressRunnable);
                        width = this.touchOverlay.getWidth();
                        if (width <= 0.0f) {
                            width = this.getResources().getDisplayMetrics().widthPixels;
                        }
                        boolean bl = isLive = this.isCurrentStreamLive();
                        if (isLive && this.touchDownInitialX > width - (float)this.dpToPx(45.0f) && this.touchDownInitialX - currentX > (float)(this.touchSlop * 2) && dx > dy * 1.1f) {
                            this.openChannelDrawer();
                            this.activeGesture = 0;
                            return true;
                        }
                        if (dy > dx) {
                            if (this.touchDownX < width * 0.25f && this.settingsStore.isBrightnessGestureEnabled()) {
                                this.activeGesture = 1;
                                this.initialBrightness = this.getScreenBrightness();
                            } else if (this.touchDownX > width * 0.75f && this.settingsStore.isVolumeGestureEnabled()) {
                                this.activeGesture = 2;
                                if (this.audioManager == null) {
                                    this.audioManager = (AudioManager)this.getSystemService("audio");
                                }
                                if (this.audioManager != null) {
                                    this.maxVolume = this.audioManager.getStreamMaxVolume(3);
                                    this.initialVolume = this.audioManager.getStreamVolume(3);
                                }
                                this.initialGestureVolumePct = this.overboostGainMb > 0 ? 100 + Math.round((float)this.overboostGainMb / 1500.0f * 100.0f) : (this.maxVolume > 0 ? Math.round((float)this.initialVolume / (float)this.maxVolume * 100.0f) : 0);
                                this.wasInOverboost = this.initialGestureVolumePct > 100;
                            } else if (isLive && this.liveChannelList != null && this.liveChannelList.size() > 1) {
                                this.activeGesture = 5;
                                this.zapTargetIndex = this.currentChannelIndex;
                            } else if (this.touchDownX < width * 0.5f && this.settingsStore.isBrightnessGestureEnabled()) {
                                this.activeGesture = 1;
                                this.initialBrightness = this.getScreenBrightness();
                            } else if (this.settingsStore.isVolumeGestureEnabled()) {
                                this.activeGesture = 2;
                                if (this.audioManager == null) {
                                    this.audioManager = (AudioManager)this.getSystemService("audio");
                                }
                                if (this.audioManager != null) {
                                    this.maxVolume = this.audioManager.getStreamMaxVolume(3);
                                    this.initialVolume = this.audioManager.getStreamVolume(3);
                                }
                                this.initialGestureVolumePct = this.overboostGainMb > 0 ? 100 + Math.round((float)this.overboostGainMb / 1500.0f * 100.0f) : (this.maxVolume > 0 ? Math.round((float)this.initialVolume / (float)this.maxVolume * 100.0f) : 0);
                                this.wasInOverboost = this.initialGestureVolumePct > 100;
                            }
                        } else if (this.settingsStore.isScrubEnabled() && this.player != null && this.player.getDuration() > 0L) {
                            this.activeGesture = 3;
                            this.isUserSeeking = true;
                            this.targetScrubPos = this.scrubStartPos = this.player.getCurrentPosition();
                            this.cancelAutoHideControls();
                        }
                    }
                    if (this.activeGesture == 5) {
                        int total;
                        float deltaY = this.touchDownY - currentY;
                        int n = total = this.liveChannelList != null ? this.liveChannelList.size() : 0;
                        if (total > 1) {
                            if (deltaY > (float)(this.touchSlop * 2)) {
                                this.zapTargetIndex = (this.currentChannelIndex + 1) % total;
                                IptvModels.Item nextItem = this.liveChannelList.get(this.zapTargetIndex);
                                this.showGestureIndicator("\ud83d\udd3c \u0627\u0644\u062a\u0627\u0644\u064a: " + (nextItem.name != null ? nextItem.name : "\u0642\u0646\u0627\u0629 " + (this.zapTargetIndex + 1)));
                            } else if (deltaY < (float)(-this.touchSlop * 2)) {
                                this.zapTargetIndex = (this.currentChannelIndex - 1 + total) % total;
                                IptvModels.Item prevItem = this.liveChannelList.get(this.zapTargetIndex);
                                this.showGestureIndicator("\ud83d\udd3d \u0627\u0644\u0633\u0627\u0628\u0642: " + (prevItem.name != null ? prevItem.name : "\u0642\u0646\u0627\u0629 " + (this.zapTargetIndex + 1)));
                            } else {
                                this.zapTargetIndex = this.currentChannelIndex;
                                this.hideGestureIndicator();
                            }
                        }
                        return true;
                    }
                    if (this.activeGesture == 1) {
                        height = this.touchOverlay.getHeight();
                        if (height <= 0.0f) {
                            height = this.getResources().getDisplayMetrics().heightPixels;
                        }
                        float delta = (this.touchDownY - currentY) / (height * 0.75f);
                        float newBrightness = Math.max(0.01f, Math.min(1.0f, this.initialBrightness + delta));
                        WindowManager.LayoutParams lp = this.getWindow().getAttributes();
                        lp.screenBrightness = newBrightness;
                        this.getWindow().setAttributes(lp);
                        int pct = Math.round(newBrightness * 100.0f);
                        this.showGestureIndicator("\u2600 " + pct + "%");
                        return true;
                    }
                    if (this.activeGesture == 2) {
                        height = this.touchOverlay.getHeight();
                        if (height <= 0.0f) {
                            height = this.getResources().getDisplayMetrics().heightPixels;
                        }
                        if (this.audioManager != null && this.maxVolume > 0) {
                            float deltaFraction = (this.touchDownY - currentY) / (height * 0.75f);
                            int targetPct = Math.max(0, Math.min(200, Math.round((float)this.initialGestureVolumePct + deltaFraction * 100.0f)));
                            if (targetPct <= 100) {
                                int newVol = Math.round((float)targetPct / 100.0f * (float)this.maxVolume);
                                newVol = Math.max(0, Math.min(this.maxVolume, newVol));
                                this.audioManager.setStreamVolume(3, newVol, 0);
                                this.overboostGainMb = 0;
                                this.applyOverboostGain(0);
                                this.wasInOverboost = false;
                                this.showVolumeHud(targetPct, false);
                            } else {
                                this.audioManager.setStreamVolume(3, this.maxVolume, 0);
                                int boostGainMb = Math.round((float)(targetPct - 100) / 100.0f * 1500.0f);
                                this.overboostGainMb = boostGainMb = Math.max(0, Math.min(1500, boostGainMb));
                                this.applyOverboostGain(boostGainMb);
                                if (!this.wasInOverboost) {
                                    this.wasInOverboost = true;
                                    try {
                                        this.touchOverlay.performHapticFeedback(3);
                                    }
                                    catch (Exception exception) {
                                        // empty catch block
                                    }
                                }
                                this.showVolumeHud(targetPct, true);
                            }
                        }
                        return true;
                    }
                    if (this.activeGesture == 3) {
                        long dur;
                        width = this.touchOverlay.getWidth();
                        if (width <= 0.0f) {
                            width = this.getResources().getDisplayMetrics().widthPixels;
                        }
                        long l = dur = this.player != null ? this.player.getDuration() : 0L;
                        if (dur > 0L) {
                            long windowMs = (long)this.settingsStore.getScrubWindowSeconds() * 1000L;
                            float deltaX = currentX - this.touchDownX;
                            long deltaMs = (long)(deltaX / width * (float)windowMs);
                            this.targetScrubPos = Math.max(0L, Math.min(dur, this.scrubStartPos + deltaMs));
                            String deltaStr = SeekPreviewLoader.formatSignedDelta(this.targetScrubPos - this.scrubStartPos);
                            String scrubLabel = "\u25b6 " + PlayerActivity.formatTime(this.targetScrubPos) + " / " + PlayerActivity.formatTime(dur);
                            if (!deltaStr.isEmpty()) {
                                scrubLabel = scrubLabel + "  (" + deltaStr + ")";
                            }
                            this.showGestureIndicator(scrubLabel);
                            this.gestureIndicatorHandler.removeCallbacks(this.gestureIndicatorHideTask);
                            this.updateGestureScrubPreview(this.targetScrubPos, dur);
                        }
                        return true;
                    }
                    if (!this.hasDecidedAxis) {
                        if (dx > (float)this.touchSlop || dy > (float)this.touchSlop) {
                            this.longPressHandler.removeCallbacks(this.longPressRunnable);
                        }
                        this.gestureDetector.onTouchEvent(event);
                    }
                    return true;
                }
                case 1: {
                    this.longPressHandler.removeCallbacks(this.longPressRunnable);
                    if (this.isSpeedBoostActive && !this.settingsStore.isLongPressSticky()) {
                        this.clearSpeedBoost();
                        this.isUserSeeking = false;
                        return true;
                    }
                    if (this.isLongPressActive) {
                        this.isLongPressActive = false;
                    }
                    if (this.activeGesture == 5) {
                        float deltaY = this.touchDownY - event.getY();
                        if (Math.abs(deltaY) > (float)(this.touchSlop * 3) && this.liveChannelList != null && this.zapTargetIndex >= 0 && this.zapTargetIndex < this.liveChannelList.size() && this.zapTargetIndex != this.currentChannelIndex) {
                            IptvModels.Item target = this.liveChannelList.get(this.zapTargetIndex);
                            this.tuneToChannel(target, this.zapTargetIndex);
                            this.showGestureIndicator("\ud83d\udcfa " + (target.name != null ? target.name : ""));
                            this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
                        } else {
                            this.hideGestureIndicator();
                        }
                        this.activeGesture = 0;
                        return true;
                    }
                    if (this.activeGesture == 3) {
                        this.isUserSeeking = false;
                        if (this.player != null && this.player.getDuration() > 0L) {
                            this.player.seekTo(this.targetScrubPos);
                            this.tvPosition.setText((CharSequence)PlayerActivity.formatTime(this.targetScrubPos));
                            this.seekBar.setProgress((int)(this.targetScrubPos * 1000L / this.player.getDuration()));
                        }
                        this.hideGestureIndicator();
                        this.activeGesture = 0;
                        this.scheduleAutoHideControls();
                        return true;
                    }
                    if (this.activeGesture == 1 || this.activeGesture == 2) {
                        if (this.activeGesture == 2) {
                            this.hideVolumeHud();
                        } else {
                            this.hideGestureIndicator();
                        }
                        this.activeGesture = 0;
                        return true;
                    }
                    if (this.hasDecidedAxis) {
                        this.activeGesture = 0;
                        return true;
                    }
                    return this.gestureDetector.onTouchEvent(event);
                }
                case 3: {
                    this.abortActiveSingleFingerGesture(false);
                    this.gestureDetector.onTouchEvent(event);
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    this.abortActiveSingleFingerGesture(true);
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    int pCount = event.getPointerCount();
                    float x0 = pCount > 0 ? event.getX(0) : this.touchDownX;
                    float y0 = pCount > 0 ? event.getY(0) : this.touchDownY;
                    float x1 = pCount > 1 ? event.getX(1) : x0;
                    float y1 = pCount > 1 ? event.getY(1) : y0;
                    float[] anchored = PlayerActivity.computeRemainingPointerAnchor(
                            event.getActionIndex(), pCount, x0, y0, x1, y1, this.touchDownX, this.touchDownY);
                    this.touchDownX = anchored[0];
                    this.touchDownY = anchored[1];
                    this.activeGesture = 0;
                    this.isUserSeeking = false;
                    this.hasDecidedAxis = true;
                    return true;
                }
            }
            return false;
        });
    }

    private void abortActiveSingleFingerGesture(boolean lockOutSingleFingerUntilAllUp) {
        this.longPressHandler.removeCallbacks(this.longPressRunnable);
        if (this.isSpeedBoostActive && !this.settingsStore.isLongPressSticky()) {
            this.clearSpeedBoost();
        }
        int prevGesture = this.activeGesture;
        boolean wasScrubbing = (prevGesture == 3) || this.isUserSeeking;
        this.isLongPressActive = false;
        this.isUserSeeking = false;
        this.activeGesture = 0;
        this.hasDecidedAxis = lockOutSingleFingerUntilAllUp;
        this.zapTargetIndex = this.currentChannelIndex;
        if (prevGesture == 2) {
            this.hideVolumeHud();
        } else if (prevGesture != 0) {
            this.hideGestureIndicator();
        }
        if (wasScrubbing) {
            this.updateProgress();
            this.scheduleAutoHideControls();
        }
    }

    @NonNull
    static float[] computeRemainingPointerAnchor(int actionIndex,
                                                 int pointerCount,
                                                 float x0,
                                                 float y0,
                                                 float x1,
                                                 float y1,
                                                 float fallbackX,
                                                 float fallbackY) {
        if (pointerCount >= 2) {
            return actionIndex == 0 ? new float[]{x1, y1} : new float[]{x0, y0};
        }
        if (pointerCount == 1) {
            return new float[]{x0, y0};
        }
        return new float[]{fallbackX, fallbackY};
    }

    private boolean handleDoubleTap(MotionEvent e) {
        if (!this.settingsStore.isDoubleTapEnabled() || this.player == null) {
            return false;
        }
        long dur = this.player.getDuration();
        if (dur <= 0L) {
            return false;
        }
        float width = this.touchOverlay.getWidth();
        if (width <= 0.0f) {
            width = this.getResources().getDisplayMetrics().widthPixels;
        }
        boolean isForward = e.getX() > width * 0.45f;
        int seconds = this.settingsStore.getDoubleTapSeconds();
        long deltaMs = (long)(isForward ? seconds : -seconds) * 1000L;
        long currentPos = this.player.getCurrentPosition();
        long targetPos = Math.max(0L, Math.min(dur, currentPos + deltaMs));
        this.player.seekTo(targetPos);
        if (!this.isUserSeeking) {
            this.seekBar.setProgress((int)(targetPos * 1000L / dur));
            this.tvPosition.setText((CharSequence)PlayerActivity.formatTime(targetPos));
        }
        String indicatorText = (isForward ? "+" : "\u2212") + seconds + " \u062b";
        this.showTransientIndicator(this.tvIndicatorSeek, indicatorText);
        this.resetAutoHideControls();
        return true;
    }

    private void showEpisodeSummary(String title) {
        int episode;
        String raw = title != null && !title.isEmpty() ? title : (this.currentDisplayTitle != null ? this.currentDisplayTitle : "");
        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(raw);
        String seriesTitle = info != null && info.seriesTitle != null && !info.seriesTitle.isEmpty() ? info.seriesTitle : raw;
        int season = info != null ? info.seasonNum : -1;
        int n = episode = info != null ? info.episodeNum : -1;
        if (seriesTitle.trim().isEmpty()) {
            new MaterialAlertDialogBuilder((Context)this).setTitle(R.string.summary_title).setMessage(R.string.summary_no_title).setPositiveButton(R.string.iptv_close, null).show();
            return;
        }
        EpisodeSummarySheet.newInstance(seriesTitle, season, episode, raw).show(this.getSupportFragmentManager(), "episode_summary");
    }

    private void initPlayer(String url, long seekPos) {
        this.clearEmbeddedSubtitleOffset();
        this.subtitleOffsetMs = 0L;
        this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        this.bakedExternalSubtitleOffsetMs = 0L;
        this.resetSubtitleSyncEpisodeState();
        this.resetSubtitleAutoSyncSession();
        this.directRetryAttempted = false;
        this.videoDecoderName = null;
        this.audioDecoderName = null;
        this.droppedVideoFrames = 0;
        PlayerView playerView = (PlayerView)this.findViewById(R.id.player_view);
        this.trackSelector = new DefaultTrackSelector((Context)this);
        this.applyTrackSelectorConstraints(this.qualityMode);
        this.bandwidthMeter = new DefaultBandwidthMeter.Builder((Context)this).build();
        DefaultRenderersFactory renderersFactory = new SubtitleOffsetRenderersFactory((Context)this, this.subtitleOffsetState).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
        DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(15000);
        if (this.customHttpHeaders != null && !this.customHttpHeaders.isEmpty()) {
            httpDataSourceFactory.setDefaultRequestProperties(this.customHttpHeaders);
        }
        this.playerHttpDataSourceFactory = httpDataSourceFactory;
        this.applyHttpFactoryUserAgent(url, this.customHttpHeaders);
        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory((Context)this, httpDataSourceFactory);
        SubtitleParser.Factory safeSubtitleParserFactory =
                SubtitleOffsetRenderersFactory.createSafeSubtitleParserFactory();
        DefaultExtractorsFactory extractorsFactory = new DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
                .setTsExtractorTimestampSearchBytes(4500 * TsExtractor.TS_PACKET_SIZE)
                .setSubtitleParserFactory(safeSubtitleParserFactory)
                .experimentalSetTextTrackTranscodingEnabled(true);
        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .setSubtitleParserFactory(safeSubtitleParserFactory)
                .experimentalParseSubtitlesDuringExtraction(true);
        ExoPlayer.Builder builder = new ExoPlayer.Builder((Context)this)
                .setRenderersFactory((RenderersFactory)renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setBandwidthMeter((BandwidthMeter)this.bandwidthMeter)
                .setTrackSelector((TrackSelector)this.trackSelector)
                .setSeekParameters(SeekParameters.EXACT)
                .setSeekBackIncrementMs(10000L)
                .setSeekForwardIncrementMs(10000L);
        if (this.player != null) {
            this.releaseAudioEffects();
            if (playerView != null) {
                playerView.setPlayer(null);
            }
            try {
                this.player.release();
            } catch (Throwable ignored) {
            }
            this.player = null;
        }
        boolean dataSaver = this.settingsStore != null && this.settingsStore.isDataSaverBufferEnabled();
        boolean isLocalFile = PlayerActivity.isLocalMediaSource(url, this.currentLocalPath);
        builder.setLoadControl(PlayerActivity.buildPlayerLoadControl(dataSaver, isLocalFile));
        this.player = builder.build();
        this.player.setAudioAttributes(new AudioAttributes.Builder().setUsage(1).setContentType(3).build(), true);
        this.player.setHandleAudioBecomingNoisy(true);
        playerView.setPlayer((Player)this.player);
        this.applySubtitleStyling();
        this.player.setPlaybackSpeed(this.currentPlaybackSpeed);
        this.applySkipSilenceState();
        this.applyRepeatModeState();
        this.applyZoomState();
        this.player.setMediaItem(this.buildMediaItemWithSidecar(url));
        this.player.addAnalyticsListener(new AnalyticsListener(){

            public void onVideoDecoderInitialized(AnalyticsListener.EventTime eventTime, String decoderName, long initializedTimestampMs, long initializationDurationMs) {
                PlayerActivity.this.videoDecoderName = decoderName;
            }

            public void onAudioDecoderInitialized(AnalyticsListener.EventTime eventTime, String decoderName, long initializedTimestampMs, long initializationDurationMs) {
                PlayerActivity.this.audioDecoderName = decoderName;
            }

            public void onDroppedVideoFrames(AnalyticsListener.EventTime eventTime, int droppedFrames, long elapsedMs) {
                PlayerActivity.this.droppedVideoFrames += droppedFrames;
            }
        });
        if (seekPos > 3000L) {
            this.player.seekTo(seekPos - 3000L);
        }
        this.player.prepare();
        this.player.play();
        if (this.isCurrentStreamLive()) {
            this.rebuildLiveFallbackCandidates(url, false);
            this.scheduleLiveBufferingTimeout();
        }
        this.player.addListener(new Player.Listener(){

            public void onTracksChanged(@NonNull Tracks tracks) {
                PlayerActivity.this.applySavedEmbeddedSubtitleTrack();
                PlayerActivity.this.refreshEmbeddedSubtitleOffset();
                PlayerActivity.this.updateSubtitleButtonUI();
                PlayerActivity.this.updateAudioQuickSwitchState();
                if (PlayerActivity.this.activeStremioSubtitleSheet != null
                        && PlayerActivity.this.activeStremioSubtitleSheet.isShowing()) {
                    PlayerActivity.this.activeStremioSubtitleSheet.onHostDataUpdated();
                }
            }

            public void onCues(@NonNull CueGroup cueGroup) {
                PlayerActivity.this.handleLiveAiCues(cueGroup);
            }

            public void onIsPlayingChanged(boolean isPlaying) {
                PlayerActivity.this.updatePlayPauseButton(isPlaying);
                PlayerActivity.this.updatePipActions();
                if (isPlaying) {
                    PlayerActivity.this.scheduleAutoHideControls();
                    PlayerActivity.this.checkAndApplyDnd();
                    PlayerActivity.this.bitrateHandler.removeCallbacks(PlayerActivity.this.bitrateUpdateTask);
                    PlayerActivity.this.bitrateHandler.post(PlayerActivity.this.bitrateUpdateTask);
                } else {
                    PlayerActivity.this.cancelAutoHideControls();
                    PlayerActivity.this.bitrateHandler.removeCallbacks(PlayerActivity.this.bitrateUpdateTask);
                    PlayerActivity.this.saveStremioContinueWatchingAndTrakt();
                }
                if (!PlayerActivity.this.isApplyingRemoteSync && PlayerActivity.this.partyManager.isPartyActive() && PlayerActivity.this.partyManager.isHost() && PlayerActivity.this.player != null) {
                    PlayerActivity.this.partyManager.broadcastSync(PlayerActivity.this.player.getCurrentPosition(), isPlaying);
                }
            }

            public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition, @NonNull Player.PositionInfo newPosition, int reason) {
                if (!PlayerActivity.this.isApplyingRemoteSync && PlayerActivity.this.partyManager.isPartyActive() && PlayerActivity.this.partyManager.isHost() && PlayerActivity.this.player != null) {
                    PlayerActivity.this.partyManager.broadcastSync(PlayerActivity.this.player.getCurrentPosition(), PlayerActivity.this.player.isPlaying());
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    PlayerActivity.this.checkAndApplyEmbeddedSubtitleOffset();
                    PlayerActivity.this.checkOutroAndAutoNext();
                    PlayerActivity.this.subtitleAutoSync.onSeek(Math.max(0L, newPosition.positionMs) * 1000L);
                    if (PlayerActivity.this.liveAiSubEnabled) {
                        PlayerActivity.this.liveAiCueGen++;
                        if (PlayerActivity.this.liveAiCueSession != null) {
                            PlayerActivity.this.liveAiCueSession.onSeek();
                        } else {
                            if (PlayerActivity.this.liveAiSubtitleView != null) {
                                PlayerActivity.this.liveAiSubtitleView.setCues(Collections.emptyList());
                            }
                            if (PlayerActivity.this.liveSubtitleTranslator != null) {
                                PlayerActivity.this.liveSubtitleTranslator.onSeek(PlayerActivity.this.liveAiCueGen);
                            }
                        }
                    }
                }
            }

            public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                if (PlayerActivity.this.currentAspectMode == 3 || PlayerActivity.this.currentAspectMode == 4) {
                    PlayerActivity.this.applyAspectRatioGeometry(PlayerActivity.this.currentAspectMode);
                } else if (PlayerActivity.this.zoomScale > 1.0f || PlayerActivity.this.mirrorFlipActive) {
                    View pv = PlayerActivity.this.playerViewRef();
                    if (pv != null) {
                        pv.post(PlayerActivity.this::applyZoomState);
                    }
                }
            }

            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                if (!playWhenReady) {
                    PlayerActivity.this.cancelLiveBufferingTimeout();
                } else if (PlayerActivity.this.isCurrentStreamLive()
                        && PlayerActivity.this.player != null
                        && PlayerActivity.this.player.getPlaybackState() == 2) {
                    PlayerActivity.this.scheduleLiveBufferingTimeout();
                }
            }

            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == 1) {
                    PlayerActivity.this.cancelLiveBufferingTimeout();
                    if (PlayerActivity.this.isCurrentStreamLive() && PlayerActivity.this.hasLiveStarted && !PlayerActivity.this.isLiveRecovering && PlayerActivity.this.liveReconnectRunnable == null && (PlayerActivity.this.player == null || !PlayerActivity.this.player.getPlayWhenReady())) {
                        PlayerActivity.this.triggerLiveReconnect(false);
                    }
                } else if (playbackState == 4) {
                    PlayerActivity.this.cancelLiveBufferingTimeout();
                    if (PlayerActivity.this.isCurrentStreamLive()) {
                        PlayerActivity.this.triggerLiveReconnect(false);
                        return;
                    }
                    if (PlayerActivity.this.abLoopState.isActive() && PlayerActivity.this.player != null) {
                        PlayerActivity.this.player.seekTo(PlayerActivity.this.abLoopState.getPointAMs());
                        PlayerActivity.this.player.play();
                        return;
                    }
                    long dur = PlayerActivity.this.player.getDuration();
                    if (dur > 0L && PlayerActivity.this.entryId > 0L) {
                        PlayerActivity.this.store.updatePosition(PlayerActivity.this.entryId, dur, dur);
                    }
                    if (dur > 0L && PlayerActivity.this.currentUrl != null && !PlayerActivity.this.currentUrl.isEmpty()) {
                        boolean isLiveEnd = PlayerActivity.this.isCurrentStreamLive();
                        if (!isLiveEnd) {
                            String title = PlayerActivity.this.currentDisplayTitle != null && !PlayerActivity.this.currentDisplayTitle.isEmpty()
                                    ? PlayerActivity.this.currentDisplayTitle
                                    : (PlayerActivity.this.toolbar != null && PlayerActivity.this.toolbar.getTitle() != null
                                            ? PlayerActivity.this.toolbar.getTitle().toString()
                                            : LinkStore.autoName(PlayerActivity.this.currentUrl));
                            String cleanSeries = (PlayerActivity.this.currentEpisodeDisplay != null && !PlayerActivity.this.currentEpisodeDisplay.seriesName.isEmpty())
                                    ? PlayerActivity.this.currentEpisodeDisplay.seriesName
                                    : PlayerActivity.this.syncSeries;
                            String historyUrlEnd = PlayerActivity.this.effectiveHistoryUrl(PlayerActivity.this.currentUrl);
                            HistoryStore.getInstance((Context) PlayerActivity.this).addOrUpdate(
                                    title, historyUrlEnd, null, "video", dur, dur,
                                    PlayerActivity.this.posKey, cleanSeries, PlayerActivity.this.syncSeason, PlayerActivity.this.syncEp);
                        }
                    }
                    if (PlayerActivity.this.posKey != null && !PlayerActivity.this.posKey.isEmpty() && dur > 0L) {
                        new SyncManager((Context)PlayerActivity.this).pushPos(PlayerActivity.this.posKey, dur, dur);
                    }
                    PlayerActivity.this.saveStremioContinueWatchingAndTrakt(dur, dur);
                    PlayerActivity.this.markEpisodeWatchedIfNeeded();
                    PlayerActivity.this.updatePlayPauseButton(false);
                    PlayerActivity.this.showControls();
                    if (PlayerActivity.this.sleepTimerChoice == 0) {
                        PlayerActivity.this.expireSleepTimerWithFadeOut();
                    } else if (PlayerActivity.this.hasStremioNextEpisode()) {
                        PlayerActivity.this.checkStremioBingePrompt(true);
                    } else if (PlayerActivity.this.settingsStore.isAutoNextEnabled() && PlayerActivity.this.nextCandidate != null && !PlayerActivity.this.autoNextDismissed) {
                        PlayerActivity.this.cancelAutoNextCountdown();
                        PlayerActivity.this.playNextEpisode();
                    }
                } else if (playbackState == 2) {
                    PlayerActivity.this.bufferingStartTime = SystemClock.elapsedRealtime();
                    if (PlayerActivity.this.isCurrentStreamLive() && PlayerActivity.this.player != null && PlayerActivity.this.player.getPlayWhenReady()) {
                        PlayerActivity.this.scheduleLiveBufferingTimeout();
                    }
                } else if (playbackState == 3) {
                    PlayerActivity.this.cancelLiveBufferingTimeout();
                    if (PlayerActivity.this.isCurrentStreamLive()) {
                        PlayerActivity.this.onLiveStreamReady();
                    } else if (PlayerActivity.this.loadingHelper != null && PlayerActivity.this.loadingHelper.isVisible()) {
                        PlayerActivity.this.loadingHelper.hide();
                    }
                    PlayerActivity.this.updateCenterTransportButtonsVisibility();
                    PlayerActivity.this.updateEpgTimeline();
                    PlayerActivity.this.updateAudioQuickSwitchState();
                    if (PlayerActivity.this.bufferingStartTime > 0L && SystemClock.elapsedRealtime() - PlayerActivity.this.bufferingStartTime > 2500L && PlayerActivity.this.partyManager.isPartyActive() && !PlayerActivity.this.partyManager.isHost()) {
                        PlayerActivity.this.partyManager.requestSync();
                    }
                    PlayerActivity.this.bufferingStartTime = 0L;
                    if (PlayerActivity.this.layoutErrorPanel != null) {
                        PlayerActivity.this.layoutErrorPanel.setVisibility(8);
                    }
                    PlayerActivity.this.updateProgress();
                    if (PlayerActivity.this.qualityMode != -1) {
                        PlayerActivity.this.applyQualityMode(PlayerActivity.this.qualityMode);
                    }
                    PlayerActivity.this.setupAudioEffects();
                    PlayerActivity.this.applySavedAudioTrack();
                    PlayerActivity.this.applySavedEmbeddedSubtitleTrack();
                    PlayerActivity.this.checkAndApplyDnd();
                    PlayerActivity.this.updateBitratePill();
                }
                PlayerActivity.this.updatePipActions();
            }

            public void onPlayerError(@NonNull PlaybackException error) {
                PlayerActivity.this.cancelLiveBufferingTimeout();
                if (PlayerActivity.this.isCurrentStreamLive() || PlayerActivity.this.isLiveStreamUrl(PlayerActivity.this.currentUrl)) {
                    PlayerActivity.this.triggerLiveReconnect(PlayerActivity.isHttpNetworkError(error));
                    return;
                }
                String errUrl = PlayerActivity.this.currentUrl != null ? PlayerActivity.this.currentUrl.trim() : "";
                boolean isRemoteHttp = (errUrl.regionMatches(true, 0, "http://", 0, 7)
                        || errUrl.regionMatches(true, 0, "https://", 0, 8))
                        && !StremioClient.isLoopbackUrl(errUrl)
                        && !PlayerActivity.isLocalMediaSource(errUrl, PlayerActivity.this.currentLocalPath);
                if (!PlayerActivity.this.directRetryAttempted && isRemoteHttp) {
                    PlayerActivity.this.directRetryAttempted = true;
                    IptvApiClient apiClient = new IptvApiClient();
                    apiClient.resolveDirectUrl(errUrl, new IptvApiClient.Callback<String>(){

                        @Override
                        public void onSuccess(String resolvedUrl) {
                            long p;
                            JSONObject e2;
                            if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed() || PlayerActivity.this.player == null) {
                                return;
                            }
                            if (resolvedUrl == null || resolvedUrl.isEmpty() || resolvedUrl.equalsIgnoreCase(PlayerActivity.this.currentUrl)) {
                                PlayerActivity.this.showErrorPanel();
                                return;
                            }
                            long livePos = Math.max(0L, PlayerActivity.this.player.getCurrentPosition());
                            PlayerActivity.this.currentUrl = resolvedUrl;
                            if (PlayerActivity.this.entryId >= 0L) {
                                PlayerActivity.this.store.updateUrl(PlayerActivity.this.entryId, resolvedUrl);
                            }
                            if (PlayerActivity.this.layoutErrorPanel != null) {
                                PlayerActivity.this.layoutErrorPanel.setVisibility(8);
                            }
                            long resumePos = livePos;
                            if (resumePos <= 3000L && PlayerActivity.this.entryId >= 0L
                                    && (e2 = PlayerActivity.this.store.get(PlayerActivity.this.entryId)) != null
                                    && (p = e2.optLong("pos")) > 3000L) {
                                resumePos = p;
                            }
                            float activeSpeed = PlayerActivity.this.effectivePlaybackSpeed();
                            PlayerActivity.this.audioPrefApplied = false;
                            PlayerActivity.this.embeddedSubPrefApplied = false;
                            MediaItem rebuiltItem = PlayerActivity.this.buildMediaItemWithSidecar(resolvedUrl);
                            if (resumePos > 0L) {
                                PlayerActivity.this.player.setMediaItem(rebuiltItem, resumePos);
                            } else {
                                PlayerActivity.this.player.setMediaItem(rebuiltItem);
                            }
                            PlayerActivity.this.player.setPlaybackSpeed(activeSpeed);
                            if (PlayerActivity.this.subtitleOffsetIsEmbedded) {
                                PlayerActivity.this.subtitleOffsetState.setOffsetMs(PlayerActivity.this.subtitleOffsetMs);
                                PlayerActivity.this.subtitleOffsetState.setScaleFactor(PlayerActivity.this.subtitleScaleFactor);
                            } else {
                                PlayerActivity.this.syncExternalSubtitleLiveOffset();
                            }
                            PlayerActivity.this.player.prepare();
                            PlayerActivity.this.player.play();
                            Toast.makeText((Context)PlayerActivity.this, (int)R.string.used_direct_link, (int)0).show();
                            PlayerActivity.this.showControls();
                        }

                        @Override
                        public void onError(String error) {
                            if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                                return;
                            }
                            PlayerActivity.this.showErrorPanel();
                        }
                    });
                } else {
                    PlayerActivity.this.showErrorPanel();
                }
            }
        });
        this.scheduleAutoHideControls();
    }

    static final int STANDARD_TARGET_BUFFER_BYTES = 96 * 1024 * 1024;
    static final int LOCAL_TARGET_BUFFER_BYTES = 48 * 1024 * 1024;
    static final int DATA_SAVER_TARGET_BUFFER_BYTES = 32 * 1024 * 1024;

    static boolean isLocalMediaSource(@Nullable String url, @Nullable String localPath) {
        if (url != null) {
            String lower = url.trim().toLowerCase(Locale.ROOT);
            if (lower.startsWith("content://") || lower.startsWith("file://") || lower.startsWith("/")) {
                return true;
            }
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                return false;
            }
        }
        return localPath != null && !localPath.trim().isEmpty();
    }

    static DefaultLoadControl buildPlayerLoadControl(boolean dataSaver) {
        return buildPlayerLoadControl(dataSaver, false);
    }

    static DefaultLoadControl buildPlayerLoadControl(boolean dataSaver, boolean isLocalFile) {
        // Hard-cap allocated sample buffers so high-bitrate 4K/8K local files (UFS 4.0) or 4K Remux
        // streams can never fill Android's 512MB Java heap ceiling and trigger OOM in MediaCodec/ExoPlayer.
        DefaultLoadControl.Builder b = new DefaultLoadControl.Builder()
                .setPrioritizeTimeOverSizeThresholds(false);
        if (isLocalFile) {
            b.setBufferDurationsMs(4000, 8000, 500, 1000)
                    .setTargetBufferBytes(LOCAL_TARGET_BUFFER_BYTES);
        } else if (dataSaver) {
            b.setBufferDurationsMs(8000, 15000, 1500, 3000)
                    .setTargetBufferBytes(DATA_SAVER_TARGET_BUFFER_BYTES);
        } else {
            b.setBufferDurationsMs(15000, 30000, 2500, 5000)
                    .setTargetBufferBytes(STANDARD_TARGET_BUFFER_BYTES);
        }
        return b.build();
    }

    private void showErrorPanel() {
        if (this.tvErrorMessage != null) {
            this.tvErrorMessage.setText(R.string.error_play_failed_hint);
        }
        if (this.layoutErrorPanel != null) {
            this.layoutErrorPanel.setVisibility(0);
        }
        this.showControls();
    }

    private void togglePlayPause() {
        if (this.player == null) {
            return;
        }
        this.cancelAutoNextCountdown();
        this.cancelSleepFadeOut();
        if (this.player.isPlaying()) {
            this.player.pause();
            this.flashPlayPauseIndicator(false);
        } else {
            if (this.player.getPlaybackState() == 4) {
                this.player.seekTo(0L);
            }
            this.player.play();
            this.flashPlayPauseIndicator(true);
        }
        this.resetAutoHideControls();
        this.updatePipActions();
    }

    private void updatePlayPauseButton(boolean isPlaying) {
        int res = isPlaying ? R.drawable.ic_pause : R.drawable.ic_play;
        if (this.btnPlayPause != null) {
            this.btnPlayPause.setImageResource(res);
        }
        if (this.btnAudioOnlyPlayPause != null) {
            this.btnAudioOnlyPlayPause.setImageResource(res);
        }
    }

    private void cycleSpeed() {
        float nextSpeed;
        if (this.player == null) {
            return;
        }
        float speedBeforeCycle = this.effectivePlaybackSpeed();
        if (this.isSpeedBoostActive) {
            this.isSpeedBoostActive = false;
            this.isLongPressActive = false;
            if (this.tvIndicatorHold != null) {
                this.tvIndicatorHold.removeCallbacks(this.hideHoldIndicatorRunnable);
                this.tvIndicatorHold.animate().cancel();
                this.tvIndicatorHold.setAlpha(1.0f);
                this.tvIndicatorHold.setVisibility(8);
            }
        }
        this.currentPlaybackSpeed = nextSpeed = SettingsStore.getNextSpeed(speedBeforeCycle);
        this.player.setPlaybackSpeed(this.currentPlaybackSpeed);
        String speedLabel = SettingsStore.formatSpeed(this.currentPlaybackSpeed);
        this.btnSpeed.setText((CharSequence)speedLabel);
        this.updateFinishTimeDisplay();
        this.showTransientIndicator(this.tvIndicatorSpeed, speedLabel);
        this.resetAutoHideControls();
        this.updatePipActions();
    }

    private void applyTrackSelectorConstraints(int mode) {
        if (this.trackSelector == null) return;
        DefaultTrackSelector.Parameters.Builder pb = this.trackSelector.buildUponParameters()
                .setPreferredTextLanguages("ar", "ara")
                .setSelectUndeterminedTextLanguage(true);
        if (mode > 0) {
            pb.setMaxVideoSize(Integer.MAX_VALUE, mode)
                    .setMaxVideoBitrate(SettingsStore.maxBitrateForHeight(mode))
                    .setExceedVideoConstraintsIfNecessary(true);
        } else {
            pb.clearVideoSizeConstraints()
                    .setMaxVideoBitrate(Integer.MAX_VALUE)
                    .setExceedVideoConstraintsIfNecessary(true);
        }
        this.trackSelector.setParameters(pb);
    }

    private void applyQualityMode(int mode) {
        if (this.player == null || this.trackSelector == null) {
            return;
        }
        this.applyTrackSelectorConstraints(mode);
        if (mode == -1) {
            this.clearPinnedVideo();
            return;
        }
        TreeSet<Integer> heights = this.collectVideoHeights();
        if (heights.isEmpty()) {
            return;
        }
        if (mode == -2) {
            this.pinVideoHeight(heights.last());
            return;
        }
        if (heights.size() <= 1) {
            this.clearPinnedVideo();
            return;
        }
        Integer chosen = heights.floor(mode);
        if (chosen == null) {
            chosen = heights.ceiling(mode);
        }
        if (chosen != null) {
            this.pinVideoHeight(chosen);
        }
    }

    private TreeSet<Integer> collectVideoHeights() {
        TreeSet<Integer> set = new TreeSet<Integer>();
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 2) continue;
            for (int i = 0; i < g.length; ++i) {
                int h;
                if (!g.isTrackSupported(i) || (h = g.getTrackFormat((int)i).height) <= 0) continue;
                set.add(h);
            }
        }
        return set;
    }

    private void pinVideoHeight(int h) {
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 2) continue;
            for (int i = 0; i < g.length; ++i) {
                if (!g.isTrackSupported(i) || g.getTrackFormat((int)i).height != h) continue;
                this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(2).addOverride(new TrackSelectionOverride(g.getMediaTrackGroup(), i)).build());
                return;
            }
        }
    }

    private void clearPinnedVideo() {
        if (this.player == null) {
            return;
        }
        this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(2).build());
    }

    private boolean isDownloadableHttpStream() {
        return this.currentUrl != null
                && this.currentUrl.startsWith("http")
                && !this.isCurrentStreamLive();
    }

    private void showQualityDialog() {
        this.resetAutoHideControls();
        if (this.player == null) {
            return;
        }
        TreeSet<Integer> hSet = this.collectVideoHeights();
        ArrayList<Integer> heights = new ArrayList<Integer>(hSet);
        Collections.sort(heights, Collections.reverseOrder());
        if (heights.size() > 1) {
            CharSequence[] items = new CharSequence[heights.size() + 2];
            items[0] = T.tr("تلقائي (AUTO)", "Auto (AUTO)");
            items[1] = T.tr("أعلى جودة (", "Best quality (") + heights.get(0) + "p)";
            int checked = this.qualityMode == -1 ? 0 : (this.qualityMode == -2 ? 1 : -1);
            for (int i = 0; i < heights.size(); ++i) {
                int h = heights.get(i);
                items[i + 2] = h + "p" + (h <= 480 ? T.tr(" — توفير بيانات", " — data saver") : "");
                if (this.qualityMode == h) {
                    checked = i + 2;
                }
            }
            new MaterialAlertDialogBuilder((Context)this)
                    .setTitle(R.string.quality_dialog_title)
                    .setSingleChoiceItems(items, checked, (d, which) -> {
                        this.qualityMode = which == 0 ? -1 : (which == 1 ? -2 : (Integer)heights.get(which - 2));
                        this.getSharedPreferences("myplyr_settings", 0).edit().putInt(KEY_QUALITY_MODE, this.qualityMode).apply();
                        this.updateQualityLabel();
                        this.applyQualityMode(this.qualityMode);
                        d.dismiss();
                        Toast.makeText((Context)this, (CharSequence)this.getString(R.string.ui_quality, new Object[]{items[which]}), (int)0).show();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        this.showSingleQualityOptionsDialog(heights);
    }

    private void showSingleQualityOptionsDialog(List<Integer> heights) {
        final int curH = !heights.isEmpty() ? heights.get(0) : (this.player != null ? this.player.getVideoSize().height : 0);
        final float d = this.getResources().getDisplayMetrics().density;
        int pad = (int)(16.0f * d);

        LinearLayout root = new LinearLayout((Context)this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int)(8.0f * d), pad, (int)(8.0f * d));

        TextView tvSummary = new TextView((Context)this);
        tvSummary.setTextSize(13.5f);
        tvSummary.setTextColor(ContextCompat.getColor((Context)this, R.color.text_secondary));
        tvSummary.setLineSpacing(0f, 1.25f);
        tvSummary.setTextDirection(View.TEXT_DIRECTION_RTL);
        tvSummary.setText(this.buildSingleQualitySummary(curH, this.lastKnownSize));
        root.addView(tvSummary);

        final AlertDialog dialog = new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.quality_single_stream_title)
                .setView((View)root)
                .setNegativeButton(R.string.iptv_close, null)
                .create();

        String seriesQuery = (this.currentEpisodeDisplay != null && !this.currentEpisodeDisplay.seriesName.isEmpty())
                ? this.currentEpisodeDisplay.seriesName
                : (this.syncSeries != null ? EpisodeTitleHelper.stripIptvNoise(this.syncSeries) : "");
        if (seriesQuery != null && !seriesQuery.trim().isEmpty()) {
            this.addQualityActionRow(root, d, T.tr("🔍  بحث عن نسخة أخف للمسلسل (SD / HEVC)", "🔍  Search for a lighter release of the series (SD / HEVC)"), v -> {
                dialog.dismiss();
                this.searchLighterSeriesVersions(seriesQuery.trim());
            });
        }

        if (this.isDownloadableHttpStream()) {
            this.addQualityActionRow(root, d, T.tr("⬇  تحميل الحلقة بحجم أصغر (480p / 360p)", "⬇  Download the episode in a smaller size (480p / 360p)"), v -> {
                dialog.dismiss();
                this.startDownloadFromPlayer();
            });
        }

        boolean dataSaverOn = this.settingsStore != null && this.settingsStore.isDataSaverBufferEnabled();
        this.addQualityActionRow(root, d,
                T.tr("📶  توفير البافر (تقليل التحميل المسبق): ", "📶  Buffer saver (reduce preloading): ") + (dataSaverOn ? T.tr("مفعّل ✓", "On ✓") : T.tr("متوقّف", "Off")),
                v -> {
                    if (this.settingsStore != null) {
                        boolean next = !this.settingsStore.isDataSaverBufferEnabled();
                        this.settingsStore.setDataSaverBufferEnabled(next);
                        Toast.makeText((Context)this,
                                next ? R.string.data_saver_enabled_toast : R.string.data_saver_disabled_toast,
                                Toast.LENGTH_SHORT).show();
                    }
                    dialog.dismiss();
                });

        String curPrefLabel = this.qualityMode == -1 ? "AUTO" : (this.qualityMode == -2 ? "MAX" : (this.qualityMode + "p"));
        this.addQualityActionRow(root, d,
                T.tr("⚙  سقف الجودة الافتراضي (للبثوث متعددة الجودات): ", "⚙  Default quality cap (for multi-quality streams): ") + curPrefLabel,
                v -> {
                    dialog.dismiss();
                    this.showDefaultQualityCapPicker();
                });

        dialog.show();

        final WeakReference<AlertDialog> qDialogRef = new WeakReference<>(dialog);
        final WeakReference<TextView> qSummaryRef = new WeakReference<>(tvSummary);
        if (this.lastKnownSize <= 0L) {
            this.probeMediaSize(total -> {
                AlertDialog qd = qDialogRef.get();
                TextView qs = qSummaryRef.get();
                if (total > 0L && !this.isFinishing() && !this.isDestroyed()
                        && qd != null && qd.isShowing() && qs != null) {
                    this.lastKnownSize = total;
                    qs.setText(this.buildSingleQualitySummary(curH, total));
                }
            });
        }
    }

    private String buildSingleQualitySummary(int curH, long sizeBytes) {
        StringBuilder sb = new StringBuilder();
        sb.append(T.tr("هذا الفيديو يبثّه السيرفر بجودة واحدة فقط", "The server streams this video in one quality only"));
        if (curH > 0 || sizeBytes > 0L) {
            sb.append(" (");
            if (curH > 0) sb.append(curH).append("p");
            if (curH > 0 && sizeBytes > 0L) sb.append(" · ");
            if (sizeBytes > 0L) sb.append(this.fmtSize(sizeBytes));
            sb.append(")");
        }
        sb.append(T.tr(".\nلا يمكن تقليل دقة البث المباشر من نفس الرابط، لكن يمكنك:", ".\nThe live stream quality can't be lowered on the same link, but you can:"));
        return sb.toString();
    }

    private void addQualityActionRow(LinearLayout parent, float density, String label, View.OnClickListener click) {
        MaterialButton btn = new MaterialButton((Context)this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int)(8.0f * density);
        btn.setLayoutParams(lp);
        btn.setText((CharSequence)label);
        btn.setAllCaps(false);
        btn.setTextSize(13.0f);
        btn.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        btn.setOnClickListener(click);
        parent.addView((View)btn);
    }

    private void showDefaultQualityCapPicker() {
        CharSequence[] labels = new CharSequence[]{T.tr("تلقائي (AUTO)", "Auto (AUTO)"), T.tr("360p — توفير أقصى", "360p — maximum saving"), T.tr("480p — متوسط", "480p — medium"), T.tr("720p — عالي", "720p — high"), T.tr("أعلى جودة (MAX)", "Best quality (MAX)")};
        int[] modes = new int[]{-1, 360, 480, 720, -2};
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == this.qualityMode) {
                checked = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.quality_default_cap_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    this.qualityMode = modes[which];
                    this.getSharedPreferences("myplyr_settings", 0).edit().putInt(KEY_QUALITY_MODE, this.qualityMode).apply();
                    this.updateQualityLabel();
                    this.applyQualityMode(this.qualityMode);
                    d.dismiss();
                    Toast.makeText((Context)this, (CharSequence)this.getString(R.string.ui_quality, new Object[]{labels[which]}), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static final class LighterSeriesMatch {
        final JSONObject sub;
        final IptvModels.Item item;
        final int score;

        LighterSeriesMatch(JSONObject sub, IptvModels.Item item, int score) {
            this.sub = sub;
            this.item = item;
            this.score = score;
        }
    }

    private void searchLighterSeriesVersions(String seriesQuery) {
        Toast.makeText((Context)this, R.string.searching_lighter_versions, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<LighterSeriesMatch> matches = new ArrayList<LighterSeriesMatch>();
            try {
                IptvFtsStore fts = IptvFtsStore.getInstance((Context)this);
                IptvStore iptvStore = new IptvStore((Context)this);
                List<JSONObject> subs = iptvStore.getAll();
                java.util.Map<Long, JSONObject> subById = new java.util.HashMap<Long, JSONObject>();
                for (JSONObject s : subs) {
                    if (s != null) subById.put(s.optLong("id", -1L), s);
                }
                java.util.Set<String> seen = new java.util.HashSet<String>();
                if (fts != null) {
                    for (JSONObject s : subs) {
                        if (s == null) continue;
                        long sid = s.optLong("id", -1L);
                        List<IptvModels.Item> hits = fts.search(sid, "series", seriesQuery, 20);
                        for (IptvModels.Item it : hits) {
                            if (it == null || it.id == null) continue;
                            String dedup = sid + ":" + it.id;
                            if (!seen.add(dedup)) continue;
                            matches.add(new LighterSeriesMatch(s, it, scoreLighterVariant(it.name)));
                        }
                    }
                    if (matches.isEmpty()) {
                        List<IptvModels.Item> hits = fts.search(-1L, "series", seriesQuery, 20);
                        for (IptvModels.Item it : hits) {
                            if (it == null || it.id == null) continue;
                            JSONObject s = !subs.isEmpty() ? subs.get(0) : null;
                            matches.add(new LighterSeriesMatch(s, it, scoreLighterVariant(it.name)));
                        }
                    }
                }
                Collections.sort(matches, (a, b) -> Integer.compare(b.score, a.score));
            } catch (Throwable ignored) {
            }
            this.runOnUiThread(() -> {
                if (this.isFinishing() || this.isDestroyed()) return;
                if (matches.isEmpty()) {
                    Toast.makeText((Context)this, R.string.no_lighter_versions_found, Toast.LENGTH_LONG).show();
                    return;
                }
                CharSequence[] labels = new CharSequence[matches.size()];
                for (int i = 0; i < matches.size(); i++) {
                    LighterSeriesMatch m = matches.get(i);
                    String subName = m.sub != null ? m.sub.optString("name", "") : "";
                    labels[i] = subName.isEmpty() ? m.item.name : (m.item.name + "  [" + subName + "]");
                }
                new MaterialAlertDialogBuilder((Context)this)
                        .setTitle(R.string.lighter_versions_dialog_title)
                        .setItems(labels, (d, which) -> {
                            LighterSeriesMatch chosen = matches.get(which);
                            if (chosen.sub == null) return;
                            Intent intent = new Intent((Context)this, IptvSeriesActivity.class);
                            long sid = chosen.sub.optLong("id", -1L);
                            intent.putExtra("id", sid);
                            intent.putExtra("server", chosen.sub.optString("server", ""));
                            List<String> mList = IptvStore.getMirrors(chosen.sub);
                            if (mList != null && !mList.isEmpty()) {
                                intent.putStringArrayListExtra("mirrors", new ArrayList<String>(mList));
                            }
                            intent.putExtra("username", chosen.sub.optString("username", ""));
                            intent.putExtra("password", chosen.sub.optString("password", ""));
                            intent.putExtra("series_id", chosen.item.id);
                            intent.putExtra("name", chosen.item.name);
                            if (chosen.item.iconUrl != null) {
                                intent.putExtra("cover", chosen.item.iconUrl);
                            }
                            this.startActivity(intent);
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show();
            });
        }).start();
    }

    private static int scoreLighterVariant(String name) {
        if (name == null) return 0;
        String u = name.toUpperCase(Locale.US);
        int score = 0;
        if (u.contains("SD") || u.contains("LOW") || u.contains("360") || u.contains("480")) score += 3;
        if (u.contains("HEVC") || u.contains("H265") || u.contains("X265")) score += 2;
        if (u.contains("720")) score += 1;
        return score;
    }

    private void updateQualityLabel() {
        if (this.btnQuality == null) {
            return;
        }
        if (this.qualityMode == -1) {
            this.btnQuality.setText((CharSequence)"AUTO");
        } else if (this.qualityMode == -2) {
            this.btnQuality.setText((CharSequence)"MAX");
        } else {
            this.btnQuality.setText((CharSequence)(this.qualityMode + "p"));
        }
    }

    private void showVideoInfoDialog() {
        this.resetAutoHideControls();
        if (this.player == null || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.activeVideoInfoDialog != null && this.activeVideoInfoDialog.isShowing()) {
            try {
                this.activeVideoInfoDialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        TextView tv = new TextView((Context)this);
        int pad = (int)(16.0f * this.getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        // Avoid setTextIsSelectable(true) here: it allocates DynamicLayout/Editor/SpannableStringBuilder
        // and triggers Bidi reflow OOM under memory pressure, while the Copy button copies the full text.
        tv.setTextSize(13.0f);
        tv.setTextDirection(View.TEXT_DIRECTION_RTL);
        String rawInfo = this.buildVideoInfoText(this.lastKnownSize > 0L ? this.lastKnownSize : -1L);
        this.lastVideoInfoText = PlayerActivity.capCopyText(rawInfo, MAX_VIDEO_INFO_COPY_CHARS);
        tv.setText((CharSequence) PlayerActivity.capDialogDisplayText(
                rawInfo, MAX_VIDEO_INFO_DISPLAY_CHARS, VIDEO_INFO_TRUNCATED_FOOTER));
        ScrollView sv = new ScrollView((Context)this);
        sv.addView((View)tv);
        final AlertDialog dialog = new MaterialAlertDialogBuilder((Context)this)
                .setTitle((CharSequence)"\u062e\u0635\u0627\u0626\u0635 \u0627\u0644\u0641\u064a\u062f\u064a\u0648")
                .setView((View)sv)
                .setPositiveButton(R.string.ok, null)
                .setNeutralButton((CharSequence)"\u0627\u0644\u0645\u0633\u0627\u0631 \u0627\u0644\u0635\u0648\u062a\u064a", (d, w) -> this.showAudioTrackDialog())
                .setNegativeButton((CharSequence)"\u0646\u0633\u062e", (d, w) -> {
                    try {
                        ClipboardManager cm = (ClipboardManager)this.getSystemService("clipboard");
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText((CharSequence)"video-info", (CharSequence)this.lastVideoInfoText));
                            Toast.makeText((Context)this, (CharSequence)"\u062a\u0645 \u0646\u0633\u062e \u0627\u0644\u062a\u0641\u0627\u0635\u064a\u0644", (int)0).show();
                        }
                    } catch (Exception exception) {
                        // empty catch block
                    }
                })
                .show();
        final AtomicBoolean dialogDismissed = new AtomicBoolean(false);
        final WeakReference<AlertDialog> dialogRef = new WeakReference<>(dialog);
        final WeakReference<TextView> tvRef = new WeakReference<>(tv);
        this.activeVideoInfoDialog = dialog;
        dialog.setOnDismissListener(d -> {
            dialogDismissed.set(true);
            if (this.activeVideoInfoDialog == dialog) {
                this.activeVideoInfoDialog = null;
            }
        });
        this.probeMediaSize(total -> {
            AlertDialog d = dialogRef.get();
            TextView targetTv = tvRef.get();
            if (dialogDismissed.get() || this.isFinishing() || this.isDestroyed()
                    || d == null || !d.isShowing() || targetTv == null) {
                return;
            }
            this.lastKnownSize = total;
            String updated = this.buildVideoInfoText(total);
            this.lastVideoInfoText = PlayerActivity.capCopyText(updated, MAX_VIDEO_INFO_COPY_CHARS);
            targetTv.setText((CharSequence) PlayerActivity.capDialogDisplayText(
                    updated, MAX_VIDEO_INFO_DISPLAY_CHARS, VIDEO_INFO_TRUNCATED_FOOTER));
        });
    }

    private String audioTrackLabel(Format fmt, int n) {
        if (fmt == null) {
            return "\u0645\u0633\u0627\u0631 " + n;
        }
        String langName = this.langLabel(fmt.language);
        StringBuilder sb = new StringBuilder();
        if (!langName.isEmpty()) {
            sb.append(langName);
        } else if (fmt.label != null && !fmt.label.trim().isEmpty()) {
            sb.append(fmt.label.trim());
        } else {
            sb.append("\u0645\u0633\u0627\u0631 ").append(n);
        }
        if (fmt.codecs != null && !fmt.codecs.isEmpty()) {
            sb.append(" \u00b7 ").append(fmt.codecs.toUpperCase(Locale.US));
        }
        if (fmt.channelCount > 0) {
            sb.append(" \u00b7 ").append(fmt.channelCount).append("ch");
        }
        return sb.toString();
    }

    private void showAudioTrackDialog() {
        this.resetAutoHideControls();
        if (this.player == null) {
            return;
        }
        ArrayList<Tracks.Group> groups = new ArrayList<Tracks.Group>();
        ArrayList<Integer> indexes = new ArrayList<Integer>();
        int selected = -1;
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 1) continue;
            for (int i = 0; i < g.length; ++i) {
                if (!g.isTrackSupported(i)) continue;
                groups.add(g);
                indexes.add(i);
                if (!g.isTrackSelected(i)) continue;
                selected = groups.size() - 1;
            }
        }
        if (groups.isEmpty()) {
            Toast.makeText((Context)this, (CharSequence)"\u0644\u0627 \u062a\u0648\u062c\u062f \u0645\u0633\u0627\u0631\u0627\u062a \u0635\u0648\u062a\u064a\u0629 \u0641\u064a \u0647\u0630\u0627 \u0627\u0644\u0641\u064a\u062f\u064a\u0648 \u0628\u0639\u062f", (int)0).show();
            return;
        }
        CharSequence[] labels = new CharSequence[groups.size()];
        for (int k = 0; k < groups.size(); ++k) {
            labels[k] = this.audioTrackLabel(((Tracks.Group)groups.get(k)).getTrackFormat(((Integer)indexes.get(k)).intValue()), k + 1) + (k == selected ? "  \u2713" : "");
        }
        new MaterialAlertDialogBuilder((Context)this).setTitle((CharSequence)"\u0627\u0644\u0645\u0633\u0627\u0631 \u0627\u0644\u0635\u0648\u062a\u064a").setSingleChoiceItems(labels, selected, (d, which) -> {
            Tracks.Group g = (Tracks.Group)groups.get(which);
            int ti = (Integer)indexes.get(which);
            this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(1).addOverride(new TrackSelectionOverride(g.getMediaTrackGroup(), ti)).build());
            String scopeKey = this.trackPrefScopeKey();
            if (!scopeKey.isEmpty()) {
                try {
                    Format fsel = g.getTrackFormat(ti);
                    String lang = fsel.language == null ? "" : fsel.language;
                    PlaybackPrefs.get((Context)this).setAudioTrackFor(scopeKey, lang);
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
            Toast.makeText((Context)this, (CharSequence)labels[which].toString().replace("  \u2713", ""), (int)0).show();
            d.dismiss();
            this.resetAutoHideControls();
        }).setNegativeButton(R.string.cancel, null).show();
    }

    @NonNull
    static String resolveTrackPrefScopeKey(@Nullable String syncSeries, @Nullable String fallbackMediaKey) {
        if (syncSeries != null && !syncSeries.trim().isEmpty()) {
            return syncSeries.trim();
        }
        if (fallbackMediaKey != null && !fallbackMediaKey.trim().isEmpty()) {
            return fallbackMediaKey.trim();
        }
        return "";
    }

    @NonNull
    private String trackPrefScopeKey() {
        return PlayerActivity.resolveTrackPrefScopeKey(this.syncSeries, this.currentSavedSubtitleKey());
    }

    private void applySavedAudioTrack() {
        if (this.audioPrefApplied || this.player == null) {
            return;
        }
        this.audioPrefApplied = true;
        String scopeKey = this.trackPrefScopeKey();
        if (scopeKey.isEmpty()) {
            return;
        }
        String want = null;
        try {
            want = PlaybackPrefs.get((Context)this).audioTrackFor(scopeKey);
        }
        catch (Exception exception) {
            // empty catch block
        }
        if (want == null || want.trim().isEmpty()) {
            return;
        }
        String wanted = want.trim().toLowerCase(Locale.ROOT);
        Tracks tracks = this.player.getCurrentTracks();
        Tracks.Group matched = null;
        int matchedIndex = -1;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 1) continue;
            for (int i = 0; i < g.length; ++i) {
                String lang;
                if (!g.isTrackSupported(i) || (lang = g.getTrackFormat((int)i).language) == null || !lang.trim().toLowerCase(Locale.ROOT).startsWith(wanted)) continue;
                matched = g;
                matchedIndex = i;
            }
        }
        if (matched == null || this.player == null) {
            return;
        }
        this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(1).addOverride(new TrackSelectionOverride(matched.getMediaTrackGroup(), matchedIndex)).build());
    }

    @NonNull
    private static String embeddedTrackPrefToken(@Nullable Format fmt) {
        if (fmt == null) return "";
        String lang = fmt.language != null ? fmt.language.trim().toLowerCase(Locale.ROOT) : "";
        String label = fmt.label != null ? SeriesPrefs.normTitle(fmt.label) : "";
        if (!lang.isEmpty() && !label.isEmpty()) {
            return lang + "|" + label;
        }
        if (!lang.isEmpty()) {
            return lang;
        }
        return !label.isEmpty() ? "|" + label : "";
    }

    private void applySavedEmbeddedSubtitleTrack() {
        if (this.embeddedSubPrefApplied || this.player == null) {
            return;
        }
        if (this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())) {
            this.embeddedSubPrefApplied = true;
            return;
        }
        Tracks tracks = this.player.getCurrentTracks();
        boolean hasAnyTextGroup = false;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() == 3 && g.length > 0) {
                hasAnyTextGroup = true;
                break;
            }
        }
        if (!hasAnyTextGroup) {
            return;
        }
        this.embeddedSubPrefApplied = true;
        String scopeKey = this.trackPrefScopeKey();
        if (scopeKey.isEmpty()) {
            return;
        }
        String want = null;
        try {
            want = PlaybackPrefs.get((Context)this).embeddedSubTrackFor(scopeKey);
        } catch (Exception ignored) {
        }
        if (want == null || want.trim().isEmpty()) {
            return;
        }
        String wanted = want.trim().toLowerCase(Locale.ROOT);
        if (PlaybackPrefs.EMB_SUB_OFF.equals(wanted)) {
            this.player.setTrackSelectionParameters(
                    this.player.getTrackSelectionParameters().buildUpon()
                            .clearOverridesOfType(3)
                            .setTrackTypeDisabled(3, true)
                            .build());
            this.clearEmbeddedSubtitleOffset();
            this.updateSubtitleButtonUI();
            return;
        }
        String wantLang = wanted;
        String wantLabel = "";
        int sep = wanted.indexOf('|');
        if (sep >= 0) {
            wantLang = wanted.substring(0, sep).trim();
            wantLabel = wanted.substring(sep + 1).trim();
        }
        Tracks.Group bestGroup = null;
        int bestIndex = -1;
        int bestScore = 0;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; ++i) {
                if (!g.isTrackSupported(i)) continue;
                Format fmt = g.getTrackFormat(i);
                if (!this.isEmbeddedSubtitleFormat(fmt)) continue;
                String lang = fmt.language != null ? fmt.language.trim().toLowerCase(Locale.ROOT) : "";
                String label = fmt.label != null ? SeriesPrefs.normTitle(fmt.label).toLowerCase(Locale.ROOT) : "";
                int score = 0;
                if (!wantLang.isEmpty() && (lang.equals(wantLang) || lang.startsWith(wantLang))) {
                    score += 2;
                }
                if (!wantLabel.isEmpty() && label.equals(wantLabel)) {
                    score += 3;
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestGroup = g;
                    bestIndex = i;
                }
            }
        }
        if (bestGroup != null && bestIndex >= 0) {
            this.player.setTrackSelectionParameters(
                    this.player.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(3, false)
                            .clearOverridesOfType(3)
                            .addOverride(new TrackSelectionOverride(bestGroup.getMediaTrackGroup(), bestIndex))
                            .build());
            this.refreshEmbeddedSubtitleOffset();
            this.updateSubtitleButtonUI();
        }
    }

    private View playerViewRef() {
        return this.findViewById(R.id.player_view);
    }

    private void applyZoomState() {
        View pv = this.playerViewRef();
        if (pv == null) {
            return;
        }
        float clamped = Math.max(1.0f, Math.min(4.0f, this.zoomScale));
        pv.setScaleX(clamped);
        pv.setScaleY(clamped);
        if (pv.getWidth() > 0 && pv.getHeight() > 0) {
            pv.setPivotX((float)pv.getWidth() / 2.0f);
            pv.setPivotY((float)pv.getHeight() / 2.0f);
        }
        this.clampZoomTranslation();
        this.applyMirrorState();
    }

    private void applyMirrorState() {
        View pv = this.playerViewRef();
        if (!(pv instanceof PlayerView)) {
            return;
        }
        View videoSurface = ((PlayerView)pv).getVideoSurfaceView();
        if (videoSurface == null) {
            return;
        }
        int w = videoSurface.getWidth();
        int h = videoSurface.getHeight();
        if (w > 0 && h > 0) {
            videoSurface.setPivotX((float)w / 2.0f);
            videoSurface.setPivotY((float)h / 2.0f);
        }
        videoSurface.setScaleX(this.mirrorFlipActive ? -1.0f : 1.0f);
    }

    private void clampZoomTranslation() {
        View pv = this.playerViewRef();
        if (pv == null) {
            return;
        }
        float maxX = (float)pv.getWidth() * (this.zoomScale - 1.0f) / 2.0f;
        float maxY = (float)pv.getHeight() * (this.zoomScale - 1.0f) / 2.0f;
        float tx = Math.max(-maxX, Math.min(maxX, pv.getTranslationX()));
        float ty = Math.max(-maxY, Math.min(maxY, pv.getTranslationY()));
        pv.setTranslationX(tx);
        pv.setTranslationY(ty);
    }

    private void panZoomedView(MotionEvent event) {
        View pv = this.playerViewRef();
        if (pv == null) {
            return;
        }
        if (event.getPointerCount() > 1) {
            return;
        }
        pv.setTranslationX(pv.getTranslationX() + event.getX() - this.touchDownX);
        pv.setTranslationY(pv.getTranslationY() + event.getY() - this.touchDownY);
        this.touchDownX = event.getX();
        this.touchDownY = event.getY();
        this.clampZoomTranslation();
    }

    private void resetZoom() {
        this.zoomScale = 1.0f;
        View pv = this.playerViewRef();
        if (pv != null) {
            pv.setScaleX(1.0f);
            pv.setScaleY(1.0f);
            pv.setTranslationX(0.0f);
            pv.setTranslationY(0.0f);
        }
        this.applyMirrorState();
    }

    private void setControlsLocked(boolean locked) {
        this.isControlsLocked = locked;
        if (locked) {
            this.hideSubtitleSyncBar();
            this.hideControls();
            if (this.topBar != null) {
                this.topBar.animate().cancel();
                this.topBar.setVisibility(8);
            }
            if (this.bottomControls != null) {
                this.bottomControls.animate().cancel();
                this.bottomControls.setVisibility(8);
            }
            if (this.layoutCenterTransport != null) {
                this.layoutCenterTransport.animate().cancel();
                this.layoutCenterTransport.setVisibility(8);
            }
            if (this.tvLockPill != null) {
                UiPolish.animateVisibility(this.tvLockPill, true, -this.dpToPx(12.0f));
            }
            this.updateActiveControlTints();
            Toast.makeText((Context)this, (CharSequence)"\u0642\u064f\u0641\u0644\u062a \u0627\u0644\u0634\u0627\u0634\u0629 \u2014 \u0627\u0636\u063a\u0637 \u0645\u0637\u0648\u0644\u0627\u064b \u0639\u0644\u0649 \ud83d\udd12 \u0644\u0644\u0641\u062a\u062d", (int)0).show();
        } else {
            if (this.tvLockPill != null) {
                UiPolish.animateVisibility(this.tvLockPill, false, -this.dpToPx(12.0f));
            }
            this.updateActiveControlTints();
            this.showControls();
            this.resetAutoHideControls();
        }
        this.syncOverlayBackCallbackState();
    }

    private void showSkipIntroSettings() {
        int[] options = new int[]{0, 30, 60, 85, 90, 120, 150};
        CharSequence[] labels = new String[options.length];
        labels[0] = "\u0645\u0639\u0637\u0651\u0644";
        for (int i = 1; i < options.length; ++i) {
            labels[i] = "\u062a\u062e\u0637\u064a " + options[i] + " \u062b\u0627\u0646\u064a\u0629";
        }
        int checked = 0;
        for (int i = 0; i < options.length; ++i) {
            if (options[i] != this.skipIntroSec) continue;
            checked = i;
        }
        new MaterialAlertDialogBuilder((Context)this).setTitle((CharSequence)"\u062a\u062e\u0637\u064a \u0627\u0644\u0645\u0642\u062f\u0645\u0629").setSingleChoiceItems(labels, checked, (d, which) -> {
            String key;
            this.skipIntroSec = options[which];
            String string2 = key = this.syncSeries != null && !this.syncSeries.isEmpty() ? this.syncSeries : this.currentDisplayTitle;
            if (key != null && !key.isEmpty()) {
                try {
                    PlaybackPrefs.get((Context)this).setSkipIntroSecFor(key, this.skipIntroSec);
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
            this.updateSkipIntroVisibility();
            d.dismiss();
        }).setNegativeButton(R.string.cancel, null).show();
    }

    private void updateSkipIntroVisibility() {
        if (this.btnSkipIntro == null) {
            return;
        }
        if (this.skipIntroSec <= 0 || this.player == null || this.isControlsLocked) {
            this.btnSkipIntro.setVisibility(8);
            return;
        }
        long pos = this.player.getCurrentPosition();
        boolean withinIntro = pos >= 0L && pos < (long)this.skipIntroSec * 1000L + 5000L;
        this.btnSkipIntro.setVisibility(withinIntro ? 0 : 8);
        this.btnSkipIntro.setText((CharSequence)("\u23ed \u062a\u062e\u0637\u064a " + this.skipIntroSec + "\u062b"));
    }

    private void loadSkipIntroPref() {
        String key;
        this.skipIntroSec = 0;
        String string2 = key = this.syncSeries != null && !this.syncSeries.isEmpty() ? this.syncSeries : this.currentDisplayTitle;
        if (key == null || key.isEmpty()) {
            return;
        }
        try {
            this.skipIntroSec = PlaybackPrefs.get((Context)this).skipIntroSecFor(key, 0);
        }
        catch (Exception exception) {
            // empty catch block
        }
        this.updateSkipIntroVisibility();
    }

    private String resClass(int w, int h) {
        if (w >= 7600) {
            return "8K";
        }
        if (w >= 3800) {
            return "4K";
        }
        if (w >= 2500) {
            return "2K/QHD";
        }
        if (w >= 1900) {
            return "Full HD";
        }
        if (w >= 1200) {
            return "HD";
        }
        if (w > 0) {
            return "SD";
        }
        return "";
    }

    private String decoderKind() {
        if (this.videoDecoderName == null || this.videoDecoderName.isEmpty()) {
            return "\u063a\u064a\u0631 \u0645\u0639\u0631\u0648\u0641 \u0628\u0639\u062f";
        }
        String n = this.videoDecoderName.toLowerCase();
        boolean soft = n.contains(".android.") || n.contains("google") || n.contains("ffmpeg") || n.contains("sw.");
        return (soft ? "\u0628\u0631\u0645\u062c\u064a (\u064a\u062a\u0644\u0643\u0643 \u0639\u0644\u0649 \u0627\u0644\u062f\u0642\u0627\u062a \u0627\u0644\u0639\u0627\u0644\u064a\u0629)" : "\u0639\u062a\u0627\u062f") + " \u2014 " + this.videoDecoderName;
    }

    private String fmtTime(long ms) {
        if (ms <= 0L) {
            return "\u2014";
        }
        long s = ms / 1000L;
        long h = s / 3600L;
        long m = s % 3600L / 60L;
        long sec = s % 60L;
        return h > 0L ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }

    private String fmtSize(long bytes) {
        if (bytes <= 0L) {
            return "\u063a\u064a\u0631 \u0645\u062a\u0627\u062d";
        }
        double gb = (double)bytes / 1.073741824E9;
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f \u063a\u064a\u063a\u0627 (%d \u0628\u0627\u064a\u062a)", gb, bytes);
        }
        return String.format(Locale.US, "%.1f \u0645\u064a\u063a\u0627 (%d \u0628\u0627\u064a\u062a)", (double)bytes / 1048576.0, bytes);
    }

    private String langLabel(String code) {
        String c;
        if (code == null) {
            return "";
        }
        switch (c = code.trim().toLowerCase()) {
            case "ar": 
            case "ara": {
                return "\u0639\u0631\u0628\u064a";
            }
            case "en": 
            case "eng": {
                return "\u0625\u0646\u062c\u0644\u064a\u0632\u064a";
            }
            case "tr": 
            case "tur": {
                return "\u062a\u0631\u0643\u064a";
            }
            case "fr": 
            case "fre": 
            case "fra": {
                return "\u0641\u0631\u0646\u0633\u064a";
            }
            case "de": 
            case "ger": 
            case "deu": {
                return "\u0623\u0644\u0645\u0627\u0646\u064a";
            }
            case "es": 
            case "spa": {
                return "\u0625\u0633\u0628\u0627\u0646\u064a";
            }
            case "it": 
            case "ita": {
                return "\u0625\u064a\u0637\u0627\u0644\u064a";
            }
            case "ru": 
            case "rus": {
                return "\u0631\u0648\u0633\u064a";
            }
            case "hi": 
            case "hin": {
                return "\u0647\u0646\u062f\u064a";
            }
            case "ur": 
            case "urd": {
                return "\u0623\u0631\u062f\u0648";
            }
            case "fa": 
            case "per": {
                return "\u0641\u0627\u0631\u0633\u064a";
            }
            case "id": 
            case "ind": {
                return "\u0625\u0646\u062f\u0648\u0646\u064a\u0633\u064a";
            }
            case "ms": 
            case "may": 
            case "msa": {
                return "\u0645\u0627\u0644\u064a\u0632\u064a";
            }
            case "pt": 
            case "por": {
                return "\u0628\u0631\u062a\u063a\u0627\u0644\u064a";
            }
            case "nl": 
            case "dut": {
                return "\u0647\u0648\u0644\u0646\u062f\u064a";
            }
            case "el": 
            case "gre": {
                return "\u064a\u0648\u0646\u0627\u0646\u064a";
            }
            case "he": 
            case "heb": {
                return "\u0639\u0628\u0631\u064a";
            }
            case "ko": 
            case "kor": {
                return "\u0643\u0648\u0631\u064a";
            }
            case "ja": 
            case "jpn": {
                return "\u064a\u0627\u0628\u0627\u0646\u064a";
            }
            case "zh": 
            case "chi": 
            case "zho": {
                return "\u0635\u064a\u0646\u064a";
            }
            case "und": {
                return "\u063a\u064a\u0631 \u0645\u062d\u062f\u062f\u0629";
            }
        }
        return c.isEmpty() ? "" : c;
    }

    static String sanitizeDialogField(@Nullable String value, int maxLen) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder cleaned = new StringBuilder(Math.min(value.length(), maxLen > 0 ? maxLen + 8 : value.length()));
        boolean lastWasSpace = true;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                if (!lastWasSpace && (c == '\n' || c == '\r' || c == '\t')) {
                    cleaned.append(' ');
                    lastWasSpace = true;
                }
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!lastWasSpace) {
                    cleaned.append(' ');
                    lastWasSpace = true;
                }
            } else {
                cleaned.append(c);
                lastWasSpace = false;
            }
            if (maxLen > 0 && cleaned.length() > maxLen + 1) {
                break;
            }
        }
        String result = cleaned.toString().trim();
        if (maxLen > 0 && result.length() > maxLen) {
            return truncateUtf16Safe(result, Math.max(0, maxLen - 1)) + "…";
        }
        return result;
    }

    static String truncateUtf16Safe(@Nullable String text, int maxChars) {
        if (text == null || text.isEmpty() || maxChars <= 0) {
            return "";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        int end = maxChars;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    static String capDialogDisplayText(@Nullable String fullText,
                                       int maxDisplayChars,
                                       @Nullable String truncationFooter) {
        if (fullText == null || fullText.isEmpty() || maxDisplayChars <= 0) {
            return "";
        }
        if (fullText.length() <= maxDisplayChars) {
            return fullText;
        }
        String footer = truncationFooter != null ? truncationFooter : "";
        if (footer.isEmpty() || maxDisplayChars <= footer.length() + 16) {
            return truncateUtf16Safe(fullText, maxDisplayChars);
        }
        int budget = maxDisplayChars - footer.length();
        String head = truncateUtf16Safe(fullText, budget);
        int lastNewline = head.lastIndexOf('\n');
        if (lastNewline > 0 && (head.length() - lastNewline) <= 120) {
            head = head.substring(0, lastNewline);
        }
        return head + footer;
    }

    static String capCopyText(@Nullable String fullText, int maxCopyChars) {
        if (fullText == null || fullText.isEmpty() || maxCopyChars <= 0) {
            return "";
        }
        if (fullText.length() <= maxCopyChars) {
            return fullText;
        }
        return truncateUtf16Safe(fullText, Math.max(0, maxCopyChars - 1)) + "…";
    }

    static String formatBoundedTrackList(@Nullable Collection<String> rawItems,
                                         int maxItems,
                                         @NonNull String separator) {
        if (rawItems == null || rawItems.isEmpty() || maxItems <= 0) {
            return "";
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String item : rawItems) {
            String clean = sanitizeDialogField(item, 64);
            if (!clean.isEmpty()) {
                unique.add(clean);
            }
        }
        if (unique.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String item : unique) {
            if (count >= maxItems) {
                break;
            }
            if (count > 0) {
                sb.append(separator);
            }
            sb.append(item);
            count++;
        }
        if (unique.size() > maxItems) {
            sb.append(" (+").append(unique.size() - maxItems).append(')');
        }
        return sb.toString();
    }

    private String buildVideoInfoText(long knownSize) {
        String vBitShown;
        StringBuilder sb = new StringBuilder();
        if (this.player == null) {
            return "\u0644\u0627 \u064a\u0648\u062c\u062f \u062a\u0634\u063a\u064a\u0644";
        }
        String host = "\u2014";
        try {
            if (this.currentUrl != null && !this.currentUrl.isEmpty()) {
                String rawHost = new URL(this.currentUrl).getHost();
                String cleanHost = sanitizeDialogField(rawHost, MAX_VIDEO_INFO_FIELD_CHARS);
                if (!cleanHost.isEmpty()) {
                    host = cleanHost;
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        long dur = this.player.getDuration();
        long pos = this.player.getCurrentPosition();
        EpisodeTitleHelper.EpisodeDisplay ep = this.currentEpisodeDisplay != null
                ? this.currentEpisodeDisplay
                : EpisodeTitleHelper.resolve(this.currentDisplayTitle, this.syncSeries, this.syncSeason, this.syncEp);
        if (ep != null && ep.isEpisode) {
            sb.append(T.tr("▶ الحلقة\n", "▶ Episode\n"));
            String seriesSafe = sanitizeDialogField(ep.seriesName, MAX_VIDEO_INFO_FIELD_CHARS);
            if (!seriesSafe.isEmpty()) {
                sb.append(T.tr("المسلسل: ", "Series: ")).append(seriesSafe).append("\n");
            }
            if (ep.seasonNum > 0 && ep.episodeNum > 0) {
                sb.append(T.tr("الموسم: ", "Season: ")).append(ep.seasonNum)
                        .append(T.tr("   |   الحلقة: ", "   |   Episode: ")).append(ep.episodeNum)
                        .append("  (").append(ep.shortCode()).append(")\n");
            } else if (ep.episodeNum > 0) {
                sb.append(T.tr("الحلقة: ", "Episode: ")).append(ep.episodeNum).append("\n");
            }
            String epNameSafe = sanitizeDialogField(ep.episodeName, MAX_VIDEO_INFO_FIELD_CHARS);
            if (!epNameSafe.isEmpty()) {
                sb.append(T.tr("اسم الحلقة: ", "Episode name: ")).append(epNameSafe).append("\n");
            }
            if (this.iptvEpUrls != null && !this.iptvEpUrls.isEmpty() && this.iptvEpIndex >= 0) {
                sb.append(T.tr("الترتيب بالموسم: ", "Order in season: ")).append(this.iptvEpIndex + 1)
                        .append(T.tr(" من ", " of ")).append(this.iptvEpUrls.size()).append("\n");
            }
            sb.append("\n");
        } else if (this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()) {
            String titleSafe = sanitizeDialogField(this.currentDisplayTitle, MAX_VIDEO_INFO_FIELD_CHARS);
            if (!titleSafe.isEmpty()) {
                sb.append(T.tr("▶ العنوان\n", "▶ Title\n"));
                sb.append(T.tr("الاسم: ", "Name: ")).append(titleSafe).append("\n\n");
            }
        }
        sb.append("\u25b6 \u0627\u0644\u0645\u0644\u0641\n");
        sb.append("\u0627\u0644\u0645\u0635\u062f\u0631: ").append(host).append("\n");
        sb.append("\u0627\u0644\u0645\u062f\u0629: ").append(this.fmtTime(dur)).append("   |   \u0627\u0644\u0645\u0648\u0636\u0639: ").append(this.fmtTime(pos));
        if (dur > 0L) {
            sb.append("  (").append(pos * 100L / dur).append("%)");
        }
        sb.append("\n\u0627\u0644\u062d\u062c\u0645: ").append(this.fmtSize(knownSize)).append("\n");
        VideoSize vs = this.player.getVideoSize();
        String codec = "\u2014";
        String codecsFull = "";
        String fps = "\u2014";
        String vBit = "\u2014";
        long vBitVal = 0L;
        Tracks tracks = this.player.getCurrentTracks();
        TreeSet<Integer> heights = new TreeSet<Integer>();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 2) continue;
            for (int i = 0; i < g.length; ++i) {
                Format f = g.getTrackFormat(i);
                if (f.height > 0) {
                    heights.add(f.height);
                }
                if (!g.isTrackSelected(i)) continue;
                String string2 = codec = f.sampleMimeType != null ? sanitizeDialogField(f.sampleMimeType.replace("video/", ""), 64) : "\u2014";
                if (f.codecs != null && !f.codecs.isEmpty()) {
                    codecsFull = sanitizeDialogField(f.codecs, 96);
                }
                long l = vBitVal = f.averageBitrate > 0 ? (long)f.averageBitrate : (long)f.peakBitrate;
                if (vBitVal > 0L) {
                    vBit = String.format(Locale.US, "%.2f Mbps", Float.valueOf((float)vBitVal / 1000000.0f));
                }
                if (f.frameRate > 0.0f) {
                    fps = String.format(Locale.US, "%.2f", Float.valueOf(f.frameRate));
                }
                if (vs.width > 0 && vs.height > 0) continue;
                vs = new VideoSize(f.width, f.height);
            }
        }
        DisplayMetrics dm = this.getResources().getDisplayMetrics();
        sb.append("\n\u25b6 \u0627\u0644\u0635\u0648\u0631\u0629\n");
        sb.append("\u0627\u0644\u062f\u0642\u0629: ").append(vs.width > 0 ? vs.width + "\u00d7" + vs.height : "\u2014");
        if (vs.width > 0) {
            sb.append("  (").append(this.resClass(vs.width, vs.height)).append(")");
        }
        sb.append("\n\u0641\u0643 \u0627\u0644\u062a\u0631\u0645\u064a\u0632: ").append(this.decoderKind());
        if (this.droppedVideoFrames > 0) {
            sb.append("\n\u0625\u0637\u0627\u0631\u0627\u062a \u0645\u0641\u0642\u0648\u062f\u0629: ").append(this.droppedVideoFrames);
        }
        sb.append("\n\u062f\u0642\u0629 \u0627\u0644\u0634\u0627\u0634\u0629: ").append(dm.widthPixels).append("\u00d7").append(dm.heightPixels);
        sb.append("\n\u0627\u0644\u0643\u0648\u062f\u0643: ").append(codec);
        if (!codecsFull.isEmpty()) {
            sb.append("  (").append(codecsFull).append(")");
        }
        if ("\u2014".equals(vBitShown = vBit) && dur > 0L && knownSize > 0L) {
            vBitShown = String.format(Locale.US, "%.2f Mbps (\u0645\u062d\u0633\u0648\u0628 \u0645\u0646 \u0627\u0644\u062d\u062c\u0645)", (double)knownSize * 8.0 / ((double)dur / 1000.0) / 1000000.0);
        }
        sb.append("\n\u0645\u0639\u062f\u0644 \u0627\u0644\u0628\u062a: ").append(vBitShown);
        if (!"\u2014".equals(fps)) {
            sb.append("\n\u0627\u0644\u0625\u0637\u0627\u0631\u0627\u062a: ").append(fps).append(" fps");
        }
        sb.append("\n\u0627\u0644\u062c\u0648\u062f\u0627\u062a \u0627\u0644\u0645\u062a\u0648\u0641\u0631\u0629: ");
        if (heights.isEmpty()) {
            sb.append("\u0645\u0644\u0641 \u0648\u0627\u062d\u062f \u0628\u062f\u0648\u0646 \u062f\u0642\u0627\u062a \u0645\u062a\u0639\u062f\u062f\u0629");
        } else {
            Iterator it = heights.descendingIterator();
            int shownHeights = 0;
            while (it.hasNext() && shownHeights < MAX_VIDEO_INFO_LIST_ITEMS) {
                if (shownHeights > 0) {
                    sb.append(", ");
                }
                sb.append(it.next()).append("p");
                shownHeights++;
            }
            if (heights.size() > shownHeights) {
                sb.append(" (+").append(heights.size() - shownHeights).append(')');
            }
        }
        sb.append("\n");
        sb.append("\n\u25b6 \u0627\u0644\u0635\u0648\u062a\n");
        LinkedHashSet<String> aLangs = new LinkedHashSet<>();
        String aSel = "\u2014";
        String aCodec = "\u2014";
        String aBit = "\u2014";
        String aCh = "\u2014";
        String aRate = "\u2014";
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 1) continue;
            for (int i = 0; i < g.length; ++i) {
                int ab;
                Format f = g.getTrackFormat(i);
                String ln = sanitizeDialogField(this.langLabel(f.language), 64);
                if (!ln.isEmpty()) {
                    aLangs.add(ln);
                }
                if (!g.isTrackSelected(i)) continue;
                aSel = ln.isEmpty() ? "\u063a\u064a\u0631 \u0645\u062d\u062f\u062f\u0629" : ln;
                String string3 = aCodec = f.sampleMimeType != null ? sanitizeDialogField(f.sampleMimeType.replace("audio/", ""), 64) : "\u2014";
                if (f.codecs != null && !f.codecs.isEmpty()) {
                    aCodec = aCodec + " (" + sanitizeDialogField(f.codecs, 64) + ")";
                }
                int n = ab = f.averageBitrate > 0 ? f.averageBitrate : f.peakBitrate;
                if (ab > 0) {
                    aBit = String.format(Locale.US, "%.0f kbps", Float.valueOf((float)ab / 1000.0f));
                }
                if (f.channelCount > 0) {
                    aCh = String.valueOf(f.channelCount);
                }
                if (f.sampleRate <= 0) continue;
                aRate = f.sampleRate + " Hz";
            }
        }
        sb.append("\u0627\u0644\u0645\u0648\u062c\u0648\u062f: ").append(aLangs.isEmpty() ? "\u0645\u0633\u0627\u0631 \u0648\u0627\u062d\u062f" : formatBoundedTrackList(aLangs, MAX_VIDEO_INFO_LIST_ITEMS, " \u00b7 "));
        sb.append("\n\u0627\u0644\u0645\u062e\u062a\u0627\u0631: ").append(aSel);
        sb.append("\n\u0627\u0644\u0643\u0648\u062f\u0643: ").append(aCodec).append("   |   \u0645\u0639\u062f\u0644 \u0627\u0644\u0628\u062a: ").append(aBit);
        sb.append("\n\u0627\u0644\u0642\u0646\u0648\u0627\u062a: ").append(aCh).append("   |   \u0627\u0644\u062a\u0631\u062f\u062f: ").append(aRate).append("\n");
        sb.append("\n\u25b6 \u0627\u0644\u062a\u0631\u062c\u0645\u0629\n");
        LinkedHashSet<String> tLangs = new LinkedHashSet<>();
        String tSel = "\u0644\u0627 \u0634\u064a\u0621";
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; ++i) {
                Format f = g.getTrackFormat(i);
                String ln = sanitizeDialogField(this.langLabel(f.language), 64);
                if (ln.isEmpty()) {
                    ln = f.label == null || f.label.trim().isEmpty()
                            ? "\u063a\u064a\u0631 \u0645\u062d\u062f\u062f\u0629"
                            : sanitizeDialogField(f.label, 64);
                }
                if (!ln.isEmpty()) {
                    tLangs.add(ln);
                }
                if (!g.isTrackSelected(i)) continue;
                tSel = ln;
            }
        }
        if (tLangs.isEmpty()) {
            sb.append("\u0645\u062f\u0645\u062c\u0629: \u0644\u0627 \u064a\u0648\u062c\u062f\n");
        } else {
            sb.append("\u0645\u062f\u0645\u062c\u0629: ").append(tLangs.size()).append(" \u0645\u0633\u0627\u0631 (")
                    .append(formatBoundedTrackList(tLangs, MAX_VIDEO_INFO_LIST_ITEMS, " \u00b7 ")).append(")\n");
            sb.append("\u0627\u0644\u0645\u062e\u062a\u0627\u0631: ").append(tSel).append("\n");
        }
        if (this.currentSubtitleName != null && !this.currentSubtitleName.isEmpty()) {
            String extSubSafe = sanitizeDialogField(this.currentSubtitleName, MAX_VIDEO_INFO_FIELD_CHARS);
            if (!extSubSafe.isEmpty()) {
                sb.append("\u062e\u0627\u0631\u062c\u064a\u0629: ").append(extSubSafe).append("\n");
            }
        }
        long est = this.bandwidthMeter != null ? this.bandwidthMeter.getBitrateEstimate() : 0L;
        long buf = Math.max(0L, this.player.getBufferedPosition() - pos);
        sb.append("\n\u25b6 \u0627\u0644\u0634\u0628\u0643\u0629\n");
        SharedPreferences sp = this.getSharedPreferences(PREFS_SPEEDTEST, 0);
        float lastMbps = sp.getFloat(KEY_ST_MBPS, -1.0f);
        if (lastMbps > 0.0f) {
            sb.append("\u0633\u0631\u0639\u0629 \u0627\u0644\u0627\u0634\u062a\u0631\u0627\u0643 (\u0622\u062e\u0631 \u0642\u064a\u0627\u0633): ").append(String.format(Locale.US, "%.1f Mbps", Float.valueOf(lastMbps))).append("  \u2014  \u064a\u0643\u0641\u064a \u062d\u062a\u0649 ").append(SubSpeedTest.suggestFor(lastMbps)).append("\n");
        } else {
            sb.append("\u0633\u0631\u0639\u0629 \u0627\u0644\u0627\u0634\u062a\u0631\u0627\u0643: \u0644\u0645 \u062a\u064f\u0642\u0633 \u2014 \u0627\u0636\u063a\u0637 \u00ab\u0642\u064a\u0627\u0633 \u0627\u0644\u0633\u0631\u0639\u0629\u00bb\n");
        }
        sb.append("\u062a\u0642\u062f\u064a\u0631 \u0627\u0644\u0645\u0634\u063a\u0651\u0644 \u0627\u0644\u0644\u062d\u0638\u064a: ").append(est > 0L ? String.format(Locale.US, "%.2f Mbps", Float.valueOf((float)est / 1000000.0f)) : "\u2014");
        sb.append("\n\u0627\u0644\u0645\u062e\u0632\u0651\u0646 \u0645\u0633\u0628\u0642\u0627\u064b: ").append(String.format(Locale.US, "%.1f \u062b\u0627\u0646\u064a\u0629", (double)buf / 1000.0));
        sb.append("\n\u0627\u0644\u062d\u0627\u0644\u0629: ").append(this.player.isPlaying() ? "\u064a\u0639\u0645\u0644" : (this.player.getPlaybackState() == 2 ? "\u062a\u062d\u0645\u064a\u0644" : "\u0645\u062a\u0648\u0642\u0641"));
        sb.append("\n\u0627\u0644\u0645\u0633\u0627\u0631: ").append(dur > 0L ? "\u0645\u0644\u0641 \u0643\u0627\u0645\u0644 (\u062a\u0642\u062f\u0651\u0645/\u062a\u0631\u0627\u062c\u0639 \u0645\u062f\u0639\u0648\u0645)" : "\u0628\u062b \u0645\u0628\u0627\u0634\u0631");
        return capCopyText(sb.toString(), MAX_VIDEO_INFO_COPY_CHARS);
    }

    private void probeMediaSize(LongConsumer cb) {
        String url = this.currentUrl;
        if (url == null || url.isEmpty() || url.startsWith("file:")) {
            cb.accept(-1L);
            return;
        }
        final WeakReference<PlayerActivity> actRef = new WeakReference<>(this);
        SIZE_PROBE_EXECUTOR.execute(() -> {
            PlayerActivity pre = actRef.get();
            if (pre == null || pre.isFinishing() || pre.isDestroyed()) {
                return;
            }
            long total = -1L;
            HttpURLConnection c = null;
            try {
                long len;
                URL u = new URL(url);
                c = (HttpURLConnection)u.openConnection();
                c.setRequestMethod("GET");
                c.setRequestProperty("Range", "bytes=0-0");
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36");
                c.setConnectTimeout(9000);
                c.setReadTimeout(9000);
                c.setInstanceFollowRedirects(true);
                c.getResponseCode();
                String cr = c.getHeaderField("Content-Range");
                if (cr != null && cr.contains("/")) {
                    try {
                        total = Long.parseLong(cr.substring(cr.indexOf(47) + 1).trim());
                    }
                    catch (Exception exception) {
                        // empty catch block
                    }
                }
                if (total <= 0L && (len = c.getContentLengthLong()) > 0L) {
                    total = len;
                }
            }
            catch (Exception u) {
            }
            finally {
                if (c != null) {
                    try {
                        c.disconnect();
                    }
                    catch (Exception u) {}
                }
            }
            long t = total;
            PlayerActivity act = actRef.get();
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                act.runOnUiThread(() -> {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        cb.accept(t);
                    }
                });
            }
        });
    }

    private void compactControlsIfNarrow() {
        if (this.getResources().getConfiguration().screenWidthDp >= 600) {
            return;
        }
        float d = this.getResources().getDisplayMetrics().density;
        this.resizeControls(new int[]{R.id.btn_prev_episode, R.id.btn_next_episode, R.id.btn_sleep, R.id.btn_summary, R.id.btn_watch_party, R.id.btn_download_player, R.id.btn_cast, R.id.btn_pip}, (int)(36.0f * d), (int)(4.0f * d));
        this.resizeControls(new int[]{R.id.btn_subtitle_auto}, (int)(42.0f * d), (int)(4.0f * d));
        this.resizeControls(new int[]{R.id.btn_subtitle}, (int)(42.0f * d), 0);
        View subWrap = this.findViewById(R.id.layout_btn_subtitle_wrap);
        if (subWrap != null && subWrap.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams wrapLp = (ViewGroup.MarginLayoutParams)subWrap.getLayoutParams();
            wrapLp.setMarginEnd((int)(4.0f * d));
            wrapLp.setMarginStart(0);
            subWrap.setLayoutParams(wrapLp);
        }
        if (this.btnSubtitleSyncQuick != null) {
            ViewGroup.LayoutParams qLp = this.btnSubtitleSyncQuick.getLayoutParams();
            qLp.height = (int)(36.0f * d);
            this.btnSubtitleSyncQuick.setLayoutParams(qLp);
        }
        this.resizeControls(new int[]{R.id.btn_equalizer, R.id.btn_brightness_boost, R.id.btn_stats, R.id.btn_channel_recall, R.id.btn_ab_loop, R.id.btn_bookmark, R.id.btn_screenshot, R.id.btn_audio_only, R.id.btn_settings}, (int)(38.0f * d), (int)(4.0f * d));
    }

    private void resizeControls(int[] ids, int size, int endMarginDp) {
        for (int id2 : ids) {
            View v = this.findViewById(id2);
            if (v == null) continue;
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.width = size;
            lp.height = size;
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams)lp;
                mlp.setMarginEnd(endMarginDp);
                mlp.setMarginStart(0);
            }
            v.setLayoutParams(lp);
        }
    }

    private void showSpeedTestDialog() {
        this.resetAutoHideControls();
        if (this.currentUrl == null || this.currentUrl.isEmpty()) {
            Toast.makeText((Context)this, (int)R.string.stream_diagnostic_no_url, (int)0).show();
            return;
        }
        String title = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                ? this.currentDisplayTitle
                : (this.toolbar != null && this.toolbar.getTitle() != null ? this.toolbar.getTitle().toString() : this.getString(R.string.stream_diagnostic_title));
        StreamDiagnosticSheet.show(this.getSupportFragmentManager(), this.currentUrl, title);
    }

    private void runSpeedTest(TextView tv) {
        String url = this.currentUrl;
        if (url == null || url.isEmpty()) {
            tv.setText((CharSequence)"\u0644\u0627 \u064a\u0648\u062c\u062f \u0631\u0627\u0628\u0637 \u062a\u0634\u063a\u064a\u0644 \u0644\u0642\u064a\u0627\u0633\u0647.");
            return;
        }
        TextView out = tv;
        StringBuilder log = new StringBuilder();
        double need = this.requiredMbps();
        new Thread(() -> {
            String scheme = "http";
            String path = "/";
            try {
                URL u = new URL(url);
                scheme = u.getProtocol();
                path = u.getFile();
            }
            catch (Exception u) {
                // empty catch block
            }
            List<String> hosts = SubSpeedTest.candidateHosts((Context)this, url, 4);
            if (hosts.isEmpty()) {
                this.postText(out, "\u062a\u0639\u0630\u0651\u0631 \u062a\u062d\u062f\u064a\u062f \u0645\u0636\u064a\u0641\u0627\u062a \u0627\u0644\u0627\u0634\u062a\u0631\u0627\u0643.");
                return;
            }
            log.append("\u064a\u064f\u0642\u0627\u0633 \u0639\u0644\u0649 \u0646\u0641\u0633 \u0645\u0633\u0627\u0631 \u0627\u0644\u0648\u0633\u0627\u0626\u0637 \u0627\u0644\u0630\u064a \u062a\u0634\u063a\u0651\u0644\u0647 (\u0666 \u062b\u0648\u0627\u0646\u064d \u0644\u0643\u0644 \u0645\u0636\u064a\u0641):\n\n");
            this.postText(out, log.toString());
            String bestHost = null;
            double bestMbps = -1.0;
            for (String h : hosts) {
                this.postText(out, log + "\u23f3 " + h + " \u2026");
                SubSpeedTest.Result r = SubSpeedTest.measure(h, path, scheme, 6, 0x3000000L);
                if (r.error != null) {
                    log.append("\u2716 ").append(h).append(" \u2014 \u0641\u0634\u0644: ").append(r.error).append("\n");
                } else {
                    log.append("\u2714 ").append(h).append(" \u2014 ").append(String.format(Locale.US, "%.1f Mbps", r.mbps)).append("  \u00b7  ").append(this.fmtSizeShort(r.bytes)).append(" / ").append(String.format(Locale.US, "%.1f \u062b", (double)r.millis / 1000.0)).append("  \u00b7  \u0631\u062f ").append(r.ttfbMs).append(" ms");
                    if (r.note != null) {
                        log.append("  (").append(r.note).append(")");
                    }
                    log.append("\n");
                    if (r.mbps > bestMbps) {
                        bestMbps = r.mbps;
                        bestHost = h;
                    }
                }
                this.postText(out, log.toString());
            }
            log.append("\n\u25b6 \u0627\u0644\u062e\u0644\u0627\u0635\u0629\n");
            if (bestHost != null) {
                this.getSharedPreferences(PREFS_SPEEDTEST, 0).edit().putFloat(KEY_ST_MBPS, (float)bestMbps).putString(KEY_ST_HOST, bestHost).putLong("last_ts", System.currentTimeMillis()).apply();
                log.append("\u0623\u0633\u0631\u0639 \u0645\u0636\u064a\u0641: ").append(bestHost).append(" \u2014 ").append(String.format(Locale.US, "%.1f Mbps", bestMbps)).append("\n");
                log.append("\u064a\u0643\u0641\u064a \u062d\u062a\u0649: ").append(SubSpeedTest.suggestFor(bestMbps)).append("\n");
            }
            if (need > 0.0) {
                log.append("\u0647\u0630\u0627 \u0627\u0644\u0645\u0644\u0641 \u064a\u062d\u062a\u0627\u062c: ").append(String.format(Locale.US, "%.1f Mbps", need)).append("\n");
                if (bestMbps < need * 0.9) {
                    log.append("\u274c \u0623\u0642\u0644 \u0645\u0646 \u062d\u0627\u062c\u0629 \u0627\u0644\u0645\u0644\u0641 \u2014 \u0645\u062a\u0648\u0642\u0639 \u062a\u0642\u0637\u064a\u0639. \u062c\u0648\u062f\u0629 \u0623\u062e\u0641 \u062a\u062d\u062a\u0627\u062c \u0627\u0644\u0631\u0628\u0639 \u062a\u0642\u0631\u064a\u0628\u0627\u064b (1080p).");
                } else if (bestMbps < need * 1.3) {
                    log.append("\u26a0\ufe0f \u0639\u0644\u0649 \u0627\u0644\u062d\u062f \u2014 \u0645\u0645\u0643\u0646 \u064a\u0642\u0637\u0639 \u0623\u062d\u064a\u0627\u0646\u0627\u064b. \u062c\u0648\u062f\u0629 \u0623\u0642\u0644 \u0623\u0636\u0645\u0646.");
                } else {
                    log.append("\u2705 \u0627\u0644\u0633\u0631\u0639\u0629 \u062a\u0643\u0641\u064a \u0647\u0630\u0627 \u0627\u0644\u0645\u0644\u0641 \u0628\u0645\u0631\u062a\u0627\u062d.");
                }
            }
            this.postText(out, log.toString());
        }, "sub-speed-test").start();
    }

    private void postText(TextView v, String t) {
        if (v == null || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        this.runOnUiThread(() -> {
            if (!this.isFinishing() && !this.isDestroyed()) {
                v.setText((CharSequence)t);
            }
        });
    }

    private String fmtSizeShort(long b) {
        if (b <= 0L) {
            return "0";
        }
        if (b >= 0x40000000L) {
            return String.format(Locale.US, "%.2f \u063a\u064a\u063a\u0627", (double)b / 1.073741824E9);
        }
        return String.format(Locale.US, "%.1f \u0645\u064a\u063a\u0627", (double)b / 1048576.0);
    }

    private double requiredMbps() {
        try {
            if (this.player == null) {
                return -1.0;
            }
            Tracks tracks = this.player.getCurrentTracks();
            for (Tracks.Group g : tracks.getGroups()) {
                if (g.getType() != 2) continue;
                for (int i = 0; i < g.length; ++i) {
                    long b;
                    if (!g.isTrackSelected(i)) continue;
                    Format f = g.getTrackFormat(i);
                    long l = b = f.averageBitrate > 0 ? (long)f.averageBitrate : (long)f.peakBitrate;
                    if (b <= 0L) continue;
                    return (double)b / 1000000.0;
                }
            }
            long dur = this.player.getDuration();
            if (dur > 0L && this.lastKnownSize > 0L) {
                return (double)this.lastKnownSize * 8.0 / ((double)dur / 1000.0) / 1000000.0;
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return -1.0;
    }

    private void showTransientIndicator(TextView view, String text) {
        view.setText((CharSequence)text);
        view.animate().cancel();
        view.setAlpha(1.0f);
        view.setVisibility(0);
        view.animate().alpha(0.0f).setDuration(250L).setStartDelay(400L).withEndAction(() -> view.setVisibility(8)).start();
    }

    private void flashPlayPauseIndicator(boolean isPlay) {
        this.ivIndicatorPlayPause.setImageResource(isPlay ? R.drawable.ic_play : R.drawable.ic_pause);
        this.ivIndicatorPlayPause.animate().cancel();
        this.ivIndicatorPlayPause.setAlpha(1.0f);
        this.ivIndicatorPlayPause.setScaleX(0.85f);
        this.ivIndicatorPlayPause.setScaleY(0.85f);
        this.ivIndicatorPlayPause.setVisibility(0);
        this.ivIndicatorPlayPause.animate().alpha(0.0f).scaleX(1.3f).scaleY(1.3f).setDuration(400L).setStartDelay(150L).withEndAction(() -> this.ivIndicatorPlayPause.setVisibility(8)).start();
    }

    private void toggleControls() {
        if (this.isControlsVisible) {
            this.hideControls();
        } else {
            this.showControls();
        }
    }

    private void showControls() {
        this.isControlsVisible = true;
        int slidePx = this.dpToPx(18.0f);
        UiPolish.animateVisibility(this.topBar, true, -slidePx);
        UiPolish.animateVisibility(this.bottomControls, true, slidePx);
        if (!this.isAudioOnlyMode) {
            this.updateCenterTransportButtonsVisibility();
            UiPolish.animateVisibility(this.layoutCenterTransport, true, 0);
            if (this.layoutCenterTransport != null) {
                this.layoutCenterTransport.setScaleX(0.94f);
                this.layoutCenterTransport.setScaleY(0.94f);
                this.layoutCenterTransport.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(200L)
                        .setInterpolator(new FastOutSlowInInterpolator())
                        .start();
            }
        }
        this.updateSubtitleSyncBarVerticalPosition();
        this.updateClockAndBatteryPill(true);
        this.updateBitratePill();
        this.updateFinishTimeDisplay();
        this.updateActiveControlTints();
        if (this.player != null && this.player.isPlaying()) {
            this.scheduleAutoHideControls();
        }
    }

    private void hideControls() {
        this.isControlsVisible = false;
        int slidePx = this.dpToPx(18.0f);
        UiPolish.animateVisibility(this.topBar, false, -slidePx);
        UiPolish.animateVisibility(this.bottomControls, false, slidePx);
        UiPolish.animateVisibility(this.layoutCenterTransport, false, 0);
        this.updateSubtitleSyncBarVerticalPosition();
        this.cancelAutoHideControls();
    }

    private void scheduleAutoHideControls() {
        this.cancelAutoHideControls();
        this.controlsHandler.postDelayed(this.hideControlsTask, 3000L);
    }

    private void cancelAutoHideControls() {
        this.controlsHandler.removeCallbacks(this.hideControlsTask);
    }

    private void resetAutoHideControls() {
        if (this.isControlsVisible && this.player != null && this.player.isPlaying()) {
            this.scheduleAutoHideControls();
        }
    }

    private void updateProgress() {
        if (this.player != null && !this.isUserSeeking) {
            long pos = this.player.getCurrentPosition();
            long dur = this.player.getDuration();
            if (dur > 0L) {
                int progress = (int)(pos * 1000L / dur);
                long bufPos = Math.max(pos, Math.min(dur, this.player.getBufferedPosition()));
                int bufProgress = (int)(bufPos * 1000L / dur);
                this.seekBar.setProgress(progress);
                this.seekBar.setSecondaryProgress(bufProgress);
                this.tvPosition.setText((CharSequence)PlayerActivity.formatTime(pos));
                this.tvDuration.setText((CharSequence)PlayerActivity.formatTime(dur));
            } else {
                this.seekBar.setProgress(0);
                this.seekBar.setSecondaryProgress(0);
                this.tvPosition.setText((CharSequence)PlayerActivity.formatTime(pos));
                this.tvDuration.setText((CharSequence)(dur < 0L ? this.getString(R.string.live_stream) : "00:00"));
            }
            this.updateFinishTimeDisplay(pos, dur);
        }
    }

    public static String formatTime(long ms) {
        if (ms <= 0L) {
            return "00:00";
        }
        long totalSeconds = ms / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = totalSeconds % 3600L / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private void markEpisodeWatchedIfNeeded() {
        if (this.watchedSynced || this.syncEp == null || this.syncEp.isEmpty()) {
            return;
        }
        if (this.isCurrentStreamLive()) {
            return;
        }
        String series = (this.currentEpisodeDisplay != null && !this.currentEpisodeDisplay.seriesName.isEmpty())
                ? this.currentEpisodeDisplay.seriesName
                : this.syncSeries;
        if (series == null || series.isEmpty()) {
            return;
        }
        this.watchedSynced = true;
        new SyncManager((Context) this).pushWatched(series, this.syncSeason, this.syncEp);
    }

    private void savePosition() {
        if (this.player != null) {
            long pos = this.player.getCurrentPosition();
            long dur = this.player.getDuration();
            if (this.entryId > 0L && pos > 0L && dur > 0L && pos < dur) {
                this.store.updatePosition(this.entryId, pos, dur);
            }
            boolean isLive = this.isCurrentStreamLive();
            if (this.currentUrl != null && !this.currentUrl.isEmpty()) {
                String title = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                        ? this.currentDisplayTitle
                        : (this.toolbar != null && this.toolbar.getTitle() != null ? this.toolbar.getTitle().toString() : LinkStore.autoName(this.currentUrl));
                long savedPos = pos > 0L ? pos : -1L;
                long savedDur = dur > 0L ? dur : -1L;
                String mediaType = isLive ? "live" : "video";
                String cleanSeries = (this.currentEpisodeDisplay != null && !this.currentEpisodeDisplay.seriesName.isEmpty())
                        ? this.currentEpisodeDisplay.seriesName
                        : this.syncSeries;
                String historyUrl = this.effectiveHistoryUrl(this.currentUrl);
                HistoryStore.getInstance((Context)this).addOrUpdate(
                        title, historyUrl, null, mediaType, savedPos, savedDur,
                        this.posKey, cleanSeries, this.syncSeason, this.syncEp);
            }
            if (this.posKey != null && !this.posKey.isEmpty() && pos > 0L && dur > 0L) {
                new SyncManager((Context)this).pushPos(this.posKey, pos, dur);
            }
            if (!isLive) {
                this.saveStremioContinueWatchingAndTrakt(pos, dur);
            }
            if (!isLive && dur > 0L && pos >= (long) (dur * 0.90)) {
                this.markEpisodeWatchedIfNeeded();
            }
        }
    }

    protected void onStart() {
        super.onStart();
        this.saveHandler.postDelayed(this.saveTask, 5000L);
        this.progressHandler.post(this.progressTask);
    }

    protected void onResume() {
        super.onResume();
        if (this.settingsStore != null && this.btnSpeed != null) {
            this.btnSpeed.setText((CharSequence)PlayerProControlSheet.formatProSpeed(this.effectivePlaybackSpeed()));
        }
        if (this.sleepTimerEndTimeMs > 0L) {
            long remaining = this.sleepTimerEndTimeMs - SystemClock.elapsedRealtime();
            if (remaining <= 0L) {
                this.expireSleepTimerWithFadeOut();
            } else {
                this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
                this.sleepTimerHandler.post(this.sleepTimerRunnable);
            }
        }
        if (this.partyManager.isPartyActive() && !this.partyManager.isHost()) {
            this.partyManager.requestSync();
        }
        if (this.player != null && this.player.isPlaying()) {
            this.bitrateHandler.removeCallbacks(this.bitrateUpdateTask);
            this.bitrateHandler.post(this.bitrateUpdateTask);
            this.checkAndApplyDnd();
        }
        if (this.stremioTorrentStarted && StremioTorrentStreamer.getInstance().isActive()) {
            this.startTorrentStatsPolling();
        }
        this.applySubtitleStyling();
        this.updateNavigationCandidates();
        this.updateClockAndBatteryPill(true);
        this.updateActiveControlTints();
        this.m1Handler.removeCallbacks(this.epgTickerRunnable);
        this.m1Handler.post(this.epgTickerRunnable);
    }

    protected void onStop() {
        super.onStop();
        this.m1Handler.removeCallbacks(this.epgTickerRunnable);
        this.saveHandler.removeCallbacks(this.saveTask);
        this.progressHandler.removeCallbacks(this.progressTask);
        this.cancelAutoHideControls();
        this.longPressHandler.removeCallbacks(this.longPressRunnable);
        if (!this.isAudioOnlyMode) {
            this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
        }
        this.bitrateHandler.removeCallbacks(this.bitrateUpdateTask);
        this.stopTorrentStatsPolling(false);
        this.cancelAutoNextCountdown();
        this.restoreDndMode();
        long pos = this.player != null ? this.player.getCurrentPosition() : 0L;
        long dur = this.player != null ? this.player.getDuration() : 0L;
        boolean isLive = this.isCurrentStreamLive();
        this.savePosition();
        try {
            new SyncManager((Context)this).flushDelta();
        }
        catch (Exception exception) {
            // empty catch block
        }
        if (!isLive && !this.isAudioOnlyMode && pos > 0L && dur > 0L) {
            int pct = (int)Math.min(100L, Math.max(0L, Math.round((double)pos * 100.0 / (double)dur)));
            Toast.makeText((Context)this.getApplicationContext(), (CharSequence)this.getString(R.string.position_saved_toast, new Object[]{pct}), (int)0).show();
        }
        boolean inPip = false;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                inPip = this.isInPictureInPictureMode();
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        if (!inPip && !this.isAudioOnlyMode && this.player != null) {
            this.cancelLiveBufferingTimeout();
            if (this.liveReconnectRunnable != null) {
                this.liveRecoveryHandler.removeCallbacks(this.liveReconnectRunnable);
                this.liveReconnectRunnable = null;
                this.isLiveRecovering = false;
            }
            this.player.pause();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            this.seekPreviewLoader.trimMemory();
            String activeKey = this.currentStremioSubCacheKey();
            if (activeKey.isEmpty()) {
                this.stremioSubSessionCache.clear();
            } else {
                Iterator<Map.Entry<String, StremioSubtitleSheet.SessionCacheEntry>> it =
                        this.stremioSubSessionCache.entrySet().iterator();
                while (it.hasNext()) {
                    if (!activeKey.equals(it.next().getKey())) {
                        it.remove();
                    }
                }
            }
        }
    }

    protected void onDestroy() {
        super.onDestroy();
        if (this.activeVideoInfoDialog != null) {
            try {
                if (this.activeVideoInfoDialog.isShowing()) {
                    this.activeVideoInfoDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            this.activeVideoInfoDialog = null;
        }
        if (this.liveFailedDialog != null) {
            try {
                if (this.liveFailedDialog.isShowing()) {
                    this.liveFailedDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            this.liveFailedDialog = null;
        }
        if (this.pipReceiverRegistered) {
            try {
                this.unregisterReceiver(this.pipActionReceiver);
            } catch (Throwable ignored) {
            }
            this.pipReceiverRegistered = false;
        }
        this.saveHandler.removeCallbacksAndMessages(null);
        this.progressHandler.removeCallbacksAndMessages(null);
        this.controlsHandler.removeCallbacksAndMessages(null);
        this.longPressHandler.removeCallbacksAndMessages(null);
        this.sleepTimerHandler.removeCallbacksAndMessages(null);
        this.gestureIndicatorHandler.removeCallbacksAndMessages(null);
        this.volumeHudHandler.removeCallbacksAndMessages(null);
        this.autoNextHandler.removeCallbacksAndMessages(null);
        this.torrentStatsHandler.removeCallbacksAndMessages(null);
        this.liveRecoveryHandler.removeCallbacksAndMessages(null);
        this.m1Handler.removeCallbacksAndMessages(null);
        this.bitrateHandler.removeCallbacksAndMessages(null);
        if (this.tvIndicatorHold != null) {
            this.tvIndicatorHold.removeCallbacks(this.hideHoldIndicatorRunnable);
            this.tvIndicatorHold.animate().cancel();
        }
        if (this.statsOverlay != null) {
            this.statsOverlay.removeCallbacks(this.hideStatsOverlayTask);
            this.statsOverlay = null;
        }
        this.cancelSleepFadeOut();
        if (this.activeTranslationTask != null) {
            this.activeTranslationTask.cancel();
            this.activeTranslationTask = null;
        }
        if (this.activeExtractionTask != null) {
            this.activeExtractionTask.cancel();
            this.activeExtractionTask = null;
        }
        if (this.activeMuxTask != null) {
            this.activeMuxTask.cancel();
            this.activeMuxTask = null;
        }
        this.subSyncRefreshHandler.removeCallbacksAndMessages(null);
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        this.subtitleOffsetState.resetEpisodeSession();
        this.resetSubtitleAutoSyncSession();
        this.cancelAutoNextCountdown();
        this.restoreDndMode();
        this.releaseAudioEffects();
        if (this.mediaSessionManager != null) {
            this.mediaSessionManager.release();
            this.mediaSessionManager = null;
        }
        PlayerView pv = (PlayerView)this.findViewById(R.id.player_view);
        if (pv != null) {
            pv.setPlayer(null);
        }
        if (this.player != null) {
            this.player.release();
            this.player = null;
        }
        this.seekPreviewLoader.release();
        if (this.ivSeekPreview != null) {
            this.ivSeekPreview.setImageDrawable(null);
        }
        if (this.ivGesturePreview != null) {
            this.ivGesturePreview.setImageDrawable(null);
        }
        this.resetLiveRecovery();
        if (this.castController != null) {
            this.castController.release();
            this.castController = null;
        }
        this.stremioSubFetchGen.incrementAndGet();
        this.stremioMetaNextGen.incrementAndGet();
        this.stremioBingeFetchGen.incrementAndGet();
        this.stremioSubPendingListeners.clear();
        this.stremioSubSessionCache.clear();
        this.liveChannelList.clear();
        if (this.recyclerDrawerChannels != null) {
            this.recyclerDrawerChannels.setAdapter(null);
        }
        this.channelDrawerAdapter = null;
        this.lastVideoInfoText = "";
        if (this.activeStremioSubtitleSheet != null) {
            this.activeStremioSubtitleSheet.dismiss();
            this.activeStremioSubtitleSheet = null;
        }
        if (this.activeStremioStreamSheet != null) {
            this.activeStremioStreamSheet.dismiss();
            this.activeStremioStreamSheet = null;
        }
        this.dismissPlayerProSheets();
        this.hideStremioNextPrompt(false);
        this.stopTorrentStatsPolling(true);
        this.stopStremioTorrentIfActive();
        this.partyManager.setListener(null);
    }

    private void onEmojiClicked(String emoji) {
        this.spawnFlyingEmoji(emoji);
        this.partyManager.sendEmoji(emoji);
    }

    private void updatePartyUI() {
        boolean active = this.partyManager.isPartyActive();
        if (this.layoutPartyReactions != null) {
            this.layoutPartyReactions.setVisibility(active ? 0 : 8);
        }
        if (this.tvPartyBadge != null && active) {
            this.tvPartyBadge.setText((CharSequence)this.partyManager.getRoomId());
        }
        if (this.btnWatchParty != null) {
            this.btnWatchParty.setColorFilter(active ? ContextCompat.getColor((Context)this, (int)R.color.accent) : ContextCompat.getColor((Context)this, (int)R.color.text));
        }
    }

    private void setupWatchPartyListener() {
        this.partyManager.setListener(new WatchPartyManager.Listener(){

            /*
             * WARNING - Removed try catching itself - possible behaviour change.
             */
            @Override
            public void onSyncReceived(long targetPosMs, boolean isPlaying, long seq) {
                if (PlayerActivity.this.player != null && !PlayerActivity.this.partyManager.isHost()) {
                    PlayerActivity.this.hostBasePositionMs = targetPosMs;
                    PlayerActivity.this.hostBaseLocalTimeMs = SystemClock.elapsedRealtime();
                    PlayerActivity.this.hostStateIsPlaying = isPlaying;
                    PlayerActivity.this.isApplyingRemoteSync = true;
                    try {
                        long current = PlayerActivity.this.player.getCurrentPosition();
                        long diff = Math.abs(current - targetPosMs);
                        if (diff > 1200L || PlayerActivity.this.player.getPlaybackState() == 4) {
                            PlayerActivity.this.player.seekTo(targetPosMs);
                            PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.currentPlaybackSpeed);
                        }
                        if (isPlaying && !PlayerActivity.this.player.isPlaying()) {
                            PlayerActivity.this.player.play();
                        } else if (!isPlaying && PlayerActivity.this.player.isPlaying()) {
                            PlayerActivity.this.player.pause();
                        }
                    }
                    finally {
                        PlayerActivity.this.isApplyingRemoteSync = false;
                    }
                }
            }

            @Override
            public void onSyncRequested() {
                if (PlayerActivity.this.partyManager.isHost() && PlayerActivity.this.player != null) {
                    PlayerActivity.this.partyManager.broadcastSync(PlayerActivity.this.player.getCurrentPosition(), PlayerActivity.this.player.isPlaying());
                }
            }

            @Override
            public void onEmojiReceived(String emoji, String sender) {
                PlayerActivity.this.spawnFlyingEmoji(emoji);
            }

            @Override
            public void onChatReceived(String message, String sender) {
                Toast.makeText((Context)PlayerActivity.this, (CharSequence)(sender + ": " + message), (int)0).show();
            }

            @Override
            public void onPeerCountChanged(int peerCount) {
                PlayerActivity.this.updatePartyUI();
            }

            @Override
            public void onConnectionStatus(boolean isConnected) {
                PlayerActivity.this.updatePartyUI();
            }
        });
    }

    private void spawnFlyingEmoji(String emoji) {
        int randomOffset;
        if (this.flyingEmojiContainer == null) {
            return;
        }
        TextView tv = new TextView((Context)this);
        tv.setText((CharSequence)emoji);
        tv.setTextSize(32.0f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2);
        params.gravity = 81;
        params.leftMargin = randomOffset = (int)((Math.random() - 0.5) * 300.0);
        tv.setLayoutParams((ViewGroup.LayoutParams)params);
        this.flyingEmojiContainer.addView((View)tv);
        tv.animate().translationY(-600.0f).scaleX(1.8f).scaleY(1.8f).alpha(0.0f).setDuration(2200L).withEndAction(() -> this.flyingEmojiContainer.removeView((View)tv)).start();
    }

    private void setupAudioEffects() {
        if (this.player == null) {
            return;
        }
        try {
            int sessionId = this.player.getAudioSessionId();
            if (sessionId == 0 || sessionId == 0) {
                return;
            }
            if (this.equalizer != null && this.currentAudioSessionId == sessionId) {
                this.applyEqualizerSettings();
                return;
            }
            this.releaseAudioEffects();
            this.currentAudioSessionId = sessionId;
            try {
                this.equalizer = new Equalizer(0, sessionId);
            }
            catch (Exception e) {
                this.equalizer = null;
            }
            try {
                if (Build.VERSION.SDK_INT >= 19) {
                    this.loudnessEnhancer = new LoudnessEnhancer(sessionId);
                }
            }
            catch (RuntimeException e) {
                this.loudnessEnhancer = null;
            }
            catch (Exception e) {
                this.loudnessEnhancer = null;
            }
            if (this.overboostGainMb > 0 && this.loudnessEnhancer != null) {
                try {
                    this.loudnessEnhancer.setEnabled(true);
                    this.loudnessEnhancer.setTargetGain(this.overboostGainMb);
                }
                catch (RuntimeException runtimeException) {}
            } else {
                this.applyEqualizerSettings();
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void releaseAudioEffects() {
        if (this.equalizer != null) {
            try {
                this.equalizer.release();
            }
            catch (Exception exception) {
                // empty catch block
            }
            this.equalizer = null;
        }
        if (this.loudnessEnhancer != null) {
            try {
                this.loudnessEnhancer.release();
            }
            catch (RuntimeException runtimeException) {
            }
            catch (Exception exception) {
                // empty catch block
            }
            this.loudnessEnhancer = null;
        }
        this.nightModeAudioHelper.release();
        this.currentAudioSessionId = 0;
    }

    private void applyEqualizerSettings() {
        if (this.settingsStore == null) {
            return;
        }
        boolean nightMode = this.settingsStore.isNightModeEnabled();
        boolean nightDynamicsActive = this.nightModeAudioHelper.apply(this.currentAudioSessionId, nightMode);
        boolean eqEnabled = this.settingsStore.isEqEnabled();
        boolean fallbackNightEq = nightMode && !nightDynamicsActive && !eqEnabled;
        if (this.equalizer != null) {
            try {
                this.equalizer.setEnabled(eqEnabled || fallbackNightEq);
                if (eqEnabled || fallbackNightEq) {
                    short numBands = this.equalizer.getNumberOfBands();
                    short[] range = this.equalizer.getBandLevelRange();
                    short min = range != null && range.length >= 2 ? range[0] : (short)-1500;
                    short max = range != null && range.length >= 2 ? range[1] : (short)1500;
                    int[] fallbackBands = NightModeAudioHelper.fallbackNightBandsMb();
                    for (short band = 0; band < numBands && band < 5; band = (short)(band + 1)) {
                        short level = (short)(eqEnabled ? this.settingsStore.getEqBand(band) : fallbackBands[band]);
                        if (level < min) {
                            level = min;
                        }
                        if (level > max) {
                            level = max;
                        }
                        this.equalizer.setBandLevel(band, level);
                    }
                }
            }
            catch (Exception numBands) {
                // empty catch block
            }
        }
        if (this.loudnessEnhancer != null) {
            try {
                if (this.overboostGainMb > 0) {
                    this.loudnessEnhancer.setEnabled(true);
                    this.loudnessEnhancer.setTargetGain(this.overboostGainMb);
                } else {
                    boolean boostEnabled = this.settingsStore.isEqBoostEnabled();
                    this.loudnessEnhancer.setEnabled(boostEnabled);
                    if (boostEnabled) {
                        int boostGain = this.settingsStore.getEqBoost();
                        this.loudnessEnhancer.setTargetGain(boostGain);
                    } else {
                        this.loudnessEnhancer.setTargetGain(0);
                    }
                }
            }
            catch (RuntimeException runtimeException) {
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        this.updateActiveControlTints();
    }

    private void showEqualizerBottomSheet() {
        if (this.equalizerSheet == null) {
            this.equalizerSheet = new EqualizerSheet(new EqualizerSheet.Host(){

                @Override
                @NonNull
                public Context context() {
                    return PlayerActivity.this;
                }

                @Override
                @Nullable
                public Equalizer equalizer() {
                    return PlayerActivity.this.equalizer;
                }

                @Override
                public void applyEqualizer() {
                    PlayerActivity.this.applyEqualizerSettings();
                }
            });
        }
        this.equalizerSheet.show();
    }

    private void handleSubtitleSelected(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            try {
                boolean takeFlags = true;
                this.getContentResolver().takePersistableUriPermission(uri, 1);
            }
            catch (Exception takeFlags) {
                // empty catch block
            }
            String fileName = this.getFileNameFromUri(uri);
            this.clearEmbeddedSubtitleOffset();
            this.subtitleOffsetMs = 0L;
            this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            this.bakedExternalSubtitleOffsetMs = 0L;
            this.subtitleOffsetState.resetAll();
            File cachedFile = this.prepareSubtitleCache(uri, fileName);
            if (cachedFile != null && cachedFile.exists()) {
                this.persistSubtitleOffset();
                this.persistSubtitleScaleFactor();
                this.activeStremioSubUrl = null;
                this.currentSubtitleUri = uri;
                this.currentSubtitleName = fileName;
                if (this.entryId > 0L && this.store != null) {
                    this.store.updateSubtitle(this.entryId, uri.toString(), fileName);
                }
                this.applySubtitleFile(cachedFile, fileName);
                this.updateSubtitleButtonUI();
                Toast.makeText((Context)this, (CharSequence)this.getString(R.string.subtitle_loaded, new Object[]{fileName}), (int)0).show();
            } else {
                Toast.makeText((Context)this, (int)R.string.subtitle_error, (int)0).show();
            }
        }
        catch (Exception e) {
            Toast.makeText((Context)this, (int)R.string.subtitle_error, (int)0).show();
        }
    }

    private String getFileNameFromUri(Uri uri) {
        String result = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = this.getContentResolver().query(uri, null, null, null, null);){
                int index;
                if (cursor != null && cursor.moveToFirst() && (index = cursor.getColumnIndex("_display_name")) >= 0) {
                    result = cursor.getString(index);
                }
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        if (result == null) {
            result = uri.getLastPathSegment();
        }
        return result != null ? result : "subtitle.srt";
    }

    private String subtitleCacheKey() {
        if (this.entryId > 0L) {
            return String.valueOf(this.entryId);
        }
        return String.valueOf(Math.abs(this.currentUrl == null ? 0 : this.currentUrl.hashCode()));
    }

    private File convertToWebVttCache(Uri uri) {
        return this.prepareSubtitleCache(uri, this.getFileNameFromUri(uri));
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private File prepareSubtitleCache(Uri uri, String name) {
        if (uri == null) {
            return null;
        }
        try {
            String text;
            File subsDir = new File(this.getCacheDir(), "subs");
            if (!subsDir.exists()) {
                subsDir.mkdirs();
            }
            String key = this.subtitleCacheKey();
            InputStream is = this.getContentResolver().openInputStream(uri);
            if (is == null) {
                return null;
            }
            try {
                text = SubtitleTextUtil.decode(SubtitleTextUtil.readAll(is));
            }
            finally {
                try {
                    is.close();
                }
                catch (Exception exception) {}
            }
            File srcFile = new File(subsDir, "sub_" + key + ".src");
            try (FileOutputStream src = new FileOutputStream(srcFile);){
                src.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (SubtitleTextUtil.isAssName(name) || SubtitleTextUtil.isAssContent(text)) {
                File assFile = new File(subsDir, "sub_" + key + ".ass");
                try (FileOutputStream fos = new FileOutputStream(assFile);){
                    fos.write(text.getBytes(StandardCharsets.UTF_8));
                }
                this.bakedExternalSubtitleOffsetMs = 0L;
                new File(subsDir, "sub_" + key + ".vtt").delete();
                return assFile;
            }
            File outFile = new File(subsDir, "sub_" + key + ".vtt");
            try (FileOutputStream fos = new FileOutputStream(outFile);){
                fos.write(SubtitleTextUtil.toWebVtt(text, 0L).getBytes(StandardCharsets.UTF_8));
            }
            this.bakedExternalSubtitleOffsetMs = 0L;
            new File(subsDir, "sub_" + key + ".ass").delete();
            return outFile;
        }
        catch (Exception e) {
            return null;
        }
    }

    private void applySubtitleFile(File file, String name) {
        if (this.player == null || file == null || !file.exists()) {
            return;
        }
        if (this.liveAiSubEnabled) {
            this.setLiveAiSubtitleEnabled(false, false);
            this.subtitleOffsetState.setUpcomingCuesListener(null);
        }
        try {
            this.resetSubtitleAutoSyncSession();
            this.subtitleOffsetIsEmbedded = false;
            this.currentEmbeddedSubtitleOffsetFile = null;
            this.currentEmbeddedSubtitleOffsetIdentity = "";
            this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
            boolean ass = SubtitleTextUtil.isAssName(file.getName());
            long liveExternalOffsetMs = ass
                    ? this.subtitleOffsetMs
                    : (this.subtitleOffsetMs - this.bakedExternalSubtitleOffsetMs);
            this.subtitleOffsetState.setOffsetMs(liveExternalOffsetMs);
            this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
            MediaItem.SubtitleConfiguration subConfig = new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile((File)file)).setId("myplyr_ext_sub").setMimeType(ass ? "text/x-ssa" : "text/vtt").setLanguage("ar").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).setLabel(name != null ? name : "\u062a\u0631\u062c\u0645\u0629").build();
            MediaItem currentItem = this.player.getCurrentMediaItem();
            if (currentItem != null) {
                long pos = this.player.getCurrentPosition();
                boolean playWhenReady = this.player.getPlayWhenReady();
                float activeSpeed = this.effectivePlaybackSpeed();
                MediaItem newItem = currentItem.buildUpon().setSubtitleConfigurations(Collections.singletonList(subConfig)).build();
                this.player.setMediaItem(newItem, pos);
                this.player.setPlaybackSpeed(activeSpeed);
                this.player.prepare();
                this.player.setPlayWhenReady(playWhenReady);
            }
            this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(3).setTrackTypeDisabled(3, false).build());
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private File subtitleSrcFile() {
        File subsDir = new File(this.getCacheDir(), "subs");
        return new File(subsDir, "sub_" + this.subtitleCacheKey() + ".src");
    }

    @Nullable
    private File currentPersistentExternalSubFile() {
        if (this.subtitleOffsetIsEmbedded || this.currentSubtitleUri == null) {
            return null;
        }
        if ("file".equalsIgnoreCase(this.currentSubtitleUri.getScheme())) {
            String p = this.currentSubtitleUri.getPath();
            if (p != null && !p.trim().isEmpty()) {
                return new File(p);
            }
        }
        return null;
    }

    private File subtitleOffsetStoreFile() {
        return this.subtitleOffsetIsEmbedded && this.currentEmbeddedSubtitleOffsetFile != null
                ? this.currentEmbeddedSubtitleOffsetFile : this.subtitleSrcFile();
    }

    private long loadSavedSubtitleOffset() {
        try {
            SubtitleStore ss = SubtitleStore.get((Context)this);
            if (!this.subtitleOffsetIsEmbedded) {
                File persistExt = this.currentPersistentExternalSubFile();
                if (persistExt != null) {
                    long extOff = ss.getOffsetMs(persistExt);
                    if (extOff != 0L || !this.subtitleSrcFile().exists()) {
                        return extOff;
                    }
                }
            }
            return ss.getOffsetMs(this.subtitleOffsetStoreFile());
        }
        catch (Exception e) {
            return 0L;
        }
    }

    private void persistSubtitleOffset() {
        try {
            SubtitleStore ss = SubtitleStore.get((Context)this);
            ss.setOffsetMs(this.subtitleOffsetStoreFile(), this.subtitleOffsetMs);
            if (!this.subtitleOffsetIsEmbedded) {
                File persistExt = this.currentPersistentExternalSubFile();
                if (persistExt != null) {
                    ss.setOffsetMs(persistExt, this.subtitleOffsetMs);
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    @Nullable
    private File seriesSubtitleScaleFallbackFile() {
        if (this.syncSeries == null || this.syncSeries.trim().isEmpty()) {
            return null;
        }
        String norm = SeriesPrefs.normTitle(this.syncSeries);
        if (norm.isEmpty()) {
            return null;
        }
        String key = UUID.nameUUIDFromBytes(norm.getBytes(StandardCharsets.UTF_8)).toString();
        return new File(this.getFilesDir(), "series_sub_scale_" + key + ".offset");
    }

    private double resolveSavedOrSeriesScaleFactor(@Nullable File episodeFile) {
        try {
            SubtitleStore ss = SubtitleStore.get((Context)this);
            if (episodeFile != null && ss.hasSavedScaleFactor(episodeFile)) {
                return ss.getScaleFactor(episodeFile);
            }
            if (this.subtitleOffsetIsEmbedded) {
                // المسارات المدمجة مخلوقة ومضبوطة مع الفيديو نفسه ولا يجوز أن ترث معامل سرعة المسلسل
                return SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            }
            File persistExt = this.currentPersistentExternalSubFile();
            if (persistExt != null && ss.hasSavedScaleFactor(persistExt)) {
                return ss.getScaleFactor(persistExt);
            }
            File seriesFallback = this.seriesSubtitleScaleFallbackFile();
            if (seriesFallback != null && ss.hasSavedScaleFactor(seriesFallback)) {
                return ss.getScaleFactor(seriesFallback);
            }
            return episodeFile != null
                    ? ss.getScaleFactor(episodeFile)
                    : SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        } catch (Exception e) {
            return SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        }
    }

    private void persistSeriesScaleFactorIfApplicable(double factor) {
        try {
            File seriesFallback = this.seriesSubtitleScaleFallbackFile();
            if (seriesFallback != null) {
                SubtitleStore.get((Context)this).setScaleFactor(seriesFallback, factor);
            }
        } catch (Exception ignored) {
        }
    }

    private double loadSavedSubtitleScaleFactor() {
        return this.resolveSavedOrSeriesScaleFactor(this.subtitleOffsetStoreFile());
    }

    private void persistSubtitleScaleFactor() {
        try {
            SubtitleStore ss = SubtitleStore.get((Context)this);
            ss.setScaleFactor(this.subtitleOffsetStoreFile(), this.subtitleScaleFactor);
            if (!this.subtitleOffsetIsEmbedded) {
                File persistExt = this.currentPersistentExternalSubFile();
                if (persistExt != null) {
                    ss.setScaleFactor(persistExt, this.subtitleScaleFactor);
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void regenerateSubtitleVtt() {
        File src = this.subtitleSrcFile();
        if (!src.exists()) {
            return;
        }
        try {
            String text = SubtitleTextUtil.readFile(src);
            File subsDir = new File(this.getCacheDir(), "subs");
            if (!subsDir.exists()) {
                subsDir.mkdirs();
            }
            File vtt = new File(subsDir, "sub_" + this.subtitleCacheKey() + ".vtt");
            try (FileOutputStream fos = new FileOutputStream(vtt);){
                fos.write(SubtitleTextUtil.toWebVtt(text, 0L).getBytes(StandardCharsets.UTF_8));
            }
            this.bakedExternalSubtitleOffsetMs = 0L;
            this.applySubtitleFile(vtt, this.currentSubtitleName);
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void checkAndApplyEmbeddedSubtitleOffset() {
        this.refreshEmbeddedSubtitleOffset();
    }

    private void refreshEmbeddedSubtitleOffset() {
        if (this.player == null) return;
        boolean externalTrackSelected = false;
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i) || !g.isTrackSelected(i)) continue;
                Format f = g.getTrackFormat(i);
                if (this.isEmbeddedSubtitleFormat(f)) {
                    String identity = this.embeddedSubtitleOffsetIdentity(f);
                    if (!identity.equals(this.currentEmbeddedSubtitleOffsetIdentity)) {
                        this.resetSubtitleAutoSyncSession();
                        this.currentEmbeddedSubtitleOffsetIdentity = identity;
                        this.currentEmbeddedSubtitleOffsetFile = this.embeddedSubtitleOffsetFile(f);
                        this.subtitleOffsetIsEmbedded = true;
                        SubtitleStore ss = SubtitleStore.get((Context)this);
                        boolean isNewlyMuxedSyncedTrack = this.justMuxedCleanEmbeddedTrack
                                || (!ss.hasSavedScaleFactor(this.currentEmbeddedSubtitleOffsetFile)
                                        && f.label != null
                                        && f.label.toLowerCase(Locale.US).contains("synced"));
                        if (isNewlyMuxedSyncedTrack) {
                            this.justMuxedCleanEmbeddedTrack = false;
                            ss.setOffsetMs(this.currentEmbeddedSubtitleOffsetFile, 0L);
                            ss.setScaleFactor(this.currentEmbeddedSubtitleOffsetFile,
                                    SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT);
                        }
                        this.subtitleOffsetMs = ss.getOffsetMs(this.currentEmbeddedSubtitleOffsetFile);
                        this.subtitleScaleFactor = this.resolveSavedOrSeriesScaleFactor(this.currentEmbeddedSubtitleOffsetFile);
                        this.subtitleOffsetState.setOffsetMs(this.subtitleOffsetMs);
                        this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
                        this.updateSubtitleSyncReadout();
                    }
                    return;
                } else {
                    externalTrackSelected = true;
                }
            }
        }
        boolean wasEmbedded = this.subtitleOffsetIsEmbedded;
        this.clearEmbeddedSubtitleOffset();
        if (wasEmbedded && externalTrackSelected) {
            this.subtitleOffsetMs = this.loadSavedSubtitleOffset();
            this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
            this.syncExternalSubtitleLiveOffset();
            this.updateSubtitleSyncReadout();
        }
    }

    private boolean isEmbeddedSubtitleFormat(@Nullable Format f) {
        if (f == null) return false;
        return f.id == null || !f.id.contains("myplyr_ext_sub");
    }

    private String embeddedSubtitleOffsetIdentity(@NonNull Format f) {
        String id = f.id != null && !f.id.trim().isEmpty() ? f.id.trim() : "";
        String language = f.language != null ? f.language.trim().toLowerCase(Locale.US) : "";
        String label = f.label != null ? SeriesPrefs.normTitle(f.label) : "";
        String mime = SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(f).toLowerCase(Locale.US);
        return SubtitleOffsetRenderersFactory.buildKey(this.currentSavedSubtitleKey(), id, language, label, mime);
    }

    private File embeddedSubtitleOffsetFile(@NonNull Format f) {
        String key = UUID.nameUUIDFromBytes(this.embeddedSubtitleOffsetIdentity(f).getBytes(StandardCharsets.UTF_8)).toString();
        return new File(this.getFilesDir(), "embedded_subtitle_" + key + ".offset");
    }

    private void clearEmbeddedSubtitleOffset() {
        boolean wasEmbedded = this.subtitleOffsetIsEmbedded;
        if (wasEmbedded) {
            this.subtitleOffsetMs = 0L;
            this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        }
        this.subtitleOffsetIsEmbedded = false;
        this.currentEmbeddedSubtitleOffsetFile = null;
        this.currentEmbeddedSubtitleOffsetIdentity = "";
        if (wasEmbedded) {
            this.subtitleOffsetState.resetAll();
        } else {
            this.syncExternalSubtitleLiveOffset();
        }
    }

    private boolean isCurrentExternalSubtitleAss() {
        if (SubtitleTextUtil.isAssName(this.currentSubtitleName)) {
            return true;
        }
        File assFile = new File(new File(this.getCacheDir(), "subs"), "sub_" + this.subtitleCacheKey() + ".ass");
        return assFile.exists() && assFile.length() > 0L;
    }

    private void syncExternalSubtitleLiveOffset() {
        if (this.subtitleOffsetIsEmbedded) {
            return;
        }
        boolean hasExternal = this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty());
        if (!hasExternal) {
            this.subtitleOffsetState.resetAll();
            return;
        }
        long liveDelta = this.isCurrentExternalSubtitleAss()
                ? this.subtitleOffsetMs
                : (this.subtitleOffsetMs - this.bakedExternalSubtitleOffsetMs);
        this.subtitleOffsetState.setOffsetMs(liveDelta);
        this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
    }

    private void shiftSubtitleOffset(long deltaMs) {
        this.subtitleAutoSync.suspendByUser(this.autoSyncMediaPosUs());
        this.applySubtitleOffsetValue(this.subtitleOffsetMs + deltaMs, !this.isSubtitleSyncBarVisible());
    }

    private void applySubtitleOffsetValue(long targetOffsetMs) {
        this.applySubtitleOffsetValue(targetOffsetMs, !this.isSubtitleSyncBarVisible());
    }

    private void applySubtitleOffsetValue(long targetOffsetMs, boolean showToast) {
        long next = Math.max(-SUBTITLE_OFFSET_MAX_MS, Math.min(SUBTITLE_OFFSET_MAX_MS, targetOffsetMs));
        this.subtitleOffsetMs = next;
        this.persistSubtitleOffset();
        if (this.subtitleOffsetIsEmbedded) {
            this.subtitleOffsetState.setOffsetMs(next);
            this.updateSubtitleSyncReadout();
            if (showToast) {
                Toast.makeText((Context)this, (CharSequence)("\u062a\u0648\u0642\u064a\u062a \u0627\u0644\u062a\u0631\u062c\u0645\u0629: " + SubtitleTextUtil.formatOffset(this.subtitleOffsetMs)), (int)0).show();
            }
            return;
        }
        boolean isAss = this.isCurrentExternalSubtitleAss();
        long liveDelta = isAss ? next : (next - this.bakedExternalSubtitleOffsetMs);
        if (!isAss && Math.abs(liveDelta) > SUBTITLE_OFFSET_MAX_MS && this.subtitleSrcFile().exists()) {
            this.regenerateSubtitleVtt();
        } else {
            this.subtitleOffsetState.setOffsetMs(liveDelta);
        }
        this.updateSubtitleSyncReadout();
        if (showToast) {
            Toast.makeText((Context)this, (CharSequence)("\u062a\u0648\u0642\u064a\u062a \u0627\u0644\u062a\u0631\u062c\u0645\u0629: " + SubtitleTextUtil.formatOffset(this.subtitleOffsetMs)), (int)0).show();
        }
    }

    private void applySubtitleScaleFactor(double factor) {
        this.applySubtitleScaleFactor(factor, !this.isSubtitleSyncBarVisible());
    }

    private void applySubtitleScaleFactor(double factor, boolean showToast) {
        double safe = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(factor);
        this.subtitleScaleFactor = safe;
        this.persistSubtitleScaleFactor();
        if (!this.subtitleOffsetIsEmbedded) {
            this.persistSeriesScaleFactorIfApplicable(safe);
        }
        this.subtitleOffsetState.setScaleFactor(safe);
        this.updateSubtitleSyncReadout();
        if (showToast) {
            Toast.makeText((Context)this,
                    (CharSequence)(T.tr("معامل سرعة الترجمة: ", "Subtitle speed factor: ") + SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(safe)),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void resetSubtitleOffset() {
        this.subtitleAutoSync.suspendByUser(this.autoSyncMediaPosUs());
        this.subtitleOffsetMs = 0L;
        this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        this.hasExplicitSubAnchor1 = false;
        this.subAnchor1MediaUs = 0L;
        this.subAnchor1QueryUs = 0L;
        this.clearSubtitleSyncFeedbackHold();
        this.persistSubtitleOffset();
        this.persistSubtitleScaleFactor();
        this.persistSeriesScaleFactorIfApplicable(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT);
        this.subtitleOffsetState.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT);
        if (this.subtitleOffsetIsEmbedded) {
            this.subtitleOffsetState.setOffsetMs(0L);
            this.updateSubtitleSyncReadout();
            if (this.isSubtitleSyncBarVisible()) {
                this.pinSubtitleSyncBarFeedback(
                        T.tr("تمت إعادة الضبط للوضع الأصلي ✓", "Reset to the original settings ✓"),
                        R.color.status_ok_text,
                        T.tr("تم تصفير التوقيت والسرعة إلى الوضع الأصلي (0.00s · 1.000×)", "Timing and speed cleared to the original settings (0.00s · 1.000×)"),
                        3800L);
            } else {
                Toast.makeText((Context)this, (CharSequence)"\u062a\u0648\u0642\u064a\u062a \u0627\u0644\u062a\u0631\u062c\u0645\u0629: 0.00s (1.000×)", (int)0).show();
            }
            return;
        }
        boolean isAss = this.isCurrentExternalSubtitleAss();
        long liveDelta = isAss ? 0L : -this.bakedExternalSubtitleOffsetMs;
        if (!isAss && Math.abs(liveDelta) > SUBTITLE_OFFSET_MAX_MS && this.subtitleSrcFile().exists()) {
            this.regenerateSubtitleVtt();
        } else {
            this.subtitleOffsetState.setOffsetMs(liveDelta);
        }
        this.updateSubtitleSyncReadout();
        if (this.isSubtitleSyncBarVisible()) {
            this.pinSubtitleSyncBarFeedback(
                    T.tr("تمت إعادة الضبط للوضع الأصلي ✓", "Reset to the original settings ✓"),
                    R.color.status_ok_text,
                    T.tr("تم تصفير التوقيت والسرعة إلى الوضع الأصلي (0.00s · 1.000×)", "Timing and speed cleared to the original settings (0.00s · 1.000×)"),
                    3800L);
        } else {
            Toast.makeText((Context)this, (CharSequence)"\u062a\u0648\u0642\u064a\u062a \u0627\u0644\u062a\u0631\u062c\u0645\u0629: 0.00s (1.000×)", (int)0).show();
        }
    }

    private void showCustomSubtitleOffsetDialog() {
        final EditText input = new EditText((Context)this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        String currentSec = String.format(Locale.US, "%.2f", (double)this.subtitleOffsetMs / 1000.0);
        input.setText(currentSec);
        input.setSelection(currentSec.length());
        input.setHint(T.tr("مثال: -2.5 أو +3.25 (من -60 إلى +60 ثانية)", "Example: -2.5 or +3.25 (from -60 to +60 seconds)"));
        FrameLayout container = new FrameLayout((Context)this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        int margin = this.dpToPx(20.0f);
        lp.leftMargin = margin;
        lp.rightMargin = margin;
        input.setLayoutParams(lp);
        container.addView(input);
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(T.tr("ضبط دقيق لتوقيت الترجمة (بالثواني)", "Fine-tune subtitle timing (in seconds)"))
                .setMessage(T.tr("السالب يقدّم الترجمة (إذا كانت متأخرة)، والموجب يؤخّرها (إذا كانت سابقة)", "Negative moves the subtitle earlier (if it lags behind), positive moves it later (if it runs ahead)"))
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try {
                        String raw = input.getText() != null ? input.getText().toString().trim().replace(',', '.') : "";
                        if (!raw.isEmpty()) {
                            double sec = Double.parseDouble(raw);
                            long ms = Math.round(sec * 1000.0);
                            this.subtitleAutoSync.suspendByUser(this.autoSyncMediaPosUs());
                            this.applySubtitleOffsetValue(ms);
                            if (this.isSubtitleSyncBarVisible()) {
                                this.pinSubtitleSyncBarFeedback(
                                        T.tr("تم تطبيق التوقيت المخصص ✓", "Custom timing applied ✓"),
                                        R.color.status_ok_text,
                                        T.tr("الإزاحة الحالية: ", "Current offset: ") + SubtitleTextUtil.formatOffset(this.subtitleOffsetMs) + T.tr(" (اضغط الرقم للتصفير)", " (tap the number to reset)"),
                                        3500L);
                            }
                        }
                    } catch (Exception ignored) {
                        Toast.makeText((Context)this, R.string.subtitle_error, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton(T.tr("تصفير 0.00s", "Reset 0.00s"), (d, w) -> this.resetSubtitleOffset())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showSubtitleFpsDriftDialog() {
        final double[] scales = SubtitleOffsetRenderersFactory.SubtitleOffsetState.FPS_PRESET_SCALES;
        final String[] baseLabels = new String[]{
                T.tr("1.000× — افتراضي (بدون تصحيح سرعة إطارات)", "1.000× — default (no frame-rate correction)"),
                T.tr("تسريع +4.27% (ترجمة 23.976 لفيديو 25 fps — تتأخر تدريجياً)", "Speed up +4.27% (23.976 subtitle for 25 fps video — drifts later)"),
                T.tr("تبطيء -4.10% (ترجمة 25 لفيديو 23.976 fps — تسبق تدريجياً)", "Slow down -4.10% (25 subtitle for 23.976 fps video — drifts earlier)"),
                T.tr("تسريع +4.17% (ترجمة 24 لفيديو 25 fps)", "Speed up +4.17% (24 subtitle for 25 fps video)"),
                T.tr("تبطيء -4.00% (ترجمة 25 لفيديو 24 fps)", "Slow down -4.00% (25 subtitle for 24 fps video)"),
                T.tr("تسريع طفيف +0.10% (ترجمة 23.976 لفيديو 24 fps)", "Slight speed up +0.10% (23.976 subtitle for 24 fps video)"),
                T.tr("تبطيء طفيف -0.10% (ترجمة 24 لفيديو 23.976 fps)", "Slight slow down -0.10% (24 subtitle for 23.976 fps video)")
        };
        String[] labels = new String[scales.length];
        for (int i = 0; i < scales.length; i++) {
            boolean active = Math.abs(this.subtitleScaleFactor - scales[i]) < 0.0003;
            labels[i] = baseLabels[i] + (active ? "  ✓" : "");
        }
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(T.tr("تصحيح انحراف سرعة الترجمة التدريجي (FPS)", "Correct progressive subtitle speed drift (FPS)"))
                .setItems(labels, (d, which) -> {
                    if (which >= 0 && which < scales.length) {
                        this.subtitleAutoSync.suspendByUser(this.autoSyncMediaPosUs());
                        this.applySubtitleScaleFactor(scales[which]);
                        if (this.isSubtitleSyncBarVisible()) {
                            String scFmt = SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(this.subtitleScaleFactor);
                            this.pinSubtitleSyncBarFeedback(
                                    T.tr("تم تطبيق معامل سرعة الترجمة ✓ (", "Subtitle speed factor applied ✓ (") + scFmt + ")",
                                    R.color.status_ok_text,
                                    baseLabels[which],
                                    4000L);
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void updateSubtitleButtonUI() {
        boolean hasSub;
        if (this.btnSubtitle == null) {
            return;
        }
        boolean textTrackDisabled = this.player != null
                && this.player.getTrackSelectionParameters().disabledTrackTypes.contains(3);
        if (textTrackDisabled && !this.liveAiSubEnabled) {
            hasSub = false;
        } else {
            hasSub = this.liveAiSubEnabled
                    || this.currentSubtitleUri != null
                    || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())
                    || (this.entryId > 0L && this.store != null && this.store.get(this.entryId) != null && !this.store.get(this.entryId).optString("sub_uri", "").isEmpty());
            if (!hasSub && this.player != null) {
                Tracks t = this.player.getCurrentTracks();
                for (Tracks.Group g : t.getGroups()) {
                    if (g.getType() != 3) continue;
                    for (int i = 0; i < g.length; ++i) {
                        if (!g.isTrackSelected(i)) continue;
                        hasSub = true;
                        break;
                    }
                    if (!hasSub) continue;
                    break;
                }
            }
        }
        this.btnSubtitle.setColorFilter(hasSub ? this.activePrimaryColor() : ContextCompat.getColor((Context)this, (int)R.color.dim));
        this.updateSubtitleSyncQuickButtonUI();
        this.updateStremioSubtitleReadyBadge();
    }

    private boolean hasAnyAvailableSubtitleTrack() {
        if (this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())) {
            return true;
        }
        if (this.player == null) return false;
        Tracks t = this.player.getCurrentTracks();
        for (Tracks.Group g : t.getGroups()) {
            if (g.getType() == 3 && g.length > 0) {
                return true;
            }
        }
        return false;
    }

    private void updateSubtitleSyncQuickButtonUI() {
        if (this.btnSubtitleSyncQuick == null) {
            return;
        }
        boolean activeSub = this.hasAnyActiveSubtitle();
        boolean showQuick = this.isSubtitleSyncBarVisible()
                || activeSub
                || (!this.isCurrentStreamLive() && this.hasAnyAvailableSubtitleTrack());
        this.btnSubtitleSyncQuick.setVisibility(showQuick ? View.VISIBLE : View.GONE);
        if (!showQuick) {
            return;
        }
        boolean hasCustomOffset = Math.abs(this.subtitleOffsetMs) >= 50L;
        boolean hasCustomScale = Math.abs(this.subtitleScaleFactor
                - SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT) >= 0.0003;
        String label;
        if (hasCustomOffset) {
            label = "⚡ " + SubtitleTextUtil.formatOffset(this.subtitleOffsetMs);
        } else if (hasCustomScale) {
            label = "⚡ " + SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(this.subtitleScaleFactor);
        } else {
            label = this.getString(R.string.player_sub_sync_quick_btn);
        }
        this.btnSubtitleSyncQuick.setText(label);
        boolean highlighted = this.isSubtitleSyncBarVisible() || hasCustomOffset || hasCustomScale;
        int textColor = highlighted
                ? this.activePrimaryColor()
                : ContextCompat.getColor((Context)this, R.color.text);
        int strokeColor = highlighted
                ? this.activePrimaryColor()
                : ContextCompat.getColor((Context)this, R.color.glass_stroke);
        this.btnSubtitleSyncQuick.setTextColor(textColor);
        this.btnSubtitleSyncQuick.setStrokeColor(ColorStateList.valueOf(strokeColor));
    }

    private void checkAndApplyRememberedSubtitle(long id2) {
        boolean applied = false;
        try {
            if (id2 > 0L && this.store != null) {
                JSONObject e = this.store.get(id2);
                if (e != null) {
                    String subUriStr = e.optString("sub_uri", "");
                    String subName = e.optString("sub_name", "");
                    if (!subUriStr.isEmpty()) {
                        Uri uri = Uri.parse(subUriStr);
                        this.currentSubtitleUri = uri;
                        this.currentSubtitleName = subName;
                        this.subtitleOffsetMs = this.loadSavedSubtitleOffset();
                        this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
                        File subsDir = new File(this.getCacheDir(), "subs");
                        File assFile = new File(subsDir, "sub_" + id2 + ".ass");
                        File cachedFile = new File(subsDir, "sub_" + id2 + ".vtt");
                        if (assFile.exists()) {
                            this.bakedExternalSubtitleOffsetMs = 0L;
                            this.applySubtitleFile(assFile, subName);
                            applied = true;
                        } else if (cachedFile.exists()) {
                            if (this.subtitleSrcFile().exists()) {
                                this.regenerateSubtitleVtt();
                            } else {
                                File rebuilt = this.prepareSubtitleCache(uri, subName);
                                if (rebuilt != null && rebuilt.exists()) {
                                    this.applySubtitleFile(rebuilt, subName);
                                } else {
                                    this.bakedExternalSubtitleOffsetMs = 0L;
                                    this.applySubtitleFile(cachedFile, subName);
                                }
                            }
                            applied = true;
                        } else {
                            File newlyCached = this.prepareSubtitleCache(uri, subName);
                            if (newlyCached != null && newlyCached.exists()) {
                                this.applySubtitleFile(newlyCached, subName);
                                applied = true;
                            }
                        }
                    }
                }
            }
            if (!applied) {
                SavedSubtitleStore.SavedEntry saved = SavedSubtitleStore.get((Context)this)
                        .get(this.currentSavedSubtitleKey());
                if (saved != null && saved.file.exists()) {
                    Uri savedUri = Uri.fromFile(saved.file);
                    this.currentSubtitleUri = savedUri;
                    this.currentSubtitleName = saved.name;
                    this.subtitleOffsetMs = this.loadSavedSubtitleOffset();
                    this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
                    File cached = this.prepareSubtitleCache(savedUri, saved.name);
                    if (cached != null && cached.exists()) {
                        this.applySubtitleFile(cached, saved.name);
                        applied = true;
                    }
                }
            }
            if (!applied) {
                this.currentSubtitleUri = null;
                this.currentSubtitleName = null;
                this.bakedExternalSubtitleOffsetMs = 0L;
                if (!this.subtitleOffsetIsEmbedded) {
                    this.subtitleOffsetMs = 0L;
                    this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
                    this.subtitleOffsetState.resetAll();
                }
            }
            this.updateSubtitleButtonUI();
            if (!applied
                    && (this.sidecarSubtitleUrl == null || this.sidecarSubtitleUrl.isEmpty())
                    && !this.autoLoadSubtitleTriggeredForCurrentMedia
                    && !ArabicContent.enabled()
                    && this.settingsStore != null
                    && this.settingsStore.isOpenSubsAutoLoadEnabled()
                    && !this.settingsStore.getOpenSubsApiKey().isEmpty()
                    && !this.isCurrentStreamLive()) {
                this.autoLoadSubtitleTriggeredForCurrentMedia = true;
                AutoSubtitleController c = this.subtitles();
                if (c != null) {
                    c.autoLoadArabic(this.settingsStore.getOpenSubsApiKey());
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private String subtitleTrackLabel(Format f, int n) {
        String out;
        String extra;
        String lang = f.language == null ? "" : f.language.trim().toLowerCase();
        String langName = "";
        switch (lang) {
            case "ar": 
            case "ara": {
                langName = "\u0639\u0631\u0628\u064a";
                break;
            }
            case "en": 
            case "eng": {
                langName = "\u0625\u0646\u062c\u0644\u064a\u0632\u064a";
                break;
            }
            case "tr": 
            case "tur": {
                langName = "\u062a\u0631\u0643\u064a";
                break;
            }
            case "fr": 
            case "fre": 
            case "fra": {
                langName = "\u0641\u0631\u0646\u0633\u064a";
                break;
            }
            case "de": 
            case "ger": 
            case "deu": {
                langName = "\u0623\u0644\u0645\u0627\u0646\u064a";
                break;
            }
            case "es": 
            case "spa": {
                langName = "\u0625\u0633\u0628\u0627\u0646\u064a";
                break;
            }
            case "it": 
            case "ita": {
                langName = "\u0625\u064a\u0637\u0627\u0644\u064a";
                break;
            }
            case "ru": 
            case "rus": {
                langName = "\u0631\u0648\u0633\u064a";
                break;
            }
            case "hi": 
            case "hin": {
                langName = "\u0647\u0646\u062f\u064a";
                break;
            }
            case "ur": 
            case "urd": {
                langName = "\u0623\u0631\u062f\u0648";
                break;
            }
            case "fa": 
            case "per": {
                langName = "\u0641\u0627\u0631\u0633\u064a";
                break;
            }
            case "id": 
            case "ind": {
                langName = "\u0625\u0646\u062f\u0648\u0646\u064a\u0633\u064a";
                break;
            }
            case "ms": 
            case "may": {
                langName = "\u0645\u0627\u0644\u064a\u0632\u064a";
                break;
            }
            case "pt": 
            case "por": {
                langName = "\u0628\u0631\u062a\u063a\u0627\u0644\u064a";
                break;
            }
            case "nl": 
            case "dut": {
                langName = "\u0647\u0648\u0644\u0646\u062f\u064a";
                break;
            }
            case "el": 
            case "gre": {
                langName = "\u064a\u0648\u0646\u0627\u0646\u064a";
                break;
            }
            case "he": 
            case "heb": {
                langName = "\u0639\u0628\u0631\u064a";
                break;
            }
            case "ko": 
            case "kor": {
                langName = "\u0643\u0648\u0631\u064a";
                break;
            }
            case "ja": 
            case "jpn": {
                langName = "\u064a\u0627\u0628\u0627\u0646\u064a";
                break;
            }
            case "zh": 
            case "chi": {
                langName = "\u0635\u064a\u0646\u064a";
                break;
            }
            case "und": {
                langName = "\u063a\u064a\u0631 \u0645\u062d\u062f\u062f\u0629";
                break;
            }
            default: {
                langName = "";
            }
        }
        String string2 = extra = f.label == null ? "" : f.label.trim();
        String name = !langName.isEmpty() && !extra.isEmpty() && !extra.equalsIgnoreCase(langName) ? langName + " \u2014 " + extra : (!langName.isEmpty() ? langName : (!extra.isEmpty() ? extra : "\u062a\u0631\u062c\u0645\u0629 " + n));
        String mime = SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(f).toLowerCase(Locale.US);
        String kind = "";
        if (mime.contains("subrip")) {
            kind = "SubRip";
        } else if (mime.contains("mov_text") || mime.contains("tx3g")) {
            kind = "MP4";
        } else if (mime.contains("ssa") || mime.contains("ass")) {
            kind = "ASS";
        } else if (mime.contains("webvtt") || mime.contains("vtt")) {
            kind = "WebVTT";
        } else if (mime.contains("dvb")) {
            kind = "DVB";
        } else if (mime.contains("pgs") || mime.contains("hdmv") || mime.contains("dvd_sub") || mime.contains("vobsub")) {
            kind = "\u0635\u0648\u0631\u0629";
        }
        String string3 = out = kind.isEmpty() ? name : name + " (" + kind + ")";
        return out;
    }

    private void showSubtitleDialog() {
        boolean hasSub = this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())
                || this.entryId > 0L && this.store != null && this.store.get(this.entryId) != null && !this.store.get(this.entryId).optString("sub_uri", "").isEmpty();
        String activeName = this.currentSubtitleName;
        if (activeName == null && this.entryId > 0L && this.store != null && this.store.get(this.entryId) != null) {
            activeName = this.store.get(this.entryId).optString("sub_name", null);
        }
        ArrayList<String> options = new ArrayList<String>();
        ArrayList<Integer> actions = new ArrayList<Integer>();
        ArrayList<Tracks.Group> embGroups = new ArrayList<Tracks.Group>();
        ArrayList<Integer> embTrackIdx = new ArrayList<Integer>();
        int selectedEmb = -1;
        boolean hasEmbeddedTextTrack = false;
        int bestEmbStreamIdx = 0;
        String bestEmbLabel = "English";
        int bestEmbPriority = 99;
        int containerSubIdx = 0;
        if (this.player != null) {
            Tracks nowTracks = this.player.getCurrentTracks();
            for (Tracks.Group g : nowTracks.getGroups()) {
                if (g.getType() != 3) continue;
                for (int i = 0; i < g.length; ++i) {
                    Format tf = g.getTrackFormat(i);
                    boolean isExternalTrack = PlayerActivity.isExternalSubtitleTrack(tf, hasSub, activeName);
                    int streamIdx = isExternalTrack ? -1 : containerSubIdx++;
                    if (!g.isTrackSupported(i)) continue;
                    embGroups.add(g);
                    embTrackIdx.add(i);
                    int kIdx = embGroups.size() - 1;
                    boolean selected = g.isTrackSelected(i);
                    if (selected) {
                        selectedEmb = kIdx;
                    }
                    if (!isExternalTrack) {
                        if (!EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf))) {
                            hasEmbeddedTextTrack = true;
                            String lang = tf.language == null ? "" : tf.language.trim().toLowerCase(Locale.US);
                            boolean isArabic = "ar".equals(lang) || "ara".equals(lang);
                            int prio = selected ? (isArabic ? 2 : 0) : (isArabic ? 3 : 1);
                            if (prio < bestEmbPriority) {
                                bestEmbPriority = prio;
                                bestEmbStreamIdx = streamIdx;
                                bestEmbLabel = this.subtitleTrackLabel(tf, kIdx + 1);
                            }
                        }
                    }
                }
            }
        }
        boolean showSyncControls = this.subtitleOffsetIsEmbedded || hasSub || this.liveAiSubEnabled || selectedEmb >= 0;
        if (showSyncControls) {
            String nowReadout = SubtitleTextUtil.formatOffset(this.subtitleOffsetMs)
                    + " · " + SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(this.subtitleScaleFactor);
            options.add(T.tr("⚡ شريط مزامنة الترجمة المباشر فوق الفيديو (", "⚡ Live subtitle sync bar over the video (") + nowReadout + ")");
            actions.add(20);
            options.add(T.tr("🎙 مزامنة تلقائية مع صوت الممثلين", "🎙 Auto sync with the actors' voices"));
            actions.add(21);
            options.add(T.tr("🔒 كانت زابطة بأول الحلقة — تثبيت لنهايتها", "🔒 Was locked to the start of the episode — lock it to the end"));
            actions.add(22);
            options.add(T.tr("🔗 دمج الترجمة مع الحلقة وحفظها كوحدة واحدة", "🔗 Merge the subtitle into the episode and save it as one unit"));
            actions.add(23);
        }
        if (!embGroups.isEmpty()) {
            options.add(this.getString(R.string.subtitle_disable));
            actions.add(99);
            for (int k = 0; k < embGroups.size(); ++k) {
                Format tf = ((Tracks.Group)embGroups.get(k)).getTrackFormat(((Integer)embTrackIdx.get(k)).intValue());
                options.add(this.subtitleTrackLabel(tf, k + 1) + (k == selectedEmb ? "  \u2713" : ""));
                actions.add(100 + k);
            }
        }
        if (!ArabicContent.enabled()) {
            if (hasEmbeddedTextTrack) {
                options.add(this.getString(this.liveAiSubEnabled ? R.string.subtitle_live_ai_stop : R.string.subtitle_live_ai_start));
                actions.add(11);
                if (EmbeddedSubtitleExtractor.isExtractableMediaUrl(this.currentUrl, this.isCurrentStreamLive())) {
                    options.add(this.getString(R.string.subtitle_extract_embed_ai));
                    actions.add(12);
                }
            }
            options.add(this.getString(R.string.subtitle_search_online_action));
            actions.add(13);
        }
        options.add(this.getString(R.string.subtitle_choose_file));
        actions.add(1);
        options.add(this.getString(R.string.subtitle_style_action));
        actions.add(8);
        if (hasSub) {
            if (embGroups.isEmpty()) {
                options.add(this.getString(R.string.subtitle_disable));
                actions.add(2);
            }
            options.add(this.getString(R.string.subtitle_remove));
            actions.add(3);
            if (!this.subtitleOffsetIsEmbedded && !this.isCurrentExternalSubtitleAss() && !ArabicContent.enabled()) {
                options.add(this.getString(R.string.player_pro_ai_translate_sub));
                actions.add(7);
            }
        }
        if (showSyncControls && (this.subtitleOffsetMs != 0L
                || Math.abs(this.subtitleScaleFactor - SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT) >= 0.0002)) {
            options.add(T.tr("إعادة ضبط المزامنة للوضع الأصلي (‎0.00s · 1.000×)", "Reset sync to the original settings (‎0.00s · 1.000×)"));
            actions.add(6);
        }
        final int finalBestEmbStreamIdx = bestEmbStreamIdx;
        final String finalBestEmbLabel = bestEmbLabel;
        String title = this.getString(R.string.subtitle_title);
        if (hasSub && activeName != null && !activeName.isEmpty()) {
            title = title + " (" + activeName + ")";
        }
        new MaterialAlertDialogBuilder((Context)this).setTitle((CharSequence)title).setItems((CharSequence[])options.toArray(new String[0]), (dialog, which) -> {
            int action = (Integer)actions.get(which);
            if (action == 20) {
                this.showSubtitleSyncBar();
                return;
            } else if (action == 21) {
                this.showSubtitleSyncBar();
                this.performOneTapVoiceSync();
                return;
            } else if (action == 22) {
                this.showSubtitleSyncBar();
                this.performProgressiveDriftLock();
                return;
            } else if (action == 23) {
                this.performEpisodeSubtitleMerge(finalBestEmbStreamIdx);
                return;
            }
            if (action >= 100) {
                int k = action - 100;
                if (this.player != null && k < embGroups.size()) {
                    Tracks.Group g = (Tracks.Group)embGroups.get(k);
                    int ti = (Integer)embTrackIdx.get(k);
                    Format chosenFmt = g.getTrackFormat(ti);
                    String chosenLang = chosenFmt.language == null ? "" : chosenFmt.language.trim().toLowerCase(Locale.US);
                    if ("ar".equals(chosenLang) || "ara".equals(chosenLang)) {
                        this.setLiveAiSubtitleEnabled(false, false);
                        this.subtitleOffsetState.setUpcomingCuesListener(null);
                    }
                    if (this.isEmbeddedSubtitleFormat(chosenFmt)) {
                        this.resetSubtitleAutoSyncSession();
                        this.currentEmbeddedSubtitleOffsetIdentity = this.embeddedSubtitleOffsetIdentity(chosenFmt);
                        this.currentEmbeddedSubtitleOffsetFile = this.embeddedSubtitleOffsetFile(chosenFmt);
                        this.subtitleOffsetIsEmbedded = true;
                        SubtitleStore ss = SubtitleStore.get((Context)this);
                        boolean isNewlyMuxedSyncedTrack = this.justMuxedCleanEmbeddedTrack
                                || (!ss.hasSavedScaleFactor(this.currentEmbeddedSubtitleOffsetFile)
                                        && chosenFmt.label != null
                                        && chosenFmt.label.toLowerCase(Locale.US).contains("synced"));
                        if (isNewlyMuxedSyncedTrack) {
                            this.justMuxedCleanEmbeddedTrack = false;
                            ss.setOffsetMs(this.currentEmbeddedSubtitleOffsetFile, 0L);
                            ss.setScaleFactor(this.currentEmbeddedSubtitleOffsetFile,
                                    SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT);
                        }
                        this.subtitleOffsetMs = ss.getOffsetMs(this.currentEmbeddedSubtitleOffsetFile);
                        this.subtitleScaleFactor = this.resolveSavedOrSeriesScaleFactor(this.currentEmbeddedSubtitleOffsetFile);
                        this.subtitleOffsetState.setOffsetMs(this.subtitleOffsetMs);
                        this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
                        String scopeKey = this.trackPrefScopeKey();
                        if (!scopeKey.isEmpty()) {
                            String token = PlayerActivity.embeddedTrackPrefToken(chosenFmt);
                            if (!token.isEmpty()) {
                                PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, token);
                            }
                        }
                    } else {
                        this.clearEmbeddedSubtitleOffset();
                        this.subtitleOffsetMs = this.loadSavedSubtitleOffset();
                        this.subtitleScaleFactor = this.loadSavedSubtitleScaleFactor();
                        this.syncExternalSubtitleLiveOffset();
                    }
                    this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(3, false).clearOverridesOfType(3).addOverride(new TrackSelectionOverride(g.getMediaTrackGroup(), ti)).build());
                    this.updateSubtitleButtonUI();
                    this.updateSubtitleSyncReadout();
                    Toast.makeText((Context)this, (CharSequence)((String)options.get(which)).replace("  \u2713", ""), (int)0).show();
                }
            } else if (action == 99) {
                this.setLiveAiSubtitleEnabled(false, false);
                this.subtitleOffsetState.setUpcomingCuesListener(null);
                String scopeKey = this.trackPrefScopeKey();
                if (!scopeKey.isEmpty()) {
                    PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, PlaybackPrefs.EMB_SUB_OFF);
                }
                if (this.player != null) {
                    this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(3).setTrackTypeDisabled(3, true).build());
                    this.updateSubtitleButtonUI();
                    Toast.makeText((Context)this, (int)R.string.subtitle_disabled, (int)0).show();
                }
            } else if (action == 11) {
                this.setLiveAiSubtitleEnabled(!this.liveAiSubEnabled, true);
            } else if (action == 12) {
                this.extractAndTranslateEmbeddedSubtitle(finalBestEmbStreamIdx, finalBestEmbLabel);
            } else if (action == 13) {
                this.searchAutoSubtitles();
            } else if (action == 1) {
                try {
                    this.openSubtitleLauncher.launch(new String[]{"*/*"});
                }
                catch (Exception e) {
                    Toast.makeText((Context)this, (int)R.string.subtitle_error, (int)0).show();
                }
            } else if (action == 2) {
                this.setLiveAiSubtitleEnabled(false, false);
                this.subtitleOffsetState.setUpcomingCuesListener(null);
                if (this.player != null) {
                    this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(3, true).build());
                    this.updateSubtitleButtonUI();
                    Toast.makeText((Context)this, (int)R.string.subtitle_disabled, (int)0).show();
                }
            } else if (action == 3) {
                MediaItem item;
                this.setLiveAiSubtitleEnabled(false, false);
                this.subtitleOffsetState.setUpcomingCuesListener(null);
                if (this.entryId > 0L && this.store != null) {
                    this.store.updateSubtitle(this.entryId, "", "");
                }
                SavedSubtitleStore.get((Context)this).remove(this.currentSavedSubtitleKey());
                this.currentSubtitleUri = null;
                this.currentSubtitleName = null;
                this.sidecarSubtitleUrl = null;
                this.sidecarSubtitleName = null;
                this.sidecarSubtitleMime = null;
                this.clearEmbeddedSubtitleOffset();
                this.subtitleOffsetMs = 0L;
                this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
                this.bakedExternalSubtitleOffsetMs = 0L;
                this.subtitleOffsetState.resetAll();
                if (this.player != null && (item = this.player.getCurrentMediaItem()) != null) {
                    long pos = this.player.getCurrentPosition();
                    boolean playWhenReady = this.player.getPlayWhenReady();
                    float activeSpeed = this.effectivePlaybackSpeed();
                    MediaItem newItem = item.buildUpon().setSubtitleConfigurations(Collections.emptyList()).build();
                    this.player.setMediaItem(newItem, pos);
                    this.player.setPlaybackSpeed(activeSpeed);
                    this.player.prepare();
                    this.player.setPlayWhenReady(playWhenReady);
                }
                this.updateSubtitleButtonUI();
                Toast.makeText((Context)this, (int)R.string.subtitle_removed, (int)0).show();
            } else if (action == 16) {
                this.shiftSubtitleOffset(-100L);
            } else if (action == 17) {
                this.shiftSubtitleOffset(100L);
            } else if (action == 4) {
                this.shiftSubtitleOffset(-250L);
            } else if (action == 5) {
                this.shiftSubtitleOffset(250L);
            } else if (action == 14) {
                this.shiftSubtitleOffset(-1000L);
            } else if (action == 15) {
                this.shiftSubtitleOffset(1000L);
            } else if (action == 18) {
                this.showCustomSubtitleOffsetDialog();
            } else if (action == 19) {
                this.showSubtitleFpsDriftDialog();
            } else if (action == 6) {
                this.resetSubtitleOffset();
            } else if (action == 7) {
                this.translateCurrentSubtitleWithAi();
            } else if (action == 8) {
                this.showSubtitleStyleDialog();
            }
            this.resetAutoHideControls();
        }).setNegativeButton(R.string.cancel, null).show();
    }

    // =========================================================================
    // Stremio Playback, Torrent Streaming & Unified In-Player Subtitle Sheet
    // =========================================================================

    private void parseStremioIntentExtras() {
        Intent intent = this.getIntent();
        if (intent == null) return;
        this.stremioId = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_ID));
        this.stremioType = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_TYPE));
        this.stremioTitle = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_TITLE));
        this.stremioSeason = Math.max(0, intent.getIntExtra(StremioModels.EXTRA_STREMIO_SEASON, 0));
        this.stremioEpisode = Math.max(0, intent.getIntExtra(StremioModels.EXTRA_STREMIO_EPISODE, 0));
        this.stremioVideoHash = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_VIDEO_HASH));
        this.stremioVideoSize = Math.max(0L, intent.getLongExtra(StremioModels.EXTRA_STREMIO_VIDEO_SIZE, 0L));
        this.stremioFilename = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_FILENAME));
        this.stremioInlineSubs = StremioModels.StreamItem.parseInlineSubtitlesJson(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_INLINE_SUBS));
        this.stremioInfoHash = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_INFO_HASH));
        this.stremioFileIdx = intent.getIntExtra(StremioModels.EXTRA_STREMIO_FILE_IDX, -1);
        this.stremioSources = intent.getStringArrayListExtra(StremioModels.EXTRA_STREMIO_SOURCES);
        this.stremioStreamName = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_STREAM_NAME));
        this.stremioPoster = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_POSTER));
        this.stremioBingeGroup = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_BINGE_GROUP));
        this.stremioResumeMs = intent.getLongExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, -1L);
        this.stremioNextId = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_NEXT_ID));
        this.stremioNextTitle = PlayerActivity.nonEmpty(intent.getStringExtra(StremioModels.EXTRA_STREMIO_NEXT_TITLE));
        this.stremioNextSeason = Math.max(0, intent.getIntExtra(StremioModels.EXTRA_STREMIO_NEXT_SEASON, 0));
        this.stremioNextEpisode = Math.max(0, intent.getIntExtra(StremioModels.EXTRA_STREMIO_NEXT_EPISODE, 0));
        this.stremioAddonId = null;
        this.stremioResolution = PlayerActivity.inferResolutionHint(this.stremioStreamName, this.stremioFilename);
        this.stremioTraktMarkedWatched = false;
        this.stremioNextPromptDismissed = false;
        this.stremioNextFetching = false;

        // Parse season:episode from stremioId (e.g. tt0903747:1:2) if not passed explicitly
        if (this.stremioId != null && (this.stremioSeason <= 0 || this.stremioEpisode <= 0)) {
            String[] parts = this.stremioId.split(":");
            if (parts.length >= 3) {
                try {
                    int parsedS = Integer.parseInt(parts[1].trim());
                    int parsedE = Integer.parseInt(parts[2].trim());
                    if (this.stremioSeason <= 0 && parsedS > 0) this.stremioSeason = parsedS;
                    if (this.stremioEpisode <= 0 && parsedE > 0) this.stremioEpisode = parsedE;
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private void clearStremioPlaybackContext() {
        this.stopStremioTorrentIfActive();
        this.stremioSubFetchGen.incrementAndGet();
        this.stremioSubPrefetchInFlight = false;
        this.stremioSubPrefetchCacheKey = null;
        this.stremioSubPendingListeners.clear();
        this.stremioId = null;
        this.stremioType = null;
        this.stremioTitle = null;
        this.stremioSeason = 0;
        this.stremioEpisode = 0;
        this.stremioVideoHash = null;
        this.stremioVideoSize = 0L;
        this.stremioFilename = null;
        this.stremioInlineSubs = Collections.emptyList();
        this.stremioInfoHash = null;
        this.stremioFileIdx = -1;
        this.stremioSources = null;
        this.stremioStreamName = null;
        this.stremioPoster = null;
        this.stremioBingeGroup = null;
        this.stremioAddonId = null;
        this.stremioResolution = null;
        this.stremioResumeMs = -1L;
        this.stremioNextId = null;
        this.stremioNextTitle = null;
        this.stremioNextSeason = 0;
        this.stremioNextEpisode = 0;
        this.stremioActiveStreamUrl = null;
        this.stremioTraktMarkedWatched = false;
        this.stremioNextPromptDismissed = false;
        this.stremioNextFetching = false;
        this.stremioMetaNextGen.incrementAndGet();
        this.stremioBingeFetchGen.incrementAndGet();
        this.stremioTorrentMode = false;
        this.activeStremioSubUrl = null;
        if (this.tvSubtitleStremioBadge != null) {
            this.tvSubtitleStremioBadge.setVisibility(View.GONE);
        }
        this.hideStremioNextPrompt(false);
        this.stopTorrentStatsPolling(true);
        this.updateStremioStreamsButtonVisibility();
    }

    private void startStremioTorrentStream() {
        if (this.stremioInfoHash == null || this.stremioInfoHash.isEmpty()) {
            this.showErrorPanel();
            return;
        }
        if (this.layoutErrorPanel != null) {
            this.layoutErrorPanel.setVisibility(View.GONE);
        }
        if (this.layoutTorrentLoading != null) {
            this.layoutTorrentLoading.setVisibility(View.VISIBLE);
        }
        if (this.tvTorrentTitle != null) {
            String title = PlayerActivity.nonEmpty(this.currentDisplayTitle);
            if (title == null) title = PlayerActivity.nonEmpty(this.stremioTitle);
            if (title == null) title = PlayerActivity.nonEmpty(this.stremioStreamName);
            this.tvTorrentTitle.setText(title != null ? title : this.getString(R.string.stremio_torrent_connecting));
        }
        if (this.tvTorrentStatus != null) {
            this.tvTorrentStatus.setText(R.string.stremio_torrent_connecting);
        }
        if (this.pbTorrentBuffer != null) {
            this.pbTorrentBuffer.setIndeterminate(true);
            this.pbTorrentBuffer.setProgress(0);
        }
        if (this.tvTorrentStats != null) {
            this.tvTorrentStats.setText("");
        }

        String streamingServerUrl = StremioStore.get((Context)this).getStreamingServerUrl();
        this.stremioTorrentStarted = true;
        StremioTorrentStreamer.getInstance().startStream(
                this,
                this.stremioInfoHash,
                this.stremioFileIdx,
                this.stremioSources,
                streamingServerUrl,
                new StremioTorrentStreamer.Listener() {
                    @Override
                    public void onMetadataProgress(@NonNull String statusText, int peers) {
                        if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()
                                || !PlayerActivity.this.stremioTorrentStarted) {
                            return;
                        }
                        if (PlayerActivity.this.tvTorrentStatus != null) {
                            PlayerActivity.this.tvTorrentStatus.setText(
                                    !statusText.isEmpty() ? statusText
                                            : PlayerActivity.this.getString(R.string.stremio_torrent_metadata));
                        }
                        if (PlayerActivity.this.pbTorrentBuffer != null) {
                            PlayerActivity.this.pbTorrentBuffer.setIndeterminate(true);
                        }
                        if (PlayerActivity.this.tvTorrentStats != null) {
                            PlayerActivity.this.tvTorrentStats.setText(
                                    peers > 0 ? PlayerActivity.this.getString(R.string.stremio_torrent_peers, peers) : "");
                        }
                    }

                    @Override
                    public void onBuffering(int percent, int peers, long downloadRateBps, @NonNull String statusText) {
                        if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()
                                || !PlayerActivity.this.stremioTorrentStarted) {
                            return;
                        }
                        if (PlayerActivity.this.tvTorrentStatus != null) {
                            PlayerActivity.this.tvTorrentStatus.setText(
                                    !statusText.isEmpty() ? statusText
                                            : PlayerActivity.this.getString(R.string.stremio_torrent_buffering));
                        }
                        int clamped = Math.max(0, Math.min(100, percent));
                        if (PlayerActivity.this.pbTorrentBuffer != null) {
                            PlayerActivity.this.pbTorrentBuffer.setIndeterminate(clamped <= 0);
                            PlayerActivity.this.pbTorrentBuffer.setProgress(clamped);
                        }
                        if (PlayerActivity.this.tvTorrentStats != null) {
                            StringBuilder sb = new StringBuilder();
                            sb.append(PlayerActivity.this.getString(R.string.stremio_torrent_peers, peers));
                            if (downloadRateBps > 0L) {
                                sb.append(" · ").append(StremioTorrentStreamer.formatSpeed(downloadRateBps));
                            }
                            if (clamped > 0) {
                                sb.append(" · ").append(clamped).append('%');
                            }
                            PlayerActivity.this.tvTorrentStats.setText(sb.toString());
                        }
                    }

                    @Override
                    public void onStreamReady(@NonNull String localHttpUrl,
                                              @NonNull String fileName,
                                              long fileSize,
                                              @Nullable String subtitleSidecarPath) {
                        if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()
                                || !PlayerActivity.this.stremioTorrentStarted) {
                            return;
                        }
                        if (PlayerActivity.this.layoutTorrentLoading != null) {
                            PlayerActivity.this.layoutTorrentLoading.setVisibility(View.GONE);
                        }
                        PlayerActivity.this.currentUrl = localHttpUrl;
                        boolean metadataEnriched = false;
                        if (!fileName.trim().isEmpty()) {
                            PlayerActivity.this.stremioFilename = fileName.trim();
                            metadataEnriched = true;
                        }
                        if (fileSize > 0L) {
                            PlayerActivity.this.stremioVideoSize = fileSize;
                            PlayerActivity.this.lastKnownSize = fileSize;
                            metadataEnriched = true;
                        }
                        if (subtitleSidecarPath != null && !subtitleSidecarPath.trim().isEmpty()
                                && (PlayerActivity.this.sidecarSubtitleUrl == null
                                || PlayerActivity.this.sidecarSubtitleUrl.isEmpty())) {
                            File sidecarFile = new File(subtitleSidecarPath.trim());
                            if (sidecarFile.exists() && sidecarFile.length() > 0L) {
                                PlayerActivity.this.sidecarSubtitleUrl = Uri.fromFile(sidecarFile).toString();
                                PlayerActivity.this.sidecarSubtitleName = sidecarFile.getName();
                                PlayerActivity.this.sidecarSubtitleMime =
                                        PlayerExtrasHelper.inferSubtitleMimeType(sidecarFile.getName());
                            }
                        }

                        if (PlayerActivity.this.player == null) {
                            long initSeek = PlayerActivity.this.pendingTorrentSeekPos;
                            PlayerActivity.this.pendingTorrentSeekPos = -1L;
                            PlayerActivity.this.initPlayer(localHttpUrl, initSeek);
                            PlayerActivity.this.checkAndApplyRememberedSubtitle(PlayerActivity.this.entryId);
                            if (PlayerActivity.this.currentSubtitleUri == null
                                    && PlayerActivity.this.sidecarSubtitleUrl != null
                                    && !PlayerActivity.this.sidecarSubtitleUrl.isEmpty()) {
                                PlayerActivity.this.currentSubtitleName = PlayerActivity.this.sidecarSubtitleName != null
                                        ? PlayerActivity.this.sidecarSubtitleName : T.tr("ترجمة خارجية", "External subtitle");
                                PlayerActivity.this.bakedExternalSubtitleOffsetMs = 0L;
                                PlayerActivity.this.subtitleOffsetMs = PlayerActivity.this.loadSavedSubtitleOffset();
                                PlayerActivity.this.subtitleScaleFactor = PlayerActivity.this.loadSavedSubtitleScaleFactor();
                                PlayerActivity.this.syncExternalSubtitleLiveOffset();
                                PlayerActivity.this.updateSubtitleButtonUI();
                            }
                        } else {
                            MediaItem mediaItem = PlayerActivity.this.buildMediaItemWithSidecar(localHttpUrl);
                            long switchSeek = PlayerActivity.this.pendingTorrentSeekPos;
                            PlayerActivity.this.pendingTorrentSeekPos = -1L;
                            if (switchSeek > 0L) {
                                PlayerActivity.this.player.setMediaItem(mediaItem, switchSeek);
                            } else {
                                PlayerActivity.this.player.setMediaItem(mediaItem);
                            }
                            PlayerActivity.this.player.setPlaybackSpeed(PlayerActivity.this.effectivePlaybackSpeed());
                            PlayerActivity.this.player.prepare();
                            PlayerActivity.this.player.play();
                        }
                        PlayerActivity.this.updateDownloadButtonVisibility();
                        PlayerActivity.this.startTorrentStatsPolling();

                        // Refresh subtitle addon query with resolved torrent filename/size for exact matches
                        if (metadataEnriched && StremioStore.get((Context)PlayerActivity.this).isAutoFetchSubsEnabled()) {
                            PlayerActivity.this.startStremioSubtitleFetch(true, null, null);
                        }
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                            return;
                        }
                        if (PlayerActivity.this.layoutTorrentLoading != null) {
                            PlayerActivity.this.layoutTorrentLoading.setVisibility(View.GONE);
                        }
                        if (PlayerActivity.this.tvErrorMessage != null) {
                            PlayerActivity.this.tvErrorMessage.setText(
                                    PlayerActivity.this.getString(R.string.stremio_torrent_error_title, message));
                        }
                        if (PlayerActivity.this.layoutErrorPanel != null) {
                            PlayerActivity.this.layoutErrorPanel.setVisibility(View.VISIBLE);
                        }
                        PlayerActivity.this.showControls();
                    }
                });
    }

    private void stopStremioTorrentIfActive() {
        this.stopTorrentStatsPolling(true);
        if (this.stremioTorrentStarted) {
            this.stremioTorrentStarted = false;
            try {
                StremioTorrentStreamer.getInstance().stop();
            } catch (Throwable ignored) {
            }
        }
        if (this.layoutTorrentLoading != null) {
            this.layoutTorrentLoading.setVisibility(View.GONE);
        }
    }

    // =========================================================================
    // v7.21.0: Stremio Stream Switcher, Torrent Stats Pill, Continue Watching,
    // Trakt Watched & Binge Auto-Next (Pure Helpers + Runtime Integration)
    // =========================================================================

    public static final long STREMIO_CONTINUE_MIN_DURATION_MS = 30_000L;
    public static final long STREMIO_BINGE_PROMPT_WINDOW_MS = 45_000L;
    public static final double TRAKT_WATCHED_THRESHOLD = 0.80;

    @NonNull
    public static String formatTorrentStatsPill(@Nullable StremioTorrentStreamer.StreamStats stats) {
        if (stats == null || !stats.active || stats.usingExternalServer) {
            return "";
        }
        int peers = Math.max(0, stats.peers);
        int pct = Math.max(0, Math.min(100,
                stats.totalProgressPercent > 0 ? stats.totalProgressPercent : stats.bufferPercent));
        StringBuilder sb = new StringBuilder();
        sb.append("\uD83E\uDDF2 ").append(peers).append(" Peers");
        if (stats.downloadRateBps > 0L) {
            sb.append(" \u00b7 ").append(StremioTorrentStreamer.formatSpeed(stats.downloadRateBps));
        }
        sb.append(" \u00b7 ").append(pct).append('%');
        return sb.toString();
    }

    public static boolean shouldSaveStremioContinueWatching(@Nullable String stremioId,
                                                            long posMs,
                                                            long durMs) {
        return stremioId != null && !stremioId.trim().isEmpty()
                && durMs > STREMIO_CONTINUE_MIN_DURATION_MS
                && posMs > 0L;
    }

    public static boolean shouldMarkTraktWatched(@Nullable String stremioId,
                                                 long posMs,
                                                 long durMs,
                                                 boolean alreadyMarked) {
        if (alreadyMarked || stremioId == null || stremioId.trim().isEmpty()) {
            return false;
        }
        if (durMs <= STREMIO_CONTINUE_MIN_DURATION_MS || posMs <= 0L) {
            return false;
        }
        return posMs >= Math.round((double) durMs * TRAKT_WATCHED_THRESHOLD);
    }

    public static boolean shouldShowStremioBingePrompt(boolean hasNextEpisode,
                                                       boolean dismissed,
                                                       boolean isLive,
                                                       long posMs,
                                                       long durMs,
                                                       boolean playbackEnded) {
        if (!hasNextEpisode || dismissed || isLive) {
            return false;
        }
        if (playbackEnded) {
            return true;
        }
        if (durMs <= STREMIO_BINGE_PROMPT_WINDOW_MS + 15_000L || posMs < 0L) {
            return false;
        }
        long remainingMs = durMs - posMs;
        return remainingMs >= 0L && remainingMs <= STREMIO_BINGE_PROMPT_WINDOW_MS;
    }

    @NonNull
    public static String formatStremioEpisodeCode(int season, int episode) {
        if (season >= 0 && episode > 0) {
            return String.format(Locale.US, "S%02dE%02d", season, episode);
        }
        if (episode > 0) {
            return "E" + episode;
        }
        return "";
    }

    @NonNull
    public static String extractBaseImdbId(@Nullable String stremioId) {
        return StremioModels.parseContentId(stremioId).baseId;
    }

    public static boolean isStremioDirectDownloadable(@Nullable String currentUrl) {
        if (currentUrl == null) return false;
        String trimmed = currentUrl.trim();
        if (trimmed.isEmpty()) return false;
        boolean isHttp = trimmed.regionMatches(true, 0, "http://", 0, 7)
                || trimmed.regionMatches(true, 0, "https://", 0, 8);
        return isHttp && !StremioClient.isLoopbackUrl(trimmed);
    }

    @Nullable
    private static String inferResolutionHint(@Nullable String streamName, @Nullable String filename) {
        String combined = ((streamName != null ? streamName : "") + " " + (filename != null ? filename : ""))
                .toLowerCase(Locale.ROOT);
        if (combined.contains("2160p") || combined.contains("4k") || combined.contains("uhd")) return "4k";
        if (combined.contains("1080p") || combined.contains("fhd")) return "1080p";
        if (combined.contains("720p")) return "720p";
        if (combined.contains("480p")) return "480p";
        return null;
    }

    @NonNull
    private String effectiveStremioType() {
        if (this.stremioType != null && !this.stremioType.trim().isEmpty()) {
            return this.stremioType.trim().toLowerCase(Locale.ROOT);
        }
        return (this.effectiveCurrentSeason() > 0 || this.effectiveCurrentEpisode() > 0
                || (this.stremioId != null && this.stremioId.contains(":"))) ? "series" : "movie";
    }

    private boolean isStremioSeriesEpisode() {
        return this.stremioId != null && !this.stremioId.isEmpty()
                && "series".equalsIgnoreCase(this.effectiveStremioType())
                && this.effectiveCurrentEpisode() > 0;
    }

    @NonNull
    private String effectiveHistoryUrl(@Nullable String rawUrl) {
        String url = rawUrl != null ? rawUrl.trim() : "";
        if (this.stremioId != null && !this.stremioId.isEmpty()
                && (url.isEmpty() || StremioClient.isLoopbackUrl(url))) {
            return "stremio:" + this.effectiveStremioType() + ":" + this.stremioId;
        }
        return url;
    }

    private void updateStremioStreamsButtonVisibility() {
        if (this.btnStremioStreams == null) return;
        boolean show = this.stremioId != null && !this.stremioId.trim().isEmpty();
        this.btnStremioStreams.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void startTorrentStatsPolling() {
        this.torrentStatsHandler.removeCallbacks(this.torrentStatsTask);
        if (this.updateTorrentStatsPill()) {
            this.torrentStatsHandler.postDelayed(this.torrentStatsTask, 2000L);
        }
    }

    private void stopTorrentStatsPolling(boolean hidePill) {
        this.torrentStatsHandler.removeCallbacks(this.torrentStatsTask);
        if (hidePill && this.tvTorrentStatsPill != null) {
            this.tvTorrentStatsPill.setVisibility(View.GONE);
        }
    }

    private boolean updateTorrentStatsPill() {
        if (this.tvTorrentStatsPill == null) {
            return false;
        }
        if (!this.stremioTorrentStarted) {
            this.tvTorrentStatsPill.setVisibility(View.GONE);
            return false;
        }
        StremioTorrentStreamer.StreamStats stats = StremioTorrentStreamer.getInstance().getCurrentStats();
        String label = formatTorrentStatsPill(stats);
        if (label.isEmpty()) {
            this.tvTorrentStatsPill.setVisibility(View.GONE);
            return false;
        }
        this.tvTorrentStatsPill.setText(label);
        this.tvTorrentStatsPill.setVisibility(View.VISIBLE);
        return true;
    }

    private void showStremioStreamSwitchSheet() {
        if (this.isFinishing() || this.isDestroyed() || this.stremioId == null || this.stremioId.isEmpty()) {
            return;
        }
        if (this.activeStremioStreamSheet != null && this.activeStremioStreamSheet.isShowing()) {
            return;
        }
        final String targetType = this.effectiveStremioType();
        final String targetId = this.stremioId;
        final String headerSub = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                ? this.currentDisplayTitle
                : (this.stremioTitle != null ? this.stremioTitle : "");

        this.activeStremioStreamSheet = new StremioStreamSwitchSheet(new StremioStreamSwitchSheet.Host() {
            @Override
            public boolean isHostAlive() {
                return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
            }

            @NonNull
            @Override
            public android.app.Activity hostActivity() {
                return PlayerActivity.this;
            }

            @NonNull
            @Override
            public String targetType() {
                return targetType;
            }

            @NonNull
            @Override
            public String targetId() {
                return targetId;
            }

            @NonNull
            @Override
            public String headerSubtitle() {
                return headerSub;
            }

            @Nullable
            @Override
            public String activeStreamUrl() {
                return PlayerActivity.this.stremioActiveStreamUrl != null
                        ? PlayerActivity.this.stremioActiveStreamUrl
                        : PlayerActivity.this.currentUrl;
            }

            @Nullable
            @Override
            public String activeInfoHash() {
                return PlayerActivity.this.stremioInfoHash;
            }

            @Override
            public int activeFileIdx() {
                return PlayerActivity.this.stremioFileIdx;
            }

            @Nullable
            @Override
            public String activeStreamName() {
                return PlayerActivity.this.stremioStreamName;
            }

            @Override
            public void onStreamSelected(@NonNull StremioModels.StreamItem stream) {
                long resumePos = PlayerActivity.this.player != null
                        ? Math.max(0L, PlayerActivity.this.player.getCurrentPosition())
                        : Math.max(0L, PlayerActivity.this.pendingTorrentSeekPos);
                PlayerActivity.this.switchStremioStreamLive(stream, resumePos, false);
            }

            @Override
            public void onSheetDismissed() {
                PlayerActivity.this.activeStremioStreamSheet = null;
                PlayerActivity.this.applyFullscreen();
                PlayerActivity.this.resetAutoHideControls();
            }
        });
        this.activeStremioStreamSheet.show();
    }

    private void showStremioStreamSwitchSheetForNextEpisode(@NonNull String nextId,
                                                            @Nullable String nextTitle,
                                                            int nextSeason,
                                                            int nextEpisode,
                                                            @Nullable List<StremioModels.StreamItem> preloaded) {
        if (this.isFinishing() || this.isDestroyed()) return;
        if (this.activeStremioStreamSheet != null) {
            this.activeStremioStreamSheet.dismiss();
            this.activeStremioStreamSheet = null;
        }
        String code = formatStremioEpisodeCode(nextSeason, nextEpisode);
        String baseTitle = this.stremioTitle != null && !this.stremioTitle.isEmpty() ? this.stremioTitle : "";
        StringBuilder sub = new StringBuilder(baseTitle);
        if (!code.isEmpty()) {
            if (sub.length() > 0) sub.append(" \u00b7 ");
            sub.append(code);
        }
        if (nextTitle != null && !nextTitle.trim().isEmpty()) {
            if (sub.length() > 0) sub.append(" \u2014 ");
            sub.append(nextTitle.trim());
        }
        final String headerSub = sub.toString();

        this.activeStremioStreamSheet = new StremioStreamSwitchSheet(new StremioStreamSwitchSheet.Host() {
            @Override
            public boolean isHostAlive() {
                return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
            }

            @NonNull
            @Override
            public android.app.Activity hostActivity() {
                return PlayerActivity.this;
            }

            @NonNull
            @Override
            public String targetType() {
                return "series";
            }

            @NonNull
            @Override
            public String targetId() {
                return nextId;
            }

            @NonNull
            @Override
            public String headerSubtitle() {
                return headerSub;
            }

            @Nullable
            @Override
            public String activeStreamUrl() {
                return null;
            }

            @Nullable
            @Override
            public String activeInfoHash() {
                return null;
            }

            @Override
            public int activeFileIdx() {
                return -1;
            }

            @Nullable
            @Override
            public String activeStreamName() {
                return null;
            }

            @Override
            public void onStreamSelected(@NonNull StremioModels.StreamItem stream) {
                PlayerActivity.this.transitionToStremioNextEpisode(
                        nextId, nextTitle, nextSeason, nextEpisode, stream);
            }

            @Override
            public void onSheetDismissed() {
                PlayerActivity.this.activeStremioStreamSheet = null;
                PlayerActivity.this.applyFullscreen();
                PlayerActivity.this.resetAutoHideControls();
            }
        }, preloaded);
        this.activeStremioStreamSheet.show();
    }

    private void switchStremioStreamLive(@NonNull StremioModels.StreamItem stream,
                                         long resumePositionMs,
                                         boolean isEpisodeTransition) {
        if (this.isFinishing() || this.isDestroyed()) return;

        // 1. External-only URL
        if (stream.isExternalOnly()) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl)));
            } catch (Throwable t) {
                Toast.makeText((Context) this, R.string.play_error, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        // 2. Pure torrent check when P2P disabled and no external streaming server
        if (!stream.isDirectPlayable() && !stream.isYoutube() && stream.isTorrent()) {
            StremioStore stStore = StremioStore.get((Context) this);
            if (!stStore.isP2pEnabled() && stStore.getStreamingServerUrl().isEmpty()) {
                Toast.makeText((Context) this, R.string.stremio_torrent_disabled_toast, Toast.LENGTH_LONG).show();
                return;
            }
        }

        long targetResumeMs = isEpisodeTransition ? 0L : Math.max(0L, resumePositionMs);

        // Stop previous torrent session cleanly before switching
        this.stopStremioTorrentIfActive();

        // Update Stremio stream metadata & HTTP headers
        this.stremioFilename = PlayerActivity.nonEmpty(stream.filename);
        this.stremioVideoHash = PlayerActivity.nonEmpty(stream.videoHash);
        this.stremioVideoSize = Math.max(0L, stream.videoSize);
        this.stremioBingeGroup = PlayerActivity.nonEmpty(stream.bingeGroup);
        this.stremioAddonId = PlayerActivity.nonEmpty(stream.addonId);
        this.stremioResolution = PlayerActivity.nonEmpty(stream.extractResolution());
        this.stremioStreamName = PlayerActivity.nonEmpty(stream.displayTitle());
        this.stremioInlineSubs = stream.inlineSubtitles != null && !stream.inlineSubtitles.isEmpty()
                ? new ArrayList<>(stream.inlineSubtitles)
                : Collections.emptyList();
        this.customHttpHeaders = stream.requestHeaders != null && !stream.requestHeaders.isEmpty()
                ? new LinkedHashMap<>(stream.requestHeaders)
                : Collections.emptyMap();
        if (this.playerHttpDataSourceFactory != null) {
            this.playerHttpDataSourceFactory.setDefaultRequestProperties(this.customHttpHeaders);
            this.applyHttpFactoryUserAgent(stream.url, this.customHttpHeaders);
        }

        this.invalidateStremioSubtitleCacheForSwitch(isEpisodeTransition);

        if (stream.isDirectPlayable()) {
            this.stremioTorrentMode = false;
            this.stremioInfoHash = null;
            this.stremioFileIdx = -1;
            this.stremioSources = null;
            this.stremioActiveStreamUrl = stream.url;
            this.currentUrl = stream.url;
            this.directRetryAttempted = false;
            this.updateDownloadButtonVisibility();
            this.playUrlLivePreservingPosition(stream.url, targetResumeMs);
        } else if (stream.isYoutube()) {
            String ytUrl = "https://www.youtube.com/watch?v=" + stream.ytId;
            this.stremioTorrentMode = false;
            this.stremioInfoHash = null;
            this.stremioFileIdx = -1;
            this.stremioSources = null;
            this.stremioActiveStreamUrl = ytUrl;
            this.currentUrl = ytUrl;
            this.directRetryAttempted = false;
            this.updateDownloadButtonVisibility();
            this.playUrlLivePreservingPosition(ytUrl, targetResumeMs);
        } else if (stream.isTorrent()) {
            this.stremioTorrentMode = true;
            this.stremioInfoHash = stream.infoHash;
            this.stremioFileIdx = stream.fileIdx;
            this.stremioSources = new ArrayList<>(stream.sources);
            this.stremioActiveStreamUrl = null;
            this.currentUrl = null;
            this.pendingTorrentSeekPos = targetResumeMs;
            if (this.player != null) {
                this.player.pause();
            }
            this.updateDownloadButtonVisibility();
            this.startStremioTorrentStream();
        } else {
            Toast.makeText((Context) this, R.string.play_error, Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText((Context) this,
                this.getString(R.string.stremio_stream_switched_toast, stream.displayTitle()),
                Toast.LENGTH_SHORT).show();
    }

    private void playUrlLivePreservingPosition(@NonNull String url, long resumePositionMs) {
        if (this.layoutErrorPanel != null) {
            this.layoutErrorPanel.setVisibility(View.GONE);
        }
        if (this.player == null) {
            this.initPlayer(url, resumePositionMs);
            return;
        }
        float activeSpeed = this.effectivePlaybackSpeed();
        this.audioPrefApplied = false;
        this.embeddedSubPrefApplied = false;
        MediaItem mediaItem = this.buildMediaItemWithSidecar(url);
        if (resumePositionMs > 0L) {
            this.player.setMediaItem(mediaItem, resumePositionMs);
        } else {
            this.player.setMediaItem(mediaItem);
        }
        this.player.setPlaybackSpeed(activeSpeed);
        if (this.subtitleOffsetIsEmbedded) {
            this.subtitleOffsetState.setOffsetMs(this.subtitleOffsetMs);
            this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
        } else {
            this.syncExternalSubtitleLiveOffset();
        }
        this.player.prepare();
        this.player.play();
    }

    private void invalidateStremioSubtitleCacheForSwitch(boolean clearActiveSubtitle) {
        this.stremioSubFetchGen.incrementAndGet();
        this.stremioSubPrefetchInFlight = false;
        this.stremioSubPrefetchCacheKey = null;
        this.stremioSubPendingListeners.clear();
        if (clearActiveSubtitle) {
            this.stremioSubSessionCache.clear();
            this.currentSubtitleUri = null;
            this.currentSubtitleName = null;
            this.sidecarSubtitleUrl = null;
            this.sidecarSubtitleName = null;
            this.sidecarSubtitleMime = null;
            this.activeStremioSubUrl = null;
            this.subtitleOffsetMs = 0L;
            this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            this.bakedExternalSubtitleOffsetMs = 0L;
            this.clearEmbeddedSubtitleOffset();
            this.resetSubtitleSyncEpisodeState();
            this.updateSubtitleButtonUI();
        } else {
            String key = this.currentStremioSubCacheKey();
            if (!key.isEmpty()) {
                this.stremioSubSessionCache.remove(key);
            }
        }
        if (this.tvSubtitleStremioBadge != null) {
            this.tvSubtitleStremioBadge.setVisibility(View.GONE);
        }
        this.maybePrefetchStremioSubtitlesInBackground();
    }

    private void saveStremioContinueWatchingAndTrakt() {
        if (this.player == null || this.isCurrentStreamLive()) return;
        this.saveStremioContinueWatchingAndTrakt(this.player.getCurrentPosition(), this.player.getDuration());
    }

    private void saveStremioContinueWatchingAndTrakt(long posMs, long durMs) {
        if (this.stremioId == null || this.stremioId.trim().isEmpty()) {
            return;
        }
        if (shouldSaveStremioContinueWatching(this.stremioId, posMs, durMs)) {
            try {
                String imdbId = extractBaseImdbId(this.stremioId);
                String type = this.effectiveStremioType();
                String title = PlayerActivity.nonEmpty(this.stremioTitle);
                if (title == null) title = PlayerActivity.nonEmpty(this.currentDisplayTitle);
                if (title == null) title = imdbId;
                StremioModels.ContinueWatchingItem cw = new StremioModels.ContinueWatchingItem(
                        this.stremioId,
                        imdbId,
                        type,
                        title,
                        this.stremioPoster,
                        this.effectiveCurrentSeason(),
                        this.effectiveCurrentEpisode(),
                        posMs,
                        durMs,
                        this.stremioBingeGroup,
                        this.stremioStreamName,
                        System.currentTimeMillis()
                );
                StremioStore.get((Context) this).upsertContinueWatching(cw);
            } catch (Throwable ignored) {
            }
        }

        if (shouldMarkTraktWatched(this.stremioId, posMs, durMs, this.stremioTraktMarkedWatched)) {
            final Context appCtx = this.getApplicationContext();
            try {
                if (TraktClient.get(appCtx).isConnected()) {
                    this.stremioTraktMarkedWatched = true;
                    final String tType = this.effectiveStremioType();
                    final String tImdb = extractBaseImdbId(this.stremioId);
                    final int tSeason = this.effectiveCurrentSeason();
                    final int tEpisode = this.effectiveCurrentEpisode();
                    STREMIO_SUB_EXECUTOR.execute(() -> {
                        try {
                            TraktClient.get(appCtx).markWatched(tType, tImdb, tSeason, tEpisode);
                        } catch (Throwable ignored) {
                        }
                    });
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean hasStremioNextEpisode() {
        return this.stremioId != null && !this.stremioId.isEmpty()
                && this.stremioNextId != null && !this.stremioNextId.isEmpty();
    }

    private void maybeResolveNextStremioEpisodeInBackground() {
        if (!this.isStremioSeriesEpisode() || this.hasStremioNextEpisode()) {
            return;
        }
        final String baseImdb = extractBaseImdbId(this.stremioId);
        final int curSeason = this.effectiveCurrentSeason();
        final int curEpisode = this.effectiveCurrentEpisode();
        if (baseImdb.isEmpty() || curEpisode <= 0) {
            return;
        }
        final int gen = this.stremioMetaNextGen.incrementAndGet();
        final Context appCtx = this.getApplicationContext();
        STREMIO_SUB_EXECUTOR.execute(() -> {
            try {
                List<StremioModels.AddonManifest> addons = StremioStore.get(appCtx).getEnabledAddons();
                StremioModels.MetaDetail meta = StremioClient.fetchMeta(addons, "series", baseImdb);
                StremioModels.VideoEpisode nextEp = StremioClient.findNextEpisode(meta, curSeason, curEpisode);
                if (nextEp == null) return;
                final String resolvedId = !nextEp.id.isEmpty()
                        ? nextEp.id
                        : (baseImdb + ":" + nextEp.season + ":" + nextEp.episode);
                final String resolvedTitle = PlayerActivity.nonEmpty(nextEp.title);
                final int resolvedS = nextEp.season;
                final int resolvedE = nextEp.episode;
                this.runOnUiThread(() -> {
                    if (gen != this.stremioMetaNextGen.get() || this.isFinishing() || this.isDestroyed()) {
                        return;
                    }
                    if (!this.hasStremioNextEpisode()) {
                        this.stremioNextId = resolvedId;
                        this.stremioNextTitle = resolvedTitle;
                        this.stremioNextSeason = resolvedS;
                        this.stremioNextEpisode = resolvedE;
                        this.updateNavigationCandidates();
                    }
                });
            } catch (Throwable ignored) {
            }
        });
    }

    private void checkStremioBingePrompt(boolean playbackEnded) {
        if (this.isFinishing() || this.isDestroyed() || this.layoutStremioNextPrompt == null) {
            return;
        }
        long pos = this.player != null ? this.player.getCurrentPosition() : 0L;
        long dur = this.player != null ? this.player.getDuration() : 0L;
        boolean show = shouldShowStremioBingePrompt(
                this.hasStremioNextEpisode(),
                this.stremioNextPromptDismissed,
                this.isCurrentStreamLive(),
                pos,
                dur,
                playbackEnded);
        if (show) {
            if (this.layoutStremioNextPrompt.getVisibility() != View.VISIBLE) {
                this.showStremioNextPrompt();
            }
        } else if (!this.stremioNextFetching && this.layoutStremioNextPrompt.getVisibility() == View.VISIBLE) {
            this.hideStremioNextPrompt(false);
        }
    }

    private void showStremioNextPrompt() {
        if (this.layoutStremioNextPrompt == null || !this.hasStremioNextEpisode()) return;
        String code = formatStremioEpisodeCode(this.stremioNextSeason, this.stremioNextEpisode);
        String badge = !code.isEmpty() ? code : (this.stremioNextTitle != null ? this.stremioNextTitle : "");
        if (this.tvStremioNextLabel != null) {
            this.tvStremioNextLabel.setText(this.getString(R.string.stremio_binge_next_prefix, badge));
        }
        if (this.tvStremioNextSubtitle != null) {
            if (this.stremioNextTitle != null && !this.stremioNextTitle.isEmpty()
                    && !this.stremioNextTitle.equals(badge)) {
                this.tvStremioNextSubtitle.setText(this.stremioNextTitle);
                this.tvStremioNextSubtitle.setVisibility(View.VISIBLE);
            } else {
                this.tvStremioNextSubtitle.setVisibility(View.GONE);
            }
        }
        if (this.pbStremioNextLoading != null) {
            this.pbStremioNextLoading.setVisibility(this.stremioNextFetching ? View.VISIBLE : View.GONE);
        }
        float slideOffset = 40.0f * this.getResources().getDisplayMetrics().density;
        this.layoutStremioNextPrompt.animate().cancel();
        this.layoutStremioNextPrompt.setTranslationX(-slideOffset);
        this.layoutStremioNextPrompt.setAlpha(0.0f);
        this.layoutStremioNextPrompt.setVisibility(View.VISIBLE);
        this.layoutStremioNextPrompt.animate().translationX(0.0f).alpha(1.0f).setDuration(250L).start();
    }

    private void hideStremioNextPrompt(boolean markDismissed) {
        if (markDismissed) {
            this.stremioNextPromptDismissed = true;
            this.stremioNextFetching = false;
            this.stremioBingeFetchGen.incrementAndGet();
        }
        if (this.pbStremioNextLoading != null) {
            this.pbStremioNextLoading.setVisibility(View.GONE);
        }
        if (this.layoutStremioNextPrompt != null) {
            this.layoutStremioNextPrompt.animate().cancel();
            this.layoutStremioNextPrompt.setAlpha(1.0f);
            this.layoutStremioNextPrompt.setTranslationX(0.0f);
            this.layoutStremioNextPrompt.setVisibility(View.GONE);
        }
    }

    private void triggerStremioBingeNextEpisode() {
        if (this.stremioNextFetching || !this.hasStremioNextEpisode()
                || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        final String nextId = this.stremioNextId;
        final String nextTitle = this.stremioNextTitle;
        final int nextSeason = this.stremioNextSeason;
        final int nextEpisode = this.stremioNextEpisode;
        final String prefBinge = this.stremioBingeGroup;
        final String prefAddon = this.stremioAddonId;
        final String prefRes = this.stremioResolution;
        if (nextId == null || nextId.isEmpty()) return;

        this.stremioNextFetching = true;
        if (this.pbStremioNextLoading != null) {
            this.pbStremioNextLoading.setVisibility(View.VISIBLE);
        }
        if (this.tvStremioNextLabel != null) {
            this.tvStremioNextLabel.setText(R.string.stremio_binge_loading_streams);
        }
        if (this.layoutStremioNextPrompt != null && this.layoutStremioNextPrompt.getVisibility() != View.VISIBLE) {
            this.layoutStremioNextPrompt.setVisibility(View.VISIBLE);
        }

        final int gen = this.stremioBingeFetchGen.incrementAndGet();
        final Context appCtx = this.getApplicationContext();
        STREMIO_SUB_EXECUTOR.execute(() -> {
            List<StremioModels.StreamItem> streams;
            try {
                List<StremioModels.AddonManifest> addons = StremioStore.get(appCtx).getEnabledAddons();
                streams = StremioClient.fetchStreamsFromAddons(addons, "series", nextId, null);
            } catch (Throwable ignored) {
                streams = Collections.emptyList();
            }
            StremioModels.StreamItem picked = StremioClient.pickBingeStream(
                    streams, prefBinge, prefAddon, prefRes);

            // If pure torrent picked while P2P disabled and no streaming server, fall back to picker sheet
            if (picked != null && !picked.isDirectPlayable() && !picked.isYoutube() && picked.isTorrent()) {
                StremioStore stStore = StremioStore.get(appCtx);
                if (!stStore.isP2pEnabled() && stStore.getStreamingServerUrl().isEmpty()) {
                    picked = null;
                }
            }

            final List<StremioModels.StreamItem> finalStreams = streams;
            final StremioModels.StreamItem finalPicked = picked;
            this.runOnUiThread(() -> {
                if (gen != this.stremioBingeFetchGen.get() || this.isFinishing() || this.isDestroyed()) {
                    return;
                }
                this.stremioNextFetching = false;
                if (finalPicked != null) {
                    this.transitionToStremioNextEpisode(nextId, nextTitle, nextSeason, nextEpisode, finalPicked);
                } else {
                    this.hideStremioNextPrompt(false);
                    if (finalStreams.isEmpty()) {
                        Toast.makeText((Context) this, R.string.stremio_binge_no_streams, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText((Context) this, R.string.stremio_binge_pick_stream, Toast.LENGTH_SHORT).show();
                    }
                    this.showStremioStreamSwitchSheetForNextEpisode(
                            nextId, nextTitle, nextSeason, nextEpisode, finalStreams);
                }
            });
        });
    }

    private void transitionToStremioNextEpisode(@NonNull String nextId,
                                                @Nullable String nextTitle,
                                                int nextSeason,
                                                int nextEpisode,
                                                @NonNull StremioModels.StreamItem chosenStream) {
        this.savePosition();
        this.hideStremioNextPrompt(false);
        this.resetPlayerProSessionToggles();
        this.stremioNextPromptDismissed = false;
        this.stremioTraktMarkedWatched = false;
        this.watchedSynced = false;
        this.stremioMetaNextGen.incrementAndGet();

        this.stremioId = nextId;
        this.stremioType = "series";
        this.stremioSeason = Math.max(0, nextSeason);
        this.stremioEpisode = Math.max(0, nextEpisode);
        this.syncSeason = nextSeason > 0 ? String.valueOf(nextSeason) : null;
        this.syncEp = nextEpisode > 0 ? String.valueOf(nextEpisode) : null;
        this.posKey = "stremio:series:" + nextId;

        this.stremioNextId = null;
        this.stremioNextTitle = null;
        this.stremioNextSeason = 0;
        this.stremioNextEpisode = 0;

        String baseTitle = this.stremioTitle != null && !this.stremioTitle.isEmpty()
                ? this.stremioTitle
                : (this.syncSeries != null ? this.syncSeries : "");
        String code = formatStremioEpisodeCode(nextSeason, nextEpisode);
        StringBuilder titleSb = new StringBuilder(baseTitle);
        if (!code.isEmpty()) {
            if (titleSb.length() > 0) titleSb.append(" \u00b7 ");
            titleSb.append(code);
        }
        if (nextTitle != null && !nextTitle.trim().isEmpty()
                && !nextTitle.trim().equalsIgnoreCase(baseTitle)) {
            if (titleSb.length() > 0) titleSb.append(" \u2014 ");
            titleSb.append(nextTitle.trim());
        }
        String newDisplayTitle = titleSb.toString();
        this.deriveEpisodeIdentity(newDisplayTitle, chosenStream.url, this.stremioTitle,
                this.syncEp, this.syncSeason, this.posKey);
        this.applyToolbarHeader(newDisplayTitle, chosenStream.url);
        this.updateStremioStreamsButtonVisibility();
        this.updateNavigationCandidates();

        this.switchStremioStreamLive(chosenStream, 0L, true);
        this.updateBookmarkButtonTint();
        this.maybeResolveNextStremioEpisodeInBackground();
    }

    @NonNull
    private String currentStremioSubCacheKey() {
        String title = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                ? this.currentDisplayTitle
                : (this.stremioTitle != null ? this.stremioTitle : "");
        int season = this.effectiveCurrentSeason();
        int episode = this.effectiveCurrentEpisode();
        return StremioSubtitleSheet.computeSessionCacheKey(
                this.stremioId, this.currentUrl, title, season, episode);
    }

    private int effectiveCurrentSeason() {
        if (this.stremioSeason > 0) return this.stremioSeason;
        if (this.currentEpisodeDisplay != null && this.currentEpisodeDisplay.seasonNum > 0) {
            return this.currentEpisodeDisplay.seasonNum;
        }
        return Math.max(0, EpisodeTitleHelper.parsePositiveInt(this.syncSeason));
    }

    private int effectiveCurrentEpisode() {
        if (this.stremioEpisode > 0) return this.stremioEpisode;
        if (this.currentEpisodeDisplay != null && this.currentEpisodeDisplay.episodeNum > 0) {
            return this.currentEpisodeDisplay.episodeNum;
        }
        return Math.max(0, EpisodeTitleHelper.parsePositiveInt(this.syncEp));
    }

    @Nullable
    private StremioSubtitleSheet.SessionCacheEntry currentStremioSessionCache() {
        String key = this.currentStremioSubCacheKey();
        if (key.isEmpty()) return null;
        return this.stremioSubSessionCache.get(key);
    }

    private void maybePrefetchStremioSubtitlesInBackground() {
        if (this.isCurrentStreamLive()) {
            return;
        }
        if (!StremioStore.get((Context)this).isAutoFetchSubsEnabled()) {
            // Seed inline stream subtitles into cache immediately even when background addon fetch is disabled
            if (!this.stremioInlineSubs.isEmpty()) {
                String key = this.currentStremioSubCacheKey();
                if (!key.isEmpty() && !this.stremioSubSessionCache.containsKey(key)) {
                    List<StremioModels.StremioSubtitle> sorted =
                            StremioClient.mergeAndSortSubtitles(this.stremioInlineSubs, null);
                    this.stremioSubSessionCache.put(key, new StremioSubtitleSheet.SessionCacheEntry(
                            key, this.buildDirectStremioTargetIfAvailable(), sorted, false, null));
                    this.updateStremioSubtitleReadyBadge();
                }
            }
            return;
        }
        this.startStremioSubtitleFetch(false, null, null);
    }

    @Nullable
    private StremioImdbResolver.ResolvedTarget buildDirectStremioTargetIfAvailable() {
        if (this.stremioId == null || this.stremioId.trim().isEmpty()) {
            return null;
        }
        String contentId = this.stremioId.trim();
        String baseImdb = contentId;
        int colon = contentId.indexOf(':');
        if (colon > 0) {
            baseImdb = contentId.substring(0, colon).trim();
        }
        int s = this.effectiveCurrentSeason();
        int e = this.effectiveCurrentEpisode();
        String type = this.stremioType != null && !this.stremioType.isEmpty()
                ? this.stremioType
                : ((s > 0 || e > 0 || colon > 0) ? "series" : "movie");
        String formattedContentId = StremioImdbResolver.formatContentId(contentId, type, s, e);
        String title = this.stremioTitle != null && !this.stremioTitle.isEmpty()
                ? this.stremioTitle
                : (this.currentDisplayTitle != null ? this.currentDisplayTitle : baseImdb);
        return new StremioImdbResolver.ResolvedTarget(
                baseImdb,
                formattedContentId,
                type,
                title,
                "",
                this.stremioPoster,
                s,
                e,
                Collections.emptyList()
        );
    }

    private void startStremioSubtitleFetch(boolean forceRefresh,
                                           @Nullable StremioImdbResolver.ResolvedTarget overrideTarget,
                                           @Nullable Runnable onUpdated) {
        final String cacheKey = this.currentStremioSubCacheKey();
        if (cacheKey.isEmpty()) {
            if (onUpdated != null) onUpdated.run();
            return;
        }

        StremioSubtitleSheet.SessionCacheEntry existing = this.stremioSubSessionCache.get(cacheKey);
        if (!forceRefresh && overrideTarget == null && existing != null && existing.addonsFetched) {
            if (onUpdated != null) onUpdated.run();
            return;
        }

        if (onUpdated != null) {
            this.stremioSubPendingListeners.add(onUpdated);
        }

        if (!forceRefresh && overrideTarget == null
                && this.stremioSubPrefetchInFlight
                && cacheKey.equals(this.stremioSubPrefetchCacheKey)) {
            return;
        }

        final int gen = this.stremioSubFetchGen.incrementAndGet();
        this.stremioSubPrefetchInFlight = true;
        this.stremioSubPrefetchCacheKey = cacheKey;

        // Seed immediate inline subtitles while addons are loading
        if (overrideTarget != null) {
            List<StremioModels.StremioSubtitle> initialInline =
                    StremioClient.mergeAndSortSubtitles(this.stremioInlineSubs, null);
            this.stremioSubSessionCache.put(cacheKey, new StremioSubtitleSheet.SessionCacheEntry(
                    cacheKey, overrideTarget, initialInline, false, null));
        } else if (existing == null) {
            List<StremioModels.StremioSubtitle> initialInline =
                    StremioClient.mergeAndSortSubtitles(this.stremioInlineSubs, null);
            this.stremioSubSessionCache.put(cacheKey, new StremioSubtitleSheet.SessionCacheEntry(
                    cacheKey, this.buildDirectStremioTargetIfAvailable(), initialInline, false, null));
        }

        final Context appCtx = this.getApplicationContext();
        final String rawTitle = this.subtitleHost.currentTitle();
        final String seriesName = this.currentEpisodeDisplay != null && !this.currentEpisodeDisplay.seriesName.isEmpty()
                ? this.currentEpisodeDisplay.seriesName : this.syncSeries;
        final int season = this.effectiveCurrentSeason();
        final int episode = this.effectiveCurrentEpisode();
        final String mediaUrl = this.currentUrl;
        final String explicitVideoHash = this.stremioVideoHash;
        final long explicitVideoSize = this.stremioVideoSize;
        final String explicitFilename = this.stremioFilename;
        final List<StremioModels.StremioSubtitle> inlineSubsCopy = new ArrayList<>(this.stremioInlineSubs);
        final StremioImdbResolver.ResolvedTarget directTarget = overrideTarget != null
                ? overrideTarget
                : (existing != null && existing.resolvedTarget != null
                        ? existing.resolvedTarget
                        : this.buildDirectStremioTargetIfAvailable());

        STREMIO_SUB_EXECUTOR.execute(() -> {
            StremioImdbResolver.ResolvedTarget resolved = directTarget;
            List<StremioModels.StremioSubtitle> fetchedSubs;
            String err = null;
            try {
                if (resolved == null) {
                    resolved = StremioImdbResolver.resolve(rawTitle, seriesName, season, episode);
                }

                String hash = explicitVideoHash != null ? explicitVideoHash : "";
                long size = explicitVideoSize;
                String filename = explicitFilename != null ? explicitFilename : "";
                if ((hash.isEmpty() || size <= 0L || filename.isEmpty()) && mediaUrl != null) {
                    File localFile = EmbeddedSubtitleExtractor.resolveLocalMediaFile(mediaUrl);
                    if (localFile != null && localFile.exists()) {
                        if (hash.isEmpty()) hash = AutoSubtitleController.computeMovieHash(localFile);
                        if (size <= 0L) size = localFile.length();
                        if (filename.isEmpty()) filename = localFile.getName();
                    }
                }

                if (resolved != null && !resolved.contentId.isEmpty()) {
                    List<StremioModels.AddonManifest> enabledAddons =
                            StremioStore.get(appCtx).getEnabledAddons();
                    fetchedSubs = StremioClient.fetchSubtitlesFromAddons(
                            enabledAddons,
                            resolved.type,
                            resolved.contentId,
                            hash.isEmpty() ? null : hash,
                            size,
                            filename.isEmpty() ? null : filename,
                            inlineSubsCopy
                    );
                } else {
                    fetchedSubs = StremioClient.mergeAndSortSubtitles(inlineSubsCopy, null);
                }
            } catch (Throwable t) {
                err = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                fetchedSubs = StremioClient.mergeAndSortSubtitles(inlineSubsCopy, null);
            }

            final StremioImdbResolver.ResolvedTarget finalTarget = resolved;
            final List<StremioModels.StremioSubtitle> finalSubs = fetchedSubs;
            final String finalErr = err;

            this.runOnUiThread(() -> {
                if (this.isFinishing() || this.isDestroyed() || gen != this.stremioSubFetchGen.get()) {
                    return;
                }
                this.stremioSubPrefetchInFlight = false;
                this.stremioSubSessionCache.put(cacheKey, new StremioSubtitleSheet.SessionCacheEntry(
                        cacheKey, finalTarget, finalSubs, true, finalErr));
                this.updateStremioSubtitleReadyBadge();

                List<Runnable> callbacks = new ArrayList<>(this.stremioSubPendingListeners);
                this.stremioSubPendingListeners.clear();
                for (Runnable cb : callbacks) {
                    try {
                        cb.run();
                    } catch (Throwable ignored) {
                    }
                }
                if (this.activeStremioSubtitleSheet != null && this.activeStremioSubtitleSheet.isShowing()) {
                    this.activeStremioSubtitleSheet.onHostDataUpdated();
                }
            });
        });
    }

    private void updateStremioSubtitleReadyBadge() {
        if (this.tvSubtitleStremioBadge == null) {
            return;
        }
        if (this.isCurrentStreamLive() || this.liveAiSubEnabled || this.hasAnyActiveSubtitle()) {
            this.tvSubtitleStremioBadge.setVisibility(View.GONE);
            return;
        }
        StremioSubtitleSheet.SessionCacheEntry cache = this.currentStremioSessionCache();
        if (cache == null || cache.subtitles.isEmpty()) {
            this.tvSubtitleStremioBadge.setVisibility(View.GONE);
            return;
        }
        StremioSubtitleSheet.LanguageCounts counts = StremioSubtitleSheet.countByLanguage(cache.subtitles);
        int badgeCount = counts.arabicCount > 0 ? counts.arabicCount : counts.totalCount;
        if (badgeCount <= 0) {
            this.tvSubtitleStremioBadge.setVisibility(View.GONE);
            return;
        }
        this.tvSubtitleStremioBadge.setText(badgeCount > 99 ? "99+" : String.valueOf(badgeCount));
        this.tvSubtitleStremioBadge.setVisibility(View.VISIBLE);
    }

    private void showStremioSubtitleSheet() {
        if (this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.activeStremioSubtitleSheet != null && this.activeStremioSubtitleSheet.isShowing()) {
            return;
        }
        this.activeStremioSubtitleSheet = new StremioSubtitleSheet(this.stremioSubtitleHost);
        this.activeStremioSubtitleSheet.show();
    }

    @NonNull
    private StremioSubtitleSheet.PlayerSubtitleState buildPlayerSubtitleState() {
        boolean hasSub = this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())
                || (this.entryId > 0L && this.store != null && this.store.get(this.entryId) != null
                        && !this.store.get(this.entryId).optString("sub_uri", "").isEmpty());
        String activeName = this.currentSubtitleName;
        if (activeName == null && this.entryId > 0L && this.store != null && this.store.get(this.entryId) != null) {
            activeName = this.store.get(this.entryId).optString("sub_name", null);
        }

        boolean textDisabled = this.player != null
                && this.player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT);

        List<StremioSubtitleSheet.EmbeddedTrackItem> embedded = new ArrayList<>();
        boolean externalSelected = false;
        int containerSubIdx = 0;
        int bestEmbStreamIdx = -1;
        String bestEmbLabel = "English";
        int bestEmbPriority = 99;
        int groupOrdinal = 0;

        if (this.player != null) {
            Tracks nowTracks = this.player.getCurrentTracks();
            for (Tracks.Group g : nowTracks.getGroups()) {
                if (g.getType() != C.TRACK_TYPE_TEXT) continue;
                int gIdx = groupOrdinal++;
                for (int i = 0; i < g.length; i++) {
                    Format tf = g.getTrackFormat(i);
                    boolean isExt = PlayerActivity.isExternalSubtitleTrack(tf, hasSub, activeName);
                    int streamIdx = isExt ? -1 : containerSubIdx++;
                    if (!g.isTrackSupported(i)) continue;
                    boolean selected = !textDisabled && g.isTrackSelected(i);
                    if (isExt) {
                        if (selected) {
                            externalSelected = true;
                        }
                        continue;
                    }
                    String label = this.subtitleTrackLabel(tf, embedded.size() + 1);
                    boolean isBitmap = EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                            SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf));
                    embedded.add(new StremioSubtitleSheet.EmbeddedTrackItem(
                            gIdx, i, streamIdx, label, tf.language, selected, isBitmap, g));
                    if (!isBitmap) {
                        String lang = tf.language == null ? "" : tf.language.trim().toLowerCase(Locale.US);
                        boolean isArabic = "ar".equals(lang) || "ara".equals(lang);
                        int prio = selected ? (isArabic ? 2 : 0) : (isArabic ? 3 : 1);
                        if (prio < bestEmbPriority) {
                            bestEmbPriority = prio;
                            bestEmbStreamIdx = streamIdx;
                            bestEmbLabel = label;
                        }
                    }
                }
            }
        }

        // Fallback when external subtitle is configured and tracks are still loading
        if (!textDisabled && hasSub && !externalSelected) {
            boolean anyEmbeddedSelected = false;
            for (StremioSubtitleSheet.EmbeddedTrackItem item : embedded) {
                if (item.selected) {
                    anyEmbeddedSelected = true;
                    break;
                }
            }
            if (!anyEmbeddedSelected && !this.subtitleOffsetIsEmbedded) {
                externalSelected = true;
            }
        }

        boolean canTranslateExternal = hasSub && !this.subtitleOffsetIsEmbedded
                && !this.isCurrentExternalSubtitleAss() && !ArabicContent.enabled();
        boolean canExtractEmbedded = bestEmbStreamIdx >= 0 && !ArabicContent.enabled()
                && EmbeddedSubtitleExtractor.isExtractableMediaUrl(this.currentUrl, this.isCurrentStreamLive());

        return new StremioSubtitleSheet.PlayerSubtitleState(
                textDisabled,
                this.liveAiSubEnabled,
                hasSub,
                externalSelected,
                canTranslateExternal,
                canExtractEmbedded,
                bestEmbStreamIdx,
                bestEmbLabel,
                activeName,
                this.activeStremioSubUrl,
                embedded
        );
    }

    private void disableAllSubtitlesFromSheet() {
        this.activeStremioSubUrl = null;
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        String scopeKey = this.trackPrefScopeKey();
        if (!scopeKey.isEmpty()) {
            PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, PlaybackPrefs.EMB_SUB_OFF);
        }
        if (this.player != null) {
            this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters()
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build());
        }
        this.updateSubtitleButtonUI();
        Toast.makeText((Context)this, (int)R.string.subtitle_disabled, Toast.LENGTH_SHORT).show();
    }

    private void selectEmbeddedSubtitleTrackFromSheet(@NonNull StremioSubtitleSheet.EmbeddedTrackItem track) {
        if (this.player == null || track.mediaGroup == null) {
            return;
        }
        // Clear any active external/Stremio sidecar selection so the embedded track takes over cleanly
        this.activeStremioSubUrl = null;
        this.currentSubtitleUri = null;
        this.currentSubtitleName = null;
        this.sidecarSubtitleUrl = null;
        this.sidecarSubtitleName = null;
        this.sidecarSubtitleMime = null;
        if (this.entryId > 0L && this.store != null) {
            this.store.updateSubtitle(this.entryId, "", "");
        }
        SavedSubtitleStore.get((Context)this).remove(this.currentSavedSubtitleKey());

        Format chosenFmt = track.mediaGroup.getTrackFormat(track.trackIndex);
        String chosenLang = chosenFmt.language == null ? "" : chosenFmt.language.trim().toLowerCase(Locale.US);
        if ("ar".equals(chosenLang) || "ara".equals(chosenLang)) {
            this.setLiveAiSubtitleEnabled(false, false);
            this.subtitleOffsetState.setUpcomingCuesListener(null);
        }
        this.resetSubtitleAutoSyncSession();
        this.currentEmbeddedSubtitleOffsetIdentity = this.embeddedSubtitleOffsetIdentity(chosenFmt);
        this.currentEmbeddedSubtitleOffsetFile = this.embeddedSubtitleOffsetFile(chosenFmt);
        this.subtitleOffsetIsEmbedded = true;
        SubtitleStore ss = SubtitleStore.get((Context)this);
        boolean isNewlyMuxedSyncedTrack = this.justMuxedCleanEmbeddedTrack
                || (!ss.hasSavedScaleFactor(this.currentEmbeddedSubtitleOffsetFile)
                        && chosenFmt.label != null
                        && chosenFmt.label.toLowerCase(Locale.US).contains("synced"));
        if (isNewlyMuxedSyncedTrack) {
            this.justMuxedCleanEmbeddedTrack = false;
            ss.setOffsetMs(this.currentEmbeddedSubtitleOffsetFile, 0L);
            ss.setScaleFactor(this.currentEmbeddedSubtitleOffsetFile,
                    SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT);
        }
        this.subtitleOffsetMs = ss.getOffsetMs(this.currentEmbeddedSubtitleOffsetFile);
        this.subtitleScaleFactor = this.resolveSavedOrSeriesScaleFactor(this.currentEmbeddedSubtitleOffsetFile);
        this.subtitleOffsetState.setOffsetMs(this.subtitleOffsetMs);
        this.subtitleOffsetState.setScaleFactor(this.subtitleScaleFactor);
        String scopeKey = this.trackPrefScopeKey();
        if (!scopeKey.isEmpty()) {
            String token = PlayerActivity.embeddedTrackPrefToken(chosenFmt);
            if (!token.isEmpty()) {
                PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, token);
            }
        }
        this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters()
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .addOverride(new TrackSelectionOverride(track.mediaGroup.getMediaTrackGroup(), track.trackIndex))
                .build());
        this.updateSubtitleButtonUI();
        this.updateSubtitleSyncReadout();
    }

    private void applyDownloadedStremioSubtitle(@NonNull File downloadedFile,
                                                @NonNull StremioModels.StremioSubtitle subtitle,
                                                @NonNull String displayName) {
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        this.resetSubtitleAutoSyncSession();
        this.clearEmbeddedSubtitleOffset();
        this.subtitleOffsetMs = 0L;
        this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        this.bakedExternalSubtitleOffsetMs = 0L;
        this.subtitleOffsetState.resetAll();
        this.writeSubtitleSrcFileFrom(downloadedFile);
        this.persistSubtitleOffset();
        this.persistSubtitleScaleFactor();

        boolean isAss = SubtitleTextUtil.isAssName(downloadedFile.getName())
                || SubtitleTextUtil.isAssName(displayName);
        String effectiveName = displayName;
        if (isAss && !SubtitleTextUtil.isAssName(effectiveName)) {
            effectiveName = effectiveName + ".ass";
        }
        String saveKey = this.currentSavedSubtitleKey();
        File persistentFile = SavedSubtitleStore.get((Context)this)
                .saveFromFile(saveKey, downloadedFile, effectiveName);
        File finalSub = (persistentFile != null && persistentFile.exists()) ? persistentFile : downloadedFile;
        this.currentSubtitleUri = Uri.fromFile(finalSub);
        this.currentSubtitleName = effectiveName;
        this.activeStremioSubUrl = subtitle.url.trim();
        if (this.entryId > 0L && this.store != null) {
            this.store.updateSubtitle(
                    this.entryId,
                    this.currentSubtitleUri.toString(),
                    effectiveName);
        }
        File prepared = this.prepareSubtitleCache(this.currentSubtitleUri, effectiveName);
        File fileToApply = (prepared != null && prepared.exists()) ? prepared : finalSub;
        this.applySubtitleFile(fileToApply, effectiveName);
        this.updateSubtitleButtonUI();
        this.updateSubtitleSyncReadout();
    }

    private final StremioSubtitleSheet.Host stremioSubtitleHost = new StremioSubtitleSheet.Host() {
        @Override
        public boolean isHostAlive() {
            return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
        }

        @Override
        @NonNull
        public android.app.Activity hostActivity() {
            return PlayerActivity.this;
        }

        @Override
        public long entryId() {
            return PlayerActivity.this.entryId;
        }

        @Override
        @NonNull
        public String currentRawTitle() {
            return PlayerActivity.this.subtitleHost.currentTitle();
        }

        @Override
        @Nullable
        public String currentSeriesName() {
            if (PlayerActivity.this.currentEpisodeDisplay != null
                    && !PlayerActivity.this.currentEpisodeDisplay.seriesName.isEmpty()) {
                return PlayerActivity.this.currentEpisodeDisplay.seriesName;
            }
            return PlayerActivity.this.syncSeries;
        }

        @Override
        public int currentSeason() {
            return PlayerActivity.this.effectiveCurrentSeason();
        }

        @Override
        public int currentEpisode() {
            return PlayerActivity.this.effectiveCurrentEpisode();
        }

        @Override
        @Nullable
        public String currentStremioType() {
            return PlayerActivity.this.stremioType;
        }

        @Override
        @NonNull
        public StremioSubtitleSheet.PlayerSubtitleState readSubtitleState() {
            return PlayerActivity.this.buildPlayerSubtitleState();
        }

        @Override
        @Nullable
        public StremioSubtitleSheet.SessionCacheEntry currentSessionCache() {
            return PlayerActivity.this.currentStremioSessionCache();
        }

        @Override
        public boolean isPrefetchInFlight() {
            return PlayerActivity.this.stremioSubPrefetchInFlight;
        }

        @Override
        public void requestRefreshStremioSubtitles(boolean forceRefresh, @Nullable Runnable onStateUpdated) {
            PlayerActivity.this.startStremioSubtitleFetch(forceRefresh, null, onStateUpdated);
        }

        @Override
        public void onManualTargetSelected(@NonNull StremioImdbResolver.ResolvedTarget target,
                                           @Nullable Runnable onStateUpdated) {
            PlayerActivity.this.startStremioSubtitleFetch(true, target, onStateUpdated);
        }

        @Override
        public void onDisableSubtitles() {
            PlayerActivity.this.disableAllSubtitlesFromSheet();
        }

        @Override
        public void onSelectEmbeddedTrack(@NonNull StremioSubtitleSheet.EmbeddedTrackItem track) {
            PlayerActivity.this.selectEmbeddedSubtitleTrackFromSheet(track);
        }

        @Override
        public void onApplyStremioSubtitle(@NonNull File downloadedFile,
                                           @NonNull StremioModels.StremioSubtitle subtitle,
                                           @NonNull String displayName) {
            PlayerActivity.this.applyDownloadedStremioSubtitle(downloadedFile, subtitle, displayName);
        }

        @Override
        public void onOpenSyncBar() {
            PlayerActivity.this.showSubtitleSyncBar();
        }

        @Override
        public void onOpenSubtitleStyling() {
            PlayerActivity.this.showSubtitleStyleDialog();
        }

        @Override
        public void onOpenLocalFilePicker() {
            try {
                PlayerActivity.this.openSubtitleLauncher.launch(new String[]{"*/*"});
            } catch (Exception e) {
                Toast.makeText((Context)PlayerActivity.this, (int)R.string.subtitle_error, Toast.LENGTH_SHORT).show();
            }
        }

        @Override
        public void onOpenOpenSubtitlesApiSearch() {
            PlayerActivity.this.searchAutoSubtitles();
        }

        @Override
        public void onTranslateExternalSubtitleWithAi() {
            PlayerActivity.this.translateCurrentSubtitleWithAi();
        }

        @Override
        public void onToggleLiveAiTranslation() {
            PlayerActivity.this.setLiveAiSubtitleEnabled(!PlayerActivity.this.liveAiSubEnabled, true);
        }

        @Override
        public void onExtractAndTranslateEmbedded(int streamOrdinal, @NonNull String trackLabel) {
            PlayerActivity.this.extractAndTranslateEmbeddedSubtitle(streamOrdinal, trackLabel);
        }

        @Override
        public void onSheetDismissed() {
            PlayerActivity.this.activeStremioSubtitleSheet = null;
            PlayerActivity.this.applyFullscreen();
            PlayerActivity.this.resetAutoHideControls();
        }
    };

    private void startAutoNextCountdown() {
        if (this.nextCandidate == null || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        this.cancelAutoNextCountdown();
        if (this.autoNextChip == null) {
            return;
        }
        String nextName = this.nextCandidate.optString("name", this.getString(R.string.next_episode));
        if (this.tvAutoNextName != null) {
            this.tvAutoNextName.setText((CharSequence)this.buildAutoNextLabel(nextName));
        }
        if (this.pbAutoNext != null) {
            this.pbAutoNext.setProgressCompat(0, false);
        }
        long remainingMs = this.player != null && this.player.getDuration() > 0L ? this.player.getDuration() - this.player.getCurrentPosition() : 12000L;
        int dynamicSec = (int)Math.ceil((double)remainingMs / 1000.0);
        this.autoNextRemainingSeconds = this.autoNextCountdownDuration = Math.max(3, Math.min(12, dynamicSec));
        this.updateAutoNextCountdownText();
        this.autoNextStartTimeMs = SystemClock.elapsedRealtime();
        float slideOffset = 40.0f * this.getResources().getDisplayMetrics().density;
        this.autoNextChip.animate().cancel();
        this.autoNextChip.setTranslationX(-slideOffset);
        this.autoNextChip.setAlpha(0.0f);
        this.autoNextChip.setVisibility(0);
        this.syncOverlayBackCallbackState();
        this.autoNextChip.animate().translationX(0.0f).alpha(1.0f).setDuration(250L).start();
        this.autoNextHandler.removeCallbacksAndMessages(null);
        this.autoNextHandler.postDelayed(this.autoNextRunnable, 100L);
    }

    private String buildAutoNextLabel(String nextName) {
        String name = nextName != null && !nextName.trim().isEmpty() ? nextName.trim() : this.getString(R.string.next_episode);
        try {
            EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(name, this.syncSeries, this.syncSeason, null);
            String code = disp.shortCode();
            if (!code.isEmpty()) {
                String label = !disp.episodeName.isEmpty() ? disp.episodeName : disp.seriesName;
                return label.isEmpty() ? code : (code + " — " + label);
            }
            String canonical = disp.canonicalTitle();
            if (!canonical.isEmpty()) return canonical;
        }
        catch (Exception exception) {
            // empty catch block
        }
        return name;
    }

    private void updateAutoNextCountdownText() {
        if (this.tvAutoNextCount != null) {
            this.tvAutoNextCount.setText((CharSequence)String.valueOf(Math.max(1, this.autoNextRemainingSeconds)));
        }
    }

    private void cancelAutoNextCountdown() {
        this.autoNextHandler.removeCallbacksAndMessages(null);
        this.autoNextRemainingSeconds = this.autoNextCountdownDuration;
        if (this.autoNextChip == null || this.autoNextChip.getVisibility() != 0) {
            return;
        }
        this.autoNextChip.animate().cancel();
        this.autoNextChip.setAlpha(1.0f);
        this.autoNextChip.setTranslationX(0.0f);
        this.autoNextChip.setVisibility(8);
        this.syncOverlayBackCallbackState();
    }

    private boolean isAutoNextChipVisible() {
        return this.autoNextChip != null && this.autoNextChip.getVisibility() == 0;
    }

    private void checkOutroAndAutoNext() {
        if (this.player == null || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.stremioId != null && !this.stremioId.isEmpty()) {
            this.checkStremioBingePrompt(false);
            if (this.isAutoNextChipVisible()) {
                this.cancelAutoNextCountdown();
            }
            return;
        }
        if (this.settingsStore == null || !this.settingsStore.isAutoNextEnabled() || this.nextCandidate == null) {
            if (this.isAutoNextChipVisible()) {
                this.cancelAutoNextCountdown();
            }
            return;
        }
        if (this.isCurrentStreamLive()) {
            return;
        }
        long dur = this.player.getDuration();
        long pos = this.player.getCurrentPosition();
        if (dur <= 0L || pos < 0L) {
            return;
        }
        long outroThresholdMs = this.getOutroThresholdMs();
        if (dur < outroThresholdMs + 30000L || dur < 90000L) {
            return;
        }
        long remainingMs = dur - pos;
        if (remainingMs > outroThresholdMs) {
            if (this.autoNextTriggered || this.isAutoNextChipVisible()) {
                this.cancelAutoNextCountdown();
                this.autoNextTriggered = false;
                this.autoNextDismissed = false;
            }
            return;
        }
        if (remainingMs <= outroThresholdMs && remainingMs > 1000L && !this.autoNextTriggered && !this.autoNextDismissed) {
            this.autoNextTriggered = true;
            this.startAutoNextCountdown();
        }
    }

    private long getOutroThresholdMs() {
        String key;
        int sec = 0;
        String string2 = key = this.syncSeries != null && !this.syncSeries.isEmpty() ? this.syncSeries : this.currentDisplayTitle;
        if (key != null && !key.isEmpty()) {
            try {
                sec = PlaybackPrefs.get((Context)this).skipOutroSecFor(key, 0);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        if (sec <= 0) {
            sec = PlaybackPrefs.get((Context)this).outroThresholdSec();
        }
        if (sec < 30 || sec > 85) {
            sec = 60;
        }
        return (long)sec * 1000L;
    }

    private void initAspectRatioControl() {
        View root;
        this.btnAspectRatio = (MaterialButton)this.findViewById(R.id.btn_aspect_ratio);
        if (this.btnAspectRatio != null) {
            this.btnAspectRatio.setOnClickListener(v -> {
                performLightHaptic(v);
                this.cycleAspectRatio();
            });
            this.btnAspectRatio.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.setAspectRatioMode(0);
                return true;
            });
        }
        if ((root = this.findViewById(R.id.player_root)) != null) {
            root.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int oldW = oldRight - oldLeft;
                int oldH = oldBottom - oldTop;
                int newW = right - left;
                int newH = bottom - top;
                if (!(newW <= 0 || newH <= 0 || newW == oldW && newH == oldH || this.currentAspectMode != 3 && this.currentAspectMode != 4)) {
                    this.applyAspectRatioGeometry(this.currentAspectMode);
                }
            });
        }
    }

    private void loadAspectRatioPref() {
        String key = this.syncSeries != null && !this.syncSeries.isEmpty() ? this.syncSeries : this.currentDisplayTitle;
        this.currentAspectMode = PlaybackPrefs.get((Context)this).aspectModeFor(key, PlaybackPrefs.get((Context)this).aspectMode());
        this.applyAspectRatioMode(this.currentAspectMode, false);
    }

    private void cycleAspectRatio() {
        this.currentAspectMode = (this.currentAspectMode + 1) % 5;
        this.saveAndApplyAspectRatio(this.currentAspectMode, true);
    }

    private void setAspectRatioMode(int mode) {
        this.currentAspectMode = PlaybackPrefs.clampAspect(mode);
        this.saveAndApplyAspectRatio(this.currentAspectMode, true);
    }

    private void saveAndApplyAspectRatio(int mode, boolean showToast) {
        String key = this.syncSeries != null && !this.syncSeries.isEmpty() ? this.syncSeries : this.currentDisplayTitle;
        PlaybackPrefs.get((Context)this).setAspectModeFor(key, mode);
        this.applyAspectRatioMode(mode, showToast);
    }

    private void applyAspectRatioMode(int mode, boolean showToast) {
        this.resetZoom();
        if (this.btnAspectRatio != null) {
            this.btnAspectRatio.setText((CharSequence)ASPECT_BUTTON_LABELS[mode]);
        }
        if (showToast) {
            this.showGestureIndicator(ASPECT_HUD_LABELS[mode]);
        }
        this.applyAspectRatioGeometry(mode);
    }

    private void applyAspectRatioGeometry(int mode) {
        PlayerView pv = (PlayerView)this.findViewById(R.id.player_view);
        if (pv == null) {
            return;
        }
        View root = this.findViewById(R.id.player_root);
        int screenW = root != null && root.getWidth() > 0 ? root.getWidth() : this.getResources().getDisplayMetrics().widthPixels;
        int screenH = root != null && root.getHeight() > 0 ? root.getHeight() : this.getResources().getDisplayMetrics().heightPixels;
        switch (mode) {
            case 0: {
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1, 17));
                pv.setResizeMode(0);
                break;
            }
            case 1: {
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1, 17));
                pv.setResizeMode(4);
                break;
            }
            case 2: {
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1, 17));
                pv.setResizeMode(3);
                break;
            }
            case 3: {
                double targetRatio = 2.3333333333333335;
                int[] dims = PlayerActivity.calculateDimensionsForRatio(screenW, screenH, targetRatio);
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(dims[0], dims[1], 17));
                pv.setResizeMode(3);
                break;
            }
            case 4: {
                double targetRatio = 1.7777777777777777;
                int[] dims = PlayerActivity.calculateDimensionsForRatio(screenW, screenH, targetRatio);
                pv.setLayoutParams((ViewGroup.LayoutParams)new FrameLayout.LayoutParams(dims[0], dims[1], 17));
                pv.setResizeMode(3);
                break;
            }
        }
        pv.requestLayout();
        if (this.zoomScale > 1.0f || this.mirrorFlipActive) {
            pv.post(this::applyZoomState);
        }
    }

    public static int[] calculateDimensionsForRatio(int screenWidth, int screenHeight, double targetRatio) {
        int width;
        int height;
        if (screenWidth <= 0 || screenHeight <= 0 || targetRatio <= 0.0) {
            return new int[]{screenWidth, screenHeight};
        }
        double screenRatio = (double)screenWidth / (double)screenHeight;
        if (screenRatio > targetRatio) {
            height = screenHeight;
            width = (int)Math.round((double)height * targetRatio);
        } else {
            width = screenWidth;
            height = (int)Math.round((double)width / targetRatio);
        }
        return new int[]{width, height};
    }

    private void ensureLoudnessEnhancer() {
        if (this.loudnessEnhancer != null) {
            return;
        }
        if (this.player == null) {
            return;
        }
        try {
            int sessionId = this.player.getAudioSessionId();
            if (sessionId != 0 && sessionId != 0) {
                this.currentAudioSessionId = sessionId;
                if (Build.VERSION.SDK_INT >= 19) {
                    this.loudnessEnhancer = new LoudnessEnhancer(sessionId);
                }
            }
        }
        catch (RuntimeException e) {
            Log.w((String)"PlayerActivity", (String)("ensureLoudnessEnhancer error: " + e.getMessage()));
            this.loudnessEnhancer = null;
        }
        catch (Exception e) {
            this.loudnessEnhancer = null;
        }
    }

    private void applyOverboostGain(int gainMb) {
        block9: {
            try {
                this.ensureLoudnessEnhancer();
                if (this.loudnessEnhancer == null) {
                    return;
                }
                if (gainMb > 0) {
                    try {
                        this.loudnessEnhancer.setEnabled(true);
                        this.loudnessEnhancer.setTargetGain(gainMb);
                    }
                    catch (RuntimeException e) {
                        Log.w((String)"PlayerActivity", (String)("LoudnessEnhancer gain error: " + e.getMessage()));
                    }
                    break block9;
                }
                try {
                    boolean eqBoost;
                    boolean bl = eqBoost = this.settingsStore != null && this.settingsStore.isEqBoostEnabled();
                    if (eqBoost) {
                        this.loudnessEnhancer.setEnabled(true);
                        this.loudnessEnhancer.setTargetGain(this.settingsStore.getEqBoost());
                        break block9;
                    }
                    this.loudnessEnhancer.setTargetGain(0);
                    this.loudnessEnhancer.setEnabled(false);
                }
                catch (RuntimeException e) {
                    Log.w((String)"PlayerActivity", (String)("LoudnessEnhancer reset error: " + e.getMessage()));
                }
            }
            catch (RuntimeException e) {
                Log.w((String)"PlayerActivity", (String)("applyOverboostGain error: " + e.getMessage()));
            }
        }
        this.updateEqualizerButtonTint();
    }

    private void showVolumeHud(int pct, boolean isOverboost) {
        if (this.layoutIndicatorVolume == null) {
            if (isOverboost) {
                this.showGestureIndicator("\ud83d\ude80 [\u062a\u0639\u0632\u064a\u0632 \u0641\u0627\u0626\u0642] " + pct + "%");
            } else {
                String icon = pct == 0 ? "\ud83d\udd07 " : "\ud83d\udd0a ";
                this.showGestureIndicator(icon + pct + "%");
            }
            return;
        }
        if (this.tvIndicatorGesture != null) {
            this.tvIndicatorGesture.setVisibility(8);
        }
        if (isOverboost) {
            int warnColor = ContextCompat.getColor(this, R.color.status_auth_text);
            GradientDrawable overboostBg = new GradientDrawable();
            overboostBg.setColor(Color.parseColor((String)"#EB1A1208"));
            overboostBg.setCornerRadius((float)this.dpToPx(20.0f));
            overboostBg.setStroke(this.dpToPx(1.5f), warnColor);
            this.layoutIndicatorVolume.setBackground((Drawable)overboostBg);
            if (this.tvVolumeHudIcon != null) {
                this.tvVolumeHudIcon.setText((CharSequence)"\ud83d\ude80");
            }
            if (this.tvVolumeHudText != null) {
                this.tvVolumeHudText.setText((CharSequence)(pct + "%"));
                this.tvVolumeHudText.setTextColor(warnColor);
            }
            if (this.pbVolumeHud != null) {
                this.pbVolumeHud.setProgress(pct);
                this.pbVolumeHud.setProgressTintList(ColorStateList.valueOf(warnColor));
            }
            if (this.tvVolumeHudBadge != null) {
                this.tvVolumeHudBadge.setVisibility(0);
                this.tvVolumeHudBadge.setText((CharSequence)(this.getString(R.string.volume_overboost_badge) + " " + pct + "%"));
            }
        } else {
            this.layoutIndicatorVolume.setBackgroundResource(R.drawable.bg_player_overlay_card);
            if (this.tvVolumeHudIcon != null) {
                this.tvVolumeHudIcon.setText((CharSequence)(pct == 0 ? "\ud83d\udd07" : (pct < 50 ? "\ud83d\udd09" : "\ud83d\udd0a")));
            }
            if (this.tvVolumeHudText != null) {
                this.tvVolumeHudText.setText((CharSequence)(pct + "%"));
                this.tvVolumeHudText.setTextColor(ContextCompat.getColor((Context)this, (int)R.color.text));
            }
            if (this.pbVolumeHud != null) {
                this.pbVolumeHud.setProgress(pct);
                this.pbVolumeHud.setProgressTintList(ColorStateList.valueOf(this.activePrimaryColor()));
            }
            if (this.tvVolumeHudBadge != null) {
                this.tvVolumeHudBadge.setVisibility(8);
            }
        }
        if (!this.volumeHudVisible) {
            this.volumeHudVisible = true;
            this.layoutIndicatorVolume.animate().cancel();
            this.layoutIndicatorVolume.setAlpha(0.0f);
            this.layoutIndicatorVolume.setScaleX(0.94f);
            this.layoutIndicatorVolume.setScaleY(0.94f);
            this.layoutIndicatorVolume.setVisibility(0);
            this.layoutIndicatorVolume.animate()
                    .alpha(1.0f)
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(140L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }
        this.volumeHudHandler.removeCallbacks(this.volumeHudHideTask);
        this.volumeHudHandler.postDelayed(this.volumeHudHideTask, 450L);
    }

    private void hideVolumeHud() {
        this.volumeHudHandler.removeCallbacks(this.volumeHudHideTask);
        this.volumeHudVisible = false;
        if (this.layoutIndicatorVolume != null) {
            this.layoutIndicatorVolume.animate().cancel();
            this.layoutIndicatorVolume.animate().alpha(0.0f).setDuration(350L).withEndAction(() -> this.layoutIndicatorVolume.setVisibility(8)).start();
        }
    }

    private boolean isCurrentStreamLive() {
        boolean mediaLive = this.player != null && this.player.isCurrentMediaItemLive();
        long durMs = this.player != null ? this.player.getDuration() : C.TIME_UNSET;
        return isEffectivelyLiveStream(this.currentUrl, this.posKey, mediaLive, durMs);
    }

    static boolean isEffectivelyLiveStream(@Nullable String url,
                                           @Nullable String posKey,
                                           boolean mediaItemLive,
                                           long durationMs) {
        if (posKey != null && posKey.startsWith("iptv:live:")) {
            return true;
        }
        if (mediaItemLive) {
            return true;
        }
        if (url != null) {
            String lower = url.toLowerCase(Locale.ROOT);
            if (lower.startsWith("file://") || lower.startsWith("content://")) {
                return false;
            }
            if (lower.contains("/live/")) {
                return true;
            }
            if (lower.contains("/movie/")
                    || lower.contains("/series/")
                    || lower.contains("/vod/")
                    || lower.contains("/timeshift/")) {
                return false;
            }
        }
        if (durationMs > 0L) {
            // ملفات البث المقطّع (.m3u8 / .ts) ذات المدة المحددة هي أفلام/حلقات VOD قابلة للتقديم والتأخير
            return false;
        }
        return isLikelyLiveStreamUrl(url);
    }

    static boolean isLikelyLiveStreamUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("file://")
                || lower.startsWith("content://")
                || lower.contains("/movie/")
                || lower.contains("/series/")
                || lower.contains("/vod/")
                || lower.contains("/timeshift/")) {
            return false;
        }
        return lower.endsWith(".m3u8")
                || lower.contains(".m3u8?")
                || lower.endsWith(".ts")
                || lower.contains(".ts?")
                || lower.contains("/live/");
    }

    private void seekRelative(int seconds) {
        if (this.player == null) return;
        long dur = this.player.getDuration();
        if (dur <= 0) return;
        long deltaMs = (long) seconds * 1000L;
        long currentPos = this.player.getCurrentPosition();
        long targetPos = Math.max(0L, Math.min(dur, currentPos + deltaMs));
        this.player.seekTo(targetPos);
        if (!this.isUserSeeking && this.seekBar != null) {
            this.seekBar.setProgress((int) (targetPos * 1000L / dur));
        }
        if (this.tvPosition != null) {
            this.tvPosition.setText(this.formatTime(targetPos));
        }
        String indicatorText = (seconds > 0 ? "+" : "\u2212") + Math.abs(seconds) + " \u062b";
        if (this.tvIndicatorSeek != null) {
            this.showTransientIndicator(this.tvIndicatorSeek, indicatorText);
        }
        this.resetAutoHideControls();
    }

    private void adjustVolumeStep(boolean increase) {
        if (this.audioManager == null) {
            this.audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        if (this.audioManager == null) return;
        int maxVol = this.audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (maxVol <= 0) return;
        int currentVol = this.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        int currentPct;
        if (this.overboostGainMb > 0) {
            currentPct = 100 + Math.round(((float) this.overboostGainMb / 1500f) * 100f);
        } else {
            currentPct = Math.round(((float) currentVol / (float) maxVol) * 100f);
        }
        int step = 5;
        int targetPct = increase ? Math.min(200, currentPct + step) : Math.max(0, currentPct - step);
        if (targetPct <= 100) {
            int newVol = Math.round(((float) targetPct / 100f) * (float) maxVol);
            newVol = Math.max(0, Math.min(maxVol, newVol));
            this.audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0);
            this.overboostGainMb = 0;
            this.applyOverboostGain(0);
            this.wasInOverboost = false;
            this.showVolumeHud(targetPct, false);
        } else {
            this.audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0);
            int boostGainMb = Math.round(((float) (targetPct - 100) / 100f) * 1500f);
            boostGainMb = Math.max(0, Math.min(1500, boostGainMb));
            this.overboostGainMb = boostGainMb;
            this.applyOverboostGain(boostGainMb);
            this.showVolumeHud(targetPct, true);
        }
        this.resetAutoHideControls();
    }

    private void zapNextChannel() {
        if (this.liveChannelList == null || this.liveChannelList.isEmpty()) return;
        int next = (this.currentChannelIndex + 1) % this.liveChannelList.size();
        IptvModels.Item it = this.liveChannelList.get(next);
        this.tuneToChannel(it, next);
        this.showGestureIndicator("\ud83d\udcfa " + (it.name != null ? it.name : ""));
        this.m1Handler.removeCallbacks(this::hideGestureIndicator);
        this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
    }

    private void zapPrevChannel() {
        if (this.liveChannelList == null || this.liveChannelList.isEmpty()) return;
        int prev = (this.currentChannelIndex - 1 + this.liveChannelList.size()) % this.liveChannelList.size();
        IptvModels.Item it = this.liveChannelList.get(prev);
        this.tuneToChannel(it, prev);
        this.showGestureIndicator("\ud83d\udcfa " + (it.name != null ? it.name : ""));
        this.m1Handler.removeCallbacks(this::hideGestureIndicator);
        this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
    }

    static final int BACK_ACTION_EXIT_PLAYER = 0;
    static final int BACK_ACTION_HIDE_CHANNEL_DRAWER = 1;
    static final int BACK_ACTION_CANCEL_AUTO_NEXT = 2;
    static final int BACK_ACTION_HIDE_SUBTITLE_SYNC_BAR = 3;
    static final int BACK_ACTION_EXIT_AUDIO_ONLY = 4;
    static final int BACK_ACTION_HIDE_CONTROLS = 5;

    static int resolveOverlayBackAction(boolean channelDrawerVisible,
                                        boolean autoNextVisible,
                                        boolean subtitleSyncBarVisible,
                                        boolean audioOnlyMode,
                                        boolean controlsLocked,
                                        boolean controlsVisible) {
        if (channelDrawerVisible) return BACK_ACTION_HIDE_CHANNEL_DRAWER;
        if (autoNextVisible) return BACK_ACTION_CANCEL_AUTO_NEXT;
        if (subtitleSyncBarVisible) return BACK_ACTION_HIDE_SUBTITLE_SYNC_BAR;
        if (controlsLocked) return BACK_ACTION_EXIT_PLAYER;
        if (audioOnlyMode) return BACK_ACTION_EXIT_AUDIO_ONLY;
        if (controlsVisible) return BACK_ACTION_HIDE_CONTROLS;
        return BACK_ACTION_EXIT_PLAYER;
    }

    private boolean isChannelDrawerVisible() {
        return this.layoutChannelDrawerContainer != null
                && this.channelDrawerOpen
                && this.layoutChannelDrawerContainer.getVisibility() == View.VISIBLE;
    }

    private void syncOverlayBackCallbackState() {
        boolean intercept = this.isChannelDrawerVisible()
                || this.isAutoNextChipVisible()
                || this.isSubtitleSyncBarVisible()
                || (!this.isControlsLocked && this.isAudioOnlyMode);
        this.overlayBackCallback.setEnabled(intercept);
    }

    private boolean handlePlayerOverlayBackPress() {
        int action = resolveOverlayBackAction(
                this.isChannelDrawerVisible(),
                this.isAutoNextChipVisible(),
                this.isSubtitleSyncBarVisible(),
                this.isAudioOnlyMode,
                this.isControlsLocked,
                false);
        switch (action) {
            case BACK_ACTION_HIDE_CHANNEL_DRAWER:
                this.hideChannelDrawer();
                return true;
            case BACK_ACTION_CANCEL_AUTO_NEXT:
                this.cancelAutoNextCountdown();
                return true;
            case BACK_ACTION_HIDE_SUBTITLE_SYNC_BAR:
                this.hideSubtitleSyncBar();
                return true;
            case BACK_ACTION_EXIT_AUDIO_ONLY:
                this.setAudioOnlyMode(false);
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        boolean isBackOrEsc = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE;
        if (event.getAction() == KeyEvent.ACTION_UP && isBackOrEsc && this.backKeyConsumedOnDown) {
            this.backKeyConsumedOnDown = false;
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (isBackOrEsc) {
                if (event.getRepeatCount() > 0 && this.backKeyConsumedOnDown) {
                    return true;
                }
                int backAction = resolveOverlayBackAction(
                        this.isChannelDrawerVisible(),
                        this.isAutoNextChipVisible(),
                        this.isSubtitleSyncBarVisible(),
                        this.isAudioOnlyMode,
                        this.isControlsLocked,
                        this.isControlsVisible);
                if (backAction != BACK_ACTION_EXIT_PLAYER) {
                    if (backAction == BACK_ACTION_HIDE_CONTROLS) {
                        this.hideControls();
                    } else {
                        this.handlePlayerOverlayBackPress();
                    }
                    this.backKeyConsumedOnDown = true;
                    return true;
                }
                this.backKeyConsumedOnDown = false;
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    return super.dispatchKeyEvent(event);
                }
            }

            if (this.isChannelDrawerVisible()) {
                return super.dispatchKeyEvent(event);
            }

            if (this.isControlsLocked) {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    return super.dispatchKeyEvent(event);
                }
                Toast.makeText((Context) this, "\u0627\u0644\u0634\u0627\u0634\u0629 \u0645\u0642\u0641\u0644\u0629 \u2014 \u0627\u0636\u063a\u0637 \u0645\u0637\u0648\u0644\u0627\u064b \u0639\u0644\u0649 \ud83d\udd12 \u0644\u0644\u0641\u062a\u062d", Toast.LENGTH_SHORT).show();
                return true;
            }

            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (!this.isControlsVisible) {
                        this.showControls();
                        this.resetAutoHideControls();
                    } else {
                        View currentFocus = getCurrentFocus();
                        if (currentFocus != null && currentFocus != this.touchOverlay && currentFocus != this.playerViewRef()) {
                            return super.dispatchKeyEvent(event);
                        }
                        this.togglePlayPause();
                    }
                    return true;

                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    this.togglePlayPause();
                    return true;

                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    if (this.player != null && !this.player.isPlaying()) {
                        this.togglePlayPause();
                    }
                    return true;

                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (this.player != null && this.player.isPlaying()) {
                        this.togglePlayPause();
                    }
                    return true;

                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (!this.isCurrentStreamLive()) {
                        this.seekRelative(-10);
                        return true;
                    } else {
                        this.showControls();
                        return true;
                    }

                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (!this.isCurrentStreamLive()) {
                        this.seekRelative(10);
                        return true;
                    } else {
                        this.openChannelDrawer();
                        return true;
                    }

                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    this.seekRelative(-30);
                    return true;

                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    this.seekRelative(30);
                    return true;

                case KeyEvent.KEYCODE_DPAD_UP:
                    if (this.isCurrentStreamLive()) {
                        this.zapPrevChannel();
                        return true;
                    } else if (!this.isControlsVisible) {
                        this.adjustVolumeStep(true);
                        return true;
                    }
                    break;

                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (this.isCurrentStreamLive()) {
                        this.zapNextChannel();
                        return true;
                    } else if (!this.isControlsVisible) {
                        this.adjustVolumeStep(false);
                        return true;
                    }
                    break;

                case KeyEvent.KEYCODE_CHANNEL_UP:
                case KeyEvent.KEYCODE_PAGE_UP:
                    if (this.isCurrentStreamLive()) {
                        this.zapPrevChannel();
                        return true;
                    } else {
                        this.seekRelative(60);
                        return true;
                    }

                case KeyEvent.KEYCODE_CHANNEL_DOWN:
                case KeyEvent.KEYCODE_PAGE_DOWN:
                    if (this.isCurrentStreamLive()) {
                        this.zapNextChannel();
                        return true;
                    } else {
                        this.seekRelative(-60);
                        return true;
                    }

                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    if (this.isCurrentStreamLive()) {
                        this.zapNextChannel();
                        return true;
                    } else {
                        this.playNextEpisode();
                        return true;
                    }

                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    if (this.isCurrentStreamLive()) {
                        this.zapPrevChannel();
                        return true;
                    } else {
                        this.playPrevEpisode();
                        return true;
                    }

                case KeyEvent.KEYCODE_MENU:
                case KeyEvent.KEYCODE_INFO:
                    this.showVideoInfoDialog();
                    return true;

                case KeyEvent.KEYCODE_CAPTIONS:
                    this.showSubtitleDialog();
                    return true;

                case KeyEvent.KEYCODE_BACK:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == 111 && this.isAutoNextChipVisible()) {
            this.cancelAutoNextCountdown();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void checkAndApplyDnd() {
        if (Build.VERSION.SDK_INT < 23) {
            return;
        }
        if (this.settingsStore == null || !this.settingsStore.isAutoDndEnabled()) {
            return;
        }
        boolean inPip = false;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                inPip = this.isInPictureInPictureMode();
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        if (inPip || this.player == null || !this.player.isPlaying()) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager)this.getSystemService("notification");
            if (nm == null) {
                return;
            }
            if (nm.isNotificationPolicyAccessGranted()) {
                if (!this.isDndActivated) {
                    this.previousDndFilter = nm.getCurrentInterruptionFilter();
                    nm.setInterruptionFilter(2);
                    this.isDndActivated = true;
                }
            } else {
                boolean promptShown = this.getSharedPreferences("myplyr_settings", 0).getBoolean(PREF_DND_PROMPT_SHOWN, false);
                if (!promptShown) {
                    View root;
                    this.getSharedPreferences("myplyr_settings", 0).edit().putBoolean(PREF_DND_PROMPT_SHOWN, true).apply();
                    View view = root = this.touchOverlay != null ? this.touchOverlay : this.findViewById(android.R.id.content);
                    if (root != null) {
                        Snackbar.make((View)root, (int)R.string.dnd_enable_prompt, (int)0).setAction(R.string.dnd_enable_action, v -> {
                            try {
                                this.startActivity(new Intent("android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS"));
                            }
                            catch (Exception exception) {
                                // empty catch block
                            }
                        }).show();
                    }
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    @SuppressLint(value={"WrongConstant"})
    private void restoreDndMode() {
        if (!this.isDndActivated) {
            return;
        }
        this.isDndActivated = false;
        try {
            NotificationManager nm;
            if (Build.VERSION.SDK_INT >= 23 && (nm = (NotificationManager)this.getSystemService("notification")) != null && nm.isNotificationPolicyAccessGranted()) {
                if (this.previousDndFilter >= 0) {
                    nm.setInterruptionFilter(this.previousDndFilter);
                } else {
                    nm.setInterruptionFilter(1);
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        this.previousDndFilter = -1;
    }

    private void updateBitratePill() {
        if (this.tvBitratePill == null) {
            return;
        }
        if (!this.isControlsVisible || this.player == null || this.player.getPlaybackState() != 3) {
            this.tvBitratePill.setVisibility(8);
            return;
        }
        long bitrate = this.bandwidthMeter != null ? this.bandwidthMeter.getBitrateEstimate() : 0L;
        VideoSize videoSize = this.player.getVideoSize();
        int height = videoSize != null ? videoSize.height : 0;
        StringBuilder sb = new StringBuilder();
        if (bitrate > 50000L) {
            double mbps = (double)bitrate / 1000000.0;
            if (mbps >= 1.0) {
                sb.append(String.format(Locale.US, "%.1f Mbps", mbps));
            } else {
                sb.append(String.format(Locale.US, "%.0f Kbps", (double)bitrate / 1000.0));
            }
        }
        if (height > 0) {
            if (sb.length() > 0) {
                sb.append(" \u00b7 ");
            }
            sb.append(height).append("p");
        }
        if (sb.length() > 0) {
            this.tvBitratePill.setText((CharSequence)sb.toString());
            this.tvBitratePill.setVisibility(0);
        } else {
            this.tvBitratePill.setVisibility(8);
        }
    }

    @Nullable
    private AutoSubtitleController subtitles() {
        if (this.subtitleController == null) {
            this.subtitleController = new AutoSubtitleController(this.subtitleHost);
        }
        return this.subtitleController;
    }

    private void searchAutoSubtitles() {
        String apiKey = this.settingsStore != null ? this.settingsStore.getOpenSubsApiKey() : "";
        AutoSubtitleController c = this.subtitles();
        if (c != null) {
            c.search(apiKey != null ? apiKey : "");
        }
    }

    @NonNull
    private String currentSavedSubtitleKey() {
        if (this.stremioId != null && !this.stremioId.trim().isEmpty()) {
            return "stremio:" + this.stremioId.trim().toLowerCase(Locale.ROOT);
        }
        return SavedSubtitleStore.buildKey(this.currentEpisodeDisplay, this.currentUrl, this.entryId);
    }

    private void writeSubtitleSrcFileFrom(@Nullable File srtFile) {
        if (srtFile == null || !srtFile.exists()) return;
        try {
            String text = SubtitleTextUtil.readFile(srtFile);
            if (text == null || text.trim().isEmpty()) return;
            File src = this.subtitleSrcFile();
            File parent = src.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            try (FileOutputStream fos = new FileOutputStream(src)) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Throwable ignored) {
        }
    }

    static boolean isExternalSubtitleTrack(@Nullable Format tf,
                                           boolean hasExternalSub,
                                           @Nullable String activeExternalName) {
        if (tf == null) return false;
        return (tf.id != null && tf.id.contains("myplyr_ext_sub"))
                || (hasExternalSub && activeExternalName != null && tf.label != null && activeExternalName.equals(tf.label));
    }

    static int findBestEmbeddedTextStreamIndex(@Nullable Tracks tracks,
                                               boolean hasExternalSub,
                                               @Nullable String activeExternalName) {
        if (tracks == null) return -1;
        int containerSubIdx = 0;
        int bestStreamIdx = -1;
        int bestPriority = 99;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; ++i) {
                Format tf = g.getTrackFormat(i);
                boolean isExternal = isExternalSubtitleTrack(tf, hasExternalSub, activeExternalName);
                int streamIdx = isExternal ? -1 : containerSubIdx++;
                if (!g.isTrackSupported(i) || isExternal) continue;
                if (!EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                        SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf))) {
                    String lang = tf.language == null ? "" : tf.language.trim().toLowerCase(Locale.US);
                    boolean isArabic = "ar".equals(lang) || "ara".equals(lang);
                    boolean selected = g.isTrackSelected(i);
                    int prio = selected ? (isArabic ? 2 : 0) : (isArabic ? 3 : 1);
                    if (prio < bestPriority) {
                        bestPriority = prio;
                        bestStreamIdx = streamIdx;
                    }
                }
            }
        }
        return bestStreamIdx;
    }

    private void handleLiveAiCues(@NonNull CueGroup cueGroup) {
        if (!this.liveAiSubEnabled
                || this.liveAiSubtitleView == null
                || this.liveSubtitleTranslator == null
                || this.liveAiCueSession == null) {
            return;
        }
        List<String> rawCues = new ArrayList<>(cueGroup.cues.size());
        for (Cue c : cueGroup.cues) {
            if (c != null && c.text != null) {
                rawCues.add(c.text.toString());
            }
        }
        this.liveAiCueSession.onCueTexts(rawCues);
    }

    private void displayLiveAiText(@Nullable String text) {
        if (this.liveAiSubtitleView == null) return;
        if (text == null || text.trim().isEmpty()) {
            this.liveAiSubtitleView.setCues(Collections.emptyList());
            return;
        }
        Cue cue = new Cue.Builder().setText(text).build();
        this.liveAiSubtitleView.setCues(Collections.singletonList(cue));
    }

    private void setLiveAiSubtitleEnabled(boolean enabled, boolean showToast) {
        PlayerView pv = (PlayerView) this.findViewById(R.id.player_view);
        SubtitleView pvSub = pv != null ? pv.getSubtitleView() : null;
        if (!enabled) {
            boolean wasEnabled = this.liveAiSubEnabled;
            this.liveAiSubEnabled = false;
            this.liveAiCueGen++;
            this.subtitleOffsetState.setUpcomingCuesListener(null);
            if (this.liveAiCueSession != null) {
                this.liveAiCueSession.reset();
                this.liveAiCueSession = null;
            }
            if (this.liveAiSubtitleView != null) {
                this.liveAiSubtitleView.setCues(Collections.emptyList());
                this.liveAiSubtitleView.setVisibility(View.GONE);
            }
            if (pvSub != null) {
                pvSub.setVisibility(View.VISIBLE);
            }
            if (this.liveSubtitleTranslator != null) {
                this.liveSubtitleTranslator.shutdown();
                this.liveSubtitleTranslator = null;
            }
            this.updateSubtitleButtonUI();
            if (showToast && wasEnabled) {
                Toast.makeText((Context)this, R.string.subtitle_live_ai_disabled_toast, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        if (ArabicContent.enabled()) {
            return;
        }
        if (!SrtAiTranslator.hasApiKey((Context)this)) {
            Toast.makeText((Context)this, R.string.player_pro_ai_translate_no_key, Toast.LENGTH_LONG).show();
            return;
        }
        if (!this.selectBestEmbeddedTextTrack()) {
            Toast.makeText((Context)this, R.string.subtitle_live_ai_no_embedded_track, Toast.LENGTH_LONG).show();
            return;
        }

        if (pvSub != null) {
            pvSub.setVisibility(View.GONE);
        }
        if (this.liveAiSubtitleView != null) {
            this.liveAiSubtitleView.setCues(Collections.emptyList());
            this.liveAiSubtitleView.setVisibility(View.VISIBLE);
        }
        this.applySubtitleStyling();
        if (this.liveSubtitleTranslator != null) {
            this.liveSubtitleTranslator.shutdown();
        }
        final LiveSubtitleTranslator translator = new LiveSubtitleTranslator((Context)this, this.currentSavedSubtitleKey());
        this.liveSubtitleTranslator = translator;
        this.liveAiSubEnabled = true;
        this.liveAiErrorToasted = false;
        this.liveAiCueGen++;
        this.liveAiCueSession = new LiveSubtitleTranslator.CueGroupSession(
                translator,
                new LiveSubtitleTranslator.CueGroupDisplayListener() {
                    @Override
                    public void onDisplayText(@NonNull String text) {
                        if (!PlayerActivity.this.liveAiSubEnabled
                                || PlayerActivity.this.isFinishing()
                                || PlayerActivity.this.isDestroyed()) {
                            return;
                        }
                        PlayerActivity.this.displayLiveAiText(text);
                    }

                    @Override
                    public void onTranslationError(@NonNull String message, boolean fatalAuthError) {
                        if (!PlayerActivity.this.liveAiSubEnabled
                                || PlayerActivity.this.isFinishing()
                                || PlayerActivity.this.isDestroyed()) {
                            return;
                        }
                        if (fatalAuthError) {
                            PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
                            Toast.makeText((Context)PlayerActivity.this, message, Toast.LENGTH_LONG).show();
                        } else if (!PlayerActivity.this.liveAiErrorToasted) {
                            PlayerActivity.this.liveAiErrorToasted = true;
                            Toast.makeText((Context)PlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
        this.subtitleOffsetState.setUpcomingCuesListener(upcoming -> {
            LiveSubtitleTranslator active = PlayerActivity.this.liveSubtitleTranslator;
            if (PlayerActivity.this.liveAiSubEnabled && active == translator) {
                active.prefetch(upcoming);
            }
        });
        this.refreshEmbeddedSubtitleOffset();
        if (this.player != null) {
            CueGroup activeCues = this.player.getCurrentCues();
            if (activeCues != null && !activeCues.cues.isEmpty()) {
                this.handleLiveAiCues(activeCues);
            }
        }
        this.updateSubtitleButtonUI();
        if (showToast) {
            Toast.makeText((Context)this, R.string.subtitle_live_ai_enabled_toast, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean selectBestEmbeddedTextTrack() {
        if (this.player == null) return false;
        boolean hasSub = this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty());
        String activeName = this.currentSubtitleName;

        Tracks.Group bestGroup = null;
        int bestTrackIdx = -1;
        int bestPriority = 99;

        Tracks nowTracks = this.player.getCurrentTracks();
        for (Tracks.Group g : nowTracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; ++i) {
                if (!g.isTrackSupported(i)) continue;
                Format tf = g.getTrackFormat(i);
                boolean isExternal = (tf.id != null && tf.id.contains("myplyr_ext_sub"))
                        || (hasSub && activeName != null && tf.label != null && activeName.equals(tf.label));
                if (isExternal) continue;
                if (EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                        SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf))) continue;

                String lang = tf.language == null ? "" : tf.language.trim().toLowerCase(Locale.US);
                boolean isArabic = "ar".equals(lang) || "ara".equals(lang);
                boolean selected = g.isTrackSelected(i);
                int prio = selected ? (isArabic ? 2 : 0) : (isArabic ? 3 : 1);
                if (prio < bestPriority) {
                    bestPriority = prio;
                    bestGroup = g;
                    bestTrackIdx = i;
                }
            }
        }
        if (bestGroup == null || bestTrackIdx < 0) {
            return false;
        }
        this.player.setTrackSelectionParameters(
                this.player.getTrackSelectionParameters().buildUpon()
                        .setTrackTypeDisabled(3, false)
                        .clearOverridesOfType(3)
                        .addOverride(new TrackSelectionOverride(bestGroup.getMediaTrackGroup(), bestTrackIdx))
                        .build()
        );
        return true;
    }

    private void extractAndTranslateEmbeddedSubtitle(int embeddedTrackIndex, @NonNull String trackLabel) {
        if (ArabicContent.enabled()) {
            return;
        }
        if (!SrtAiTranslator.hasApiKey((Context)this)) {
            Toast.makeText((Context)this, R.string.player_pro_ai_translate_no_key, Toast.LENGTH_LONG).show();
            return;
        }
        if (!EmbeddedSubtitleExtractor.isExtractableMediaUrl(this.currentUrl, this.isCurrentStreamLive())) {
            Toast.makeText((Context)this, R.string.subtitle_extract_not_local, Toast.LENGTH_LONG).show();
            return;
        }
        if (this.activeExtractionTask != null) {
            this.activeExtractionTask.cancel();
            this.activeExtractionTask = null;
        }

        LinearLayout box = new LinearLayout((Context)this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = this.dpToPx(20.0f);
        box.setPadding(pad, pad, pad, pad);
        ProgressBar bar = new ProgressBar((Context)this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        TextView tvMsg = new TextView((Context)this);
        tvMsg.setPadding(0, this.dpToPx(10.0f), 0, 0);
        tvMsg.setTextColor(ContextCompat.getColor((Context)this, R.color.text));
        tvMsg.setText(R.string.subtitle_extracting_progress);
        box.addView(bar);
        box.addView(tvMsg);

        final boolean[] cancelled = {false};
        final AlertDialog extractDialog = new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.subtitle_extract_embed_ai)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(R.string.cancel, (d, w) -> {
                    cancelled[0] = true;
                    if (this.activeExtractionTask != null) {
                        this.activeExtractionTask.cancel();
                        this.activeExtractionTask = null;
                    }
                })
                .show();

        File outSrt = new File(new File(this.getCacheDir(), "subs"),
                "extracted_" + this.subtitleCacheKey() + ".srt");
        File directLocal = EmbeddedSubtitleExtractor.resolveLocalMediaFile(
                (Context)this, this.currentUrl, this.currentLocalPath);
        String effectiveExtractUrl = directLocal != null ? directLocal.getAbsolutePath() : this.currentUrl;
        this.activeExtractionTask = EmbeddedSubtitleExtractor.extractFromMediaUrlToSrt(
                (Context)this,
                effectiveExtractUrl,
                this.customHttpHeaders,
                embeddedTrackIndex,
                outSrt,
                new EmbeddedSubtitleExtractor.Callback() {
                    @Override
                    public void onSuccess(@NonNull File srtFile) {
                        PlayerActivity.this.activeExtractionTask = null;
                        if (extractDialog.isShowing()) {
                            extractDialog.dismiss();
                        }
                        if (cancelled[0] || PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                            return;
                        }
                        PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
                        PlayerActivity.this.writeSubtitleSrcFileFrom(srtFile);
                        PlayerActivity.this.currentSubtitleUri = Uri.fromFile(srtFile);
                        PlayerActivity.this.currentSubtitleName = trackLabel;
                        PlayerActivity.this.translateCurrentSubtitleWithAi();
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        PlayerActivity.this.activeExtractionTask = null;
                        if (extractDialog.isShowing()) {
                            extractDialog.dismiss();
                        }
                        if (!cancelled[0] && !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                            // فقط إذا اكتمل تحميل كامل جدول المسار النصي من البداية للنهاية دون اقتطاع نترجم النسخة الكاملة؛
                            // وإلا (سيرفر IPTV يمنع اتصالاً ثانياً) نفعّل الترجمة الفورية الذكية طوال الحلقة دون إتلاف بقيتها!
                            if (PlayerActivity.this.subtitleOffsetState.isBufferedTimelineComplete()) {
                                String fallbackBuffered = PlayerActivity.this.subtitleOffsetState
                                        .exportBufferedCuesAsSrt(1.0, 0L);
                                if (!fallbackBuffered.isEmpty()) {
                                    try {
                                        File parent = outSrt.getParentFile();
                                        if (parent != null && !parent.exists()) parent.mkdirs();
                                        try (FileOutputStream fos = new FileOutputStream(outSrt, false)) {
                                            fos.write(fallbackBuffered.getBytes(StandardCharsets.UTF_8));
                                        }
                                        PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
                                        PlayerActivity.this.writeSubtitleSrcFileFrom(outSrt);
                                        PlayerActivity.this.currentSubtitleUri = Uri.fromFile(outSrt);
                                        PlayerActivity.this.currentSubtitleName = trackLabel;
                                        PlayerActivity.this.translateCurrentSubtitleWithAi();
                                        return;
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                            PlayerActivity.this.setLiveAiSubtitleEnabled(true, false);
                            Toast.makeText((Context)PlayerActivity.this,
                                    T.tr("السيرفر يمنع فتح اتصال ثانٍ للاستخراج الكامل — تم تفعيل الترجمة الفورية بالذكاء الاصطناعي طوال الحلقة ✓", "The server blocks a second connection for full extraction — instant AI translation is now on for the whole episode ✓"),
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onCancelled() {
                        PlayerActivity.this.activeExtractionTask = null;
                        if (extractDialog.isShowing()) {
                            extractDialog.dismiss();
                        }
                    }
                }
        );
    }

    // =========================================================================
    // استوديو مزامنة وتشخيص ودمج الترجمة المباشر فوق الفيديو
    // =========================================================================

    private void resetSubtitleSyncEpisodeState() {
        this.hasExplicitSubAnchor1 = false;
        this.subAnchor1MediaUs = 0L;
        this.subAnchor1QueryUs = 0L;
        this.clearSubtitleSyncFeedbackHold();
        this.subtitleOffsetState.resetEpisodeSession();
        this.resetSubtitleAutoSyncSession();
        this.hideSubtitleSyncBar();
    }

    static boolean isSyncFeedbackHoldActive(long nowElapsedRealtimeMs, long holdUntilElapsedRealtimeMs) {
        return holdUntilElapsedRealtimeMs > 0L && nowElapsedRealtimeMs < holdUntilElapsedRealtimeMs;
    }

    private void clearSubtitleSyncFeedbackHold() {
        this.subSyncFeedbackHoldUntilRealtimeMs = 0L;
        this.subSyncFeedbackBadge = null;
        this.subSyncFeedbackBadgeColorRes = 0;
        this.subSyncFeedbackDetail = null;
    }

    private void pinSubtitleSyncBarFeedback(@Nullable String badgeText,
                                            int badgeColorRes,
                                            @Nullable String detailText,
                                            long holdDurationMs) {
        this.subSyncFeedbackHoldUntilRealtimeMs = SystemClock.elapsedRealtime() + Math.max(0L, holdDurationMs);
        this.subSyncFeedbackBadge = badgeText;
        this.subSyncFeedbackBadgeColorRes = badgeColorRes;
        this.subSyncFeedbackDetail = detailText;
        if (this.isSubtitleSyncBarVisible()) {
            if (badgeText != null && this.tvSubSyncBadge != null) {
                this.tvSubSyncBadge.setText(badgeText);
                if (badgeColorRes != 0) {
                    int color = badgeColorRes == R.color.accent_light
                            ? this.activeSecondaryColor()
                            : ContextCompat.getColor((Context)this, badgeColorRes);
                    this.tvSubSyncBadge.setTextColor(color);
                }
            }
            if (detailText != null && this.tvSubSyncDetail != null) {
                this.tvSubSyncDetail.setText(detailText);
            }
        }
    }

    private void nudgeSubtitleOffsetFromSyncBar(long deltaMs) {
        this.shiftSubtitleOffset(deltaMs);
        String dirNote = deltaMs < 0L
                ? T.tr("قُدّمت الترجمة لتظهر أبكر مع الكلام", "Subtitle moved earlier so it shows before the speech")
                : T.tr("أُخّرت الترجمة لتنتظر الكلام", "Subtitle moved later so it waits for the speech");
        this.pinSubtitleSyncBarFeedback(
                null,
                0,
                dirNote + T.tr(" · الإزاحة الآن: ", " · Offset now: ") + SubtitleTextUtil.formatOffset(this.subtitleOffsetMs) + T.tr(" (اضغط الرقم للتصفير)", " (tap the number to reset)"),
                2800L);
    }

    private void initSubtitleSyncBar() {
        this.layoutSubtitleSyncBar = this.findViewById(R.id.layout_subtitle_sync_bar);
        this.tvSubSyncBadge = (TextView)this.findViewById(R.id.tv_sub_sync_badge);
        this.tvSubSyncDetail = (TextView)this.findViewById(R.id.tv_sub_sync_detail);
        this.tvSubSyncReadout = (TextView)this.findViewById(R.id.tv_sub_sync_readout);
        this.btnSubSyncAuto = (TextView)this.findViewById(R.id.btn_sub_sync_auto);
        if (this.layoutSubtitleSyncBar == null) {
            return;
        }
        UiPolish.enableTabularNums(this.tvSubSyncReadout);
        if (this.btnSubSyncAuto != null) {
            this.updateSubtitleAutoSyncPill();
            UiPolish.attachSpringTouch(this.btnSubSyncAuto);
            this.btnSubSyncAuto.setOnClickListener(v -> {
                performLightHaptic(v);
                if (this.settingsStore == null) {
                    return;
                }
                boolean next = !this.settingsStore.isSubtitleAutoSyncEnabled();
                this.settingsStore.setSubtitleAutoSyncEnabled(next);
                if (next) {
                    this.resetSubtitleAutoSyncSession();
                }
                this.updateSubtitleAutoSyncPill();
                if (next) {
                    this.pinSubtitleSyncBarFeedback(
                            T.tr("🤖 المزامنة التلقائية شغالة ✓", "🤖 Auto sync is on ✓"),
                            R.color.status_ok_text,
                            T.tr("التطبيق رح يطابق الترجمة مع كلام الممثلين لحاله كل بضع ثوانٍ — حتى لو سرّعت الحلقة ×2", "The app will match the subtitle to the actors' voices on its own every few seconds — even at ×2 playback"),
                            4500L);
                } else {
                    this.pinSubtitleSyncBarFeedback(
                            T.tr("المزامنة التلقائية متوقفة", "Auto sync is off"),
                            R.color.text_secondary,
                            T.tr("الضبط صار يدوي: الترجمة بتطلع بعد الكلام؟ اضغط −  ·  قبل الكلام؟ اضغط +", "Now manual: subtitle shows after the speech? Tap −  ·  before the speech? Tap +"),
                            4500L);
                }
            });
        }

        View btnClose = this.findViewById(R.id.btn_sub_sync_close);
        if (btnClose != null) {
            UiPolish.attachSpringTouch(btnClose);
            btnClose.setOnClickListener(v -> {
                performLightHaptic(v);
                this.hideSubtitleSyncBar();
            });
        }
        View btnMinus1s = this.findViewById(R.id.btn_sub_minus_1s);
        if (btnMinus1s != null) {
            UiPolish.attachSpringTouch(btnMinus1s);
            btnMinus1s.setOnClickListener(v -> {
                performLightHaptic(v);
                this.nudgeSubtitleOffsetFromSyncBar(-1000L);
            });
        }
        View btnMinus200 = this.findViewById(R.id.btn_sub_minus_200ms);
        if (btnMinus200 != null) {
            UiPolish.attachSpringTouch(btnMinus200);
            btnMinus200.setOnClickListener(v -> {
                performLightHaptic(v);
                this.nudgeSubtitleOffsetFromSyncBar(-200L);
            });
        }
        View btnPlus200 = this.findViewById(R.id.btn_sub_plus_200ms);
        if (btnPlus200 != null) {
            UiPolish.attachSpringTouch(btnPlus200);
            btnPlus200.setOnClickListener(v -> {
                performLightHaptic(v);
                this.nudgeSubtitleOffsetFromSyncBar(200L);
            });
        }
        View btnPlus1s = this.findViewById(R.id.btn_sub_plus_1s);
        if (btnPlus1s != null) {
            UiPolish.attachSpringTouch(btnPlus1s);
            btnPlus1s.setOnClickListener(v -> {
                performLightHaptic(v);
                this.nudgeSubtitleOffsetFromSyncBar(1000L);
            });
        }
        if (this.tvSubSyncReadout != null) {
            UiPolish.attachSpringTouch(this.tvSubSyncReadout);
            this.tvSubSyncReadout.setOnClickListener(v -> {
                performLightHaptic(v);
                this.resetSubtitleOffset();
                this.pinSubtitleSyncBarFeedback(
                        T.tr("تمت إعادة الضبط للوضع الأصلي ✓", "Reset to the original settings ✓"),
                        R.color.status_ok_text,
                        T.tr("تم تصفير التوقيت والسرعة إلى الوضع الأصلي (0.00s · 1.000×)", "Timing and speed cleared to the original settings (0.00s · 1.000×)"),
                        3800L);
            });
            this.tvSubSyncReadout.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showCustomSubtitleOffsetDialog();
                return true;
            });
        }
        View btnVoice = this.findViewById(R.id.btn_sub_sync_voice);
        if (btnVoice != null) {
            UiPolish.attachSpringTouch(btnVoice);
            btnVoice.setOnClickListener(v -> {
                performLightHaptic(v);
                this.performOneTapVoiceSync();
            });
        }
        View btnLockDrift = this.findViewById(R.id.btn_sub_sync_lock_drift);
        if (btnLockDrift != null) {
            UiPolish.attachSpringTouch(btnLockDrift);
            btnLockDrift.setOnClickListener(v -> {
                performLightHaptic(v);
                this.performProgressiveDriftLock();
            });
            btnLockDrift.setOnLongClickListener(v -> {
                performLightHaptic(v);
                this.showSubtitleFpsDriftDialog();
                return true;
            });
        }
        View btnMerge = this.findViewById(R.id.btn_sub_sync_merge);
        if (btnMerge != null) {
            UiPolish.attachSpringTouch(btnMerge);
            btnMerge.setOnClickListener(v -> {
                performLightHaptic(v);
                this.performEpisodeSubtitleMerge(0);
            });
        }
    }

    private void updateSubtitleAutoSyncPill() {
        if (this.btnSubSyncAuto == null) {
            return;
        }
        boolean enabled = this.settingsStore == null || this.settingsStore.isSubtitleAutoSyncEnabled();
        this.btnSubSyncAuto.setText(enabled ? T.tr("🤖 تلقائي ✓", "🤖 Auto ✓") : T.tr("🤖 تلقائي ✗", "🤖 Auto ✗"));
        this.btnSubSyncAuto.setTextColor(ContextCompat.getColor(
                (Context)this, enabled ? R.color.status_ok_text : R.color.text_secondary));
    }

    private boolean isSubtitleSyncBarVisible() {
        return this.layoutSubtitleSyncBar != null
                && this.subtitleSyncBarVisible
                && this.layoutSubtitleSyncBar.getVisibility() == View.VISIBLE;
    }

    private void toggleSubtitleSyncBar() {
        if (this.isSubtitleSyncBarVisible()) {
            this.hideSubtitleSyncBar();
        } else {
            this.showSubtitleSyncBar();
        }
    }

    private void autoEnableBestSubtitleForSyncIfNeeded() {
        if (this.player == null || this.hasAnyActiveSubtitle() || this.isCurrentStreamLive()) {
            return;
        }
        if (this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())) {
            this.player.setTrackSelectionParameters(
                    this.player.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(3, false)
                            .clearOverridesOfType(3)
                            .build());
            this.updateSubtitleButtonUI();
            return;
        }
        Tracks.Group bestGroup = null;
        int bestIdx = -1;
        int bestPriority = 99;
        Tracks nowTracks = this.player.getCurrentTracks();
        for (Tracks.Group g : nowTracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                Format tf = g.getTrackFormat(i);
                boolean isBitmap = EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                        SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf));
                String lang = tf.language == null ? "" : tf.language.trim().toLowerCase(Locale.US);
                boolean isArabic = "ar".equals(lang) || "ara".equals(lang);
                int prio = isArabic ? (isBitmap ? 2 : 0) : (isBitmap ? 3 : 1);
                if (prio < bestPriority) {
                    bestPriority = prio;
                    bestGroup = g;
                    bestIdx = i;
                }
            }
        }
        if (bestGroup != null && bestIdx >= 0) {
            Format chosenFmt = bestGroup.getTrackFormat(bestIdx);
            String scopeKey = this.trackPrefScopeKey();
            if (!scopeKey.isEmpty() && this.isEmbeddedSubtitleFormat(chosenFmt)) {
                String token = PlayerActivity.embeddedTrackPrefToken(chosenFmt);
                if (!token.isEmpty()) {
                    PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, token);
                }
            }
            this.player.setTrackSelectionParameters(
                    this.player.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(3, false)
                            .clearOverridesOfType(3)
                            .addOverride(new TrackSelectionOverride(bestGroup.getMediaTrackGroup(), bestIdx))
                            .build());
            this.refreshEmbeddedSubtitleOffset();
            this.updateSubtitleButtonUI();
        }
    }

    private void showSubtitleSyncBar() {
        if (this.layoutSubtitleSyncBar == null) {
            return;
        }
        this.autoEnableBestSubtitleForSyncIfNeeded();
        if (this.isControlsVisible) {
            this.hideControls();
        }
        this.refreshEmbeddedSubtitleOffset();
        this.updateSubtitleSyncReadout();
        this.updateSubtitleAutoSyncPill();
        this.subtitleSyncBarVisible = true;
        UiPolish.animateVisibility(this.layoutSubtitleSyncBar, true, -this.dpToPx(20.0f));
        this.syncOverlayBackCallbackState();
        this.updateSubtitleSyncQuickButtonUI();
        this.refreshSubtitleSyncBarLive();
    }

    private void updateSubtitleSyncBarVerticalPosition() {
        if (this.layoutSubtitleSyncBar == null
                || !this.subtitleSyncBarVisible
                || this.layoutSubtitleSyncBar.getVisibility() != View.VISIBLE) {
            return;
        }
        float targetY = 0.0f;
        if (this.isControlsVisible) {
            int topBarH = (this.topBar != null && this.topBar.getHeight() > 0)
                    ? this.topBar.getHeight()
                    : this.dpToPx(96.0f);
            targetY = (float) Math.max(this.dpToPx(68.0f), topBarH - this.dpToPx(4.0f));
        }
        this.layoutSubtitleSyncBar.animate().cancel();
        this.layoutSubtitleSyncBar.animate()
                .alpha(1.0f)
                .translationY(targetY)
                .setDuration(180L)
                .setInterpolator(new FastOutSlowInInterpolator())
                .withEndAction(null)
                .start();
    }

    private void hideSubtitleSyncBar() {
        this.subSyncRefreshHandler.removeCallbacks(this.subSyncRefreshRunnable);
        this.clearSubtitleSyncFeedbackHold();
        this.subtitleSyncBarVisible = false;
        if (this.layoutSubtitleSyncBar != null && this.layoutSubtitleSyncBar.getVisibility() == View.VISIBLE) {
            UiPolish.animateVisibility(this.layoutSubtitleSyncBar, false, -this.dpToPx(20.0f));
        }
        this.syncOverlayBackCallbackState();
        this.updateSubtitleSyncQuickButtonUI();
    }

    private void updateSubtitleSyncReadout() {
        if (this.tvSubSyncReadout != null) {
            String offStr = SubtitleTextUtil.formatOffset(this.subtitleOffsetMs);
            String scaleStr = SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(this.subtitleScaleFactor);
            this.tvSubSyncReadout.setText(offStr + " · " + scaleStr);
        }
        this.updateSubtitleSyncQuickButtonUI();
    }

    private boolean hasAnyActiveSubtitle() {
        if (this.liveAiSubEnabled || this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty())) {
            return true;
        }
        if (this.player == null) return false;
        if (this.player.getTrackSelectionParameters().disabledTrackTypes.contains(3)) {
            return false;
        }
        Tracks t = this.player.getCurrentTracks();
        for (Tracks.Group g : t.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; i++) {
                if (g.isTrackSelected(i)) return true;
            }
        }
        return false;
    }

    @NonNull
    private SubtitleSyncEngine.SpeechAlignmentResult computeCurrentVoiceAlignment(long maxLagMs) {
        long mediaPosUs = this.player != null
                ? Math.max(0L, this.player.getCurrentPosition()) * 1000L
                : this.subtitleOffsetState.getLastRendererMediaPosUs();
        long minOnsetUs = Math.max(0L, mediaPosUs - 50_000_000L);
        long maxOnsetUs = mediaPosUs + 4_000_000L;
        SubtitleSyncEngine.OnsetSnapshot onsets =
                this.subtitleOffsetState.getSpeechTracker().getRecentOnsets(minOnsetUs, maxOnsetUs);
        long[] cueStartsUs = this.subtitleOffsetState.getCueMediaStartTimesSnapshot();
        long effectiveCurOffsetMs = this.effectiveLiveOffsetMsForEngine();
        return SubtitleSyncEngine.alignSubtitlesToSpeech(
                onsets,
                cueStartsUs,
                mediaPosUs,
                effectiveCurOffsetMs,
                this.subtitleScaleFactor,
                maxLagMs);
    }

    @NonNull
    private SubtitleSyncEngine.ScaleAndOffsetAlignmentResult computeCurrentVoiceAndScaleAlignment(long maxLagMs) {
        long mediaPosUs = this.player != null
                ? Math.max(0L, this.player.getCurrentPosition()) * 1000L
                : this.subtitleOffsetState.getLastRendererMediaPosUs();
        long minOnsetUs = Math.max(0L, mediaPosUs - 50_000_000L);
        long maxOnsetUs = mediaPosUs + 4_000_000L;
        SubtitleSyncEngine.OnsetSnapshot onsets =
                this.subtitleOffsetState.getSpeechTracker().getRecentOnsets(minOnsetUs, maxOnsetUs);
        long[] cueStartsUs = this.subtitleOffsetState.getCueMediaStartTimesSnapshot();
        long effectiveCurOffsetMs = this.effectiveLiveOffsetMsForEngine();
        return SubtitleSyncEngine.alignSubtitlesToSpeechAndScale(
                onsets,
                cueStartsUs,
                mediaPosUs,
                effectiveCurOffsetMs,
                this.subtitleScaleFactor,
                maxLagMs);
    }

    private long effectiveLiveOffsetMsForEngine() {
        if (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss()) {
            return this.subtitleOffsetMs;
        }
        return this.subtitleOffsetMs - this.bakedExternalSubtitleOffsetMs;
    }

    private void refreshSubtitleSyncBarLive() {
        this.subSyncRefreshHandler.removeCallbacks(this.subSyncRefreshRunnable);
        if (!this.isSubtitleSyncBarVisible() || this.isFinishing() || this.isDestroyed()) {
            return;
        }
        this.updateSubtitleSyncReadout();
        boolean holdActive = isSyncFeedbackHoldActive(
                SystemClock.elapsedRealtime(), this.subSyncFeedbackHoldUntilRealtimeMs);
        if (!holdActive && this.subSyncFeedbackHoldUntilRealtimeMs != 0L) {
            this.clearSubtitleSyncFeedbackHold();
        }
        boolean hasSub = this.hasAnyActiveSubtitle();
        long posMs = this.player != null ? Math.max(0L, this.player.getCurrentPosition()) : 0L;
        float speed = this.effectivePlaybackSpeed();
        SubtitleSyncEngine.SpeechAlignmentResult voiceCheck = hasSub
                ? this.computeCurrentVoiceAlignment(12_000L)
                : null;
        SubtitleSyncEngine.SyncDiagnosis diag = SubtitleSyncEngine.diagnose(
                hasSub,
                this.subtitleOffsetState.getBufferedCueCount(),
                this.droppedVideoFrames,
                speed,
                posMs,
                this.subtitleOffsetMs,
                this.subtitleScaleFactor,
                voiceCheck);
        if (this.tvSubSyncBadge != null) {
            if (holdActive && this.subSyncFeedbackBadge != null) {
                this.tvSubSyncBadge.setText(this.subSyncFeedbackBadge);
                if (this.subSyncFeedbackBadgeColorRes != 0) {
                    int color = this.subSyncFeedbackBadgeColorRes == R.color.accent_light
                            ? this.activeSecondaryColor()
                            : ContextCompat.getColor((Context)this, this.subSyncFeedbackBadgeColorRes);
                    this.tvSubSyncBadge.setTextColor(color);
                }
            } else {
                this.tvSubSyncBadge.setText(diag.badgeText);
                int badgeColor = !diag.playerHealthy
                        ? ContextCompat.getColor((Context)this, R.color.status_blocked_text)
                        : (diag.needsVoiceSync
                                ? this.activeSecondaryColor()
                                : ContextCompat.getColor((Context)this, R.color.status_ok_text));
                this.tvSubSyncBadge.setTextColor(badgeColor);
            }
        }
        if (this.tvSubSyncDetail != null) {
            if (holdActive && this.subSyncFeedbackDetail != null) {
                this.tvSubSyncDetail.setText(this.subSyncFeedbackDetail);
            } else {
                this.tvSubSyncDetail.setText(diag.detailText);
            }
        }
        this.subSyncRefreshHandler.postDelayed(this.subSyncRefreshRunnable, 1500L);
    }

    private long autoSyncMediaPosUs() {
        return this.player != null ? Math.max(0L, this.player.getCurrentPosition()) * 1000L : 0L;
    }

    private void resetSubtitleAutoSyncSession() {
        this.subtitleAutoSync.reset();
        this.autoSyncToastShownThisSession = false;
    }

    private void maybeRunSubtitleAutoSync() {
        if (this.player == null
                || this.settingsStore == null
                || !this.settingsStore.isSubtitleAutoSyncEnabled()
                || !this.player.isPlaying()
                || this.player.getPlaybackState() != Player.STATE_READY
                || this.isUserSeeking
                || this.isCurrentStreamLive()
                || !this.hasAnyActiveSubtitle()
                || this.subtitleOffsetState.getBufferedCueCount() < 4) {
            return;
        }
        long pos = this.autoSyncMediaPosUs();
        if (!this.subtitleAutoSync.shouldCheck(pos)) {
            return;
        }
        SubtitleSyncEngine.SpeechAlignmentResult res =
                this.computeCurrentVoiceAlignment(SubtitleAutoSync.VOICE_SEARCH_LAG_MS);
        long cur = this.effectiveLiveOffsetMsForEngine();
        SubtitleAutoSync.Decision d = this.subtitleAutoSync.evaluate(
                pos,
                res.found,
                res.recommendedOffsetMs,
                res.matchedPairs,
                res.confidence,
                cur,
                this.subtitleScaleFactor);
        if (d.action == SubtitleAutoSync.ACTION_NONE) {
            return;
        }
        if (d.action == SubtitleAutoSync.ACTION_SCALE_AND_OFFSET) {
            this.applySubtitleScaleFactor(d.scaleFactor, false);
        }
        long target = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                ? d.engineOffsetMs
                : (d.engineOffsetMs + this.bakedExternalSubtitleOffsetMs);
        this.applySubtitleOffsetValue(target, false);
        this.announceSubtitleAutoSync(d);
    }

    private void announceSubtitleAutoSync(@NonNull SubtitleAutoSync.Decision d) {
        String msg;
        if (d.action == SubtitleAutoSync.ACTION_SCALE_AND_OFFSET) {
            msg = T.tr("⏱ اكتشفنا أن ملف الترجمة معمول لنسخة بسرعة مختلفة وصحّحناه تلقائياً لنهاية الحلقة (", "⏱ We found the subtitle was timed for a different speed and corrected it automatically to the end of the episode (")
                    + SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(d.scaleFactor) + ")";
        } else {
            double sec = (double) Math.abs(d.deltaMs) / 1000.0;
            if (d.deltaMs < 0L) {
                msg = String.format(Locale.US, T.tr("⏱ كانت الترجمة متأخرة عن الكلام — قدّمناها %.1f ث تلقائياً", "⏱ The subtitle was behind the speech — moved it earlier by %.1f s automatically"), sec);
            } else {
                msg = String.format(Locale.US, T.tr("⏱ كانت الترجمة سابقة للكلام — أخّرناها %.1f ث تلقائياً", "⏱ The subtitle was ahead of the speech — moved it later by %.1f s automatically"), sec);
            }
        }
        if (this.isSubtitleSyncBarVisible()) {
            this.pinSubtitleSyncBarFeedback(T.tr("🤖 تصحيح تلقائي ✓", "🤖 Auto correction ✓"), R.color.status_ok_text, msg, 4000L);
        } else if (!this.autoSyncToastShownThisSession
                || d.action == SubtitleAutoSync.ACTION_SCALE_AND_OFFSET
                || Math.abs(d.deltaMs) >= 1500L) {
            Toast.makeText((Context)this, msg, Toast.LENGTH_SHORT).show();
            this.autoSyncToastShownThisSession = true;
        }
    }

    private void performOneTapVoiceSync() {
        if (!this.hasAnyActiveSubtitle()) {
            Toast.makeText((Context)this, T.tr("فعّل مسار ترجمة أولاً لمزامنته مع الصوت", "Enable a subtitle track first to sync it with the audio"), Toast.LENGTH_SHORT).show();
            return;
        }
        SubtitleSyncEngine.ScaleAndOffsetAlignmentResult res =
                this.computeCurrentVoiceAndScaleAlignment(SubtitleSyncEngine.DEFAULT_VOICE_SEARCH_LAG_MS);
        if (!res.found) {
            if (this.isSubtitleSyncBarVisible()) {
                this.pinSubtitleSyncBarFeedback(
                        T.tr("بانتظار جملتي حوار للمطابقة الصوتية…", "Waiting for two dialogue lines for the audio match…"),
                        R.color.accent_light,
                        res.arabicMessage,
                        4500L);
            } else {
                Toast.makeText((Context)this, res.arabicMessage, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (res.scaleChanged) {
            this.applySubtitleScaleFactor(res.recommendedScaleFactor, false);
        }
        long targetUserOffsetMs = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                ? res.recommendedOffsetMs
                : (res.recommendedOffsetMs + this.bakedExternalSubtitleOffsetMs);
        this.applySubtitleOffsetValue(targetUserOffsetMs, false);
        if (this.isSubtitleSyncBarVisible()) {
            this.pinSubtitleSyncBarFeedback(
                    res.scaleChanged
                            ? T.tr("تم كشف سرعة النسخة ومطابقة الصوت ✓", "Release speed detected and audio matched ✓")
                            : T.tr("تمت المطابقة مع صوت الممثلين ✓", "Matched to the actors' voices ✓"),
                    R.color.status_ok_text,
                    res.arabicMessage,
                    4800L);
        } else {
            Toast.makeText((Context)this, res.arabicMessage, Toast.LENGTH_SHORT).show();
        }
    }

    private void performProgressiveDriftLock() {
        if (!this.hasAnyActiveSubtitle() || this.player == null) {
            Toast.makeText((Context)this, T.tr("فعّل الترجمة أولاً لتثبيت سرعتها مع الحلقة", "Enable the subtitle first to lock its speed to the episode"), Toast.LENGTH_SHORT).show();
            return;
        }
        long posMs = Math.max(0L, this.player.getCurrentPosition());
        long mediaPosUs = posMs * 1000L;
        long curEngineOffsetMs = this.effectiveLiveOffsetMsForEngine();

        // إذا كان المستخدم ما يزال في أول الحلقة (< 45 ثانية) نحفظ النقطة المرجعية الأولى
        if (mediaPosUs < 45_000_000L) {
            this.subAnchor1MediaUs = mediaPosUs;
            this.subAnchor1QueryUs = Math.round((double) mediaPosUs * this.subtitleScaleFactor) - curEngineOffsetMs * 1000L;
            this.hasExplicitSubAnchor1 = true;
            String msg = T.tr("تم حفظ نقطة البداية ✓ — عند التقدم في الحلقة إذا انزاحت الترجمة اضغط الزر مجدداً لقفلها لنهاية الحلقة", "Start point saved ✓ — if the subtitle drifts as the episode advances, tap the button again to lock it to the end of the episode");
            if (this.isSubtitleSyncBarVisible()) {
                this.pinSubtitleSyncBarFeedback(
                        T.tr("تم حفظ نقطة البداية المرجعية ✓", "Reference start point saved ✓"),
                        R.color.status_ok_text,
                        msg,
                        5000L);
            } else {
                Toast.makeText((Context)this, msg, Toast.LENGTH_LONG).show();
            }
            return;
        }

        long anchorMediaUs = this.hasExplicitSubAnchor1 ? this.subAnchor1MediaUs : 0L;
        long anchorQueryUs = this.hasExplicitSubAnchor1 ? this.subAnchor1QueryUs : 0L;
        long spanFromAnchorUs = mediaPosUs - anchorMediaUs;
        long curQueryAtPosUs = Math.round((double) mediaPosUs * this.subtitleScaleFactor) - curEngineOffsetMs * 1000L;
        double impliedScaleFromAnchor = spanFromAnchorUs > 0L
                ? ((double) (curQueryAtPosUs - anchorQueryUs) / (double) spanFromAnchorUs)
                : this.subtitleScaleFactor;
        boolean noSecondPointAdjustmentYet = Math.abs(impliedScaleFromAnchor - this.subtitleScaleFactor) < 0.0004
                && Math.abs(this.subtitleScaleFactor - SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT) < 0.0003;

        // إذا لم يُعدّل المستخدم التوقيت بعد عند هذا الموضع المتقدم، نحاول أولاً الكشف المشترك للسرعة + الصوت بنقرة واحدة!
        if (noSecondPointAdjustmentYet) {
            SubtitleSyncEngine.ScaleAndOffsetAlignmentResult autoJoint =
                    this.computeCurrentVoiceAndScaleAlignment(SubtitleSyncEngine.DEFAULT_VOICE_SEARCH_LAG_MS);
            if (autoJoint.found && autoJoint.scaleChanged) {
                this.applySubtitleScaleFactor(autoJoint.recommendedScaleFactor, false);
                long targetUserOffsetMs = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                        ? autoJoint.recommendedOffsetMs
                        : (autoJoint.recommendedOffsetMs + this.bakedExternalSubtitleOffsetMs);
                this.applySubtitleOffsetValue(targetUserOffsetMs, false);
                if (this.isSubtitleSyncBarVisible()) {
                    this.pinSubtitleSyncBarFeedback(
                            T.tr("تم قفل سرعة الترجمة لنهاية الحلقة ✓", "Subtitle speed locked to the end of the episode ✓"),
                            R.color.status_ok_text,
                            autoJoint.arabicMessage,
                            5000L);
                } else {
                    Toast.makeText((Context)this, autoJoint.arabicMessage, Toast.LENGTH_LONG).show();
                }
                return;
            }
            long anchorOffsetMs = Math.round((double) anchorMediaUs * this.subtitleScaleFactor - (double) anchorQueryUs) / 1000L;
            if (autoJoint.found && Math.abs(autoJoint.recommendedOffsetMs - anchorOffsetMs) >= 180L) {
                long targetUserOffsetMs = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                        ? autoJoint.recommendedOffsetMs
                        : (autoJoint.recommendedOffsetMs + this.bakedExternalSubtitleOffsetMs);
                this.applySubtitleOffsetValue(targetUserOffsetMs, false);
                curEngineOffsetMs = this.effectiveLiveOffsetMsForEngine();
            } else {
                this.showOneTapProgressiveDriftDirectionPicker();
                return;
            }
        }

        SubtitleSyncEngine.DriftLockResult lockRes = SubtitleSyncEngine.solveProgressiveDrift(
                anchorMediaUs,
                anchorQueryUs,
                mediaPosUs,
                this.subtitleScaleFactor,
                curEngineOffsetMs);

        if (!lockRes.success) {
            if (this.isSubtitleSyncBarVisible()) {
                this.pinSubtitleSyncBarFeedback(
                        T.tr("تنبيه تثبيت السرعة التدريجية", "Progressive speed lock notice"),
                        R.color.accent_light,
                        lockRes.arabicMessage,
                        5000L);
            } else {
                Toast.makeText((Context)this, lockRes.arabicMessage, Toast.LENGTH_LONG).show();
            }
            return;
        }

        long finalUserOffsetMs = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                ? lockRes.offsetMs
                : (lockRes.offsetMs + this.bakedExternalSubtitleOffsetMs);
        this.applySubtitleScaleFactor(lockRes.scaleFactor, false);
        this.applySubtitleOffsetValue(finalUserOffsetMs, false);

        if (this.isSubtitleSyncBarVisible()) {
            this.pinSubtitleSyncBarFeedback(
                    T.tr("تم قفل سرعة الترجمة لنهاية الحلقة ✓", "Subtitle speed locked to the end of the episode ✓"),
                    R.color.status_ok_text,
                    lockRes.arabicMessage,
                    5000L);
        } else {
            Toast.makeText((Context)this, lockRes.arabicMessage, Toast.LENGTH_LONG).show();
        }
    }

    private void showOneTapProgressiveDriftDirectionPicker() {
        CharSequence[] items = new CharSequence[]{
                T.tr("الترجمة صارت تتأخر عن الكلام مع التقدم (23.976 → 25 fps)", "The subtitle now falls behind the speech as it advances (23.976 → 25 fps)"),
                T.tr("الترجمة صارت تسبق الكلام مع التقدم (25 → 23.976 fps)", "The subtitle now runs ahead of the speech as it advances (25 → 23.976 fps)"),
                T.tr("خيارات سرعة الإطارات المتقدمة...", "Advanced frame-rate options...")
        };
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(T.tr("كانت زابطة بأول الحلقة — كيف انزاحت الآن؟", "It was locked at the start of the episode — how did it drift now?"))
                .setItems(items, (d, which) -> {
                    if (which == 0 || which == 1) {
                        this.subtitleAutoSync.suspendByUser(this.autoSyncMediaPosUs());
                        double chosenScale = which == 0
                                ? SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25
                                : SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976;
                        this.applySubtitleScaleFactor(chosenScale, false);
                        if (this.hasExplicitSubAnchor1) {
                            long anchoredEngineOffMs = (Math.round((double) this.subAnchor1MediaUs * chosenScale)
                                    - this.subAnchor1QueryUs) / 1000L;
                            long targetUserOffMs = (this.subtitleOffsetIsEmbedded || this.isCurrentExternalSubtitleAss())
                                    ? anchoredEngineOffMs
                                    : (anchoredEngineOffMs + this.bakedExternalSubtitleOffsetMs);
                            this.applySubtitleOffsetValue(targetUserOffMs, false);
                        }
                        String detail = which == 0
                                ? T.tr("تم تسريع الترجمة +4.27% (23.976→25) وقفلها لنهاية الحلقة ✓", "Subtitle sped up +4.27% (23.976→25) and locked to the end of the episode ✓")
                                : T.tr("تم تبطيء الترجمة −4.10% (25→23.976) وقفلها لنهاية الحلقة ✓", "Subtitle slowed down −4.10% (25→23.976) and locked to the end of the episode ✓");
                        if (this.isSubtitleSyncBarVisible()) {
                            this.pinSubtitleSyncBarFeedback(
                                    T.tr("تم قفل سرعة الترجمة لنهاية الحلقة ✓", "Subtitle speed locked to the end of the episode ✓"),
                                    R.color.status_ok_text,
                                    detail,
                                    5000L);
                        } else {
                            Toast.makeText((Context)this, detail, Toast.LENGTH_LONG).show();
                        }
                    } else {
                        this.showSubtitleFpsDriftDialog();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private int findSelectedOrFirstEmbeddedTextStreamOrdinal() {
        if (this.player == null) return 0;
        boolean hasExt = this.currentSubtitleUri != null
                || (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty());
        String activeName = this.currentSubtitleName;
        int containerSubIdx = 0;
        int firstTextOrdinal = 0;
        boolean foundFirst = false;
        Tracks nowTracks = this.player.getCurrentTracks();
        for (Tracks.Group g : nowTracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; i++) {
                Format tf = g.getTrackFormat(i);
                boolean isExt = PlayerActivity.isExternalSubtitleTrack(tf, hasExt, activeName);
                if (isExt) continue;
                int ord = containerSubIdx++;
                if (EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                        SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(tf))) {
                    continue;
                }
                if (!foundFirst) {
                    firstTextOrdinal = ord;
                    foundFirst = true;
                }
                if (g.isTrackSelected(i)) {
                    return ord;
                }
            }
        }
        return firstTextOrdinal;
    }

    @Nullable
    private String readCurrentExternalSubtitleRawText() {
        try {
            File src = this.subtitleSrcFile();
            if (src.exists() && src.length() > 0L) {
                return SubtitleTextUtil.readFile(src);
            }
            if (this.currentSubtitleUri != null && "file".equalsIgnoreCase(this.currentSubtitleUri.getScheme())) {
                String p = this.currentSubtitleUri.getPath();
                if (p != null) {
                    File f = new File(p);
                    if (f.exists() && f.length() > 0L) {
                        return SubtitleTextUtil.readFile(f);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void persistSelectedEmbeddedTrackPreferenceIfAny() {
        if (this.player == null) {
            return;
        }
        String scopeKey = this.trackPrefScopeKey();
        if (scopeKey.isEmpty()) {
            return;
        }
        Tracks nowTracks = this.player.getCurrentTracks();
        for (Tracks.Group g : nowTracks.getGroups()) {
            if (g.getType() != 3) continue;
            for (int i = 0; i < g.length; i++) {
                if (g.isTrackSelected(i)) {
                    Format selFmt = g.getTrackFormat(i);
                    if (this.isEmbeddedSubtitleFormat(selFmt)) {
                        String token = PlayerActivity.embeddedTrackPrefToken(selFmt);
                        if (!token.isEmpty()) {
                            PlaybackPrefs.get((Context)this).setEmbeddedSubTrackFor(scopeKey, token);
                        }
                    }
                }
            }
        }
    }

    private void performEpisodeSubtitleMerge(int fallbackEmbeddedStreamIdx) {
        if (!this.hasAnyActiveSubtitle()) {
            Toast.makeText((Context)this, T.tr("اختر أو فعّل ترجمة أولاً لدمجها مع الحلقة", "Select or enable a subtitle first to merge it into the episode"), Toast.LENGTH_SHORT).show();
            return;
        }
        this.persistSubtitleOffset();
        this.persistSubtitleScaleFactor();
        if (!this.subtitleOffsetIsEmbedded) {
            this.persistSeriesScaleFactorIfApplicable(this.subtitleScaleFactor);
        }

        final File localVideo = EmbeddedSubtitleExtractor.resolveLocalMediaFile(
                (Context)this, this.currentUrl, this.currentLocalPath);
        final boolean canMuxDirectLocal = localVideo != null
                && SubtitleSyncEngine.isMuxSupportedContainer(localVideo);
        final boolean canMuxContentStream = !canMuxDirectLocal
                && localVideo == null
                && EmbeddedSubtitleExtractor.isContentMediaUri(this.currentUrl)
                && !this.isCurrentStreamLive();
        final String contentMuxUrl = canMuxContentStream ? this.currentUrl : null;

        String externalRaw = !this.subtitleOffsetIsEmbedded ? this.readCurrentExternalSubtitleRawText() : null;
        final SubtitleOffsetRenderersFactory.CueTextMapper aiMapper =
                (this.liveAiSubEnabled && this.liveSubtitleTranslator != null)
                        ? this.liveSubtitleTranslator::getCached
                        : null;

        // الحالة 1: ملف فيديو محلي أو content:// على الجهاز => دمج حقيقي داخل حاوية الفيديو (MP4/MKV) ليصبحا ملفاً واحداً!
        if (canMuxDirectLocal || canMuxContentStream) {
            final File muxTargetLocal = canMuxDirectLocal ? localVideo : null;
            if (externalRaw != null && !externalRaw.trim().isEmpty()) {
                String muxRaw = aiMapper != null
                        ? SubtitleTextUtil.toCleanSrt(externalRaw, 1.0, 0L, aiMapper::mapCueText)
                        : externalRaw;
                this.maybeCompleteAiTranslationThenMux(
                        muxTargetLocal,
                        contentMuxUrl,
                        muxRaw,
                        this.subtitleScaleFactor,
                        this.subtitleOffsetMs,
                        aiMapper != null);
                return;
            }
            // المسار مدمج أصلاً ونريد تثبيت التوقيت/السرعة الجديدة داخل ملف الفيديو نفسه للأبد
            int embOrdinal = this.subtitleOffsetIsEmbedded
                    ? this.findSelectedOrFirstEmbeddedTextStreamOrdinal()
                    : Math.max(0, fallbackEmbeddedStreamIdx);
            final String completeBufferedSrt = this.subtitleOffsetState.isBufferedTimelineComplete()
                    ? this.subtitleOffsetState.exportBufferedCuesAsSrt(1.0, 0L, aiMapper)
                    : "";
            if (this.activeExtractionTask != null) {
                this.activeExtractionTask.cancel();
                this.activeExtractionTask = null;
            }
            File tempExtract = new File(new File(this.getCacheDir(), "subs"),
                    "merge_extract_" + this.subtitleCacheKey() + ".srt");
            final ProgressDialogLike muxWait = this.showCompactProgressDialog(
                    T.tr("دمج الترجمة مع ملف الحلقة", "Merge the subtitle into the episode file"),
                    T.tr("جاري استخراج وتثبيت التوقيت داخل ملف الحلقة نفسه…", "Extracting and baking the timing into the episode file itself…"));
            EmbeddedSubtitleExtractor.Callback extractCb = new EmbeddedSubtitleExtractor.Callback() {
                @Override
                public void onSuccess(@NonNull File srtFile) {
                    PlayerActivity.this.activeExtractionTask = null;
                    muxWait.dismiss();
                    if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) return;
                    try {
                        String raw = SubtitleTextUtil.readFile(srtFile);
                        if (aiMapper != null && raw != null && !raw.isEmpty()) {
                            raw = SubtitleTextUtil.toCleanSrt(raw, 1.0, 0L, aiMapper::mapCueText);
                        }
                        PlayerActivity.this.maybeCompleteAiTranslationThenMux(
                                muxTargetLocal,
                                contentMuxUrl,
                                raw != null ? raw : "",
                                PlayerActivity.this.subtitleScaleFactor,
                                PlayerActivity.this.subtitleOffsetMs,
                                aiMapper != null);
                    } catch (Exception e) {
                        Toast.makeText((Context)PlayerActivity.this,
                                T.tr("تعذر قراءة المسار المستخرج للدمج", "Couldn't read the extracted track for merging"), Toast.LENGTH_LONG).show();
                    }
                }

                @Override
                public void onError(@NonNull String message) {
                    PlayerActivity.this.activeExtractionTask = null;
                    muxWait.dismiss();
                    if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) return;
                    if (!completeBufferedSrt.isEmpty()) {
                        PlayerActivity.this.maybeCompleteAiTranslationThenMux(
                                muxTargetLocal,
                                contentMuxUrl,
                                completeBufferedSrt,
                                PlayerActivity.this.subtitleScaleFactor,
                                PlayerActivity.this.subtitleOffsetMs,
                                aiMapper != null);
                    } else {
                        Toast.makeText((Context)PlayerActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                }
            };
            this.activeExtractionTask = muxTargetLocal != null
                    ? EmbeddedSubtitleExtractor.extractToSrt(
                            (Context)this, muxTargetLocal, embOrdinal, tempExtract, extractCb)
                    : EmbeddedSubtitleExtractor.extractFromMediaUrlToSrt(
                            (Context)this, contentMuxUrl, Collections.emptyMap(), embOrdinal, tempExtract, extractCb);
            return;
        }

        // الحالة 2: بث سحابي عن بُعد (HTTP / IPTV) => نحفظ نسخة مخبوزة كاملة التوقيت والسرعة دون اقتطاع جزئي، أو نربط المسار المدمج الكامل + خيار تنزيلها مدمجة كملف MP4 واحد
        String bakedSrtToBind = null;
        if (externalRaw != null && !externalRaw.trim().isEmpty()) {
            bakedSrtToBind = SubtitleTextUtil.toCleanSrt(
                    externalRaw, this.subtitleScaleFactor, this.subtitleOffsetMs,
                    aiMapper != null ? aiMapper::mapCueText : null);
        } else if (this.subtitleOffsetState.isBufferedTimelineComplete()) {
            String fromCompleteBuffer = this.subtitleOffsetState.exportBufferedCuesAsSrt(
                    this.subtitleScaleFactor, this.subtitleOffsetMs, aiMapper);
            if (!fromCompleteBuffer.trim().isEmpty()) {
                bakedSrtToBind = fromCompleteBuffer;
            }
        } else {
            // البث المدمج لم يكتمل تحميله حتى نهاية الحلقة بعد — نربط اختيار المسار المدمج الكامل وتوقيته دون استبداله بملف جزئي!
            this.persistSelectedEmbeddedTrackPreferenceIfAny();
        }

        // إذا كانت الترجمة الفورية بالذكاء الاصطناعي نشطة وما تزال هناك جمل أجنبية لم تُترجم بعد، نحافظ على المسار المدمج والترجمة الفورية حية بدلاً من إيقافها بملف جزئي!
        if (aiMapper != null
                && bakedSrtToBind != null
                && SrtAiTranslator.countForeignTranslatableCues(bakedSrtToBind) > 0) {
            bakedSrtToBind = null;
            this.persistSelectedEmbeddedTrackPreferenceIfAny();
        }

        if (bakedSrtToBind != null && !bakedSrtToBind.trim().isEmpty()) {
            String displayName = (this.currentSubtitleName != null && !this.currentSubtitleName.trim().isEmpty())
                    ? this.currentSubtitleName
                    : "ترجمة متزامنة.srt";
            if (!displayName.toLowerCase(Locale.ROOT).endsWith(".srt")) {
                displayName = displayName + ".srt";
            }
            File saved = SavedSubtitleStore.get((Context)this)
                    .saveFromText(this.currentSavedSubtitleKey(), bakedSrtToBind, displayName);
            if (saved != null && saved.exists()) {
                this.writeSubtitleSrcFileFrom(saved);
                this.currentSubtitleUri = Uri.fromFile(saved);
                this.currentSubtitleName = displayName;
                if (this.entryId > 0L && this.store != null) {
                    this.store.updateSubtitle(this.entryId, this.currentSubtitleUri.toString(), displayName);
                }
                this.clearEmbeddedSubtitleOffset();
                this.subtitleOffsetMs = 0L;
                this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
                this.bakedExternalSubtitleOffsetMs = 0L;
                this.persistSubtitleOffset();
                this.persistSubtitleScaleFactor();
                File cached = this.prepareSubtitleCache(this.currentSubtitleUri, displayName);
                if (cached != null && cached.exists()) {
                    this.applySubtitleFile(cached, displayName);
                }
                this.updateSubtitleSyncReadout();
            }
        }

        boolean canDownloadHttp = this.isDownloadableHttpStream();
        String msg = T.tr("تم حفظ التوقيت والسرعة وربط الترجمة بهذه الحلقة والمسلسل تلقائياً بحيث تعمل كوحدة واحدة دائماً دون إعادة ضبط.", "The timing and speed were saved and the subtitle was linked to this episode and series automatically, so it always works as one unit without re-adjusting.");
        if (canDownloadHttp) {
            msg = msg + T.tr("\n\nلتنزيل الحلقة كملف فيديو واحد (MP4) وبداخله الترجمة المزامَنة مدمجة تلقائياً، اضغط «تنزيل الحلقة مع الترجمة مدمجة».", "\n\nTo download the episode as a single video file (MP4) with the synced subtitle embedded automatically, tap «Download episode with subtitle embedded».");
        }
        MaterialAlertDialogBuilder mb = new MaterialAlertDialogBuilder((Context)this)
                .setTitle(T.tr("تم ربط الترجمة المتزامنة بالحلقة ✅", "Synced subtitle linked to the episode ✅"))
                .setMessage(msg)
                .setPositiveButton(T.tr("ممتاز ✓", "Great ✓"), (d, w) -> this.hideSubtitleSyncBar());
        if (canDownloadHttp) {
            mb.setNeutralButton(T.tr("⬇ تنزيل الحلقة مع الترجمة مدمجة", "⬇ Download episode with subtitle embedded"), (d, w) -> {
                this.hideSubtitleSyncBar();
                this.startDownloadFromPlayer();
            });
        }
        mb.show();
    }

    private void maybeCompleteAiTranslationThenMux(@Nullable File localVideo,
                                                   @Nullable String contentVideoUrl,
                                                   @NonNull String rawSubtitleText,
                                                   double scaleFactor,
                                                   long offsetMs,
                                                   boolean liveAiActive) {
        if (liveAiActive && !ArabicContent.enabled() && SrtAiTranslator.hasApiKey((Context)this)) {
            int foreignLeft = SrtAiTranslator.countForeignTranslatableCues(rawSubtitleText);
            if (foreignLeft > 0) {
                if (this.activeTranslationTask != null) {
                    this.activeTranslationTask.cancel();
                    this.activeTranslationTask = null;
                }
                LinearLayout box = new LinearLayout((Context)this);
                box.setOrientation(LinearLayout.VERTICAL);
                int pad = this.dpToPx(20.0f);
                box.setPadding(pad, pad, pad, pad);
                ProgressBar bar = new ProgressBar((Context)this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setIndeterminate(true);
                final TextView tvProg = new TextView((Context)this);
                tvProg.setPadding(0, this.dpToPx(10.0f), 0, 0);
                tvProg.setTextColor(ContextCompat.getColor((Context)this, R.color.text));
                tvProg.setText(T.tr("جاري إكمال ترجمة بقية عبارات الحلقة (", "Finishing the translation of the remaining episode lines (") + foreignLeft + T.tr(" جملة) لدمجها بالعربية بالكامل…", " lines) to merge them fully in Arabic…"));
                box.addView(bar);
                box.addView(tvProg);

                final boolean[] handledOrCancelled = {false};
                final AlertDialog aiDlg = new MaterialAlertDialogBuilder((Context)this)
                        .setTitle(T.tr("إكمال ترجمة الحلقة قبل الدمج", "Finish translating the episode before merging"))
                        .setView(box)
                        .setCancelable(false)
                        .setNeutralButton(T.tr("دمج المتاح فوراً", "Merge what's available now"), (d, w) -> {
                            handledOrCancelled[0] = true;
                            if (this.activeTranslationTask != null) {
                                this.activeTranslationTask.cancel();
                                this.activeTranslationTask = null;
                            }
                            this.runVideoSubtitleMux(localVideo, contentVideoUrl, rawSubtitleText, scaleFactor, offsetMs);
                        })
                        .setNegativeButton(R.string.cancel, (d, w) -> {
                            handledOrCancelled[0] = true;
                            if (this.activeTranslationTask != null) {
                                this.activeTranslationTask.cancel();
                                this.activeTranslationTask = null;
                            }
                        })
                        .show();

                this.activeTranslationTask = SrtAiTranslator.translateRemainingForeignCues(
                        (Context)this,
                        rawSubtitleText,
                        this.subtitleCacheKey() + "_mux",
                        new SrtAiTranslator.Callback() {
                            @Override
                            public void onProgress(int translatedCues, int totalCues) {
                                if (!handledOrCancelled[0]
                                        && !PlayerActivity.this.isFinishing()
                                        && !PlayerActivity.this.isDestroyed()) {
                                    tvProg.setText(T.tr("جاري إكمال ترجمة بقية عبارات الحلقة… (", "Finishing the translation of the remaining episode lines… (")
                                            + translatedCues + " / " + totalCues + ")");
                                }
                            }

                            @Override
                            public void onSuccess(File translatedSrtFile, String translatedSrtContent) {
                                PlayerActivity.this.activeTranslationTask = null;
                                try {
                                    if (aiDlg.isShowing()) aiDlg.dismiss();
                                } catch (Throwable ignored) {
                                }
                                if (handledOrCancelled[0]
                                        || PlayerActivity.this.isFinishing()
                                        || PlayerActivity.this.isDestroyed()) {
                                    return;
                                }
                                String finalSub = (translatedSrtContent != null && !translatedSrtContent.trim().isEmpty())
                                        ? translatedSrtContent
                                        : rawSubtitleText;
                                PlayerActivity.this.runVideoSubtitleMux(
                                        localVideo, contentVideoUrl, finalSub, scaleFactor, offsetMs);
                            }

                            @Override
                            public void onError(String message) {
                                PlayerActivity.this.activeTranslationTask = null;
                                try {
                                    if (aiDlg.isShowing()) aiDlg.dismiss();
                                } catch (Throwable ignored) {
                                }
                                if (handledOrCancelled[0]
                                        || PlayerActivity.this.isFinishing()
                                        || PlayerActivity.this.isDestroyed()) {
                                    return;
                                }
                                Toast.makeText((Context)PlayerActivity.this,
                                        T.tr("تعذر إكمال ترجمة بقية الجمل سحابياً — سيتم دمج العبارات المتاحة", "Couldn't finish translating the remaining lines in the cloud — the available lines will be merged"),
                                        Toast.LENGTH_SHORT).show();
                                PlayerActivity.this.runVideoSubtitleMux(
                                        localVideo, contentVideoUrl, rawSubtitleText, scaleFactor, offsetMs);
                            }
                        });
                return;
            }
        }
        this.runVideoSubtitleMux(localVideo, contentVideoUrl, rawSubtitleText, scaleFactor, offsetMs);
    }

    private void runVideoSubtitleMux(@Nullable File localVideo,
                                     @Nullable String contentVideoUrl,
                                     @NonNull String rawSubtitleText,
                                     double scaleFactor,
                                     long offsetMs) {
        if (localVideo == null && (contentVideoUrl == null || contentVideoUrl.isEmpty())) {
            return;
        }
        if (this.activeMuxTask != null) {
            this.activeMuxTask.cancel();
            this.activeMuxTask = null;
        }
        final boolean wasPlayingBeforeMux = this.player != null && this.player.getPlayWhenReady();
        final long resumePosBeforeMux = this.player != null ? Math.max(0L, this.player.getCurrentPosition()) : 0L;
        if (this.player != null) {
            this.player.pause();
        }
        final String origLocalAbsPath = localVideo != null
                ? localVideo.getAbsolutePath()
                : (this.currentLocalPath != null ? this.currentLocalPath : "");
        final String origUrlBeforeMux = this.currentUrl != null ? this.currentUrl : "";
        final String prevSavedSubKey = this.currentSavedSubtitleKey();
        final ProgressDialogLike muxDialog = this.showCompactProgressDialog(
                T.tr("دمج الترجمة داخل ملف الحلقة", "Merge the subtitle into the episode file"),
                T.tr("جاري دمج الفيديو والصوت والترجمة المزامَنة في ملف واحد بدون تقليل الجودة…", "Merging video, audio and the synced subtitle into one file without quality loss…"));
        SubtitleSyncEngine.MuxCallback muxCb = new SubtitleSyncEngine.MuxCallback() {
            @Override
            public void onSuccess(@NonNull File mergedVideoFile) {
                PlayerActivity.this.activeMuxTask = null;
                muxDialog.dismiss();
                if (PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                    return;
                }
                Uri mergedUri = Uri.fromFile(mergedVideoFile);
                String mergedUriStr = mergedUri.toString();
                String mergedAbsPath = mergedVideoFile.getAbsolutePath();

                if (PlayerActivity.this.entryId > 0L && PlayerActivity.this.store != null) {
                    PlayerActivity.this.store.updateSubtitle(PlayerActivity.this.entryId, "", "");
                    PlayerActivity.this.store.updateUrl(PlayerActivity.this.entryId, mergedUriStr);
                }
                try {
                    DownloadStore ds = DownloadStore.getInstance((Context)PlayerActivity.this);
                    for (JSONObject dlObj : ds.getAll()) {
                        String dlPath = dlObj.optString("filePath");
                        String dlUri = dlObj.optString("localUri");
                        if ((!origLocalAbsPath.isEmpty() && origLocalAbsPath.equals(dlPath))
                                || (!origUrlBeforeMux.isEmpty() && origUrlBeforeMux.equals(dlUri))) {
                            long dlId = dlObj.optLong("downloadId", 0L);
                            if (dlId > 0L) {
                                long newLen = mergedVideoFile.length();
                                ds.updateProgress(dlId, DownloadStore.STATUS_SUCCESSFUL,
                                        newLen, newLen, mergedUriStr, mergedAbsPath);
                            }
                            break;
                        }
                    }
                } catch (Throwable ignored) {
                }

                SavedSubtitleStore.get((Context)PlayerActivity.this).remove(prevSavedSubKey);
                PlayerActivity.this.currentSubtitleUri = null;
                PlayerActivity.this.currentSubtitleName = null;
                PlayerActivity.this.sidecarSubtitleUrl = null;
                PlayerActivity.this.sidecarSubtitleName = null;
                PlayerActivity.this.sidecarSubtitleMime = null;
                PlayerActivity.this.clearEmbeddedSubtitleOffset();
                PlayerActivity.this.subtitleOffsetMs = 0L;
                PlayerActivity.this.subtitleScaleFactor =
                        SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
                PlayerActivity.this.bakedExternalSubtitleOffsetMs = 0L;
                PlayerActivity.this.subtitleOffsetState.resetAll();
                PlayerActivity.this.embeddedSubPrefApplied = false;
                PlayerActivity.this.justMuxedCleanEmbeddedTrack = true;
                PlayerActivity.this.currentLocalPath = mergedAbsPath;
                PlayerActivity.this.currentUrl = mergedUriStr;

                if (PlayerActivity.this.liveAiSubEnabled) {
                    if (SrtAiTranslator.countForeignTranslatableCues(rawSubtitleText) == 0) {
                        PlayerActivity.this.setLiveAiSubtitleEnabled(false, false);
                    } else if (PlayerActivity.this.liveAiCueSession != null) {
                        PlayerActivity.this.liveAiCueSession.reset();
                    }
                }

                String scopeKey = PlayerActivity.this.trackPrefScopeKey();
                if (!scopeKey.isEmpty()) {
                    PlaybackPrefs.get((Context)PlayerActivity.this).setEmbeddedSubTrackFor(scopeKey, "");
                }

                if (PlayerActivity.this.player != null) {
                    float speed = PlayerActivity.this.effectivePlaybackSpeed();
                    PlayerActivity.this.player.setTrackSelectionParameters(
                            PlayerActivity.this.player.getTrackSelectionParameters()
                                    .buildUpon()
                                    .setTrackTypeDisabled(3, false)
                                    .clearOverridesOfType(3)
                                    .setPreferredTextLanguage("ara")
                                    .build());
                    PlayerActivity.this.player.setMediaItem(MediaItem.fromUri(mergedUri), resumePosBeforeMux);
                    PlayerActivity.this.player.setPlaybackSpeed(speed);
                    PlayerActivity.this.player.prepare();
                    PlayerActivity.this.player.setPlayWhenReady(wasPlayingBeforeMux);
                }
                PlayerActivity.this.hideSubtitleSyncBar();
                PlayerActivity.this.updateSubtitleButtonUI();
                boolean replacedInPlace = localVideo != null && mergedAbsPath.equals(localVideo.getAbsolutePath());
                File parentDir = mergedVideoFile.getParentFile();
                String locLabel = (parentDir != null ? parentDir.getName() + "/" : "") + mergedVideoFile.getName();
                String toastMsg = replacedInPlace
                        ? T.tr("تم دمج الترجمة داخل ملف الحلقة بنجاح ✅ — صارت جزءاً من الفيديو للأبد!", "Subtitle merged into the episode file ✓ — it is now part of the video forever!")
                        : (T.tr("تم دمج الترجمة مع الحلقة وحفظ النسخة المدمجة في: ", "Subtitle merged with the episode and the merged copy saved to: ") + locLabel + " ✅");
                Toast.makeText((Context)PlayerActivity.this, toastMsg, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(@NonNull String arabicErrorMessage) {
                PlayerActivity.this.activeMuxTask = null;
                muxDialog.dismiss();
                if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                    if (wasPlayingBeforeMux && PlayerActivity.this.player != null) {
                        PlayerActivity.this.player.play();
                    }
                    Toast.makeText((Context)PlayerActivity.this, arabicErrorMessage, Toast.LENGTH_LONG).show();
                }
            }
        };
        this.activeMuxTask = localVideo != null
                ? SubtitleSyncEngine.muxSyncedSubtitleIntoLocalVideo(
                        (Context)this, localVideo, rawSubtitleText, scaleFactor, offsetMs, muxCb)
                : SubtitleSyncEngine.muxSyncedSubtitleIntoContentUri(
                        (Context)this, contentVideoUrl, this.currentDisplayTitle, rawSubtitleText, scaleFactor, offsetMs, muxCb);
    }

    private interface ProgressDialogLike {
        void dismiss();
    }

    @NonNull
    private ProgressDialogLike showCompactProgressDialog(@NonNull String title, @NonNull String message) {
        LinearLayout box = new LinearLayout((Context)this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = this.dpToPx(20.0f);
        box.setPadding(pad, pad, pad, pad);
        ProgressBar bar = new ProgressBar((Context)this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        TextView tv = new TextView((Context)this);
        tv.setPadding(0, this.dpToPx(10.0f), 0, 0);
        tv.setTextColor(ContextCompat.getColor((Context)this, R.color.text));
        tv.setText(message);
        box.addView(bar);
        box.addView(tv);
        final AlertDialog dlg = new MaterialAlertDialogBuilder((Context)this)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .show();
        return () -> {
            try {
                if (dlg.isShowing()) {
                    dlg.dismiss();
                }
            } catch (Throwable ignored) {
            }
        };
    }

    @Nullable
    private DownloadHelper.SubtitleMergeSpec buildCurrentDownloadSubtitleSpec() {
        try {
            if (!this.hasAnyActiveSubtitle()) {
                return null;
            }
            String externalRaw = !this.subtitleOffsetIsEmbedded ? this.readCurrentExternalSubtitleRawText() : null;
            SubtitleOffsetRenderersFactory.CueTextMapper aiMapper =
                    (this.liveAiSubEnabled && this.liveSubtitleTranslator != null)
                            ? this.liveSubtitleTranslator::getCached
                            : null;
            String bakedCleanSrt = null;
            if (externalRaw != null && !externalRaw.trim().isEmpty()) {
                bakedCleanSrt = SubtitleTextUtil.toCleanSrt(
                        externalRaw, this.subtitleScaleFactor, this.subtitleOffsetMs,
                        aiMapper != null ? aiMapper::mapCueText : null);
            } else if (this.subtitleOffsetState.isBufferedTimelineComplete()) {
                bakedCleanSrt = this.subtitleOffsetState.exportBufferedCuesAsSrt(
                        this.subtitleScaleFactor, this.subtitleOffsetMs, aiMapper);
            }
            if (bakedCleanSrt != null && !bakedCleanSrt.trim().isEmpty()) {
                File pendingDir = new File(this.getFilesDir(), "pending_dl_subs");
                if (!pendingDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    pendingDir.mkdirs();
                }
                File pendingSub = new File(pendingDir, "dl_sub_" + System.currentTimeMillis() + ".srt");
                try (FileOutputStream fos = new FileOutputStream(pendingSub, false)) {
                    fos.write(bakedCleanSrt.getBytes(StandardCharsets.UTF_8));
                }
                return new DownloadHelper.SubtitleMergeSpec(pendingSub.getAbsolutePath(), -1, 1.0, 0L);
            }
            if (this.subtitleOffsetIsEmbedded) {
                int embOrd = this.findSelectedOrFirstEmbeddedTextStreamOrdinal();
                return new DownloadHelper.SubtitleMergeSpec(
                        null, embOrd, this.subtitleScaleFactor, this.subtitleOffsetMs);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void startDownloadFromPlayer() {
        if (!isStremioDirectDownloadable(this.currentUrl)) {
            return;
        }
        final String downloadUrl = this.currentUrl;
        final String title = this.currentDisplayTitle != null && !this.currentDisplayTitle.isEmpty()
                ? this.currentDisplayTitle
                : (this.toolbar != null && this.toolbar.getTitle() != null ? this.toolbar.getTitle().toString() : (this.currentEntry != null ? this.currentEntry.optString("name") : LinkStore.autoName(downloadUrl)));
        final String iconUrl = this.stremioPoster;
        final Map<String, String> headers = (this.customHttpHeaders != null && !this.customHttpHeaders.isEmpty())
                ? new LinkedHashMap<>(this.customHttpHeaders)
                : null;
        final DownloadHelper.SubtitleMergeSpec activeSubSpec = this.buildCurrentDownloadSubtitleSpec();

        if (activeSubSpec != null || this.stremioId == null || this.stremioId.isEmpty()) {
            this.launchPlayerDownloadWithSpec(title, downloadUrl, iconUrl, activeSubSpec, headers);
            return;
        }

        // Playing a Stremio direct/Debrid stream without an active subtitle yet:
        // attempt to attach the best available Arabic Stremio subtitle for offline merge.
        StremioModels.StremioSubtitle bestArabic = this.findBestCachedArabicStremioSubtitle();
        if (bestArabic == null) {
            this.launchPlayerDownloadWithSpec(title, downloadUrl, iconUrl, null, headers);
            return;
        }

        final Context appCtx = this.getApplicationContext();
        final long currentEntryId = this.entryId;
        STREMIO_SUB_EXECUTOR.execute(() -> {
            DownloadHelper.SubtitleMergeSpec resolvedSpec = null;
            try {
                File subFile = StremioClient.downloadSubtitleToCache(appCtx, bestArabic, currentEntryId);
                if (subFile.exists() && subFile.length() > 0L) {
                    resolvedSpec = new DownloadHelper.SubtitleMergeSpec(
                            subFile.getAbsolutePath(), -1, 1.0, 0L);
                }
            } catch (Throwable ignored) {
            }
            final DownloadHelper.SubtitleMergeSpec finalSpec = resolvedSpec;
            this.runOnUiThread(() -> {
                if (this.isFinishing() || this.isDestroyed()) return;
                this.launchPlayerDownloadWithSpec(title, downloadUrl, iconUrl, finalSpec, headers);
            });
        });
    }

    @Nullable
    private StremioModels.StremioSubtitle findBestCachedArabicStremioSubtitle() {
        StremioSubtitleSheet.SessionCacheEntry cache = this.currentStremioSessionCache();
        if (cache != null && !cache.subtitles.isEmpty()) {
            for (StremioModels.StremioSubtitle sub : cache.subtitles) {
                if (sub != null && sub.isArabic() && !sub.url.isEmpty()) {
                    return sub;
                }
            }
        }
        for (StremioModels.StremioSubtitle sub : this.stremioInlineSubs) {
            if (sub != null && sub.isArabic() && !sub.url.isEmpty()) {
                return sub;
            }
        }
        return null;
    }

    private void launchPlayerDownloadWithSpec(@NonNull String title,
                                              @NonNull String downloadUrl,
                                              @Nullable String iconUrl,
                                              @Nullable DownloadHelper.SubtitleMergeSpec subSpec,
                                              @Nullable Map<String, String> headers) {
        DownloadHelper.showQualityPickerAndDownload(
                (Context) this,
                new IptvApiClient(),
                title,
                downloadUrl,
                iconUrl,
                this.syncSeries,
                this.syncEp,
                subSpec,
                headers,
                new DownloadHelper.DownloadCallback() {
                    @Override
                    public void onDownloadStarted(long downloadId, String filename) {
                        PlayerActivity.this.runOnUiThread(() -> {
                            if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                                PlayerActivity.this.updateDownloadButtonVisibility();
                            }
                        });
                    }

                    @Override
                    public void onDownloadError(String error) {
                    }
                });
    }

    private void updateDownloadButtonVisibility() {
        if (this.btnDownloadPlayer == null) {
            return;
        }
        if (!isStremioDirectDownloadable(this.currentUrl)) {
            this.btnDownloadPlayer.setVisibility(8);
            return;
        }
        DownloadStore ds = DownloadStore.getInstance((Context)this);
        if (this.entryId > 0L && ds.get(this.entryId) != null || ds.getByUrl(this.currentUrl) != null) {
            this.btnDownloadPlayer.setVisibility(8);
            return;
        }
        this.btnDownloadPlayer.setVisibility(0);
    }

    private boolean isLiveStreamUrl(String url) {
        return isLikelyLiveStreamUrl(url);
    }

    private void loadLiveSubscriptionContext() {
        this.iptvServer = PlayerActivity.nonEmpty(this.getIntent().getStringExtra("server"));
        ArrayList<String> intentMirrors = this.getIntent().getStringArrayListExtra("mirrors");
        this.iptvMirrors = intentMirrors != null ? new ArrayList<String>(intentMirrors) : new ArrayList<String>();
        if (this.m1SubId > 0L && (this.iptvServer == null || this.iptvMirrors.isEmpty())) {
            try {
                JSONObject sub = new IptvStore((Context)this).get(this.m1SubId);
                if (sub != null) {
                    if (this.iptvServer == null) {
                        this.iptvServer = PlayerActivity.nonEmpty(sub.optString("server", ""));
                    }
                    if (this.iptvMirrors.isEmpty()) {
                        this.iptvMirrors.addAll(IptvStore.getMirrors(sub));
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        String seed = this.iptvServer != null ? this.iptvServer : this.currentUrl;
        List<String> resolvedMirrors = IptvStore.resolveSubscriptionMirrors(seed, this.iptvMirrors);
        this.iptvMirrors = new ArrayList<String>(resolvedMirrors);
    }

    private void applyHttpFactoryUserAgent(@Nullable String url, @Nullable Map<String, String> headers) {
        if (this.playerHttpDataSourceFactory == null) {
            return;
        }
        this.playerHttpDataSourceFactory.setUserAgent(
                LiveStreamHelper.selectInitialLiveUserAgent(url, headers));
    }

    private static boolean isHttpNetworkError(@Nullable PlaybackException error) {
        Throwable cause = error;
        int depth = 0;
        while (cause != null && depth < 6) {
            if (cause instanceof HttpDataSource.HttpDataSourceException) {
                return true;
            }
            cause = cause.getCause();
            depth++;
        }
        return false;
    }

    private void rebuildLiveFallbackCandidates(@Nullable String baseUrl, boolean prioritizeHostSwitch) {
        this.liveFallbackCandidates.clear();
        this.liveFallbackCursor = 0;
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            return;
        }
        List<String> built = LiveStreamHelper.buildLiveFallbackUrls(
                baseUrl, this.iptvServer, this.iptvMirrors, prioritizeHostSwitch);
        this.liveFallbackCandidates.addAll(built);
    }

    private void scheduleLiveBufferingTimeout() {
        this.cancelLiveBufferingTimeout();
        if (this.isFinishing() || this.isDestroyed() || this.player == null || !this.isCurrentStreamLive()) {
            return;
        }
        this.liveBufferingTimeoutRunnable = () -> {
            this.liveBufferingTimeoutRunnable = null;
            if (this.isFinishing() || this.isDestroyed() || this.player == null) {
                return;
            }
            if (!this.isCurrentStreamLive() || !this.player.getPlayWhenReady()) {
                return;
            }
            if (this.player.getPlaybackState() == 2) {
                Log.w("PlayerActivity", "Live stream buffering timed out on: " + this.currentUrl);
                this.triggerLiveReconnect(true);
            }
        };
        this.liveRecoveryHandler.postDelayed(this.liveBufferingTimeoutRunnable, LIVE_BUFFERING_TIMEOUT_MS);
    }

    private void cancelLiveBufferingTimeout() {
        if (this.liveBufferingTimeoutRunnable != null) {
            this.liveRecoveryHandler.removeCallbacks(this.liveBufferingTimeoutRunnable);
            this.liveBufferingTimeoutRunnable = null;
        }
    }

    private void onLiveStreamReady() {
        this.hasLiveStarted = true;
        this.liveRetryCount = 0;
        this.isLiveRecovering = false;
        if (this.loadingHelper != null && this.loadingHelper.isVisible()) {
            this.loadingHelper.hide();
        }
        if (this.currentUrl != null && LiveStreamHelper.isXtreamLiveUrl(this.currentUrl)) {
            String workingBase = LiveStreamHelper.normalizeBaseUrl(this.currentUrl);
            if (!workingBase.isEmpty()) {
                IptvStore.setLastGoodServer(workingBase);
            }
        }
        this.rebuildLiveFallbackCandidates(this.currentUrl, false);
    }

    private void triggerLiveReconnect() {
        this.triggerLiveReconnect(false);
    }

    private void triggerLiveReconnect(boolean prioritizeHostSwitch) {
        if (this.isFinishing() || this.isDestroyed()) {
            return;
        }
        this.cancelLiveBufferingTimeout();
        if (this.liveReconnectRunnable != null) {
            this.liveRecoveryHandler.removeCallbacks(this.liveReconnectRunnable);
            this.liveReconnectRunnable = null;
        }
        if (this.liveRetryCount == 0 && this.liveFallbackCursor == 0) {
            this.rebuildLiveFallbackCandidates(this.currentUrl, prioritizeHostSwitch);
        }
        int maxRetries = Math.max(3, Math.min(6, this.liveFallbackCandidates.size()));
        if (this.liveRetryCount >= maxRetries) {
            this.isLiveRecovering = false;
            if (this.loadingHelper != null) {
                this.loadingHelper.hide();
            }
            if (this.player != null) {
                try {
                    this.player.stop();
                } catch (Exception ignored) {
                }
            }
            this.showLiveFailedDialog();
            return;
        }
        ++this.liveRetryCount;
        this.isLiveRecovering = true;
        final String targetUrl = (this.liveFallbackCursor < this.liveFallbackCandidates.size())
                ? this.liveFallbackCandidates.get(this.liveFallbackCursor++)
                : this.currentUrl;
        long delayMs = (this.liveRetryCount == 1) ? 800L : Math.min(3000L, (long)this.liveRetryCount * 1000L);
        if (this.loadingHelper != null) {
            this.loadingHelper.show(String.format(Locale.getDefault(), this.getString(R.string.live_reconnecting_to), this.liveRetryCount), false);
        }
        this.liveReconnectRunnable = () -> {
            this.liveReconnectRunnable = null;
            if (this.isFinishing() || this.isDestroyed() || this.player == null || targetUrl == null) {
                return;
            }
            try {
                this.currentUrl = targetUrl;
                this.applyToolbarHeader(this.currentDisplayTitle, targetUrl);
                this.applyHttpFactoryUserAgent(targetUrl, this.customHttpHeaders);
                this.player.stop();
                this.player.clearMediaItems();
                this.player.setMediaItem(this.buildMediaItemWithSidecar(targetUrl));
                this.player.prepare();
                this.player.play();
                this.scheduleLiveBufferingTimeout();
            }
            catch (Exception exception) {
                this.triggerLiveReconnect(true);
            }
        };
        this.liveRecoveryHandler.postDelayed(this.liveReconnectRunnable, delayMs);
    }

    private void showLiveFailedDialog() {
        if (this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.liveFailedDialog != null && this.liveFailedDialog.isShowing()) {
            this.liveFailedDialog.dismiss();
        }
        this.liveFailedDialog = new MaterialAlertDialogBuilder((Context)this).setMessage(R.string.live_stream_failed).setCancelable(false).setPositiveButton(R.string.retry, (dialog, which) -> {
            this.liveRetryCount = 0;
            this.liveFallbackCursor = 0;
            this.rebuildLiveFallbackCandidates(this.currentUrl, false);
            this.triggerLiveReconnect(false);
        }).setNegativeButton(R.string.iptv_close, (dialog, which) -> {
            dialog.dismiss();
            if (this.loadingHelper != null) {
                this.loadingHelper.hide();
            }
            this.showControls();
        }).show();
    }

    private void resetLiveRecovery() {
        this.liveRetryCount = 0;
        this.isLiveRecovering = false;
        this.hasLiveStarted = false;
        this.liveFallbackCursor = 0;
        this.liveFallbackCandidates.clear();
        this.cancelLiveBufferingTimeout();
        if (this.liveReconnectRunnable != null) {
            this.liveRecoveryHandler.removeCallbacks(this.liveReconnectRunnable);
            this.liveReconnectRunnable = null;
        }
        if (this.liveFailedDialog != null && this.liveFailedDialog.isShowing()) {
            this.liveFailedDialog.dismiss();
            this.liveFailedDialog = null;
        }
        if (this.loadingHelper != null && this.loadingHelper.isVisible()) {
            this.loadingHelper.hide();
        }
    }

    @NonNull
    private CastController cast() {
        if (this.castController == null) {
            this.castController = new CastController(new CastController.Host(){

                @Override
                @NonNull
                public Context context() {
                    return PlayerActivity.this;
                }

                @Override
                @Nullable
                public MediaRouteButton castButton() {
                    return PlayerActivity.this.btnCast;
                }

                @Override
                @Nullable
                public Player player() {
                    return PlayerActivity.this.player;
                }

                @Override
                @Nullable
                public String currentUrl() {
                    return PlayerActivity.this.currentUrl;
                }

                @Override
                @Nullable
                public JSONObject currentEntry() {
                    return PlayerActivity.this.currentEntry;
                }

                @Override
                @NonNull
                public String playbackTitle() {
                    if (PlayerActivity.this.currentDisplayTitle != null && !PlayerActivity.this.currentDisplayTitle.isEmpty()) {
                        return PlayerActivity.this.currentDisplayTitle;
                    }
                    if (PlayerActivity.this.toolbar != null && PlayerActivity.this.toolbar.getTitle() != null) {
                        return PlayerActivity.this.toolbar.getTitle().toString();
                    }
                    if (PlayerActivity.this.currentEntry != null) {
                        return PlayerActivity.this.currentEntry.optString("name");
                    }
                    return LinkStore.autoName(PlayerActivity.this.currentUrl);
                }

                @Override
                public boolean isLiveStream(@NonNull String url) {
                    return PlayerActivity.this.isLiveStreamUrl(url);
                }

                @Override
                public void hideCastButton() {
                    if (PlayerActivity.this.btnCast != null) {
                        PlayerActivity.this.btnCast.setVisibility(8);
                    }
                }

                @Override
                public void resumeLocalPlayback(@NonNull String url, long resumePositionMs) {
                    if (PlayerActivity.this.isFinishing()
                            || PlayerActivity.this.isDestroyed()
                            || PlayerActivity.this.player == null) {
                        return;
                    }
                    PlayerActivity.this.audioPrefApplied = false;
                    PlayerActivity.this.embeddedSubPrefApplied = false;
                    MediaItem item = PlayerActivity.this.buildMediaItemWithSidecar(url);
                    float activeSpeed = PlayerActivity.this.effectivePlaybackSpeed();
                    PlayerActivity.this.player.setMediaItem(item, Math.max(0L, resumePositionMs));
                    PlayerActivity.this.player.setPlaybackSpeed(activeSpeed);
                    if (PlayerActivity.this.subtitleOffsetIsEmbedded) {
                        PlayerActivity.this.subtitleOffsetState.setOffsetMs(PlayerActivity.this.subtitleOffsetMs);
                        PlayerActivity.this.subtitleOffsetState.setScaleFactor(PlayerActivity.this.subtitleScaleFactor);
                    } else {
                        PlayerActivity.this.syncExternalSubtitleLiveOffset();
                    }
                    PlayerActivity.this.player.prepare();
                    PlayerActivity.this.player.play();
                }
            });
        }
        return this.castController;
    }

    private void initCast() {
        this.cast().init();
    }

    private void toggleBrightnessBoost() {
        try {
            WindowManager.LayoutParams lp = this.getWindow().getAttributes();
            if (this.brightnessBoostActive) {
                this.brightnessBoostActive = false;
                lp.screenBrightness = this.brightnessBeforeBoost;
            } else {
                this.brightnessBeforeBoost = lp.screenBrightness;
                float base = this.getScreenBrightness();
                lp.screenBrightness = Math.min(1.0f, base + 0.35f);
                this.brightnessBoostActive = true;
            }
            this.getWindow().setAttributes(lp);
            if (this.tvIndicatorGesture != null) {
                String txt = this.brightnessBoostActive ? this.getString(R.string.feature_brightness_boost) + " \u2726" : this.getString(R.string.feature_brightness_boost) + " \u2715";
                this.showGestureIndicator(txt);
            }
            this.updateBrightnessBoostButton();
        }
        catch (Exception e) {
            Log.w((String)"PlayerActivity", (String)"brightness boost failed", (Throwable)e);
        }
    }

    private void updateBrightnessBoostButton() {
        View b = this.findViewById(R.id.btn_brightness_boost);
        if (b instanceof ImageButton) {
            ((ImageButton)b).setColorFilter(this.brightnessBoostActive ? this.activePrimaryColor() : ContextCompat.getColor((Context)this, (int)R.color.dim));
        }
    }

    private void showStatsForNerds() {
        try {
            if (this.player == null) {
                return;
            }
            VideoSize vs = this.player.getVideoSize();
            Format fmt = this.player.getVideoFormat();
            StringBuilder sb = new StringBuilder();
            int w = vs != null ? vs.width : 0;
            int h = vs != null ? vs.height : 0;
            sb.append(w > 0 ? w + "\u00d7" + h : this.getString(R.string.feature_stats_unknown));
            if (fmt != null) {
                if (fmt.frameRate > 0.0f && fmt.frameRate != -1.0f) {
                    sb.append(" \u00b7 ").append(String.format(Locale.US, "%.0f", Float.valueOf(fmt.frameRate))).append("fps");
                }
                if (fmt.bitrate != -1 && fmt.bitrate > 0) {
                    double mbps = (double)fmt.bitrate / 1000000.0;
                    sb.append(" \u00b7 ");
                    if (mbps >= 1.0) {
                        sb.append(String.format(Locale.US, "%.1f", mbps)).append(" Mbps");
                    } else {
                        sb.append(fmt.bitrate / 1000).append(" Kbps");
                    }
                }
                if (fmt.sampleMimeType != null) {
                    String codec = fmt.sampleMimeType.replace("video/", "").toUpperCase(Locale.US);
                    sb.append(" \u00b7 ").append(codec);
                }
            }
            if (this.player instanceof ExoPlayer) {
                int dropped = this.player.getVideoDecoderCounters() != null ? this.player.getVideoDecoderCounters().droppedBufferCount : 0;
                sb.append(" \u00b7 drop ").append(dropped);
            }
            this.showStatsOverlay(sb.toString());
        }
        catch (Exception e) {
            Log.w((String)"PlayerActivity", (String)"stats failed", (Throwable)e);
        }
    }

    private void showStatsOverlay(String text) {
        try {
            if (this.statsOverlay == null) {
                this.statsOverlay = new TextView((Context)this);
                this.statsOverlay.setBackgroundResource(R.drawable.bg_player_overlay_card);
                this.statsOverlay.setTextColor(ContextCompat.getColor((Context)this, R.color.text));
                this.statsOverlay.setTextSize(2, 12.0f);
                this.statsOverlay.setLineSpacing(this.dpToPx(2.0f), 1.0f);
                UiPolish.enableTabularNums(this.statsOverlay);
                int padH = this.dpToPx(14.0f);
                int padV = this.dpToPx(10.0f);
                this.statsOverlay.setPadding(padH, padV, padH, padV);
                this.statsOverlay.setElevation(this.dpToPx(10.0f));
                FrameLayout root = (FrameLayout)this.findViewById(android.R.id.content);
                if (root == null) {
                    return;
                }
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, 0x800033);
                lp.topMargin = this.dpToPx(16.0f) + this.safeTopInsetPx;
                lp.setMarginStart(padH + this.safeStartInsetPx);
                root.addView((View)this.statsOverlay, (ViewGroup.LayoutParams)lp);
                this.statsOverlay.setOnClickListener(v -> this.statsOverlay.setVisibility(8));
            } else if (this.statsOverlay.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) this.statsOverlay.getLayoutParams();
                lp.topMargin = this.dpToPx(16.0f) + this.safeTopInsetPx;
                lp.setMarginStart(this.dpToPx(14.0f) + this.safeStartInsetPx);
                this.statsOverlay.setLayoutParams(lp);
            }
            this.statsOverlay.setText((CharSequence)text);
            this.statsOverlay.setVisibility(0);
            this.statsOverlay.removeCallbacks(this.hideStatsOverlayTask);
            this.statsOverlay.postDelayed(this.hideStatsOverlayTask, 6000L);
        }
        catch (Exception e) {
            Log.w((String)"PlayerActivity", (String)"stats overlay failed", (Throwable)e);
        }
    }

    private void initM1LiveFeatures() {
        boolean isLive;
        boolean bl = isLive = this.isCurrentStreamLive();
        if (this.btnChannelDrawer != null) {
            this.btnChannelDrawer.setVisibility(isLive ? 0 : 8);
        }
        if (this.btnMultiView != null) {
            this.btnMultiView.setVisibility(isLive ? 0 : 8);
        }
        if (this.btnChannelRecall != null) {
            this.btnChannelRecall.setVisibility(isLive ? 0 : 8);
        }
        if (isLive && this.currentUrl != null && !this.currentUrl.isEmpty()) {
            this.channelRecallTracker.onChannelTuned(new PlayerExtrasHelper.ChannelEntry(
                    this.m1ChannelId, this.currentDisplayTitle, this.currentUrl, this.m1EpgId, this.currentChannelIndex));
            this.updateChannelRecallButtonUI();
        }
        this.updateCenterTransportButtonsVisibility();
        if (isLive) {
            this.loadLiveChannels();
            this.updateEpgTimeline();
        }
        this.updateAudioQuickSwitchState();
    }

    private void loadLiveChannels() {
        final WeakReference<PlayerActivity> actRef = new WeakReference<>(this);
        final Context appCtx = this.getApplicationContext();
        final long subIdSnapshot = this.m1SubId;
        final String catIdSnapshot = this.m1CatId;
        Thread t = new Thread(() -> {
            try {
                long effectiveSubId = subIdSnapshot > 0L ? subIdSnapshot : IptvStore.currentSubId();
                IptvCatalogCache cache = IptvCatalogCache.get(appCtx);
                List<IptvModels.Item> items = null;
                if (effectiveSubId > 0L && ((items = cache.cachedItems(appCtx, effectiveSubId, "live", catIdSnapshot, null)) == null || items.isEmpty())) {
                    items = cache.cachedItems(appCtx, effectiveSubId, "live", "all", null);
                }
                if (items != null && !items.isEmpty()) {
                    final List<IptvModels.Item> result = items;
                    PlayerActivity act = actRef.get();
                    if (act == null || act.isFinishing() || act.isDestroyed()) {
                        return;
                    }
                    act.runOnUiThread(() -> {
                        if (act.isFinishing() || act.isDestroyed()) {
                            return;
                        }
                        act.liveChannelList.clear();
                        act.liveChannelList.addAll(result);
                        for (int i = 0; i < act.liveChannelList.size(); ++i) {
                            IptvModels.Item it = act.liveChannelList.get(i);
                            if (!(act.m1ChannelId != null && act.m1ChannelId.equals(it.id) || act.currentUrl != null && act.currentUrl.equals(it.streamUrl)) && (act.currentDisplayTitle == null || !act.currentDisplayTitle.equals(it.name))) continue;
                            act.currentChannelIndex = i;
                            if (act.m1EpgId != null) break;
                            act.m1EpgId = it.epgChannelId;
                            break;
                        }
                        if (act.currentChannelIndex < 0 && !act.liveChannelList.isEmpty()) {
                            act.currentChannelIndex = 0;
                        }
                        if (act.currentChannelIndex >= 0 && act.currentChannelIndex < act.liveChannelList.size()) {
                            IptvModels.Item matched = act.liveChannelList.get(act.currentChannelIndex);
                            if (matched != null && matched.streamUrl != null && !matched.streamUrl.isEmpty()) {
                                act.channelRecallTracker.onChannelTuned(new PlayerExtrasHelper.ChannelEntry(
                                        matched.id, matched.name, matched.streamUrl, matched.epgChannelId, act.currentChannelIndex));
                                act.updateChannelRecallButtonUI();
                            }
                        }
                        act.setupChannelDrawer();
                        act.updateEpgTimeline();
                    });
                }
            }
            catch (Throwable throwable) {
                // empty catch block
            }
        }, "myplyr-live-channels");
        t.setDaemon(true);
        t.start();
    }

    public void tuneToChannel(IptvModels.Item item, int index) {
        if (item == null || item.streamUrl == null || item.streamUrl.isEmpty()) {
            return;
        }
        this.resetLiveRecovery();
        this.channelRecallTracker.onChannelTuned(new PlayerExtrasHelper.ChannelEntry(
                item.id, item.name, item.streamUrl, item.epgChannelId, index));
        this.clearAbLoop(false);
        this.resetPlayerProSessionToggles();
        this.autoLoadSubtitleTriggeredForCurrentMedia = false;
        if (this.activeExtractionTask != null) {
            this.activeExtractionTask.cancel();
            this.activeExtractionTask = null;
        }
        if (this.activeTranslationTask != null) {
            this.activeTranslationTask.cancel();
            this.activeTranslationTask = null;
        }
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        this.clearSpeedBoost();
        this.clearEmbeddedSubtitleOffset();
        this.subtitleOffsetMs = 0L;
        this.subtitleScaleFactor = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        this.bakedExternalSubtitleOffsetMs = 0L;
        this.resetSubtitleSyncEpisodeState();
        this.currentSubtitleUri = null;
        this.currentSubtitleName = null;
        this.sidecarSubtitleUrl = null;
        this.sidecarSubtitleName = null;
        this.sidecarSubtitleMime = null;
        this.clearStremioPlaybackContext();
        this.currentChannelIndex = index;
        String safeLiveUrl = LiveStreamHelper.sanitizeXtreamLiveUrl(item.streamUrl);
        item.streamUrl = safeLiveUrl;
        this.currentUrl = safeLiveUrl;
        this.currentLocalPath = null;
        this.lastKnownSize = -1L;
        this.currentEpisodeDisplay = null;
        this.currentDisplayTitle = item.name != null ? item.name : "\u0642\u0646\u0627\u0629";
        this.m1ChannelId = item.id;
        this.m1EpgId = item.epgChannelId;
        this.posKey = "iptv:live:" + item.id;
        this.applyToolbarHeader(this.currentDisplayTitle, this.currentUrl);
        if (this.tvAudioOnlyTitle != null && this.isAudioOnlyMode) {
            this.tvAudioOnlyTitle.setText((CharSequence)this.currentDisplayTitle);
        }
        this.audioPrefApplied = false;
        this.embeddedSubPrefApplied = false;
        this.rebuildLiveFallbackCandidates(this.currentUrl, false);
        if (this.player != null) {
            float activeSpeed = this.effectivePlaybackSpeed();
            this.applyHttpFactoryUserAgent(this.currentUrl, this.customHttpHeaders);
            this.player.stop();
            this.player.clearMediaItems();
            this.player.setMediaItem(this.buildMediaItemWithSidecar(this.currentUrl));
            this.player.setPlaybackSpeed(activeSpeed);
            this.player.prepare();
            this.player.play();
            this.scheduleLiveBufferingTimeout();
        }
        this.updateEpgTimeline();
        this.updateSubtitleButtonUI();
        this.updateAudioQuickSwitchState();
        this.updateChannelRecallButtonUI();
        this.updateBookmarkButtonTint();
        this.updateCenterTransportButtonsVisibility();
        if (this.channelDrawerAdapter != null) {
            this.channelDrawerAdapter.setSelectedId(item.id);
        }
    }

    public void openChannelDrawer() {
        if (this.layoutChannelDrawerContainer != null) {
            this.channelDrawerOpen = true;
            if (this.channelDrawerAdapter != null && this.m1ChannelId != null) {
                this.channelDrawerAdapter.setSelectedId(this.m1ChannelId);
            }
            boolean isRtl = ViewCompat.getLayoutDirection(this.layoutChannelDrawerContainer) == View.LAYOUT_DIRECTION_RTL
                    || this.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float drawerWidth = (this.cardChannelDrawer != null && this.cardChannelDrawer.getWidth() > 0)
                    ? (float) this.cardChannelDrawer.getWidth()
                    : (float) this.dpToPx(320.0f);
            float offscreenX = isRtl ? -drawerWidth : drawerWidth;
            if (this.layoutChannelDrawerContainer.getVisibility() != View.VISIBLE) {
                if (this.viewDrawerScrim != null) {
                    this.viewDrawerScrim.animate().cancel();
                    this.viewDrawerScrim.setAlpha(0.0f);
                }
                if (this.cardChannelDrawer != null) {
                    this.cardChannelDrawer.animate().cancel();
                    this.cardChannelDrawer.setTranslationX(offscreenX);
                }
                this.layoutChannelDrawerContainer.setVisibility(View.VISIBLE);
            }
            if (this.viewDrawerScrim != null) {
                this.viewDrawerScrim.animate()
                        .alpha(1.0f)
                        .setDuration(220L)
                        .setInterpolator(new FastOutSlowInInterpolator())
                        .start();
            }
            if (this.cardChannelDrawer != null) {
                this.cardChannelDrawer.animate()
                        .translationX(0.0f)
                        .setDuration(240L)
                        .setInterpolator(new DecelerateInterpolator(1.6f))
                        .withEndAction(null)
                        .start();
            }
            this.syncOverlayBackCallbackState();
        }
    }

    public void hideChannelDrawer() {
        if (this.layoutChannelDrawerContainer != null) {
            this.channelDrawerOpen = false;
            this.syncOverlayBackCallbackState();
            if (this.layoutChannelDrawerContainer.getVisibility() != View.VISIBLE) {
                return;
            }
            boolean isRtl = ViewCompat.getLayoutDirection(this.layoutChannelDrawerContainer) == View.LAYOUT_DIRECTION_RTL
                    || this.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float drawerWidth = (this.cardChannelDrawer != null && this.cardChannelDrawer.getWidth() > 0)
                    ? (float) this.cardChannelDrawer.getWidth()
                    : (float) this.dpToPx(320.0f);
            float offscreenX = isRtl ? -drawerWidth : drawerWidth;
            if (this.viewDrawerScrim != null) {
                this.viewDrawerScrim.animate().cancel();
                this.viewDrawerScrim.animate()
                        .alpha(0.0f)
                        .setDuration(180L)
                        .setInterpolator(new FastOutSlowInInterpolator())
                        .start();
            }
            if (this.cardChannelDrawer != null) {
                this.cardChannelDrawer.animate().cancel();
                this.cardChannelDrawer.animate()
                        .translationX(offscreenX)
                        .setDuration(190L)
                        .setInterpolator(new FastOutSlowInInterpolator())
                        .withEndAction(() -> {
                            if (!this.channelDrawerOpen && this.layoutChannelDrawerContainer != null) {
                                this.layoutChannelDrawerContainer.setVisibility(View.GONE);
                                if (this.viewDrawerScrim != null) {
                                    this.viewDrawerScrim.setAlpha(1.0f);
                                }
                                if (this.cardChannelDrawer != null) {
                                    this.cardChannelDrawer.setTranslationX(0.0f);
                                }
                            }
                        })
                        .start();
            } else {
                this.layoutChannelDrawerContainer.setVisibility(View.GONE);
            }
        }
    }

    public void toggleChannelDrawer() {
        if (this.layoutChannelDrawerContainer != null) {
            if (this.isChannelDrawerVisible()) {
                this.hideChannelDrawer();
            } else {
                this.openChannelDrawer();
            }
        }
    }

    private void setupChannelDrawer() {
        if (this.recyclerDrawerChannels == null) {
            return;
        }
        this.recyclerDrawerChannels.setLayoutManager((RecyclerView.LayoutManager)new LinearLayoutManager((Context)this));
        final ArrayList<IptvModels.Item> filterList = new ArrayList<IptvModels.Item>(this.liveChannelList);
        this.channelDrawerAdapter = new ChannelDrawerAdapter(filterList, (item, index) -> {
            int originalIndex = this.liveChannelList.indexOf(item);
            this.tuneToChannel(item, originalIndex >= 0 ? originalIndex : index);
            this.hideChannelDrawer();
        });
        if (this.m1ChannelId != null) {
            this.channelDrawerAdapter.setSelectedId(this.m1ChannelId);
        }
        this.recyclerDrawerChannels.setAdapter((RecyclerView.Adapter)this.channelDrawerAdapter);
        if (this.etDrawerSearch != null) {
            this.etDrawerSearch.addTextChangedListener(new TextWatcher(){

                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    String query = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                    filterList.clear();
                    if (query.isEmpty()) {
                        filterList.addAll(PlayerActivity.this.liveChannelList);
                    } else {
                        for (IptvModels.Item it : PlayerActivity.this.liveChannelList) {
                            if (it.name == null || !it.name.toLowerCase(Locale.ROOT).contains(query)) continue;
                            filterList.add(it);
                        }
                    }
                    PlayerActivity.this.channelDrawerAdapter.notifyDataSetChanged();
                }

                public void afterTextChanged(Editable s) {
                }
            });
        }
    }

    private void openMultiView() {
        Intent intent = new Intent((Context)this, MultiViewActivity.class);
        intent.putExtra("sub_id", this.m1SubId);
        intent.putExtra("cat_id", this.m1CatId);
        intent.putExtra("channel_url", this.currentUrl);
        intent.putExtra("channel_name", this.currentDisplayTitle);
        intent.putExtra("channel_id", this.m1ChannelId);
        if (this.liveChannelList != null && !this.liveChannelList.isEmpty()) {
            ArrayList<String> urls = new ArrayList<String>();
            ArrayList<String> names = new ArrayList<String>();
            ArrayList<String> ids = new ArrayList<String>();
            int count = 0;
            for (IptvModels.Item it : this.liveChannelList) {
                if (it.streamUrl == null || it.streamUrl.isEmpty()) continue;
                urls.add(it.streamUrl);
                names.add(it.name != null ? it.name : "");
                ids.add(it.id != null ? it.id : "");
                if (++count < 100) continue;
                break;
            }
            intent.putStringArrayListExtra("initial_urls", urls);
            intent.putStringArrayListExtra("initial_names", names);
            intent.putStringArrayListExtra("initial_ids", ids);
        }
        this.startActivity(intent);
    }

    public void cycleAudioTrack() {
        this.resetAutoHideControls();
        if (this.player == null) {
            return;
        }
        ArrayList<Tracks.Group> groups = new ArrayList<Tracks.Group>();
        ArrayList<Integer> indexes = new ArrayList<Integer>();
        int selected = -1;
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g2 : tracks.getGroups()) {
            if (g2.getType() != 1) continue;
            for (int i = 0; i < g2.length; ++i) {
                if (!g2.isTrackSupported(i)) continue;
                groups.add(g2);
                indexes.add(i);
                if (!g2.isTrackSelected(i)) continue;
                selected = groups.size() - 1;
            }
        }
        if (groups.isEmpty()) {
            this.showGestureIndicator("\u0644\u0627 \u062a\u0648\u062c\u062f \u0645\u0633\u0627\u0631\u0627\u062a \u0635\u0648\u062a\u064a\u0629");
            this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
            return;
        }
        if (groups.size() == 1) {
            this.showGestureIndicator("\u0627\u0644\u0645\u0633\u0627\u0631 \u0627\u0644\u0635\u0648\u062a\u064a \u0627\u0644\u0648\u062d\u064a\u062f \u0645\u0641\u0639\u0651\u0644");
            this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
            return;
        }
        int next = (selected + 1) % groups.size();
        Tracks.Group targetGroup = (Tracks.Group)groups.get(next);
        int ti = (Integer)indexes.get(next);
        this.player.setTrackSelectionParameters(this.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(1).addOverride(new TrackSelectionOverride(targetGroup.getMediaTrackGroup(), ti)).build());
        String label = this.audioTrackLabel(targetGroup.getTrackFormat(ti), next + 1);
        this.showGestureIndicator("\ud83c\udf99 " + label);
        this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
        this.updateAudioQuickSwitchState(groups.size(), next);
    }

    private void updateAudioQuickSwitchState() {
        if (this.player == null || this.btnAudioQuickSwitch == null) {
            return;
        }
        int count = 0;
        int selected = -1;
        Tracks tracks = this.player.getCurrentTracks();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != 1) continue;
            for (int i = 0; i < g.length; ++i) {
                if (!g.isTrackSupported(i)) continue;
                ++count;
                if (!g.isTrackSelected(i)) continue;
                selected = count - 1;
            }
        }
        this.updateAudioQuickSwitchState(count, selected);
    }

    private void updateAudioQuickSwitchState(int total, int selected) {
        if (this.btnAudioQuickSwitch != null) {
            if (total > 1) {
                this.btnAudioQuickSwitch.setColorFilter(this.activePrimaryColor());
            } else {
                this.btnAudioQuickSwitch.setColorFilter(ContextCompat.getColor((Context)this, (int)R.color.dim));
            }
        }
    }

    public void updateEpgTimeline() {
        boolean isLive;
        if (this.layoutEpgBanner == null) {
            return;
        }
        boolean bl = isLive = this.isCurrentStreamLive();
        if (!isLive) {
            this.layoutEpgBanner.setVisibility(8);
            if (this.btnChannelDrawer != null) {
                this.btnChannelDrawer.setVisibility(8);
            }
            if (this.btnMultiView != null) {
                this.btnMultiView.setVisibility(8);
            }
            if (this.btnChannelRecall != null) {
                this.btnChannelRecall.setVisibility(8);
            }
            return;
        }
        if (this.btnChannelDrawer != null) {
            this.btnChannelDrawer.setVisibility(0);
        }
        if (this.btnMultiView != null) {
            this.btnMultiView.setVisibility(0);
        }
        if (this.btnChannelRecall != null) {
            this.btnChannelRecall.setVisibility(0);
            this.updateChannelRecallButtonUI();
        }
        long now = System.currentTimeMillis();
        EpgStore epgStore = EpgStore.get((Context)this);
        List<EpgParser.Program> current = null;
        if (this.m1EpgId != null && !this.m1EpgId.isEmpty()) {
            current = epgStore.nowPlaying(this.m1EpgId, now);
        }
        if ((current == null || current.isEmpty()) && this.m1ChannelId != null && !this.m1ChannelId.isEmpty()) {
            current = epgStore.nowPlaying(this.m1ChannelId, now);
        }
        if (current != null && !current.isEmpty()) {
            EpgParser.Program curProg = current.get(0);
            this.tvEpgNowTitle.setText((CharSequence)(curProg.title != null ? curProg.title : "\u0645\u0628\u0627\u0634\u0631"));
            long total = Math.max(1L, curProg.endMs - curProg.startMs);
            int progress = (int)Math.max(0L, Math.min(100L, (now - curProg.startMs) * 100L / total));
            this.pbEpgProgress.setProgress(progress);
            long remainingMin = Math.max(0L, (curProg.endMs - now) / 60000L);
            this.tvEpgRemaining.setText((CharSequence)("\u0645\u062a\u0628\u0642\u064d " + remainingMin + " \u062f"));
            List<EpgParser.Program> next = null;
            if (this.m1EpgId != null && !this.m1EpgId.isEmpty()) {
                next = epgStore.nextUp(this.m1EpgId, now, 1);
            }
            if ((next == null || next.isEmpty()) && this.m1ChannelId != null && !this.m1ChannelId.isEmpty()) {
                next = epgStore.nextUp(this.m1ChannelId, now, 1);
            }
            if (next != null && !next.isEmpty()) {
                EpgParser.Program nextProg = next.get(0);
                SimpleDateFormat sdf = new SimpleDateFormat("HH:mm", Locale.getDefault());
                String startTime = sdf.format(new Date(nextProg.startMs));
                this.tvEpgNextTitle.setText((CharSequence)("\u23ed \u0627\u0644\u062a\u0627\u0644\u064a: " + (nextProg.title != null ? nextProg.title : "") + " (" + startTime + ")"));
                this.tvEpgNextTitle.setVisibility(0);
            } else {
                this.tvEpgNextTitle.setVisibility(8);
            }
            this.layoutEpgBanner.setVisibility(0);
        } else {
            this.tvEpgNowTitle.setText((CharSequence)(this.currentDisplayTitle != null ? this.currentDisplayTitle : "\u0628\u062b \u0645\u0628\u0627\u0634\u0631"));
            this.tvEpgRemaining.setText((CharSequence)"\u0645\u0628\u0627\u0634\u0631");
            this.pbEpgProgress.setProgress(100);
            this.tvEpgNextTitle.setVisibility(8);
            this.layoutEpgBanner.setVisibility(0);
        }
    }

    private void openEpgActivity() {
        try {
            Intent intent = new Intent((Context)this, EpgActivity.class);
            if (this.m1EpgId != null) {
                intent.putExtra("channel_id", this.m1EpgId);
            }
            this.startActivity(intent);
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    private int dpToPx(float dp) {
        return Math.round(dp * this.getResources().getDisplayMetrics().density);
    }

    private /* synthetic */ void lambda$showSleepTimerDialog$45(int[] choices, String[] labels, DialogInterface dialog, int which) {
        int choice;
        this.cancelSleepFadeOut();
        this.sleepTimerChoice = choice = choices[which];
        if (choice == -1) {
            this.sleepTimerEndTimeMs = 0L;
            this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
            if (this.tvSleepTimerPill != null) {
                this.tvSleepTimerPill.setVisibility(8);
            }
        } else if (choice == 0) {
            this.sleepTimerEndTimeMs = 0L;
            this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
            if (this.tvSleepTimerPill != null) {
                this.tvSleepTimerPill.setText(R.string.sleep_until_end_active);
                this.tvSleepTimerPill.setVisibility(0);
            }
            Toast.makeText((Context)this, (CharSequence)this.getString(R.string.sleep_timer_set, new Object[]{labels[which]}), (int)0).show();
        } else {
            this.sleepTimerEndTimeMs = SystemClock.elapsedRealtime() + (long)(choice * 60) * 1000L;
            this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
            this.sleepTimerHandler.post(this.sleepTimerRunnable);
            Toast.makeText((Context)this, (CharSequence)this.getString(R.string.sleep_timer_set, new Object[]{labels[which]}), (int)0).show();
        }
        dialog.dismiss();
        this.resetAutoHideControls();
    }

    private /* synthetic */ void lambda$initViews$24(boolean isActive, boolean isHost, String roomId) {
        this.updatePartyUI();
    }

    // =========================================================================
    // Player Pro Suite Helpers
    // =========================================================================

    static MediaItem buildMediaItemWithExternalSubtitle(@NonNull String url,
                                                        @Nullable Uri subtitleUri,
                                                        @Nullable String mimeType,
                                                        @Nullable String label) {
        return buildMediaItemWithExternalSubtitle(Uri.parse(url), subtitleUri, mimeType, label);
    }

    static MediaItem buildMediaItemWithExternalSubtitle(@Nullable Uri videoUri,
                                                        @Nullable Uri subtitleUri,
                                                        @Nullable String mimeType,
                                                        @Nullable String label) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(videoUri);
        if (subtitleUri != null) {
            String safeMime = (mimeType != null && !mimeType.trim().isEmpty())
                    ? mimeType.trim()
                    : "text/vtt";
            String safeLabel = (label != null && !label.trim().isEmpty())
                    ? label.trim()
                    : T.tr("ترجمة", "Subtitle");
            MediaItem.SubtitleConfiguration subConfig = new MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                    .setId("myplyr_ext_sub")
                    .setMimeType(safeMime)
                    .setLanguage("ar")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .setLabel(safeLabel)
                    .build();
            builder.setSubtitleConfigurations(Collections.singletonList(subConfig));
        }
        return builder.build();
    }

    private MediaItem buildMediaItemWithSidecar(String url) {
        if (this.currentSubtitleUri != null) {
            File subsDir = new File(this.getCacheDir(), "subs");
            String key = this.subtitleCacheKey();
            File assFile = new File(subsDir, "sub_" + key + ".ass");
            File vttFile = new File(subsDir, "sub_" + key + ".vtt");
            File activeSubFile = null;
            if (assFile.exists() && assFile.length() > 0L) {
                activeSubFile = assFile;
            } else if (vttFile.exists() && vttFile.length() > 0L) {
                activeSubFile = vttFile;
            } else {
                File rebuilt = this.prepareSubtitleCache(this.currentSubtitleUri, this.currentSubtitleName);
                if (rebuilt != null && rebuilt.exists()) {
                    activeSubFile = rebuilt;
                }
            }
            if (activeSubFile != null) {
                boolean ass = SubtitleTextUtil.isAssName(activeSubFile.getName());
                return PlayerActivity.buildMediaItemWithExternalSubtitle(
                        url,
                        Uri.fromFile(activeSubFile),
                        ass ? "text/x-ssa" : "text/vtt",
                        this.currentSubtitleName != null ? this.currentSubtitleName : T.tr("ترجمة", "Subtitle"));
            }
        }
        if (this.sidecarSubtitleUrl != null && !this.sidecarSubtitleUrl.isEmpty()) {
            String mime = (this.sidecarSubtitleMime != null && !this.sidecarSubtitleMime.isEmpty())
                    ? this.sidecarSubtitleMime
                    : PlayerExtrasHelper.inferSubtitleMimeType(this.sidecarSubtitleUrl);
            String label = (this.sidecarSubtitleName != null && !this.sidecarSubtitleName.isEmpty())
                    ? this.sidecarSubtitleName
                    : T.tr("ترجمة خارجية", "External subtitle");
            return PlayerActivity.buildMediaItemWithExternalSubtitle(
                    url,
                    Uri.parse(this.sidecarSubtitleUrl),
                    mime,
                    label);
        }
        return new MediaItem.Builder().setUri(url).build();
    }

    private void updateFinishTimeDisplay() {
        if (this.player == null) {
            return;
        }
        this.updateFinishTimeDisplay(this.player.getCurrentPosition(), this.player.getDuration());
    }

    private void updateFinishTimeDisplay(long posMs, long durMs) {
        if (this.tvFinishTime == null) {
            return;
        }
        if (durMs <= 0L || this.isCurrentStreamLive()) {
            this.tvFinishTime.setVisibility(View.GONE);
            return;
        }
        float speed = this.player != null ? this.player.getPlaybackParameters().speed : this.currentPlaybackSpeed;
        String summary = PlayerExtrasHelper.formatFinishSummary(System.currentTimeMillis(), posMs, durMs, speed);
        if (summary.isEmpty()) {
            this.tvFinishTime.setVisibility(View.GONE);
        } else {
            this.tvFinishTime.setText(summary);
            this.tvFinishTime.setVisibility(View.VISIBLE);
        }
    }

    private void onAbLoopQuickAction() {
        if (this.player == null || this.isCurrentStreamLive()) {
            return;
        }
        long pos = Math.max(0L, this.player.getCurrentPosition());
        if (!this.abLoopState.hasA()) {
            this.abLoopState.setA(pos);
            this.updateAbLoopUI();
            Toast.makeText((Context)this, this.getString(R.string.player_pro_ab_a_toast, PlayerExtrasHelper.formatDurationCompact(pos)), Toast.LENGTH_SHORT).show();
        } else if (!this.abLoopState.hasB()) {
            if (this.abLoopState.setB(pos)) {
                this.updateAbLoopUI();
                Toast.makeText((Context)this, this.getString(R.string.player_pro_ab_active_toast,
                        PlayerExtrasHelper.formatDurationCompact(this.abLoopState.getPointAMs()),
                        PlayerExtrasHelper.formatDurationCompact(this.abLoopState.getPointBMs())), Toast.LENGTH_SHORT).show();
                this.lastAbLoopSeekRealtimeMs = SystemClock.elapsedRealtime();
                this.player.seekTo(this.abLoopState.getPointAMs());
            } else {
                Toast.makeText((Context)this, R.string.player_pro_ab_b_invalid, Toast.LENGTH_SHORT).show();
            }
        } else {
            this.clearAbLoop(true);
        }
    }

    private void showAbLoopDialog() {
        if (this.player == null || this.isCurrentStreamLive()) {
            return;
        }
        long pos = Math.max(0L, this.player.getCurrentPosition());
        String posText = PlayerExtrasHelper.formatDurationCompact(pos);
        ArrayList<String> items = new ArrayList<>();
        ArrayList<Integer> actions = new ArrayList<>();
        items.add(this.getString(R.string.player_pro_ab_set_a, posText));
        actions.add(1);
        items.add(this.getString(R.string.player_pro_ab_set_b, posText));
        actions.add(2);
        if (this.abLoopState.hasA() || this.abLoopState.isActive()) {
            items.add(this.getString(R.string.player_pro_ab_clear));
            actions.add(3);
        }
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.player_pro_ab_loop)
                .setItems(items.toArray(new CharSequence[0]), (dialog, which) -> {
                    int act = actions.get(which);
                    if (act == 1) {
                        this.abLoopState.setA(pos);
                        this.updateAbLoopUI();
                        Toast.makeText((Context)this, this.getString(R.string.player_pro_ab_a_toast, posText), Toast.LENGTH_SHORT).show();
                    } else if (act == 2) {
                        if (this.abLoopState.setB(pos)) {
                            this.updateAbLoopUI();
                            this.lastAbLoopSeekRealtimeMs = SystemClock.elapsedRealtime();
                            this.player.seekTo(this.abLoopState.getPointAMs());
                            Toast.makeText((Context)this, this.getString(R.string.player_pro_ab_active_toast,
                                    PlayerExtrasHelper.formatDurationCompact(this.abLoopState.getPointAMs()),
                                    PlayerExtrasHelper.formatDurationCompact(this.abLoopState.getPointBMs())), Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText((Context)this, R.string.player_pro_ab_b_invalid, Toast.LENGTH_SHORT).show();
                        }
                    } else if (act == 3) {
                        this.clearAbLoop(true);
                    }
                    this.resetAutoHideControls();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void checkAbLoop() {
        if (this.player == null || !this.abLoopState.isActive() || this.isUserSeeking) {
            return;
        }
        long nowMono = SystemClock.elapsedRealtime();
        if (nowMono - this.lastAbLoopSeekRealtimeMs < 350L) {
            return;
        }
        long pos = this.player.getCurrentPosition();
        if (this.abLoopState.shouldLoopBack(pos)) {
            this.lastAbLoopSeekRealtimeMs = nowMono;
            this.player.seekTo(this.abLoopState.getPointAMs());
        }
    }

    private void clearAbLoop(boolean showToast) {
        boolean hadLoop = this.abLoopState.hasA() || this.abLoopState.isActive();
        this.abLoopState.clear();
        this.updateAbLoopUI();
        if (showToast && hadLoop) {
            Toast.makeText((Context)this, R.string.player_pro_ab_cleared, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateAbLoopUI() {
        String pill = this.abLoopState.formatPillText();
        if (this.tvAbLoopPill != null) {
            if (pill.isEmpty()) {
                this.tvAbLoopPill.setVisibility(View.GONE);
            } else {
                this.tvAbLoopPill.setText(pill);
                this.tvAbLoopPill.setVisibility(View.VISIBLE);
            }
        }
        if (this.btnAbLoop != null) {
            int tint = (this.abLoopState.isActive() || this.abLoopState.hasA())
                    ? this.activePrimaryColor()
                    : ContextCompat.getColor((Context)this, R.color.dim);
            this.btnAbLoop.setColorFilter(tint);
        }
    }

    private void cancelSleepFadeOut() {
        this.isSleepFadingOut = false;
        if (this.sleepFadeRunnable != null) {
            this.sleepTimerHandler.removeCallbacks(this.sleepFadeRunnable);
            this.sleepFadeRunnable = null;
        }
        if (this.player != null) {
            this.player.setVolume(1.0f);
        }
    }

    private void expireSleepTimerWithFadeOut() {
        this.sleepTimerEndTimeMs = 0L;
        this.sleepTimerChoice = -1;
        this.sleepTimerHandler.removeCallbacks(this.sleepTimerRunnable);
        if (this.tvSleepTimerPill != null) {
            this.tvSleepTimerPill.setVisibility(View.GONE);
        }
        if (this.player == null) {
            return;
        }
        if (!this.player.isPlaying()) {
            this.player.pause();
            this.player.setVolume(1.0f);
            Toast.makeText((Context)this, R.string.sleep_timer_ended, Toast.LENGTH_SHORT).show();
            return;
        }
        if (this.isSleepFadingOut) {
            return;
        }
        this.isSleepFadingOut = true;
        final int totalSteps = 12;
        final long stepDelayMs = 200L;
        final int[] step = {0};
        this.sleepFadeRunnable = new Runnable() {
            @Override
            public void run() {
                if (!PlayerActivity.this.isSleepFadingOut || PlayerActivity.this.player == null || PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                    return;
                }
                step[0]++;
                float vol = Math.max(0.0f, 1.0f - ((float) step[0] / (float) totalSteps));
                PlayerActivity.this.player.setVolume(vol);
                if (step[0] >= totalSteps) {
                    PlayerActivity.this.isSleepFadingOut = false;
                    PlayerActivity.this.sleepFadeRunnable = null;
                    PlayerActivity.this.player.pause();
                    PlayerActivity.this.player.setVolume(1.0f);
                    PlayerActivity.this.updatePlayPauseButton(false);
                    PlayerActivity.this.updateMediaSessionState();
                    Toast.makeText((Context)PlayerActivity.this, R.string.sleep_timer_ended, Toast.LENGTH_SHORT).show();
                } else {
                    PlayerActivity.this.sleepTimerHandler.postDelayed(this, stepDelayMs);
                }
            }
        };
        this.sleepTimerHandler.post(this.sleepFadeRunnable);
    }

    private void captureCleanScreenshot() {
        PlayerView pv = (PlayerView)this.findViewById(R.id.player_view);
        if (pv == null) {
            Toast.makeText((Context)this, R.string.player_pro_screenshot_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        PlayerExtrasHelper.captureVideoSurface(this, pv, new PlayerExtrasHelper.ScreenshotCallback() {
            @Override
            public void onSuccess(@NonNull String displayPath) {
                if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                    Toast.makeText((Context)PlayerActivity.this, R.string.player_pro_screenshot_saved, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onError(@NonNull String message) {
                if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                    Toast.makeText((Context)PlayerActivity.this, R.string.player_pro_screenshot_failed, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onUnsupported() {
                if (!PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                    Toast.makeText((Context)PlayerActivity.this, R.string.player_pro_screenshot_unsupported, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void setAudioOnlyMode(boolean enabled) {
        this.isAudioOnlyMode = enabled;
        this.syncOverlayBackCallbackState();
        PlayerView pv = (PlayerView)this.findViewById(R.id.player_view);
        View root = this.findViewById(R.id.player_root);
        if (enabled) {
            UiPolish.applyAmbientGlow(this.findViewById(R.id.audio_only_glow), this.activePrimaryColor());
            if (this.layoutAudioOnlyOverlay != null) {
                UiPolish.animateVisibility(this.layoutAudioOnlyOverlay, true, this.dpToPx(16.0f));
            }
            if (this.tvAudioOnlyTitle != null) {
                String title = this.currentDisplayTitle != null ? this.currentDisplayTitle : this.getString(R.string.player_pro_audio_only);
                this.tvAudioOnlyTitle.setText(title);
            }
            this.updatePlayPauseButton(this.player != null && this.player.isPlaying());
            if (pv != null) {
                pv.setVisibility(View.INVISIBLE);
            }
            if (this.trackSelector != null) {
                this.trackSelector.setParameters(this.trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
            }
            this.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (root != null) {
                root.setKeepScreenOn(false);
            }
            if (this.player != null) {
                this.player.setWakeMode(C.WAKE_MODE_NETWORK);
            }
            if (this.btnAudioOnly != null) {
                this.btnAudioOnly.setColorFilter(this.activePrimaryColor());
            }
            this.hideControls();
            this.updateMediaSessionState();
            Toast.makeText((Context)this, R.string.player_pro_audio_only_enabled, Toast.LENGTH_SHORT).show();
        } else {
            if (this.layoutAudioOnlyOverlay != null) {
                UiPolish.animateVisibility(this.layoutAudioOnlyOverlay, false, this.dpToPx(16.0f));
            }
            if (pv != null) {
                pv.setVisibility(View.VISIBLE);
            }
            if (this.trackSelector != null) {
                this.trackSelector.setParameters(this.trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build());
            }
            this.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (root != null) {
                root.setKeepScreenOn(true);
            }
            if (this.player != null) {
                this.player.setWakeMode(C.WAKE_MODE_NONE);
            }
            if (this.btnAudioOnly != null) {
                this.btnAudioOnly.setColorFilter(ContextCompat.getColor((Context)this, R.color.dim));
            }
            this.showControls();
            Toast.makeText((Context)this, R.string.player_pro_audio_only_disabled, Toast.LENGTH_SHORT).show();
        }
    }

    private void recallPreviousChannel() {
        PlayerExtrasHelper.ChannelEntry prev = this.channelRecallTracker.getPrevious();
        if (prev == null || prev.streamUrl.isEmpty()) {
            Toast.makeText((Context)this, R.string.player_pro_channel_recall_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        int targetIndex = prev.index;
        IptvModels.Item matchedItem = null;
        if (targetIndex >= 0 && targetIndex < this.liveChannelList.size()) {
            IptvModels.Item candidate = this.liveChannelList.get(targetIndex);
            if (candidate != null && prev.streamUrl.equals(candidate.streamUrl)) {
                matchedItem = candidate;
            }
        }
        if (matchedItem == null) {
            for (int i = 0; i < this.liveChannelList.size(); i++) {
                IptvModels.Item candidate = this.liveChannelList.get(i);
                if (candidate == null) continue;
                boolean idMatch = prev.id != null && !prev.id.isEmpty() && prev.id.equals(candidate.id);
                boolean urlMatch = prev.streamUrl.equals(candidate.streamUrl);
                if (idMatch || urlMatch) {
                    matchedItem = candidate;
                    targetIndex = i;
                    break;
                }
            }
        }
        if (matchedItem == null) {
            matchedItem = new IptvModels.Item(
                    prev.id != null ? prev.id : "",
                    prev.name != null ? prev.name : "",
                    "",
                    "ts",
                    "live",
                    prev.streamUrl,
                    this.m1CatId != null ? this.m1CatId : "",
                    0);
            matchedItem.epgChannelId = prev.epgChannelId;
        }
        this.tuneToChannel(matchedItem, targetIndex);
        String label = matchedItem.name != null && !matchedItem.name.isEmpty() ? matchedItem.name : this.getString(R.string.player_pro_channel_recall);
        this.showGestureIndicator(this.getString(R.string.player_pro_channel_recall_switched, label));
        this.m1Handler.removeCallbacks(this::hideGestureIndicator);
        this.m1Handler.postDelayed(this::hideGestureIndicator, 1500L);
    }

    private void updateChannelRecallButtonUI() {
        if (this.btnChannelRecall == null) {
            return;
        }
        boolean ready = this.channelRecallTracker.canRecall();
        this.btnChannelRecall.setColorFilter(ready ? this.activePrimaryColor() : ContextCompat.getColor((Context)this, R.color.dim));
        this.btnChannelRecall.setAlpha(ready ? 1.0f : 0.65f);
    }

    private int activePrimaryColor() {
        int fallback = ContextCompat.getColor((Context)this, R.color.accent);
        return UiPolish.resolveThemeColor(this, androidx.appcompat.R.attr.colorPrimary, fallback);
    }

    private int activeSecondaryColor() {
        int fallback = ContextCompat.getColor((Context)this, R.color.accent_light);
        return UiPolish.resolveThemeColor(this, com.google.android.material.R.attr.colorSecondary, fallback);
    }

    private void updateEqualizerButtonTint() {
        if (this.btnEqualizer == null) {
            return;
        }
        boolean eqActive = this.overboostGainMb > 0
                || (this.settingsStore != null && (this.settingsStore.isEqEnabled()
                || this.settingsStore.isEqBoostEnabled()
                || this.settingsStore.isNightModeEnabled()));
        this.btnEqualizer.setColorFilter(eqActive ? this.activePrimaryColor() : ContextCompat.getColor((Context)this, R.color.dim));
    }

    private void applySubtitleStyling() {
        if (this.settingsStore == null) return;
        int sizeSp = this.settingsStore.getSubTextSizeSp();
        int textColor = this.settingsStore.getSubTextColor();
        int bgAlpha = this.settingsStore.getSubBgAlpha();
        int bgColor = bgAlpha <= 0 ? Color.TRANSPARENT : Color.argb(bgAlpha, 0, 0, 0);
        CaptionStyleCompat style = new CaptionStyleCompat(
                textColor,
                bgColor,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                0xCC000000,
                null
        );
        PlayerView pv = (PlayerView) this.findViewById(R.id.player_view);
        SubtitleView pvSub = pv != null ? pv.getSubtitleView() : null;
        applyStyleToSubtitleView(pvSub, style, sizeSp);
        applyStyleToSubtitleView(this.liveAiSubtitleView, style, sizeSp);
    }

    private static void applyStyleToSubtitleView(@Nullable SubtitleView sv,
                                                 @NonNull CaptionStyleCompat style,
                                                 int sizeSp) {
        if (sv == null) return;
        sv.setApplyEmbeddedStyles(false);
        sv.setApplyEmbeddedFontSizes(false);
        sv.setStyle(style);
        sv.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (float) sizeSp);
    }

    private void showSubtitleStyleDialog() {
        if (this.settingsStore == null) return;
        String[] entries = new String[]{
                getString(R.string.settings_sub_size) + ": " + SettingsStore.formatSubSize(this.settingsStore.getSubTextSizeSp()),
                getString(R.string.settings_sub_color) + ": " + SettingsStore.formatSubColor(this.settingsStore.getSubTextColor()),
                getString(R.string.settings_sub_bg) + ": " + SettingsStore.formatSubBgAlpha(this.settingsStore.getSubBgAlpha())
        };
        new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.subtitle_style_action)
                .setItems(entries, (d, which) -> {
                    if (which == 0) {
                        new MaterialAlertDialogBuilder((Context)this)
                                .setTitle(R.string.settings_sub_size)
                                .setItems(SettingsStore.SUB_SIZE_LABELS, (d2, i) -> {
                                    this.settingsStore.setSubTextSizeSp(SettingsStore.SUB_SIZE_OPTIONS[i]);
                                    this.applySubtitleStyling();
                                })
                                .show();
                    } else if (which == 1) {
                        new MaterialAlertDialogBuilder((Context)this)
                                .setTitle(R.string.settings_sub_color)
                                .setItems(SettingsStore.SUB_COLOR_LABELS, (d2, i) -> {
                                    this.settingsStore.setSubTextColor(SettingsStore.SUB_COLOR_OPTIONS[i]);
                                    this.applySubtitleStyling();
                                })
                                .show();
                    } else {
                        new MaterialAlertDialogBuilder((Context)this)
                                .setTitle(R.string.settings_sub_bg)
                                .setItems(SettingsStore.SUB_BG_ALPHA_LABELS, (d2, i) -> {
                                    this.settingsStore.setSubBgAlpha(SettingsStore.SUB_BG_ALPHA_OPTIONS[i]);
                                    this.applySubtitleStyling();
                                })
                                .show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void updateActiveControlTints() {
        int activeColor = this.activePrimaryColor();
        int dimColor = ContextCompat.getColor((Context)this, R.color.dim);
        this.updateSubtitleButtonUI();
        this.updateEqualizerButtonTint();
        this.updateAbLoopUI();
        this.updateBookmarkButtonTint();
        this.updateChannelRecallButtonUI();
        if (this.btnLock != null) {
            this.btnLock.setColorFilter(this.isControlsLocked ? activeColor : dimColor);
        }
        if (this.btnAudioOnly != null) {
            this.btnAudioOnly.setColorFilter(this.isAudioOnlyMode ? activeColor : dimColor);
        }
    }

    @NonNull
    private String currentBookmarkMediaKey() {
        return VideoBookmarkStore.resolveMediaKey(this.posKey, this.currentUrl);
    }

    private void updateBookmarkButtonTint() {
        if (this.btnBookmark == null) {
            return;
        }
        boolean isLive = this.isCurrentStreamLive();
        boolean hasBookmarks = !isLive
                && VideoBookmarkStore.get((Context)this).getCountForMedia(this.currentBookmarkMediaKey()) > 0;
        this.btnBookmark.setColorFilter(hasBookmarks
                ? this.activePrimaryColor()
                : ContextCompat.getColor((Context)this, R.color.dim));
        this.btnBookmark.setAlpha(isLive ? 0.5f : 1.0f);
    }

    private void onQuickAddBookmarkClicked() {
        if (this.player == null || this.isCurrentStreamLive()) {
            Toast.makeText((Context)this, R.string.player_pro_bookmarks_live_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        long pos = this.player.getCurrentPosition();
        if (pos < 0L) {
            Toast.makeText((Context)this, R.string.player_pro_bookmarks_live_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        String key = this.currentBookmarkMediaKey();
        if (key.isEmpty()) {
            return;
        }
        VideoBookmarkStore.Bookmark added = VideoBookmarkStore.get((Context)this).add(key, pos, "");
        if (added != null) {
            this.updateBookmarkButtonTint();
            Toast.makeText((Context)this,
                    this.getString(R.string.player_pro_bookmark_added_toast,
                            PlayerExtrasHelper.formatDurationCompact(added.positionMs)),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void showVideoBookmarkSheet() {
        if (this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.activeBookmarkSheet != null && this.activeBookmarkSheet.isShowing()) {
            this.activeBookmarkSheet.dismiss();
        }
        final VideoBookmarkSheet sheet = new VideoBookmarkSheet(new VideoBookmarkSheet.Host() {
            @Override
            @NonNull
            public Activity hostActivity() {
                return PlayerActivity.this;
            }

            @Override
            public boolean isHostAlive() {
                return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
            }

            @Override
            @NonNull
            public String mediaKey() {
                return PlayerActivity.this.currentBookmarkMediaKey();
            }

            @Override
            @Nullable
            public String mediaTitle() {
                return PlayerActivity.this.currentDisplayTitle;
            }

            @Override
            public long currentPositionMs() {
                return PlayerActivity.this.player != null ? PlayerActivity.this.player.getCurrentPosition() : -1L;
            }

            @Override
            public boolean isLiveStream() {
                return PlayerActivity.this.isCurrentStreamLive();
            }

            @Override
            public void onSeekToBookmark(long positionMs) {
                if (PlayerActivity.this.player == null || PlayerActivity.this.isCurrentStreamLive()) {
                    return;
                }
                long dur = PlayerActivity.this.player.getDuration();
                long target = Math.max(0L, positionMs);
                if (dur > 0L) {
                    target = Math.min(dur, target);
                }
                PlayerActivity.this.player.seekTo(target);
                PlayerActivity.this.updateProgress();
                PlayerActivity.this.resetAutoHideControls();
            }

            @Override
            public void onBookmarksChanged() {
                PlayerActivity.this.updateBookmarkButtonTint();
            }

            @Override
            public void onSheetDismissed() {
                if (PlayerActivity.this.activeBookmarkSheet != null && !PlayerActivity.this.activeBookmarkSheet.isShowing()) {
                    PlayerActivity.this.activeBookmarkSheet = null;
                }
                PlayerActivity.this.resetAutoHideControls();
            }
        });
        this.activeBookmarkSheet = sheet;
        sheet.show();
    }

    private void showPlayerProControlSheet() {
        if (this.isFinishing() || this.isDestroyed()) {
            return;
        }
        if (this.activeProControlSheet != null && this.activeProControlSheet.isShowing()) {
            this.activeProControlSheet.dismiss();
        }
        final PlayerProControlSheet sheet = new PlayerProControlSheet(new PlayerProControlSheet.Host() {
            @Override
            @NonNull
            public Activity hostActivity() {
                return PlayerActivity.this;
            }

            @Override
            public boolean isHostAlive() {
                return !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed();
            }

            @Override
            public float currentSpeed() {
                return PlayerActivity.this.effectivePlaybackSpeed();
            }

            @Override
            public boolean isSkipSilenceEnabled() {
                return PlayerActivity.this.skipSilenceEnabled;
            }

            @Override
            public boolean isRepeatOneEnabled() {
                return PlayerActivity.this.repeatOneActive;
            }

            @Override
            public boolean isMirrorFlipEnabled() {
                return PlayerActivity.this.mirrorFlipActive;
            }

            @Override
            public int eyeCareLevel() {
                return PlayerActivity.this.eyeCareLevel;
            }

            @Override
            public int bookmarkCount() {
                if (PlayerActivity.this.isCurrentStreamLive()) {
                    return 0;
                }
                return VideoBookmarkStore.get((Context)PlayerActivity.this)
                        .getCountForMedia(PlayerActivity.this.currentBookmarkMediaKey());
            }

            @Override
            public boolean isLiveStream() {
                return PlayerActivity.this.isCurrentStreamLive();
            }

            @Override
            public void onSpeedSelected(float speed) {
                PlayerActivity.this.applyProSpeed(speed);
            }

            @Override
            public void onSkipSilenceChanged(boolean enabled) {
                PlayerActivity.this.setSkipSilenceEnabled(enabled);
            }

            @Override
            public void onRepeatOneChanged(boolean enabled) {
                PlayerActivity.this.setRepeatOneEnabled(enabled);
            }

            @Override
            public void onMirrorFlipChanged(boolean enabled) {
                PlayerActivity.this.setMirrorFlipEnabled(enabled);
            }

            @Override
            public void onEyeCareLevelChanged(int level) {
                PlayerActivity.this.setEyeCareLevel(level);
            }

            @Override
            public void onOpenBookmarksClicked() {
                PlayerActivity.this.showVideoBookmarkSheet();
            }

            @Override
            public void onSheetDismissed() {
                if (PlayerActivity.this.activeProControlSheet != null && !PlayerActivity.this.activeProControlSheet.isShowing()) {
                    PlayerActivity.this.activeProControlSheet = null;
                }
                PlayerActivity.this.resetAutoHideControls();
            }
        });
        this.activeProControlSheet = sheet;
        sheet.show();
    }

    private void dismissPlayerProSheets() {
        if (this.activeProControlSheet != null) {
            this.activeProControlSheet.dismiss();
            this.activeProControlSheet = null;
        }
        if (this.activeBookmarkSheet != null) {
            this.activeBookmarkSheet.dismiss();
            this.activeBookmarkSheet = null;
        }
    }

    private void applyProSpeed(float speed) {
        if (this.isSpeedBoostActive) {
            this.isSpeedBoostActive = false;
            this.isLongPressActive = false;
            if (this.tvIndicatorHold != null) {
                this.tvIndicatorHold.removeCallbacks(this.hideHoldIndicatorRunnable);
                this.tvIndicatorHold.animate().cancel();
                this.tvIndicatorHold.setAlpha(1.0f);
                this.tvIndicatorHold.setVisibility(8);
            }
        }
        float clamped = PlayerProControlSheet.clampProSpeed(speed);
        this.currentPlaybackSpeed = clamped;
        if (this.player != null) {
            this.player.setPlaybackSpeed(clamped);
        }
        String speedLabel = PlayerProControlSheet.formatProSpeed(clamped);
        if (this.btnSpeed != null) {
            this.btnSpeed.setText((CharSequence)speedLabel);
        }
        this.updateFinishTimeDisplay();
        this.updatePipActions();
        this.updateMediaSessionState();
    }

    private void setSkipSilenceEnabled(boolean enabled) {
        this.skipSilenceEnabled = enabled;
        PlaybackPrefs.get((Context)this).setSkipSilenceEnabled(enabled);
        this.applySkipSilenceState();
    }

    private void applySkipSilenceState() {
        if (this.player != null) {
            try {
                this.player.setSkipSilenceEnabled(this.skipSilenceEnabled);
            } catch (Throwable ignored) {
            }
        }
    }

    private void setRepeatOneEnabled(boolean enabled) {
        if (enabled && this.isCurrentStreamLive()) {
            this.repeatOneActive = false;
            this.applyRepeatModeState();
            Toast.makeText((Context)this, R.string.player_pro_repeat_live_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        this.repeatOneActive = enabled;
        this.applyRepeatModeState();
    }

    private void applyRepeatModeState() {
        if (this.player != null) {
            this.player.setRepeatMode(this.repeatOneActive ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        }
    }

    private void setMirrorFlipEnabled(boolean enabled) {
        this.mirrorFlipActive = enabled;
        this.applyZoomState();
    }

    private void setEyeCareLevel(int level) {
        int clamped = PlaybackPrefs.clampEyeCareLevel(level);
        this.eyeCareLevel = clamped;
        PlaybackPrefs.get((Context)this).setEyeCareLevel(clamped);
        this.applyEyeCareOverlay();
    }

    private void applyEyeCareOverlay() {
        if (this.eyeCareOverlay == null) {
            return;
        }
        int level = PlaybackPrefs.clampEyeCareLevel(this.eyeCareLevel);
        this.eyeCareLevel = level;
        if (level <= 0) {
            this.eyeCareOverlay.setBackgroundColor(Color.TRANSPARENT);
            this.eyeCareOverlay.setVisibility(View.GONE);
        } else {
            this.eyeCareOverlay.setBackgroundColor(PlayerProControlSheet.eyeCareColorForLevel(level));
            this.eyeCareOverlay.setVisibility(View.VISIBLE);
        }
    }

    private void resetPlayerProSessionToggles() {
        this.mirrorFlipActive = false;
        this.repeatOneActive = false;
        this.applyRepeatModeState();
        this.applyMirrorState();
    }

    private void updateCenterTransportButtonsVisibility() {
        int seekVis = this.isCurrentStreamLive() ? View.GONE : View.VISIBLE;
        if (this.btnRewind != null) {
            this.btnRewind.setVisibility(seekVis);
        }
        if (this.btnForward != null) {
            this.btnForward.setVisibility(seekVis);
        }
    }

    private void updateClockAndBatteryPill(boolean force) {
        if (this.tvClockBatteryPill == null) {
            return;
        }
        long nowMono = SystemClock.elapsedRealtime();
        if (!force && (nowMono - this.lastClockUpdateRealtimeMs) < 10000L) {
            return;
        }
        this.lastClockUpdateRealtimeMs = nowMono;
        int batteryPct = PlayerExtrasHelper.getBatteryPercentage(this);
        String text = PlayerExtrasHelper.formatClockAndBattery(System.currentTimeMillis(), batteryPct);
        if (!text.equals(this.lastClockBatteryText)) {
            this.lastClockBatteryText = text;
            this.tvClockBatteryPill.setText(text);
        }
        if (this.tvClockBatteryPill.getVisibility() != View.VISIBLE) {
            this.tvClockBatteryPill.setVisibility(View.VISIBLE);
        }
    }

    private void translateCurrentSubtitleWithAi() {
        if (ArabicContent.enabled()) {
            return;
        }
        if (!SrtAiTranslator.hasApiKey((Context)this)) {
            Toast.makeText((Context)this, R.string.player_pro_ai_translate_no_key, Toast.LENGTH_LONG).show();
            return;
        }
        if (this.activeTranslationTask != null) {
            this.activeTranslationTask.cancel();
            this.activeTranslationTask = null;
        }
        if (this.activeExtractionTask != null) {
            this.activeExtractionTask.cancel();
            this.activeExtractionTask = null;
        }
        if (this.activeMuxTask != null) {
            this.activeMuxTask.cancel();
            this.activeMuxTask = null;
        }
        this.subSyncRefreshHandler.removeCallbacksAndMessages(null);
        this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
        this.subtitleOffsetState.resetEpisodeSession();
        this.resetSubtitleAutoSyncSession();
        final File srcFile = this.subtitleSrcFile();
        final Uri subUri = this.currentSubtitleUri;
        final String remoteSubUrl = this.sidecarSubtitleUrl;
        if (!srcFile.exists() && subUri == null && (remoteSubUrl == null || remoteSubUrl.isEmpty())) {
            Toast.makeText((Context)this, R.string.player_pro_ai_translate_no_sub, Toast.LENGTH_SHORT).show();
            return;
        }

        LinearLayout box = new LinearLayout((Context)this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = this.dpToPx(20.0f);
        box.setPadding(pad, pad, pad, pad);
        ProgressBar bar = new ProgressBar((Context)this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        TextView tvProgress = new TextView((Context)this);
        tvProgress.setPadding(0, this.dpToPx(10.0f), 0, 0);
        tvProgress.setTextColor(ContextCompat.getColor((Context)this, R.color.text));
        tvProgress.setText(this.getString(R.string.player_pro_ai_translate_progress, 0, 0));
        box.addView(bar);
        box.addView(tvProgress);

        final boolean[] cancelled = {false};
        final AlertDialog progressDialog = new MaterialAlertDialogBuilder((Context)this)
                .setTitle(R.string.player_pro_ai_translate_sub)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(R.string.cancel, (d, w) -> {
                    cancelled[0] = true;
                    if (this.activeTranslationTask != null) {
                        this.activeTranslationTask.cancel();
                        this.activeTranslationTask = null;
                    }
                })
                .show();

        final SrtAiTranslator.Callback cb = new SrtAiTranslator.Callback() {
            @Override
            public void onProgress(int translatedCues, int totalCues) {
                if (cancelled[0] || PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                    return;
                }
                if (totalCues > 0) {
                    bar.setIndeterminate(false);
                    bar.setMax(totalCues);
                    bar.setProgress(Math.min(totalCues, translatedCues));
                }
                tvProgress.setText(PlayerActivity.this.getString(R.string.player_pro_ai_translate_progress, translatedCues, totalCues));
            }

            @Override
            public void onSuccess(File translatedSrtFile, String translatedSrtContent) {
                PlayerActivity.this.activeTranslationTask = null;
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
                if (cancelled[0] || PlayerActivity.this.isFinishing() || PlayerActivity.this.isDestroyed()) {
                    return;
                }
                PlayerActivity.this.applyAiTranslatedSubtitle(translatedSrtFile, translatedSrtContent);
            }

            @Override
            public void onError(String message) {
                PlayerActivity.this.activeTranslationTask = null;
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
                if (!cancelled[0] && !PlayerActivity.this.isFinishing() && !PlayerActivity.this.isDestroyed()) {
                    String msg = message != null ? message : "Error";
                    Toast.makeText((Context)PlayerActivity.this,
                            PlayerActivity.this.getString(R.string.player_pro_ai_translate_failed, msg),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onCancelled() {
                PlayerActivity.this.activeTranslationTask = null;
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
            }
        };

        if (srcFile.exists()) {
            this.activeTranslationTask = SrtAiTranslator.translateFile((Context)this, srcFile, cb);
        } else if (subUri != null) {
            this.activeTranslationTask = SrtAiTranslator.translateUri((Context)this, subUri, cb);
        } else {
            new Thread(() -> {
                try {
                    String rawSub = this.downloadTextWithHeaders(remoteSubUrl);
                    this.runOnUiThread(() -> {
                        if (!cancelled[0] && !this.isFinishing() && !this.isDestroyed()) {
                            this.activeTranslationTask = SrtAiTranslator.translateText((Context)this, rawSub, this.subtitleCacheKey(), cb);
                        }
                    });
                } catch (Throwable t) {
                    this.runOnUiThread(() -> cb.onError(t.getMessage() != null ? t.getMessage() : "Download failed"));
                }
            }, "player-pro-sub-dl").start();
        }
    }

    private void applyAiTranslatedSubtitle(File translatedSrtFile, String translatedSrtContent) {
        try {
            this.setLiveAiSubtitleEnabled(false, false);
        this.subtitleOffsetState.setUpcomingCuesListener(null);
            File subsDir = new File(this.getCacheDir(), "subs");
            if (!subsDir.exists()) {
                subsDir.mkdirs();
            }
            File src = this.subtitleSrcFile();
            try (FileOutputStream fos = new FileOutputStream(src)) {
                fos.write(translatedSrtContent.getBytes(StandardCharsets.UTF_8));
            }
            File vtt = new File(subsDir, "sub_" + this.subtitleCacheKey() + ".vtt");
            try (FileOutputStream fos = new FileOutputStream(vtt)) {
                fos.write(SubtitleTextUtil.toWebVtt(translatedSrtContent, 0L).getBytes(StandardCharsets.UTF_8));
            }
            this.bakedExternalSubtitleOffsetMs = 0L;
            String baseName = this.currentSubtitleName != null && !this.currentSubtitleName.isEmpty()
                    ? this.currentSubtitleName
                    : "subtitle";
            String aiName = baseName.contains("(AI)") ? baseName : (baseName + " (AI)");
            File savedFile = SavedSubtitleStore.get((Context)this)
                    .saveFromText(this.currentSavedSubtitleKey(), translatedSrtContent, aiName);
            File finalSrt = (savedFile != null && savedFile.exists()) ? savedFile : translatedSrtFile;
            this.activeStremioSubUrl = null;
            this.currentSubtitleUri = Uri.fromFile(finalSrt);
            this.currentSubtitleName = aiName;
            this.persistSubtitleOffset();
            this.persistSubtitleScaleFactor();
            if (this.entryId > 0L && this.store != null) {
                this.store.updateSubtitle(this.entryId, this.currentSubtitleUri.toString(), aiName);
            }
            this.applySubtitleFile(vtt, aiName);
            this.updateSubtitleButtonUI();
            Toast.makeText((Context)this, R.string.player_pro_ai_translate_done, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText((Context)this, R.string.subtitle_error, Toast.LENGTH_SHORT).show();
        }
    }

    private String downloadTextWithHeaders(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            if (this.customHttpHeaders != null) {
                for (Map.Entry<String, String> entry : this.customHttpHeaders.entrySet()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code);
            }
            try (InputStream is = conn.getInputStream()) {
                return SubtitleTextUtil.decode(SubtitleTextUtil.readAll(is));
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static class ChannelDrawerAdapter
    extends RecyclerView.Adapter<ChannelDrawerAdapter.VH> {
        private final List<IptvModels.Item> items;
        private final OnItemClickListener listener;
        private String selectedId = null;

        ChannelDrawerAdapter(List<IptvModels.Item> items, OnItemClickListener listener) {
            this.items = items;
            this.listener = listener;
        }

        void setSelectedId(String id2) {
            this.selectedId = id2;
            this.notifyDataSetChanged();
        }

        @NonNull
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            LinearLayout itemLayout = new LinearLayout(ctx);
            itemLayout.setOrientation(LinearLayout.HORIZONTAL);
            RecyclerView.LayoutParams rowLp = new RecyclerView.LayoutParams(-1, -2);
            rowLp.bottomMargin = Math.round(4.0f * density);
            itemLayout.setLayoutParams(rowLp);
            int padH = Math.round(12.0f * density);
            int padV = Math.round(10.0f * density);
            itemLayout.setPadding(padH, padV, padH, padV);
            itemLayout.setMinimumHeight(Math.round(44.0f * density));
            itemLayout.setGravity(android.view.Gravity.CENTER_VERTICAL);
            itemLayout.setFocusable(true);
            itemLayout.setClickable(true);
            TextView tv = new TextView(ctx);
            tv.setId(android.R.id.text1);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.text));
            tv.setTextSize(14.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            itemLayout.addView(tv);
            TextView badge = new TextView(ctx);
            badge.setId(android.R.id.text2);
            badge.setText(ctx.getString(R.string.player_channel_live_dot));
            badge.setTextSize(11.0f);
            badge.setPadding(Math.round(8.0f * density), 0, 0, 0);
            badge.setVisibility(View.GONE);
            itemLayout.addView(badge);
            int focusAccent = UiPolish.resolveThemeColor(ctx, androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            UiPolish.attachSpringTouch(itemLayout);
            UiPolish.attachFocusRing(itemLayout, focusAccent, 14.0f);
            return new VH(itemLayout, tv, badge);
        }

        public void onBindViewHolder(@NonNull VH holder, int position) {
            IptvModels.Item item = this.items.get(position);
            Context ctx = holder.itemView.getContext();
            int accentColor = UiPolish.resolveThemeColor(ctx, androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            holder.text.setText(item.name != null ? item.name : ctx.getString(R.string.multiview_live_badge));
            boolean isSelected = this.selectedId != null && this.selectedId.equals(item.id);
            if (isSelected) {
                holder.text.setTextColor(accentColor);
                holder.text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                holder.badge.setTextColor(accentColor);
                holder.badge.setVisibility(View.VISIBLE);
                holder.itemView.setBackgroundResource(R.drawable.bg_player_drawer_item_active);
            } else {
                holder.text.setTextColor(ContextCompat.getColor(ctx, R.color.text));
                holder.text.setTypeface(android.graphics.Typeface.DEFAULT);
                holder.badge.setVisibility(View.GONE);
                holder.itemView.setBackgroundResource(R.drawable.bg_player_drawer_item_ripple);
            }
            holder.itemView.setOnClickListener(v -> {
                if (this.listener != null) {
                    this.listener.onItemClick(item, position);
                }
            });
        }

        public int getItemCount() {
            return this.items.size();
        }

        static interface OnItemClickListener {
            public void onItemClick(IptvModels.Item var1, int var2);
        }

        static class VH
        extends RecyclerView.ViewHolder {
            final TextView text;
            final TextView badge;

            VH(@NonNull View itemView, TextView text, TextView badge) {
                super(itemView);
                this.text = text;
                this.badge = badge;
            }
        }
    }
}
