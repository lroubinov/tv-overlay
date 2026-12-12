package com.lior.tvoverlay;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Optional password for the web control panel.
 * Only a salted SHA-256 hash is stored. A successful login returns a random session token
 * that the browser sends with every request. Can be reset from the TV screen (physical access).
 */
public final class Auth {
    private Auth() { }

    private static final int MAX_TOKENS = 30;
    private static final SecureRandom RND = new SecureRandom();

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("auth", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return !prefs(c).getString("hash", "").isEmpty();
    }

    public static synchronized boolean check(Context c, String token) {
        if (!enabled(c)) return true;
        if (token == null || token.isEmpty()) return false;
        return prefs(c).getStringSet("tokens", new HashSet<>()).contains(token);
    }

    private static boolean verify(Context c, String password) {
        SharedPreferences p = prefs(c);
        String hash = p.getString("hash", "");
        if (hash.isEmpty()) return true;
        if (password == null) return false;
        return MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8),
                sha(p.getString("salt", "") + password).getBytes(StandardCharsets.UTF_8));
    }

    /** @return a session token, or null when the password is wrong */
    public static synchronized String login(Context c, String password) {
        if (!verify(c, password)) {
            try { Thread.sleep(1200); } catch (InterruptedException ignored) { }   // slow down guessing
            return null;
        }
        String token = randomHex(24);
        Set<String> tokens = new HashSet<>(prefs(c).getStringSet("tokens", new HashSet<>()));
        if (tokens.size() >= MAX_TOKENS) {
            List<String> l = new ArrayList<>(tokens);
            tokens = new HashSet<>(l.subList(l.size() - MAX_TOKENS / 2, l.size()));
        }
        tokens.add(token);
        prefs(c).edit().putStringSet("tokens", tokens).apply();
        return token;
    }

    public static synchronized void logout(Context c, String token) {
        Set<String> tokens = new HashSet<>(prefs(c).getStringSet("tokens", new HashSet<>()));
        tokens.remove(token);
        prefs(c).edit().putStringSet("tokens", tokens).apply();
    }

    /**
     * Set, change or remove (newPassword empty) the password.
     * @return a fresh token for the caller when a password is set, "" when removed, null when current is wrong
     */
    public static synchronized String setPassword(Context c, String current, String newPassword) {
        if (!verify(c, current)) return null;
        SharedPreferences.Editor e = prefs(c).edit();
        e.putStringSet("tokens", new HashSet<>());   // log everyone out
        if (newPassword == null || newPassword.isEmpty()) {
            e.remove("hash").remove("salt").apply();
            return "";
        }
        String salt = randomHex(16);
        e.putString("salt", salt).putString("hash", sha(salt + newPassword)).apply();
        return login(c, newPassword);
    }

    /** From the TV screen: remove the password completely */
    public static synchronized void reset(Context c) {
        prefs(c).edit().clear().apply();
    }

    private static String sha(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RND.nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
}
