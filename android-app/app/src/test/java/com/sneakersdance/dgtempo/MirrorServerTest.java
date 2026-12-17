package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;

/** The second screen's server, driven over real sockets. */
public class MirrorServerTest {
    private static final String CODE = "Zk3v_9QmT-x7LwB2aRc5Yg";
    private volatile String data = "{\"n\":1}";
    private final CameraShare cam = new CameraShare();
    private MirrorServer s;

    @Before public void up() throws Exception {
        s = new MirrorServer(CODE, "<html>page</html>", cam, () -> data);
        s.start(InetAddress.getByName("127.0.0.1"), 0);
    }
    @After public void down() { s.stop(); }

    private String[] get(String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + s.port() + path).openConnection();
        int st = c.getResponseCode();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = st == 200 ? c.getInputStream() : c.getErrorStream()) { for (int x; in != null && (x = in.read()) >= 0; ) b.write(x); }
        return new String[]{String.valueOf(st), b.toString("UTF-8")};
    }

    /** Just enough of a browser: masks what it sends, checks that what it gets is not masked. */
    private final class Client {
        final BlockingQueue<String> got = new LinkedBlockingQueue<>();
        final BlockingQueue<byte[]> pictures = new LinkedBlockingQueue<>();
        final CompletableFuture<Void> gone = new CompletableFuture<>();
        final CompletableFuture<String> pong = new CompletableFuture<>();
        final Socket k;
        Client() throws Exception {
            k = new Socket("127.0.0.1", s.port());
            k.getOutputStream().write(("GET /" + CODE + "/ws HTTP/1.1\r\nHost: x:1\r\nOrigin: http://x:1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n").getBytes());
            DataInputStream in = new DataInputStream(new BufferedInputStream(k.getInputStream()));
            StringBuilder h = new StringBuilder();
            while (h.indexOf("\r\n\r\n") < 0) h.append((char) in.readUnsignedByte());
            if (!h.toString().startsWith("HTTP/1.1 101 ")) throw new IOException(h.toString());
            assertTrue(h.toString().contains("Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=\r\n"));
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        int op = in.readUnsignedByte() & 15, n = in.readUnsignedByte();
                        if (n > 127) throw new IOException("masked");
                        if (n == 126) n = in.readUnsignedShort(); else if (n == 127) n = (int) in.readLong();
                        byte[] d = new byte[n]; in.readFully(d);
                        String x = new String(d, StandardCharsets.UTF_8);
                        if (op == 1) got.add(x); else if (op == 2) pictures.add(d); else if (op == 10) pong.complete(x);
                    }
                } catch (IOException e) { gone.complete(null); }
            });
            t.setDaemon(true); t.start();
        }
        void send(int op, String text) throws IOException {
            byte[] f = MirrorServer.pack(op, text.getBytes(StandardCharsets.UTF_8)), m = {1, 2, 3, 4};
            int head = f.length - text.length();
            byte[] o = new byte[f.length + 4];
            System.arraycopy(f, 0, o, 0, head); o[1] |= (byte) 0x80;
            System.arraycopy(m, 0, o, head, 4);
            for (int i = head; i < f.length; i++) o[i + 4] = (byte) (f[i] ^ m[(i - head) & 3]);
            k.getOutputStream().write(o);
        }
        void awaits(String want) throws Exception {
            for (String g; (g = got.poll(5, TimeUnit.SECONDS)) != null; ) if (g.equals(want)) return;
            fail("never got " + want);
        }
    }

    private void viewers(int n) throws Exception {
        for (int i = 0; i < 100 && s.viewers() != n; i++) Thread.sleep(20);
        assertEquals(n, s.viewers());
    }

    @Test public void pageNeedsTheCode() throws Exception {
        assertEquals("<html>page</html>", get("/" + CODE)[1]);
        for (String p : new String[]{"/", "/Zk3v_9QmT-x7LwB2aRc5Yh", "/Zk3v", "/" + CODE + "/x", "/" + CODE + "x", "/ws", "/favicon.ico"}) {
            assertArrayEquals(p, new String[]{"404", "404"}, get(p));
        }
    }

    @Test public void guessingTheCodeIsSlowEvenInParallel() throws Exception {
        long t0 = System.nanoTime();
        List<Thread> l = new ArrayList<>();
        for (int i = 0; i < 3; i++) { Thread t = new Thread(() -> { try { get("/1111"); } catch (Exception ignored) {} }); t.start(); l.add(t); }
        assertEquals("200", get("/" + CODE)[0]);                   // the right code does not wait behind them
        assertTrue(System.nanoTime() - t0 < 900_000_000L);
        for (Thread t : l) t.join();
        assertTrue(System.nanoTime() - t0 >= 2_900_000_000L);
    }

    @Test public void everyViewerGetsTheNewestNumbers() throws Exception {
        Client a = new Client(), b = new Client();
        a.awaits("{\"n\":1}"); b.awaits("{\"n\":1}");
        data = "{\"n\":\"" + "→40 ⏱".repeat(60) + "\"}";            // longer than 125 bytes: the two-byte length form
        a.awaits(data); b.awaits(data);
        data = "{\"n\":\"" + "x".repeat(70_000) + "\"}";           // and the eight-byte one
        a.awaits(data);
    }

    @Test public void unchangedNumbersAreStillSentSoThePageKnowsTheLinkIsAlive() throws Exception {
        Client a = new Client();
        a.awaits(data); a.awaits(data); a.awaits(data);
    }

    @Test public void viewersCannotSendAnythingThatMatters() throws Exception {
        Client a = new Client();
        a.send(1, "{\"arm\":true}");
        a.send(9, "hey");
        assertEquals("hey", a.pong.get(5, TimeUnit.SECONDS));
        data = "{\"n\":2}";
        a.awaits(data);
        a.send(1, "x".repeat(5000));                     // far bigger than anything the page sends: hung up on
        a.gone.get(5, TimeUnit.SECONDS);
        viewers(0);
    }

    private static final String TV = "AAAAAAAAAAAAAAAAAAAAAA", STRANGER = "BBBBBBBBBBBBBBBBBBBBBB";
    private static final byte[] JPEG = "a picture".getBytes();

    @Test public void theCameraOnlyGoesToScreensThePhoneAllowed() throws Exception {
        Client a = new Client(), b = new Client(), silent = new Client();
        a.send(1, "cam:" + TV); b.send(1, "cam:" + STRANGER); silent.send(1, "cam:nonsense");
        a.awaits("{\"cam\":0,\"number\":0}"); b.awaits("{\"cam\":0,\"number\":0}");
        s.picture(JPEG);
        assertNull(s.asking());                                           // camera off: nobody is even asked about
        cam.set(true);
        a.awaits("{\"cam\":1,\"number\":" + cam.number(TV) + "}");
        s.picture(JPEG);
        assertEquals(0, s.cameraViewers());
        cam.answer(TV, true); cam.answer(STRANGER, false);
        a.awaits("{\"cam\":2,\"number\":0}"); b.awaits("{\"cam\":3,\"number\":0}");
        assertNull(s.asking()); assertEquals(1, s.cameraViewers());
        s.picture(JPEG);
        byte[] got = a.pictures.poll(5, TimeUnit.SECONDS);
        byte[] body = Arrays.copyOfRange(got, 12, got.length);
        assertFalse("encrypted on the wire", Arrays.equals(JPEG, body));
        CameraShare.chacha20(Base64.getUrlDecoder().decode(cam.key()), Arrays.copyOf(got, 12), 0, body, 0);
        assertArrayEquals(JPEG, body);
        cam.set(false);
        a.awaits("{\"cam\":0,\"number\":0}");
        s.picture(JPEG);
        a.awaits(data); b.awaits(data);
        assertTrue(a.pictures.isEmpty() && b.pictures.isEmpty() && silent.pictures.isEmpty());
        cam.set(true);
        assertEquals("switching it on again asks again", CameraShare.ASK, cam.status(TV));
    }

    @Test public void refusingThreeTimesStopsTheQuestions() {
        cam.set(true);
        for (int i = 0; i < 3; i++) { String id = "C".repeat(21) + i; assertEquals(CameraShare.ASK, cam.status(id)); cam.answer(id, false); }
        assertEquals(CameraShare.NO, cam.status(TV));
    }

    @Test public void theKeyIsOnlyInThePartBrowsersKeepToThemselves() throws Exception {
        assertTrue(s.url().endsWith("/" + CODE + "#" + cam.key()));
        assertEquals(43, cam.key().length());
        assertNotEquals(cam.key(), new CameraShare().key());
    }

    @Test public void chacha20MatchesTheStandard() {                      // RFC 8439, 2.4.2
        byte[] key = new byte[32], nonce = {0, 0, 0, 0, 0, 0, 0, 0x4a, 0, 0, 0, 0};
        for (int i = 0; i < 32; i++) key[i] = (byte) i;
        byte[] d = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".getBytes();
        CameraShare.chacha20(key, nonce, 1, d, 0);
        StringBuilder h = new StringBuilder();
        for (byte b : d) h.append(String.format("%02x", b));
        assertEquals("6e2e359a2568f98041ba0728dd0d6981e97e7aec1d4360c20a27afccfd9fae0bf91b65c5524733ab8f593dabcd62b3571639d624e65152ab8f530c359f0861d807ca0dbf500d6a6156a38e088a22b65e52bc514d16ccf806818ce91ab77937365af90bbf74a35be6b40b8eedf2785e42874d", h.toString());
    }

    @Test public void leavingFreesTheSlotAndThereIsALimit() throws Exception {
        List<Client> l = new ArrayList<>();
        for (int i = 0; i < MirrorServer.MAX_VIEWERS; i++) l.add(new Client());
        viewers(MirrorServer.MAX_VIEWERS);
        try { new Client(); fail("one too many"); } catch (IOException expected) {}
        l.get(0).send(8, "");
        viewers(MirrorServer.MAX_VIEWERS - 1);
        new Client().awaits(data);
    }

    @Test public void otherWebsitesCannotConnect() throws Exception {
        try (Socket k = new Socket("127.0.0.1", s.port())) {
            k.getOutputStream().write(("GET /" + CODE + "/ws HTTP/1.1\r\nHost: 127.0.0.1:" + s.port() + "\r\nOrigin: http://evil.example\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n").getBytes());
            assertEquals("HTTP/1.1 403 Forbidden", new BufferedReader(new InputStreamReader(k.getInputStream())).readLine());
        }
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", MirrorServer.accept("dGhlIHNhbXBsZSBub25jZQ=="));      // RFC 6455's example
    }

    @Test public void aViewerThatStopsReadingDoesNotHoldUpTheOthers() throws Exception {
        try (Socket k = new Socket()) {
            k.setReceiveBufferSize(1024);
            k.connect(new InetSocketAddress("127.0.0.1", s.port()));
            k.getOutputStream().write(("GET /" + CODE + "/ws HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n").getBytes());
            Client a = new Client();
            viewers(2);
            for (int i = 0; i < 12; i++) { data = "{\"n\":\"" + i + "x".repeat(400_000) + "\"}"; a.awaits(data); }
        }
    }

    @Test public void stopHangsUpAndABusyPortMovesToTheNext() throws Exception {
        Client a = new Client();
        MirrorServer t = new MirrorServer(CODE, "", cam, () -> data);
        t.start(InetAddress.getByName("127.0.0.1"), s.port());
        assertNotEquals(s.port(), t.port());
        t.stop();
        int port = s.port();
        s.stop();
        a.gone.get(5, TimeUnit.SECONDS);
        try { new Socket("127.0.0.1", port).close(); fail("still listening"); } catch (ConnectException expected) {}
    }

    @Test public void namesCannotBreakOutOfTheJson() {
        assertEquals("\"a\\\"b\\\\c\\u003c/script\\u003e\\u000a→\"", MirrorServer.quote("a\"b\\c</script>\n→"));
        assertEquals("{\"tag\":\"C1\",\"title\":\"Coyote 1 · \\\"L\\\"\",\"kind\":\"coyote\",\"ready\":0.500,\"note\":\"→9\",\"cap\":\"40\"}",
                new LiveRow("C1", "Coyote 1 · \"L\"", "coyote", 0.5, "→9", "40").json());
    }

    @Test public void waitingLevelsNameTheirChannels() {
        assertEquals("A 98/B 75  ⏱7s", LiveRow.waiting(98, 75, "⏱7s"));
        assertEquals("A 40  off", LiveRow.waiting(40, -1, "off"));
    }

    @Test public void onlyLocalNetworksCount() {
        assertTrue(MirrorServer.rank("wlan0") < MirrorServer.rank("ap0"));
        for (String n : new String[]{"rmnet_data0", "tun0", "ccmni1", "lo", "p2p0"}) assertEquals(n, 99, MirrorServer.rank(n));
        assertTrue(MirrorServer.newCode().matches("[A-Za-z0-9_-]{22}"));
        assertNotEquals(MirrorServer.newCode(), MirrorServer.newCode());
    }
}
