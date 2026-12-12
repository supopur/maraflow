package cz.maramat.model.params;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockParamsTest {

    @Test
    void pinParametersAreListsFromThePinMap() {
        ParamSpec coil = BlockParams.spec("IO.StepperCoil", "CoilA");
        assertEquals(ParamKind.DIGITAL_OUTPUT, coil.kind());
        assertNull(BlockParams.validate(coil, "DO4", Map.of()));
        assertNotNull(BlockParams.validate(coil, "DO8", Map.of()), "DIO8 does not exist on the target");
        assertEquals(ParamKind.MCU_PIN, BlockParams.spec("Comm.SPI.SPITransfer", "CsPin").kind());
        assertEquals(ParamKind.DIO, BlockParams.spec("Comm.DS18B20.DS18B20Read", "OneWirePin").kind());
    }

    @Test
    void pwmChannelOptionsFollowPwmMode() {
        ParamSpec ch = BlockParams.spec("IO.PWM", "Channel");
        assertNull(BlockParams.validate(ch, "PWM4", Map.of("PwmMode", "Hardware Timer")));
        assertNotNull(BlockParams.validate(ch, "PWM4", Map.of("PwmMode", "Software PWM")));
        assertNull(BlockParams.validate(ch, "SOFTPWM2", Map.of("PwmMode", "Software PWM")));
    }

    @Test
    void numbersUseTheCompilerRanges() {
        ParamSpec slave = BlockParams.spec("Comm.ModbusRTU.MbRtuRead", "SlaveId");
        assertNull(BlockParams.validate(slave, "247", Map.of()));
        assertEquals("Maximum is 247", BlockParams.validate(slave, "248", Map.of()));
        assertEquals("Whole number expected", BlockParams.validate(slave, "x", Map.of()));
        ParamSpec restTimeout = BlockParams.spec("Comm.REST.RestGet", "TimeoutMs");
        assertEquals(100.0, restTimeout.min());
    }

    @Test
    void legacyValuesMapToStoredOptions() {
        assertEquals("Pulse Width (us)", BlockParams.canonical(BlockParams.spec("Main.Execution.Interrupt", "CaptureMode"), "PULSE_WIDTH", Map.of()));
        assertEquals("DI3", BlockParams.canonical(BlockParams.spec("Main.Execution.Interrupt", "InterruptSource"), "EXTI_DI3", Map.of()));
        assertEquals("0x76", BlockParams.canonical(BlockParams.spec("Comm.I2C.BME280", "DeviceAddressHex"), "0x76 (SDO=GND)", Map.of()));
        assertEquals("MIR - Modbus Input Register",
                BlockParams.canonical(BlockParams.spec("Comm.ModbusRTU.MbRtuRead", "RegisterType"), "MIR", Map.of()));
        assertEquals("TON On-Delay", BlockParams.labelOf(BlockParams.spec("Main.Timers.Timer", "TimerMode"), "TON (On-Delay)", Map.of()));
    }

    @Test
    void formatsAreChecked() {
        assertNull(BlockParams.validate(BlockParams.spec("Main.Timers.WeeklySchedule", "OnTime"), "07:30", Map.of()));
        assertNotNull(BlockParams.validate(BlockParams.spec("Main.Timers.WeeklySchedule", "OnTime"), "25:00", Map.of()));
        assertNotNull(BlockParams.validate(BlockParams.spec("Comm.ModbusTCP.MbTcpRead", "RemoteIP"), "192.168.1.300", Map.of()));
        assertNotNull(BlockParams.validate(BlockParams.spec("Comm.I2C.I2CRead", "DeviceAddressHex"), "0x80", Map.of()));
    }

    @Test
    void enabledBySibling() {
        ParamSpec coilE = BlockParams.spec("IO.StepperCoil", "CoilE");
        assertTrue(coilE.isEnabledBy("5"));
        assertTrue(!coilE.isEnabledBy("4"));
    }

    @Test
    void physicalPinsUnifyNames() {
        assertEquals("DIO4", BlockParams.physicalPin("DO4"));
        assertEquals("DIO4", BlockParams.physicalPin("PWM4"));
        assertEquals("DIO4", BlockParams.physicalPin("PD12"));
        assertEquals("AI1", BlockParams.physicalPin("AI1"));
        assertNull(BlockParams.physicalPin("None"));
        assertEquals("PD12", BlockParams.mcuPin("DI4"));
    }
}
