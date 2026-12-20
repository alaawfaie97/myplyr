# -*- mode: python ; coding: utf-8 -*-
# onedir (portable folder) variant of MyPlyr.spec — build with the .venv-build environment
# (Python 3.11 + pythonnet 3.2.1) : the Python 3.14 build starts fine on the dev machine but fails on
# other PCs with "Failed to resolve Python.Runtime.Loader.Initialize" (no pywebview backend).

a = Analysis(
    ['app.py'],
    pathex=[],
    binaries=[],
    datas=[('i18n.py', '.'), ('translations.json', '.')],
    hiddenimports=['webview.platforms.edgechromium', 'socks', 'i18n'],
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
    upx=True,
    console=True,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=['icon.ico'],
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name='MyPlyr',
)
