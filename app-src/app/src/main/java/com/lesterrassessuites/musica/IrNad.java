package com.lesterrassessuites.musica;

import android.content.Context;
import android.hardware.ConsumerIrManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Mando infrarrojo para el NAD a través del emisor IR del Redmi.
 * NAD usa NEC extendido, dirección 0x87 / 0x7C.
 * Órdenes discretas (no alternan): encender 0x25, apagar 0xC8.
 */
public final class IrNad {
    public static final int ON = 0x25;
    public static final int OFF = 0xC8;
    private static final int ADDR = 0x87, SUB = 0x7C;

    private IrNad() {}

    public static boolean available(Context c) {
        ConsumerIrManager ir = (ConsumerIrManager) c.getSystemService(Context.CONSUMER_IR_SERVICE);
        return ir != null && ir.hasIrEmitter();
    }

    /** Envía la orden 3 veces, separadas, para asegurar que llega. */
    public static boolean send(Context c, int cmd) {
        ConsumerIrManager ir = (ConsumerIrManager) c.getSystemService(Context.CONSUMER_IR_SERVICE);
        if (ir == null || !ir.hasIrEmitter()) return false;
        int[] pattern = nec(cmd);
        try {
            for (int i = 0; i < 3; i++) {
                ir.transmit(38000, pattern);
                Thread.sleep(120);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Envía en un hilo aparte para no bloquear la pantalla ni el reproductor. */
    public static void sendAsync(Context c, int cmd) {
        Context app = c.getApplicationContext();
        new Thread(() -> send(app, cmd), "ir").start();
    }

    private static int[] nec(int cmd) {
        List<Integer> p = new ArrayList<>();
        p.add(9000);
        p.add(4500);
        int[] bytes = {ADDR, SUB, cmd & 0xFF, (~cmd) & 0xFF};
        for (int b : bytes) {
            for (int bit = 0; bit < 8; bit++) {
                p.add(562);
                p.add(((b >> bit) & 1) == 1 ? 1687 : 562);
            }
        }
        p.add(562);
        int[] out = new int[p.size()];
        for (int i = 0; i < out.length; i++) out[i] = p.get(i);
        return out;
    }
}
