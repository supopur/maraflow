package cz.maramat.classroom;

import cz.maramat.model.AuditEntry;
import cz.maramat.settings.OsPaths;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Classroom mode for this workstation. A PC is either not set up (MaraFlow behaves exactly like
 * the normal edition), a student station (holds only its own station key), or a teacher PC (holds
 * the classroom key, so it can open every station's protected projects).
 *
 * <p>The key is kept in one small file, encrypted under the machine ID, so copying it to another
 * PC leaves that PC not set up.
 */
public final class Classroom {

    public enum Role { NONE, STATION, TEACHER }

    /** Shown for every protected file this PC may not open: no hint at why. */
    public static final String NOT_A_PROJECT = "The file is not a valid MaraFlow project.";

    private static final byte[] KEY_MAGIC = {'M', 'F', 'L', 'K'};
    private static final int KEY_VERSION = 1;
    private static final String KEY_FILE = "station.key";

    private static volatile Classroom current;

    private final Path dir;
    private final Supplier<String> machineIdSupplier;
    private boolean loaded;
    private String machineId;
    private Role role = Role.NONE;
    private byte[] salt;
    /** Station: its station key. Teacher: the classroom key. */
    private byte[] key;
    private String label = "";

    public Classroom(Path dir, Supplier<String> machineIdSupplier) {
        this.dir = dir;
        this.machineIdSupplier = machineIdSupplier;
    }

    public static Classroom current() {
        Classroom c = current;
        if (c == null) {
            synchronized (Classroom.class) {
                if (current == null) current = new Classroom(defaultDir(), MachineId::compute);
                c = current;
            }
        }
        return c;
    }

    /** Replaces the process-wide instance (tests, and the setup tool after a change). */
    public static void install(Classroom classroom) {
        current = classroom;
    }

    /** Per-machine, so every student account on the PC shares one setup. */
    public static Path defaultDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String pd = System.getenv("ProgramData");
            return Path.of(pd != null && !pd.isBlank() ? pd : "C:\\ProgramData", "Maramat", "MaraFlow", "classroom");
        }
        if (os.contains("mac")) {
            return Path.of("/Users/Shared/Maramat/MaraFlow/classroom");
        }
        Path system = Path.of("/var/lib/maramat/maraflow/classroom");
        if (Files.isDirectory(system)) return system;
        return OsPaths.getConfigDir("MaraFlow").resolve("classroom");
    }

    // ------------------------------------------------------------------ state

    public synchronized Role role() {
        load();
        return role;
    }

    public boolean isEnrolled() {
        return role() != Role.NONE;
    }

    public boolean isTeacher() {
        return role() == Role.TEACHER;
    }

    public synchronized String label() {
        load();
        return label;
    }

    /** This PC's machine ID, or null when the OS does not provide one. */
    public synchronized String machineId() {
        load();
        return machineId;
    }

    public Path keyFile() {
        return dir.resolve(KEY_FILE);
    }

    /** Teacher only: the code to type at each station next to the passphrase. */
    public synchronized String classroomCode() {
        load();
        if (role != Role.TEACHER) throw new IllegalStateException("Only a teacher PC knows the classroom code");
        return ClassroomCrypto.classroomCode(salt, key);
    }

    // ------------------------------------------------------------------ projects

    /** A protected project opened on this PC. */
    public record Opened(byte[] plaintext, String machineId, boolean ownMachine) {}

    /**
     * Seals a project. {@code forMachine} is the workstation the project belongs to; null means
     * this PC. Only a teacher PC may seal for another workstation (to hand an edited project back).
     */
    public synchronized byte[] seal(byte[] plaintext, String forMachine) throws IOException {
        load();
        if (role == Role.NONE) throw new IOException("Protected projects can only be saved on a classroom workstation.");
        String target = forMachine == null ? machineId : forMachine;
        byte[] stationKey;
        if (target.equals(machineId)) {
            stationKey = ownStationKey();
        } else if (role == Role.TEACHER) {
            stationKey = ClassroomCrypto.stationKey(key, target);
        } else {
            throw new IOException("This protected project belongs to another workstation.");
        }
        return ClassroomCrypto.seal(stationKey, new ClassroomCrypto.SealedHeader(salt, target), plaintext);
    }

    public synchronized Opened unseal(byte[] data) throws IOException {
        load();
        if (role == Role.NONE) throw new IOException(NOT_A_PROJECT);
        try {
            ClassroomCrypto.SealedHeader h = ClassroomCrypto.readHeader(data);
            if (!Arrays.equals(h.classroomSalt(), salt)) throw new IOException(NOT_A_PROJECT);
            boolean own = h.machineId().equals(machineId);
            byte[] stationKey;
            if (own) {
                stationKey = ownStationKey();
            } else if (role == Role.TEACHER) {
                stationKey = ClassroomCrypto.stationKey(key, h.machineId());
            } else {
                throw new IOException(NOT_A_PROJECT);
            }
            return new Opened(ClassroomCrypto.unseal(stationKey, data), h.machineId(), own);
        } catch (IOException e) {
            throw new IOException(NOT_A_PROJECT, e);
        }
    }

    public synchronized AuditEntry auditEntry(String event) {
        load();
        String who = System.getProperty("user.name", "");
        String machine = machineId == null ? "" : machineId.substring(0, 8);
        return new AuditEntry(System.currentTimeMillis(), role == Role.TEACHER ? event + " (teacher)" : event, who, machine);
    }

    // ------------------------------------------------------------------ setup

    /** Makes this PC the teacher PC of a new classroom; returns the code for the stations. */
    public synchronized String createClassroom(String classroomLabel, char[] passphrase) throws IOException {
        requireMachineId();
        byte[] newSalt = ClassroomCrypto.newSalt();
        byte[] classroomKey = ClassroomCrypto.deriveClassroomKey(passphrase, newSalt);
        store(Role.TEACHER, newSalt, classroomKey, classroomLabel);
        return ClassroomCrypto.classroomCode(newSalt, classroomKey);
    }

    /**
     * Joins an existing classroom. A station keeps only its own station key; a second teacher PC
     * (say, the teacher's laptop) keeps the classroom key.
     */
    public synchronized void join(String code, char[] passphrase, Role asRole, String classroomLabel) throws IOException {
        if (asRole == Role.NONE) throw new IllegalArgumentException("role");
        requireMachineId();
        byte[] codeSalt = ClassroomCrypto.saltFromCode(code);
        byte[] classroomKey = ClassroomCrypto.deriveClassroomKey(passphrase, codeSalt);
        if (!ClassroomCrypto.codeMatches(code, classroomKey)) {
            throw new IllegalArgumentException("The passphrase does not match the classroom code.");
        }
        byte[] stored = asRole == Role.TEACHER ? classroomKey : ClassroomCrypto.stationKey(classroomKey, machineId);
        store(asRole, codeSalt, stored, classroomLabel);
    }

    /** True when {@code passphrase} belongs to the classroom this PC is in. */
    public synchronized boolean checkPassphrase(char[] passphrase) {
        load();
        if (role == Role.NONE) return false;
        byte[] classroomKey = ClassroomCrypto.deriveClassroomKey(passphrase, salt);
        byte[] expected = role == Role.TEACHER ? classroomKey : ClassroomCrypto.stationKey(classroomKey, machineId);
        return MessageDigest.isEqual(expected, key);
    }

    /** Takes this PC out of classroom mode. Its protected projects then open only on a teacher PC. */
    public synchronized void leave() throws IOException {
        Files.deleteIfExists(keyFile());
        loaded = false;
    }

    // ------------------------------------------------------------------ internals

    private byte[] ownStationKey() {
        return role == Role.TEACHER ? ClassroomCrypto.stationKey(key, machineId) : key;
    }

    private void requireMachineId() throws IOException {
        load();
        if (machineId == null) throw new IOException("This computer does not report a machine ID, so it cannot join a classroom.");
    }

    private static byte[] wrapKey(String machineId) {
        return ClassroomCrypto.sha256("maraflow-wrap-v1|" + machineId);
    }

    private static byte[] header(Role role, byte[] salt, String label) {
        byte[] l = label.getBytes(StandardCharsets.UTF_8);
        if (l.length > 255) l = Arrays.copyOf(l, 255);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(KEY_MAGIC);
        out.write(KEY_VERSION);
        out.write(role == Role.TEACHER ? 2 : 1);
        out.writeBytes(salt);
        out.write(l.length);
        out.writeBytes(l);
        return out.toByteArray();
    }

    private void store(Role newRole, byte[] newSalt, byte[] newKey, String newLabel) throws IOException {
        String cleanLabel = newLabel == null ? "" : newLabel.trim();
        byte[] head = header(newRole, newSalt, cleanLabel);
        byte[] wrapped = ClassroomCrypto.wrap(wrapKey(machineId), head, newKey);
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".station_", ".tmp");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.writeBytes(head);
            out.writeBytes(wrapped);
            Files.write(tmp, out.toByteArray());
            try {
                Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
            } catch (UnsupportedOperationException ignored) {}
            try {
                Files.move(tmp, keyFile(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, keyFile(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        role = newRole;
        salt = newSalt;
        key = newKey;
        label = cleanLabel;
        loaded = true;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        role = Role.NONE;
        salt = null;
        key = null;
        label = "";
        if (machineId == null) machineId = machineIdSupplier.get();
        if (machineId == null) return;
        try {
            byte[] data = Files.readAllBytes(keyFile());
            int pos = KEY_MAGIC.length;
            if (data.length < pos + 3 + ClassroomCrypto.SALT_LEN
                    || !Arrays.equals(data, 0, pos, KEY_MAGIC, 0, pos)
                    || data[pos++] != KEY_VERSION) {
                return;
            }
            int roleByte = data[pos++];
            byte[] s = Arrays.copyOfRange(data, pos, pos + ClassroomCrypto.SALT_LEN);
            pos += ClassroomCrypto.SALT_LEN;
            int labelLen = data[pos++] & 0xFF;
            if (data.length < pos + labelLen) return;
            String l = new String(data, pos, labelLen, StandardCharsets.UTF_8);
            pos += labelLen;
            byte[] k = ClassroomCrypto.unwrap(wrapKey(machineId), Arrays.copyOf(data, pos), Arrays.copyOfRange(data, pos, data.length));
            role = roleByte == 2 ? Role.TEACHER : Role.STATION;
            salt = s;
            key = k;
            label = l;
        } catch (IOException | RuntimeException e) {
            // Missing, damaged or copied from another PC: this PC is simply not set up.
        }
    }
}
