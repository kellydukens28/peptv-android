package com.peptv.app;

import android.content.Context;

/**
 * Ansyen mòd tan reyèl la te yon "foreground service" (dataSync). Google Play pa aksepte l ankò
 * pou yon app konsa, kidonk li retire. Notifikasyon yo rive:
 *  - pandan app la louvri: MainActivity tcheke chak kèk segonn;
 *  - lè app la fèmen: NotifyJob (JobScheduler) apeprè chak 15 minit.
 * Klas sa a rete pou ansyen apèl yo pa kase.
 */
final class RealtimeService {
    private RealtimeService() { }

    static void sync(Context c) { /* pa gen sèvis an aryè plan ankò */ }
}
