"""اختبارات ربط أدوات الترجمة (مزامنة تلقائية + دمج) داخل app.py.

تعتمد على استبدال وحدتي المحرّك في sys.modules كي تبقى سريعة وبلا ffmpeg حقيقي،
بينما تتحقق من منطق الـendpoints نفسه (رسائل الخطأ، الشروط، شكل الرد).
"""
import os
import sys
import tempfile
import types
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

import app  # noqa: E402


VTT = """WEBVTT
X-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000

NOTE هذا تعليق

1
00:00:01.500 --> 00:00:03.000 align:middle line:90%
<c>مرحبا</c> بالعالم

2
00:00:04.250 --> 00:00:06.000
سطر ثاني
"""


def _fake_sync_module():
    mod = types.ModuleType("myplyr_subtitle_sync")

    def parse_srt(text):
        cues = []
        for line in text.splitlines():
            if "-->" in line:
                a, b = line.split("-->")[:2]
                cues.append(types.SimpleNamespace(start_ms=_ms(a), end_ms=_ms(b), text=""))
        return cues

    def _ms(t):
        h, m, rest = t.strip().split(":")
        s, ms = rest.replace(",", ".").split(".")
        return (int(h) * 3600 + int(m) * 60 + int(s)) * 1000 + int(ms)

    mod.parse_srt = parse_srt
    mod.align_scale_and_offset = lambda onsets, cues, current_offset_ms=0: {
        "found": True, "scale": 1.042708, "offset_ms": -1200, "scale_changed": True,
        "matched_pairs": 12, "confidence": 0.42, "message": "تم كشف انحراف سرعة النسخة",
    }
    mod.diagnose = lambda *a, **k: {"badge": "المشغل سليم", "detail": "تفصيل"}
    return mod


def _fake_media_module(onsets=None, mux_ok=True, merge_ok=True):
    mod = types.ModuleType("myplyr_sub_media")
    mod.detect_speech_onsets = lambda media, ff, max_seconds=None, progress=None: onsets if onsets is not None else [(1000, 1.0), (2400, 1.2)]
    mod.is_mux_supported_container = lambda path: mux_ok
    mod.find_subtitle_file = lambda path: None

    def merge(video, sub, out, ffmpeg, language="ara"):
        if not merge_ok:
            return {"ok": False, "out_path": "", "error": "ffmpeg: boom", "cmd": []}
        with open(out, "wb") as fh:
            fh.write(b"\0" * 4096)
        return {"ok": True, "out_path": out, "error": "", "cmd": ["ffmpeg"]}

    mod.merge_subtitle_lossless = merge
    return mod


class VttToCuesTests(unittest.TestCase):
    def test_strips_header_notes_and_tags(self):
        out = app._vtt_to_cues_text(VTT)
        self.assertNotIn("WEBVTT", out)
        self.assertNotIn("X-TIMESTAMP-MAP", out)
        self.assertNotIn("NOTE", out)
        self.assertNotIn("<c>", out)
        self.assertIn("مرحبا بالعالم", out)
        self.assertIn("00:00:01,500 --> 00:00:03,000", out)
        self.assertNotIn("align:", out)

    def test_empty_input_is_safe(self):
        self.assertEqual(app._vtt_to_cues_text(""), "")


class SubAutoSyncTests(unittest.TestCase):
    def test_requires_media_and_subtitle(self):
        self.assertFalse(app.sub_auto_sync("", VTT)["ok"])
        self.assertFalse(app.sub_auto_sync("http://x/y.mkv", "")["ok"])

    def test_happy_path_returns_scale_offset_and_diagnosis(self):
        with mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": _fake_sync_module(),
                                           "myplyr_sub_media": _fake_media_module()}):
            res = app.sub_auto_sync("C:/tmp/a.mkv", VTT, max_seconds=120)
        self.assertTrue(res["ok"])
        self.assertAlmostEqual(res["scale"], 1.042708, places=6)
        self.assertEqual(res["offset_ms"], -1200)
        self.assertTrue(res["scale_changed"])
        self.assertEqual(res["badge"], "المشغل سليم")
        self.assertEqual(res["matched_pairs"], 12)
        self.assertGreaterEqual(res["cues"], 2)
        self.assertEqual(res["onsets"], 2)

    def test_no_speech_returns_clear_error(self):
        with mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": _fake_sync_module(),
                                           "myplyr_sub_media": _fake_media_module(onsets=[])}):
            res = app.sub_auto_sync("C:/tmp/a.mkv", VTT)
        self.assertFalse(res["ok"])
        self.assertEqual(res["onsets"], 0)
        self.assertIn("كلام", res["error"])

    def test_missing_modules_do_not_crash(self):
        with mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": None}):
            res = app.sub_auto_sync("C:/tmp/a.mkv", VTT)
        self.assertFalse(res["ok"])
        self.assertIn("error", res)


class SubMergeTests(unittest.TestCase):
    def test_rejects_remote_media(self):
        res = app.sub_merge("https://host/x.mkv", VTT)
        self.assertFalse(res["ok"])
        self.assertIn("محلي", res["error"])

    def test_rejects_missing_file(self):
        res = app.sub_merge("C:/tmp/does-not-exist.mkv", VTT)
        self.assertFalse(res["ok"])
        self.assertIn("غير موجود", res["error"])

    def test_rejects_unsupported_container(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "movie.avi")
            open(p, "wb").close()
            with mock.patch.dict(sys.modules, {"myplyr_sub_media": _fake_media_module(mux_ok=False)}):
                res = app.sub_merge(p, VTT)
        self.assertFalse(res["ok"])
        self.assertIn("ما بتقبل", res["error"])

    def test_success_writes_srt_and_reports_output(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "movie.mkv")
            with open(p, "wb") as fh:
                fh.write(b"\0" * 2048)
            with mock.patch.dict(sys.modules, {"myplyr_sub_media": _fake_media_module()}):
                res = app.sub_merge(p, VTT)
            self.assertTrue(res["ok"], res.get("error"))
            self.assertTrue(os.path.exists(res["out_path"]))
            self.assertEqual(res["subtitle"], "movie.srt")
            self.assertTrue(os.path.exists(os.path.join(d, "movie.srt")))
            self.assertGreater(res["size"], 0)

    def test_merge_failure_surfaces_ffmpeg_error(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "movie.mkv")
            with open(p, "wb") as fh:
                fh.write(b"\0" * 2048)
            with mock.patch.dict(sys.modules, {"myplyr_sub_media": _fake_media_module(merge_ok=False)}):
                res = app.sub_merge(p, VTT)
        self.assertFalse(res["ok"])
        self.assertIn("boom", res["error"])


if __name__ == "__main__":
    unittest.main()
