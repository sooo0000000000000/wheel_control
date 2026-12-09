package com.easyswipe.app;

import android.app.Activity;

/**
 * Play 스토어 배포판용 UpdateChecker.
 * 업데이트는 Play 스토어가 맡으므로 GitHub에서 새 버전을 확인하거나 APK를 받지 않는다.
 * (GitHub 배포판의 실제 구현은 src/github에 있다)
 */
final class UpdateChecker {
    static final boolean ENABLED = false;

    private UpdateChecker() {}

    static void check(Activity a, boolean manual) {}

    static String currentVersion(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }
}
