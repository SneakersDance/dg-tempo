package com.sneakersdance.dgtempo;

import android.content.Context;
import androidx.core.content.ContextCompat;
import java.util.Locale;

/**
 * App languages. Android picks the strings from the phone's language (English if we have none for it);
 * the list in the header overrides that. Adding one: a res/values-xx/strings.xml with its lang_tag, a row
 * here, and a line in res/xml/locales_config.xml. LanguagesTest checks the three agree.
 */
public final class Lang {
    private Lang() {}

    /** {BCP 47 tag, name in its own language}, in the order of the list. Same set as sneakersdance.com. */
    static final String[][] ALL = {
            {"en", "English"}, {"zh-CN", "简体中文"}, {"zh-HK", "繁體中文（香港）"}, {"zh-TW", "繁體中文（台灣）"},
            {"ja", "日本語"}, {"ko", "한국어"}, {"es", "Español"}, {"fr", "Français"}, {"de", "Deutsch"},
            {"pt", "Português"}, {"it", "Italiano"}, {"ru", "Русский"}, {"th", "ไทย"}, {"vi", "Tiếng Việt"},
            {"id", "Bahasa Indonesia"}, {"fil", "Filipino"}, {"hi", "हिन्दी"}, {"bn", "বাংলা"}, {"mr", "मराठी"},
            {"te", "తెలుగు"}, {"ta", "தமிழ்"}, {"pa", "ਪੰਜਾਬੀ"}, {"ur", "اردو"}, {"ar", "العربية"}, {"fa", "فارسی"},
            {"tr", "Türkçe"}, {"sw", "Kiswahili"}, {"ha", "Hausa"},
    };

    static int indexOf(String tag) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i][0].equals(tag)) return i;
        return 0;
    }

    /** The tag of the strings in use. Before Android 13 a Service does not get the in-app choice by itself, hence the wrap. */
    static String tag(Context c) { return localized(c).getString(R.string.lang_tag); }

    static Context localized(Context c) { return ContextCompat.getContextForLanguage(c); }

    /** getString with 0-9 digits in every language, so numbers match the ones the app formats itself. */
    static String str(Context c, int res, Object... args) {
        String s = (c instanceof android.app.Service ? localized(c) : c).getString(res);      // an Activity is localized already
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }

    /** A <plurals> string for n, its %1$d filled with 0-9 digits as in str. */
    static String plural(Context c, int res, int n) {
        String s = (c instanceof android.app.Service ? localized(c) : c).getResources().getQuantityString(res, n);
        return String.format(Locale.ROOT, s, n);
    }
}
