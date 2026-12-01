package com.easyswipe.app;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.widget.Toast;

/** 화면 위 버튼 시작/종료를 한 곳에서 처리한다(앱 화면, 위젯 공용). */
final class Control {
    private Control() {}

    /** 실제로 버튼이 화면에 떠 있는 상태인지. */
    static boolean isShowing(Context c) {
        return SwipeService.isRunning() && Prefs.get(c).getBoolean(Prefs.VISIBLE, false);
    }

    static void start(Context c) {
        Prefs.get(c).edit().putBoolean(Prefs.VISIBLE, true).commit();
        if (!SwipeService.isRunning()) {
            Toast.makeText(c, "접근성에서 '쉬운 스와이프'를 켜 주세요. 켜면 버튼이 바로 나타나요.",
                    Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        }
        SwipeWidget.updateAll(c);
    }

    static void stop(Context c) {
        Prefs.get(c).edit().putBoolean(Prefs.VISIBLE, false).commit();
        SwipeWidget.updateAll(c);
    }

    /** @return 토글 후 버튼이 떠 있으면 true */
    static boolean toggle(Context c) {
        if (isShowing(c)) {
            stop(c);
            return false;
        }
        start(c);
        return isShowing(c);
    }
}
