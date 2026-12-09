package com.easyswipe.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 새 버전 APK를 앱이 직접 내려받아 설치한다(브라우저를 거치지 않음).
 * - 안드로이드 설치 기능(PackageInstaller)에 파일을 넘기면, 보통은 '업데이트할까요?' 확인 화면이 뜬다.
 * - 안드로이드 12 이상에서 이 앱이 '마지막으로 설치한 주체'이면(= 한 번이라도 이 방식으로 업데이트했으면)
 *   확인 없이 바로 설치되도록 요청한다. 기기가 허용하지 않으면 안드로이드가 알아서 확인 화면을 띄운다.
 * - 설치 결과는 UpdateReceiver가 받는다.
 */
final class AppUpdater {
    static final String ACTION_INSTALL_STATUS = "com.easyswipe.app.INSTALL_STATUS";

    private AppUpdater() {}

    // '출처 허용' 설정에 다녀오는 동안 기다리는 업데이트 (url, version, pageUrl)
    private static String[] pending;

    static void start(Activity a, String apkUrl, String version, String pageUrl) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            // 처음 한 번: 설치 중에 허용 화면으로 가면 안드로이드가 설치를 취소하므로, 먼저 허용을 받는다
            pending = new String[]{apkUrl, version, pageUrl};
            new AlertDialog.Builder(a)
                    .setTitle(a.getString(R.string.perm_title))
                    .setMessage(a.getString(R.string.perm_msg))
                    .setNegativeButton(a.getString(R.string.cancel), (d, w) -> pending = null)
                    .setPositiveButton(a.getString(R.string.open_settings), (d, w) -> {
                        try {
                            a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            pending = null;
                            openBrowser(a, apkUrl);
                        }
                    })
                    .show();
            return;
        }
        pending = null;
        download(a, apkUrl, version, pageUrl);
    }

    /** 화면으로 돌아왔을 때(onResume): 허용을 받고 왔으면 기다리던 업데이트를 이어서 한다 */
    static void resumeIfPending(Activity a) {
        String[] p = pending;
        if (p == null || !a.getPackageManager().canRequestPackageInstalls()) return;
        pending = null;
        download(a, p[0], p[1], p[2]);
    }

    private static void download(Activity a, String apkUrl, String version, String pageUrl) {
        Handler main = new Handler(Looper.getMainLooper());
        int pad = Math.round(24 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        TextView msg = new TextView(a);
        msg.setText(a.getString(R.string.downloading));
        box.addView(msg);
        box.addView(bar);
        final boolean[] cancelled = {false};
        AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle(a.getString(R.string.update_title_fmt, version))
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(a.getString(R.string.cancel), (d, w) -> cancelled[0] = true)
                .show();

        new Thread(() -> {
            String err = null;
            PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            int sessionId = -1;
            PackageInstaller.Session session = null;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(apkUrl).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "EasySwipe-App");
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong();

                PackageInstaller.SessionParams p =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(a.getPackageName());
                if (total > 0) p.setSize(total);
                if (Build.VERSION.SDK_INT >= 31) {
                    p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    p.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
                }
                sessionId = pi.createSession(p);
                session = pi.openSession(sessionId);

                try (InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("base.apk", 0, total > 0 ? total : -1)) {
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int lastPct = -1, n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled[0]) throw new InterruptedException();
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                main.post(() -> bar.setProgress(pct));
                            }
                        }
                    }
                    session.fsync(out);
                }
                if (cancelled[0]) throw new InterruptedException();

                Intent i = new Intent(a, UpdateReceiver.class).setAction(ACTION_INSTALL_STATUS);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pend = PendingIntent.getBroadcast(a, sessionId, i, flags);
                session.commit(pend.getIntentSender());
                session.close();
                session = null;
            } catch (InterruptedException e) {
                err = "";                                   // 사용자가 취소함
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
                android.util.Log.w("EasySwipeUpd", "update failed: " + e);
            } finally {
                if (c != null) c.disconnect();
                if (session != null) {
                    session.close();
                    try { pi.abandonSession(sessionId); } catch (Exception ignored) { }
                }
            }
            final String error = err;
            main.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (error == null) {
                    msg.setText(a.getString(R.string.installing));
                    bar.setProgress(100);
                    android.widget.Button cancel = dlg.getButton(AlertDialog.BUTTON_NEGATIVE);
                    if (cancel != null) cancel.setVisibility(android.view.View.GONE);   // 이제는 취소할 수 없음
                    main.postDelayed(() -> { try { dlg.dismiss(); } catch (Exception ignored) { } }, 2500);
                    return;
                }
                try { dlg.dismiss(); } catch (Exception ignored) { }
                if (error.isEmpty()) return;                 // 취소
                new AlertDialog.Builder(a)
                        .setTitle(a.getString(R.string.dl_fail_title))
                        .setMessage(a.getString(R.string.dl_fail_msg))
                        .setNegativeButton(a.getString(R.string.close), null)
                        .setPositiveButton(a.getString(R.string.dl_browser), (d, w) -> openBrowser(a, apkUrl != null ? apkUrl : pageUrl))
                        .show();
            });
        }).start();
    }

    static void openBrowser(Context a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) { }
    }
}
