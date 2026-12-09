package com.easyswipe.app;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;

/**
 * 이 기기에 맞게 자동 조정.
 * 기기마다 '손을 뗀 뒤 미끄러지는 정도(관성)'가 달라서 같은 설정이어도 넘어가는 양이 다르다.
 * 그래서 테스트 목록에서 실제로 스와이프해 보고, 움직인 거리를 재서
 * 목표(화면 몇 장)에 맞을 때까지 거리 설정을 고친다.
 */
final class Calibrator {

    interface Listener {
        void onProgress(String text);
        void onDone(String summary);
        void onFail(String reason);
    }

    private static final long SETTLE_MS = 2800;   // 스와이프 후 목록이 멈출 때까지 기다리는 시간
    private static final int MAX_TRIES = 6;

    private final ListView list;
    private final SharedPreferences prefs;
    private final Listener listener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final StringBuilder summary = new StringBuilder();
    private boolean cancelled;

    Calibrator(ListView list, SharedPreferences prefs, Listener listener) {
        this.list = list;
        this.prefs = prefs;
        this.listener = listener;
    }

    void cancel() { cancelled = true; h.removeCallbacksAndMessages(null); }

    /** 테스트 목록 화면(고른 언어)의 글자 */
    private String str(int id, Object... args) {
        return args.length == 0 ? list.getContext().getString(id) : list.getContext().getString(id, args);
    }

    // ------------------------------------------------------------ 측정

    /** 목록의 현재 스크롤 위치(px). 항목 높이가 모두 같다고 본다. */
    private int absPos() {
        if (list.getChildCount() == 0) return 0;
        View c = list.getChildAt(0);
        return list.getFirstVisiblePosition() * c.getHeight() - c.getTop();
    }

    private float screenH() {
        return list.getResources().getDisplayMetrics().heightPixels;
    }

    /** 목록 끝에 닿지 않도록 가운데쯤으로 되돌린다 */
    private void recenter() {
        if (list.getFirstVisiblePosition() > 600 || list.getFirstVisiblePosition() < 50) list.setSelection(150);
    }

    /** action 을 실행하고 멈출 때까지 기다린 뒤, 넘어간 양(화면 장 수)을 돌려준다 */
    private void measure(Runnable action, long extraWait, java.util.function.Consumer<Float> done) {
        recenter();
        h.postDelayed(() -> {
            if (cancelled) return;
            int before = absPos();
            action.run();
            h.postDelayed(() -> {
                if (cancelled) return;
                done.accept((absPos() - before) / screenH());
            }, SETTLE_MS + extraWait);
        }, 700);
    }

    // ------------------------------------------------------------ 한 항목 맞추기

    private interface Trial { void run(); }

    /**
     * key(정수 설정) 를 바꿔 가며 trial 로 잰 값이 target 에 가까워지도록 맞춘다.
     * 넘어가는 양은 대체로 설정값에 비례하므로 '목표/측정' 비율만큼 고친다.
     */
    private void tune(String title, String key, int def, int min, int max, float target, int perUnit,
                      Trial trial, long extraWait, Runnable next) {
        tuneStep(title, key, Math.max(min, Math.min(max, prefs.getInt(key, def))), min, max,
                target, perUnit, trial, extraWait, next, 0, -1, -1);
    }

    private void tuneStep(String title, String key, int value, int min, int max, float target, int perUnit,
                          Trial trial, long extraWait, Runnable next, int tries, int bestV, float bestErr) {
        if (cancelled) return;
        prefs.edit().putInt(key, value).apply();
        listener.onProgress(str(R.string.cal_trying, title, tries + 1));
        measure(trial::run, extraWait, movedAll -> {
            float moved = movedAll / perUnit;
            float err = Math.abs(moved - target) / target;
            int bv = bestV;
            float be = bestErr;
            if (be < 0 || err < be) { bv = value; be = err; }
            int nv;
            if (moved < 0.005f) nv = Math.min(max, value * 2);
            else nv = Math.round(value * target / moved);
            nv = Math.max(min, Math.min(max, nv));
            boolean good = err < 0.06f;
            if (good || nv == value || tries + 1 >= MAX_TRIES) {
                prefs.edit().putInt(key, bv).apply();
                summary.append(str(R.string.cal_result, title, moved, target)).append('\n');
                next.run();
            } else {
                final int fbv = bv;
                final float fbe = be;
                tuneStep(title, key, nv, min, max, target, perUnit, trial, extraWait, next, tries + 1, fbv, fbe);
            }
        });
    }

    // ------------------------------------------------------------ 전체 순서

    void start() {
        startWhenReady(0);
    }

    /** 앱을 막 설치·업데이트한 직후에는 접근성 서비스가 다시 연결될 때까지 몇 초 걸린다 */
    private void startWhenReady(int waited) {
        if (cancelled) return;
        if (!SwipeService.canCalibrate()) {
            if (waited < 15000) {
                listener.onProgress(str(R.string.cal_wait));
                h.postDelayed(() -> startWhenReady(waited + 1000), 1000);
            } else {
                listener.onFail(str(R.string.cal_need_a11y));
            }
            return;
        }
        run();
    }

    private void run() {
        float tRemote = prefs.getInt(Prefs.TARGET_REMOTE, Prefs.DEF_TARGET_REMOTE) / 100f;
        float tWheel = prefs.getInt(Prefs.TARGET_WHEEL, Prefs.DEF_TARGET_WHEEL) / 100f;
        float tFast = prefs.getInt(Prefs.TARGET_WHEEL_FAST, Prefs.DEF_TARGET_WHEEL_FAST) / 100f;
        float tButton = prefs.getInt(Prefs.TARGET_BUTTON, Prefs.DEF_TARGET_BUTTON) / 100f;

        Runnable finish = () -> listener.onDone(summary.toString().trim());
        Runnable button = () -> tune(str(R.string.cal_button), Prefs.DISTANCE, Prefs.DEF_DISTANCE, 10, 90, tButton, 1,
                () -> SwipeService.simulateButton(1, 0), 0, finish);
        // 빠르게: 6칸을 빠른 간격으로 → 1칸당 양을 '가속'으로 맞춤
        Runnable fast = () -> tune(str(R.string.cal_fast), Prefs.WHEEL_ACCEL, Prefs.DEF_WHEEL_ACCEL, 0, 200, tFast, 6,
                () -> SwipeService.simulateWheel(6, 120), 1500, button);
        Runnable wheel = () -> tune(str(R.string.cal_wheel), Prefs.WHEEL_STEP, Prefs.DEF_WHEEL_STEP, 1, 40, tWheel, 1,
                () -> SwipeService.simulateWheel(1, 0), 0, fast);
        tune(str(R.string.cal_remote), Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE, 10, 90, tRemote, 1,
                () -> SwipeService.simulateRemote(1, 0), 0, wheel);
    }
}
