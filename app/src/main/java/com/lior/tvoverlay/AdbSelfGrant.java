package com.lior.tvoverlay;

import android.content.Context;

import java.io.File;

import dadb.AdbKeyPair;
import dadb.AdbShellResponse;
import dadb.Dadb;

/**
 * Grants the "display over other apps" permission WITHOUT a computer:
 * the app connects to the TV's own ADB service (127.0.0.1:5555) and runs
 * "appops set <pkg> SYSTEM_ALERT_WINDOW allow" on itself.
 *
 * Needs: Developer options + USB debugging turned on in the TV settings.
 * The first time, the TV asks "Allow USB debugging?" – choose "Always allow" + OK.
 */
public final class AdbSelfGrant {
    private AdbSelfGrant() { }

    public static String run(Context ctx) {
        String pkg = ctx.getPackageName();
        String cmd = "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow";
        File dir = new File(ctx.getFilesDir(), "adbkey");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File priv = new File(dir, "adbkey");
        File pub = new File(dir, "adbkey.pub");
        StringBuilder log = new StringBuilder();
        try {
            if (!priv.isFile() || !pub.isFile()) AdbKeyPair.generate(priv, pub);
            AdbKeyPair key = AdbKeyPair.read(priv, pub);
            int[] ports = {5555, 5037};
            Exception last = null;
            for (int port : ports) {
                try (Dadb adb = Dadb.create("127.0.0.1", port, key)) {
                    AdbShellResponse r = adb.shell(cmd);
                    // also keep the app from being killed in the background
                    adb.shell("dumpsys deviceidle whitelist +" + pkg);
                    log.append("OK (port ").append(port).append(") ").append(r.getAllOutput());
                    return log.toString();
                } catch (Exception e) {
                    last = e;
                }
            }
            throw last != null ? last : new Exception("no connection");
        } catch (Throwable e) {
            return "ERROR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
}
