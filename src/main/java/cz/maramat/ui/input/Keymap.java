package cz.maramat.ui.input;

import cz.maramat.settings.OsPaths;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/**
 * Every keyboard command of the application with its shortcuts. Defaults follow the platform; changes
 * are kept in {@code keymap.properties} next to the settings. Menus and editors register here and are
 * rebound whenever the keymap changes.
 */
public final class Keymap {

    /** Where a shortcut works. Editor shortcuts take precedence over the menus while that editor has focus. */
    public enum Context {
        GLOBAL("Everywhere"),
        FBD("FBD editor"),
        LD("Ladder editor"),
        ST("ST editor");

        public final String title;

        Context(String title) {
            this.title = title;
        }
    }

    public record Command(String id, String category, String name, Context context, List<KeyStroke> defaults) {}

    // The masks come before INSTANCE: the constructor builds the defaults from them.
    private static final int M = Platform.menuMask();
    private static final int S = InputEvent.SHIFT_DOWN_MASK;
    private static final int A = InputEvent.ALT_DOWN_MASK;
    private static final int C = InputEvent.CTRL_DOWN_MASK;
    private static final Keymap INSTANCE = new Keymap();

    private final Map<String, Command> commands = new LinkedHashMap<>();
    private final Map<String, List<KeyStroke>> overrides = new LinkedHashMap<>();
    private final List<Binding> bindings = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Path file;

    private Keymap() {
        define();
        try {
            file = OsPaths.getConfigDir("MaraFlow").resolve("keymap.properties");
            load(file);
        } catch (Exception ignored) {
            file = null;
        }
    }

    public static Keymap get() {
        return INSTANCE;
    }

    // ------------------------------------------------------------------ commands

    private void define() {
        String f = "File";
        add("file.new", f, "New Project", Context.GLOBAL, ks(KeyEvent.VK_N, M));
        add("file.open", f, "Open Project", Context.GLOBAL, ks(KeyEvent.VK_O, M));
        add("file.save", f, "Save", Context.GLOBAL, ks(KeyEvent.VK_S, M));
        add("file.saveAs", f, "Save As", Context.GLOBAL, ks(KeyEvent.VK_S, M | S));
        add("file.import", f, "Import Page or Macro", Context.GLOBAL);
        add("file.exportPdf", f, "Export Project to PDF", Context.GLOBAL, ks(KeyEvent.VK_P, M));
        add("file.exportSvg", f, "Export All Pages to SVG", Context.GLOBAL);
        add("file.exportPng", f, "Export All Pages to PNG", Context.GLOBAL);
        add("file.close", f, "Close Project", Context.GLOBAL);
        if (Platform.MAC) add("file.exit", f, "Quit", Context.GLOBAL);
        else add("file.exit", f, "Exit", Context.GLOBAL, ks(KeyEvent.VK_Q, C));

        String e = "Edit";
        add("edit.undo", e, "Undo", Context.GLOBAL, ks(KeyEvent.VK_Z, M));
        if (Platform.MAC) add("edit.redo", e, "Redo", Context.GLOBAL, ks(KeyEvent.VK_Z, M | S), ks(KeyEvent.VK_Y, M));
        else add("edit.redo", e, "Redo", Context.GLOBAL, ks(KeyEvent.VK_Y, M), ks(KeyEvent.VK_Z, M | S));
        add("edit.cut", e, "Cut", Context.GLOBAL, ks(KeyEvent.VK_X, M));
        add("edit.copy", e, "Copy", Context.GLOBAL, ks(KeyEvent.VK_C, M));
        add("edit.paste", e, "Paste", Context.GLOBAL, ks(KeyEvent.VK_V, M));
        add("edit.duplicate", e, "Duplicate", Context.GLOBAL, ks(KeyEvent.VK_D, M));
        if (Platform.MAC) add("edit.delete", e, "Delete", Context.GLOBAL, ks(KeyEvent.VK_BACK_SPACE, 0), ks(KeyEvent.VK_DELETE, 0));
        else add("edit.delete", e, "Delete", Context.GLOBAL, ks(KeyEvent.VK_DELETE, 0), ks(KeyEvent.VK_BACK_SPACE, 0));
        add("edit.selectAll", e, "Select All", Context.GLOBAL, ks(KeyEvent.VK_A, M));
        add("edit.editBlocks", e, "Edit Blocks", Context.GLOBAL, ks(KeyEvent.VK_E, M));
        add("edit.find", e, "Find", Context.GLOBAL, ks(KeyEvent.VK_F, M));
        add("edit.findInProject", e, "Find in Project", Context.GLOBAL, ks(KeyEvent.VK_F, M | A));
        add("edit.replaceInProject", e, "Replace in Project", Context.GLOBAL, ks(KeyEvent.VK_R, M | A));
        add("edit.copyHelpCode", e, "Copy Help Code", Context.GLOBAL, ks(KeyEvent.VK_C, M | S));

        String v = "View";
        add("view.zoomIn", v, "Zoom In", Context.GLOBAL, ks(KeyEvent.VK_EQUALS, M), ks(KeyEvent.VK_ADD, M));
        add("view.zoomOut", v, "Zoom Out", Context.GLOBAL, ks(KeyEvent.VK_MINUS, M), ks(KeyEvent.VK_SUBTRACT, M));
        add("view.zoom100", v, "Actual Size", Context.GLOBAL, ks(KeyEvent.VK_0, M));
        add("view.fit", v, "Fit to Window", Context.GLOBAL, ks(KeyEvent.VK_1, M));
        add("view.grid", v, "Show Placement Grid", Context.GLOBAL, ks(KeyEvent.VK_QUOTE, M));
        add("view.execInfo", v, "Show Thread and Order", Context.GLOBAL);

        String p = "Project";
        add("project.compile", p, "Compile Program", Context.GLOBAL, ks(KeyEvent.VK_F7, 0), ks(KeyEvent.VK_B, M));
        add("project.sortGraphically", p, "Sort Blocks Graphically", Context.GLOBAL);
        add("project.sortOrder", p, "Sort Execution Order", Context.GLOBAL);
        add("project.xref", p, "Cross Reference", Context.GLOBAL, ks(KeyEvent.VK_X, M | S));
        add("project.tags", p, "Tags", Context.GLOBAL, ks(KeyEvent.VK_T, M | S));
        add("project.addFbd", p, "Add FBD Page", Context.GLOBAL);
        add("project.addLd", p, "Add Ladder Page", Context.GLOBAL);
        add("project.addSt", p, "Add ST Page", Context.GLOBAL);
        add("project.addMacro", p, "Add Macro", Context.GLOBAL);
        add("project.addEStop", p, "Add E-Stop Page", Context.GLOBAL);

        String sim = "Simulation";
        add("sim.start", sim, "Start Simulation", Context.GLOBAL, ks(KeyEvent.VK_F5, 0), ks(KeyEvent.VK_R, M));
        add("sim.pause", sim, "Pause Simulation", Context.GLOBAL, ks(KeyEvent.VK_F6, 0));
        add("sim.stop", sim, "Stop Simulation", Context.GLOBAL, ks(KeyEvent.VK_F5, S), ks(KeyEvent.VK_PERIOD, M));

        String c = "Communication";
        add("comm.settings", c, "Communication Settings", Context.GLOBAL);
        add("comm.unitConfig", c, "Unit Config", Context.GLOBAL);
        add("comm.upload", c, "Upload to PLC", Context.GLOBAL, ks(KeyEvent.VK_U, M));
        add("comm.uploadWatch", c, "Upload and Watch", Context.GLOBAL, ks(KeyEvent.VK_U, M | S));
        add("comm.watch", c, "Watch PLC", Context.GLOBAL, ks(KeyEvent.VK_T, M));
        add("comm.disconnect", c, "Disconnect", Context.GLOBAL);
        add("comm.rtc", c, "Set PLC Clock", Context.GLOBAL);
        add("comm.dfu", c, "Firmware Update", Context.GLOBAL);

        String w = "Window";
        add("app.settings", w, "Settings", Context.GLOBAL, ks(KeyEvent.VK_COMMA, M));
        add("window.library", w, "Library", Context.GLOBAL);
        add("window.problems", w, "Problems", Context.GLOBAL);
        add("window.scope", w, "Scope", Context.GLOBAL);
        add("window.log", w, "PLC Log", Context.GLOBAL);
        add("window.home", w, "Homescreen", Context.GLOBAL);
        add("window.resetLayout", w, "Reset Window Layout", Context.GLOBAL);
        add("help.contents", "Help", "Help Contents", Context.GLOBAL, ks(KeyEvent.VK_F1, 0), ks(KeyEvent.VK_SLASH, M | S));

        String fbd = "FBD Editor";
        add("fbd.deselect", fbd, "Clear Selection", Context.FBD, ks(KeyEvent.VK_ESCAPE, 0));
        add("fbd.nudgeLeft", fbd, "Move Selection Left", Context.FBD, ks(KeyEvent.VK_LEFT, 0));
        add("fbd.nudgeRight", fbd, "Move Selection Right", Context.FBD, ks(KeyEvent.VK_RIGHT, 0));
        add("fbd.nudgeUp", fbd, "Move Selection Up", Context.FBD, ks(KeyEvent.VK_UP, 0));
        add("fbd.nudgeDown", fbd, "Move Selection Down", Context.FBD, ks(KeyEvent.VK_DOWN, 0));

        String ld = "Ladder Editor";
        add("ld.no", ld, "Insert Normally Open Contact", Context.LD, ks(KeyEvent.VK_1, 0));
        add("ld.nc", ld, "Insert Normally Closed Contact", Context.LD, ks(KeyEvent.VK_2, 0));
        add("ld.coil", ld, "Insert Coil", Context.LD, ks(KeyEvent.VK_3, 0));
        add("ld.box", ld, "Insert Timer Box", Context.LD, ks(KeyEvent.VK_4, 0));
        add("ld.branch", ld, "Open Branch", Context.LD, ks(KeyEvent.VK_5, 0));
        add("ld.network", ld, "Insert Network", Context.LD, ks(KeyEvent.VK_ENTER, M));
        add("ld.edit", ld, "Edit Operand", Context.LD, ks(KeyEvent.VK_ENTER, 0), ks(KeyEvent.VK_F2, 0));
        add("ld.deselect", ld, "Clear Selection", Context.LD, ks(KeyEvent.VK_ESCAPE, 0));
        add("ld.prev", ld, "Previous Element", Context.LD, ks(KeyEvent.VK_LEFT, 0));
        add("ld.next", ld, "Next Element", Context.LD, ks(KeyEvent.VK_RIGHT, 0));
        add("ld.prevNetwork", ld, "Previous Network", Context.LD, ks(KeyEvent.VK_UP, 0));
        add("ld.nextNetwork", ld, "Next Network", Context.LD, ks(KeyEvent.VK_DOWN, 0));
        add("ld.moveUp", ld, "Move Network Up", Context.LD, ks(KeyEvent.VK_UP, A));
        add("ld.moveDown", ld, "Move Network Down", Context.LD, ks(KeyEvent.VK_DOWN, A));

        String st = "ST Editor";
        if (Platform.MAC) add("st.complete", st, "Show Completions", Context.ST, ks(KeyEvent.VK_SPACE, A), ks(KeyEvent.VK_SPACE, C));
        else add("st.complete", st, "Show Completions", Context.ST, ks(KeyEvent.VK_SPACE, C), ks(KeyEvent.VK_SPACE, A));
        if (Platform.MAC) add("st.replace", st, "Replace", Context.ST, ks(KeyEvent.VK_F, M | A));
        else add("st.replace", st, "Replace", Context.ST, ks(KeyEvent.VK_H, C));
        add("st.format", st, "Format Code", Context.ST, ks(KeyEvent.VK_F, M | S), ks(KeyEvent.VK_F, A | S));
        add("st.comment", st, "Comment or Uncomment Lines", Context.ST, ks(KeyEvent.VK_SLASH, M));
        add("st.declaration", st, "Go to Declaration", Context.ST, ks(KeyEvent.VK_F12, 0));
    }

    private void add(String id, String category, String name, Context context, KeyStroke... defaults) {
        commands.put(id, new Command(id, category, name, context, List.of(defaults)));
    }

    private static KeyStroke ks(int code, int mods) {
        return KeyStroke.getKeyStroke(code, mods);
    }

    public List<Command> commands() {
        return List.copyOf(commands.values());
    }

    public Command command(String id) {
        return commands.get(id);
    }

    // ------------------------------------------------------------------ shortcuts

    public List<KeyStroke> strokes(String id) {
        List<KeyStroke> o = overrides.get(id);
        if (o != null) return o;
        Command c = commands.get(id);
        return c == null ? List.of() : c.defaults();
    }

    /** The shortcut a menu shows, or null. */
    public KeyStroke primary(String id) {
        List<KeyStroke> l = strokes(id);
        return l.isEmpty() ? null : l.getFirst();
    }

    /** Shortcut text for tooltips, empty when the command has none. */
    public String text(String id) {
        return Platform.text(primary(id));
    }

    public boolean isDefault(String id) {
        return !overrides.containsKey(id);
    }

    /** Replaces every shortcut at once, as the settings window does, then saves and rebinds. */
    public void applyAll(Map<String, List<KeyStroke>> all) {
        overrides.clear();
        for (Map.Entry<String, List<KeyStroke>> en : all.entrySet()) {
            Command c = commands.get(en.getKey());
            if (c == null) continue;
            List<KeyStroke> l = List.copyOf(en.getValue());
            if (!l.equals(c.defaults())) overrides.put(en.getKey(), l);
        }
        save();
        rebind();
    }

    /** Commands other than {@code id} that use {@code ks} where {@code context} also applies. */
    public List<Command> conflicts(Map<String, List<KeyStroke>> all, String id, Context context, KeyStroke ks) {
        List<Command> out = new ArrayList<>();
        for (Command c : commands.values()) {
            if (c.id().equals(id) || c.context() != context) continue;
            List<KeyStroke> l = all.containsKey(c.id()) ? all.get(c.id()) : strokes(c.id());
            if (l.contains(ks)) out.add(c);
        }
        return out;
    }

    /** Commands of another context that use {@code ks}; an editor shortcut wins over a menu one in its editor. */
    public List<Command> shadows(Map<String, List<KeyStroke>> all, String id, Context context, KeyStroke ks) {
        List<Command> out = new ArrayList<>();
        for (Command c : commands.values()) {
            if (c.id().equals(id) || c.context() == context) continue;
            if (context != Context.GLOBAL && c.context() != Context.GLOBAL) continue;
            List<KeyStroke> l = all.containsKey(c.id()) ? all.get(c.id()) : strokes(c.id());
            if (l.contains(ks)) out.add(c);
        }
        return out;
    }

    /** Tooltip of the name and the command's current shortcut, kept up to date when the keymap changes. */
    public void tooltip(JComponent c, String name, String id) {
        Objects.requireNonNull(commands.get(id), id);
        Runnable update = () -> {
            String keys = text(id);
            c.setToolTipText(keys.isEmpty() ? name : name + "   " + keys);
        };
        update.run();
        addChangeListener(update);
    }

    public void addChangeListener(Runnable r) {
        listeners.add(r);
    }

    // ------------------------------------------------------------------ files

    public void save() {
        if (file != null) {
            try {
                save(file);
            } catch (IOException ignored) {
            }
        }
    }

    public void save(Path target) throws IOException {
        Properties p = new Properties();
        for (Map.Entry<String, List<KeyStroke>> en : overrides.entrySet()) p.setProperty(en.getKey(), encode(en.getValue()));
        try (OutputStream out = Files.newOutputStream(target)) {
            p.store(out, "MaraFlow keymap: changes from the defaults");
        }
    }

    /** Loads a keymap file; it replaces the current changes. Returns the commands it set. */
    public int load(Path source) throws IOException {
        if (!Files.exists(source)) return 0;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(source)) {
            p.load(in);
        }
        overrides.clear();
        for (String id : p.stringPropertyNames()) {
            if (commands.containsKey(id)) overrides.put(id, decode(p.getProperty(id)));
        }
        return overrides.size();
    }

    /** Reads an exported keymap; commands the file leaves out get their defaults. Nothing is applied. */
    public Map<String, List<KeyStroke>> read(Path source) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(source)) {
            p.load(in);
        }
        Map<String, List<KeyStroke>> out = new LinkedHashMap<>();
        for (Command c : commands.values()) {
            String v = p.getProperty(c.id());
            out.put(c.id(), v == null ? c.defaults() : decode(v));
        }
        return out;
    }

    public static String encode(List<KeyStroke> l) {
        List<String> parts = new ArrayList<>();
        for (KeyStroke k : l) parts.add(k.toString().replace("pressed ", ""));
        return String.join(" | ", parts);
    }

    public static List<KeyStroke> decode(String s) {
        List<KeyStroke> out = new ArrayList<>();
        if (s == null || s.isBlank()) return out;
        for (String part : s.split("\\|")) {
            KeyStroke k = KeyStroke.getKeyStroke(part.trim());
            if (k != null && !out.contains(k)) out.add(k);
        }
        return Collections.unmodifiableList(out);
    }

    // ------------------------------------------------------------------ binding

    /** Shows the command's shortcut on a menu item and makes every shortcut of it work in the window. */
    public void bindMenu(JRootPane root, JMenuItem item, String id) {
        Objects.requireNonNull(commands.get(id), id);
        Binding b = new Binding(new WeakReference<>(root), JComponent.WHEN_IN_FOCUSED_WINDOW, id, () -> item.doClick(0),
                item::isEnabled, new WeakReference<>(item));
        bindings.add(b);
        b.install(strokes(id));
    }

    /** Runs {@code action} for the command's shortcuts on {@code c} under the given input map condition. */
    public void bind(JComponent c, int condition, String id, Runnable action) {
        bind(c, condition, id, action, () -> true);
    }

    /**
     * Like {@link #bind(JComponent, int, String, Runnable)}; while {@code enabled} is false the key goes on to
     * the components around, so arrow keys still scroll a view when there is nothing to move.
     */
    public void bind(JComponent c, int condition, String id, Runnable action, BooleanSupplier enabled) {
        Objects.requireNonNull(commands.get(id), id);
        Binding b = new Binding(new WeakReference<>(c), condition, id, action, enabled, null);
        bindings.add(b);
        b.install(strokes(id));
    }

    private void rebind() {
        for (Binding b : bindings) {
            if (b.component.get() == null) {
                bindings.remove(b);
                continue;
            }
            b.install(strokes(b.id));
        }
        for (Runnable r : listeners) r.run();
    }

    private static final class Binding {
        final WeakReference<JComponent> component;
        final int condition;
        final String id;
        final Runnable action;
        final BooleanSupplier enabledWhen;
        final WeakReference<JMenuItem> menuItem;
        List<KeyStroke> installed = List.of();

        Binding(WeakReference<JComponent> component, int condition, String id, Runnable action,
                BooleanSupplier enabled, WeakReference<JMenuItem> menuItem) {
            this.component = component;
            this.condition = condition;
            this.id = id;
            this.action = action;
            this.enabledWhen = enabled;
            this.menuItem = menuItem;
        }

        void install(List<KeyStroke> strokes) {
            JComponent c = component.get();
            if (c == null) return;
            String key = "keymap." + id;
            var map = c.getInputMap(condition);
            for (KeyStroke k : installed) {
                if (key.equals(map.get(k))) map.remove(k);
            }
            JMenuItem item = menuItem == null ? null : menuItem.get();
            List<KeyStroke> own = strokes;
            if (item != null) {
                item.setAccelerator(strokes.isEmpty() ? null : strokes.getFirst());
                own = strokes.size() > 1 ? strokes.subList(1, strokes.size()) : List.of();
            }
            for (KeyStroke k : own) map.put(k, key);
            installed = List.copyOf(own);
            c.getActionMap().put(key, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    action.run();
                }

                @Override
                public boolean isEnabled() {
                    return enabledWhen.getAsBoolean();
                }
            });
        }
    }
}
