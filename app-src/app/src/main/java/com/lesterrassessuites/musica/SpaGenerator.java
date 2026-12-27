package com.lesterrassessuites.musica;

import java.util.Random;

/**
 * Generador de música ambiente tipo spa, sin dependencias de Android.
 * Colchón armónico lento + notas sueltas de piano eléctrico tipo campana + murmullo de olas,
 * todo con reverberación. Nunca se repite y no tiene derechos de autor.
 */
public final class SpaGenerator implements Generator {
    private final int sr;
    private final Random rnd = new Random();

    // Progresión lenta (MIDI). Cada acorde dura CHORD_SEC segundos.
    private static final int[][] CHORDS = {
            {50, 57, 61, 64, 66},   // Dmaj9
            {47, 54, 61, 62, 66},   // Bm(add9)
            {43, 50, 57, 61, 66},   // Gmaj7#11
            {45, 52, 59, 61, 64},   // Asus/add9
            {50, 57, 62, 64, 69},   // D(add9)
            {42, 49, 57, 61, 64},   // F#m7
            {43, 50, 59, 62, 66},   // Gmaj7
            {45, 52, 57, 59, 64},   // A(add9)
    };
    private static final int[] MELODY = {62, 64, 66, 69, 71, 73, 74, 76, 78, 81}; // D mayor pentatónica + 7ª
    private static final double CHORD_SEC = 22.0;

    private long n = 0;                // muestras generadas
    private int chordIdx = 0;
    private double chordT = 0;         // segundos dentro del acorde

    // Colchón: dos capas (acorde actual y anterior) para fundir.
    private final double[][] padPh = new double[2][15];
    private final double[][] padFr = new double[2][15];
    private final double[] padAmp = {0, 0};
    private int padCur = 0;

    // Campanas.
    private static final int MAXV = 10;
    private final double[] vFreq = new double[MAXV], vPh = new double[MAXV], vMod = new double[MAXV];
    private final double[] vAge = new double[MAXV], vVel = new double[MAXV], vPan = new double[MAXV], vDec = new double[MAXV];
    private final boolean[] vOn = new boolean[MAXV];
    private double nextNote = 2.0;
    private int phraseLeft = 0;

    // Olas.
    private double noiseL = 0, noiseL2 = 0, wavePh = 0;

    // Reverb tipo Freeverb.
    private final Comb[] combL, combR;
    private final AllPass[] apL, apR;

    public SpaGenerator(int sampleRate) {
        sr = sampleRate;
        int[] ct = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        int[] at = {556, 441, 341, 225};
        double k = sr / 44100.0;
        combL = new Comb[ct.length];
        combR = new Comb[ct.length];
        for (int i = 0; i < ct.length; i++) {
            combL[i] = new Comb((int) (ct[i] * k * 1.6));
            combR[i] = new Comb((int) ((ct[i] + 23) * k * 1.6));
        }
        apL = new AllPass[at.length];
        apR = new AllPass[at.length];
        for (int i = 0; i < at.length; i++) {
            apL[i] = new AllPass((int) (at[i] * k));
            apR[i] = new AllPass((int) ((at[i] + 23) * k));
        }
        chordIdx = rnd.nextInt(CHORDS.length);
        loadPad(padCur, CHORDS[chordIdx]);
    }

    private static double mtof(double m) { return 440.0 * Math.pow(2, (m - 69) / 12.0); }

    private void loadPad(int layer, int[] chord) {
        for (int i = 0; i < chord.length; i++) {
            for (int d = 0; d < 3; d++) {
                double det = (d - 1) * 0.06; // ligera desafinación en semitonos
                padFr[layer][i * 3 + d] = mtof(chord[i] + det);
                padPh[layer][i * 3 + d] = rnd.nextDouble() * Math.PI * 2;
            }
        }
    }

    private void trigger(int midi, double vel) {
        int slot = -1;
        double oldest = -1;
        for (int i = 0; i < MAXV; i++) {
            if (!vOn[i]) { slot = i; break; }
            if (vAge[i] > oldest) { oldest = vAge[i]; slot = i; }
        }
        vOn[slot] = true;
        vFreq[slot] = mtof(midi);
        vPh[slot] = 0;
        vMod[slot] = 0;
        vAge[slot] = 0;
        vVel[slot] = vel;
        vPan[slot] = 0.25 + rnd.nextDouble() * 0.5;
        vDec[slot] = 2.5 + rnd.nextDouble() * 2.5;
    }

    private void scheduleNotes(double dt) {
        nextNote -= dt;
        if (nextNote > 0) return;
        int[] ch = CHORDS[chordIdx];
        int note;
        if (rnd.nextDouble() < 0.55) {
            note = MELODY[rnd.nextInt(MELODY.length)];
        } else {
            note = ch[1 + rnd.nextInt(ch.length - 1)] + 12;
        }
        trigger(note, 0.35 + rnd.nextDouble() * 0.35);
        if (phraseLeft > 0) {
            phraseLeft--;
            nextNote = 0.35 + rnd.nextDouble() * 0.5;
        } else {
            if (rnd.nextDouble() < 0.25) phraseLeft = 1 + rnd.nextInt(3);
            nextNote = 2.5 + rnd.nextDouble() * 4.5;
        }
    }

    /** Rellena buf (estéreo intercalado) con frames muestras. Valores en [-1,1]. */
    public void render(float[] buf, int frames) {
        double dt = 1.0 / sr;
        double twoPi = Math.PI * 2;
        for (int f = 0; f < frames; f++) {
            // --- cambio de acorde ---
            chordT += dt;
            if (chordT >= CHORD_SEC) {
                chordT = 0;
                chordIdx = (chordIdx + 1 + (rnd.nextDouble() < 0.2 ? 1 : 0)) % CHORDS.length;
                padCur ^= 1;
                loadPad(padCur, CHORDS[chordIdx]);
                padAmp[padCur] = 0;
            }
            if ((f & 63) == 0) scheduleNotes(dt * 64);

            // fundido entre capas de colchón (~7 s)
            double fadeStep = dt / 7.0;
            padAmp[padCur] = Math.min(1, padAmp[padCur] + fadeStep);
            padAmp[padCur ^ 1] = Math.max(0, padAmp[padCur ^ 1] - fadeStep * 0.8);

            // --- colchón ---
            double padL = 0, padR = 0;
            for (int layer = 0; layer < 2; layer++) {
                double a = padAmp[layer];
                if (a <= 0) continue;
                a = a * a * (3 - 2 * a); // curva suave
                for (int i = 0; i < 15; i++) {
                    padPh[layer][i] += twoPi * padFr[layer][i] * dt;
                    if (padPh[layer][i] > twoPi) padPh[layer][i] -= twoPi;
                    double s = Math.sin(padPh[layer][i]) + 0.12 * Math.sin(2 * padPh[layer][i]);
                    double w = (i % 3 == 0) ? 0.55 : (i % 3 == 1 ? 0.45 : 0.35);
                    double lowBoost = i < 3 ? 1.3 : 1.0;
                    double v = s * a * w * lowBoost;
                    if (i % 3 == 0) padL += v; else if (i % 3 == 2) padR += v; else { padL += v * 0.5; padR += v * 0.5; }
                }
            }
            // respiración lenta del colchón
            double breath = 0.8 + 0.2 * Math.sin(twoPi * 0.035 * n * dt);
            padL *= 0.032 * breath;
            padR *= 0.032 * breath;

            // --- campanas (FM suave) ---
            double belL = 0, belR = 0;
            for (int v = 0; v < MAXV; v++) {
                if (!vOn[v]) continue;
                vAge[v] += dt;
                double t = vAge[v];
                double env = (t < 0.012 ? t / 0.012 : Math.exp(-(t - 0.012) / vDec[v] * 2.2));
                if (env < 0.0005 && t > 0.1) { vOn[v] = false; continue; }
                double idx = 0.25 + 1.6 * Math.exp(-t * 3.0);
                vMod[v] += twoPi * vFreq[v] * dt;
                vPh[v] += twoPi * vFreq[v] * dt;
                double s = Math.sin(vPh[v] + idx * Math.sin(vMod[v]))
                        + 0.18 * Math.sin(2 * vPh[v]) * Math.exp(-t * 1.5);
                s *= env * vVel[v] * 0.16;
                belL += s * (1 - vPan[v]);
                belR += s * vPan[v];
            }

            // --- olas suaves (ruido filtrado con oleaje lento) ---
            double white = rnd.nextDouble() * 2 - 1;
            noiseL += 0.12 * (white - noiseL);      // paso bajo ~900 Hz
            noiseL2 += 0.006 * (noiseL - noiseL2);  // para quitar el retumbe grave
            wavePh += twoPi * 0.07 * dt;
            double swell = Math.pow(0.5 + 0.5 * Math.sin(wavePh), 2.5);
            double waves = (noiseL - noiseL2) * swell * 0.09;

            double dryL = padL + belL + waves;
            double dryR = padR + belR + waves * 0.9;

            // --- reverb ---
            double in = (dryL + dryR) * 0.5 * 0.35;
            double wl = 0, wr = 0;
            for (int i = 0; i < combL.length; i++) { wl += combL[i].process(in); wr += combR[i].process(in); }
            for (int i = 0; i < apL.length; i++) { wl = apL[i].process(wl); wr = apR[i].process(wr); }

            double outL = dryL * 0.75 + wl * 0.55;
            double outR = dryR * 0.75 + wr * 0.55;
            buf[2 * f] = (float) soft(outL);
            buf[2 * f + 1] = (float) soft(outR);
            n++;
        }
    }

    private static double soft(double x) {
        return x / (1 + Math.abs(x) * 0.6);
    }

    private static final class Comb {
        final float[] b; int i = 0; float store = 0;
        Comb(int len) { b = new float[Math.max(1, len)]; }
        double process(double in) {
            float out = b[i];
            store = out * 0.6f + store * 0.4f;          // amortiguación de agudos
            b[i] = (float) (in + store * 0.86);         // tamaño de sala
            if (++i >= b.length) i = 0;
            return out;
        }
    }

    private static final class AllPass {
        final float[] b; int i = 0;
        AllPass(int len) { b = new float[Math.max(1, len)]; }
        double process(double in) {
            float bo = b[i];
            double out = -in + bo;
            b[i] = (float) (in + bo * 0.5);
            if (++i >= b.length) i = 0;
            return out;
        }
    }
}
