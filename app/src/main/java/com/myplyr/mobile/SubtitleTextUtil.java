package com.myplyr.mobile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v7.18.0 — أداة قراءة وتحويل ملفات الترجمة.
 *
 * <p>سبب الإنشاء: كان المشغل (و{@link AutoSubtitleController}) يفترض دائماً ترميز UTF-8،
 * فنسبة كبيرة من ملفات .srt العربية من OpenSubtitles مرمّزة بـ Windows-1256 فتظهر رموزاً
 * غير مقروءة. وكانت ملفات .ass/.ssa تُمرَّر على محوّل SRT بدل إرسالها بـ text/x-ssa.
 *
 * <p>الاكتشاف: BOM (UTF-8/UTF-16LE/UTF-16BE) ← ثم UTF-8 صارم (REPORT على أي بايت غير صالح)
 * ← ثم Windows-1256 إذا ظهرت حروف عربية ← وإلا ISO-8859-1.
 */
public final class SubtitleTextUtil {

    private static final Pattern TIME_LINE = Pattern.compile(
            "(\\d{1,2}:)?(\\d{1,2}:\\d{2})([.,])(\\d{1,3})");

    private static final String TS_PART =
            "(?:\\d{1,3}:\\d{1,2}:\\d{1,2}(?:\\s*[.,:]\\s*\\d{1,4})?|\\d{1,2}:\\d{2}(?:\\s*[.,]\\s*\\d{1,4})?)";

    private static final Pattern CUE_TIMING_LINE = Pattern.compile(
            "^\\s*(" + TS_PART + ")\\s*-{1,3}>\\s*(" + TS_PART + ")([^\\n]*)$");

    private static final Pattern SRT_COORD_SETTING = Pattern.compile(
            "(?i)(?:^|\\s)[XY][12]:-?\\d+(?=\\s|$)");

    private static final Pattern NUMERIC_CUE_ID = Pattern.compile("^\\s*\\d+\\s*$");

    private static final Charset CP1256 = safeCharset("windows-1256", StandardCharsets.ISO_8859_1);
    private static final Charset UTF_16LE = StandardCharsets.UTF_16LE;
    private static final Charset UTF_16BE = StandardCharsets.UTF_16BE;

    private SubtitleTextUtil() {
    }

    private static Charset safeCharset(String name, Charset fallback) {
        try {
            return Charset.forName(name);
        } catch (Exception e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ قراءة

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(1024, in.available()));
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** يقرأ ملف ترجمة نصياً مع كشف الترميز. */
    public static String readFile(File file) throws IOException {
        if (file == null || !file.exists()) return "";
        try (InputStream in = new FileInputStream(file)) {
            return decode(readAll(in));
        }
    }

    /**
     * يفكّ ترميز ملف الترجمة. يعيد نصاً بلا BOM.
     */
    public static String decode(byte[] raw) {
        if (raw == null || raw.length == 0) return "";
        // 1) BOM
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF) {
            return new String(raw, 3, raw.length - 3, StandardCharsets.UTF_8);
        }
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE) {
            return new String(raw, 2, raw.length - 2, UTF_16LE);
        }
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
            return new String(raw, 2, raw.length - 2, UTF_16BE);
        }
        // 2) UTF-8 صارم
        String utf8 = strictDecode(raw, StandardCharsets.UTF_8);
        if (utf8 != null && !utf8.contains("\uFFFD")) return stripBom(utf8);
        // 3) Windows-1256 (الشائع لملفات العربية)
        String cp = new String(raw, CP1256);
        if (countArabic(cp) > 0) return stripBom(cp);
        // 4) رجوع أخير: نفس ملف الـ1200 أو Latin-1
        if (cp != null) return stripBom(cp);
        return stripBom(new String(raw, StandardCharsets.ISO_8859_1));
    }

    private static String strictDecode(byte[] raw, Charset cs) {
        try {
            return cs.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static int countArabic(String s) {
        if (s == null) return 0;
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x0600 && c <= 0x06FF) || (c >= 0x0750 && c <= 0x077F)) n++;
        }
        return n;
    }

    private static String stripBom(String s) {
        if (s == null) return "";
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    /**
     * يزيل المحارف غير المرئية (BOM / علامات اتجاه Unicode / مسافات صفرية العرض)
     * عند فحص وتطبيع أسطر التوقيت أو أرقام المقاطع فقط — من دون المساس بنص الحوار إطلاقاً.
     */
    private static String stripControlChars(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean invisible = c == '\uFEFF'
                    || (c >= '\u200B' && c <= '\u200F')
                    || (c >= '\u202A' && c <= '\u202E')
                    || (c >= '\u2066' && c <= '\u2069');
            boolean nbsp = c == '\u00A0';
            if (invisible || nbsp) {
                if (sb == null) {
                    sb = new StringBuilder(s.length());
                    sb.append(s, 0, i);
                }
                if (nbsp) {
                    sb.append(' ');
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : s;
    }

    private static String sanitizeCueSettings(String rawTail) {
        if (rawTail == null || rawTail.isEmpty()) return "";
        String cleaned = stripControlChars(rawTail);
        cleaned = SRT_COORD_SETTING.matcher(cleaned).replaceAll(" ");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        return cleaned.isEmpty() ? "" : (" " + cleaned);
    }

    // ------------------------------------------------------------------ نوع الملف

    public static boolean isAssName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".ass") || n.endsWith(".ssa");
    }

    /** يكشف محتوى ASS/SSA نصياً حتى لو كان اسم الملف لا يحمل اللاحقة .ass/.ssa. */
    public static boolean isAssContent(String text) {
        if (text == null || text.isEmpty()) return false;
        String clean = stripBom(text);
        int limit = Math.min(clean.length(), 4096);
        String head = clean.substring(0, limit).toLowerCase(Locale.ROOT);
        return head.contains("[script info]")
                && (head.contains("[v4+ styles]") || head.contains("[v4 styles]") || clean.toLowerCase(Locale.ROOT).contains("\ndialogue:"));
    }

    public static boolean isVttName(String name) {
        if (name == null) return false;
        return name.toLowerCase(Locale.ROOT).endsWith(".vtt");
    }

    // ------------------------------------------------------------------ تحويل

    /**
     * يحوّل نص SRT/VTT إلى WebVTT صالح، مع إزاحة زمنية اختيارية (بالميلي ثانية).
     * الإزاحة الموجبة تؤخّر ظهور الترجمة، والسلبية تقدّمها.
     * يحافظ على ترويسات HLS مثل {@code X-TIMESTAMP-MAP} إن وُجدت في ملف WebVTT الأصلي.
     */
    public static String toWebVtt(String text, long offsetMs) {
        if (text == null) return "WEBVTT\n\n";
        String body = stripBom(text).replace("\r\n", "\n").replace('\r', '\n');
        String preservedHeaders = extractWebvttTimestampMapHeaders(body);
        body = stripWebvttHeader(body);
        body = normalizeCueTimingLines(body, offsetMs, true);
        if (!preservedHeaders.isEmpty()) {
            return "WEBVTT\n" + preservedHeaders + "\n\n" + body;
        }
        return "WEBVTT\n\n" + body;
    }

    private static String extractWebvttTimestampMapHeaders(String body) {
        if (body == null || body.isEmpty()) return "";
        String[] lines = body.split("\n", -1);
        int idx = 0;
        while (idx < lines.length && isEffectivelyBlankLine(lines[idx])) {
            idx++;
        }
        if (idx >= lines.length) {
            return "";
        }
        String firstClean = stripControlChars(lines[idx]).trim();
        boolean isWebvttMagic = firstClean.equals("WEBVTT")
                || firstClean.startsWith("WEBVTT ")
                || firstClean.startsWith("WEBVTT\t");
        if (!isWebvttMagic) {
            return "";
        }
        idx++;
        StringBuilder headers = new StringBuilder();
        while (idx < lines.length && !isEffectivelyBlankLine(lines[idx])) {
            if (isTimingHeaderLine(lines[idx])) {
                break;
            }
            if (idx + 1 < lines.length
                    && NUMERIC_CUE_ID.matcher(stripControlChars(lines[idx])).matches()
                    && isTimingHeaderLine(lines[idx + 1])) {
                break;
            }
            String cleanHeaderLine = stripControlChars(lines[idx]).trim();
            if (cleanHeaderLine.regionMatches(true, 0, "X-TIMESTAMP-MAP", 0, "X-TIMESTAMP-MAP".length())) {
                if (headers.length() > 0) headers.append('\n');
                headers.append(cleanHeaderLine);
            }
            idx++;
        }
        return headers.toString();
    }

    private static boolean isEffectivelyBlankLine(String s) {
        return s == null || stripControlChars(s).trim().isEmpty();
    }

    private static boolean isTimingHeaderLine(String raw) {
        if (raw == null || raw.indexOf('>') < 0 || raw.indexOf(':') < 0) return false;
        return CUE_TIMING_LINE.matcher(stripControlChars(raw)).matches();
    }

    private static String stripWebvttHeader(String body) {
        if (body == null || body.isEmpty()) return "";
        String[] lines = body.split("\n", -1);
        int idx = 0;
        while (idx < lines.length && isEffectivelyBlankLine(lines[idx])) {
            idx++;
        }
        if (idx >= lines.length) {
            return "";
        }
        String firstClean = stripControlChars(lines[idx]).trim();
        boolean isWebvttMagic = firstClean.equals("WEBVTT")
                || firstClean.startsWith("WEBVTT ")
                || firstClean.startsWith("WEBVTT\t");
        if (!isWebvttMagic) {
            return body;
        }
        idx++;
        // تخطّي أسطر بيانات الترويسة الاختيارية (مثل Kind / Language / X-TIMESTAMP-MAP) حتى أول سطر فارغ أو أول مقطع توقيت.
        while (idx < lines.length && !isEffectivelyBlankLine(lines[idx])) {
            if (isTimingHeaderLine(lines[idx])) {
                break;
            }
            if (idx + 1 < lines.length
                    && NUMERIC_CUE_ID.matcher(stripControlChars(lines[idx])).matches()
                    && isTimingHeaderLine(lines[idx + 1])) {
                break;
            }
            idx++;
        }
        while (idx < lines.length && isEffectivelyBlankLine(lines[idx])) {
            idx++;
        }
        if (idx >= lines.length) {
            return "";
        }
        StringBuilder sb = new StringBuilder(body.length());
        for (int i = idx; i < lines.length; i++) {
            if (i > idx) sb.append('\n');
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    /**
     * يحسب الطابع الزمني النهائي على ساعة الفيديو لعبارة أصلية عند {@code origMs}
     * بتطبيق الإزاحة {@code offsetMs} ومعامل انحراف الإطارات {@code scaleFactor}:
     * {@code targetMs = round((origMs + offsetMs) / scaleFactor)}.
     */
    public static long transformTimestampMs(long origMs, double scaleFactor, long offsetMs) {
        return Math.max(0L, transformTimestampSignedMs(origMs, scaleFactor, offsetMs));
    }

    static long transformTimestampSignedMs(long origMs, double scaleFactor, long offsetMs) {
        double safeScale = (Double.isNaN(scaleFactor) || Double.isInfinite(scaleFactor) || scaleFactor <= 0.0)
                ? 1.0
                : Math.max(0.5, Math.min(2.0, scaleFactor));
        double shifted = (double) origMs + (double) offsetMs;
        return Math.round(shifted / safeScale);
    }

    /** يزيح كل الطوابع الزمنية في النص بمقدار offsetMs (يُقصّ عند الصفر). */
    public static String shiftTimestamps(String text, long offsetMs) {
        return scaleAndShiftTimestamps(text, 1.0, offsetMs);
    }

    /**
     * يعيد كتابة الطوابع الزمنية في نص SRT / WebVTT / ASS بتطبيق كلٍّ من
     * معامل سرعة الإطارات {@code scaleFactor} والإزاحة الثابتة {@code offsetMs}.
     */
    public static String scaleAndShiftTimestamps(String text, double scaleFactor, long offsetMs) {
        if (text == null) return "";
        double safeScale = (Double.isNaN(scaleFactor) || Double.isInfinite(scaleFactor) || scaleFactor <= 0.0)
                ? 1.0
                : scaleFactor;
        if (offsetMs == 0L && Math.abs(safeScale - 1.0) < 1e-7) {
            return text;
        }
        String norm = text.replace("\r\n", "\n").replace('\r', '\n');
        if (isAssContent(norm)) {
            return scaleAndShiftAss(norm, safeScale, offsetMs);
        }
        if (norm.contains("-->") || norm.contains("->")) {
            return normalizeCueTimingLines(norm, safeScale, offsetMs, false, false);
        }
        String[] lines = norm.split("\n", -1);
        StringBuilder sb = new StringBuilder(norm.length() + 32);
        for (String line : lines) {
            sb.append(shiftTimeLine(line, safeScale, offsetMs)).append('\n');
        }
        if (sb.length() > 0) sb.setLength(sb.length() - 1);
        return sb.toString();
    }

    private static final class CleanSrtCue {
        long startMs;
        long endMs;
        String text;

        CleanSrtCue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    /** محوّل اختياري لاستبدال نص العبارة (أو أسطرها) بترجمتها العربية المخزّنة مؤقتاً أثناء الدمج أو التصدير. */
    public interface CuePayloadMapper {
        @Nullable
        String mapPayload(@NonNull String cuePayload);
    }

    /**
     * يحوّل أي نص ترجمة (SRT / WebVTT / ASS) إلى صيغة SubRip (.srt) قياسية مرتّبة زمنياً
     * مع دمج معامل السرعة {@code scaleFactor} والإزاحة {@code offsetMs} نهائياً داخل التوقيت،
     * وحذف المقاطع المنتهية قبل 00:00 ومنع تكرار الطوابع الصفرية لتوافق تام مع FFmpeg {@code mov_text}.
     */
    public static String toCleanSrt(String text, double scaleFactor, long offsetMs) {
        return toCleanSrt(text, scaleFactor, offsetMs, null);
    }

    public static String toCleanSrt(String text,
                                    double scaleFactor,
                                    long offsetMs,
                                    @Nullable CuePayloadMapper payloadMapper) {
        if (text == null || text.trim().isEmpty()) return "";
        String body = stripBom(text).replace("\r\n", "\n").replace('\r', '\n');
        if (isAssContent(body)) {
            return convertAssToCleanSrt(body, scaleFactor, offsetMs, payloadMapper);
        }
        body = stripWebvttHeader(body);
        String[] lines = body.split("\n", -1);
        List<CleanSrtCue> parsed = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            while (i < lines.length && isEffectivelyBlankLine(lines[i])) {
                i++;
            }
            if (i >= lines.length) break;
            int timingIdx = -1;
            if (isTimingHeaderLine(lines[i])) {
                timingIdx = i;
            } else if (i + 1 < lines.length && isTimingHeaderLine(lines[i + 1])) {
                timingIdx = i + 1;
            }
            if (timingIdx < 0) {
                i++;
                continue;
            }
            String cleanHeader = stripControlChars(lines[timingIdx]);
            Matcher m = CUE_TIMING_LINE.matcher(cleanHeader);
            i = timingIdx + 1;
            StringBuilder payload = new StringBuilder();
            while (i < lines.length && !isEffectivelyBlankLine(lines[i]) && !isTimingHeaderLine(lines[i])) {
                if (i + 1 < lines.length
                        && NUMERIC_CUE_ID.matcher(stripControlChars(lines[i])).matches()
                        && isTimingHeaderLine(lines[i + 1])) {
                    break;
                }
                if (payload.length() > 0) payload.append('\n');
                payload.append(lines[i]);
                i++;
            }
            String rawPayloadTrimmed = payload.toString().trim();
            if (rawPayloadTrimmed.contains("{\\")) {
                rawPayloadTrimmed = rawPayloadTrimmed.replaceAll("\\{\\\\[^}]*\\}", "").trim();
            }
            String cleanPayload = applyCuePayloadMapper(rawPayloadTrimmed, payloadMapper);
            if (!cleanPayload.isEmpty() && m.matches()) {
                try {
                    long origStart = parseTimeMs(m.group(1));
                    long origEnd = parseTimeMs(m.group(2));
                    if (origEnd <= origStart) {
                        origEnd = (origEnd == 0L && origStart > 0L)
                                ? origStart + 2500L
                                : origStart + 1200L;
                    }
                    long rawStart = transformTimestampSignedMs(origStart, scaleFactor, offsetMs);
                    long rawEnd = transformTimestampSignedMs(origEnd, scaleFactor, offsetMs);
                    if (rawEnd <= 50L) {
                        // العبارة انتهت قبل بداية الفيديو (00:00) بسبب تقديم التوقيت — تُحذف بدل تكديسها عند الصفر
                        continue;
                    }
                    long clampedStart = Math.max(0L, rawStart);
                    long clampedEnd = Math.max(clampedStart + 200L, rawEnd);
                    parsed.add(new CleanSrtCue(clampedStart, clampedEnd, cleanPayload));
                } catch (Exception ignored) {
                }
            }
        }
        return serializeSortedCleanSrt(parsed);
    }

    @NonNull
    private static String applyCuePayloadMapper(@NonNull String cleanPayload,
                                                @Nullable CuePayloadMapper mapper) {
        if (mapper == null || cleanPayload.isEmpty()) {
            return cleanPayload;
        }
        String whole = mapper.mapPayload(cleanPayload);
        if (whole != null && !whole.trim().isEmpty()) {
            return whole.trim();
        }
        if (cleanPayload.indexOf('\n') >= 0) {
            String[] subLines = cleanPayload.split("\n");
            StringBuilder mappedSb = new StringBuilder();
            boolean anyLineMapped = false;
            for (String rawLine : subLines) {
                String trimmed = rawLine != null ? rawLine.trim() : "";
                if (trimmed.isEmpty()) continue;
                String lineMapped = mapper.mapPayload(trimmed);
                String chosen;
                if (lineMapped != null && !lineMapped.trim().isEmpty()) {
                    chosen = lineMapped.trim();
                    anyLineMapped = true;
                } else {
                    String stripped = LiveSubtitleTranslator.stripSubtitleMarkup(trimmed);
                    chosen = stripped.isEmpty() ? trimmed : stripped;
                }
                if (mappedSb.length() > 0) mappedSb.append('\n');
                mappedSb.append(chosen);
            }
            if (anyLineMapped && mappedSb.length() > 0) {
                return mappedSb.toString();
            }
        }
        return cleanPayload;
    }

    private static String serializeSortedCleanSrt(List<CleanSrtCue> cues) {
        if (cues == null || cues.isEmpty()) return "";
        cues.sort((a, b) -> {
            int cmp = Long.compare(a.startMs, b.startMs);
            return cmp != 0 ? cmp : Long.compare(a.endMs, b.endMs);
        });
        List<CleanSrtCue> merged = new ArrayList<>(cues.size());
        for (CleanSrtCue cur : cues) {
            if (cur == null || cur.text == null || cur.text.trim().isEmpty()) continue;
            if (!merged.isEmpty()) {
                CleanSrtCue prev = merged.get(merged.size() - 1);
                if (cur.startMs == prev.startMs) {
                    if (!prev.text.contains(cur.text)) {
                        prev.text = prev.text + "\n" + cur.text;
                    }
                    prev.endMs = Math.max(prev.endMs, cur.endMs);
                    continue;
                }
                if (prev.endMs > cur.startMs) {
                    // منع تداخل الحزم في mov_text لضمان رتابة الطوابع الزمنية DTS داخل MP4
                    prev.endMs = Math.max(prev.startMs + 80L, cur.startMs);
                    if (cur.startMs < prev.endMs) {
                        cur.startMs = prev.endMs;
                        cur.endMs = Math.max(cur.startMs + 200L, cur.endMs);
                    }
                }
            }
            merged.add(cur);
        }
        if (merged.isEmpty()) return "";
        StringBuilder out = new StringBuilder(merged.size() * 64);
        int cueNumber = 1;
        for (CleanSrtCue cue : merged) {
            if (out.length() > 0) out.append("\n\n");
            out.append(cueNumber++).append('\n');
            out.append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n');
            out.append(cue.text);
        }
        out.append('\n');
        return out.toString();
    }

    private static String scaleAndShiftAss(String assText, double scaleFactor, long offsetMs) {
        String[] lines = assText.split("\n", -1);
        StringBuilder sb = new StringBuilder(assText.length() + 64);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) {
                String rewritten = rewriteAssDialogueTiming(line, scaleFactor, offsetMs);
                if (rewritten == null) {
                    continue;
                }
                sb.append(rewritten);
            } else {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String rewriteAssDialogueTiming(String line, double scaleFactor, long offsetMs) {
        int colon = line.indexOf(':');
        if (colon < 0) return line;
        String prefix = line.substring(0, colon + 1);
        String rest = line.substring(colon + 1);
        String[] cols = rest.split(",", 10);
        if (cols.length < 10) return line;
        try {
            long startMs = parseTimeMs(cols[1].trim());
            long endMs = parseTimeMs(cols[2].trim());
            if (endMs <= startMs) endMs = startMs + 1500L;
            long rawStart = transformTimestampSignedMs(startMs, scaleFactor, offsetMs);
            long rawEnd = transformTimestampSignedMs(endMs, scaleFactor, offsetMs);
            if (rawEnd <= 50L) {
                return null;
            }
            long newStart = Math.max(0L, rawStart);
            long newEnd = Math.max(newStart + 100L, rawEnd);
            cols[1] = formatAssTime(newStart);
            cols[2] = formatAssTime(newEnd);
            StringBuilder out = new StringBuilder(line.length() + 8);
            out.append(prefix);
            for (int c = 0; c < cols.length; c++) {
                if (c > 0) out.append(',');
                out.append(cols[c]);
            }
            return out.toString();
        } catch (Exception ignored) {
            return line;
        }
    }

    private static String convertAssToCleanSrt(String assText,
                                               double scaleFactor,
                                               long offsetMs,
                                               @Nullable CuePayloadMapper payloadMapper) {
        String[] lines = assText.split("\n", -1);
        List<CleanSrtCue> parsed = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.regionMatches(true, 0, "Dialogue:", 0, 9)) continue;
            int colon = trimmed.indexOf(':');
            if (colon < 0) continue;
            String[] cols = trimmed.substring(colon + 1).split(",", 10);
            if (cols.length < 10) continue;
            try {
                long startMs = parseTimeMs(cols[1].trim());
                long endMs = parseTimeMs(cols[2].trim());
                if (endMs <= startMs) endMs = startMs + 1500L;
                long rawStart = transformTimestampSignedMs(startMs, scaleFactor, offsetMs);
                long rawEnd = transformTimestampSignedMs(endMs, scaleFactor, offsetMs);
                if (rawEnd <= 50L) continue;
                long newStart = Math.max(0L, rawStart);
                long newEnd = Math.max(newStart + 200L, rawEnd);
                String rawText = applyCuePayloadMapper(
                        cols[9]
                                .replace("\\N", "\n")
                                .replace("\\n", "\n")
                                .replace("\\h", " ")
                                .replaceAll("\\{[^}]*\\}", "")
                                .trim(),
                        payloadMapper);
                if (rawText.isEmpty()) continue;
                parsed.add(new CleanSrtCue(newStart, newEnd, rawText));
            } catch (Exception ignored) {
            }
        }
        return serializeSortedCleanSrt(parsed);
    }

    private static String normalizeCueTimingLines(String text, long offsetMs, boolean ensureCueSeparation) {
        return normalizeCueTimingLines(text, 1.0, offsetMs, ensureCueSeparation, false);
    }

    private static String normalizeCueTimingLines(String text,
                                                  double scaleFactor,
                                                  long offsetMs,
                                                  boolean ensureCueSeparation,
                                                  boolean srtCommaFormat) {
        if (text == null) return "";
        String[] lines = text.split("\n", -1);
        int n = lines.length;
        String[] normalizedTimings = new String[n];
        boolean[] isTimingLine = new boolean[n];
        boolean[] isCueIndexLine = new boolean[n];

        for (int i = 0; i < n; i++) {
            String raw = lines[i];
            if (raw.indexOf('>') >= 0 && raw.indexOf(':') >= 0) {
                String cleanHeader = stripControlChars(raw);
                Matcher m = CUE_TIMING_LINE.matcher(cleanHeader);
                if (m.matches()) {
                    try {
                        long origStart = parseTimeMs(m.group(1));
                        long origEnd = parseTimeMs(m.group(2));
                        if (origEnd < origStart) {
                            origEnd = (origEnd == 0L && origStart > 0L)
                                    ? origStart + 2500L
                                    : origStart + 1000L;
                        }
                        long shiftedStart = transformTimestampMs(origStart, scaleFactor, offsetMs);
                        long shiftedEnd = transformTimestampMs(origEnd, scaleFactor, offsetMs);
                        if (shiftedEnd < shiftedStart) {
                            shiftedEnd = shiftedStart + 500L;
                        }
                        String settings = srtCommaFormat ? "" : sanitizeCueSettings(m.group(3));
                        String startStr = srtCommaFormat ? formatSrtTime(shiftedStart) : formatTime(shiftedStart);
                        String endStr = srtCommaFormat ? formatSrtTime(shiftedEnd) : formatTime(shiftedEnd);
                        normalizedTimings[i] = startStr + " --> " + endStr + settings;
                        isTimingLine[i] = true;
                    } catch (Exception ignored) {
                        // احتفظ بالسطر كما هو عند تعذّر التحليل
                    }
                }
            }
        }

        if (ensureCueSeparation) {
            for (int i = 0; i < n - 1; i++) {
                if (isTimingLine[i + 1]) {
                    String cleanId = stripControlChars(lines[i]);
                    if (NUMERIC_CUE_ID.matcher(cleanId).matches()) {
                        isCueIndexLine[i] = true;
                    }
                }
            }
        }

        StringBuilder sb = new StringBuilder(text.length() + 64);
        boolean hasEmittedAny = false;
        boolean prevEmittedBlank = true;

        for (int i = 0; i < n; i++) {
            String outLine;
            if (isTimingLine[i]) {
                if (ensureCueSeparation && hasEmittedAny && !prevEmittedBlank) {
                    boolean prevWasCueIndex = i > 0 && isCueIndexLine[i - 1];
                    boolean prevWasStandaloneVttId = i > 0 && !isTimingLine[i - 1]
                            && (i == 1 || (i >= 2 && isEffectivelyBlankLine(lines[i - 2])));
                    if (!prevWasCueIndex && !prevWasStandaloneVttId) {
                        sb.append('\n');
                    }
                }
                outLine = normalizedTimings[i];
            } else if (isCueIndexLine[i]) {
                if (ensureCueSeparation && hasEmittedAny && !prevEmittedBlank) {
                    sb.append('\n');
                }
                outLine = stripControlChars(lines[i]).trim();
            } else if (ensureCueSeparation && isEffectivelyBlankLine(lines[i])) {
                // WebvttCueParser ينهي المقطع فقط عند TextUtils.isEmpty(line) (طول 0)، لذلك نحوّل أي سطر مسافات أو محارف خفية إلى سطر فارغ حقيقي.
                outLine = "";
            } else {
                outLine = lines[i];
            }

            if (hasEmittedAny) {
                sb.append('\n');
            }
            sb.append(outLine);
            hasEmittedAny = true;
            prevEmittedBlank = ensureCueSeparation ? outLine.isEmpty() : outLine.trim().isEmpty();
        }
        return sb.toString();
    }

    private static String shiftTimeLine(String line, double scaleFactor, long offsetMs) {
        if (line == null || line.indexOf(':') < 0) return line;
        Matcher m = TIME_LINE.matcher(line);
        StringBuffer out = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            String full = m.group();
            try {
                long ms = parseTimeMs(full);
                long shifted = transformTimestampMs(ms, scaleFactor, offsetMs);
                any = true;
                m.appendReplacement(out, Matcher.quoteReplacement(formatTime(shifted)));
            } catch (Exception e) {
                m.appendReplacement(out, Matcher.quoteReplacement(full));
            }
        }
        m.appendTail(out);
        return any ? out.toString() : line;
    }

    /** "00:01:23,456" أو "00:01:23:456" أو "01:23.456" ⇒ ميلي ثانية. */
    public static long parseTimeMs(String t) {
        String s = stripControlChars(t).trim().replaceAll("\\s*([.,:])\\s*", "$1").replace(',', '.');
        String[] parts = s.split(":");
        long hours = 0, minutes = 0;
        double seconds;
        if (parts.length == 4) {
            hours = Long.parseLong(parts[0].trim());
            minutes = Long.parseLong(parts[1].trim());
            seconds = Double.parseDouble(parts[2].trim() + "." + parts[3].trim());
        } else if (parts.length == 3) {
            hours = Long.parseLong(parts[0].trim());
            minutes = Long.parseLong(parts[1].trim());
            seconds = Double.parseDouble(parts[2].trim());
        } else if (parts.length == 2) {
            minutes = Long.parseLong(parts[0].trim());
            seconds = Double.parseDouble(parts[1].trim());
        } else {
            seconds = Double.parseDouble(parts[0].trim());
        }
        return hours * 3600000L + minutes * 60000L + Math.round(seconds * 1000.0);
    }

    /** ميلي ثانية ⇒ "HH:MM:SS.mmm". */
    public static String formatTime(long ms) {
        long total = Math.max(0L, ms);
        long h = total / 3600000L;
        long m = (total % 3600000L) / 60000L;
        long s = (total % 60000L) / 1000L;
        long milli = total % 1000L;
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, milli);
    }

    /** SubRip SRT: "HH:MM:SS,mmm". */
    public static String formatSrtTime(long ms) {
        long total = Math.max(0L, ms);
        long h = total / 3600000L;
        long m = (total % 3600000L) / 60000L;
        long s = (total % 60000L) / 1000L;
        long milli = total % 1000L;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli);
    }

    /** ASS/SSA: "H:MM:SS.cc". */
    public static String formatAssTime(long ms) {
        long totalCs = Math.max(0L, Math.round(ms / 10.0));
        long h = totalCs / 360000L;
        long m = (totalCs % 360000L) / 6000L;
        long s = (totalCs % 6000L) / 100L;
        long cs = totalCs % 100L;
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs);
    }

    /** صيغة مختصرة للعرض داخل الأزرار: ‎+0.25s / ‎-0.25s. */
    public static String formatOffset(long offsetMs) {
        double sec = offsetMs / 1000.0;
        return String.format(Locale.US, "%+.2fs", sec);
    }
}
