package com.lior.tvoverlay;

import android.content.Context;

import java.io.File;

import dadb.AdbKeyPair;
import dadb.AdbShellResponse;
import dadb.Dadb;

/**
 * Uses the TV's own ADB service (127.0.0.1:5555) so no computer is needed:
 * grants permissions and installs updates silently.
 *
 * Needs: Developer options + USB debugging turned on in the TV settings.
 * The first time, the TV asks "Allow USB debugging?" – choose "Always allow" + OK.
 */
public final class AdbSelfGrant {
    private AdbSelfGrant() { }

    private static final int[] PORTS = {5555, 5037};

    interface Job {
        String run(Dadb adb) throws Exception;
    }

    private static String withAdb(Context ctx, Job job) {
        File dir = new File(ctx.getFilesDir(), "adbkey");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File priv = new File(dir, "adbkey");
        File pub = new File(dir, "adbkey.pub");
        try {
            if (!priv.isFile() || !pub.isFile()) AdbKeyPair.generate(priv, pub);
            AdbKeyPair key = AdbKeyPair.read(priv, pub);
            Exception last = null;
            for (int port : PORTS) {
                try (Dadb adb = Dadb.create("127.0.0.1", port, key)) {
                    return "OK " + job.run(adb);
                } catch (Exception e) {
                    last = e;
                }
            }
            throw last != null ? last : new Exception("no connection");
        } catch (Throwable e) {
            return "ERROR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** Overlay + storage + install-updates permissions, and no background killing */
    public static String run(Context ctx) {
        String pkg = ctx.getPackageName();
        return withAdb(ctx, adb -> {
            StringBuilder out = new StringBuilder();
            String[] cmds = {
                    "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow",
                    "appops set " + pkg + " MANAGE_EXTERNAL_STORAGE allow",
                    "pm grant " + pkg + " android.permission.READ_EXTERNAL_STORAGE",
                    "pm grant " + pkg + " android.permission.WRITE_EXTERNAL_STORAGE",
                    "appops set " + pkg + " REQUEST_INSTALL_PACKAGES allow",
                    "dumpsys deviceidle whitelist +" + pkg,
            };
            for (String c : cmds) {
                AdbShellResponse r = adb.shell(c);
                out.append(r.getAllOutput().trim()).append(' ');
            }
            return out.toString().trim();
        });
    }

    /** Silent install of an update; restarts the app afterwards */
    public static String install(Context ctx, File apk) {
        String pkg = ctx.getPackageName();
        return withAdb(ctx, adb -> {
            adb.install(apk);
            adb.shell("am start -n " + pkg + "/.MainActivity");
            return "installed";
        });
    }
}
