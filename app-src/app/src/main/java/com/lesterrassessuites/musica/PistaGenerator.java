package com.lesterrassessuites.musica;

/**
 * La pista de 4 horas con el susurro: siempre la misma pieza, nota por nota.
 * Al terminar vuelve a empezar. Sin dependencias de Android.
 */
public final class PistaGenerator implements Generator {
    /** Semilla del archivo «Piscina variada 4 horas». No cambiar: cambiaría la pieza. */
    private static final long SEMILLA = 2027;
    private static final int SEGUNDOS = 4 * 60 * 60;

    private final int sr;
    private final long total;
    private long pos = 0;
    private PiscinaGenerator g;

    public PistaGenerator(int sampleRate) {
        sr = sampleRate;
        total = (long) SEGUNDOS * sr;
        g = new PiscinaGenerator(sr, SEMILLA);
    }

    public void siguiente() { g.siguiente(); }

    @Override
    public void render(float[] buf, int frames) {
        if (pos >= total) {
            g = new PiscinaGenerator(sr, SEMILLA);
            pos = 0;
        }
        g.render(buf, frames);
        for (int i = 0; i < frames; i++, pos++) {
            float k = Math.min(1f, Math.min(pos / (2f * sr), Math.max(0, total - pos) / (6f * sr)));
            buf[2 * i] *= k;
            buf[2 * i + 1] *= k;
        }
    }
}
