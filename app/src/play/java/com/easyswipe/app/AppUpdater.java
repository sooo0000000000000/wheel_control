package com.easyswipe.app;

import android.app.Activity;

/** Play 스토어 배포판용: 앱이 직접 APK를 설치하지 않으므로 아무것도 하지 않는다. */
final class AppUpdater {
    private AppUpdater() {}

    static void resumeIfPending(Activity a) {}
}
