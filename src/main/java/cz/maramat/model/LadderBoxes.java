package cz.maramat.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Timer and counter boxes in ladder networks. A box wraps a catalog block: the power flow drives
 * one boolean input (IN of a timer, CU or CD of a counter), the Q output passes the power on, and
 * the other pins take operands.
 */
public final class LadderBoxes {

    public enum Type {
        TON("TON", "Main.Timers.Timer", "T", "Ladder.Box.TON"),
        TOF("TOF", "Main.Timers.Timer", "T", "Ladder.Box.TOF"),
        TP("TP", "Main.Timers.Timer", "T", "Ladder.Box.TP"),
        TONR("TONR", "Main.Timers.TONR", "T", "Ladder.Box.TONR"),
        CTU("CTU", "Main.Counters.CTU", "C", "Ladder.Box.CTU"),
        CTD("CTD", "Main.Counters.CTD", "C", "Ladder.Box.CTD"),
        CTUD("CTUD", "Main.Timers.Counter", "C", "Ladder.Box.CTUD");

        public final String title;
        public final String definitionId;
        public final String namePrefix;
        public final String libraryId;

        Type(String title, String definitionId, String namePrefix, String libraryId) {
            this.title = title;
            this.definitionId = definitionId;
            this.namePrefix = namePrefix;
            this.libraryId = libraryId;
        }

        public static Type fromLibraryId(String id) {
            for (Type t : values()) if (t.libraryId.equals(id)) return t;
            return null;
        }
    }

    private LadderBoxes() {}

    /** Creates a box with the next free instance name in the project, such as T1 or C2. */
    public static LadderElement create(Type type, Project project) {
        BlockDefinition def = BlockCatalog.getById(type.definitionId);
        if (def == null) throw new IllegalStateException("Missing catalog block " + type.definitionId);
        String name = nextInstanceName(project, type.namePrefix);
        BlockInstance b = new BlockInstance(def, name, 0, 0, 2, 10);
        if ("Main.Timers.Timer".equals(type.definitionId)) {
            b.getCustomProperties().put("TimerMode", timerMode(type.title));
        }
        // Numeric inputs start with the catalog default, such as PT 1000 or PV 10; the rest start empty.
        for (int i : operandInputs(b)) {
            PinInstance pin = b.getInputs().get(i);
            pin.setLadderOperand(pin.getDataType() == DataType.BOOL ? "" : pin.getConstantValue());
        }
        return new LadderElement(b);
    }

    public static String nextInstanceName(Project project, String prefix) {
        Set<String> used = new HashSet<>();
        if (project != null) {
            for (Page page : project.getPages()) {
                for (BlockInstance b : page.getAllBlockInstances()) {
                    used.add(b.getName().toUpperCase(Locale.ROOT));
                }
            }
        }
        for (int n = 1; ; n++) {
            String candidate = prefix + n;
            if (!used.contains(candidate.toUpperCase(Locale.ROOT))) return candidate;
        }
    }

    /** The timer parameter value for TON, TOF or TP, as the timer block's parameter list names it. */
    public static String timerMode(String type) {
        return switch (type) {
            case "TOF" -> "TOF (Off-Delay)";
            case "TP" -> "TP (Pulse)";
            default -> "TON (On-Delay)";
        };
    }

    public static String title(BlockInstance b) {
        if ("Main.Timers.Timer".equals(b.getDefinitionId())) {
            String mode = b.getCustomProperties().getOrDefault("TimerMode", "TON").trim().toUpperCase(Locale.ROOT);
            if (mode.startsWith("TOF")) return "TOF";
            if (mode.startsWith("TP")) return "TP";
            return "TON";
        }
        if ("Main.Timers.Counter".equals(b.getDefinitionId())) return "CTUD";
        return b.getTypeName();
    }

    public static boolean isEn(PinInstance pin) {
        return "En".equalsIgnoreCase(pin.getShortName());
    }

    /** Input that takes the power flow. */
    public static int powerPinIndex(BlockInstance b) {
        String name = switch (b.getDefinitionId()) {
            case "Main.Timers.Timer", "Main.Timers.TONR" -> "In";
            case "Main.Counters.CTU", "Main.Timers.Counter" -> "CU";
            case "Main.Counters.CTD" -> "CD";
            default -> null;
        };
        List<PinInstance> ins = b.getInputs();
        if (name != null) {
            for (int i = 0; i < ins.size(); i++) if (ins.get(i).getShortName().equalsIgnoreCase(name)) return i;
        }
        for (int i = 0; i < ins.size(); i++) if (isEn(ins.get(i))) return i;
        for (int i = 0; i < ins.size(); i++) if (ins.get(i).getDataType() == DataType.BOOL) return i;
        return -1;
    }

    /** Output that passes the power on: the first boolean output, or -1 when the box has none. */
    public static int powerOutIndex(BlockInstance b) {
        List<PinInstance> outs = b.getOutputs();
        for (int i = 0; i < outs.size(); i++) if (outs.get(i).getDataType() == DataType.BOOL) return i;
        return -1;
    }

    /** Inputs drawn on the left side of the box with an operand. */
    public static List<Integer> operandInputs(BlockInstance b) {
        List<Integer> out = new ArrayList<>();
        int power = powerPinIndex(b);
        Set<String> hidden = "Main.Counters.CTU".equals(b.getDefinitionId()) ? Set.of("LD", "LV") : Set.of();
        for (int i = 0; i < b.getInputs().size(); i++) {
            PinInstance pin = b.getInputs().get(i);
            if (i == power || isEn(pin) || hidden.contains(pin.getShortName().toUpperCase(Locale.ROOT))) continue;
            out.add(i);
        }
        return out;
    }

    /** Outputs drawn on the right side of the box with an operand. */
    public static List<Integer> operandOutputs(BlockInstance b) {
        List<Integer> out = new ArrayList<>();
        int q = powerOutIndex(b);
        for (int i = 0; i < b.getOutputs().size(); i++) if (i != q) out.add(i);
        return out;
    }

    /** True when a pin operand is empty: an input then reads 0 and an output is not written anywhere. */
    public static boolean isUnset(String operand) {
        return operand == null || operand.isBlank();
    }

    /** True when an output pin has a target to write. */
    public static boolean hasOutputTarget(String operand) {
        return !isUnset(operand);
    }
}
