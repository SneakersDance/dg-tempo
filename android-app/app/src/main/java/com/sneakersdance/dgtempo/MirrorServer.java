package com.sneakersdance.dgtempo;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Live data for another screen on the same Wi-Fi: one web page plus a WebSocket that pushes the mini window's
 * numbers, and the camera to screens the phone allowed. Nothing here can arm a box or move a dial: all a viewer can say is
 * which screen it is, when it would like the camera.
 * Every address needs the random code; anything else is a 404. Runs on its own threads, so a slow viewer cannot
 * hold up the BLE frame loop: each viewer only ever gets the newest frame.
 */
final class MirrorServer {
    static final int PORT = 8765, MAX_VIEWERS = 8, MAX_SOCKETS = 24, TICK_MS = 100;
    private static final int KEEPALIVE_MS = 1000, VIEWER_SILENT_MS = 90_000, GUESS_MS = 1000, REQUEST_MS = 5000;
    private final Object guessing = new Object();

    private final String code;
    private final byte[] page;
    private final Supplier<String> frame;
    private final CameraShare camera;
    private final List<Viewer> viewers = new CopyOnWriteArrayList<>();
    private final Set<Socket> sockets = Collections.synchronizedSet(new HashSet<>());
    private final AtomicInteger open = new AtomicInteger();
    private volatile ServerSocket server;
    private volatile boolean running;
    private Thread accepting;

    MirrorServer(String code, String html, CameraShare camera, Supplier<String> frame) {
        this.camera = camera; this.code = code; this.page = html.getBytes(StandardCharsets.UTF_8); this.frame = frame;
    }

    /** 128 random bits: nobody finds it by trying. */
    static String newCode() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** Listen on this one address only (never on mobile data). Tries a few fixed ports first so the address stays short and familiar. */
    void start(InetAddress addr, int port) throws IOException {
        ServerSocket s = null;
        for (int i = 0; i < 10 && s == null && port > 0; i++) s = bind(addr, port + i);
        if (s == null) s = bind(addr, 0);
        if (s == null) throw new IOException("no free port");
        server = s; running = true;
        accepting = thread("mirror-accept", this::acceptLoop);
        thread("mirror-send", this::sendLoop);
    }

    private static ServerSocket bind(InetAddress addr, int port) {
        ServerSocket s = null;
        try { s = new ServerSocket(); s.setReuseAddress(true); s.bind(new InetSocketAddress(addr, port), 16); return s; }
        catch (IOException e) { close(s); return null; }
    }

    void stop() {
        running = false;
        close(server);
        synchronized (sockets) { for (Socket s : sockets) close(s); }
        // the port is only really free once the thread waiting on it has let go
        if (accepting != null) try { accepting.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    int port() { return server.getLocalPort(); }
    int viewers() { return viewers.size(); }
    String url() { return "http://" + server.getInetAddress().getHostAddress() + ":" + port() + "/" + code + "#" + camera.key(); }

    /** The first screen waiting for an answer on the phone, null = none. */
    CameraShare.Ask asking() {
        for (Viewer v : viewers) { String id = v.id; if (id != null && camera.status(id) == CameraShare.ASK) return new CameraShare.Ask(id, camera.number(id)); }
        return null;
    }
    int cameraViewers() { int n = 0; for (Viewer v : viewers) if (v.id != null && camera.status(v.id) == CameraShare.YES) n++; return n; }

    /** A new picture for the screens that may see it. */
    void picture(byte[] jpeg) {
        byte[] f = null;
        for (Viewer v : viewers) if (v.id != null && camera.status(v.id) == CameraShare.YES) {
            if (f == null) f = pack(2, camera.seal(jpeg));
            v.offerPicture(f);
        }
    }

    private static void close(Closeable c) { if (c != null) try { c.close(); } catch (IOException ignored) {} }
    private static Thread thread(String name, Runnable r) { Thread t = new Thread(r, name); t.setDaemon(true); t.start(); return t; }

    private void acceptLoop() {
        while (running) {
            Socket s;
            try { s = server.accept(); } catch (IOException e) { if (running) { pause(200); continue; } return; }
            if (open.incrementAndGet() > MAX_SOCKETS) { open.decrementAndGet(); close(s); continue; }
            sockets.add(s);
            if (!running) close(s);               // stop() may have swept the set just before this one was added
            thread("mirror-client", () -> {
                try { serve(s); } catch (IOException | RuntimeException ignored) {}
                finally { close(s); sockets.remove(s); open.decrementAndGet(); }
            });
        }
    }

    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) {} }

    // ---- HTTP ---------------------------------------------------------------------------------------

    private void serve(Socket s) throws IOException {
        // the timeout is per read: the deadline stops someone feeding one byte at a time
        s.setSoTimeout(REQUEST_MS); s.setTcpNoDelay(true);
        InputStream in = new BufferedInputStream(s.getInputStream());
        OutputStream out = s.getOutputStream();
        long deadline = System.nanoTime() + REQUEST_MS * 1_000_000L;
        StringBuilder sb = new StringBuilder();
        while (sb.length() < 4 || !sb.substring(sb.length() - 4).equals("\r\n\r\n")) {
            int b = in.read();
            if (b < 0 || sb.length() > 8192 || System.nanoTime() > deadline) return;
            sb.append((char) b);
        }
        String[] lines = sb.toString().split("\r\n"), req = lines[0].split(" ");
        Map<String, String> h = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c > 0) h.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
        }
        if (req.length < 2 || !req[0].equals("GET")) { reply(out, "405 Method Not Allowed", new byte[0]); return; }
        String path = req[1];
        String rest = path.length() > code.length() ? path.substring(code.length() + 1) : "";
        // compared in constant time, so the answer's timing gives nothing away about the code
        boolean known = path.startsWith("/") && MessageDigest.isEqual(path.substring(1, path.length() - rest.length()).getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8));
        if (known && (rest.isEmpty() || rest.equals("/"))) { reply(out, "200 OK", page); return; }
        if (known && rest.equals("/ws")) { webSocket(s, in, out, h); return; }
        synchronized (guessing) { pause(GUESS_MS); }      // one wrong code a second for everyone together
        reply(out, "404 Not Found", "404".getBytes(StandardCharsets.US_ASCII));
    }

    private static void reply(OutputStream out, String status, byte[] body) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY"
                + "\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self' ws:; img-src data: blob:"
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    // ---- WebSocket (RFC 6455) -----------------------------------------------------------------------

    static String accept(String key) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.ISO_8859_1));
            return Base64.getEncoder().encodeToString(d);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private void webSocket(Socket s, InputStream in, OutputStream out, Map<String, String> h) throws IOException {
        String key = h.get("sec-websocket-key"), origin = h.get("origin");
        if (key == null || !"websocket".equalsIgnoreCase(h.get("upgrade"))) { reply(out, "400 Bad Request", new byte[0]); return; }
        if (origin != null && !origin.equals("http://" + h.get("host"))) { reply(out, "403 Forbidden", new byte[0]); return; }
        Viewer v = new Viewer(out);
        synchronized (viewers) {
            if (viewers.size() >= MAX_VIEWERS) { reply(out, "503 Service Unavailable", new byte[0]); return; }
            viewers.add(v);
        }
        try {
            v.raw(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept(key) + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            s.setSoTimeout(VIEWER_SILENT_MS);      // the page says hello every few seconds; a background tab about once a minute
            thread("mirror-viewer", () -> { v.run(); close(s); });
            readUntilClosed(new DataInputStream(in), v);
        } finally { viewers.remove(v); v.end(); }
    }

    /** Only ping and close get an answer; "cam:" names the screen; everything else is read and dropped. */
    private static void readUntilClosed(DataInputStream in, Viewer v) throws IOException {
        while (true) {
            int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte(), len = b1 & 0x7F;
            if ((b1 & 0x80) == 0 || len > 125) return;          // unmasked or oversized: not our page
            byte[] mask = new byte[4], data = new byte[len];
            in.readFully(mask); in.readFully(data);
            for (int i = 0; i < len; i++) data[i] ^= mask[i & 3];
            int op = b0 & 0x0F;
            if (op == 8) { v.raw(pack(8, data)); return; }
            if (op == 9) v.raw(pack(10, data));
            String said = op == 1 ? new String(data, StandardCharsets.US_ASCII) : "";
            if (v.id == null && said.startsWith("cam:") && CameraShare.validId(said.substring(4))) v.id = said.substring(4);
        }
    }

    static byte[] pack(int op, byte[] d) {
        int n = d.length, head = n < 126 ? 2 : n < 65536 ? 4 : 10;
        byte[] f = new byte[head + n];
        f[0] = (byte) (0x80 | op);
        if (head == 2) f[1] = (byte) n;
        else if (head == 4) { f[1] = 126; f[2] = (byte) (n >> 8); f[3] = (byte) n; }
        else { f[1] = 127; for (int i = 0; i < 4; i++) f[6 + i] = (byte) (n >> (24 - 8 * i)); }
        System.arraycopy(d, 0, f, head, n);
        return f;
    }

    private static final class Viewer implements Runnable {
        private final OutputStream out;
        private byte[] next, state, picture;
        volatile String id;                     // the page's own random name, null until it asked for the camera
        private int toldStatus = -1;
        private boolean ended;
        Viewer(OutputStream out) { this.out = out; }
        void raw(byte[] b) throws IOException { synchronized (out) { out.write(b); out.flush(); } }
        synchronized void offer(byte[] f) { next = f; notifyAll(); }       // replaces a frame that was not sent yet
        synchronized void offerPicture(byte[] f) { picture = f; notifyAll(); }
        synchronized void tell(CameraShare c) {
            int st = id == null ? -1 : c.status(id);
            if (st == toldStatus) return;
            toldStatus = st;
            if (st != CameraShare.YES) picture = null;
            state = pack(1, ("{\"cam\":" + st + ",\"number\":" + (st == CameraShare.ASK ? c.number(id) : 0) + "}").getBytes(StandardCharsets.UTF_8));
            notifyAll();
        }
        synchronized void end() { ended = true; notifyAll(); }
        private synchronized byte[] take() throws InterruptedException {
            while (next == null && state == null && picture == null && !ended) wait();
            byte[] f;
            if (ended) return null;
            if (state != null) { f = state; state = null; }
            else if (next != null) { f = next; next = null; }
            else { f = picture; picture = null; }
            return f;
        }
        @Override public void run() {
            try { for (byte[] f; (f = take()) != null; ) raw(f); } catch (IOException | InterruptedException ignored) {}
        }
    }

    /** Newest numbers to every viewer when they changed, and at least once a second so the page can tell a dead link. */
    private void sendLoop() {
        String last = ""; long sentAt = 0; int had = 0;
        while (running) {
            pause(TICK_MS);
            int n = viewers.size();
            if (n == 0) { had = 0; continue; }
            for (Viewer v : viewers) v.tell(camera);
            String j;
            try { j = frame.get(); } catch (RuntimeException e) { continue; }       // a box vanished mid-read: next tick
            long now = System.nanoTime() / 1_000_000;
            if (j.equals(last) && n <= had && now - sentAt < KEEPALIVE_MS) continue;
            last = j; sentAt = now; had = n;
            byte[] f = pack(1, j.getBytes(StandardCharsets.UTF_8));
            for (Viewer v : viewers) v.offer(f);
        }
    }

    // ---- helpers ------------------------------------------------------------------------------------

    /** This phone's address on Wi-Fi, its own hotspot or a cable; null when it has none (mobile data and VPNs do not count). */
    static InetAddress lanAddress() {
        InetAddress best = null; int bestRank = 99;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                int rank = rank(n.getName());
                if (rank >= bestRank || !n.isUp()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) { best = a; bestRank = rank; break; }
            }
        } catch (SocketException | RuntimeException ignored) {}
        return best;
    }

    static int rank(String ifName) {
        String[] lan = {"wlan", "swlan", "ap", "softap", "eth"};
        for (int i = 0; i < lan.length; i++) if (ifName.startsWith(lan[i])) return i;
        return 99;
    }

    /** JSON string literal, also safe inside a script element. */
    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == 0x2028 || c == 0x2029) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }
}
