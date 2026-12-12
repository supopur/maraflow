package cz.maramat.model.xref;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.Wire;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.xref.ProjectText.Access;
import cz.maramat.model.xref.ProjectText.Field;
import cz.maramat.model.xref.ProjectText.Kind;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Who reads, writes and declares each tag, register, memory bit, board pin and block. */
public final class CrossReference {

    public enum SymbolKind {
        TAG("Tag"), REGISTER("Register"), MEMORY("Memory Bit"), BOARD_PIN("Board Pin"), BLOCK("Block");

        private final String label;

        SymbolKind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record Symbol(SymbolKind kind, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * One use of a symbol. {@code detail} is the part after the symbol, such as the pin of
     * Block.Pin or the alias a board pin was written as; {@code line} is 1-based in ST code.
     */
    public record Use(Symbol symbol, Access access, Field field, int line, String context, String detail) {
    }

    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)?");
    private static final Pattern BOARD = Pattern.compile("(?i)(DI|DO|AI|AO|DIO|PWM|SOFTPWM)\\d+");
    private static final Pattern REG = Pattern.compile("(?i)REG_\\d+");
    private static final Pattern MEM = Pattern.compile("(?i)M\\d+");
    private static final Set<String> ST_WORDS = Set.of("IF", "THEN", "ELSE", "ELSIF", "END_IF", "FOR", "TO", "BY", "DO",
            "END_FOR", "WHILE", "END_WHILE", "REPEAT", "UNTIL", "END_REPEAT", "CASE", "OF", "END_CASE", "AND", "OR", "XOR",
            "NOT", "MOD", "TRUE", "FALSE", "VAR", "END_VAR", "RETURN", "EXIT");

    private CrossReference() {
    }

    public static Map<Symbol, List<Use>> build(Project project) {
        Resolver r = new Resolver(project);
        Map<Symbol, List<Use>> out = new LinkedHashMap<>();
        SPELLING.get().clear();
        for (String tag : project.getSymbolicTags().keySet()) {
            Symbol t = new Symbol(SymbolKind.TAG, tag);
            SPELLING.get().put(SymbolKind.TAG + ":" + tag.toLowerCase(Locale.ROOT), t);
            out.put(t, new ArrayList<>());
        }
        for (Field f : ProjectText.fields(project)) {
            switch (f.kind()) {
                case NAME -> {
                    if (f.what().equals("Block Name")) add(out, new Symbol(SymbolKind.BLOCK, f.get()), f, Access.DECLARE, 0, f.get(), "");
                    else if (f.what().equals("Tag")) add(out, new Symbol(SymbolKind.TAG, f.get()), f, Access.DECLARE, 0, "Tag table", "");
                }
                case REFERENCE -> {
                    String v = f.get().trim();
                    if (v.isEmpty() || v.equalsIgnoreCase("None")) continue;
                    boolean registerParam = f.what().equals("Register");
                    Resolved res = registerParam ? new Resolved(new Symbol(SymbolKind.REGISTER, r.registerName(v)), "") : r.resolve(v, f.page());
                    if (res != null) add(out, res.symbol(), f, f.access(), 0, f.what() + " = " + v, res.detail());
                }
                case CODE -> scanCode(out, r, f);
                default -> {
                }
            }
        }
        for (Page page : project.getPages()) {
            for (Wire w : page.getWires()) {
                BlockInstance src = page.findBlockById(w.getSourceBlockId());
                BlockInstance dst = page.findBlockById(w.getTargetBlockId());
                if (src == null || dst == null || w.getSourcePinIndex() >= src.getOutputs().size()
                        || w.getTargetPinIndex() >= dst.getInputs().size()) continue;
                String pin = src.getOutputs().get(w.getSourcePinIndex()).getShortName();
                String to = dst.getName() + "." + dst.getInputs().get(w.getTargetPinIndex()).getShortName();
                Field wf = new Field(project.getPages().indexOf(page), page.getName(), dst.getId(), dst.getName(),
                        "Wire", Kind.REFERENCE, Access.READ, () -> to, null);
                add(out, r.block(src.getName()), wf, Access.READ, 0, "Wire to " + to, pin);
            }
        }
        return out;
    }

    private static void scanCode(Map<Symbol, List<Use>> out, Resolver r, Field f) {
        String[] lines = f.get().split("\n", -1);
        for (int ln = 0; ln < lines.length; ln++) {
            String line = lines[ln];
            String code = stripComment(line);
            Matcher m = IDENT.matcher(code);
            while (m.find()) {
                String tok = m.group();
                if (ST_WORDS.contains(tok.toUpperCase(Locale.ROOT))) continue;
                if (m.start() > 0 && (code.charAt(m.start() - 1) == '.' || code.charAt(m.start() - 1) == '#')) continue;
                Resolved res = r.resolve(tok, f.page());
                if (res == null) continue;
                boolean write = code.substring(m.end()).stripLeading().startsWith(":=");
                add(out, res.symbol(), f, write ? Access.WRITE : Access.READ, ln + 1, line.trim(), res.detail());
            }
        }
    }

    private static String stripComment(String line) {
        int c = line.indexOf("//");
        String s = c >= 0 ? line.substring(0, c) : line;
        return s.replaceAll("\\(\\*.*?\\*\\)", " ").replaceAll("'[^']*'", " ");
    }

    /** Symbols differ only by case in the source; the first spelling seen is kept. */
    private static final ThreadLocal<Map<String, Symbol>> SPELLING = ThreadLocal.withInitial(HashMap::new);

    private static void add(Map<Symbol, List<Use>> out, Symbol s, Field f, Access a, int line, String ctx, String detail) {
        Symbol key = SPELLING.get().computeIfAbsent(s.kind() + ":" + s.name().toLowerCase(Locale.ROOT), k -> s);
        out.computeIfAbsent(key, k -> new ArrayList<>()).add(new Use(key, a, f, line, ctx, detail));
    }

    private record Resolved(Symbol symbol, String detail) {
    }

    /** Decides what a token names: tags first, then blocks, registers, memory bits and board pins. */
    private static final class Resolver {
        final Map<String, String> tags = new HashMap<>();
        final Map<String, Map<String, String>> blocksByPage = new HashMap<>();
        final Map<String, String> allBlocks = new HashMap<>();
        final Map<String, String> registers = new HashMap<>();

        Resolver(Project project) {
            for (String t : project.getSymbolicTags().keySet()) tags.put(t.toLowerCase(Locale.ROOT), t);
            for (Page p : project.getPages()) {
                Map<String, String> m = new HashMap<>();
                for (BlockInstance b : p.getAllBlockInstances()) {
                    m.put(b.getName().toLowerCase(Locale.ROOT), b.getName());
                    allBlocks.putIfAbsent(b.getName().toLowerCase(Locale.ROOT), b.getName());
                    String reg = b.getCustomProperties().get("RegisterName");
                    if (reg != null && !reg.isBlank()) registers.putIfAbsent(reg.trim().toLowerCase(Locale.ROOT), reg.trim());
                }
                blocksByPage.put(p.getName(), m);
            }
            // Ladder coil names and other shared memory that are not declared as tags.
            for (String n : project.getAllKnownRegisterAndTagNames()) {
                String low = n.toLowerCase(Locale.ROOT);
                if (tags.containsKey(low) || REG.matcher(n).matches() || MEM.matcher(n).matches() || BOARD.matcher(n).matches()) continue;
                registers.putIfAbsent(low, n);
            }
        }

        String registerName(String v) {
            return registers.getOrDefault(v.toLowerCase(Locale.ROOT), v);
        }

        Symbol block(String name) {
            return new Symbol(SymbolKind.BLOCK, name);
        }

        Resolved resolve(String tok, String page) {
            String low = tok.toLowerCase(Locale.ROOT);
            if (tags.containsKey(low)) return new Resolved(new Symbol(SymbolKind.TAG, tags.get(low)), "");
            int dot = tok.indexOf('.');
            if (dot > 0) {
                String b = tok.substring(0, dot).toLowerCase(Locale.ROOT);
                String name = blocksByPage.getOrDefault(page, Map.of()).getOrDefault(b, allBlocks.get(b));
                return name == null ? null : new Resolved(block(name), tok.substring(dot + 1));
            }
            if (registers.containsKey(low) || REG.matcher(tok).matches()) {
                return new Resolved(new Symbol(SymbolKind.REGISTER, registerName(tok)), "");
            }
            if (MEM.matcher(tok).matches()) return new Resolved(new Symbol(SymbolKind.MEMORY, tok.toUpperCase(Locale.ROOT)), "");
            if (BOARD.matcher(tok).matches() || tok.matches("P[A-E]\\d{1,2}")) {
                String phys = BlockParams.physicalPin(tok);
                if (phys != null) return new Resolved(new Symbol(SymbolKind.BOARD_PIN, phys), tok.toUpperCase(Locale.ROOT));
            }
            return null;
        }
    }

    // ------------------------------------------------------------------ rename

    /** Symbols that rename can change everywhere they are used. */
    public static boolean canRename(Symbol s) {
        return s.kind() == SymbolKind.TAG || s.kind() == SymbolKind.REGISTER;
    }

    public static boolean isValidName(String name) {
        return name != null && name.matches("[A-Za-z_][A-Za-z0-9_]*") && !ST_WORDS.contains(name.toUpperCase(Locale.ROOT));
    }

    /**
     * Renames a tag or register in every reference and in ST code; returns the page indexes that
     * changed, with -1 when project-level state such as the tag table changed.
     */
    public static Set<Integer> rename(Project project, Symbol s, String newName) {
        if (!canRename(s)) throw new IllegalArgumentException("Cannot rename " + s.kind());
        Set<Integer> changed = new java.util.TreeSet<>();
        String old = s.name();
        Pattern word = Pattern.compile("(?<![A-Za-z0-9_.#])" + Pattern.quote(old) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);
        for (Field f : ProjectText.fields(project)) {
            if (!f.editable()) continue;
            if (f.kind() == Kind.REFERENCE && f.get().trim().equalsIgnoreCase(old)) {
                f.set(newName);
                changed.add(f.pageIndex());
            } else if (f.kind() == Kind.CODE) {
                String code = f.get();
                String next = replaceOutsideComments(code, word, newName);
                if (!next.equals(code)) {
                    f.set(next);
                    changed.add(f.pageIndex());
                }
            }
        }
        if (s.kind() == SymbolKind.TAG) {
            Map<String, cz.maramat.model.DataType> tags = new LinkedHashMap<>();
            Map<String, String> descs = new LinkedHashMap<>();
            for (Map.Entry<String, cz.maramat.model.DataType> e : project.getSymbolicTags().entrySet()) {
                String k = e.getKey().equalsIgnoreCase(old) ? newName : e.getKey();
                tags.put(k, e.getValue());
                descs.put(k, project.getSymbolicTagDescriptions().getOrDefault(e.getKey(), ""));
            }
            project.getSymbolicTags().clear();
            project.getSymbolicTags().putAll(tags);
            project.getSymbolicTagDescriptions().clear();
            project.getSymbolicTagDescriptions().putAll(descs);
            changed.add(-1);
        }
        return changed;
    }

    /** Replaces matches in ST code but leaves comments and string literals alone. */
    static String replaceOutsideComments(String code, Pattern word, String with) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        int n = code.length();
        int segStart = 0;
        while (i < n) {
            char c = code.charAt(i);
            int skipEnd = -1;
            if (c == '/' && i + 1 < n && code.charAt(i + 1) == '/') {
                int e = code.indexOf('\n', i);
                skipEnd = e < 0 ? n : e;
            } else if (c == '(' && i + 1 < n && code.charAt(i + 1) == '*') {
                int e = code.indexOf("*)", i + 2);
                skipEnd = e < 0 ? n : e + 2;
            } else if (c == '\'') {
                int e = code.indexOf('\'', i + 1);
                skipEnd = e < 0 ? n : e + 1;
            }
            if (skipEnd >= 0) {
                out.append(word.matcher(code.substring(segStart, i)).replaceAll(Matcher.quoteReplacement(with)));
                out.append(code, i, skipEnd);
                i = skipEnd;
                segStart = i;
            } else {
                i++;
            }
        }
        out.append(word.matcher(code.substring(segStart)).replaceAll(Matcher.quoteReplacement(with)));
        return out.toString();
    }
}
