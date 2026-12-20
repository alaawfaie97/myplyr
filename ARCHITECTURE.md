# MyPlyr Technical Architecture

This document catalogs the codebase structure, package modules, persistence stores, media pipelines, UI system, and companion backend utilities in `c:\Users\Orange\workspace\videoplayer`.

---

## 1. Application Entry & Flavor Isolation

| Component | Role |
| :--- | :--- |
| `App.java` | Initializes `DynamicColors` with `ThemeOverlay_Material3_DynamicColors_Dark` (when `THEME_DYNAMIC` is active), `CrashReporter`, `EpisodeAlerts`/`AlertScheduler`, `EpgReminder`, weekly `LibraryBackup`, and background `YoutubeDL` init + `YtdlpUpdater` (skipped when `ArabicContent.enabled()`). |
| `ArabicContent.java` | Central flavor & runtime gate (`BuildConfig.ARABIC_EDITION` + runtime `"العربي فقط"` toggle). Filters categories and items for Arabic letters/prefixes/multi-sub markers while excluding Persian/Kurdish/non-Arab buckets. |
| `WatchPartyConfig.java` | Central kill-switch (`ENABLED = false`) disabling Watch Party network sockets, `LocalPartyServer`, and UI triggers. |

---

## 2. Activity Navigation & Screen Map (16 Activities)

| Activity | Layout | Responsibility |
| :--- | :--- | :--- |
| `MainActivity` | `activity_main.xml` | Cinema Home: collapsing Hero Continue Watching (`view_hero_continue.xml`), horizontal Continue carousel, Smart Clipboard URL pill, saved Links list (`LinkAdapter`), bottom navigation (`nav_home`, `nav_series`, `nav_iptv`, `nav_local_media`, `nav_history`). |
| `PlayerActivity` | `activity_player.xml` | Core ExoPlayer UI: gestures, overboost, EQ + Night Mode, A-B Loop, sleep fade, screenshot, audio-only, recall, PiP `BroadcastReceiver`, subtitle styling/offset/AI translation, stream diagnostics, Cast. |
| `IptvActivity` | `activity_iptv.xml` | IPTV hub: quick access cards (Favorites, History, Downloads), subscription list (`IptvSubscriptionAdapter`) with expiry & device slot badges, add Xtream/M3U, 1-tap expired account cleanup. |
| `IptvBrowseActivity` | `activity_iptv_browse.xml` | Live / VOD / Series catalog browser, FTS5 search + `"الكل"` cross-section toggle, category chips, custom bouquets (`BouquetStore`), PIN privacy (`CategoryPrivacyStore`), `AdultGate`. |
| `IptvSeriesActivity` | `dialog_iptv_series.xml` | Series seasons & episodes browser (`IptvSeasonAdapter`, `IptvEpisodeAdapter`) with binge queue & auto-next metadata forwarding. |
| `IptvFavoritesActivity` | `activity_iptv_favorites.xml` | Per-subscription IPTV favorites manager (`IptvFavoriteAdapter`). |
| `EpgActivity` | `activity_epg.xml` | Live TV XMLTV guide showing current/next programs, timeline progress, 5-min reminder scheduling (`EpgReminder`), and Xtream Catch-Up playback. |
| `MultiViewActivity` | `activity_multi_view.xml` | Split-screen multi-stream live TV playback. |
| `WebDavActivity` | `activity_webdav.xml` | WebDAV server manager & breadcrumb folder navigator (`WebDavClient`) with automatic sidecar subtitle resolution. |
| `LocalMediaActivity` | `activity_local_media.xml` | Local device video scanner & browser (`LocalMediaScanner`, `LocalMediaAdapter`). |
| `MySeriesActivity` | `activity_my_series.xml` | Local/tracked series library (`SeriesLibrary`, `SeriesAdapter`, `SeriesEpisodesSheet`). |
| `SocialDownloadActivity` | `activity_social_download.xml` | Social/YouTube link extractor & download launcher (`YtdlpExtractor`, `DownloadHelper`). |
| `DownloadsActivity` | `activity_downloads.xml` | Active & completed download manager (`DownloadService`, `DownloadStore`, `DownloadAdapter`). |
| `HistoryActivity` | `activity_history.xml` | Watch history browser & resume launcher (`HistoryStore`, `HistoryAdapter`). |
| `DiagnosticsActivity` | `activity_diagnostics.xml` | Connectivity, mirror health, and crash log viewer (`HealthCheck`, `CrashReporter`, `IptvMirrorCheckDialog`). |
| `SettingsActivity` | `activity_settings.xml` | Viewing stats & cache cleaner (`CacheStatsHelper`), theme picker, playback/gesture settings, subtitle styling, API keys, SAF standard & AES-256-GCM encrypted backup/restore, hidden PIN-protected `AdultGate` card. |

---

## 3. Core Subsystems & Helpers

### Media, Audio & Subtitles
- **Playback Pipeline**: `PlayerActivity` configures `DefaultRenderersFactory(EXTENSION_RENDERER_MODE_PREFER)` + `DefaultHttpDataSource` (honoring intent HTTP headers via `PlayerExtrasHelper.extractHttpHeaders`) + MediaItem sidecar subtitles (`buildMediaItemWithSidecar`).
- **Audio Processing**:
  - `Equalizer` (5-band) & `LoudnessEnhancer` (both EQ boost & >100% gesture overboost).
  - `NightModeAudioHelper`: Stereo Multiband Compressor + Limiter via `android.media.audiofx.DynamicsProcessing` (API 28+), returning `boolean` so `PlayerActivity` activates the defensive 5-band vocal curve fallback (`FALLBACK_NIGHT_BANDS_MB`) both on API 24–27 and on devices where `DynamicsProcessing` fails at runtime.
- **Subtitle Pipeline**:
  - `SubtitleTextUtil`: Encoding auto-detection + SRT/VTT/ASS normalization & timing shift.
  - `AutoSubtitleController`: OpenSubtitles search & download.
  - `SrtAiTranslator`: Batched DeepSeek translation with `cacheDir/subs_ai` disk caching and cancellation handle.
  - `CaptionStyleCompat` + `SubtitleView`: Persisted font size, foreground color, and background opacity.
- **Player Extras (`PlayerExtrasHelper`)**: Finish-time calculator, `AbLoopState`, `ChannelRecallTracker`, `PixelCopy`/`TextureView` clean screenshot export to `MediaStore.Images`.

### IPTV & Search Engine
- **Networking (`IptvApiClient`)**: OkHttp client with multi-mirror racing, DoH resolution, `AuthResult` (`status`, `expDateEpochSec`, `activeCons`, `maxConnections`), Xtream API calls (`getCategories`, `getStreams`, `getVodInfo`, `getSeriesInfo`, `buildCatchUpUrl`).
- **Search Stack (`IptvFtsStore` + `IptvSearchIndex`)**:
  - `IptvFtsStore`: `SQLiteOpenHelper` managing virtual FTS5 table `iptv_fts` + metadata table `iptv_fts_meta`. Normalizes Arabic alef/teh-marbuta/diacritics and supports single-section or cross-section (`searchAllSections`) queries.
  - `IptvBulkLoader` & `IptvCatalogCache` & `IptvCatalogPrep`: Chunked background catalog pre-indexing and recent-releases (`IptvRecentStore`) scanning.
- **Image Caching (`IptvImageLoader`)**: Two-tier `LruCache` (RAM) + 80 MB SHA-1 disk cache (`cacheDir/imgcache`) with 480 px downsampling, throttled disk trimming, and `UiPolish` fade-in.

### Persistence & Backup
| Store / Helper | Backing File | Contents |
| :--- | :--- | :--- |
| `SettingsStore` | `myplyr_settings` prefs | Theme, playback/gesture settings, Night Mode, subtitle appearance, EQ bands, API keys. |
| `IptvStore` | `myplyr_iptv` prefs | Xtream/M3U subscriptions (including `exp_date`, `active_cons`, `max_connections`, `sub_status`, `last_auth_ms`), mirrors, per-subscription favorites. |
| `HistoryStore` | `myplyr_history.jsonl` + legacy fallback | Append-only JSONL watch history capped at 200 entries with in-memory index & batched flush. |
| `LinkStore` | `myplyr_links` prefs | User links, resume positions, remembered subtitles. |
| `EpgStore` | `filesDir/myplyr_epg_*` | Parsed XMLTV channel schedules. |
| `BouquetStore` / `CategoryPrivacyStore` | Prefs | User-defined custom category bouquets and PIN-locked categories. |
| `LibraryBackup` + `EncryptedBackupHelper` | JSON / `MYPLYR_ENC_V1` binary | Full library export/import (merge or replace), CRC integrity check, optional PBKDF2-HMAC-SHA256 + AES-256-GCM encryption. |
| `CacheStatsHelper` | Inspects `cacheDir` & `filesDir` & `databases/` | Computes storage & watch stats and safely clears temporary `imgcache`/`subs`/`subs_ai`. |

### UI & Theme System
- **Themes (`themes.xml`)**: 8 dark themes (`Theme.MyPlyr`, `Amoled`, `Ocean`, `Cyberpunk`, `Midnight`, `Sunset`, `Forest`, `Dynamic` inheriting `Theme.MyPlyr` so light-on-dark typography stays legible when `DynamicColors` applies).
- **Focus & Touch Polish (`UiPolish`, `card_stroke_selector.xml`)**: Spring scale animations, tabular numeric formatting (`tnum`), ambient poster color extraction, and TV/D-Pad focus stroke highlight (`?attr/colorPrimary` when focused/selected).

---

## 4. Companion Web & Stream Proxy
- **`server.js`**: Standalone Node HTTP/HTTPS streaming proxy supporting `Range` requests, CORS headers, `http:`/`https:` URL validation, up to 5 validated 3xx redirects, 20s upstream timeout, client disconnect abort, and stream/response error handlers.
- **`api/proxy.js`**: Vercel serverless proxy with HLS playlist rewriting (`rewritePlaylist` triggered by URL extension or `mpegurl` `Content-Type`), `Range` forwarding, query normalization, protocol validation, and safe stream teardown.
- **`web/`**: Static Watch Party / sync frontend assets (`index.html`, `MyPlyr-WatchParty.html`, `sync.js`, `manifest.json`).

---

## 5. Verification & Test Suite
Unit tests reside in `app/src/test/java/com/myplyr/mobile/`:
- **Feature Unit Suites**: `AccountExpiryAndPresetTest`, `BugFixesAndUpgradesTest`, `DownloadHelperTest`, `DownloadHelperAdversarialTest`, `EncryptedBackupHelperTest`, `IptvFtsAndTimeshiftTest`, `PlayerExtrasHelperTest`, `SrtAiTranslatorTest`, `UiPolishTest`, `WebDavClientTest`.
- **E2E Contract Suite (`e2e/`)**: `Tier1Feature01`–`12`, `Tier2Boundary*`, `Tier3CrossFeatureCombinationsTest`, `Tier4RealWorldScenariosTest`, plus adversarial stress suites (`M1`–`M5`) backed by `InMemorySharedPreferences`, `MockContextFactory`, and `ContractHarness`.
