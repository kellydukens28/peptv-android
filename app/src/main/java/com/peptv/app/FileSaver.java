package com.peptv.app;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/** Sove yon fichye ki soti nan sit la (ex. anrejistreman radyo) nan Téléchargements/PepTV sou telefòn nan. */
final class FileSaver {
    private static final Map<String, File> parts = new HashMap<>();
    private static final Map<String, String[]> meta = new HashMap<>();

    static synchronized String start(Context c, String name, String mime) {
        String id = Long.toHexString(System.nanoTime());
        File f = new File(c.getCacheDir(), "rec_" + id);
        if (f.exists()) f.delete();
        parts.put(id, f);
        meta.put(id, new String[]{clean(name), mime == null || mime.isEmpty() ? "application/octet-stream" : mime});
        return id;
    }

    static synchronized boolean chunk(String id, String b64) {
        File f = parts.get(id);
        if (f == null || b64 == null) return false;
        FileOutputStream o = null;
        try {
            o = new FileOutputStream(f, true);
            o.write(Base64.decode(b64, Base64.DEFAULT));
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (o != null) o.close(); } catch (IOException ignored) { }
        }
    }

    /** Retounen kote fichye a ye ("" si li echwe). */
    static synchronized String end(Context c, String id) {
        File f = parts.remove(id);
        String[] m = meta.remove(id);
        if (f == null || m == null || !f.exists()) return "";
        InputStream in = null;
        OutputStream out = null;
        try {
            String where;
            in = new FileInputStream(f);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, m[0]);
                v.put(MediaStore.MediaColumns.MIME_TYPE, m[1]);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PepTV");
                Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "";
                out = c.getContentResolver().openOutputStream(u);
                if (out == null) return "";
                where = "Téléchargements/PepTV/" + m[0];
            } else {
                File dir = new File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "PepTV");
                if (!dir.exists()) dir.mkdirs();
                File dst = new File(dir, m[0]);
                out = new FileOutputStream(dst);
                where = dst.getAbsolutePath();
            }
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            out.flush();
            return where;
        } catch (Throwable t) {
            CrashLog.save(c, t, "save-file");
            return "";
        } finally {
            try { if (in != null) in.close(); } catch (IOException ignored) { }
            try { if (out != null) out.close(); } catch (IOException ignored) { }
            f.delete();
        }
    }

    private static String clean(String n) {
        String s = n == null ? "" : n.replaceAll("[^A-Za-z0-9._ -]", "_");
        return s.isEmpty() ? "PepTV-radio.mp3" : s;
    }

    private FileSaver() {}
}
