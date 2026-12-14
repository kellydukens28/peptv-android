package com.peptv.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Interroge l'API PèpTV pour les nouvelles notifications (pool, sans service externe). */
final class Api {
    static String base(Context c) {
        String b = c.getString(R.string.base_url);
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    /** Retounen repons JSON la, oswa null si pa gen rezo / token. */
    static JSONObject fetch(Context c) {
        String token = Prefs.token(c);
        if (token.isEmpty()) return null;
        HttpURLConnection con = null;
        try {
            URL u = new URL(base(c) + "/api/app/notifications.php?since=" + Prefs.lastId(c) + (PepApplication.pushActive() ? "&os=1" : ""));
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(20000);
            con.setRequestProperty("X-Device-Token", token);
            con.setRequestProperty("Accept", "application/json");
            con.setRequestProperty("User-Agent", "PepTVApp/" + BuildConfigHelper.version(c));
            int code = con.getResponseCode();
            if (code == 401) { Prefs.setToken(c, ""); return null; }
            if (code < 200 || code >= 300) return null;
            InputStream in = con.getInputStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            return new JSONObject(sb.toString());
        } catch (Exception e) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Tcheke epi montre nouvo notifikasyon yo. Retounen kantite ki montre. */
    static int poll(Context c) {
        JSONObject j = fetch(c);
        if (j == null || !j.optBoolean("success")) return 0;
        Prefs.setRealtime(c, j.optBoolean("realtime", false));
        Prefs.setInterval(c, j.optInt("interval", 30));
        JSONArray items = j.optJSONArray("items");
        boolean primed = Prefs.primed(c);
        int shown = 0;
        long last = Prefs.lastId(c);
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject n = items.optJSONObject(i);
                if (n == null) continue;
                long id = n.optLong("id");
                if (id > last) last = id;
                // Premye verifikasyon an sèvi sèlman pou make pozisyon an: nou pa montre ansyen notifikasyon yo.
                if (primed) {
                    Notifier.show(c, (int) (id % Integer.MAX_VALUE), n.optString("title"), n.optString("body"), n.optString("url"));
                    shown++;
                }
            }
        }
        // Kliyan an te absan epi gen anpil notifikasyon: 3 dènye yo + yon sèl rezime.
        int more = j.optInt("more", 0);
        if (primed && more > 0) {
            Notifier.show(c, Notifier.SUMMARY_ID, j.optString("more_title"), j.optString("more_text"), j.optString("more_url"));
            shown++;
        }
        long serverLast = j.optLong("last_id", 0);
        if (serverLast > last) last = serverLast;
        Prefs.setLastId(c, last);
        if (!primed) Prefs.setPrimed(c);
        return shown;
    }

    private Api() {}
}
