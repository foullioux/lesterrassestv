package com.lesterrassessuites.musica;

import android.Manifest;
import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.Calendar;

public class MainActivity extends Activity {
    private static final int PICK_DIR = 1;
    private Prefs p;
    private TextView status, folder, volTxt, remTxt;
    private Button startBtn, endBtn;
    private SeekBar vol;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refresh(); h.postDelayed(this, 2000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = new Prefs(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        col.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Música ambiente");
        title.setTextSize(30);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#141414"));
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Les Terrasses Suites · Redmi → NAD → Polk Atrium");
        sub.setTextSize(14);
        col.addView(sub);

        status = new TextView(this);
        status.setTextSize(20);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setPadding(0, dp(20), 0, dp(4));
        col.addView(status);

        folder = new TextView(this);
        folder.setTextSize(15);
        folder.setPadding(0, 0, 0, dp(12));
        col.addView(folder);

        android.widget.RadioGroup styles = new android.widget.RadioGroup(this);
        android.widget.RadioButton rPista = new android.widget.RadioButton(this);
        rPista.setText("Pista de 4 horas con susurro");
        rPista.setTextSize(16);
        rPista.setId(View.generateViewId());
        android.widget.RadioButton rPiscina = new android.widget.RadioButton(this);
        rPiscina.setText("Piscina variada (soul, flamenco suave y piano)");
        rPiscina.setTextSize(16);
        rPiscina.setId(View.generateViewId());
        android.widget.RadioButton rSoul = new android.widget.RadioButton(this);
        rSoul.setText("Smooth soul (en la onda de Sade)");
        rSoul.setTextSize(16);
        rSoul.setId(View.generateViewId());
        android.widget.RadioButton rChill = new android.widget.RadioButton(this);
        rChill.setText("Chill-out de atardecer (tipo Café del Mar)");
        rChill.setTextSize(16);
        rChill.setId(View.generateViewId());
        android.widget.RadioButton rBossa = new android.widget.RadioButton(this);
        rBossa.setText("Bossa nova suave con piano");
        rBossa.setTextSize(16);
        rBossa.setId(View.generateViewId());
        android.widget.RadioButton rSpa = new android.widget.RadioButton(this);
        rSpa.setText("Spa relajante (sin ritmo)");
        rSpa.setTextSize(16);
        rSpa.setId(View.generateViewId());
        android.widget.RadioButton rFiles = new android.widget.RadioButton(this);
        rFiles.setText("Mis MP3 (carpeta propia)");
        rFiles.setTextSize(16);
        rFiles.setId(View.generateViewId());
        styles.addView(rPista);
        styles.addView(rPiscina);
        styles.addView(rSoul);
        styles.addView(rChill);
        styles.addView(rBossa);
        styles.addView(rSpa);
        styles.addView(rFiles);
        if (p.useFiles()) rFiles.setChecked(true);
        else if (p.style() == 1) rBossa.setChecked(true);
        else if (p.style() == 2) rSpa.setChecked(true);
        else if (p.style() == 0) rChill.setChecked(true);
        else if (p.style() == 5) rPista.setChecked(true);
        else if (p.style() == 3) rSoul.setChecked(true);
        else rPiscina.setChecked(true);
        styles.setOnCheckedChangeListener((g, id) -> {
            p.setUseFiles(id == rFiles.getId());
            if (id == rPista.getId()) p.setStyle(5);
            if (id == rPiscina.getId()) p.setStyle(4);
            if (id == rSoul.getId()) p.setStyle(3);
            if (id == rChill.getId()) p.setStyle(0);
            if (id == rBossa.getId()) p.setStyle(1);
            if (id == rSpa.getId()) p.setStyle(2);
            if (id == rFiles.getId() && p.treeUri() == null) pickFolder();
            trackCount = -1;
            refresh();
        });
        col.addView(styles);
        col.addView(button("Elegir carpeta de MP3", v -> pickFolder()));

        startBtn = button("", v -> pickTime(true));
        endBtn = button("", v -> pickTime(false));
        col.addView(startBtn);
        col.addView(endBtn);

        CheckBox auto = new CheckBox(this);
        auto.setText("Encender y apagar solo cada día");
        auto.setTextSize(16);
        auto.setChecked(p.enabled());
        auto.setOnCheckedChangeListener((cb, on) -> {
            p.setEnabled(on);
            Scheduler.schedule(this);
            if (!on) Scheduler.stopPlayback(this);
            refresh();
        });
        auto.setPadding(0, dp(8), 0, dp(8));
        col.addView(auto);

        CheckBox remBox = new CheckBox(this);
        remBox.setText("Controlar desde otros dispositivos (misma WiFi)");
        remBox.setTextSize(16);
        remBox.setChecked(p.remote());
        remBox.setOnCheckedChangeListener((cb, on) -> { p.setRemote(on); RemoteService.sync(this); refresh(); });
        remBox.setPadding(0, dp(4), 0, dp(4));
        col.addView(remBox);
        remTxt = new TextView(this);
        remTxt.setTextSize(17);
        remTxt.setTextIsSelectable(true);
        remTxt.setPadding(dp(8), dp(4), 0, dp(4));
        col.addView(remTxt);
        col.addView(button("Cambiar el PIN", v -> { p.newPin(); refresh(); }));

        CheckBox irBox = new CheckBox(this);
        irBox.setText(IrNad.available(this)
                ? "Encender y apagar el NAD por infrarrojos"
                : "Infrarrojos no disponibles en este móvil");
        irBox.setEnabled(IrNad.available(this));
        irBox.setTextSize(16);
        irBox.setChecked(p.ir() && IrNad.available(this));
        irBox.setOnCheckedChangeListener((cb, on) -> p.setIr(on));
        irBox.setPadding(0, dp(4), 0, dp(4));
        col.addView(irBox);

        LinearLayout irRow = new LinearLayout(this);
        irRow.setOrientation(LinearLayout.HORIZONTAL);
        Button irOn = button("Probar: encender NAD", v -> IrNad.sendAsync(this, IrNad.ON));
        Button irOff = button("Apagar NAD", v -> IrNad.sendAsync(this, IrNad.OFF));
        irRow.addView(irOn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        irRow.addView(irOff, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(irRow);

        volTxt = new TextView(this);
        volTxt.setTextSize(15);
        col.addView(volTxt);
        vol = new SeekBar(this);
        vol.setMax(100);
        vol.setProgress(p.volume());
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) { p.setVolume(v); refresh(); } }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        vol.setPadding(dp(8), dp(12), dp(8), dp(16));
        col.addView(vol);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button test = button("Sonar ahora", v -> { Scheduler.startPlayback(this, true); h.postDelayed(this::refresh, 800); });
        Button stop = button("Parar", v -> { Scheduler.stopPlayback(this); h.postDelayed(this::refresh, 800); });
        Button skip = button("Siguiente", v -> {
            if (MusicService.running) startService(new Intent(this, MusicService.class).setAction(MusicService.ACTION_NEXT));
        });
        for (Button x : new Button[]{test, stop, skip}) {
            row.addView(x, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(row);

        TextView setupTitle = new TextView(this);
        setupTitle.setText("Configuración del Xiaomi (una sola vez)");
        setupTitle.setTextSize(18);
        setupTitle.setTypeface(Typeface.DEFAULT_BOLD);
        setupTitle.setPadding(0, dp(28), 0, dp(8));
        col.addView(setupTitle);

        col.addView(button("1. Batería sin restricciones", v -> askBattery()));
        col.addView(button("2. Activar inicio automático", v -> openAutostart()));
        col.addView(button("3. Ajustes de la app (notificaciones, batería)", v -> openAppSettings()));

        TextView help = new TextView(this);
        help.setTextSize(14);
        help.setPadding(0, dp(12), 0, 0);
        help.setText("• Bloquea la app en recientes: abre la multitarea, mantén pulsada su tarjeta y toca el candado.\n"
                + "• Coloca el móvil con su borde superior (donde está el infrarrojo) apuntando al frontal del NAD, a menos de 3 m y sin obstáculos.\n"
                + "• Deja el NAD en standby (botón de encendido del frontal pulsado), con la entrada DVD seleccionada: recuerda la última entrada al encenderse.\n"
                + "• Activa «No molestar» en el móvil para que ninguna notificación suene por los altavoces.\n"
                + "• Volumen multimedia del móvil al máximo; el volumen real se regula en el NAD.\n"
                + "• Deja el móvil siempre cargando. Si se reinicia, la app se programa sola de nuevo.");
        col.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#F4F1EA"));
        sv.addView(col);
        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
        }
        Scheduler.schedule(this);
        RemoteService.sync(this);
        // La música descargada de versiones anteriores ya no se usa: se borra para liberar espacio.
        File[] old = DownloadService.musicDir(this).listFiles();
        if (old != null) for (File f : old) f.delete();
        if (p.enabled() && Scheduler.inWindow(p) && !MusicService.running) {
            Scheduler.startPlayback(this, false);
        }
    }

    @Override protected void onResume() { super.onResume(); trackCount = -1; h.post(refresher); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(refresher); }

    private void refresh() {
        startBtn.setText("Hora de encendido: " + Prefs.hm(p.startMin()));
        endBtn.setText("Hora de apagado: " + Prefs.hm(p.endMin()));
        if (!vol.isPressed()) vol.setProgress(p.volume());
        String addr = RemoteService.address();
        String info = !p.remote() ? "Control remoto desactivado."
                : RemoteService.error != null ? RemoteService.error
                : addr == null ? "Conecta este móvil a la WiFi para ver la dirección."
                : "Abre en el otro dispositivo:\n" + addr + "\nPIN: " + p.pin();
        if (!info.contentEquals(remTxt.getText())) remTxt.setText(info);
        volTxt.setText("Volumen de la app: " + p.volume() + " %");
        if (MusicService.running) {
            String n = MusicService.nowPlaying;
            status.setText(n == null ? "Sonando" : "Sonando · " + n);
            status.setTextColor(Color.parseColor("#1A8F4C"));
        } else if (!p.enabled()) {
            status.setText("Horario desactivado");
            status.setTextColor(Color.parseColor("#8A8780"));
        } else {
            status.setText("En espera · se enciende " + when(Scheduler.nextAt(p.startMin())));
            status.setTextColor(Color.parseColor("#B57400"));
        }
        if (p.useFiles()) {
            if (trackCount < 0) trackCount = MusicService.scan(this, p.treeUri()).size();
            folder.setText(trackCount == 0 ? "La carpeta no tiene MP3: sonará la música generada."
                    : "Carpeta propia · " + trackCount + " pistas");
        } else {
            folder.setText(Prefs.STYLE_NAMES[Math.max(0, Math.min(5, p.style()))]
                    + (p.style() == 5 ? " · al terminar vuelve a empezar" : " · compuesta en directo, nunca se repite y sin derechos de autor"));
        }
    }

    private int trackCount = -1;

    private String when(long t) {
        Calendar c = Calendar.getInstance();
        int today = c.get(Calendar.DAY_OF_YEAR);
        c.setTimeInMillis(t);
        String hm = Prefs.hm(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE));
        return (c.get(Calendar.DAY_OF_YEAR) == today ? "hoy a las " : "mañana a las ") + hm;
    }

    private void startDownload() {
        try {
            startForegroundService(new Intent(this, DownloadService.class));
        } catch (Exception ignored) {
        }
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_DIR);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_DIR && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            p.setTree(u.toString());
            trackCount = -1;
            refresh();
        }
    }

    private void pickTime(boolean start) {
        int m = start ? p.startMin() : p.endMin();
        new TimePickerDialog(this, (tp, hh, mm) -> {
            if (start) p.setStart(hh * 60 + mm); else p.setEnd(hh * 60 + mm);
            Scheduler.schedule(this);
            refresh();
        }, m / 60, m % 60, true).show();
    }

    private void askBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm.isIgnoringBatteryOptimizations(getPackageName())) { openAppSettings(); return; }
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openAutostart() {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"));
            startActivity(i);
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
        }
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
