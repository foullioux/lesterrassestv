package com.lesterrassessuites.musica;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;

/** Programa las alarmas exactas de encendido y apagado. */
public final class Scheduler {
    public static final String ACTION_START = "com.lesterrassessuites.musica.START";
    public static final String ACTION_STOP = "com.lesterrassessuites.musica.STOP";

    private Scheduler() {}

    public static boolean inWindow(Prefs p) {
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int s = p.startMin(), e = p.endMin();
        if (s == e) return false;
        if (s < e) return m >= s && m < e;
        return m >= s || m < e;
    }

    public static long nextAt(int minuteOfDay) {
        Calendar c = Calendar.getInstance();
        long now = c.getTimeInMillis();
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(Calendar.MINUTE, minuteOfDay % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now + 1000) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    private static PendingIntent pi(Context c, String action, int code) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void schedule(Context c) {
        Prefs p = new Prefs(c);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent start = pi(c, ACTION_START, 1);
        PendingIntent stop = pi(c, ACTION_STOP, 2);
        am.cancel(start);
        am.cancel(stop);
        if (!p.enabled() || p.startMin() == p.endMin()) return;
        set(c, am, nextAt(p.startMin()), start);
        set(c, am, nextAt(p.endMin()), stop);
    }

    private static void set(Context c, AlarmManager am, long when, PendingIntent op) {
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact) {
                Intent open = new Intent(c, MainActivity.class);
                PendingIntent show = PendingIntent.getActivity(c, 9, open, PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(when, show), op);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, op);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, op);
        }
    }

    /** Arranca la música en primer plano si toca sonar. */
    public static void startPlayback(Context c, boolean manual) {
        Intent i = new Intent(c, MusicService.class).setAction(MusicService.ACTION_PLAY)
                .putExtra("manual", manual);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {
        }
    }

    public static void stopPlayback(Context c) {
        if (!MusicService.running) return;
        try {
            c.startService(new Intent(c, MusicService.class).setAction(MusicService.ACTION_STOP));
        } catch (Exception ignored) {
        }
    }
}
