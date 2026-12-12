package com.lior.tvoverlay;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Backup / restore as a ZIP: config.json + fonts/ (+ media/ when asked).
 * Restoring on another TV box copies the whole setup in one go.
 * The update token and the panel password are never included.
 */
public final class Backup {
    private Backup() { }

    public static void write(OverlayService svc, OutputStream raw, boolean withMedia) throws Exception {
        ZipOutputStream zip = new ZipOutputStream(raw);
        zip.putNextEntry(new ZipEntry("config.json"));
        zip.write(svc.getConfig().toJson().toString(2).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        addDir(zip, svc.getFontsDir(), "fonts/");
        if (withMedia) addDir(zip, svc.getMediaDir(), "media/");
        zip.finish();
        zip.flush();
    }

    private static void addDir(ZipOutputStream zip, File dir, String prefix) throws Exception {
        File[] files = dir.listFiles();
        if (files == null) return;
        byte[] buf = new byte[64 * 1024];
        for (File f : files) {
            if (!f.isFile() || f.getName().endsWith(".part")) continue;
            zip.putNextEntry(new ZipEntry(prefix + f.getName()));
            try (InputStream in = new FileInputStream(f)) {
                int r;
                while ((r = in.read(buf)) > 0) zip.write(buf, 0, r);
            }
            zip.closeEntry();
        }
    }

    /**
     * Restore from a ZIP (or a bare config.json).
     * This box's own storage choice (folder / USB) is kept.
     * @return number of files restored
     */
    public static int restore(OverlayService svc, File upload) throws Exception {
        Config current = svc.getConfig();
        Config restored = null;
        int count = 0;

        byte[] magic = new byte[2];
        try (InputStream in = new FileInputStream(upload)) {
            //noinspection ResultOfMethodCallIgnored
            in.read(magic);
        }
        if (magic[0] == 'P' && magic[1] == 'K') {
            try (ZipFile zf = new ZipFile(upload)) {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.isDirectory()) continue;
                    String n = e.getName().replace('\\', '/');
                    String base = new File(n).getName();          // no paths from the zip ("zip slip")
                    if (base.isEmpty() || base.startsWith(".")) continue;
                    if (n.equals("config.json")) {
                        restored = Config.fromJson(new JSONObject(readAll(zf.getInputStream(e))));
                    } else if (n.startsWith("fonts/") && OverlayService.isFont(base)) {
                        copy(zf.getInputStream(e), new File(svc.getFontsDir(), base));
                        count++;
                    } else if (n.startsWith("media/")
                            && (OverlayService.isImage(base) || OverlayService.isVideo(base))) {
                        copy(zf.getInputStream(e), new File(svc.getMediaDir(), base));
                        count++;
                    }
                }
            }
        } else {
            try (InputStream in = new FileInputStream(upload)) {
                restored = Config.fromJson(new JSONObject(readAll(in)));
            }
        }
        if (restored == null) throw new Exception("no config.json in backup");
        restored.mediaPath = current.mediaPath;
        restored.storageIndex = current.storageIndex;
        svc.updateConfig(restored);
        return count;
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream i = in) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = i.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        }
    }

    private static void copy(InputStream in, File dst) throws Exception {
        File tmp = new File(dst.getPath() + ".part");
        try (InputStream i = in; OutputStream o = new FileOutputStream(tmp)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = i.read(buf)) > 0) o.write(buf, 0, r);
        }
        //noinspection ResultOfMethodCallIgnored
        dst.delete();
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(dst);
    }
}
