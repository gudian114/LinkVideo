package com.linkvideo.parser;

import android.app.Activity;
import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;
import java.util.Locale;

abstract class LocalizedActivity extends Activity {
    private static final String SETTINGS = "linkvideo_settings";
    private static final String LANGUAGE = "language";
    private static final String[] TAGS = {"", "en", "zh-Hans", "zh-Hant"};
    private String applied;

    private static String preference(Context context) {
        return context.getSharedPreferences(SETTINGS, MODE_PRIVATE).getString(LANGUAGE, "");
    }

    static Context localized(Context base) {
        if (Build.VERSION.SDK_INT >= 33) return base;
        String tag = preference(base);
        if (tag.isEmpty()) return base;
        Configuration override = new Configuration();
        override.setLocale(Locale.forLanguageTag(tag));
        return base.createConfigurationContext(override);
    }

    @Override protected void attachBaseContext(Context base) {
        applied = preference(base);
        Context context = localized(base);
        int mode = themeMode(base);
        if (mode != 0) {
            Configuration config = new Configuration(context.getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | (mode == 1 ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
            context = context.createConfigurationContext(config);
        }
        super.attachBaseContext(context);
    }

    static int themeMode(Context context) {
        return context.getSharedPreferences(SETTINGS, MODE_PRIVATE).getInt("theme_mode", 0);
    }

    void changeTheme(int mode) {
        if (themeMode(this) == mode) return;
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putInt("theme_mode", mode).apply();
        recreate();
    }

    @Override protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT < 33 && !applied.equals(preference(this))) recreate();
    }

    String currentChangesTitle() {
        String version = BuildConfig.VERSION_NAME;
        return getString(R.string.current_changes, version);
    }

    int languageIndex() {
        String tag = preference(this);
        if (Build.VERSION.SDK_INT >= 33) {
            LocaleList locales = getSystemService(LocaleManager.class).getApplicationLocales();
            tag = locales.isEmpty() ? "" : locales.get(0).toLanguageTag();
        }
        for (int i = 1; i < TAGS.length; i++) if (TAGS[i].equals(tag)) return i;
        return 0;
    }

    void changeLanguage(int index) {
        if (index == languageIndex()) return;
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(LocaleManager.class).setApplicationLocales(LocaleList.forLanguageTags(TAGS[index]));
        } else {
            getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putString(LANGUAGE, TAGS[index]).apply();
            recreate();
        }
    }
}
