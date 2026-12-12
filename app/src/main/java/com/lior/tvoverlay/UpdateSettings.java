package com.lior.tvoverlay;

import android.content.Context;
import android.content.SharedPreferences;

/** Update source settings, kept apart from config.json so the token is never sent back to the panel. */
public final class UpdateSettings {
    public String repo = "lroubinov/tv-overlay";
    public String token = "";
    public boolean auto = true;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("update", Context.MODE_PRIVATE);
    }

    public static UpdateSettings load(Context c) {
        SharedPreferences p = prefs(c);
        UpdateSettings s = new UpdateSettings();
        s.repo = p.getString("repo", s.repo);
        s.token = p.getString("token", "");
        s.auto = p.getBoolean("auto", true);
        return s;
    }

    /** token == null keeps the stored token; "" removes it */
    public static void save(Context c, String repo, String token, boolean auto) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (repo != null && repo.matches("[\\w.-]+/[\\w.-]+")) e.putString("repo", repo);
        if (token != null) e.putString("token", token.trim());
        e.putBoolean("auto", auto);
        e.apply();
    }
}
