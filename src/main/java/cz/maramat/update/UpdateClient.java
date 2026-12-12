package cz.maramat.update;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.LongConsumer;

/**
 * Reads the update channel at hmicdn.maramat.cz/updates/. The server and the network are not trusted:
 * a manifest counts only if its Ed25519 signature matches the public key built into the app
 * ({@code /update-signing.pub}), it has not expired, and it is not older than one seen before; a
 * downloaded file counts only if its size and sha256 match that manifest.
 */
public final class UpdateClient {

    public static final URI DEFAULT_URL = URI.create("https://hmicdn.maramat.cz/updates/manifest.json");
    private static final byte[] SIGN_PREFIX = "MARAUPD1\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ED25519_SPKI_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");
    private static final int MAX_MANIFEST_BYTES = 1 << 20;

    private final URI manifestUrl;
    private final PublicKey key;
    private final Path stateDir;
    private final Path downloadDir;
    private final Clock clock;
    private final HttpClient http;
    private volatile UpdateManifest current;

    public UpdateClient(URI manifestUrl, PublicKey key, Path stateDir, Path downloadDir, Clock clock) {
        this.manifestUrl = manifestUrl;
        this.key = key;
        this.stateDir = stateDir;
        this.downloadDir = downloadDir;
        this.clock = clock;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * The client for an installed app, or null when this build has no update key (a dev build). The
     * channel URL can be overridden with -Dmaramat.update.url for testing.
     */
    public static UpdateClient forApp(String appName, Path configDir) {
        PublicKey k;
        try (InputStream in = UpdateClient.class.getResourceAsStream("/update-signing.pub")) {
            if (in == null) return null;
            k = publicKeyFromHex(new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim());
        } catch (IOException | IllegalArgumentException | GeneralSecurityException e) {
            System.err.println("Update key unusable: " + e.getMessage());
            return null;
        }
        String override = System.getProperty("maramat.update.url");
        URI url = override != null && !override.isBlank() ? URI.create(override.trim()) : DEFAULT_URL;
        Path downloads = Path.of(System.getProperty("java.io.tmpdir"), "maramat-updates", appName.toLowerCase(Locale.ROOT));
        return new UpdateClient(url, k, configDir.resolve("updates"), downloads, Clock.systemUTC());
    }

    public static PublicKey publicKeyFromHex(String hex) throws GeneralSecurityException {
        byte[] raw = HexFormat.of().parseHex(hex);
        if (raw.length != 32) throw new GeneralSecurityException("Ed25519 public key must be 32 bytes");
        byte[] spki = new byte[ED25519_SPKI_PREFIX.length + 32];
        System.arraycopy(ED25519_SPKI_PREFIX, 0, spki, 0, ED25519_SPKI_PREFIX.length);
        System.arraycopy(raw, 0, spki, ED25519_SPKI_PREFIX.length, 32);
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(spki));
    }

    /** The version of the running app as jpackage stamped it, or null when not run from an installed image. */
    public static String installedAppVersion() {
        String v = System.getProperty("jpackage.app-version");
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** The installed version for titles and About boxes; {@code fallback} in a dev build. */
    public static String displayVersion(String fallback) {
        String v = installedAppVersion();
        return v != null ? v : fallback;
    }

    /** windows-x64, macos-aarch64, macos-x64 or linux-x64: the file key for this machine's installer. */
    public static String platformKey() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String a = arch.contains("aarch64") || arch.contains("arm64") ? "aarch64" : "x64";
        if (os.contains("win")) return "windows-" + a;
        if (os.contains("mac")) return "macos-" + a;
        return "linux-" + a;
    }

    /** Downloads, checks and returns the manifest, and remembers it. */
    public UpdateManifest fetch() throws IOException {
        HttpRequest req = HttpRequest.newBuilder(manifestUrl)
                .timeout(Duration.ofSeconds(20))
                .header("Cache-Control", "no-cache")
                .GET().build();
        byte[] body;
        try {
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = res.body()) {
                if (res.statusCode() == 404) throw new IOException("no updates have been published yet");
                if (res.statusCode() != 200) throw new IOException("update server answered HTTP " + res.statusCode());
                body = in.readNBytes(MAX_MANIFEST_BYTES + 1);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
        if (body.length > MAX_MANIFEST_BYTES) throw new IOException("update manifest too large");
        UpdateManifest m = verifyEnvelope(new String(body, StandardCharsets.UTF_8));
        Properties st = loadState();
        long lastSeq = parseLong(st.getProperty("lastSeq"));
        if (m.seq() < lastSeq) {
            throw new IOException("the update server sent an older manifest than before (possible replay)");
        }
        if (m.seq() > lastSeq) {
            st.setProperty("lastSeq", Long.toString(m.seq()));
            saveState(st);
        }
        st.setProperty("lastCheck", clock.instant().toString());
        saveState(st);
        current = m;
        return m;
    }

    /** The manifest from the last successful {@link #fetch()} in this run, or null. Never blocks. */
    public UpdateManifest current() {
        UpdateManifest m = current;
        return m != null && clock.instant().isBefore(m.expires()) ? m : null;
    }

    /** Fetches in the background; failures are ignored (the next check tries again). */
    public void refreshInBackground() {
        Thread.ofVirtual().name("update-check").start(() -> {
            try {
                fetch();
            } catch (Exception e) {
                System.err.println("Update check failed: " + e.getMessage());
            }
        });
    }

    UpdateManifest verifyEnvelope(String text) throws IOException {
        Map<String, Object> env;
        String payload;
        byte[] sig;
        try {
            env = Json.object(Json.parse(text), "envelope");
            payload = Json.string(env, "payload");
            sig = HexFormat.of().parseHex(Json.string(env, "sig"));
        } catch (IllegalArgumentException e) {
            throw new IOException("update manifest is malformed: " + e.getMessage());
        }
        try {
            Signature v = Signature.getInstance("Ed25519");
            v.initVerify(key);
            v.update(SIGN_PREFIX);
            v.update(payload.getBytes(StandardCharsets.UTF_8));
            if (sig.length != 64 || !v.verify(sig)) throw new IOException("update manifest signature is invalid");
        } catch (GeneralSecurityException e) {
            throw new IOException("update manifest signature is invalid: " + e.getMessage());
        }
        UpdateManifest m;
        try {
            m = UpdateManifest.parse(payload, manifestUrl);
        } catch (RuntimeException e) {
            throw new IOException("update manifest is malformed: " + e.getMessage());
        }
        Instant now = clock.instant();
        if (!now.isBefore(m.expires())) throw new IOException("update manifest expired on " + m.expires());
        return m;
    }

    /**
     * Downloads an artifact (or reuses an earlier verified download) and returns its path. The file is
     * only moved into place after its size and sha256 match; call {@link #verifyFile} again right before
     * running it.
     */
    public Path download(UpdateManifest.Artifact a, LongConsumer progressBytes) throws IOException {
        Files.createDirectories(downloadDir);
        Path dest = downloadDir.resolve(a.sha256().substring(0, 12) + "-" + a.fileName());
        if (Files.isRegularFile(dest) && verifyFile(dest, a)) return dest;
        Path tmp = Files.createTempFile(downloadDir, "dl-", ".part");
        try {
            HttpRequest req = HttpRequest.newBuilder(a.url()).timeout(Duration.ofMinutes(10)).GET().build();
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(tmp)) {
                if (res.statusCode() != 200) throw new IOException("download failed: HTTP " + res.statusCode());
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > a.size()) throw new IOException("download is larger than the manifest says");
                    md.update(buf, 0, n);
                    out.write(buf, 0, n);
                    if (progressBytes != null) progressBytes.accept(total);
                }
            }
            if (total != a.size()) throw new IOException("download is incomplete (" + total + " of " + a.size() + " bytes)");
            if (!HexFormat.of().formatHex(md.digest()).equals(a.sha256())) {
                throw new IOException("downloaded file does not match the signed manifest (sha256)");
            }
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return dest;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("download interrupted");
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public static boolean verifyFile(Path p, UpdateManifest.Artifact a) throws IOException {
        if (Files.size(p) != a.size()) return false;
        try (InputStream in = Files.newInputStream(p)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest()).equals(a.sha256());
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage());
        }
    }

    // --- small persistent state: last manifest seq, skipped versions, auto-check switch ---

    public boolean isAutoCheck() {
        return !"false".equals(loadState().getProperty("autoCheck"));
    }

    public void setAutoCheck(boolean on) {
        Properties st = loadState();
        st.setProperty("autoCheck", Boolean.toString(on));
        saveState(st);
    }

    public boolean isSkipped(String productId, String version) {
        return version.equals(loadState().getProperty("skip." + productId));
    }

    public void skip(String productId, String version) {
        Properties st = loadState();
        st.setProperty("skip." + productId, version);
        saveState(st);
    }

    private synchronized Properties loadState() {
        Properties p = new Properties();
        Path f = stateDir.resolve("update-state.properties");
        if (Files.isRegularFile(f)) {
            try (InputStream in = Files.newInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
        return p;
    }

    private synchronized void saveState(Properties p) {
        try {
            Files.createDirectories(stateDir);
            Path tmp = stateDir.resolve("update-state.properties.tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                p.store(out, "MaraFlow/Maraview update state");
            }
            Files.move(tmp, stateDir.resolve("update-state.properties"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("Could not save update state: " + e.getMessage());
        }
    }

    private static long parseLong(String s) {
        try {
            return s == null ? 0L : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
