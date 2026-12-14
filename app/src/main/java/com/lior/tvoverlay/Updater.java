package com.lior.tvoverlay;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Self-update from GitHub Releases (tags "build-N", asset TvOverlay.apk).
 * N is the build number, compared with this app's versionCode.
 * A private repo needs a read-only GitHub token (set in the web panel).
 */
public final class Updater {
    private Updater() { }

    public static volatile String lastStatus = "";
    public static volatile int latestBuild = 0;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final long EVERY = 6 * 60 * 60 * 1000L;
    private static Runnable tick;

    public static void startSchedule(Context ctx) {
        stopSchedule();
        Context app = ctx.getApplicationContext();
        tick = new Runnable() {
            @Override public void run() {
                UpdateSettings s = UpdateSettings.load(app);
                if (s.auto) new Thread(() -> checkAndInstall(app, false)).start();
                H.postDelayed(this, EVERY);
            }
        };
        H.postDelayed(tick, 60_000);
    }

    public static void stopSchedule() {
        if (tick != null) H.removeCallbacks(tick);
        tick = null;
    }

    public static int currentBuild(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            //noinspection deprecation
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** @param installEvenIfSame reinstall even when the build number is equal */
    public static synchronized String checkAndInstall(Context ctx, boolean installEvenIfSame) {
        UpdateSettings s = UpdateSettings.load(ctx);
        try {
            JSONObject rel = new JSONObject(get("https://api.github.com/repos/" + s.repo + "/releases/latest", s.token));
            String tag = rel.optString("tag_name", "");
            int build = 0;
            try { build = Integer.parseInt(tag.replaceAll("\\D+", "")); } catch (Exception ignored) { }
            latestBuild = build;
            int cur = currentBuild(ctx);
            if (build < cur || (build == cur && !installEvenIfSame)) {
                return lastStatus = "up-to-date (" + cur + ")";
            }
            String assetApi = null;
            JSONArray as = rel.optJSONArray("assets");
            if (as != null) for (int i = 0; i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (a.optString("name").endsWith(".apk")) assetApi = a.optString("url");
            }
            if (assetApi == null) return lastStatus = "no APK in release " + tag;

            File apk = new File(ctx.getCacheDir(), "update.apk");
            download(assetApi, s.token, apk);
            lastStatus = "downloaded build " + build + ", installing…";

            String r = AdbSelfGrant.install(ctx, apk);       // silent, if ADB is available
            if (r.startsWith("OK")) return lastStatus = "installed build " + build;
            installWithPrompt(ctx, apk);                      // otherwise the TV asks to confirm
            return lastStatus = "confirm the install on the TV (build " + build + ")";
        } catch (Exception e) {
            return lastStatus = "ERROR: " + e.getMessage();
        }
    }

    // ------------------------------------------------------------------ http

    private static HttpURLConnection open(String url, String token, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", accept);
        c.setRequestProperty("User-Agent", "TvOverlay");
        if (token != null && !token.isEmpty() && url.startsWith("https://api.github.com/")) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        return c;
    }

    private static String get(String url, String token) throws Exception {
        HttpURLConnection c = open(url, token, "application/vnd.github+json");
        int code = c.getResponseCode();
        if (code == 404) throw new Exception("release not found (private repo needs a token)");
        if (code != 200) throw new Exception("GitHub HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        }
    }

    /** Follow redirects by hand: the signed download URL must not get the token */
    private static void download(String url, String token, File dst) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = open(url, token, "application/octet-stream");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                url = c.getHeaderField("Location");
                c.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("download HTTP " + code);
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            return;
        }
        throw new Exception("too many redirects");
    }

    // ------------------------------------------------------------------ install with confirmation

    private static void installWithPrompt(Context ctx, File apk) throws Exception {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream out = s.openWrite("app.apk", 0, apk.length());
                 InputStream in = new FileInputStream(apk)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                s.fsync(out);
            }
            Intent i = new Intent(ctx, InstallReceiver.class);
            PendingIntent pend = PendingIntent.getBroadcast(ctx, id, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        }
    }
}
