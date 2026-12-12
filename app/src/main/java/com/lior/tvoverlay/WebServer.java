package com.lior.tvoverlay;

import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny dependency-free HTTP server. Open http://TV-IP:8080 from a phone or PC
 * on the same network to upload media and change the settings.
 */
public class WebServer extends Thread {

    private final OverlayService svc;
    private final int port;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private volatile boolean stopped = false;
    private ServerSocket ss;

    public WebServer(OverlayService svc, int port) {
        super("TvOverlay-WebServer");
        this.svc = svc;
        this.port = port;
        setDaemon(true);
    }

    @Override
    public void run() {
        try {
            ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            while (!stopped) {
                Socket s = ss.accept();
                pool.execute(() -> handle(s));
            }
        } catch (Exception ignored) { }
    }

    public void shutdown() {
        stopped = true;
        try { if (ss != null) ss.close(); } catch (Exception ignored) { }
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------

    private void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(180_000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();

            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] rl = lines[0].split(" ");
            if (rl.length < 2) return;
            String method = rl[0].toUpperCase(Locale.ROOT);
            String target = rl[1];

            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT),
                        lines[i].substring(c + 1).trim());
            }
            long len = 0;
            try { len = Long.parseLong(headers.getOrDefault("content-length", "0")); } catch (Exception ignored) { }

            String path = target;
            Map<String, String> q = new HashMap<>();
            int qi = target.indexOf('?');
            if (qi >= 0) {
                path = target.substring(0, qi);
                for (String kv : target.substring(qi + 1).split("&")) {
                    int e = kv.indexOf('=');
                    if (e > 0) q.put(dec(kv.substring(0, e)), dec(kv.substring(e + 1)));
                }
            }
            String token = headers.getOrDefault("x-token", q.getOrDefault("t", ""));
            boolean local = sock.getInetAddress() != null && sock.getInetAddress().isLoopbackAddress();
            // pages and login are open; everything else needs the password (if one is set)
            boolean open = path.equals("/") || path.equals("/index.html") || path.equals("/call")
                    || path.equals("/yt.html") || path.equals("/api/login") || path.equals("/api/auth")
                    || method.equals("OPTIONS");
            if (!open && !local && !Auth.check(svc, token)) {
                send(out, 401, "application/json; charset=utf-8", "{\"auth\":true}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            route(method, path, q, len, in, out, token);
        } catch (Exception ignored) { }
    }

    private void route(String method, String path, Map<String, String> q, long len,
                       InputStream in, OutputStream out, String token) throws Exception {
        if (method.equals("OPTIONS")) {
            send(out, 204, "text/plain", new byte[0]);

        } else if (method.equals("GET") && path.equals("/api/auth")) {
            sendJson(out, new JSONObject().put("enabled", Auth.enabled(svc))
                    .put("ok", Auth.check(svc, token)));

        } else if (method.equals("POST") && path.equals("/api/login")) {
            JSONObject o = new JSONObject(new String(readBody(in, len, 10_000), StandardCharsets.UTF_8));
            String t = Auth.login(svc, o.optString("password", ""));
            if (t == null) send(out, 403, "application/json; charset=utf-8", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
            else sendJson(out, new JSONObject().put("ok", true).put("token", t));

        } else if (method.equals("POST") && path.equals("/api/logout")) {
            Auth.logout(svc, token);
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/password")) {
            JSONObject o = new JSONObject(new String(readBody(in, len, 10_000), StandardCharsets.UTF_8));
            String nw = o.optString("new", "");
            if (!nw.isEmpty() && nw.length() < 4) {
                send(out, 400, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"short\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String t = Auth.setPassword(svc, o.optString("current", ""), nw);
            if (t == null) send(out, 403, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"wrong\"}".getBytes(StandardCharsets.UTF_8));
            else sendJson(out, new JSONObject().put("ok", true).put("token", t).put("enabled", !nw.isEmpty()));

        } else if (method.equals("GET") && path.equals("/api/backup")) {
            boolean media = "1".equals(q.get("media"));
            String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date());
            String h = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n"
                    + "Content-Disposition: attachment; filename=\"tvoverlay-" + (media ? "full" : "settings")
                    + "-" + day + ".zip\"\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            out.write(h.getBytes(StandardCharsets.ISO_8859_1));
            Backup.write(svc, out, media);
            out.flush();

        } else if ((method.equals("PUT") || method.equals("POST")) && path.equals("/api/restore")) {
            File tmp = new File(svc.getCacheDir(), "restore.zip");
            try (FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[256 * 1024];
                long left = len;
                while (left > 0) {
                    int r = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (r < 0) break;
                    fo.write(buf, 0, r);
                    left -= r;
                }
            }
            try {
                int n = Backup.restore(svc, tmp);
                sendJson(out, new JSONObject().put("ok", true).put("files", n));
            } catch (Exception e) {
                send(out, 400, "application/json; charset=utf-8",
                        new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage()))
                                .toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }

        } else if (method.equals("GET") && (path.equals("/") || path.equals("/index.html"))) {
            send(out, 200, "text/html; charset=utf-8", readAsset("panel.html"));

        } else if (method.equals("GET") && path.equals("/yt.html")) {
            send(out, 200, "text/html; charset=utf-8", readAsset("yt.html"));

        } else if (method.equals("GET") && path.equals("/api/state")) {
            sendJson(out, state());

        } else if (method.equals("POST") && path.equals("/api/config")) {
            byte[] body = readBody(in, len, 2_000_000);
            Config c = Config.fromJson(new JSONObject(new String(body, StandardCharsets.UTF_8)));
            svc.updateConfig(c);
            sendJson(out, ok());

        } else if ((method.equals("PUT") || method.equals("POST")) && path.equals("/api/upload")) {
            String raw = q.get("name");
            String font = fontName(raw);
            String name = font != null ? font : safeName(raw);
            if (name == null) { send(out, 400, "text/plain", "bad file name / type".getBytes()); return; }
            File dir = font != null ? svc.getFontsDir() : svc.getMediaDir();
            File dst = new File(dir, name);
            File tmp = new File(dir, name + ".part");
            try (FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[256 * 1024];
                long left = len;
                while (left > 0) {
                    int r = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (r < 0) break;
                    fo.write(buf, 0, r);
                    left -= r;
                }
                if (left > 0) throw new Exception("upload interrupted");
            }
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(dst);
            if (font != null) svc.fontsChanged(); else svc.fileAdded(name);
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/delete")) {
            String raw = q.get("name");
            String font = fontName(raw);
            if (font != null) {
                //noinspection ResultOfMethodCallIgnored
                new File(svc.getFontsDir(), font).delete();
                svc.fontsChanged();
            } else {
                String name = safeName(raw);
                if (name != null) {
                    //noinspection ResultOfMethodCallIgnored
                    new File(svc.getMediaDir(), name).delete();
                    svc.fileDeleted(name);
                }
            }
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/show")) {
            svc.requestShow(q.get("zone"));
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/hide")) {
            svc.requestHide(q.get("zone"));
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/announce")) {
            JSONObject o = new JSONObject(new String(readBody(in, len, 100_000), StandardCharsets.UTF_8));
            svc.requestAnnounce(o.optString("text", ""), o.optInt("seconds", 0),
                    o.has("sound") ? o.optBoolean("sound") : null,
                    o.has("speak") ? o.optBoolean("speak") : null);
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/announce/hide")) {
            svc.requestAnnounceHide();
            sendJson(out, ok());

        } else if (method.equals("GET") && path.equals("/call")) {
            send(out, 200, "text/html; charset=utf-8", readAsset("call.html"));

        } else if (method.equals("POST") && path.equals("/api/grant")) {
            String r = AdbSelfGrant.run(svc);
            svc.updateConfig(svc.getConfig().copy());   // re-apply with new permissions
            sendJson(out, new JSONObject().put("result", r)
                    .put("overlayPermission", Settings.canDrawOverlays(svc))
                    .put("storagePermission", OverlayService.hasStoragePermission(svc)));

        } else if (method.equals("GET") && path.equals("/api/browse")) {
            sendJson(out, browse(q.get("path")));

        } else if (method.equals("POST") && path.equals("/api/mkdir")) {
            File parent = new File(q.getOrDefault("path", ""));
            String n = new File(q.getOrDefault("name", "")).getName().trim();
            boolean okDir = !n.isEmpty() && insideRoots(parent) && new File(parent, n).mkdirs();
            sendJson(out, new JSONObject().put("ok", okDir).put("path", new File(parent, n).getAbsolutePath()));

        } else if (method.equals("POST") && path.equals("/api/update/settings")) {
            JSONObject o = new JSONObject(new String(readBody(in, len, 100_000), StandardCharsets.UTF_8));
            UpdateSettings.save(svc, o.optString("repo", null),
                    o.has("token") ? o.optString("token", "") : null, o.optBoolean("auto", true));
            sendJson(out, ok());

        } else if (method.equals("POST") && path.equals("/api/update/check")) {
            String r = Updater.checkAndInstall(svc, "1".equals(q.get("force")));
            sendJson(out, new JSONObject().put("result", r).put("latest", Updater.latestBuild)
                    .put("current", Updater.currentBuild(svc)));

        } else if (method.equals("GET") && path.startsWith("/media/")) {
            String name = safeName(dec(path.substring(7)));
            File f = name == null ? null : new File(svc.getMediaDir(), name);
            if (f == null || !f.isFile()) { send(out, 404, "text/plain", "not found".getBytes()); return; }
            sendFile(out, f);

        } else {
            send(out, 404, "text/plain", "not found".getBytes());
        }
    }

    private JSONObject state() throws Exception {
        JSONObject o = new JSONObject();
        o.put("config", svc.getConfig().toJson());
        o.put("visible", svc.visibleJson());
        o.put("overlayPermission", Settings.canDrawOverlays(svc));
        o.put("storagePermission", OverlayService.hasStoragePermission(svc));
        o.put("storages", svc.storageJson());
        o.put("mediaDir", svc.getMediaDir().getAbsolutePath());
        JSONArray fonts = new JSONArray();
        File[] fl = svc.getFontsDir().listFiles();
        if (fl != null) for (File f : fl) if (f.isFile() && OverlayService.isFont(f.getName())) fonts.put(f.getName());
        o.put("fonts", fonts);
        JSONArray files = new JSONArray();
        File[] list = svc.getMediaDir().listFiles();
        if (list != null) {
            Arrays.sort(list, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : list) {
                if (!f.isFile() || !(OverlayService.isImage(f.getName()) || OverlayService.isVideo(f.getName()))) continue;
                JSONObject j = new JSONObject();
                j.put("name", f.getName());
                j.put("size", f.length());
                j.put("video", OverlayService.isVideo(f.getName()));
                files.put(j);
            }
        }
        o.put("files", files);
        UpdateSettings us = UpdateSettings.load(svc);
        o.put("update", new JSONObject().put("repo", us.repo).put("hasToken", !us.token.isEmpty())
                .put("auto", us.auto).put("current", Updater.currentBuild(svc))
                .put("latest", Updater.latestBuild).put("status", Updater.lastStatus));
        o.put("ip", NetUtil.localIp());
        o.put("announcement", svc.currentAnnouncement());
        o.put("passwordEnabled", Auth.enabled(svc));
        return o;
    }

    // ------------------------------------------------------------------ folder picker

    private boolean insideRoots(File f) {
        try {
            String p = f.getCanonicalPath();
            for (File r : svc.browseRoots()) if (p.startsWith(r.getCanonicalPath())) return true;
        } catch (Exception ignored) { }
        return false;
    }

    private JSONObject browse(String path) throws Exception {
        JSONObject o = new JSONObject();
        List<File> roots = svc.browseRoots();
        JSONArray ra = new JSONArray();
        for (File r : roots) ra.put(r.getAbsolutePath());
        o.put("roots", ra);
        File dir = (path == null || path.isEmpty()) ? roots.get(0) : new File(path);
        if (!insideRoots(dir) || !dir.isDirectory()) dir = roots.get(0);
        o.put("path", dir.getAbsolutePath());
        File parent = dir.getParentFile();
        o.put("parent", parent != null && insideRoots(parent) ? parent.getAbsolutePath() : "");
        o.put("writable", dir.canWrite());
        JSONArray dirs = new JSONArray();
        File[] l = dir.listFiles();
        if (l != null) {
            Arrays.sort(l, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : l) if (f.isDirectory() && !f.getName().startsWith(".")) dirs.put(f.getName());
        }
        o.put("dirs", dirs);
        o.put("storagePermission", OverlayService.hasStoragePermission(svc));
        return o;
    }

    // ------------------------------------------------------------------ helpers

    private static JSONObject ok() throws Exception {
        return new JSONObject().put("ok", true);
    }

    /** Only plain file names with a known media extension; no paths. */
    private static String safeName(String n) {
        if (n == null) return null;
        n = new File(n).getName().trim();
        if (n.isEmpty() || n.startsWith(".")) return null;
        if (!OverlayService.isImage(n) && !OverlayService.isVideo(n)) return null;
        return n;
    }

    private static String fontName(String n) {
        if (n == null) return null;
        n = new File(n).getName().trim();
        if (n.isEmpty() || n.startsWith(".") || !OverlayService.isFont(n)) return null;
        return n;
    }

    private static String dec(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private byte[] readAsset(String name) throws Exception {
        try (InputStream a = svc.getAssets().open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int r;
            while ((r = a.read(b)) > 0) bo.write(b, 0, r);
            return bo.toByteArray();
        }
    }

    private static String readHead(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int state = 0;
        while (bo.size() < 32_768) {
            int c = in.read();
            if (c < 0) return null;
            bo.write(c);
            if ((state == 0 || state == 2) && c == '\r') state++;
            else if ((state == 1 || state == 3) && c == '\n') state++;
            else state = (c == '\r') ? 1 : 0;
            if (state == 4) return new String(bo.toByteArray(), StandardCharsets.ISO_8859_1);
        }
        return null;
    }

    private static byte[] readBody(InputStream in, long len, int max) throws Exception {
        if (len > max) throw new Exception("too large");
        byte[] b = new byte[(int) len];
        int off = 0;
        while (off < b.length) {
            int r = in.read(b, off, b.length - off);
            if (r < 0) break;
            off += r;
        }
        return b;
    }

    private static void sendJson(OutputStream out, JSONObject o) throws Exception {
        send(out, 200, "application/json; charset=utf-8", o.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws Exception {
        String h = "HTTP/1.1 " + code + " " + (code < 300 ? "OK" : "Error") + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Methods: GET, POST, PUT, OPTIONS\r\n"
                + "Access-Control-Allow-Headers: *\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static void sendFile(OutputStream out, File f) throws Exception {
        String n = f.getName().toLowerCase(Locale.ROOT);
        String type = n.endsWith(".png") ? "image/png"
                : n.endsWith(".webp") ? "image/webp"
                : n.endsWith(".gif") ? "image/gif"
                : n.endsWith(".bmp") ? "image/bmp"
                : n.endsWith(".mp4") || n.endsWith(".m4v") ? "video/mp4"
                : n.endsWith(".webm") ? "video/webm"
                : OverlayService.isVideo(n) ? "application/octet-stream" : "image/jpeg";
        String h = "HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + f.length()
                + "\r\nCache-Control: max-age=3600\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.ISO_8859_1));
        try (FileInputStream fi = new FileInputStream(f)) {
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = fi.read(b)) > 0) out.write(b, 0, r);
        }
        out.flush();
    }
}
