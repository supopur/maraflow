package cz.maramat.model.params;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.TargetPinMap;
import cz.maramat.model.TimeZoneRule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one description of every block parameter. Dialogs and tables build their editors from it,
 * validation and the pin rebuild after a change also live here, so every block behaves the same.
 * Ranges match what the compiler clamps to.
 */
public final class BlockParams {

    private BlockParams() {}

    /** Shown before the block's own parameters, in this order. */
    private static final List<String> LEADING_KEYS = List.of("InputCount", "OutputCount", "DataType", "ModuloOut", "BitOrder");

    // ------------------------------------------------------------------ specs

    /** Spec of one parameter of a block type. Unknown keys become plain text. */
    public static ParamSpec spec(String defId, String key) {
        String d = defId == null ? "" : defId;
        if (key.startsWith("SimOut.")) return ParamSpec.of(key, key, ParamKind.HIDDEN);
        ParamSpec s = switch (key) {
            // Structural, shared by many blocks.
            case "InputCount" -> ParamSpec.integer(key, "Input Count", 2, 16, "").rebuildsPins();
            case "OutputCount" -> ParamSpec.integer(key, "Output Count", 2, 16, "").rebuildsPins();
            case "DataType" -> ParamSpec.of(key, "Data Type", ParamKind.DATA_TYPE).rebuildsPins();
            case "ModuloOut" -> ParamSpec.of(key, "Modulo Output", ParamKind.BOOL).rebuildsPins();
            case "BitOrder" -> ParamSpec.choice(key, "Bit Order", "LSB", "LSB First", "MSB", "MSB First");

            case "Channel" -> switch (d) {
                case "IO.IREF" -> ParamSpec.of(key, "Channel", ParamKind.INPUT_CHANNEL).rebuildsPins();
                case "IO.OREF" -> ParamSpec.of(key, "Channel", ParamKind.OUTPUT_CHANNEL).rebuildsPins();
                case "IO.PWM", "IO.ServoPwm" -> ParamSpec.of(key, "Channel", ParamKind.PWM_CHANNEL);
                default -> ParamSpec.of(key, "Channel", ParamKind.TEXT);
            };
            case "HardwareChannel" -> ParamSpec.of(key, "Hardware Pin", ParamKind.MCU_PIN);
            case "PwmMode" -> ParamSpec.choice(key, "PWM Mode", "Hardware Timer", "Hardware Timer", "Software PWM", "Software");

            // Servo
            case "FreqHz" -> ParamSpec.integer(key, "PWM Frequency", 20, 400, "Hz");
            case "MinUs" -> ParamSpec.integer(key, "Min Pulse Width", 200, 3000, "us");
            case "MaxUs" -> ParamSpec.integer(key, "Max Pulse Width", 200, 3000, "us");
            case "MinVal" -> ParamSpec.decimal(key, "Min Input", "");
            case "MaxVal" -> ParamSpec.decimal(key, "Max Input", "");

            // CH455G display
            case "SclPin" -> ParamSpec.of(key, "SCL Pin", ParamKind.DIO);
            case "SdaPin" -> ParamSpec.of(key, "SDA Pin", ParamKind.DIO);
            case "DisplayMode" -> ParamSpec.choice(key, "Display Mode",
                    "Number (Float / Int)", "Number", "Raw Digits / Segments", "Raw Segments").rebuildsPins();
            case "DigitMask" -> ParamSpec.of(key, "Active Digits", ParamKind.DIGIT_MASK).rebuildsPins();

            // Steppers
            case "CoilCount" -> ParamSpec.plainChoice(key, "Coil Count", "3", "4", "5");
            case "CoilA" -> ParamSpec.of(key, "Coil A", ParamKind.DIGITAL_OUTPUT);
            case "CoilB" -> ParamSpec.of(key, "Coil B", ParamKind.DIGITAL_OUTPUT);
            case "CoilC" -> ParamSpec.of(key, "Coil C", ParamKind.DIGITAL_OUTPUT);
            case "CoilD" -> ParamSpec.of(key, "Coil D", ParamKind.DIGITAL_OUTPUT).enabledWhen("CoilCount", "4", "5");
            case "CoilE" -> ParamSpec.of(key, "Coil E", ParamKind.DIGITAL_OUTPUT_OPTIONAL).enabledWhen("CoilCount", "5");
            case "StepMode" -> ParamSpec.plainChoice(key, "Step Mode", "Full-Step 2-Phase", "Wave 1-Phase", "Half-Step");
            case "CtrlMode" -> ParamSpec.choice(key, "Control Mode",
                    "Relative Steps", "Relative Steps", "Absolute Pos", "Absolute Position", "Velocity", "Velocity");
            case "StepPin" -> ParamSpec.of(key, "Step Pin", ParamKind.DIGITAL_OUTPUT);
            case "DirPin" -> ParamSpec.of(key, "Direction Pin", ParamKind.DIGITAL_OUTPUT);
            case "EnPin" -> ParamSpec.of(key, "Enable Pin", ParamKind.DIGITAL_OUTPUT_OPTIONAL);
            case "EnActiveLow" -> ParamSpec.of(key, "Enable Active Low", ParamKind.BOOL).enabledWhen("EnPin", "DO");

            // Encoder, tachometer
            case "EncMode" -> ParamSpec.choice(key, "Encoder Mode",
                    "HW Timer (TIM3/TIM4)", "Hardware Timer TIM3/TIM4", "SW EXTI (Any DI)", "Software EXTI");
            case "PinA" -> ParamSpec.of(key, "Pin A", ParamKind.DIGITAL_INPUT);
            case "PinB" -> ParamSpec.of(key, "Pin B", ParamKind.DIGITAL_INPUT);
            case "CountsPerRev" -> ParamSpec.integer(key, "Counts per Revolution", 1, 65535, "");
            case "InputPin" -> ParamSpec.of(key, "Input Pin", ParamKind.DIGITAL_INPUT);
            case "PulsesPerRev" -> ParamSpec.integer(key, "Pulses per Revolution", 1, 1000, "");
            case "TriggerEdge" -> ParamSpec.choice(key, "Trigger Edge", "RISING", "Rising", "FALLING", "Falling", "BOTH", "Both");
            case "TimeoutMs" -> d.startsWith("Comm.REST")
                    ? ParamSpec.integer(key, "Timeout", 100, 10000, "ms")
                    : ParamSpec.integer(key, "Timeout", 50, 60000, "ms");
            case "MinPulseUs" -> ParamSpec.integer(key, "Min Pulse", 0, 65535, "us");

            // Modbus, REST
            case "SlaveId" -> ParamSpec.integer(key, "Slave ID", 1, 247, "");
            case "RegisterType" -> d.endsWith("Write")
                    ? ParamSpec.choice(key, "Register Type",
                    "MHR - Modbus Holding Register", "Holding Register",
                    "MCO - Modbus Coil", "Coil")
                    : ParamSpec.choice(key, "Register Type",
                    "MHR - Modbus Holding Register", "Holding Register",
                    "MIR - Modbus Input Register", "Input Register",
                    "MCO - Modbus Coil", "Coil",
                    "MDI - Modbus Discrete Input", "Discrete Input");
            case "RegisterAddress" -> ParamSpec.integer(key, "Register Address", 0, 65535, "");
            case "RemoteIP" -> ParamSpec.of(key, "Remote IP", ParamKind.IP_ADDRESS);
            case "RemotePort" -> ParamSpec.integer(key, "Remote Port", 1, 65535, "");
            case "EndpointUrl" -> ParamSpec.of(key, "Endpoint URL", ParamKind.URL);
            case "JsonKey" -> ParamSpec.of(key, "JSON Key", ParamKind.TEXT);

            // 1-Wire, I2C, SPI
            case "OneWirePin" -> ParamSpec.of(key, "1-Wire Pin", ParamKind.DIO);
            case "RomAddress" -> ParamSpec.of(key, "Sensor ROM", ParamKind.ONE_WIRE_ROM)
                    .withOptions(List.of(new ParamOption("AUTO:0", "First Found"), new ParamOption("AUTO:1", "Second Found"),
                            new ParamOption("AUTO:2", "Third Found"), new ParamOption("AUTO:3", "Fourth Found")));
            case "ResolutionBits" -> ParamSpec.plainChoice(key, "Resolution", "9", "10", "11", "12").withUnit("bits");
            case "DeviceAddressHex" -> ParamSpec.of(key, "I2C Address", ParamKind.I2C_ADDRESS).withOptions(i2cAddressOptions(d));
            case "RegisterAddressHex" -> ParamSpec.of(key, "I2C Register", ParamKind.HEX_BYTE);
            case "CsPin" -> ParamSpec.of(key, "Chip Select Pin", ParamKind.MCU_PIN);
            case "BitWidth" -> ParamSpec.plainChoice(key, "Word Size", "8", "16", "32").withUnit("bits");

            // Interrupt capture
            case "InterruptSource" -> ParamSpec.of(key, "Interrupt Pin", ParamKind.DIGITAL_INPUT);
            case "CaptureMode" -> ParamSpec.choice(key, "Capture Mode",
                    "GPIO State", "GPIO State", "Pulse Width (us)", "Pulse Width",
                    "Period (us)", "Period", "Edge Count", "Edge Count");
            case "LatchPolicy" -> ParamSpec.choice(key, "Latch Policy",
                    "HOLD_FIRST_UNTIL_RST", "Hold First Until Reset", "OVERWRITE_LATEST", "Overwrite Latest");
            case "SimPulseValue" -> ParamSpec.integer(key, "Simulated Capture", 0, Integer.MAX_VALUE, "");

            // PID
            case "PidMode" -> ParamSpec.plainChoice(key, "PID Mode", "Compact", "Industrial").rebuildsPins();
            case "Action" -> ParamSpec.choice(key, "Control Action",
                    "Reverse (Heating)", "Reverse, Heating", "Direct (Cooling)", "Direct, Cooling");
            case "GainForm" -> ParamSpec.choice(key, "Gain Form", "Parallel", "Parallel", "ISA (Kp, Ti, Td)", "ISA Standard");
            case "DerivSource" -> ParamSpec.plainChoice(key, "Derivative On", "On Measurement", "On Error");
            case "OutMin" -> ParamSpec.decimal(key, "Output Min", "");
            case "OutMax" -> ParamSpec.decimal(key, "Output Max", "");
            case "DerivFilterTf" -> ParamSpec.decimal(key, "Derivative Filter", 0, 1e6, "s");
            case "Deadband" -> ParamSpec.decimal(key, "Deadband", 0, 1e9, "");

            // Registers, timers, misc
            case "RegisterName" -> ParamSpec.of(key, "Register", ParamKind.TAG);
            case "TriggerMode" -> ParamSpec.choice(key, "Trigger Mode",
                    "Continuous (While En=1)", "Continuous While En", "Rising Edge (0 -> 1)", "Rising Edge of En");
            case "RetentiveEeprom" -> ParamSpec.of(key, "Retentive in EEPROM", ParamKind.BOOL);
            case "TimerMode" -> ParamSpec.choice(key, "Timer Mode",
                    "TON (On-Delay)", "TON On-Delay", "TOF (Off-Delay)", "TOF Off-Delay", "TP (Pulse)", "TP Pulse");
            case "DaysMask" -> ParamSpec.of(key, "Days", ParamKind.WEEK_DAYS);
            case "OnTime" -> ParamSpec.of(key, "On Time", ParamKind.TIME_OF_DAY);
            case "OffTime" -> ParamSpec.of(key, "Off Time", ParamKind.TIME_OF_DAY);
            case "WindowSize" -> ParamSpec.integer(key, "Window Size", 1, 64, "samples");
            case "ArrayName" -> ParamSpec.of(key, "Array Name", ParamKind.TEXT);
            case "BitOp" -> ParamSpec.plainChoice(key, "Bit Operation",
                    "BAND", "BOR", "BXOR", "BNOT", "SHL", "SHR", "ROL", "ROR", "BSET", "BCLR", "BTST");
            case "WordOp" -> ParamSpec.choice(key, "Word Operation",
                    "PackWords", "Pack Words", "UnpackWords", "Unpack Words", "SwapBytes", "Swap Bytes");
            case "LutMode" -> ParamSpec.choice(key, "Lookup Mode",
                    "Table (Exact Index)", "Exact Index", "Interpolate (Linear)", "Linear Interpolation");
            case "TableData" -> ParamSpec.of(key, "Lookup Table", ParamKind.LOOKUP_TABLE);
            case "MinOnMs" -> ParamSpec.integer(key, "Min On Time", 0, 60000, "ms");
            case "MinOffMs" -> ParamSpec.integer(key, "Min Off Time", 0, 60000, "ms");
            case "TimeUnit" -> ParamSpec.choice(key, "Time Base",
                    "per Second", "Per Second", "per Minute", "Per Minute", "per Hour", "Per Hour");
            case "SysCmd" -> ParamSpec.plainChoice(key, "Command",
                    "FAULT", "STOP", "PAUSE", "ESTOP", "CLEAR_RETENTIVE", "FLUSH_RETENTIVE", "REBOOT", "ENTER_DFU").rebuildsPins();

            // Time zone of the date blocks
            case "TimeZone" -> ParamSpec.plainChoice(key, "Time Zone", timeZoneIds());
            case "TzStdOffsetMin" -> ParamSpec.integer(key, "Standard Offset", -720, 840, "min").enabledWhen("TimeZone", "Custom");
            case "TzDstOffsetMin" -> ParamSpec.integer(key, "DST Delta", 0, 120, "min").enabledWhen("TimeZone", "Custom");
            case "TzDstStartMonth" -> ParamSpec.integer(key, "DST Start Month", 0, 12, "").enabledWhen("TimeZone", "Custom");
            case "TzDstStartWeek" -> ParamSpec.integer(key, "DST Start Week", -1, 5, "").enabledWhen("TimeZone", "Custom");
            case "TzDstStartDow" -> ParamSpec.integer(key, "DST Start Day", 0, 31, "").enabledWhen("TimeZone", "Custom");
            case "TzDstStartHour" -> ParamSpec.integer(key, "DST Start Hour", 0, 23, "").enabledWhen("TimeZone", "Custom");
            case "TzDstEndMonth" -> ParamSpec.integer(key, "DST End Month", 0, 12, "").enabledWhen("TimeZone", "Custom");
            case "TzDstEndWeek" -> ParamSpec.integer(key, "DST End Week", -1, 5, "").enabledWhen("TimeZone", "Custom");
            case "TzDstEndDow" -> ParamSpec.integer(key, "DST End Day", 0, 31, "").enabledWhen("TimeZone", "Custom");
            case "TzDstEndHour" -> ParamSpec.integer(key, "DST End Hour", 0, 23, "").enabledWhen("TimeZone", "Custom");

            // Visual variables
            case "InputType" -> "Visual.Vars.BoolVar".equals(d)
                    ? ParamSpec.plainChoice(key, "Input Mode", "Switch", "Dialog")
                    : ParamSpec.plainChoice(key, "Input Mode", "Switch", "Slider", "Dialog");
            case "SwitchMode" -> ParamSpec.plainChoice(key, "Switch Mode", "Toggle", "Momentary").enabledWhen("InputType", "Switch");
            case "ValA" -> ParamSpec.decimal(key, "Value A", "").enabledWhen("InputType", "Switch", "Slider");
            case "ValB" -> ParamSpec.decimal(key, "Value B", "").enabledWhen("InputType", "Switch", "Slider");
            case "SliderLive" -> ParamSpec.of(key, "Live Slider", ParamKind.BOOL).enabledWhen("InputType", "Slider");
            case "CurrentValue" -> ParamSpec.of(key, "Current Value", ParamKind.HIDDEN);

            default -> null;
        };
        return s != null ? s : ParamSpec.of(key, humanize(key), ParamKind.TEXT);
    }

    /** Parameters a block type has even before they are first written to the block. */
    public static Map<String, String> implicitDefaults(String defId) {
        Map<String, String> m = new LinkedHashMap<>();
        if ("Math.Div".equals(defId)) m.put("ModuloOut", "false");
        if ("Main.Conversion.PackBits".equals(defId) || "Main.Conversion.UnpackBits".equals(defId)) m.put("BitOrder", "LSB");
        return m;
    }

    /** The block's stored parameters plus the implicit ones it has not stored yet. */
    public static Map<String, String> valuesWithDefaults(BlockInstance b) {
        Map<String, String> m = implicitDefaults(b.getDefinitionId());
        synchronized (b.getCustomProperties()) {
            m.putAll(b.getCustomProperties());
        }
        return m;
    }

    /** Specs of the parameters this block has, leading structural keys first, hidden ones left out. */
    public static List<ParamSpec> specsFor(BlockInstance b) {
        List<String> keys = new ArrayList<>(valuesWithDefaults(b).keySet());
        List<ParamSpec> out = new ArrayList<>(keys.size());
        for (String k : LEADING_KEYS) {
            if (keys.contains(k)) out.add(spec(b.getDefinitionId(), k));
        }
        for (String k : keys) {
            if (LEADING_KEYS.contains(k)) continue;
            ParamSpec s = spec(b.getDefinitionId(), k);
            if (s.kind() != ParamKind.HIDDEN) out.add(s);
        }
        return out;
    }

    private static String humanize(String key) {
        String s = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').trim();
        return s.isEmpty() ? key : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String[] timeZoneIds() {
        List<String> ids = new ArrayList<>(TimeZoneRule.PRESETS.keySet());
        ids.add("Custom");
        return ids.toArray(String[]::new);
    }

    private static List<ParamOption> i2cAddressOptions(String defId) {
        return switch (defId) {
            case "Comm.I2C.BME280" -> List.of(new ParamOption("0x76", "0x76  SDO to GND"), new ParamOption("0x77", "0x77  SDO to VDD"));
            case "Comm.I2C.SHT40" -> List.of(new ParamOption("0x44", "0x44  SHT40-AD1B"), new ParamOption("0x45", "0x45  SHT40-BD1B"));
            case "Comm.I2C.TMP75" -> {
                List<ParamOption> l = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    l.add(new ParamOption(String.format("0x%02X", 0x48 + i),
                            String.format("0x%02X  A2=%d A1=%d A0=%d", 0x48 + i, (i >> 2) & 1, (i >> 1) & 1, i & 1)));
                }
                yield List.copyOf(l);
            }
            default -> List.of();
        };
    }

    // ---------------------------------------------------------------- options

    /** Options of a list parameter, computed for pins from the target pin map. */
    public static List<ParamOption> options(ParamSpec spec, Map<String, String> siblings) {
        return switch (spec.kind()) {
            case DATA_TYPE -> {
                List<ParamOption> l = new ArrayList<>();
                for (DataType t : DataType.values()) l.add(ParamOption.of(t.name()));
                yield l;
            }
            case BOOL -> List.of(new ParamOption("false", "No"), new ParamOption("true", "Yes"));
            case DIGITAL_INPUT -> plain(TargetPinMap.diChannels());
            case DIGITAL_OUTPUT -> plain(TargetPinMap.doChannels());
            case DIGITAL_OUTPUT_OPTIONAL -> plain(TargetPinMap.doChannelsWithNone());
            case DIO -> plain(TargetPinMap.dioPinIds());
            case INPUT_CHANNEL -> plain(TargetPinMap.irefChannels());
            case OUTPUT_CHANNEL -> plain(TargetPinMap.orefChannels());
            case PWM_CHANNEL -> {
                String mode = siblings == null ? null : siblings.get("PwmMode");
                yield plain("Software PWM".equals(mode) ? TargetPinMap.softPwmChannels() : TargetPinMap.hwPwmChannels());
            }
            case MCU_PIN -> plain(mcuPins());
            default -> spec.options();
        };
    }

    private static List<ParamOption> plain(String[] values) {
        List<ParamOption> l = new ArrayList<>(values.length);
        for (String v : values) l.add(ParamOption.of(v));
        return l;
    }

    private static String[] mcuPins() {
        List<String> l = new ArrayList<>();
        for (char port = 'A'; port <= 'E'; port++) {
            for (int i = 0; i < 16; i++) l.add("P" + port + i);
        }
        return l.toArray(String[]::new);
    }

    /** Label of a stored value, or the value itself when it is not one of the options. */
    public static String labelOf(ParamSpec spec, String value, Map<String, String> siblings) {
        if (value == null) return "";
        String c = canonical(spec, value, siblings);
        for (ParamOption o : options(spec, siblings)) {
            if (o.value().equals(c)) return o.label();
        }
        return value;
    }

    private static final Pattern DIO_NAME = Pattern.compile("^(DI|DO|DIO|PWM|SOFTPWM)(\\d+)$");

    /**
     * Maps legacy and loosely written values onto the stored form of the matching option.
     * Returns the input unchanged when nothing matches.
     */
    public static String canonical(ParamSpec spec, String raw, Map<String, String> siblings) {
        if (raw == null) return "";
        String v = raw.trim();
        String u = v.toUpperCase(Locale.ROOT);
        switch (spec.key()) {
            case "InterruptSource" -> {
                if (u.startsWith("EXTI_")) v = v.substring(5);
            }
            case "CaptureMode" -> v = switch (u.replace(' ', '_')) {
                case "GPIO_STATE", "GPIO_STATE_(0/1)" -> "GPIO State";
                case "PERIOD_US", "PERIOD_(US)" -> "Period (us)";
                case "EDGE_COUNT" -> "Edge Count";
                case "PULSE_WIDTH", "PULSE_WIDTH_US", "PULSE_WIDTH_(US)" -> "Pulse Width (us)";
                default -> v;
            };
            case "RegisterType" -> {
                if (u.length() >= 3) {
                    for (ParamOption o : spec.options()) {
                        if (o.value().regionMatches(true, 0, u, 0, 3)) return o.value();
                    }
                }
            }
            default -> {
            }
        }
        if (spec.kind() == ParamKind.BOOL) {
            if (u.equals("1") || u.equals("TRUE") || u.equals("YES") || u.equals("ON")) return "true";
            if (u.equals("0") || u.equals("FALSE") || u.equals("NO") || u.equals("OFF") || u.isEmpty()) return "false";
            return v;
        }
        if (spec.kind() == ParamKind.I2C_ADDRESS || spec.kind() == ParamKind.HEX_BYTE) {
            String first = v.split("\\s+")[0];
            Integer n = parseHex(first);
            return n == null ? first : String.format("0x%02X", n);
        }
        if (spec.kind() == ParamKind.DATA_TYPE) return u;
        List<ParamOption> opts = options(spec, siblings);
        for (ParamOption o : opts) if (o.value().equals(v)) return v;
        for (ParamOption o : opts) if (o.value().equalsIgnoreCase(v) || o.label().equalsIgnoreCase(v)) return o.value();
        if (spec.key().equals("DerivSource")) {
            for (ParamOption o : opts) if (u.startsWith(o.value().toUpperCase(Locale.ROOT))) return o.value();
        }
        return v;
    }

    // -------------------------------------------------------------- validation

    /** Error message for a value, or null when it is fine. */
    public static String validate(ParamSpec spec, String raw, Map<String, String> siblings) {
        String v = raw == null ? "" : raw.trim();
        switch (spec.kind()) {
            case INT -> {
                long n;
                try {
                    n = Long.parseLong(v);
                } catch (NumberFormatException e) {
                    return "Whole number expected";
                }
                if (!Double.isNaN(spec.min()) && n < spec.min()) return "Minimum is " + (long) spec.min();
                if (!Double.isNaN(spec.max()) && n > spec.max()) return "Maximum is " + (long) spec.max();
            }
            case FLOAT -> {
                double n;
                try {
                    n = Double.parseDouble(v);
                } catch (NumberFormatException e) {
                    return "Number expected";
                }
                if (!Double.isFinite(n)) return "Number expected";
                if (!Double.isNaN(spec.min()) && n < spec.min()) return "Minimum is " + fmt(spec.min());
                if (!Double.isNaN(spec.max()) && n > spec.max()) return "Maximum is " + fmt(spec.max());
            }
            case I2C_ADDRESS -> {
                Integer n = parseHex(v.split("\\s+")[0]);
                if (n == null || n < 0x08 || n > 0x77) return "7-bit address 0x08 to 0x77 expected";
            }
            case HEX_BYTE -> {
                Integer n = parseHex(v.split("\\s+")[0]);
                if (n == null || n < 0 || n > 0xFF) return "Hex byte 0x00 to 0xFF expected";
            }
            case IP_ADDRESS -> {
                if (!isIpv4(v)) return "IPv4 address expected";
            }
            case URL -> {
                if (!(v.startsWith("http://") || v.startsWith("https://")) || v.length() < 10) return "http:// or https:// address expected";
            }
            case TIME_OF_DAY -> {
                if (parseMinutes(v) < 0) return "Time HH:MM expected";
            }
            case WEEK_DAYS -> {
                if (!v.matches("[01]{7}")) return "Seven days expected";
            }
            case DIGIT_MASK -> {
                if (!v.matches("[01]{4}")) return "Four digits expected";
            }
            case TEXT, TAG -> {
                if (v.isEmpty() && !spec.key().equals("JsonKey")) return "Value expected";
            }
            default -> {
                if (spec.kind().isClosedList()) {
                    String c = canonical(spec, v, siblings);
                    for (ParamOption o : options(spec, siblings)) if (o.value().equals(c)) return null;
                    return "Not an option: " + v;
                }
            }
        }
        return null;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? Long.toString((long) d) : Double.toString(d);
    }

    public static Integer parseHex(String s) {
        if (s == null) return null;
        String t = s.trim();
        try {
            if (t.regionMatches(true, 0, "0x", 0, 2)) return Integer.parseInt(t.substring(2), 16);
            return Integer.parseInt(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isIpv4(String s) {
        String[] p = s.split("\\.", -1);
        if (p.length != 4) return false;
        for (String x : p) {
            if (x.isEmpty() || x.length() > 3 || !x.chars().allMatch(Character::isDigit)) return false;
            if (Integer.parseInt(x) > 255) return false;
        }
        return true;
    }

    /** Minutes since midnight of "HH:MM", or -1. */
    public static int parseMinutes(String s) {
        Matcher m = Pattern.compile("^(\\d{1,2}):(\\d{2})$").matcher(s == null ? "" : s.trim());
        if (!m.matches()) return -1;
        int h = Integer.parseInt(m.group(1));
        int mi = Integer.parseInt(m.group(2));
        if (h > 23 || mi > 59) return -1;
        return h * 60 + mi;
    }

    // --------------------------------------------------------------- applying

    /**
     * Writes the changed parameters into the block and rebuilds its pins where a structural
     * parameter changed. Wires to pins that no longer exist are removed.
     */
    public static void applyChanges(Page page, BlockInstance b, Map<String, String> changed) {
        if (changed.isEmpty()) return;
        String defId = b.getDefinitionId();
        boolean ch455g = false, pid = false;
        Map<String, String> siblings = new LinkedHashMap<>(b.getCustomProperties());
        siblings.putAll(changed);
        for (Map.Entry<String, String> e : changed.entrySet()) {
            String k = e.getKey();
            ParamSpec spec = spec(defId, k);
            String v = canonical(spec, e.getValue(), siblings);
            switch (k) {
                case "InputCount" -> b.setVariableInputCount(Integer.parseInt(v));
                case "OutputCount" -> b.configureDemuxOutputs(Integer.parseInt(v));
                case "ModuloOut" -> b.setDivModuloOut(Boolean.parseBoolean(v));
                case "DataType" -> b.setPrimaryDataType(DataType.valueOf(v));
                case "Channel" -> {
                    if (b.isIoRef()) b.setIoRefChannel(v);
                    else b.getCustomProperties().put(k, v);
                }
                default -> {
                    b.getCustomProperties().put(k, v);
                    if (k.equals("DisplayMode") || k.equals("DigitMask")) ch455g = "IO.CH455G".equals(defId);
                    if (k.equals("PidMode")) pid = "Math.PID".equals(defId);
                }
            }
        }
        if (ch455g) {
            b.configureCh455gPins(b.getCustomProperties().getOrDefault("DisplayMode", "Number (Float / Int)"),
                    b.getCustomProperties().getOrDefault("DigitMask", "1111"));
        }
        if (pid) b.configurePidPins(b.getCustomProperties().getOrDefault("PidMode", "Compact"));
        if ("Main.System.SystemCmd".equals(defId)) b.syncSystemCmdVisualPin();
        int maxIns = b.getInputs().size();
        int maxOuts = b.getOutputs().size();
        page.getWires().removeIf(w -> (w.getTargetBlockId().equals(b.getId()) && w.getTargetPinIndex() >= maxIns)
                || (w.getSourceBlockId().equals(b.getId()) && w.getSourcePinIndex() >= maxOuts));
        page.updateWiresForBlock(b);
    }

    // -------------------------------------------------------------- pin usage

    /** One block parameter that claims a physical pin. */
    public record PinUse(BlockInstance block, String key, String value, boolean drives) {}

    /** Physical resource behind a pin value: DIO4 for DI4, DO4, PWM4 and PD12; AI0; AO1; or null. */
    public static String physicalPin(String value) {
        if (value == null) return null;
        String u = value.trim().toUpperCase(Locale.ROOT);
        if (u.isEmpty() || u.equals("NONE")) return null;
        Matcher m = DIO_NAME.matcher(u);
        if (m.matches()) return "DIO" + Integer.parseInt(m.group(2));
        if (u.matches("A[IO]\\d+")) return u;
        if (u.matches("P[A-E]\\d{1,2}")) {
            for (int n : TargetPinMap.VALID_DIO_NUMBERS) {
                if (TargetPinMap.mcuPinForDio(n).equals(u)) return "DIO" + n;
            }
            return u;
        }
        return null;
    }

    /** MCU pin behind a pin value, empty when there is none. */
    public static String mcuPin(String value) {
        String p = physicalPin(value);
        if (p == null) return "";
        if (p.startsWith("DIO")) return TargetPinMap.mcuPinForDio(Integer.parseInt(p.substring(3)));
        return p.startsWith("P") ? p : "";
    }

    /** Every pin claimed by any block of the project, keyed by physical pin. */
    public static Map<String, List<PinUse>> pinUsage(Project project) {
        return pinUsage(project, b -> null);
    }

    /**
     * Pin usage where {@code pending} may supply not yet applied parameter values for a block;
     * it returns null for blocks that use their stored values.
     */
    public static Map<String, List<PinUse>> pinUsage(Project project,
                                                     java.util.function.Function<BlockInstance, Map<String, String>> pending) {
        Map<String, List<PinUse>> out = new LinkedHashMap<>();
        if (project == null) return out;
        for (Page p : project.getPages()) {
            for (BlockInstance b : p.getAllBlockInstances()) {
                Map<String, String> props = pending.apply(b);
                if (props == null) {
                    synchronized (b.getCustomProperties()) {
                        props = new LinkedHashMap<>(b.getCustomProperties());
                    }
                }
                for (Map.Entry<String, String> e : props.entrySet()) {
                    ParamSpec s = spec(b.getDefinitionId(), e.getKey());
                    if (!s.kind().isPin() || !s.isEnabledBy(props.get(s.enabledByKey()))) continue;
                    String phys = physicalPin(e.getValue());
                    if (phys == null) continue;
                    boolean drives = s.kind().drivesPin()
                            && !(s.kind() == ParamKind.INPUT_CHANNEL);
                    out.computeIfAbsent(phys, x -> new ArrayList<>()).add(new PinUse(b, e.getKey(), e.getValue(), drives));
                }
            }
        }
        return out;
    }

    /** Short description of other users of a pin, as seen from the given block and key. */
    public static String usageNote(Map<String, List<PinUse>> usage, BlockInstance self, String key, String value) {
        String phys = physicalPin(value);
        if (phys == null) return "";
        List<PinUse> uses = usage.get(phys);
        if (uses == null) return "";
        List<String> names = new ArrayList<>();
        for (PinUse u : uses) {
            if (u.block() == self && Objects.equals(u.key(), key)) continue;
            String n = u.block() == self ? u.key() : u.block().getName();
            if (!names.contains(n)) names.add(n);
        }
        return String.join(", ", names);
    }

    /** True when the pin is driven by another user while this parameter also drives or reads it as output. */
    public static boolean isConflict(Map<String, List<PinUse>> usage, BlockInstance self, ParamSpec spec, String value) {
        String phys = physicalPin(value);
        if (phys == null) return false;
        List<PinUse> uses = usage.get(phys);
        if (uses == null) return false;
        boolean selfDrives = spec.kind().drivesPin();
        for (PinUse u : uses) {
            if (u.block() == self && Objects.equals(u.key(), spec.key())) continue;
            if (selfDrives || u.drives()) return true;
        }
        return false;
    }
}
