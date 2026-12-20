# -*- mode: python ; coding: utf-8 -*-
# MyPlyr Desktop v7 — onedir specification for PyInstaller
# Target: Python 3.11 x64 + pythonnet 3.2.1 + pywebview

a = Analysis(
    ['app.py'],
    pathex=[],
    binaries=[],
    datas=[('assets', 'assets'), ('i18n.py', '.'), ('translations.json', '.')],
    hiddenimports=[
        'i18n',
        'webview.platforms.edgechromium',
        'socks',
        'myplyr_stremio',
        'myplyr_stremio_torrent',
        'myplyr_sync',
        'myplyr_trakt',
        'myplyr_sub_media',
        'myplyr_subtitle_sync',
        'libtorrent',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=0,
)
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name='MyPlyr',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=['icon.ico'],
    version='version_info.txt',
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name='MyPlyr',
)
