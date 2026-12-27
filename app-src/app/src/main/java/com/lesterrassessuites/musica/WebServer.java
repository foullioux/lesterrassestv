package com.lesterrassessuites.musica;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Pequeño servidor web para manejar la música desde otro dispositivo de la misma WiFi.
 * Todo exige el PIN salvo la página de entrada. Sin dependencias de Android.
 */
public final class WebServer {
    /** Lo que el servidor puede pedirle a la app. */
    public interface Control {
        String pin();
        String token();
        byte[] page() throws IOException;
        String state();
        void style(int s);
        void stop();
        void next();
        void volume(int v);
        void nad(boolean on);
        void playFile(String name);
        void playUrl(String url);
    }

    public static final long MAX_FILE = 300L * 1024 * 1024;
    private static final long KEEP_FREE = 500L * 1024 * 1024;

    private final Control ctl;
    private final File dir;
    private final int port;
    private volatile ServerSocket ss;
    private ThreadPoolExecutor pool;
    private int fails = 0;
    private long lockedUntil = 0;

    public WebServer(int port, File dir, Control ctl) { this.port = port; this.dir = dir; this.ctl = ctl; }

    public synchronized void start() throws IOException {
        if (ss != null) return;
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.getName().endsWith(".parte")) f.delete();
        ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(port), 16);
        ss = s;
        pool = new ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16));
        pool.allowCoreThreadTimeOut(true);
        Thread t = new Thread(() -> accept(s), "web");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void stop() {
        ServerSocket s = ss;
        ss = null;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        if (pool != null) pool.shutdownNow();
    }

    private void accept(ServerSocket s) {
        while (!s.isClosed()) {
            Socket c = null;
            try {
                c = s.accept();
                c.setSoTimeout(20_000);
                final Socket k = c;
                pool.execute(() -> serve(k));
            } catch (Exception e) {
                if (c != null) try { c.close(); } catch (IOException ignored) { }
                if (!s.isClosed()) try { Thread.sleep(50); } catch (InterruptedException ignored) { }
            }
        }
    }

    private static final class Req {
        String method, path;
        final Map<String, String> q = new HashMap<>(), h = new HashMap<>();
        long len = 0;
        InputStream in;
    }

    private void serve(Socket c) {
        try (Socket k = c) {
            Req r = new Req();
            r.in = new BufferedInputStream(k.getInputStream(), 65536);
            OutputStream out = k.getOutputStream();
            try {
                if (!parse(r)) { send(out, 400, "text/plain", "Petición no válida"); return; }
                handle(r, out);
            } catch (Fail f) {
                send(out, f.code, "text/plain", f.getMessage());
                drain(r.in);
            }
        } catch (Exception ignored) {
        }
    }

    /** Vacía un poco lo que quede por llegar para que el navegador reciba la respuesta de error. */
    private static void drain(InputStream in) {
        try {
            byte[] b = new byte[65536];
            long end = System.currentTimeMillis() + 2000;
            while (System.currentTimeMillis() < end && in.read(b) > 0) { }
        } catch (IOException ignored) {
        }
    }

    private static final class Fail extends RuntimeException {
        final int code;
        Fail(int code, String m) { super(m); this.code = code; }
    }

    private static boolean parse(Req r) throws IOException {
        StringBuilder sb = new StringBuilder();
        int ch;
        while ((ch = r.in.read()) >= 0) {
            sb.append((char) ch);
            if (sb.length() > 16384) return false;
            int n = sb.length();
            if (ch == '\n' && n >= 4 && sb.charAt(n - 3) == '\n') break;
        }
        String[] lines = sb.toString().split("\r\n");
        String[] f = lines[0].split(" ");
        if (f.length < 2 || !f[1].startsWith("/")) return false;
        r.method = f[0];
        int i = f[1].indexOf('?');
        r.path = i < 0 ? f[1] : f[1].substring(0, i);
        if (i >= 0) for (String kv : f[1].substring(i + 1).split("&")) {
            int e = kv.indexOf('=');
            if (e > 0) try {
                r.q.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            } catch (IllegalArgumentException x) { return false; }
        }
        for (int l = 1; l < lines.length; l++) {
            int e = lines[l].indexOf(':');
            if (e > 0) r.h.put(lines[l].substring(0, e).trim().toLowerCase(Locale.ROOT), lines[l].substring(e + 1).trim());
        }
        try { r.len = Long.parseLong(r.h.getOrDefault("content-length", "0")); } catch (NumberFormatException e) { return false; }
        return r.len >= 0;
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private boolean logged(Req r) {
        for (String p : r.h.getOrDefault("cookie", "").split(";")) {
            p = p.trim();
            if (p.startsWith("musica=") && same(p.substring(7), ctl.token())) return true;
        }
        return false;
    }

    /** Cinco PIN fallidos seguidos bloquean la entrada durante un minuto. */
    private synchronized void login(String pin) {
        long now = System.nanoTime() / 1_000_000;
        if (lockedUntil != 0 && now < lockedUntil) throw new Fail(429, "Demasiados intentos. Espera un minuto.");
        if (same(pin, ctl.pin())) { fails = 0; lockedUntil = 0; return; }
        if (++fails >= 5) { fails = 0; lockedUntil = now + 60_000; }
        throw new Fail(403, "PIN incorrecto");
    }

    private void handle(Req r, OutputStream out) throws IOException {
        if (r.method.equals("GET") && r.path.equals("/")) { sendBytes(out, 200, "text/html", ctl.page(), null); return; }
        if (!r.path.startsWith("/api/")) throw new Fail(404, "No existe");
        boolean post = r.method.equals("POST");
        // Las órdenes solo se aceptan desde la propia página, no desde otra web abierta en el navegador.
        if (post && !"1".equals(r.h.get("x-musica"))) throw new Fail(403, "Origen no permitido");
        if (post && r.path.equals("/api/login")) {
            login(body(r, 64));
            sendBytes(out, 200, "text/plain", "ok".getBytes(StandardCharsets.UTF_8),
                    "Set-Cookie: musica=" + ctl.token() + "; Path=/; Max-Age=31536000; HttpOnly; SameSite=Strict\r\n");
            return;
        }
        if (!logged(r)) throw new Fail(401, "Falta el PIN");
        if (r.path.equals("/api/state")) { send(out, 200, "application/json", state()); return; }
        if (!post) throw new Fail(405, "Método no permitido");
        switch (r.path) {
            case "/api/style": ctl.style(num(r, "s", 0, 5)); break;
            case "/api/stop": ctl.stop(); break;
            case "/api/next": ctl.next(); break;
            case "/api/volume": ctl.volume(num(r, "v", 0, 100)); break;
            case "/api/nad": ctl.nad(num(r, "on", 0, 1) == 1); break;
            case "/api/file": ctl.playFile(existing(r).getName()); break;
            case "/api/files":
                if (list().length == 0) throw new Fail(404, "Todavía no has enviado música");
                ctl.playFile(null);
                break;
            case "/api/delete": if (!existing(r).delete()) throw new Fail(500, "No se pudo borrar"); break;
            case "/api/url": {
                String u = body(r, 2000).trim();
                if (!u.matches("https?://[^\\s]+")) throw new Fail(400, "Pega una dirección que empiece por https://");
                ctl.playUrl(u);
                break;
            }
            case "/api/upload": upload(r); break;
            default: throw new Fail(404, "No existe");
        }
        send(out, 200, "text/plain", "ok");
    }

    private static int num(Req r, String k, int lo, int hi) {
        try {
            int v = Integer.parseInt(r.q.getOrDefault(k, ""));
            if (v >= lo && v <= hi) return v;
        } catch (NumberFormatException ignored) {
        }
        throw new Fail(400, "Valor no válido");
    }

    private static String body(Req r, int max) throws IOException {
        if (r.len > max) throw new Fail(413, "Demasiado largo");
        byte[] b = new byte[(int) r.len];
        int n = 0;
        while (n < b.length) {
            int k = r.in.read(b, n, b.length - n);
            if (k < 0) throw new Fail(400, "Petición incompleta");
            n += k;
        }
        return new String(b, StandardCharsets.UTF_8);
    }

    /** Deja un nombre de archivo sin rutas ni caracteres raros. */
    static String clean(String n) {
        n = n.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        while (n.startsWith(".")) n = n.substring(1).trim();
        if (n.length() > 80) {
            int d = n.lastIndexOf('.');
            String ext = d > 0 && n.length() - d <= 6 ? n.substring(d) : "";
            n = n.substring(0, 80 - ext.length()).trim() + ext;
        }
        return n;
    }

    private File existing(Req r) {
        String n = r.q.getOrDefault("name", "");
        for (File f : list()) if (f.getName().equals(n)) return f;
        throw new Fail(404, "Esa canción ya no está");
    }

    private File[] list() { return files(dir); }

    public static File[] files(File dir) {
        File[] f = dir.listFiles(x -> x.isFile() && !x.getName().endsWith(".parte"));
        if (f == null) return new File[0];
        Arrays.sort(f, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return f;
    }

    private void upload(Req r) throws IOException {
        String n = clean(r.q.getOrDefault("name", ""));
        if (!n.toLowerCase(Locale.ROOT).matches(".+\\.(mp3|m4a|aac|ogg|opus|flac|wav)")) throw new Fail(415, "Solo música: MP3, M4A, AAC, OGG, FLAC o WAV");
        if (r.len <= 0) throw new Fail(400, "El archivo está vacío");
        if (r.len > MAX_FILE) throw new Fail(413, "El archivo pasa de 300 MB");
        if (dir.getUsableSpace() - r.len < KEEP_FREE) throw new Fail(507, "No queda espacio en el Redmi");
        File tmp = File.createTempFile("envio", ".parte", dir);
        boolean ok = false;
        try {
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[65536];
                long left = r.len;
                while (left > 0) {
                    int k = r.in.read(b, 0, (int) Math.min(b.length, left));
                    if (k < 0) throw new Fail(400, "El envío se cortó");
                    o.write(b, 0, k);
                    left -= k;
                }
            }
            ok = tmp.renameTo(new File(dir, n));
            if (!ok) throw new Fail(500, "No se pudo guardar");
        } finally {
            if (!ok) tmp.delete();
        }
    }

    private String state() {
        StringBuilder s = new StringBuilder("{\"files\":[");
        String sep = "";
        for (File f : list()) { s.append(sep).append(json(f.getName())); sep = ","; }
        return s.append("],").append(ctl.state()).append('}').toString();
    }

    public static String json(String v) {
        if (v == null) return "null";
        StringBuilder s = new StringBuilder("\"");
        for (char c : v.toCharArray()) {
            if (c == '"' || c == '\\') s.append('\\').append(c);
            else if (c < 32) s.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else s.append(c);
        }
        return s.append('"').toString();
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        sendBytes(out, code, type, body.getBytes(StandardCharsets.UTF_8), null);
    }

    private static void sendBytes(OutputStream out, int code, String type, byte[] b, String extra) throws IOException {
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: " + type
                + "; charset=utf-8\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n"
                + (extra == null ? "" : extra) + "\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }
}
