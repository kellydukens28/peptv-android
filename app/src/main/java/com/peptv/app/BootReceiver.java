package com.peptv.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Apre telefòn nan limen oswa app la mete ajou, nou relanse verifikasyon notifikasyon yo. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Prefs.token(context).isEmpty()) return;
        NotifyJob.schedule(context);
        RealtimeService.sync(context);
    }
}
