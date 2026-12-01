package com.easyswipe.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** 앱 업데이트 설치 결과(AppUpdater)와 '업데이트 완료'를 받는다. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String action = i.getAction();
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            String v = "";
            try { v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) { }
            Toast.makeText(c, "쉬운 스와이프가 " + v + " 버전으로 업데이트됐어요", Toast.LENGTH_LONG).show();
            return;
        }
        if (!AppUpdater.ACTION_INSTALL_STATUS.equals(action)) return;
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // 확인 없이 설치할 수 없는 경우 → 안드로이드의 '업데이트할까요?' 화면을 띄운다
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(confirm); } catch (Exception e) {
                    Toast.makeText(c, "설치 화면을 열지 못했어요", Toast.LENGTH_LONG).show();
                }
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            android.util.Log.w("EasySwipeUpd", "install failed: " + status + " " + m);
            Toast.makeText(c, "업데이트를 설치하지 못했어요" + (m == null ? "" : " (" + m + ")"), Toast.LENGTH_LONG).show();
        }
    }
}
