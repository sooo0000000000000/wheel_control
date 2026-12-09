package com.easyswipe.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/** 스크롤 버튼이 잘 되는지 확인하기 위한 긴 목록. 위쪽에 고정 안내 배너(테스트 안내용)를 띄울 수 있다. */
public class TestListActivity extends Activity {

    static final String EXTRA_BANNER = "banner";
    private TextView banner;
    private ListView list;
    private Calibrator calibrator;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String[] items = new String[1000];
        for (int i = 0; i < items.length; i++) items[i] = getString(R.string.test_item, i + 1);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        int pad = dp(16);
        banner = new TextView(this);
        banner.setPadding(pad, pad, pad, pad);
        banner.setGravity(Gravity.CENTER);
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        banner.setTextColor(0xFF000000);
        banner.setBackgroundColor(0xFFFFD54F);
        banner.setVisibility(View.GONE);
        root.addView(banner);

        list = new ListView(this);
        TextView header = new TextView(this);
        header.setPadding(pad, pad, pad, pad);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        header.setText(getString(R.string.test_header));
        list.addHeaderView(header, null, false);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items));
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView v, int state) {
                if (state != SCROLL_STATE_IDLE || v.getChildCount() == 0) return;
                View c = v.getChildAt(0);
                // 테스트용 기록: 맨 위 항목 위치와 높이 (스크롤 거리 측정)
                android.util.Log.i("EasySwipeTest", "pos=" + v.getFirstVisiblePosition()
                        + " top=" + c.getTop() + " h=" + c.getHeight() + " screen=" + getResources().getDisplayMetrics().heightPixels);
            }
            @Override public void onScroll(android.widget.AbsListView v, int a, int b, int c) { }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        showBanner(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showBanner(intent);
    }

    @Override
    protected void onDestroy() {
        if (calibrator != null) calibrator.cancel();
        super.onDestroy();
    }

    private void startCalibration() {
        if (calibrator != null) calibrator.cancel();
        banner.setVisibility(View.VISIBLE);
        banner.setText(getString(R.string.cal_running));
        list.setSelection(150);
        calibrator = new Calibrator(list, Prefs.get(this), new Calibrator.Listener() {
            @Override public void onProgress(String text) {
                banner.setText(getString(R.string.cal_progress, text));
            }
            @Override public void onDone(String summary) {
                banner.setText(getString(R.string.cal_done, summary));
                calibrator = null;
            }
            @Override public void onFail(String reason) {
                banner.setText(getString(R.string.cal_failed, reason));
                calibrator = null;
            }
        });
        list.postDelayed(calibrator::start, 800);
    }

    private void showBanner(Intent i) {
        if (i != null && i.getBooleanExtra("calibrate", false)) {
            startCalibration();
            return;
        }
        if (i != null && i.hasExtra("remote_legacy")) {
            // 테스트용(adb): Android 13 이하용 투명 창 방식을 강제로 켜고 끔
            Prefs.get(this).edit().putBoolean(Prefs.REMOTE_LEGACY, i.getBooleanExtra("remote_legacy", false)).apply();
        }
        if (i != null && i.hasExtra("set_bool")) {
            // 테스트용(adb): 켜고 끄는 설정값 바꾸기
            Prefs.get(this).edit().putBoolean(i.getStringExtra("set_bool"), i.getBooleanExtra("bool", false)).apply();
        }
        if (i != null && i.hasExtra("set_pref")) {
            // 테스트용(adb): 정수 설정값 바꾸기
            Prefs.get(this).edit().putInt(i.getStringExtra("set_pref"), i.getIntExtra("set_int", 0)).apply();
        }
        if (i != null && i.hasExtra("sim_remote")) {
            SwipeService.simulateRemote(i.getIntExtra("sim_remote", 1), i.getIntExtra("sim_interval", 1500));
        }
        if (i != null && i.hasExtra("sim_button")) {
            SwipeService.simulateButton(i.getIntExtra("sim_button", 1), i.getIntExtra("sim_interval", 100));
        }
        if (i != null && i.hasExtra("sim_count")) {
            // 테스트용: 가짜 휠 신호 (adb 에서만 사용)
            SwipeService.simulateWheel(i.getIntExtra("sim_count", 1), i.getIntExtra("sim_interval", 400));
        }
        String text = i != null ? i.getStringExtra(EXTRA_BANNER) : null;
        if (text == null || text.isEmpty()) {
            banner.setVisibility(View.GONE);
        } else {
            banner.setText(text.replace("\\n", "\n"));
            banner.setVisibility(View.VISIBLE);
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
