package com.lesterrassessuites.musica;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes guardados en el móvil. */
public final class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    public int startMin() { return sp.getInt("start", 9 * 60); }
    public int endMin() { return sp.getInt("end", 21 * 60); }
    public boolean enabled() { return sp.getBoolean("enabled", true); }
    public String treeUri() { return sp.getString("tree", null); }
    public int volume() { return sp.getInt("vol", 100); }
    public int fadeSec() { return sp.getInt("fade", 10); }
    /** 0 = chill-out, 1 = bossa nova, 2 = spa, 3 = soul, 4 = piscina variada, 5 = pista de 4 horas */
    public int style() { return sp.getInt("style3", 4); }
    public void setStyle(int s) { sp.edit().putInt("style3", s).apply(); }
    public static final String[] STYLE_NAMES = {"Chill-out atardecer", "Bossa nova suave", "Spa relajante", "Smooth soul", "Piscina variada",
            "Pista de 4 horas con susurro"};
    public boolean useFiles() { return sp.getBoolean("files", false); }
    public void setUseFiles(boolean b) { sp.edit().putBoolean("files", b).apply(); }
    public boolean ir() { return sp.getBoolean("ir", true); }
    public void setIr(boolean b) { sp.edit().putBoolean("ir", b).apply(); }

    /** Control desde otros dispositivos de la WiFi. */
    public boolean remote() { return sp.getBoolean("remote", true); }
    public void setRemote(boolean b) { sp.edit().putBoolean("remote", b).apply(); }
    public synchronized String pin() {
        if (sp.getString("pin", null) == null) newPin();
        return sp.getString("pin", "");
    }
    public String token() { pin(); return sp.getString("token", ""); }
    /** PIN nuevo: los dispositivos que ya habían entrado tienen que volver a escribirlo. */
    public void newPin() {
        java.security.SecureRandom r = new java.security.SecureRandom();
        byte[] b = new byte[24];
        r.nextBytes(b);
        StringBuilder t = new StringBuilder();
        for (byte x : b) t.append(String.format(java.util.Locale.ROOT, "%02x", x));
        sp.edit().putString("pin", String.format(java.util.Locale.ROOT, "%06d", r.nextInt(1000000)))
                .putString("token", t.toString()).commit();
    }

    public void setStart(int m) { sp.edit().putInt("start", m).apply(); }
    public void setEnd(int m) { sp.edit().putInt("end", m).apply(); }
    public void setEnabled(boolean b) { sp.edit().putBoolean("enabled", b).apply(); }
    public void setTree(String u) { sp.edit().putString("tree", u).apply(); }
    public void setVolume(int v) { sp.edit().putInt("vol", v).apply(); }

    public static String hm(int m) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }
}
