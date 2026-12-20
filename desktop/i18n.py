# -*- coding: utf-8 -*-
"""Localisation for the MyPlyr Desktop UI (Arabic origin, English option).

The interface markup and its JavaScript were written in Arabic. Instead of maintaining
two copies of every screen, the app serves them through :func:`localize`, which swaps
Arabic interface phrases for English ones when the device language is not Arabic.
``translations.json`` holds that dictionary (Arabic -> English).

Override the detected language with the environment variable ``MYPLYR_LANG=ar`` or
``MYPLYR_LANG=en``.

Only the served HTML page and the bundled ``.js`` / ``.css`` assets pass through
:func:`localize`. Data coming from providers or from the user's own library is never
rewritten.
"""
import json
import os
import re
import threading

_DIR = os.path.dirname(os.path.abspath(__file__))
_DICT_FILE = os.path.join(_DIR, "translations.json")

_lock = threading.Lock()
_pattern = None
_table = None
_forced = None


def _detect_arabic():
    """True when the operating-system UI language is Arabic (unless MYPLYR_LANG overrides)."""
    forced = (os.environ.get("MYPLYR_LANG") or "").strip().lower()
    if forced.startswith("ar"):
        return True
    if forced.startswith("en"):
        return False
    try:
        import ctypes
        langid = ctypes.windll.kernel32.GetUserDefaultUILanguage()
        if (langid & 0x3FF) == 0x01:  # LANG_ARABIC
            return True
    except Exception:
        pass
    try:
        import locale
        loc = (locale.getlocale()[0] or "") or (locale.getdefaultlocale()[0] or "")
        if loc.lower().startswith("ar"):
            return True
    except Exception:
        pass
    return False


def wants_english():
    """True when interface text should be served in English."""
    global _forced
    if _forced is None:
        _forced = not _detect_arabic()
    return _forced


def _load():
    global _pattern, _table
    if _pattern is not None:
        return
    with _lock:
        if _pattern is not None:
            return
        table = {}
        try:
            with open(_DICT_FILE, encoding="utf-8") as fh:
                raw = json.load(fh)
            table = {k: v for k, v in raw.items() if k and v}
        except Exception:
            table = {}
        if table:
            keys = sorted(table, key=len, reverse=True)
            _pattern = re.compile("|".join(re.escape(k) for k in keys))
            _table = table
        else:
            _pattern = re.compile(r"(?!x)x")
            _table = {}


def localize(text):
    """Return ``text`` with Arabic interface phrases replaced by English when needed."""
    if not text or not wants_english():
        return text
    _load()
    pattern, table = _pattern, _table
    if pattern is None or table is None:
        return text
    try:
        return pattern.sub(lambda m: table[m.group(0)], text)
    except Exception:
        return text
