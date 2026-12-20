package com.myplyr.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.myplyr.mobile.i18n.T;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Locale;

/** يتحقق من اختيار i18n.T.tr للنص حسب لغة الجهاز (العربية أو الإنجليزية). */
public class TLocaleTest {

    private Locale saved;

    @Before
    public void remember() {
        saved = Locale.getDefault();
    }

    @After
    public void restore() {
        Locale.setDefault(saved);
    }

    @Test
    public void returnsArabicOnArabicLocale() {
        Locale.setDefault(new Locale("ar", "SA"));
        assertTrue(T.isArabic());
        assertEquals("عربي", T.tr("عربي", "English"));
    }

    @Test
    public void returnsEnglishOnEveryOtherLocale() {
        for (Locale locale : new Locale[]{Locale.US, Locale.UK, Locale.GERMANY, Locale.JAPAN}) {
            Locale.setDefault(locale);
            assertFalse(T.isArabic());
            assertEquals("English", T.tr("عربي", "English"));
        }
    }

    @Test
    public void handlesNulls() {
        Locale.setDefault(new Locale("ar"));
        assertEquals("English", T.tr(null, "English"));
        Locale.setDefault(Locale.US);
        assertEquals("عربي", T.tr("عربي", null));
    }
}
