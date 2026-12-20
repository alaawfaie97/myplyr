package com.myplyr.mobile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * تجميع أقسام الاشتراك (كاتيغوريات Xtream) في مجموعات مفهومة بدل شريط مسطّح.
 *
 * مقيس على اشتراكات علاء: World 8K = 918 قسم بث + 446 فيلم + 388 مسلسل · Evestv = 434 بث.
 * أسماء البث تحمل بادئة لغة/بلد («AR| Drama»، «UK| SKY CINEMA»، «EU| …»)،
 * وأسماء الأفلام/المسلسلات تحمل اسم المنصة أو نوع المحتوى («NETFLIX MOVIES»، «DISNEY+ KIDS»،
 * «مسلسلات عربية»، «رمضانك مصري 2026»). لذلك التجميع على مرحلتين: البادئة ثم الكلمات الدلالية.
 */
public final class IptvCategoryGrouper {

    public static final String GROUP_OTHER = "أخرى";

    private IptvCategoryGrouper() {
    }

    /** البادئة قبل أول «|» (حتى 8 محارف، أبجدي رقمي فقط) وإلا سلسلة فارغة. */
    public static String prefixOf(String name) {
        if (name == null) return "";
        String s = name.trim();
        int bar = s.indexOf('|');
        if (bar <= 0 || bar > 8) return "";
        String p = s.substring(0, bar).trim().toUpperCase(Locale.ROOT);
        if (p.isEmpty()) return "";
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '&' && c != '+') return "";
        }
        return p;
    }

    /** اسم المجموعة بالعربي (البادئة نفسها إن لم تُعرَف). */
    public static String labelOf(String prefix) {
        if (prefix == null || prefix.isEmpty()) return GROUP_OTHER;
        switch (prefix) {
            case "AR": return "عربي";
            case "UK": return "بريطاني";
            case "CA": return "كندي";
            case "AU": return "أسترالي";
            case "ES": return "إسباني";
            case "MX": return "مكسيكي";
            case "BR": return "برازيلي";
            case "PT": return "برتغالي";
            case "DE": return "ألماني";
            case "AT": return "نمساوي";
            case "CH": return "سويسري";
            case "FR": return "فرنسي";
            case "BE": return "بلجيكي";
            case "IT": return "إيطالي";
            case "NL": return "هولندي";
            case "SE": return "سويدي";
            case "DK": return "دنماركي";
            case "NO": return "نرويجي";
            case "FI": return "فنلندي";
            case "PL": return "بولندي";
            case "RO": return "روماني";
            case "AL": return "ألباني";
            case "GR": return "يوناني";
            case "TR": return "تركي";
            case "IR": return "إيراني";
            case "RU": return "روسي";
            case "IN": return "هندي";
            case "PK": return "باكستاني";
            case "PH": return "فلبيني";
            case "EU": return "أوروبا";
            case "AM":
            case "US": return "أمريكي";
            case "AS":
            case "ASIA": return "آسيا";
            case "AF": return "أفريقيا";
            case "EXYU": return "إكس يو";
            case "KR": return "كوري";
            case "JP": return "ياباني";
            case "CN": return "صيني";
            case "4K": return "جودة 4K";
            case "8K": return "جودة 8K";
            case "UHD": return "جودة UHD";
            case "FHD": return "جودة FHD";
            case "MULTI": return "متعدد اللغات";
            case "VIP": return "VIP";
            case "BAB": return "باقة BAB";
            default: return prefix;
        }
    }

    /** قواعد الكلمات الدلالية لمن لا بادئة له (أفلام/مسلسلات): المنصات أولًا ثم النوع. */
    private static final String[][] KEYWORD_RULES = {
            {"NETFLIX", "نتفلكس"},
            {"DISNEY", "ديزني+"},
            {"AMAZON", "أمازون"},
            {"APPLE", "أبل TV+"},
            {"HBO", "HBO"},
            {"PARAMOUNT", "باراماونت"},
            {"SHAHID", "شاهد"},
            {"TOD", "TOD"},
            {"WATCH IT", "واتش ات"},
            {"OSN", "OSN"},
            {"HULU", "هولو"},
            {"STARZ", "ستارز"},
            {"PRIME", "برايم"},
            {"VIU", "VIU"},
            {"رمضان", "رمضان"},
            {"يعرض", "يعرض الآن"},
            {"KIDS", "أطفال"},
            {"أطفال", "أطفال"},
            {"اطفال", "أطفال"},
            {"ANIM", "أنمي"},
            {"انمي", "أنمي"},
            {"أنمي", "أنمي"},
            {"DOCU", "وثائقيات"},
            {"DOCUMENT", "وثائقيات"},
            {"وثائق", "وثائقيات"},
            {"STAND-UP", "ستاند أب"},
            {"STANDUP", "ستاند أب"},
            {"MUSIC", "موسيقى"},
            {"موسيق", "موسيقى"},
            {"SPORT", "رياضة"},
            {"رياض", "رياضة"},
            {"DOLBY", "جودة عالية"},
            {"TOP MOVIES", "أفضل الأفلام"},
            {"TOP ", "الأفضل"},
            {"مدبلج", "مدبلج"},
            {"مترجم", "مترجم"},
            {"تركي", "تركي"},
            {"هندي", "هندي"},
            {"عربي", "عربي"},
            {"عربية", "عربي"},
            {"ASIA", "آسيا"},
            {"برامج", "برامج"},
            {"مسلسلات", "مسلسلات"},
            {"افلام", "أفلام"},
            {"أفلام", "أفلام"},
            {"MOVIES", "أفلام"},
            {"SERIES", "مسلسلات"},
    };

    /** اسم المجموعة المؤكَّد (بادئة أو كلمة دلالية)، أو null إن لم تنطبق قاعدة. */
    public static String labelFor(String name) {
        if (name == null) return null;
        String prefix = prefixOf(name);
        if (!prefix.isEmpty()) return labelOf(prefix);

        String up = name.toUpperCase(Locale.ROOT);
        for (String[] rule : KEYWORD_RULES) {
            if (up.contains(rule[0].toUpperCase(Locale.ROOT))) return rule[1];
        }
        return null;
    }

    /** أول كلمة صالحة في الاسم (تُستعمل كمجموعة فقط إذا تكرّرت بما يكفي). */
    private static String firstWordOf(String name) {
        if (name == null) return GROUP_OTHER;
        for (String token : name.trim().split("\\s+")) {
            String clean = token.replaceAll("[^\\p{L}\\p{N}+]", "");
            if (clean.length() >= 3) {
                return clean.length() > 14 ? clean.substring(0, 14) : clean;
            }
        }
        return GROUP_OTHER;
    }

    private static int priorityOf(String label) {
        if ("عربي".equals(label)) return 0;
        if ("جودة 4K".equals(label) || "جودة 8K".equals(label) || "جودة عالية".equals(label)) return 1;
        if (GROUP_OTHER.equals(label)) return 4;
        return 2;
    }

    public static final class Group {
        public final String label;
        public final List<IptvModels.Category> categories = new ArrayList<>();

        Group(String label) {
            this.label = label;
        }

        public int size() {
            return categories.size();
        }
    }

    /** يجمع الأقسام في مجموعات مرتّبة (يستثني «الكل» لأن الشريط يعرضه منفصلًا). */
    public static List<Group> group(List<IptvModels.Category> categories) {
        if (categories == null) return new ArrayList<>();
        // تمريرة ١: كم مرة تتكرّر أول كلمة في الأقسام التي لم تنطبق عليها قاعدة؟
        Map<String, Integer> fallbackCount = new LinkedHashMap<>();
        for (IptvModels.Category c : categories) {
            if (c == null || c.name == null || "all".equalsIgnoreCase(c.id)) continue;
            if (labelFor(c.name) != null) continue;
            String key = firstWordOf(c.name);
            fallbackCount.put(key, fallbackCount.containsKey(key) ? fallbackCount.get(key) + 1 : 1);
        }

        // تمريرة ٢: التجميع — المجموعة من أول كلمة تُعتمد فقط إذا تكرّرت ٣ مرات أو أكثر
        Map<String, Group> map = new LinkedHashMap<>();
        {
            for (IptvModels.Category c : categories) {
                if (c == null || c.name == null) continue;
                if ("all".equalsIgnoreCase(c.id)) continue;
                String label = labelFor(c.name);
                if (label == null) {
                    String key = firstWordOf(c.name);
                    Integer n = fallbackCount.get(key);
                    label = (n != null && n >= 3) ? key : GROUP_OTHER;
                }
                Group g = map.get(label);
                if (g == null) {
                    g = new Group(label);
                    map.put(label, g);
                }
                g.categories.add(c);
            }
        }
        List<Group> out = new ArrayList<>(map.values());
        out.sort((a, b) -> {
            int pa = priorityOf(a.label);
            int pb = priorityOf(b.label);
            if (pa != pb) return Integer.compare(pa, pb);
            if (a.size() != b.size()) return Integer.compare(b.size(), a.size());
            return a.label.compareTo(b.label);
        });
        return out;
    }

    /** تطبيع عربي/لاتيني للبحث: أإآ→ا، ة→ه، ى→ي، وحذف التشكيل. */
    public static String normalize(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT).trim();
        t = t.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ة', 'ه').replace('ى', 'ي')
                .replace('ؤ', 'و').replace('ئ', 'ي');
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0x064B && c <= 0x065F) continue;
            if (c == 0x0640) continue;
            sb.append(c);
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }
}
