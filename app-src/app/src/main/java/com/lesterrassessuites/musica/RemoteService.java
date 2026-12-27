package com.lesterrassessuites.musica;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Mantiene abierta la página de control para los demás dispositivos de la WiFi. */
public class RemoteService extends Service implements WebServer.Control {
    public static final int PORT = 8080;
    public static volatile String error = null;
    private static final int NOTIF_ID = 8;

    private final Handler h = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private WebServer server;
    private WifiManager.WifiLock wifi;
    private PowerManager.WakeLock wl;

    @Override public IBinder onBind(Intent i) { return null; }

    /** Arranca o para el servicio según el ajuste guardado. */
    public static void sync(Context c) {
        Intent i = new Intent(c, RemoteService.class);
        try {
            if (new Prefs(c).remote()) c.startForegroundService(i); else c.stopService(i);
        } catch (Exception ignored) {
        }
    }

    public static File dir(Context c) { return new File(c.getFilesDir(), "recibida"); }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MusicaAmbiente:remoto");
        wifi.setReferenceCounted(false);
        wifi.acquire();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicaAmbiente:remoto");
        wl.setReferenceCounted(false);
        wl.acquire();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel("remoto", "Control remoto", NotificationManager.IMPORTANCE_MIN);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
        startForeground(NOTIF_ID, new Notification.Builder(this, "remoto")
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentTitle("Control desde otros dispositivos activado")
                .setContentText("Abre la app para ver la dirección y el PIN")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true).build());
        h.removeCallbacks(opener);
        opener.run();
        return START_STICKY;
    }

    private final Runnable opener = new Runnable() {
        @Override public void run() {
            if (server != null) return;
            WebServer s = new WebServer(PORT, dir(RemoteService.this), RemoteService.this);
            try {
                s.start();
                server = s;
                error = null;
            } catch (IOException e) {
                error = "No se pudo abrir el control remoto; se reintenta solo.";
                h.postDelayed(this, 15_000);
            }
        }
    };

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (server != null) server.stop();
        server = null;
        wifi.release();
        wl.release();
        super.onDestroy();
    }

    /** Dirección del móvil en la WiFi, o null si no está conectado. */
    public static String address() {
        String other = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String u = "http://" + a.getHostAddress() + ":" + PORT;
                    if (n.getName().startsWith("wlan")) return u;
                    if (!n.getName().startsWith("rmnet")) other = u;
                }
            }
        } catch (Exception ignored) {
        }
        return other;
    }

    // ---------- órdenes que llegan de la página ----------

    private void order(String mode, String value) {
        Intent i = new Intent(this, MusicService.class).setAction(MusicService.ACTION_REMOTE)
                .putExtra("mode", mode).putExtra("value", value);
        try {
            startService(i);
        } catch (Exception e) {
            startForegroundService(i);
        }
    }

    @Override public String pin() { return prefs.pin(); }
    @Override public String token() { return prefs.token(); }
    @Override public void style(int s) {
        prefs.setUseFiles(false);
        prefs.setStyle(s);
        order(MusicService.MODE_GEN, null);
    }
    @Override public void stop() { Scheduler.stopPlayback(this); }
    @Override public void next() {
        if (MusicService.running) startService(new Intent(this, MusicService.class).setAction(MusicService.ACTION_NEXT));
    }
    @Override public void volume(int v) { prefs.setVolume(v); }
    @Override public void nad(boolean on) { IrNad.sendAsync(this, on ? IrNad.ON : IrNad.OFF); }
    @Override public void playFile(String name) { order(MusicService.MODE_SENT, name); }
    @Override public void playUrl(String url) { order(MusicService.MODE_URL, url); }

    @Override
    public String state() {
        boolean on = MusicService.running;
        return "\"playing\":" + on + ",\"now\":" + WebServer.json(on ? MusicService.nowPlaying : null)
                + ",\"volume\":" + prefs.volume() + ",\"style\":" + prefs.style()
                + ",\"mode\":" + WebServer.json(on ? MusicService.mode : null)
                + ",\"ir\":" + IrNad.available(this) + ",\"auto\":" + prefs.enabled()
                + ",\"start\":" + WebServer.json(Prefs.hm(prefs.startMin())) + ",\"end\":" + WebServer.json(Prefs.hm(prefs.endMin()));
    }

    @Override
    public byte[] page() throws IOException {
        try (InputStream in = getAssets().open("remoto.html")) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }
}
