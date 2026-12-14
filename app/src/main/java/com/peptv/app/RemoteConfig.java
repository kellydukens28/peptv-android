package com.peptv.app;

import android.os.Build;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Configuration à distance (Admin > Application mobile) : modèle et couleurs du splash, barre d'état,
 * notifications, App ID OneSignal. Téléchargée à chaque ouverture et gardée pour la fois suivante :
 * les changements s'appliquent sans nouvel APK.
 */
final class RemoteConfig {
    private RemoteConfig() { }

    static final String SPLASH_IMAGE_FILE = "splash_image.bin";
    static final String SPLASH_LOGO_FILE = "splash_logo.bin";

    /** Télécharge (une seule fois par URL) l'image plein écran et le logo du splash pour le prochain lancement. */
    static void cacheSplashImages(Context c) {
        cacheOne(c, "splash_image", SPLASH_IMAGE_FILE);
        cacheOne(c, "splash_logo", SPLASH_LOGO_FILE);
    }

    private static void cacheOne(Context c, String key, String file) {
        java.io.File f = new java.io.File(c.getFilesDir(), file);
        String url = cached(c).optString(key, "").trim();
        String have = sp(c).getString("f_" + key, "");
        if (url.isEmpty()) { if (f.exists()) f.delete(); sp(c).edit().remove("f_" + key).apply(); return; }
        if (url.equals(have) && f.exists()) return;
        try {
            android.net.Uri u = android.net.Uri.parse(url), b = android.net.Uri.parse(Api.base(c));
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null || !u.getHost().equalsIgnoreCase(b.getHost())) return;
        } catch (Exception e) { return; }
        HttpURLConnection con = null;
        java.io.File tmp = new java.io.File(c.getFilesDir(), file + ".tmp");
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(20000);
            con.setRequestProperty("User-Agent", "PepTVApp/" + BuildConfigHelper.version(c));
            if (con.getResponseCode() != 200) return;
            java.io.InputStream in = con.getInputStream();
            java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 8L * 1024 * 1024) { out.close(); in.close(); tmp.delete(); return; }
                out.write(buf, 0, n);
            }
            out.close(); in.close();
            if (tmp.renameTo(f)) sp(c).edit().putString("f_" + key, url).apply();
        } catch (Exception e) {
            tmp.delete();
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("vc_rc", Context.MODE_PRIVATE); }

    private static JSONObject cached(Context c) {
        try { return new JSONObject(sp(c).getString("json", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    /** Koulè ki soti nan konfig la, oswa koulè ki konpile nan APK a. */
    static int color(Context c, String key, int fallbackRes) {
        String v = cached(c).optString(key, "");
        if (v.matches("^#[0-9A-Fa-f]{6}$")) {
            try { return Color.parseColor(v); } catch (Exception ignored) { /* fallback */ }
        }
        return Build.VERSION.SDK_INT >= 23 ? c.getColor(fallbackRes) : c.getResources().getColor(fallbackRes);
    }

    static String text(Context c, String key, String fallback) {
        String v = cached(c).optString(key, "").trim();
        return v.isEmpty() ? fallback : v;
    }

    static int integer(Context c, String key, int fallback) { return cached(c).optInt(key, fallback); }

    static boolean flag(Context c, String key) { return cached(c).optBoolean(key, false); }

    /** "dark" = ikòn fonse sou ba estati a (pou fon klè); "light" = ikòn blan. */
    static boolean darkStatusIcons(Context c) {
        String v = cached(c).optString("status_icons", "");
        if (v.equals("dark")) return true;
        if (v.equals("light")) return false;
        int col = color(c, "status_bg", R.color.splash_bg);
        double lum = (0.299 * Color.red(col) + 0.587 * Color.green(col) + 0.114 * Color.blue(col)) / 255.0;
        return lum > 0.6;
    }

    /** Telechaje dènye konfig la (rele l sou yon thread an aryè plan). Retounen true si li chanje. */
    static boolean refresh(Context c) {
        HttpURLConnection con = null;
        try {
            URL u = new URL(Api.base(c) + "/api/app/config.php");
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setRequestProperty("Accept", "application/json");
            con.setRequestProperty("User-Agent", "PepTVApp/" + BuildConfigHelper.version(c));
            if (con.getResponseCode() != 200) return false;
            BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null && sb.length() < 20000) sb.append(line);
            r.close();
            JSONObject j = new JSONObject(sb.toString());
            if (!j.optBoolean("success")) return false;
            JSONObject cfg = j.optJSONObject("config");
            if (cfg == null) return false;
            String s = cfg.toString();
            if (s.equals(sp(c).getString("json", ""))) return false;
            sp(c).edit().putString("json", s).apply();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
