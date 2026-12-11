package com.lior.tvoverlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StatFs;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Foreground service: draws several ad windows plus a scrolling ticker on top of
 * whatever app is running (VLC, STINGTV, YouTube...) and runs the web control panel.
 */
public class OverlayService extends Service implements ZonePlayer.Host {

    public static final String ACTION_STOP = "com.lior.tvoverlay.STOP";
    public static final String ACTION_SHOW = "com.lior.tvoverlay.SHOW";
    public static final String ACTION_HIDE = "com.lior.tvoverlay.HIDE";
    public static final int PORT = 8080;

    public static final int OVERLAY_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

    public static volatile boolean running = false;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private final List<ZonePlayer> players = new ArrayList<>();
    private TickerPlayer ticker;

    private volatile Config cfg;
    private File configFile;
    private File fontsDir;
    private WebServer server;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        configFile = new File(getFilesDir(), "config.json");
        fontsDir = new File(getFilesDir(), "fonts");
        //noinspection ResultOfMethodCallIgnored
        fontsDir.mkdirs();
        cfg = Config.load(configFile);

        startAsForeground();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        ticker = new TickerPlayer(this, wm, h, fontsDir);

        server = new WebServer(this, PORT);
        server.start();
        running = true;
        applyConfig();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(a)) stopSelf();
        else if (ACTION_SHOW.equals(a)) showZone(null);
        else if (ACTION_HIDE.equals(a)) hideZone(null);
        else applyConfig(); // e.g. permission was just granted
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        for (ZonePlayer p : players) p.stop();
        if (ticker != null) ticker.stop();
        if (server != null) server.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startAsForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("overlay", "TV Overlay",
                NotificationManager.IMPORTANCE_LOW));
        String ip = NetUtil.localIp();
        Notification n = new Notification.Builder(this, "overlay")
                .setContentTitle("TV Overlay פעיל")
                .setContentText("ניהול: http://" + (ip == null ? "<IP>" : ip) + ":" + PORT)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    // ------------------------------------------------------------------ apply

    /** Main thread only. */
    private void applyConfig() {
        for (ZonePlayer p : players) p.stop();
        players.clear();
        ticker.start(cfg.ticker);

        int[] s = screenSize(wm);
        ZonePlayer.Band band = new ZonePlayer.Band();
        band.height = TickerPlayer.heightFor(cfg.ticker, s[1]);
        band.top = "top".equals(cfg.ticker.position);

        File media = getMediaDir();
        for (Config.Zone z : cfg.zones) {
            ZonePlayer p = new ZonePlayer(this, wm, h, this);
            players.add(p);
            p.start(z, media, band);
        }
    }

    @Override
    public void onWindowAdded() {
        ticker.raise();
    }

    private void showZone(String id) {
        for (ZonePlayer p : players) if (id == null || id.equals(p.id())) p.showNow();
    }

    private void hideZone(String id) {
        for (ZonePlayer p : players) if (id == null || id.equals(p.id())) p.hideNow();
    }

    // ------------------------------------------------------------------ helpers

    public static int[] screenSize(WindowManager wm) {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    public static boolean isVideo(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".webm")
                || n.endsWith(".mov") || n.endsWith(".m4v") || n.endsWith(".3gp");
    }

    public static boolean isImage(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".gif");
    }

    public static boolean isFont(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".ttf") || n.endsWith(".otf");
    }

    /** Storage volumes this app can write to without extra permissions (internal, USB, SD) */
    public List<File> storageRoots() {
        List<File> out = new ArrayList<>();
        File[] dirs = getExternalFilesDirs(null);
        if (dirs != null) for (File d : dirs) if (d != null) out.add(d);
        if (out.isEmpty()) out.add(getFilesDir());
        return out;
    }

    public File getMediaDir() {
        List<File> roots = storageRoots();
        int i = cfg.storageIndex;
        File root = (i >= 0 && i < roots.size()) ? roots.get(i) : roots.get(0);
        File m = new File(root, "media");
        //noinspection ResultOfMethodCallIgnored
        m.mkdirs();
        return m;
    }

    public File getFontsDir() {
        return fontsDir;
    }

    public JSONArray storageJson() throws Exception {
        JSONArray a = new JSONArray();
        List<File> roots = storageRoots();
        for (int i = 0; i < roots.size(); i++) {
            File r = roots.get(i);
            JSONObject o = new JSONObject();
            o.put("index", i);
            o.put("path", new File(r, "media").getAbsolutePath());
            boolean removable = false;
            try { removable = Environment.isExternalStorageRemovable(r); } catch (Exception ignored) { }
            o.put("label", i == 0 ? "זיכרון פנימי של הממיר" : (removable ? "דיסק און קי / כרטיס " + i : "אחסון נוסף " + i));
            try {
                StatFs st = new StatFs(r.getAbsolutePath());
                o.put("free", st.getAvailableBytes());
                o.put("total", st.getTotalBytes());
            } catch (Exception ignored) { }
            a.put(o);
        }
        return a;
    }

    public Config getConfig() {
        return cfg;
    }

    public JSONObject visibleJson() throws Exception {
        JSONObject o = new JSONObject();
        for (ZonePlayer p : new ArrayList<>(players)) o.put(p.id(), p.isVisible());
        return o;
    }

    // ------------------------------------------------------------------ called from WebServer threads

    public void updateConfig(Config c) {
        h.post(() -> {
            cfg = c;
            c.save(configFile);
            applyConfig();
        });
    }

    /** New media file: add it to the first window's playlist if no window uses it yet */
    public void fileAdded(String name) {
        h.post(() -> {
            Config c = cfg.copy();
            boolean used = false;
            for (Config.Zone z : c.zones) if (z.playlist.contains(name)) used = true;
            if (!used && !c.zones.isEmpty()) c.zones.get(0).playlist.add(name);
            cfg = c;
            c.save(configFile);
            applyConfig();
        });
    }

    public void fileDeleted(String name) {
        h.post(() -> {
            Config c = cfg.copy();
            for (Config.Zone z : c.zones) z.playlist.remove(name);
            cfg = c;
            c.save(configFile);
            applyConfig();
        });
    }

    public void fontsChanged() {
        h.post(this::applyConfig);
    }

    public void requestShow(String zoneId) {
        h.post(() -> showZone(zoneId));
    }

    public void requestHide(String zoneId) {
        h.post(() -> hideZone(zoneId));
    }
}
