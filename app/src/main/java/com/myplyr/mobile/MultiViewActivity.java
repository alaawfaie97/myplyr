package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.text.SubtitleParser;
import androidx.media3.extractor.ts.TsExtractor;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.myplyr.mobile.i18n.T;

/**
 * شاشة المشاهدة المتعددة (Multi-View / Quad-View) — ميزة R1 / M1.
 * تتيح تشغيل قناتين (Split 50/50) أو 4 قنوات معاً (2×2) في نفس الوقت
 * مع توجيه الصوت بلمسة واحدة للشاشة النشطة وإسكات الشاشات الأخرى.
 */
@OptIn(markerClass = UnstableApi.class)
public class MultiViewActivity extends AppCompatActivity {

    public static final int MODE_DUAL = 2;
    public static final int MODE_QUAD = 4;

    private int currentMode = MODE_DUAL;
    private int activeAudioSlot = 0;

    private long subId = -1;
    private String catId = "all";
    private String server;
    private String username;
    private String password;
    private String subType;

    private TextView tvSubtitle;
    private MaterialButton btnToggleMode;
    private LinearLayout rowBottom;

    private final PlayerView[] playerViews = new PlayerView[4];
    private final ExoPlayer[] players = new ExoPlayer[4];
    private final View[] borderViews = new View[4];
    private final TextView[] tvNames = new TextView[4];
    private final TextView[] tvAudios = new TextView[4];
    private final ProgressBar[] pbLoadings = new ProgressBar[4];
    private final View[] btnEmpties = new View[4];
    private final ImageButton[] btnChanges = new ImageButton[4];
    private final ImageButton[] btnFullscreens = new ImageButton[4];
    private final FrameLayout[] tileContainers = new FrameLayout[4];

    private final IptvModels.Item[] slotItems = new IptvModels.Item[4];
    private final List<IptvModels.Item> catalogChannels = new ArrayList<>();

    @Nullable
    private AudioManager audioManager;
    @Nullable
    private AudioFocusRequest audioFocusRequest;
    private boolean audioDucked = false;
    private boolean pausedByAudioFocus = false;
    private final AudioManager.OnAudioFocusChangeListener audioFocusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pausedByAudioFocus = (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
            audioDucked = false;
            for (ExoPlayer p : players) {
                if (p != null && p.isPlaying()) {
                    p.pause();
                }
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            audioDucked = true;
            applyActiveAudioVolume();
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            audioDucked = false;
            applyActiveAudioVolume();
            if (pausedByAudioFocus) {
                pausedByAudioFocus = false;
                for (int i = 0; i < 4; i++) {
                    if (currentMode == MODE_DUAL && i >= 2) continue;
                    if (players[i] != null && slotItems[i] != null) {
                        players[i].play();
                    }
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SettingsStore settingsStore = new SettingsStore(this);
        if (settingsStore.isLightTheme()) {
            getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        }
        setTheme(settingsStore.getPlayerThemeResId());
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_multi_view);
        applyFullscreenAndInsets();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        extractIntentData();
        initViews();
        setupSlots();
        loadCatalogChannels();
        populateInitialChannels();
        selectAudioSlot(0);
    }

    private void extractIntentData() {
        Intent intent = getIntent();
        if (intent != null) {
            subId = intent.getLongExtra("sub_id", -1L);
            if (subId <= 0) {
                subId = IptvStore.currentSubId();
            }
            catId = intent.getStringExtra("cat_id");
            server = intent.getStringExtra("server");
            username = intent.getStringExtra("username");
            password = intent.getStringExtra("password");
            subType = intent.getStringExtra("type");

            ArrayList<String> urls = intent.getStringArrayListExtra("initial_urls");
            ArrayList<String> names = intent.getStringArrayListExtra("initial_names");
            ArrayList<String> ids = intent.getStringArrayListExtra("initial_ids");
            if (urls != null && !urls.isEmpty()) {
                for (int i = 0; i < urls.size(); i++) {
                    String u = urls.get(i);
                    String n = (names != null && i < names.size()) ? names.get(i) : (T.tr("قناة ", "Channel ") + (i + 1));
                    String id = (ids != null && i < ids.size()) ? ids.get(i) : String.valueOf(i + 1);
                    catalogChannels.add(new IptvModels.Item(id, n, null, null, "live", u, catId, i + 1));
                }
            }

            // Single channel passed from PlayerActivity
            String singleUrl = intent.getStringExtra("channel_url");
            String singleName = intent.getStringExtra("channel_name");
            String singleId = intent.getStringExtra("channel_id");
            if (singleUrl != null && !singleUrl.isEmpty()) {
                IptvModels.Item singleItem = new IptvModels.Item(
                        singleId != null ? singleId : "1",
                        singleName != null ? singleName : T.tr("القناة الحالية", "Current channel"),
                        null, null, "live", singleUrl, catId, 1);
                if (catalogChannels.isEmpty()) {
                    catalogChannels.add(singleItem);
                } else if (!catalogChannels.get(0).streamUrl.equals(singleUrl)) {
                    catalogChannels.add(0, singleItem);
                }
            }
        }
    }

    private void initViews() {
        int focusAccent = resolveActiveAccentColor();
        ImageButton btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            UiPolish.attachSpringTouch(btnBack);
            UiPolish.attachFocusRing(btnBack, focusAccent, 21f);
            btnBack.setOnClickListener(v -> finish());
        }

        tvSubtitle = findViewById(R.id.tv_multiview_subtitle);
        btnToggleMode = findViewById(R.id.btn_toggle_mode);
        rowBottom = findViewById(R.id.row_bottom);

        if (btnToggleMode != null) {
            UiPolish.attachSpringTouch(btnToggleMode);
            UiPolish.attachFocusRing(btnToggleMode, focusAccent, 20f);
            btnToggleMode.setOnClickListener(v -> {
                int target = (currentMode == MODE_DUAL) ? MODE_QUAD : MODE_DUAL;
                setMode(target);
            });
        }

        // Slot 0
        tileContainers[0] = findViewById(R.id.tile_container_0);
        playerViews[0] = findViewById(R.id.player_view_0);
        borderViews[0] = findViewById(R.id.view_border_0);
        tvNames[0] = findViewById(R.id.tv_tile_name_0);
        tvAudios[0] = findViewById(R.id.tv_tile_audio_0);
        pbLoadings[0] = findViewById(R.id.pb_tile_0);
        btnEmpties[0] = findViewById(R.id.btn_tile_empty_0);
        btnChanges[0] = findViewById(R.id.btn_tile_change_0);
        btnFullscreens[0] = findViewById(R.id.btn_tile_fullscreen_0);

        // Slot 1
        tileContainers[1] = findViewById(R.id.tile_container_1);
        playerViews[1] = findViewById(R.id.player_view_1);
        borderViews[1] = findViewById(R.id.view_border_1);
        tvNames[1] = findViewById(R.id.tv_tile_name_1);
        tvAudios[1] = findViewById(R.id.tv_tile_audio_1);
        pbLoadings[1] = findViewById(R.id.pb_tile_1);
        btnEmpties[1] = findViewById(R.id.btn_tile_empty_1);
        btnChanges[1] = findViewById(R.id.btn_tile_change_1);
        btnFullscreens[1] = findViewById(R.id.btn_tile_fullscreen_1);

        // Slot 2
        tileContainers[2] = findViewById(R.id.tile_container_2);
        playerViews[2] = findViewById(R.id.player_view_2);
        borderViews[2] = findViewById(R.id.view_border_2);
        tvNames[2] = findViewById(R.id.tv_tile_name_2);
        tvAudios[2] = findViewById(R.id.tv_tile_audio_2);
        pbLoadings[2] = findViewById(R.id.pb_tile_2);
        btnEmpties[2] = findViewById(R.id.btn_tile_empty_2);
        btnChanges[2] = findViewById(R.id.btn_tile_change_2);
        btnFullscreens[2] = findViewById(R.id.btn_tile_fullscreen_2);

        // Slot 3
        tileContainers[3] = findViewById(R.id.tile_container_3);
        playerViews[3] = findViewById(R.id.player_view_3);
        borderViews[3] = findViewById(R.id.view_border_3);
        tvNames[3] = findViewById(R.id.tv_tile_name_3);
        tvAudios[3] = findViewById(R.id.tv_tile_audio_3);
        pbLoadings[3] = findViewById(R.id.pb_tile_3);
        btnEmpties[3] = findViewById(R.id.btn_tile_empty_3);
        btnChanges[3] = findViewById(R.id.btn_tile_change_3);
        btnFullscreens[3] = findViewById(R.id.btn_tile_fullscreen_3);

        for (int i = 0; i < 4; i++) {
            if (tileContainers[i] != null) {
                tileContainers[i].setClipToOutline(true);
                UiPolish.attachFocusRing(tileContainers[i], focusAccent, 14f);
            }
            UiPolish.attachSpringTouch(btnEmpties[i]);
            UiPolish.attachFocusRing(btnEmpties[i], focusAccent, 20f);
            UiPolish.attachSpringTouch(btnChanges[i]);
            UiPolish.attachFocusRing(btnChanges[i], focusAccent, 19f);
            UiPolish.attachSpringTouch(btnFullscreens[i]);
            UiPolish.attachFocusRing(btnFullscreens[i], focusAccent, 19f);
        }
    }

    private void applyFullscreenAndInsets() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }

        View root = findViewById(R.id.multiview_root);
        View topBar = findViewById(R.id.multiview_top_bar);
        View tilesContainer = findViewById(R.id.container_tiles);
        if (root == null) return;

        final int topBaseStart = topBar != null ? ViewCompat.getPaddingStart(topBar) : 0;
        final int topBaseTop = topBar != null ? topBar.getPaddingTop() : 0;
        final int topBaseEnd = topBar != null ? ViewCompat.getPaddingEnd(topBar) : 0;
        final int topBaseBottom = topBar != null ? topBar.getPaddingBottom() : 0;

        final int tilesBaseStart = tilesContainer != null ? ViewCompat.getPaddingStart(tilesContainer) : 0;
        final int tilesBaseTop = tilesContainer != null ? tilesContainer.getPaddingTop() : 0;
        final int tilesBaseEnd = tilesContainer != null ? ViewCompat.getPaddingEnd(tilesContainer) : 0;
        final int tilesBaseBottom = tilesContainer != null ? tilesContainer.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            boolean isRtl = ViewCompat.getLayoutDirection(v) == ViewCompat.LAYOUT_DIRECTION_RTL
                    || getResources().getConfiguration().getLayoutDirection() == ViewCompat.LAYOUT_DIRECTION_RTL;
            int insetStart = isRtl ? safe.right : safe.left;
            int insetEnd = isRtl ? safe.left : safe.right;

            if (topBar != null) {
                ViewCompat.setPaddingRelative(
                        topBar,
                        topBaseStart + insetStart,
                        topBaseTop + safe.top,
                        topBaseEnd + insetEnd,
                        topBaseBottom);
            }
            if (tilesContainer != null) {
                ViewCompat.setPaddingRelative(
                        tilesContainer,
                        tilesBaseStart + insetStart,
                        tilesBaseTop,
                        tilesBaseEnd + insetEnd,
                        tilesBaseBottom + safe.bottom);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @ColorInt
    private int resolveActiveAccentColor() {
        return UiPolish.resolveThemeColor(
                this,
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(this, R.color.accent));
    }

    static final int TILE_TARGET_BUFFER_BYTES = 12 * 1024 * 1024;

    static DefaultLoadControl buildTileLoadControl() {
        return new DefaultLoadControl.Builder()
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBufferDurationsMs(3000, 8000, 1000, 2000)
                .setTargetBufferBytes(TILE_TARGET_BUFFER_BYTES)
                .build();
    }

    private void setupSlots() {
        AudioAttributes tileAudioAttrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
        for (int i = 0; i < 4; i++) {
            final int slot = i;

            DefaultRenderersFactory renderersFactory = new SubtitleOffsetRenderersFactory(
                    this, new SubtitleOffsetRenderersFactory.SubtitleOffsetState())
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setUserAgent("VLC/3.0.20 LibVLC/3.0.20");
            DefaultDataSource.Factory dsFactory = new DefaultDataSource.Factory(this, httpFactory);
            SubtitleParser.Factory safeSubParserFactory =
                    SubtitleOffsetRenderersFactory.createSafeSubtitleParserFactory();
            DefaultExtractorsFactory extractorsFactory = new DefaultExtractorsFactory()
                    .setConstantBitrateSeekingEnabled(true)
                    .setTsExtractorTimestampSearchBytes(4500 * TsExtractor.TS_PACKET_SIZE)
                    .setSubtitleParserFactory(safeSubParserFactory);
            DefaultMediaSourceFactory mediaSourceFactory =
                    new DefaultMediaSourceFactory(dsFactory, extractorsFactory)
                            .setSubtitleParserFactory(safeSubParserFactory);
            DefaultTrackSelector tileTrackSelector = new DefaultTrackSelector(this);
            tileTrackSelector.setParameters(
                    tileTrackSelector.buildUponParameters()
                            .setMaxVideoSize(1280, 720)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setPreferredTextLanguages("ar", "ara"));

            // Build ExoPlayer with bounded per-tile LoadControl (4 tiles * 12MB <= 48MB total)
            ExoPlayer p = new ExoPlayer.Builder(this)
                    .setRenderersFactory(renderersFactory)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .setTrackSelector(tileTrackSelector)
                    .setLoadControl(buildTileLoadControl())
                    .build();
            p.setAudioAttributes(tileAudioAttrs, /* handleAudioFocus= */ false);
            p.setHandleAudioBecomingNoisy(true);
            p.setRepeatMode(Player.REPEAT_MODE_OFF);
            p.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int state) {
                    if (pbLoadings[slot] != null) {
                        pbLoadings[slot].setVisibility(state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                    }
                }

                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    if (pbLoadings[slot] != null) {
                        pbLoadings[slot].setVisibility(View.GONE);
                    }
                }
            });

            if (playerViews[slot] != null) {
                playerViews[slot].setPlayer(p);
            }
            players[slot] = p;

            // Tap on tile container routes audio to this tile
            if (tileContainers[slot] != null) {
                tileContainers[slot].setOnClickListener(v -> selectAudioSlot(slot));
            }

            // Change channel button
            if (btnChanges[slot] != null) {
                btnChanges[slot].setOnClickListener(v -> showChannelPicker(slot));
            }

            // Empty state button
            if (btnEmpties[slot] != null) {
                btnEmpties[slot].setOnClickListener(v -> showChannelPicker(slot));
            }

            // Fullscreen button opens channel in single PlayerActivity
            if (btnFullscreens[slot] != null) {
                btnFullscreens[slot].setOnClickListener(v -> openSinglePlayer(slot));
            }
        }
    }

    private void loadCatalogChannels() {
        // Asynchronously load channels from IptvCatalogCache if needed
        if (catalogChannels.size() < 4) {
            new Thread(() -> {
                try {
                    IptvCatalogCache cache = IptvCatalogCache.get(this);
                    List<IptvModels.Item> items = null;
                    if (subId > 0) {
                        items = cache.cachedItems(this, subId, "live", catId, server);
                        if (items == null || items.isEmpty()) {
                            items = cache.cachedItems(this, subId, "live", "all", server);
                        }
                    }
                    if (items != null && !items.isEmpty()) {
                        final List<IptvModels.Item> loaded = items;
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            for (IptvModels.Item it : loaded) {
                                if (it.streamUrl != null && !it.streamUrl.isEmpty()) {
                                    boolean exists = false;
                                    for (IptvModels.Item c : catalogChannels) {
                                        if (c.streamUrl != null && c.streamUrl.equals(it.streamUrl)) {
                                            exists = true;
                                            break;
                                        }
                                    }
                                    if (!exists) {
                                        catalogChannels.add(it);
                                    }
                                }
                            }
                            // Auto fill any remaining empty slots
                            for (int s = 0; s < 4; s++) {
                                if (slotItems[s] == null && s < catalogChannels.size()) {
                                    setChannelForSlot(s, catalogChannels.get(s));
                                }
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
            }).start();
        }
    }

    private void populateInitialChannels() {
        for (int i = 0; i < 4; i++) {
            if (i < catalogChannels.size()) {
                setChannelForSlot(i, catalogChannels.get(i));
            } else {
                setChannelForSlot(i, null);
            }
        }
    }

    public void selectAudioSlot(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= 4) return;
        activeAudioSlot = slotIndex;

        int activeAccent = resolveActiveAccentColor();
        GradientDrawable activeBorder = new GradientDrawable();
        activeBorder.setStroke(dpToPx(2.5f), activeAccent);
        activeBorder.setCornerRadius(dpToPx(14f));
        activeBorder.setColor(Color.TRANSPARENT);

        float activeVol = audioDucked ? 0.25f : 1.0f;
        for (int i = 0; i < 4; i++) {
            ExoPlayer p = players[i];
            if (p != null) {
                if (i == slotIndex) {
                    p.setVolume(activeVol);
                    if (borderViews[i] != null) {
                        borderViews[i].setBackground(activeBorder);
                        borderViews[i].setVisibility(View.VISIBLE);
                    }
                    if (tvAudios[i] != null) {
                        tvAudios[i].setText("🔊");
                        tvAudios[i].setTextColor(activeAccent);
                    }
                } else {
                    p.setVolume(0.0f);
                    if (borderViews[i] != null) {
                        borderViews[i].setVisibility(View.GONE);
                    }
                    if (tvAudios[i] != null) {
                        tvAudios[i].setText("🔇");
                        tvAudios[i].setTextColor(ContextCompat.getColor(this, R.color.dim));
                    }
                }
            }
        }

        if (tvSubtitle != null) {
            String slotLabel = (slotItems[slotIndex] != null && slotItems[slotIndex].name != null)
                    ? slotItems[slotIndex].name
                    : getString(R.string.multiview_screen_fallback_fmt, slotIndex + 1);
            tvSubtitle.setText(getString(R.string.multiview_active_audio_fmt, slotLabel));
        }
    }

    public void setChannelForSlot(int slot, IptvModels.Item item) {
        if (slot < 0 || slot >= 4) return;
        slotItems[slot] = item;

        if (item != null && item.streamUrl != null && !item.streamUrl.isEmpty()) {
            if (tvNames[slot] != null) {
                tvNames[slot].setText(item.name != null
                        ? item.name
                        : getString(R.string.multiview_channel_fallback_fmt, slot + 1));
            }
            if (btnEmpties[slot] != null) {
                btnEmpties[slot].setVisibility(View.GONE);
            }

            ExoPlayer p = players[slot];
            if (p != null) {
                p.stop();
                p.clearMediaItems();
                if (currentMode == MODE_QUAD || slot < 2) {
                    p.setMediaItem(MediaItem.fromUri(item.streamUrl));
                    p.prepare();
                    p.play();
                } else if (pbLoadings[slot] != null) {
                    pbLoadings[slot].setVisibility(View.GONE);
                }
                applyActiveAudioVolume();
            }
        } else {
            if (tvNames[slot] != null) {
                tvNames[slot].setText(getString(R.string.multiview_empty_slot));
            }
            if (btnEmpties[slot] != null) {
                btnEmpties[slot].setVisibility(View.VISIBLE);
            }
            if (pbLoadings[slot] != null) {
                pbLoadings[slot].setVisibility(View.GONE);
            }
            if (players[slot] != null) {
                players[slot].stop();
                players[slot].clearMediaItems();
            }
        }
    }

    public void setMode(int mode) {
        currentMode = mode;
        if (mode == MODE_DUAL) {
            if (rowBottom != null) {
                rowBottom.setVisibility(View.GONE);
            }
            // Stop hidden bottom-row players to free hardware decoders and IPTV connections
            for (int s = 2; s < 4; s++) {
                if (players[s] != null) {
                    players[s].stop();
                    players[s].clearMediaItems();
                }
                if (pbLoadings[s] != null) {
                    pbLoadings[s].setVisibility(View.GONE);
                }
            }

            if (activeAudioSlot >= 2) {
                selectAudioSlot(0);
            }
            if (btnToggleMode != null) {
                btnToggleMode.setText(R.string.multiview_mode_quad);
            }
        } else {
            if (rowBottom != null) {
                rowBottom.setVisibility(View.VISIBLE);
            }
            // Prepare & start bottom-row players on demand when entering 4-screen mode
            for (int s = 2; s < 4; s++) {
                ExoPlayer p = players[s];
                IptvModels.Item item = slotItems[s];
                if (p != null && item != null && item.streamUrl != null && !item.streamUrl.isEmpty()) {
                    if (p.getMediaItemCount() == 0) {
                        p.setMediaItem(MediaItem.fromUri(item.streamUrl));
                        p.prepare();
                    }
                    p.play();
                }
            }
            applyActiveAudioVolume();

            if (btnToggleMode != null) {
                btnToggleMode.setText(R.string.multiview_mode_dual);
            }
        }
    }

    private void openSinglePlayer(int slot) {
        if (slot < 0 || slot >= 4) return;
        IptvModels.Item item = slotItems[slot];
        if (item != null && item.streamUrl != null && !item.streamUrl.isEmpty()) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", item.streamUrl);
            intent.putExtra("name", item.name);
            intent.putExtra("key", "iptv:live:" + item.id);
            intent.putExtra("sub_id", subId);
            intent.putExtra("cat_id", catId);
            startActivity(intent);
        } else {
            Toast.makeText(this, R.string.multiview_no_channel_toast, Toast.LENGTH_SHORT).show();
        }
    }

    private void showChannelPicker(int slot) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dpToPx(18), dpToPx(10), dpToPx(18), dpToPx(16));
        sheet.setBackgroundResource(R.drawable.bg_player_sheet_surface);

        View handle = new View(this);
        LinearLayout.LayoutParams lpHandle = new LinearLayout.LayoutParams(dpToPx(38), dpToPx(4));
        lpHandle.gravity = Gravity.CENTER_HORIZONTAL;
        lpHandle.bottomMargin = dpToPx(12);
        handle.setBackgroundResource(R.drawable.bg_player_drag_handle);
        sheet.addView(handle, lpHandle);

        TextView title = new TextView(this);
        title.setText(getString(R.string.multiview_picker_title_fmt, slot + 1));
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        title.setTextSize(17f);
        title.setTypeface(null, Typeface.BOLD);
        sheet.addView(title);

        EditText etSearch = new EditText(this);
        etSearch.setHint(R.string.player_drawer_search_hint);
        etSearch.setHintTextColor(ContextCompat.getColor(this, R.color.dim));
        etSearch.setTextColor(ContextCompat.getColor(this, R.color.text));
        etSearch.setTextSize(14f);
        etSearch.setSingleLine(true);
        etSearch.setMinHeight(dpToPx(44));
        etSearch.setPadding(dpToPx(14), dpToPx(10), dpToPx(14), dpToPx(10));
        etSearch.setBackgroundResource(R.drawable.bg_player_tonal_card);
        LinearLayout.LayoutParams lpSearch = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSearch.topMargin = dpToPx(12);
        lpSearch.bottomMargin = dpToPx(12);
        sheet.addView(etSearch, lpSearch);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this));
        LinearLayout.LayoutParams lpRv = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(360));
        sheet.addView(rv, lpRv);

        String currentSlotChannelId = slotItems[slot] != null ? slotItems[slot].id : null;
        List<IptvModels.Item> displayList = new ArrayList<>(catalogChannels);
        ChannelPickerAdapter adapter = new ChannelPickerAdapter(displayList, currentSlotChannelId, item -> {
            setChannelForSlot(slot, item);
            selectAudioSlot(slot);
            dialog.dismiss();
        });
        rv.setAdapter(adapter);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = (s != null) ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                displayList.clear();
                if (query.isEmpty()) {
                    displayList.addAll(catalogChannels);
                } else {
                    for (IptvModels.Item it : catalogChannels) {
                        if (it.name != null && it.name.toLowerCase(Locale.ROOT).contains(query)) {
                            displayList.add(it);
                        }
                    }
                }
                adapter.notifyDataSetChanged();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        dialog.setContentView(sheet);
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                int maxSheetWidth = getResources().getDimensionPixelSize(R.dimen.sheet_max_width);
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                if (screenWidth > maxSheetWidth) {
                    ViewGroup.LayoutParams bLp = bottomSheet.getLayoutParams();
                    if (bLp != null) {
                        bLp.width = maxSheetWidth;
                        bottomSheet.setLayoutParams(bLp);
                    }
                }
            }
        });
        dialog.show();
    }

    private int dpToPx(float dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void applyActiveAudioVolume() {
        float activeVol = audioDucked ? 0.25f : 1.0f;
        for (int i = 0; i < 4; i++) {
            if (players[i] != null) {
                players[i].setVolume(i == activeAudioSlot ? activeVol : 0.0f);
            }
        }
    }

    private void requestActivityAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest == null) {
                    android.media.AudioAttributes sysAttrs = new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build();
                    audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(sysAttrs)
                            .setWillPauseWhenDucked(false)
                            .setOnAudioFocusChangeListener(audioFocusListener)
                            .build();
                }
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                //noinspection deprecation
                audioManager.requestAudioFocus(
                        audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Throwable ignored) {
        }
    }

    private void abandonActivityAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest != null) {
                    audioManager.abandonAudioFocusRequest(audioFocusRequest);
                }
            } else {
                //noinspection deprecation
                audioManager.abandonAudioFocus(audioFocusListener);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausedByAudioFocus = false;
        for (ExoPlayer p : players) {
            if (p != null) {
                p.pause();
            }
        }
        abandonActivityAudioFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        requestActivityAudioFocus();
        applyActiveAudioVolume();
        for (int i = 0; i < 4; i++) {
            if (currentMode == MODE_DUAL && i >= 2) continue;
            ExoPlayer p = players[i];
            IptvModels.Item item = slotItems[i];
            if (p != null && item != null && item.streamUrl != null && !item.streamUrl.isEmpty()) {
                if (p.getMediaItemCount() == 0) {
                    p.setMediaItem(MediaItem.fromUri(item.streamUrl));
                    p.prepare();
                }
                p.play();
            }
        }
    }

    @Override
    protected void onDestroy() {
        abandonActivityAudioFocus();
        for (int i = 0; i < 4; i++) {
            if (playerViews[i] != null) {
                playerViews[i].setPlayer(null);
            }
            if (players[i] != null) {
                players[i].stop();
                players[i].release();
                players[i] = null;
            }
        }
        super.onDestroy();
    }

    // =========================================================================
    // ChannelPickerAdapter (Inner class)
    // =========================================================================
    private static class ChannelPickerAdapter extends RecyclerView.Adapter<ChannelPickerAdapter.VH> {

        interface OnChannelSelectedListener {
            void onChannelSelected(IptvModels.Item item);
        }

        private final List<IptvModels.Item> items;
        @Nullable
        private final String selectedChannelId;
        private final OnChannelSelectedListener listener;

        ChannelPickerAdapter(
                List<IptvModels.Item> items,
                @Nullable String selectedChannelId,
                OnChannelSelectedListener listener) {
            this.items = items;
            this.selectedChannelId = selectedChannelId;
            this.listener = listener;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(6f * density);
            row.setLayoutParams(lp);
            row.setPadding(
                    Math.round(12f * density),
                    Math.round(10f * density),
                    Math.round(12f * density),
                    Math.round(10f * density));
            row.setMinimumHeight(Math.round(48f * density));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setFocusable(true);

            TextView indexView = new TextView(ctx);
            indexView.setTextSize(11.5f);
            indexView.setTypeface(Typeface.DEFAULT_BOLD);
            indexView.setGravity(Gravity.CENTER);
            indexView.setMinWidth(Math.round(30f * density));
            indexView.setPadding(
                    Math.round(6f * density),
                    Math.round(3f * density),
                    Math.round(6f * density),
                    Math.round(3f * density));
            indexView.setBackgroundResource(R.drawable.bg_glass_pill);
            indexView.setTextColor(ContextCompat.getColor(ctx, R.color.dim));
            UiPolish.enableTabularNums(indexView);
            LinearLayout.LayoutParams lpIdx = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpIdx.setMarginEnd(Math.round(10f * density));
            row.addView(indexView, lpIdx);

            TextView nameView = new TextView(ctx);
            nameView.setId(android.R.id.text1);
            nameView.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            nameView.setTextColor(ContextCompat.getColor(ctx, R.color.text));
            nameView.setTextSize(14.5f);
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(nameView);

            TextView badgeView = new TextView(ctx);
            badgeView.setId(android.R.id.text2);
            badgeView.setText(R.string.player_channel_live_dot);
            badgeView.setTextSize(11.5f);
            badgeView.setTypeface(Typeface.DEFAULT_BOLD);
            badgeView.setPadding(Math.round(8f * density), 0, 0, 0);
            row.addView(badgeView);

            int accent = UiPolish.resolveThemeColor(
                    ctx,
                    androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            UiPolish.attachSpringTouch(row);
            UiPolish.attachFocusRing(row, accent, 14f);
            return new VH(row, indexView, nameView, badgeView);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            IptvModels.Item item = items.get(position);
            Context ctx = holder.itemView.getContext();
            int accent = UiPolish.resolveThemeColor(
                    ctx,
                    androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(ctx, R.color.accent));
            int channelNum = item.num > 0 ? item.num : (position + 1);
            holder.indexBadge.setText(String.valueOf(channelNum));
            holder.text1.setText(item.name != null
                    ? item.name
                    : ctx.getString(R.string.multiview_channel_fallback_fmt, position + 1));

            boolean isSelected = selectedChannelId != null && selectedChannelId.equals(item.id);
            if (isSelected) {
                holder.itemView.setBackgroundResource(R.drawable.bg_player_drawer_item_active);
                holder.text1.setTextColor(accent);
                holder.text1.setTypeface(Typeface.DEFAULT_BOLD);
                holder.text2.setTextColor(accent);
                holder.text2.setVisibility(View.VISIBLE);
            } else {
                holder.itemView.setBackgroundResource(R.drawable.bg_player_drawer_item_ripple);
                holder.text1.setTextColor(ContextCompat.getColor(ctx, R.color.text));
                holder.text1.setTypeface(Typeface.DEFAULT);
                holder.text2.setVisibility(View.GONE);
            }

            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onChannelSelected(item);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {
            final TextView indexBadge;
            final TextView text1;
            final TextView text2;

            VH(@NonNull View itemView, TextView indexBadge, TextView text1, TextView text2) {
                super(itemView);
                this.indexBadge = indexBadge;
                this.text1 = text1;
                this.text2 = text2;
            }
        }
    }
}
