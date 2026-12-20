package com.myplyr.mobile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v7.23.0 — استخراج رابط دليل البرامج (EPG) من ترويسة قائمة M3U.
 *
 * صيغة M3U الشائعة تحمل في أول سطر:
 *   #EXTM3U x-tvg-url="https://host/guide.xml.gz"
 *   #EXTM3U url-tvg="https://host/a.xml, https://host/b.xml"
 * وقد تكون القائمة العربية أول أهدافها مختلفاً عن القنوات، لذلك لا نأخذ
 * أول رابط أعمى بل نُرتّب المرشّحين حسب احتمال مطابقة المحتوى العربي
 * (epgshare01/AR1/AlJazeera... ثم ما فيه "ar" ثم الباقي).
 *
 * كل الدوال نقية بلا أندرويد ⇒ قابلة للاختبار على JVM وحدة.
 */
public final class IptvM3uMeta {

    /** أقصى عدد مرشّحين نحتفظ بهم بعد التنظيف (حماية من ترويسة مضخّمة). */
    private static final int MAX_CANDIDATES = 24;

    /** دلائل عربية شائعة تُرجَّح في الاختيار التلقائي. */
    private static final String[] ARABIC_HINTS = new String[]{
            "epg_ripper_ar", "aljazeera", "mbc", "rotana",
            "arabic", "shahid", "osn", "beinsports", "alkass"
    };

    private IptvM3uMeta() {
    }

    /**
     * يستخرج روابط EPG من سطر الترويسة.
     *
     * @param headerLine سطر يبدأ بـ #EXTM3U (أو أي سطر يحمل x-tvg-url)
     * @return قائمة روابط https/http منزوعة التكرار، فارغة إن لم يوجد شيء
     */
    public static List<String> extractEpgUrls(String headerLine) {
        List<String> out = new ArrayList<>();
        if (headerLine == null || headerLine.trim().isEmpty()) return out;

        String lower = headerLine.toLowerCase(Locale.ROOT);
        int from = 0;
        while (from < lower.length()) {
            int x = lower.indexOf("x-tvg-url=", from);
            int u = lower.indexOf("url-tvg=", from);
            if (x < 0 && u < 0) break;
            boolean isX = x >= 0 && (u < 0 || x <= u);
            int keyStart = isX ? x : u;
            int keyLen = isX ? "x-tvg-url=".length() : "url-tvg=".length();
            int valueStart = keyStart + keyLen;
            String raw = readAttributeValue(headerLine, valueStart);
            addCandidates(out, raw);
            from = valueStart + Math.max(1, raw.length());
        }
        return out;
    }

    /** يقرأ قيمة الخاصية سواء كانت بين علامتي تنصيص أو عارية حتى الفراغ. */
    private static String readAttributeValue(String line, int valueStart) {
        if (valueStart >= line.length()) return "";
        char first = line.charAt(valueStart);
        if (first == '"' || first == '\'') {
            int end = line.indexOf(first, valueStart + 1);
            if (end < 0) return line.substring(valueStart + 1);
            return line.substring(valueStart + 1, end);
        }
        int end = valueStart;
        while (end < line.length()) {
            char c = line.charAt(end);
            if (c == ' ' || c == '\t' || c == '"') break;
            end++;
        }
        return line.substring(valueStart, end);
    }

    private static void addCandidates(List<String> out, String raw) {
        if (raw == null || raw.isEmpty()) return;
        // الفواصل والمسافات كلها فاصلة بين روابط متعددة
        String[] parts = raw.split("[,\\s]+");
        for (String part : parts) {
            String url = normalize(part);
            if (url.isEmpty() || out.contains(url)) continue;
            out.add(url);
            if (out.size() >= MAX_CANDIDATES) return;
        }
    }

    /** يقبل http/https فقط ويقشّر علامات التنصيص والفواصل المعلّقة. */
    public static String normalize(String url) {
        if (url == null) return "";
        String s = url.trim();
        while (!s.isEmpty()) {
            char c = s.charAt(0);
            if (c == '"' || c == '\'' || c == ',' || c == ';') {
                s = s.substring(1).trim();
            } else {
                break;
            }
        }
        while (!s.isEmpty()) {
            char c = s.charAt(s.length() - 1);
            if (c == '"' || c == '\'' || c == ',' || c == ';') {
                s = s.substring(0, s.length() - 1).trim();
            } else {
                break;
            }
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return "";
        if (s.length() > 2048) return "";
        return s;
    }

    /**
     * يرجّح رابطاً واحداً من القائمة: دلائل عربية أولاً، ثم الباقي بترتيبه.
     *
     * @return الرابط المختار أو "" إن كانت القائمة فارغة
     */
    public static String pickBestEpgUrl(List<String> candidates) {
        if (candidates == null || candidates.isEmpty()) return "";
        for (String hint : ARABIC_HINTS) {
            for (String candidate : candidates) {
                String lower = candidate.toLowerCase(Locale.ROOT);
                if (lower.contains(hint) && !lower.contains("all_sources")) return candidate;
            }
        }
        // ALL_SOURCES ضخم جداً ⇒ لا يُختار تلقائياً إلا إن كان الوحيد
        for (String candidate : candidates) {
            if (!candidate.toLowerCase(Locale.ROOT).contains("all_sources")) return candidate;
        }
        return candidates.get(0);
    }

    /** اختصار: يستخرج ثم يرجّح — يعيد "" إن لا مرشّح. */
    public static String detectEpgUrl(String headerLine) {
        return pickBestEpgUrl(extractEpgUrls(headerLine));
    }

    /** هل السطر ترويسة M3U صالحة؟ */
    public static boolean isPlaylistHeader(String line) {
        if (line == null) return false;
        String clean = line.startsWith("\uFEFF") ? line.substring(1) : line;
        return clean.trim().toUpperCase(Locale.ROOT).startsWith("#EXTM3U");
    }

    /**
     * يستخرج قيمة خاصية من سطر {@code #EXTINF} بحد كلمة قبل الاسم (فراغ أو فاصلة أو نقطتين)
     * حتى لا تتداخل خصائص مثل {@code tvg-id} مع {@code x-tvg-id}.
     *
     * @return القيمة بعد {@code trim()} أو {@code ""} إن لم توجد
     */
    public static String extractExtinfAttr(String line, String attrName) {
        if (line == null || attrName == null || attrName.isEmpty()) return "";
        String lowerLine = line.toLowerCase(Locale.ROOT);
        String needle = attrName.toLowerCase(Locale.ROOT) + "=";
        int from = 0;
        while (from < lowerLine.length()) {
            int idx = lowerLine.indexOf(needle, from);
            if (idx < 0) return "";
            if (idx == 0) {
                return readAttributeValue(line, idx + needle.length()).trim();
            }
            char prev = line.charAt(idx - 1);
            if (Character.isWhitespace(prev) || prev == ',' || prev == ':') {
                return readAttributeValue(line, idx + needle.length()).trim();
            }
            from = idx + 1;
        }
        return "";
    }
}
