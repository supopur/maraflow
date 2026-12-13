package cz.maramat.classroom;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The key arithmetic and container format behind classroom mode. Pure functions only: no files,
 * no machine lookups, so every rule here is testable on its own.
 *
 * <pre>
 * classroom key = PBKDF2-SHA256(passphrase, classroom salt)        teacher PC only
 * station key   = HMAC-SHA256(classroom key, "station|" + machine) one per workstation
 * sealed file   = "MFLC" v1 | salt[6] | machineLen[1] | machine | nonce[12] | AES-256-GCM(station key)
 * </pre>
 *
 * Everything before the nonce is authenticated as associated data, so a file cannot be moved to
 * another machine or classroom by editing its header.
 */
public final class ClassroomCrypto {

    static final byte[] FILE_MAGIC = {'M', 'F', 'L', 'C'};
    static final int FILE_VERSION = 1;
    public static final int SALT_LEN = 6;
    private static final int CHECK_LEN = 3;
    private static final int NONCE_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 600_000;
    /** Crockford base32: no I, L, O or U, so a code read aloud or off a screen survives typing. */
    private static final String BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final SecureRandom RNG = new SecureRandom();

    private ClassroomCrypto() {}

    /** The header of a sealed project: which classroom and which workstation it belongs to. */
    public record SealedHeader(byte[] classroomSalt, String machineId) {}

    public static byte[] newSalt() {
        byte[] salt = new byte[SALT_LEN];
        RNG.nextBytes(salt);
        return salt;
    }

    public static byte[] deriveClassroomKey(char[] passphrase, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, 256);
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        }
    }

    public static byte[] stationKey(byte[] classroomKey, String machineId) {
        return hmac(classroomKey, "maraflow-station-v1|" + machineId);
    }

    /**
     * The code typed at each station next to the passphrase. It carries the classroom salt and a
     * short check value, so a mistyped passphrase is caught at setup instead of producing files
     * the teacher can never open.
     */
    public static String classroomCode(byte[] salt, byte[] classroomKey) {
        byte[] raw = new byte[SALT_LEN + CHECK_LEN];
        System.arraycopy(salt, 0, raw, 0, SALT_LEN);
        System.arraycopy(hmac(classroomKey, "maraflow-check-v1"), 0, raw, SALT_LEN, CHECK_LEN);
        String s = base32(raw);
        return s.substring(0, 5) + "-" + s.substring(5, 10) + "-" + s.substring(10);
    }

    /** Returns the salt inside {@code code}, or throws if the code is malformed. */
    public static byte[] saltFromCode(String code) {
        return Arrays.copyOf(decodeCode(code), SALT_LEN);
    }

    /** True when {@code classroomKey} is the key the classroom code was made from. */
    public static boolean codeMatches(String code, byte[] classroomKey) {
        byte[] raw = decodeCode(code);
        byte[] check = Arrays.copyOfRange(hmac(classroomKey, "maraflow-check-v1"), 0, CHECK_LEN);
        return MessageDigest.isEqual(check, Arrays.copyOfRange(raw, SALT_LEN, SALT_LEN + CHECK_LEN));
    }

    public static boolean isSealed(byte[] data) {
        return data.length >= FILE_MAGIC.length
                && Arrays.equals(data, 0, FILE_MAGIC.length, FILE_MAGIC, 0, FILE_MAGIC.length);
    }

    public static byte[] seal(byte[] stationKey, SealedHeader header, byte[] plaintext) throws IOException {
        byte[] aad = encodeHeader(header);
        byte[] nonce = new byte[NONCE_LEN];
        RNG.nextBytes(nonce);
        byte[] ct = gcm(Cipher.ENCRYPT_MODE, stationKey, nonce, aad, plaintext);
        ByteArrayOutputStream out = new ByteArrayOutputStream(aad.length + NONCE_LEN + ct.length);
        out.writeBytes(aad);
        out.writeBytes(nonce);
        out.writeBytes(ct);
        return out.toByteArray();
    }

    public static SealedHeader readHeader(byte[] data) throws IOException {
        return parse(data).header;
    }

    public static byte[] unseal(byte[] stationKey, byte[] data) throws IOException {
        Parsed p = parse(data);
        return gcm(Cipher.DECRYPT_MODE, stationKey, p.nonce, p.aad, p.ciphertext);
    }

    /** AES-GCM with a fresh nonce prepended; used for the key files kept on each workstation. */
    static byte[] wrap(byte[] key, byte[] aad, byte[] plaintext) throws IOException {
        byte[] nonce = new byte[NONCE_LEN];
        RNG.nextBytes(nonce);
        byte[] ct = gcm(Cipher.ENCRYPT_MODE, key, nonce, aad, plaintext);
        return ByteBuffer.allocate(NONCE_LEN + ct.length).put(nonce).put(ct).array();
    }

    static byte[] unwrap(byte[] key, byte[] aad, byte[] wrapped) throws IOException {
        if (wrapped.length < NONCE_LEN + TAG_BITS / 8) throw new IOException("Truncated key data");
        return gcm(Cipher.DECRYPT_MODE, key, Arrays.copyOf(wrapped, NONCE_LEN), aad,
                Arrays.copyOfRange(wrapped, NONCE_LEN, wrapped.length));
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        return HexFormat.of().formatHex(b);
    }

    // ---------------------------------------------------------------------------------------

    private record Parsed(SealedHeader header, byte[] aad, byte[] nonce, byte[] ciphertext) {}

    private static byte[] encodeHeader(SealedHeader h) {
        byte[] machine = h.machineId().getBytes(StandardCharsets.US_ASCII);
        if (machine.length > 255 || h.classroomSalt().length != SALT_LEN) {
            throw new IllegalArgumentException("Bad header");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(FILE_MAGIC);
        out.write(FILE_VERSION);
        out.writeBytes(h.classroomSalt());
        out.write(machine.length);
        out.writeBytes(machine);
        return out.toByteArray();
    }

    private static Parsed parse(byte[] data) throws IOException {
        if (!isSealed(data) || data.length < FILE_MAGIC.length + 2 + SALT_LEN) {
            throw new IOException("Not a protected project");
        }
        int pos = FILE_MAGIC.length;
        if (data[pos++] != FILE_VERSION) throw new IOException("Unsupported protected project version");
        byte[] salt = Arrays.copyOfRange(data, pos, pos + SALT_LEN);
        pos += SALT_LEN;
        int machineLen = data[pos++] & 0xFF;
        if (data.length < pos + machineLen + NONCE_LEN + TAG_BITS / 8) throw new IOException("Truncated protected project");
        String machine = new String(data, pos, machineLen, StandardCharsets.US_ASCII);
        pos += machineLen;
        byte[] aad = Arrays.copyOf(data, pos);
        byte[] nonce = Arrays.copyOfRange(data, pos, pos + NONCE_LEN);
        byte[] ct = Arrays.copyOfRange(data, pos + NONCE_LEN, data.length);
        return new Parsed(new SealedHeader(salt, machine), aad, nonce, ct);
    }

    private static byte[] gcm(int mode, byte[] key, byte[] nonce, byte[] aad, byte[] input) throws IOException {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            c.updateAAD(aad);
            return c.doFinal(input);
        } catch (AEADBadTagException e) {
            throw new IOException("Wrong key or damaged data", e);
        } catch (GeneralSecurityException e) {
            throw new IOException("Encryption failed", e);
        }
    }

    private static byte[] hmac(byte[] key, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) sb.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        return sb.toString();
    }

    private static byte[] decodeCode(String code) {
        String s = code == null ? "" : code.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "")
                .replace('O', '0').replace('I', '1').replace('L', '1');
        int want = SALT_LEN + CHECK_LEN;
        if (s.length() != (want * 8 + 4) / 5) throw new IllegalArgumentException("The classroom code has the wrong length");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (char ch : s.toCharArray()) {
            int v = BASE32.indexOf(ch);
            if (v < 0) throw new IllegalArgumentException("The classroom code contains '" + ch + "'");
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        byte[] raw = out.toByteArray();
        if (raw.length < want) throw new IllegalArgumentException("The classroom code is incomplete");
        return Arrays.copyOf(raw, want);
    }
}
