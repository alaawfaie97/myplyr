# MyPlyr — Video Player, IPTV & Media Hub for Android

> The Windows companion lives in [`desktop/`](desktop/README.md) — the same player as a Python app with a local web UI.

**MyPlyr Mobile** is a native Android media player and IPTV hub built with **Media3 ExoPlayer + FFmpeg
decoders**, **SQLite FTS5 search with Arabic normalisation**, **Xtream Codes / M3U IPTV** (EPG, catch-up),
**WebDAV browsing**, **Stremio add-on support**, **subtitle search & styling**, **downloads**, **Chromecast**,
and **local watch-party sync**.

> **No content is bundled.** MyPlyr ships without any playlist, subscription or channel. It plays
> playlists *you* add and are authorised to use. Bundled preset subscriptions are empty in this
> public build — see [Configuration](#configuration).

## Download

Prebuilt APK (Android 7.0+, arm64-v8a) — [latest release](https://github.com/alaawfaie97/myplyr/releases/latest):

- `MyPlyr-<version>-arm64-v8a.apk` — signed release build; no playlist, subscription or channel inside.
- Windows: run the desktop app from source — see [`desktop/`](desktop/README.md).
- Prefer building it yourself? See [Build](#build).

## Screenshots

| Home | IPTV | My Series | Add subscription |
|---|---|---|---|
| ![Home](docs/screenshots/home.png) | ![IPTV](docs/screenshots/iptv.png) | ![My Series](docs/screenshots/series.png) | ![Add subscription](docs/screenshots/add-subscription.png) |

---

## Features

**Player**
- Media3 ExoPlayer with FFmpeg software decoding — MKV, TS, MP4, HLS, DASH, WebDAV and local files
- Gestures: brightness/volume swipe, double-tap seek, long-press speed (2×/3×), screen lock
- Aspect ratio modes (Fit · Fill · Zoom · 16:9 · 4:3 · 21:9)
- Pro audio: 5-band equalizer, volume overboost up to 200 %, night mode
- Audio track / subtitle track selection, subtitle styling (font, size, colour, position) and offset
- Playback speed, seek previews, bookmarks, picture-in-picture, PiP multi-window
- Resume ("continue watching"), per-title watched history, skip intro per series
- External player hand-off, Chromecast, sleep timer

**IPTV & playlists**
- Xtream Codes API, M3U/M3U8 and JSON playlists, multiple playlists side by side
- XMLTV EPG with reminders and catch-up where the source supports it
- Category grouping, favourites, hiding/renaming groups, per-channel search
- Multi-view: up to **4 channels at once**, audio from the selected one
- Stream diagnostics (bitrate, dropped frames, codec info)

**Library & search**
- Movies / series catalogs from your own subscriptions, series indexing and season browsing
- Full-text search (FTS5) with Arabic normalisation, unified search across sources
- Poster loading, cast/synopsis details when the source provides them
- Downloads with in-app queue; offline playback

**Subtitles**
- Search online subtitle providers (OpenSubtitles) and Stremio subtitle add-ons
- Embedded subtitle extraction, local `.srt` matching, AI translation of subtitles (optional key)
- Sync engine: auto timing offset plus manual ± adjustments

**Sharing & data**
- Watch party over the local network (LAN sync between devices)
- Encrypted backup/restore (AES-256-GCM) of playlists, settings and history
- Trakt, WebDAV accounts
- 8 themes (including Material You / system colours), night mode

**Languages**
- **English** (default) and **Arabic** (`values-ar`), full RTL support

---

## Requirements

| | |
|---|---|
| OS | Android 7.0+ (API 24), targets API 35 |
| ABI | `arm64-v8a` (set in `app/build.gradle` under `ndk.abiFilters`; add `x86_64` to build for an emulator) |
| Build tools | JDK 17, Android SDK 35 (compileSdk), Gradle wrapper included |
| Kotlin / Compose | Jetpack Compose (BOM via the Kotlin Compose plugin) |

## Build

```bash
# 1. Point Gradle at your SDK
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# 2. Debug build
./gradlew :app:assembleFullDebug

# 3. Release build (unsigned unless you configure signing, see below)
./gradlew :app:assembleFullRelease
```

Output: `app/build/outputs/apk/<flavor>/<buildType>/`.

### Flavors
Two product flavors exist because the app was originally split into a general and an
Arabic-focused edition:

| Flavor | applicationId | Meaning |
|---|---|---|
| `full` | `com.myplyr.mobile` | Standard edition |
| `arabic` | `com.myplyr.mobile.ar` | Arabic-content edition (`BuildConfig.ARABIC_EDITION = true`) |

They install side by side. `full` is the default; nothing in the public build pre-fills content for either.

### Signing (optional, never commit keys)

Release signing is opt-in. Add these keys to `local.properties` (it is git-ignored):

```properties
RELEASE_STORE_FILE=/absolute/path/to/your.keystore
RELEASE_STORE_PASSWORD=******
RELEASE_KEY_ALIAS=yourAlias
RELEASE_KEY_PASSWORD=******
```

Without them, `assembleFullRelease` produces an unsigned APK.

## Configuration

- **Playlists:** add them inside the app (Xtream Codes, M3U URL/file, JSON).
- **Bundled presets:** `app/src/main/assets/iptv_preset.json` ships empty and is git-ignored — drop your
  own subscriptions there only in your private builds.
- **Optional keys** (AI subtitle translation, subtitle provider, etc.) are entered in
  *Settings → Advanced*; nothing is hard-coded in the source.

## Project layout

```
app/src/main/java/com/myplyr/mobile/   # Activities, stores, networking, IPTV/Stremio/WebDAV clients
app/src/main/java/com/myplyr/mobile/compose/  # Jetpack Compose screens (settings, catalog, sheets)
app/src/main/res/values/               # English (default) strings, themes, layouts
app/src/main/res/values-ar/            # Arabic strings
app/src/main/assets/                   # free_sources.json, series_seed.json, po_token.html
web/ · server.js · api/ · vercel.json  # optional tiny web endpoints (watch-party page, proxy)
docs/                                  # architecture notes
```

See [`ARCHITECTURE.md`](ARCHITECTURE.md) for the module-by-module breakdown.

## Disclaimer

- The project does not host, provide or endorse any streaming content, playlist, subscription or
  channel. You supply your own sources and are responsible for complying with the law and with the
  terms of the services you use.
- Third-party libraries keep their own licenses; see the dependency list in `app/build.gradle`.
- No telemetry, no analytics, no accounts required.

## License

MIT — see [`LICENSE`](LICENSE).

## Credits

Built with [Media3](https://developer.android.com/media/media3) (ExoPlayer), Jetpack Compose and
SQLite FTS5. Icons and brand assets are original to the project.
