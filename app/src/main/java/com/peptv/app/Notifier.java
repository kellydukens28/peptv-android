package com.peptv.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Kreye kanal yo epi montre notifikasyon Android yo. */
final class Notifier {
    static final String CH_MAIN = "vc_main";
    static final String CH_SERVICE = "vc_service";
    static final int SUMMARY_ID = 770001;

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE));
        NotificationChannel main = new NotificationChannel(CH_MAIN, c.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH);
        main.enableVibration(true);
        main.setShowBadge(true);
        nm.createNotificationChannel(main);
        try { nm.deleteNotificationChannel(CH_SERVICE); } catch (Exception ignored) { /* ansyen kanal sèvis la */ }
    }

    static PendingIntent open(Context c, String url, int req) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (url != null && !url.isEmpty()) { i.putExtra("open_url", url); i.putExtra("open_sig", sign(c, url)); }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(c, req, i, flags);
    }

    /** HMAC-SHA256 lyen an ak kle sekrè aparèy la: MainActivity louvri sèlman lyen ki siyen konsa. */
    static String sign(Context c, String url) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(Prefs.intentKey(c).getBytes("UTF-8"), "HmacSHA256"));
            byte[] h = mac.doFinal(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : h) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static void show(Context c, int id, String title, String body, String url) {
        if (!Prefs.pushOn(c)) return;   // itilizatè a dezaktive notifikasyon yo
        channels(c);
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH_MAIN) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setColor(RemoteConfig.color(c, "notif_color", R.color.notif_color))
                .setAutoCancel(true)
                .setContentIntent(open(c, url, id));
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(id, b.build());
    }

    private Notifier() {}
}
