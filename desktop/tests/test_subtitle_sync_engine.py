"""اختبارات محرك مزامنة الترجمة مع صوت الممثلين (myplyr_subtitle_sync).

تغطي: قراءة/كتابة SRT مع الإزاحة والتحجيم، رصد بدايات الكلام من PCM صناعي،
المطابقة بالإزاحة فقط، المطابقة المشتركة (سرعة إطارات + إزاحة)، قفل الانحراف،
والتشخيص العربي.
"""

import math
import struct
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import myplyr_subtitle_sync as sync  # noqa: E402


SR = 16000


def _tone_pcm(bursts, total_s: float, sample_rate: int = SR, amp: float = 0.30,
              freq: float = 1000.0, burst_s: float = 0.25) -> bytes:
    """PCM 16-bit أحادي: صمت ثم نبضات نغمة 1kHz عند الأوقات المطلوبة (بالثواني)."""
    count = int(sample_rate * total_s)
    samples = [0] * count
    for start in bursts:
        i0 = int(start * sample_rate)
        i1 = min(count, int((start + burst_s) * sample_rate))
        for i in range(i0, i1):
            samples[i] = int(amp * 32767 * math.sin(2.0 * math.pi * freq * (i - i0) / sample_rate))
    return struct.pack("<%dh" % count, *samples)


def _feed_all(detector, pcm: bytes, sample_rate: int = SR, chunk_s: float = 0.04) -> list:
    """يغذّي الراصد بقطع متسلسلة مع أوقات وسائط صحيحة، ويرجع كل البدءات."""
    frame_bytes = 2
    chunk = max(1, int(sample_rate * chunk_s)) * frame_bytes
    found = []
    for offset in range(0, len(pcm), chunk):
        base_ms = (offset // frame_bytes) * 1000 // sample_rate
        found.extend(detector.feed(pcm[offset:offset + chunk], base_ms))
    return found


class SrtIoTest(unittest.TestCase):
    def test_parse_tolerates_bom_crlf_dot_ms_and_missing_index(self):
        raw = (
            "\ufeff00:00:02.000 --> 00:00:04,000\r\n"
            "السطر الأول\r\nالسطر الثاني\r\n\r\n"
            "5\r\n00:00:07,250 --> 00:00:09.5\r\nبلا نقطة\r\n"
        )
        cues = sync.parse_srt(raw)
        self.assertEqual(len(cues), 2)
        self.assertEqual(cues[0].start_ms, 2000)
        self.assertEqual(cues[0].end_ms, 4000)
        self.assertEqual(cues[0].text, "السطر الأول\nالسطر الثاني")
        self.assertEqual(cues[1].start_ms, 7250)
        self.assertEqual(cues[1].end_ms, 9500)
        self.assertEqual(cues[1].text, "بلا نقطة")

    def test_parse_handles_blocks_without_blank_separator_and_mm_ss_form(self):
        raw = "1\n00:01,500 --> 00:03,000\nأ\n2\n00:04,000 --> 00:06,000\nب\n"
        cues = sync.parse_srt(raw)
        self.assertEqual([(c.start_ms, c.end_ms, c.text) for c in cues],
                         [(1500, 3000, "أ"), (4000, 6000, "ب")])
        self.assertEqual(sync.parse_srt(""), [])

    def test_render_round_trip_is_stable(self):
        text = ("1\n00:00:02,000 --> 00:00:04,000\nمرحبا\n\n"
                "2\n00:00:05,500 --> 00:00:07,250\nعالم\n\n")
        cues = sync.parse_srt(text)
        self.assertEqual(sync.render_srt(cues), text)
        self.assertEqual(sync.parse_srt(sync.render_srt(cues)), cues)

    def test_render_applies_scale_then_shift_and_clamps_and_renumbers(self):
        cues = sync.parse_srt("9\n00:00:02,000 --> 00:00:04,000\nA\n\n"
                             "9\n00:00:05,500 --> 00:00:07,250\nB\n")
        out = sync.render_srt(cues, shift_ms=100, scale=sync.SCALE_23976_TO_25)
        # 2000 × 1.0427083 = 2085.4 → 2085 ثم +100 = 2185
        self.assertIn("00:00:02,185 --> 00:00:04,271", out)
        self.assertIn("00:00:05,835 --> 00:00:07,660", out)
        self.assertTrue(out.startswith("1\n"))
        self.assertIn("\n2\n", out)
        clamped = sync.render_srt(cues, shift_ms=-5000)
        self.assertIn("00:00:00,000 --> 00:00:00,000", clamped)

    def test_render_empty_is_empty(self):
        self.assertEqual(sync.render_srt([]), "")


class SpeechOnsetDetectorTest(unittest.TestCase):
    def test_burst_onset_lands_within_80ms_and_scale_is_clamped(self):
        pcm = _tone_pcm([1.0, 3.0, 5.0], 6.5)
        detector = sync.SpeechOnsetDetector()
        found = _feed_all(detector, pcm)
        times = [t for t, _ in found]
        self.assertEqual(len(times), 3)
        for expected, actual in zip([1000, 3000, 5000], times):
            self.assertLessEqual(abs(actual - expected), 80, f"onset {actual} vs {expected}")
        for _, strength in found:
            self.assertGreaterEqual(strength, 0.25)
            self.assertLessEqual(strength, 3.0)
        self.assertEqual([t for t, _ in detector.onsets()], times)

    def test_split_feeding_gives_same_onsets_as_one_shot(self):
        pcm = _tone_pcm([1.0, 2.6], 4.0)
        one = sync.SpeechOnsetDetector()
        one_shot = one.feed(pcm, 0)
        chunked = sync.SpeechOnsetDetector()
        streamed = _feed_all(chunked, pcm, chunk_s=0.017)
        self.assertEqual(len(one_shot), 2)
        self.assertEqual([t for t, _ in one_shot], [t for t, _ in streamed])

    def test_loud_continuous_tone_yields_single_onset(self):
        pcm = _tone_pcm([0.5], 4.0, burst_s=3.4)
        detector = sync.SpeechOnsetDetector()
        found = _feed_all(detector, pcm)
        self.assertEqual(len(found), 1)
        self.assertLessEqual(abs(found[0][0] - 500), 80)

    def test_onsets_closer_than_min_gap_are_merged(self):
        # نبضتان متلاصقتان (فاصل 100ms) تُعدّان بداية واحدة
        close = _feed_all(sync.SpeechOnsetDetector(), _tone_pcm([1.0, 1.15], 3.0, burst_s=0.10))
        self.assertEqual(len(close), 1)
        # ونبضتان بفاصل 400ms تُعدّان بدايتين
        apart = _feed_all(sync.SpeechOnsetDetector(), _tone_pcm([1.0, 1.45], 3.0, burst_s=0.10))
        self.assertEqual(len(apart), 2)
        self.assertGreaterEqual(apart[1][0] - apart[0][0], 180)

    def test_reset_and_empty_feed(self):
        detector = sync.SpeechOnsetDetector()
        detector.feed(b"", 0)
        self.assertEqual(detector.onsets(), [])
        detector.feed(_tone_pcm([0.5], 2.0, burst_s=0.3), 0)
        self.assertGreaterEqual(len(detector.onsets()), 1)
        detector.reset()
        self.assertEqual(detector.onsets(), [])
        self.assertEqual(detector.count(), 0)

    def test_repeated_block_from_same_position_is_deduplicated(self):
        pcm = _tone_pcm([1.0], 2.5, burst_s=0.3)
        detector = sync.SpeechOnsetDetector()
        detector.feed(pcm, 0)
        detector.feed(pcm, 0)  # رجوع للخلف لنفس المقطع
        self.assertEqual(len(detector.onsets()), 1)

    def test_filter_coefficients_match_android_defaults_at_48k(self):
        detector = sync.SpeechOnsetDetector(sample_rate=48000, channels=2, sample_width=2)
        self.assertAlmostEqual(detector._hp_alpha, 0.949, places=3)
        self.assertAlmostEqual(detector._hp_gain, 0.9745, places=3)
        self.assertAlmostEqual(detector._lp_alpha, 0.589, places=3)


class OffsetAlignmentTest(unittest.TestCase):
    def setUp(self):
        self.speech_us = [10_000_000, 14_300_000, 19_800_000, 26_100_000, 33_400_000]
        self.onsets = [(t // 1000, s) for t, s in zip(self.speech_us, [1.2, 1.5, 1.1, 1.6, 1.4])]

    def test_recovers_2400ms_late_subtitle(self):
        cues = [3_000] + [t // 1000 + 2400 for t in self.speech_us] + [48_000]
        res = sync.align_offsets(self.onsets, cues, search_lag_ms=15_000, current_offset_ms=0)
        self.assertTrue(res["found"])
        self.assertLessEqual(abs(res["offset_ms"] + 2400), 80)
        self.assertGreaterEqual(res["matched_pairs"], 4)
        self.assertGreaterEqual(res["confidence"], 0.34)
        self.assertIn("قُدّمت الترجمة", res["message"])

    def test_recovers_2400ms_early_subtitle_with_positive_offset(self):
        cues = [t // 1000 - 2400 for t in self.speech_us]
        res = sync.align_offsets(self.onsets, cues, 15_000, 0)
        self.assertTrue(res["found"])
        self.assertLessEqual(abs(res["offset_ms"] - 2400), 80)
        self.assertIn("أُخّرت الترجمة", res["message"])

    def test_empty_inputs_return_arabic_failure(self):
        none_onsets = sync.align_offsets([], [1000, 2000], 15_000, 500)
        self.assertFalse(none_onsets["found"])
        self.assertEqual(none_onsets["offset_ms"], 500)
        self.assertEqual(none_onsets["matched_pairs"], 0)
        self.assertIn("لم يُلتقط حوار", none_onsets["message"])
        none_cues = sync.align_offsets(self.onsets, [], 15_000, 0)
        self.assertFalse(none_cues["found"])
        self.assertIn("لا توجد جمل ترجمة", none_cues["message"])

    def test_already_synced_subtitles_report_no_shift(self):
        cues = [t // 1000 for t in self.speech_us]
        res = sync.align_offsets(self.onsets, cues, 15_000, 0)
        self.assertTrue(res["found"])
        self.assertLessEqual(abs(res["offset_ms"]), 120)
        self.assertIn("متطابقة فعلاً", res["message"])

    def test_rhythmic_beats_with_periodic_cues_are_rejected(self):
        beats = [(t // 1000, 1.0) for t in [10_000_000, 12_000_000, 14_000_000, 16_000_000]]
        periodic = [6000, 8000, 10_000, 12_000, 14_000, 16_000, 18_000, 20_000, 22_000]
        res = sync.align_offsets(beats, periodic, 10_000, 0)
        self.assertFalse(res["found"])
        self.assertIn("موسيقى", res["message"])


class ScaleAndOffsetTest(unittest.TestCase):
    def setUp(self):
        self.true_scale = sync.SCALE_23976_TO_25
        self.true_offset_ms = -1200
        actor_us = [1_168_000_000, 1_173_400_000, 1_179_900_000, 1_187_200_000, 1_195_600_000]
        self.onsets = [(t // 1000, s) for t, s in zip(actor_us, [1.3, 1.5, 1.2, 1.6, 1.4])]
        self.cues = [600_000] + [
            sync._round_half_up(t * self.true_scale) // 1000 - self.true_offset_ms for t in actor_us
        ] + [1_800_000]

    def test_joint_solver_recovers_fps_scale_and_offset(self):
        res = sync.align_scale_and_offset(self.onsets, self.cues, current_offset_ms=0)
        self.assertTrue(res["found"])
        self.assertTrue(res["scale_changed"])
        self.assertAlmostEqual(res["scale"], self.true_scale, places=5)
        self.assertLessEqual(abs(res["offset_ms"] - self.true_offset_ms), 80)
        self.assertGreaterEqual(res["matched_pairs"], 3)
        self.assertIn("انحراف سرعة النسخة", res["message"])
        self.assertIn("+4.27%", res["message"])

    def test_short_playback_position_keeps_current_scale(self):
        short_onsets = [(20_000, 1.4), (23_500, 1.5), (26_000, 1.3)]
        short_cues = [18_000, 23_500, 26_000, 40_000]
        res = sync.align_scale_and_offset(short_onsets, short_cues, current_offset_ms=0)
        self.assertFalse(res["scale_changed"])
        self.assertEqual(res["scale"], sync.SCALE_DEFAULT)

    def test_empty_inputs_are_safe(self):
        res = sync.align_scale_and_offset([], [], current_offset_ms=0)
        self.assertFalse(res["found"])
        self.assertFalse(res["scale_changed"])
        self.assertEqual(res["scale"], sync.SCALE_DEFAULT)
        self.assertEqual(res["offset_ms"], 0)


class DriftLockTest(unittest.TestCase):
    def setUp(self):
        self.true_scale = sync.SCALE_23976_TO_25

    def test_rejects_span_shorter_than_30_seconds(self):
        res = sync.solve_progressive_drift(0, 0, 10_000, sync._round_half_up(10_000 * self.true_scale))
        self.assertFalse(res["success"])
        self.assertIn("قدّم الفيديو", res["message"])
        short_anchor = sync.solve_from_start_anchor(10_000, 0, [0, 5_000], [(9_500, 1.0)])
        self.assertFalse(short_anchor["success"])

    def test_accepts_60_second_span_and_snaps_to_fps_preset(self):
        res = sync.solve_progressive_drift(0, 0, 60_000, sync._round_half_up(60_000 * self.true_scale))
        self.assertTrue(res["success"])
        self.assertAlmostEqual(res["scale"], self.true_scale, places=6)
        self.assertEqual(res["offset_ms"], 0)
        self.assertIn("تم تثبيت سرعة الترجمة", res["message"])

    def test_rejects_invalid_span_and_out_of_range_scale(self):
        backwards = sync.solve_progressive_drift(60_000, 90_000, 30_000, 10_000)
        self.assertFalse(backwards["success"])
        absurd = sync.solve_progressive_drift(0, 0, 60_000, 200_000)
        self.assertFalse(absurd["success"])
        self.assertIn("كبير جداً", absurd["message"])

    def test_solve_from_start_anchor_recovers_scale_from_speech(self):
        actor_us = [1_168_000_000, 1_173_400_000, 1_179_900_000, 1_187_200_000, 1_195_600_000]
        onsets = [(t // 1000, 1.4) for t in actor_us]
        cues = [sync._round_half_up(t * self.true_scale) // 1000 for t in actor_us]
        res = sync.solve_from_start_anchor(1_195_600, 0, cues, onsets)
        self.assertTrue(res["success"])
        self.assertAlmostEqual(res["scale"], self.true_scale, places=6)
        self.assertLessEqual(abs(res["offset_ms"]), 60)

    def test_solve_from_start_anchor_without_matching_cue_fails_softly(self):
        res = sync.solve_from_start_anchor(120_000, 0, [1_000, 2_000], [])
        self.assertFalse(res["success"])
        self.assertIn("ما لقينا", res["message"])


class DiagnoseTest(unittest.TestCase):
    def test_no_subtitle(self):
        res = sync.diagnose(False, 0, 1.0, 0, 0, 0.0)
        self.assertIn("لا توجد ترجمة", res["badge"])
        self.assertTrue(res["player_healthy"])
        self.assertFalse(res["needs_voice_sync"])
        self.assertFalse(res["needs_drift_lock"])

    def test_healthy_player_and_synced_subtitle(self):
        res = sync.diagnose(True, 6, 1.0, 40, 6, 0.8)
        self.assertIn("متطابقان مع الصوت", res["badge"])
        self.assertTrue(res["player_healthy"])
        self.assertFalse(res["needs_voice_sync"])
        self.assertFalse(res["needs_drift_lock"])

    def test_bad_case_flags_voice_sync_and_possible_fps_drift(self):
        res = sync.diagnose(True, 8, 1.0, -42_000, 7, 0.7)
        self.assertIn("اختلاف سرعة النسخة", res["badge"])
        self.assertTrue(res["needs_voice_sync"])
        self.assertTrue(res["needs_drift_lock"])
        self.assertTrue(res["player_healthy"])

    def test_moderate_shift_needs_voice_sync_only(self):
        res = sync.diagnose(True, 5, 1.0, -2400, 5, 0.63)
        self.assertIn("ملف الترجمة متأخرة", res["badge"])
        self.assertTrue(res["needs_voice_sync"])
        self.assertFalse(res["needs_drift_lock"])

    def test_active_scale_lock_and_waiting_states(self):
        locked = sync.diagnose(True, 5, sync.SCALE_23976_TO_25, 0, 0, 0.0)
        self.assertIn("قفل السرعة", locked["badge"])
        self.assertIn("+4.27%", locked["badge"])
        self.assertFalse(locked["needs_voice_sync"])
        waiting = sync.diagnose(True, 0, 1.0, 0, 0, 0.0)
        self.assertIn("بانتظار التقاط حوار", waiting["badge"])
        self.assertTrue(waiting["needs_voice_sync"])
        idle = sync.diagnose(True, 6, 1.0, 0, 1, 0.1)
        self.assertIn("الساعة الصوتية مضبوطة", idle["badge"])
        self.assertFalse(idle["needs_voice_sync"])

    def test_helpers_format_offset_and_scale(self):
        self.assertEqual(sync.format_offset(-2400), "-2.40s")
        self.assertEqual(sync.format_offset(3150), "+3.15s")
        self.assertEqual(sync.format_scale_factor(1.0), "1.000×")
        self.assertEqual(sync.format_scale_factor(sync.SCALE_23976_TO_25), "+4.27%")
        self.assertEqual(sync.clamp_scale_factor(0.1), sync.MIN_SCALE_FACTOR)
        self.assertEqual(sync.clamp_scale_factor(float("nan")), sync.SCALE_DEFAULT)


if __name__ == "__main__":
    unittest.main()
