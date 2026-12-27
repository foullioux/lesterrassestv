package com.lesterrassessuites.musica;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        Prefs p = new Prefs(c);
        if (Scheduler.ACTION_START.equals(a)) {
            if (p.enabled()) Scheduler.startPlayback(c, false);
        } else if (Scheduler.ACTION_STOP.equals(a)) {
            Scheduler.stopPlayback(c);
        }
        Scheduler.schedule(c);
    }
}
