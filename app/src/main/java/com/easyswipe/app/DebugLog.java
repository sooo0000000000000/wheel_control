package com.easyswipe.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.InputDevice;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 문제 분석용 로그. 앱 안의 파일(최대 약 512KB, 256KB 파일 두 개를 번갈아 씀)에 적어 두었다가
 * '로그 보내기'에서 기기 정보·입력 장치 목록·설정과 함께 한 파일로 묶어 준다.
 */
final class DebugLog {
    private static final long MAX_BYTES = 256 * 1024;        // 파일 하나 최대 크기. 넘으면 새 파일로(옛 파일 하나만 남김)
    private static final long SHARE_KEEP_MS = 24L * 60 * 60 * 1000;   // 보내려고 만든 파일은 하루 지나면 지움
    private static final int LOGCAT_LINES = 1500;
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final SimpleDateFormat TS = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static volatile File dir;

    private DebugLog() {}

    static void init(Context c) {
        if (dir != null) return;
        File d = new File(c.getApplicationContext().getFilesDir(), "logs");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        dir = d;
        cleanShareDir(c.getApplicationContext(), SHARE_KEEP_MS);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (!(prev instanceof CrashHook)) Thread.setDefaultUncaughtExceptionHandler(new CrashHook(prev));
    }

    private static final class CrashHook implements Thread.UncaughtExceptionHandler {
        final Thread.UncaughtExceptionHandler prev;
        CrashHook(Thread.UncaughtExceptionHandler p) { prev = p; }
        @Override public void uncaughtException(Thread t, Throwable e) {
            try {
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                writeNow(line("CRASH " + t.getName() + "\n" + sw));
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        }
    }

    /** 보내기용으로 만들어 둔 파일 중 오래된 것을 지운다 */
    private static void cleanShareDir(Context c, long keepMs) {
        File[] olds = new File(c.getCacheDir(), "share").listFiles();
        if (olds == null) return;
        long now = System.currentTimeMillis();
        for (File f : olds) {
            if (now - f.lastModified() > keepMs) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    private static String line(String msg) {
        synchronized (TS) { return TS.format(new Date()) + "  " + msg + "\n"; }
    }

    static void log(String msg) {
        if (dir == null) return;
        final String l = line(msg);
        android.util.Log.i("EasySwipeLog", msg);
        io.execute(() -> writeNow(l));
    }

    private static synchronized void writeNow(String l) {
        File d = dir;
        if (d == null) return;
        try {
            File cur = new File(d, "log.txt");
            if (cur.length() > MAX_BYTES) {
                File old = new File(d, "log.old.txt");
                //noinspection ResultOfMethodCallIgnored
                old.delete();
                //noinspection ResultOfMethodCallIgnored
                cur.renameTo(old);
                cur = new File(d, "log.txt");
            }
            try (FileOutputStream o = new FileOutputStream(cur, true)) {
                o.write(l.getBytes("UTF-8"));
            }
        } catch (Exception ignored) { }
    }

    static String describe(InputDevice d) {
        if (d == null) return "null";
        StringBuilder s = new StringBuilder();
        s.append('"').append(d.getName()).append('"')
                .append(" id=").append(d.getId())
                .append(" src=0x").append(Integer.toHexString(d.getSources()))
                .append(" vendor=").append(d.getVendorId()).append(" product=").append(d.getProductId())
                .append(d.isVirtual() ? " virtual" : "");
        if (Build.VERSION.SDK_INT >= 29) s.append(d.isExternal() ? " external" : " internal");
        return s.toString();
    }

    /** 보낼 파일을 만든다(캐시 폴더). 실패하면 null */
    static File buildReport(Context c) {
        init(c);
        try {
            io.submit(() -> { }).get();             // 쓰던 로그를 마저 쓴다
        } catch (Exception ignored) { }
        File out = new File(new File(c.getCacheDir(), "share"), "miter-control-log-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
        //noinspection ResultOfMethodCallIgnored
        out.getParentFile().mkdirs();
        File[] olds = out.getParentFile().listFiles();
        if (olds != null) for (File f : olds) if (!f.equals(out)) //noinspection ResultOfMethodCallIgnored
            f.delete();
        try (OutputStream o = new FileOutputStream(out)) {
            o.write(header(c).getBytes("UTF-8"));
            o.write("\n===== 앱 로그 =====\n".getBytes("UTF-8"));
            copy(new File(dir, "log.old.txt"), o);
            copy(new File(dir, "log.txt"), o);
            o.write("\n===== logcat (이 앱) =====\n".getBytes("UTF-8"));
            o.write(logcat().getBytes("UTF-8"));
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static void copy(File f, OutputStream o) throws java.io.IOException {
        if (!f.exists()) return;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        }
    }

    private static String appVersion(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    static String header(Context c) {
        StringBuilder s = new StringBuilder("===== MITER Control 로그 =====\n");
        s.append("만든 때: ").append(new Date()).append('\n');
        s.append("기기: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        s.append("안드로이드: ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT)
                .append(" / ").append(Build.DISPLAY).append('\n');
        s.append("앱: ").append(appVersion(c)).append('\n');
        s.append("앱 언어: ").append(Lang.code(c).isEmpty() ? "시스템" : Lang.code(c))
                .append(" / 시스템 언어: ").append(java.util.Locale.getDefault().toLanguageTag()).append('\n');
        s.append("접근성 서비스 실행 중: ").append(SwipeService.isRunning()).append('\n');
        s.append("S펜 기능: ").append(c.getPackageManager().hasSystemFeature("com.sec.feature.spen_usp")
                || c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN + ".stylus")).append('\n');
        s.append("\n----- 입력 장치 -----\n");
        for (int id : InputDevice.getDeviceIds()) s.append(describe(InputDevice.getDevice(id))).append('\n');
        s.append("\n----- 설정 -----\n");
        SharedPreferences p = Prefs.get(c);
        for (Map.Entry<String, ?> e : new java.util.TreeMap<>(p.getAll()).entrySet()) {
            s.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        }
        return s.toString();
    }

    private static String logcat() {
        StringBuilder s = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "time", "-t", String.valueOf(LOGCAT_LINES)});
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) s.append(l).append('\n');
            }
        } catch (Exception e) {
            s.append("(logcat 실패: ").append(e).append(")\n");
        }
        return s.toString();
    }
}
