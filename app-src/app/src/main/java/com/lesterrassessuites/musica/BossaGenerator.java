package com.lesterrassessuites.musica;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Bossa nova suave de piano, compuesta en directo (sin derechos de autor).
 * Piano acompañando con ritmo de bossa + frases de melodía, bajo suave,
 * escobillas y aro muy discretos, con reverberación. Sin dependencias de Android.
 */
public final class BossaGenerator implements Generator {
    private final int sr;
    private final Random rnd = new Random();

    // ---------- armonía ----------
    private static final int[] MAJ9 = {4, 7, 11, 14}, M9 = {3, 7, 10, 14}, DOM13 = {4, 10, 14, 21},
            DOM9 = {4, 10, 14, 19}, M7B5 = {3, 6, 10, 15}, SUS = {5, 10, 14, 19}, DOM7B9 = {4, 10, 13, 19},
            SIX9 = {4, 9, 14, 19};
    private static final int C = 0, D = 2, E = 4, F = 5, G = 7, A = 9, B = 11, BB = 10, EB = 3, AB = 8;

    /** Cada progresión: 8 compases {raíz, tipo}, y la tonalidad para la melodía. */
    private static final Object[][] PROGS = {
            {F, new int[][]{{F, 0}, {F, 0}, {BB, 2}, {BB, 2}, {A, 1}, {D, 6}, {G, 1}, {C, 2}}},
            {C, new int[][]{{D, 1}, {G, 2}, {C, 0}, {A, 1}, {D, 1}, {G, 5}, {C, 7}, {C, 7}}},
            {D, new int[][]{{E, 1}, {A, 2}, {D, 0}, {B, 1}, {E, 1}, {A, 6}, {D, 7}, {D, 0}}},
            {BB, new int[][]{{EB, 0}, {AB, 2}, {D, 4}, {G, 6}, {C, 1}, {F, 2}, {BB, 0}, {BB, 7}}},
            {G, new int[][]{{G, 0}, {E, 1}, {A, 1}, {D, 3}, {B, 1}, {E, 6}, {A, 1}, {D, 5}}},
    };
    private static final int[][] TYPES = {MAJ9, M9, DOM13, DOM9, M7B5, SUS, DOM7B9, SIX9};
    private static final int[] MAJOR = {0, 2, 4, 5, 7, 9, 11};

    private int prog = 0, progRepeat = 0, bar = 0, step = 0;
    private long pos = 0, nextStepAt = 0;
    private final double stepLen;          // corchea en muestras
    private int lastMel = 74;

    // ---------- tabla de seno ----------
    private static final int TSIZE = 4096;
    private static final float[] SIN = new float[TSIZE + 1];
    static {
        for (int i = 0; i <= TSIZE; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / TSIZE);
    }
    private static float tsin(double ph) { // ph en ciclos
        ph -= Math.floor(ph);
        double x = ph * TSIZE;
        int i = (int) x;
        float fr = (float) (x - i);
        return SIN[i] + (SIN[i + 1] - SIN[i]) * fr;
    }

    // ---------- voces de piano ----------
    private static final int PV = 22, PARTS = 4;
    private static final float[] PAMP = {1f, 0.42f, 0.2f, 0.09f};
    private final double[] pFreq = new double[PV], pPh = new double[PV];
    private final float[][] pEnv = new float[PV][PARTS], pDec = new float[PV][PARTS];
    private final float[] pVel = new float[PV], pRel = new float[PV], pAtk = new float[PV], pPan = new float[PV], pGain = new float[PV];
    private final long[] pOff = new long[PV], pStart = new long[PV];
    private final boolean[] pOn = new boolean[PV];

    // ---------- bajo ----------
    private double bFreq = 0, bPh = 0;
    private float bEnv = 0, bRel = 1f;
    private long bOff = 0;

    // ---------- percusión ----------
    private float shEnv = 0, shVel = 0, rimEnv = 0, rimVel = 0;
    private double rimPh = 0;
    private float nLp = 0;

    // ---------- eventos programados ----------
    private static final class Ev { long t; int kind; int midi; float vel; double dur; float gain; }
    private final List<Ev> evs = new ArrayList<>();

    // ---------- reverb ----------
    private final Comb[] cl, cr;
    private final AllPass[] al, ar;

    public BossaGenerator(int sampleRate) {
        sr = sampleRate;
        double bpm = 124 + rnd.nextInt(8);
        stepLen = sr * 60.0 / bpm / 2.0;
        int[] ct = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        int[] at = {556, 441, 341, 225};
        double k = sr / 44100.0;
        cl = new Comb[ct.length];
        cr = new Comb[ct.length];
        for (int i = 0; i < ct.length; i++) {
            cl[i] = new Comb((int) (ct[i] * k * 1.25));
            cr[i] = new Comb((int) ((ct[i] + 23) * k * 1.25));
        }
        al = new AllPass[at.length];
        ar = new AllPass[at.length];
        for (int i = 0; i < at.length; i++) {
            al[i] = new AllPass((int) (at[i] * k));
            ar[i] = new AllPass((int) ((at[i] + 23) * k));
        }
        prog = rnd.nextInt(PROGS.length);
    }

    private static double mtof(double m) { return 440.0 * Math.pow(2, (m - 69) / 12.0); }

    private int[][] bars() { return (int[][]) PROGS[prog][1]; }
    private int key() { return (Integer) PROGS[prog][0]; }

    private int[] voicing(int root, int type) {
        int[] iv = TYPES[type];
        int[] out = new int[iv.length];
        for (int i = 0; i < iv.length; i++) {
            int n = 48 + ((root + iv[i]) % 12);
            while (n < 53) n += 12;
            while (n > 70) n -= 12;
            out[i] = n;
        }
        java.util.Arrays.sort(out);
        return out;
    }

    private void add(long t, int kind, int midi, float vel, double durSec, float gain) {
        Ev e = new Ev();
        e.t = t; e.kind = kind; e.midi = midi; e.vel = vel; e.dur = durSec; e.gain = gain;
        evs.add(e);
    }

    // patrones de bossa (corcheas 0..7) en dos compases
    private static final int[][] COMP = {{0, 3, 6}, {2, 5}};
    private static final int[][] COMP_ALT = {{0, 3, 5}, {1, 4, 6}};
    private static final int[][] RIM = {{0, 3, 6}, {2, 4}};
    private static final float[] SHAKER = {0.7f, 0.3f, 0.5f, 0.35f, 0.65f, 0.3f, 0.5f, 0.4f};
    private boolean altComp = false;
    private final int[] melSteps = new int[8];
    private int melCount = 0;

    private void onStep(long t) {
        int[][] bs = bars();
        int[] ch = bs[bar];
        int root = ch[0], type = ch[1];
        int half = bar & 1;
        double s = stepLen / sr;

        if (step == 0) {
            if (half == 0) altComp = rnd.nextDouble() < 0.3;
            planMelody();
        }

        // piano acompañando
        int[] pat = (altComp ? COMP_ALT : COMP)[half];
        for (int p : pat) {
            if (p == step) {
                int[] v = voicing(root, type);
                float vel = 0.30f + rnd.nextFloat() * 0.12f;
                double dur = (rnd.nextDouble() < 0.6 ? 1.2 : 2.6) * s;
                for (int i = 0; i < v.length; i++) {
                    long jitter = (long) (sr * (0.004 * i + rnd.nextDouble() * 0.006));
                    add(t + jitter, 0, v[i], vel * (0.9f + 0.1f * i / v.length), dur, 0.13f);
                }
            }
        }

        // bajo: raíz y quinta
        int bassRoot = 36 + root;
        if (bassRoot > 45) bassRoot -= 12;
        int fifth = bassRoot + 7;
        if (step == 0) add(t, 1, bassRoot, 0.85f, 2.6 * s, 1);
        if (step == 3) add(t, 1, fifth, 0.6f, 0.9 * s, 1);
        if (step == 4) add(t, 1, fifth, 0.7f, 2.6 * s, 1);
        if (step == 7) add(t, 1, bassRoot, 0.55f, 0.9 * s, 1);

        // escobillas / shaker
        add(t + (long) (rnd.nextDouble() * sr * 0.004), 2, 0, SHAKER[step] * (0.8f + 0.4f * rnd.nextFloat()), 0, 1);
        // aro (clave de bossa)
        for (int r : RIM[half]) if (r == step && rnd.nextDouble() < 0.85) add(t, 3, 0, 0.5f + 0.3f * rnd.nextFloat(), 0, 1);

        // melodía
        for (int i = 0; i < melCount; i++) {
            if (melSteps[i] == step) {
                int next = i + 1 < melCount ? melSteps[i + 1] : 8;
                int note = melNote(root, type, step % 2 == 0);
                add(t + (long) (rnd.nextDouble() * sr * 0.008), 0, note,
                        0.38f + rnd.nextFloat() * 0.18f, Math.max(1, next - step) * s * 0.95, 0.15f);
            }
        }
    }

    private void planMelody() {
        melCount = 0;
        if (rnd.nextDouble() > 0.55) return;          // compases de silencio en la melodía
        int[] pool = {0, 1, 2, 3, 4, 5, 6};
        int n = 2 + rnd.nextInt(4);
        boolean[] used = new boolean[8];
        for (int k = 0; k < n; k++) {
            int st = pool[rnd.nextInt(pool.length)];
            used[st] = true;
        }
        for (int i = 0; i < 8; i++) if (used[i]) melSteps[melCount++] = i;
    }

    private int melNote(int root, int type, boolean strong) {
        int[] iv = TYPES[type];
        List<Integer> cand = new ArrayList<>();
        for (int n = 67; n <= 84; n++) {
            int pc = ((n - key()) % 12 + 12) % 12;
            boolean inScale = false;
            for (int m : MAJOR) if (m == pc) inScale = true;
            boolean chordTone = ((n - root) % 12 + 12) % 12 == 0;
            for (int x : iv) if (((n - root - x) % 12 + 12) % 12 == 0) chordTone = true;
            if ((strong ? chordTone : (inScale || chordTone)) && Math.abs(n - lastMel) <= 5) cand.add(n);
        }
        int note = cand.isEmpty() ? lastMel : cand.get(rnd.nextInt(cand.size()));
        if (note > 81 && rnd.nextDouble() < 0.5) note -= 3;
        lastMel = note;
        return note;
    }

    private void fire(Ev e) {
        if (e.kind == 0) pianoOn(e.midi, e.vel, e.dur, e.gain);
        else if (e.kind == 1) { bFreq = mtof(e.midi); bEnv = e.vel; bRel = 1f; bOff = pos + (long) (e.dur * sr); }
        else if (e.kind == 2) { shEnv = 1f; shVel = e.vel; }
        else { rimEnv = 1f; rimVel = e.vel; rimPh = 0; }
    }

    private void pianoOn(int midi, float vel, double dur, float gain) {
        int slot = -1;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < PV; i++) {
            if (!pOn[i]) { slot = i; break; }
            if (pStart[i] < oldest) { oldest = pStart[i]; slot = i; }
        }
        double f = mtof(midi);
        pOn[slot] = true;
        pFreq[slot] = f;
        pPh[slot] = 0;
        pVel[slot] = vel;
        pGain[slot] = gain;
        pRel[slot] = 1f;
        pAtk[slot] = 0f;
        pStart[slot] = pos;
        pOff[slot] = pos + (long) (dur * sr);
        pPan[slot] = (float) Math.max(0.2, Math.min(0.8, 0.5 + (midi - 64) / 50.0));
        double decT = 3.2 * Math.pow(220.0 / f, 0.45);
        for (int k = 0; k < PARTS; k++) {
            pEnv[slot][k] = 1f;
            pDec[slot][k] = (float) Math.exp(-1.0 / (sr * decT / Math.pow(k + 1, 0.8)));
        }
        // ataque más brillante con más velocidad
        pEnv[slot][2] = 0.6f + vel;
        pEnv[slot][3] = 0.4f + vel;
    }

    /** Rellena buf (estéreo intercalado) con frames muestras, en [-1,1]. */
    public void render(float[] buf, int frames) {
        final float relCoef = (float) Math.exp(-1.0 / (0.18 * sr));
        final float atkStep = (float) (1.0 / (0.004 * sr));
        final float bassDec = (float) Math.exp(-1.0 / (0.9 * sr));
        final float bassRelC = (float) Math.exp(-1.0 / (0.08 * sr));
        final float shDec = (float) Math.exp(-1.0 / (0.035 * sr));
        final float rimDec = (float) Math.exp(-1.0 / (0.012 * sr));
        for (int fr = 0; fr < frames; fr++) {
            if (pos >= nextStepAt) {
                onStep(pos);
                nextStepAt += (long) stepLen;
                step++;
                if (step == 8) {
                    step = 0;
                    bar++;
                    if (bar == 8) {
                        bar = 0;
                        progRepeat++;
                        if (progRepeat >= 2 || rnd.nextDouble() < 0.3) {
                            progRepeat = 0;
                            prog = rnd.nextInt(PROGS.length);
                        }
                    }
                }
            }
            if ((fr & 15) == 0 && !evs.isEmpty()) {
                for (int i = evs.size() - 1; i >= 0; i--) {
                    Ev e = evs.get(i);
                    if (e.t <= pos + 16) { fire(e); evs.remove(i); }
                }
            }

            float L = 0, R = 0;
            // piano
            for (int v = 0; v < PV; v++) {
                if (!pOn[v]) continue;
                if (pAtk[v] < 1f) pAtk[v] = Math.min(1f, pAtk[v] + atkStep);
                if (pos >= pOff[v]) pRel[v] *= relCoef;
                pPh[v] += pFreq[v] / sr;
                float s = 0;
                for (int k = 0; k < PARTS; k++) {
                    pEnv[v][k] *= pDec[v][k];
                    double stretch = 1 + 0.0004 * k * k;
                    s += PAMP[k] * pEnv[v][k] * tsin(pPh[v] * (k + 1) * stretch);
                }
                float amp = s * pAtk[v] * pRel[v] * pVel[v] * pGain[v];
                if (pRel[v] < 0.0005f || pEnv[v][0] < 0.0005f) { pOn[v] = false; continue; }
                L += amp * (1 - pPan[v]);
                R += amp * pPan[v];
            }
            // bajo
            if (bEnv > 0.0003f) {
                if (pos >= bOff) bRel *= bassRelC;
                bEnv *= bassDec;
                bPh += bFreq / sr;
                float b = (tsin(bPh) + 0.25f * tsin(bPh * 2)) * bEnv * bRel * 0.12f;
                L += b; R += b;
            }
            // shaker
            float white = rnd.nextFloat() * 2 - 1;
            nLp += 0.35f * (white - nLp);
            float hp = white - nLp;
            if (shEnv > 0.001f) {
                shEnv *= shDec;
                float sh = hp * shEnv * shVel * 0.035f;
                L += sh * 0.8f; R += sh * 1.1f;
            }
            // aro
            if (rimEnv > 0.001f) {
                rimEnv *= rimDec;
                rimPh += 1750.0 / sr;
                float rm = (tsin(rimPh) * 0.7f + hp * 0.3f) * rimEnv * rimVel * 0.05f;
                L += rm * 1.1f; R += rm * 0.8f;
            }

            // reverb
            float in = (L + R) * 0.5f * 0.3f;
            float wl = 0, wr = 0;
            for (int i = 0; i < cl.length; i++) { wl += cl[i].process(in); wr += cr[i].process(in); }
            for (int i = 0; i < al.length; i++) { wl = al[i].process(wl); wr = ar[i].process(wr); }
            float oL = L * 0.85f + wl * 0.4f;
            float oR = R * 0.85f + wr * 0.4f;
            buf[2 * fr] = oL / (1 + Math.abs(oL) * 0.6f);
            buf[2 * fr + 1] = oR / (1 + Math.abs(oR) * 0.6f);
            pos++;
        }
    }

    private static final class Comb {
        final float[] b; int i = 0; float store = 0;
        Comb(int len) { b = new float[Math.max(1, len)]; }
        float process(float in) {
            float out = b[i];
            store = out * 0.55f + store * 0.45f;
            b[i] = in + store * 0.82f;
            if (++i >= b.length) i = 0;
            return out;
        }
    }

    private static final class AllPass {
        final float[] b; int i = 0;
        AllPass(int len) { b = new float[Math.max(1, len)]; }
        float process(float in) {
            float bo = b[i];
            float out = -in + bo;
            b[i] = in + bo * 0.5f;
            if (++i >= b.length) i = 0;
            return out;
        }
    }
}
