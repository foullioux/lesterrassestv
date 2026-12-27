package com.lesterrassessuites.musica;

/** Algo que compone audio estéreo intercalado en [-1,1]. */
public interface Generator {
    void render(float[] buf, int frames);
}
