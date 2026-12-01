package com.easyswipe.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 설정 화면.
 * 구성 원칙
 * - 맨 위 고정 탭 3개: 리모컨 버튼 · 리모컨 휠 · 화면 위 가상버튼
 * - 탭 위 상태 카드: 지금 상태(처음 설정이 필요하면 체크리스트)
 * - 탭 아래 공통 카드: 테스트 · 접근성 설정 · 기본값으로
 * - 카드마다 자주 쓰는 설정만 보이고, 세부 조정은 '고급 설정'으로 접어 둔다(점진적 공개)
 * - 모든 설정에 한 줄 설명, 값은 오른쪽에 바로 표시
 */
public class MainActivity extends Activity {

    // ---- 색/크기 토큰 (e-ink 대응: 흰 종이 + 검은 잉크, 연한 회색·색 의존 없음)
    private static final int INK = 0xFF111111;
    private static final int INK2 = 0xFF333333;
    private static final int HINT = 0xFF555555;
    private static final int PAPER = 0xFFFFFFFF;
    private static final int BG = 0xFFF3F3F1;
    private static final int PRESSED = 0xFFDDDDDD;

    private Typeface tfReg, tfMed, tfBold, tfXBold;

    private static final int[] PALETTE = {
            0xFFFDD835, 0xFF2F6FEB, 0xFF00ACC1, 0xFF43A047, 0xFFFFFFFF, 0xFFFB8C00,
            0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF424242, 0xFF7CB342, 0xFF1E88E5,
    };

    private SharedPreferences prefs;

    // 상태
    private TextView statusIcon, statusTitle, statusDesc;
    private LinearLayout setupBox, statusCard;
    private Button primaryBtn;
    private TextView headerStatus;
    private final List<Button> remoteButtons = new ArrayList<>();

    // 탭
    private static final String[] TAB_NAMES = {"리모컨 버튼", "리모컨 휠", "화면 위 가상버튼"};
    private final TextView[] tabLabels = new TextView[3];
    private final LinearLayout[] tabPages = new LinearLayout[3];
    private ScrollView scroll;

    // 갱신이 필요한 값들
    private final List<TextView> posValues = new ArrayList<>();
    private EditText hexInput;
    private final List<View> swatches = new ArrayList<>();

    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (sp, key) -> refresh();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = Prefs.get(this);
        tfReg = font(R.font.suit_regular, Typeface.DEFAULT);
        tfMed = font(R.font.suit_medium, tfReg);
        tfBold = font(R.font.suit_bold, Typeface.DEFAULT_BOLD);
        tfXBold = font(R.font.suit_extrabold, tfBold);

        getWindow().setStatusBarColor(BG);
        // 휠 '빠르게' 판단을 6번 → 3번 연달아로 낮춤(예전 기본값 6을 그대로 쓰던 경우만 바꿈, 한 번만)
        if (!prefs.getBoolean("mig_fast_chain3", false)) {
            SharedPreferences.Editor ed = prefs.edit().putBoolean("mig_fast_chain3", true);
            if (prefs.getInt(Prefs.WHEEL_FAST_CHAIN, 6) == 6) ed.putInt(Prefs.WHEEL_FAST_CHAIN, Prefs.DEF_WHEEL_FAST_CHAIN);
            ed.apply();
        }
        // 없앤 설정(휠 사용 토글·휠 시작 위치·앱 선택 등)의 저장값 정리
        prefs.edit().remove("wheel").remove("wheel_pos_custom").remove("wheel_start_x").remove("wheel_start_y")
                .remove("sc_on").remove("sc_center_comment").remove("app_filter").remove("app_list").apply();
        if (getIntent().getBooleanExtra(EXTRA_SETTINGS, false)) {
            buildSettingsScreen();
            return;
        }
        LinearLayout screen = vbox();
        screen.setFitsSystemWindows(true);
        screen.setBackgroundColor(PAPER);

        // ---- 맨 위 고정: 앱 이름 + 탭
        LinearLayout top = vbox();
        top.setBackgroundColor(BG);
        LinearLayout titleRow = hbox();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(20), dp(14), dp(16), dp(14));
        LinearLayout titleCol = vbox();
        TextView title = text("쉬운 스와이프", 24, INK, tfXBold);
        titleCol.addView(title);
        headerStatus = text("", 13, INK, tfBold);
        headerStatus.setPadding(0, dp(2), 0, 0);
        titleCol.addView(headerStatus);
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button testTop = secondaryButton("테스트해 보기");
        testTop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        testTop.setMinHeight(dp(40));
        testTop.setMinimumHeight(dp(40));
        testTop.setPadding(dp(16), 0, dp(16), 0);
        testTop.setContentDescription("테스트해 보기, 긴 목록 열기");
        testTop.setOnClickListener(v -> startActivity(new Intent(this, TestListActivity.class)));
        titleRow.addView(testTop, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        // 톱니바퀴: 앱 전체에 적용되는 설정(자동 조정, 설정 관리)
        android.widget.ImageButton gear = new android.widget.ImageButton(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setColorFilter(INK);
        gear.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setBackground(pressable(outline(PAPER, 999), outline(PRESSED, 999)));
        gear.setContentDescription("설정");
        gear.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                .putExtra(EXTRA_SETTINGS, true)));
        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        gearLp.setMarginStart(dp(8));
        titleRow.addView(gear, gearLp);
        top.addView(titleRow);

        // 탭: 서류철 윗부분처럼. 고른 탭은 아래 흰 내용과 이어지고, 나머지는 뒤에 꽂힌 듯 회색·낮게
        LinearLayout tabs = hbox();
        tabs.setGravity(Gravity.BOTTOM);
        tabs.setPadding(dp(12), 0, dp(12), 0);
        tabs.setBackground(bottomLine());
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView label = text(TAB_NAMES[i], 13, INK, tfBold);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setClickable(true);
            label.setContentDescription(TAB_NAMES[i] + " 탭");
            label.setOnClickListener(v -> selectTab(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            tabs.addView(label, lp);
            tabLabels[i] = label;
        }
        top.addView(tabs, fullWidth());
        screen.addView(top, fullWidth());

        // ---- 아래 스크롤: 상태 + 탭 내용 + 공통 하단
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        LinearLayout root = vbox();
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(root);
        screen.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        buildStatusCard(root);
        for (int i = 0; i < 3; i++) {
            tabPages[i] = vbox();
            root.addView(tabPages[i], fullWidth());
        }
        buildRemoteCard(tabPages[0]);
        buildShortcutCard(tabPages[0]);
        buildWheelCard(tabPages[1]);
        buildButtonCard(tabPages[2]);

        setContentView(screen);
        selectTab(Math.max(0, Math.min(2, prefs.getInt(Prefs.LAST_TAB, 0))));
    }

    static final String EXTRA_SETTINGS = "settings";
    private boolean settingsMode = false;

    /** 톱니바퀴로 여는 '설정' 화면: 모든 탭에 함께 적용되는 것들 */
    private void buildSettingsScreen() {
        settingsMode = true;
        LinearLayout screen = vbox();
        screen.setFitsSystemWindows(true);
        screen.setBackgroundColor(PAPER);

        LinearLayout top = hbox();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(BG);
        top.setPadding(dp(8), dp(10), dp(16), dp(10));
        TextView back = text("‹", 30, INK, tfBold);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setContentDescription("뒤로");
        back.setBackground(pressable(round(BG, 999), round(PRESSED, 999)));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text("설정", 24, INK, tfXBold);
        title.setPadding(dp(6), 0, 0, 0);
        top.addView(title);
        screen.addView(top, fullWidth());

        scroll = new ScrollView(this);
        LinearLayout root = vbox();
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(root);
        screen.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView note = text("리모컨 버튼·휠·화면 위 가상버튼에 함께 적용돼요.", 14, INK2, false);
        note.setPadding(dp(4), 0, 0, dp(12));
        root.addView(note);

        LinearLayout cal = card(root);
        buildCalibrateSection(cal);
        buildEtcCard(root);
        setContentView(screen);
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        SwipeWidget.updateAll(this);
        refresh();
        maybeOfferCalibration();
        AppUpdater.resumeIfPending(this);                       // '출처 허용'을 켜고 돌아왔으면 업데이트를 이어서
        if (!settingsMode) UpdateChecker.check(this, false);   // 하루 한 번 새 버전 확인
    }

    private static final String CALIB_OFFERED = "calib_offered";

    /**
     * 처음 설치한 사용자에게 한 번만: 접근성까지 켜서 쓸 준비가 되면 '이 기기에 맞게 자동 조정'을 할지 묻는다.
     * (이미 거리 설정을 만져 본 기존 사용자에게는 묻지 않는다)
     */
    private void maybeOfferCalibration() {
        if (settingsMode || prefs.getBoolean(CALIB_OFFERED, false) || !SwipeService.isRunning()) return;
        boolean existingUser = prefs.contains(Prefs.REMOTE_DISTANCE) || prefs.contains(Prefs.DISTANCE)
                || prefs.contains(Prefs.WHEEL_STEP);
        prefs.edit().putBoolean(CALIB_OFFERED, true).apply();
        if (existingUser) return;
        new AlertDialog.Builder(this)
                .setTitle("이 기기에 맞게 자동 조정할까요?")
                .setMessage("기기마다 같은 설정이어도 넘어가는 양이 달라요. 앱이 직접 스와이프해 보고 "
                        + "리모컨 버튼·휠·화면 위 가상버튼의 거리를 맞춰요.\n\n"
                        + "약 1분 걸리고, 그동안 화면을 건드리지 않으면 돼요. "
                        + "나중에 톱니바퀴(설정)에서 언제든 다시 할 수 있어요.")
                .setNegativeButton("나중에", null)
                .setPositiveButton("자동 조정 시작", (d, w) -> startActivity(
                        new Intent(this, TestListActivity.class).putExtra("calibrate", true)))
                .setCancelable(false)
                .show();
    }

    @Override
    protected void onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        super.onPause();
    }

    // =====================================================================
    // 상태 카드
    // =====================================================================

    private void buildStatusCard(LinearLayout root) {
        statusCard = card(root);
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        statusIcon = text("", 15, INK, tfXBold);
        statusIcon.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), dp(28));
        ilp.setMarginEnd(dp(10));
        row.addView(statusIcon, ilp);
        statusTitle = text("", 18, INK, tfXBold);
        row.addView(statusTitle);
        statusCard.addView(row);
        statusDesc = text("", 14, INK2, false);
        statusDesc.setPadding(0, dp(8), 0, 0);
        statusCard.addView(statusDesc);

        // 처음 설정 체크리스트 (서비스가 꺼져 있을 때만)
        setupBox = vbox();
        setupBox.setPadding(0, dp(12), 0, 0);
        setupBox.addView(step("1", "접근성에서 '쉬운 스와이프' 켜기",
                "설정 → 설치된 앱 → 쉬운 스와이프 → 켜기",
                "접근성 설정 열기", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        setupBox.addView(step("2", "켜기가 회색으로 막혀 있다면",
                "앱 정보 → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 1번을 다시 해 주세요",
                "앱 정보 열기", v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())))));
        statusCard.addView(setupBox);
    }

    private void selectTab(int idx) {
        for (int i = 0; i < 3; i++) {
            boolean on = i == idx;
            tabPages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            TextView l = tabLabels[i];
            l.setTextColor(on ? INK : INK2);
            l.setTypeface(on ? tfXBold : tfMed);
            l.setBackground(folderTab(on));
            l.setPadding(dp(2), on ? dp(14) : dp(10), dp(2), on ? dp(13) : dp(10));
            tabLabels[i].setSelected(on);
        }
        prefs.edit().putInt(Prefs.LAST_TAB, idx).apply();
        if (scroll != null) scroll.scrollTo(0, 0);
    }

    /** 체크리스트 한 단계: 번호 · 제목 · 설명 · 버튼 */
    private View step(String num, String title, String desc, String action, View.OnClickListener click) {
        LinearLayout box = vbox();
        box.setPadding(dp(14), dp(12), dp(14), dp(14));
        box.setBackground(outline(PAPER, 16));
        LinearLayout.LayoutParams lp = fullWidth();
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);

        LinearLayout head = hbox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = text(num, 14, INK, tfBold);
        n.setGravity(Gravity.CENTER);
        n.setBackground(oval(PAPER, true));
        head.addView(n, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView t = text(title, 15, INK, true);
        t.setPadding(dp(10), 0, 0, 0);
        head.addView(t);
        box.addView(head);

        TextView d = text(desc, 14, INK2, false);
        d.setPadding(0, dp(6), 0, dp(10));
        box.addView(d);

        Button b = secondaryButton(action);
        b.setOnClickListener(click);
        box.addView(b, fullWidth());
        return box;
    }

    // =====================================================================
    // 화면 버튼 카드
    // =====================================================================

    private void buildButtonCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, "화면 위 가상버튼 ▲▼", "화면 위에 떠 있는 버튼을 누르면 위아래로 스크롤해요. 버튼은 끌어서 옮길 수 있어요.");
        primaryBtn = onOffButton(card);
        primaryBtn.setOnClickListener(v -> {
            if (Control.isShowing(this)) Control.stop(this); else Control.start(this);
            refresh();
        });
        hint(card, "홈 화면 빈 곳을 길게 누르고 '위젯 → 쉬운 스와이프'를 추가하면 홈 화면에서도 한 번에 켜고 끌 수 있어요");
        card = dimBody(card, () -> Control.isShowing(this));

        subhead(card, "기본 설정");
        slider(card, "한 번에 스크롤할 거리", Prefs.DISTANCE, Prefs.DEF_DISTANCE, 10, 90, "%",
                "버튼을 한 번 누를 때 화면 높이의 몇 %만큼 넘길지");
        label(card, "버튼 색상");
        buildPalette(card);
        slider(card, "버튼 크기", Prefs.SIZE, Prefs.DEF_SIZE, 36, 96, "dp", null);
        transparencySlider(card);

        LinearLayout adv = collapsible(card, "고급 설정");
        slider(adv, "스와이프 시간", Prefs.DURATION, Prefs.DEF_DURATION, 50, 1000, "ms",
                "짧을수록 손가락을 빨리 튕긴 것처럼 관성으로 더 멀리 넘어가요");
        buildHexInput(adv);
        swipePosition(adv, "화면 위 가상버튼과 리모컨 위/아래 버튼이 이 위치를 중심으로 스와이프해요");

    }

    private void buildPalette(LinearLayout parent) {
        LinearLayout row1 = hbox(), row2 = hbox();
        parent.addView(row1);
        parent.addView(row2);
        for (int i = 0; i < PALETTE.length; i++) {
            final int color = PALETTE[i];
            View sw = new View(this);
            sw.setTag(color);
            sw.setContentDescription("버튼 색상 " + String.format("%06X", color & 0xFFFFFF));
            sw.setOnClickListener(v -> setColor(color));
            android.widget.FrameLayout cell = new android.widget.FrameLayout(this);
            cell.addView(sw, new android.widget.FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            (i < 6 ? row1 : row2).addView(cell, lp);
            swatches.add(sw);
        }
    }

    private void buildHexInput(LinearLayout parent) {
        label(parent, "버튼 색상 직접 입력");
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("#", 17, INK, tfBold));
        hexInput = new EditText(this);
        hexInput.setTypeface(tfMed);
        hexInput.setTextColor(INK);
        hexInput.setHintTextColor(HINT);
        hexInput.setBackground(outline(PAPER, 12));
        hexInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        hexInput.setHint("FFFFFF");
        hexInput.setSingleLine(true);
        hexInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hexInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        LinearLayout.LayoutParams hlp = weight1();
        hlp.setMarginStart(dp(6));
        hlp.setMarginEnd(dp(8));
        row.addView(hexInput, hlp);
        Button apply = secondaryButton("적용");
        apply.setOnClickListener(v -> {
            String s = hexInput.getText().toString().trim().replace("#", "");
            if (!s.matches("[0-9a-fA-F]{6}")) {
                Toast.makeText(this, "6자리 색상 코드를 입력해 주세요 (예: FF5722)", Toast.LENGTH_SHORT).show();
                return;
            }
            setColor(0xFF000000 | Integer.parseInt(s, 16));
        });
        row.addView(apply);
        parent.addView(row);
    }

    // =====================================================================
    // 리모컨 카드
    // =====================================================================

    private void buildRemoteCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, "리모컨 버튼",
                "리모컨 연동을 끄면 리모컨의 모든 버튼과 휠이 원래대로 동작해요.");
        remoteOnOff(card);
        // 리모컨 연동이 꺼져 있으면 아래 설정은 회색으로(쓰이지 않음을 바로 알 수 있게)
        card = dimBody(card, () -> remoteOn());
        tip(card, "리모컨 커서는 화면 가운데쯤에 두세요",
                "커서가 화면 맨 위·아래 끝에 있으면 리모컨 신호가 잘려서 버튼과 휠을 "
                        + "정확히 구분하기 어려워요. 가운데에 두면 가장 정확하게 동작해요.", Prefs.TIP_CURSOR_HIDDEN);

        subhead(card, "위/아래 버튼");
        slider(card, "한 번에 스크롤할 거리", Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE,
                10, 90, "%", "리모컨의 위/아래 버튼을 한 번 누를 때 넘길 거리");
        slider(card, "버튼 스와이프 시간", Prefs.REMOTE_DURATION, Prefs.DEF_REMOTE_DURATION, 50, 1000, "ms",
                "짧을수록 관성으로 더 멀리 넘어가요");

        LinearLayout adv = collapsible(card, "고급 설정");
        swipePosition(adv, "리모컨 위/아래 버튼과 화면 위 가상버튼이 이 위치를 중심으로 스와이프해요");
    }

    /** 릴스·쇼츠 단축 버튼: 기능마다 [제목 + 사용 토글 → 설명 → 단축키] 같은 순서 */
    private void buildShortcutCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, "릴스·쇼츠 단축 버튼",
                "인스타그램 릴스와 유튜브 쇼츠에서만 동작해요.");
        remoteOffNote(card);
        card = dimBody(card, this::remoteOn);

        if (Prefs.sideKeysOnly()) {
            hint(card, "안드로이드 13 이하 기기(이북리더기 등)에서는 가운데 버튼이 이 앱에 전달되지 않아 "
                    + "오른쪽·왼쪽 버튼 방식만 작동해요.");
        }

        LinearLayout sp = sectionToggle(card, "2배속", Prefs.SC_SPEED_ON, true);
        caption(sp, "단축키");
        radioInt(sp, "가운데 → 오른쪽 연속 누르기",
                "가운데 버튼만 누르면 원래대로 재생/일시정지해요", Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_COMBO, true);
        radioInt(sp, "가운데 버튼만 누르기",
                "바로 2배속이 돼요. 대신 가운데 버튼으로 재생/일시정지는 못 해요",
                Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_CENTER, true);
        radioInt(sp, "오른쪽 버튼만 누르기",
                "한 번 누르면 2배속, 다시 누르면 원래 속도. 안드로이드 13 이하(이북리더기 등)는 이 방식만 작동해요",
                Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_RIGHT, false);

        LinearLayout cm = sectionToggle(card, "댓글 보기", Prefs.SC_COMMENT_ON, true);
        caption(cm, "단축키");
        radioInt(cm, "가운데 → 왼쪽 연속 누르기", "다시 누르면 댓글 창이 닫혀요",
                Prefs.SC_COMMENT_KEY, Prefs.COMMENT_KEY_COMBO, true);
        radioInt(cm, "왼쪽 버튼만 누르기",
                "한 번 누르면 열리고, 다시 누르면 닫혀요. 안드로이드 13 이하(이북리더기 등)는 이 방식만 작동해요",
                Prefs.SC_COMMENT_KEY, Prefs.COMMENT_KEY_LEFT, false);
    }

    /** 작은 소제목(단축키 등) */
    private void caption(LinearLayout parent, String s) {
        TextView t = text(s, 13, HINT, tfBold);
        t.setPadding(0, dp(14), 0, 0);
        parent.addView(t);
    }

    /** 고를 수 없는 단축키 한 줄(라디오 줄과 같은 글자 모양, 앞에 동그라미 없음) */
    private void keyLine(LinearLayout parent, String keys) {
        TextView t = text(keys, 15, INK, tfMed);
        t.setPadding(0, dp(10), 0, dp(4));
        parent.addView(t, fullWidth());
    }

    /** 리모컨 연동이 꺼져 있을 때만 보이는 안내 */
    private final List<TextView> remoteOffNotes = new ArrayList<>();

    private void remoteOffNote(LinearLayout card) {
        TextView t = text("리모컨 연동이 꺼져 있어 지금은 동작하지 않아요. 이 탭 맨 위에서 켜 주세요.",
                14, INK, tfBold);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setBackground(outline(BG, 10));
        LinearLayout.LayoutParams lp = fullWidth();
        lp.topMargin = dp(8);
        card.addView(t, lp);
        remoteOffNotes.add(t);
    }

    private boolean remoteOn() {
        return prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE);
    }

    // ---- 사용 켜기/끄기 토글은 모두 같은 모양: 제목 바로 옆 토글 + 꺼지면 아래 내용이 회색
    private final List<Object[]> dimmers = new ArrayList<>();          // {body, BooleanSupplier}
    private final List<Object[]> titleSwitches = new ArrayList<>();    // {CheckBox, key, def}
    private final List<Object[]> radios = new ArrayList<>();           // {row, key, value, dot, label}

    /** 묶음 제목 + 오른쪽 사용 토글. 꺼지면 아래 내용(반환 상자)이 회색이 된다 */
    private LinearLayout sectionToggle(LinearLayout parent, String title, String key, boolean def) {
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(22), 0, 0);
        row.addView(text(title, 16, INK, tfXBold),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        CheckBox sw = new CheckBox(this);
        sw.setButtonDrawable(null);
        sw.setBackground(null);
        sw.setText("");
        sw.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, pill(), null);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setContentDescription(title + " 사용");
        sw.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean(key, on).apply());
        row.addView(sw, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        parent.addView(row, fullWidth());
        titleSwitches.add(new Object[]{sw, key, def});
        return dimBody(parent, () -> prefs.getBoolean(key, def));
    }

    /** 이 아래 내용을 담는 상자. 조건이 거짓이면(꺼짐) 회색으로 흐리게 보인다 */
    private LinearLayout dimBody(LinearLayout card, java.util.function.BooleanSupplier active) {
        LinearLayout body = vbox();
        card.addView(body, fullWidth());
        dimmers.add(new Object[]{body, active});
        return body;
    }

    /**
     * 라디오 버튼 한 줄(boolean 설정값 고르기).
     * blockKey 가 켜져 있으면(다른 기능이 같은 버튼을 쓰는 중) 이 선택지는 회색으로 막고 blockMsg 를 보여 준다.
     */
    private void radio(LinearLayout parent, String label, String sub, String key, boolean value,
                       String blockKey, String blockMsg) {
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(4));
        View dot = new View(this);
        row.addView(dot, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout col = vbox();
        col.setPadding(dp(12), 0, 0, 0);
        col.addView(text(label, 15, INK, tfMed));
        TextView subView = text(sub == null ? "" : sub, 13, HINT, false);
        col.addView(subView);
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setClickable(true);
        row.setOnClickListener(v -> {
            if (blockKey != null && prefs.getBoolean(blockKey, false)) return;
            prefs.edit().putBoolean(key, value).apply();
        });
        parent.addView(row, fullWidth());
        radios.add(new Object[]{row, key, value, dot, label, subView, sub, blockKey, blockMsg});
    }

    /**
     * 라디오 버튼 한 줄(int 설정값 고르기). needsCenter: 가운데 버튼을 쓰는 방식이라
     * 안드로이드 13 이하에서는 막는다.
     */
    private void radioInt(LinearLayout parent, String label, String sub, String key, int value,
                          boolean needsCenter) {
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(4));
        View dot = new View(this);
        row.addView(dot, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout col = vbox();
        col.setPadding(dp(12), 0, 0, 0);
        col.addView(text(label, 15, INK, tfMed));
        boolean blocked = needsCenter && Prefs.sideKeysOnly();
        col.addView(text(blocked ? "이 기기(안드로이드 13 이하)에서는 작동하지 않아요" : sub, 13, HINT, false));
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setClickable(true);
        row.setOnClickListener(v -> {
            if (blocked) return;
            prefs.edit().putInt(key, value).apply();
        });
        parent.addView(row, fullWidth());
        intRadios.add(new Object[]{row, key, value, dot, label, blocked});
    }

    private final List<Object[]> intRadios = new ArrayList<>();   // {row, key, value, dot, label, blocked}

    private int intRadioValue(String key) {
        return Prefs.SC_SPEED_KEY.equals(key) ? Prefs.speedKey(prefs) : Prefs.commentKey(prefs);
    }

    /** 라디오로 고르는 boolean 설정의 기본값 */
    private static boolean boolDef(String key) {
        return Prefs.SC_CENTER_SPEED.equals(key) ? Prefs.DEF_SC_CENTER_SPEED : false;
    }

    private Drawable radioDot(boolean sel) {
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(PAPER);
        ring.setStroke(dp(2), INK);
        if (!sel) return ring;
        GradientDrawable in = new GradientDrawable();
        in.setShape(GradientDrawable.OVAL);
        in.setColor(INK);
        LayerDrawable l = new LayerDrawable(new Drawable[]{ring, in});
        l.setLayerInset(1, dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    /** 리모컨 연동 켜기/끄기(리모컨 전체의 마스터 스위치). '리모컨 버튼' 탭 맨 위에만 있다. */
    private void remoteOnOff(LinearLayout card) {
        Button b = onOffButton(card);
        b.setOnClickListener(v -> {
            boolean on = prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE);
            prefs.edit().putBoolean(Prefs.REMOTE, !on).apply();
            refresh();
        });
        hint(card, "펜(S펜 등) 입력도 가로채니, 펜을 쓸 때는 꺼 주세요");
        remoteButtons.add(b);
    }

    private Button onOffButton(LinearLayout card) {
        Button b = primaryButton("");
        LinearLayout.LayoutParams lp = fullWidth();
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(6);
        card.addView(b, lp);
        return b;
    }

    /** 켜져 있으면 테두리만 있는 '끄기', 꺼져 있으면 검게 채운 '켜기'(지금 눌러야 할 버튼이 눈에 띄게) */
    private void styleOnOff(Button b, boolean on, String name) {
        b.setText(name + (on ? " 끄기" : " 켜기"));
        if (on) {
            b.setTextColor(INK);
            b.setBackground(pressable(outline(PAPER, 999), outline(PRESSED, 999)));
        } else {
            b.setTextColor(PAPER);
            b.setBackground(pressable(round(INK, 999), round(0xFF444444, 999)));
        }
    }

    /** 버튼 스와이프 위치(리모컨 위/아래 버튼·가상버튼 공통) */
    private void swipePosition(LinearLayout adv, String hintText) {
        label(adv, "스와이프 위치");
        hint(adv, hintText);
        TextView value = text("", 15, INK, tfMed);
        value.setPadding(0, dp(4), 0, dp(6));
        adv.addView(value);
        posValues.add(value);
        LinearLayout posRow = buttonRow(adv);
        Button pick = secondaryButton("터치해서 정하기");
        pick.setOnClickListener(v -> PickPositionActivity.open(this,
                Prefs.SWIPE_X, Prefs.SWIPE_Y, "버튼 스와이프 위치 정하기"));
        posRow.addView(pick, weight1());
        Button center = secondaryButton("가운데로");
        center.setOnClickListener(v -> prefs.edit().putInt(Prefs.SWIPE_X, Prefs.DEF_SWIPE_X)
                .putInt(Prefs.SWIPE_Y, Prefs.DEF_SWIPE_Y).apply());
        posRow.addView(center, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    // =====================================================================
    // 리모컨 휠 카드
    // =====================================================================

    private void buildWheelCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, "리모컨 휠",
                "리모컨 연동을 끄면 리모컨의 모든 버튼과 휠이 원래대로 동작해요.");
        remoteOnOff(card);
        card = dimBody(card, this::remoteOn);
        tip(card, "리모컨 커서는 화면 가운데쯤에 두세요",
                "커서가 화면 맨 위·아래 끝에 있으면 휠 신호가 잘려서 얼마나 돌렸는지 정확히 알 수 없어요.", Prefs.TIP_CURSOR_HIDDEN);

        subhead(card, "기본 설정");

        slider(card, "한 칸 돌릴 때 거리", Prefs.WHEEL_STEP, Prefs.DEF_WHEEL_STEP, 1, 40, "%",
                "천천히 한 칸 돌릴 때 넘길 거리(화면 높이 기준)");
        slider(card, "빠르게 돌릴 때 칸 수", Prefs.WHEEL_FAST_TICKS, Prefs.DEF_WHEEL_FAST_TICKS, 1, 15, "칸",
                "빠르게 돌릴 때 신호 하나를 최소 몇 칸으로 칠지. 올릴수록 많이 넘어가요");
        slider(card, "빠르게 돌릴 때 가속", Prefs.WHEEL_ACCEL, Prefs.DEF_WHEEL_ACCEL, 0, 200, "%",
                "빠를 때 거리에 더하는 비율. 100%면 2배, 0이면 가속 없음");
        toggle(card, "휠 방향 반대로", Prefs.WHEEL_INVERT, false, "휠을 내리면 위로, 올리면 아래로 넘어가요");

        LinearLayout adv = collapsible(card, "고급 설정");
        slider(adv, "휠 스와이프 시간", Prefs.WHEEL_DURATION, Prefs.DEF_WHEEL_DURATION, 50, 800, "ms",
                "짧을수록 관성으로 더 미끄러지고, 길수록 정확히 그 거리만 가요");
        toggle(adv, "반대 방향 튐 무시", Prefs.WHEEL_DEBOUNCE, true,
                "아래로 돌리는 중 잘못 들어온 반대 방향 신호를 무시해요");
        toggle(adv, "관성 없이 딱 멈추기", Prefs.WHEEL_PRECISE, false,
                "정확히 그 거리만 가요. 대신 조금 끊겨 보일 수 있어요");

        subhead(adv, "'빠르게' 판단 기준");
        slider(adv, "한 번에 몰려 온 칸 수", Prefs.WHEEL_ACCEL_MIN, Prefs.DEF_WHEEL_ACCEL_MIN, 2, 10, "칸",
                "빨리 돌리면 리모컨이 여러 칸을 한 번에 보내요. 이 칸 수 이상이면 '빠르게'");
        slider(adv, "연달아 온 횟수", Prefs.WHEEL_FAST_CHAIN, Prefs.DEF_WHEEL_FAST_CHAIN, 2, 8, "번",
                "휠 신호가 빠른 간격으로 이 횟수만큼 이어져도 '빠르게'");
        slider(adv, "한 번에 최대 칸 수", Prefs.WHEEL_MAX, Prefs.DEF_WHEEL_MAX, 1, 30, "칸",
                "신호 하나로 넘길 수 있는 최대 칸 수(너무 많이 튀는 것 방지)");

        subhead(adv, "커서가 화면 끝에 있을 때");
        toggle(adv, "잘린 신호 보정", Prefs.EDGE_FIX, true,
                "끝에서는 신호가 잘려 칸 수를 몰라요. 잘린 신호가 연달아 오면 '빠르게'로 봐요");
        slider(adv, "몇 번 연달아 오면 '빠르게'", Prefs.EDGE_CHAIN_COUNT, Prefs.DEF_EDGE_CHAIN_COUNT, 2, 6, "번",
                "끝에서 두세 번만 돌렸는데 가속되면 올리세요");
        slider(adv, "그때 칠 칸 수", Prefs.EDGE_TICKS, Prefs.DEF_EDGE_TICKS, 1, 10, "칸",
                "끝에서 빠르게 돌릴 때 덜 넘어가면 올리세요");

        subhead(adv, "판단 방식");
        toggle(adv, "커서 위치 무시 방식 (추천)", Prefs.WHEEL_TIMING, true,
                "끄면 '신호 길이 기준' 방식으로 판단해요");

    }

    // =====================================================================
    // 기타 카드
    // =====================================================================

    /** '공통' 카드 안의 '이 기기에 맞게 자동 조정' 묶음(리모컨 버튼·휠·가상버튼을 한꺼번에 맞춤) */
    private void buildCalibrateSection(LinearLayout card) {
        cardTitle(card, "이 기기에 맞게 자동 조정",
                "기기마다 손을 뗀 뒤 미끄러지는 정도가 달라서, 같은 설정이어도 넘어가는 양이 달라요. "
                        + "앱이 직접 스와이프해 보고 리모컨 위/아래 버튼·휠·화면 위 가상버튼의 거리를 한꺼번에 맞춰요.");
        Button go = primaryButton("자동 조정 시작");
        go.setOnClickListener(v -> startActivity(new Intent(this, TestListActivity.class)
                .putExtra("calibrate", true)));
        LinearLayout.LayoutParams glp = fullWidth();
        glp.topMargin = dp(12);
        card.addView(go, glp);
        hint(card, "약 1분 걸려요. 그동안 화면을 건드리지 마세요. 끝나면 결과가 화면 위에 나와요.");

        LinearLayout adv = collapsible(card, "목표 바꾸기");
        hint(adv, "1.00장 = 화면 높이만큼. 처음 값은 개발자 휴대폰에서 맞춘 느낌이에요.");
        screensSlider(adv, "리모컨 위/아래 버튼 1번", Prefs.TARGET_REMOTE, Prefs.DEF_TARGET_REMOTE, 10, 150);
        screensSlider(adv, "휠 천천히 1칸", Prefs.TARGET_WHEEL, Prefs.DEF_TARGET_WHEEL, 3, 60);
        screensSlider(adv, "휠 빠르게 돌릴 때 1칸", Prefs.TARGET_WHEEL_FAST, Prefs.DEF_TARGET_WHEEL_FAST, 5, 100);
        screensSlider(adv, "화면 가상버튼 1번", Prefs.TARGET_BUTTON, Prefs.DEF_TARGET_BUTTON, 10, 150);
    }

    /** 목표 슬라이더: 값을 '0.74장'처럼 보여 준다(저장은 100분의 1 단위 정수) */
    private void screensSlider(LinearLayout parent, String label, String key, int def, int min, int max) {
        SeekBar sb = slider(parent, label, key, def, min, max, "", null);
        LinearLayout head = (LinearLayout) parent.getChildAt(parent.indexOfChild(sb) - 1);
        TextView value = (TextView) head.getChildAt(1);
        value.setText(String.format("%.2f장", (sb.getProgress() + min) / 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                value.setText(String.format("%.2f장", (p + min) / 100f));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt(key, s.getProgress() + min).apply();
            }
        });
    }

    private void buildEtcCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, "설정 관리", null);

        Button acc = secondaryButton("접근성 설정 열기");
        acc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        LinearLayout.LayoutParams alp = fullWidth();
        alp.topMargin = dp(12);
        card.addView(acc, alp);

        Button reset = secondaryButton("모든 설정을 기본값으로");
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("모든 설정을 기본값으로 되돌릴까요?")
                .setMessage("색상·거리·리모컨·휠 설정이 모두 처음 값으로 돌아가요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("되돌리기", (d, w) -> {
                    boolean visible = prefs.getBoolean(Prefs.VISIBLE, false);
                    prefs.edit().clear().putBoolean(Prefs.VISIBLE, visible).apply();
                    SwipeWidget.updateAll(this);
                    Toast.makeText(this, "기본값으로 되돌렸어요", Toast.LENGTH_SHORT).show();
                    recreate();
                })
                .show());
        LinearLayout.LayoutParams rlp = fullWidth();
        rlp.topMargin = dp(8);
        card.addView(reset, rlp);

        Button upd = secondaryButton("업데이트 확인");
        upd.setOnClickListener(x -> UpdateChecker.check(this, true));
        LinearLayout.LayoutParams ulp = fullWidth();
        ulp.topMargin = dp(8);
        card.addView(upd, ulp);

        String ver = UpdateChecker.currentVersion(this);
        TextView v = text("버전 " + ver, 12, HINT, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(14), 0, 0);
        card.addView(v, fullWidth());
    }

    // =====================================================================
    // 상태 갱신
    // =====================================================================

    private void refresh() {
        if (settingsMode) return;               // 설정 화면에는 갱신할 상태 표시가 없음
        boolean running = SwipeService.isRunning();
        boolean showing = Control.isShowing(this);
        if (!running) {
            statusIcon.setText("!");
            statusIcon.setTextColor(INK);
            statusIcon.setBackground(oval(PAPER, true));
            statusTitle.setText("처음 설정이 필요해요");
            statusDesc.setText("아래 두 단계만 하면 바로 쓸 수 있어요. (처음 한 번만)");
            statusDesc.setVisibility(View.VISIBLE);
            setupBox.setVisibility(View.VISIBLE);
            statusCard.setVisibility(View.VISIBLE);
            headerStatus.setText("!  처음 설정이 필요해요");
        } else {
            statusIcon.setText("✓");
            statusIcon.setTextColor(PAPER);
            statusIcon.setBackground(oval(INK, false));
            statusTitle.setText("사용 준비 완료");
            statusDesc.setVisibility(View.GONE);
            setupBox.setVisibility(View.GONE);
            statusCard.setVisibility(View.GONE);
            headerStatus.setText("✓  사용 준비 완료");
        }

        styleOnOff(primaryBtn, showing, "가상버튼");
        boolean remoteOn = prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE);
        for (int i = 0; i < remoteButtons.size(); i++) {
            styleOnOff(remoteButtons.get(i), remoteOn, "리모컨 연동");
        }

        for (Object[] d : dismissTips) {
            if (prefs.getBoolean((String) d[1], false)) ((View) d[0]).setVisibility(View.GONE);
        }
        for (TextView t : remoteOffNotes) t.setVisibility(remoteOn() ? View.GONE : View.VISIBLE);
        for (Object[] d : dimmers) {
            boolean on = ((java.util.function.BooleanSupplier) d[1]).getAsBoolean();
            ((View) d[0]).setAlpha(on ? 1f : 0.35f);
        }
        for (Object[] t : titleSwitches) {
            CheckBox sw = (CheckBox) t[0];
            boolean on = prefs.getBoolean((String) t[1], (Boolean) t[2]);
            if (sw.isChecked() != on) sw.setChecked(on);
        }
        for (Object[] r : intRadios) {
            boolean blocked = (Boolean) r[5];
            boolean sel = intRadioValue((String) r[1]) == (Integer) r[2];
            ((View) r[3]).setBackground(radioDot(sel));
            ((View) r[0]).setAlpha(blocked ? 0.35f : 1f);
            ((View) r[0]).setContentDescription(r[4] + (blocked ? ", 이 기기에서는 작동하지 않음" : sel ? ", 선택됨" : ""));
        }
        for (Object[] r : radios) {
            boolean blocked = r[7] != null && prefs.getBoolean((String) r[7], false);
            boolean sel = !blocked && prefs.getBoolean((String) r[1], boolDef((String) r[1])) == (Boolean) r[2];
            ((View) r[3]).setBackground(radioDot(sel));
            ((View) r[0]).setAlpha(blocked ? 0.35f : 1f);
            ((TextView) r[5]).setText(blocked ? (String) r[8] : (String) r[6]);
            ((View) r[0]).setContentDescription(r[4] + (blocked ? ", " + r[8] : sel ? ", 선택됨" : ""));
        }

        int color = Prefs.color(this);
        for (View sw : swatches) {
            int c = (Integer) sw.getTag();
            sw.setBackground(swatch(c, c == color));
        }
        if (hexInput != null && !hexInput.hasFocus()) {
            hexInput.setText(String.format("%06X", color & 0xFFFFFF));
        }
        String pos = String.format("현재: 가로 %d%% · 세로 %d%%",
                prefs.getInt(Prefs.SWIPE_X, Prefs.DEF_SWIPE_X), prefs.getInt(Prefs.SWIPE_Y, Prefs.DEF_SWIPE_Y));
        for (TextView t : posValues) t.setText(pos);
    }

    private void setColor(int color) {
        prefs.edit().putInt(Prefs.COLOR, color).apply();
        SwipeWidget.updateAll(this);
        if (hexInput != null) hexInput.clearFocus();
        refresh();
    }

    // =====================================================================
    // UI 부품
    // =====================================================================

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = vbox();
        c.setPadding(dp(18), dp(18), dp(18), dp(18));
        c.setBackground(outline(PAPER, 22));
        LinearLayout.LayoutParams lp = fullWidth();
        lp.bottomMargin = dp(14);
        root.addView(c, lp);
        return c;
    }

    private void cardTitle(LinearLayout card, String title, String desc) {
        card.addView(text(title, 20, INK, tfXBold));
        if (desc != null) {
            TextView d = text(desc, 14, INK2, false);
            d.setPadding(0, dp(6), 0, dp(6));
            card.addView(d);
        }
    }

    /** 묶음 제목 */
    private void subhead(LinearLayout parent, String s) {
        TextView t = text(s, 16, INK, tfXBold);
        t.setPadding(0, dp(26), 0, 0);
        parent.addView(t);
    }

    private void label(LinearLayout parent, String s) {
        TextView t = text(s, 15, INK, tfMed);
        t.setPadding(0, dp(16), 0, dp(4));
        parent.addView(t);
    }

    private void hint(LinearLayout parent, String s) {
        TextView t = text(s, 13, HINT, false);
        t.setPadding(0, dp(2), 0, dp(2));
        parent.addView(t);
    }

    /** 안내 상자: 점선 테두리 + 검은 'TIP' 꼬리표 */
    private void tip(LinearLayout parent, String title, String body) {
        tip(parent, title, body, null);
    }

    /** 닫을 수 있는 팁 상자들 {box, key}. 같은 key 의 팁은 하나를 닫으면 모두 사라지고 다시 안 뜬다 */
    private final List<Object[]> dismissTips = new ArrayList<>();

    private void tip(LinearLayout parent, String title, String body, String dismissKey) {
        LinearLayout box = vbox();
        box.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable d = round(PAPER, 16);
        d.setStroke(dp(1.5f), INK, dp(5), dp(4));
        box.setBackground(d);
        LinearLayout head = hbox();
        head.setGravity(Gravity.TOP);
        head.setBaselineAligned(false);
        TextView tag = text("TIP", 11, PAPER, tfXBold);
        tag.setBackground(round(INK, 999));
        tag.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = dp(1);
        head.addView(tag, tagLp);
        TextView t = text(title, 14, INK, tfBold);
        t.setPadding(dp(8), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (dismissKey != null) {
            TextView x = text("✕", 16, INK, tfBold);
            x.setGravity(Gravity.CENTER);
            x.setClickable(true);
            x.setContentDescription("이 팁 닫기");
            x.setBackground(pressable(round(PAPER, 999), round(PRESSED, 999)));
            x.setOnClickListener(v -> prefs.edit().putBoolean(dismissKey, true).apply());
            LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(dp(32), dp(32));
            xlp.setMarginStart(dp(4));
            head.addView(x, xlp);
            dismissTips.add(new Object[]{box, dismissKey});
            if (prefs.getBoolean(dismissKey, false)) box.setVisibility(View.GONE);
        }
        box.addView(head);
        TextView b = text(body, 13, INK2, false);
        b.setPadding(0, dp(6), 0, 0);
        box.addView(b);
        LinearLayout.LayoutParams lp = fullWidth();
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(4);
        parent.addView(box, lp);
    }

    /** 슬라이더: 이름 · 현재 값(오른쪽, 굵게) · 막대 · 한 줄 설명 */
    private SeekBar slider(LinearLayout parent, String label, String key, int def,
                           int min, int max, String unit, String hintText) {
        LinearLayout head = hbox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(16), 0, 0);
        TextView name = text(label, 15, INK, tfMed);
        head.addView(name, weight1());
        int cur = Math.max(min, Math.min(max, prefs.getInt(key, def)));
        TextView value = text(cur + unit, 17, INK, tfXBold);
        head.addView(value);
        parent.addView(head);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(cur - min);
        sb.setContentDescription(label);
        sb.setBackground(null);
        sb.setSplitTrack(false);
        sb.setProgressTintList(ColorStateList.valueOf(INK));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF8A8A8A));
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(PAPER);
        thumb.setStroke(dp(2.5f), INK);
        thumb.setSize(dp(24), dp(24));
        sb.setThumb(thumb);
        sb.setPadding(dp(14), dp(10), dp(14), dp(10));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                value.setText((p + min) + unit);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt(key, s.getProgress() + min).apply();
            }
        });
        LinearLayout.LayoutParams slp = fullWidth();
        slp.setMargins(-dp(14), 0, -dp(14), 0);   // 막대 끝을 글자 줄과 맞춤
        parent.addView(sb, slp);
        if (hintText != null) hint(parent, hintText);
        return sb;
    }

    /** 버튼 투명도(0~80%). 저장은 기존처럼 불투명도(ALPHA = 100 - 투명도) */
    private void transparencySlider(LinearLayout parent) {
        LinearLayout head = hbox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(16), 0, 0);
        head.addView(text("버튼 투명도", 15, INK, tfMed), weight1());
        int cur = Math.max(0, Math.min(80, 100 - prefs.getInt(Prefs.ALPHA, Prefs.DEF_ALPHA)));
        TextView value = text(cur + "%", 17, INK, tfXBold);
        head.addView(value);
        parent.addView(head);
        SeekBar sb = slider(new LinearLayout(this), "버튼 투명도", "__tmp", cur, 0, 80, "%", null);
        ((ViewGroup) sb.getParent()).removeView(sb);
        sb.setProgress(cur);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { value.setText(p + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt(Prefs.ALPHA, 100 - s.getProgress()).apply();
            }
        });
        LinearLayout.LayoutParams slp = fullWidth();
        slp.setMargins(-dp(14), 0, -dp(14), 0);
        parent.addView(sb, slp);
    }

    /** 켜고 끄기: 이름 · 한 줄 설명. 켜짐=검게 채운 알약(흰 점 오른쪽), 꺼짐=테두리만(검은 점 왼쪽) */
    private CompoundButton toggle(LinearLayout parent, String label, String key, boolean def, String hintText) {
        CheckBox sw = new CheckBox(this);
        sw.setText(label);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sw.setTextColor(INK);
        sw.setTypeface(tfMed);
        sw.setButtonDrawable(null);
        sw.setBackground(null);
        sw.setGravity(Gravity.CENTER_VERTICAL);
        sw.setPadding(0, dp(14), 0, dp(2));
        sw.setCompoundDrawablePadding(dp(12));
        sw.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, pill(), null);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean(key, on).apply());
        parent.addView(sw, fullWidth());
        if (hintText != null) hint(parent, hintText);
        return sw;
    }

    private StateListDrawable pill() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{-android.R.attr.state_enabled}, pillState(false, 0xFF9A9A9A));
        s.addState(new int[]{android.R.attr.state_checked}, pillState(true, INK));
        s.addState(new int[]{}, pillState(false, INK));
        return s;
    }

    private Drawable pillState(boolean on, int ink) {
        GradientDrawable track = round(on ? ink : PAPER, 999);
        track.setStroke(dp(2), ink);
        track.setSize(dp(52), dp(30));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(on ? PAPER : ink);
        LayerDrawable l = new LayerDrawable(new Drawable[]{track, dot});
        int m = dp(6), d = dp(18);
        if (on) l.setLayerInset(1, dp(52) - m - d, m, m, m);
        else l.setLayerInset(1, m, m, dp(52) - m - d, m);
        return l;
    }

    /** 접었다 펼 수 있는 영역. 기본은 접힘. 줄 전체가 버튼이고 오른쪽 V 표시가 뒤집힌다. */
    private LinearLayout collapsible(LinearLayout parent, String title) {
        LinearLayout head = hbox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(12), dp(14), dp(12));
        head.setBackground(pressable(outline(PAPER, 14), outline(PRESSED, 14)));
        TextView t = text(title, 16, INK, tfXBold);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp2.setMarginEnd(dp(10));
        head.addView(t, tlp2);
        TextView state = text("펼치기", 14, INK, tfMed);
        state.setPadding(0, 0, dp(8), 0);
        head.addView(state);
        View chev = new View(this);
        Chevron cd = new Chevron(INK, dp(2.5f));
        chev.setBackground(cd);
        head.addView(chev, new LinearLayout.LayoutParams(dp(20), dp(20)));
        head.setClickable(true);
        head.setContentDescription(title + " 펼치기");
        LinearLayout.LayoutParams hlp = fullWidth();
        hlp.topMargin = dp(24);
        parent.addView(head, hlp);

        LinearLayout body = vbox();
        body.setVisibility(View.GONE);
        parent.addView(body, fullWidth());
        head.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            state.setText(open ? "접기" : "펼치기");
            cd.setUp(open);
            head.setContentDescription(title + (open ? " 접기" : " 펼치기"));
        });
        return body;
    }

    /** V 모양(펼치기) / 뒤집힌 V(접기) */
    private static final class Chevron extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean up;
        Chevron(int color, float width) {
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(width);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        void setUp(boolean u) { up = u; invalidateSelf(); }
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float w = b.width(), h = b.height();
            float x0 = b.left + w * 0.15f, x1 = b.left + w * 0.5f, x2 = b.left + w * 0.85f;
            float yTop = b.top + h * 0.32f, yBot = b.top + h * 0.68f;
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x0, up ? yBot : yTop);
            path.lineTo(x1, up ? yTop : yBot);
            path.lineTo(x2, up ? yBot : yTop);
            c.drawPath(path, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 서류철 탭: 위쪽만 둥글고 아래는 열려 있음 */
    private Drawable folderTab(boolean on) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(on ? PAPER : 0xFFE2E2DF);
        float r = dp(14);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        d.setStroke(dp(1.5f), INK);
        // 아래 테두리는 보이는 영역 밖으로 밀어서 지운다(탭 줄 가로선이 대신하고, 고른 탭은 흰 바탕이 선을 덮어 아래 내용과 이어짐)
        return new InsetDrawable(d, 0, 0, 0, -dp(3));
    }

    /** 탭 줄 맨 아래 가로선 */
    private Drawable bottomLine() {
        GradientDrawable line = new GradientDrawable();
        line.setColor(INK);
        LayerDrawable l = new LayerDrawable(new Drawable[]{line});
        l.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        l.setLayerHeight(0, dp(1.5f));
        return l;
    }

    private LinearLayout buttonRow(LinearLayout parent) {
        LinearLayout row = hbox();
        row.setPadding(0, dp(6), 0, 0);
        parent.addView(row, fullWidth());
        return row;
    }

    /** 주요 버튼: 검게 채운 알약 모양 */
    private Button primaryButton(String s) {
        Button b = baseButton(s, 17, tfBold);
        b.setTextColor(PAPER);
        b.setBackground(pressable(round(INK, 999), round(0xFF444444, 999)));
        b.setMinHeight(dp(54));
        return b;
    }

    /** 보조 버튼: 흰 바탕에 검은 테두리 알약 모양 */
    private Button secondaryButton(String s) {
        Button b = baseButton(s, 15, tfBold);
        b.setTextColor(INK);
        b.setBackground(pressable(outline(PAPER, 999), outline(PRESSED, 999)));
        b.setMinHeight(dp(46));
        return b;
    }

    private Button baseButton(String s, int sp, Typeface tf) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setTypeface(tf);
        b.setStateListAnimator(null);
        b.setPadding(dp(14), 0, dp(14), 0);
        return b;
    }

    private StateListDrawable pressable(Drawable normal, Drawable pressed) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        return s;
    }

    /** 색 견본: 늘 검은 테두리(흰색·노란색도 e-ink에서 보이게), 고른 색은 바깥 고리 */
    private Drawable swatch(int color, boolean selected) {
        GradientDrawable inner = new GradientDrawable();
        inner.setShape(GradientDrawable.OVAL);
        inner.setColor(color);
        inner.setStroke(dp(1.5f), INK);
        if (!selected) return inner;
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(PAPER);
        ring.setStroke(dp(3), INK);
        LayerDrawable l = new LayerDrawable(new Drawable[]{ring, inner});
        l.setLayerInset(1, dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    private GradientDrawable oval(int fill, boolean stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke) d.setStroke(dp(1.5f), INK);
        return d;
    }

    private GradientDrawable outline(int fill, int radiusDp) {
        GradientDrawable d = round(fill, radiusDp);
        d.setStroke(dp(1.5f), INK);
        return d;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private Typeface font(int id, Typeface fallback) {
        try {
            return getResources().getFont(id);
        } catch (Exception e) {
            return fallback;
        }
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        return text(s, sp, color, bold ? tfBold : tfReg);
    }

    private TextView text(String s, int sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weight1() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(dp(8));
        return lp;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
