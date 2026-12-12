package cz.maramat.update;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The signed update manifest (maraview cdn/updates/release.mjs writes it). Only ever built from a payload
 * whose signature {@link UpdateClient} has already checked.
 */
public record UpdateManifest(long seq, Instant issued, Instant expires, Map<String, Product> products) {

    private static final Pattern VERSION = Pattern.compile("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9._-]+");

    /** One downloadable file; its sha256 is what makes it trusted. */
    public record Artifact(URI url, String sha256, long size) {
        public String fileName() {
            String p = url.getPath();
            return p.substring(p.lastIndexOf('/') + 1);
        }
    }

    /** A product's current release. Firmware products also carry the PLC model id. */
    public record Product(String id, String name, String version, String notes, int model, Map<String, Artifact> files) {}

    public Product product(String id) {
        return products.get(id);
    }

    static UpdateManifest parse(String payload, URI base) {
        Map<String, Object> root = Json.object(Json.parse(payload), "manifest");
        if (Json.integer(root, "format") != 1) throw new IllegalArgumentException("unsupported manifest format");
        Instant issued = Instant.parse(Json.string(root, "issued"));
        Instant expires = Instant.parse(Json.string(root, "expires"));
        Map<String, Product> products = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : Json.object(root.get("products"), "products").entrySet()) {
            Map<String, Object> p = Json.object(e.getValue(), e.getKey());
            String version = Json.string(p, "version");
            if (!VERSION.matcher(version).matches()) throw new IllegalArgumentException("bad version " + version);
            Map<String, Artifact> files = new LinkedHashMap<>();
            for (Map.Entry<String, Object> f : Json.object(p.get("files"), "files").entrySet()) {
                Map<String, Object> a = Json.object(f.getValue(), f.getKey());
                String sha = Json.string(a, "sha256");
                long size = Json.integer(a, "size");
                URI url = base.resolve(Json.string(a, "url"));
                String scheme = url.getScheme() == null ? "" : url.getScheme();
                if (!SHA256.matcher(sha).matches()) throw new IllegalArgumentException("bad sha256 for " + f.getKey());
                if (size <= 0 || size > 1L << 30) throw new IllegalArgumentException("bad size for " + f.getKey());
                if (!scheme.equals("https") && !scheme.equals("http")) throw new IllegalArgumentException("bad url for " + f.getKey());
                Artifact art = new Artifact(url, sha, size);
                if (!FILE_NAME.matcher(art.fileName()).matches()) throw new IllegalArgumentException("bad file name for " + f.getKey());
                files.put(f.getKey(), art);
            }
            int model = p.get("model") instanceof Long l ? l.intValue() : -1;
            products.put(e.getKey(), new Product(e.getKey(), Json.optString(p, "name"), version,
                    Json.optString(p, "notes"), model, Map.copyOf(files)));
        }
        return new UpdateManifest(Json.integer(root, "seq"), issued, expires, Map.copyOf(products));
    }

    /** Compares "x.y.z" versions numerically; anything unparsable sorts lowest. */
    public static int compareVersions(String a, String b) {
        int[] x = parseVersion(a), y = parseVersion(b);
        for (int k = 0; k < 3; k++) {
            if (x[k] != y[k]) return Integer.compare(x[k], y[k]);
        }
        return 0;
    }

    static int[] parseVersion(String v) {
        int[] out = {-1, -1, -1};
        if (v == null) return out;
        String[] parts = v.trim().split("\\.");
        for (int k = 0; k < 3 && k < parts.length; k++) {
            try {
                out[k] = Integer.parseInt(parts[k].replaceAll("[^0-9].*$", ""));
            } catch (NumberFormatException ignored) {
                return new int[]{-1, -1, -1};
            }
        }
        for (int k = parts.length; k < 3; k++) out[k] = 0;
        return out;
    }

    /** GET_INFO's fwVersion is (major << 16) | (minor << 8) | patch. */
    public static String firmwareVersionString(int fwVersion) {
        return ((fwVersion >>> 16) & 0xFFFF) + "." + ((fwVersion >>> 8) & 0xFF) + "." + (fwVersion & 0xFF);
    }
}
