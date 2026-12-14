package com.lior.tvoverlay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/**
 * Urgent on-screen message sent from the phone, e.g. "Number 23 – room 2".
 * Shows above everything, plays a chime and can read the text aloud.
 */
public class AnnouncePlayer {

    private final Context ctx;
    private final WindowManager wm;
    private final Handler h;
    private final File fontsDir;

    private final FrameLayout root;
    private final TextView tv;
    private boolean added = false;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    public volatile String currentText = "";

    private final Runnable hideRun = this::hide;

    public AnnouncePlayer(Context ctx, WindowManager wm, Handler h, File fontsDir) {
        this.ctx = ctx;
        this.wm = wm;
        this.h = h;
        this.fontsDir = fontsDir;
        root = new FrameLayout(ctx);
        tv = new TextView(ctx);
        tv.setGravity(Gravity.CENTER);
        tv.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        tv.setIncludeFontPadding(false);
        root.addView(tv, new FrameLayout.LayoutParams(-1, -1));
    }

    /** seconds <= 0 uses the default from the settings */
    public void show(Config.Announce a, String text, int seconds, boolean sound, boolean speak) {
        if (text == null || text.trim().isEmpty() || !Settings.canDrawOverlays(ctx)) return;
        text = text.trim();
        hide();
        int[] s = OverlayService.screenSize(wm);
        int W = s[0], H = s[1];

        int w, hh, x, y;
        switch (a.style) {
            case "fullscreen":
                w = W; hh = H; x = 0; y = 0;
                break;
            case "top":
                w = W; hh = H * 22 / 100; x = 0; y = 0;
                break;
            default: // center card
                w = W * 72 / 100; hh = H * 38 / 100; x = (W - w) / 2; y = (H - hh) / 2;
        }
        int pad = H / 30;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(TickerPlayer.parseColor(a.bg, 0xF0B00020));
        if ("center".equals(a.style)) {
            bg.setCornerRadius(H / 40f);
            bg.setStroke(Math.max(2, H / 180), Color.WHITE);
        }
        root.setBackground(bg);
        root.setPadding(pad, pad, pad, pad);

        tv.setText(text);
        tv.setTextColor(TickerPlayer.parseColor(a.color, Color.WHITE));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, H * Config.clamp(a.textPercent, 3, 30) / 100f);
        tv.setTypeface(typeface(a.font));
        // shrink long texts so they fit (Android 8+)
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(12,
                    Math.max(13, Math.round(H * Config.clamp(a.textPercent, 3, 30) / 100f)), 2,
                    TypedValue.COMPLEX_UNIT_PX);
        }

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, hh,
                OverlayService.overlayType(), OverlayService.OVERLAY_FLAGS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = x;
        p.y = y;
        try {
            wm.addView(root, p);
            added = true;
        } catch (Exception e) {
            return;
        }
        currentText = text;
        root.setScaleX(0.85f);
        root.setScaleY(0.85f);
        root.setAlpha(0f);
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(300).start();

        if (sound) chime();
        if (speak) {
            final String say = text;
            h.postDelayed(() -> speak(say), sound ? 900 : 0);
        }
        int secs = seconds > 0 ? seconds : a.seconds;
        h.postDelayed(hideRun, secs * 1000L);
    }

    public void hide() {
        h.removeCallbacks(hideRun);
        currentText = "";
        if (added) {
            try { wm.removeView(root); } catch (Exception ignored) { }
            added = false;
        }
    }

    /** Keep the message above windows added later */
    public void raise() {
        if (!added) return;
        try {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) root.getLayoutParams();
            wm.removeView(root);
            wm.addView(root, p);
        } catch (Exception ignored) { }
    }

    public void release() {
        hide();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }

    private void chime() {
        new Thread(() -> {
            try {
                ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
                tg.startTone(ToneGenerator.TONE_PROP_ACK, 250);
                Thread.sleep(350);
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 300);
                Thread.sleep(450);
                tg.release();
            } catch (Exception ignored) { }
        }).start();
    }

    private void speak(String text) {
        if (tts == null) {
            tts = new TextToSpeech(ctx, status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) say(text);
            });
        } else if (ttsReady) {
            say(text);
        }
    }

    private void say(String text) {
        boolean hebrew = text.matches("(?s).*[\\u0590-\\u05FF].*");
        Locale loc = hebrew ? new Locale("he", "IL") : Locale.US;
        if (tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(loc);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "announce");
    }

    private Typeface typeface(String font) {
        try {
            if (font != null && font.startsWith("file:")) {
                File f = new File(fontsDir, new File(font.substring(5)).getName());
                if (f.isFile()) return Typeface.create(Typeface.createFromFile(f), Typeface.BOLD);
            }
            return Typeface.create(font == null ? "sans-serif" : font, Typeface.BOLD);
        } catch (Exception e) {
            return Typeface.DEFAULT_BOLD;
        }
    }
}
