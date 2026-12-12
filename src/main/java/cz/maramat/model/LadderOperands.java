package cz.maramat.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Operand names a ladder element or box pin can take, for suggestions and for checking typed names. */
public final class LadderOperands {

    /** What a place in the network needs. */
    public enum Need {
        BOOL_READ, BOOL_WRITE, NUMBER_READ, NUMBER_WRITE;

        public boolean bool() {
            return this == BOOL_READ || this == BOOL_WRITE;
        }

        public boolean write() {
            return this == BOOL_WRITE || this == NUMBER_WRITE;
        }

        public DataType defaultType() {
            return bool() ? DataType.BOOL : DataType.INT;
        }

        public static Need of(DataType type, boolean write) {
            boolean b = type == DataType.BOOL;
            return write ? (b ? BOOL_WRITE : NUMBER_WRITE) : (b ? BOOL_READ : NUMBER_READ);
        }
    }

    /** One entry of the suggestion list. {@code create} marks the entry that makes a new tag. */
    public record Suggestion(String name, String detail, DataType type, boolean create) {}

    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern HARDWARE = Pattern.compile("(?i)(DI|DO|DIO|AI|AO|PWM|SOFTPWM)\\d+");
    private static final Pattern BUILTIN = Pattern.compile("(?i)(M\\d+|REG_\\d+)");
    private static final Pattern NUMBER = Pattern.compile("[-+]?\\d+(\\.\\d+)?");

    private LadderOperands() {}

    /** Every name the project knows, in suggestion order, with type and a short description. */
    public static List<Suggestion> all(Project project, Need need) {
        Map<String, Suggestion> out = new LinkedHashMap<>();
        if (project != null) {
            for (Map.Entry<String, DataType> t : project.getSymbolicTags().entrySet()) {
                String desc = project.getSymbolicTagDescriptions().getOrDefault(t.getKey(), "");
                add(out, new Suggestion(t.getKey(), desc.isBlank() ? "Tag" : desc, t.getValue(), false));
            }
            for (Page page : project.getPages()) {
                if (page.getLanguage() != IecLanguage.LD) continue;
                for (BlockInstance b : page.getAllBlockInstances()) {
                    for (PinInstance p : b.getOutputs()) {
                        add(out, new Suggestion(b.getName() + "." + p.getShortName(),
                                LadderBoxes.title(b) + " output", p.getDataType(), false));
                    }
                }
            }
        }
        if (need.bool()) {
            if (!need.write()) {
                for (int ch : TargetPinMap.VALID_DIO_NUMBERS) add(out, new Suggestion("DI" + ch, "Digital input", DataType.BOOL, false));
            }
            for (int ch : TargetPinMap.VALID_DIO_NUMBERS) add(out, new Suggestion("DO" + ch, "Digital output", DataType.BOOL, false));
            for (int i = 0; i < 16; i++) add(out, new Suggestion("M" + i, "Memory bit", DataType.BOOL, false));
        } else {
            if (!need.write()) {
                for (int i = 0; i < TargetPinMap.AI_COUNT; i++) add(out, new Suggestion("AI" + i, "Analog input", DataType.INT, false));
            }
            for (int i = 0; i < TargetPinMap.AO_COUNT; i++) add(out, new Suggestion("AO" + i, "Analog output", DataType.INT, false));
            for (int i = 0; i < 16; i++) add(out, new Suggestion("REG_" + i, "Register", DataType.INT, false));
        }
        if (project != null) {
            for (Map.Entry<String, DataType> g : project.getGlobalSymbols().entrySet()) {
                boolean known = out.keySet().stream().anyMatch(k -> k.equalsIgnoreCase(g.getKey()));
                if (!known && !BUILTIN.matcher(g.getKey()).matches()) {
                    add(out, new Suggestion(g.getKey(), "Shared name", g.getValue(), false));
                }
            }
        }
        List<Suggestion> fit = new ArrayList<>();
        for (Suggestion s : out.values()) {
            if (need.bool() == (s.type() == DataType.BOOL)) fit.add(s);
        }
        return fit;
    }

    private static void add(Map<String, Suggestion> out, Suggestion s) {
        out.putIfAbsent(s.name().toUpperCase(Locale.ROOT), s);
    }

    /** Suggestions for typed text: names starting with it, then names containing it; a new tag leads only when nothing starts with it. */
    public static List<Suggestion> suggest(Project project, String typed, Need need, int limit) {
        String q = typed == null ? "" : typed.trim();
        String ql = q.toLowerCase(Locale.ROOT);
        List<Suggestion> starts = new ArrayList<>();
        List<Suggestion> contains = new ArrayList<>();
        for (Suggestion s : all(project, need)) {
            String n = s.name().toLowerCase(Locale.ROOT);
            if (n.startsWith(ql)) starts.add(s);
            else if (!ql.isEmpty() && n.contains(ql)) contains.add(s);
        }
        List<Suggestion> out = new ArrayList<>(starts);
        out.addAll(contains);
        if (out.size() > limit) out = new ArrayList<>(out.subList(0, limit));
        if (!q.isEmpty() && !isKnown(project, q) && canCreateTag(q)) {
            Suggestion create = new Suggestion(q, "New tag", need.defaultType(), true);
            if (starts.isEmpty()) out.addFirst(create);
            else out.add(create);
        }
        return out;
    }

    /** True when a typed operand resolves to something: a constant, a board pin, a built-in or project name. */
    public static boolean isKnown(Project project, String operand) {
        if (operand == null || operand.isBlank()) return false;
        String t = operand.trim();
        if (NUMBER.matcher(t).matches() || t.equalsIgnoreCase("TRUE") || t.equalsIgnoreCase("FALSE")) return true;
        if (HARDWARE.matcher(t).matches() || BUILTIN.matcher(t).matches()) return true;
        if (project == null) return false;
        String u = t.toUpperCase(Locale.ROOT);
        if (project.getGlobalSymbols().containsKey(u)) return true;
        int dot = t.indexOf('.');
        if (dot > 0) {
            String left = t.substring(0, dot);
            String right = t.substring(dot + 1);
            for (Page page : project.getPages()) {
                BlockInstance b = page.findBlockByName(left);
                if (b == null) continue;
                for (PinInstance p : b.getOutputs()) if (p.getShortName().equalsIgnoreCase(right)) return true;
                for (PinInstance p : b.getInputs()) if (p.getShortName().equalsIgnoreCase(right)) return true;
            }
        }
        return false;
    }

    public static boolean canCreateTag(String name) {
        return IDENT.matcher(name).matches() && !HARDWARE.matcher(name).matches() && !BUILTIN.matcher(name).matches()
                && !name.equalsIgnoreCase("TRUE") && !name.equalsIgnoreCase("FALSE");
    }
}
