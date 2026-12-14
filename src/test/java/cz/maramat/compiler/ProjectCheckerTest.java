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
    void secondDisplayDriverWarnsOnSamePinsAndErrorsOnDifferentPins() {
        add("IO.CH455G");
        assertTrue(problems("Hardware").isEmpty());
        BlockInstance second = add("IO.CH455G");
        List<Problem> warn = problems("Hardware");
        assertEquals(1, warn.size());
        assertEquals(Problem.Severity.WARNING, warn.getFirst().severity());
        assertEquals(2, warn.getFirst().locations().size());

        second.getCustomProperties().put("SclPin", "DIO6");
        List<Problem> err = problems("Hardware");
        assertEquals(1, err.size());
        assertEquals(Problem.Severity.ERROR, err.getFirst().severity());
        assertEquals(2, err.getFirst().locations().size());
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
        assertTrue(p.stream().anyMatch(pr -> pr.severity() == Problem.Severity.ERROR
                && pr.message().contains("share I2C address 0x44")), p.toString());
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

    @Test
    void restLimitsAndLengthsAreErrors() {
        BlockInstance r1 = add("Comm.REST.RestGet");
        r1.getCustomProperties().put("EndpointUrl", "http://example.com/" + "a".repeat(115));
        r1.getCustomProperties().put("JsonKey", "k".repeat(33));
        List<Problem> restProbs = problems("REST");
        assertEquals(2, restProbs.size(), restProbs.toString());
        assertTrue(restProbs.stream().allMatch(p -> p.severity() == Problem.Severity.ERROR));

        r1.getCustomProperties().put("EndpointUrl", "http://192.168.1.100/api/val");
        r1.getCustomProperties().put("JsonKey", "value");
        assertTrue(problems("REST").isEmpty());

        for (int i = 0; i < 4; i++) {
            add(i % 2 == 0 ? "Comm.REST.RestGet" : "Comm.REST.RestPost");
        }
        List<Problem> hw = problems("Hardware");
        assertEquals(1, hw.size(), hw.toString());
        assertEquals(Problem.Severity.ERROR, hw.getFirst().severity());
        assertEquals(1, hw.getFirst().locations().size());
    }

    @Test
    void moreThanSixteenDistinctModbusRtuRequestsIsError() {
        for (int i = 0; i < 16; i++) {
            add("Comm.ModbusRTU.MbRtuRead").getCustomProperties().put("RegisterAddress", Integer.toString(i));
        }
        // Duplicate of an existing descriptor/register pair does not exceed 16 distinct requests.
        add("Comm.ModbusRTU.MbRtuRead").getCustomProperties().put("RegisterAddress", "0");
        assertTrue(problems("Modbus").isEmpty(), problems("Modbus").toString());

        // 17th distinct pair triggers an ERROR.
        add("Comm.ModbusRTU.MbRtuRead").getCustomProperties().put("RegisterAddress", "16");
        List<Problem> p = problems("Modbus");
        assertEquals(1, p.size(), p.toString());
        assertEquals(Problem.Severity.ERROR, p.getFirst().severity());
    }

    @Test
    void unsupportedSensorI2cAddressesAreErrors() {
        add("Comm.I2C.SHT40").getCustomProperties().put("DeviceAddressHex", "0x46");
        add("Comm.I2C.TMP75").getCustomProperties().put("DeviceAddressHex", "0x47");
        add("Comm.I2C.BME280").getCustomProperties().put("DeviceAddressHex", "0x75");
        List<Problem> p = problems("I2C");
        assertEquals(3, p.size(), p.toString());
        assertTrue(p.stream().allMatch(pr -> pr.severity() == Problem.Severity.ERROR));
    }
}
