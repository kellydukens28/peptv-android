package com.peptv.app;

import android.app.Application;
import android.content.Context;

import com.onesignal.OneSignal;
import com.onesignal.debug.LogLevel;
import com.onesignal.notifications.INotificationClickEvent;
import com.onesignal.notifications.INotificationClickListener;

import org.json.JSONObject;

/**
 * Application PèpTV : initialise OneSignal si l'admin l'a activé (App ID reçu à distance par /api/app/config.php,
 * donc aucun nouvel APK n'est nécessaire). Sans App ID, l'application utilise seulement le pool.
 */
public class PepApplication extends Application {
    private static volatile boolean osOn = false;
    private static volatile String pendingOpen = null;

    @Override
    public void onCreate() {
        super.onCreate();
        initOneSignal(this);
    }

    static synchronized void initOneSignal(Context c) {
        if (osOn) return;
        String appId = RemoteConfig.text(c, "onesignal_app_id", "");
        if (!appId.matches("^[0-9a-fA-F\\-]{36}$")) return;
        try {
            OneSignal.getDebug().setLogLevel(LogLevel.NONE);
            OneSignal.initWithContext(c.getApplicationContext(), appId);
            OneSignal.getNotifications().addClickListener(new INotificationClickListener() {
                @Override public void onClick(INotificationClickEvent e) {
                    try {
                        JSONObject d = e.getNotification().getAdditionalData();
                        String url = d != null ? d.optString("open", "") : "";
                        if (url.isEmpty()) return;
                        MainActivity a = MainActivity.current;
                        if (a != null) a.openFromPush(url); else pendingOpen = url;
                    } catch (Throwable ignored) { }
                }
            });
            osOn = true;
            String uid = Prefs.user(c);
            if (!uid.isEmpty()) OneSignal.login(uid);
            applyPush(c);
        } catch (Throwable t) {
            CrashLog.save(c, t, "onesignal");
        }
    }

    static boolean oneSignalOn() { return osOn; }

    /** Vrai si OneSignal peut afficher les push : le pool saute alors les notifications déjà envoyées en push. */
    static boolean pushActive() {
        if (!osOn) return false;
        try { return OneSignal.getNotifications().getPermission(); } catch (Throwable t) { return false; }
    }

    static void requestPushPermission() {
        if (!osOn) return;
        try { OneSignal.getNotifications().requestPermission(true, com.onesignal.Continue.none()); } catch (Throwable ignored) { }
    }

    static void oneSignalLogin(String uid) {
        if (!osOn) return;
        try { OneSignal.login(uid); } catch (Throwable ignored) { }
    }

    static void oneSignalLogout() {
        if (!osOn) return;
        try { OneSignal.logout(); } catch (Throwable ignored) { }
    }

    /** Toggle notifikasyon: OneSignal sispann voye push sou aparèy sa a lè l dezaktive. */
    static void applyPush(Context c) {
        if (!osOn) return;
        try {
            if (Prefs.pushOn(c)) OneSignal.getUser().getPushSubscription().optIn();
            else OneSignal.getUser().getPushSubscription().optOut();
        } catch (Throwable ignored) { }
    }

    static String takePendingOpen() { String p = pendingOpen; pendingOpen = null; return p; }
}
