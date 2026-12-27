package com.lesterrassessuites.musica;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Tras encender el móvil (o cambiar la hora) vuelve a programar todo. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        Scheduler.schedule(c);
        RemoteService.sync(c);
        Prefs p = new Prefs(c);
        if (p.enabled() && Scheduler.inWindow(p) && !MusicService.running) {
            Scheduler.startPlayback(c, false);
        }
    }
}
