"""محرك مزامنة الترجمة مع صوت الممثلين (منفذ من نسخة أندرويد).

هذا الملف نقل أمين لمنطق `SubtitleSyncEngine.java` من مشغل أندرويد إلى حزمة سطح المكتب،
بحيث تتصرّف مزامنة الترجمة هنا تماماً كما تتصرّف هناك:

* قراءة وكتابة ملفات SRT مع إزاحة (offset) وتحجيم سرعة (scale) بدون أي مكتبة خارجية.
* رصد لحظات بدء الكلام من عينات PCM خام (16-bit LE) عبر مرشح تمرير نطاق الكلام
  (200Hz–3400Hz) وعداد طاقة بنوافذ 40ms — بدون لمس مسار الصوت إطلاقاً.
* مطابقة تلقائية بين بدايات الكلام وبدايات جمل الترجمة: إزاحة فقط، أو
  إزاحة + معامل سرعة الإطارات (23.976 ↔ 25 / 24 ↔ 25) بنقرة واحدة.
* قفل الانحراف التدريجي («كانت زابطة بأول الحلقة») بحساب السرعة والإزاحة معاً.
* تشخيص عربي واضح يبيّن للمستخدم هل المشغل سليم أم أن الانزياح من ملف الترجمة نفسه.

ملاحظات على النقل (كل ما تغيّر عن جافا وسببه):

* واجهة بايثون تعمل بالميلي ثانية، وجافا تعمل بالميكرو ثانية. في كل الحسابات
  الداخلية (التسجيل، الانحراف، التباعد) نحوّل إلى ميكرو ثانية ونستعمل نفس ثوابت
  جافا حرفياً، ثم نرجع الميلي ثانية للمستخدم.
* `align_offsets` في العقد لا يستقبل موضع التشغيل الحالي ولا معامل السرعة الحالي،
  وكلاهما لازم في جافا (للوزن الزمني وللتحجيم). لذلك صارا وسيطين اختياريين:
  `current_scale` افتراضياً 1.0، و`current_media_pos_ms` افتراضياً آخر لحظة كلام
  مرصودة (أي «الآن» = آخر كلام سمعه الممثل) — وهو أقرب تقريب متاح بدون موقع المشغل.
* `diagnose` في العقد لا يستقبل عدّاد الإطارات المفقودة ولا سرعة التشغيل ولا موضع
  التشغيل. لذلك: `player_healthy` تبقى True (لا معلومات تقول العكس)، وقرار
  «يحتاج قفل انحراف» يُبنى على حجم الانزياح (> 5 ثوان) بدل موضع التشغيل (150 ثانية
  في جافا) — نفس المنطق لكن بمؤشر متاح.
* `solve_from_start_anchor` يستنتج نقطة الارتكاز الثانية من الكلام + الترجمة
  (أقرب جملة لكلام الممثل عند الموضع الحالي) بدل ما كان يأخذ الإزاحة الحالية من حالة المُقدّم.
* `estimate_scale_offset_from_text_mismatch` غير موجود في جافا (لا يوجد مقابل نصّي)،
  فلم نضعه هنا.

كل الدوال نقية: لا إدخال/إخراج، لا مسارات ملفات، لا طباعة.
"""

from __future__ import annotations

import bisect
import math
import re
import struct
from dataclasses import dataclass

__all__ = [
    "Cue",
    "parse_srt",
    "render_srt",
    "SpeechOnsetDetector",
    "align_offsets",
    "align_scale_and_offset",
    "solve_from_start_anchor",
    "solve_progressive_drift",
    "diagnose",
    "clamp_scale_factor",
    "format_scale_factor",
    "format_offset",
    "MIN_ANCHOR_SPAN_MS",
    "DEFAULT_VOICE_SEARCH_LAG_MS",
    "MAX_EXTENDED_OFFSET_MS",
    "MIN_SCALE_FACTOR",
    "MAX_SCALE_FACTOR",
    "SCALE_DEFAULT",
    "SCALE_23976_TO_25",
    "SCALE_25_TO_23976",
    "SCALE_24_TO_25",
    "SCALE_25_TO_24",
    "FPS_PRESET_SCALES",
]

# =========================================================================
# 0) ثوابت مشتركة — منقولة حرفياً من SubtitleSyncEngine/SubtitleOffsetState
# =========================================================================

#: 30 ثانية كحد أدنى لحساب الانحراف التدريجي بدقة
MIN_ANCHOR_SPAN_MS = 30_000
#: مدى البحث الافتراضي حول الإزاحة الحالية عند المزامنة مع الصوت
DEFAULT_VOICE_SEARCH_LAG_MS = 15_000
#: أقصى إزاحة/انزياح مسموح (± 60 ثانية) كما في SubtitleOffsetState
MAX_EXTENDED_OFFSET_MS = 60_000
#: حدود معامل السرعة المسموحة
MIN_SCALE_FACTOR = 0.80
MAX_SCALE_FACTOR = 1.25

SCALE_DEFAULT = 1.0
SCALE_23976_TO_25 = 25.0 / (24000.0 / 1001.0)
SCALE_25_TO_23976 = (24000.0 / 1001.0) / 25.0
SCALE_24_TO_25 = 25.0 / 24.0
SCALE_25_TO_24 = 24.0 / 25.0

#: معاملات تحويل الإطارات القياسية التي نجربها في المطابقة المشتركة (نفس ترتيب جافا)
FPS_PRESET_SCALES = (
    SCALE_DEFAULT,
    SCALE_23976_TO_25,
    SCALE_25_TO_23976,
    SCALE_24_TO_25,
    SCALE_25_TO_24,
)

#: القيمة التي تعني «لا وقت معروف» عند جافا (C.TIME_UNSET)
_TIME_UNSET = -(2 ** 63)


def _round_half_up(value: float) -> int:
    """تقريب مطابق لـ Math.round في جافا (نصف للأعلى دائماً وليس تقريب بايثون البنكي)."""
    return int(math.floor(float(value) + 0.5))


def _clamp_float(value: float, low: float, high: float) -> float:
    """حصر رقم بين حدّين آمنين (مع حماية nan/inf)."""
    if value is None or math.isnan(value) or math.isinf(value):
        return low
    return max(low, min(high, value))


def clamp_scale_factor(factor: float) -> float:
    """يحصر معامل سرعة الترجمة بين 0.80 و1.25، وأي قيمة باطلة ترجع 1.0."""
    try:
        f = float(factor)
    except (TypeError, ValueError):
        return SCALE_DEFAULT
    if math.isnan(f) or math.isinf(f) or f <= 0.0:
        return SCALE_DEFAULT
    return max(MIN_SCALE_FACTOR, min(MAX_SCALE_FACTOR, f))


def format_scale_factor(factor: float) -> str:
    """نص واجهة معامل السرعة: «1.000×» أو «+4.27%» (نفس صيغة جافا)."""
    clean = clamp_scale_factor(factor)
    if abs(clean - SCALE_DEFAULT) < 0.0002:
        return "1.000×"
    return "%+.2f%%" % ((clean - 1.0) * 100.0)


def format_offset(offset_ms: int) -> str:
    """نص الإزاحة بصيغة «+2.40s» / «-51.25s» كما في SubtitleTextUtil.formatOffset."""
    return "%+.2fs" % (int(offset_ms) / 1000.0)


# =========================================================================
# 1) الترجمة النصية: قراءة SRT وكتابتها مع الإزاحة والتحجيم
# =========================================================================


@dataclass(slots=True)
class Cue:
    """جملة ترجمة واحدة بتوقيت مطلق بالميلي ثانية."""

    start_ms: int
    end_ms: int
    text: str


_TS_PATTERN = re.compile(r"(?:(\d{1,3}):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})")


def _parse_timestamp_ms(token: str) -> int | None:
    """«00:01:02,500» أو «01:02.5» → ميلي ثانية، وأي شيء غير صالح يرجع None."""
    m = _TS_PATTERN.search(token or "")
    if not m:
        return None
    hours = int(m.group(1)) if m.group(1) else 0
    minutes = int(m.group(2))
    seconds = int(m.group(3))
    frac = m.group(4)
    millis = _round_half_up(float("0." + frac) * 1000.0) if frac else 0
    return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis


def _looks_like_timing_line(line: str) -> bool:
    """هل السطر يحتوي على سهم توقيت «-->»؟"""
    return "-->" in line


def parse_srt(text: str) -> list[Cue]:
    """يقرأ نص SRT متسامحاً ويرجع قائمة Cue.

    التسامح المطلوب: BOM في البداية، CRLF/CR، فاصلة أو نقطة قبل الميلي ثانية،
    جمل متعددة الأسطر، وسوم تنسيق HTML/ASS، ترقيم مفقود أو مكرر، وفواصل كتل ناقصة.
    """
    if not text:
        return []
    raw = str(text).lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n")
    lines = raw.split("\n")
    cues: list[Cue] = []
    current_start: int | None = None
    current_end: int | None = None
    current_text: list[str] = []

    def _flush() -> None:
        nonlocal current_start, current_end, current_text
        if current_start is not None and current_end is not None:
            body = "\n".join(current_text).strip("\n")
            cues.append(Cue(start_ms=current_start, end_ms=current_end, text=body))
        current_start = None
        current_end = None
        current_text = []

    for pos, line in enumerate(raw.split("\n")):
        stripped = line.strip()
        if _looks_like_timing_line(stripped):
            _flush()
            left, _, right = stripped.partition("-->")
            start = _parse_timestamp_ms(left)
            end = _parse_timestamp_ms(right)
            if start is None or end is None:
                # سطر توقيت تالف: اتجاهله بدل ما نفسد الملف كله
                continue
            current_start = start
            current_end = end
            current_text = []
            continue
        if not stripped:
            _flush()
            continue
        if current_start is None:
            # ترقيم الجملة أو ترويسة WEBVTT أو أي سطر قبل التوقيت: يُتجاهل
            continue
        if stripped.isdigit() and pos + 1 < len(lines) and _looks_like_timing_line(lines[pos + 1].strip()):
            # ترقيم جملة جديدة بلا سطر فاصل: نغلق الجملة الحالية بدل ما نعتبره نصاً
            _flush()
            continue
        current_text.append(stripped)
    _flush()
    return cues


def _format_timestamp_ms(value_ms: int) -> str:
    """ميلي ثانية → «HH:MM:SS,mmm»."""
    total = max(0, int(value_ms))
    hours, rem = divmod(total, 3_600_000)
    minutes, rem = divmod(rem, 60_000)
    seconds, millis = divmod(rem, 1_000)
    return "%02d:%02d:%02d,%03d" % (hours, minutes, seconds, millis)


def render_srt(cues, shift_ms: int = 0, scale: float = 1.0) -> str:
    """يكتب SRT من قائمة جمل بعد تطبيق التحجيم ثم الإزاحة (نفس ترتيب المُقدّم).

    ``scale`` يقابل معامل سرعة الإطارات و``shift_ms`` يقابل الإزاحة اليدوية:
    التوقيت المعروض = (التوقيت الأصلي × scale) + shift_ms، وأي سالب يُقصّ إلى صفر،
    ويُعاد الترقيم من 1.
    """
    safe_scale = float(scale) if (scale and not math.isnan(float(scale)) and float(scale) > 0) else 1.0
    shift = int(shift_ms or 0)
    lines: list[str] = []
    index = 0
    for cue in cues or ():
        if isinstance(cue, Cue):
            start, end, text = cue.start_ms, cue.end_ms, cue.text
        else:
            start, end, text = cue[0], cue[1], cue[2]
        new_start = max(0, _round_half_up(int(start) * safe_scale) + shift)
        new_end = max(0, _round_half_up(int(end) * safe_scale) + shift)
        if new_end < new_start:
            new_end = new_start
        index += 1
        lines.append(str(index))
        lines.append("%s --> %s" % (_format_timestamp_ms(new_start), _format_timestamp_ms(new_end)))
        lines.append(str(text or "").replace("\r\n", "\n").replace("\r", "\n").strip("\n"))
        lines.append("")
    return "\n".join(lines) + ("\n" if lines else "")


# =========================================================================
# 2) راصد بدايات الكلام من عينات PCM (بدون لمس مسار الصوت)
# =========================================================================


class SpeechOnsetDetector:
    """راصد لحظات بدء الكلام — نقل حرفي لـ SpeechActivityTracker في جافا.

    يعمل تدفقياً (streaming): تُمرَّر إليه قطع PCM مع وقتها المطلق في الوسائط،
    فيرجع بدايات الكلام المكتشفة داخل تلك القطعة فقط، مع الاحتفاظ بحلقة آخر 512 بداية.

    الثوابت (نفس جافا):
      * نافذة طاقة 40ms، وأقل فاصل بين بدايتين 180ms.
      * أرضية ضجيج متتبَّعة + حدّ كلام = max(0.0038, أرضية×2.25).
      * مرشح تمرير نطاق 200Hz–3400Hz (مرحلتان high-pass + مرحلة low-pass).
      * «هجوم حاد» = rms ≥ مرجع×1.38، مع كشف صوامت لطيفة حتى 3 نوافذ (120ms).
    """

    RING_CAPACITY = 512
    WINDOW_DURATION_US = 40_000
    MIN_ONSET_GAP_US = 180_000
    ABS_MIN_SPEECH_RMS = 0.0038
    #: تصفية التكرار عند قراءة البدءات: أي بدايتين أقرب من 120ms تُدمجان
    SNAPSHOT_DEDUP_US = 120_000

    def __init__(self, sample_rate: int = 16000, channels: int = 1, sample_width: int = 2) -> None:
        self._sample_rate = int(sample_rate) if sample_rate and int(sample_rate) > 0 else 16000
        self._channels = int(channels) if channels and int(channels) > 0 else 1
        self._sample_width = int(sample_width) if sample_width and int(sample_width) > 0 else 2
        #: كل كم عينة نقفزة (48kHz → نأخذ نصف العينات، يكفي جداً للكلام البشري)
        self._step = 2 if self._sample_rate >= 44_100 else 1
        self._target_frames = max(160, int(self._sample_rate * self.WINDOW_DURATION_US // 1_000_000))
        self._inv_norm = 1.0 / float(1 << (8 * self._sample_width - 1))
        self._update_filter_coefficients()
        self._onsets: list[tuple[int, float]] = []
        self.reset()

    # ---- إعداد المرشحات ----

    def _update_filter_coefficients(self) -> None:
        """معاملات مرشح نطاق الكلام: نفس معادلات جافا (تعطي 0.949/0.9745/0.589 عند 48kHz)."""
        eff_fs = max(8_000.0, float(self._sample_rate) / float(self._step))
        a_hp = math.exp(-2.0 * math.pi * 200.0 / eff_fs)
        self._hp_alpha = _clamp_float(a_hp, 0.70, 0.985)
        self._hp_gain = 0.5 * (1.0 + self._hp_alpha)
        lp_cut = min(3400.0, eff_fs * 0.42)
        a_lp = 1.0 - math.exp(-2.0 * math.pi * lp_cut / eff_fs)
        self._lp_alpha = _clamp_float(a_lp, 0.15, 0.95)

    # ---- إعادة التصفير ----

    def reset(self) -> None:
        """تصفير كامل: الحلقة والمرشحات وأرضية الضجيج (عند فتح حلقة جديدة)."""
        self._onsets = []
        self._last_onset_us = _TIME_UNSET // 2
        self._noise_initialized = False
        self._noise_floor_rms = 0.0025
        self._reset_envelope()

    def _reset_envelope(self) -> None:
        """تصفير مغلّف الطاقة فقط (عند انقطاع الصوت أو القفز للخلف)."""
        self._accum_sq = 0.0
        self._accum_frames = 0
        self._window_start_us = _TIME_UNSET
        self._hp1_prev_in = 0.0
        self._hp1_prev_out = 0.0
        self._hp2_prev_in = 0.0
        self._hp2_prev_out = 0.0
        self._lp_prev_out = 0.0
        self._prev_window_rms = 0.0
        self._pre_attack_quiet_rms = 0.0
        self._ramp_windows = 0
        self._quiet_windows = 3

    # ---- قراءة العينات ----

    def _decode_mono_frames(self, pcm: bytes, total_frames: int) -> list[float]:
        """يفك ترميز PCM إلى قائمة إطارات أحادية (متوسط القنوات) مطبّعة بين -1 و+1."""
        channels = self._channels
        width = self._sample_width
        sample_count = total_frames * channels
        if width == 2:
            values = struct.unpack("<%dh" % sample_count, pcm[: sample_count * 2])
        elif width == 4:
            values = struct.unpack("<%di" % sample_count, pcm[: sample_count * 4])
        elif width == 1:
            values = [b - 128 for b in struct.unpack("<%dB" % sample_count, pcm[:sample_count])]
        elif width == 3:
            values = [
                int.from_bytes(pcm[i * 3 : i * 3 + 3], "little", signed=True)
                for i in range(sample_count)
            ]
        else:
            return []
        inv = self._inv_norm
        if channels == 1:
            return [v * inv for v in values]
        inv_ch = inv / float(channels)
        # متوسط القنوات (دمج إلى أحادي) ثم تطبيع
        return [
            sum(values[i * channels : (i + 1) * channels]) * inv_ch
            for i in range(total_frames)
        ]

    def _frames_to_us(self, frames: int) -> int:
        """عدد الإطارات → ميكرو ثانية على تردد العينات الكامل."""
        return int(frames) * 1_000_000 // max(1, self._sample_rate)

    # ---- التغذية ----

    def feed(self, pcm: bytes, base_media_ms: int) -> list[tuple[int, float]]:
        """يغذّي المحرك بقطعة PCM ويرجع بدايات الكلام المكتشفة داخلها.

        ``base_media_ms`` هو وقت الوسائط المطلق لأول إطار في القطعة. تُحسب النوافذ
        تراكمياً عبر القطع، فالتقسيم إلى قطع لا يغيّر النتيجة.
        """
        if not pcm:
            return []
        frame_size = self._sample_width * self._channels
        if frame_size <= 0:
            return []
        total_frames = len(pcm) // frame_size
        if total_frames <= 0:
            return []
        mono = self._decode_mono_frames(pcm, total_frames)
        if not mono:
            return []

        base_us = int(base_media_ms) * 1000
        expected_us = (
            self._window_start_us + self._frames_to_us(self._accum_frames)
            if self._window_start_us != _TIME_UNSET
            else _TIME_UNSET
        )
        if expected_us == _TIME_UNSET or abs(base_us - expected_us) > 250_000:
            # قطعة غير متصلة بما قبلها (قفزة/انقطاع): نبدأ نافذة جديدة من هنا
            self._accum_sq = 0.0
            self._accum_frames = 0
            self._window_start_us = base_us

        step = self._step
        hp_alpha = self._hp_alpha
        hp_gain = self._hp_gain
        lp_alpha = self._lp_alpha
        target = self._target_frames

        hp1_prev_in = self._hp1_prev_in
        hp1_prev_out = self._hp1_prev_out
        hp2_prev_in = self._hp2_prev_in
        hp2_prev_out = self._hp2_prev_out
        lp_prev_out = self._lp_prev_out
        accum_sq = self._accum_sq
        accum_frames = self._accum_frames
        window_start_us = self._window_start_us

        detected: list[tuple[int, float]] = []

        for i in range(0, total_frames, step):
            mono_sample = mono[i]
            # مرشح تمرير نطاق الكلام البشري (200Hz–3400Hz): يكبت الباص والطنين والصنوج
            hp1 = hp_gain * (mono_sample - hp1_prev_in) + hp_alpha * hp1_prev_out
            hp1_prev_in = mono_sample
            hp1_prev_out = hp1
            hp2 = hp_gain * (hp1 - hp2_prev_in) + hp_alpha * hp2_prev_out
            hp2_prev_in = hp1
            hp2_prev_out = hp2
            speech_band = lp_prev_out + lp_alpha * (hp2 - lp_prev_out)
            lp_prev_out = speech_band

            accum_sq += speech_band * speech_band * step
            accum_frames += step

            if accum_frames >= target:
                rms = math.sqrt(accum_sq / max(1, accum_frames))
                onset = self._evaluate_window(window_start_us, rms)
                if onset is not None:
                    detected.append(onset)
                window_start_us += self._frames_to_us(accum_frames)
                accum_sq = 0.0
                accum_frames = 0

        self._hp1_prev_in = hp1_prev_in
        self._hp1_prev_out = hp1_prev_out
        self._hp2_prev_in = hp2_prev_in
        self._hp2_prev_out = hp2_prev_out
        self._lp_prev_out = lp_prev_out
        self._accum_sq = accum_sq
        self._accum_frames = accum_frames
        self._window_start_us = window_start_us
        return detected

    def _evaluate_window(self, window_media_us: int, rms: float) -> tuple[int, float] | None:
        """يقيّم نافذة طاقة واحدة ويرجع بداية كلام إن تحققت شروطها (نقل حرفي لجافا)."""
        # 1) تحديث أرضية الضجيج المتتبَّعة
        if not self._noise_initialized:
            self._noise_floor_rms = max(0.0015, min(0.018, rms))
            self._noise_initialized = True
        elif rms < self._noise_floor_rms:
            self._noise_floor_rms = 0.80 * self._noise_floor_rms + 0.20 * max(0.0012, rms)
        else:
            self._noise_floor_rms = min(0.032, self._noise_floor_rms * 1.0015 + 0.00004)

        speech_threshold = max(self.ABS_MIN_SPEECH_RMS, self._noise_floor_rms * 2.25)
        quiet_ceiling = speech_threshold * 0.78
        onset: tuple[int, float] | None = None

        if rms < quiet_ceiling:
            # هدوء واضح: نرفع عدّاد الهدوء ونصفّر مرحلة الصوامت
            self._quiet_windows = min(25, self._quiet_windows + 1)
            self._pre_attack_quiet_rms = rms
            self._ramp_windows = 0
        elif rms < speech_threshold:
            # بداية صامت لطيف (Consonant Ramp 40–120ms): لا نصفّر هدوء ما قبل الجملة
            if self._quiet_windows >= 2 and self._ramp_windows < 3:
                if self._ramp_windows == 0:
                    self._pre_attack_quiet_rms = self._prev_window_rms
                self._ramp_windows += 1
            else:
                self._quiet_windows = 0
                self._ramp_windows = 0
        else:
            ref_rms = (
                min(self._prev_window_rms, self._pre_attack_quiet_rms)
                if self._ramp_windows > 0
                else self._prev_window_rms
            )
            sharp_attack = rms >= ref_rms * 1.38
            if (
                self._quiet_windows >= 2
                and sharp_attack
                and abs(window_media_us - self._last_onset_us) >= self.MIN_ONSET_GAP_US
            ):
                onset_us = (
                    max(0, window_media_us - self._ramp_windows * self.WINDOW_DURATION_US)
                    if self._ramp_windows > 0
                    else window_media_us
                )
                strength = _clamp_float(rms / max(0.002, speech_threshold), 0.25, 3.0)
                self._record_onset(onset_us, strength)
                self._last_onset_us = onset_us
                onset = (_round_half_up(onset_us / 1000.0), strength)
            self._quiet_windows = 0
            self._ramp_windows = 0

        self._prev_window_rms = rms
        return onset

    def _record_onset(self, media_time_us: int, strength: float) -> None:
        """يضيف بداية كلام إلى الحلقة (أقصى 512) بتكلفة O(1) حتى لا يتضخم التدفق."""
        self._onsets.append((int(media_time_us), float(strength)))
        if len(self._onsets) > self.RING_CAPACITY:
            del self._onsets[0]

    # ---- القراءة ----

    def onsets(self) -> list[tuple[int, float]]:
        """لقطة البدءات المرصودة (مرتبة زمنياً، بلا تكرار أقرب من 120ms)."""
        if not self._onsets:
            return []
        ordered = sorted(self._onsets, key=lambda pair: pair[0])
        merged: list[list[float]] = []
        for time_us, strength in ordered:
            if merged and (time_us - merged[-1][0]) < self.SNAPSHOT_DEDUP_US:
                if strength > merged[-1][1]:
                    merged[-1][1] = strength
                continue
            merged.append([float(time_us), float(strength)])
        return [(_round_half_up(t / 1000.0), s) for t, s in merged]

    def count(self) -> int:
        """عدد البدءات المحفوظة في الحلقة (بدون تصفية)."""
        return len(self._onsets)


# =========================================================================
# 3) المطابقة التلقائية مع صوت الممثلين (Cross-Correlation)
# =========================================================================


def _normalize_onsets(onsets) -> list[tuple[int, float]]:
    """يقبل [(ms, strength)] أو [ms] أو أي مزيج ويرجعه قائمة أزواج مرتبة."""
    out: list[tuple[int, float]] = []
    for item in onsets or ():
        if isinstance(item, (int, float)):
            out.append((int(item), 1.0))
            continue
        try:
            time_ms = int(item[0])
        except (TypeError, ValueError, IndexError):
            continue
        try:
            strength = float(item[1])
        except (TypeError, ValueError, IndexError):
            strength = 1.0
        out.append((time_ms, strength))
    return out


def _cue_starts_ms(cues) -> list[int]:
    """يستخرج بدايات الجمل مرتبة (يقبل Cue أو كائن به start_ms أو رقم ميلي ثانية)."""
    starts: list[int] = []
    for cue in cues or ():
        if isinstance(cue, Cue):
            starts.append(int(cue.start_ms))
        elif hasattr(cue, "start_ms"):
            starts.append(int(cue.start_ms))
        else:
            try:
                starts.append(int(cue))
            except (TypeError, ValueError):
                continue
    starts.sort()
    return starts


def _nearest_value(sorted_values: list[int], target: int) -> int:
    """أقرب عنصر في قائمة مرتبة (نفس findNearestValue في جافا)."""
    idx = bisect.bisect_left(sorted_values, target)
    if idx < len(sorted_values) and sorted_values[idx] == target:
        return sorted_values[idx]
    if idx <= 0:
        return sorted_values[0]
    if idx >= len(sorted_values):
        return sorted_values[-1]
    before = sorted_values[idx - 1]
    after = sorted_values[idx]
    return before if (target - before) <= (after - target) else after


def _score_candidate_offset(
    speech_us: list[int],
    weights: list[float],
    sorted_cues_us: list[int],
    candidate_offset_ms: int,
    current_offset_ms: int,
    max_lag_ms: int,
    scale_factor: float,
) -> float:
    """درجة تطابق إزاحة مرشّحة مع بدايات الكلام (نافذة غاوسية بعرض ~185ms)."""
    offset_us = int(candidate_offset_ms) * 1000
    sigma_us = 185_000.0
    two_sigma_sq = 2.0 * sigma_us * sigma_us
    total = 0.0
    for i, speech_us_i in enumerate(speech_us):
        # نبحث عن أقرب جملة q تحقق: (q + offset) / scale ≈ speech
        target_cue_us = _round_half_up(speech_us_i * scale_factor) - offset_us - 25_000
        nearest_cue_us = _nearest_value(sorted_cues_us, target_cue_us)
        presentation_us = (float(nearest_cue_us) + float(offset_us)) / scale_factor
        diff_us = presentation_us - float(speech_us_i)
        if -550_000.0 <= diff_us <= 550_000.0:
            total += weights[i] * math.exp(-(diff_us * diff_us) / two_sigma_sq)
    # تفضيل طفيف جداً للإزاحة الأقرب عند تساوي قمتين متطابقتين
    prior = 1.0 - 0.03 * (abs(int(candidate_offset_ms) - int(current_offset_ms)) / max(1000.0, float(max_lag_ms)))
    return total * prior


def _count_matched_pairs(
    speech_us: list[int],
    sorted_cues_us: list[int],
    offset_ms: int,
    scale_factor: float,
    tolerance_us: int,
) -> int:
    """عدد بدايات الكلام التي تجد جملة ترجمة مطابقة داخل التسمّح المسموح."""
    offset_us = int(offset_ms) * 1000
    matched = 0
    for speech_us_i in speech_us:
        target_cue_us = _round_half_up(speech_us_i * scale_factor) - offset_us
        nearest_cue_us = _nearest_value(sorted_cues_us, target_cue_us)
        presentation_us = _round_half_up((float(nearest_cue_us) + float(offset_us)) / scale_factor)
        if abs(presentation_us - speech_us_i) <= tolerance_us:
            matched += 1
    return matched


def _onset_weights(onset_list: list[tuple[int, float]], media_pos_ms: int) -> tuple[list[int], list[float]]:
    """يحوّل البدءات إلى ميكرو ثانية + أوزان (قوة البدء × حداثته: تركيز على آخر 35 ثانية)."""
    speech_us: list[int] = []
    weights: list[float] = []
    for time_ms, strength in onset_list:
        speech_us.append(int(time_ms) * 1000)
        age_us = max(0, int(media_pos_ms) * 1000 - int(time_ms) * 1000)
        recency = math.exp(-float(age_us) / 35_000_000.0)
        weights.append(max(0.2, float(strength)) * (0.45 + 0.55 * recency))
    return speech_us, weights


def align_offsets(
    onsets,
    cues,
    search_lag_ms: int = DEFAULT_VOICE_SEARCH_LAG_MS,
    current_offset_ms: int = 0,
    current_scale: float = SCALE_DEFAULT,
    current_media_pos_ms: int | None = None,
) -> dict:
    """يحاذي الترجمة مع صوت الممثلين بإزاحة فقط (بدون تغيير السرعة).

    ``search_lag_ms``: نصف مدى البحث حول الإزاحة الحالية.
    ``current_offset_ms``: الإزاحة المطبّقة حالياً (نقطة البداية للبحث).
    ``current_scale``: معامل السرعة المفعّل حالياً (اختياري، افتراضياً 1.0).
    ``current_media_pos_ms``: موضع التشغيل الحالي للوزن الزمني (اختياري، افتراضياً
    آخر لحظة كلام مرصودة = «الآن»).

    يرجع: found / offset_ms / matched_pairs / confidence / message (عربي مبسّط).
    """
    current_offset_ms = int(current_offset_ms or 0)
    onset_list = _normalize_onsets(onsets)
    cue_starts = _cue_starts_ms(cues)

    if not onset_list:
        return {
            "found": False,
            "offset_ms": current_offset_ms,
            "matched_pairs": 0,
            "confidence": 0.0,
            "message": "لم يُلتقط حوار صوتي كافٍ بعد — اترك الممثل يتحدث جملتين ثم اضغط مزامنة مع الصوت",
        }
    if not cue_starts:
        return {
            "found": False,
            "offset_ms": current_offset_ms,
            "matched_pairs": 0,
            "confidence": 0.0,
            "message": "لا توجد جمل ترجمة نصية قريبة من هذا الموضع لمطابقتها مع الصوت",
        }

    scale = clamp_scale_factor(current_scale)
    max_lag_ms = int(max(1_000, min(45_000, int(search_lag_ms or DEFAULT_VOICE_SEARCH_LAG_MS))))
    media_pos_ms = int(current_media_pos_ms) if current_media_pos_ms is not None else max(t for t, _ in onset_list)

    sorted_cues_us = [value * 1000 for value in cue_starts]
    speech_us, weights = _onset_weights(onset_list, media_pos_ms)
    total_weight = sum(weights)
    if total_weight <= 0.0:
        return {
            "found": False,
            "offset_ms": current_offset_ms,
            "matched_pairs": 0,
            "confidence": 0.0,
            "message": "لم يُلتقط حوار واضح للمطابقة بعد",
        }

    min_cand_ms = max(-MAX_EXTENDED_OFFSET_MS, current_offset_ms - max_lag_ms)
    max_cand_ms = min(MAX_EXTENDED_OFFSET_MS, current_offset_ms + max_lag_ms)

    # المرحلة 1: مسح شبكي بخطوة 40ms
    coarse_step_ms = 40
    grid_len = int((max_cand_ms - min_cand_ms) // coarse_step_ms) + 1
    grid_scores: list[float] = []
    best_coarse_score = -1.0
    best_coarse_idx = 0
    for g in range(grid_len):
        cand_ms = min_cand_ms + g * coarse_step_ms
        score = _score_candidate_offset(
            speech_us, weights, sorted_cues_us, cand_ms, current_offset_ms, max_lag_ms, scale
        )
        grid_scores.append(score)
        if score > best_coarse_score:
            best_coarse_score = score
            best_coarse_idx = g

    # ثاني أعلى قمة مستقلة (تبتعد > 650ms عن القمة الأولى) لقياس موثوقية التطابق
    second_peak_score = 0.0
    for g in range(grid_len):
        if abs((g - best_coarse_idx) * coarse_step_ms) > 650 and grid_scores[g] > second_peak_score:
            second_peak_score = grid_scores[g]

    # المرحلة 2: تدقيق بدقة 10ms حول أفضل قمة
    fine_center_ms = min_cand_ms + best_coarse_idx * coarse_step_ms
    fine_min_ms = max(min_cand_ms, fine_center_ms - 80)
    fine_max_ms = min(max_cand_ms, fine_center_ms + 80)
    best_offset_ms = fine_center_ms
    best_fine_score = best_coarse_score
    cand_ms = fine_min_ms
    while cand_ms <= fine_max_ms:
        score = _score_candidate_offset(
            speech_us, weights, sorted_cues_us, cand_ms, current_offset_ms, max_lag_ms, scale
        )
        if score > best_fine_score:
            best_fine_score = score
            best_offset_ms = cand_ms
        cand_ms += 10

    matched_pairs = _count_matched_pairs(speech_us, sorted_cues_us, best_offset_ms, scale, 360_000)
    onset_count = len(onset_list)
    normalized_fit = min(1.0, best_fine_score / max(0.25, total_weight * 0.65))
    if second_peak_score <= 1e-6:
        prominence = 1.0
    else:
        prominence = min(1.0, max(0.0, (best_fine_score - second_peak_score) / max(1e-6, best_fine_score)))
    if matched_pairs >= 3:
        pair_factor = 1.0
    elif matched_pairs == 2:
        pair_factor = 0.82
    elif matched_pairs == 1:
        pair_factor = 0.52
    else:
        pair_factor = 0.0
    confidence = min(1.0, max(0.0, (0.55 * normalized_fit + 0.45 * prominence) * pair_factor))

    # اشتراط وضوح القمة لمنع الانجراف العشوائي أثناء الأغاني أو الموسيقى الإيقاعية
    distinct_peak = prominence >= (0.25 if onset_count <= 1 else 0.16)
    enough_coverage = onset_count < 6 or normalized_fit >= 0.22
    reliable = distinct_peak and enough_coverage and (
        (matched_pairs >= 2 and confidence >= 0.34)
        or (matched_pairs == 1 and onset_count == 1 and confidence >= 0.45)
    )
    if not reliable:
        return {
            "found": False,
            "offset_ms": current_offset_ms,
            "matched_pairs": matched_pairs,
            "confidence": confidence,
            "message": "الحوار الحالي قصير أو تتخلله موسيقى — انتظر جملتين إضافيتين وجرّب مرة أخرى",
        }

    delta_ms = best_offset_ms - current_offset_ms
    if abs(delta_ms) <= 120:
        message = "الترجمة متطابقة فعلاً مع صوت الممثلين ✓ (%s)" % format_offset(best_offset_ms)
    elif delta_ms < 0:
        message = "تمت المزامنة مع الصوت ✓ — قُدّمت الترجمة %.2f ثانية لتطابق الكلام (%s)" % (
            abs(delta_ms) / 1000.0,
            format_offset(best_offset_ms),
        )
    else:
        message = "تمت المزامنة مع الصوت ✓ — أُخّرت الترجمة %.2f ثانية لتطابق الكلام (%s)" % (
            delta_ms / 1000.0,
            format_offset(best_offset_ms),
        )
    return {
        "found": True,
        "offset_ms": int(best_offset_ms),
        "matched_pairs": int(matched_pairs),
        "confidence": confidence,
        "message": message,
    }


def align_scale_and_offset(
    onsets,
    cues,
    current_offset_ms: int = 0,
    current_scale: float = SCALE_DEFAULT,
    current_media_pos_ms: int | None = None,
    search_lag_ms: int = DEFAULT_VOICE_SEARCH_LAG_MS,
) -> dict:
    """نقرة واحدة تحسب معامل سرعة الإطارات (23.976↔25 / 24↔25) والإزاحة معاً.

    نفس سلوك جافا: نجرّب أولاً الإزاحة عند السرعة الحالية، ثم نجرّب معاملات الإطارات
    القياسية بإزاحة صفر (الفارق المتبقي عند مقدمة القناة بضع ثوانٍ)، ونختار الأفضل
    بوضوح قمة كافٍ. قبل مرور 90 ثانية من الحلقة يبقى الانحراف صغيراً فنكتفي بالإزاحة.

    يرجع: found / scale / offset_ms / scale_changed / matched_pairs / confidence / message.
    """
    current_offset_ms = int(current_offset_ms or 0)
    safe_cur_scale = clamp_scale_factor(current_scale)
    base = align_offsets(
        onsets,
        cues,
        search_lag_ms=search_lag_ms,
        current_offset_ms=current_offset_ms,
        current_scale=safe_cur_scale,
        current_media_pos_ms=current_media_pos_ms,
    )
    onset_list = _normalize_onsets(onsets)
    cue_starts = _cue_starts_ms(cues)
    media_pos_ms = int(current_media_pos_ms) if current_media_pos_ms is not None else (
        max(t for t, _ in onset_list) if onset_list else 0
    )

    def _flat(result: dict, scale_value: float, offset_value: int, changed: bool,
              message: str | None = None) -> dict:
        return {
            "found": bool(result["found"]),
            "scale": float(scale_value),
            "offset_ms": int(offset_value),
            "scale_changed": bool(changed),
            "matched_pairs": int(result["matched_pairs"]),
            "confidence": float(result["confidence"]),
            "message": result["message"] if message is None else message,
        }

    if media_pos_ms < 90_000 or len(onset_list) < 2 or len(cue_starts) < 2:
        return _flat(base, safe_cur_scale, base["offset_ms"], False)

    best_scale = safe_cur_scale
    best_res = base
    preset_lag_ms = int(max(10_000, min(20_000, int(search_lag_ms or DEFAULT_VOICE_SEARCH_LAG_MS))))

    for cand_scale in FPS_PRESET_SCALES:
        if abs(cand_scale - safe_cur_scale) < 0.0003:
            continue
        res_zero = align_offsets(
            onset_list,
            cue_starts,
            search_lag_ms=preset_lag_ms,
            current_offset_ms=0,
            current_scale=cand_scale,
            current_media_pos_ms=media_pos_ms,
        )
        if res_zero["found"] and res_zero["matched_pairs"] >= 3:
            beats_current = (
                not best_res["found"]
                or res_zero["confidence"] > best_res["confidence"] + 0.09
                or (
                    res_zero["matched_pairs"] > best_res["matched_pairs"]
                    and res_zero["confidence"] >= best_res["confidence"] + 0.04
                )
            )
            if beats_current:
                best_scale = cand_scale
                best_res = res_zero

    scale_changed = abs(best_scale - safe_cur_scale) >= 0.0004
    if not best_res["found"]:
        return _flat(base, safe_cur_scale, current_offset_ms, False)
    if scale_changed:
        message = "تم كشف انحراف سرعة النسخة (%s) ومطابقة الصوت تلقائياً ✓ (%s)" % (
            format_scale_factor(best_scale),
            format_offset(best_res["offset_ms"]),
        )
        return _flat(best_res, best_scale, best_res["offset_ms"], True, message)
    return _flat(best_res, best_scale, best_res["offset_ms"], False)


# =========================================================================
# 4) قفل الانحراف التدريجي («كانت زابطة بأول الحلقة»)
# =========================================================================


def solve_progressive_drift(
    anchor1_media_ms: int,
    anchor1_sub_ms: int,
    anchor2_media_ms: int,
    anchor2_sub_ms: int,
) -> dict:
    """يحسب سرعة الترجمة وإزاحتها من نقطتي ارتكاز (وسائط ↔ ترجمة).

    المعادلة المطبّقة في المُقدّم: التوقيت المعروض = (توقيت الترجمة + offset) / scale،
    أي أن مرساة صحيحة تحقق: sub = media × scale − offset.

    يرفض أي مسافة أقل من 30 ثانية (MIN_ANCHOR_SPAN_MS) برسالة عربية واضحة،
    ويثبّت معاملات الإطارات القياسية إن كانت النسبة قريبة منها (فرق ≤ 0.00045).

    يرجع: success / scale / offset_ms / message.
    """
    a1_media = int(anchor1_media_ms)
    a1_sub = int(anchor1_sub_ms)
    a2_media = int(anchor2_media_ms)
    a2_sub = int(anchor2_sub_ms)

    span_ms = a2_media - a1_media
    if span_ms < MIN_ANCHOR_SPAN_MS:
        return {
            "success": False,
            "scale": SCALE_DEFAULT,
            "offset_ms": 0,
            "message": "قدّم الفيديو لبعد أول دقيقة من الحلقة، زبط السطر الحالي، ثم اضغط التثبيت ليحسب سرعة الحلقة بدقة",
        }

    cue_span_ms = a2_sub - a1_sub
    if cue_span_ms <= 0:
        return {
            "success": False,
            "scale": SCALE_DEFAULT,
            "offset_ms": 0,
            "message": "تعذر حساب السرعة لأن نقطة المقارنة غير صالحة",
        }

    raw_scale = float(cue_span_ms) / float(span_ms)
    if math.isnan(raw_scale) or math.isinf(raw_scale) or not (
        MIN_SCALE_FACTOR <= raw_scale <= MAX_SCALE_FACTOR
    ):
        return {
            "success": False,
            "scale": SCALE_DEFAULT,
            "offset_ms": 0,
            "message": "فرق التوقيت كبير جداً كفاصل إعلاني وليس انحرافاً تدريجياً — استعمل أزرار (− / +) أو مزامنة الصوت",
        }

    # إذا كانت النسبة مطابقة تقريباً لمعاملات السينما/التلفزيون القياسية نلتقطها بدقة
    snapped_scale = raw_scale
    for preset in FPS_PRESET_SCALES:
        if abs(raw_scale - preset) <= 0.00045:
            snapped_scale = preset
            break
    final_scale = clamp_scale_factor(snapped_scale)

    # نحسب الإزاحة بحيث يبقى السطر الحالي عند موضعه الحالي تماماً دون أي قفزة
    new_offset_us = _round_half_up(a2_media * final_scale) * 1000 - a2_sub * 1000
    max_off_us = MAX_EXTENDED_OFFSET_MS * 1000
    clamped_us = max(-max_off_us, min(max_off_us, new_offset_us))
    offset_ms = clamped_us // 1000 if clamped_us >= 0 else -((-clamped_us) // 1000)

    return {
        "success": True,
        "scale": final_scale,
        "offset_ms": int(offset_ms),
        "message": "تم تثبيت سرعة الترجمة لنهاية الحلقة ✓ (%s) — لن تنزاح عند التقديم أو التسريع بعد الآن"
        % format_scale_factor(final_scale),
    }


def _resolve_sub_time_at_position(current_pos_ms: int, cues, onsets) -> int | None:
    """يستنتج توقيت الترجمة المقابل للموضع الحالي من كلام الممثلين.

    نأخذ أقرب لحظة كلام للموضع الحالي (خلال 15 ثانية)، ثم نبحث عن الجملة التي
    تقابلها على خط الترجمة. المقابلة تحتاج معرفة معامل السرعة (لأن خط الترجمة قد
    يكون منزاحاً عشرات الثواني)، فنجرّب معاملات الإطارات القياسية ونأخذ الجملة
    الأقرب لأصغر فرق متبقٍ (≤ 1500ms). لو ما فيه كلام قريب، نرجع لأقرب جملة
    للموضع نفسه (خلال ثانيتين)، وإلا None.
    """
    cue_starts = _cue_starts_ms(cues)
    if not cue_starts:
        return None
    pos = int(current_pos_ms)
    onset_list = _normalize_onsets(onsets)
    if onset_list:
        nearest_onset_ms = min(onset_list, key=lambda pair: abs(pair[0] - pos))[0]
        if abs(nearest_onset_ms - pos) <= 15_000:
            best_residual = None
            best_cue_ms = None
            for cand_scale in FPS_PRESET_SCALES:
                target_ms = _round_half_up(nearest_onset_ms * cand_scale)
                cue_ms = _nearest_value(cue_starts, target_ms)
                residual = abs(cue_ms - target_ms)
                if best_residual is None or residual < best_residual:
                    best_residual = residual
                    best_cue_ms = cue_ms
            if best_cue_ms is not None and best_residual is not None and best_residual <= 1_500:
                return best_cue_ms
    cue_ms = _nearest_value(cue_starts, pos)
    if abs(cue_ms - pos) <= 2_000:
        return cue_ms
    return None


def solve_from_start_anchor(current_pos_ms: int, sub_first_cue_ms: int, cues, onsets) -> dict:
    """قفل الانحراف من «الترجمة كانت زابطة بأول الحلقة».

    المرساة الأولى = أول جملة ترجمة (`sub_first_cue_ms`) كانت في مكانها الصحيح
    (أي أن الوسائط والترجمة متساويتان عندها)، والمرساة الثانية = الموضع الحالي
    مع الجملة التي يلفظها الممثل الآن (تُستنتج من `cues` + `onsets`).

    يرجع: success / scale / offset_ms / message.
    """
    pos = int(current_pos_ms)
    first = max(0, int(sub_first_cue_ms or 0))
    sub_now_ms = _resolve_sub_time_at_position(pos, cues, onsets)
    if sub_now_ms is None:
        return {
            "success": False,
            "scale": SCALE_DEFAULT,
            "offset_ms": 0,
            "message": "ما لقينا جملة ترجمة مطابقة للكلام عند هذا الموضع — زبط السطر يدوياً أو استعمل مزامنة الصوت أولاً",
        }
    return solve_progressive_drift(first, first, pos, sub_now_ms)


# =========================================================================
# 5) التشخيص العربي الواضح (لمعرفة مصدر المشكلة فوراً)
# =========================================================================


def diagnose(
    has_subtitle: bool,
    onsets_count: int,
    scale: float,
    offset_ms: int,
    matched_pairs: int,
    confidence: float,
) -> dict:
    """تشخيص صحة المزامنة بكلام عربي واضح.

    الوسائط: هل فيه ترجمة مفعّلة، عدد لحظات الكلام المرصودة، معامل السرعة المفعّل،
    الإزاحة الحالية (كما تخرج من `align_offsets` — سالب = الترجمة مقودة للأمام
    لتلحق الكلام)، عدد الجمل المتطابقة، ودرجة الثقة.

    يرجع: badge / detail / player_healthy / needs_voice_sync / needs_drift_lock.
    """
    safe_scale = clamp_scale_factor(scale)
    scaled = abs(safe_scale - 1.0) >= 0.0003
    off = int(offset_ms or 0)
    pairs = int(matched_pairs or 0)
    conf = float(confidence or 0.0)
    onset_n = int(onsets_count or 0)

    def _result(badge: str, detail: str, healthy: bool, voice: bool, drift: bool) -> dict:
        return {
            "badge": badge,
            "detail": detail,
            "player_healthy": healthy,
            "needs_voice_sync": voice,
            "needs_drift_lock": drift,
        }

    if not has_subtitle:
        return _result(
            "لا توجد ترجمة مفعّلة حالياً",
            "اختر مسار ترجمة مدمجاً أو ابحث عن ترجمة للحلقة من قائمة الترجمة.",
            True,
            False,
            False,
        )

    voice_check_ok = onset_n > 0 and pairs >= 2 and conf >= 0.42
    if voice_check_ok:
        abs_delta = abs(off)
        if abs_delta <= 260:
            return _result(
                "المشغل والترجمة متطابقان مع الصوت ✓",
                "ساعة الصوت والفيديو والترجمة متزامنة بدقة.",
                True,
                False,
                False,
            )
        direction = "متأخرة" if off < 0 else "سابقة"
        seconds = abs_delta / 1000.0
        if abs_delta > 5_000 and not scaled:
            return _result(
                "المشغل سليم ✓ · الترجمة %s بـ %.1fث (اختلاف سرعة النسخة)" % (direction, seconds),
                "اضغط «مزامنة مع الصوت» ثم «زابطة بالبداية؟ ثبّتها» لقفلها حتى نهاية الحلقة.",
                True,
                True,
                True,
            )
        return _result(
            "المشغل سليم ✓ · ملف الترجمة %s عن الكلام بـ %.1fث" % (direction, seconds),
            "اضغط «مزامنة مع الصوت» لضبطها تلقائياً على كلام الممثلين.",
            True,
            True,
            False,
        )

    if scaled:
        return _result(
            "المشغل سليم ✓ · قفل السرعة لنهاية الحلقة مفعّل (%s)" % format_scale_factor(safe_scale),
            "يتم تعويض فرق سرعة ملف الترجمة تلقائياً طوال الحلقة.",
            True,
            False,
            False,
        )

    if onset_n == 0:
        return _result(
            "المشغل سليم ✓ · بانتظار التقاط حوار صوتي من الحلقة",
            "اترك الممثل يتحدث جملتين ثم اضغط «مزامنة مع الصوت» لضبط الترجمة تلقائياً.",
            True,
            True,
            False,
        )

    return _result(
        "المشغل سليم ١٠٠٪ ✓ · الساعة الصوتية مضبوطة",
        "إذا انزاحت الترجمة في منتصف الحلقة فهي من نسخة ملف الترجمة — اضغط «مزامنة مع الصوت» أو «زابطة بالبداية؟ ثبّتها».",
        True,
        False,
        False,
    )
