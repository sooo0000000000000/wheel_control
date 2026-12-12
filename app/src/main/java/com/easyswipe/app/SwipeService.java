package com.easyswipe.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.accessibilityservice.AccessibilityServiceInfo;
import java.util.ArrayList;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 접근성 서비스.
 * - TYPE_ACCESSIBILITY_OVERLAY 창으로 ▲ ▼ 버튼을 띄운다.
 *   (이 창은 시스템이 신뢰하는 창이라 Android 12+ 의 "신뢰할 수 없는 터치 차단"에 걸리지 않고,
 *    '다른 앱 위에 표시' 권한도 필요 없다.)
 * - 버튼을 탭하면 dispatchGesture 로 세로 스와이프를 만든다.
 * - 버튼을 끌면 위치를 옮길 수 있다.
 */
public class SwipeService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static SwipeService instance;

    private WindowManager wm;
    private LinearLayout overlay;
    private WindowManager.LayoutParams lp;
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean gestureRunning = false;

    static boolean isRunning() {
        return instance != null;
    }

    /** 자동 조정용: 서비스가 켜져 있는지 */
    static boolean canCalibrate() {
        return instance != null;
    }

    /** 테스트용: 리모컨 아래 버튼을 count 번 누른 것처럼(리모컨 거리·시간 설정 사용) */
    static void simulateRemote(int count, long intervalMs) {
        SwipeService s = instance;
        if (s == null) return;
        for (int i = 0; i < count; i++) {
            s.handler.postDelayed(() -> s.swipe(false,
                    s.prefs.getInt(Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE),
                    s.prefs.getInt(Prefs.REMOTE_DURATION, Prefs.DEF_REMOTE_DURATION)), i * intervalMs);
        }
    }

    /** 테스트용: 화면 ▼ 버튼을 count 번, intervalMs 간격으로 누른 것처럼 */
    static void simulateButton(int count, long intervalMs) {
        SwipeService s = instance;
        if (s == null) return;
        for (int i = 0; i < count; i++) {
            s.handler.postDelayed(() -> s.swipe(false,
                    s.prefs.getInt(Prefs.DISTANCE, Prefs.DEF_DISTANCE),
                    s.prefs.getInt(Prefs.DURATION, Prefs.DEF_DURATION)), i * intervalMs);
        }
    }

    /** 테스트용: 리모컨 휠 신호를 흉내 낸다. count 번, intervalMs 간격으로 '아래로' 한 칸씩. */
    static void simulateWheel(int count, long intervalMs) {
        SwipeService s = instance;
        if (s == null) return;
        for (int i = 0; i < count; i++) {
            s.handler.postDelayed(() -> s.handleWheel(false, 1, s.screenSize().heightPixels, false, false),
                    i * intervalMs);
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        DebugLog.init(this);
        DebugLog.log("service connected");
        instance = this;
        watchInputDevices();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = Prefs.get(this);
        prefs.registerOnSharedPreferenceChangeListener(this);
        loadIgnorePkgs();
        applyOverlayVisibility();
        SwipeWidget.updateAll(this);
        applyRemoteSetting();
        watchDisplay();
        prefs.edit().putLong(Prefs.SERVICE_STATE, System.currentTimeMillis()).apply();   // 설정 화면 갱신용
    }

    // ---------------------------------------------------------------- 앱별 적용

    private String currentPkg = "";
    private final java.util.HashSet<String> ignorePkgs = new java.util.HashSet<>();

    /** 화면 위에 잠깐 겹치는 것(상단바, 키보드 등)은 '지금 보는 앱'이 바뀐 걸로 치지 않는다 */
    private void loadIgnorePkgs() {
        ignorePkgs.clear();
        ignorePkgs.add("com.android.systemui");
        ignorePkgs.add("android");
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            for (android.view.inputmethod.InputMethodInfo i : imm.getInputMethodList()) {
                ignorePkgs.add(i.getPackageName());
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence p = event.getPackageName();
        if (p == null) return;
        String pkg = p.toString();
        if (pkg.equals(currentPkg) || ignorePkgs.contains(pkg)) return;
        currentPkg = pkg;
        if (speedOn) stopSpeed();                  // 다른 앱으로 가면 2배속 누르기를 놓는다
    }

    /** 가상버튼: 켜져 있고 지금 앱에 적용할 때만 화면에 띄운다 */
    private void applyOverlayVisibility() {
        boolean want = prefs.getBoolean(Prefs.VISIBLE, false) && displayOn() && !keyguardLocked();
        if (want) showOverlay(); else removeOverlay();
    }

    // ---- 화면이 꺼져 있거나 AOD(Always On Display)일 때는 가상버튼을 숨긴다
    private android.hardware.display.DisplayManager.DisplayListener displayListener;

    /** 기본 화면이 완전히 켜져 있는지(AOD = STATE_DOZE / DOZE_SUSPEND 는 꺼진 것으로 본다) */
    private boolean displayOn() {
        try {
            android.hardware.display.DisplayManager dmg =
                    (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
            android.view.Display d = dmg == null ? null : dmg.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            return d == null || d.getState() == android.view.Display.STATE_ON;
        } catch (Exception e) {
            return true;
        }
    }

    /** 잠금 화면(PIN 입력 화면 포함)이 떠 있는지 */
    private boolean keyguardLocked() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Exception e) {
            return false;
        }
    }

    // 잠금을 풀면(USER_PRESENT) 다시 보이게, 화면이 꺼지면 숨기게
    private android.content.BroadcastReceiver screenReceiver;

    private void watchDisplay() {
        if (screenReceiver == null) {
            screenReceiver = new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                    if (prefs != null) {
                        applyOverlayVisibility();
                        // 잠금이 풀리는 애니메이션 중에는 아직 잠김으로 나올 수 있어 한 번 더 확인
                        handler.postDelayed(() -> { if (prefs != null) applyOverlayVisibility(); }, 600);
                    }
                }
            };
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_USER_PRESENT);
            f.addAction(android.content.Intent.ACTION_SCREEN_ON);
            f.addAction(android.content.Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenReceiver, f);
        }
        if (displayListener != null) return;
        android.hardware.display.DisplayManager dmg =
                (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
        if (dmg == null) return;
        displayListener = new android.hardware.display.DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
            @Override public void onDisplayChanged(int id) {
                if (id == android.view.Display.DEFAULT_DISPLAY && prefs != null) applyOverlayVisibility();
            }
        };
        dmg.registerDisplayListener(displayListener, handler);
    }

    @Override
    public void onInterrupt() { }

    // ---------------------------------------------------------------- 릴스·쇼츠 단축 버튼
    //
    // 리모컨은 꾹 누르기·두 번 누르기를 따로 보내지 않는다(누를 때 신호 하나뿐).
    // 그래서 인스타그램·유튜브에서는 평소 쓸 일이 적은 가운데(재생/일시정지 키)·왼쪽·오른쪽 버튼을
    // '2배속 켜기/끄기', '댓글 열기/닫기'로 바꿔 쓴다. 다른 앱에서는 원래대로 동작한다.

    private static final java.util.Set<String> SC_PKGS = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.instagram.android", "com.google.android.youtube"));
    private static final int SC_SPEED_ACTION = 1, SC_COMMENT_ACTION = 2;

    /** 지금 앱에서 단축 버튼(가운데 → 좌/우 조합)을 쓰는지 */
    private boolean shortcutHere() {
        return SC_PKGS.contains(currentPkg) && (speedFeature() || commentOn());
    }

    private boolean shortcutActive() {
        return prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE) && shortcutHere();
    }

    // 가운데 버튼을 누른 뒤 이 시간 안에 왼쪽/오른쪽 버튼이 오면 조합으로 본다
    private static final long COMBO_MS = 1500;
    private long comboUntil = 0;
    private long lastCenterTime = 0;
    private final Runnable comboTimeout = () -> {
        // 조합이 아니었음 → 가운데 버튼 원래 기능(재생/일시정지)을 늦게나마 보낸다
        // ('가운데 버튼만으로 2배속'이 켜져 있으면 이미 누르는 순간 2배속을 바꿨으므로 보내지 않음)
        comboUntil = 0;
        if (!centerTaken()) sendPlayPause();
    };


    /** 가운데 버튼 한 번으로 2배속 켜기/끄기 옵션 */
    private boolean centerSpeed() {
        return speedFeature() && Prefs.speedKey(prefs) == Prefs.SPEED_KEY_CENTER;
    }

    /** 가운데 버튼을 단축키에 쓰는지(안 쓰면 가운데 버튼은 원래 기능 그대로) */
    private boolean centerUsed() {
        return (speedFeature() && Prefs.speedKey(prefs) != Prefs.SPEED_KEY_RIGHT)
                || (commentOn() && Prefs.commentKey(prefs) == Prefs.COMMENT_KEY_COMBO);
    }

    /** 가운데 다음에 온 좌/우 버튼을 조합으로 볼지 (dx > 0: 왼쪽 버튼) */
    private boolean comboSide(float dx) {
        if (!comboArmed()) return false;
        return dx > 0 ? commentOn() && Prefs.commentKey(prefs) == Prefs.COMMENT_KEY_COMBO
                : speedFeature() && Prefs.speedKey(prefs) != Prefs.SPEED_KEY_RIGHT;
    }

    /** 2배속 기능 사용 여부 */
    private boolean speedFeature() {
        return prefs.getBoolean(Prefs.SC_SPEED_ON, true);
    }

    /** 댓글 보기(가운데 → 왼쪽) 사용 여부 */
    private boolean commentOn() {
        return prefs.getBoolean(Prefs.SC_COMMENT_ON, true);
    }

    /** 가운데 버튼 한 번에 기능이 정해져 있으면 재생/일시정지는 보내지 않는다 */
    private boolean centerTaken() {
        return centerSpeed();
    }

    private boolean comboArmed() {
        return android.os.SystemClock.uptimeMillis() < comboUntil;
    }

    /** 조합 대기를 끝낸다. passCenter: 가운데 버튼 원래 기능을 지금 보냄 */
    private void disarmCombo(boolean passCenter) {
        if (comboUntil == 0) return;
        comboUntil = 0;
        handler.removeCallbacks(comboTimeout);
        if (passCenter && !centerTaken()) sendPlayPause();
    }

    private void sendPlayPause() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            long t = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN,
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0));
            am.dispatchMediaKeyEvent(new android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_UP,
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0));
        } catch (Exception ignored) { }
    }

    private void runShortcut(int action) {
        if (action == SC_SPEED_ACTION) {
            if (!speedOn) {
                // 댓글 창이 열려 있을 때 누르면 댓글을 건드리게 되므로 2배속을 켜지 않는다
                android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null && commentsOpen(root)) return;
            }
            toggleSpeed();
        } else if (action == SC_COMMENT_ACTION) {
            if (speedOn) {
                // 2배속 중이면 먼저 손을 떼서 원래 속도로 돌린 뒤 댓글을 연다
                stopSpeed();
                handler.postDelayed(this::toggleComments, 250);
            } else {
                toggleComments();
            }
        }
    }

    /** 리모컨 가운데 버튼은 '재생/일시정지' 키를 보낸다 */
    @Override
    protected boolean onKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        InputDevice dev = e.getDevice();
        boolean remoteKey = isRemoteKeyDevice(dev);
        if (remoteKey && e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            // 로그에는 리모컨 키만 적는다(블루투스 키보드 등으로 친 글자는 남기지 않음)
            DebugLog.log("key " + android.view.KeyEvent.keyCodeToString(k) + " dev=" + DebugLog.describe(dev));
        }
        if (penMode && isRemoteDevice(dev)) handler.post(() -> remoteSeenInPenMode(0));   // 리모컨 버튼 → 다시 가로챔
        int dir = scrollKeyDir(k);
        if (dir != 0) {
            // 리모컨의 밝기·볼륨 버튼 → 위/아래 버튼과 같은 스와이프. 휴대폰 자체 버튼은 그대로 둔다
            if (prefs == null || !remoteKey || !prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE)
                    || !scrollKeyOn(k)) return false;
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                handler.post(() -> {
                    if (penMode) remoteSeenInPenMode(0);
                    swipe(dir > 0,
                            prefs.getInt(Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE),
                            prefs.getInt(Prefs.REMOTE_DURATION, Prefs.DEF_REMOTE_DURATION));
                });
            }
            return true;                            // 누름·뗌 모두 삼켜서 원래 기능(밝기·볼륨)은 안 바뀌게
        }
        if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
            // 기기에 따라(예: Boox 이북리더기) 리모컨 좌/우 버튼이 터치가 아니라 방향키로 들어온다
            if (prefs == null || !isRemoteDevice(e.getDevice())) return false;
            final float dx = k == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? 1 : -1;   // 터치 신호와 같은 부호
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) {
                // 누를 때 가로챈 키는 뗄 때도 가로챈다(뗌만 앱으로 새 나가지 않게)
                boolean taken = sideKeysTaken.remove(k);
                return taken || comboSide(dx) || sideShortcutOn(dx);
            }
            if (!comboSide(dx) && !sideShortcutOn(dx)) return false;
            sideKeysTaken.add(k);
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                handler.post(() -> sideButton(dx));
            }
            return true;
        }
        if (k != android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && k != android.view.KeyEvent.KEYCODE_HEADSETHOOK
                && k != android.view.KeyEvent.KEYCODE_MEDIA_PLAY && k != android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) {
            return false;
        }
        if (prefs == null || !isRemoteDevice(e.getDevice()) || !shortcutActive() || !centerUsed()) return false;   // 이어폰 버튼 등은 그대로
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            handler.post(this::onCenterPressed);
        }
        return true;
    }

    private final java.util.Set<Integer> sideKeysTaken = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private void onCenterPressed() {
        disarmCombo(true);                      // 앞서 누른 가운데 버튼은 조합이 아니었음
        long now = android.os.SystemClock.uptimeMillis();
        lastCenterTime = now;
        comboUntil = now + COMBO_MS;
        handler.postDelayed(comboTimeout, COMBO_MS);
        if (centerSpeed()) {
            // 가운데 버튼만으로 2배속: 바로 켜고/끈다. 이어서 왼쪽을 누르면 2배속을 풀고 댓글을 연다.
            // 댓글 창이 열려 있을 때는 가장자리를 누르면 댓글을 건드리게 되므로 하지 않는다.
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (speedOn || root == null || !commentsOpen(root)) toggleSpeed();
        }
    }

    /** 조합 대기 중 오른쪽 버튼 → 2배속 */
    private void comboRight() {
        if (centerSpeed()) return;                // 가운데에서 이미 2배속을 바꿈
        runShortcut(SC_SPEED_ACTION);
    }

    /**
     * 왼쪽/오른쪽 버튼 하나로: 왼쪽 = 댓글 열기/닫기, 오른쪽 = 2배속 켜기/끄기.
     * 가운데 버튼은 '키' 신호라서 기기에 따라(예: Boox 이북리더기) 접근성 앱에 아예 전달되지 않는다.
     * 좌/우 버튼은 위/아래 버튼과 같은 '터치' 신호라 어느 기기에서나 받을 수 있다.
     * (왼쪽 버튼은 손가락을 오른쪽으로 끄는 신호(dx > 0), 오른쪽 버튼은 반대)
     */
    private boolean sideShortcutOn(float dx) {
        return shortcutActive() && (dx > 0
                ? commentOn() && Prefs.commentKey(prefs) == Prefs.COMMENT_KEY_LEFT
                : speedFeature() && Prefs.speedKey(prefs) == Prefs.SPEED_KEY_RIGHT);
    }

    /** 좌/우 버튼 처리(가운데 → 좌/우 조합 포함). 처리했으면 true */
    private boolean sideButton(float dx) {
        if (comboSide(dx)) {
            disarmCombo(false);
            if (dx > 0) runShortcut(SC_COMMENT_ACTION);
            else comboRight();
            return true;
        }
        if (!sideShortcutOn(dx)) return false;
        disarmCombo(true);
        runShortcut(dx > 0 ? SC_COMMENT_ACTION : SC_SPEED_ACTION);
        return true;
    }

    private boolean sideShortcut(float dx) {
        if (!sideShortcutOn(dx)) return false;
        runShortcut(dx > 0 ? SC_COMMENT_ACTION : SC_SPEED_ACTION);
        return true;
    }

    // ---------------------------------------------------------------- 인스타그램 댓글 창 닫기

    private static final String IG_ID = "com.instagram.android:id/";

    private static android.view.accessibility.AccessibilityNodeInfo igFirst(
            android.view.accessibility.AccessibilityNodeInfo root, String id) {
        if (root == null) return null;
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> l =
                root.findAccessibilityNodeInfosByViewId(IG_ID + id);
        if (l == null) return null;
        for (android.view.accessibility.AccessibilityNodeInfo n : l) if (n.isVisibleToUser()) return n;
        return null;
    }

    /** 인스타 댓글 창이 열려 있고, 반쯤 내려가 있으며, 댓글 목록이 맨 위인지 */
    private boolean igCommentSheetLowered() {
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || igFirst(root, "layout_comment_thread_edittext_multiline") == null) return false;
        android.view.accessibility.AccessibilityNodeInfo sheet = igFirst(root, "bottom_sheet_container_view");
        if (sheet == null) return false;
        Rect r = new Rect();
        sheet.getBoundsInScreen(r);
        if (r.top < screenSize().heightPixels * 0.25f) return false;          // 전체 화면 상태
        android.view.accessibility.AccessibilityNodeInfo list = igFirst(root, "sticky_header_list");
        if (list != null && list.getActionList().contains(
                android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)) {
            return false;                                                      // 목록을 위로 더 올릴 수 있으면 원래대로
        }
        return true;
    }

    private static boolean isRemoteDevice(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        if (Build.VERSION.SDK_INT >= 29 && !d.isExternal()) return false;
        return d.supportsSource(InputDevice.SOURCE_STYLUS) || d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN);
    }

    /** 외부(블루투스 등) 장치인지. 안드로이드 9 이하는 알 수 없어 제조사 번호가 있으면 외부로 본다 */
    private static boolean isExternalDevice(InputDevice d) {
        if (Build.VERSION.SDK_INT >= 29) return d.isExternal();
        return d.getVendorId() != 0;
    }

    /**
     * 리모컨에서 온 키인지. 블루투스 리모컨은 터치(스타일러스) 장치와 버튼(밝기·볼륨 등) 장치로
     * 나뉘어 잡히는 경우가 많아서, 리모컨 터치 장치와 같은 기기(제조사·제품 번호 또는 이름)인 버튼 장치도 리모컨으로 본다.
     */
    private static boolean isRemoteKeyDevice(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        if (isRemoteDevice(d)) return true;
        if (!isExternalDevice(d)) return false;
        String name = d.getName();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice r = InputDevice.getDevice(id);
            if (r == null || r.getId() == d.getId() || !isRemoteDevice(r)) continue;
            if (r.getVendorId() != 0 && r.getVendorId() == d.getVendorId()
                    && r.getProductId() == d.getProductId()) return true;
            String rn = r.getName();
            if (rn != null && name != null && !rn.isEmpty() && !name.isEmpty()
                    && (name.startsWith(rn) || rn.startsWith(name))) return true;
        }
        return false;
    }

    /** 밝기·볼륨 키의 방향: 1 = 위(＋), -1 = 아래(－), 0 = 해당 없음 */
    private static int scrollKeyDir(int k) {
        switch (k) {
            case android.view.KeyEvent.KEYCODE_VOLUME_UP:
            case android.view.KeyEvent.KEYCODE_BRIGHTNESS_UP:
                return 1;
            case android.view.KeyEvent.KEYCODE_VOLUME_DOWN:
            case android.view.KeyEvent.KEYCODE_BRIGHTNESS_DOWN:
                return -1;
            default:
                return 0;
        }
    }

    private boolean scrollKeyOn(int k) {
        boolean volume = k == android.view.KeyEvent.KEYCODE_VOLUME_UP || k == android.view.KeyEvent.KEYCODE_VOLUME_DOWN;
        return volume ? prefs.getBoolean(Prefs.KEY_VOLUME, Prefs.DEF_KEY_VOLUME)
                : prefs.getBoolean(Prefs.KEY_BRIGHTNESS, Prefs.DEF_KEY_BRIGHTNESS);
    }

    // ---- 2배속: 화면 왼쪽 가장자리를 누르고 있는 동안 2배속(인스타그램·유튜브 공통).
    // 버튼을 한 번 누르면 계속 누르고 있고, 다시 누르거나 다른 조작을 하면 손을 뗀다.
    private boolean speedOn = false;
    private GestureDescription.StrokeDescription speedStroke;
    private float speedX, speedY;

    private void toggleSpeed() {
        if (speedOn) stopSpeed(); else startSpeed();
    }

    private void startSpeed() {
        if (gestureRunning) return;
        DisplayMetrics dm = screenSize();
        speedX = Math.max(3f, dm.widthPixels * 0.015f);
        speedY = dm.heightPixels * 0.45f;
        // 인스타그램은 피드 안에서 영상이 화면 일부에만 있을 수 있으니, 영상 한가운데 높이를 누른다
        Rect media = videoBounds();
        if (media != null && media.height() > dm.heightPixels * 0.2f) {
            speedX = Math.max(speedX, media.left + 3f);
            speedY = media.exactCenterY();
        }
        if (catchL != null) {
            // Android 13 이하(투명 창 방식): 투명 창이 비워 둔 통로를 누른다. 투명 창은 그대로 두어야
            // 2배속 중에 누른 리모컨 버튼도 앱이 아니라 이 앱이 받는다.
            speedX = laneX();
        }
        speedOn = true;
        holdSpeed(null);
    }

    private float speedEndY;

    /** 지금 화면에서 재생 중인 영상 영역(인스타그램만 알 수 있음) */
    private Rect videoBounds() {
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        ArrayList<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all, 0);
        DisplayMetrics dm = screenSize();
        Rect best = null;
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            String id = idOf(n);
            if (!n.isVisibleToUser() || !(id.endsWith(":id/clips_video_container")
                    || id.endsWith(":id/clips_media_component"))) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            r.intersect(0, 0, dm.widthPixels, dm.heightPixels);
            if (best == null || r.height() > best.height()) best = r;
        }
        return best;
    }

    /**
     * 누르고 있기: '이어질 예정(willContinue)'인 짧은 획 하나를 보내면, 획이 끝난 뒤에도 손가락이 화면에
     * 닿아 있는 상태로 남는다. 끌 때 이어서 손을 떼는 획을 보낸다.
     * (조각을 계속 이어 붙이면 인스타그램이 길게 누르기로 인식하지 못해 영상이 멈춘다)
     * 경로는 1px 만 움직이는 짧은 선(한 점짜리 획은 시스템이 바로 끝냄 처리).
     */
    private void holdSpeed(GestureDescription.StrokeDescription unused) {
        Path p = new Path();
        p.moveTo(speedX, speedY);
        p.lineTo(speedX, speedY + 1);
        speedEndY = speedY + 1;
        final GestureDescription.StrokeDescription s = new GestureDescription.StrokeDescription(p, 0, 300, true);
        speedStroke = s;
        boolean ok = dispatchGesture(new GestureDescription.Builder().addStroke(s).build(),
                new GestureResultCallback() {
                    @Override public void onCancelled(GestureDescription g) {
                        if (speedStroke == s) { speedOn = false; speedStroke = null; }
                    }
                }, handler);
        if (!ok) { speedOn = false; speedStroke = null; }
    }

    private void stopSpeed() {
        speedOn = false;
        GestureDescription.StrokeDescription s = speedStroke;
        speedStroke = null;
        if (s == null) return;
        Path p = new Path();
        p.moveTo(speedX, speedEndY);
        p.lineTo(speedX, speedY);
        try {
            dispatchGesture(new GestureDescription.Builder()
                    .addStroke(s.continueStroke(p, 0, 30, false)).build(), null, handler);
        } catch (Exception ignored) { }
    }

    // ---- 댓글: 화면에서 댓글 버튼을 찾아 누르고, 댓글 창이 열려 있으면 닫는다.
    // '좋아요' 버튼은 절대 누르지 않도록 이름에 좋아요/like 가 들어간 것은 건너뛴다.

    private void toggleComments() {
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { DebugLog.log("comments: no root"); return; }
        if (commentsOpen(root)) {
            DebugLog.log("comments: open -> back (root=" + root.getPackageName() + ")");
            performGlobalAction(GLOBAL_ACTION_BACK);
            // 닫힌 뒤 영상 다시 재생은 watchIgComments 가 맡는다(뒤로가기 키 등 다른 방법으로 닫아도 똑같이)
            return;
        }
        igPlayingBeforeComments = "com.instagram.android".equals(currentPkg) && musicActive();
        if (igPlayingBeforeComments) {
            igCommentsSeenOpen = false;
            igWatchUntil = android.os.SystemClock.uptimeMillis() + 30 * 60 * 1000L;
            handler.removeCallbacks(watchIgComments);
            handler.postDelayed(watchIgComments, 800);
        }
        android.view.accessibility.AccessibilityNodeInfo btn = findCommentButton(root);
        DebugLog.log("comments: closed -> open, button=" + (btn == null ? "null" : idOf(btn) + "/" + descOf(btn))
                + " root=" + root.getPackageName());
        if (btn != null) {
            clickNode(btn);
        } else if (!tapYoutubeComment(root)) {
            return;
        }
        // 댓글 창은 처음에 반만 열린다 → 손잡이를 잡고 위로 끌어 전체 화면으로 키운다
        expandTries = 0;
        lastHandleTop = -1;
        handler.postDelayed(this::expandComments, 450);
    }

    private boolean igPlayingBeforeComments;

    private boolean musicActive() {
        try {
            return ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).isMusicActive();
        } catch (Exception e) {
            return true;      // 알 수 없으면 건드리지 않는다
        }
    }

    private boolean igCommentsSeenOpen;
    private long igWatchUntil;

    /**
     * 인스타그램에서 이 앱으로 연 댓글 창이 닫히는지 지켜본다. 리모컨 단축 버튼이든 뒤로가기 키든
     * 어떤 방법으로 닫혀도, 닫힌 뒤 영상이 멈춰 있으면 다시 재생한다.
     */
    private final Runnable watchIgComments = new Runnable() {
        @Override public void run() {
            if (!igPlayingBeforeComments || !"com.instagram.android".equals(currentPkg)
                    || android.os.SystemClock.uptimeMillis() > igWatchUntil) {
                igPlayingBeforeComments = false;
                return;
            }
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && "com.instagram.android".contentEquals(String.valueOf(root.getPackageName()))) {
                boolean open = igCommentsOpenFast(root) || commentsOpen(root);
                if (open) {
                    igCommentsSeenOpen = true;
                } else if (igCommentsSeenOpen) {
                    igPlayingBeforeComments = false;
                    // 인스타그램이 스스로 다시 재생하면 0.3초 안에 소리가 난다 → 그때까지 안 나면 눌러서 재생
                    handler.removeCallbacks(resumeIgVideo);
                    handler.postDelayed(resumeIgVideo, 350);
                    return;
                } else if (android.os.SystemClock.uptimeMillis() > igWatchUntil - 30 * 60 * 1000L + 5000) {
                    igPlayingBeforeComments = false;      // 5초가 지나도 댓글 창이 안 열렸으면 그만 지켜본다
                    return;
                }
            }
            handler.postDelayed(this, 150);
        }
    };

    /** 인스타그램 댓글 창이 열려 있는지 빠르게(전체 화면을 훑지 않고) 확인 */
    private static boolean igCommentsOpenFast(android.view.accessibility.AccessibilityNodeInfo root) {
        for (String id : new String[]{"com.instagram.android:id/layout_comment_thread_edittext_multiline",
                "com.instagram.android:id/bottom_sheet_drag_handle_frame"}) {
            try {
                for (android.view.accessibility.AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(id)) {
                    if (n.isVisibleToUser()) return true;
                }
            } catch (Exception ignored) { }
        }
        return false;
    }

    /** 댓글을 닫은 뒤 인스타그램 영상이 멈춰 있으면 영상을 한 번 눌러 다시 재생한다 */
    private final Runnable resumeIgVideo = () -> {
        if (!"com.instagram.android".equals(currentPkg) || musicActive() || gestureRunning || speedOn) return;
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || commentsOpen(root)) return;
        Rect media = videoBounds();
        if (media == null || media.height() < screenSize().heightPixels * 0.2f) return;   // 영상 위치를 모르면 누르지 않음
        DebugLog.log("comments closed but video paused -> tap to resume");
        Path p = new Path();
        p.moveTo(media.exactCenterX(), media.exactCenterY());
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build(), null, handler);
    };

    private int expandTries;
    private int lastHandleTop;

    private void expandComments() {
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        android.view.accessibility.AccessibilityNodeInfo h = root == null ? null : findHandle(root);
        Rect r = new Rect();
        if (h != null) h.getBoundsInScreen(r);
        // 창이 올라오는 중이면 위치가 바뀌므로, 같은 자리에 두 번 연속 있을 때 끈다
        if (expandTries >= 99) return;            // 중단됨
        if (h == null || r.top != lastHandleTop) {
            lastHandleTop = h == null ? -1 : r.top;
            if (++expandTries < 10) handler.postDelayed(this::expandComments, 200);
            return;
        }
        DisplayMetrics dm = screenSize();
        float y = r.exactCenterY();
        if (y < dm.heightPixels * 0.25f) return;          // 이미 크게 열려 있음
        Path p = new Path();
        p.moveTo(dm.widthPixels / 2f, y);
        p.lineTo(dm.widthPixels / 2f, dm.heightPixels * 0.05f);
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 400)).build(), null, handler);
    }

    private android.view.accessibility.AccessibilityNodeInfo findHandle(
            android.view.accessibility.AccessibilityNodeInfo root) {
        ArrayList<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all, 0);
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            String id = idOf(n);
            if (n.isVisibleToUser() && (id.endsWith(":id/bottom_sheet_drag_handle_frame")   // 인스타그램
                    || id.endsWith(":id/arrow_drag_handle"))) {                               // 유튜브
                return n;
            }
        }
        return null;
    }

    /**
     * 유튜브 쇼츠의 오른쪽 버튼 줄(좋아요·댓글·저장·공유·리믹스·소리)은 접근성 정보가 없는 덩어리 하나로만 보인다.
     * 그 덩어리의 크기가 늘 보던 모양(버튼 6개)일 때만, 위에서 두 번째 칸(댓글)을 누른다.
     * 모양이 다르면(버튼이 더 있거나 적음) 좋아요를 잘못 누를 수 있으니 아무것도 하지 않는다.
     */
    private boolean tapYoutubeComment(android.view.accessibility.AccessibilityNodeInfo root) {
        if (!"com.google.android.youtube".equals(currentPkg)) return false;
        DisplayMetrics dm = screenSize();
        float dens = getResources().getDisplayMetrics().density;
        ArrayList<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all, 0);
        Rect r = new Rect();
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || n.isClickable() || n.getChildCount() != 0) continue;
            n.getBoundsInScreen(r);
            float hDp = r.height() / dens;
            if (r.left < dm.widthPixels * 0.78f || r.right < dm.widthPixels * 0.97f) continue;
            if (r.bottom < dm.heightPixels * 0.8f || hDp < 330 || hDp > 395) continue;
            Path p = new Path();
            p.moveTo(r.exactCenterX(), r.top + 89 * dens);
            dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build(), null, handler);
            return true;
        }
        return false;
    }

    private static String idOf(android.view.accessibility.AccessibilityNodeInfo n) {
        String id = n.getViewIdResourceName();
        return id == null ? "" : id;
    }

    private static String descOf(android.view.accessibility.AccessibilityNodeInfo n) {
        CharSequence d = n.getContentDescription();
        return d == null ? "" : d.toString();
    }

    /**
     * '좋아요/싫어요' 버튼인지(절대 누르면 안 됨). 휴대폰 실측(2026-12) 기준 앱별·언어별 이름:
     * 인스타그램 like_button = 좋아요 / いいね！ / 讚 / 赞,
     * 유튜브 댓글의 좋아요·싫어요 = 高く評価·低く評価 / 喜歡·不喜歡 / 赞·不喜欢
     */
    private static final String[] LIKE_WORDS = {"좋아요", "싫어요", "like", "いいね", "評価", "讚", "赞", "喜歡", "喜欢"};

    /** 댓글을 뜻하는 말(한국어·영어·일본어·번체·간체). 유튜브 실측: 댓글 입력칸 'コメント...' / '留言...' / '评论…' */
    private static final String[] COMMENT_WORDS = {"댓글", "comment", "コメント", "留言", "评论", "評論"};

    private static boolean hasAny(String s, String[] words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static boolean isLike(android.view.accessibility.AccessibilityNodeInfo n) {
        String s = (idOf(n) + " " + descOf(n) + " " + (n.getText() == null ? "" : n.getText())).toLowerCase();
        return hasAny(s, LIKE_WORDS);
    }

    /** 댓글 창이 열려 있는지: 댓글 입력칸이 보이면 열린 것 */
    private boolean commentsOpen(android.view.accessibility.AccessibilityNodeInfo root) {
        ArrayList<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all, 0);
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser()) continue;
            String id = idOf(n);
            if (id.endsWith(":id/layout_comment_thread_edittext_multiline")) return true;   // 인스타그램
            CharSequence t = n.getText();
            String text = t == null ? "" : t.toString();
            CharSequence hintCs = Build.VERSION.SDK_INT >= 26 ? n.getHintText() : null;
            String hint = hintCs == null ? "" : hintCs.toString();
            if (n.isEditable() && (hasAny(text.toLowerCase(), COMMENT_WORDS) || hasAny(hint.toLowerCase(), COMMENT_WORDS)
                    || id.contains("comment"))) return true;                                // 유튜브 댓글 입력칸(언어별)
            if (text.startsWith("댓글 올리기") || text.startsWith("Add a comment")) return true;   // 유튜브
        }
        return false;
    }

    private android.view.accessibility.AccessibilityNodeInfo findCommentButton(
            android.view.accessibility.AccessibilityNodeInfo root) {
        ArrayList<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all, 0);
        // 1) 확실한 이름(인스타그램)
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            if (n.isVisibleToUser() && idOf(n).endsWith(":id/comment_button")) return n;
        }
        // 2) 설명이 '댓글…'/'Comment…'로 시작하는 버튼
        for (android.view.accessibility.AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || isLike(n)) continue;
            String d = descOf(n).trim();
            String low = d.toLowerCase();
            if (d.startsWith("댓글") || low.startsWith("comment") || low.startsWith("view comments")
                    || d.contains("댓글 보기")
                    || d.startsWith("コメント") || d.startsWith("留言") || d.startsWith("评论") || d.startsWith("評論")) {
                return n;
            }
        }
        return null;
    }

    private void collect(android.view.accessibility.AccessibilityNodeInfo n,
                         ArrayList<android.view.accessibility.AccessibilityNodeInfo> out, int depth) {
        if (n == null || depth > 60 || out.size() > 3000) return;
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }

    private void clickNode(android.view.accessibility.AccessibilityNodeInfo n) {
        android.view.accessibility.AccessibilityNodeInfo c = n;
        while (c != null && !c.isClickable()) c = c.getParent();
        if (c != null && !isLike(c) && c.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
            return;
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return;
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build(), null, handler);
    }




    // ---------------------------------------------------------------- remote (블루투스 리모컨)

    /**
     * MITER TOONER 같은 블루투스 리모컨은 버튼을 누르면 '스타일러스 터치'로 짧은 스와이프를 보낸다.
     * Android 14+ 에서는 접근성 서비스가 이 스타일러스 입력을 가로챌 수 있으므로,
     * 원래의 짧은 스와이프는 버리고 설정한 길이로 다시 스와이프한다.
     */
    private void applyRemoteSetting() {
        // 선택하지 않은 앱에서는 가로채지 않음 → 리모컨 원래 기능 그대로
        boolean on = prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE);
        boolean legacy = on && (Build.VERSION.SDK_INT < 34 || prefs.getBoolean(Prefs.REMOTE_LEGACY, false));
        boolean grab = on && !legacy && remoteConnected;
        if (!grab) penMode = false;
        if (Build.VERSION.SDK_INT >= 34) {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                // S펜 사용 중: '보기만' 하는 기능이 있으면 입력은 그대로 앱에 보내며 지켜봄,
                // 없으면 가로채기를 끄고 감시 창으로 리모컨을 기다림
                info.setMotionEventSources(grab && penMode ? 0 : grab ? InputDevice.SOURCE_STYLUS : 0);
                if (grab && penMode && setObserved(info, InputDevice.SOURCE_STYLUS)) {
                    info.setMotionEventSources(InputDevice.SOURCE_STYLUS);
                    observing = true;
                } else {
                    setObserved(info, 0);
                    observing = false;
                }
                setServiceInfo(info);
            }
        }
        if (grab && penMode && !observing) addPenWatch(); else removePenWatch();
        if (legacy && remoteConnected) addCatchers(); else removeCatchers();
        DebugLog.log("remote setting: on=" + on + " legacy=" + legacy + " remoteConnected=" + remoteConnected
                + " grab=" + grab + " penMode=" + penMode + " observing=" + observing
                + " penWatch=" + (penWatch != null) + " catchers=" + (catchL != null));
    }

    // ---------------------------------------------------------------- 리모컨 연결 확인
    //
    // 리모컨(블루투스 스타일러스·터치 장치)이 연결돼 있을 때만 스타일러스 입력을 가로챈다.
    // 리모컨 연결을 끊으면 가로채기를 아예 끄므로 S펜이 원래대로 동작한다.

    private boolean remoteConnected = false;
    private android.hardware.input.InputManager.InputDeviceListener devListener;

    private void watchInputDevices() {
        android.hardware.input.InputManager im =
                (android.hardware.input.InputManager) getSystemService(INPUT_SERVICE);
        if (im == null) { remoteConnected = true; return; }
        if (devListener == null) {
            devListener = new android.hardware.input.InputManager.InputDeviceListener() {
                @Override public void onInputDeviceAdded(int id) { devicesChanged("added", id); }
                @Override public void onInputDeviceRemoved(int id) { devicesChanged("removed", id); }
                @Override public void onInputDeviceChanged(int id) { devicesChanged("changed", id); }
            };
            im.registerInputDeviceListener(devListener, handler);
        }
        StringBuilder s = new StringBuilder("input devices:");
        for (int id : InputDevice.getDeviceIds()) s.append("\n    ").append(DebugLog.describe(InputDevice.getDevice(id)));
        DebugLog.log(s.toString());
        remoteConnected = findRemote();
    }

    private boolean findRemote() {
        for (int id : InputDevice.getDeviceIds()) {
            if (isRemoteDevice(InputDevice.getDevice(id))) return true;
        }
        return false;
    }

    private void devicesChanged(String what, int id) {
        DebugLog.log("input device " + what + ": " + DebugLog.describe(InputDevice.getDevice(id)));
        boolean now = findRemote();
        if (now == remoteConnected) return;
        remoteConnected = now;
        DebugLog.log("remote " + (now ? "connected" : "disconnected"));
        if (!now) { penMode = false; handler.removeCallbacks(leavePen); }
        if (prefs != null) applyRemoteSetting();
    }

    // ---------------------------------------------------------------- S펜(기기 안에 든 펜)
    //
    // 리모컨 신호를 가로채는 설정(스타일러스 입력)은 S펜 입력까지 함께 가로챈다.
    // 그래서 기기 자체 펜이 다가오면(호버) 그때부터 펜 입력은 그대로 앱에 보내고(펜 모드),
    // 리모컨을 다시 쓰면 가로채기를 되살린다. 펜 모드에서 리모컨을 처음 누른 한 번은 원래 동작(짧은 스와이프)대로 간다.

    private boolean penMode = false;
    private boolean observing = false;

    /** AccessibilityServiceInfo.setObservedMotionEventSources (안드로이드 15+, 기기에 없으면 false) */
    private static boolean setObserved(AccessibilityServiceInfo info, int sources) {
        if (Build.VERSION.SDK_INT < 35) return false;
        try {
            AccessibilityServiceInfo.class.getMethod("setObservedMotionEventSources", int.class)
                    .invoke(info, sources);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
    private boolean waitRemoteDown = false;     // 가로채기를 되살린 직후: 진행 중이던 신호의 나머지는 버림
    private View penWatch;

    /** 기기에 내장된 펜(S펜 등)의 입력인지 */
    private static boolean isBuiltInPen(MotionEvent e) {
        InputDevice d = e.getDevice();
        if (d == null || d.isVirtual()) return false;
        if (Build.VERSION.SDK_INT >= 29 && d.isExternal()) return false;
        if ((e.getSource() & InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS) return true;
        int tool = e.getToolType(0);
        return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
    }

    private void enterPenMode() {
        if (penMode) return;
        DebugLog.log("pen mode ON");
        penMode = true;
        handler.removeCallbacks(leavePen);
        remotePoints.clear();
        applyRemoteSetting();
    }

    private final Runnable leavePen = () -> {
        if (!penMode) return;
        DebugLog.log("pen mode OFF (remote used)");
        penMode = false;
        waitRemoteDown = true;
        applyRemoteSetting();
    };

    /** 리모컨을 다시 씀 → 지금 신호가 끝날 즈음 가로채기를 되살림 */
    private void remoteSeenInPenMode(long delayMs) {
        if (!penMode) return;
        handler.removeCallbacks(leavePen);
        handler.postDelayed(leavePen, delayMs);
    }

    /** 안드로이드 14: 가로채기를 끈 동안 리모컨 터치를 알아채는 1px 감시 창 */
    @SuppressLint("ClickableViewAccessibility")
    private void addPenWatch() {
        if (penWatch != null || wm == null) return;
        penWatch = new View(this);
        penWatch.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                DebugLog.log("penWatch outside dev=" + DebugLog.describe(e.getDevice()));
                if (isRemote(e)) remoteSeenInPenMode(400);
            }
            return false;
        });
        try {
            wm.addView(penWatch, catcherParams());
        } catch (Exception ex) {
            penWatch = null;
        }
    }

    private void removePenWatch() {
        if (penWatch == null) return;
        try { wm.removeView(penWatch); } catch (Exception ignored) { }
        penWatch = null;
    }

    // ---------------------------------------------------------------- Android 13 이하: 투명 창 방식
    //
    // Android 13 이하에는 접근성 서비스가 리모컨(스타일러스) 입력만 골라 가로채는 기능이 없다.
    // 그래서 화면 전체에 투명 창을 깔아 모든 터치를 먼저 받은 뒤
    //  - 리모컨 신호면: 원래 신호는 버리고 설정한 길이로 다시 스와이프(14+ 와 같은 처리)
    //  - 손가락이면: 손을 뗀 뒤 같은 동작을 그대로 다시 재생하고, 잠깐(3초) 투명 창을 치워
    //    이어지는 손가락 조작은 바로 앱에 닿게 한다. 리모컨을 다시 쓰면 즉시 투명 창을 되살린다.
    // 이 앱이 만드는 스와이프는 투명 창에 걸리지 않도록 화면 왼쪽의 좁은 '통로'로만 지나간다.

    private View catchL, catchR;
    private WindowManager.LayoutParams catchLpL, catchLpR;
    private boolean catching = false;
    private long fingerHoldUntil = 0;
    private final ArrayList<float[]> fingerPts = new ArrayList<>();
    private long fingerDownTime;
    private boolean curIsRemote;
    private long lastOutsideTime = -1;
    private static final long FINGER_HOLD_MS = 3000;
    private final Runnable recatch = () -> {
        if (catchL == null) return;
        long left = fingerHoldUntil - android.os.SystemClock.uptimeMillis();
        if (left > 0) { handler.postDelayed(this.recatch, left); return; }
        setCatching(true);
    };

    /** 이 앱이 만든 스와이프가 지나가는 세로 통로의 가로 위치 */
    private float laneX() {
        return screenSize().widthPixels * 0.12f;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addCatchers() {
        if (catchL != null || wm == null) return;
        boolean hadButtons = overlay != null;
        if (hadButtons) removeOverlay();          // 버튼이 투명 창보다 위에 오도록 나중에 다시 띄움
        catchL = new View(this);
        catchR = new View(this);
        catchLpL = catcherParams();
        catchLpR = catcherParams();
        catchL.setOnTouchListener((v, e) -> onCatch(e));
        catchR.setOnTouchListener((v, e) -> onCatch(e));
        // S펜이 다가오면(호버) 투명 창을 치워 펜이 바로 앱에 닿게 함. 리모컨을 다시 쓰면 되살아남
        View.OnHoverListener pen = (v, e) -> {
            if (isBuiltInPen(e)) penHoldCatchers();
            return false;
        };
        catchL.setOnHoverListener(pen);
        catchR.setOnHoverListener(pen);
        try {
            wm.addView(catchL, catchLpL);
            wm.addView(catchR, catchLpR);
        } catch (Exception ex) {
            catchL = catchR = null;
        }
        catching = false;
        setCatching(true);
        if (hadButtons) showOverlay();
    }

    private void removeCatchers() {
        handler.removeCallbacks(recatch);
        if (catchL != null) { try { wm.removeView(catchL); } catch (Exception ignored) { } }
        if (catchR != null) { try { wm.removeView(catchR); } catch (Exception ignored) { } }
        catchL = catchR = null;
        catching = false;
    }

    private WindowManager.LayoutParams catcherParams() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    /** on: 통로만 빼고 화면 전체를 덮음 / off: 1px 감시 창(다른 곳 터치만 알아챔) */
    private void setCatching(boolean on) {
        if (catchL == null) return;
        catching = on;
        DisplayMetrics dm = screenSize();
        int lane = Math.round(laneX());
        int half = dp(18);
        if (on) {
            catchLpL.x = 0; catchLpL.y = 0;
            catchLpL.width = Math.max(1, lane - half); catchLpL.height = dm.heightPixels;
            catchLpR.x = lane + half; catchLpR.y = 0;
            catchLpR.width = Math.max(1, dm.widthPixels - lane - half); catchLpR.height = dm.heightPixels;
        } else {
            catchLpL.x = 0; catchLpL.y = 0; catchLpL.width = 1; catchLpL.height = 1;
            catchLpR.x = 0; catchLpR.y = 0; catchLpR.width = 1; catchLpR.height = 1;
        }
        try {
            wm.updateViewLayout(catchL, catchLpL);
            wm.updateViewLayout(catchR, catchLpR);
        } catch (Exception ignored) { }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (catchL != null) setCatching(catching);   // 화면 회전 등
    }

    /** 외부 기기(블루투스)에서 온 터치 = 리모컨 */
    private static boolean isRemote(MotionEvent e) {
        InputDevice d = e.getDevice();
        if (d == null || d.isVirtual()) return false;
        if (Build.VERSION.SDK_INT >= 29 && !d.isExternal()) return false;
        int src = e.getSource();
        return (src & InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
                || (src & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN;
    }

    private boolean onCatch(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_OUTSIDE) {
            onOutside(e);
            return false;
        }
        if (a == MotionEvent.ACTION_DOWN) {
            curIsRemote = isRemote(e);
            fingerPts.clear();
            fingerDownTime = e.getEventTime();
            penStroke = !curIsRemote && isBuiltInPen(e);
        }
        if (a != MotionEvent.ACTION_MOVE) logMotion("catch", e);
        if (penStroke) {                           // 호버 없이 바로 닿은 S펜: 이번 획은 버리고 투명 창을 치움
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) penHoldCatchers();
            return true;
        }
        float ox = e.getRawX() - e.getX(), oy = e.getRawY() - e.getY();
        if (curIsRemote) {
            MotionEvent c = MotionEvent.obtain(e);
            c.offsetLocation(ox, oy);              // 창 기준 → 화면 기준 좌표
            onRemoteMotion(c);
            c.recycle();
            return true;
        }
        // 손가락(또는 기기 자체 펜): 기록했다가 손을 떼면 그대로 재생
        for (int h = 0; h < e.getHistorySize(); h++) {
            fingerPts.add(new float[]{e.getHistoricalX(h) + ox, e.getHistoricalY(h) + oy,
                    e.getHistoricalEventTime(h) - fingerDownTime});
        }
        fingerPts.add(new float[]{e.getX() + ox, e.getY() + oy, e.getEventTime() - fingerDownTime});
        if (a == MotionEvent.ACTION_UP) {
            ArrayList<float[]> pts = new ArrayList<>(fingerPts);
            fingerPts.clear();
            holdFinger();
            setCatching(false);
            handler.postDelayed(() -> replayNow(pts), 60);
        } else if (a == MotionEvent.ACTION_CANCEL) {
            fingerPts.clear();
        }
        return true;
    }

    /** 감시 창이 알아챈 다른 곳의 터치 */
    private void onOutside(MotionEvent e) {
        long t = e.getEventTime();
        if (t == lastOutsideTime) return;          // 창 두 개가 같은 터치를 각각 알림
        lastOutsideTime = t;
        InputDevice d = e.getDevice();
        if (d == null || d.isVirtual()) return;    // 이 앱이 만든 스와이프
        if (isRemote(e)) {
            fingerHoldUntil = 0;
            if (!catching) setCatching(true);      // 리모컨을 다시 쓰기 시작함 → 다음 신호부터 가로챔
        } else if (!catching) {
            holdFinger();                          // 손가락으로 계속 조작 중
        }
    }

    private boolean penStroke = false;

    /** S펜을 쓰는 동안은 리모컨을 다시 쓸 때까지 투명 창을 치워 둔다 */
    private void penHoldCatchers() {
        if (catching) DebugLog.log("catchers off for pen");
        fingerHoldUntil = Long.MAX_VALUE / 4;
        handler.removeCallbacks(recatch);
        if (catching) setCatching(false);
    }

    private void holdFinger() {
        fingerHoldUntil = android.os.SystemClock.uptimeMillis() + FINGER_HOLD_MS;
        handler.removeCallbacks(recatch);
        handler.postDelayed(recatch, FINGER_HOLD_MS);
    }

    private final ArrayList<float[]> remotePoints = new ArrayList<>(); // x, y, time(ms)
    private long remoteDownTime;

    @Override
    public void onMotionEvent(MotionEvent e) {
        logMotion("a11y", e);
        if (isBuiltInPen(e)) {                     // S펜: 가로채지 말고 앱에 보내기
            enterPenMode();
            return;
        }
        if (penMode) {                             // (15+) 보기만 하는 중에 리모컨을 씀 → 이 신호는 그대로 가고, 다음부터 가로챔
            if (isRemote(e) && e.getActionMasked() == MotionEvent.ACTION_UP) remoteSeenInPenMode(0);
            return;
        }
        if (waitRemoteDown) {
            if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return;
            waitRemoteDown = false;
        }
        onRemoteMotion(e);
    }

    private int skippedMoves = 0;

    /** 움직임 로그: 누름/뗌/호버 시작·끝만 적고, 그 사이 움직임은 개수만 센다 */
    private void logMotion(String where, MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_HOVER_MOVE) { skippedMoves++; return; }
        InputDevice d = e.getDevice();
        DebugLog.log(where + " " + MotionEvent.actionToString(a) + " src=0x" + Integer.toHexString(e.getSource())
                + " tool=" + e.getToolType(0) + " (" + Math.round(e.getRawX()) + "," + Math.round(e.getRawY()) + ")"
                + " moves=" + skippedMoves + " dev=" + (d == null ? "null" : d.getName()
                + (Build.VERSION.SDK_INT >= 29 ? (d.isExternal() ? " ext" : " int") : ""))
                + " pen=" + penMode);
        skippedMoves = 0;
    }

    private void onRemoteMotion(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                remotePoints.clear();
                remoteDownTime = e.getEventTime();
                sideFired = false;
                addRemotePoint(e);
                break;
            case MotionEvent.ACTION_MOVE:
                addRemotePoint(e);
                if (!sideFired) checkEarlySide();
                break;
            case MotionEvent.ACTION_UP:
                addRemotePoint(e);
                if (sideFired) { sideFired = false; remotePoints.clear(); }   // 이미 처리함
                else handleRemoteGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                remotePoints.clear();
                break;
            default:
                break;
        }
    }

    private boolean sideFired = false;

    /**
     * 좌/우 버튼은 첫 걸음부터 가로로만 움직인다(세로 0). 신호가 끝날 때까지 기다렸다가 다시 재생하면
     * 한 박자 늦으므로, 첫 걸음에서 바로 알아채고 같은 방향 스와이프를 곧장 보낸다.
     */
    private void checkEarlySide() {
        if (remotePoints.size() < 2) return;
        float[] f = remotePoints.get(0);
        float[] l = remotePoints.get(remotePoints.size() - 1);
        float dx = l[0] - f[0], dy = l[1] - f[1];
        if (Math.abs(dx) < dp(3) || Math.abs(dy) > 1.5f) return;
        sideFired = true;
        if (comboSide(dx)) {
            // 가운데 → 왼쪽: 댓글 / 가운데 → 오른쪽: 2배속 (왼쪽 버튼은 손가락을 오른쪽으로 끄는 신호)
            disarmCombo(false);
            // 가운데 버튼 한 번에 이미 그 기능을 실행했으면 이어진 좌/우는 무시
            if (dx > 0) runShortcut(SC_COMMENT_ACTION);
            else comboRight();
            return;
        }
        disarmCombo(true);
        if (sideShortcut(dx)) return;
        final float x0 = f[0], y0 = f[1];
        final boolean toRight = dx > 0;
        if (speedOn) {
            stopSpeed();
            handler.postDelayed(() -> sideSwipe(x0, y0, toRight), 60);
        } else {
            sideSwipe(x0, y0, toRight);
        }
    }

    private void sideSwipe(float x0, float y0, boolean toRight) {
        DisplayMetrics dm = screenSize();
        float dist = dm.widthPixels * 0.6f;
        float x1 = Math.max(2, Math.min(dm.widthPixels - 2, toRight ? x0 + dist : x0 - dist));
        ArrayList<float[]> pts = new ArrayList<>();
        pts.add(new float[]{x0, y0, 0});
        pts.add(new float[]{(x0 + x1) / 2f, y0, 40});
        pts.add(new float[]{x1, y0, 80});
        replay(pts);
    }

    private void addRemotePoint(MotionEvent e) {
        for (int h = 0; h < e.getHistorySize(); h++) {
            remotePoints.add(new float[]{e.getHistoricalX(h), e.getHistoricalY(h),
                    e.getHistoricalEventTime(h) - remoteDownTime});
        }
        remotePoints.add(new float[]{e.getX(), e.getY(), e.getEventTime() - remoteDownTime});
    }

    // MITER TOONER 신호 분석 결과: 리모컨 스와이프는 항상 '같은 크기의 7걸음'으로 이루어진다.
    // 한 걸음 크기(리모컨 좌표 0~4095 기준)
    // - 위/아래 버튼: 약 37 (36~39)
    // - 휠: 단위 수 × 약 16 (휠 한 칸 = 2단위 = 32, 빨리 돌리면 여러 단위가 한 번에 몰려 옴)
    // 커서가 화면 끝 근처에 있으면 뒤쪽 걸음이 화면 끝에 막혀 잘리므로,
    // 전체 이동량이 아니라 '가장 큰 한 걸음'으로 종류와 칸 수를 판별한다.
    // (실측) 휠의 한 걸음은 항상 '16 × 단위 수 ± 1', 버튼은 36~39 이고
    // 화면 끝에서 줄어들어도 16의 배수에서 벗어난 값(예: 34)이 섞인다.
    private static final float REMOTE_RANGE = 4096f;   // 리모컨 좌표 범위
    private static final int WHEEL_STEP_UNIT = 16;

    /** 모든 걸음이 같은 16의 배수(±1.5)인지 = 잘리지 않은 정상 휠 신호인지 */
    private static boolean cleanWheel(ArrayList<Float> stepsRaw, int k) {
        for (float s : stepsRaw) {
            if (Math.abs(s - k * WHEEL_STEP_UNIT) > 1.5f) return false;
        }
        return true;
    }

    /** 잘리지 않은 정상 버튼 신호인지 (걸음이 모두 35~40) */
    private static boolean cleanButton(ArrayList<Float> stepsRaw) {
        for (float s : stepsRaw) {
            if (s < 34.5f || s > 40.5f) return false;
        }
        return true;
    }

    /**
     * 확실한 버튼 신호인지: 걸음 모양(35~40) + 전체 이동량이 정확히 260.
     * (화면 끝에서 잘린 빠른 휠은 걸음이 비슷해도 전체가 256 등으로 달라서 구분된다)
     */
    private static boolean exactButton(ArrayList<Float> stepsRaw, float totalRaw) {
        return cleanButton(stepsRaw) && Math.abs(totalRaw - 260f) <= 2f;
    }

    /** @return 휠이면 단위 수(1 이상), 버튼이면 0 */
    private static int wheelUnits(ArrayList<Float> stepsRaw) {
        if (stepsRaw.isEmpty()) return 0;
        ArrayList<Float> sorted = new ArrayList<>(stepsRaw);
        java.util.Collections.sort(sorted);
        float median = sorted.get(sorted.size() / 2);
        int k = Math.round(median / WHEEL_STEP_UNIT);
        if (k < 1) return 0;
        // 버튼의 걸음은 최대 39 정도. 그보다 확실히 크면 무조건 휠
        // (아주 빠르게 돌리면 리모컨이 최대치에서 잘린 값(예: 187)을 보내 16의 배수가 아닐 수 있음)
        if (median >= 44) return k;
        for (float s : stepsRaw) {
            if (Math.abs(s - k * WHEEL_STEP_UNIT) > 1.5f) return 0;
        }
        return k;
    }

    private int lastWheelDir = 0;          // +1: 위 내용 보기, -1: 아래 내용 보기
    private long lastWheelTime = 0;
    private int wheelChain = 0;           // 같은 방향 휠 신호가 짧은 간격으로 이어진 횟수
    private int edgeChain = 0;            // 화면 끝에서 잘린 신호가 연달아 온 횟수
    private boolean lastAmbiguous = false;
    private int lastSignalDir = 0;        // 리모컨 세로 신호(버튼/휠 공통) 마지막 방향·시각
    private long lastSignalTime = 0;
    private float pendingWheelPx = 0;      // 스와이프 중에 들어온 휠 이동량(부호 = 방향)

    private void handleRemoteGesture() {
        if (remotePoints.isEmpty()) return;
        float[] first = remotePoints.get(0);
        float[] last = remotePoints.get(remotePoints.size() - 1);
        float dx = last[0] - first[0];
        float dy = last[1] - first[1];

        float h = screenSize().heightPixels;
        // 걸음별 세로 이동량(리모컨 좌표 단위, 크기만)
        ArrayList<Float> stepsRaw = new ArrayList<>();
        for (int i = 1; i < remotePoints.size(); i++) {
            float s = Math.abs(remotePoints.get(i)[1] - remotePoints.get(i - 1)[1]) * REMOTE_RANGE / h;
            if (s >= 0.5f) stepsRaw.add(s);
        }

        boolean isTap = stepsRaw.isEmpty() && Math.abs(dx) < dp(4) && Math.abs(dy) < dp(4);
        boolean isSide = Math.abs(dx) >= dp(4) && Math.abs(dy) < Math.abs(dx) * 1.5f;
        if (isSide && comboSide(dx)) {
            // 가운데 → 왼쪽: 댓글 / 가운데 → 오른쪽: 2배속
            // (왼쪽 버튼은 손가락을 오른쪽으로 끄는 신호(dx > 0), 오른쪽 버튼은 반대)
            disarmCombo(false);
            remotePoints.clear();
            if (dx > 0) runShortcut(SC_COMMENT_ACTION);
            else comboRight();
            return;
        }
        if (isSide && sideShortcutOn(dx)) {
            disarmCombo(true);
            remotePoints.clear();
            sideShortcut(dx);
            return;
        }
        if (isTap && shortcutActive()
                && android.os.SystemClock.uptimeMillis() - lastCenterTime < 3000) {
            // 가운데 버튼을 오래 누르면 리모컨이 탭을 빠르게 여러 번 보낸다 → 두 번 탭 = '좋아요'가 되므로 버린다
            remotePoints.clear();
            return;
        }
        disarmCombo(true);                      // 다른 버튼 → 가운데 버튼은 원래 기능대로
        if (speedOn) {
            // 2배속 누르기를 먼저 놓고, 조금 뒤에 이 신호를 처리한다
            final ArrayList<float[]> keep = new ArrayList<>(remotePoints);
            remotePoints.clear();
            stopSpeed();
            handler.postDelayed(() -> { remotePoints.clear(); remotePoints.addAll(keep); handleRemoteGesture(); }, 80);
            return;
        }

        // 인스타 댓글 창이 반쯤(약 60%) 내려온 상태에서 위 버튼 → 댓글 창 닫기
        // (전체 화면일 때 위 버튼을 누르면 인스타그램이 먼저 창을 반쯤 줄이고, 한 번 더 누르면 닫힌다)
        boolean igButton = "com.instagram.android".equals(currentPkg)
                && !stepsRaw.isEmpty() && Math.abs(dy) >= dp(4) && Math.abs(dy) >= Math.abs(dx) * 1.5f;
        if (igButton && dy > 0) {
            float rawTotal = Math.abs(dy) * REMOTE_RANGE / h;
            if (wheelUnits(stepsRaw) == 0 && exactButton(stepsRaw, rawTotal) && igCommentSheetLowered()) {
                remotePoints.clear();
                DebugLog.log("comments: lowered sheet + up -> back");
                performGlobalAction(GLOBAL_ACTION_BACK);
                return;
            }
        }

        if (stepsRaw.isEmpty() || Math.abs(dy) < dp(4) || Math.abs(dy) < Math.abs(dx) * 1.5f) {
            // 탭·좌우 스와이프 등 다른 버튼은 원래 움직임 그대로 다시 재생한다
            // (신호를 다 받은 뒤 재생하므로, 늦어지는 만큼 재생은 두 배 빠르게)
            replay(faster(remotePoints));
            remotePoints.clear();
            return;
        }
        remotePoints.clear();

        boolean showAbove = dy > 0;   // 손가락이 아래로 = 위쪽 내용 보기
        int units = wheelUnits(stepsRaw);
        // 커서가 화면 끝 근처에서 빠르게 돌리면, 휠 신호가 최대치에서 잘려 버튼 신호와 거의 같은 모양이 된다.
        // 모양으로는 구분이 안 되므로 타이밍으로 판단: 직전 신호(같은 방향)에서 짧은 시간 안에
        // 버튼처럼 생긴 신호가 또 오면 '빠르게 돌리는 중인 휠'로 본다.
        long nowMs = android.os.SystemClock.uptimeMillis();
        int sigDir = showAbove ? 1 : -1;
        boolean chained = sigDir == lastSignalDir && nowMs - lastSignalTime < Prefs.EDGE_CHAIN_MS;
        lastSignalDir = sigDir;
        lastSignalTime = nowMs;
        int edgeUnits = 2 * prefs.getInt(Prefs.EDGE_TICKS, Prefs.DEF_EDGE_TICKS);   // 2단위 = 1칸
        boolean edgeFix = prefs.getBoolean(Prefs.EDGE_FIX, true);

        // 화면 끝에 막혀 '잘린' 작은 신호는 실제로 몇 칸 돌렸는지 알 수 없다
        // (맨 위에서는 2칸이든 5칸이든 똑같이 잘려서 들어옴).
        // → 보이는 만큼만 이동하고 가속하지 않다가, 잘린 신호가 연달아 이어질 때만 '빠르게'로 본다.
        boolean ambiguous = false;
        float totalRaw = Math.abs(dy) * REMOTE_RANGE / h;
        if (units == 0 && exactButton(stepsRaw, totalRaw)) {
            // 확실한 버튼 → 연달아 빠르게 눌러도 항상 버튼으로 처리
        } else if (units == 0
                && prefs.getBoolean(Prefs.WHEEL_TIMING, true)) {
            // [커서 위치 무시 방식] 확실한 버튼 신호가 아니면(화면 끝에서 잘린 신호) 휠로 본다
            ambiguous = true;
            units = 2;
        } else if (units == 0 && chained && edgeFix) {
            // [신호 길이 기준 방식] 버튼처럼 생긴 신호가 연달아 옴 = 잘린 휠
            ambiguous = true;
            units = 2;
        } else if (units > 0 && !cleanWheel(stepsRaw, units) && medianOf(stepsRaw) < 100) {
            // 휠 신호인데 걸음이 16의 배수가 아님 = 잘림. 걸음이 크면(리모컨 최대치에서 잘린 경우)
            // 그 자체로 빠르게 돌린 게 확실하므로 그대로 두고, 작은 것만 판단 보류
            ambiguous = true;
        }
        if (ambiguous) {
            edgeChain = (chained && lastAmbiguous) ? edgeChain + 1 : 0;
        } else {
            edgeChain = 0;
        }
        lastAmbiguous = ambiguous;
        boolean edgeFast = ambiguous && edgeFix
                && edgeChain >= prefs.getInt(Prefs.EDGE_CHAIN_COUNT, Prefs.DEF_EDGE_CHAIN_COUNT) - 1;
        if (edgeFast) units = Math.max(units, edgeUnits);
        boolean isButton = units == 0;
        if (isButton) {
            // '상하 버튼으로 위/아래 넘기기'를 끄면 리모컨 상하 버튼으로는 넘기지 않는다
            if (!prefs.getBoolean(Prefs.KEY_UPDOWN, Prefs.DEF_KEY_UPDOWN)) return;
            swipe(showAbove,
                    prefs.getInt(Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE),
                    prefs.getInt(Prefs.REMOTE_DURATION, Prefs.DEF_REMOTE_DURATION));
            return;
        }
        // 휠을 한 칸(딸깍) 돌리면 리모컨은 2단위를 보낸다 → 2단위 = 1칸
        handleWheel(showAbove, Math.max(1, Math.round(units / 2f)), h, ambiguous && !edgeFast, edgeFast);
    }

    private static float medianOf(ArrayList<Float> v) {
        ArrayList<Float> sorted = new ArrayList<>(v);
        java.util.Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    /**
     * @param noSizeFast 신호 크기로는 '빠르게'를 판단하지 않음(화면 끝에서 잘려 칸 수를 모르는 신호)
     * @param forceFast  무조건 '빠르게'(잘린 신호가 연달아 이어짐)
     */
    private void handleWheel(boolean showAbove, int ticks, float screenH,
                             boolean noSizeFast, boolean forceFast) {
        if (prefs.getBoolean(Prefs.WHEEL_INVERT, false)) showAbove = !showAbove;
        int dir = showAbove ? 1 : -1;
        long now = android.os.SystemClock.uptimeMillis();

        // 반대 방향 튐 무시: 직전과 반대 방향 신호가 짧은 시간 안에 오면 버린다
        if (prefs.getBoolean(Prefs.WHEEL_DEBOUNCE, true)
                && lastWheelDir != 0 && dir != lastWheelDir
                && now - lastWheelTime < Prefs.WHEEL_DEBOUNCE_MS) {
            return;
        }
        // '빠르게 계속 돌리는 중'인지 판단용: 같은 방향 신호가 일정한 간격으로 몇 번 이어졌는지
        // (실측: 빠르게 계속 돌리면 0.24~0.45초 간격, 한 칸씩 꾸준히 돌리면 0.45~0.65초,
        //  '두 번 → 쉬고'는 0.25~0.30초 두 번 뒤 0.54초 이상 쉼)
        long gap = now - lastWheelTime;
        int need = prefs.getInt(Prefs.WHEEL_FAST_CHAIN, Prefs.DEF_WHEEL_FAST_CHAIN);
        boolean alreadyFast = wheelChain >= need - 1;
        if (dir == lastWheelDir && alreadyFast && gap < Prefs.WHEEL_FAST_STAY_MS) {
            wheelChain++;                        // 이미 '빠르게' 중이면 조금 느려져도 유지
        } else if (dir == lastWheelDir && gap < Prefs.WHEEL_FAST_ENTER_MS) {
            wheelChain++;                        // 빠르게 돌릴 때의 간격
        } else {
            wheelChain = 0;                      // 쉬었거나, 한 칸씩 꾸준히 돌리는 중
        }
        lastWheelDir = dir;
        lastWheelTime = now;

        float accel = prefs.getInt(Prefs.WHEEL_ACCEL, Prefs.DEF_WHEEL_ACCEL) / 100f;
        float mult;
        int maxTicks;
        if (prefs.getBoolean(Prefs.WHEEL_TIMING, true)) {
            // [커서 위치 무시 방식] 신호 길이(커서 위치에 따라 잘림)는 보지 않고 타이밍만 쓴다.
            // - 신호 하나 = 한 칸
            // - '빠르게 판단 기준'(기본 4번) 이상 빠르게 돌릴 때의 간격으로 이어지면 '빠르게 돌림' → 정한 칸 수 + 가속
            // (실측: 한두 칸씩 돌리면 2개 뒤 1초 가까이 쉬고, 빠르게 돌리면 0.4~0.5초마다 계속 온다)
            // 신호가 잘리지 않았으면 ticks 는 실제로 돌린 칸 수(정확). 잘렸으면 앞에서 추정한 값.
            // '빠르게' = (신호 하나에 '빠르게 판단 칸 수' 이상) 또는 (빠른 간격으로 연달아 이어짐)
            int sizeMin = prefs.getInt(Prefs.WHEEL_ACCEL_MIN, Prefs.DEF_WHEEL_ACCEL_MIN);
            boolean fast = forceFast || (!noSizeFast && ticks >= sizeMin) || wheelChain >= need - 1;
            int fastTicks = prefs.getInt(Prefs.WHEEL_FAST_TICKS, Prefs.DEF_WHEEL_FAST_TICKS);
            ticks = fast ? Math.max(ticks, fastTicks) : ticks;
            mult = fast ? 1f + accel : 1f;
            maxTicks = Math.max(ticks, prefs.getInt(Prefs.WHEEL_MAX, Prefs.DEF_WHEEL_MAX));
            ticks = Math.min(ticks, maxTicks);
        } else {
            // [신호 길이 기준 방식] 리모컨은 빨리 돌리면 신호 하나에 여러 칸(4~6칸)을 몰아서 보낸다.
            // 신호 하나의 칸 수가 '가속 기준' 이상이면 가속.
            int accelMin = prefs.getInt(Prefs.WHEEL_ACCEL_MIN, Prefs.DEF_WHEEL_ACCEL_MIN);
            mult = (forceFast || (!noSizeFast && ticks >= accelMin)) ? 1f + accel : 1f;
            maxTicks = prefs.getInt(Prefs.WHEEL_MAX, Prefs.DEF_WHEEL_MAX);
            ticks = Math.min(ticks, maxTicks);
        }
        float stepPx = screenH * prefs.getInt(Prefs.WHEEL_STEP, Prefs.DEF_WHEEL_STEP) / 100f;
        float px = ticks * stepPx * mult;
        // 대기 중인 이동량 상한: 최대 칸 수 × 가속
        float maxPending = maxTicks * stepPx * (1f + accel);

        if (gestureRunning) {
            // 진행 중인 스와이프가 끝나면 이어서 처리
            float next = pendingWheelPx + dir * px;
            pendingWheelPx = Math.max(-maxPending, Math.min(maxPending, next));
            return;
        }
        runWheel(dir * px);
    }

    /** 한 번의 스와이프는 화면의 80%까지만 가능하므로, 그보다 길면 나눠서 이어서 실행한다. */
    private void runWheel(float signedPx) {
        pendingWheelPx = 0;
        if (Math.abs(signedPx) < 1) return;
        float chunkMax = screenSize().heightPixels * 0.8f;
        float chunk = Math.signum(signedPx) * Math.min(Math.abs(signedPx), chunkMax);
        pendingWheelPx = signedPx - chunk;
        signedPx = chunk;
        boolean showAbove = signedPx > 0;
        float dist = Math.abs(signedPx);
        long duration = prefs.getInt(Prefs.WHEEL_DURATION, Prefs.DEF_WHEEL_DURATION);
        boolean precise = prefs.getBoolean(Prefs.WHEEL_PRECISE, false);
        // 휠은 리모컨 커서·다른 설정과 상관없이 항상 화면 가운데에서
        swipeCentered(showAbove, dist, duration, precise, 50, 50);
    }

    private static ArrayList<float[]> faster(ArrayList<float[]> pts) {
        ArrayList<float[]> out = new ArrayList<>();
        for (float[] p : pts) out.add(new float[]{p[0], p[1], p[2] / 2f});
        return out;
    }

    private void replay(ArrayList<float[]> pts) {
        if (catchL != null && catching) {
            // 투명 창이 재생된 터치를 다시 받지 않도록 잠깐 치웠다가 되살린다
            setCatching(false);
            long dur = Math.max(10, (long) pts.get(pts.size() - 1)[2]);
            handler.postDelayed(() -> replayNow(pts), 60);
            handler.removeCallbacks(recatch);
            handler.postDelayed(recatch, dur + 300);
            return;
        }
        replayNow(pts);
    }

    private void replayNow(ArrayList<float[]> pts) {
        if (pts.isEmpty()) return;
        Path path = new Path();
        float[] p0 = pts.get(0);
        path.moveTo(Math.max(0, p0[0]), Math.max(0, p0[1]));
        for (int i = 1; i < pts.size(); i++) {
            path.lineTo(Math.max(0, pts.get(i)[0]), Math.max(0, pts.get(i)[1]));
        }
        long duration = Math.max(10, (long) pts.get(pts.size() - 1)[2]);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
                .build();
        dispatchGesture(g, null, handler);
    }

    @Override
    public void onDestroy() {
        removeOverlay();
        removeCatchers();
        removePenWatch();
        handler.removeCallbacks(leavePen);
        DebugLog.log("service destroyed");
        if (devListener != null) {
            try {
                ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(devListener);
            } catch (Exception ignored) { }
            devListener = null;
        }
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (displayListener != null) {
            try {
                ((android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE))
                        .unregisterDisplayListener(displayListener);
            } catch (Exception ignored) { }
            displayListener = null;
        }
        if (screenReceiver != null) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) { }
            screenReceiver = null;
        }
        instance = null;
        SwipeWidget.updateAll(this);
        Prefs.get(this).edit().putLong(Prefs.SERVICE_STATE, System.currentTimeMillis()).apply();   // 설정 화면 갱신용
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        if (key == null) return;
        switch (key) {
            case Prefs.VISIBLE:
                applyOverlayVisibility();
                break;
            case Prefs.REMOTE:
            case Prefs.REMOTE_LEGACY:
                applyRemoteSetting();
                applyOverlayVisibility();
                break;
            case Prefs.SIZE:
            case Prefs.ALPHA:
            case Prefs.COLOR:
            case Prefs.SIDE_BUTTONS:
            case Prefs.UPDOWN_BUTTONS:
                if (overlay != null) { removeOverlay(); showOverlay(); }
                break;
            default:
                break;
        }
    }

    // ---------------------------------------------------------------- overlay

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void showOverlay() {
        if (overlay != null || wm == null) return;

        int size = dp(prefs.getInt(Prefs.SIZE, Prefs.DEF_SIZE));
        float alpha = prefs.getInt(Prefs.ALPHA, Prefs.DEF_ALPHA) / 100f;

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setAlpha(alpha);

        int color = Prefs.color(this);
        boolean ud = upDownButtonsOn(), side = sideButtonsOn();
        if (!ud && !side) ud = true;               // 둘 다 끄지는 못하게 화면에서 막지만, 혹시 그래도 ▲ ▼는 보인다
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(size, size);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(size, size);
        blp2.topMargin = dp(8);
        TextView up = null, down = null;
        if (ud) {
            up = makeButton("▲", size, color);
            down = makeButton("▼", size, color);
            attachTouch(up, DIR_UP);
            attachTouch(down, DIR_DOWN);
        }
        if (side) {
            TextView left = makeButton("◀", size, color);
            TextView right = makeButton("▶", size, color);
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(size, size);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(size, size);
            rlp.leftMargin = dp(8);
            mid.addView(left, llp);
            mid.addView(right, rlp);
            attachTouch(left, DIR_LEFT);
            attachTouch(right, DIR_RIGHT);
            if (ud) {
                // 십자 모양: ▲ / ◀ ▶ / ▼
                blp.gravity = Gravity.CENTER_HORIZONTAL;
                blp2.gravity = Gravity.CENTER_HORIZONTAL;
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = dp(8);
                overlay.addView(up, blp);
                overlay.addView(mid, mlp);
                overlay.addView(down, blp2);
            } else {
                // 좌우 버튼만: ◀ ▶ 한 줄
                overlay.addView(mid);
            }
        } else {
            overlay.addView(up, blp);
            overlay.addView(down, blp2);
        }

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = screenSize();
        // 처음 위치: 화면 오른쪽 끝에서 23dp 안쪽, 세로는 화면 높이의 약 50% 지점(버튼 위쪽 끝 기준)
        lp.x = prefs.getInt(Prefs.POS_X, dm.widthPixels - size - dp(23));
        lp.y = prefs.getInt(Prefs.POS_Y, Math.round(dm.heightPixels * 0.5013f));
        clampPosition();

        try {
            wm.addView(overlay, lp);
        } catch (Exception e) {
            overlay = null;
        }
    }

    private void removeOverlay() {
        if (overlay != null && wm != null) {
            try { wm.removeView(overlay); } catch (Exception ignored) { }
        }
        overlay = null;
    }

    private TextView makeButton(String label, int size, int color) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(Prefs.contrastColor(color));
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.42f);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        bg.setStroke(dp(2), Prefs.contrastColor(color) == Color.WHITE ? 0x66FFFFFF : 0x44000000);
        b.setBackground(bg);
        b.setElevation(dp(4));
        return b;
    }

    private static final int DIR_UP = 0, DIR_DOWN = 1, DIR_LEFT = 2, DIR_RIGHT = 3;

    private boolean upDownButtonsOn() {
        return prefs.getBoolean(Prefs.UPDOWN_BUTTONS, Prefs.DEF_UPDOWN_BUTTONS);
    }

    private boolean sideButtonsOn() {
        return prefs.getBoolean(Prefs.SIDE_BUTTONS, Prefs.DEF_SIDE_BUTTONS);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachTouch(View v, int dir) {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        v.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        dragging = false;
                        view.setScaleX(0.9f);
                        view.setScaleY(0.9f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > slop * 2 || Math.abs(dy) > slop * 2)) {
                            dragging = true;
                        }
                        if (dragging && overlay != null) {
                            lp.x = startX + Math.round(dx);
                            lp.y = startY + Math.round(dy);
                            clampPosition();
                            try { wm.updateViewLayout(overlay, lp); } catch (Exception ignored) { }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        if (dragging) {
                            prefs.edit().putInt(Prefs.POS_X, lp.x).putInt(Prefs.POS_Y, lp.y).apply();
                        } else {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                            if (dir == DIR_LEFT || dir == DIR_RIGHT) swipeSide(dir == DIR_LEFT);
                            else swipe(dir == DIR_UP);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void clampPosition() {
        if (overlay == null && lp == null) return;
        DisplayMetrics dm = screenSize();
        int size = dp(prefs.getInt(Prefs.SIZE, Prefs.DEF_SIZE));
        boolean sides = sideButtonsOn(), ud = upDownButtonsOn() || !sides;
        int w = sides ? size * 2 + dp(8) : size;
        int h = sides ? (ud ? size * 3 + dp(16) : size) : size * 2 + dp(8);
        lp.x = Math.max(0, Math.min(lp.x, dm.widthPixels - w));
        lp.y = Math.max(0, Math.min(lp.y, dm.heightPixels - h));
    }

    @SuppressWarnings("deprecation")
    private DisplayMetrics screenSize() {
        DisplayMetrics dm = new DisplayMetrics();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect b = wm.getCurrentWindowMetrics().getBounds();
            dm.widthPixels = b.width();
            dm.heightPixels = b.height();
        } else {
            wm.getDefaultDisplay().getRealMetrics(dm);
        }
        return dm;
    }

    // ---------------------------------------------------------------- gesture

    /**
     * @param showAbove true(▲): 위쪽 내용을 보기 위해 손가락을 아래로 끈다.
     *                  false(▼): 아래쪽 내용을 보기 위해 손가락을 위로 끈다.
     */
    private void swipe(boolean showAbove) {
        swipe(showAbove,
                prefs.getInt(Prefs.DISTANCE, Prefs.DEF_DISTANCE),
                prefs.getInt(Prefs.DURATION, Prefs.DEF_DURATION));
    }

    /** 스와이프 중에 누른 버튼은 버리지 않고 줄 세워 두었다가 이어서 실행한다 */
    private final java.util.ArrayDeque<long[]> pendingSwipes = new java.util.ArrayDeque<>();
    private static final int MAX_PENDING_SWIPES = 5;

    private void swipe(boolean showAbove, int distancePercent, long duration) {
        if (speedOn) {
            stopSpeed();
            handler.postDelayed(() -> swipe(showAbove, distancePercent, duration), 80);
            return;
        }
        if (gestureRunning) {
            if (pendingSwipes.size() < MAX_PENDING_SWIPES) {
                pendingSwipes.add(new long[]{showAbove ? 1 : 0, distancePercent, duration});
            }
            return;
        }
        float h = screenSize().heightPixels;
        swipePx(showAbove, h * distancePercent / 100f, duration, false);
    }

    /**
     * @param precise true 면 스와이프 끝에서 잠깐 멈춘 뒤 손을 떼서 관성(플링) 없이 정확히 그 거리만 이동한다.
     */
    private void swipePx(boolean showAbove, float dist, long duration, boolean precise) {
        swipeCentered(showAbove, dist, duration, precise,
                prefs.getInt(Prefs.SWIPE_X, Prefs.DEF_SWIPE_X),
                prefs.getInt(Prefs.SWIPE_Y, Prefs.DEF_SWIPE_Y));
    }

    /** (xPercent, yPercent)를 중심으로 스와이프. 경로가 화면 밖으로 나가지 않게 중심을 옮긴다. */
    private void swipeCentered(boolean showAbove, float dist, long duration, boolean precise,
                               int xPercent, int yPercent) {
        DisplayMetrics dm = screenSize();
        int h = dm.heightPixels;
        float margin = 2;
        dist = Math.min(dist, h - margin * 2);
        float centerY = h * yPercent / 100f;
        centerY = Math.max(margin + dist / 2f, Math.min(h - margin - dist / 2f, centerY));
        float fromY = showAbove ? centerY - dist / 2f : centerY + dist / 2f;
        swipeFrom(showAbove, dist, duration, precise, dm.widthPixels * xPercent / 100f, fromY);
    }

    /** (x, fromY)에서 시작해 dist 만큼 스와이프. 화면 끝을 넘으면 그 앞에서 멈춘다. */
    private void swipeFrom(boolean showAbove, float dist, long duration, boolean precise,
                           float x, float fromY) {
        if (gestureRunning) return;
        if (catchL != null) { swipeFromAt(showAbove, dist, duration, precise, laneX(), fromY); return; }
        swipeFromAt(showAbove, dist, duration, precise, x, fromY);
    }

    private void swipeFromAt(boolean showAbove, float dist, long duration, boolean precise,
                             float x, float fromY) {
        int h = screenSize().heightPixels;
        float margin = 2;
        fromY = Math.max(margin, Math.min(h - margin, fromY));
        final float toY = Math.max(margin, Math.min(h - margin, showAbove ? fromY + dist : fromY - dist));
        if (Math.abs(toY - fromY) < 1) return;

        Path path = new Path();
        path.moveTo(x, fromY);
        path.lineTo(x, toY);

        final GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, duration, precise);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();

        // 제스처가 지나가는 길에 버튼이 있으면 버튼이 터치를 가로채므로, 그때만 잠시 터치 불가로 만든다.
        // (경로 밖에 있으면 스와이프 중에도 버튼을 계속 누를 수 있게 둔다)
        if (pathHitsOverlay(x, Math.min(fromY, toY), Math.max(fromY, toY))) {
            setOverlayTouchable(false);
        }
        gestureRunning = true;

        boolean sent = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription g) {
                if (!precise) { finishGesture(); return; }
                // 같은 자리에서 잠깐 멈췄다가 손을 뗀다 → 속도 0 → 관성 없음
                Path hold = new Path();
                hold.moveTo(x, toY);
                GestureDescription g2 = new GestureDescription.Builder()
                        .addStroke(stroke.continueStroke(hold, 0, 120, false)).build();
                boolean ok = dispatchGesture(g2, new GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription gd) { finishGesture(); }
                    @Override public void onCancelled(GestureDescription gd) { finishGesture(); }
                }, handler);
                if (!ok) finishGesture();
            }

            @Override
            public void onCancelled(GestureDescription g) { finishGesture(); }
        }, handler);

        if (!sent) {
            finishGesture();
        } else {
            // 혹시 콜백이 오지 않는 경우를 대비한 안전장치
            final int token = ++gestureToken;
            handler.postDelayed(() -> { if (token == gestureToken) finishGesture(); },
                    duration + 1500);
        }
    }

    private int gestureToken = 0;

    private boolean pathHitsOverlay(float x, float top, float bottom) {
        return rectHitsOverlay(x, top, x, bottom);
    }

    /** 스와이프가 지나가는 사각형(l~r, t~b)이 화면 위 버튼과 겹치는지 */
    private boolean rectHitsOverlay(float l, float t, float r, float b) {
        if (overlay == null || lp == null) return false;
        int pad = dp(12);
        float left = lp.x - pad, right = lp.x + overlay.getWidth() + pad;
        float oTop = lp.y - pad, oBottom = lp.y + overlay.getHeight() + pad;
        return r >= left && l <= right && b >= oTop && t <= oBottom;
    }

    /**
     * 좌우 스와이프(화면 위 ◀ ▶ 버튼).
     * @param showLeft true(◀): 왼쪽(이전) 내용을 보기 위해 손가락을 오른쪽으로 끈다.
     *                 false(▶): 오른쪽(다음) 내용을 보기 위해 손가락을 왼쪽으로 끈다.
     */
    private void swipeSide(boolean showLeft) {
        if (speedOn) {
            stopSpeed();
            handler.postDelayed(() -> swipeSide(showLeft), 80);
            return;
        }
        if (gestureRunning) {
            if (pendingSwipes.size() < MAX_PENDING_SWIPES) {
                pendingSwipes.add(new long[]{showLeft ? 2 : 3, 0, 0});
            }
            return;
        }
        DisplayMetrics dm = screenSize();
        float w = dm.widthPixels, margin = 2;
        float dist = Math.min(w * prefs.getInt(Prefs.SIDE_DISTANCE, Prefs.DEF_SIDE_DISTANCE) / 100f, w - margin * 2);
        float cx = w * prefs.getInt(Prefs.SWIPE_X, Prefs.DEF_SWIPE_X) / 100f;
        cx = Math.max(margin + dist / 2f, Math.min(w - margin - dist / 2f, cx));
        float y = dm.heightPixels * prefs.getInt(Prefs.SWIPE_Y, Prefs.DEF_SWIPE_Y) / 100f;
        float fromX = showLeft ? cx - dist / 2f : cx + dist / 2f;
        float toX = showLeft ? cx + dist / 2f : cx - dist / 2f;
        long duration = prefs.getInt(Prefs.DURATION, Prefs.DEF_DURATION);
        Path path = new Path();
        path.moveTo(fromX, y);
        path.lineTo(toX, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, duration)).build();

        // 안드로이드 13 이하 투명 창 방식: 가로 스와이프가 투명 창에 막히지 않게 잠깐 치운다
        boolean hideCatch = catchL != null && catching;
        if (hideCatch) {
            handler.removeCallbacks(recatch);
            setCatching(false);
        }
        if (rectHitsOverlay(Math.min(fromX, toX), y, Math.max(fromX, toX), y)) setOverlayTouchable(false);
        gestureRunning = true;
        final int token = ++gestureToken;
        Runnable done = () -> {
            if (token != gestureToken) return;
            if (hideCatch) {
                handler.removeCallbacks(recatch);
                handler.postDelayed(recatch, 300);
            }
            finishGesture();
        };
        handler.postDelayed(() -> {
            if (token != gestureToken) return;
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription gd) { done.run(); }
                @Override public void onCancelled(GestureDescription gd) { done.run(); }
            }, handler);
            if (!sent) done.run();
        }, hideCatch ? 60 : 0);
        handler.postDelayed(done, duration + 1600);   // 콜백이 오지 않는 경우를 대비한 안전장치
    }

    private void finishGesture() {
        if (!gestureRunning) return;
        gestureRunning = false;
        gestureToken++;
        setOverlayTouchable(true);
        if (pendingWheelPx != 0) {
            float p = pendingWheelPx;
            handler.post(() -> runWheel(p));
        } else if (!pendingSwipes.isEmpty()) {
            long[] s = pendingSwipes.poll();
            if (s[0] >= 2) handler.post(() -> swipeSide(s[0] == 2));
            else handler.post(() -> swipe(s[0] == 1, (int) s[1], s[2]));
        }
    }

    private void setOverlayTouchable(boolean touchable) {
        if (overlay == null || lp == null) return;
        if (touchable) {
            lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        try { wm.updateViewLayout(overlay, lp); } catch (Exception ignored) { }
    }
}
