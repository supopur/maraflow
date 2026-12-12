package cz.maramat.compiler;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.params.BlockParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectCheckerTest {

    private Project project;
    private Page page;
    private int n;

    @BeforeEach
    void setUp() {
        project = new Project();
        project.getPages().clear();
        page = new Page("Main", IecLanguage.FBD);
        project.getPages().add(page);
    }

    private BlockInstance add(String defId) {
        n++;
        BlockInstance b = new BlockInstance(BlockCatalog.getById(defId), "B" + n, n * 10, 5, 3, n * 10);
        page.getBlocks().add(b);
        return b;
    }

    private List<Problem> problems(String category) {
        return ProjectChecker.check(project).stream().filter(p -> p.category().equals(category)).toList();
    }

    @Test
    void emptyProjectIsClean() {
        add("Bool.And");
        assertTrue(ProjectChecker.check(project).isEmpty(), ProjectChecker.check(project).toString());
    }

    @Test
    void secondDisplayDriverWarns() {
        add("IO.CH455G");
        assertTrue(problems("Hardware").isEmpty());
        add("IO.CH455G").getCustomProperties().put("SclPin", "DIO6");
        List<Problem> p = problems("Hardware");
        assertEquals(1, p.size());
        assertEquals(Problem.Severity.WARNING, p.getFirst().severity());
        assertEquals(2, p.getFirst().locations().size());
    }

    @Test
    void outputAndPwmOnOnePinIsAnError() {
        add("IO.OREF").setIoRefChannel("DO4");
        add("IO.PWM").getCustomProperties().put("Channel", "PWM4");
        List<Problem> p = problems("Pins");
        assertEquals(1, p.size(), p.toString());
        assertEquals(Problem.Severity.ERROR, p.getFirst().severity());
    }

    @Test
    void oneWireBusMayBeShared() {
        add("Comm.DS18B20.DS18B20Read").getCustomProperties().put("RomAddress", "AUTO:0");
        add("Comm.DS18B20.DS18B20Read").getCustomProperties().put("RomAddress", "AUTO:1");
        assertTrue(problems("Pins").isEmpty());
        assertTrue(problems("1-Wire").isEmpty());
        add("Comm.DS18B20.DS18B20Read").getCustomProperties().put("RomAddress", "AUTO:1");
        assertEquals(1, problems("1-Wire").size());
    }

    @Test
    void differentSensorsOnOneAddressAreAnError() {
        add("Comm.I2C.SHT40");
        add("Comm.I2C.TMP75").getCustomProperties().put("DeviceAddressHex", "0x44");
        List<Problem> p = problems("I2C");
        assertEquals(1, p.size(), p.toString());
        assertEquals(Problem.Severity.ERROR, p.getFirst().severity());
    }

    @Test
    void sameSensorTwiceWarns() {
        add("Comm.I2C.BME280");
        add("Comm.I2C.BME280");
        List<Problem> p = problems("I2C");
        assertEquals(1, p.size());
        assertEquals(Problem.Severity.WARNING, p.getFirst().severity());
    }

    @Test
    void fifthEncoderIsAnError() {
        String[][] pins = {{"DI4", "DI5"}, {"DI9", "DI10"}, {"DI11", "DI12"}, {"DI13", "DI14"}, {"DI15", "DI16"}};
        for (String[] p : pins) {
            BlockInstance e = add("IO.Encoder");
            e.getCustomProperties().put("EncMode", "SW Polling");
            e.getCustomProperties().put("PinA", p[0]);
            e.getCustomProperties().put("PinB", p[1]);
        }
        List<Problem> p = problems("Hardware");
        assertEquals(1, p.size(), p.toString());
        assertEquals(1, p.getFirst().locations().size());
    }

    @Test
    void interruptsOnOneLineConflict() {
        String a = null;
        String b = null;
        outer:
        for (int i = 0; i < 40; i++) {
            for (int j = i + 1; j < 40; j++) {
                String mi = BlockParams.mcuPin("DI" + i);
                String mj = BlockParams.mcuPin("DI" + j);
                if (mi == null || mj == null || mi.length() < 3 || mj.length() < 3) continue;
                if (mi.substring(2).equals(mj.substring(2)) && mi.charAt(1) != mj.charAt(1)) {
                    a = "DI" + i;
                    b = "DI" + j;
                    break outer;
                }
            }
        }
        if (a == null) return;
        add("Main.Execution.Interrupt").getCustomProperties().put("InterruptSource", a);
        add("Main.Execution.Interrupt").getCustomProperties().put("InterruptSource", b);
        List<Problem> p = problems("Interrupts");
        assertEquals(1, p.size(), p.toString());
        assertEquals(Problem.Severity.ERROR, p.getFirst().severity());
    }

    @Test
    void badParameterIsReported() {
        add("Comm.ModbusRTU.MbRtuRead").getCustomProperties().put("SlaveId", "300");
        List<Problem> p = problems("Parameters");
        assertEquals(1, p.size());
        assertTrue(p.getFirst().message().contains("247"), p.getFirst().message());
    }

    @Test
    void duplicateNamesAreAnError() {
        add("Bool.And").setName("X");
        add("Bool.Or").setName("x");
        assertEquals(1, problems("Names").size());
    }
}
