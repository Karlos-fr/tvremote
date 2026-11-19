package fr.tvremote.core;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests of the parts of the core that need no Android: requests, access, mDNS messages, address
 * choice, QR code. No framework: run test\run.ps1 (javac + java, JDK 11 or later).
 */
public final class CoreTest {
    private static int passed, failed;

    public static void main(String[] args) throws Exception {
        http();
        guard();
        mdns();
        net();
        qr();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ Http

    static void http() throws Exception {
        Http.Request g = read("GET /api/screen/presets?q=a+b&offset=60 HTTP/1.1\r\nHost: Lactea.local:8771\r\n"
                + "Authorization: Basic eDp0ZXN0\r\nIf-None-Match: \"x\"\r\n\r\n");
        check("GET method", g.get() && !g.post());
        check("GET path", g.path.equals("/api/screen/presets"));
        check("GET query", Http.params(g.query).get("q").equals("a b") && Http.toInt(Http.params(g.query).get("offset")) == 60);
        check("Host lower case", g.host.equals("lactea.local:8771"));
        check("Authorization kept", g.authorization.equals("Basic eDp0ZXN0"));
        check("If-None-Match", g.ifNoneMatch.equals("\"x\""));

        Http.Request p = read("POST /api/set HTTP/1.1\r\nContent-Type: application/json\r\nContent-Length: 13\r\n\r\n{\"value\":true}");
        check("POST body", p.post() && new String(p.body, StandardCharsets.UTF_8).equals("{\"value\":true"));
        check("body too big", read("POST / HTTP/1.1\r\nContent-Length: 999999\r\n\r\n") == null);
        check("negative length", read("POST / HTTP/1.1\r\nContent-Length: -1\r\n\r\n") == null);
        check("bad length", read("POST / HTTP/1.1\r\nContent-Length: x\r\n\r\n") == null);
        check("no request line", read("\r\n\r\n") == null);
        check("truncated head", read("GET / HTTP/1.1\r\nHost: a") == null);
        check("truncated body", read("POST / HTTP/1.1\r\nContent-Length: 10\r\n\r\nabc") == null);

        check("asset plain", "skin.css".equals(Http.assetPath("skin.css")));
        check("asset sub-folder", "icons/a b.svg".equals(Http.assetPath("icons/a%20b.svg")));
        check("asset ..", Http.assetPath("../x") == null);
        check("asset encoded ..", Http.assetPath("%2e%2e/x") == null);
        check("asset inner ..", Http.assetPath("a/%2E%2E/b") == null);
        check("asset absolute", Http.assetPath("%2Fetc") == null);
        check("asset backslash", Http.assetPath("a%5Cb") == null);
        check("asset empty", Http.assetPath("") == null);
        check("decode keeps +", Http.decode("a+b%20c").equals("a+b c"));
        check("mime", Http.mime("x.webmanifest").startsWith("application/manifest+json") && Http.mime("a.PNG").equals("image/png"));
    }

    static Http.Request read(String raw) throws Exception {
        return Http.read(new ByteArrayInputStream(raw.getBytes(StandardCharsets.ISO_8859_1)));
    }

    // ------------------------------------------------------------------ Guard

    static void guard() {
        Set<String> names = new HashSet<>(Arrays.asList("192.168.1.20", "lactea.local", "localhost", "127.0.0.1", "[::1]"));
        check("host ip:port", Guard.hostAllowed("192.168.1.20:8771", names));
        check("host .local", Guard.hostAllowed("LACTEA.local:8771", names));
        check("host none", Guard.hostAllowed(null, names));
        check("host ipv6 loopback", Guard.hostAllowed("[::1]:8771", names));
        check("host foreign", !Guard.hostAllowed("evil.example", names));
        check("host foreign with our name inside", !Guard.hostAllowed("lactea.local.evil.example", names));

        check("base64", new String(Guard.base64("eDp0ZXN0"), StandardCharsets.UTF_8).equals("x:test"));
        check("base64 padding", new String(Guard.base64("YQ=="), StandardCharsets.UTF_8).equals("a"));
        check("base64 invalid", Guard.base64("a!b") == null);
        check("basic password", "test".equals(Guard.basicPassword("Basic eDp0ZXN0")));
        check("basic password with colon", "a:b".equals(Guard.basicPassword("basic " + b64("u:a:b"))));
        check("not basic", Guard.basicPassword("Bearer x") == null);

        Guard open = new Guard("");
        check("no password: ok", open.check("1.2.3.4", null, 0) == Guard.Verdict.OK);

        Guard g = new Guard("test");
        long t = 1_000_000;
        check("asks first", g.check("a", null, t) == Guard.Verdict.ASK_PASSWORD);
        check("first ask is no failure", g.retryAfterSeconds("a", t) == 0);
        check("right password", g.check("a", "Basic " + b64("x:test"), t) == Guard.Verdict.OK);
        for (int i = 0; i < Guard.FREE_FAILURES; i++) g.check("b", "Basic " + b64("x:bad"), t);
        check("paused after 5", g.check("b", "Basic " + b64("x:test"), t) == Guard.Verdict.PAUSED);
        check("other address not paused", g.check("c", "Basic " + b64("x:test"), t) == Guard.Verdict.OK);
        check("retry after", g.retryAfterSeconds("b", t) == 1);
        check("after the pause", g.check("b", "Basic " + b64("x:test"), t + 1500) == Guard.Verdict.OK);
        for (int i = 0; i < 30; i++) g.check("d", "Basic " + b64("x:bad"), t);
        check("pause capped at 60 s", g.retryAfterSeconds("d", t) <= 61);
        g.setPassword("new");
        check("new password clears pauses", g.check("d", "Basic " + b64("x:new"), t) == Guard.Verdict.OK);
    }

    static String b64(String s) {
        return java.util.Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ mDNS

    static void mdns() {
        byte[] ip = {(byte) 192, (byte) 168, 1, (byte) 20};
        byte[] probe = MdnsMessage.probe("lactea.local", ip);
        MdnsMessage p = MdnsMessage.parse(probe, probe.length);
        check("probe is a query", !p.response());
        check("probe question", p.questions.size() == 1 && p.questions.get(0).name.equals("lactea.local")
                && p.questions.get(0).type == MdnsMessage.TYPE_ANY && p.questions.get(0).unicast());
        check("probe authority", p.authorities.size() == 1 && Arrays.equals(p.authorities.get(0).data, ip));

        byte[] a = MdnsMessage.answer(7, "lactea.local", ip, false, 120, false);
        MdnsMessage am = MdnsMessage.parse(a, a.length);
        MdnsMessage.Record r = am.answers.get(0);
        check("answer is a response", am.response() && am.id == 0 && am.questions.isEmpty());
        check("answer A", r.type == MdnsMessage.TYPE_A && r.name.equals("lactea.local") && Arrays.equals(r.data, ip));
        check("answer cache flush", r.cls == (MdnsMessage.CLASS_IN | MdnsMessage.UNIQUE) && r.ttl == 120);

        byte[] legacy = MdnsMessage.answer(7, "lactea.local", ip, false, 120, true);
        MdnsMessage lm = MdnsMessage.parse(legacy, legacy.length);
        check("legacy: same id, question echoed", lm.id == 7 && lm.questions.size() == 1);
        check("legacy: no cache flush, short ttl", lm.answers.get(0).cls == MdnsMessage.CLASS_IN && lm.answers.get(0).ttl == 10);

        byte[] nsec = MdnsMessage.answer(0, "lactea.local", ip, true, 120, false);
        MdnsMessage.Record n = MdnsMessage.parse(nsec, nsec.length).answers.get(0);
        check("NSEC for AAAA", n.type == MdnsMessage.TYPE_NSEC && n.data[n.data.length - 1] == 0x40);

        byte[] bye = MdnsMessage.answer(0, "lactea.local", ip, false, 0, false);
        check("goodbye ttl 0", MdnsMessage.parse(bye, bye.length).answers.get(0).ttl == 0);

        // A query whose name is compressed: question "lactea.local", then a pointer to it
        byte[] q = {0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0,
                6, 'L', 'a', 'c', 't', 'e', 'a', 5, 'l', 'o', 'c', 'a', 'l', 0, 0, 1, 0, 1,
                (byte) 0xC0, 12, 0, 28, (byte) 0x80, 1};
        MdnsMessage qm = MdnsMessage.parse(q, q.length);
        check("compressed name", qm.questions.size() == 2 && qm.questions.get(1).name.equals("lactea.local")
                && qm.questions.get(1).type == MdnsMessage.TYPE_AAAA && qm.questions.get(1).unicast());
        check("lower case names", qm.questions.get(0).name.equals("lactea.local"));

        byte[] loop = {0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, (byte) 0xC0, 12, 0, 1, 0, 1};
        check("pointer loop rejected", throwsIae(() -> MdnsMessage.parse(loop, loop.length)));
        check("truncated rejected", throwsIae(() -> MdnsMessage.parse(probe, probe.length - 3)));
        check("too short rejected", throwsIae(() -> MdnsMessage.parse(new byte[5], 5)));

        check("tie-break: greater wins", MdnsMessage.compare(ip, new byte[]{(byte) 192, (byte) 168, 1, 10}) > 0);
        check("tie-break: lesser loses", MdnsMessage.compare(new byte[]{10, 0, 0, 1}, ip) < 0);
        check("tie-break: same is ours", MdnsMessage.compare(ip, ip.clone()) == 0);
        check("suffixed name", Mdns.suffixed("lactea", 2).equals("lactea-2")
                && Mdns.suffixed("a".repeat(63), 12).length() == 63);
    }

    static boolean throwsIae(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    // ------------------------------------------------------------------ Net

    static void net() {
        check("ethernet first", Net.rank("eth0") < Net.rank("wlan0"));
        check("wifi before other", Net.rank("wlan0") < Net.rank("foo0"));
        check("vpn last", Net.rank("tun0") > Net.rank("foo0") && Net.rank("rmnet_data0") == 3 && Net.rank("docker0") == 3);
        check("best", "192.168.1.20".equals(Net.best(List.of(new String[]{"tun0", "10.8.0.2"},
                new String[]{"wlan0", "192.168.1.20"}, new String[]{"docker0", "172.17.0.1"}))));
        check("best of none", Net.best(List.of()) == null);
    }

    // ------------------------------------------------------------------ QR code

    /** Matrix of "http://192.168.1.20:8771/" as made by the QR code generator scanned on TVs (core 0.2.1). */
    static final String QR_GOLDEN = "5697f25bc636ff6b";

    static void qr() throws Exception {
        QrCode q = QrCode.encode("http://192.168.1.20:8771/");
        check("version 2 (25 x 25)", q.size == 25);
        check("finder patterns", finder(q, 0, 0) && finder(q, q.size - 7, 0) && finder(q, 0, q.size - 7));
        check("dark module", q.get(8, q.size - 8));
        check("timing pattern", q.get(8, 6) && !q.get(9, 6) && q.get(10, 6));
        check("outside is light", !q.get(-1, 0) && !q.get(q.size, 0));
        check("longer address, bigger code", QrCode.encode("http://lactea.local:8771/0123456789abcdef0123456789abcdef/").size > 25);
        check("too long refused", throwsIae(() -> QrCode.encode("x".repeat(200))));
        String hash = matrixHash(q);
        if (QR_GOLDEN.equals("QR_GOLDEN")) System.out.println("QR golden: " + hash);
        else check("same matrix as before", hash.equals(QR_GOLDEN));
    }

    static boolean finder(QrCode q, int x0, int y0) {
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                boolean ring = x == 0 || y == 0 || x == 6 || y == 6, core = x >= 2 && x <= 4 && y >= 2 && y <= 4;
                if (q.get(x0 + x, y0 + y) != (ring || core)) return false;
            }
        }
        return true;
    }

    static String matrixHash(QrCode q) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int y = 0; y < q.size; y++) for (int x = 0; x < q.size; x++) sb.append(q.get(x, y) ? '1' : '0');
        byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.US_ASCII));
        StringBuilder h = new StringBuilder();
        for (int i = 0; i < 8; i++) h.append(String.format("%02x", d[i]));
        return h.toString();
    }

    // ------------------------------------------------------------------

    static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAILED: " + what);
        }
    }
}
