package com.easyswipe.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub 릴리스로 새 버전을 알려 준다.
 * - 최신 릴리스(태그 예: v3.8)의 버전이 지금 앱보다 높으면, 릴리스 설명(주요 업데이트 내용)과 함께 창을 띄운다.
 * - [내려받기]를 누르면 릴리스에 올린 APK 파일을 브라우저로 내려받는다(설치는 사용자가 직접).
 * - 자동 확인은 하루에 한 번만 한다. 설정 화면의 '업데이트 확인'으로 언제든 직접 확인할 수 있다.
 */
final class UpdateChecker {
    static final String REPO = "sooo0000000000000/wheel_control";
    static final String RELEASES_PAGE = "https://github.com/" + REPO + "/releases/latest";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String LAST_CHECK = "update_last_check";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private UpdateChecker() {}

    /** @param manual 사용자가 직접 누른 확인이면 true(결과를 항상 알려 줌) */
    static void check(Activity a, boolean manual) {
        SharedPreferences p = Prefs.get(a);
        long now = System.currentTimeMillis();
        if (!manual && now - p.getLong(LAST_CHECK, 0) < DAY_MS) return;
        p.edit().putLong(LAST_CHECK, now).apply();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Release r = fetch();
            main.post(() -> show(a, r, manual));
        }).start();
    }

    private static final class Release {
        String version, notes, apkUrl, pageUrl;
    }

    /** GitHub API → 안 되면 github.com 페이지 주소로 다시 확인(광고 차단 앱 등이 api 주소만 막는 경우) */
    private static Release fetch() {
        Release r = fetchApi();
        return r != null ? r : fetchWeb();
    }

    private static Release fetchWeb() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(RELEASES_PAGE).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "EasySwipe-App");
            String loc = c.getHeaderField("Location");      // .../releases/tag/v3.8
            if (loc == null || !loc.contains("/tag/")) return null;
            String tag = loc.substring(loc.lastIndexOf('/') + 1);
            Release r = new Release();
            r.version = tag.replaceFirst("^[vV]", "");
            r.pageUrl = loc;
            r.apkUrl = "https://github.com/" + REPO + "/releases/download/" + tag + "/EasySwipe-" + tag + ".apk";
            r.notes = readText("https://raw.githubusercontent.com/" + REPO + "/main/release-notes/" + tag + ".md");
            return r.version.isEmpty() ? null : r;
        } catch (Exception e) {
            android.util.Log.w("EasySwipeUpd", "web failed: " + e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readText(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "EasySwipe-App");
            if (c.getResponseCode() != 200) return "";
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Release fetchApi() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(API).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "EasySwipe-App");
            if (c.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            JSONObject j = new JSONObject(sb.toString());
            Release r = new Release();
            r.version = j.optString("tag_name", "").replaceFirst("^[vV]", "");
            r.notes = j.optString("body", "");
            r.pageUrl = j.optString("html_url", RELEASES_PAGE);
            JSONArray assets = j.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject as = assets.getJSONObject(i);
                    if (as.optString("name").toLowerCase().endsWith(".apk")) {
                        r.apkUrl = as.optString("browser_download_url");
                        break;
                    }
                }
            }
            return r.version.isEmpty() ? null : r;
        } catch (Exception e) {
            android.util.Log.w("EasySwipeUpd", "fetch failed: " + e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void show(Activity a, Release r, boolean manual) {
        if (a.isFinishing() || a.isDestroyed()) return;
        String cur = currentVersion(a);
        if (r == null) {
            if (manual) Toast.makeText(a, "업데이트를 확인하지 못했어요. 인터넷 연결을 확인해 주세요.", Toast.LENGTH_LONG).show();
            return;
        }
        if (compare(r.version, cur) <= 0) {
            if (manual) Toast.makeText(a, "최신 버전(" + cur + ")을 쓰고 있어요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String notes = plain(r.notes);
        new AlertDialog.Builder(a)
                .setTitle("새 버전 " + r.version + "이 나왔어요")
                .setMessage((notes.isEmpty() ? "" : notes + "\n\n")
                        + "지금 버전: " + cur + "\n"
                        + "내려받은 파일을 열어 설치하면 설정은 그대로 유지돼요.")
                .setNegativeButton("나중에", null)
                .setPositiveButton("내려받기", (d, w) -> {
                    String url = r.apkUrl != null && !r.apkUrl.isEmpty() ? r.apkUrl : r.pageUrl;
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        Toast.makeText(a, "브라우저를 열지 못했어요.", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    static String currentVersion(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** "3.10" > "3.9" 처럼 점으로 나눈 숫자끼리 비교 */
    static int compare(String x, String y) {
        String[] a = x.split("\\."), b = y.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int u = i < a.length ? num(a[i]) : 0, v = i < b.length ? num(b[i]) : 0;
            if (u != v) return Integer.compare(u, v);
        }
        return 0;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }

    /** 릴리스 설명(마크다운)을 창에 보여 줄 보통 글로 */
    private static String plain(String md) {
        if (md == null) return "";
        StringBuilder out = new StringBuilder();
        for (String line : md.replace("\r", "").split("\n")) {
            String t = line.trim();
            if (t.startsWith("<!--")) continue;
            t = t.replaceAll("^#+\\s*", "").replace("**", "").replace("`", "");
            if (t.startsWith("- ") || t.startsWith("* ")) t = "• " + t.substring(2);
            out.append(t).append('\n');
        }
        return out.toString().trim();
    }
}
