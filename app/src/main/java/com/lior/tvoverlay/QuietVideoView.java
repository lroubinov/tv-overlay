package com.lior.tvoverlay;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;

/**
 * Video player on a TextureView + MediaPlayer.
 * Unlike VideoView it never requests audio focus (on any Android version),
 * so VLC / STINGTV keep playing. Being a TextureView it also fades, slides and clips.
 */
public class QuietVideoView extends TextureView implements TextureView.SurfaceTextureListener {

    private MediaPlayer mp;
    private Surface surface;
    private String pendingPath;
    private boolean muted = true;
    private boolean cover = false;
    private int videoW, videoH;

    private MediaPlayer.OnCompletionListener onCompletion;
    private MediaPlayer.OnErrorListener onError;

    public QuietVideoView(Context ctx) {
        super(ctx);
        setSurfaceTextureListener(this);
        setOpaque(false);
    }

    public void setOnCompletionListener(MediaPlayer.OnCompletionListener l) { onCompletion = l; }
    public void setOnErrorListener(MediaPlayer.OnErrorListener l) { onError = l; }
    public void setMuted(boolean m) {
        muted = m;
        if (mp != null) {
            try { mp.setVolume(m ? 0f : 1f, m ? 0f : 1f); } catch (Exception ignored) { }
        }
    }
    public void setCover(boolean c) { cover = c; applyTransform(); }

    /** Load and play a file */
    public void play(String path) {
        stopPlayback();
        pendingPath = path;
        if (surface != null) open();
    }

    private void open() {
        if (pendingPath == null || surface == null) return;
        final String path = pendingPath;
        pendingPath = null;
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            mp.setSurface(surface);
            mp.setDataSource(path);
            mp.setOnVideoSizeChangedListener((p, w, h) -> {
                videoW = w;
                videoH = h;
                applyTransform();
            });
            mp.setOnPreparedListener(p -> {
                setMuted(muted);
                p.start();
            });
            mp.setOnCompletionListener(p -> { if (onCompletion != null) onCompletion.onCompletion(p); });
            mp.setOnErrorListener((p, what, extra) -> onError == null || onError.onError(p, what, extra));
            mp.prepareAsync();
        } catch (Exception e) {
            if (onError != null) onError.onError(mp, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0);
        }
    }

    public void stopPlayback() {
        pendingPath = null;
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        videoW = videoH = 0;
    }

    /** Keep the video's aspect ratio: fit inside (contain) or fill and crop (cover) */
    private void applyTransform() {
        int vw = getWidth(), vh = getHeight();
        if (vw == 0 || vh == 0 || videoW == 0 || videoH == 0) return;
        float sx = vw / (float) videoW, sy = vh / (float) videoH;
        float s = cover ? Math.max(sx, sy) : Math.min(sx, sy);
        float w = videoW * s, h = videoH * s;
        Matrix m = new Matrix();
        m.setScale(w / vw, h / vh, vw / 2f, vh / 2f);
        setTransform(m);
    }

    // ------------------------------------------------------------------ surface

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        surface = new Surface(st);
        open();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        applyTransform();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        stopPlayback();
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) { }
}
