package com.myplyr.mobile;

import android.util.Log;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

/**
 * محلّل دليل البرامج (EPG) بصيغة XMLTV — ملف جديد مستقل (v7.9).
 *
 * ملاحظات تصميمية:
 * - التطبيق كان بلا أي EPG إطلاقًا، وأردنا قراءة XMLTV بلا أي اعتمادية Gradle جديدة:
 *   نستعمل android.util.Xml.newPullParser() المدمج في النظام فقط.
 * - لا يخزّن شيئًا ولا يعرف شيئًا عن الاشتراكات: يمرّر كل برنامج صالح إلى Callback.
 * - يقبل InputStream عاديًا أو مضغوطًا بـgzip (كثير من سيرفرات Xtream ترسل .xml.gz).
 * - عنصر خرب واحد (وقت فاسد / بلا عنوان) يُتجاهل فقط ولا يُسقط الملف كله.
 * - لا يُغلق الـInputStream المُمرَّر؛ إغلاقه مسؤولية المستدعي (EpgStore).
 */
public class EpgParser {

    private static final String TAG = "EpgParser";

    /** حد أمان لنص الوصف: بعض التغذيات تضع عشرات الكيلوبايتات لبرنامج واحد. */
    private static final int MAX_TEXT_CHARS = 4096;
    /** حد العنوان/العنوان الفرعي المعروض في الواجهة. */
    private static final int MAX_TITLE_CHARS = 300;
    /** حد التصنيف. */
    private static final int MAX_CATEGORY_CHARS = 80;

    /** برنامج واحد في الدليل. */
    public static class Program {
        public String channelId;
        public String title = "";
        public String subTitle = "";
        public String description = "";
        public long startMs, endMs;
        public String category = "";
    }

    /** يُنادى لكل برنامج صالح (المستدعي يقرّر أين يخزّنه). */
    public interface Callback { void onProgram(Program p); }

    /**
     * يحلل XMLTV. يقبل نصًا مضغوطًا بـgzip أو عاديًا. يرجع عدد البرامج المقروءة. لا يخزّن شيئًا.
     * يرمي استثناءً فقط عند انقطاع المصدر/فساد الملف كاملًا — أما عنصر واحد خرب فيُتجاهل.
     */
    public static int parse(java.io.InputStream in, Callback cb) throws Exception {
        if (in == null) return 0;
        int count = 0;
        try {
            InputStream src = maybeGzip(in);
            XmlPullParser parser = Xml.newPullParser();
            try {
                // بعض إصدارات XmlPullParser لا تدعم هذه الخاصية — نتجاهل الفشل بهدوء
                parser.setFeature("http://xmlpull.org/v1/doc/features.html#process-namespaces", false);
            } catch (Exception ignored) {
                Log.w(TAG, "process-namespaces غير مدعومة على هذا الجهاز، نكمل بدونها");
            }
            parser.setInput(src, null);

            Program current = null;
            String openField = null;
            StringBuilder textBuf = new StringBuilder();

            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    if (name != null && name.equalsIgnoreCase("programme")) {
                        // برنامج جديد: نقرأ الخصائص بحذر، وأي خرب لا يُسقط البقية
                        current = new Program();
                        openField = null;
                        textBuf.setLength(0);
                        try {
                            current.channelId = safe(parser.getAttributeValue(null, "channel"));
                            current.startMs = parseTime(parser.getAttributeValue(null, "start"));
                            current.endMs = parseTime(parser.getAttributeValue(null, "stop"));
                        } catch (Exception bad) {
                            Log.w(TAG, "خصائص برنامج خرب: " + bad.getMessage());
                            current.startMs = -1L;
                            current.endMs = -1L;
                        }
                    } else if (current != null && isFieldTag(name)) {
                        openField = name;
                        textBuf.setLength(0);
                    }
                    // <channel> و<display-name> تُتجاهل: نحتاج معرّف القناة من سمة programme فقط
                } else if (event == XmlPullParser.TEXT
                        || event == XmlPullParser.ENTITY_REF
                        || event == XmlPullParser.CDSECT) {
                    if (current != null && openField != null && textBuf.length() < MAX_TEXT_CHARS) {
                        String t = parser.getText();
                        if (t != null && textBuf.length() + t.length() <= MAX_TEXT_CHARS) {
                            textBuf.append(t);
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String name = parser.getName();
                    if (current != null && openField != null && name != null
                            && name.equalsIgnoreCase(openField)) {
                        assign(current, openField, textBuf.toString());
                        openField = null;
                        textBuf.setLength(0);
                    } else if (current != null && name != null && name.equalsIgnoreCase("programme")) {
                        // نهاية البرنامج: نمرّره فقط إن كان صالحًا (عنوان + أوقات منطقية)
                        if (isValid(current) && cb != null) {
                            try {
                                cb.onProgram(current);
                                count++;
                            } catch (Exception cbErr) {
                                Log.w(TAG, "Callback فشل على برنامج واحد، نتجاهله", cbErr);
                            }
                        }
                        current = null;
                        openField = null;
                        textBuf.setLength(0);
                    }
                }
                event = parser.next();
            }
        } catch (Exception e) {
            // فساد/انقطاع المصدر: نسجّل ونرمي للأعلى (المستدعي يقرّر هل يحتفظ بما قُرئ)
            Log.w(TAG, "توقف التحليل عند البرنامج #" + count, e);
            throw e;
        }
        Log.i(TAG, "تمت قراءة " + count + " برنامج من XMLTV");
        return count;
    }

    /** تقليم الوصف لحجم معقول (مع إزالة الأسطر والمسافات الزائدة). */
    public static String shorten(String s, int max) {
        try {
            if (s == null || max <= 0) return "";
            String t = normalize(s);
            if (t.length() <= max) return t;
            if (max == 1) return t.substring(0, 1);
            return t.substring(0, max - 1) + "…";
        } catch (Exception e) {
            Log.w(TAG, "تعذّر تقليم النص", e);
            return "";
        }
    }

    // ==================== تحويل الوقت ====================

    /**
     * SimpleDateFormat غير آمن بين الخيوط، فهذه النسخة الواحدة تُستعمل داخل قفل مُزامَنة.
     * lenient=false حتى نعتبر الأوقات الفاسدة (شهر 13 مثلًا) باطلة بدل تدويرها.
     */
    private static final Object TIME_LOCK = new Object();
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);

    static {
        TIME_FMT.setLenient(false);
    }

    /**
     * يحوّل وقت XMLTV (yyyyMMddHHmmss مع منطقة زمنية اختيارية مثل +0300 أو -0200) إلى epoch millis.
     * يرجع -1 إذا كان الوقت فاسدًا. عند غياب المنطقة الزمنية نفترض UTC كما ينص XMLTV.
     */
    public static long parseTime(String raw) {
        if (raw == null) return -1L;
        try {
            String s = raw.trim();
            if (s.length() < 14) return -1L;
            for (int i = 0; i < 14; i++) {
                if (!Character.isDigit(s.charAt(i))) return -1L;
            }
            String stamp = s.substring(0, 14);
            String rest = s.substring(14).trim();

            TimeZone tz;
            if (rest.length() >= 5 && (rest.charAt(0) == '+' || rest.charAt(0) == '-')) {
                tz = TimeZone.getTimeZone("GMT" + rest.substring(0, 5));
            } else {
                // بلا منطقة زمنية (أو Z/UTC): نطبّع على UTC لتفادي فروق إعدادات الأجهزة
                tz = TimeZone.getTimeZone("GMT");
            }

            synchronized (TIME_LOCK) {
                TIME_FMT.setTimeZone(tz);
                Date d = TIME_FMT.parse(stamp);
                return d != null ? d.getTime() : -1L;
            }
        } catch (ParseException e) {
            return -1L;
        } catch (Exception e) {
            Log.w(TAG, "وقت غير مفهوم: " + raw, e);
            return -1L;
        }
    }

    // ==================== أدوات داخلية ====================

    /** نلفّ المصدر دائمًا بـBufferedInputStream لنفحص أول بايتين ثم نُعيد المؤشر (mark/reset). */
    private static InputStream maybeGzip(InputStream in) {
        try {
            InputStream buffered = new BufferedInputStream(in, 32768);
            buffered.mark(2);
            int b0 = buffered.read();
            int b1 = buffered.read();
            buffered.reset();
            if (b0 == 0x1f && b1 == 0x8b) {
                Log.i(TAG, "ملف EPG مضغوط بـgzip");
                return new GZIPInputStream(buffered, 32768);
            }
            return buffered;
        } catch (Exception e) {
            Log.w(TAG, "تعذّر فحص ضغط gzip، نكمل كنص عادي", e);
            return in;
        }
    }

    private static boolean isFieldTag(String name) {
        if (name == null) return false;
        return name.equalsIgnoreCase("title")
                || name.equalsIgnoreCase("sub-title")
                || name.equalsIgnoreCase("subtitle")
                || name.equalsIgnoreCase("desc")
                || name.equalsIgnoreCase("description")
                || name.equalsIgnoreCase("category");
    }

    private static void assign(Program p, String tag, String raw) {
        try {
            String t = normalize(raw);
            if (tag.equalsIgnoreCase("title")) {
                p.title = cut(t, MAX_TITLE_CHARS);
            } else if (tag.equalsIgnoreCase("sub-title") || tag.equalsIgnoreCase("subtitle")) {
                p.subTitle = cut(t, MAX_TITLE_CHARS);
            } else if (tag.equalsIgnoreCase("desc") || tag.equalsIgnoreCase("description")) {
                p.description = cut(t, MAX_TEXT_CHARS);
            } else if (tag.equalsIgnoreCase("category")) {
                p.category = cut(t, MAX_CATEGORY_CHARS);
            }
        } catch (Exception e) {
            Log.w(TAG, "حقل خرب (" + tag + ")", e);
        }
    }

    private static boolean isValid(Program p) {
        if (p == null) return false;
        if (p.title == null || p.title.isEmpty()) return false;
        if (p.startMs <= 0L || p.endMs <= 0L) return false;
        return p.endMs > p.startMs;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** توحيد المسافات والأسطر يدويًا (أسرع من regex ونستدعيها لكل حقل في كل برنامج). */
    private static String normalize(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean pendingSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u00A0') {
                pendingSpace = sb.length() > 0;
            } else {
                if (pendingSpace) {
                    sb.append(' ');
                    pendingSpace = false;
                }
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
