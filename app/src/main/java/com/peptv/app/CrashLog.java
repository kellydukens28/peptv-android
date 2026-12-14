package com.peptv.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Lè app la fèmen poukont li (crash), nou kenbe rapò a sou telefòn nan epi nou voye l bay sèvè a
 * pwochen fwa app la louvri. Admin wè yo nan Admin > App Android (Rapò erè app la).
 * Rapò a pa gen okenn done kliyan: sèlman erè teknik la, modèl telefòn nan ak vèsyon Android/app.
 */
final class CrashLog {
    private static boolean installed = false;

    private CrashLog() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("vc_crash", Context.MODE_PRIVATE); }

    static synchronized void install(Context ctx) {
        if (installed) return;
        installed = true;
        final Context c = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try { save(c, e, "crash"); } catch (Throwable ignored) { /* pa janm bloke */ }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    static void save(Context c, Throwable e, String where) {
        try {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String trace = sw.toString();
            if (trace.length() > 6000) trace = trace.substring(0, 6000);
            String report = where + "\n" + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · app "
                    + BuildConfigHelper.version(c) + "\n" + trace;
            sp(c).edit().putString("report", report).commit();
        } catch (Throwable ignored) { /* pa janm bloke */ }
    }

    /** Voye dènye rapò a (sou yon thread an aryè plan). */
    static void upload(Context c) {
        String r = sp(c).getString("report", "");
        if (r.isEmpty()) return;
        HttpURLConnection con = null;
        try {
            URL u = new URL(Api.base(c) + "/api/app/crash.php");
            con = (HttpURLConnection) u.openConnection();
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            con.setRequestProperty("User-Agent", "PepTVApp/" + BuildConfigHelper.version(c));
            byte[] body = ("report=" + URLEncoder.encode(r, "UTF-8")).getBytes(StandardCharsets.UTF_8);
            OutputStream os = con.getOutputStream();
            os.write(body);
            os.close();
            if (con.getResponseCode() == 200) sp(c).edit().remove("report").apply();
        } catch (Throwable ignored) {
            /* n ap eseye ankò pwochen fwa */
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
