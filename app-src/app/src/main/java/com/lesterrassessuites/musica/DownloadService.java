package com.lesterrassessuites.musica;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Descarga una vez la selección de piano de dominio público (CC0) desde archive.org
 * a la carpeta privada de la app. Lo ya descargado no se vuelve a bajar.
 */
public class DownloadService extends Service {
    public static volatile boolean running = false;
    public static volatile String progress = null;

    /** Colección: id de archive.org, filtro de nombres incluidos y excluidos. */
    private static final String[][] SOURCES = {
            {"musopen-chopin",
                    "^(Nocturne|Mazurka|Waltz|Valse|Wiosna|Canon|Prelude Op\\. 28 no\\. ?(6|7|13|15|17|21|23)\\.mp3)",
                    "(64 no\\. 1 |Op\\. 48 no\\. 1|Grande Valse|Brilliante|Polonaise)"},
            {"The_Open_Goldberg_Variations-11823", ".*", "^$"},
    };

    public static File musicDir(Context c) {
        File d = new File(c.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "piano");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        foreground("Preparando descarga…");
        if (!running) {
            running = true;
            new Thread(this::work, "descarga").start();
        }
        return START_NOT_STICKY;
    }

    private void work() {
        try {
            for (int attempt = 1; attempt <= 5; attempt++) {
                String err = pass();
                if (err == null) {
                    Prefs pr = new Prefs(this);
                    if (pr.enabled() && Scheduler.inWindow(pr) && !MusicService.running) {
                        Scheduler.startPlayback(this, false);
                    }
                    break;
                }
                progress = err + " · reintento " + attempt + "/5 en 1 minuto";
                Thread.sleep(60_000);
            }
        } catch (InterruptedException ignored) {
        } finally {
            running = false;
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
            stopSelf();
        }
    }

    private static volatile String lastError = null;

    /** Una pasada completa. Devuelve null si todo fue bien, o el motivo del fallo. */
    private String pass() {
        File dir = musicDir(this);
        int done = 0, failed = 0;
        lastError = null;
        {
            List<String[]> todo = new ArrayList<>();
            for (String[] s : SOURCES) {
                progress = "Leyendo catálogo " + s[0] + "…";
                try {
                    todo.addAll(list(s[0], Pattern.compile(s[1], Pattern.CASE_INSENSITIVE),
                            Pattern.compile(s[2], Pattern.CASE_INSENSITIVE)));
                } catch (Exception e) {
                    failed++;
                    lastError = "Sin acceso a archive.org (" + e.getClass().getSimpleName() + ": " + e.getMessage() + "). ¿Wi-Fi activado?";
                }
            }
            if (todo.isEmpty()) return lastError != null ? lastError : "No se encontró música en el catálogo";
            int total = todo.size();
            for (String[] f : todo) {
                String local = f[0].equals("musopen-chopin") ? "Chopin - " + f[1] : "Bach Goldberg - " + f[1];
                File out = new File(dir, local.replaceAll("[\\\\/:*?\"<>|]", "-"));
                if (!out.exists()) {
                    progress = "Descargando " + (done + 1) + " de " + total + "\n" + f[1];
                    foreground("Descargando música " + (done + 1) + "/" + total);
                    try {
                        fetch("https://archive.org/download/" + f[0] + "/" + enc(f[1]), out);
                    } catch (Exception e) {
                        failed++;
                        lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                    }
                }
                done++;
            }
            if (failed == 0) {
                progress = "Música lista: " + total + " pistas descargadas";
                return null;
            }
            return failed + " pistas fallaron (" + lastError + ")";
        }
    }

    /** Devuelve pares {id, nombre} de los MP3 que pasan el filtro. */
    private List<String[]> list(String id, Pattern inc, Pattern exc) throws Exception {
        JSONObject meta = new JSONObject(get("https://archive.org/metadata/" + id));
        JSONArray files = meta.getJSONArray("files");
        List<String> vbr = new ArrayList<>(), orig = new ArrayList<>(), any = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            String name = f.optString("name");
            if (!name.toLowerCase().endsWith(".mp3") || name.contains("/")) continue;
            String base = name;
            if (!inc.matcher(base).find() || exc.matcher(base).find()) continue;
            any.add(name);
            if ("VBR MP3".equals(f.optString("format"))) vbr.add(name);
            if ("original".equals(f.optString("source"))) orig.add(name);
        }
        List<String> use = !vbr.isEmpty() ? vbr : (!orig.isEmpty() ? orig : any);
        List<String[]> out = new ArrayList<>();
        for (String n : use) out.add(new String[]{id, n});
        return out;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = null;
        for (int hops = 0; hops < 6; hops++) {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "MusicaAmbiente/1.0 (Android)");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            return c;
        }
        throw new Exception("demasiadas redirecciones");
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static void fetch(String url, File out) throws Exception {
        File part = new File(out.getPath() + ".part");
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally {
            c.disconnect();
        }
        if (!part.renameTo(out)) throw new Exception("no se pudo guardar");
    }

    private void foreground(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel("descarga", "Descarga de música",
                NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
        Notification n = new Notification.Builder(this, "descarga")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Música ambiente")
                .setContentText(text)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(8, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(8, n);
        }
    }
}
