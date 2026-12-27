package com.lesterrassessuites.musica;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Smooth soul / jazz tranquilo (en la onda de Sade), compuesto en directo y sin derechos de autor.
 * Rhodes cálido, bajo cantado, groove lento con aro de caja, piano de cola y guitarra española.
 * Sin dependencias de Android.
 */
public final class SoulGenerator implements Generator {
    private final int sr;
    private final Random rnd = new Random();

    // ---------- armonía ----------
    private static final int[] MAJ9 = {4, 7, 11, 14}, M9 = {3, 7, 10, 14}, SIX9 = {4, 9, 14, 19}, SUS = {5, 10, 14, 19},
            M11 = {3, 7, 10, 17}, DOM13 = {4, 10, 14, 21};
    private static final int[][] TYPES = {MAJ9, M9, SIX9, SUS, M11, DOM13};
    private static final int C = 0, D = 2, E = 4, F = 5, G = 7, A = 9, BB = 10, EB = 3, AB = 8, B = 11;
    /** {tónica para la melodía (menor), compases {raíz, tipo}} */
    private static final Object[][] LOOPS = {
            {6, new int[][]{{6, 4}, {D, 0}, {6, 4}, {D, 0}}},
            {EB, new int[][]{{EB, 1}, {AB, 5}, {EB, 1}, {AB, 5}}},
            {C, new int[][]{{C, 1}, {F, 1}, {AB, 0}, {G, 3}}},
            {A, new int[][]{{A, 4}, {D, 1}, {F, 0}, {E, 3}}},
            {B, new int[][]{{B, 1}, {G, 0}, {E, 1}, {6, 3}}},
    };
    private static final int[] MINPENTA = {0, 3, 5, 7, 10};

    private int loop, loopRep = 0, bar = 0, step = 0;
    private boolean drums = true;
    private long pos = 0, nextStepAt = 0;
    private final double stepLen;   // semicorchea en muestras
    private int lastMel = 70;

    // ---------- tabla de seno ----------
    private static final int TS = 4096;
    private static final float[] SIN = new float[TS + 1];
    static { for (int i = 0; i <= TS; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / TS); }
    private static float ts(double ph) {
        ph -= Math.floor(ph);
        double x = ph * TS; int i = (int) x; float f = (float) (x - i);
        return SIN[i] + (SIN[i + 1] - SIN[i]) * f;
    }

    // ---------- Rhodes ----------
    private static final int EV = 16;
    private final double[] eF = new double[EV], eP = new double[EV];
    private final float[] eEnv = new float[EV], eDec = new float[EV], eIdx = new float[EV], eTine = new float[EV],
            eVel = new float[EV], eRel = new float[EV], eAtk = new float[EV];
    private final long[] eOff = new long[EV], eStart = new long[EV];
    private final boolean[] eOn = new boolean[EV];
    private double tremPh = 0;

    // ---------- piano de cola ----------
    private static final int PV = 10, PARTS = 6;
    private static final float[] PAMP = {1f, 0.5f, 0.3f, 0.16f, 0.09f, 0.05f};
    private final double[] pF = new double[PV], pP = new double[PV], pP2 = new double[PV];
    private final float[][] pEnv = new float[PV][PARTS], pDec = new float[PV][PARTS];
    private final float[] pSlow = new float[PV], pSlowD = new float[PV], pVel = new float[PV], pRel = new float[PV],
            pAtk = new float[PV], pPan = new float[PV];
    private final long[] pOff = new long[PV], pStart = new long[PV];
    private final boolean[] pOn = new boolean[PV];

    // ---------- colchón ----------
    private final double[][] padF = new double[2][12], padP = new double[2][12];
    private final float[] padA = {0, 0};
    private int padCur = 0;

    // ---------- bajo ----------
    private double bF = 0, bP = 0;
    private float bEnv = 0, bRel = 1, bAtk = 1;
    private long bOff = 0;

    // ---------- batería ----------
    private float kEnv = 0, kVel = 0, snEnv = 0, snVel = 0, hEnv = 0, hVel = 0;
    private double kPh = 0, kT = 0, snPh = 0;
    private float lp1 = 0, lp2 = 0, lp3 = 0;

    // ---------- olas ----------
    private float wl = 0, wl2 = 0;
    private double waveP = 0;

    // ---------- eco del piano (ping-pong) ----------
    private final float[] dl, dr;
    private int di = 0;

    // ---------- eventos ----------
    private static final class Ev { long t; int kind, midi; float vel; double dur; }
    private final List<Ev> evs = new ArrayList<>();

    // ---------- reverb ----------
    private final Comb[] cl, cr;
    private final AllPass[] al, ar;

    public SoulGenerator(int sampleRate) {
        sr = sampleRate;
        double bpm = 82 + rnd.nextInt(6);
        stepLen = sr * 60.0 / bpm / 4.0;
        int dlen = (int) (stepLen * 3);   // corchea con puntillo
        dl = new float[dlen];
        dr = new float[dlen];
        int[] ct = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        int[] at = {556, 441, 341, 225};
        double k = sr / 44100.0;
        cl = new Comb[8]; cr = new Comb[8];
        for (int i = 0; i < 8; i++) { cl[i] = new Comb((int) (ct[i] * k * 1.5)); cr[i] = new Comb((int) ((ct[i] + 23) * k * 1.5)); }
        al = new AllPass[4]; ar = new AllPass[4];
        for (int i = 0; i < 4; i++) { al[i] = new AllPass((int) (at[i] * k)); ar[i] = new AllPass((int) ((at[i] + 23) * k)); }
        loop = rnd.nextInt(LOOPS.length);
        setPad(padCur, bars()[0]);
        padA[padCur] = 0f;
    }

    private static double mtof(double m) { return 440.0 * Math.pow(2, (m - 69) / 12.0); }
    private int[][] bars() { return (int[][]) LOOPS[loop][1]; }
    private int tonic() { return (Integer) LOOPS[loop][0]; }

    private int[] voicing(int root, int type, int lo, int hi) {
        int[] iv = TYPES[type];
        int[] out = new int[iv.length];
        for (int i = 0; i < iv.length; i++) {
            int n = 48 + ((root + iv[i]) % 12);
            while (n < lo) n += 12;
            while (n > hi) n -= 12;
            out[i] = n;
        }
        java.util.Arrays.sort(out);
        return out;
    }

    private void setPad(int layer, int[] ch) {
        int[] v = voicing(ch[0], ch[1], 60, 76);
        for (int i = 0; i < 4; i++) {
            for (int d = 0; d < 3; d++) {
                padF[layer][i * 3 + d] = mtof(v[i] + (d - 1) * 0.08);
                padP[layer][i * 3 + d] = rnd.nextDouble();
            }
        }
    }

    private void add(long t, int kind, int midi, float vel, double durSec) {
        Ev e = new Ev(); e.t = t; e.kind = kind; e.midi = midi; e.vel = vel; e.dur = durSec; evs.add(e);
    }

    private final int[] melSteps = new int[16];
    private int melCount = 0;

    private void onStep(long t) {
        int[] ch = bars()[bar];
        int root = ch[0], type = ch[1];
        double s = stepLen / sr;
        long swing = (step % 2 == 1) ? (long) (stepLen * 0.12) : 0;

        if (step == 0) {
            padCur ^= 1;
            setPad(padCur, ch);
            padA[padCur] = 0f;
            planMelody();
        }
        // Rhodes: comping suave tipo soul
        boolean hit = step == 0 || (step == 6 && rnd.nextDouble() < 0.6) || (step == 10 && rnd.nextDouble() < 0.5);
        if (hit) {
            int[] v = voicing(root, type, 52, 69);
            float vel = (step == 0 ? 0.42f : 0.3f) + rnd.nextFloat() * 0.1f;
            double dur = (step == 0 ? 5.5 : 3.5) * s;
            for (int i = 0; i < v.length; i++) add(t + (long) (sr * 0.014 * i), 0, v[i], vel, dur);
        }

        // bajo cantado: raíz, quinta, séptima y nota de paso hacia el siguiente acorde
        int br = 33 + root; if (br > 43) br -= 12;
        int nextRoot = bars()[(bar + 1) % 4][0];
        int nb = 33 + nextRoot; if (nb > 43) nb -= 12;
        if (step == 0) add(t, 1, br, 0.9f, 5.5 * s);
        if (step == 6) add(t, 1, br + 7, 0.6f, 1.8 * s);
        if (step == 8) add(t, 1, br + 12, 0.55f, 1.6 * s);
        if (step == 10) add(t, 1, br + 10, 0.6f, 2.6 * s);
        if (step == 14 && rnd.nextDouble() < 0.7) add(t, 1, nb + (rnd.nextBoolean() ? -1 : 1), 0.5f, 1.6 * s);

        // groove lento: bombo, aro (cross-stick) en 2 y 4, charles con swing
        if (drums) {
            if (step == 0 || step == 9 || (step == 11 && rnd.nextDouble() < 0.3)) add(t, 2, 0, step == 0 ? 1f : 0.7f, 0);
            if (step == 4 || step == 12) add(t + (long) (sr * 0.015), 3, 0, 0.8f + rnd.nextFloat() * 0.2f, 0);
            float hv = (step % 4 == 2) ? 0.8f : (step % 2 == 1 ? 0.3f : 0.55f);
            if (step % 2 == 0 || rnd.nextDouble() < 0.4) add(t + swing, 4, 0, hv * (0.8f + 0.3f * rnd.nextFloat()), 0);
        }

        // melodía: piano de cola en compases pares, guitarra en impares; arpegio de guitarra por debajo
        boolean guitarBar = (bar % 2 == 1);
        for (int i = 0; i < melCount; i++) {
            if (melSteps[i] == step) {
                int next = i + 1 < melCount ? melSteps[i + 1] : 16 + 2;
                int note = melNote(root, type, step % 4 == 0);
                long tt = t + swing + (long) (rnd.nextDouble() * sr * 0.008);
                if (guitarBar) {
                    add(tt, 6, note - 12 < 52 ? note : note - 12, 0.75f + rnd.nextFloat() * 0.2f, 0);
                    if (rnd.nextDouble() < 0.25) {        // adorno: nota vecina rápida
                        add(tt + (long) (stepLen * 0.5), 6, (note - 12 < 52 ? note : note - 12) - 1, 0.5f, 0);
                    }
                } else {
                    add(tt, 5, note + 5 > 84 ? note : note + 5, 0.32f + rnd.nextFloat() * 0.14f, Math.max(2, next - step) * s * 1.2);
                }
            }
        }
        if (!guitarBar && (step == 0 || step == 3 || step == 6 || step == 10 || step == 13) && rnd.nextDouble() < 0.75) {
            int[] v = voicing(root, type, 50, 67);
            int pick = v[(step / 3) % v.length];
            add(t + swing, 6, pick, 0.4f + rnd.nextFloat() * 0.15f, 0);
        }
    }

    private void planMelody() {
        melCount = 0;
        if (bar % 2 == 1 || rnd.nextDouble() < 0.35) return;
        int[] pool = {0, 3, 6, 8, 10, 12, 14};
        boolean[] used = new boolean[16];
        int n = 2 + rnd.nextInt(3);
        for (int k = 0; k < n; k++) used[pool[rnd.nextInt(pool.length)]] = true;
        for (int i = 0; i < 16; i++) if (used[i]) melSteps[melCount++] = i;
    }

    private int melNote(int root, int type, boolean strong) {
        List<Integer> cand = new ArrayList<>();
        int[] iv = TYPES[type];
        for (int n = 62; n <= 79; n++) {
            int pc = ((n - tonic()) % 12 + 12) % 12;
            boolean scale = false;
            for (int m : MINPENTA) if (m == pc) scale = true;
            boolean chord = ((n - root) % 12 + 12) % 12 == 0;
            for (int x : iv) if (((n - root - x) % 12 + 12) % 12 == 0) chord = true;
            if ((strong ? chord : scale) && Math.abs(n - lastMel) <= 5) cand.add(n);
        }
        int note = cand.isEmpty() ? lastMel : cand.get(rnd.nextInt(cand.size()));
        lastMel = note;
        return note;
    }

    private void fire(Ev e) {
        switch (e.kind) {
            case 0: rhodes(e.midi, e.vel, e.dur); break;
            case 1: bF = mtof(e.midi); bEnv = e.vel; bRel = 1; bAtk = 0; bOff = pos + (long) (e.dur * sr); break;
            case 2: kEnv = 1; kVel = e.vel; kT = 0; kPh = 0; break;
            case 3: snEnv = 1; snVel = e.vel; snPh = 0; break;
            case 4: hEnv = 1; hVel = e.vel; break;
            case 6: guitar(e.midi, e.vel); break;
            default: piano(e.midi, e.vel, e.dur);
        }
    }

    private int slot(boolean[] on, long[] start) {
        int s = -1; long old = Long.MAX_VALUE;
        for (int i = 0; i < on.length; i++) {
            if (!on[i]) return i;
            if (start[i] < old) { old = start[i]; s = i; }
        }
        return s;
    }

    private void rhodes(int midi, float vel, double dur) {
        int v = slot(eOn, eStart);
        double f = mtof(midi);
        eOn[v] = true; eF[v] = f; eP[v] = 0; eVel[v] = vel; eRel[v] = 1; eAtk[v] = 0;
        eEnv[v] = 1; eIdx[v] = 0.6f + vel; eTine[v] = 1;
        eStart[v] = pos; eOff[v] = pos + (long) (dur * sr);
        eDec[v] = (float) Math.exp(-1.0 / (sr * 3.5 * Math.pow(220.0 / f, 0.4)));
    }

    // ---------- saxo suave (monofónico, con portamento, vibrato y aire) ----------
    private double xF = 0, xTarget = 0, xP = 0, xVibT = 0;
    private float xEnv = 0, xVel = 0, xBreath = 0;
    private long xOff = 0;
    private boolean xOnNote = false;

    private static final int GV = 8;
    private final float[][] gBuf = new float[GV][];
    private final int[] gLen = new int[GV], gIdx = new int[GV];
    private final long[] gAge = new long[GV];
    private final float[] gDamp = new float[GV], gLp = new float[GV], gPanL = new float[GV];
    private final boolean[] gOn = new boolean[GV];
    private int gNext = 0;
    private float gBody = 0, gBodyR = 0, gR2 = 0;

    private void guitar(int midi, float vel) {
        int g = gNext; gNext = (gNext + 1) % GV;
        double f = mtof(midi);
        int len = (int) Math.max(4, Math.round(sr / f - 0.5));
        if (gBuf[g] == null || gBuf[g].length < len) gBuf[g] = new float[Math.max(len, sr / 60)];
        float lp = 0;
        float bright = 0.35f + vel * 0.5f;                // pulsación con la yema: suave
        for (int i = 0; i < len; i++) {
            lp += bright * ((rnd.nextFloat() * 2 - 1) - lp);
            gBuf[g][i] = lp * vel * 0.9f;
        }
        gLen[g] = len; gIdx[g] = 0; gAge[g] = 0; gLp[g] = 0;
        gDamp[g] = (float) (0.9985 - 0.0006 * Math.max(0, (midi - 60) / 12.0));
        gPanL[g] = 0.35f + rnd.nextFloat() * 0.15f;
        gOn[g] = true;
    }

    private void sax(int midi, float vel, double dur) {
        xTarget = mtof(midi);
        if (xF <= 0 || xEnv < 0.01f) xF = xTarget;
        xVel = vel;
        xOff = pos + (long) (dur * sr);
        xOnNote = true;
        xVibT = 0;
        xBreath = 1f;
    }

    private void piano(int midi, float vel, double dur) {
        int v = slot(pOn, pStart);
        double f = mtof(midi);
        pOn[v] = true; pF[v] = f; pP[v] = 0; pP2[v] = 0.37; pVel[v] = vel; pRel[v] = 1; pAtk[v] = 0;
        pStart[v] = pos; pOff[v] = pos + (long) (dur * sr);
        pPan[v] = (float) Math.max(0.25, Math.min(0.75, 0.5 + (midi - 74) / 40.0));
        double decT = 1.3 * Math.pow(220.0 / f, 0.5);
        for (int k = 0; k < PARTS; k++) {
            pEnv[v][k] = k < 2 ? 1f : 0.4f + vel;
            pDec[v][k] = (float) Math.exp(-1.0 / (sr * decT / Math.pow(k + 1, 0.9)));
        }
        pSlow[v] = 1f;
        pSlowD[v] = (float) Math.exp(-1.0 / (sr * 6.0 * Math.pow(220.0 / f, 0.5)));
    }

    @Override
    public void render(float[] buf, int frames) {
        final float rel = (float) Math.exp(-1.0 / (0.25 * sr));
        final float atk = (float) (1.0 / (0.003 * sr));
        final float bDec = (float) Math.exp(-1.0 / (1.6 * sr));
        final float bRelC = (float) Math.exp(-1.0 / (0.07 * sr));
        final float bAtkS = (float) (1.0 / (0.008 * sr));
        final float kDec = (float) Math.exp(-1.0 / (0.28 * sr));
        final float snDec = (float) Math.exp(-1.0 / (0.05 * sr));
        final float hDec = (float) Math.exp(-1.0 / (0.03 * sr));
        final float padStep = (float) (1.0 / (1.8 * sr));
        final double dt = 1.0 / sr;

        for (int fr = 0; fr < frames; fr++) {
            if (pos >= nextStepAt) {
                onStep(pos);
                nextStepAt += (long) stepLen;
                if (++step == 16) {
                    step = 0;
                    if (++bar == 4) {
                        bar = 0;
                        loopRep++;
                        if (loopRep >= 2 + rnd.nextInt(3)) {
                            loopRep = 0;
                            loop = rnd.nextInt(LOOPS.length);
                            drums = rnd.nextDouble() > 0.2;   // a veces un tramo sin batería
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

            // colchón
            padA[padCur] = Math.min(1f, padA[padCur] + padStep);
            padA[padCur ^ 1] = Math.max(0f, padA[padCur ^ 1] - padStep * 0.7f);
            float pad = 0, padR = 0;
            for (int l = 0; l < 2; l++) {
                float a = padA[l];
                if (a <= 0) continue;
                a = a * a * (3 - 2 * a);
                for (int i = 0; i < 12; i++) {
                    padP[l][i] += padF[l][i] * dt;
                    float o = ts(padP[l][i]) + 0.15f * ts(padP[l][i] * 2) + 0.05f * ts(padP[l][i] * 3);
                    if (i % 3 == 0) pad += o * a; else if (i % 3 == 2) padR += o * a; else { pad += o * a * 0.5f; padR += o * a * 0.5f; }
                }
            }
            L += pad * 0.011f; R += padR * 0.011f;

            // Rhodes con trémolo estéreo
            tremPh += 3.2 * dt;
            float trem = ts(tremPh) * 0.3f;
            float ep = 0;
            for (int v = 0; v < EV; v++) {
                if (!eOn[v]) continue;
                if (eAtk[v] < 1) eAtk[v] = Math.min(1, eAtk[v] + atk);
                if (pos >= eOff[v]) eRel[v] *= rel;
                eEnv[v] *= eDec[v];
                eIdx[v] *= 0.99993f;
                eTine[v] *= 0.9993f;
                eP[v] += eF[v] * dt;
                float o = ts(eP[v] + eIdx[v] * 0.16f * ts(eP[v])) + 0.07f * eTine[v] * ts(eP[v] * 14);
                float a = o * eEnv[v] * eRel[v] * eAtk[v] * eVel[v];
                if (eRel[v] < 0.0005f || eEnv[v] < 0.0005f) { eOn[v] = false; continue; }
                ep += a;
            }
            L += ep * 0.075f * (1 + trem); R += ep * 0.075f * (1 - trem);

            // piano de cola (va también al eco)
            float pl = 0, pr = 0;
            for (int v = 0; v < PV; v++) {
                if (!pOn[v]) continue;
                if (pAtk[v] < 1) pAtk[v] = Math.min(1, pAtk[v] + atk);
                if (pos >= pOff[v]) pRel[v] *= rel;
                pP[v] += pF[v] * dt;
                pP2[v] += pF[v] * 1.0007 * dt;
                pSlow[v] *= pSlowD[v];
                float s = 0;
                for (int k = 0; k < PARTS; k++) {
                    pEnv[v][k] *= pDec[v][k];
                    double st = (k + 1) * (1 + 0.00035 * (k + 1) * (k + 1));
                    float e = 0.55f * pEnv[v][k] + 0.45f * pSlow[v] * (k < 3 ? 1f : 0.3f);
                    float o = ts(pP[v] * st);
                    if (k < 3) o = 0.5f * (o + ts(pP2[v] * st));
                    s += PAMP[k] * e * o;
                }
                float a = s * pAtk[v] * pRel[v] * pVel[v] * 0.11f;
                if (pRel[v] < 0.0005f || pSlow[v] < 0.0005f) { pOn[v] = false; continue; }
                pl += a * (1 - pPan[v]); pr += a * pPan[v];
            }
            // guitarra española (cuerdas pulsadas, Karplus-Strong)
            float gsum = 0;
            for (int g = 0; g < GV; g++) {
                if (!gOn[g]) continue;
                float[] gb = gBuf[g];
                int i0 = gIdx[g], i1 = i0 + 1 >= gLen[g] ? 0 : i0 + 1;
                float o = gb[i0];
                float nv = (gb[i0] + gb[i1]) * 0.5f * gDamp[g];
                gLp[g] += 0.55f * (nv - gLp[g]);          // cuerda de nailon: más cálida
                gb[i0] = gLp[g];
                gIdx[g] = i1;
                gAge[g]++;
                if (gAge[g] > sr * 5) { gOn[g] = false; continue; }
                gsum += o * gPanL[g];
                gR2 += o * (1 - gPanL[g]);
            }
            gBody += 0.25f * (gsum - gBody);              // caja de resonancia
            gBodyR += 0.25f * (gR2 - gBodyR);
            pl += gBody * 0.5f; pr += gBodyR * 0.5f;
            gR2 = 0;
            float edl = dl[di], edr = dr[di];
            dl[di] = pl + edr * 0.38f;        // ping-pong
            dr[di] = pr + edl * 0.38f;
            if (++di >= dl.length) di = 0;
            L += pl + edl * 0.3f; R += pr + edr * 0.3f;

            // bajo profundo
            if (bEnv > 0.0003f) {
                if (bAtk < 1) bAtk = Math.min(1, bAtk + bAtkS);
                if (pos >= bOff) bRel *= bRelC;
                bEnv *= bDec;
                bP += bF * dt;
                float b = (ts(bP) + 0.18f * ts(bP * 2) + 0.05f * ts(bP * 3)) * bEnv * bRel * bAtk * 0.1f;
                L += b; R += b;
            }

            // ruido base para batería y olas
            float white = rnd.nextFloat() * 2 - 1;
            lp1 += 0.5f * (white - lp1);
            float hiss = white - lp1;

            // bombo suave
            if (kEnv > 0.0005f) {
                kT += dt;
                kEnv *= kDec;
                double f = 48 + 70 * Math.exp(-kT * 28);
                kPh += f * dt;
                float k = ts(kPh) * kEnv * kVel * 0.16f;
                L += k; R += k;
            }
            // caja con escobilla
            if (snEnv > 0.0005f) {
                snEnv *= snDec;
                snPh += 520 * dt;
                lp2 += 0.25f * (white - lp2);
                float sn = ((lp2 - lp3) * 0.35f + ts(snPh) * 0.8f * snEnv * snEnv) * snEnv * snVel * 0.06f;
                lp3 += 0.03f * (lp2 - lp3);
                L += sn * 0.9f; R += sn * 1.1f;
            }
            // charles
            if (hEnv > 0.0005f) {
                hEnv *= hDec;
                float h = hiss * hEnv * hVel * 0.022f;
                L += h * 1.15f; R += h * 0.85f;
            }

            // olas
            wl += 0.12f * (white - wl);
            wl2 += 0.006f * (wl - wl2);
            waveP += 0.06 * dt;
            float sw = (float) Math.pow(0.5 + 0.5 * Math.sin(2 * Math.PI * waveP), 2.5);
            float wv = (wl - wl2) * sw * 0.02f;
            L += wv; R += wv * 0.9f;

            // reverb
            float in = (L + R) * 0.5f * 0.32f;
            float rl = 0, rr = 0;
            for (int i = 0; i < 8; i++) { rl += cl[i].p(in); rr += cr[i].p(in); }
            for (int i = 0; i < 4; i++) { rl = al[i].p(rl); rr = ar[i].p(rr); }
            float oL = L * 0.85f + rl * 0.45f;
            float oR = R * 0.85f + rr * 0.45f;
            buf[2 * fr] = oL / (1 + Math.abs(oL) * 0.6f);
            buf[2 * fr + 1] = oR / (1 + Math.abs(oR) * 0.6f);
            pos++;
        }
    }

    private static final class Comb {
        final float[] b; int i = 0; float st = 0;
        Comb(int n) { b = new float[Math.max(1, n)]; }
        float p(float in) {
            float o = b[i];
            st = o * 0.45f + st * 0.55f;
            b[i] = in + st * 0.84f;
            if (++i >= b.length) i = 0;
            return o;
        }
    }

    private static final class AllPass {
        final float[] b; int i = 0;
        AllPass(int n) { b = new float[Math.max(1, n)]; }
        float p(float in) {
            float bo = b[i];
            float o = -in + bo;
            b[i] = in + bo * 0.5f;
            if (++i >= b.length) i = 0;
            return o;
        }
    }
}
