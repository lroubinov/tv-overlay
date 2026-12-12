package com.lior.tvoverlay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.io.File;

/** Starts the overlay when the TV box boots, and again right after the app was updated. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent.getAction();
        boolean updated = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !updated) return;
        Config c = Config.load(new File(ctx.getFilesDir(), "config.json"));
        if ((c.autoStart || updated) && Settings.canDrawOverlays(ctx)) {
            ctx.startForegroundService(new Intent(ctx, OverlayService.class));
        }
    }
}
