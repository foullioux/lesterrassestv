package com.lesterrassessuites.musica;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Reproduce en tiempo real lo que compone SpaGenerator. */
public final class SpaPlayer {
    private static final int SR = 44100;
    private static final int BLOCK = 1024;
    private AudioTrack track;
    private Thread thread;
    private volatile boolean run = false, skip = false;
    private volatile float gain = 0f;
    private final int style;

    public SpaPlayer(int style) { this.style = style; }

    /** Siguiente pista, con una bajada corta para que no haya cortes. */
    public void next() { skip = true; }

    public void setGain(float g) { gain = g; }

    public void start() {
        if (run) return;
        int min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min, SR * 2 * 4 / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        run = true;
        thread = new Thread(this::loop, "spa");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    private Generator create() {
        return style == 5 ? new PistaGenerator(SR) : style == 4 ? new PiscinaGenerator(SR) : style == 1 ? new BossaGenerator(SR) : style == 2 ? new SpaGenerator(SR) : style == 3 ? new SoulGenerator(SR) : new ChillGenerator(SR);
    }

    private void loop() {
        Generator gen = create();
        int dip = 0;
        float[] buf = new float[BLOCK * 2];
        float g = 0f;
        while (run) {
            gen.render(buf, BLOCK);
            if (skip) { skip = false; dip = 14; }
            if (dip > 0 && --dip == 0) {
                if (gen instanceof PiscinaGenerator) ((PiscinaGenerator) gen).siguiente();
                else if (gen instanceof PistaGenerator) ((PistaGenerator) gen).siguiente();
                else gen = create();
            }
            float target = dip > 0 ? 0f : gain;
            for (int i = 0; i < BLOCK; i++) {
                g += (target - g) * 0.0005f;
                buf[2 * i] *= g;
                buf[2 * i + 1] *= g;
            }
            try {
                track.write(buf, 0, buf.length, AudioTrack.WRITE_BLOCKING);
            } catch (Exception e) {
                return;
            }
        }
        gen.render(buf, BLOCK);                         // último bloque en fundido, para no dar un chasquido
        for (int i = 0; i < BLOCK; i++) {
            float k = g * (1f - i / (float) BLOCK);
            buf[2 * i] *= k;
            buf[2 * i + 1] *= k;
        }
        try { track.write(buf, 0, buf.length, AudioTrack.WRITE_BLOCKING); } catch (Exception ignored) { }
    }

    public void stop() {
        run = false;
        if (thread != null) {
            try { thread.join(1500); } catch (InterruptedException ignored) {}
            thread = null;
        }
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) {}
            track.release();
            track = null;
        }
    }
}
