"""اختبارات وحدة myplyr_sub_media بلا وسائط حقيقية (subprocess مُحاكى بالكامل)."""
import io
import os
from pathlib import Path
import re
import sys
import tempfile
import types
import unittest
from unittest import mock


ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import myplyr_sub_media as sub_media


FFMPEG_INFO_STDERR = """ffmpeg version 6.1-full_build-www.gyan.dev Copyright (c) 2000-2023 the FFmpeg developers
  built with gcc 12.2.0 (Rev10, Built by MSYS2 project)
  libavutil      58. 29.100 / 58. 29.100
  libavcodec     60. 31.102 / 60. 31.102
  libavformat    60. 16.100 / 60. 16.100
Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'C:\\tmp\\movie.mp4':
  Metadata:
    major_brand     : isom
    encoder         : Lavf60.16.100
  Duration: 01:23:45.67, start: 0.000000, bitrate: 1500 kb/s
  Stream #0:0[0x1](und): Video: h264 (High) (avc1 / 0x31637661), yuv420p, 1920x1080, 1500 kb/s, 25 fps
  Stream #0:1[0x2](ara): Audio: aac (LC) (mp4a / 0x6134706D), 48000 Hz, stereo, fltp, 128 kb/s
  Stream #0:2[0x3](ara): Subtitle: mov_text (tx3g / 0x67337874), 0 kb/s (default)
    Metadata:
      title           : Arabic (Synced)
  Stream #0:3[0x4](eng): Subtitle: mov_text (tx3g / 0x67337874), 0 kb/s
    Metadata:
      title           : English
      handler_name    : SubtitleHandler
At least one output file must be specified
"""

MULTI_TRACK_STDERR = """Input #0, matroska,webm, from 'D:\\Media\\show.mkv':
  Duration: 00:44:12.00, start: 0.000000, bitrate: 3000 kb/s
  Stream #0:0: Video: h264 (High), yuv420p(tv), 1280x720, 25 fps
  Stream #0:1(ara): Audio: aac (LC), 48000 Hz, stereo, fltp
  Stream #0:2(ara): Subtitle: subrip (srt)
    Metadata:
      title           : Arabic
  Stream #0:3(eng): Subtitle: subrip
    Metadata:
      title           : English Forced
  Stream #0:4[0x5](fre): Subtitle: ass (ssa)
  Stream #0:5(jpn): Audio: ac3, 48000 Hz, 5.1, fltp
"""


class _FakePopen:
    """بديل Popen يسلّم بايتات PCM ثم EOF، ويحاكي واجهة العملية."""

    def __init__(self, stdout_bytes=b"", stderr_bytes=b"", argv=None):
        self.stdout = _FakePipe(stdout_bytes)
        self.stderr = _FakePipe(stderr_bytes)
        self.argv = list(argv or [])
        self.returncode = 0
        self.terminated = False
        self.killed = False

    def poll(self):
        return 0 if self.terminated or self.killed else None

    def terminate(self):
        self.terminated = True

    def kill(self):
        self.killed = True

    def wait(self, timeout=None):
        return 0


class _FakePipe(io.BytesIO):
    """أنبوب قراءة فقط يحترم حجم الطلب ويعيد b'' عند النهاية."""

    def read(self, size=-1):
        if size is None or size < 0:
            return super().read()
        return super().read(size)


class _FakeCompleted:
    def __init__(self, returncode=0, stdout=b"", stderr=b""):
        self.returncode = returncode
        self.stdout = stdout
        self.stderr = stderr


def _fixture_apis(stderr_text):
    return mock.patch.object(
        sub_media,
        "_run_bounded",
        return_value=(1, stderr_text),
    )


class ProbeDurationTests(unittest.TestCase):
    def test_parses_realistic_ffmpeg_stderr(self):
        with _fixture_apis(FFMPEG_INFO_STDERR):
            value = sub_media.probe_duration_ms("C:\\tmp\\movie.mp4", "ffmpeg.exe")
        # 01:23:45.67 = 5025.67 ثانية = 5025670 مللي ثانية
        self.assertEqual(value, 5025670)

    def test_parses_short_duration(self):
        stderr = "  Duration: 00:00:03.00, start: 0.000000, bitrate: 8 kb/s"
        with _fixture_apis(stderr):
            self.assertEqual(sub_media.probe_duration_ms("x.mp4", "ffmpeg.exe"), 3000)

    def test_returns_zero_on_garbage(self):
        for garbage in ("", "not a media file at all", "Duration: N/A, start: 0.000000", None):
            with _fixture_apis(garbage):
                self.assertEqual(sub_media.probe_duration_ms("bad.bin", "ffmpeg.exe"), 0)

    def test_returns_zero_when_process_cannot_start(self):
        with mock.patch.object(sub_media, "_run_bounded", return_value=(None, "OSError boom")):
            self.assertEqual(sub_media.probe_duration_ms("x.mp4", "missing.exe"), 0)

    def test_probe_argv_asks_ffmpeg_for_input_info(self):
        seen = {}

        def fake_run(argv, timeout_s):
            seen["argv"] = list(argv)
            seen["timeout"] = timeout_s
            return 1, "  Duration: 00:00:01.00, start: 0.000000,"

        with mock.patch.object(sub_media, "_run_bounded", side_effect=fake_run):
            sub_media.probe_duration_ms("C:/tmp/a.mkv", "C:/ffmpeg.exe")
        self.assertEqual(seen["argv"][0], "C:/ffmpeg.exe")
        self.assertIn("-i", seen["argv"])
        self.assertEqual(seen["argv"][-1], "C:/tmp/a.mkv")
        self.assertIsNotNone(seen["timeout"])


class MergeSubtitleTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="submux_")

    def tearDown(self):
        for name in os.listdir(self.tmp):
            try:
                os.remove(os.path.join(self.tmp, name))
            except OSError:
                pass
        try:
            os.rmdir(self.tmp)
        except OSError:
            pass

    def _paths(self, video_ext=".mkv", out_ext=".mkv", make_output=True):
        video = os.path.join(self.tmp, "movie" + video_ext)
        srt = os.path.join(self.tmp, "movie.srt")
        out = os.path.join(self.tmp, "movie.synced" + out_ext)
        Path(video).write_bytes(b"video")
        Path(srt).write_text("1\n00:00:01,000 --> 00:00:02,000\nhi\n", encoding="utf-8")
        if make_output:
            Path(out).write_bytes(b"out")
        return video, srt, out

    def test_mkv_command_copies_streams_and_uses_srt_codec(self):
        video, srt, out = self._paths(".mkv", ".mkv")
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(0, b"", b"")) as run:
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe", language="ara")
        self.assertTrue(result["ok"], result)
        self.assertEqual(result["error"], "")
        self.assertEqual(result["out_path"], out)
        cmd = result["cmd"]
        self.assertEqual(cmd, run.call_args[0][0])
        self.assertEqual(cmd[0], "ffmpeg.exe")
        self.assertEqual(cmd[-1], out)
        # النسخ دون إعادة ترميز
        self.assertEqual(_arg_after(cmd, "-c:v"), "copy")
        self.assertEqual(_arg_after(cmd, "-c:a"), "copy")
        # الترجمة من المدخل الثاني وإلى ترميز srt
        self.assertEqual(_pairs(cmd, "-map"), ["0:v:0", "0:a?", "1:0"])
        self.assertEqual(_arg_after(cmd, "-c:s"), "srt")
        self.assertNotIn("mov_text", cmd)
        self.assertEqual(_arg_after(cmd, "-metadata:s:s:0"), "language=ara")
        self.assertEqual(_arg_after(cmd, "-f"), "srt")
        self.assertIn(srt, cmd)
        self.assertIn(video, cmd)
        # كل نداء فرعي محدود بزمن
        self.assertIsNotNone(run.call_args[1].get("timeout"))

    def test_mp4_command_uses_mov_text_and_faststart(self):
        video, srt, out = self._paths(".mp4", ".mp4")
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(0, b"", b"")):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        cmd = result["cmd"]
        self.assertTrue(result["ok"], result)
        self.assertEqual(_arg_after(cmd, "-c:s"), "mov_text")
        self.assertEqual(_arg_after(cmd, "-metadata:s:s:0"), "language=ara")
        self.assertIn("+faststart", cmd)
        self.assertLess(cmd.index("-movflags"), len(cmd) - 1)
        self.assertEqual(_arg_after(cmd, "-c:v"), "copy")
        self.assertEqual(_arg_after(cmd, "-c:a"), "copy")

    def test_ts_to_mp4_adds_adtstoasc_bitstream_filter(self):
        video, srt, out = self._paths(".ts", ".mp4")
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(0, b"", b"")):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertIn("aac_adtstoasc", result["cmd"])
        self.assertEqual(_arg_after(result["cmd"], "-c:s"), "mov_text")

    def test_failure_removes_partial_file_and_returns_error_text(self):
        video, srt, out = self._paths(".mkv", ".mkv", make_output=True)
        error = b"Subtitle codec 94213 is not supported.\nCould not write header for output file #0"
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(1, b"", error)):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertFalse(result["ok"])
        self.assertFalse(os.path.exists(out), "يجب حذف الملف الناقص")
        self.assertIn("Subtitle codec 94213 is not supported", result["error"])
        self.assertTrue(result["error"])
        self.assertLessEqual(len(result["error"]), 400)
        self.assertTrue(result["cmd"])

    def test_failure_error_text_is_bounded_and_keeps_the_real_tail(self):
        video, srt, out = self._paths(".mkv", ".mkv", make_output=False)
        error = (b"line of noise\n" * 200) + b"FINAL: Invalid argument"
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(1, b"", error)):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertFalse(result["ok"])
        self.assertLessEqual(len(result["error"]), 400)
        self.assertTrue(result["error"].endswith("FINAL: Invalid argument"))

    def test_success_without_output_file_is_failure(self):
        video, srt, out = self._paths(".mkv", ".mkv", make_output=False)
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(0, b"", b"")):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertFalse(result["ok"])
        self.assertTrue(result["error"])
        self.assertFalse(os.path.exists(out))

    def test_timeout_is_bounded_and_cleans_partial(self):
        video, srt, out = self._paths(".mkv", ".mkv", make_output=True)
        with mock.patch.object(
            sub_media.subprocess,
            "run",
            side_effect=sub_media.subprocess.TimeoutExpired(cmd="ffmpeg", timeout=1),
        ):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertFalse(result["ok"])
        self.assertTrue(result["error"])
        self.assertFalse(os.path.exists(out))

    def test_missing_ffmpeg_binary_reports_error_without_raising(self):
        video, srt, out = self._paths(".mkv", ".mkv", make_output=False)
        with mock.patch.object(sub_media.subprocess, "run", side_effect=OSError("cannot start")):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "nope.exe")
        self.assertFalse(result["ok"])
        self.assertIn("cannot start", result["error"])

    def test_webm_uses_webvtt_codec(self):
        video, srt, out = self._paths(".mkv", ".webm")
        with mock.patch.object(sub_media.subprocess, "run", return_value=_FakeCompleted(0, b"", b"")):
            result = sub_media.merge_subtitle_lossless(video, srt, out, "ffmpeg.exe")
        self.assertEqual(_arg_after(result["cmd"], "-c:s"), "webvtt")


class MuxContainerSupportTests(unittest.TestCase):
    def test_truth_table(self):
        supported = [
            "movie.mp4", "movie.M4V", "show.mkv", "show.MKV", "clip.webm",
            "stream.ts", "stream.TS", "film.mov", "C:/Media/x.Mp4",
        ]
        unsupported = [
            "movie.avi", "movie.divx", "movie.flv", "movie.wmv", "movie.mpg",
            "audio.mp3", "noext", "", None, "folder/subdir/",
        ]
        for name in supported:
            self.assertTrue(sub_media.is_mux_supported_container(name), name)
        for name in unsupported:
            self.assertFalse(sub_media.is_mux_supported_container(name), name)


class SubtitleTracksTests(unittest.TestCase):
    def test_parses_multi_track_sample(self):
        with _fixture_apis(MULTI_TRACK_STDERR):
            tracks = sub_media.subtitle_tracks("D:\\Media\\show.mkv", "ffmpeg.exe")
        self.assertEqual(len(tracks), 3)
        self.assertEqual(tracks[0], {"index": 2, "language": "ara", "title": "Arabic", "codec": "subrip"})
        self.assertEqual(tracks[1], {"index": 3, "language": "eng", "title": "English Forced", "codec": "subrip"})
        self.assertEqual(tracks[2], {"index": 4, "language": "fre", "title": "", "codec": "ass"})

    def test_parses_mov_text_tracks_with_bracket_ids(self):
        with _fixture_apis(FFMPEG_INFO_STDERR):
            tracks = sub_media.subtitle_tracks("C:\\tmp\\movie.mp4", "ffmpeg.exe")
        self.assertEqual([t["index"] for t in tracks], [2, 3])
        self.assertEqual(tracks[0]["codec"], "mov_text")
        self.assertEqual(tracks[0]["language"], "ara")
        self.assertEqual(tracks[0]["title"], "Arabic (Synced)")
        self.assertEqual(tracks[1]["language"], "eng")

    def test_never_raises_on_garbage_or_none(self):
        for payload in ("", None, "no streams here", "Stream #0:0: Video: h264"):
            with _fixture_apis(payload):
                self.assertEqual(sub_media.subtitle_tracks("x", "ffmpeg.exe"), [])
        with mock.patch.object(sub_media, "_run_bounded", return_value=(None, "")):
            self.assertEqual(sub_media.subtitle_tracks("x", "ffmpeg.exe"), [])


class FindSubtitleFileTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="subfind_")
        self.video = os.path.join(self.tmp, "My.Movie.2024.mkv")
        Path(self.video).write_bytes(b"v")

    def tearDown(self):
        for name in os.listdir(self.tmp):
            try:
                os.remove(os.path.join(self.tmp, name))
            except OSError:
                pass
        try:
            os.rmdir(self.tmp)
        except OSError:
            pass

    def test_returns_none_when_no_sidecar(self):
        self.assertIsNone(sub_media.find_subtitle_file(self.video))

    def test_picks_srt_by_basename(self):
        target = os.path.join(self.tmp, "My.Movie.2024.srt")
        Path(target).write_text("1\n00:00:01,000 --> 00:00:02,000\nx\n", encoding="utf-8")
        self.assertEqual(sub_media.find_subtitle_file(self.video), target)

    def test_picks_ass_and_vtt(self):
        ass = os.path.join(self.tmp, "My.Movie.2024.ass")
        Path(ass).write_text("[Script Info]\n", encoding="utf-8")
        self.assertEqual(sub_media.find_subtitle_file(self.video), ass)

    def test_prefers_srt_over_ass_over_vtt(self):
        for ext in (".vtt", ".ass", ".srt"):
            Path(os.path.join(self.tmp, "My.Movie.2024" + ext)).write_text("x", encoding="utf-8")
        self.assertTrue(sub_media.find_subtitle_file(self.video).endswith(".srt"))
        os.remove(os.path.join(self.tmp, "My.Movie.2024.srt"))
        self.assertTrue(sub_media.find_subtitle_file(self.video).endswith(".ass"))
        os.remove(os.path.join(self.tmp, "My.Movie.2024.ass"))
        self.assertTrue(sub_media.find_subtitle_file(self.video).endswith(".vtt"))

    def test_ignores_subtitles_of_other_files(self):
        Path(os.path.join(self.tmp, "Other.Movie.srt")).write_text("x", encoding="utf-8")
        self.assertIsNone(sub_media.find_subtitle_file(self.video))

    def test_none_input(self):
        self.assertIsNone(sub_media.find_subtitle_file(None))
        self.assertIsNone(sub_media.find_subtitle_file(""))


class ExtractPcmChunksTests(unittest.TestCase):
    def test_yields_increasing_base_and_stops_on_eof(self):
        rate = 1000  # معدل صغير لتبسيط الحساب في الاختبار
        chunk_seconds = 1
        payload = b"\x01\x02" * (rate * 3)  # ثلاث ثوان من s16le
        fake = _FakePopen(payload)

        def fake_popen(argv, **kwargs):
            fake.argv = list(argv)
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            chunks = list(
                sub_media.extract_pcm_chunks(
                    "C:/tmp/movie.mkv", "ffmpeg.exe",
                    start_ms=0, sample_rate=rate, chunk_seconds=chunk_seconds,
                )
            )
        self.assertEqual(len(chunks), 3)
        bases = [base for base, _ in chunks]
        self.assertEqual(bases, sorted(bases))
        self.assertEqual(bases[0], 0)
        self.assertEqual(bases[1], 1000)
        self.assertEqual(bases[2], 2000)
        self.assertTrue(all(isinstance(blob, bytes) for _, blob in chunks))
        self.assertEqual(sum(len(blob) for _, blob in chunks), len(payload))
        self.assertEqual(len(chunks[0][1]), rate * chunk_seconds * 2)
        self.assertTrue(fake.terminated or fake.killed or fake.poll() == 0)

    def test_argv_matches_contract(self):
        fake = _FakePopen(b"")
        seen = {}

        def fake_popen(argv, **kwargs):
            seen["argv"] = list(argv)
            seen["kwargs"] = kwargs
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            list(sub_media.extract_pcm_chunks("C:/tmp/movie.mkv", "ffmpeg.exe", start_ms=1500, duration_ms=5000))

        argv = seen["argv"]
        self.assertEqual(argv[0], "ffmpeg.exe")
        self.assertEqual(argv[1:5], ["-nostdin", "-hide_banner", "-loglevel", "error"])
        self.assertEqual(_arg_after(argv, "-ss"), "1.500")
        self.assertEqual(_arg_after(argv, "-t"), "5.000")
        self.assertEqual(argv[argv.index("-i") + 1], "C:/tmp/movie.mkv")
        self.assertEqual(_arg_after(argv, "-map"), "0:a:0?")
        self.assertIn("-vn", argv)
        self.assertEqual(_arg_after(argv, "-ac"), "1")
        self.assertEqual(_arg_after(argv, "-ar"), "16000")
        self.assertEqual(_arg_after(argv, "-f"), "s16le")
        self.assertEqual(argv[-1], "-")
        self.assertIsNotNone(seen["kwargs"].get("creationflags"))

    def test_omits_duration_flag_when_not_given(self):
        fake = _FakePopen(b"")
        seen = {}

        def fake_popen(argv, **kwargs):
            seen["argv"] = list(argv)
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            list(sub_media.extract_pcm_chunks("C:/tmp/movie.mkv", "ffmpeg.exe"))
        self.assertNotIn("-t", seen["argv"])

    def test_start_offset_shifts_base_media_ms(self):
        rate = 1000
        payload = b"\x00\x00" * rate
        fake = _FakePopen(payload)

        def fake_popen(argv, **kwargs):
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            chunks = list(
                sub_media.extract_pcm_chunks(
                    "C:/tmp/movie.mkv", "ffmpeg.exe", start_ms=60000, sample_rate=rate, chunk_seconds=1,
                )
            )
        self.assertEqual(chunks[0][0], 60000)

    def test_empty_stream_yields_nothing(self):
        fake = _FakePopen(b"")

        def fake_popen(argv, **kwargs):
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            self.assertEqual(list(sub_media.extract_pcm_chunks("x.mkv", "ffmpeg.exe")), [])

    def test_broken_popen_yields_nothing_without_raising(self):
        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=OSError("no ffmpeg")):
            self.assertEqual(list(sub_media.extract_pcm_chunks("x.mkv", "ffmpeg.exe")), [])

    def test_odd_trailing_byte_is_dropped(self):
        rate = 1000
        payload = b"\x01\x02" * (rate) + b"\x03"
        fake = _FakePopen(payload)

        def fake_popen(argv, **kwargs):
            return fake

        with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
            chunks = list(
                sub_media.extract_pcm_chunks(
                    "x.mkv", "ffmpeg.exe", sample_rate=rate, chunk_seconds=1,
                )
            )
        total = sum(len(blob) for _, blob in chunks)
        self.assertEqual(total % 2, 0)
        self.assertEqual(total, len(payload) - 1)


class _FakeDetector:
    """كاشف مزيّف يسجّل ما وصل إليه ويعيد بداياته المعلنة."""

    def __init__(self, sample_rate=16000, channels=1, sample_width=2):
        self.sample_rate = sample_rate
        self.channels = channels
        self.sample_width = sample_width
        self.feeds = []
        self._onsets = [(0, 1.0), (1500, 0.8)]

    def feed(self, pcm, base_media_ms):
        self.feeds.append((base_media_ms, len(pcm)))
        return list(self._onsets)

    def onsets(self):
        return list(self._onsets)


def _fake_sync_module(detector=None):
    module = types.ModuleType("myplyr_subtitle_sync")
    if detector is None:
        module.SpeechOnsetDetector = _FakeDetector
    else:
        def _factory(**kwargs):
            """يسجّل الوسائط الموثقة على الكاشف المزيّف ثم يعيده."""
            for key, value in kwargs.items():
                setattr(detector, key, value)
            return detector

        module.SpeechOnsetDetector = _factory
    module.parse_srt = _fake_parse_srt
    module.render_srt = _fake_render_srt
    return module


def _fake_parse_srt(text):
    """محلّل SRT مبسّط للاختبار: يعيد قواميس بزمن مللي ثانية."""
    cues = []
    pattern = re.compile(
        r"(\d+):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d+):(\d{2}):(\d{2})[,.](\d{3})\s*\n(.*?)(?:\n\n|\Z)",
        re.S,
    )
    for match in pattern.finditer(text):
        parts = match.groups()
        start = ((int(parts[0]) * 60 + int(parts[1])) * 60 + int(parts[2])) * 1000 + int(parts[3])
        end = ((int(parts[4]) * 60 + int(parts[5])) * 60 + int(parts[6])) * 1000 + int(parts[7])
        cues.append({"start_ms": start, "end_ms": end, "text": parts[8].strip()})
    return cues


def _fake_render_srt(cues):
    lines = []
    for index, cue in enumerate(cues, start=1):
        lines.append(str(index))
        lines.append("%s --> %s" % (_fmt_ms(cue["start_ms"]), _fmt_ms(cue["end_ms"])))
        lines.append(cue["text"])
        lines.append("")
    return "\n".join(lines)


def _fmt_ms(ms):
    ms = max(0, int(ms))
    hours, rest = divmod(ms, 3600000)
    minutes, rest = divmod(rest, 60000)
    seconds, millis = divmod(rest, 1000)
    return "%02d:%02d:%02d,%03d" % (hours, minutes, seconds, millis)


SRT_SAMPLE = (
    "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n\n"
    "2\n00:00:03,500 --> 00:00:05,000\nHello\n\n"
)


class ApplySyncToSrtTests(unittest.TestCase):
    def _patched(self, module):
        return mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": module})

    def test_positive_shift_moves_cues_forward(self):
        with self._patched(_fake_sync_module()):
            out = sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=1500)
        self.assertIn("00:00:02,500 --> 00:00:03,500", out)
        self.assertIn("00:00:05,000 --> 00:00:06,500", out)
        self.assertIn("مرحبا", out)

    def test_negative_shift_clamps_at_zero(self):
        with self._patched(_fake_sync_module()):
            out = sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=-1000)
        self.assertIn("00:00:00,000 --> 00:00:01,000", out)

    def test_scale_stretches_cues(self):
        with self._patched(_fake_sync_module()):
            out = sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=0, scale=2.0)
        self.assertIn("00:00:02,000 --> 00:00:04,000", out)
        self.assertIn("00:00:07,000 --> 00:00:10,000", out)

    def test_missing_sync_module_raises_clear_error(self):
        with mock.patch.object(sub_media, "_SYNC_MODULE", "definitely_not_a_module_xyz"):
            with self.assertRaises(ImportError):
                sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=0)

    def test_delegates_shift_and_scale_to_renderer_when_supported(self):
        seen = {}

        def renderer_with_kwargs(cues, shift_ms=0, scale=1.0):
            seen["shift"] = shift_ms
            seen["scale"] = scale
            seen["cues"] = [dict(c) for c in cues]
            return _fake_render_srt(cues)

        module = _fake_sync_module()
        module.render_srt = renderer_with_kwargs
        with self._patched(module):
            out = sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=-250, scale=1.5)
        self.assertEqual(seen["shift"], -250)
        self.assertEqual(seen["scale"], 1.5)
        # التوقيت لم يُمَس قبل التفويض: المُقدِّم هو من يطبّق التحويل
        self.assertEqual(seen["cues"][0]["start_ms"], 1000)
        self.assertIn("00:00:01,000", out)

    def test_non_positive_scale_falls_back_to_one(self):
        seen = {}

        def renderer_with_kwargs(cues, shift_ms=0, scale=1.0):
            seen["scale"] = scale
            return _fake_render_srt(cues)

        module = _fake_sync_module()
        module.render_srt = renderer_with_kwargs
        with self._patched(module):
            sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=0, scale=0.0)
        self.assertEqual(seen["scale"], 1.0)

    def test_works_with_the_real_sync_module_when_present(self):
        try:
            import myplyr_subtitle_sync  # noqa: F401
        except ImportError:
            self.skipTest("myplyr_subtitle_sync غير موجودة بعد")
        out = sub_media.apply_sync_to_srt(SRT_SAMPLE, shift_ms=1500)
        self.assertIn("00:00:02,500 --> 00:00:03,500", out)
        self.assertIn("مرحبا", out)


class DetectSpeechOnsetsTests(unittest.TestCase):
    def _run(self, detector, payload, **kwargs):
        rate = 1000
        fake = _FakePopen(payload)

        def fake_popen(argv, **kw):
            return fake

        with mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": _fake_sync_module(detector)}):
            with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
                with mock.patch.object(sub_media, "probe_duration_ms", return_value=3000):
                    return sub_media.detect_speech_onsets(
                        "C:/tmp/movie.mkv", "ffmpeg.exe", sample_rate=rate, **kwargs
                    )

    def test_feeds_pcm_chunks_and_returns_sorted_onsets(self):
        detector = _FakeDetector()
        payload = b"\x00\x00" * 2000  # 2 ثانية بمعدل 1000
        result = self._run(detector, payload)
        self.assertEqual(result, [(0, 1.0), (1500, 0.8)])
        self.assertTrue(detector.feeds)
        self.assertEqual(detector.feeds[0][0], 0)
        self.assertEqual(detector.sample_rate, 1000)
        self.assertEqual(detector.channels, 1)
        self.assertEqual(detector.sample_width, 2)

    def test_progress_callback_receives_monotonic_ms_and_total(self):
        calls = []
        detector = _FakeDetector()
        payload = b"\x00\x00" * 4000
        self._run(detector, payload, progress=lambda current, total: calls.append((current, total)))
        self.assertTrue(calls)
        self.assertEqual(calls[-1][1], 3000)
        currents = [c for c, _ in calls]
        self.assertEqual(currents, sorted(currents))

    def test_empty_media_returns_no_onsets(self):
        detector = _FakeDetector()
        detector._onsets = []
        self.assertEqual(self._run(detector, b""), [])

    def test_max_seconds_bounds_progress_total(self):
        calls = []
        detector = _FakeDetector()
        payload = b"\x00\x00" * 1000

        fake = _FakePopen(payload)
        argv_box = {}

        def fake_popen(argv, **kw):
            argv_box["argv"] = list(argv)
            return fake

        with mock.patch.dict(sys.modules, {"myplyr_subtitle_sync": _fake_sync_module(detector)}):
            with mock.patch.object(sub_media.subprocess, "Popen", side_effect=fake_popen):
                with mock.patch.object(sub_media, "probe_duration_ms", return_value=600000):
                    sub_media.detect_speech_onsets(
                        "C:/tmp/movie.mkv", "ffmpeg.exe", max_seconds=10,
                        progress=lambda c, t: calls.append((c, t)),
                        sample_rate=1000,
                    )
        self.assertTrue(calls)
        self.assertEqual(calls[-1][1], 10000)
        self.assertEqual(_arg_after(argv_box["argv"], "-t"), "10.000")


def _pairs(cmd, flag):
    """كل القيم التي تلي علماً متكرراً في سطر الأوامر."""
    return [cmd[i + 1] for i, token in enumerate(cmd[:-1]) if token == flag]


def _arg_after(cmd, flag):
    """أول قيمة تلي العلم المطلوب أو None."""
    values = _pairs(cmd, flag)
    return values[0] if values else None


if __name__ == "__main__":
    unittest.main()
