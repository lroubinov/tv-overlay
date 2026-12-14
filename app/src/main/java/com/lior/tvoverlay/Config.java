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
    /** Custom media folder chosen by the user (empty = use storageIndex) */
    public String mediaPath = "";
    /** he | en */
    public String lang = "he";
    public boolean autoStart = true;
    public List<Zone> zones = new ArrayList<>();
    public Ticker ticker = new Ticker();
    public Announce announce = new Announce();

    // ------------------------------------------------------------------ urgent messages ("call number 23 to room 2")

    public static class Announce {
        /** center | top | fullscreen */
        public String style = "center";
        public int seconds = 15;
        /** text size, % of screen height */
        public int textPercent = 9;
        public String bg = "#F0B00020";
        public String color = "#FFFFFFFF";
        public String font = "sans-serif";
        public boolean sound = true;
        /** read the text aloud (text-to-speech) */
        public boolean speak = false;
        /** saved quick messages */
        public List<String> presets = new ArrayList<>();

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("style", style); o.put("seconds", seconds); o.put("textPercent", textPercent);
            o.put("bg", bg); o.put("color", color); o.put("font", font);
            o.put("sound", sound); o.put("speak", speak); o.put("presets", toArr(presets));
            return o;
        }

        static Announce fromJson(JSONObject o) {
            Announce a = new Announce();
            if (o == null) return a;
            a.style = o.optString("style", a.style);
            a.seconds = clamp(o.optInt("seconds", a.seconds), 2, 3600);
            a.textPercent = clamp(o.optInt("textPercent", a.textPercent), 3, 30);
            a.bg = o.optString("bg", a.bg);
            a.color = o.optString("color", a.color);
            a.font = o.optString("font", a.font);
            a.sound = o.optBoolean("sound", a.sound);
            a.speak = o.optBoolean("speak", a.speak);
            a.presets = fromArr(o.optJSONArray("presets"));
            return a;
        }
    }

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
        /** sequential | shuffle */
        public String order = "sequential";
        /** interval mode – when to hide: time | videoEnd (finish the running video) | playlistEnd */
        public String endMode = "time";
        /** "transparent" or #AARRGGBB / #RRGGBB */
        public String bg = "#FF000000";
        /** contain | cover (images) */
        public String fit = "contain";
        /** frame around the window, px at 1080p (0 = none) */
        public int borderWidth = 0;
        public String borderColor = "#FFFFFFFF";
        /** between images / pages: none | fade | slide */
        public String transition = "fade";
        /** file names in the media folder, or http(s) URLs (YouTube / web pages) */
        public List<String> playlist = new ArrayList<>();

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("enabled", enabled);
            o.put("layout", layout); o.put("position", position); o.put("sizePercent", sizePercent);
            o.put("x", x); o.put("y", y); o.put("w", w); o.put("h", h);
            o.put("opacity", opacity); o.put("mode", mode);
            o.put("showSeconds", showSeconds); o.put("intervalMinutes", intervalMinutes);
            o.put("imageSeconds", imageSeconds); o.put("mute", mute);
            o.put("order", order); o.put("endMode", endMode); o.put("bg", bg); o.put("fit", fit);
            o.put("borderWidth", borderWidth); o.put("borderColor", borderColor);
            o.put("transition", transition);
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
            z.order = o.optString("order", z.order);
            z.endMode = o.optString("endMode", z.endMode);
            z.bg = o.optString("bg", z.bg);
            z.fit = o.optString("fit", z.fit);
            z.borderWidth = clamp(o.optInt("borderWidth", 0), 0, 60);
            z.borderColor = o.optString("borderColor", z.borderColor);
            z.transition = o.optString("transition", z.transition);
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
        /** Pause between messages, seconds (no longer used – messages run continuously) */
        public int gapSeconds = 1;
        /** Sign between messages in the continuous strip */
        public String divider = "•";
        /** Line between the bar and the picture, px at 1080p (0 = none) */
        public int separatorWidth = 0;
        public String separatorColor = "#FFFFAA28";

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("enabled", enabled); o.put("texts", toArr(texts)); o.put("position", position);
            o.put("heightPercent", heightPercent); o.put("fontSizePercent", fontSizePercent);
            o.put("font", font); o.put("bold", bold); o.put("speed", speed);
            o.put("color", color); o.put("bg", bg); o.put("gapSeconds", gapSeconds); o.put("divider", divider);
            o.put("separatorWidth", separatorWidth); o.put("separatorColor", separatorColor);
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
            t.divider = o.optString("divider", t.divider);
            t.separatorWidth = clamp(o.optInt("separatorWidth", 0), 0, 40);
            t.separatorColor = o.optString("separatorColor", t.separatorColor);
            return t;
        }
    }

    // ------------------------------------------------------------------ JSON

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("version", 2);
            o.put("storageIndex", storageIndex);
            o.put("mediaPath", mediaPath);
            o.put("lang", lang);
            o.put("autoStart", autoStart);
            JSONArray a = new JSONArray();
            for (Zone z : zones) a.put(z.toJson());
            o.put("zones", a);
            o.put("ticker", ticker.toJson());
            o.put("announce", announce.toJson());
        } catch (Exception ignored) { }
        return o;
    }

    public static Config fromJson(JSONObject o) {
        Config c = new Config();
        c.storageIndex = Math.max(0, o.optInt("storageIndex", 0));
        c.mediaPath = o.optString("mediaPath", "");
        c.lang = "en".equals(o.optString("lang", "he")) ? "en" : "he";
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
        c.announce = Announce.fromJson(o.optJSONObject("announce"));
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
