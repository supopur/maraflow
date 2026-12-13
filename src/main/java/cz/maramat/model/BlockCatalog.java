package cz.maramat.model;

import cz.maramat.model.BlockDefinition.PinSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BlockCatalog {
    private static final Map<String, BlockDefinition> DEFINITIONS = new LinkedHashMap<>();

    static {
        initCatalog();
    }

    private BlockCatalog() {}

    private static PinSpec pin(String shortName, String fullName, DataType type, String defVal) {
        return new PinSpec(shortName, fullName, type, defVal);
    }

    private static PinSpec enPin() {
        return new PinSpec("En", "Enable Execution", DataType.BOOL, "1");
    }

    private static void reg(BlockDefinition def) {
        DEFINITIONS.put(def.getId(), def);
    }

    private static void initCatalog() {
        // 1. Bool
        String[] boolMulti = {"And", "Nand", "Or", "Nor", "Xor", "Xnor"};
        for (String b : boolMulti) {
            reg(new BlockDefinition(
                    "Bool." + b, "Bool", b, b,
                    List.of(enPin(), pin("X1", "Input 1", DataType.BOOL, "0"), pin("X2", "Input 2", DataType.BOOL, "0")),
                    List.of(pin("Y", "Logical Output", DataType.BOOL, "0")),
                    3, 3, true, false, 1.42
            ));
        }
        reg(new BlockDefinition(
                "Bool.Not", "Bool", "Not", "Not",
                List.of(enPin(), pin("X", "Input", DataType.BOOL, "0")),
                List.of(pin("Y", "Inverted Output", DataType.BOOL, "0")),
                3, 2, false, false, 1.04
        ));
        reg(new BlockDefinition(
                "Bool.RS", "Bool", "RS", "RS",
                List.of(enPin(), pin("S", "Set", DataType.BOOL, "0"), pin("R", "Reset", DataType.BOOL, "0")),
                List.of(pin("Q", "Output", DataType.BOOL, "0"), pin("nQ", "Inverted Output", DataType.BOOL, "1")),
                3, 3, false, false, 1.78
        ));
        reg(new BlockDefinition(
                "Bool.SR", "Bool", "SR", "SR",
                List.of(enPin(), pin("S", "Set", DataType.BOOL, "0"), pin("R", "Reset", DataType.BOOL, "0")),
                List.of(pin("Q", "Output", DataType.BOOL, "0"), pin("nQ", "Inverted Output", DataType.BOOL, "1")),
                3, 3, false, false, 1.78
        ));
        reg(new BlockDefinition(
                "Bool.R_TRIG", "Bool", "R_TRIG", "R_TRG",
                List.of(enPin(), pin("Clk", "Clock Input", DataType.BOOL, "0")),
                List.of(pin("Q", "Rising Edge Pulse", DataType.BOOL, "0")),
                3, 2, false, false, 1.13
        ));
        reg(new BlockDefinition(
                "Bool.F_TRIG", "Bool", "F_TRIG", "F_TRG",
                List.of(enPin(), pin("Clk", "Clock Input", DataType.BOOL, "0")),
                List.of(pin("Q", "Falling Edge Pulse", DataType.BOOL, "0")),
                3, 2, false, false, 1.13
        ));
        reg(new BlockDefinition(
                "Bool.Toggle", "Bool", "Toggle", "Togl",
                List.of(enPin(), pin("Clk", "Toggle Edge", DataType.BOOL, "0"), pin("S", "Set", DataType.BOOL, "0"), pin("R", "Reset", DataType.BOOL, "0")),
                List.of(pin("Q", "Output", DataType.BOOL, "0"), pin("nQ", "Inverted Output", DataType.BOOL, "1")),
                3, 4, false, false, 1.80
        ));

        // 2. Math
        String[] mathMulti = {"Add", "Sub", "Mul", "Min", "Max"};
        for (String m : mathMulti) {
            reg(new BlockDefinition(
                    "Math." + m, "Math", m, m,
                    List.of(enPin(), pin("X1", "Operand 1", DataType.INT, "0"), pin("X2", "Operand 2", DataType.INT, "0")),
                    List.of(pin("Y", "Result", DataType.INT, "0")),
                    3, 3, true, true, 1.45
            ));
        }
        String[] mathBin = {"Div", "Mod", "Pow"};
        for (String m : mathBin) {
            reg(new BlockDefinition(
                    "Math." + m, "Math", m, m,
                    List.of(enPin(), pin("A", "Dividend / Base", DataType.INT, "0"), pin("B", "Divisor / Exponent", DataType.INT, "1")),
                    List.of(pin("Y", "Result", DataType.INT, "0"), pin("Err", "Division By Zero Error", DataType.BOOL, "0")),
                    3, 3, false, true, "Pow".equals(m) ? 7.58 : 1.90
            ));
        }
        String[] mathUnary = {"Abs", "Neg", "Sqrt", "Sin", "Cos"};
        for (String m : mathUnary) {
            DataType dt = (m.equals("Sqrt") || m.equals("Sin") || m.equals("Cos")) ? DataType.FLOAT : DataType.INT;
            double cost = m.equals("Sqrt") ? 1.66 : ((m.equals("Sin") || m.equals("Cos")) ? 2.67 : 1.20);
            reg(new BlockDefinition(
                    "Math." + m, "Math", m, m,
                    List.of(enPin(), pin("X", "Input Value", dt, "0")),
                    List.of(pin("Y", "Result", dt, "0")),
                    3, 2, false, true, cost
            ));
        }
        reg(new BlockDefinition(
                "Math.Clamp", "Math", "Clamp", "Clamp",
                List.of(enPin(), pin("In", "Input Value", DataType.INT, "0"), pin("Min", "Minimum Limit", DataType.INT, "0"), pin("Max", "Maximum Limit", DataType.INT, "100")),
                List.of(pin("Y", "Clamped Output", DataType.INT, "0")),
                3, 4, false, true, 1.60
        ));
        reg(new BlockDefinition(
                "Math.Random", "Math", "Random", "Rnd",
                List.of(
                        enPin(),
                        pin("Trig", "Generate Trigger Edge", DataType.BOOL, "1"),
                        pin("Min", "Minimum Value", DataType.INT, "0"),
                        pin("Max", "Maximum Value", DataType.INT, "100")
                ),
                List.of(pin("Y", "Random Value", DataType.INT, "0")),
                3, 4, false, true, 0.25
        ));
        reg(new BlockDefinition(
                "Math.Scale", "Math", "Scale", "Scale",
                List.of(
                        enPin(),
                        pin("In", "Input Value", DataType.FLOAT, "0"),
                        pin("Ilo", "Input Low", DataType.FLOAT, "0"),
                        pin("Ihi", "Input High", DataType.FLOAT, "100"),
                        pin("Olo", "Output Low", DataType.FLOAT, "0"),
                        pin("Ohi", "Output High", DataType.FLOAT, "10")
                ),
                List.of(pin("Y", "Scaled Output", DataType.FLOAT, "0")),
                3, 6, false, true, 2.34
        ));
        reg(new BlockDefinition(
                "Math.PID", "Math", "PID", "PID",
                List.of(
                        enPin(),
                        pin("PV", "Process Variable", DataType.FLOAT, "0"),
                        pin("SP", "Setpoint", DataType.FLOAT, "0"),
                        pin("Kp", "Proportional Gain", DataType.FLOAT, "1"),
                        pin("Ki", "Integral Gain", DataType.FLOAT, "0"),
                        pin("Kd", "Derivative Gain", DataType.FLOAT, "0"),
                        pin("Rst", "Reset Integrator", DataType.BOOL, "0")
                ),
                List.of(pin("Out", "Controller Output", DataType.FLOAT, "0")),
                4, 7, false, false, 9.57
        ));
        reg(new BlockDefinition(
                "Math.Bitwise", "Math", "Bitwise", "BitOp",
                List.of(enPin(), pin("A", "Operand A", DataType.INT, "0"), pin("B", "Operand B / Bit", DataType.INT, "0")),
                List.of(pin("Y", "Result", DataType.INT, "0")),
                3, 3, false, false, 1.38
        ));
        String[] trigLog1 = {"Tan", "Asin", "Acos", "Ln", "Log10", "Exp"};
        for (String fn : trigLog1) {
            reg(new BlockDefinition(
                    "Math." + fn, "Math", fn, fn,
                    List.of(enPin(), pin("X", "Input", DataType.FLOAT, "0")),
                    List.of(pin("Y", "Result", DataType.FLOAT, "0")),
                    3, 2, false, false, 2.67
            ));
        }
        reg(new BlockDefinition(
                "Math.Atan2", "Math", "Atan2", "Atan2",
                List.of(enPin(), pin("Y", "Y Coordinate", DataType.FLOAT, "0"), pin("X", "X Coordinate", DataType.FLOAT, "1")),
                List.of(pin("Out", "Angle (rad)", DataType.FLOAT, "0")),
                3, 3, false, false, 3.50
        ));

        // 2b. Control
        reg(new BlockDefinition(
                "Control.Ramp", "Control", "Ramp", "Ramp",
                List.of(
                        enPin(),
                        pin("In", "Target Value", DataType.FLOAT, "0"),
                        pin("Up", "Up Rate (/s)", DataType.FLOAT, "10"),
                        pin("Dn", "Down Rate (/s)", DataType.FLOAT, "10"),
                        pin("Rst", "Reset to Input", DataType.BOOL, "0")
                ),
                List.of(pin("Out", "Ramped Output", DataType.FLOAT, "0")),
                3, 5, false, false, 2.03
        ));
        reg(new BlockDefinition(
                "Control.LookupTable", "Control", "LookupTable", "LUT",
                List.of(enPin(), pin("X", "Lookup Input", DataType.FLOAT, "0")),
                List.of(pin("Y", "Lookup Output", DataType.FLOAT, "0"), pin("Err", "Out of Range", DataType.BOOL, "0")),
                3, 2, false, true, 2.95
        ));
        reg(new BlockDefinition(
                "Control.Deadband", "Control", "Deadband", "Deadb",
                List.of(enPin(), pin("In", "Input Signal", DataType.FLOAT, "0"), pin("DB", "Deadband Width", DataType.FLOAT, "1")),
                List.of(pin("Out", "Filtered Output", DataType.FLOAT, "0")),
                3, 3, false, false, 1.83
        ));
        reg(new BlockDefinition(
                "Control.SplitRange", "Control", "SplitRange", "Split",
                List.of(enPin(), pin("In", "Input (0..100%)", DataType.FLOAT, "50"), pin("Mid", "Split Point (%)", DataType.FLOAT, "50")),
                List.of(pin("Y1", "Cool / Low (%)", DataType.FLOAT, "0"), pin("Y2", "Heat / High (%)", DataType.FLOAT, "0")),
                3, 3, false, false, 1.90
        ));
        reg(new BlockDefinition(
                "Control.PWM_SSR", "Control", "PWM_SSR", "SSR",
                List.of(enPin(), pin("In", "Duty (0..100%)", DataType.FLOAT, "50"), pin("Prd", "Period (ms)", DataType.INT, "1000")),
                List.of(pin("Q", "SSR Output", DataType.BOOL, "0")),
                3, 3, false, false, 2.10
        ));
        reg(new BlockDefinition(
                "Control.Totalizer", "Control", "Totalizer", "Total",
                List.of(enPin(), pin("In", "Flow Rate", DataType.FLOAT, "0"), pin("Rst", "Reset Total", DataType.BOOL, "0")),
                List.of(pin("Tot", "Accumulated Total", DataType.FLOAT, "0")),
                3, 3, false, false, 1.86
        ));

        // 3. I/O (Hardware Target Aware)
        reg(new BlockDefinition(
                "IO.IREF", "I/O", "IREF", "IREF",
                List.of(),
                List.of(pin("Y", "Input Reference", DataType.BOOL, "0")),
                3, 1, false, false, 1.10
        ));
        reg(new BlockDefinition(
                "IO.OREF", "I/O", "OREF", "OREF",
                List.of(pin("X", "Output Reference", DataType.BOOL, "0")),
                List.of(),
                3, 1, false, false, 1.12
        ));
        reg(new BlockDefinition(
                "IO.PWM", "I/O", "PWM", "PWM",
                List.of(enPin(), pin("Frq", "Frequency (Hz)", DataType.INT, "1000"), pin("Dty", "Duty Cycle (0-100%)", DataType.FLOAT, "50")),
                List.of(pin("Act", "PWM Active", DataType.BOOL, "0")),
                3, 3, false, false, 0.45
        ));
        reg(new BlockDefinition(
                "IO.Encoder", "I/O", "Encoder", "Enc",
                List.of(enPin(), pin("Rst", "Reset Counter", DataType.BOOL, "0")),
                List.of(pin("Cnt", "Quadrature Count", DataType.LONG, "0"), pin("Vel", "Pulse Velocity", DataType.INT, "0")),
                3, 2, false, false, 0.60
        ));
        reg(new BlockDefinition(
                "IO.CH455G", "I/O", "CH455G", "CH455G",
                List.of(
                        enPin(),
                        pin("Val", "Display Value", DataType.FLOAT, "0"),
                        pin("Dec", "Decimal Places (0-3)", DataType.INT, "1"),
                        pin("Brt", "Brightness (1-8)", DataType.INT, "8")
                ),
                List.of(pin("Act", "Display Active", DataType.BOOL, "1")),
                4, 4, false, false, 0.30
        ));
        reg(new BlockDefinition(
                "IO.StepperCoil", "I/O", "StepperCoil", "StpC",
                List.of(
                        enPin(),
                        pin("Run", "Run / Trigger", DataType.BOOL, "0"),
                        pin("Tgt", "Target / Steps", DataType.LONG, "0"),
                        pin("Spd", "Speed (steps/s)", DataType.FLOAT, "200"),
                        pin("Acc", "Accel (steps/s^2)", DataType.FLOAT, "500"),
                        pin("Dir", "Direction", DataType.BOOL, "0"),
                        pin("Hld", "Hold Torque", DataType.BOOL, "0"),
                        pin("Rst", "Zero Position", DataType.BOOL, "0")
                ),
                List.of(
                        pin("Pos", "Position (steps)", DataType.LONG, "0"),
                        pin("Bsy", "Busy", DataType.BOOL, "0"),
                        pin("Dn", "Done", DataType.BOOL, "0"),
                        pin("Err", "Error", DataType.BOOL, "0")
                ),
                4, 8, false, false, 0.45
        ));
        reg(new BlockDefinition(
                "IO.StepperStepDir", "I/O", "StepperStepDir", "StpSD",
                List.of(
                        enPin(),
                        pin("Run", "Run / Trigger", DataType.BOOL, "0"),
                        pin("Tgt", "Target / Steps", DataType.LONG, "0"),
                        pin("Spd", "Speed (steps/s)", DataType.FLOAT, "800"),
                        pin("Acc", "Accel (steps/s^2)", DataType.FLOAT, "2000"),
                        pin("Dir", "Direction", DataType.BOOL, "0"),
                        pin("Rst", "Zero Position", DataType.BOOL, "0")
                ),
                List.of(
                        pin("Pos", "Position (steps)", DataType.LONG, "0"),
                        pin("Bsy", "Busy", DataType.BOOL, "0"),
                        pin("Dn", "Done", DataType.BOOL, "0"),
                        pin("Err", "Error", DataType.BOOL, "0")
                ),
                4, 7, false, false, 0.45
        ));
        reg(new BlockDefinition(
                "IO.ServoPwm", "I/O", "ServoPwm", "Servo",
                List.of(
                        enPin(),
                        pin("Pos", "Target Position", DataType.FLOAT, "90"),
                        pin("Spd", "Max Speed (units/s)", DataType.FLOAT, "0")
                ),
                List.of(
                        pin("Cur", "Current Position", DataType.FLOAT, "90"),
                        pin("Act", "Active", DataType.BOOL, "0")
                ),
                4, 3, false, false, 0.35
        ));
        reg(new BlockDefinition(
                "IO.Tachometer", "I/O", "Tachometer", "Tach",
                List.of(
                        enPin(),
                        pin("Rst", "Reset Count", DataType.BOOL, "0")
                ),
                List.of(
                        pin("RPM", "Speed (RPM)", DataType.FLOAT, "0"),
                        pin("Hz", "Frequency (Hz)", DataType.FLOAT, "0"),
                        pin("Cnt", "Pulse Count", DataType.LONG, "0")
                ),
                4, 3, false, false, 0.30
        ));

        // 4. Communication
        // Modbus RTU
        reg(new BlockDefinition(
                "Comm.ModbusRTU.MbRtuRead", "Communication/Modbus RTU", "MbRtuRead", "MbRtuRd",
                List.of(enPin()),
                List.of(pin("Val", "Register Value", DataType.INT, "0"), pin("Ok", "Transaction OK", DataType.BOOL, "0"), pin("Err", "Modbus Error Code", DataType.INT, "0")),
                4, 3, false, true, 2.50
        ));
        reg(new BlockDefinition(
                "Comm.ModbusRTU.MbRtuWrite", "Communication/Modbus RTU", "MbRtuWrite", "MbRtuWr",
                List.of(enPin(), pin("Val", "Value To Write", DataType.INT, "0")),
                List.of(pin("Ok", "Transaction OK", DataType.BOOL, "0"), pin("Err", "Modbus Error Code", DataType.INT, "0")),
                4, 2, false, true, 2.50
        ));
        // Modbus TCP
        reg(new BlockDefinition(
                "Comm.ModbusTCP.MbTcpRead", "Communication/Modbus TCP", "MbTcpRead", "MbTcpRd",
                List.of(enPin()),
                List.of(pin("Val", "Register Value", DataType.INT, "0"), pin("Ok", "Transaction OK", DataType.BOOL, "0"), pin("Err", "Modbus Error Code", DataType.INT, "0")),
                4, 3, false, true, 3.00
        ));
        reg(new BlockDefinition(
                "Comm.ModbusTCP.MbTcpWrite", "Communication/Modbus TCP", "MbTcpWrite", "MbTcpWr",
                List.of(enPin(), pin("Val", "Value To Write", DataType.INT, "0")),
                List.of(pin("Ok", "Transaction OK", DataType.BOOL, "0"), pin("Err", "Modbus Error Code", DataType.INT, "0")),
                4, 2, false, true, 3.00
        ));
        // REST
        reg(new BlockDefinition(
                "Comm.REST.RestGet", "Communication/REST", "RestGet", "RestGet",
                List.of(enPin()),
                List.of(pin("Out", "Parsed Response Value", DataType.FLOAT, "0"), pin("Sts", "HTTP Status Code", DataType.INT, "200"), pin("Rdy", "Response Ready", DataType.BOOL, "0")),
                4, 3, false, true, 4.00
        ));
        reg(new BlockDefinition(
                "Comm.REST.RestPost", "Communication/REST", "RestPost", "RestPost",
                List.of(enPin(), pin("Val", "Payload Value", DataType.FLOAT, "0")),
                List.of(pin("Sts", "HTTP Status Code", DataType.INT, "200"), pin("Rdy", "Request Completed", DataType.BOOL, "0")),
                4, 2, false, true, 4.00
        ));
        // DS18B20
        reg(new BlockDefinition(
                "Comm.DS18B20.DS18B20Read", "Communication/DS18B20", "DS18B20", "DS18B20",
                List.of(enPin()),
                List.of(pin("Tmp", "Temperature (deg C)", DataType.FLOAT, "20"), pin("Ok", "Sensor CRC OK", DataType.BOOL, "1")),
                4, 2, false, false, 0.25
        ));
        // I2C
        reg(new BlockDefinition(
                "Comm.I2C.TMP75", "Communication/I2C", "TMP75", "TMP75",
                List.of(enPin()),
                List.of(pin("Tmp", "Temperature (deg C)", DataType.FLOAT, "25"), pin("Ok", "Sensor I2C ACK OK", DataType.BOOL, "1")),
                4, 2, false, false, 0.20
        ));
        reg(new BlockDefinition(
                "Comm.I2C.BME280", "Communication/I2C", "BME280", "BME280",
                List.of(enPin()),
                List.of(
                        pin("Tmp", "Temperature (deg C)", DataType.FLOAT, "25"),
                        pin("Hum", "Relative Humidity (%RH)", DataType.FLOAT, "50"),
                        pin("Prs", "Pressure (hPa)", DataType.FLOAT, "1013.25"),
                        pin("Ok", "Sensor I2C ACK OK", DataType.BOOL, "1")
                ),
                4, 4, false, false, 0.35
        ));
        reg(new BlockDefinition(
                "Comm.I2C.SHT40", "Communication/I2C", "SHT40", "SHT40",
                List.of(enPin()),
                List.of(
                        pin("Tmp", "Temperature (deg C)", DataType.FLOAT, "25"),
                        pin("Hum", "Relative Humidity (%RH)", DataType.FLOAT, "50"),
                        pin("Ok", "Sensor I2C ACK OK", DataType.BOOL, "1")
                ),
                4, 3, false, false, 0.30
        ));
        reg(new BlockDefinition(
                "Comm.I2C.I2CRead", "Communication/I2C", "I2CRead", "I2CRd",
                List.of(enPin()),
                List.of(pin("Val", "Read Value", DataType.INT, "0"), pin("Ok", "I2C ACK OK", DataType.BOOL, "1")),
                3, 2, false, true, 1.80
        ));
        reg(new BlockDefinition(
                "Comm.I2C.I2CWrite", "Communication/I2C", "I2CWrite", "I2CWr",
                List.of(enPin(), pin("Val", "Byte/Word To Write", DataType.INT, "0")),
                List.of(pin("Ok", "I2C ACK OK", DataType.BOOL, "1")),
                3, 2, false, true, 1.80
        ));
        // SPI
        reg(new BlockDefinition(
                "Comm.SPI.SPITransfer", "Communication/SPI", "SPITransfer", "SPITrx",
                List.of(enPin(), pin("Tx", "Transmit Word", DataType.INT, "0")),
                List.of(pin("Rx", "Received Word", DataType.INT, "0"), pin("Ok", "Transfer Complete", DataType.BOOL, "1")),
                4, 2, false, false, 1.40
        ));

        // 5. Main
        // Arrays
        reg(new BlockDefinition(
                "Main.Arrays.ArrayRead", "Main/Arrays", "ArrayRead", "ArrRd",
                List.of(enPin(), pin("Idx", "Array Element Index", DataType.INT, "0")),
                List.of(pin("Val", "Element Value", DataType.INT, "0"), pin("Oob", "Out Of Bounds", DataType.BOOL, "0")),
                3, 2, false, true, 0.20
        ));
        reg(new BlockDefinition(
                "Main.Arrays.ArrayWrite", "Main/Arrays", "ArrayWrite", "ArrWr",
                List.of(enPin(), pin("Idx", "Array Element Index", DataType.INT, "0"), pin("Val", "Element Value", DataType.INT, "0")),
                List.of(pin("Oob", "Out Of Bounds", DataType.BOOL, "0")),
                3, 3, false, true, 0.25
        ));
        // Comparators
        String[] comps = {"EQ", "NE", "GT", "GE", "LT", "LE"};
        for (String c : comps) {
            reg(new BlockDefinition(
                    "Main.Comparators." + c, "Main/Comparators", c, c,
                    List.of(enPin(), pin("X1", "Left Operand", DataType.INT, "0"), pin("X2", "Right Operand", DataType.INT, "0")),
                    List.of(pin("Y", "Comparison Result", DataType.BOOL, "0")),
                    3, 3, false, true, 1.54
            ));
        }
        reg(new BlockDefinition(
                "Main.Comparators.InRange", "Main/Comparators", "InRange", "InRng",
                List.of(enPin(), pin("In", "Input Value", DataType.INT, "0"), pin("Min", "Lower Bound", DataType.INT, "0"), pin("Max", "Upper Bound", DataType.INT, "100")),
                List.of(pin("Y", "Within Range", DataType.BOOL, "0")),
                3, 4, false, true, 1.75
        ));
        reg(new BlockDefinition(
                "Main.Comparators.Hysteresis", "Main/Comparators", "Hysteresis", "Hyst",
                List.of(enPin(), pin("In", "Input Signal", DataType.FLOAT, "0"), pin("Lo", "Low Threshold", DataType.FLOAT, "10"), pin("Hi", "High Threshold", DataType.FLOAT, "20")),
                List.of(pin("Y", "Schmitt Trigger Output", DataType.BOOL, "0")),
                3, 4, false, true, 1.80
        ));
        // Conversion
        reg(new BlockDefinition(
                "Main.Conversion.PackBits", "Main/Conversion", "PackBits", "Pack8",
                List.of(
                        enPin(),
                        pin("B0", "Bit 0", DataType.BOOL, "0"),
                        pin("B1", "Bit 1", DataType.BOOL, "0"),
                        pin("B2", "Bit 2", DataType.BOOL, "0"),
                        pin("B3", "Bit 3", DataType.BOOL, "0"),
                        pin("B4", "Bit 4", DataType.BOOL, "0"),
                        pin("B5", "Bit 5", DataType.BOOL, "0"),
                        pin("B6", "Bit 6", DataType.BOOL, "0"),
                        pin("B7", "Bit 7", DataType.BOOL, "0")
                ),
                List.of(pin("Y", "Packed Integer", DataType.INT, "0")),
                3, 9, false, false, 0.22
        ));
        reg(new BlockDefinition(
                "Main.Conversion.UnpackBits", "Main/Conversion", "UnpackBits", "Unpk8",
                List.of(enPin(), pin("In", "Packed Integer", DataType.INT, "0")),
                List.of(
                        pin("B0", "Bit 0", DataType.BOOL, "0"),
                        pin("B1", "Bit 1", DataType.BOOL, "0"),
                        pin("B2", "Bit 2", DataType.BOOL, "0"),
                        pin("B3", "Bit 3", DataType.BOOL, "0"),
                        pin("B4", "Bit 4", DataType.BOOL, "0"),
                        pin("B5", "Bit 5", DataType.BOOL, "0"),
                        pin("B6", "Bit 6", DataType.BOOL, "0"),
                        pin("B7", "Bit 7", DataType.BOOL, "0")
                ),
                3, 8, false, false, 0.22
        ));
        reg(new BlockDefinition(
                "Main.Conversion.WordSwap", "Main/Conversion", "WordSwap", "WdSwp",
                List.of(enPin(), pin("W0", "Low Word / Input", DataType.INT, "0"), pin("W1", "High Word", DataType.INT, "0")),
                List.of(pin("Y", "Packed / Low Word", DataType.INT, "0"), pin("Hi", "High Word", DataType.INT, "0")),
                3, 3, false, false, 0.20
        ));
        // Execution (Virtual Registers & Hardware Interrupts)
        reg(new BlockDefinition(
                "Main.Execution.ReadReg", "Main/Execution", "ReadReg", "RdReg",
                List.of(enPin()),
                List.of(pin("Out", "Register Value", DataType.INT, "0")),
                3, 3, false, true, 1.30
        ));
        reg(new BlockDefinition(
                "Main.Execution.WriteReg", "Main/Execution", "WriteReg", "WrReg",
                List.of(enPin(), pin("In", "Value To Store", DataType.INT, "0")),
                List.of(pin("Out", "Stored Register Value", DataType.INT, "0")),
                3, 3, false, true, 1.30
        ));
        reg(new BlockDefinition(
                "Main.Execution.Interrupt", "Main/Execution", "Interrupt", "IntCap",
                List.of(
                        enPin(),
                        pin("Rst", "Reset", DataType.BOOL, "0")
                ),
                List.of(
                        pin("Val", "Captured Value", DataType.INT, "0"),
                        pin("Flg", "Interrupt Flag", DataType.BOOL, "0")
                ),
                4, 3, false, true, 2.50
        ));
        // Safety PLC / Emergency Stop Block
        reg(new BlockDefinition(
                "Main.Safety.EStop", "Main/Safety", "EStop", "EStop",
                List.of(
                        enPin(),
                        pin("Rst", "Reset", DataType.BOOL, "0")
                ),
                List.of(
                        pin("Safe", "Safety OK", DataType.BOOL, "1"),
                        pin("Trip", "Tripped", DataType.BOOL, "0"),
                        pin("Src", "Channel Bitmask", DataType.INT, "0")
                ),
                4, 3, false, false, 2.00
        ));
        // Filters
        reg(new BlockDefinition(
                "Main.Filters.MovingAvg", "Main/Filters", "MovingAvg", "MovAvg",
                List.of(enPin(), pin("In", "Sample Input", DataType.FLOAT, "0"), pin("Rst", "Reset Window", DataType.BOOL, "0")),
                List.of(pin("Y", "Filtered Average", DataType.FLOAT, "0")),
                3, 3, false, false, 2.20
        ));
        reg(new BlockDefinition(
                "Main.Filters.LowPass", "Main/Filters", "LowPass", "LPF",
                List.of(enPin(), pin("In", "Input Signal", DataType.FLOAT, "0"), pin("Alp", "Smoothing Factor Alpha (0..1)", DataType.FLOAT, "0.1")),
                List.of(pin("Y", "Filtered Output", DataType.FLOAT, "0")),
                3, 3, false, false, 1.83
        ));
        reg(new BlockDefinition(
                "Main.Filters.Debounce", "Main/Filters", "Debounce", "Debnc",
                List.of(enPin(), pin("In", "Raw Boolean Input", DataType.BOOL, "0"), pin("Tms", "Debounce Time (ms)", DataType.INT, "50")),
                List.of(pin("Y", "Debounced Output", DataType.BOOL, "0")),
                3, 3, false, false, 1.83
        ));
        // Switches
        reg(new BlockDefinition(
                "Main.Switches.Sel", "Main/Switches", "Sel", "Sel",
                List.of(enPin(), pin("G", "Select Gate (0=X0, 1=X1)", DataType.BOOL, "0"), pin("X0", "Input 0", DataType.INT, "0"), pin("X1", "Input 1", DataType.INT, "0")),
                List.of(pin("Y", "Selected Output", DataType.INT, "0")),
                3, 4, false, true, 1.52
        ));
        reg(new BlockDefinition(
                "Main.Switches.Mux", "Main/Switches", "Mux", "Mux",
                List.of(enPin(), pin("Adr", "Input Address Index (0..N-1)", DataType.INT, "0"), pin("X0", "Channel 0", DataType.INT, "0"), pin("X1", "Channel 1", DataType.INT, "0")),
                List.of(pin("Y", "Multiplexed Output", DataType.INT, "0")),
                3, 4, true, true, 2.20
        ));
        reg(new BlockDefinition(
                "Main.Switches.Demux", "Main/Switches", "Demux", "Demux",
                List.of(enPin(), pin("Adr", "Output Address Index", DataType.INT, "0"), pin("In", "Input Signal", DataType.INT, "0")),
                List.of(pin("Y0", "Output 0", DataType.INT, "0"), pin("Y1", "Output 1", DataType.INT, "0")),
                3, 3, false, true, 2.20
        ));
        // Timers
        reg(new BlockDefinition(
                "Main.Timers.DateTime", "Main/Timers", "DateTime", "DateTime",
                List.of(enPin()),
                List.of(pin("Ts", "Unix Timestamp (s)", DataType.LONG, "0")),
                3, 2, false, false, 0.30
        ));
        reg(new BlockDefinition(
                "Main.Timers.DecodeDate", "Main/Timers", "DecodeDate", "DecDate",
                List.of(enPin(), pin("Ts", "Unix Timestamp (s)", DataType.LONG, "0")),
                List.of(
                        pin("Yr", "Year", DataType.INT, "1970"),
                        pin("Mon", "Month (1-12)", DataType.INT, "1"),
                        pin("Day", "Day (1-31)", DataType.INT, "1"),
                        pin("Hr", "Hour (0-23)", DataType.INT, "0"),
                        pin("Min", "Minute (0-59)", DataType.INT, "0"),
                        pin("Sec", "Second (0-59)", DataType.INT, "0")
                ),
                4, 6, false, false, 0.85
        ));
        reg(new BlockDefinition(
                "Main.Timers.EncodeDate", "Main/Timers", "EncodeDate", "EncDate",
                List.of(
                        enPin(),
                        pin("Yr", "Year", DataType.INT, "2026"),
                        pin("Mon", "Month (1-12)", DataType.INT, "1"),
                        pin("Day", "Day (1-31)", DataType.INT, "1"),
                        pin("Hr", "Hour (0-23)", DataType.INT, "0"),
                        pin("Min", "Minute (0-59)", DataType.INT, "0"),
                        pin("Sec", "Second (0-59)", DataType.INT, "0")
                ),
                List.of(pin("Ts", "Unix Timestamp (s)", DataType.LONG, "0")),
                4, 7, false, false, 0.85
        ));
        reg(new BlockDefinition(
                "Main.Timers.PulseGen", "Main/Timers", "PulseGen", "PlsGen",
                List.of(enPin(), pin("THi", "High Duration (ms)", DataType.INT, "500"), pin("TLo", "Low Duration (ms)", DataType.INT, "500")),
                List.of(pin("Q", "Pulse Output", DataType.BOOL, "0")),
                3, 3, false, false, 0.30
        ));
        reg(new BlockDefinition(
                "Main.Timers.PulseLen", "Main/Timers", "PulseLen", "PlsLen",
                List.of(enPin(), pin("In", "Trigger Input", DataType.BOOL, "0"), pin("Len", "Pulse Length (ms)", DataType.INT, "1000")),
                List.of(pin("Q", "Stretched Pulse", DataType.BOOL, "0")),
                3, 3, false, false, 0.30
        ));
        reg(new BlockDefinition(
                "Main.Timers.SinglePulse", "Main/Timers", "SinglePulse", "OneShot",
                List.of(enPin(), pin("In", "Edge Trigger Input", DataType.BOOL, "0")),
                List.of(pin("Q", "Single-Cycle Pulse Output", DataType.BOOL, "0")),
                3, 2, false, false, 0.14
        ));
        reg(new BlockDefinition(
                "Main.Timers.Timer", "Main/Timers", "Timer", "Timer",
                List.of(enPin(), pin("In", "Timer Start Input", DataType.BOOL, "0"), pin("PT", "Preset Time (ms)", DataType.INT, "1000")),
                List.of(pin("Q", "Timer Output", DataType.BOOL, "0"), pin("ET", "Elapsed Time (ms)", DataType.INT, "0")),
                3, 3, false, false, 2.20
        ));
        reg(new BlockDefinition(
                "Main.Timers.TONR", "Main/Timers", "TONR", "TONR",
                List.of(enPin(), pin("In", "Timer Enable Input", DataType.BOOL, "0"), pin("PT", "Preset Time (ms)", DataType.INT, "1000"), pin("R", "Reset", DataType.BOOL, "0")),
                List.of(pin("Q", "Timer Output", DataType.BOOL, "0"), pin("ET", "Elapsed Time (ms)", DataType.INT, "0")),
                3, 4, false, false, 1.99
        ));
        reg(new BlockDefinition(
                "Main.Timers.WeeklySchedule", "Main/Timers", "WeeklySchedule", "WkSch",
                List.of(enPin()),
                List.of(pin("Q", "Schedule Active", DataType.BOOL, "0")),
                3, 2, false, false, 3.20
        ));
        reg(new BlockDefinition(
                "Main.Timers.Counter", "Main/Timers", "Counter", "Cntr",
                List.of(enPin(), pin("CU", "Count Up Edge", DataType.BOOL, "0"), pin("CD", "Count Down Edge", DataType.BOOL, "0"), pin("R", "Reset", DataType.BOOL, "0"), pin("PV", "Preset Value", DataType.INT, "10"), pin("LD", "Load Value Trigger", DataType.BOOL, "0"), pin("LV", "Load Value", DataType.INT, "0")),
                List.of(pin("Q", "Preset Reached", DataType.BOOL, "0"), pin("CV", "Current Count Value", DataType.INT, "0")),
                3, 7, false, false, 2.84
        ));
        reg(new BlockDefinition(
                "Main.Counters.CTU", "Main/Counters", "CTU", "CTU",
                List.of(enPin(), pin("CU", "Count Up Edge", DataType.BOOL, "0"), pin("R", "Reset", DataType.BOOL, "0"), pin("PV", "Preset Value", DataType.INT, "10"), pin("LD", "Load Value Trigger", DataType.BOOL, "0"), pin("LV", "Load Value", DataType.INT, "0")),
                List.of(pin("Q", "Preset Reached", DataType.BOOL, "0"), pin("CV", "Current Count", DataType.INT, "0")),
                3, 6, false, false, 2.84
        ));
        reg(new BlockDefinition(
                "Main.Counters.CTD", "Main/Counters", "CTD", "CTD",
                List.of(enPin(), pin("CD", "Count Down Edge", DataType.BOOL, "0"), pin("LD", "Load Preset", DataType.BOOL, "0"), pin("PV", "Preset Value", DataType.INT, "10")),
                List.of(pin("Q", "Zero Reached", DataType.BOOL, "0"), pin("CV", "Current Count", DataType.INT, "0")),
                3, 4, false, false, 2.84
        ));
        reg(new BlockDefinition(
                "Main.System.ScanInfo", "Main/System", "ScanInfo", "ScanI",
                List.of(),
                List.of(
                        pin("Scn", "Scan Counter", DataType.INT, "0"),
                        pin("1st", "First Scan Flag", DataType.BOOL, "0"),
                        pin("Tck", "Scan Tick (ms)", DataType.INT, "0"),
                        pin("Eth", "Ethernet Up", DataType.BOOL, "0"),
                        pin("Stn", "Station ID", DataType.INT, "1"),
                        pin("Est", "E-Stop Active", DataType.BOOL, "0"),
                        pin("Up", "Uptime (s)", DataType.INT, "0")
                ),
                4, 7, false, false, 3.84
        ));
        reg(new BlockDefinition(
                "Main.System.SetInfo", "Main/System", "SetInfo", "SetI",
                List.of(
                        enPin(),
                        pin("Trg", "Rising Trigger", DataType.BOOL, "0"),
                        pin("Rtc", "Unix Time (s)", DataType.LONG, "0"),
                        pin("Stn", "Station ID", DataType.INT, "1")
                ),
                List.of(pin("Dn", "Done", DataType.BOOL, "0"), pin("Err", "Error", DataType.BOOL, "0")),
                4, 4, false, false, 2.50
        ));
        reg(new BlockDefinition(
                "Main.System.SystemCmd", "Main/System", "SystemCmd", "SysCmd",
                List.of(
                        enPin(),
                        pin("Trg", "Rising Trigger", DataType.BOOL, "0"),
                        pin("Cmd", "Command (Visual)", DataType.INT, "0"),
                        pin("Arg", "Argument / Fault Code", DataType.INT, "0")
                ),
                List.of(pin("Dn", "Done", DataType.BOOL, "0"), pin("Err", "Error", DataType.BOOL, "0")),
                4, 4, false, false, 2.50
        ));

        // 6. Macro Boundary Blocks
        reg(new BlockDefinition(
                "Macro.MacroIn", "Macro", "MacroIn", "MacroIn",
                List.of(),
                List.of(pin("X1", "Macro Input 1", DataType.INT, "0")),
                3, 2, false, false, 0.02
        ));
        reg(new BlockDefinition(
                "Macro.MacroOut", "Macro", "MacroOut", "MacroOut",
                List.of(pin("Y1", "Macro Output 1", DataType.INT, "0")),
                List.of(),
                3, 2, false, false, 0.02
        ));

        // 7. Visual
        reg(new BlockDefinition(
                "Visual.Segment", "Visual", "Segment", "Segment ",
                List.of(
                        pin("A", "Segment A (Top)", DataType.BOOL, "0"),
                        pin("B", "Segment B (Top-Right)", DataType.BOOL, "0"),
                        pin("C", "Segment C (Bottom-Right)", DataType.BOOL, "0"),
                        pin("D", "Segment D (Bottom)", DataType.BOOL, "0"),
                        pin("E", "Segment E (Bottom-Left)", DataType.BOOL, "0"),
                        pin("F", "Segment F (Top-Left)", DataType.BOOL, "0"),
                        pin("G", "Segment G (Middle)", DataType.BOOL, "0"),
                        pin("DP", "Decimal Point", DataType.BOOL, "0")
                ),
                List.of(),
                5, 8, false, false, 0.10
        ));
        reg(new BlockDefinition(
                "Visual.Value", "Visual", "Value", "Value",
                List.of(pin("In", "Monitored Value", DataType.INT, "0")),
                List.of(),
                5, 2, false, true, 0.05
        ));
        // Visual -> Vars (0 input, 1 output runtime injectable variables)
        reg(new BlockDefinition(
                "Visual.Vars.BoolVar", "Visual/Vars", "BoolVar", "BoolVar",
                List.of(),
                List.of(pin("Y", "Injected Boolean Value", DataType.BOOL, "0")),
                4, 2, false, false, 0.05
        ));
        reg(new BlockDefinition(
                "Visual.Vars.IntVar", "Visual/Vars", "IntVar", "IntVar",
                List.of(),
                List.of(pin("Y", "Injected 32-bit Integer Value", DataType.INT, "0")),
                4, 2, false, false, 0.05
        ));
        reg(new BlockDefinition(
                "Visual.Vars.LongVar", "Visual/Vars", "LongVar", "LongVar",
                List.of(),
                List.of(pin("Y", "Injected 64-bit Long Value", DataType.LONG, "0")),
                4, 2, false, false, 0.05
        ));
        reg(new BlockDefinition(
                "Visual.Vars.FloatVar", "Visual/Vars", "FloatVar", "FloatVar",
                List.of(),
                List.of(pin("Y", "Injected 32-bit Float Value", DataType.FLOAT, "0")),
                4, 2, false, false, 0.05
        ));
        // 8. Ladder (LD) Contacts & Coils
        reg(new BlockDefinition(
                "Ladder.Contact.NO", "Ladder (LD)/Contacts", "NO Contact", "NO",
                List.of(enPin()), List.of(pin("Q", "Contact Output", DataType.BOOL, "0")),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Contact.NC", "Ladder (LD)/Contacts", "NC Contact", "NC",
                List.of(enPin()), List.of(pin("Q", "Contact Output", DataType.BOOL, "0")),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Contact.POS", "Ladder (LD)/Contacts", "Rising Contact", "POS",
                List.of(enPin()), List.of(pin("Q", "Contact Output", DataType.BOOL, "0")),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Contact.NEG", "Ladder (LD)/Contacts", "Falling Contact", "NEG",
                List.of(enPin()), List.of(pin("Q", "Contact Output", DataType.BOOL, "0")),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.NORMAL", "Ladder (LD)/Coils", "Normal Coil", "Coil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.NEGATED", "Ladder (LD)/Coils", "Negated Coil", "NCoil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.SET", "Ladder (LD)/Coils", "Set Coil", "SCoil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.RESET", "Ladder (LD)/Coils", "Reset Coil", "RCoil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.POS", "Ladder (LD)/Coils", "Rising Coil", "PCoil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.NEG", "Ladder (LD)/Coils", "Falling Coil", "FCoil",
                List.of(enPin()), List.of(),
                3, 2, false, false, 0.06
        ));
        reg(new BlockDefinition(
                "Ladder.Coil.ANALOG", "Ladder (LD)/Move", "Move", "MOVE",
                List.of(enPin(), pin("In", "Source", DataType.INT, "AI0")), List.of(),
                4, 2, false, true, 0.12
        ));
        for (String[] box : new String[][]{
                {"TON", "Timers"}, {"TOF", "Timers"}, {"TP", "Timers"}, {"TONR", "Timers"},
                {"CTU", "Counters"}, {"CTD", "Counters"}, {"CTUD", "Counters"}}) {
            reg(new BlockDefinition(
                    "Ladder.Box." + box[0], "Ladder (LD)/" + box[1], box[0], box[0],
                    List.of(enPin()), List.of(),
                    4, 3, false, false, 2.2
            ));
        }
    }

    public static Map<String, BlockDefinition> getAllDefinitions() {
        return Collections.unmodifiableMap(DEFINITIONS);
    }

    public static BlockDefinition getById(String id) {
        return DEFINITIONS.get(id);
    }

    public static void registerMacroDefinition(Page macroPage) {
        if (macroPage == null || !macroPage.isMacro()) return;
        String cleanName = macroPage.getName().startsWith("*")
                ? macroPage.getName().substring(1).trim()
                : macroPage.getName().trim();
        if (cleanName.isEmpty()) cleanName = "Macro";

        List<PinSpec> ins = new ArrayList<>();
        List<PinSpec> outs = new ArrayList<>();
        ins.add(enPin());
        if (macroPage.getLanguage() == IecLanguage.ST) {
            for (StVariable v : macroPage.getStVariables()) {
                if (v.getScope() == StVariable.Scope.VAR_INPUT) {
                    ins.add(pin(v.getName(), v.getDescription().isEmpty() ? v.getName() : v.getDescription(), v.getDataType(), v.getInitialValue()));
                } else if (v.getScope() == StVariable.Scope.VAR_OUTPUT) {
                    outs.add(pin(v.getName(), v.getDescription().isEmpty() ? v.getName() : v.getDescription(), v.getDataType(), v.getInitialValue()));
                }
            }
        } else {
            for (BlockInstance b : macroPage.getBlocks()) {
                if ("Macro.MacroIn".equals(b.getDefinitionId())) {
                    for (PinInstance outPin : b.getOutputs()) {
                        ins.add(pin(outPin.getShortName(), outPin.getFullName(), outPin.getDataType(), outPin.getConstantValue()));
                    }
                } else if ("Macro.MacroOut".equals(b.getDefinitionId())) {
                    for (PinInstance inPin : b.getInputs()) {
                        outs.add(pin(inPin.getShortName(), inPin.getFullName(), inPin.getDataType(), inPin.getConstantValue()));
                    }
                }
            }
        }
        String id = "Macro.User." + cleanName;
        DEFINITIONS.put(id, new BlockDefinition(
                id, "Macro", cleanName, cleanName,
                ins, outs, 4, Math.max(2, Math.max(ins.size(), outs.size())),
                false, false, 0.50
        ));
    }

    public static void syncMacrosFromProject(Project project) {
        DEFINITIONS.keySet().removeIf(k -> k.startsWith("Macro.User."));
        if (project == null) return;
        for (Page p : project.getPages()) {
            if (p.isMacro()) {
                registerMacroDefinition(p);
            }
        }
        project.syncMacroInstances();
    }
}
