package cz.maramat.classroom;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stable identifier for this workstation: the OS installation ID (Windows MachineGuid, Linux
 * machine-id, macOS IOPlatformUUID) hashed together with the host name. The host name is mixed
 * in because classroom PCs cloned from one image without sysprep share the same MachineGuid.
 */
public final class MachineId {

    private MachineId() {}

    /** The 32-hex-digit machine ID, or null when the OS gives no installation ID. */
    public static String compute() {
        String raw = osInstallationId();
        if (raw == null || raw.isBlank()) return null;
        return fromParts(raw, hostName());
    }

    static String fromParts(String installationId, String hostName) {
        String host = hostName == null ? "" : hostName.trim().toLowerCase(Locale.ROOT);
        byte[] digest = ClassroomCrypto.sha256("maraflow-machine-v1|" + installationId.trim().toLowerCase(Locale.ROOT) + "|" + host);
        return ClassroomCrypto.hex(digest).substring(0, 32);
    }

    private static String osInstallationId() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                String out = run("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid");
                Matcher m = Pattern.compile("MachineGuid\\s+REG_SZ\\s+(\\S+)").matcher(out);
                return m.find() ? m.group(1) : null;
            }
            if (os.contains("mac")) {
                String out = run("ioreg", "-rd1", "-c", "IOPlatformExpertDevice");
                Matcher m = Pattern.compile("\"IOPlatformUUID\"\\s*=\\s*\"([^\"]+)\"").matcher(out);
                return m.find() ? m.group(1) : null;
            }
            for (String p : new String[]{"/etc/machine-id", "/var/lib/dbus/machine-id"}) {
                Path path = Path.of(p);
                if (Files.isReadable(path)) {
                    String id = Files.readString(path).trim();
                    if (!id.isEmpty()) return id;
                }
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        return null;
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "";
        }
    }

    private static String run(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        byte[] out;
        try (InputStream in = p.getInputStream()) {
            out = in.readAllBytes();
        }
        if (!p.waitFor(5, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return "";
        }
        return new String(out, StandardCharsets.UTF_8);
    }
}
