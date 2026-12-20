# MyPlyr Desktop (Windows)

The Windows companion of [MyPlyr for Android](../README.md): a Python application that runs a
local web UI inside a native window (pywebview) and plays anything you throw at it — plain links,
YouTube/social links via `yt-dlp`, HLS live streams, IPTV (Xtream) accounts, torrents via
libtorrent/Stremio addons, plus downloads with Range resume.

## Requirements

- Windows 10/11 x64
- Python 3.11 x64 (3.12 works for running from source)
- `pip install -r requirements.txt`
- `ffmpeg.exe` next to the app (or let the app fetch it on first run) — not bundled here.

## Run

```bat
python app.py
```

Or build a standalone EXE with PyInstaller (`build.cmd`, requires Inno Setup for the installer);
the spec files `MyPlyr.spec` and `MyPlyr-portable.spec` are included.

## Project layout

| Path | What it is |
| --- | --- |
| `app.py` | Main application: local HTTP server, UI, player state, IPTV/Stremio glue |
| `myplyr_downloads.py` | Download engine (Range resume, parallel segments) |
| `myplyr_stremio.py`, `myplyr_stremio_torrent.py` | Stremio addon catalogs + torrent streaming |
| `myplyr_subtitle_sync.py`, `myplyr_sub_media.py` | Subtitle search/fetch/sync |
| `myplyr_epg.py` | EPG (XMLTV) parsing |
| `myplyr_backup.py`, `myplyr_sync.py`, `myplyr_cleanup.py`, `myplyr_updates.py`, `myplyr_trakt.py` | Backups, LAN sync, cleanup, self-updates, Trakt |
| `assets/` | Web UI extras (`hls.js` + its license, per-panel CSS/JS) |
| `tests/` | Release/smoke test scripts |

## What ships empty in the public build

This repository contains **no accounts and no provider lists**:

- `IPTV_USER/IPTV_PASS`, `PROVIDER_A_*`, `PROVIDER_B_*`, `PROVIDER_C_*` are empty strings and the host lists
  (`DEFAULT_HOSTS`, `PROVIDER_A_HOSTS`, `PROVIDER_B_HOSTS`, `PROVIDER_C_HOSTS`) are empty arrays.
- `_default_subs()` returns `[]` — nothing is seeded on a fresh device. Add your own Xtream
  subscription from the app's subscription screen, or fill the constants above in your own fork.
- `PARTY_WEB` (the hosted watch-party page) is empty; point it at your own deployment to use it.
- Release signing keys, installers and build outputs are not part of the repository.

## Localisation

The interface is Arabic by origin and English on every non-Arabic Windows install: `i18n.py`
detects the system UI language and the server rewrites the Arabic interface phrases in the page and in
`assets/*.js|css` on the way out (dictionary: `translations.json`, ~2,100 phrases). Force a language
with `MYPLYR_LANG=ar` or `MYPLYR_LANG=en`.

Only interface text passes through the translator — provider data and your own library are never
rewritten.

## License

MIT — see the [root LICENSE](../LICENSE).
