"""طبقة ffmpeg الخاصة بأدوات الترجمة: فك ترميز الصوت إلى PCM، كشف بدايات الكلام،
ودمج ملف ترجمة خارجي داخل MKV/MP4/TS دون إعادة ترميز الفيديو أو الصوت.

كل عمليات ffmpeg هنا محدودة زمنياً ولا تترك أنبوباً معلّقاً بلا نهاية، ولا تُطبَع
أي بيانات على stdout؛ الأخطاء تعود داخل بنية النتيجة أو كقيمة صفرية.

الوحدة لا تحتفظ بأي حالة عامة، والاعتماد على ``myplyr_subtitle_sync`` يتم عند
النداء فقط (import كسول) حتى تعمل هذه الوحدة قبل وجود رفيقتها.
"""
from __future__ import annotations

import importlib
import os
from pathlib import Path
import queue
import re
import subprocess
import threading
import time

__all__ = [
    "probe_duration_ms",
    "extract_pcm_chunks",
    "detect_speech_onsets",
    "find_subtitle_file",
    "apply_sync_to_srt",
    "merge_subtitle_lossless",
    "is_mux_supported_container",
    "subtitle_tracks",
]

_SAMPLE_WIDTH = 2
_PROBE_TIMEOUT_S = 30.0
_MUX_TIMEOUT_S = 1800.0
_STALL_TIMEOUT_S = 60.0
_ERROR_LIMIT = 400
_SYNC_MODULE = "myplyr_subtitle_sync"
_SUBTITLE_EXTS = (".srt", ".ass", ".vtt")
_MUX_CONTAINERS = (".mp4", ".m4v", ".mkv", ".webm", ".ts", ".mov")

_DURATION_RE = re.compile(r"Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)")
_STREAM_RE = re.compile(
    r"^\s*Stream\s+#(\d+):(\d+)(?:\[[^\]]*\])?(?:\(([^)]*)\))?\s*:\s*Subtitle\s*:\s*(.*)$",
    re.IGNORECASE,
)
_TITLE_RE = re.compile(r"^\s*title\s*:\s*(.+)$", re.IGNORECASE)


def _creation_flags() -> int:
    """أعلام إنشاء العملية: نمنع ظهور نافذة وحدة التحكم على ويندوز فقط."""
    return getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0


def _decode(data) -> str:
    """تحويل خرج ffmpeg إلى نص UTF-8 بديل عن البايتات، مع تحمّل أي نوع."""
    if not data:
        return ""
    if isinstance(data, bytes):
        return data.decode("utf-8", "replace")
    return str(data)


def _run_bounded(argv, timeout_s):
    """تشغيل ffmpeg بزمن أقصى ثابت، وإرجاع (returncode, stderr) بلا استثناءات."""
    try:
        proc = subprocess.run(
            argv,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            timeout=timeout_s,
            creationflags=_creation_flags(),
        )
    except subprocess.TimeoutExpired:
        return None, "انتهت المهلة الزمنية أثناء تشغيل ffmpeg"
    except (OSError, ValueError) as exc:
        return None, str(exc)
    return getattr(proc, "returncode", None), _decode(getattr(proc, "stderr", b""))


def _fmt_seconds(value: float) -> str:
    """صياغة زمن بالثواني بدقة أجزاء الألف لتمريره إلى ffmpeg."""
    return "%.3f" % max(0.0, float(value))


def probe_duration_ms(media_path, ffmpeg_exe) -> int:
    """قراءة مدة الوسائط بالمللي ثانية من خرج ffmpeg.

    ffprobe غير متاح في التطبيق، لذا نقرأ سطر ``Duration:`` من stderr الخاص بـ
    ``ffmpeg -i``. الملف التالف أو الغائب أو ``Duration: N/A`` يعيد 0 ولا يرفع
    أي استثناء.
    """
    argv = [
        str(ffmpeg_exe),
        "-nostdin",
        "-hide_banner",
        "-i",
        str(media_path),
    ]
    _code, stderr = _run_bounded(argv, _PROBE_TIMEOUT_S)
    return _parse_duration_ms(stderr)


def _parse_duration_ms(stderr_text: str) -> int:
    """استخراج أول مدة صالحة من خرج ffmpeg وإرجاعها بالمللي ثانية أو 0."""
    if not stderr_text:
        return 0
    match = _DURATION_RE.search(stderr_text)
    if not match:
        return 0
    try:
        hours = int(match.group(1))
        minutes = int(match.group(2))
        seconds = float(match.group(3))
    except (TypeError, ValueError):
        return 0
    total = hours * 3600 + minutes * 60 + seconds
    if total <= 0:
        return 0
    return int(round(total * 1000.0))


def extract_pcm_chunks(
    media_path,
    ffmpeg_exe,
    start_ms=0,
    duration_ms=None,
    sample_rate=16000,
    chunk_seconds=30,
):
    """توليد مقاطع PCM أحادية 16-بت من المسار الصوتي الأول في الوسائط.

    تُنتج الدالة أزواج ``(base_media_ms, pcm_bytes)``: الأساس هو زمن الوسائط
    بالمللي ثانية لأول عيّنة في المقطع، حتى يبقى الفيلم الطويل متدفقاً ولا
    يُحمَّل كاملاً في الذاكرة. تتوقف عند نهاية الخرج أو عند تعليق الأنبوب.
    """
    rate = max(1000, int(sample_rate or 16000))
    chunk_seconds = max(1, int(chunk_seconds or 30))
    start_ms = max(0, int(start_ms or 0))

    argv = [
        str(ffmpeg_exe),
        "-nostdin",
        "-hide_banner",
        "-loglevel",
        "error",
        "-ss",
        _fmt_seconds(start_ms / 1000.0),
    ]
    if duration_ms is not None and int(duration_ms) > 0:
        argv += ["-t", _fmt_seconds(int(duration_ms) / 1000.0)]
    argv += [
        "-i",
        str(media_path),
        "-map",
        "0:a:0?",
        "-vn",
        "-ac",
        "1",
        "-ar",
        str(rate),
        "-f",
        "s16le",
        "-",
    ]

    chunk_bytes = rate * chunk_seconds * _SAMPLE_WIDTH
    try:
        proc = subprocess.Popen(
            argv,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            creationflags=_creation_flags(),
        )
    except (OSError, ValueError):
        return

    out_stream = getattr(proc, "stdout", None)
    err_stream = getattr(proc, "stderr", None)
    if out_stream is None:
        _reap(proc)
        return

    _drain_quietly(err_stream)
    pending = queue.Queue(maxsize=8)
    _EOF = object()

    def _pump():
        """قراءة الأنبوب في خيط مستقل حتى لا يعلّق المنتج على قارئ بطيء."""
        try:
            while True:
                data = out_stream.read(chunk_bytes)
                if not data:
                    break
                pending.put(data)
        except (OSError, ValueError):
            pass
        finally:
            try:
                pending.put(_EOF)
            except (OSError, ValueError):
                pass

    worker = threading.Thread(target=_pump, name="myplyr-pcm-pump", daemon=True)
    worker.start()

    frames_read = 0
    try:
        while True:
            try:
                item = pending.get(timeout=_STALL_TIMEOUT_S)
            except queue.Empty:
                break
            if item is _EOF:
                break
            if not isinstance(item, (bytes, bytearray)):
                break
            data = bytes(item)
            usable = len(data) - (len(data) % _SAMPLE_WIDTH)
            if usable <= 0:
                continue
            base_media_ms = int(round(start_ms + (frames_read * 1000.0) / rate))
            yield base_media_ms, data[:usable]
            frames_read += usable // _SAMPLE_WIDTH
    finally:
        _reap(proc)
        try:
            out_stream.close()
        except (OSError, ValueError):
            pass


def _drain_quietly(stream) -> None:
    """تفريغ stderr في الخلفية حتى لا يمتلئ الأنبوب ويوقف ffmpeg."""
    if stream is None:
        return

    def _worker():
        try:
            while stream.read(4096):
                pass
        except (OSError, ValueError):
            pass

    threading.Thread(target=_worker, name="myplyr-stderr-drain", daemon=True).start()


def _reap(proc) -> None:
    """إنهاء العملية بشكل مؤدب ثم قسرياً، مع انتظار محدود الزمن دائماً."""
    if proc is None:
        return
    try:
        if proc.poll() is None:
            proc.terminate()
    except (OSError, ValueError):
        pass
    try:
        proc.wait(timeout=5)
    except (OSError, ValueError, subprocess.TimeoutExpired):
        try:
            proc.kill()
            proc.wait(timeout=5)
        except (OSError, ValueError, subprocess.TimeoutExpired):
            pass


def _load_sync_module(attempts=5, delay_s=0.2):
    """استيراد وحدة الترجمة الزمنية الرفيقة عند النداء فقط، مع إعادة محاولة قصيرة."""
    last_error = None
    for attempt in range(max(1, int(attempts))):
        try:
            return importlib.import_module(_SYNC_MODULE)
        except ImportError as exc:  # لم تُكتب الوحدة الرفيقة بعد
            last_error = exc
            if attempt + 1 < attempts:
                time.sleep(delay_s)
    raise ImportError(
        "الوحدة %r غير متاحة؛ لا يمكن مزامنة الترجمة بدونها: %s" % (_SYNC_MODULE, last_error)
    )


def detect_speech_onsets(media_path, ffmpeg_exe, max_seconds=None, progress=None, sample_rate=16000):
    """كشف بدايات الكلام في الوسائط وإرجاع قائمة ``(media_ms, strength)``.

    يُغذّى ``SpeechOnsetDetector`` بمقاطع PCM متدفقة بتردد 16000 هرتز أحادي،
    و``progress`` نداء اختياري يُستدعى بـ ``(current_ms, total_ms)`` لتحديث الواجهة.
    """
    rate = max(1000, int(sample_rate or 16000))
    sync = _load_sync_module()
    detector = _new_detector(sync, rate)

    limit_ms = None
    if max_seconds is not None and float(max_seconds) > 0:
        limit_ms = int(float(max_seconds) * 1000)
    total_ms = probe_duration_ms(media_path, ffmpeg_exe)
    if limit_ms is not None:
        total_ms = min(total_ms, limit_ms) if total_ms > 0 else limit_ms

    for base_media_ms, pcm in extract_pcm_chunks(
        media_path,
        ffmpeg_exe,
        start_ms=0,
        duration_ms=limit_ms,
        sample_rate=rate,
    ):
        try:
            detector.feed(pcm, base_media_ms)
        except (TypeError, ValueError):
            continue
        if callable(progress) and total_ms > 0:
            current_ms = base_media_ms + int((len(pcm) // _SAMPLE_WIDTH) * 1000 / rate)
            try:
                progress(min(current_ms, total_ms), total_ms)
            except Exception:  # نداء واجهة المستخدم لا يُسقط الكشف
                pass

    raw = detector.onsets() or []
    onsets = []
    for item in raw:
        try:
            media_ms, strength = item
        except (TypeError, ValueError):
            continue
        onsets.append((int(media_ms), float(strength)))
    onsets.sort(key=lambda pair: pair[0])
    return onsets


def _new_detector(sync, sample_rate):
    """بناء كاشف بدايات الكلام بالوسائط الموثقة، مع بديل إن اختلف التوقيع."""
    factory = getattr(sync, "SpeechOnsetDetector", None)
    if factory is None:
        raise ImportError("الوحدة %r لا توفّر SpeechOnsetDetector" % _SYNC_MODULE)
    try:
        return factory(sample_rate=sample_rate, channels=1, sample_width=_SAMPLE_WIDTH)
    except TypeError:
        return factory()


def find_subtitle_file(video_path):
    """إيجاد ملف ترجمة بنفس اسم الفيديو بامتداد srt/ass/vtt أو None."""
    if not video_path:
        return None
    path = Path(str(video_path))
    base = path.parent / path.stem
    for ext in _SUBTITLE_EXTS:
        for candidate in (str(base) + ext, str(base) + ext.upper()):
            if os.path.isfile(candidate):
                return candidate
    return None


def apply_sync_to_srt(text: str, shift_ms: int, scale: float = 1.0) -> str:
    """إزاحة/تمديد أزمنة ملف SRT مع تفويض التحليل والكتابة للوحدة الرفيقة.

    التوقيت الناتج = (التوقيت الأصلي × scale) + shift_ms، وأي سالب يُقصّ إلى صفر.
    """
    sync = _load_sync_module()
    parser = getattr(sync, "parse_srt", None)
    renderer = getattr(sync, "render_srt", None)
    if parser is None or renderer is None:
        raise ImportError("الوحدة %r لا توفّر parse_srt/render_srt" % _SYNC_MODULE)

    cues = parser(text) or []
    shift = int(shift_ms or 0)
    factor = float(scale if scale is not None else 1.0)
    if factor <= 0 or factor != factor:
        factor = 1.0
    try:
        # الوحدة الرفيقة تطبّق التحجيم ثم الإزاحة داخلياً بقواعد تقريبها المعتمدة
        return renderer(cues, shift_ms=shift, scale=factor)
    except TypeError:
        # نسخة أقدم من الوحدة الرفيقة لا تقبل التحجيم/الإزاحة: نعدّل الجمل بأنفسنا
        cues = _shift_cues(cues, shift, factor)
        return renderer(cues)


def _shift_cues(cues, shift_ms, factor):
    """تعديل أزمنة الجمل في مكانها عندما لا يقبل المُقدِّم معاملات التحجيم."""
    for position, cue in enumerate(cues):
        start_ms, end_ms = _cue_times(cue)
        if start_ms is None or end_ms is None:
            continue
        new_start = max(0, int(round(start_ms * factor)) + shift_ms)
        new_end = max(new_start, int(round(end_ms * factor)) + shift_ms)
        if _set_cue_times(cue, new_start, new_end):
            continue
        if isinstance(cue, tuple) and len(cue) >= 2:
            cues[position] = (new_start, new_end) + tuple(cue[2:])
    return cues


def _cue_times(cue):
    """قراءة (البداية, النهاية) بالمللي ثانية من أي شكل لبنية الترجمة."""
    if isinstance(cue, dict):
        start = cue.get("start_ms", cue.get("start"))
        end = cue.get("end_ms", cue.get("end"))
        return start, end
    for start_name, end_name in (("start_ms", "end_ms"), ("start", "end"), ("start_time", "end_time")):
        if hasattr(cue, start_name) and hasattr(cue, end_name):
            return getattr(cue, start_name), getattr(cue, end_name)
    if isinstance(cue, (list, tuple)) and len(cue) >= 2:
        return cue[0], cue[1]
    return None, None


def _set_cue_times(cue, start_ms, end_ms) -> bool:
    """كتابة الأزمنة الجديدة داخل بنية الترجمة كما قُرئت؛ False إن كانت غير قابلة للتعديل."""
    if isinstance(cue, dict):
        for names, value in ((("start_ms", "start"), start_ms), (("end_ms", "end"), end_ms)):
            for name in names:
                if name in cue:
                    cue[name] = value
                    break
        return True
    if isinstance(cue, list):
        if len(cue) >= 2:
            cue[0] = start_ms
            cue[1] = end_ms
        return True
    if isinstance(cue, tuple):
        return False
    applied = False
    for names, value in (
        (("start_ms", "start", "start_time"), start_ms),
        (("end_ms", "end", "end_time"), end_ms),
    ):
        for name in names:
            if hasattr(cue, name):
                try:
                    setattr(cue, name, value)
                    applied = True
                except (AttributeError, TypeError):
                    pass
                break
    return applied


def is_mux_supported_container(path) -> bool:
    """هل يمكن وضع مسار ترجمة داخل هذه الحاوية؟ (امتداد غير حسّاس لحالة الأحرف)"""
    if not path:
        return False
    name = str(path).strip().lower()
    if name.endswith("/") or name.endswith("\\"):
        return False
    return any(name.endswith(ext) for ext in _MUX_CONTAINERS)


def _container_ext(path) -> str:
    """امتداد الحاوية بأحرف صغيرة، أو نص فارغ عند غيابه."""
    if not path:
        return ""
    suffix = Path(str(path)).suffix
    return suffix.lower()


def _subtitle_codec_for(path, fallback="") -> str:
    """اختيار ترميز مسار الترجمة بحسب الحاوية الهدف.

    mp4/m4v/mov تستخدم ``mov_text``، وmkv/ts تستخدم ``srt``، وwebm لا تقبل إلا
    ``webvtt``؛ أي حاوية أخرى تتبع ترميز المصدر أو ``srt``.
    """
    ext = _container_ext(path) or fallback
    if ext in (".mp4", ".m4v", ".mov"):
        return "mov_text"
    if ext == ".webm":
        return "webvtt"
    if ext in (".mkv", ".ts"):
        return "srt"
    return "srt"


def merge_subtitle_lossless(video_path, subtitle_path, out_path, ffmpeg_exe, language="ara", keep_existing_subs=False) -> dict:
    """دمج ملف ترجمة خارجي داخل حاوية جديدة بنسخ الفيديو والصوت دون إعادة ترميز.

    يعيد قاموساً بمفاتيح ``ok`` و``out_path`` و``error`` و``cmd``؛ عند فشل ffmpeg
    يُحذف الملف الناقص ويُعاد نص الخطأ الحقيقي (محدود الزمن ومحدود الطول).
    """
    cmd = _build_mux_command(video_path, subtitle_path, out_path, ffmpeg_exe, language,
                             keep_existing_subs=keep_existing_subs)
    result = {"ok": False, "out_path": str(out_path), "error": "", "cmd": list(cmd)}

    try:
        proc = subprocess.run(
            cmd,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            timeout=_MUX_TIMEOUT_S,
            creationflags=_creation_flags(),
        )
    except subprocess.TimeoutExpired:
        _remove_partial(out_path)
        result["error"] = "انتهت المهلة الزمنية أثناء دمج الترجمة"
        return result
    except (OSError, ValueError) as exc:
        _remove_partial(out_path)
        result["error"] = str(exc)[:_ERROR_LIMIT]
        return result

    returncode = getattr(proc, "returncode", None)
    stderr = _decode(getattr(proc, "stderr", b"")).strip()
    if returncode != 0:
        _remove_partial(out_path)
        result["error"] = (stderr or ("فشل ffmpeg برمز خروج %s" % returncode))[-_ERROR_LIMIT:]
        return result

    if not os.path.isfile(str(out_path)) or os.path.getsize(str(out_path)) <= 0:
        _remove_partial(out_path)
        result["error"] = (stderr or "لم يُنتج ffmpeg ملفاً صالحاً")[-_ERROR_LIMIT:]
        return result

    result["ok"] = True
    return result


def _remove_partial(path) -> None:
    """حذف الملف الناقص بعد فشل الدمج بصمت تام."""
    try:
        if path and os.path.isfile(str(path)):
            os.remove(str(path))
    except OSError:
        pass


def _build_mux_command(video_path, subtitle_path, out_path, ffmpeg_exe, language="ara", keep_existing_subs=False):
    """بناء أمر ffmpeg للدمج: نسخ الفيديو والصوت وإدخال الترجمة كمسار أول."""
    target = _container_ext(out_path)
    codec = _subtitle_codec_for(out_path, _container_ext(video_path))
    preserve_mkv_subs = bool(keep_existing_subs) and target == ".mkv"
    cmd = [
        str(ffmpeg_exe),
        "-y",
        "-nostdin",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        str(video_path),
        "-f",
        "srt",
        "-i",
        str(subtitle_path),
        "-map",
        "0:v:0",
        "-map",
        "0:a?",
        "-map",
        "1:0",
    ]
    if preserve_mkv_subs:
        cmd += ["-map", "0:s?"]
    cmd += [
        "-c:v",
        "copy",
        "-c:a",
        "copy",
    ]
    if target in (".mp4", ".m4v", ".mov") and _container_ext(video_path) == ".ts":
        # نقل صوت AAC من TS إلى MP4 يحتاج إزالة رؤوس ADTS
        cmd += ["-bsf:a", "aac_adtstoasc"]
    if preserve_mkv_subs:
        cmd += ["-c:s", "copy", "-c:s:0", codec, "-disposition:s", "0", "-disposition:s:0", "default",
                "-metadata:s:s:0", "language=%s" % (language or "ara")]
    else:
        cmd += ["-c:s", codec, "-metadata:s:s:0", "language=%s" % (language or "ara")]
    if target in (".mp4", ".m4v", ".mov"):
        cmd += ["-movflags", "+faststart"]
    cmd.append(str(out_path))
    return cmd


def subtitle_tracks(media_path, ffmpeg_exe) -> list:
    """قراءة مسارات الترجمة المدمجة من خرج ffmpeg كقائمة قواميس.

    كل عنصر: ``{index, language, title, codec}``، والقراءة أفضل جهد ممكن ولا
    ترفع استثناءات أبداً.
    """
    argv = [
        str(ffmpeg_exe),
        "-nostdin",
        "-hide_banner",
        "-i",
        str(media_path),
    ]
    _code, stderr = _run_bounded(argv, _PROBE_TIMEOUT_S)
    return _parse_subtitle_tracks(stderr)


def _parse_subtitle_tracks(stderr_text: str) -> list:
    """تحليل أسطر ``Stream #..: Subtitle:`` مع عنوان كل مسار إن وُجد."""
    if not stderr_text:
        return []
    lines = stderr_text.splitlines()
    tracks = []
    for position, line in enumerate(lines):
        match = _STREAM_RE.match(line)
        if not match:
            continue
        index = int(match.group(2))
        language = (match.group(3) or "").strip()
        detail = (match.group(4) or "").strip()
        codec = detail.split()[0] if detail else ""
        if codec.startswith("("):
            codec = ""
        title = ""
        for follow in lines[position + 1:position + 6]:
            if follow.lstrip().startswith("Stream #"):
                break
            title_match = _TITLE_RE.match(follow)
            if title_match:
                title = title_match.group(1).strip()
                break
        tracks.append({"index": index, "language": language, "title": title, "codec": codec})
    return tracks
