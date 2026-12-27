package com.lesterrassessuites.musica;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Música variada para la piscina, compuesta en directo (sin derechos de autor).
 * Alterna tres tipos de pista: soul suave, guitarra flamenca y piano muy relajante.
 * De vez en cuando, un susurro muy bajito con el nombre de la casa. Sin dependencias de Android.
 */
public final class PiscinaGenerator implements Generator {
    private static final int SOUL = 0, FLAMENCO = 1, PIANO = 2;
    private static final double[] BPM = {90, 84, 70};
    /** Orden de las pistas; se repite con tonalidades y frases distintas. */
    private static final int[] ORDEN = {SOUL, FLAMENCO, PIANO, SOUL, PIANO, FLAMENCO};
    private static final int PISTAS_POR_SUSURRO = 5;
    /** Voz susurrada, mono y a la misma frecuencia que el motor; null = sin susurro. */
    public static volatile float[] voz = null;
    private int pista = 0, tipo;
    private int vPos = -1;
    private float vDuck = 0;
    private float[] vBuf;
    private final int sr;
    private final Random rnd;

    // ---------- armonía: {tonalidad mayor de la escala, bajos, acordes}; cada acorde dura 2 compases ----------
    private static final int[] KEYS = {0, 5, 7, 2, 0, 5, 7};   // las 3 últimas, flamencas
    private static final int[][] BASS = {{33, 41, 38, 40}, {38, 34, 43, 33}, {40, 36, 33, 35}, {35, 43, 40, 42},
            {33, 43, 41, 40}, {38, 36, 34, 33}, {40, 38, 36, 35}};
    private static final int[][][] CH = {
            {{55, 59, 60, 64}, {57, 60, 64, 67}, {53, 57, 60, 64}, {55, 57, 59, 62}},
            {{57, 60, 64, 65}, {57, 60, 62, 65}, {58, 62, 65, 69}, {55, 60, 62, 64}},
            {{55, 59, 62, 66}, {55, 59, 62, 64}, {55, 59, 60, 64}, {57, 59, 62, 64}},
            {{57, 61, 62, 66}, {57, 59, 62, 66}, {55, 59, 62, 66}, {57, 59, 61, 64}},
            // cadencias andaluzas
            {{57, 60, 64, 67}, {55, 59, 62, 64}, {57, 60, 64, 65}, {56, 59, 62, 65}},
            {{57, 62, 65, 69}, {55, 60, 64, 67}, {57, 62, 65, 70}, {55, 58, 61, 64}},
            {{55, 59, 64, 67}, {57, 62, 66, 69}, {55, 59, 60, 64}, {57, 60, 63, 66}}};
    private static final int[] DIAT = {0, 2, 4, 5, 7, 9, 11}, ARP = {0, 1, 2, 3, 2, 1, 2, 1};
    /** Líneas de bajo de un compás: {paso, intervalo, duración, fuerza x100}. */
    private static final int[][][] GROOVE = {
            {{0, 0, 5, 95}, {6, 0, 2, 60}, {8, 7, 3, 72}, {11, 12, 2, 55}, {14, 7, 2, 60}},
            {{0, 0, 6, 95}, {7, 0, 2, 62}, {10, 7, 3, 72}, {14, 10, 2, 55}},
            {{0, 0, 3, 95}, {3, 0, 4, 70}, {10, 12, 2, 55}, {12, 7, 4, 68}}};
    private int groove = 0;
    private static final int[] PENTA = {0, 2, 4, 7, 9};

    // ---------- arreglo: bloques de 8 compases con capas que entran y salen ----------
    private static final int BASSL = 1, HATS = 2, DRUMS = 4, GUIT = 8, CONGA = 16;
    private static final int G0 = BASSL | HATS | DRUMS, ALL = G0 | GUIT | CONGA;
    private static final int[] FORM = {G0, ALL, ALL, G0 | CONGA, HATS | CONGA | GUIT, ALL, G0 | GUIT, ALL};
    private int prog = -1, block = 0, bar = 0, step = 0;
    private long pos = 0;
    private double nextStep = 0;
    private double stepLen;               // semicorchea en muestras

    // ---------- tablas ----------
    private static final int TS = 4096;
    private static final float[] SIN = new float[TS + 1], SAW = new float[TS + 1];
    static {
        for (int i = 0; i <= TS; i++) {
            double x = 2 * Math.PI * i / TS, s = 0;
            SIN[i] = (float) Math.sin(x);
            for (int h = 1; h <= 14; h++) s += Math.sin(h * x) / Math.pow(h, 1.25);
            SAW[i] = (float) (s * 0.6);
        }
    }
    private static float tab(float[] t, double ph) {
        ph -= Math.floor(ph);
        double x = ph * TS;
        int i = (int) x;
        return t[i] + (t[i + 1] - t[i]) * (float) (x - i);
    }

    // ---------- Rhodes ----------
    private static final int RV = 14;
    private final double[] rPh = new double[RV], rInc = new double[RV];
    private final float[] rEnv = new float[RV], rDec = new float[RV], rIdx = new float[RV], rTine = new float[RV],
            rVel = new float[RV], rAtk = new float[RV], rRel = new float[RV];
    private final long[] rOff = new long[RV];
    private int rNext = 0;

    // ---------- guitarra limpia: cuerda pulsada (Karplus-Strong) ----------
    private static final int PV = 16, KS = 1024;
    private final float[][] gB = new float[PV][KS];
    private final int[] gW = new int[PV];
    private final double[] gD = new double[PV], gBend = new double[PV];
    private final float[] gFb = new float[PV], gLp = new float[PV], gVel = new float[PV], gRel = new float[PV], gAge = new float[PV], gT = new float[PV];
    private final long[] gOff = new long[PV];
    private final float[] gS = new float[PV], gNiv = new float[PV], gPan = new float[PV];
    private int gNext = 0;

    // ---------- piano de cola ----------
    private static final int QV = 16, QP = 7;
    private static final float[] QAMP = {1f, 0.45f, 0.22f, 0.11f, 0.055f, 0.03f, 0.015f};
    private final double[] qPh = new double[QV], qPh2 = new double[QV], qInc = new double[QV];
    private final double[][] qRat = new double[QV][QP];
    private final float[][] qEnv = new float[QV][QP], qDec = new float[QV][QP];
    private final float[] qVel = new float[QV], qAtk = new float[QV], qRel = new float[QV], qPan = new float[QV];
    private final long[] qOff = new long[QV];
    private int qNext = 0;

    // ---------- colchón: dos capas que se funden ----------
    private final double[][] dPh = new double[2][12], dInc = new double[2][12];
    private final float[] dAmp = {0, 0};
    private int dCur = 0;
    private float dl1, dl2, dr1, dr2;

    // ---------- bajo, batería, olas ----------
    private double bPh, bInc, kPh, rmPh, coPh;
    private float bEnv, bVel, bRel = 1, bAtk, bLp, kT = 9, kVel, rmT = 9, rmVel, coT = 9, coVel, coF = 200, htT = 9, htVel, htLen, duck;
    private long bOff;
    private float n1, n2, h1;
    private int seed;
    private static final float GTR = 1.35f, RIM = 0.13f, CNG = 0.070f, NYL = 1.45f, PNO = 0.105f, VOZ = 0.100f;

    // ---------- melodía ----------
    private final int[] motStep = new int[5], motDeg = new int[5];
    private int motN = 0;

    // ---------- eco y reverberación ----------
    private final float[] eL, eR;
    private int ei = 0, eLen;
    private float efL, efR;
    private final Comb[] cl = new Comb[8], cr = new Comb[8];
    private final AllPass[] al = new AllPass[4], ar = new AllPass[4];

    private static final class Ev { long t; int kind, midi; float vel; double dur; }
    private final List<Ev> evs = new ArrayList<>();

    public PiscinaGenerator(int sampleRate) { this(sampleRate, System.nanoTime()); }

    public PiscinaGenerator(int sampleRate, long semilla) {
        sr = sampleRate;
        rnd = new Random(semilla);
        seed = (int) semilla | 1;
        eL = new float[(int) (sr * 60.0 / 70 / 4 * 3) + 1];   // el tempo más lento
        eR = new float[eL.length];
        int[] ct = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617}, at = {556, 441, 341, 225};
        double k = sr / 44100.0;
        for (int i = 0; i < 8; i++) {
            cl[i] = new Comb((int) (ct[i] * k * 1.55));
            cr[i] = new Comb((int) ((ct[i] + 23) * k * 1.55));
        }
        for (int i = 0; i < 4; i++) {
            al[i] = new AllPass((int) (at[i] * k));
            ar[i] = new AllPass((int) ((at[i] + 23) * k));
        }
        nuevaPista();
    }

    /** Pasa ya a la siguiente pista. Se llama desde el mismo hilo que render(). */
    public void siguiente() {
        evs.clear();
        block = bar = step = 0;
        nextStep = pos;
        vPos = -1;
        pista++;
        nuevaPista();
    }

    private void nuevaPista() {
        tipo = ORDEN[pista % ORDEN.length];
        stepLen = sr * 60.0 / BPM[tipo] / 4;
        eLen = Math.min(eL.length, (int) (stepLen * 3));      // eco de corchea con puntillo
        ei %= eLen;
        otraTonalidad();
    }
    private void otraTonalidad() {
        int a = tipo == FLAMENCO ? 4 : 0, n = tipo == FLAMENCO ? 3 : 4, p;
        do p = a + rnd.nextInt(n); while (p == prog);
        prog = p;
    }

    private static double mtof(double m) { return 440.0 * Math.pow(2, (m - 69) / 12.0); }

    private void add(double t, int kind, int midi, double vel, double steps) {
        Ev e = new Ev();
        e.t = (long) t; e.kind = kind; e.midi = midi; e.vel = (float) vel; e.dur = steps * stepLen;
        evs.add(e);
    }

    private void onStep(double t) {
        boolean fin = block == 7 && bar == 7;               // último compás: se deja respirar
        int layers = fin ? 0 : FORM[block], ci = bar / 2;
        boolean first = (bar & 1) == 0;
        int[] ch = CH[prog][ci];
        double hum = rnd.nextDouble() * sr * 0.007;
        double sw = (step & 1) == 1 ? stepLen * (tipo == SOUL ? 0.16 : 0) : 0;   // un poco de swing

        if (step == 0 && bar == 0) { newMotif(); if ((block & 1) == 0) groove = rnd.nextInt(GROOVE.length); }
        if (step == 0 && first) loadPad(ch);
        if (block == 4 && bar == 2 && step == 0 && pista % PISTAS_POR_SUSURRO == 0) { vBuf = voz; vPos = vBuf == null ? -1 : 0; }
        if (tipo == FLAMENCO) { flamenco(t, layers, ci, first, ch, hum); return; }
        if (tipo == PIANO) { piano(t, layers, ci, first, ch, hum); return; }

        // Rhodes: acorde largo arpegiado y un toque suave en el segundo compás
        if (first && step == 0)
            for (int i = 0; i < 4; i++) add(t + sr * 0.022 * i + hum, 0, ch[i], 0.55 + 0.08 * rnd.nextDouble(), 26);
        if (!first && step == 6 && rnd.nextDouble() < 0.7)
            for (int i = 1; i < 4; i++) add(t + sr * 0.012 * i + hum, 0, ch[i], 0.32 + 0.08 * rnd.nextDouble(), 9);
        if (!first && step == 12 && rnd.nextDouble() < 0.35) add(t + hum, 0, ch[2] + 12, 0.26, 6);

        // bajo: el gancho se repite; cada cuarto compás cambia el final
        if ((layers & BASSL) != 0) {
            int b = BASS[prog][ci];
            for (int[] g : GROOVE[groove]) {
                if (g[0] != step || (g[0] > 10 && !first && rnd.nextDouble() < 0.4)) continue;
                int n = b + g[1];
                if (n > 50) n -= 12;
                add(t + sw + sr * 0.006, 1, n, g[3] / 100.0, g[2] * 0.92);
            }
            if (!first && step == 15) add(t + sw, 1, BASS[prog][(ci + 1) & 3] - 1, 0.42, 0.9);
        }
        if ((layers & DRUMS) != 0) {
            if (step == 0) add(t, 2, 0, 0.9, 0);
            if (step == 10 || (step == 7 && !first)) add(t + sw, 2, 0, 0.55, 0);
            if (step == 4 || step == 12) add(t + sr * 0.010, 3, 0, 0.85, 0);        // aro, relajado
        }
        if ((layers & CONGA) != 0) {
            if (step == 6 || step == 14) add(t + hum, 6, 1, 0.55, 0);
            if (step == 7 || (step == 15 && first)) add(t + sw + hum, 6, 0, 0.75, 0);
            if ((step == 3 || step == 11) && rnd.nextDouble() < 0.4) add(t + sw + hum, 6, 1, 0.28, 0);
        }
        if ((layers & HATS) != 0) {
            double v = (step & 3) == 2 ? 0.75 : (step & 1) == 0 ? 0.42 : 0.24;
            add(t + sw + hum * 0.4, 4, 0, v * (0.85 + 0.3 * rnd.nextDouble()), 0);
        }
        // guitarra: frase, silencio, respuesta más corta, silencio
        if ((layers & GUIT) != 0) {
            if (first && (ci == 0 || ci == 2))
                for (int i = 0; i < motN; i++) {
                    if (motStep[i] != step || (ci == 2 && i == 1)) continue;
                    boolean last = i == motN - 1;
                    int note = degree(motDeg[i]);
                    if (last || i == 0) note = nearest(note, ch);
                    add(t + sw + hum, last ? 7 : 5, note, 0.62 + 0.15 * rnd.nextDouble(), last ? 14 : 3.5);
                }
            if (!first && (ci & 1) == 1 && (step == 6 || step == 9)) {              // dos notas, apagadas
                add(t + sw + hum, 5, ch[2] + 12, 0.30, 1.1);
                add(t + sw + hum + sr * 0.008, 5, ch[3] + 12, 0.30, 1.1);
            }
        }
    }

    /** Arpegio de nailon, falsetas con adorno, rasgueo suave y percusión de rumba lenta. */
    private void flamenco(double t, int layers, int ci, boolean first, int[] ch, double hum) {
        int b = BASS[prog][ci];
        boolean falseta = (layers & GUIT) != 0;
        if (step == 0) add(t, 1, b, 0.85, first ? 9 : 6);
        if ((layers & BASSL) != 0) {
            if (step == 10) add(t, 1, b + 7 > 48 ? b - 5 : b + 7, 0.6, 4);
            if (!first && step == 14) add(t, 1, b, 0.45, 1.6);
        }
        if ((step & 1) == 0 && !(falseta && ci == 3 && !first && step >= 8)) {
            int n = ch[ARP[step / 2]];
            add(t + hum, 8, step == 0 ? b + 12 : n, (step == 0 ? 0.46 : 0.30) + 0.06 * rnd.nextDouble(), 6);
        }
        if (falseta) {
            // frase de escala, casi siempre descendente, con mordente en la nota final
            if (first && step == 0 && ci != 1) falseta(t, ci, ch);
            // rasgueo corto y suave al llegar a la dominante
            if (ci == 3 && !first && step == 8)
                for (int k = 0; k < 5; k++)
                    for (int i = 0; i < 4; i++)
                        add(t + stepLen * (k * 0.66) + sr * 0.009 * ((k & 1) == 0 ? i : 3 - i), 8, ch[i], 0.17 + 0.035 * k, k == 4 ? 9 : 1.2);
        }
        if ((layers & DRUMS) != 0) {
            if (step == 0) add(t, 2, 0, 0.65, 0);
            if (step == 10) add(t, 2, 0, 0.40, 0);
            if (step == 4 || step == 12) add(t + sr * 0.008, 3, 0, 0.45, 0);
        }
        if ((layers & CONGA) != 0) {
            if (step == 3 || step == 6 || step == 11) add(t + hum, 6, 1, step == 6 ? 0.55 : 0.32, 0);
            if (step == 8 || step == 14) add(t + hum, 6, 0, 0.6, 0);
        }
        if ((layers & HATS) != 0 && (step & 1) == 0) add(t + hum * 0.4, 4, 0, (step & 3) == 2 ? 0.45 : 0.22, 0);
    }

    private int diat(int d, int ci) {
        int g = DIAT[Math.floorMod(d, 7)];
        if (ci == 3 && g == 7) g = 8;                        // sensible de la cadencia andaluza
        return 60 + KEYS[prog] + 12 * Math.floorDiv(d, 7) + g;
    }

    private void falseta(double t, int ci, int[] ch) {
        int[][] rh = {{4, 5, 6, 7, 8, 10, 12}, {2, 4, 6, 7, 8, 9, 10}, {6, 8, 9, 10, 12, 14, 16}, {4, 7, 10, 12, 14}};
        int[] q = rh[rnd.nextInt(rh.length)];
        int d = 7 + rnd.nextInt(4) - (KEYS[prog] >= 5 ? 3 : 0), dir = rnd.nextDouble() < 0.75 ? -1 : 1;
        for (int i = 0; i < q.length; i++) {
            double at = t + q[i] * stepLen + rnd.nextDouble() * sr * 0.006;
            boolean last = i == q.length - 1;
            int n = diat(d, ci);
            if (last) {
                n = nearest(n, ch);
                add(at, 8, n, 0.60, 0.4);
                add(at + stepLen * 0.36, 8, n + (ci == 3 ? 1 : 2), 0.42, 0.4);
                add(at + stepLen * 0.72, 8, n, 0.58, 14);
            } else add(at, 8, n, 0.52 + 0.14 * rnd.nextDouble(), 2.5);
            d += rnd.nextDouble() < 0.82 ? dir : -dir;
        }
    }

    /** Piano de cola solo, con colchón y bajo muy discretos; sin batería. */
    private void piano(double t, int layers, int ci, boolean first, int[] ch, double hum) {
        int b = BASS[prog][ci];
        boolean fin = layers == 0;
        if (step == 0 && first && block > 0) add(t, 1, b, 0.55, 28);
        if (step == 0) add(t + hum, 9, first ? b + 12 : ch[0], 0.40, 20);
        int[] orden = {0, 0, 1, 2, 3, 2, 1, 2};
        if (!fin && step > 0 && (step & 1) == 0 && (step < 12 || rnd.nextDouble() < 0.5))
            add(t + hum * 1.6, 9, ch[orden[step / 2]], 0.23 + 0.07 * rnd.nextDouble(), 16 - step + 4);
        if (fin && step == 4) add(t + hum, 9, ch[3] + 12, 0.32, 24);
        if (!fin && block > 0 && (block != 3) && first && ci != 3)
            for (int i = 0; i < motN; i++) {
                if (motStep[i] != step || (ci == 2 && i == 1)) continue;
                boolean last = i == motN - 1;
                int n = degree(motDeg[i] - (ci == 1 && i > 0 ? 1 : 0));
                if (last || i == 0) n = nearest(n, ch);
                if (n < 67) n += 12;
                add(t + hum * 2, 9, n, 0.46 + 0.12 * rnd.nextDouble(), last ? 22 : 7);
            }
    }

    private void newMotif() {
        int[][] rh = {{2, 4, 7, 10}, {0, 3, 6, 12}, {4, 6, 8, 11, 14}, {0, 6, 10}, {3, 6, 8, 12}};
        int[] r = rh[rnd.nextInt(rh.length)];
        motN = r.length;
        int d = 4 + rnd.nextInt(4), dir = rnd.nextBoolean() ? 1 : -1;
        for (int i = 0; i < motN; i++) {
            motStep[i] = r[i];
            motDeg[i] = d;
            if (rnd.nextDouble() < 0.3) dir = -dir;
            d = Math.max(3, Math.min(10, d + dir * (rnd.nextDouble() < 0.75 ? 1 : 2)));
        }
    }
    private int degree(int d) { int n = 60 + KEYS[prog] + 12 * (d / 5) + PENTA[d % 5]; return n > 79 ? n - 12 : n; }
    private static int nearest(int n, int[] ch) {
        for (int k = 0; k < 7; k++)
            for (int c : ch) {
                if (Math.floorMod(n - k - c, 12) == 0) return n - k;
                if (Math.floorMod(n + k - c, 12) == 0) return n + k;
            }
        return n;
    }

    private void loadPad(int[] ch) {
        dCur ^= 1;
        for (int i = 0; i < 4; i++)
            for (int d = 0; d < 3; d++) {
                dInc[dCur][i * 3 + d] = mtof(ch[i] + (d - 1) * 0.09) / sr;
                dPh[dCur][i * 3 + d] = rnd.nextDouble();
            }
    }

    private void fire(Ev e) {
        switch (e.kind) {
            case 0: {
                int v = rNext; rNext = (rNext + 1) % RV;
                double f = mtof(e.midi);
                rPh[v] = 0; rInc[v] = f / sr; rVel[v] = e.vel; rEnv[v] = 1; rAtk[v] = 0; rRel[v] = 1;
                rDec[v] = (float) Math.exp(-1.0 / (sr * 2.6 * Math.pow(262 / f, 0.4)));
                rIdx[v] = 0.16f + 0.22f * e.vel; rTine[v] = 0.10f * e.vel;
                rOff[v] = pos + (long) e.dur;
                break;
            }
            case 1:
                bInc = mtof(e.midi) / sr; bVel = e.vel; bEnv = 1; bRel = 1; bAtk = 0; bOff = pos + (long) e.dur;
                break;
            case 2: kT = 0; kPh = 0; kVel = e.vel; break;
            case 3: rmT = 0; rmPh = 0; rmVel = e.vel; break;
            case 6: coT = 0; coPh = 0; coVel = e.vel; coF = e.midi == 1 ? 292 : 196; break;
            case 4: htT = 0; htVel = e.vel; htLen = e.vel > 0.5f ? 0.055f : 0.025f; break;
            case 8: pluck(e.midi, e.vel, e.dur, false, true); break;
            case 9: {
                int v = qNext; qNext = (qNext + 1) % QV;
                double f = mtof(e.midi), d = 4.2 * Math.pow(262 / f, 0.5);
                qPh[v] = 0; qPh2[v] = 0.13; qInc[v] = f / sr; qVel[v] = e.vel; qAtk[v] = 0; qRel[v] = 1;
                qPan[v] = (float) Math.max(0.3, Math.min(0.7, 0.5 + (e.midi - 66) / 70.0));
                for (int k = 0; k < QP; k++) {
                    int h = k + 1;
                    qRat[v][k] = h * Math.sqrt(1 + 0.0004 * h * h);
                    qEnv[v][k] = k == 0 ? 1 : (float) Math.pow(0.40 + e.vel * 0.8, k * 0.6);
                    qDec[v][k] = (float) Math.exp(-1.0 / (sr * d / Math.pow(h, 0.9)));
                }
                qOff[v] = pos + (long) e.dur;
                break;
            }
            default: pluck(e.midi, e.vel, e.dur, e.kind == 7, false);
        }
    }

    private void pluck(int midi, float vel, double dur, boolean slide, boolean nylon) {
        int v = gNext; gNext = (gNext + 1) % PV;
        double f = mtof(midi);
        int n = (int) (sr / f), pick = Math.max(2, nylon ? n / 4 : n / 6);
        float c1 = nylon ? 0.55f : 0.30f, c2 = nylon ? 0.60f : 0.45f;
        float[] ex = new float[n];
        float lp = 0, lp2 = 0, sum = 0;
        for (int i = 0; i < n * 2; i++) {               // púa suave: ruido filtrado
            lp += c1 * (noise() - lp); lp2 += c2 * (lp - lp2);
            if (i >= n) { ex[i - n] = lp2; sum += lp2; }
        }
        double e2 = 0;
        for (int i = 0; i < n; i++) ex[i] -= sum / n;
        float[] b = gB[v];
        java.util.Arrays.fill(b, 0);
        for (int i = 0; i < n; i++) { b[i] = ex[i] - 0.8f * ex[(i + n - pick) % n]; e2 += b[i] * b[i]; }
        float k = (float) (0.32 / Math.sqrt(e2 / n + 1e-9));
        for (int i = 0; i < n; i++) b[i] *= k;
        gW[v] = n; gS[v] = nylon ? 0.36f : 0.30f; gD[v] = sr / f - gS[v]; gNiv[v] = nylon ? NYL : GTR;
        gPan[v] = nylon ? 0.52f : 0.60f; gBend[v] = slide ? 0.059 : 0;
        gFb[v] = (float) Math.pow(0.001, 1 / (f * (nylon ? 2.6 : 4.2))); gLp[v] = 0; gVel[v] = vel; gRel[v] = 1; gAge[v] = 0; gT[v] = 0;
        gOff[v] = pos + (long) dur;
    }

    private float noise() { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return seed * 4.6566e-10f; }

    @Override public void render(float[] buf, int frames) {
        final float dt = 1f / sr;
        final float rel = (float) Math.exp(-1.0 / (0.22 * sr)), bRelC = (float) Math.exp(-1.0 / (0.07 * sr));
        final float bDec = (float) Math.exp(-1.0 / (1.6 * sr)), idxDec = (float) Math.exp(-1.0 / (0.55 * sr));
        final float tineDec = (float) Math.exp(-1.0 / (0.09 * sr));
        final float duckDec = (float) Math.exp(-1.0 / (0.16 * sr));
        float trem = 0, cut = 0, kEnv = 0, rmEnv = 0, coEnv = 0, htEnv = 0;
        double kInc = 0, coInc = 0;
        for (int fr = 0; fr < frames; fr++) {
            if (pos >= nextStep) {
                onStep(nextStep);
                nextStep += stepLen;
                if (++step == 16) {
                    step = 0;
                    if (++bar == 8) {
                        bar = 0;
                        block = (block + 1) % FORM.length;
                        if (block == 0) { pista++; nuevaPista(); }
                        else if (block == 4) otraTonalidad();
                    }
                }
            }
            if ((fr & 15) == 0) {
                for (int i = evs.size() - 1; i >= 0; i--)
                    if (evs.get(i).t <= pos) fire(evs.remove(i));
                double s = (double) pos / sr;
                trem = 0.18f * tab(SIN, s * 1.6);
                cut = 0.055f + 0.025f * tab(SIN, s * 0.043);
                kEnv = kT < 1 ? (float) (Math.exp(-kT / 0.13) * Math.min(1, kT / 0.003 + 0.05)) * kVel : 0;
                kInc = (46 + 62 * Math.exp(-kT / 0.028)) / sr;
                rmEnv = rmT < 1 ? (float) Math.exp(-rmT / 0.016) * rmVel : 0;
                coEnv = coT < 1 ? (float) (Math.exp(-coT / 0.12) * Math.min(1, coT / 0.002 + 0.1)) * coVel : 0;
                coInc = coF * (1 + 0.22 * Math.exp(-coT / 0.018)) / sr;
                htEnv = htT < 1 ? (float) Math.exp(-htT / htLen) * htVel : 0;
                kT += 16 * dt; rmT += 16 * dt; coT += 16 * dt; htT += 16 * dt;
            }

            // --- Rhodes ---
            float rh = 0;
            for (int v = 0; v < RV; v++) {
                if (rEnv[v] < 0.0006f) continue;
                if (rAtk[v] < 1) rAtk[v] = Math.min(1, rAtk[v] + dt / 0.004f);
                if (pos >= rOff[v]) rRel[v] *= rel;
                rEnv[v] *= rDec[v]; rIdx[v] *= idxDec; rTine[v] *= tineDec;
                rPh[v] += rInc[v];
                double p = rPh[v];
                float m = tab(SIN, p) * (0.045f + rIdx[v]) + tab(SIN, p * 14) * rTine[v] * 0.25f;
                rh += (tab(SIN, p + m) + 0.10f * tab(SIN, p * 2)) * rEnv[v] * rAtk[v] * rRel[v] * rVel[v];
                if (rRel[v] < 0.0006f) rEnv[v] = 0;
            }
            rh *= 0.074f;
            float rL = rh * (1 + trem), rR = rh * (1 - trem);

            // --- colchón ---
            float dL = 0, dR = 0;
            for (int l = 0; l < 2; l++) {
                dAmp[l] = l == dCur ? Math.min(1, dAmp[l] + dt / 1.8f) : Math.max(0, dAmp[l] - dt / 2.2f);
                if (dAmp[l] <= 0) continue;
                float a = dAmp[l] * dAmp[l] * (3 - 2 * dAmp[l]);
                for (int i = 0; i < 12; i++) {
                    dPh[l][i] += dInc[l][i];
                    float s = tab(SAW, dPh[l][i]) * a;
                    int d = i % 3;
                    if (d == 0) dL += s; else if (d == 2) dR += s; else { dL += s * 0.6f; dR += s * 0.6f; }
                }
            }
            dl1 += cut * (dL - dl1); dl2 += cut * (dl1 - dl2);
            dr1 += cut * (dR - dr1); dr2 += cut * (dr1 - dr2);
            duck *= duckDec;
            if (kEnv > duck) duck = kEnv;
            float pg = 0.036f * (1 - 0.28f * duck);

            // --- guitarra ---
            float pL = 0, pR = 0;
            for (int v = 0; v < PV; v++) {
                if (gVel[v] <= 0) continue;
                float age = gAge[v] += dt;
                double d = gD[v] * (1 + gBend[v] * Math.max(0, 1 - age / 0.09f));
                if (gBend[v] > 0 && age > 0.35f) d *= 1 + 0.0022 * Math.min(1, (age - 0.35f) * 2) * tab(SIN, age * 4.8);
                double rp = gW[v] - d;
                int i0 = (int) Math.floor(rp);
                float q = (float) (rp - i0);
                float[] b = gB[v];
                float y = b[i0 & (KS - 1)] * (1 - q) + b[(i0 + 1) & (KS - 1)] * q;
                gLp[v] = (1 - gS[v]) * y + gS[v] * gLp[v];
                b[gW[v] & (KS - 1)] = gLp[v] * gFb[v];
                gW[v]++;
                if (pos >= gOff[v]) gRel[v] *= rel;
                gT[v] += (gS[v] > 0.33f ? 0.34f : 0.22f) * (y - gT[v]);
                float s = gT[v] * gRel[v] * gVel[v] * Math.min(1, age / (gS[v] > 0.33f ? 0.005f : 0.009f)) * gNiv[v];
                pL += s * (1.04f - gPan[v]); pR += s * gPan[v];
                if (gRel[v] < 0.0006f || age > 9) gVel[v] = 0;
            }
            // --- piano ---
            for (int v = 0; v < QV; v++) {
                if (qVel[v] <= 0) continue;
                if (qAtk[v] < 1) qAtk[v] = Math.min(1, qAtk[v] + dt / 0.005f);
                if (pos >= qOff[v]) qRel[v] *= rel;
                qPh[v] += qInc[v]; qPh2[v] += qInc[v] * 1.0005;
                float s = 0;
                for (int k = 0; k < QP; k++) {
                    float en = qEnv[v][k] *= qDec[v][k];
                    if (en < 0.002f) continue;
                    s += QAMP[k] * en * (tab(SIN, qPh[v] * qRat[v][k]) + (k < 2 ? 0.6f * tab(SIN, qPh2[v] * qRat[v][k]) : 0));
                }
                s *= qAtk[v] * qRel[v] * qVel[v] * PNO;
                pL += s * (1 - qPan[v]) * 1.4f; pR += s * qPan[v] * 1.4f;
                if (qRel[v] < 0.0006f || qEnv[v][0] < 0.002f) qVel[v] = 0;
            }
            // eco cruzado izquierda-derecha
            float xL = eL[ei], xR = eR[ei];
            efL += 0.30f * (xL - efL); efR += 0.30f * (xR - efR);
            eL[ei] = (pL + pR) * 0.5f + rh * 0.12f + efR * 0.46f;
            eR[ei] = efL * 0.80f;
            if (++ei >= eLen) ei = 0;

            // --- bajo ---
            float b = 0;
            if (bEnv > 0.0005f) {
                if (bAtk < 1) bAtk = Math.min(1, bAtk + dt / 0.012f);
                if (pos >= bOff) bRel *= bRelC;
                bEnv *= bDec;
                bPh += bInc;
                float x = tab(SIN, bPh) + 0.32f * tab(SIN, bPh * 2) + 0.12f * tab(SIN, bPh * 3);
                b = x * bEnv * bRel * bAtk * bVel;
            }
            bLp += 0.09f * (b - bLp);
            float bass = bLp * 0.12f * (1 - 0.25f * duck);

            // --- batería ---
            kPh += kInc;
            float kick = tab(SIN, kPh) * kEnv * 0.17f;
            float w = noise();
            n1 += 0.42f * (w - n1); n2 += 0.10f * (n1 - n2);
            rmPh += 1.0 / sr; coPh += coInc;
            float rim = (tab(SIN, rmPh * 1680) * 0.6f + tab(SIN, rmPh * 820) * 0.5f + (n1 - n2) * 0.6f) * rmEnv * RIM;
            float conga = (tab(SIN, coPh) + 0.25f * tab(SIN, coPh * 1.6) * coEnv + (n1 - n2) * 0.5f * coEnv * coEnv) * coEnv * CNG;
            float hp = w - h1; h1 += 0.75f * (w - h1);
            float hat = hp * htEnv * 0.042f;

            // --- mezcla y sala ---
            float mL = rL + dl2 * pg + pL * 0.9f + xL * 0.42f + rim * 0.9f + conga * 0.6f + hat * 0.75f;
            float mR = rR + dr2 * pg + pR * 0.9f + xR * 0.42f + rim + conga * 1.1f + hat * 1.1f;
            // --- susurro: baja un poco la música mientras habla ---
            float vz = 0;
            if (vPos >= 0) {
                vz = vBuf[vPos++] * VOZ;
                if (vPos >= vBuf.length) vPos = -1;
            }
            vDuck += ((vPos >= 0 ? 0.28f : 0f) - vDuck) * (1.5f * dt);
            float du = 1 - vDuck;
            mL = mL * du + vz; mR = mR * du + vz;
            eL[(ei + eLen - 1) % eLen] += vz * 0.45f;
            float in = ((mL + mR) * 0.5f + vz * 1.6f) * 0.13f, vl = 0, vr = 0;
            for (int i = 0; i < 8; i++) { float g = (i & 1) == 0 ? 1 : -1; vl += g * cl[i].process(in); vr += g * cr[i].process(in); }
            for (int i = 0; i < 4; i++) { vl = al[i].process(vl); vr = ar[i].process(vr); }
            float outL = (mL + (bass + kick) * du + vl * 0.15f) * 2.1f, outR = (mR + (bass + kick) * du + vr * 0.15f) * 2.1f;
            buf[2 * fr] = outL / (1 + Math.abs(outL) * 0.5f);
            buf[2 * fr + 1] = outR / (1 + Math.abs(outR) * 0.5f);
            pos++;
        }
    }

    private static final class Comb {
        final float[] b; int i = 0; float store = 0;
        Comb(int len) { b = new float[Math.max(1, len)]; }
        float process(float in) {
            float out = b[i];
            store = out * 0.58f + store * 0.42f;
            b[i] = in + store * 0.86f;
            if (++i >= b.length) i = 0;
            return out;
        }
    }
    private static final class AllPass {
        final float[] b; int i = 0;
        AllPass(int len) { b = new float[Math.max(1, len)]; }
        float process(float in) {
            float bo = b[i], out = bo - in;
            b[i] = in + bo * 0.5f;
            if (++i >= b.length) i = 0;
            return out;
        }
    }
}
