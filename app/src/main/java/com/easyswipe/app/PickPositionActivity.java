package com.easyswipe.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/** 화면을 직접 터치해서 스와이프 위치를 고르는 화면. 손을 떼는 순간 그 위치가 저장된다. */
public class PickPositionActivity extends Activity {

    static final String EXTRA_KEY_X = "key_x";
    static final String EXTRA_KEY_Y = "key_y";
    static final String EXTRA_TITLE = "title";

    static void open(Context c, String keyX, String keyY, String title) {
        Intent i = new Intent(c, PickPositionActivity.class);
        i.putExtra(EXTRA_KEY_X, keyX);
        i.putExtra(EXTRA_KEY_Y, keyY);
        i.putExtra(EXTRA_TITLE, title);
        c.startActivity(i);
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        setContentView(new PickView(this));
    }

    @SuppressWarnings("deprecation")
    private Rect screenBounds() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return getWindowManager().getCurrentWindowMetrics().getBounds();
        }
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        return new Rect(0, 0, dm.widthPixels, dm.heightPixels);
    }

    private class PickView extends View {
        private final Paint dim = new Paint();
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final SharedPreferences prefs = Prefs.get(getContext());
        private final String keyX = getIntent().getStringExtra(EXTRA_KEY_X);
        private final String keyY = getIntent().getStringExtra(EXTRA_KEY_Y);
        private final String title = getIntent().getStringExtra(EXTRA_TITLE);
        private float px = -1, py = -1;   // 화면 좌표(raw)
        private final int[] loc = new int[2];

        PickView(Context c) {
            super(c);
            dim.setColor(0xB0000000);
            line.setColor(0xFFFFD54F);
            line.setStrokeWidth(dp(2));
            dot.setColor(0xFFFFD54F);
            text.setColor(Color.WHITE);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18,
                    getResources().getDisplayMetrics()));
        }

        private float dp(int v) {
            return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
        }

        @Override
        protected void onDraw(Canvas canvas) {
            getLocationOnScreen(loc);
            Rect b = screenBounds();
            if (px < 0) {   // 처음엔 지금 저장된 위치를 보여 준다
                px = b.width() * prefs.getInt(keyX, Prefs.DEF_SWIPE_X) / 100f;
                py = b.height() * prefs.getInt(keyY, Prefs.DEF_SWIPE_Y) / 100f;
            }
            float x = px - loc[0], y = py - loc[1];
            canvas.drawRect(0, 0, getWidth(), getHeight(), dim);
            canvas.drawLine(x, 0, x, getHeight(), line);
            canvas.drawLine(0, y, getWidth(), y, line);
            canvas.drawCircle(x, y, dp(14), dot);

            float ty = y < getHeight() / 2f ? getHeight() * 0.75f : getHeight() * 0.25f;
            canvas.drawText(title != null ? title : getString(R.string.pick_default_title), getWidth() / 2f, ty, text);
            canvas.drawText(getString(R.string.pick_touch_here),
                    getWidth() / 2f, ty + text.getTextSize() * 1.6f, text);
            canvas.drawText(getString(R.string.pick_drag),
                    getWidth() / 2f, ty + text.getTextSize() * 2.9f, text);
            canvas.drawText(getString(R.string.pick_pos_fmt, pctX(), pctY()),
                    getWidth() / 2f, ty + text.getTextSize() * 4.4f, text);
        }

        private int pctX() { return clamp(Math.round(px * 100f / screenBounds().width())); }
        private int pctY() { return clamp(Math.round(py * 100f / screenBounds().height())); }
        private int clamp(int v) { return Math.max(5, Math.min(95, v)); }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            px = e.getRawX();
            py = e.getRawY();
            invalidate();
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                SharedPreferences.Editor ed = prefs.edit().putInt(keyX, pctX()).putInt(keyY, pctY());
                ed.apply();
                Toast.makeText(getContext(),
                        getString(R.string.pick_saved, pctX(), pctY()),
                        Toast.LENGTH_SHORT).show();
                finish();
            }
            return true;
        }
    }
}
