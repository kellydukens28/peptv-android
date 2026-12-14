package com.peptv.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Données gardées sur le téléphone (jeton d'appareil, dernière notification, compte). */
final class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("peptv", Context.MODE_PRIVATE);
    }
    static String token(Context c) { return sp(c).getString("token", ""); }

    /** Kle sekrè aparèy la pou siyen lyen notifikasyon yo (lòt app pa ka konnen l). */
    static synchronized String intentKey(Context c) {
        String k = sp(c).getString("intent_key", "");
        if (k.length() < 32) {
            byte[] b = new byte[32];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            k = sb.toString();
            sp(c).edit().putString("intent_key", k).commit();
        }
        return k;
    }
    static void setToken(Context c, String t) {
        // Nouvo token = nouvo kont: nou rekòmanse kontè notifikasyon yo.
        sp(c).edit().putString("token", t == null ? "" : t).putLong("last_id", 0L).putBoolean("primed", false).apply();
    }
    static boolean primed(Context c) { return sp(c).getBoolean("primed", false); }
    static void setPrimed(Context c) { sp(c).edit().putBoolean("primed", true).apply(); }
    static long lastId(Context c) { return sp(c).getLong("last_id", 0L); }
    static void setLastId(Context c, long id) { sp(c).edit().putLong("last_id", id).apply(); }
    static boolean realtime(Context c) { return sp(c).getBoolean("realtime", false); }
    static void setRealtime(Context c, boolean on) { sp(c).edit().putBoolean("realtime", on).apply(); }
    static int interval(Context c) { return sp(c).getInt("interval", 30); }
    static void setInterval(Context c, int s) { sp(c).edit().putInt("interval", Math.max(15, Math.min(300, s))).apply(); }
    /** ID du compte connecté ("" = invité), pour OneSignal. */
    static String user(Context c) { return sp(c).getString("user", ""); }
    static void setUser(Context c, String u) { sp(c).edit().putString("user", u == null ? "" : u).apply(); }
    /** Notifikasyon aktive (toggle nan paj Kont lan). */
    static boolean pushOn(Context c) { return sp(c).getBoolean("push_on", true); }
    static void setPushOn(Context c, boolean on) { sp(c).edit().putBoolean("push_on", on).apply(); }
    private Prefs() {}
}
