package com.myplyr.mobile.i18n;

import java.util.Locale;

/**
 * Inline localisation helper for text that is produced outside a {@code Context}
 * (static helpers, background workers, diagnostics/report builders) and therefore
 * cannot use {@code res/values/strings.xml}.
 *
 * <p>Usage: {@code T.tr("عربي", "English")} returns the English text on every non-Arabic
 * device locale and the Arabic text when the device locale is Arabic.
 *
 * <p>Rules for this repository:
 * <ul>
 *   <li>Prefer {@code strings.xml} (+ {@code values-ar}) for anything that has a {@code Context}.</li>
 *   <li>Use {@code T.tr} only for strings embedded in code without a Context.</li>
 *   <li>Never wrap a literal that is used for matching, comparison, map keys, regexes,
 *       SharedPreferences keys, intent actions or log output.</li>
 * </ul>
 */
public final class T {

    private T() {
    }

    /** True when the device locale is Arabic. */
    public static boolean isArabic() {
        Locale locale = Locale.getDefault();
        return locale != null && "ar".equals(locale.getLanguage());
    }

    /**
     * Picks the string for the current device locale.
     *
     * @param ar Arabic text (the original in-code literal)
     * @param en English text
     */
    public static String tr(String ar, String en) {
        if (ar == null) {
            return en;
        }
        if (en == null) {
            return ar;
        }
        return isArabic() ? ar : en;
    }
}
