package com.lior.tvoverlay;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** One overlay window with its own playlist, position and schedule. Main thread only. */
public class ZonePlayer {

    /** Space taken by the ticker, so windows don't hide under it */
    public static class Band {
        public int height;   // px, 0 = no ticker
        public boolean top;
    }

    public interface Host {
        /** called after a window was (re)added, so the ticker can stay on top */
        void onWindowAdded();
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler h;
    private final Host host;

    private Config.Zone z;
    private File mediaDir;
    private Band band = new Band();

    private final FrameLayout box;
    private final ImageView image;
    private final VideoView video;
    private boolean added = false;
    private boolean visible = false;
    private List<File> items = new ArrayList<>();
    private int index = 0;

    private final Runnable nextRun = this::next;
    private final Runnable showRun = new Runnable() {
        @Override public void run() {
            show();
            if (isInterval()) h.postDelayed(hideRun, z.showSeconds * 1000L);
        }
    };
    private final Runnable hideRun = new Runnable() {
        @Override public void run() {
            hide();
            if (isInterval()) h.postDelayed(showRun, z.intervalMinutes * 60_000L);
        }
    };

    public ZonePlayer(Context ctx, WindowManager wm, Handler h, Host host) {
        this.ctx = ctx;
        this.wm = wm;
        this.h = h;
        this.host = host;

        box = new FrameLayout(ctx);
        box.setBackgroundColor(Color.BLACK);
        image = new ImageView(ctx);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(image, new FrameLayout.LayoutParams(-1, -1));

        video = new VideoView(ctx);
        // Do NOT take audio focus – otherwise VLC / STINGTV would pause.
        video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(-1, -1);
        vlp.gravity = Gravity.CENTER;
        box.addView(video, vlp);
        video.setVisibility(View.GONE);
        video.setOnPreparedListener(mp -> {
            if (z == null || z.mute) mp.setVolume(0f, 0f);
        });
        video.setOnCompletionListener(mp -> next());
        video.setOnErrorListener((mp, what, extra) -> {
            h.postDelayed(nextRun, 1000);
            return true;
        });
    }

    public String id() {
        return z == null ? "" : z.id;
    }

    public boolean isVisible() {
        return visible;
    }

    /** (Re)start with new settings */
    public void start(Config.Zone zone, File mediaDir, Band band) {
        stop();
        this.z = zone;
        this.mediaDir = mediaDir;
        this.band = band;
        index = 0;
        if (!z.enabled) return;
        show();
        if (isInterval()) h.postDelayed(hideRun, z.showSeconds * 1000L);
    }

    public void stop() {
        h.removeCallbacks(showRun);
        h.removeCallbacks(hideRun);
        hide();
    }

    public void showNow() {
        if (z == null) return;
        h.removeCallbacks(showRun);
        h.removeCallbacks(hideRun);
        show();
        if (isInterval()) h.postDelayed(hideRun, z.showSeconds * 1000L);
    }

    public void hideNow() {
        if (z == null) return;
        h.removeCallbacks(showRun);
        h.removeCallbacks(hideRun);
        hide();
        if (z.enabled && isInterval()) h.postDelayed(showRun, z.intervalMinutes * 60_000L);
    }

    private boolean isInterval() {
        return z != null && "interval".equals(z.mode);
    }

    // ------------------------------------------------------------------

    private WindowManager.LayoutParams params() {
        int[] s = OverlayService.screenSize(wm);
        int W = s[0], H = s[1];
        int bh = band.height;
        int top0 = band.top ? bh : 0;          // usable area excluding ticker
        int usableH = H - bh;
        int sz = Config.clamp(z.sizePercent, 5, 100);
        int w, hh, x = 0, y = top0;
        String pos = z.position == null ? "" : z.position;
        switch (z.layout) {
            case "side":
                w = W * sz / 100;
                hh = usableH;
                x = "left".equals(pos) ? 0 : W - w;
                break;
            case "top":
                w = W;
                hh = H * sz / 100;
                break;
            case "bottom":
                w = W;
                hh = H * sz / 100;
                y = top0 + usableH - hh;
                break;
            case "fullscreen":
                w = W;
                hh = H;
                y = 0;
                break;
            case "custom":
                w = W * z.w / 100;
                hh = H * z.h / 100;
                x = W * z.x / 100;
                y = H * z.y / 100;
                break;
            default: { // corner, 16:9 window
                w = W * sz / 100;
                hh = w * 9 / 16;
                int m = W / 50;
                boolean left = pos.endsWith("l");
                boolean top = pos.startsWith("t");
                x = left ? m : W - w - m;
                y = top ? top0 + m : top0 + usableH - hh - m;
            }
        }
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                Math.max(1, w), Math.max(1, hh), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                OverlayService.OVERLAY_FLAGS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = x;
        p.y = y;
        p.alpha = Config.clamp(z.opacity, 10, 100) / 100f;
        return p;
    }

    private void show() {
        if (z == null || !z.enabled || !Settings.canDrawOverlays(ctx)) return;
        items = new ArrayList<>();
        for (String name : z.playlist) {
            File f = new File(mediaDir, name);
            if (f.isFile()) items.add(f);
        }
        if (items.isEmpty()) {
            hide();
            return;
        }
        WindowManager.LayoutParams p = params();
        try {
            if (added) {
                wm.updateViewLayout(box, p);
            } else {
                wm.addView(box, p);
                added = true;
                host.onWindowAdded();
            }
        } catch (Exception e) {
            return;
        }
        visible = true;
        playCurrent();
    }

    private void hide() {
        h.removeCallbacks(nextRun);
        video.stopPlayback();
        image.setImageDrawable(null);
        if (added) {
            try { wm.removeView(box); } catch (Exception ignored) { }
            added = false;
        }
        visible = false;
    }

    private void next() {
        index++;
        playCurrent();
    }

    private void playCurrent() {
        h.removeCallbacks(nextRun);
        if (!added || items.isEmpty()) return;
        if (index >= items.size()) index = 0;
        File f = items.get(index);
        if (OverlayService.isVideo(f.getName())) {
            image.setImageDrawable(null);
            image.setVisibility(View.GONE);
            video.setVisibility(View.VISIBLE);
            video.setVideoPath(f.getAbsolutePath());
            video.start();
        } else {
            video.stopPlayback();
            video.setVisibility(View.GONE);
            image.setVisibility(View.VISIBLE);
            int[] s = OverlayService.screenSize(wm);
            int bw = box.getWidth() > 0 ? box.getWidth() : s[0];
            int bh = box.getHeight() > 0 ? box.getHeight() : s[1];
            try {
                image.setImageBitmap(decode(f, bw, bh));
            } catch (Throwable t) {
                image.setImageDrawable(null);
            }
            if (items.size() > 1) h.postDelayed(nextRun, z.imageSeconds * 1000L);
        }
    }

    private static Bitmap decode(File f, int maxW, int maxH) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= maxW && o.outHeight / (s * 2) >= maxH) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    /** Bring this window above others (used by the ticker) */
    public void raise() {
        if (!added) return;
        try {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) box.getLayoutParams();
            wm.removeView(box);
            wm.addView(box, p);
        } catch (Exception ignored) { }
    }
}
