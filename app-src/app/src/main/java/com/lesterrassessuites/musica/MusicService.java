package com.lesterrassessuites.musica;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.DocumentsContract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Hace sonar la música en primer plano: por defecto la música spa generada en directo,
 * o la carpeta de MP3 propia si se ha elegido así. Con fundidos y encendido del NAD.
 */
public class MusicService extends Service {
    public static final String ACTION_PLAY = "play";
    public static final String ACTION_STOP = "stop";
    public static final String ACTION_NEXT = "next";
    public static final String ACTION_REMOTE = "remote";
    /** Qué suena: música generada, archivos enviados, un enlace o la carpeta propia. */
    public static final String MODE_GEN = "gen", MODE_SENT = "sent", MODE_URL = "url", MODE_FOLDER = "folder";
    public static volatile String mode = null;
    public static volatile boolean running = false;
    public static volatile String nowPlaying = null;

    private static final int NOTIF_ID = 7;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Prefs prefs;

    private boolean started = false;
    private boolean stopping = false;
    private boolean manual = false;
    private boolean remote = false, sounding = false;
    private String askMode = null, askValue = null;
    private float level = 0f, target = 0f;

    private SpaPlayer spa;
    private MediaPlayer mp;
    private List<Uri> list = new ArrayList<>();
    private int idx = -1, errors = 0;
    private PowerManager.WakeLock wl;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground("Preparando música…");
        running = true;
        String a = intent == null ? null : intent.getAction();
        if (intent == null) {
            a = (prefs.enabled() && Scheduler.inWindow(prefs)) ? ACTION_PLAY : ACTION_STOP;
        }
        if (ACTION_PLAY.equals(a)) {
            if (intent != null && intent.getBooleanExtra("manual", false)) manual = true;
            play();
        } else if (ACTION_REMOTE.equals(a)) {
            fromRemote(intent.getStringExtra("mode"), intent.getStringExtra("value"));
        } else if (ACTION_NEXT.equals(a)) {
            if (mp != null) next();
            else if (spa != null) spa.next();
            if (!started) { manual = true; shutdown(); }
            else if (nowPlaying != null) goForeground(nowPlaying + " sonando");
        } else {
            fadeOutAndStop();
        }
        return START_STICKY;
    }

    /** Orden de otro dispositivo: cambia lo que suena o empieza a sonar. */
    private void fromRemote(String m, String value) {
        askMode = m;
        askValue = value;
        remote = true;
        if (!Scheduler.inWindow(prefs) || !prefs.enabled()) manual = true;
        boolean change = started && sounding;
        play();
        if (change) {
            stopSources();
            startSound();
        }
    }

    private void stopSources() {
        if (spa != null) { spa.stop(); spa = null; }
        if (mp != null) {
            mp.setOnCompletionListener(null);
            mp.setOnErrorListener(null);
            mp.setOnPreparedListener(null);
            mp.release();
            mp = null;
        }
        list = new ArrayList<>();
        errors = 0;
    }

    private void play() {
        stopping = false;
        target = 1f;
        if (!started) {
            started = true;
            level = 0f;
            acquireWake();
            requestFocus();
            int delay = 0;
            if (prefs.ir()) {
                IrNad.sendAsync(this, IrNad.ON);
                delay = 5000;
            }
            h.postDelayed(this::startSound, delay);
        }
        h.removeCallbacks(fader);
        h.post(fader);
        h.removeCallbacks(watchdog);
        h.postDelayed(watchdog, 60_000);
    }

    private void startSound() {
        sounding = true;
        idx = -1;
        if (MODE_URL.equals(askMode) && askValue != null) {
            mode = MODE_URL;
            list = new ArrayList<>(Collections.singletonList(Uri.parse(askValue)));
            next();
            return;
        }
        if (MODE_SENT.equals(askMode)) {
            list = new ArrayList<>();
            for (java.io.File f : WebServer.files(RemoteService.dir(this))) {
                if (f.getName().equals(askValue)) list.add(0, Uri.fromFile(f)); else list.add(Uri.fromFile(f));
            }
            if (!list.isEmpty()) {
                if (askValue == null) Collections.shuffle(list);
                mode = MODE_SENT;
                next();
                return;
            }
        }
        if (prefs.useFiles() && askMode == null) {
            list = scan(this, prefs.treeUri());
            if (!list.isEmpty()) {
                Collections.shuffle(list);
                mode = MODE_FOLDER;
                next();
                return;
            }
        }
        if (prefs.style() == 4) PiscinaGenerator.voz = loadWhisper();
        spa = new SpaPlayer(prefs.style());
        spa.start();
        mode = MODE_GEN;
        nowPlaying = Prefs.STYLE_NAMES[Math.max(0, Math.min(4, prefs.style()))];
        goForeground(nowPlaying + " sonando");
        applyVolume();
    }

    /** Lee el susurro (WAV mono de 16 bits a 44,1 kHz); si falla, la música suena sin él. */
    private float[] loadWhisper() {
        try (java.io.InputStream in = getResources().openRawResource(R.raw.susurro)) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            byte[] w = o.toByteArray();
            float[] v = new float[Math.max(0, (w.length - 44) / 2)];
            for (int i = 0; i < v.length; i++) {
                v[i] = (short) ((w[44 + 2 * i] & 0xff) | (w[45 + 2 * i] << 8)) / 32768f;
            }
            return v.length == 0 ? null : v;
        } catch (Exception e) {
            return null;
        }
    }

    private void next() {
        if (list.isEmpty()) return;
        boolean again = idx + 1 >= list.size();
        idx = (idx + 1) % list.size();
        if (again && list.size() > 2) Collections.shuffle(list);
        Uri u = list.get(idx);
        try {
            if (mp == null) {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                mp.setOnCompletionListener(m -> next());
                mp.setOnErrorListener((m, w, e) -> { onTrackError(); return true; });
                mp.setOnPreparedListener(m -> { errors = 0; applyVolume(); m.start(); });
            } else {
                mp.reset();
            }
            mp.setDataSource(this, u);
            nowPlaying = name(u);
            goForeground("♪ " + nowPlaying);
            mp.prepareAsync();
        } catch (Exception e) {
            onTrackError();
        }
    }

    private void onTrackError() {
        errors++;
        if (errors > list.size() + 2) {
            if (MODE_FOLDER.equals(mode)) { shutdown(); return; }
            askMode = MODE_GEN;                          // el enlace o los archivos fallan: vuelve la música generada
            h.post(() -> { if (started) { stopSources(); startSound(); } });
            return;
        }
        MediaPlayer cur = mp;
        h.postDelayed(() -> { if (mp != null && mp == cur) next(); }, 500);
    }

    private void applyVolume() {
        float v = level * prefs.volume() / 100f;
        if (spa != null) spa.setGain(v);
        if (mp != null) { try { mp.setVolume(v, v); } catch (Exception ignored) {} }
    }

    private final Runnable fader = new Runnable() {
        @Override public void run() {
            float step = 1f / Math.max(1, prefs.fadeSec() * 10);
            if (level < target) level = Math.min(target, level + step);
            else if (level > target) level = Math.max(target, level - step);
            applyVolume();
            if (stopping && level <= 0f) { h.postDelayed(MusicService.this::shutdown, 800); return; }
            h.postDelayed(this, 100);
        }
    };

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!manual && (!prefs.enabled() || !Scheduler.inWindow(prefs))) fadeOutAndStop();
            h.postDelayed(this, 60_000);
        }
    };

    private void fadeOutAndStop() {
        if (!started) { shutdown(); return; }
        stopping = true;
        target = 0f;
        h.removeCallbacks(fader);
        h.post(fader);
    }

    private void shutdown() {
        h.removeCallbacksAndMessages(null);
        boolean sendOff = prefs.ir() && (!manual || remote);
        if (spa != null) { spa.stop(); spa = null; }
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) {}
            mp.release();
            mp = null;
        }
        remote = false;
        sounding = false;
        askMode = null;
        askValue = null;
        mode = null;
        abandonFocus();
        if (sendOff) IrNad.sendAsync(this, IrNad.OFF);
        releaseWake();
        started = false;
        nowPlaying = null;
        running = false;
        manual = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (spa != null) { spa.stop(); spa = null; }
        if (mp != null) { mp.release(); mp = null; }
        releaseWake();
        running = false;
        nowPlaying = null;
        mode = null;
        super.onDestroy();
    }

    private void acquireWake() {
        if (wl == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicaAmbiente:play");
            wl.setReferenceCounted(false);
        }
        wl.acquire(14L * 60 * 60 * 1000);
    }

    private void releaseWake() {
        if (wl != null && wl.isHeld()) wl.release();
    }

    private AudioFocusRequest focusReq;

    private void requestFocus() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener(f -> { })
                .build();
        am.requestAudioFocus(focusReq);
    }

    private void abandonFocus() {
        if (focusReq == null) return;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        am.abandonAudioFocusRequest(focusReq);
        focusReq = null;
    }

    private void goForeground(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel("musica", "Música ambiente",
                NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "musica")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Música ambiente · hasta las " + Prefs.hm(prefs.endMin()))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (IllegalStateException e) {
            // Android 12+ puede negarlo si la orden llega con la app en segundo plano:
            // sigue sonando igual, porque RemoteService mantiene viva la app.
            nm.notify(NOTIF_ID, n);
        }
    }

    public static List<Uri> scan(Context c, String tree) {
        List<Uri> out = new ArrayList<>();
        if (tree == null) return out;
        try {
            Uri t = Uri.parse(tree);
            walk(c.getContentResolver(), t, DocumentsContract.getTreeDocumentId(t), out, 0);
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void walk(ContentResolver cr, Uri tree, String docId, List<Uri> out, int depth) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor cur = cr.query(children, cols, null, null, null)) {
            if (cur == null) return;
            while (cur.moveToNext()) {
                String id = cur.getString(0);
                String mime = cur.getString(1);
                if (mime == null) continue;
                if (mime.startsWith("audio/")) {
                    out.add(DocumentsContract.buildDocumentUriUsingTree(tree, id));
                } else if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime) && depth < 2) {
                    walk(cr, tree, id, out, depth + 1);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private String name(Uri u) {
        String s = u.getLastPathSegment();
        if (s == null) return "pista";
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }
}
