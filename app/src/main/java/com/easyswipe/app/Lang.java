package com.easyswipe.app;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * 앱 언어. 설정의 '언어'에서 고른 언어로 글자를 보여 준다(고르지 않으면 휴대폰 언어를 따름).
 * 글자는 res/values-xx/strings.xml 에 있다: values = 영어(그 밖의 언어 기본값), ko, ja, zh-rTW(번체), zh-rCN(간체)
 */
final class Lang {
    /** 고를 수 있는 언어. "" = 시스템 설정 따르기 */
    static final String[] CODES = {"", "ko", "en", "ja", "zh-TW", "zh-CN"};
    /** 각 언어 이름(그 언어로 씀). 0번은 R.string.lang_system */
    static final String[] NAMES = {null, "한국어", "English", "日本語", "繁體中文", "简体中文"};

    private Lang() {}

    static String code(Context c) {
        String v = c.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).getString(Prefs.LANG, "");
        return v == null ? "" : v;
    }

    /** 고른 언어가 있으면 그 언어로 글자를 읽는 Context 를 돌려준다 */
    static Context wrap(Context base) {
        String code = code(base);
        if (code.isEmpty()) return base;
        Locale loc = Locale.forLanguageTag(code);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(loc);
        cfg.setLayoutDirection(loc);
        return base.createConfigurationContext(cfg);
    }

    /** 고른 언어로 된 글자(화면이 없는 곳: 토스트·위젯 등에서 씀) */
    static String s(Context c, int id, Object... args) {
        android.content.res.Resources r = wrap(c).getResources();
        return args.length == 0 ? r.getString(id) : r.getString(id, args);
    }
}
