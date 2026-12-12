package com.lior.tvoverlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One overlay window with its own playlist, position, frame and schedule.
 * Playlist entries are media files, YouTube links (video or playlist) or web pages.
 * Main thread only.
 */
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

    /** One playable thing */
    static class Item {
        File file;      // media file, or
        String url;     // web page / YouTube
        String yt;      // local player URL for YouTube items
        boolean isVideo() { return file != null && OverlayService.isVideo(file.getName()); }
        boolean isTimed() { return yt == null && !isVideo(); }   // images + web pages
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler h;
    private final Host host;

    private Config.Zone z;
    private File mediaDir;
    private Band band = new Band();

    private final FrameLayout box;
    private ImageView image;        // the image on screen
    private ImageView imageBack;    // the next image (for cross-fade / slide)
    private final VideoView video;
    private WebView web;
    private boolean added = false;
    private boolean visible = false;
    private List<Item> items = new ArrayList<>();
    private int index = 0;
    private Item current;
    private boolean pendingHide = false;

    private final Runnable nextRun = this::next;
    private final Runnable showRun = new Runnable() {
        @Override public void run() {
            show();
            scheduleHide();
        }
    };
    private final Runnable hideRun = new Runnable() {
        @Override public void run() {
            // "finish the running video first"
            if ("videoEnd".equals(z.endMode) && current != null && !current.isTimed()) {
                pendingHide = true;
                return;
            }
            hideAndScheduleShow();
        }
    };

    public ZonePlayer(Context ctx, WindowManager wm, Handler h, Host host) {
        this.ctx = ctx;
        this.wm = wm;
        this.h = h;
        this.host = host;

        box = new FrameLayout(ctx);
        box.setClipChildren(true);
        box.setClipToPadding(true);
        imageBack = new ImageView(ctx);
        image = new ImageView(ctx);
        for (ImageView iv : new ImageView[]{imageBack, image}) {
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        }
        imageBack.setVisibility(View.GONE);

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
        applyStyle();
        if (!z.enabled) return;
        show();
        scheduleHide();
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
        scheduleHide();
    }

    public void hideNow() {
        if (z == null) return;
        h.removeCallbacks(showRun);
        h.removeCallbacks(hideRun);
        hide();
        if (z.enabled && isInterval()) h.postDelayed(showRun, z.intervalMinutes * 60_000L);
    }

    public void destroy() {
        stop();
        if (web != null) {
            web.destroy();
            web = null;
        }
    }

    private boolean isInterval() {
        return z != null && "interval".equals(z.mode);
    }

    private void scheduleHide() {
        pendingHide = false;
        // in "playlistEnd" mode the window hides itself when the playlist wraps
        if (isInterval() && !"playlistEnd".equals(z.endMode)) {
            h.postDelayed(hideRun, z.showSeconds * 1000L);
        }
    }

    private void hideAndScheduleShow() {
        pendingHide = false;
        hide();
        if (isInterval()) h.postDelayed(showRun, z.intervalMinutes * 60_000L);
    }

    // ------------------------------------------------------------------ look

    private int scaled(int px1080) {
        int[] s = OverlayService.screenSize(wm);
        return Math.round(px1080 * s[1] / 1080f);
    }

    private void applyStyle() {
        int bgColor = "transparent".equals(z.bg) ? Color.TRANSPARENT
                : TickerPlayer.parseColor(z.bg, Color.BLACK);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        int bw = z.borderWidth > 0 ? Math.max(1, scaled(z.borderWidth)) : 0;
        if (bw > 0) d.setStroke(bw, TickerPlayer.parseColor(z.borderColor, Color.WHITE));
        box.setBackground(d);
        box.setPadding(bw, bw, bw, bw);
        ImageView.ScaleType st = "cover".equals(z.fit) ? ImageView.ScaleType.CENTER_CROP
                : ImageView.ScaleType.FIT_CENTER;
        image.setScaleType(st);
        imageBack.setScaleType(st);
        if (web != null) web.setBackgroundColor(bgColor);
    }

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

    // ------------------------------------------------------------------ playlist

    private List<Item> buildItems() {
        List<Item> out = new ArrayList<>();
        for (String e : z.playlist) {
            String l = e.toLowerCase(Locale.ROOT);
            if (l.startsWith("http://") || l.startsWith("https://")) {
                Item it = new Item();
                it.url = e;
                it.yt = youtubePlayerUrl(e, z.mute);
                out.add(it);
            } else {
                File f = new File(mediaDir, e);
                if (f.isFile()) {
                    Item it = new Item();
                    it.file = f;
                    out.add(it);
                }
            }
        }
        if ("shuffle".equals(z.order)) Collections.shuffle(out);
        return out;
    }

    /** YouTube watch / youtu.be / shorts / playlist link → local player page, or null */
    static String youtubePlayerUrl(String url, boolean mute) {
        try {
            Uri u = Uri.parse(url);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!host.contains("youtube.com") && !host.contains("youtu.be")) return null;
            String v = null;
            String list = u.getQueryParameter("list");
            if (host.contains("youtu.be")) {
                v = u.getLastPathSegment();
            } else {
                v = u.getQueryParameter("v");
                List<String> seg = u.getPathSegments();
                if (v == null && seg.size() >= 2 && ("shorts".equals(seg.get(0))
                        || "embed".equals(seg.get(0)) || "live".equals(seg.get(0)))) v = seg.get(1);
            }
            if (v == null && list == null) return null;
            StringBuilder b = new StringBuilder("http://127.0.0.1:" + OverlayService.PORT + "/yt.html?");
            if (v != null) b.append("v=").append(Uri.encode(v)).append('&');
            if (list != null) b.append("list=").append(Uri.encode(list)).append('&');
            b.append("mute=").append(mute ? 1 : 0);
            return b.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ show / hide

    private void show() {
        if (z == null || !z.enabled || !Settings.canDrawOverlays(ctx)) return;
        items = buildItems();
        if (items.isEmpty()) {
            hide();
            return;
        }
        index = 0;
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
        resetImages();
        if (web != null) {
            web.loadUrl("about:blank");
            web.setVisibility(View.GONE);
        }
        current = null;
        if (added) {
            try { wm.removeView(box); } catch (Exception ignored) { }
            added = false;
        }
        visible = false;
    }

    private void next() {
        h.removeCallbacks(nextRun);
        if (!added) return;
        if (pendingHide) {
            hideAndScheduleShow();
            return;
        }
        index++;
        if (index >= items.size()) {
            if (isInterval() && "playlistEnd".equals(z.endMode)) {
                hideAndScheduleShow();
                return;
            }
            index = 0;
            if ("shuffle".equals(z.order) && items.size() > 1) {
                Item last = items.get(items.size() - 1);
                Collections.shuffle(items);
                if (items.get(0) == last) Collections.swap(items, 0, items.size() - 1);
            }
        }
        playCurrent();
    }

    private void playCurrent() {
        h.removeCallbacks(nextRun);
        if (!added || items.isEmpty()) return;
        if (index >= items.size()) index = 0;
        Item it = items.get(index);
        current = it;
        boolean single = items.size() == 1;

        if (it.file != null && it.isVideo()) {
            showOnly(video);
            video.setVideoPath(it.file.getAbsolutePath());
            video.start();
        } else if (it.file != null) {
            boolean wasImage = image.getVisibility() == View.VISIBLE && image.getDrawable() != null;
            showOnly(image);
            int[] s = OverlayService.screenSize(wm);
            int bw = box.getWidth() > 0 ? box.getWidth() : s[0];
            int bh = box.getHeight() > 0 ? box.getHeight() : s[1];
            Bitmap bmp = null;
            try { bmp = decode(it.file, bw, bh); } catch (Throwable ignored) { }
            if (wasImage && !"none".equals(z.transition)) {
                transitionTo(bmp, bw);
            } else {
                image.setImageBitmap(bmp);
                if (!wasImage) fadeIn(image);
            }
            if (!single || pendingHideNeedsTimer()) h.postDelayed(nextRun, z.imageSeconds * 1000L);
        } else {
            ensureWeb();
            showOnly(web);
            fadeIn(web);
            if (it.yt != null) {
                web.loadUrl(it.yt);                      // ends via TVO.ended()
            } else {
                web.loadUrl(it.url);
                if (!single || pendingHideNeedsTimer()) h.postDelayed(nextRun, z.imageSeconds * 1000L);
            }
        }
    }

    /** a single image still has to advance when the window waits for the playlist end */
    private boolean pendingHideNeedsTimer() {
        return isInterval() && "playlistEnd".equals(z.endMode);
    }

    // ------------------------------------------------------------------ transitions

    private static final long ANIM_MS = 700;

    private void resetImages() {
        for (ImageView iv : new ImageView[]{image, imageBack}) {
            iv.animate().cancel();
            iv.setAlpha(1f);
            iv.setTranslationX(0f);
            iv.setImageDrawable(null);
        }
        imageBack.setVisibility(View.GONE);
    }

    private void fadeIn(View v) {
        if (z == null || "none".equals(z.transition)) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(ANIM_MS).start();
    }

    /** cross-fade or slide from the image on screen to the next one */
    private void transitionTo(Bitmap next, int width) {
        final ImageView front = image, back = imageBack;
        front.animate().cancel();
        back.animate().cancel();
        back.setImageBitmap(next);
        back.setVisibility(View.VISIBLE);
        back.bringToFront();
        boolean slide = "slide".equals(z.transition);
        if (slide) {
            back.setAlpha(1f);
            back.setTranslationX(width);
            back.animate().translationX(0f).setDuration(ANIM_MS).start();
            front.animate().translationX(-width).setDuration(ANIM_MS).start();
        } else {
            back.setAlpha(0f);
            back.setTranslationX(0f);
            back.animate().alpha(1f).setDuration(ANIM_MS).start();
            front.animate().alpha(0f).setDuration(ANIM_MS).start();
        }
        h.postDelayed(() -> {
            front.setImageDrawable(null);
            front.setVisibility(View.GONE);
            front.setAlpha(1f);
            front.setTranslationX(0f);
        }, ANIM_MS + 30);
        image = back;      // swap roles
        imageBack = front;
    }

    private void showOnly(View v) {
        if (v != image) resetImages();
        image.setVisibility(v == image ? View.VISIBLE : View.GONE);
        if (v != video) {
            video.stopPlayback();
            video.setVisibility(View.GONE);
        } else {
            video.setVisibility(View.VISIBLE);
        }
        if (web != null) {
            if (v != web) {
                web.loadUrl("about:blank");
                web.setVisibility(View.GONE);
            } else {
                web.setVisibility(View.VISIBLE);
            }
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void ensureWeb() {
        if (web != null) return;
        web = new WebView(ctx);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.setFocusable(false);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void ended() {
                h.post(ZonePlayer.this::onWebEnded);
            }
        }, "TVO");
        box.addView(web, new FrameLayout.LayoutParams(-1, -1));
        applyStyle();
    }

    private void onWebEnded() {
        if (current != null && current.yt != null) next();
    }

    private static Bitmap decode(File f, int maxW, int maxH) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= maxW && o.outHeight / (s * 2) >= maxH) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);   // keeps PNG transparency
    }
}
