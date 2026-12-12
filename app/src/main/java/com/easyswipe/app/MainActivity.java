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
    private static final int[] TAB_NAMES = {R.string.tabs_remote, R.string.tabs_wheel, R.string.tabs_buttons};   // 탭에 들어갈 짧은 이름
    private final TextView[] tabLabels = new TextView[3];
    private final LinearLayout[] tabPages = new LinearLayout[3];
    private ScrollView scroll;

    // 갱신이 필요한 값들
    private final List<TextView> posValues = new ArrayList<>();
    private EditText hexInput;
    private final List<View> swatches = new ArrayList<>();

    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (sp, key) -> refresh();

    /** 이 화면을 만들 때의 앱 언어(설정에서 바꾸고 돌아오면 다시 그린다) */
    private String langAtCreate;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    /** 고른 언어로 된 글자 */
    private String str(int id, Object... args) {
        return args.length == 0 ? getString(id) : getString(id, args);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DebugLog.init(this);
        langAtCreate = Lang.code(this);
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
        TextView title = text(str(R.string.app_name), 22, INK, tfXBold);
        title.setSingleLine(true);
        titleCol.addView(title);
        headerStatus = text("", 13, INK, tfBold);
        headerStatus.setPadding(0, dp(2), 0, 0);
        titleCol.addView(headerStatus);
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button testTop = secondaryButton(str(R.string.test_try));
        testTop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        testTop.setMinHeight(dp(40));
        testTop.setMinimumHeight(dp(40));
        testTop.setPadding(dp(14), 0, dp(14), 0);
        testTop.setContentDescription(str(R.string.cd_test));
        testTop.setOnClickListener(v -> startActivity(new Intent(this, TestListActivity.class)));
        // 앱 이름과 버튼 사이에 여백을 둬서 답답하지 않게
        LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        testLp.setMarginStart(dp(16));
        titleRow.addView(testTop, testLp);
        // 톱니바퀴: 앱 전체에 적용되는 설정(자동 조정, 설정 관리)
        android.widget.ImageButton gear = new android.widget.ImageButton(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setColorFilter(INK);
        gear.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setBackground(pressable(outline(PAPER, 999), outline(PRESSED, 999)));
        gear.setContentDescription(str(R.string.settings));
        gear.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                .putExtra(EXTRA_SETTINGS, true)));
        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        gearLp.setMarginStart(dp(10));
        titleRow.addView(gear, gearLp);
        top.addView(titleRow);

        // 탭: 서류철 윗부분처럼. 고른 탭은 아래 흰 내용과 이어지고, 나머지는 뒤에 꽂힌 듯 회색·낮게
        LinearLayout tabs = hbox();
        tabs.setGravity(Gravity.BOTTOM);
        tabs.setPadding(dp(12), 0, dp(12), 0);
        tabs.setBackground(bottomLine());
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView label = text(str(TAB_NAMES[i]), 13, INK, tfBold);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setClickable(true);
            label.setContentDescription(str(R.string.cd_tab, str(TAB_NAMES[i])));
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
        back.setContentDescription(str(R.string.back));
        back.setBackground(pressable(round(BG, 999), round(PRESSED, 999)));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text(str(R.string.settings), 24, INK, tfXBold);
        title.setPadding(dp(6), 0, 0, 0);
        top.addView(title);
        screen.addView(top, fullWidth());

        scroll = new ScrollView(this);
        LinearLayout root = vbox();
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(root);
        screen.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout cal = card(root);
        buildCalibrateSection(cal);
        buildLangCard(root);
        buildEtcCard(root);
        setContentView(screen);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Lang.code(this).equals(langAtCreate)) {   // 설정에서 언어를 바꾸고 돌아옴
            recreate();
            return;
        }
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
                .setTitle(str(R.string.calib_offer_title))
                .setMessage(str(R.string.calib_offer_msg))
                .setNegativeButton(str(R.string.later), null)
                .setPositiveButton(str(R.string.calib_start), (d, w) -> startActivity(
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
        setupBox.addView(step("1", str(R.string.setup1_title),
                str(R.string.setup1_desc),
                str(R.string.open_a11y), v -> openA11ySettings()));
        setupBox.addView(step("2", str(R.string.setup2_title),
                str(R.string.setup2_desc),
                str(R.string.open_app_info), v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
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
        cardTitle(card, str(R.string.btn_card_title), str(R.string.btn_card_desc));
        primaryBtn = onOffButton(card);
        primaryBtn.setOnClickListener(v -> {
            if (Control.isShowing(this)) Control.stop(this); else Control.start(this);
            refresh();
        });
        hint(card, str(R.string.widget_hint));
        card = dimBody(card, () -> Control.isShowing(this));

        subhead(card, str(R.string.basic_settings));
        // 상하(▲ ▼)·좌우(◀ ▶) 버튼을 각각 켜고 끈다. 둘 다 끌 수는 없다(하나를 끄면 다른 하나가 켜짐)
        final CompoundButton udSw = toggle(card, str(R.string.updown_buttons_show), Prefs.UPDOWN_BUTTONS,
                Prefs.DEF_UPDOWN_BUTTONS, str(R.string.updown_buttons_show_hint));
        LinearLayout udBody = dimBody(card, () -> prefs.getBoolean(Prefs.UPDOWN_BUTTONS, Prefs.DEF_UPDOWN_BUTTONS));
        slider(udBody, str(R.string.scroll_distance), Prefs.DISTANCE, Prefs.DEF_DISTANCE, 10, 90, "%",
                str(R.string.btn_distance_hint));
        final CompoundButton sideSw = toggle(card, str(R.string.side_buttons), Prefs.SIDE_BUTTONS,
                Prefs.DEF_SIDE_BUTTONS, str(R.string.side_buttons_hint));
        udSw.setOnCheckedChangeListener((b, on) -> {
            prefs.edit().putBoolean(Prefs.UPDOWN_BUTTONS, on).apply();
            if (!on && !sideSw.isChecked()) sideSw.setChecked(true);
        });
        sideSw.setOnCheckedChangeListener((b, on) -> {
            prefs.edit().putBoolean(Prefs.SIDE_BUTTONS, on).apply();
            if (!on && !udSw.isChecked()) udSw.setChecked(true);
        });
        LinearLayout side = dimBody(card, () -> prefs.getBoolean(Prefs.SIDE_BUTTONS, Prefs.DEF_SIDE_BUTTONS));
        slider(side, str(R.string.side_distance), Prefs.SIDE_DISTANCE, Prefs.DEF_SIDE_DISTANCE, 20, 90, "%",
                str(R.string.side_distance_hint));
        label(card, str(R.string.btn_color));
        buildPalette(card);
        slider(card, str(R.string.btn_size), Prefs.SIZE, Prefs.DEF_SIZE, 36, 96, "dp", null);
        transparencySlider(card);

        LinearLayout adv = collapsible(card, str(R.string.advanced));
        slider(adv, str(R.string.swipe_time), Prefs.DURATION, Prefs.DEF_DURATION, 50, 1000, "ms",
                str(R.string.swipe_time_hint));
        buildHexInput(adv);
        swipePosition(adv, str(R.string.pos_hint_btn));

    }

    private void buildPalette(LinearLayout parent) {
        LinearLayout row1 = hbox(), row2 = hbox();
        parent.addView(row1);
        parent.addView(row2);
        for (int i = 0; i < PALETTE.length; i++) {
            final int color = PALETTE[i];
            View sw = new View(this);
            sw.setTag(color);
            sw.setContentDescription(str(R.string.cd_color, String.format("%06X", color & 0xFFFFFF)));
            sw.setOnClickListener(v -> setColor(color));
            android.widget.FrameLayout cell = new android.widget.FrameLayout(this);
            cell.addView(sw, new android.widget.FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            (i < 6 ? row1 : row2).addView(cell, lp);
            swatches.add(sw);
        }
    }

    private void buildHexInput(LinearLayout parent) {
        label(parent, str(R.string.color_hex));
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
        Button apply = secondaryButton(str(R.string.apply));
        apply.setOnClickListener(v -> {
            String s = hexInput.getText().toString().trim().replace("#", "");
            if (!s.matches("[0-9a-fA-F]{6}")) {
                Toast.makeText(this, str(R.string.hex_invalid), Toast.LENGTH_SHORT).show();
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
        cardTitle(card, str(R.string.tab_remote), str(R.string.remote_desc));
        remoteOnOff(card);
        // 리모컨 연동이 꺼져 있으면 아래 설정은 회색으로(쓰이지 않음을 바로 알 수 있게)
        card = dimBody(card, () -> remoteOn());
        tip(card, str(R.string.tip_cursor_title), str(R.string.tip_cursor_body_btn), Prefs.TIP_CURSOR_HIDDEN);

        // 어떤 버튼으로 위/아래 넘길지 한곳에서 고른다
        subhead(card, str(R.string.key_section));
        toggle(card, str(R.string.key_updown), Prefs.KEY_UPDOWN, Prefs.DEF_KEY_UPDOWN, null);
        toggle(card, str(R.string.key_brightness), Prefs.KEY_BRIGHTNESS, Prefs.DEF_KEY_BRIGHTNESS, null);
        toggle(card, str(R.string.key_volume), Prefs.KEY_VOLUME, Prefs.DEF_KEY_VOLUME, null);

        subhead(card, str(R.string.updown_buttons));
        slider(card, str(R.string.scroll_distance), Prefs.REMOTE_DISTANCE, Prefs.DEF_REMOTE_DISTANCE,
                10, 90, "%", null);
        slider(card, str(R.string.remote_time), Prefs.REMOTE_DURATION, Prefs.DEF_REMOTE_DURATION, 50, 1000, "ms",
                str(R.string.remote_time_hint));

        LinearLayout adv = collapsible(card, str(R.string.advanced));
        swipePosition(adv, str(R.string.pos_hint_remote));
    }

    /** 릴스·쇼츠 단축 버튼: 기능마다 [제목 + 사용 토글 → 설명 → 단축키] 같은 순서 */
    private void buildShortcutCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, str(R.string.sc_title), str(R.string.sc_desc));
        remoteOffNote(card);
        card = dimBody(card, this::remoteOn);

        if (Prefs.sideKeysOnly()) {
            hint(card, str(R.string.sc_legacy_note));
        }

        LinearLayout sp = sectionToggle(card, str(R.string.speed_2x), Prefs.SC_SPEED_ON, true);
        caption(sp, str(R.string.shortcut_keys));
        radioInt(sp, str(R.string.speed_combo),
                str(R.string.speed_combo_sub), Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_COMBO, true);
        radioInt(sp, str(R.string.speed_center),
                str(R.string.speed_center_sub),
                Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_CENTER, true);
        radioInt(sp, str(R.string.speed_right),
                str(R.string.speed_right_sub),
                Prefs.SC_SPEED_KEY, Prefs.SPEED_KEY_RIGHT, false);

        LinearLayout cm = sectionToggle(card, str(R.string.comments), Prefs.SC_COMMENT_ON, true);
        caption(cm, str(R.string.shortcut_keys));
        radioInt(cm, str(R.string.comment_combo), str(R.string.comment_combo_sub),
                Prefs.SC_COMMENT_KEY, Prefs.COMMENT_KEY_COMBO, true);
        radioInt(cm, str(R.string.comment_left),
                str(R.string.comment_left_sub),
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
        TextView t = text(str(R.string.remote_off_note), 14, INK, tfBold);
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
        sw.setContentDescription(str(R.string.cd_use, title));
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
        col.addView(text(blocked ? str(R.string.not_on_device) : sub, 13, HINT, false));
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
        b.setText(str(on ? R.string.turn_off : R.string.turn_on, name));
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
        label(adv, str(R.string.swipe_pos));
        hint(adv, hintText);
        TextView value = text("", 15, INK, tfMed);
        value.setPadding(0, dp(4), 0, dp(6));
        adv.addView(value);
        posValues.add(value);
        LinearLayout posRow = buttonRow(adv);
        Button pick = secondaryButton(str(R.string.pick_touch));
        pick.setOnClickListener(v -> PickPositionActivity.open(this,
                Prefs.SWIPE_X, Prefs.SWIPE_Y, str(R.string.pick_title_btn)));
        posRow.addView(pick, weight1());
        Button center = secondaryButton(str(R.string.to_center));
        center.setOnClickListener(v -> prefs.edit().putInt(Prefs.SWIPE_X, Prefs.DEF_SWIPE_X)
                .putInt(Prefs.SWIPE_Y, Prefs.DEF_SWIPE_Y).apply());
        posRow.addView(center, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    // =====================================================================
    // 리모컨 휠 카드
    // =====================================================================

    private void buildWheelCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, str(R.string.tab_wheel), str(R.string.remote_desc));
        remoteOnOff(card);
        card = dimBody(card, this::remoteOn);
        tip(card, str(R.string.tip_cursor_title), str(R.string.tip_cursor_body_wheel), Prefs.TIP_CURSOR_HIDDEN);

        String ticks = str(R.string.unit_ticks), times = str(R.string.unit_times);
        subhead(card, str(R.string.basic_settings));

        slider(card, str(R.string.wheel_step), Prefs.WHEEL_STEP, Prefs.DEF_WHEEL_STEP, 1, 40, "%",
                str(R.string.wheel_step_hint));
        slider(card, str(R.string.wheel_fast_ticks), Prefs.WHEEL_FAST_TICKS, Prefs.DEF_WHEEL_FAST_TICKS, 1, 15, ticks,
                str(R.string.wheel_fast_ticks_hint));
        slider(card, str(R.string.wheel_accel), Prefs.WHEEL_ACCEL, Prefs.DEF_WHEEL_ACCEL, 0, 200, "%",
                str(R.string.wheel_accel_hint));
        toggle(card, str(R.string.wheel_invert), Prefs.WHEEL_INVERT, false, str(R.string.wheel_invert_hint));

        LinearLayout adv = collapsible(card, str(R.string.advanced));
        slider(adv, str(R.string.wheel_time), Prefs.WHEEL_DURATION, Prefs.DEF_WHEEL_DURATION, 50, 800, "ms",
                str(R.string.wheel_time_hint));
        toggle(adv, str(R.string.wheel_debounce), Prefs.WHEEL_DEBOUNCE, true,
                str(R.string.wheel_debounce_hint));
        toggle(adv, str(R.string.wheel_precise), Prefs.WHEEL_PRECISE, false,
                str(R.string.wheel_precise_hint));

        subhead(adv, str(R.string.fast_criteria));
        slider(adv, str(R.string.accel_min), Prefs.WHEEL_ACCEL_MIN, Prefs.DEF_WHEEL_ACCEL_MIN, 2, 10, ticks,
                str(R.string.accel_min_hint));
        slider(adv, str(R.string.fast_chain), Prefs.WHEEL_FAST_CHAIN, Prefs.DEF_WHEEL_FAST_CHAIN, 2, 8, times,
                str(R.string.fast_chain_hint));
        slider(adv, str(R.string.wheel_max), Prefs.WHEEL_MAX, Prefs.DEF_WHEEL_MAX, 1, 30, ticks,
                str(R.string.wheel_max_hint));

        subhead(adv, str(R.string.edge_head));
        toggle(adv, str(R.string.edge_fix), Prefs.EDGE_FIX, true,
                str(R.string.edge_fix_hint));
        slider(adv, str(R.string.edge_chain), Prefs.EDGE_CHAIN_COUNT, Prefs.DEF_EDGE_CHAIN_COUNT, 2, 6, times,
                str(R.string.edge_chain_hint));
        slider(adv, str(R.string.edge_ticks), Prefs.EDGE_TICKS, Prefs.DEF_EDGE_TICKS, 1, 10, ticks,
                str(R.string.edge_ticks_hint));

        subhead(adv, str(R.string.judge_head));
        toggle(adv, str(R.string.wheel_timing), Prefs.WHEEL_TIMING, true,
                str(R.string.wheel_timing_hint));

    }

    // =====================================================================
    // 기타 카드
    // =====================================================================

    /** '공통' 카드 안의 '이 기기에 맞게 자동 조정' 묶음(리모컨 버튼·휠·가상버튼을 한꺼번에 맞춤) */
    private void buildCalibrateSection(LinearLayout card) {
        cardTitle(card, str(R.string.calib_title), str(R.string.calib_desc));
        Button go = primaryButton(str(R.string.calib_start));
        go.setOnClickListener(v -> startActivity(new Intent(this, TestListActivity.class)
                .putExtra("calibrate", true)));
        LinearLayout.LayoutParams glp = fullWidth();
        glp.topMargin = dp(12);
        card.addView(go, glp);
        hint(card, str(R.string.calib_hint));

        LinearLayout adv = collapsible(card, str(R.string.change_target));
        hint(adv, str(R.string.target_hint));
        screensSlider(adv, str(R.string.t_remote), Prefs.TARGET_REMOTE, Prefs.DEF_TARGET_REMOTE, 10, 150);
        screensSlider(adv, str(R.string.t_wheel), Prefs.TARGET_WHEEL, Prefs.DEF_TARGET_WHEEL, 3, 60);
        screensSlider(adv, str(R.string.t_wheel_fast), Prefs.TARGET_WHEEL_FAST, Prefs.DEF_TARGET_WHEEL_FAST, 5, 100);
        screensSlider(adv, str(R.string.t_button), Prefs.TARGET_BUTTON, Prefs.DEF_TARGET_BUTTON, 10, 150);
    }

    /** 설정 화면의 '언어' 카드: 시스템 설정 따르기 + 5개 언어 */
    private void buildLangCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, str(R.string.lang_title), null);
        String cur = Lang.code(this);
        for (int i = 0; i < Lang.CODES.length; i++) {
            final String code = Lang.CODES[i];
            String name = i == 0 ? str(R.string.lang_system) : Lang.NAMES[i];
            boolean sel = code.equals(cur);
            LinearLayout row = hbox();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(12), 0, dp(4));
            View dot = new View(this);
            dot.setBackground(radioDot(sel));
            row.addView(dot, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView t = text(name, 15, INK, tfMed);
            t.setPadding(dp(12), 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.setClickable(true);
            row.setContentDescription(name + (sel ? str(R.string.cd_selected) : ""));
            row.setOnClickListener(v -> {
                if (code.equals(Lang.code(this))) return;
                prefs.edit().putString(Prefs.LANG, code).apply();
                SwipeWidget.updateAll(this);
                recreate();
            });
            card.addView(row, fullWidth());
        }
    }

    /** 목표 슬라이더: 값을 '0.74장'처럼 보여 준다(저장은 100분의 1 단위 정수) */
    private void screensSlider(LinearLayout parent, String label, String key, int def, int min, int max) {
        SeekBar sb = slider(parent, label, key, def, min, max, "", null);
        LinearLayout head = (LinearLayout) parent.getChildAt(parent.indexOfChild(sb) - 1);
        TextView value = (TextView) head.getChildAt(1);
        value.setText(str(R.string.screens_fmt, (sb.getProgress() + min) / 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                value.setText(str(R.string.screens_fmt, (p + min) / 100f));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt(key, s.getProgress() + min).apply();
            }
        });
    }

    /**
     * 접근성 설정으로 보내기 전에 권한을 무엇에 쓰는지 알리고 동의를 받는다
     * (Google Play 접근성 API 정책의 '눈에 띄는 공개 및 동의' 요건).
     */
    private void openA11ySettings() {
        new AlertDialog.Builder(this)
                .setTitle(str(R.string.a11y_disclosure_title))
                .setMessage(str(R.string.a11y_disclosure_msg))
                .setNegativeButton(str(R.string.a11y_disagree), null)
                .setPositiveButton(str(R.string.a11y_agree),
                        (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .show();
    }

    private void buildEtcCard(LinearLayout root) {
        LinearLayout card = card(root);
        cardTitle(card, str(R.string.manage_title), null);

        Button acc = secondaryButton(str(R.string.open_a11y));
        acc.setOnClickListener(v -> openA11ySettings());
        LinearLayout.LayoutParams alp = fullWidth();
        alp.topMargin = dp(12);
        card.addView(acc, alp);

        Button reset = secondaryButton(str(R.string.reset_all));
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(str(R.string.reset_title))
                .setMessage(str(R.string.reset_msg))
                .setNegativeButton(str(R.string.cancel), null)
                .setPositiveButton(str(R.string.reset_do), (d, w) -> {
                    boolean visible = prefs.getBoolean(Prefs.VISIBLE, false);
                    String lang = Lang.code(this);           // 언어는 그대로 둔다
                    prefs.edit().clear().putBoolean(Prefs.VISIBLE, visible).putString(Prefs.LANG, lang).apply();
                    SwipeWidget.updateAll(this);
                    Toast.makeText(this, str(R.string.reset_done), Toast.LENGTH_SHORT).show();
                    recreate();
                })
                .show());
        LinearLayout.LayoutParams rlp = fullWidth();
        rlp.topMargin = dp(8);
        card.addView(reset, rlp);

        Button logBtn = secondaryButton(str(R.string.log_btn));
        logBtn.setOnClickListener(x -> new AlertDialog.Builder(this)
                .setTitle(str(R.string.log_title))
                .setMessage(str(R.string.log_msg))
                .setNegativeButton(str(R.string.save_file), (d, w) -> saveLogFile())
                .setPositiveButton(str(R.string.share), (d, w) -> shareLog())
                .setNeutralButton(str(R.string.cancel), null)
                .show());
        LinearLayout.LayoutParams llp = fullWidth();
        llp.topMargin = dp(8);
        card.addView(logBtn, llp);

        // 개인정보처리방침(Google Play 정책: 앱 안에서도 볼 수 있어야 함) → 브라우저로 연다
        Button privacy = secondaryButton(str(R.string.privacy_btn));
        privacy.setOnClickListener(x -> openPrivacyPolicy());
        LinearLayout.LayoutParams plp = fullWidth();
        plp.topMargin = dp(8);
        card.addView(privacy, plp);

        if (UpdateChecker.ENABLED) {   // Play 배포판은 Play 스토어가 업데이트를 맡으므로 버튼 없음
            Button upd = secondaryButton(str(R.string.check_update));
            upd.setOnClickListener(x -> UpdateChecker.check(this, true));
            LinearLayout.LayoutParams ulp = fullWidth();
            ulp.topMargin = dp(8);
            card.addView(upd, ulp);
        }

        String ver = UpdateChecker.currentVersion(this);
        TextView v = text(str(R.string.version_fmt, ver), 12, HINT, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(14), 0, 0);
        card.addView(v, fullWidth());
    }

    static final String PRIVACY_URL = "https://sooo0000000000000.github.io/wheel_control/privacy.html";

    private void openPrivacyPolicy() {
        // 방침 페이지는 한국어·영어. 한국어가 아니면 영어 부분으로 바로 간다
        boolean ko = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ko");
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_URL + (ko ? "" : "#en")));
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, PRIVACY_URL, Toast.LENGTH_LONG).show();
        }
    }

    // =====================================================================
    // 로그 보내기
    // =====================================================================

    private static final int REQ_SAVE_LOG = 7101;
    private java.io.File pendingLog;

    private void shareLog() {
        java.io.File f = DebugLog.buildReport(this);
        if (f == null) { Toast.makeText(this, str(R.string.log_fail), Toast.LENGTH_SHORT).show(); return; }
        android.net.Uri uri = LogProvider.uriFor(this, f);
        String title = "MITER Control log - " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + " / Android " + android.os.Build.VERSION.RELEASE + " / " + UpdateChecker.currentVersion(this);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri("log", uri));
        try {
            startActivity(Intent.createChooser(send, str(R.string.log_chooser)));
        } catch (Exception e) {
            Toast.makeText(this, str(R.string.log_no_app), Toast.LENGTH_LONG).show();
        }
    }

    private void saveLogFile() {
        java.io.File f = DebugLog.buildReport(this);
        if (f == null) { Toast.makeText(this, str(R.string.log_fail), Toast.LENGTH_SHORT).show(); return; }
        pendingLog = f;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, f.getName());
        try {
            startActivityForResult(i, REQ_SAVE_LOG);
        } catch (Exception e) {
            Toast.makeText(this, str(R.string.save_screen_fail), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SAVE_LOG) return;
        java.io.File f = pendingLog;
        pendingLog = null;
        if (res != RESULT_OK || data == null || data.getData() == null || f == null) return;
        try (java.io.InputStream in = new java.io.FileInputStream(f);
             java.io.OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            Toast.makeText(this, str(R.string.log_saved), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, str(R.string.save_fail, String.valueOf(e.getMessage())), Toast.LENGTH_LONG).show();
        }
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
            statusTitle.setText(str(R.string.setup_needed));
            statusDesc.setText(str(R.string.setup_needed_desc));
            statusDesc.setVisibility(View.VISIBLE);
            setupBox.setVisibility(View.VISIBLE);
            statusCard.setVisibility(View.VISIBLE);
            headerStatus.setText("!  " + str(R.string.setup_needed));
        } else {
            statusIcon.setText("✓");
            statusIcon.setTextColor(PAPER);
            statusIcon.setBackground(oval(INK, false));
            statusTitle.setText(str(R.string.ready));
            statusDesc.setVisibility(View.GONE);
            setupBox.setVisibility(View.GONE);
            statusCard.setVisibility(View.GONE);
            headerStatus.setText("✓  " + str(R.string.ready));
        }

        styleOnOff(primaryBtn, showing, str(R.string.name_buttons));
        boolean remoteOn = prefs.getBoolean(Prefs.REMOTE, Prefs.DEF_REMOTE);
        for (int i = 0; i < remoteButtons.size(); i++) {
            styleOnOff(remoteButtons.get(i), remoteOn, str(R.string.name_remote));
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
            ((View) r[0]).setContentDescription(r[4] + (blocked ? str(R.string.cd_blocked) : sel ? str(R.string.cd_selected) : ""));
        }
        for (Object[] r : radios) {
            boolean blocked = r[7] != null && prefs.getBoolean((String) r[7], false);
            boolean sel = !blocked && prefs.getBoolean((String) r[1], boolDef((String) r[1])) == (Boolean) r[2];
            ((View) r[3]).setBackground(radioDot(sel));
            ((View) r[0]).setAlpha(blocked ? 0.35f : 1f);
            ((TextView) r[5]).setText(blocked ? (String) r[8] : (String) r[6]);
            ((View) r[0]).setContentDescription(r[4] + (blocked ? ", " + r[8] : sel ? str(R.string.cd_selected) : ""));
        }

        int color = Prefs.color(this);
        for (View sw : swatches) {
            int c = (Integer) sw.getTag();
            sw.setBackground(swatch(c, c == color));
        }
        if (hexInput != null && !hexInput.hasFocus()) {
            hexInput.setText(String.format("%06X", color & 0xFFFFFF));
        }
        String pos = str(R.string.pos_fmt,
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
            x.setContentDescription(str(R.string.cd_close_tip));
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
    /**
     * 슬라이더 막대: 회색 바탕 + 왼쪽(채워진 부분) 검정. 직접 그린다.
     * (기기 기본 막대나 GradientDrawable 을 쓰면 Boox 이북리더기가 색을 덮어써서
     *  채워진 부분이 안 보이거나 막대 전체가 검게 나온다)
     */
    private android.graphics.drawable.Drawable sliderTrack(final SeekBar sb) {
        final float h = dp(4);
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r = new android.graphics.RectF();

            @Override public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                float cy = b.exactCenterY();
                // 흑백 화면에서도 구분되도록 색뿐 아니라 굵기도 다르게: 채운 부분은 굵게, 나머지는 가늘게
                float thin = h / 2;
                r.set(b.left, cy - thin / 2, b.right, cy + thin / 2);
                paint.setColor(0xFF9A9A9A);
                c.drawRoundRect(r, thin / 2, thin / 2, paint);
                // 채운 길이는 조절바 값에서 직접 계산(Boox 는 막대에 진행 값(level)을 넘겨주지 않음)
                int range = sb.getMax();
                float fill = range <= 0 ? 0 : b.width() * Math.max(0, Math.min(range, sb.getProgress())) / (float) range;
                if (fill > 0) {
                    r.set(b.left, cy - h / 2, b.left + fill, cy + h / 2);
                    paint.setColor(INK);
                    c.drawRoundRect(r, h / 2, h / 2, paint);
                }
            }
            @Override protected boolean onLevelChange(int level) { invalidateSelf(); return true; }
            @Override public int getIntrinsicHeight() { return (int) h; }
            @Override public void setAlpha(int a) { }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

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
        // 막대는 직접 그린다: 기기 기본 막대에 색만 입히면 일부 기기(Boox 이북리더기 등)에서
        // 채워진(검은) 부분이 아예 그려지지 않는다
        sb.setProgressDrawable(sliderTrack(sb));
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
        head.addView(text(str(R.string.btn_transparency), 15, INK, tfMed), weight1());
        int cur = Math.max(0, Math.min(80, 100 - prefs.getInt(Prefs.ALPHA, Prefs.DEF_ALPHA)));
        TextView value = text(cur + "%", 17, INK, tfXBold);
        head.addView(value);
        parent.addView(head);
        SeekBar sb = slider(new LinearLayout(this), str(R.string.btn_transparency), "__tmp", cur, 0, 80, "%", null);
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
        TextView state = text(str(R.string.expand), 14, INK, tfMed);
        state.setPadding(0, 0, dp(8), 0);
        head.addView(state);
        View chev = new View(this);
        Chevron cd = new Chevron(INK, dp(2.5f));
        chev.setBackground(cd);
        head.addView(chev, new LinearLayout.LayoutParams(dp(20), dp(20)));
        head.setClickable(true);
        head.setContentDescription(title + " " + str(R.string.expand));
        LinearLayout.LayoutParams hlp = fullWidth();
        hlp.topMargin = dp(24);
        parent.addView(head, hlp);

        LinearLayout body = vbox();
        body.setVisibility(View.GONE);
        parent.addView(body, fullWidth());
        head.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            state.setText(str(open ? R.string.collapse : R.string.expand));
            cd.setUp(open);
            head.setContentDescription(title + " " + str(open ? R.string.collapse : R.string.expand));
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
