package cz.maramat.classroom;

import cz.maramat.Main;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Development only (lives in the test sources, so it never ships): runs MaraFlow as one of several
 * simulated classroom PCs on a single machine. Each simulated PC gets its own machine ID, its own
 * classroom key folder and its own home folder (settings, recent files, default save location).
 * All of them see {@code shared/} in their home, standing in for a USB stick or a network share.
 *
 * <pre>
 * ClassroomSim setup TEACHER PC-01 PC-02 PC-03   first name is the teacher PC, the rest are stations
 * ClassroomSim PC-01                             runs MaraFlow as PC-01
 * ClassroomSim PC-01 --classroom-setup           runs the setup tool as PC-01
 * </pre>
 *
 * Use {@code classroom-sim.sh} in the project root rather than calling this directly.
 */
public final class ClassroomSim {

    static final String PASSPHRASE = "classroom sim passphrase";

    private ClassroomSim() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.println("Usage: ClassroomSim setup TEACHER STATION... | ClassroomSim PC [MaraFlow args]");
            System.exit(2);
        }
        Path root = Path.of(System.getProperty("classroom.sim.root", "target/classroom-sim")).toAbsolutePath();
        if (args[0].equals("setup")) {
            setup(root, Arrays.copyOfRange(args, 1, args.length));
        } else {
            launch(root, args[0], Arrays.copyOfRange(args, 1, args.length));
        }
    }

    static Classroom classroomFor(Path root, String pc) {
        return new Classroom(root.resolve(pc).resolve("classroom"), () -> MachineId.fromParts("sim-" + pc, pc));
    }

    private static void setup(Path root, String[] pcs) throws IOException {
        if (pcs.length == 0) throw new IllegalArgumentException("Name the teacher PC first, then the stations");
        Files.createDirectories(root.resolve("shared"));
        String code = classroomFor(root, pcs[0]).createClassroom("Sim room", PASSPHRASE.toCharArray());
        System.out.println(pcs[0] + ": teacher PC");
        for (int i = 1; i < pcs.length; i++) {
            classroomFor(root, pcs[i]).join(code, PASSPHRASE.toCharArray(), Classroom.Role.STATION, "Sim room");
            System.out.println(pcs[i] + ": student workstation");
        }
        System.out.println("Classroom code: " + code);
        System.out.println("Passphrase:     " + PASSPHRASE);
    }

    private static void launch(Path root, String pc, String[] mainArgs) throws Exception {
        Path home = root.resolve(pc).resolve("home");
        Files.createDirectories(home);
        Path shared = root.resolve("shared");
        Files.createDirectories(shared);
        Path link = home.resolve("shared");
        if (!Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Files.createSymbolicLink(link, shared);
        }

        Classroom classroom = classroomFor(root, pc);
        Classroom.install(classroom);
        String role = switch (classroom.role()) {
            case TEACHER -> "teacher";
            case STATION -> "student";
            case NONE -> "not set up";
        };
        // Before anything reads settings: keeps each simulated PC's settings and files apart.
        System.setProperty("user.home", home.toString());
        System.setProperty("user.name", (classroom.role() == Classroom.Role.TEACHER ? "teacher-" : "student-") + pc.toLowerCase());
        System.setProperty("maraflow.titleSuffix", "SIM " + pc + " - " + role);
        Main.main(mainArgs);
    }
}
