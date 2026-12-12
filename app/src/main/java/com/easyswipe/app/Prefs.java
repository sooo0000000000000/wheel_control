package com.easyswipe.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 앱 설정값 모음. */
final class Prefs {
    static final String NAME = "settings";

    static final String DISTANCE = "distance";   // 화면 높이 대비 스와이프 거리(%)
    static final String DURATION = "duration";   // 스와이프에 걸리는 시간(ms) - 짧을수록 많이 넘어감
    static final String SIZE = "size";           // 버튼 크기(dp)
    static final String ALPHA = "alpha";         // 버튼 불투명도(%)
    static final String COLOR = "color";         // 버튼 색상(ARGB)
    static final String VISIBLE = "visible";     // 버튼 표시 여부(시작/종료)
    static final boolean DEF_REMOTE = true;
    static final String REMOTE = "remote";
    static final String REMOTE_LEGACY = "remote_legacy";
    static final String REMOTE_DISTANCE = "remote_distance";  // 리모컨용 스와이프 거리(%)
    static final String REMOTE_DURATION = "remote_duration";  // 리모컨용 스와이프 시간(ms)
    static final String WHEEL_STEP = "wheel_step";            // 휠 한 칸당 거리(화면 %)
    static final String WHEEL_MAX = "wheel_max";              // 한 번에 처리할 최대 칸 수
    static final String WHEEL_DURATION = "wheel_duration";    // 휠 스와이프 시간(ms)
    static final String WHEEL_DEBOUNCE = "wheel_debounce";    // 반대 방향 튐 무시
    static final String WHEEL_INVERT = "wheel_invert";        // 휠 방향 반대로
    static final String WHEEL_PRECISE = "wheel_precise";      // 관성 없이 딱 멈추기
    static final String EDGE_FIX = "edge_fix";                // 화면 끝에서 빠르게 돌린 휠 보정
    static final String EDGE_TICKS = "edge_ticks";            // 그때 몇 칸으로 볼지
    static final int DEF_EDGE_TICKS = 5;
    static final long EDGE_CHAIN_MS = 800;
    static final String EDGE_CHAIN_COUNT = "edge_chain_count"; // 잘린 신호가 이 횟수 이상 연달아 오면 '빠르게'
    static final int DEF_EDGE_CHAIN_COUNT = 3;
    static final String WHEEL_ACCEL = "wheel_accel";          // 연달아 돌릴 때 가속(%)
    static final String SWIPE_X = "swipe_x";                  // 스와이프 위치 가로(화면 %)
    static final String SWIPE_Y = "swipe_y";                  // 스와이프 위치 세로(화면 %)
    static final String LAST_TAB = "last_tab";                // 마지막으로 본 설정 탭
    static final String SERVICE_STATE = "service_state";      // 서비스 켜짐/꺼짐 알림용(값 자체는 의미 없음)
    static final String POS_X = "pos_x";

    // 릴스·쇼츠 단축 버튼: 인스타그램·유튜브에서 가운데 → 왼쪽(댓글)/오른쪽(2배속) 조합
    static final String TIP_CURSOR_HIDDEN = "tip_cursor_hidden"; // '커서는 가운데쯤' 팁을 닫음
    static final String SC_SPEED_ON = "sc_speed_on";          // 2배속(가운데 버튼) 사용
    static final String SC_CENTER_SPEED = "sc_center_speed";  // 가운데 버튼 한 번으로 2배속 켜기/끄기
    static final boolean DEF_SC_CENTER_SPEED = true;            // 기본: 가운데 버튼만 누르면 2배속
    static final String SC_COMMENT_ON = "sc_comment_on";      // 댓글 보기(가운데 → 왼쪽) 사용

    // 단축키 방식. 안드로이드 13 이하는 가운데 버튼(재생/일시정지 키)이 앱에 오지 않는 기기가 있어
    // (예: Boox 이북리더기) 좌/우 버튼 방식만 쓴다.
    static final String SC_SPEED_KEY = "sc_speed_key";        // 2배속: 0 가운데→오른쪽, 1 가운데만, 2 오른쪽만
    static final int SPEED_KEY_COMBO = 0, SPEED_KEY_CENTER = 1, SPEED_KEY_RIGHT = 2;
    static final String SC_COMMENT_KEY = "sc_comment_key";    // 댓글: 0 가운데→왼쪽, 1 왼쪽만
    static final int COMMENT_KEY_COMBO = 0, COMMENT_KEY_LEFT = 1;


    /** 가운데 버튼을 쓸 수 없는 기기(안드로이드 13 이하) */
    static boolean sideKeysOnly() {
        return android.os.Build.VERSION.SDK_INT < 34;
    }

    static int speedKey(SharedPreferences p) {
        if (sideKeysOnly()) return SPEED_KEY_RIGHT;
        // 예전 설정(가운데만 누르기 켜기/끄기)을 이어받는다
        int def = p.getBoolean(SC_CENTER_SPEED, DEF_SC_CENTER_SPEED) ? SPEED_KEY_CENTER : SPEED_KEY_COMBO;
        return p.getInt(SC_SPEED_KEY, def);
    }

    static int commentKey(SharedPreferences p) {
        if (sideKeysOnly()) return COMMENT_KEY_LEFT;
        return p.getInt(SC_COMMENT_KEY, COMMENT_KEY_COMBO);
    }

    static final String POS_Y = "pos_y";

    // 리모컨의 밝기·볼륨 버튼으로 위/아래 스와이프
    static final String KEY_BRIGHTNESS = "key_brightness";
    static final boolean DEF_KEY_BRIGHTNESS = false;
    static final String KEY_VOLUME = "key_volume";
    static final boolean DEF_KEY_VOLUME = false;
    /** 리모컨 상하 버튼으로 위/아래 넘기기 */
    static final String KEY_UPDOWN = "key_updown";
    static final boolean DEF_KEY_UPDOWN = true;

    // 화면 위 가상버튼의 좌우(◀ ▶) 버튼
    static final String UPDOWN_BUTTONS = "updown_buttons";   // 상하(▲ ▼) 버튼 표시
    static final boolean DEF_UPDOWN_BUTTONS = true;
    static final String SIDE_BUTTONS = "side_buttons";
    static final boolean DEF_SIDE_BUTTONS = false;
    static final String SIDE_DISTANCE = "side_distance";      // 화면 너비 대비 좌우 스와이프 거리(%)
    static final int DEF_SIDE_DISTANCE = 60;

    // 앱 언어: "" = 시스템 설정 따르기, 그 밖에는 언어 태그(ko, en, ja, zh-TW, zh-CN)
    static final String LANG = "lang";

    static final int DEF_DISTANCE = 26;
    static final int DEF_DURATION = 180;
    static final int DEF_SIZE = 43;
    static final int DEF_ALPHA = 85;
    static final int DEF_COLOR = 0xFFFDD835;
    static final int DEF_REMOTE_DISTANCE = 20;
    static final int DEF_REMOTE_DURATION = 136;
    static final int DEF_WHEEL_STEP = 7;
    static final int DEF_WHEEL_MAX = 8;
    static final int DEF_WHEEL_DURATION = 150;
    static final int DEF_SWIPE_X = 50;
    static final int DEF_SWIPE_Y = 50;
    static final int DEF_WHEEL_ACCEL = 39;
    static final String WHEEL_TIMING = "wheel_timing";        // 커서 위치 무시 방식(타이밍 기준). 끄면 신호 길이 기준
    static final String WHEEL_FAST_TICKS = "wheel_fast_ticks";// 타이밍 방식에서 빠르게 돌릴 때 한 번에 칸 수
    static final int DEF_WHEEL_FAST_TICKS = 3;
    static final long WHEEL_FAST_ENTER_MS = 460;   // 이 간격보다 짧게 이어지면 '빠르게' 쪽으로 셈
    static final long WHEEL_FAST_STAY_MS = 600;    // '빠르게' 중에는 이 간격까지 유지
    static final String WHEEL_FAST_CHAIN = "wheel_fast_chain"; // 이 횟수 이상 연달아 오면 '빠르게 돌림'
    static final int DEF_WHEEL_FAST_CHAIN = 3;
    static final String WHEEL_ACCEL_MIN = "wheel_accel_min";  // 신호 하나가 이 칸 수 이상이면 '빠르게 돌림'으로 보고 가속
    static final int DEF_WHEEL_ACCEL_MIN = 7;
    static final long WHEEL_DEBOUNCE_MS = 600;

    // 자동 조정 목표: 한 번에 넘어갈 양(화면 높이의 100분의 1 단위. 74 = 0.74장)
    // 기본값은 사용자의 휴대폰(갤럭시 S23)에서 잰 실제 이동량
    static final String TARGET_REMOTE = "target_remote";
    static final int DEF_TARGET_REMOTE = 74;
    static final String TARGET_WHEEL = "target_wheel";
    static final int DEF_TARGET_WHEEL = 16;
    static final String TARGET_WHEEL_FAST = "target_wheel_fast";   // 빠르게 돌릴 때 1칸당
    static final int DEF_TARGET_WHEEL_FAST = 33;
    static final String TARGET_BUTTON = "target_button";
    static final int DEF_TARGET_BUTTON = 79;

    private Prefs() {}

    static SharedPreferences get(Context c) {
        SharedPreferences p = c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        if (!p.contains(VISIBLE)) {
            // 화면 위 가상버튼: 새로 설치하면 기본은 숨김.
            // 이미 쓰던 사용자(저장된 설정이 있음)는 예전 기본값(보임)을 그대로 이어받는다.
            p.edit().putBoolean(VISIBLE, !p.getAll().isEmpty()).apply();
        }
        return p;
    }

    static int color(Context c) {
        return get(c).getInt(COLOR, DEF_COLOR);
    }

    /** 배경색 위에 올릴 글자/화살표 색(밝은 배경이면 검정, 어두우면 흰색). */
    static int contrastColor(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        return lum > 170 ? 0xFF222222 : 0xFFFFFFFF;
    }
}
