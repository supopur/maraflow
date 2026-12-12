package cz.maramat.ui.dialogs;

import cz.maramat.model.HeaderColor;
import cz.maramat.model.PlcThread;
import cz.maramat.settings.AppSettings;
import cz.maramat.sim.BlockSorter.OrderSortMode;
import cz.maramat.ui.input.CanvasNavigator;
import cz.maramat.ui.input.Keymap;
import cz.maramat.ui.input.Platform;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The settings window: a searchable list of pages on the left, the page on the right. Nothing changes
 * until Apply or OK; Restore Defaults resets the controls of the shown page.
 */
public class SettingsDialog extends JDialog {

    private final AppSettings settings = AppSettings.get();
    private final AppSettings defaults = AppSettings.defaults();
    private final Runnable onSettingsApplied;

    /** A control bound to one setting. */
    private record Field(Runnable load, Runnable loadDefault, Runnable store) {}

    private final Map<String, List<Field>> fields = new LinkedHashMap<>();
    private final Map<String, String> searchText = new LinkedHashMap<>();
    private final Map<String, JComponent> pages = new LinkedHashMap<>();
    private String buildingPage;

    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final DefaultListModel<String> pageListModel = new DefaultListModel<>();
    private final JList<String> pageList = new JList<>(pageListModel);
    private final JTextField searchField = new JTextField();

    private final Map<String, List<KeyStroke>> keys = new LinkedHashMap<>();
    private KeymapModel keymapModel;

    public SettingsDialog(Frame owner, Runnable onSettingsApplied) {
        super(owner, "Settings", true);
        this.onSettingsApplied = onSettingsApplied;
        for (Keymap.Command c : Keymap.get().commands()) keys.put(c.id(), Keymap.get().strokes(c.id()));
        buildUi();
        int w = settings.scale(900);
        int h = settings.scale(620);
        setMinimumSize(new Dimension(settings.scale(720), settings.scale(480)));
        setSize(w, h);
        setLocationRelativeTo(owner);
    }

    // =====================================================================
    // Frame
    // =====================================================================

    private void buildUi() {
        page("Appearance", this::buildAppearance);
        page("General", this::buildGeneral);
        page("Mouse and Trackpad", this::buildNavigation);
        page("Keymap", this::buildKeymap);
        page("Editors", this::buildEditors);
        page("ST Editor", this::buildStEditor);
        page("Simulation", this::buildSimulation);
        page("Communication", this::buildCommunication);
        for (List<Field> l : fields.values()) l.forEach(f -> f.load().run());

        pageList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pageList.setFixedCellHeight(settings.scale(26));
        pageList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
                l.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 6));
                return l;
            }
        });
        pageList.addListSelectionListener(e -> {
            String p = pageList.getSelectedValue();
            if (p != null) cards.show(cardPanel, p);
        });
        filterPages();
        searchField.putClientProperty("JTextField.placeholderText", "Search settings");
        searchField.putClientProperty("JTextField.showClearButton", true);
        searchField.getDocument().addDocumentListener(onChange(this::filterPages));

        JPanel left = new JPanel(new BorderLayout(0, 6));
        left.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 0));
        left.add(searchField, BorderLayout.NORTH);
        JScrollPane listScroll = new JScrollPane(pageList);
        left.add(listScroll, BorderLayout.CENTER);
        left.setMinimumSize(new Dimension(settings.scale(170), 0));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, cardPanel);
        split.setDividerLocation(settings.scale(200));
        split.setBorder(null);
        split.setDividerSize(6);

        JButton restore = new JButton("Restore Defaults");
        restore.setToolTipText("Resets the controls of this page");
        restore.addActionListener(e -> restoreCurrentPage());
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton apply = new JButton("Apply");
        apply.addActionListener(e -> applyAll());
        JButton ok = new JButton("OK");
        ok.addActionListener(e -> {
            applyAll();
            dispose();
        });
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        JPanel leftButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        leftButtons.add(restore);
        JPanel rightButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightButtons.add(cancel);
        rightButtons.add(apply);
        rightButtons.add(ok);
        buttons.add(leftButtons, BorderLayout.WEST);
        buttons.add(rightButtons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.add(split, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void page(String name, Consumer<Form> build) {
        buildingPage = name;
        fields.put(name, new ArrayList<>());
        Form form = new Form(name);
        build.accept(form);
        form.finish();
        JComponent shown = form.fillsPage ? form : wrapScroll(form);
        pages.put(name, shown);
        cardPanel.add(shown, name);
        searchText.put(name, (name + " " + collectText(form)).toLowerCase(Locale.ROOT));
    }

    private static JComponent wrapScroll(JComponent c) {
        JPanel holder = new JPanel(new BorderLayout());
        holder.add(c, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    private static String collectText(Container c) {
        StringBuilder sb = new StringBuilder();
        for (Component child : c.getComponents()) {
            if (child instanceof JLabel l && l.getText() != null) sb.append(l.getText()).append(' ');
            if (child instanceof JCheckBox b && b.getText() != null) sb.append(b.getText()).append(' ');
            if (child instanceof JComponent jc && jc.getToolTipText() != null) sb.append(jc.getToolTipText()).append(' ');
            if (child instanceof Container cc) sb.append(collectText(cc));
        }
        return sb.toString();
    }

    private void filterPages() {
        String q = searchField.getText().trim().toLowerCase(Locale.ROOT);
        String keep = pageList.getSelectedValue();
        pageListModel.clear();
        for (String name : pages.keySet()) {
            if (q.isEmpty() || searchText.get(name).contains(q) || keymapMatches(name, q)) pageListModel.addElement(name);
        }
        if (keep != null && pageListModel.contains(keep)) pageList.setSelectedValue(keep, true);
        else if (!pageListModel.isEmpty()) pageList.setSelectedIndex(0);
        if (keymapModel != null && "Keymap".equals(pageList.getSelectedValue()) && !q.isEmpty()) {
            keymapModel.setQuery(q);
        }
    }

    private boolean keymapMatches(String page, String q) {
        if (!"Keymap".equals(page)) return false;
        for (Keymap.Command c : Keymap.get().commands()) {
            if (c.name().toLowerCase(Locale.ROOT).contains(q) || c.category().toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        return false;
    }

    private void restoreCurrentPage() {
        String p = pageList.getSelectedValue();
        if (p == null) return;
        if ("Keymap".equals(p)) {
            for (Keymap.Command c : Keymap.get().commands()) keys.put(c.id(), c.defaults());
            keymapModel.refresh();
            return;
        }
        for (Field f : fields.getOrDefault(p, List.of())) f.loadDefault().run();
    }

    private void applyAll() {
        boolean menuBarBefore = settings.isMacScreenMenuBar();
        for (List<Field> l : fields.values()) l.forEach(f -> f.store().run());
        settings.save();
        settings.applySettingsToUi();
        Keymap.get().applyAll(keys);
        if (onSettingsApplied != null) onSettingsApplied.run();
        if (Platform.MAC && menuBarBefore != settings.isMacScreenMenuBar()) {
            JOptionPane.showMessageDialog(this, "The menu bar changes at the next launch.", "Settings",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    // =====================================================================
    // Pages
    // =====================================================================

    private void buildAppearance(Form f) {
        f.section("Theme");
        f.row("Theme", combo(AppSettings.Theme.values(), AppSettings.Theme::getDisplayName,
                AppSettings::getTheme, AppSettings::setTheme));
        f.row("Interface size", percentSlider(75, 250, 25, AppSettings::getUiScalePercent, AppSettings::setUiScalePercent));
        f.check(check("Smooth text edges", AppSettings::isAntialiasText, AppSettings::setAntialiasText));

        f.section("Diagrams");
        f.row("Block header color", headerColorCombo());
        f.check(check("Show the placement grid", AppSettings::isShowGridByDefault, AppSettings::setShowGridByDefault));
        f.check(check("Show thread and order on blocks and networks", AppSettings::isShowExecInfoByDefault,
                AppSettings::setShowExecInfoByDefault));
    }

    private void buildGeneral(Form f) {
        f.section("Startup and Files");
        f.check(check("Open the last project at startup", AppSettings::isReopenLastProject, AppSettings::setReopenLastProject));
        f.row("Recent projects", spinner(1, 30, 1, AppSettings::getRecentProjectsLimit, AppSettings::setRecentProjectsLimit));
        f.check(check("Keep the previous version as a .bak file when saving", AppSettings::isBackupOnSave,
                AppSettings::setBackupOnSave));

        f.section("Editing");
        f.row("Undo steps", spinner(10, 500, 10, AppSettings::getUndoLimit, AppSettings::setUndoLimit));

        f.section("Help");
        f.row("Help language", combo(new String[]{"auto", "en", "cs"},
                v -> switch (v) {
                    case "en" -> "English";
                    case "cs" -> "Čeština";
                    default -> "Same as the system";
                }, AppSettings::getHelpLanguage, AppSettings::setHelpLanguage));

        if (Platform.MAC) {
            f.section("macOS");
            f.check(check("Show the menus in the macOS menu bar", AppSettings::isMacScreenMenuBar, AppSettings::setMacScreenMenuBar));
            f.note("Applies at the next launch.");
        }
    }

    private void buildNavigation(Form f) {
        String mod = Platform.MAC ? "⌘" : "Ctrl";
        f.section("Scrolling and Zoom");
        f.row("Mouse wheel", combo(new Boolean[]{false, true},
                v -> v ? "Zooms, " + mod + " with the wheel scrolls" : "Scrolls, " + mod + " with the wheel zooms",
                AppSettings::isWheelZooms, AppSettings::setWheelZooms));
        JCheckBox pinch = check("Pinch on the trackpad to zoom", AppSettings::isPinchZoom, AppSettings::setPinchZoom);
        if (Platform.MAC && !CanvasNavigator.isPinchSupported()) {
            pinch.setEnabled(false);
            pinch.setToolTipText("Pinch works in the packaged app and when started with java -jar");
        }
        if (Platform.MAC) f.check(pinch);
        f.check(check("Zoom toward the pointer", AppSettings::isZoomToPointer, AppSettings::setZoomToPointer));
        f.row("Zoom speed", percentSlider(25, 300, 25, AppSettings::getZoomSpeedPercent, AppSettings::setZoomSpeedPercent));
        f.row("Scroll speed", percentSlider(25, 400, 25, AppSettings::getScrollSpeedPercent, AppSettings::setScrollSpeedPercent));

        f.section("Panning");
        f.check(check("Hold Space and drag to pan", AppSettings::isSpaceDragPan, AppSettings::setSpaceDragPan));
        f.check(check("Drag with the middle mouse button to pan", AppSettings::isMiddleDragPan, AppSettings::setMiddleDragPan));

        f.section("Selection");
        f.info("Add to selection", "Shift-click");
        f.info("Add or remove one item", (Platform.MAC ? "⌘" : "Ctrl") + "-click");
        f.info("Copy while dragging", (Platform.MAC ? "⌥" : "Alt") + " while dropping");
        f.info("Context menu", Platform.MAC ? "Right-click or ⌃-click" : "Right-click");
    }

    private void buildEditors(Form f) {
        f.section("All Diagrams");
        f.row("Zoom for new editors", spinner(40, 400, 10, AppSettings::getDefaultZoomPercent, AppSettings::setDefaultZoomPercent),
                new JLabel("%"));
        f.row("Default thread", threadCombo());
        f.row("Execution order sort", combo(OrderSortMode.values(),
                m -> m == OrderSortMode.DATAFLOW ? "By data flow" : "By position",
                AppSettings::getDefaultSortMode, AppSettings::setDefaultSortMode));

        f.section("FBD");
        f.check(check("Bundle parallel wires into a bus automatically", AppSettings::isAutoBundleBus, AppSettings::setAutoBundleBus));

        f.section("Ladder");
        f.check(check("Edit the operand right after inserting an element", AppSettings::isLdEditOperandOnInsert,
                AppSettings::setLdEditOperandOnInsert));
        f.row("Operand suggestions", spinner(5, 200, 5, AppSettings::getLdSuggestionLimit, AppSettings::setLdSuggestionLimit));
    }

    private void buildStEditor(Form f) {
        f.section("Text");
        f.row("Font size", spinner(9, 28, 1, AppSettings::getStFontSize, AppSettings::setStFontSize));
        f.row("Indent width", spinner(2, 8, 1, AppSettings::getStIndentWidth, AppSettings::setStIndentWidth));

        f.section("Completion");
        f.check(check("Suggest names and keywords", AppSettings::isStIntelliSenseEnabled, AppSettings::setStIntelliSenseEnabled));
        f.check(check("Show suggestions while typing", AppSettings::isStAutoPopup, AppSettings::setStAutoPopup));
        f.row("Suggestion delay", spinner(50, 1000, 25, AppSettings::getStPopupDelayMs, AppSettings::setStPopupDelayMs),
                new JLabel("ms"));

        f.section("Problems");
        f.check(check("Check the code while typing", AppSettings::isStRealtimeDiagnostics, AppSettings::setStRealtimeDiagnostics));
        f.check(check("Mark problems in the line number gutter", AppSettings::isStGutterMarkers, AppSettings::setStGutterMarkers));
        f.check(check("Underline problems in the code", AppSettings::isStSquigglyUnderlines, AppSettings::setStSquigglyUnderlines));
    }

    private void buildSimulation(Form f) {
        f.section("Scope");
        f.row("History per channel", spinner(1_000, 2_000_000, 10_000, AppSettings::getScopeHistorySamples,
                AppSettings::setScopeHistorySamples), new JLabel("samples"));
    }

    private void buildCommunication(Form f) {
        f.section("Connection");
        f.row("Default method", combo(new String[]{"USB (CDC)", "RS485 (Serial)", "Ethernet (TCP)"},
                v -> v.replaceAll("\\s*\\(.*\\)", ""), AppSettings::getDefaultCommMethod, AppSettings::setDefaultCommMethod));
        f.row("Default baud rate", combo(new String[]{"9600", "19200", "38400", "57600", "115200", "230400", "460800", "921600"},
                v -> v, AppSettings::getDefaultBaudRate, AppSettings::setDefaultBaudRate));
        f.row("Default serial port", text(AppSettings::getDefaultSerialPort, AppSettings::setDefaultSerialPort));

        f.section("Uploads");
        f.row("Set the PLC clock", combo(new String[]{"Ask", "Always sync", "Never sync"},
                v -> switch (v) {
                    case "Always sync" -> "Always";
                    case "Never sync" -> "Never";
                    default -> "Ask each time";
                }, AppSettings::getRtcDefaultAction, AppSettings::setRtcDefaultAction));
        f.row("REST blocks", combo(new String[]{"Real client", "Simulate"},
                v -> "Simulate".equals(v) ? "Simulated in the simulator" : "Real requests",
                AppSettings::getRestSimMode, AppSettings::setRestSimMode));
    }

    // =====================================================================
    // Keymap page
    // =====================================================================

    private void buildKeymap(Form f) {
        f.fillsPage = true;
        keymapModel = new KeymapModel();
        JTable table = new JTable(keymapModel);
        table.setRowHeight(settings.scale(22));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(settings.scale(230));
        table.getColumnModel().getColumn(1).setPreferredWidth(settings.scale(110));
        table.getColumnModel().getColumn(2).setPreferredWidth(settings.scale(110));
        table.getColumnModel().getColumn(3).setPreferredWidth(settings.scale(160));
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                Keymap.Command c = keymapModel.at(row);
                boolean changed = !keys.get(c.id()).equals(c.defaults());
                boolean conflict = hasConflict(c);
                l.setFont(t.getFont().deriveFont(changed && col == 3 ? Font.BOLD : Font.PLAIN));
                if (!sel) l.setForeground(conflict && col == 3 ? new Color(0xC6, 0x28, 0x28) : t.getForeground());
                l.setToolTipText(conflict ? "Another command here uses the same key" : null);
                return l;
            }
        });

        JTextField filter = new JTextField();
        filter.putClientProperty("JTextField.placeholderText", "Filter commands");
        filter.putClientProperty("JTextField.showClearButton", true);
        filter.getDocument().addDocumentListener(onChange(() -> keymapModel.setQuery(filter.getText())));
        JComboBox<String> show = new JComboBox<>(new String[]{"All commands", "Changed", "Conflicts"});
        show.addActionListener(e -> keymapModel.setShow(show.getSelectedIndex()));
        JButton byKey = new JButton("Find by Key...");
        byKey.addActionListener(e -> {
            KeyStroke ks = KeyCapture.ask(this, "Find by Key", null, null);
            if (ks != null) {
                filter.setText("");
                keymapModel.setStroke(ks);
            }
        });

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(filter, BorderLayout.CENTER);
        JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        topRight.add(show);
        topRight.add(byKey);
        top.add(topRight, BorderLayout.EAST);

        JButton change = new JButton("Change...");
        JButton add = new JButton("Add...");
        JButton clear = new JButton("Remove");
        JButton reset = new JButton("Reset");
        JButton importBtn = new JButton("Import...");
        JButton exportBtn = new JButton("Export...");
        Runnable updateButtons = () -> {
            boolean any = table.getSelectedRow() >= 0;
            change.setEnabled(any);
            add.setEnabled(any);
            clear.setEnabled(any && !keys.get(keymapModel.at(table.getSelectedRow()).id()).isEmpty());
            reset.setEnabled(any && !keys.get(keymapModel.at(table.getSelectedRow()).id())
                    .equals(keymapModel.at(table.getSelectedRow()).defaults()));
        };
        table.getSelectionModel().addListSelectionListener(e -> updateButtons.run());
        keymapModel.addTableModelListener(e -> updateButtons.run());
        updateButtons.run();

        change.addActionListener(e -> record(table, true));
        add.addActionListener(e -> record(table, false));
        clear.addActionListener(e -> {
            Keymap.Command c = selected(table);
            if (c == null) return;
            keys.put(c.id(), List.of());
            keymapModel.refreshKeepSelection(table, c);
        });
        reset.addActionListener(e -> {
            Keymap.Command c = selected(table);
            if (c == null) return;
            keys.put(c.id(), c.defaults());
            keymapModel.refreshKeepSelection(table, c);
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) record(table, true);
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "change");
        table.getActionMap().put("change", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (table.getSelectedRow() >= 0) record(table, true);
            }
        });
        exportBtn.addActionListener(e -> exportKeymap());
        importBtn.addActionListener(e -> importKeymap());

        JPanel bottom = new JPanel(new BorderLayout());
        JPanel rowButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        rowButtons.add(change);
        rowButtons.add(add);
        rowButtons.add(clear);
        rowButtons.add(reset);
        JPanel fileButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        fileButtons.add(importBtn);
        fileButtons.add(exportBtn);
        bottom.add(rowButtons, BorderLayout.WEST);
        bottom.add(fileButtons, BorderLayout.EAST);

        f.setLayout(new BorderLayout(0, 8));
        f.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JLabel title = new JLabel("Keymap");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 2f));
        JPanel head = new JPanel(new BorderLayout(0, 8));
        head.add(title, BorderLayout.NORTH);
        head.add(top, BorderLayout.CENTER);
        f.add(head, BorderLayout.NORTH);
        f.add(new JScrollPane(table), BorderLayout.CENTER);
        f.add(bottom, BorderLayout.SOUTH);
    }

    private Keymap.Command selected(JTable table) {
        int r = table.getSelectedRow();
        return r < 0 ? null : keymapModel.at(r);
    }

    private void record(JTable table, boolean replace) {
        Keymap.Command c = selected(table);
        if (c == null) return;
        KeyStroke ks = KeyCapture.ask(this, (replace ? "Change Shortcut: " : "Add Shortcut: ") + c.name(), c, keys);
        if (ks == null) return;
        for (Keymap.Command other : Keymap.get().conflicts(keys, c.id(), c.context(), ks)) {
            List<KeyStroke> l = new ArrayList<>(keys.get(other.id()));
            l.remove(ks);
            keys.put(other.id(), List.copyOf(l));
        }
        List<KeyStroke> l = replace ? new ArrayList<>() : new ArrayList<>(keys.get(c.id()));
        if (!l.contains(ks)) l.add(ks);
        keys.put(c.id(), List.copyOf(l));
        keymapModel.refreshKeepSelection(table, c);
    }

    private boolean hasConflict(Keymap.Command c) {
        for (KeyStroke ks : keys.get(c.id())) {
            if (!Keymap.get().conflicts(keys, c.id(), c.context(), ks).isEmpty()) return true;
        }
        return false;
    }

    private void exportKeymap() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Export Keymap");
        fc.setFileFilter(new FileNameExtensionFilter("Keymap", "keymap", "properties"));
        fc.setSelectedFile(new File("MaraFlow.keymap"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Properties p = new Properties();
        for (Keymap.Command c : Keymap.get().commands()) {
            p.setProperty(c.id(), Keymap.encode(keys.get(c.id())));
        }
        try (OutputStream out = Files.newOutputStream(fc.getSelectedFile().toPath())) {
            p.store(out, "MaraFlow keymap");
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not export the keymap:\n" + ex.getMessage(), "Export Keymap",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void importKeymap() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Import Keymap");
        fc.setFileFilter(new FileNameExtensionFilter("Keymap", "keymap", "properties"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            keys.putAll(Keymap.get().read(fc.getSelectedFile().toPath()));
            keymapModel.refresh();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not read the keymap:\n" + ex.getMessage(), "Import Keymap",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private final class KeymapModel extends AbstractTableModel {
        private final List<Keymap.Command> rows = new ArrayList<>();
        private String query = "";
        private int show;
        private KeyStroke stroke;

        KeymapModel() {
            refresh();
        }

        void setQuery(String q) {
            query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            if (!query.isEmpty()) stroke = null;
            refresh();
        }

        void setShow(int s) {
            show = s;
            refresh();
        }

        void setStroke(KeyStroke ks) {
            stroke = ks;
            query = "";
            refresh();
        }

        Keymap.Command at(int row) {
            return rows.get(row);
        }

        void refresh() {
            rows.clear();
            for (Keymap.Command c : Keymap.get().commands()) {
                List<KeyStroke> l = keys.get(c.id());
                if (stroke != null && !l.contains(stroke)) continue;
                if (show == 1 && l.equals(c.defaults())) continue;
                if (show == 2 && !hasConflict(c)) continue;
                if (!query.isEmpty()) {
                    String hay = (c.name() + " " + c.category() + " " + c.context().title + " " + shortcutText(l))
                            .toLowerCase(Locale.ROOT);
                    if (!hay.contains(query)) continue;
                }
                rows.add(c);
            }
            fireTableDataChanged();
        }

        void refreshKeepSelection(JTable table, Keymap.Command c) {
            refresh();
            int i = rows.indexOf(c);
            if (i >= 0) {
                table.setRowSelectionInterval(i, i);
                table.scrollRectToVisible(table.getCellRect(i, 0, true));
            }
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int col) {
            return switch (col) {
                case 0 -> "Command";
                case 1 -> "Group";
                case 2 -> "Works in";
                default -> "Shortcut";
            };
        }

        @Override
        public Object getValueAt(int row, int col) {
            Keymap.Command c = rows.get(row);
            return switch (col) {
                case 0 -> c.name();
                case 1 -> c.category();
                case 2 -> c.context().title;
                default -> shortcutText(keys.get(c.id()));
            };
        }
    }

    private static String shortcutText(List<KeyStroke> l) {
        List<String> parts = new ArrayList<>();
        for (KeyStroke k : l) parts.add(Platform.text(k));
        return String.join(",  ", parts);
    }

    /** A small window that records one key combination. */
    private static final class KeyCapture extends JDialog {
        private KeyStroke result;
        private KeyStroke pending;

        private KeyCapture(Window owner, String title, Keymap.Command cmd, Map<String, List<KeyStroke>> keys) {
            super(owner, title, ModalityType.APPLICATION_MODAL);
            JTextField field = new JTextField();
            field.setEditable(false);
            field.setHorizontalAlignment(SwingConstants.CENTER);
            field.setFont(field.getFont().deriveFont(Font.BOLD, field.getFont().getSize2D() + 4f));
            field.setFocusTraversalKeysEnabled(false);
            field.putClientProperty("JTextField.placeholderText", "Press a key combination");
            JLabel status = new JLabel(" ");
            status.setForeground(new Color(0xB2, 0x5B, 0x00));
            JButton ok = new JButton("OK");
            ok.setEnabled(false);
            JButton cancel = new JButton("Cancel");
            field.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    e.consume();
                    int code = e.getKeyCode();
                    if (code == KeyEvent.VK_SHIFT || code == KeyEvent.VK_CONTROL || code == KeyEvent.VK_ALT
                            || code == KeyEvent.VK_META || code == KeyEvent.VK_ALT_GRAPH || code == KeyEvent.VK_UNDEFINED) {
                        return;
                    }
                    pending = KeyStroke.getKeyStroke(code, e.getModifiersEx() & (KeyEvent.SHIFT_DOWN_MASK
                            | KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK | KeyEvent.META_DOWN_MASK));
                    field.setText(Platform.text(pending));
                    ok.setEnabled(true);
                    status.setText(describe(cmd, keys, pending));
                }

                @Override
                public void keyTyped(KeyEvent e) {
                    e.consume();
                }
            });
            ok.addActionListener(e -> {
                result = pending;
                dispose();
            });
            cancel.addActionListener(e -> dispose());

            JPanel body = new JPanel(new BorderLayout(0, 8));
            body.setBorder(BorderFactory.createEmptyBorder(14, 14, 10, 14));
            body.add(field, BorderLayout.NORTH);
            body.add(status, BorderLayout.CENTER);
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            buttons.add(cancel);
            buttons.add(ok);
            body.add(buttons, BorderLayout.SOUTH);
            setContentPane(body);
            setSize(AppSettings.get().scale(420), AppSettings.get().scale(170));
            setLocationRelativeTo(owner);
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowOpened(java.awt.event.WindowEvent e) {
                    field.requestFocusInWindow();
                }
            });
        }

        private static String describe(Keymap.Command cmd, Map<String, List<KeyStroke>> keys, KeyStroke ks) {
            if (cmd == null || keys == null) return " ";
            List<String> notes = new ArrayList<>();
            List<Keymap.Command> clash = Keymap.get().conflicts(keys, cmd.id(), cmd.context(), ks);
            if (!clash.isEmpty()) notes.add("Taken from " + names(clash) + ".");
            List<Keymap.Command> shadow = Keymap.get().shadows(keys, cmd.id(), cmd.context(), ks);
            for (Keymap.Command s : shadow) {
                if (cmd.context() == Keymap.Context.GLOBAL) {
                    notes.add("In the " + s.context().title + " this key runs " + s.name() + ".");
                } else {
                    notes.add("Here it replaces " + s.name() + ".");
                }
            }
            return notes.isEmpty() ? " " : String.join(" ", notes);
        }

        private static String names(List<Keymap.Command> l) {
            List<String> n = new ArrayList<>();
            for (Keymap.Command c : l) n.add(c.name());
            return String.join(", ", n);
        }

        static KeyStroke ask(Window owner, String title, Keymap.Command cmd, Map<String, List<KeyStroke>> keys) {
            KeyCapture d = new KeyCapture(owner, title, cmd, keys);
            d.setVisible(true);
            return d.result;
        }
    }

    // =====================================================================
    // Controls bound to settings
    // =====================================================================

    private void bindField(Runnable load, Runnable loadDefault, Runnable store) {
        fields.get(buildingPage).add(new Field(load, loadDefault, store));
    }

    private JCheckBox check(String text, Function<AppSettings, Boolean> get, BiConsumer<AppSettings, Boolean> set) {
        JCheckBox cb = new JCheckBox(text);
        bindField(() -> cb.setSelected(get.apply(settings)), () -> cb.setSelected(get.apply(defaults)),
                () -> set.accept(settings, cb.isSelected()));
        return cb;
    }

    private JSpinner spinner(int min, int max, int step, Function<AppSettings, Integer> get, BiConsumer<AppSettings, Integer> set) {
        JSpinner sp = new JSpinner(new SpinnerNumberModel(Math.clamp(get.apply(settings), min, max), min, max, step));
        sp.setPreferredSize(new Dimension(settings.scale(100), sp.getPreferredSize().height));
        bindField(() -> sp.setValue(Math.clamp(get.apply(settings), min, max)),
                () -> sp.setValue(Math.clamp(get.apply(defaults), min, max)),
                () -> set.accept(settings, ((Number) sp.getValue()).intValue()));
        return sp;
    }

    private JTextField text(Function<AppSettings, String> get, BiConsumer<AppSettings, String> set) {
        JTextField tf = new JTextField(18);
        bindField(() -> tf.setText(get.apply(settings)), () -> tf.setText(get.apply(defaults)),
                () -> set.accept(settings, tf.getText().trim()));
        return tf;
    }

    private <T> JComboBox<T> combo(T[] values, Function<T, String> label, Function<AppSettings, T> get, BiConsumer<AppSettings, T> set) {
        JComboBox<T> cb = new JComboBox<>(values);
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override
            @SuppressWarnings("unchecked")
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                super.getListCellRendererComponent(list, value, index, sel, focus);
                setText(value == null ? "" : label.apply((T) value));
                return this;
            }
        });
        bindField(() -> cb.setSelectedItem(get.apply(settings)), () -> cb.setSelectedItem(get.apply(defaults)),
                () -> {
                    @SuppressWarnings("unchecked") T v = (T) cb.getSelectedItem();
                    if (v != null) set.accept(settings, v);
                });
        return cb;
    }

    private JComponent percentSlider(int min, int max, int step, Function<AppSettings, Integer> get, BiConsumer<AppSettings, Integer> set) {
        JSlider slider = new JSlider(min, max, Math.clamp(get.apply(settings), min, max));
        slider.setMajorTickSpacing(step);
        slider.setSnapToTicks(true);
        slider.setPaintTicks(true);
        JLabel value = new JLabel();
        value.setPreferredSize(new Dimension(settings.scale(44), value.getPreferredSize().height));
        slider.addChangeListener(e -> value.setText(slider.getValue() + "%"));
        bindField(() -> slider.setValue(Math.clamp(get.apply(settings), min, max)),
                () -> slider.setValue(Math.clamp(get.apply(defaults), min, max)),
                () -> set.accept(settings, slider.getValue()));
        JPanel p = new JPanel(new BorderLayout(8, 0));
        slider.setPreferredSize(new Dimension(settings.scale(240), slider.getPreferredSize().height));
        p.add(slider, BorderLayout.CENTER);
        p.add(value, BorderLayout.EAST);
        value.setText(slider.getValue() + "%");
        return p;
    }

    private JComboBox<HeaderColor> headerColorCombo() {
        JComboBox<HeaderColor> cb = combo(HeaderColor.values(), c -> {
            String n = c.name().replaceFirst("^CL_", "").toLowerCase(Locale.ROOT);
            return Character.toUpperCase(n.charAt(0)) + n.substring(1);
        }, AppSettings::getDefaultHeaderColor, AppSettings::setDefaultHeaderColor);
        javax.swing.ListCellRenderer<? super HeaderColor> base = cb.getRenderer();
        cb.setRenderer((list, value, index, sel, focus) -> {
            Component c = base.getListCellRendererComponent(list, value, index, sel, focus);
            if (c instanceof JLabel l && value != null) l.setIcon(swatch(value.getColor()));
            return c;
        });
        return cb;
    }

    private static Icon swatch(Color color) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                g.setColor(color);
                g.fillRect(x, y + 1, 14, 12);
                g.setColor(Color.GRAY);
                g.drawRect(x, y + 1, 14, 12);
            }

            @Override
            public int getIconWidth() {
                return 18;
            }

            @Override
            public int getIconHeight() {
                return 14;
            }
        };
    }

    private JComboBox<PlcThread> threadCombo() {
        return combo(PlcThread.values(), t -> {
            String period = t == PlcThread.THREAD_5 ? "when idle"
                    : t.getPeriodMs() >= 1000 ? (t.getPeriodMs() / 1000) + " s" : t.getPeriodMs() + " ms";
            return "Thread " + t.getId() + ", " + period;
        }, s -> PlcThread.fromId(s.getDefaultThreadId()), (s, t) -> s.setDefaultThreadId(t.getId()));
    }

    private static DocumentListener onChange(Runnable r) {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                r.run();
            }
        };
    }

    // =====================================================================
    // Page layout
    // =====================================================================

    /** A settings page: a title, sections, and rows of a label and a control. */
    private final class Form extends JPanel {
        boolean fillsPage;
        private int row;
        private final GridBagConstraints c = new GridBagConstraints();

        Form(String title) {
            super(new GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(12, 16, 16, 16));
            JLabel t = new JLabel(title);
            t.setFont(t.getFont().deriveFont(Font.BOLD, t.getFont().getSize2D() + 2f));
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(0, 0, 4, 0);
            add(t, c);
        }

        void section(String title) {
            JPanel p = new JPanel();
            p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
            JLabel l = new JLabel(title);
            l.setFont(l.getFont().deriveFont(Font.BOLD));
            p.add(l);
            p.add(Box.createHorizontalStrut(8));
            JSeparator sep = new JSeparator();
            sep.setAlignmentY(0.5f);
            p.add(sep);
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            c.insets = new Insets(14, 0, 6, 0);
            add(p, c);
            c.fill = GridBagConstraints.NONE;
            c.weightx = 0;
        }

        void row(String label, JComponent control, JComponent... after) {
            JLabel l = new JLabel(label);
            l.setLabelFor(control);
            c.gridx = 0;
            c.gridy = row;
            c.gridwidth = 1;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(3, 12, 3, 12);
            add(l, c);
            JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            holder.add(control);
            for (JComponent a : after) holder.add(a);
            c.gridx = 1;
            c.insets = new Insets(3, 0, 3, 0);
            c.weightx = 1;
            add(holder, c);
            c.weightx = 0;
            row++;
        }

        void check(JCheckBox box) {
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(2, 8, 2, 0);
            add(box, c);
        }

        void info(String label, String value) {
            JLabel v = new JLabel(value);
            v.setForeground(UIManager.getColor("Label.disabledForeground"));
            row(label, v);
        }

        void note(String text) {
            JLabel l = new JLabel(text);
            l.setForeground(UIManager.getColor("Label.disabledForeground"));
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(0, 34, 4, 0);
            add(l, c);
        }

        void finish() {
            if (fillsPage) return;
            c.gridx = 0;
            c.gridy = row;
            c.weighty = 1;
            add(Box.createVerticalGlue(), c);
        }
    }
}
