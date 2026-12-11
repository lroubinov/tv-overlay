package com.lior.tvoverlay;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** All user settings, stored as JSON in the app's private files folder. */
public class Config {

    /** Which storage volume holds the media (index into getExternalFilesDirs) */
    public int storageIndex = 0;
    public boolean autoStart = true;
    public List<Zone> zones = new ArrayList<>();
    public Ticker ticker = new Ticker();

    // ------------------------------------------------------------------ window ("zone")

    public static class Zone {
        public String id = "z1";
        public String name = "חלון 1";
        public boolean enabled = true;
        /** corner | side | top | bottom | fullscreen | custom */
        public String layout = "corner";
        /** corner: tl | tr | bl | br ; side: left | right */
        public String position = "br";
        public int sizePercent = 30;
        /** custom layout, in % of the screen */
        public int x = 60, y = 55, w = 35, h = 35;
        public int opacity = 100;
        /** always | interval */
        public String mode = "always";
        public int showSeconds = 30;
        public int intervalMinutes = 5;
        public int imageSeconds = 8;
        public boolean mute = true;
        public List<String> playlist = new ArrayList<>();

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("enabled", enabled);
            o.put("layout", layout); o.put("position", position); o.put("sizePercent", sizePercent);
            o.put("x", x); o.put("y", y); o.put("w", w); o.put("h", h);
            o.put("opacity", opacity); o.put("mode", mode);
            o.put("showSeconds", showSeconds); o.put("intervalMinutes", intervalMinutes);
            o.put("imageSeconds", imageSeconds); o.put("mute", mute);
            o.put("playlist", toArr(playlist));
            return o;
        }

        static Zone fromJson(JSONObject o) {
            Zone z = new Zone();
            z.id = o.optString("id", z.id);
            z.name = o.optString("name", z.name);
            z.enabled = o.optBoolean("enabled", true);
            z.layout = o.optString("layout", z.layout);
            z.position = o.optString("position", z.position);
            z.sizePercent = clamp(o.optInt("sizePercent", z.sizePercent), 5, 100);
            z.x = clamp(o.optInt("x", z.x), 0, 99);
            z.y = clamp(o.optInt("y", z.y), 0, 99);
            z.w = clamp(o.optInt("w", z.w), 3, 100);
            z.h = clamp(o.optInt("h", z.h), 3, 100);
            z.opacity = clamp(o.optInt("opacity", z.opacity), 10, 100);
            z.mode = o.optString("mode", z.mode);
            z.showSeconds = clamp(o.optInt("showSeconds", z.showSeconds), 3, 86400);
            z.intervalMinutes = clamp(o.optInt("intervalMinutes", z.intervalMinutes), 1, 1440);
            z.imageSeconds = clamp(o.optInt("imageSeconds", z.imageSeconds), 2, 3600);
            z.mute = o.optBoolean("mute", o.optBoolean("muteVideo", true));
            z.playlist = fromArr(o.optJSONArray("playlist"));
            return z;
        }
    }

    // ------------------------------------------------------------------ scrolling text bar

    public static class Ticker {
        public boolean enabled = false;
        /** Several messages, shown one after another */
        public List<String> texts = new ArrayList<>();
        /** bottom | top */
        public String position = "bottom";
        /** Bar height, % of screen height */
        public int heightPercent = 7;
        /** Text size, % of bar height */
        public int fontSizePercent = 60;
        /** System family (sans-serif, serif, monospace, sans-serif-condensed...) or file:Name.ttf */
        public String font = "sans-serif";
        public boolean bold = true;
        /** pixels per second at 1080p */
        public int speed = 120;
        public String color = "#FFFFFF";
        public String bg = "#CC000000";
        /** Pause between messages, seconds */
        public int gapSeconds = 1;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("enabled", enabled); o.put("texts", toArr(texts)); o.put("position", position);
            o.put("heightPercent", heightPercent); o.put("fontSizePercent", fontSizePercent);
            o.put("font", font); o.put("bold", bold); o.put("speed", speed);
            o.put("color", color); o.put("bg", bg); o.put("gapSeconds", gapSeconds);
            return o;
        }

        static Ticker fromJson(JSONObject o) {
            Ticker t = new Ticker();
            t.enabled = o.optBoolean("enabled", false);
            t.texts = fromArr(o.optJSONArray("texts"));
            t.position = o.optString("position", t.position);
            t.heightPercent = clamp(o.optInt("heightPercent", t.heightPercent), 3, 25);
            t.fontSizePercent = clamp(o.optInt("fontSizePercent", t.fontSizePercent), 20, 95);
            t.font = o.optString("font", t.font);
            t.bold = o.optBoolean("bold", t.bold);
            t.speed = clamp(o.optInt("speed", t.speed), 20, 800);
            t.color = o.optString("color", t.color);
            t.bg = o.optString("bg", t.bg);
            t.gapSeconds = clamp(o.optInt("gapSeconds", t.gapSeconds), 0, 600);
            return t;
        }
    }

    // ------------------------------------------------------------------ JSON

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("version", 2);
            o.put("storageIndex", storageIndex);
            o.put("autoStart", autoStart);
            JSONArray a = new JSONArray();
            for (Zone z : zones) a.put(z.toJson());
            o.put("zones", a);
            o.put("ticker", ticker.toJson());
        } catch (Exception ignored) { }
        return o;
    }

    public static Config fromJson(JSONObject o) {
        Config c = new Config();
        c.storageIndex = Math.max(0, o.optInt("storageIndex", 0));
        c.autoStart = o.optBoolean("autoStart", true);
        JSONArray zs = o.optJSONArray("zones");
        if (zs != null) {
            for (int i = 0; i < zs.length(); i++) {
                JSONObject zo = zs.optJSONObject(i);
                if (zo != null) c.zones.add(Zone.fromJson(zo));
            }
        } else if (o.has("layout")) {
            // settings saved by version 1 (single window)
            c.zones.add(Zone.fromJson(o));
        }
        JSONObject t = o.optJSONObject("ticker");
        if (t != null) {
            c.ticker = Ticker.fromJson(t);
        } else if (o.has("tickerText")) {
            c.ticker.enabled = o.optBoolean("tickerEnabled", false);
            String s = o.optString("tickerText", "").trim();
            if (!s.isEmpty()) c.ticker.texts.add(s);
        }
        if (c.zones.isEmpty()) c.zones.add(new Zone());
        return c;
    }

    public Config copy() {
        return fromJson(toJson());
    }

    public static Config load(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            return fromJson(new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return fromJson(new JSONObject());
        }
    }

    public void save(File f) {
        try {
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(toJson().toString(2).getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(f);
        } catch (Exception ignored) { }
    }

    static JSONArray toArr(List<String> l) {
        JSONArray a = new JSONArray();
        for (String s : l) a.put(s);
        return a;
    }

    static List<String> fromArr(JSONArray a) {
        List<String> l = new ArrayList<>();
        if (a == null) return l;
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, null);
            if (s != null && !l.contains(s)) l.add(s);
        }
        return l;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
