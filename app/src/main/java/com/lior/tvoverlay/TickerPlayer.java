package com.lior.tvoverlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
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
 * Scrolling text bar. All messages run as one continuous strip, one right after another,
 * with a divider sign between them, looping without gaps.
 * Hebrew text moves left-to-right (enters from the left), Latin text the other way.
 * Uses its own frame loop so it works even when system animations are off.
 */
public class TickerPlayer {

    private final Context ctx;
    private final WindowManager wm;
    private final Handler h;
    private final File fontsDir;

    private final FrameLayout bar;
    private final List<TextView> copies = new ArrayList<>();
    private final View sep;
    private int sepPx;
    private WindowManager.LayoutParams params;
    private boolean added = false;

    private Config.Ticker t;
    private int W, H, barH;
    private float stripW, pxPerMs;
    private boolean rtl;
    private long startAt;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!added || stripW <= 0) return;
            float d = (SystemClock.uptimeMillis() - startAt) * pxPerMs;   // distance travelled
            // copies already gone past the far edge are recycled to the back of the line
            int k = (int) Math.floor(Math.max(0f, d - W) / stripW);
            for (int i = 0; i < copies.size(); i++) {
                float off = (k + i) * stripW;
                float x = rtl ? (d - stripW - off) : (W - d + off);
                copies.get(i).setTranslationX(x);
            }
            h.postDelayed(this, 16);
        }
    };

    public TickerPlayer(Context ctx, WindowManager wm, Handler h, File fontsDir) {
        this.ctx = ctx;
        this.wm = wm;
        this.h = h;
        this.fontsDir = fontsDir;
        bar = new FrameLayout(ctx);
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
        List<String> texts = activeTexts(t);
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
        bar.setBackgroundColor(parseColor(t.bg, 0xCC000000));

        // one strip: msg1 • msg2 • msg3 •   (the divider is drawn in the accent colour)
        String div = t.divider == null || t.divider.trim().isEmpty() ? "•" : t.divider.trim();
        String gap = "\u2003\u2003";                // two em spaces on both sides of the divider
        SpannableStringBuilder strip = new SpannableStringBuilder();
        int divColor = parseColor(t.separatorColor, 0xFFFFAA28);
        for (String msg : texts) {
            strip.append(msg).append(gap);
            int a0 = strip.length();
            strip.append(div);
            strip.setSpan(new ForegroundColorSpan(divColor), a0, strip.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            strip.append(gap);
        }
        rtl = isRtl(strip.toString());

        float textPx = barH * Config.clamp(t.fontSizePercent, 20, 95) / 100f;
        Typeface tf = typeface(t.font, t.bold);
        TextView probe = makeCopy(strip, textPx, tf);
        stripW = (float) Math.ceil(probe.getPaint().measureText(strip, 0, strip.length()));
        int n = (int) Math.ceil(W / Math.max(1f, stripW)) + 2;
        for (int i = 0; i < n; i++) {
            TextView tv = i == 0 ? probe : makeCopy(strip, textPx, tf);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) stripW + 2, -1);
            lp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
            if (topBar) lp.bottomMargin = sepPx; else lp.topMargin = sepPx;
            bar.addView(tv, lp);
            copies.add(tv);
            tv.setTranslationX(rtl ? -2 * stripW : W + stripW);   // off screen until the first frame
        }
        pxPerMs = t.speed * H / 1080f / 1000f;

        params = new WindowManager.LayoutParams(W, fullH,
                OverlayService.overlayType(), OverlayService.OVERLAY_FLAGS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = topBar ? 0 : H - fullH;
        try {
            wm.addView(bar, params);
        } catch (Exception e) {
            removeCopies();
            return;
        }
        added = true;
        startAt = SystemClock.uptimeMillis();
        h.post(frame);
    }

    private TextView makeCopy(CharSequence text, float px, Typeface tf) {
        TextView tv = new TextView(ctx);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER_VERTICAL | (rtl ? Gravity.RIGHT : Gravity.LEFT));
        tv.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        tv.setTextColor(parseColor(t.color, Color.WHITE));
        tv.setTypeface(tf);
        tv.setText(text);
        return tv;
    }

    private void removeCopies() {
        for (TextView tv : copies) bar.removeView(tv);
        copies.clear();
    }

    public void stop() {
        h.removeCallbacks(frame);
        if (added) {
            try { wm.removeView(bar); } catch (Exception ignored) { }
            added = false;
        }
        removeCopies();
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
