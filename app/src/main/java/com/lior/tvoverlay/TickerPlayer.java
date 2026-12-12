package com.lior.tvoverlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Scrolling text bar. Several messages run one after another.
 * Hebrew text enters from the left, Latin text from the right.
 * Uses its own frame loop so it works even when system animations are off.
 */
public class TickerPlayer {

    private final Context ctx;
    private final WindowManager wm;
    private final Handler h;
    private final File fontsDir;

    private final FrameLayout bar;
    private final TextView tv;
    private final View sep;
    private int sepPx;
    private WindowManager.LayoutParams params;
    private boolean added = false;

    private Config.Ticker t;
    private List<String> texts = new ArrayList<>();
    private int index = 0;
    private int W, H, barH;
    private float from, to;
    private long duration, startAt;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!added) return;
            long now = SystemClock.uptimeMillis();
            if (now < startAt) { h.postDelayed(this, 30); return; }
            float f = (now - startAt) / (float) duration;
            if (f >= 1f) {
                index = (index + 1) % texts.size();
                prepareText();
                startAt = SystemClock.uptimeMillis() + t.gapSeconds * 1000L;
                tv.setTranslationX(from);
                h.postDelayed(this, 16);
                return;
            }
            tv.setTranslationX(from + (to - from) * f);
            h.postDelayed(this, 16);
        }
    };

    public TickerPlayer(Context ctx, WindowManager wm, Handler h, File fontsDir) {
        this.ctx = ctx;
        this.wm = wm;
        this.h = h;
        this.fontsDir = fontsDir;
        bar = new FrameLayout(ctx);
        tv = new TextView(ctx);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        bar.addView(tv);
        sep = new View(ctx);
        bar.addView(sep);
    }

    /** Height in px reserved by the bar for the given settings (0 when off) */
    public static int heightFor(Config.Ticker t, int screenH) {
        if (t == null || !t.enabled || activeTexts(t).isEmpty()) return 0;
        return screenH * Config.clamp(t.heightPercent, 3, 25) / 100 + separatorPx(t, screenH);
    }

    static int separatorPx(Config.Ticker t, int screenH) {
        return t.separatorWidth > 0 ? Math.max(1, Math.round(t.separatorWidth * screenH / 1080f)) : 0;
    }

    private static List<String> activeTexts(Config.Ticker t) {
        List<String> l = new ArrayList<>();
        for (String s : t.texts) if (s != null && !s.trim().isEmpty()) l.add(s.trim());
        return l;
    }

    public void start(Config.Ticker ticker) {
        stop();
        this.t = ticker;
        texts = activeTexts(t);
        if (!t.enabled || texts.isEmpty() || !Settings.canDrawOverlays(ctx)) return;
        int[] s = OverlayService.screenSize(wm);
        W = s[0];
        H = s[1];
        sepPx = separatorPx(t, H);
        int fullH = heightFor(t, H);
        barH = fullH - sepPx;
        boolean topBar = "top".equals(t.position);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, sepPx);
        slp.gravity = topBar ? Gravity.BOTTOM : Gravity.TOP;
        sep.setLayoutParams(slp);
        sep.setBackgroundColor(parseColor(t.separatorColor, 0xFFFFAA28));
        sep.setVisibility(sepPx > 0 ? View.VISIBLE : View.GONE);

        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, barH * Config.clamp(t.fontSizePercent, 20, 95) / 100f);
        tv.setTextColor(parseColor(t.color, Color.WHITE));
        tv.setTypeface(typeface(t.font, t.bold));
        bar.setBackgroundColor(parseColor(t.bg, 0xCC000000));

        params = new WindowManager.LayoutParams(W, fullH,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, OverlayService.OVERLAY_FLAGS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = topBar ? 0 : H - fullH;
        try {
            wm.addView(bar, params);
        } catch (Exception e) {
            return;
        }
        added = true;
        index = 0;
        prepareText();
        startAt = SystemClock.uptimeMillis();
        tv.setTranslationX(from);
        h.post(frame);
    }

    private void prepareText() {
        String text = texts.get(index);
        tv.setText(text);
        float tw = tv.getPaint().measureText(text) + barH;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) tw, -1);
        lp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        if ("top".equals(t.position)) lp.bottomMargin = sepPx; else lp.topMargin = sepPx;
        tv.setLayoutParams(lp);
        boolean rtl = isRtl(text);
        from = rtl ? -tw : W;
        to = rtl ? W : -tw;
        float pxPerSec = t.speed * H / 1080f;
        duration = Math.max(500, (long) ((W + tw) / pxPerSec * 1000));
    }

    public void stop() {
        h.removeCallbacks(frame);
        if (added) {
            try { wm.removeView(bar); } catch (Exception ignored) { }
            added = false;
        }
    }

    /** Keep the bar above the ad windows */
    public void raise() {
        if (!added) return;
        try {
            wm.removeView(bar);
            wm.addView(bar, params);
        } catch (Exception ignored) { }
    }

    private Typeface typeface(String font, boolean bold) {
        int style = bold ? Typeface.BOLD : Typeface.NORMAL;
        try {
            if (font != null && font.startsWith("file:")) {
                File f = new File(fontsDir, new File(font.substring(5)).getName());
                if (f.isFile()) return Typeface.create(Typeface.createFromFile(f), style);
            }
            return Typeface.create(font == null ? "sans-serif" : font, style);
        } catch (Exception e) {
            return Typeface.create(Typeface.DEFAULT, style);
        }
    }

    private static boolean isRtl(String s) {
        for (int i = 0; i < s.length(); i++) {
            byte d = Character.getDirectionality(s.charAt(i));
            if (d == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                    || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return true;
            if (d == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false;
        }
        return false;
    }

    static int parseColor(String s, int def) {
        try { return Color.parseColor(s); } catch (Exception e) { return def; }
    }
}
