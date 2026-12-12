package cz.maramat.update;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateClientTest {

    private static final Instant NOW = Instant.parse("2026-12-12T20:00:00Z");
    private final Map<String, byte[]> served = new HashMap<>();
    private HttpServer server;
    private URI manifestUrl;
    private KeyPair keys;
    @TempDir Path tmp;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            byte[] body = served.get(ex.getRequestURI().getPath());
            ex.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
            if (body != null) try (OutputStream o = ex.getResponseBody()) { o.write(body); }
            ex.close();
        });
        server.start();
        manifestUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/updates/manifest.json");
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private UpdateClient client(Instant now) {
        return new UpdateClient(manifestUrl, keys.getPublic(), tmp.resolve("state"), tmp.resolve("dl"), Clock.fixed(now, ZoneOffset.UTC));
    }

    private static String payload(long seq, String expires, String fileJson) {
        return "{\"format\":1,\"seq\":" + seq + ",\"issued\":\"2026-12-12T00:00:00Z\",\"expires\":\"" + expires + "\","
                + "\"products\":{\"firmware-0407\":{\"name\":\"Duino - S\",\"model\":1031,\"version\":\"1.2.0\",\"notes\":\"\","
                + "\"files\":{\"bin\":" + fileJson + "}}}}";
    }

    private static String envelope(String payload, PrivateKey k) throws Exception {
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(k);
        s.update("MARAUPD1\n".getBytes(StandardCharsets.US_ASCII));
        s.update(payload.getBytes(StandardCharsets.UTF_8));
        String quoted = payload.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"payload\":\"" + quoted + "\",\"sig\":\"" + HexFormat.of().formatHex(s.sign()) + "\"}";
    }

    private static String fileJson(byte[] data) throws Exception {
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        return "{\"url\":\"firmware-0407/1.2.0/F407PLC.bin\",\"sha256\":\"" + sha + "\",\"size\":" + data.length + "}";
    }

    private void publish(String envelope) {
        served.put("/updates/manifest.json", envelope.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void acceptsSignedManifestAndDownloadsMatchingFile() throws Exception {
        byte[] fw = "firmware image".getBytes(StandardCharsets.US_ASCII);
        served.put("/updates/firmware-0407/1.2.0/F407PLC.bin", fw);
        publish(envelope(payload(10, "2027-12-12T00:00:00Z", fileJson(fw)), keys.getPrivate()));

        UpdateClient c = client(NOW);
        UpdateManifest m = c.fetch();
        UpdateManifest.Product p = m.product(FirmwareCheck.productId(0x0407));
        assertNotNull(p);
        assertEquals("1.2.0", p.version());
        assertEquals(0x0407, p.model());
        Path f = c.download(p.files().get("bin"), null);
        assertEquals("firmware image", Files.readString(f));
        assertTrue(UpdateClient.verifyFile(f, p.files().get("bin")));
        assertNotNull(c.current());
    }

    @Test
    void rejectsTamperedPayloadAndOtherKey() throws Exception {
        byte[] fw = {1, 2, 3};
        String good = envelope(payload(10, "2027-12-12T00:00:00Z", fileJson(fw)), keys.getPrivate());
        publish(good.replace("1.2.0", "9.9.9"));
        IOException e = assertThrows(IOException.class, () -> client(NOW).fetch());
        assertTrue(e.getMessage().contains("signature"), e.getMessage());

        KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        publish(envelope(payload(10, "2027-12-12T00:00:00Z", fileJson(fw)), other.getPrivate()));
        assertThrows(IOException.class, () -> client(NOW).fetch());
    }

    @Test
    void rejectsExpiredManifest() throws Exception {
        publish(envelope(payload(10, "2026-12-01T00:00:00Z", fileJson(new byte[]{1})), keys.getPrivate()));
        IOException e = assertThrows(IOException.class, () -> client(NOW).fetch());
        assertTrue(e.getMessage().contains("expired"), e.getMessage());
    }

    @Test
    void rejectsOlderManifestAfterNewerOne() throws Exception {
        byte[] fw = {1};
        publish(envelope(payload(20, "2027-12-12T00:00:00Z", fileJson(fw)), keys.getPrivate()));
        client(NOW).fetch();
        publish(envelope(payload(19, "2027-12-12T00:00:00Z", fileJson(fw)), keys.getPrivate()));
        IOException e = assertThrows(IOException.class, () -> client(NOW).fetch());
        assertTrue(e.getMessage().contains("older"), e.getMessage());
    }

    @Test
    void rejectsDownloadThatDoesNotMatchManifest() throws Exception {
        byte[] fw = "the real image".getBytes(StandardCharsets.US_ASCII);
        publish(envelope(payload(10, "2027-12-12T00:00:00Z", fileJson(fw)), keys.getPrivate()));
        UpdateClient c = client(NOW);
        UpdateManifest.Artifact a = c.fetch().product("firmware-0407").files().get("bin");

        served.put("/updates/firmware-0407/1.2.0/F407PLC.bin", "a fake image!!".getBytes(StandardCharsets.US_ASCII));
        IOException e = assertThrows(IOException.class, () -> c.download(a, null));
        assertTrue(e.getMessage().contains("does not match"), e.getMessage());

        served.put("/updates/firmware-0407/1.2.0/F407PLC.bin", "the real image plus more".getBytes(StandardCharsets.US_ASCII));
        assertThrows(IOException.class, () -> c.download(a, null));
        try (var files = Files.list(tmp.resolve("dl"))) {
            assertEquals(0, files.count(), "nothing unverified may stay in the download folder");
        }
    }

    @Test
    void verifiesManifestSignedByReleaseTool() throws Exception {
        // written by maraview cdn/updates/release.mjs with a throwaway key: pins the format between Node and Java
        String env, pub;
        try (InputStream a = getClass().getResourceAsStream("/update/node-signed-manifest.json");
             InputStream b = getClass().getResourceAsStream("/update/node-signed-manifest.pub")) {
            env = new String(a.readAllBytes(), StandardCharsets.UTF_8);
            pub = new String(b.readAllBytes(), StandardCharsets.US_ASCII).trim();
        }
        UpdateClient c = new UpdateClient(URI.create("https://hmicdn.maramat.cz/updates/manifest.json"),
                UpdateClient.publicKeyFromHex(pub), tmp.resolve("s"), tmp.resolve("d"), Clock.fixed(NOW, ZoneOffset.UTC));
        UpdateManifest m = c.verifyEnvelope(env);
        UpdateManifest.Artifact a = m.product("maraflow").files().get("windows-x64");
        assertEquals("1.1.0", m.product("maraflow").version());
        assertEquals(URI.create("https://hmicdn.maramat.cz/updates/maraflow/1.1.0/MaraFlow-1.1.0-Setup.exe"), a.url());
        assertEquals(6, a.size());
        assertThrows(IOException.class, () -> c.verifyEnvelope(env.replace("Fixture", "Fixtur3")));
    }

    @Test
    void versionHelpers() {
        assertEquals("1.0.0", UpdateManifest.firmwareVersionString(0x00010000));
        assertEquals("2.3.17", UpdateManifest.firmwareVersionString((2 << 16) | (3 << 8) | 17));
        assertTrue(UpdateManifest.compareVersions("1.10.0", "1.9.9") > 0);
        assertTrue(UpdateManifest.compareVersions("1.0.0", "1.0") == 0);
        assertTrue(UpdateManifest.compareVersions("garbage", "0.0.1") < 0);
        assertEquals("firmware-0407", FirmwareCheck.productId(0x0407));
    }

    @Test
    void jsonRejectsDuplicateKeysAndTrailingData() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":1,\"a\":2}"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":null,\"a\":2}"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{} x"));
        assertEquals(Map.of("a", "é\n"), Json.parse("{\"a\":\"\\u00e9\\n\"}"));
    }
}
