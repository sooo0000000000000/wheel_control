package com.easyswipe.app;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

/** 위젯을 누르면 실행된다. 화면 없이 시작/종료만 하고 바로 닫힌다. */
public class ToggleActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean wasRunning = SwipeService.isRunning();
        boolean showing = Control.toggle(this);
        if (wasRunning) {
            Toast.makeText(this, showing ? "스크롤 버튼 시작" : "스크롤 버튼 종료",
                    Toast.LENGTH_SHORT).show();
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
