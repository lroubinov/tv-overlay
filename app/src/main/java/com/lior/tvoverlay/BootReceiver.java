package com.lior.tvoverlay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.io.File;

/** Starts the overlay automatically when the TV box boots. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Config c = Config.load(new File(ctx.getFilesDir(), "config.json"));
        if (c.autoStart && Settings.canDrawOverlays(ctx)) {
            ctx.startForegroundService(new Intent(ctx, OverlayService.class));
        }
    }
}
