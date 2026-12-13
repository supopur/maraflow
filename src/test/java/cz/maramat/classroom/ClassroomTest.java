package cz.maramat.classroom;

import cz.maramat.io.MflProjectSerializer;
import cz.maramat.model.AuditEntry;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.Project;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClassroomTest {

    private static final char[] PASS = "correct horse battery staple".toCharArray();

    @TempDir Path tmp;
    private Classroom teacher;
    private Classroom pc07;
    private Classroom pc08;
    private String code;

    @BeforeEach
    void setUp() throws IOException {
        teacher = new Classroom(tmp.resolve("teacher"), () -> MachineId.fromParts("guid-teacher", "TEACHER"));
        pc07 = new Classroom(tmp.resolve("pc07"), () -> MachineId.fromParts("guid-07", "PC-07"));
        pc08 = new Classroom(tmp.resolve("pc08"), () -> MachineId.fromParts("guid-07", "PC-08")); // cloned image
        code = teacher.createClassroom("Room 214", PASS);
        pc07.join(code, PASS, Classroom.Role.STATION, "");
        pc08.join(code, PASS, Classroom.Role.STATION, "");
    }

    @AfterEach
    void tearDown() {
        Classroom.install(null);
    }

    private File saveProtectedOn(Classroom station, String name) throws IOException {
        Classroom.install(station);
        Project p = new Project(name, "Duino - S", IecLanguage.ST, 2);
        p.setProtectedProject(true);
        p.getAuditTrail().add(station.auditEntry("created"));
        File f = tmp.resolve(name + ".mfl").toFile();
        MflProjectSerializer.saveProject(p, f);
        return f;
    }

    private Project openOn(Classroom pc, File f) throws IOException {
        Classroom.install(pc);
        return MflProjectSerializer.loadProject(f);
    }

    @Test
    void classroomCodeRoundTripsAndCatchesAWrongPassphrase() {
        assertEquals(17, code.length());
        assertThrows(IllegalArgumentException.class,
                () -> new Classroom(tmp.resolve("x"), () -> "m").join(code, "wrong passphrase!".toCharArray(), Classroom.Role.STATION, ""));
        assertThrows(IllegalArgumentException.class, () -> ClassroomCrypto.saltFromCode("ABC"));
        assertTrue(ClassroomCrypto.codeMatches(code.toLowerCase().replace("-", " "),
                ClassroomCrypto.deriveClassroomKey(PASS, ClassroomCrypto.saltFromCode(code))));
    }

    @Test
    void protectedProjectOpensOnItsStationAndTheTeacherOnly() throws IOException {
        File f = saveProtectedOn(pc07, "test1");
        assertTrue(ClassroomCrypto.isSealed(Files.readAllBytes(f.toPath())));
        assertFalse(Files.readString(f.toPath(), java.nio.charset.StandardCharsets.ISO_8859_1).contains("test1"));

        Project own = openOn(pc07, f);
        assertTrue(own.isProtectedProject());
        assertNull(own.getProtectedOwnerMachine());

        IOException other = assertThrows(IOException.class, () -> openOn(pc08, f));
        assertEquals(Classroom.NOT_A_PROJECT, other.getMessage());

        Classroom home = new Classroom(tmp.resolve("home"), () -> MachineId.fromParts("guid-home", "HOME"));
        assertThrows(IOException.class, () -> openOn(home, f));

        Project atTeacher = openOn(teacher, f);
        assertEquals(pc07.machineId(), atTeacher.getProtectedOwnerMachine());
    }

    @Test
    void teacherSavesItBackForTheStudentsWorkstation() throws IOException {
        File f = saveProtectedOn(pc07, "graded");
        Project atTeacher = openOn(teacher, f);
        atTeacher.setDescription("Checked: 9/10");
        MflProjectSerializer.saveProject(atTeacher, f);

        Project back = openOn(pc07, f);
        assertEquals("Checked: 9/10", back.getDescription());
        List<String> events = back.getAuditTrail().stream().map(AuditEntry::event).toList();
        assertEquals(List.of("created", "saved", "opened (teacher)", "saved (teacher)", "opened"), events);
    }

    @Test
    void editedOrForgedBytesAreRejected() throws IOException {
        File f = saveProtectedOn(pc07, "tamper");
        byte[] data = Files.readAllBytes(f.toPath());
        data[data.length - 5] ^= 1;
        Files.write(f.toPath(), data);
        assertThrows(IOException.class, () -> openOn(pc07, f));
        assertThrows(IOException.class, () -> openOn(teacher, f));
    }

    @Test
    void keyFileCopiedToAnotherPcLeavesItNotSetUp() throws IOException {
        Path homeDir = tmp.resolve("home");
        Files.createDirectories(homeDir);
        Files.copy(pc07.keyFile(), homeDir.resolve("station.key"));
        Classroom home = new Classroom(homeDir, () -> MachineId.fromParts("guid-home", "HOME"));
        assertFalse(home.isEnrolled());
    }

    @Test
    void plainProjectsStayPlainOnAClassroomPc() throws IOException {
        Classroom.install(pc07);
        Project p = new Project("plain", "Duino - S", IecLanguage.FBD, 2);
        File f = tmp.resolve("plain.mfl").toFile();
        MflProjectSerializer.saveProject(p, f);
        assertFalse(ClassroomCrypto.isSealed(Files.readAllBytes(f.toPath())));
        assertFalse(openOn(pc08, f).isProtectedProject());
    }

    @Test
    void passphraseCheckAndLeave() throws IOException {
        assertTrue(pc07.checkPassphrase(PASS));
        assertFalse(pc07.checkPassphrase("nope nope nope".toCharArray()));
        assertTrue(teacher.checkPassphrase(PASS));
        pc07.leave();
        assertFalse(pc07.isEnrolled());
    }
}
