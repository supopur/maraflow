package cz.maramat.ui.panels;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.Project;
import cz.maramat.model.ScopeConfig;
import cz.maramat.model.StVariable;
import cz.maramat.settings.AppSettings;
import cz.maramat.sim.ScopeCapture;
import cz.maramat.sim.SimulationEngine;
import cz.maramat.ui.AppFonts;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Multi-channel oscilloscope for simulation and watch mode.
 * One shared timebase, analog panes plus digital lanes, roll and triggered acquisition,
 * two time cursors with measurements, CSV export.
 */
public class ScopePanel extends JPanel {

    private static final int[] PALETTE = {
            0x0055CC, 0xC02B2B, 0x1E8449, 0x7D3C98, 0xD35400, 0x008080,
            0xB7791F, 0xC0397A, 0x5D6D7E, 0x2E86C1, 0x6B8E23, 0x8E44AD
    };
    private static final String[] TIME_DIV_PRESETS = {
            "1 ms", "2 ms", "5 ms", "10 ms", "20 ms", "50 ms", "100 ms", "200 ms", "500 ms",
            "1 s", "2 s", "5 s", "10 s", "20 s", "30 s", "1 min", "2 min", "5 min", "10 min"
    };
    private static final int DIVISIONS = 10;
    private static final String DIGITAL_LABEL = "Digital";

    /** Resolved source of one channel; built on the EDT, read on the simulation thread. */
    private record Sampler(String ref, PinInstance pin, StVariable stVar, DataType type) {}

    private final Supplier<Project> projectSupplier;
    private final SimulationEngine simEngine;
    private ScopeConfig config;
    private final ScopeCapture capture;

    private volatile Sampler[] samplers = new Sampler[0];
    private volatile boolean running = true;
    private volatile long lastResolveMs;
    private volatile long lastQueuedMs;
    private final AtomicBoolean refreshQueued = new AtomicBoolean();

    // View state (EDT only)
    private boolean follow = true;
    private double viewStart = 0;
    private double viewEnd = 10;
    private boolean cursorsOn = false;
    /** Cursor times relative to the view's time zero, so they stay put across triggered frames. */
    private double cursorA = Double.NaN;
    private double cursorB = Double.NaN;
    private double lastZero = 0.0;
    private boolean lastFramed;
    private double[][] stats = new double[0][];
    private long lastStatsMs;

    // UI
    private final JToolBar toolbar;
    private JButton runBtn;
    private JComboBox<String> timeDivCombo;
    private JComboBox<ScopeConfig.TriggerMode> modeCombo;
    private JComboBox<String> sourceCombo;
    private JComboBox<ScopeConfig.TriggerEdge> edgeCombo;
    private JTextField levelField;
    private JSpinner preSpinner;
    private JToggleButton cursorsBtn;
    private JToggleButton followBtn;
    private JLabel statusLabel;
    private boolean updatingControls;

    private final ChannelTableModel tableModel = new ChannelTableModel();
    private final JTable channelTable;
    private final Plot plot;
    private final JSplitPane split;

    public ScopePanel(Supplier<Project> projectSupplier, SimulationEngine simEngine) {
        super(new BorderLayout());
        this.projectSupplier = projectSupplier;
        this.simEngine = simEngine;
        Project p = projectSupplier.get();
        this.config = p != null ? p.getScopeConfig() : new ScopeConfig();
        this.capture = new ScopeCapture(AppSettings.get().getScopeHistorySamples());

        toolbar = buildToolbar();
        add(toolbar, BorderLayout.NORTH);

        channelTable = buildChannelTable();
        plot = new Plot();

        JPanel left = new JPanel(new BorderLayout());
        left.add(buildChannelToolbar(), BorderLayout.NORTH);
        JScrollPane tableScroll = new JScrollPane(channelTable);
        tableScroll.setBorder(BorderFactory.createEmptyBorder());
        left.add(tableScroll, BorderLayout.CENTER);
        left.setMinimumSize(new Dimension(120, 40));

        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, plot);
        split.setDividerLocation(AppSettings.get().scale(380));
        split.setResizeWeight(0.0);
        split.setContinuousLayout(true);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);

        installKeyBindings();
        applyThemeColors();
        syncChannels();
        syncControlsFromConfig();
    }

    // =========================================================================
    // Public API used by MainWindow and the canvases
    // =========================================================================

    /** Called on the simulation thread after each engine loop. */
    public void recordSample(Project project, double simTimeSeconds) {
        if (!running || project == null) return;
        Sampler[] s = samplers;
        if (s.length == 0) return;
        long now = System.currentTimeMillis();
        if (now - lastResolveMs > 750) {
            lastResolveMs = now;
            SwingUtilities.invokeLater(this::resolveSamplersIfChanged);
        }
        boolean singleDone;
        synchronized (capture) {
            s = samplers;
            double[] row = new double[s.length];
            for (int i = 0; i < s.length; i++) {
                row[i] = sampleOf(project, s[i]);
            }
            singleDone = capture.append(simTimeSeconds, row);
        }
        if (singleDone) {
            running = false;
            SwingUtilities.invokeLater(this::updateRunButton);
        }
        if (now - lastQueuedMs >= 33 && refreshQueued.compareAndSet(false, true)) {
            lastQueuedMs = now;
            SwingUtilities.invokeLater(this::refreshLive);
        }
    }

    private double sampleOf(Project project, Sampler s) {
        if (s.pin() != null) return s.pin().getRuntimeValue();
        if (s.stVar() != null) return s.stVar().getRuntimeValue();
        return simEngine != null ? simEngine.getOperandValue(project, s.ref()) : Double.NaN;
    }

    public boolean isPinSelected(String pinRef) {
        return config.findChannel(pinRef) != null;
    }

    public void togglePinSelection(String pinRef) {
        if (pinRef == null || pinRef.isBlank()) return;
        ScopeConfig.Channel c = config.findChannel(pinRef);
        if (c != null) {
            config.getChannels().remove(c);
        } else {
            addChannelInternal(pinRef);
        }
        syncChannels();
    }

    public void addChannels(List<String> refs) {
        boolean changed = false;
        for (String r : refs) {
            if (r != null && !r.isBlank() && config.findChannel(r) == null) {
                changed |= addChannelInternal(r);
            }
        }
        if (changed) syncChannels();
    }

    public void removeChannels(List<String> refs) {
        boolean changed = false;
        for (String r : refs) {
            ScopeConfig.Channel c = config.findChannel(r);
            if (c != null) {
                config.getChannels().remove(c);
                changed = true;
            }
        }
        if (changed) syncChannels();
    }

    /** Keeps scope channels of a renamed block pointing at it. Captured samples stay. */
    public void renameBlockRefs(String oldName, String newName) {
        if (oldName == null || newName == null || oldName.equalsIgnoreCase(newName)) return;
        String prefix = oldName.toLowerCase(Locale.ROOT) + ".";
        boolean changed = false;
        for (ScopeConfig.Channel c : config.getChannels()) {
            if (c.getRef().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                String renamed = newName + c.getRef().substring(oldName.length());
                if (config.getTriggerRef().equalsIgnoreCase(c.getRef())) config.setTriggerRef(renamed);
                capture.renameChannel(c.getRef(), renamed);
                c.setRef(renamed);
                changed = true;
            }
        }
        if (changed) syncChannels();
    }

    private boolean loadingProject = false;

    /** Binds the panel to a newly loaded project; captured samples are dropped. */
    public void loadProject(Project project) {
        loadingProject = true;
        try {
            config = project != null ? project.getScopeConfig() : new ScopeConfig();
            capture.setCapacity(AppSettings.get().getScopeHistorySamples());
            synchronized (capture) {
                capture.setChannels(List.of());
                capture.clear();
            }
            follow = true;
            cursorsOn = false;
            running = true;
            syncChannels();
            syncControlsFromConfig();
        } finally {
            loadingProject = false;
        }
    }

    public void reset() {
        loadProject(projectSupplier.get());
    }

    public void clearHistory() {
        capture.clear();
        follow = true;
        refreshLive();
    }

    // =========================================================================
    // Channel management
    // =========================================================================

    private boolean addChannelInternal(String ref) {
        if (config.getChannels().size() >= ScopeConfig.MAX_CHANNELS) {
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        Sampler s = resolve(projectSupplier.get(), ref.trim());
        int pane = s.type() == DataType.BOOL ? ScopeConfig.DIGITAL_PANE : 0;
        config.getChannels().add(new ScopeConfig.Channel(s.ref(), nextFreeColor(), pane));
        return true;
    }

    private int nextFreeColor() {
        Set<Integer> used = new LinkedHashSet<>();
        for (ScopeConfig.Channel c : config.getChannels()) used.add(c.getRgb());
        for (int rgb : PALETTE) {
            if (!used.contains(rgb)) return rgb;
        }
        return PALETTE[config.getChannels().size() % PALETTE.length];
    }

    /** Pushes the config channel list into the capture buffer and the samplers. */
    private void syncChannels() {
        Project project = projectSupplier.get();
        List<String> refs = new ArrayList<>();
        Sampler[] ns = new Sampler[config.getChannels().size()];
        for (int i = 0; i < ns.length; i++) {
            String ref = config.getChannels().get(i).getRef();
            refs.add(ref);
            ns[i] = resolve(project, ref);
        }
        synchronized (capture) {
            capture.setChannels(refs);
            samplers = ns;
            capture.configureTrigger(config);
        }
        stats = new double[ns.length][];
        lastStatsMs = 0;
        tableModel.fireTableDataChanged();
        if (!loadingProject && project != null) {
            project.setDirty(true);
        }
        rebuildSourceCombo();
        refreshLive();
    }

    private void resolveSamplersIfChanged() {
        Project project = projectSupplier.get();
        Sampler[] cur = samplers;
        Sampler[] ns = new Sampler[cur.length];
        boolean changed = false;
        for (int i = 0; i < cur.length; i++) {
            ns[i] = resolve(project, cur[i].ref());
            changed |= ns[i].pin() != cur[i].pin() || ns[i].stVar() != cur[i].stVar() || ns[i].type() != cur[i].type();
        }
        if (changed) {
            synchronized (capture) {
                if (samplers.length == ns.length) samplers = ns;
            }
            tableModel.fireTableRowsUpdated(0, Math.max(0, ns.length - 1));
        }
    }

    private static Sampler resolve(Project project, String ref) {
        if (project == null || ref == null) return new Sampler(ref, null, null, DataType.FLOAT);
        int dot = ref.indexOf('.');
        if (dot > 0) {
            String left = ref.substring(0, dot);
            String right = ref.substring(dot + 1);
            for (Page page : project.getPages()) {
                BlockInstance b = page.findBlockByName(left);
                if (b == null) continue;
                for (PinInstance out : b.getOutputs()) {
                    if (out.getShortName().equalsIgnoreCase(right)) {
                        return new Sampler(b.getName() + "." + out.getShortName(), out, null, out.getDataType());
                    }
                }
                for (PinInstance in : b.getInputs()) {
                    if (in.getShortName().equalsIgnoreCase(right)) {
                        return new Sampler(b.getName() + "." + in.getShortName(), in, null, in.getDataType());
                    }
                }
            }
            for (Page page : project.getPages()) {
                if (page.getName() != null && page.getName().equalsIgnoreCase(left)) {
                    StVariable v = page.findStVariableByName(right);
                    if (v != null) return new Sampler(ref, null, v, v.getDataType());
                }
            }
        }
        for (Page page : project.getPages()) {
            StVariable v = page.findStVariableByName(ref);
            if (v != null) return new Sampler(ref, null, v, v.getDataType());
        }
        DataType tagType = project.getSymbolicTags().get(ref);
        if (tagType != null) return new Sampler(ref, null, null, tagType);
        String up = ref.toUpperCase(Locale.ROOT);
        if (up.startsWith("AI") || up.startsWith("AO") || up.startsWith("PWM")) {
            return new Sampler(ref, null, null, DataType.INT);
        }
        if (up.matches("^(DI|DO|DIO|M|X|Y|Q|I)\\d+$")) {
            return new Sampler(ref, null, null, DataType.BOOL);
        }
        return new Sampler(ref, null, null, DataType.FLOAT);
    }

    private DataType channelType(int idx) {
        Sampler[] s = samplers;
        return idx >= 0 && idx < s.length ? s[idx].type() : DataType.FLOAT;
    }

    private boolean isDigital(int idx) {
        return config.getChannels().get(idx).getPane() == ScopeConfig.DIGITAL_PANE;
    }

    private Color channelColor(int idx) {
        return new Color(config.getChannels().get(idx).getRgb());
    }

    // =========================================================================
    // Toolbar
    // =========================================================================

    private JToolBar buildToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setRollover(true);
        tb.setMargin(new Insets(1, 3, 1, 3));

        runBtn = toolButton("Stop", VectorIcons.stopIcon());
        runBtn.addActionListener(e -> toggleRun());
        tb.add(runBtn);

        JButton singleBtn = toolButton("Single", null);
        singleBtn.addActionListener(e -> armSingle());
        tb.add(singleBtn);

        JButton clearBtn = toolButton("Clear", null);
        clearBtn.addActionListener(e -> clearHistory());
        tb.add(clearBtn);

        tb.addSeparator(new Dimension(8, 18));

        tb.add(new JLabel("Time/div "));
        timeDivCombo = new JComboBox<>(TIME_DIV_PRESETS);
        timeDivCombo.setEditable(true);
        timeDivCombo.setMaximumRowCount(TIME_DIV_PRESETS.length);
        fixWidth(timeDivCombo, 92);
        timeDivCombo.addActionListener(e -> {
            if (updatingControls) return;
            Object sel = timeDivCombo.getSelectedItem();
            double perDiv = parseTime(sel == null ? "" : sel.toString());
            if (perDiv > 0) {
                setWindow(perDiv * DIVISIONS, true);
            } else {
                Toolkit.getDefaultToolkit().beep();
                syncTimeDivText();
            }
        });
        tb.add(timeDivCombo);

        tb.addSeparator(new Dimension(8, 18));

        tb.add(new JLabel("Trigger "));
        modeCombo = new JComboBox<>(ScopeConfig.TriggerMode.values());
        fixWidth(modeCombo, 78);
        modeCombo.addActionListener(e -> {
            if (updatingControls) return;
            ScopeConfig.TriggerMode m = (ScopeConfig.TriggerMode) modeCombo.getSelectedItem();
            setTriggerMode(m);
        });
        tb.add(modeCombo);
        tb.add(Box.createHorizontalStrut(4));

        sourceCombo = new JComboBox<>();
        sourceCombo.setPrototypeDisplayValue("Channel.Name12");
        fixWidth(sourceCombo, 130);
        sourceCombo.setToolTipText("Trigger source");
        sourceCombo.addActionListener(e -> {
            if (updatingControls) return;
            Object sel = sourceCombo.getSelectedItem();
            config.setTriggerRef(sel == null ? "" : sel.toString());
            applyTriggerConfig();
        });
        tb.add(sourceCombo);
        tb.add(Box.createHorizontalStrut(4));

        edgeCombo = new JComboBox<>(ScopeConfig.TriggerEdge.values());
        fixWidth(edgeCombo, 76);
        edgeCombo.addActionListener(e -> {
            if (updatingControls) return;
            config.setTriggerEdge((ScopeConfig.TriggerEdge) edgeCombo.getSelectedItem());
            applyTriggerConfig();
        });
        tb.add(edgeCombo);
        tb.add(Box.createHorizontalStrut(6));

        tb.add(new JLabel("Level "));
        levelField = new JTextField(6);
        fixWidth(levelField, 64);
        levelField.addActionListener(e -> commitLevelField());
        levelField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commitLevelField();
            }
        });
        tb.add(levelField);
        tb.add(Box.createHorizontalStrut(6));

        tb.add(new JLabel("Pre "));
        preSpinner = new JSpinner(new SpinnerNumberModel(20, 0, 100, 5));
        fixWidth(preSpinner, 56);
        preSpinner.addChangeListener(e -> {
            if (updatingControls) return;
            config.setTriggerPosition(((Number) preSpinner.getValue()).intValue() / 100.0);
            applyTriggerConfig();
        });
        tb.add(preSpinner);
        tb.add(new JLabel(" %"));

        tb.addSeparator(new Dimension(8, 18));

        cursorsBtn = new JToggleButton("Cursors");
        cursorsBtn.setFocusable(false);
        cursorsBtn.setMargin(new Insets(1, 6, 1, 6));
        cursorsBtn.addActionListener(e -> setCursors(cursorsBtn.isSelected()));
        tb.add(cursorsBtn);

        JButton fitBtn = toolButton("Fit", null);
        fitBtn.addActionListener(e -> fitAll());
        tb.add(fitBtn);

        followBtn = new JToggleButton("Follow", true);
        followBtn.setFocusable(false);
        followBtn.setMargin(new Insets(1, 6, 1, 6));
        followBtn.addActionListener(e -> setFollow(followBtn.isSelected()));
        tb.add(followBtn);

        JButton exportBtn = toolButton("Export", VectorIcons.smallDownArrowIcon());
        exportBtn.setHorizontalTextPosition(JButton.LEFT);
        exportBtn.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            addExportItems(m);
            m.show(exportBtn, 0, exportBtn.getHeight());
        });
        tb.add(exportBtn);
        return tb;
    }

    private static JButton toolButton(String text, javax.swing.Icon icon) {
        JButton b = new JButton(text, icon);
        b.setFocusable(false);
        b.setMargin(new Insets(1, 6, 1, 6));
        return b;
    }

    private static void fixWidth(JComponent c, int w) {
        int sw = AppSettings.get().scale(w);
        Dimension d = new Dimension(sw, c.getPreferredSize().height);
        c.setPreferredSize(d);
        c.setMaximumSize(d);
        c.setMinimumSize(d);
    }

    private JToolBar buildChannelToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setMargin(new Insets(1, 3, 1, 3));
        JButton addBtn = toolButton("Add...", null);
        addBtn.addActionListener(e -> openChannelPicker());
        tb.add(addBtn);
        JButton remBtn = toolButton("Remove", null);
        remBtn.addActionListener(e -> removeSelectedChannels());
        tb.add(remBtn);
        tb.addSeparator(new Dimension(6, 18));
        JButton upBtn = toolButton("Up", null);
        upBtn.addActionListener(e -> moveSelectedChannels(-1));
        tb.add(upBtn);
        JButton downBtn = toolButton("Down", null);
        downBtn.addActionListener(e -> moveSelectedChannels(1));
        tb.add(downBtn);
        tb.add(Box.createHorizontalGlue());
        statusLabel = new JLabel(" ");
        statusLabel.setFont(AppFonts.mono(Font.PLAIN, AppSettings.get().scale(11)));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 4));
        tb.add(statusLabel);
        return tb;
    }

    private void syncControlsFromConfig() {
        updatingControls = true;
        try {
            modeCombo.setSelectedItem(config.getTriggerMode());
            edgeCombo.setSelectedItem(config.getTriggerEdge());
            levelField.setText(fmtNum(config.getTriggerLevel()));
            preSpinner.setValue((int) Math.round(config.getTriggerPosition() * 100));
            cursorsBtn.setSelected(cursorsOn);
            followBtn.setSelected(follow);
        } finally {
            updatingControls = false;
        }
        rebuildSourceCombo();
        syncTimeDivText();
        updateTriggerControlsEnabled();
        updateRunButton();
    }

    private void rebuildSourceCombo() {
        if (sourceCombo == null) return;
        updatingControls = true;
        try {
            DefaultComboBoxModel<String> m = new DefaultComboBoxModel<>();
            for (ScopeConfig.Channel c : config.getChannels()) m.addElement(c.getRef());
            sourceCombo.setModel(m);
            ScopeConfig.Channel src = config.findChannel(config.getTriggerRef());
            if (src != null) {
                sourceCombo.setSelectedItem(src.getRef());
            } else {
                sourceCombo.setSelectedIndex(-1);
            }
        } finally {
            updatingControls = false;
        }
    }

    private void syncTimeDivText() {
        updatingControls = true;
        try {
            timeDivCombo.setSelectedItem(fmtTime(config.getWindowSeconds() / DIVISIONS));
        } finally {
            updatingControls = false;
        }
    }

    private void updateTriggerControlsEnabled() {
        boolean on = config.getTriggerMode() != ScopeConfig.TriggerMode.OFF;
        sourceCombo.setEnabled(on);
        edgeCombo.setEnabled(on);
        levelField.setEnabled(on);
        preSpinner.setEnabled(on);
    }

    private void updateRunButton() {
        runBtn.setText(running ? "Stop" : "Run");
        runBtn.setIcon(running ? VectorIcons.stopIcon() : VectorIcons.playIcon());
        refreshLive();
    }

    // =========================================================================
    // Acquisition control
    // =========================================================================

    private void toggleRun() {
        if (running) {
            running = false;
        } else {
            capture.setCapacity(AppSettings.get().getScopeHistorySamples());
            if (config.getTriggerMode() == ScopeConfig.TriggerMode.SINGLE) capture.rearm();
            running = true;
            setFollow(true);
        }
        updateRunButton();
    }

    private void armSingle() {
        setTriggerMode(ScopeConfig.TriggerMode.SINGLE);
        capture.rearm();
        running = true;
        setFollow(true);
        updateRunButton();
    }

    private void setTriggerMode(ScopeConfig.TriggerMode m) {
        config.setTriggerMode(m);
        if (m != ScopeConfig.TriggerMode.OFF && config.findChannel(config.getTriggerRef()) == null
                && !config.getChannels().isEmpty()) {
            int pick = 0;
            for (int i = 0; i < config.getChannels().size(); i++) {
                if (config.getChannels().get(i).isVisible()) {
                    pick = i;
                    break;
                }
            }
            config.setTriggerRef(config.getChannels().get(pick).getRef());
            if (channelType(pick) == DataType.BOOL) config.setTriggerLevel(0.5);
        }
        updatingControls = true;
        try {
            modeCombo.setSelectedItem(m);
            levelField.setText(fmtNum(config.getTriggerLevel()));
        } finally {
            updatingControls = false;
        }
        rebuildSourceCombo();
        updateTriggerControlsEnabled();
        applyTriggerConfig();
        if (m != ScopeConfig.TriggerMode.OFF) setFollow(true);
    }

    private void applyTriggerConfig() {
        synchronized (capture) {
            capture.configureTrigger(config);
        }
        refreshLive();
    }

    private void commitLevelField() {
        if (updatingControls) return;
        try {
            double v = Double.parseDouble(levelField.getText().trim().replace(',', '.'));
            if (v != config.getTriggerLevel()) {
                config.setTriggerLevel(v);
                applyTriggerConfig();
            }
        } catch (NumberFormatException ex) {
            Toolkit.getDefaultToolkit().beep();
            levelField.setText(fmtNum(config.getTriggerLevel()));
        }
    }

    private void setTriggerLevel(double v) {
        config.setTriggerLevel(v);
        updatingControls = true;
        try {
            levelField.setText(fmtNum(v));
        } finally {
            updatingControls = false;
        }
        applyTriggerConfig();
    }

    // =========================================================================
    // View control
    // =========================================================================

    private void setFollow(boolean f) {
        follow = f;
        if (followBtn != null && followBtn.isSelected() != f) followBtn.setSelected(f);
        refreshLive();
    }

    private void setWindow(double seconds, boolean keepCenterWhenFree) {
        double w = Math.clamp(seconds, 1e-3, 86_400.0);
        if (!follow && keepCenterWhenFree) {
            double c = (viewStart + viewEnd) / 2.0;
            viewStart = c - w / 2.0;
            viewEnd = c + w / 2.0;
        }
        config.setWindowSeconds(w);
        applyTriggerConfig();
        syncTimeDivText();
        plot.repaint();
    }

    private void setView(double start, double end) {
        if (!(end > start)) return;
        double w = Math.clamp(end - start, 1e-3, 86_400.0);
        viewStart = start;
        viewEnd = start + w;
        config.setWindowSeconds(w);
        syncTimeDivText();
        setFollow(false);
    }

    private void fitAll() {
        for (int i = 0; i < ScopeConfig.MAX_PANES; i++) config.getPaneScale(i).setAuto(true);
        double first = capture.firstTime();
        double last = capture.lastTime();
        if (!Double.isNaN(first) && last > first) {
            setView(first, last);
        } else {
            setFollow(true);
        }
        plot.repaint();
    }

    private void setCursors(boolean on) {
        cursorsOn = on;
        if (on) {
            double[] v = currentView();
            double span = v[1] - v[0];
            double a = cursorA + v[2];
            double b = cursorB + v[2];
            if (Double.isNaN(a) || a < v[0] || a > v[1]) cursorA = v[0] + span / 3.0 - v[2];
            if (Double.isNaN(b) || b < v[0] || b > v[1]) cursorB = v[0] + span * 2.0 / 3.0 - v[2];
        }
        if (cursorsBtn.isSelected() != on) cursorsBtn.setSelected(on);
        lastStatsMs = 0;
        refreshLive();
    }

    /** [start, end, timeZero] of what the plot shows now. */
    private double[] currentView() {
        double[] v = computeView();
        boolean framed = config.getTriggerMode() != ScopeConfig.TriggerMode.OFF
                && !Double.isNaN(capture.getFrameTriggerTime());
        if (framed != lastFramed) {
            lastFramed = framed;
            // Cursors are relative to the time zero, which jumps when the first triggered frame arrives.
            if (cursorsOn) {
                double span = v[1] - v[0];
                double a = cursorA + v[2];
                double b = cursorB + v[2];
                if (Double.isNaN(a) || a < v[0] || a > v[1]) cursorA = v[0] + span / 3.0 - v[2];
                if (Double.isNaN(b) || b < v[0] || b > v[1]) cursorB = v[0] + span * 2.0 / 3.0 - v[2];
            }
        }
        return v;
    }

    private double[] computeView() {
        double w = config.getWindowSeconds();
        double frame = capture.getFrameTriggerTime();
        ScopeCapture.TriggerState ts = capture.getTriggerState();
        boolean framed = !Double.isNaN(frame) && (ts == ScopeCapture.TriggerState.TRIGGERED
                || ts == ScopeCapture.TriggerState.DONE || ts == ScopeCapture.TriggerState.PENDING);
        double zero = (config.getTriggerMode() != ScopeConfig.TriggerMode.OFF && !Double.isNaN(frame)) ? frame : 0.0;
        if (!follow) {
            lastZero = zero;
            return new double[]{viewStart, viewEnd, zero};
        }
        if (framed) {
            double s = frame - config.getTriggerPosition() * w;
            viewStart = s;
            viewEnd = s + w;
            lastZero = frame;
            return new double[]{s, s + w, frame};
        }
        lastZero = zero;
        double first = capture.firstTime();
        double last = capture.lastTime();
        if (Double.isNaN(last)) {
            viewStart = 0;
            viewEnd = w;
        } else if (last - first < w) {
            viewStart = first;
            viewEnd = first + w;
        } else {
            viewStart = last - w;
            viewEnd = last;
        }
        return new double[]{viewStart, viewEnd, zero};
    }

    private void refreshLive() {
        refreshQueued.set(false);
        long now = System.currentTimeMillis();
        if (now - lastStatsMs > 120) {
            lastStatsMs = now;
            recomputeStats();
            channelTable.repaint();
        }
        updateStatus();
        plot.repaint();
    }

    private void recomputeStats() {
        double[] v = currentView();
        double t0 = v[0], t1 = v[1];
        if (cursorsOn && !Double.isNaN(cursorA) && !Double.isNaN(cursorB)) {
            t0 = Math.min(cursorA, cursorB) + v[2];
            t1 = Math.max(cursorA, cursorB) + v[2];
        }
        int n = config.getChannels().size();
        double[][] ns = new double[n][];
        for (int i = 0; i < n; i++) ns[i] = capture.stats(i, t0, t1);
        stats = ns;
    }

    private void updateStatus() {
        StringBuilder sb = new StringBuilder();
        if (!running) {
            sb.append(capture.getTriggerState() == ScopeCapture.TriggerState.DONE ? "Captured" : "Stopped");
        } else {
            switch (capture.getTriggerState()) {
                case ROLL -> sb.append("Running");
                case ARMED -> sb.append("Armed");
                case PENDING -> sb.append("Trig'd");
                case TRIGGERED -> sb.append("Trig'd");
                case AUTO_ROLL -> sb.append("Auto");
                case DONE -> sb.append("Captured");
            }
        }
        double dt = capture.recentSampleInterval();
        if (!Double.isNaN(dt)) sb.append("   ").append(fmtTime(dt)).append("/S");
        sb.append("   ").append(capture.size()).append(" S");
        statusLabel.setText(sb.toString());
    }

    // =========================================================================
    // Channel table
    // =========================================================================

    private static final int COL_SHOW = 0;
    private static final int COL_NAME = 1;
    private static final int COL_PANE = 2;
    private static final int COL_VALUE = 3;
    private static final int COL_A = 4;
    private static final int COL_B = 5;
    private static final int COL_DELTA = 6;
    private static final int COL_MIN = 7;
    private static final int COL_MAX = 8;
    private static final int COL_MEAN = 9;

    private JTable buildChannelTable() {
        JTable t = new JTable(tableModel);
        t.setRowHeight(AppSettings.get().scale(20));
        t.setShowGrid(true);
        t.setGridColor(new Color(0xDC, 0xDC, 0xDC));
        t.setFillsViewportHeight(true);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        t.getTableHeader().setReorderingAllowed(false);
        t.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        int[] widths = {24, 130, 56, 70, 70, 70, 70, 64, 64, 64};
        for (int i = 0; i < widths.length; i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(widths[i]));
        }
        TableColumn paneCol = t.getColumnModel().getColumn(COL_PANE);
        JComboBox<String> paneBox = new JComboBox<>(new String[]{"1", "2", "3", "4", DIGITAL_LABEL});
        paneCol.setCellEditor(new DefaultCellEditor(paneBox));

        t.getColumnModel().getColumn(COL_NAME).setCellRenderer(new ChannelNameRenderer());
        DefaultTableCellRenderer num = new DefaultTableCellRenderer();
        num.setHorizontalAlignment(JLabel.RIGHT);
        for (int c = COL_VALUE; c <= COL_MEAN; c++) {
            t.getColumnModel().getColumn(c).setCellRenderer(num);
        }

        t.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int row = t.rowAtPoint(e.getPoint());
                    int col = t.columnAtPoint(e.getPoint());
                    if (row >= 0 && col == COL_NAME) chooseColor(row);
                }
            }

            private void maybePopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = t.rowAtPoint(e.getPoint());
                if (row >= 0 && !t.isRowSelected(row)) t.setRowSelectionInterval(row, row);
                showChannelMenu(t, e.getX(), e.getY());
            }
        });

        t.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeChannels");
        t.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "removeChannels");
        t.getActionMap().put("removeChannels", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                removeSelectedChannels();
            }
        });
        return t;
    }

    private List<Integer> selectedChannelRows() {
        List<Integer> rows = new ArrayList<>();
        for (int r : channelTable.getSelectedRows()) rows.add(r);
        return rows;
    }

    private void removeSelectedChannels() {
        List<Integer> rows = selectedChannelRows();
        if (rows.isEmpty()) return;
        List<String> refs = new ArrayList<>();
        for (int r : rows) refs.add(config.getChannels().get(r).getRef());
        removeChannels(refs);
    }

    private void moveSelectedChannels(int dir) {
        List<Integer> rows = selectedChannelRows();
        List<ScopeConfig.Channel> list = config.getChannels();
        if (rows.isEmpty()) return;
        if (dir < 0 && rows.getFirst() == 0) return;
        if (dir > 0 && rows.getLast() == list.size() - 1) return;
        List<ScopeConfig.Channel> moved = new ArrayList<>();
        for (int r : rows) moved.add(list.get(r));
        if (dir < 0) {
            for (int r : rows) java.util.Collections.swap(list, r, r - 1);
        } else {
            for (int i = rows.size() - 1; i >= 0; i--) java.util.Collections.swap(list, rows.get(i), rows.get(i) + 1);
        }
        syncChannels();
        channelTable.clearSelection();
        for (ScopeConfig.Channel c : moved) {
            int idx = list.indexOf(c);
            channelTable.addRowSelectionInterval(idx, idx);
        }
    }

    private void chooseColor(int row) {
        ScopeConfig.Channel c = config.getChannels().get(row);
        Color chosen = JColorChooser.showDialog(this, "Channel Color - " + c.getRef(), new Color(c.getRgb()));
        if (chosen != null) {
            for (int r : channelTable.isRowSelected(row) ? channelTable.getSelectedRows() : new int[]{row}) {
                config.getChannels().get(r).setRgb(chosen.getRGB());
            }
            channelTable.repaint();
            plot.repaint();
        }
    }

    private void showChannelMenu(Component invoker, int x, int y) {
        List<Integer> rows = selectedChannelRows();
        JPopupMenu m = new JPopupMenu();
        JMenuItem add = new JMenuItem("Add Channels...");
        add.addActionListener(e -> openChannelPicker());
        m.add(add);
        if (!rows.isEmpty()) {
            m.addSeparator();
            JMenuItem color = new JMenuItem("Color...");
            color.addActionListener(e -> chooseColor(rows.getFirst()));
            m.add(color);

            JMenu pane = new JMenu("Pane");
            for (int p = 0; p < ScopeConfig.MAX_PANES; p++) {
                int fp = p;
                JMenuItem pi = new JMenuItem("Analog " + (p + 1));
                pi.addActionListener(e -> setPaneForRows(rows, fp));
                pane.add(pi);
            }
            JMenuItem dig = new JMenuItem(DIGITAL_LABEL);
            dig.addActionListener(e -> setPaneForRows(rows, ScopeConfig.DIGITAL_PANE));
            pane.add(dig);
            m.add(pane);

            JMenuItem show = new JMenuItem("Show");
            show.addActionListener(e -> setVisibleForRows(rows, true));
            m.add(show);
            JMenuItem hide = new JMenuItem("Hide");
            hide.addActionListener(e -> setVisibleForRows(rows, false));
            m.add(hide);
            JMenuItem solo = new JMenuItem("Show Only Selected");
            solo.addActionListener(e -> {
                for (int i = 0; i < config.getChannels().size(); i++) {
                    config.getChannels().get(i).setVisible(rows.contains(i));
                }
                tableModel.fireTableDataChanged();
                refreshLive();
            });
            m.add(solo);

            JMenuItem trig = new JMenuItem("Use as Trigger Source");
            trig.addActionListener(e -> {
                config.setTriggerRef(config.getChannels().get(rows.getFirst()).getRef());
                if (config.getTriggerMode() == ScopeConfig.TriggerMode.OFF) {
                    setTriggerMode(ScopeConfig.TriggerMode.NORMAL);
                } else {
                    rebuildSourceCombo();
                    applyTriggerConfig();
                }
            });
            m.add(trig);

            m.addSeparator();
            JMenuItem rem = new JMenuItem("Remove");
            rem.addActionListener(e -> removeSelectedChannels());
            m.add(rem);
        }
        JMenuItem remAll = new JMenuItem("Remove All");
        remAll.setEnabled(!config.getChannels().isEmpty());
        remAll.addActionListener(e -> {
            config.getChannels().clear();
            syncChannels();
        });
        m.add(remAll);
        m.show(invoker, x, y);
    }

    private void setPaneForRows(List<Integer> rows, int pane) {
        for (int r : rows) config.getChannels().get(r).setPane(pane);
        tableModel.fireTableDataChanged();
        refreshLive();
    }

    private void setVisibleForRows(List<Integer> rows, boolean vis) {
        for (int r : rows) config.getChannels().get(r).setVisible(vis);
        tableModel.fireTableDataChanged();
        refreshLive();
    }

    private class ChannelTableModel extends AbstractTableModel {
        private final String[] names = {"", "Channel", "Pane", "Value", "A", "B", "B-A", "Min", "Max", "Mean"};

        @Override
        public int getRowCount() {
            return config.getChannels().size();
        }

        @Override
        public int getColumnCount() {
            return names.length;
        }

        @Override
        public String getColumnName(int c) {
            return names[c];
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == COL_SHOW ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c == COL_SHOW || c == COL_PANE;
        }

        @Override
        public Object getValueAt(int r, int c) {
            if (r >= config.getChannels().size()) return null;
            ScopeConfig.Channel ch = config.getChannels().get(r);
            DataType dt = channelType(r);
            return switch (c) {
                case COL_SHOW -> ch.isVisible();
                case COL_NAME -> ch.getRef();
                case COL_PANE -> ch.getPane() == ScopeConfig.DIGITAL_PANE ? DIGITAL_LABEL : Integer.toString(ch.getPane() + 1);
                case COL_VALUE -> fmtValue(capture.size() == 0 ? Double.NaN : capture.value(r, capture.size() - 1), dt);
                case COL_A -> cursorsOn ? fmtValue(capture.valueAt(r, cursorA + lastZero), dt) : "";
                case COL_B -> cursorsOn ? fmtValue(capture.valueAt(r, cursorB + lastZero), dt) : "";
                case COL_DELTA -> cursorsOn ? fmtNum(capture.valueAt(r, cursorB + lastZero) - capture.valueAt(r, cursorA + lastZero)) : "";
                case COL_MIN -> statAt(r, 0, dt);
                case COL_MAX -> statAt(r, 1, dt);
                case COL_MEAN -> statAt(r, 2, DataType.FLOAT);
                default -> "";
            };
        }

        private String statAt(int r, int k, DataType dt) {
            double[][] s = stats;
            if (r >= s.length || s[r] == null) return "";
            return fmtValue(s[r][k], dt);
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (r >= config.getChannels().size()) return;
            ScopeConfig.Channel ch = config.getChannels().get(r);
            if (c == COL_SHOW) {
                ch.setVisible(Boolean.TRUE.equals(v));
            } else if (c == COL_PANE && v != null) {
                String s = v.toString();
                ch.setPane(DIGITAL_LABEL.equals(s) ? ScopeConfig.DIGITAL_PANE : Integer.parseInt(s) - 1);
            }
            fireTableRowsUpdated(r, r);
            refreshLive();
        }
    }

    private class ChannelNameRenderer extends DefaultTableCellRenderer {
        private Color swatch = Color.BLACK;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (row < config.getChannels().size()) {
                swatch = channelColor(row);
                setToolTipText(value + "  " + channelType(row).getDisplayName());
            }
            setBorder(BorderFactory.createEmptyBorder(0, AppSettings.get().scale(16), 0, 2));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int s = AppSettings.get().scale(10);
            int y = (getHeight() - s) / 2;
            g.setColor(swatch);
            g.fillRect(3, y, s, s);
            g.setColor(Color.BLACK);
            g.drawRect(3, y, s, s);
        }
    }

    // =========================================================================
    // Channel picker
    // =========================================================================

    private record SignalOption(String ref, String kind, String type, String page) {}

    private List<SignalOption> collectSignals(Project proj) {
        List<SignalOption> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Page page : proj.getPages()) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                for (PinInstance p : b.getOutputs()) {
                    String ref = b.getName() + "." + p.getShortName();
                    if (seen.add(ref.toLowerCase(Locale.ROOT))) {
                        out.add(new SignalOption(ref, "Output", p.getDataType().getDisplayName(), page.getName()));
                    }
                }
                for (PinInstance p : b.getInputs()) {
                    String ref = b.getName() + "." + p.getShortName();
                    if (seen.add(ref.toLowerCase(Locale.ROOT))) {
                        out.add(new SignalOption(ref, "Input", p.getDataType().getDisplayName(), page.getName()));
                    }
                }
            }
            for (StVariable v : page.getStVariables()) {
                if (seen.add(v.getName().toLowerCase(Locale.ROOT))) {
                    out.add(new SignalOption(v.getName(), "ST Variable", v.getDataType().getDisplayName(), page.getName()));
                }
            }
            for (LadderRung rung : page.getRungs()) {
                for (LadderElement el : rung.allElements()) {
                    if (el.getKind().isContact() && el.getOperand() != null
                            && seen.add(el.getOperand().toLowerCase(Locale.ROOT))) {
                        out.add(new SignalOption(el.getOperand(), "Contact", "BOOL", page.getName()));
                    }
                }
                for (LadderElement coil : rung.coils()) {
                    if (coil.getOperand() != null && seen.add(coil.getOperand().toLowerCase(Locale.ROOT))) {
                        boolean analog = coil.getKind() == LadderElement.Kind.ANALOG_COIL;
                        out.add(new SignalOption(coil.getOperand(), analog ? "Analog Coil" : "Coil",
                                analog ? "INT" : "BOOL", page.getName()));
                    }
                }
            }
        }
        proj.getSymbolicTags().forEach((name, dt) -> {
            if (seen.add(name.toLowerCase(Locale.ROOT))) {
                out.add(new SignalOption(name, "Tag", dt.getDisplayName(), ""));
            }
        });
        return out;
    }

    private void openChannelPicker() {
        Project proj = projectSupplier.get();
        if (proj == null) return;
        List<SignalOption> options = collectSignals(proj);
        Boolean[] checked = new Boolean[options.size()];
        for (int i = 0; i < checked.length; i++) checked[i] = config.findChannel(options.get(i).ref()) != null;

        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dlg = new JDialog(owner, "Scope Channels", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        AbstractTableModel model = new AbstractTableModel() {
            private final String[] cols = {"", "Signal", "Kind", "Type", "Page"};

            @Override
            public int getRowCount() {
                return options.size();
            }

            @Override
            public int getColumnCount() {
                return cols.length;
            }

            @Override
            public String getColumnName(int c) {
                return cols[c];
            }

            @Override
            public Class<?> getColumnClass(int c) {
                return c == 0 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(int r, int c) {
                return c == 0;
            }

            @Override
            public Object getValueAt(int r, int c) {
                SignalOption o = options.get(r);
                return switch (c) {
                    case 0 -> checked[r];
                    case 1 -> o.ref();
                    case 2 -> o.kind();
                    case 3 -> o.type();
                    default -> o.page();
                };
            }

            @Override
            public void setValueAt(Object v, int r, int c) {
                if (c == 0) {
                    checked[r] = Boolean.TRUE.equals(v);
                    fireTableCellUpdated(r, c);
                }
            }
        };
        JTable table = new JTable(model);
        table.setRowHeight(AppSettings.get().scale(20));
        table.setShowGrid(true);
        table.setGridColor(new Color(0xDC, 0xDC, 0xDC));
        table.getTableHeader().setReorderingAllowed(false);
        TableRowSorter<AbstractTableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        int[] widths = {24, 170, 90, 60, 110};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(widths[i]));
        }

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(new JLabel("Filter:"), BorderLayout.WEST);
        JTextField filter = new JTextField();
        top.add(filter, BorderLayout.CENTER);
        JPanel bulk = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton checkAll = new JButton("Check Listed");
        checkAll.addActionListener(e -> setCheckedForListed(table, checked, true));
        JButton uncheckAll = new JButton("Uncheck Listed");
        uncheckAll.addActionListener(e -> setCheckedForListed(table, checked, false));
        bulk.add(checkAll);
        bulk.add(uncheckAll);
        top.add(bulk, BorderLayout.EAST);
        root.add(top, BorderLayout.NORTH);

        filter.getDocument().addDocumentListener(new DocumentListener() {
            private void apply() {
                String q = filter.getText().trim().toLowerCase(Locale.ROOT);
                if (q.isEmpty()) {
                    sorter.setRowFilter(null);
                    return;
                }
                String[] terms = q.split("\\s+");
                sorter.setRowFilter(new javax.swing.RowFilter<>() {
                    @Override
                    public boolean include(Entry<? extends AbstractTableModel, ? extends Integer> entry) {
                        String row = (entry.getStringValue(1) + " " + entry.getStringValue(2) + " "
                                + entry.getStringValue(3) + " " + entry.getStringValue(4)).toLowerCase(Locale.ROOT);
                        for (String t : terms) {
                            if (!row.contains(t)) return false;
                        }
                        return true;
                    }
                });
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                apply();
            }
        });

        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "toggleChecked");
        table.getActionMap().put("toggleChecked", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int[] rows = table.getSelectedRows();
                if (rows.length == 0) return;
                boolean target = !checked[table.convertRowIndexToModel(rows[0])];
                for (int vr : rows) checked[table.convertRowIndexToModel(vr)] = target;
                model.fireTableDataChanged();
            }
        });

        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(AppSettings.get().scale(500), AppSettings.get().scale(380)));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 2));
        JButton ok = new JButton("OK", VectorIcons.greenCheckIcon());
        ok.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            List<String> add = new ArrayList<>();
            List<String> rem = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                boolean on = config.findChannel(options.get(i).ref()) != null;
                if (checked[i] && !on) add.add(options.get(i).ref());
                if (!checked[i] && on) rem.add(options.get(i).ref());
            }
            removeChannels(rem);
            addChannels(add);
            dlg.dispose();
        });
        JButton cancel = new JButton("Cancel", VectorIcons.redCrossIcon());
        cancel.addActionListener(e -> dlg.dispose());
        btns.add(ok);
        btns.add(cancel);
        root.add(btns, BorderLayout.SOUTH);

        dlg.getRootPane().setDefaultButton(ok);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.setContentPane(root);
        dlg.pack();
        dlg.setLocationRelativeTo(SwingUtilities.getWindowAncestor(this));
        SwingUtilities.invokeLater(filter::requestFocusInWindow);
        dlg.setVisible(true);
    }

    private static void setCheckedForListed(JTable table, Boolean[] checked, boolean v) {
        for (int vr = 0; vr < table.getRowCount(); vr++) {
            checked[table.convertRowIndexToModel(vr)] = v;
        }
        ((AbstractTableModel) table.getModel()).fireTableDataChanged();
    }

    // =========================================================================
    // Export
    // =========================================================================

    private void addExportItems(JPopupMenu m) {
        JMenuItem visible = new JMenuItem("CSV, Visible Range...");
        visible.addActionListener(e -> {
            double[] v = currentView();
            exportCsv(v[0], v[1], v[2]);
        });
        m.add(visible);
        JMenuItem all = new JMenuItem("CSV, Entire History...");
        all.addActionListener(e -> exportCsv(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, currentView()[2]));
        m.add(all);
        JMenuItem cursors = new JMenuItem("CSV, Between Cursors...");
        cursors.setEnabled(cursorsOn);
        cursors.addActionListener(e -> {
            double z = currentView()[2];
            exportCsv(Math.min(cursorA, cursorB) + z, Math.max(cursorA, cursorB) + z, z);
        });
        m.add(cursors);
        m.addSeparator();
        JMenuItem img = new JMenuItem("Copy Image");
        img.addActionListener(e -> copyImage());
        m.add(img);
        JMenuItem png = new JMenuItem("Save Image...");
        png.addActionListener(e -> saveImage());
        m.add(png);
    }

    private void exportCsv(double t0, double t1, double zero) {
        if (config.getChannels().isEmpty() || capture.size() == 0) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("scope.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) f = new File(f.getParentFile(), f.getName() + ".csv");
        try (Writer w = Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8)) {
            capture.writeCsv(w, t0, t1, zero, ",");
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private BufferedImage renderImage() {
        int w = Math.max(10, plot.getWidth());
        int h = Math.max(10, plot.getHeight());
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        plot.paintTo(g, false);
        g.dispose();
        return img;
    }

    private void copyImage() {
        BufferedImage img = renderImage();
        Transferable t = new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.imageFlavor};
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return DataFlavor.imageFlavor.equals(flavor);
            }

            @Override
            public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                return (Image) img;
            }
        };
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(t, null);
    }

    private void saveImage() {
        BufferedImage img = renderImage();
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("scope.png"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".png")) f = new File(f.getParentFile(), f.getName() + ".png");
        try {
            javax.imageio.ImageIO.write(img, "png", f);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Save failed: " + ex.getMessage(), "Save Image", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =========================================================================
    // Keyboard
    // =========================================================================

    private void installKeyBindings() {
        var im = plot.getInputMap(JComponent.WHEN_FOCUSED);
        var am = plot.getActionMap();
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "run", this::toggleRun);
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_HOME, 0), "fit", this::fitAll);
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_END, 0), "follow", () -> setFollow(true));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_C, 0), "cursors", () -> setCursors(!cursorsOn));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_S, 0), "single", this::armSingle);
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, 0), "zin", () -> zoomTime(0.8, Double.NaN));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, 0), "zin2", () -> zoomTime(0.8, Double.NaN));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_ADD, 0), "zin3", () -> zoomTime(0.8, Double.NaN));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, 0), "zout", () -> zoomTime(1.25, Double.NaN));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, 0), "zout2", () -> zoomTime(1.25, Double.NaN));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "panl", () -> panTime(-0.1));
        bind(im, am, KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "panr", () -> panTime(0.1));
    }

    private static void bind(javax.swing.InputMap im, javax.swing.ActionMap am, KeyStroke ks, String name, Runnable r) {
        im.put(ks, name);
        am.put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    private void zoomTime(double factor, double anchor) {
        double[] v = currentView();
        double span = v[1] - v[0];
        double ns = Math.clamp(span * factor, 1e-3, 86_400.0);
        if (follow) {
            setWindow(ns, false);
            return;
        }
        double a = Double.isNaN(anchor) ? (v[0] + v[1]) / 2.0 : anchor;
        double rel = (a - v[0]) / span;
        setView(a - rel * ns, a - rel * ns + ns);
    }

    private void panTime(double fraction) {
        double[] v = currentView();
        double span = v[1] - v[0];
        setView(v[0] + span * fraction, v[1] + span * fraction);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        applyThemeColors();
    }

    private void applyThemeColors() {
        if (channelTable != null) {
            channelTable.setGridColor(AppSettings.get().isDarkMode() ? new Color(0x3A, 0x3F, 0x47) : new Color(0xDC, 0xDC, 0xDC));
        }
        if (plot != null) plot.repaint();
    }

    // =========================================================================
    // Formatting
    // =========================================================================

    static String fmtValue(double v, DataType dt) {
        if (Double.isNaN(v)) return "";
        return switch (dt) {
            case BOOL -> v != 0.0 ? "1" : "0";
            case INT, LONG -> Long.toString(Math.round(v));
            case FLOAT -> fmtNum(v);
        };
    }

    static String fmtNum(double v) {
        if (Double.isNaN(v)) return "";
        if (Double.isInfinite(v)) return v > 0 ? "inf" : "-inf";
        double a = Math.abs(v);
        if (a != 0 && (a >= 1e7 || a < 1e-4)) return String.format(Locale.US, "%.4g", v);
        String s;
        if (a >= 1000) s = String.format(Locale.US, "%.2f", v);
        else if (a >= 1) s = String.format(Locale.US, "%.4f", v);
        else s = String.format(Locale.US, "%.5f", v);
        if (s.indexOf('.') >= 0) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        }
        return s.equals("-0") ? "0" : s;
    }

    static String fmtTime(double s) {
        if (Double.isNaN(s)) return "";
        double a = Math.abs(s);
        if (a == 0) return "0 s";
        if (a < 1e-3) return trimNum(s * 1e6, 1) + " us";
        if (a < 1) return trimNum(s * 1e3, a < 0.01 ? 3 : a < 0.1 ? 2 : 1) + " ms";
        if (a < 60) return trimNum(s, a < 10 ? 3 : 2) + " s";
        if (a < 3600) return trimNum(s / 60.0, 3) + " min";
        return trimNum(s / 3600.0, 3) + " h";
    }

    static String fmtFreq(double hz) {
        if (!Double.isFinite(hz)) return "";
        double a = Math.abs(hz);
        String unit = "Hz";
        if (a >= 1e6) { hz /= 1e6; unit = "MHz"; }
        else if (a >= 1e3) { hz /= 1e3; unit = "kHz"; }
        else if (a < 1 && a > 0) { hz *= 1e3; unit = "mHz"; }
        double m = Math.abs(hz);
        int dec = m >= 100 ? 1 : m >= 10 ? 2 : 3;
        return trimNum(hz, dec) + " " + unit;
    }

    private static String trimNum(double v, int decimals) {
        String r = String.format(Locale.US, "%." + decimals + "f", v);
        if (r.indexOf('.') >= 0) {
            r = r.replaceAll("0+$", "");
            if (r.endsWith(".")) r = r.substring(0, r.length() - 1);
        }
        return r.equals("-0") ? "0" : r;
    }

    /** Parses "5 ms", "0.2s", "2 min", "100us", or a bare number in seconds. */
    static double parseTime(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT).replace(',', '.').replace("/div", "").trim();
        double mult = 1.0;
        String[][] units = {{"us", "1e-6"}, {"ms", "1e-3"}, {"min", "60"}, {"h", "3600"}, {"s", "1"}};
        for (String[] u : units) {
            if (t.endsWith(u[0])) {
                mult = Double.parseDouble(u[1]);
                t = t.substring(0, t.length() - u[0].length()).trim();
                break;
            }
        }
        try {
            double v = Double.parseDouble(t) * mult;
            return v > 0 && Double.isFinite(v) ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 1-2-5 step close to {@code raw}. */
    static double niceStep(double raw) {
        if (!(raw > 0) || !Double.isFinite(raw)) return 1;
        double exp = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / exp;
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10;
        return nf * exp;
    }

    // =========================================================================
    // Plot
    // =========================================================================

    private record PaneBox(int pane, Rectangle r, double vMin, double vMax) {
        int yOf(double v) {
            return r.y + r.height - 1 - (int) Math.round((v - vMin) / (vMax - vMin) * (r.height - 1));
        }

        double valueOf(int y) {
            return vMin + (double) (r.y + r.height - 1 - y) / (r.height - 1) * (vMax - vMin);
        }
    }

    private record LaneBox(int channel, Rectangle r) {}

    private enum Drag { NONE, PAN, BOX, CURSOR_A, CURSOR_B, TRIG_LEVEL, TRIG_POS, Y_PAN }

    private final class Plot extends JComponent {
        private static final Stroke THIN = new BasicStroke(1f);
        private static final Stroke TRACE = new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND);
        private static final Stroke DASH = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{4f, 3f}, 0f);

        private final List<PaneBox> paneBoxes = new ArrayList<>();
        private final List<LaneBox> laneBoxes = new ArrayList<>();
        private Rectangle plotRect = new Rectangle();
        private double vs, ve, vzero;
        private double[] bufT = new double[0];
        private double[] bufV = new double[0];

        private Point hover;
        private Drag drag = Drag.NONE;
        private Point dragStart;
        private double dragViewStart, dragViewEnd;
        private PaneBox dragPane;
        private double dragPaneMin, dragPaneMax;
        private Rectangle boxRect;
        private boolean dragMoved;

        Plot() {
            setFocusable(true);
            setOpaque(true);
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    onPress(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    onRelease(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    onDrag(e);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    hover = e.getPoint();
                    updateCursorShape(e.getPoint());
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = null;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) fitAll();
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    onWheel(e);
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
            addMouseWheelListener(ma);
        }

        private boolean dark() {
            return AppSettings.get().isDarkMode();
        }

        private Color bg() {
            return dark() ? new Color(0x14, 0x16, 0x1A) : Color.WHITE;
        }

        private Color gutterBg() {
            return dark() ? new Color(0x1B, 0x1D, 0x21) : new Color(0xF4, 0xF6, 0xF9);
        }

        private Color grid() {
            return dark() ? new Color(0x2B, 0x30, 0x3A) : new Color(0xE4, 0xE7, 0xEC);
        }

        private Color border() {
            return dark() ? new Color(0x55, 0x5B, 0x64) : new Color(0x99, 0x99, 0x99);
        }

        private Color fg() {
            return dark() ? new Color(0xD5, 0xD9, 0xDF) : Color.BLACK;
        }

        private Color dim() {
            return dark() ? new Color(0x8A, 0x90, 0x99) : new Color(0x66, 0x66, 0x66);
        }

        private int xOf(double t) {
            return plotRect.x + (int) Math.round((t - vs) / (ve - vs) * (plotRect.width - 1));
        }

        private double tOf(int x) {
            return vs + (double) (x - plotRect.x) / Math.max(1, plotRect.width - 1) * (ve - vs);
        }

        @Override
        protected void paintComponent(Graphics g) {
            paintTo((Graphics2D) g, true);
        }

        void paintTo(Graphics2D g0, boolean interactive) {
            Graphics2D g2 = (Graphics2D) g0.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (AppSettings.get().isAntialiasText()) {
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                }
                paintPlot(g2, interactive);
            } finally {
                g2.dispose();
            }
        }

        private void paintPlot(Graphics2D g2, boolean interactive) {
            int w = getWidth();
            int h = getHeight();
            g2.setColor(gutterBg());
            g2.fillRect(0, 0, w, h);

            Font font = AppFonts.mono(Font.PLAIN, AppSettings.get().scale(10));
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();

            double[] view = currentView();
            vs = view[0];
            ve = view[1];
            vzero = view[2];

            int gutter = AppSettings.get().scale(70);
            int axisH = fm.getHeight() + 6;
            int top = 4;
            plotRect = new Rectangle(gutter, top, Math.max(20, w - gutter - 8), Math.max(20, h - top - axisH));

            paneBoxes.clear();
            laneBoxes.clear();
            List<ScopeConfig.Channel> chs = config.getChannels();
            if (chs.isEmpty()) {
                g2.setColor(bg());
                g2.fillRect(plotRect.x, plotRect.y, plotRect.width, plotRect.height);
                g2.setColor(border());
                g2.drawRect(plotRect.x, plotRect.y, plotRect.width - 1, plotRect.height - 1);
                g2.setColor(dim());
                String s = "No channels";
                g2.drawString(s, plotRect.x + (plotRect.width - fm.stringWidth(s)) / 2, plotRect.y + plotRect.height / 2);
                return;
            }

            // Layout: analog panes on top, digital lanes below.
            boolean[] paneUsed = new boolean[ScopeConfig.MAX_PANES];
            List<Integer> digital = new ArrayList<>();
            for (int i = 0; i < chs.size(); i++) {
                ScopeConfig.Channel c = chs.get(i);
                if (!c.isVisible()) continue;
                if (c.getPane() == ScopeConfig.DIGITAL_PANE) digital.add(i);
                else paneUsed[c.getPane()] = true;
            }
            List<Integer> panes = new ArrayList<>();
            for (int p = 0; p < paneUsed.length; p++) if (paneUsed[p]) panes.add(p);

            int laneH = AppSettings.get().scale(22);
            int gap = 3;
            int digH = digital.size() * laneH;
            if (!panes.isEmpty() && digH > plotRect.height * 0.6) {
                laneH = Math.max(AppSettings.get().scale(12), (int) (plotRect.height * 0.6 / Math.max(1, digital.size())));
                digH = digital.size() * laneH;
            } else if (panes.isEmpty() && digH > plotRect.height) {
                laneH = Math.max(8, plotRect.height / Math.max(1, digital.size()));
                digH = digital.size() * laneH;
            }
            int analogH = panes.isEmpty() ? 0 : plotRect.height - digH - (digital.isEmpty() ? 0 : gap);
            int paneH = panes.isEmpty() ? 0 : (analogH - gap * (panes.size() - 1)) / panes.size();

            int y = plotRect.y;
            for (int pane : panes) {
                Rectangle r = new Rectangle(plotRect.x, y, plotRect.width, Math.max(10, paneH));
                double[] range = paneRange(pane);
                paneBoxes.add(new PaneBox(pane, r, range[0], range[1]));
                y += paneH + gap;
            }
            int ly = panes.isEmpty() ? plotRect.y : plotRect.y + analogH + gap;
            for (int ch : digital) {
                laneBoxes.add(new LaneBox(ch, new Rectangle(plotRect.x, ly, plotRect.width, laneH)));
                ly += laneH;
            }

            // Time grid values
            double tStep = niceStep((ve - vs) / Math.max(1, plotRect.width / (double) AppSettings.get().scale(90)));
            double firstTick = Math.ceil((vs - vzero) / tStep) * tStep + vzero;

            for (PaneBox pb : paneBoxes) paintPane(g2, pb, fm, firstTick, tStep);
            for (LaneBox lb : laneBoxes) paintLane(g2, lb, fm, firstTick, tStep);

            paintTimeAxis(g2, fm, firstTick, tStep, plotRect.y + plotRect.height + 1);
            paintTriggerMarkers(g2, fm);
            if (cursorsOn) paintCursors(g2, fm);
            if (interactive && boxRect != null) {
                g2.setColor(new Color(0x33, 0x66, 0xCC, 40));
                g2.fill(boxRect);
                g2.setColor(new Color(0x33, 0x66, 0xCC));
                g2.draw(boxRect);
            }
            if (interactive && hover != null && drag == Drag.NONE && plotRect.contains(hover)) {
                paintHover(g2, fm);
            }
        }

        private double[] paneRange(int pane) {
            ScopeConfig.PaneScale ps = config.getPaneScale(pane);
            if (!ps.isAuto()) return new double[]{ps.getMin(), ps.getMax()};
            double mn = Double.POSITIVE_INFINITY, mx = Double.NEGATIVE_INFINITY;
            List<ScopeConfig.Channel> chs = config.getChannels();
            for (int i = 0; i < chs.size(); i++) {
                ScopeConfig.Channel c = chs.get(i);
                if (!c.isVisible() || c.getPane() != pane) continue;
                double[] s = capture.stats(i, vs, ve);
                if (s[3] > 0) {
                    mn = Math.min(mn, s[0]);
                    mx = Math.max(mx, s[1]);
                }
                if (config.getTriggerMode() != ScopeConfig.TriggerMode.OFF && c.getRef().equalsIgnoreCase(config.getTriggerRef())) {
                    mn = Math.min(mn, config.getTriggerLevel());
                    mx = Math.max(mx, config.getTriggerLevel());
                }
            }
            if (!Double.isFinite(mn)) return new double[]{0, 10};
            if (mx - mn < 1e-9) {
                double pad = Math.max(1.0, Math.abs(mn) * 0.1);
                return new double[]{mn - pad, mx + pad};
            }
            double pad = (mx - mn) * 0.08;
            return new double[]{mn - pad, mx + pad};
        }

        private void paintPane(Graphics2D g2, PaneBox pb, FontMetrics fm, double firstTick, double tStep) {
            Rectangle r = pb.r();
            g2.setColor(bg());
            g2.fillRect(r.x, r.y, r.width, r.height);

            // grid
            g2.setStroke(THIN);
            g2.setColor(grid());
            for (double t = firstTick; t <= ve; t += tStep) {
                int x = xOf(t);
                g2.drawLine(x, r.y, x, r.y + r.height - 1);
            }
            double vStep = niceStep((pb.vMax() - pb.vMin()) / Math.max(1, r.height / (double) AppSettings.get().scale(28)));
            double v0 = Math.ceil(pb.vMin() / vStep) * vStep;
            int decimals = (int) Math.max(0, -Math.floor(Math.log10(vStep)));
            for (double v = v0; v <= pb.vMax(); v += vStep) {
                int yy = pb.yOf(v);
                g2.setColor(Math.abs(v) < vStep * 1e-6 ? border() : grid());
                g2.drawLine(r.x, yy, r.x + r.width - 1, yy);
                String label = String.format(Locale.US, "%." + Math.min(6, decimals) + "f", Math.abs(v) < vStep * 1e-6 ? 0.0 : v);
                g2.setColor(dim());
                g2.drawString(label, r.x - 4 - fm.stringWidth(label), yy + fm.getAscent() / 2 - 1);
            }

            // traces
            Shape oldClip = g2.getClip();
            g2.clipRect(r.x, r.y, r.width, r.height);
            List<ScopeConfig.Channel> chs = config.getChannels();
            List<Integer> inPane = new ArrayList<>();
            for (int i = 0; i < chs.size(); i++) {
                if (chs.get(i).isVisible() && chs.get(i).getPane() == pb.pane()) inPane.add(i);
            }
            for (int ch : inPane) drawAnalogTrace(g2, ch, pb);

            // legend
            int lx = r.x + 6;
            int lyy = r.y + 4;
            int sw = AppSettings.get().scale(8);
            for (int ch : inPane) {
                String name = chs.get(ch).getRef();
                int tw = fm.stringWidth(name) + sw + 10;
                if (lx + tw > r.x + r.width - 4) {
                    lx = r.x + 6;
                    lyy += fm.getHeight();
                }
                g2.setColor(dark() ? new Color(0x14, 0x16, 0x1A, 200) : new Color(255, 255, 255, 210));
                g2.fillRect(lx - 2, lyy, tw, fm.getHeight());
                g2.setColor(channelColor(ch));
                g2.fillRect(lx, lyy + (fm.getHeight() - sw) / 2, sw, sw);
                g2.setColor(fg());
                g2.drawString(name, lx + sw + 4, lyy + fm.getAscent());
                lx += tw + 6;
            }
            g2.setClip(oldClip);

            g2.setColor(border());
            g2.drawRect(r.x, r.y, r.width - 1, r.height - 1);
            if (!config.getPaneScale(pb.pane()).isAuto()) {
                g2.setColor(dim());
                g2.drawString("fixed", 4, r.y + r.height - 3);
            }
        }

        private void ensureBuf(int n) {
            if (bufT.length < n) {
                bufT = new double[n];
                bufV = new double[n];
            }
        }

        private void drawAnalogTrace(Graphics2D g2, int ch, PaneBox pb) {
            int cols = Math.max(1, pb.r().width);
            ensureBuf(cols * 4 + 8);
            int n = capture.extract(ch, vs, ve, cols, bufT, bufV);
            if (n == 0) return;
            boolean step = channelType(ch) != DataType.FLOAT;
            g2.setColor(channelColor(ch));
            g2.setStroke(TRACE);
            Path2D.Double path = new Path2D.Double();
            boolean pen = false;
            double lastY = 0;
            for (int i = 0; i < n; i++) {
                double v = bufV[i];
                if (Double.isNaN(v)) {
                    pen = false;
                    continue;
                }
                double x = plotRect.x + (bufT[i] - vs) / (ve - vs) * (plotRect.width - 1);
                double yy = pb.r().y + pb.r().height - 1 - (v - pb.vMin()) / (pb.vMax() - pb.vMin()) * (pb.r().height - 1);
                yy = Math.clamp(yy, pb.r().y - 2.0, pb.r().y + pb.r().height + 1.0);
                if (!pen) {
                    path.moveTo(x, yy);
                    pen = true;
                } else {
                    if (step) path.lineTo(x, lastY);
                    path.lineTo(x, yy);
                }
                lastY = yy;
            }
            if (pen && step && running && follow) {
                double xe = plotRect.x + (Math.min(capture.lastTime(), ve) - vs) / (ve - vs) * (plotRect.width - 1);
                path.lineTo(xe, lastY);
            }
            g2.draw(path);
            if (n <= cols / 6) {
                for (int i = 0; i < n; i++) {
                    if (Double.isNaN(bufV[i])) continue;
                    int x = xOf(bufT[i]);
                    int yy = pb.yOf(bufV[i]);
                    g2.fillRect(x - 1, yy - 1, 3, 3);
                }
            }
        }

        private void paintLane(Graphics2D g2, LaneBox lb, FontMetrics fm, double firstTick, double tStep) {
            Rectangle r = lb.r();
            int ch = lb.channel();
            g2.setColor(bg());
            g2.fillRect(r.x, r.y, r.width, r.height);
            g2.setStroke(THIN);
            g2.setColor(grid());
            for (double t = firstTick; t <= ve; t += tStep) {
                int x = xOf(t);
                g2.drawLine(x, r.y, x, r.y + r.height - 1);
            }
            g2.drawLine(r.x, r.y + r.height - 1, r.x + r.width - 1, r.y + r.height - 1);

            // label in gutter
            Color col = channelColor(ch);
            String name = config.getChannels().get(ch).getRef();
            int maxW = r.x - 8;
            String shown = name;
            while (fm.stringWidth(shown) > maxW && shown.length() > 2) shown = shown.substring(1);
            if (!shown.equals(name)) shown = ".." + shown.substring(Math.min(2, shown.length()));
            g2.setColor(col);
            g2.drawString(shown, r.x - 4 - fm.stringWidth(shown), r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);

            int cols = Math.max(1, r.width);
            ensureBuf(cols * 4 + 8);
            int n = capture.extract(ch, vs, ve, cols, bufT, bufV);
            if (n == 0) return;
            int hi = r.y + 3;
            int lo = r.y + r.height - 4;
            Shape oldClip = g2.getClip();
            g2.clipRect(r.x, r.y, r.width, r.height);
            Color fill = new Color(col.getRed(), col.getGreen(), col.getBlue(), 45);
            g2.setStroke(TRACE);
            double prevX = Double.NaN;
            int prevY = 0;
            for (int i = 0; i <= n; i++) {
                boolean end = i == n;
                double x;
                if (end) {
                    if (Double.isNaN(prevX)) break;
                    double tEnd = (running && follow) ? Math.min(capture.lastTime(), ve) : Math.min(bufT[n - 1], ve);
                    x = plotRect.x + (tEnd - vs) / (ve - vs) * (plotRect.width - 1);
                } else {
                    if (Double.isNaN(bufV[i])) {
                        prevX = Double.NaN;
                        continue;
                    }
                    x = plotRect.x + (bufT[i] - vs) / (ve - vs) * (plotRect.width - 1);
                }
                int yy = end ? prevY : (bufV[i] != 0.0 ? hi : lo);
                if (!Double.isNaN(prevX)) {
                    int x0 = (int) Math.round(prevX);
                    int x1 = (int) Math.round(x);
                    if (prevY == hi && x1 > x0) {
                        g2.setColor(fill);
                        g2.fillRect(x0, hi, x1 - x0, lo - hi);
                    }
                    g2.setColor(col);
                    g2.drawLine(x0, prevY, x1, prevY);
                    if (yy != prevY) g2.drawLine(x1, prevY, x1, yy);
                }
                prevX = x;
                prevY = yy;
            }
            g2.setClip(oldClip);
        }

        private void paintTimeAxis(Graphics2D g2, FontMetrics fm, double firstTick, double tStep, int y) {
            g2.setColor(dim());
            double unit;
            String suffix;
            if (tStep < 1e-3) {
                unit = 1e-6;
                suffix = " us";
            } else if (tStep < 1) {
                unit = 1e-3;
                suffix = " ms";
            } else if (tStep < 120) {
                unit = 1;
                suffix = " s";
            } else {
                unit = 60;
                suffix = " min";
            }
            int decimals = (int) Math.max(0, -Math.floor(Math.log10(tStep / unit) + 1e-9));
            int lastRight = Integer.MIN_VALUE;
            for (double t = firstTick; t <= ve; t += tStep) {
                int x = xOf(t);
                double rel = (t - vzero) / unit;
                if (Math.abs(rel) < 1e-9) rel = 0;
                String s = String.format(Locale.US, "%." + decimals + "f", rel) + suffix;
                int sw = fm.stringWidth(s);
                int sx = Math.clamp(x - sw / 2, plotRect.x, plotRect.x + plotRect.width - sw);
                if (sx <= lastRight + 6) continue;
                g2.drawString(s, sx, y + 3 + fm.getAscent());
                lastRight = sx + sw;
            }
            String span = fmtTime((ve - vs) / DIVISIONS) + "/div";
            g2.setColor(dim());
            g2.drawString(span, 4, y + 3 + fm.getAscent());
        }

        private PaneBox paneOfChannel(int ch) {
            if (ch < 0 || ch >= config.getChannels().size()) return null;
            int pane = config.getChannels().get(ch).getPane();
            for (PaneBox pb : paneBoxes) if (pb.pane() == pane) return pb;
            return null;
        }

        private int triggerChannel() {
            if (config.getTriggerMode() == ScopeConfig.TriggerMode.OFF) return -1;
            List<ScopeConfig.Channel> chs = config.getChannels();
            for (int i = 0; i < chs.size(); i++) {
                if (chs.get(i).getRef().equalsIgnoreCase(config.getTriggerRef())) return i;
            }
            return -1;
        }

        private Rectangle trigLevelHandle;
        private Rectangle trigPosHandle;

        private void paintTriggerMarkers(Graphics2D g2, FontMetrics fm) {
            trigLevelHandle = null;
            trigPosHandle = null;
            int ch = triggerChannel();
            if (ch < 0) return;
            Color col = channelColor(ch);
            PaneBox pb = config.getChannels().get(ch).isVisible() ? paneOfChannel(ch) : null;
            if (pb != null) {
                int yy = pb.yOf(config.getTriggerLevel());
                if (yy >= pb.r().y && yy < pb.r().y + pb.r().height) {
                    g2.setStroke(DASH);
                    g2.setColor(col);
                    g2.drawLine(pb.r().x, yy, pb.r().x + pb.r().width - 1, yy);
                    g2.setStroke(THIN);
                }
                int hy = Math.clamp(yy, pb.r().y + 6, pb.r().y + pb.r().height - 7);
                int hx = pb.r().x + pb.r().width - 1;
                Path2D.Double tri = new Path2D.Double();
                tri.moveTo(hx, hy);
                tri.lineTo(hx + 7, hy - 6);
                tri.lineTo(hx + 7, hy + 6);
                tri.closePath();
                g2.setColor(col);
                g2.fill(tri);
                trigLevelHandle = new Rectangle(hx - 4, hy - 7, 12, 14);
            }
            double frame = capture.getFrameTriggerTime();
            double pend = capture.getPendingTriggerTime();
            double tt = !Double.isNaN(frame) ? frame : pend;
            if (!Double.isNaN(tt) && tt >= vs && tt <= ve) {
                int x = xOf(tt);
                Path2D.Double tri = new Path2D.Double();
                tri.moveTo(x - 5, plotRect.y);
                tri.lineTo(x + 5, plotRect.y);
                tri.lineTo(x, plotRect.y + 7);
                tri.closePath();
                g2.setColor(col);
                g2.fill(tri);
                g2.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 90));
                g2.setStroke(DASH);
                g2.drawLine(x, plotRect.y + 7, x, plotRect.y + plotRect.height - 1);
                g2.setStroke(THIN);
                trigPosHandle = new Rectangle(x - 6, plotRect.y - 2, 12, 12);
            }
        }

        private void paintCursors(Graphics2D g2, FontMetrics fm) {
            Color ca = dark() ? new Color(0xF0, 0xC0, 0x40) : new Color(0xB3, 0x6B, 0x00);
            Color cb = dark() ? new Color(0x5D, 0xD3, 0xF0) : new Color(0x00, 0x6E, 0x8C);
            paintCursorLine(g2, fm, cursorA + vzero, ca, "A");
            paintCursorLine(g2, fm, cursorB + vzero, cb, "B");

            double dt = cursorB - cursorA;
            String[] parts = {
                    "A " + fmtTime(cursorA),
                    "B " + fmtTime(cursorB),
                    "dt " + fmtTime(dt),
                    "1/dt " + (Math.abs(dt) > 1e-12 ? fmtFreq(1.0 / Math.abs(dt)) : "")
            };
            String text = String.join("   ", parts);
            int tw = fm.stringWidth(text) + 12;
            int bx = plotRect.x + plotRect.width - tw - 4;
            int by = plotRect.y + 4;
            g2.setColor(dark() ? new Color(0x23, 0x26, 0x2B, 230) : new Color(0xFF, 0xFF, 0xF0, 235));
            g2.fillRect(bx, by, tw, fm.getHeight() + 4);
            g2.setColor(border());
            g2.drawRect(bx, by, tw, fm.getHeight() + 4);
            g2.setColor(fg());
            g2.drawString(text, bx + 6, by + 2 + fm.getAscent());
        }

        private void paintCursorLine(Graphics2D g2, FontMetrics fm, double t, Color c, String label) {
            if (Double.isNaN(t) || t < vs || t > ve) return;
            int x = xOf(t);
            g2.setColor(c);
            g2.setStroke(THIN);
            g2.drawLine(x, plotRect.y, x, plotRect.y + plotRect.height - 1);
            int lw = fm.stringWidth(label) + 6;
            int ly = plotRect.y + plotRect.height - fm.getHeight() - 2;
            g2.fillRect(x - lw / 2, ly, lw, fm.getHeight());
            g2.setColor(Color.WHITE);
            g2.drawString(label, x - lw / 2 + 3, ly + fm.getAscent());
        }

        private void paintHover(Graphics2D g2, FontMetrics fm) {
            int x = hover.x;
            double t = tOf(x);
            g2.setColor(dark() ? new Color(255, 255, 255, 70) : new Color(0, 0, 0, 60));
            g2.setStroke(THIN);
            g2.drawLine(x, plotRect.y, x, plotRect.y + plotRect.height - 1);

            List<String> lines = new ArrayList<>();
            List<Color> colors = new ArrayList<>();
            lines.add(fmtTime(t - vzero));
            colors.add(fg());
            List<ScopeConfig.Channel> chs = config.getChannels();
            for (int i = 0; i < chs.size(); i++) {
                if (!chs.get(i).isVisible()) continue;
                lines.add(chs.get(i).getRef() + "  " + fmtValue(capture.valueAt(i, t), channelType(i)));
                colors.add(channelColor(i));
            }
            PaneBox hp = paneAt(hover);
            Color dimC = dim();
            if (hp != null) {
                lines.add("y " + fmtNum(hp.valueOf(hover.y)));
                colors.add(dimC);
            }
            int bw = 0;
            for (String s : lines) bw = Math.max(bw, fm.stringWidth(s));
            bw += 16;
            int bh = lines.size() * fm.getHeight() + 6;
            int bx = x + 14;
            if (bx + bw > plotRect.x + plotRect.width) bx = x - 14 - bw;
            int by = Math.clamp(hover.y + 10, plotRect.y, Math.max(plotRect.y, plotRect.y + plotRect.height - bh));
            g2.setColor(dark() ? new Color(0x23, 0x26, 0x2B, 235) : new Color(0xFF, 0xFF, 0xFF, 240));
            g2.fillRect(bx, by, bw, bh);
            g2.setColor(border());
            g2.drawRect(bx, by, bw, bh);
            int ty = by + 3 + fm.getAscent();
            for (int i = 0; i < lines.size(); i++) {
                boolean channelLine = i > 0 && !(hp != null && i == lines.size() - 1);
                if (channelLine) {
                    g2.setColor(colors.get(i));
                    g2.fillRect(bx + 4, ty - fm.getAscent() + 3, 5, fm.getAscent() - 3);
                }
                g2.setColor(colors.get(i) == dimC ? dimC : fg());
                g2.drawString(lines.get(i), bx + 12, ty);
                ty += fm.getHeight();
            }
        }

        private PaneBox paneAt(Point p) {
            for (PaneBox pb : paneBoxes) {
                if (p.y >= pb.r().y && p.y < pb.r().y + pb.r().height) return pb;
            }
            return null;
        }

        // ------------------------------------------------------------- mouse

        private Drag hitTest(Point p) {
            if (trigLevelHandle != null && trigLevelHandle.contains(p)) return Drag.TRIG_LEVEL;
            if (trigPosHandle != null && trigPosHandle.contains(p)) return Drag.TRIG_POS;
            if (cursorsOn && plotRect.contains(p)) {
                int xa = Double.isNaN(cursorA) ? -100 : xOf(cursorA + vzero);
                int xb = Double.isNaN(cursorB) ? -100 : xOf(cursorB + vzero);
                if (Math.abs(p.x - xa) <= 4) return Drag.CURSOR_A;
                if (Math.abs(p.x - xb) <= 4) return Drag.CURSOR_B;
            }
            if (p.x < plotRect.x && paneAt(p) != null) return Drag.Y_PAN;
            return Drag.NONE;
        }

        private void updateCursorShape(Point p) {
            Drag d = hitTest(p);
            int type = switch (d) {
                case CURSOR_A, CURSOR_B, TRIG_POS -> Cursor.E_RESIZE_CURSOR;
                case TRIG_LEVEL, Y_PAN -> Cursor.N_RESIZE_CURSOR;
                default -> plotRect.contains(p) ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR;
            };
            setCursor(Cursor.getPredefinedCursor(type));
        }

        private void onPress(MouseEvent e) {
            requestFocusInWindow();
            if (e.isPopupTrigger()) {
                showPlotMenu(e);
                return;
            }
            if (!SwingUtilities.isLeftMouseButton(e)) return;
            dragStart = e.getPoint();
            dragMoved = false;
            dragViewStart = vs;
            dragViewEnd = ve;
            Drag hit = hitTest(e.getPoint());
            if (hit == Drag.Y_PAN) {
                dragPane = paneAt(e.getPoint());
                dragPaneMin = dragPane.vMin();
                dragPaneMax = dragPane.vMax();
            }
            if (hit == Drag.NONE && plotRect.contains(e.getPoint())) {
                hit = e.isShiftDown() ? Drag.BOX : Drag.PAN;
            }
            drag = hit;
        }

        private void onDrag(MouseEvent e) {
            if (drag == Drag.NONE || dragStart == null) return;
            Point p = e.getPoint();
            if (!dragMoved && p.distance(dragStart) < 3) return;
            dragMoved = true;
            hover = p;
            switch (drag) {
                case PAN -> {
                    double dt = (double) (p.x - dragStart.x) / Math.max(1, plotRect.width - 1) * (dragViewEnd - dragViewStart);
                    setView(dragViewStart - dt, dragViewEnd - dt);
                }
                case BOX -> {
                    int x0 = Math.clamp(Math.min(dragStart.x, p.x), plotRect.x, plotRect.x + plotRect.width);
                    int x1 = Math.clamp(Math.max(dragStart.x, p.x), plotRect.x, plotRect.x + plotRect.width);
                    int y0 = Math.clamp(Math.min(dragStart.y, p.y), plotRect.y, plotRect.y + plotRect.height);
                    int y1 = Math.clamp(Math.max(dragStart.y, p.y), plotRect.y, plotRect.y + plotRect.height);
                    boxRect = new Rectangle(x0, y0, x1 - x0, y1 - y0);
                }
                case CURSOR_A -> cursorA = Math.clamp(tOf(p.x), vs, ve) - vzero;
                case CURSOR_B -> cursorB = Math.clamp(tOf(p.x), vs, ve) - vzero;
                case TRIG_LEVEL -> {
                    PaneBox pb = paneOfChannel(triggerChannel());
                    if (pb != null) {
                        double v = pb.valueOf(Math.clamp(p.y, pb.r().y, pb.r().y + pb.r().height - 1));
                        double step = niceStep((pb.vMax() - pb.vMin()) / 200.0);
                        setTriggerLevel(Math.round(v / step) * step);
                    }
                }
                case TRIG_POS -> {
                    double frac = (double) (p.x - plotRect.x) / Math.max(1, plotRect.width - 1);
                    frac = Math.clamp(Math.round(frac * 100) / 100.0, 0.0, 1.0);
                    config.setTriggerPosition(frac);
                    updatingControls = true;
                    try {
                        preSpinner.setValue((int) Math.round(frac * 100));
                    } finally {
                        updatingControls = false;
                    }
                    if (!follow) setFollow(true);
                }
                case Y_PAN -> {
                    if (dragPane != null) {
                        double span = dragPaneMax - dragPaneMin;
                        double dv = (double) (p.y - dragStart.y) / Math.max(1, dragPane.r().height - 1) * span;
                        ScopeConfig.PaneScale ps = config.getPaneScale(dragPane.pane());
                        ps.setAuto(false);
                        ps.setRange(dragPaneMin + dv, dragPaneMax + dv);
                    }
                }
                default -> {
                }
            }
            if (drag == Drag.CURSOR_A || drag == Drag.CURSOR_B) lastStatsMs = 0;
            refreshLive();
        }

        private void onRelease(MouseEvent e) {
            if (e.isPopupTrigger()) {
                showPlotMenu(e);
                return;
            }
            if (drag == Drag.BOX && boxRect != null && boxRect.width > 4) {
                double t0 = tOf(boxRect.x);
                double t1 = tOf(boxRect.x + boxRect.width);
                PaneBox pb = paneAt(new Point(boxRect.x, boxRect.y + boxRect.height / 2));
                if (pb != null && boxRect.height > 6) {
                    double v1 = pb.valueOf(boxRect.y);
                    double v0 = pb.valueOf(boxRect.y + boxRect.height);
                    ScopeConfig.PaneScale ps = config.getPaneScale(pb.pane());
                    ps.setAuto(false);
                    ps.setRange(v0, v1);
                }
                setView(t0, t1);
            }
            boxRect = null;
            drag = Drag.NONE;
            dragPane = null;
            repaint();
        }

        private void onWheel(MouseWheelEvent e) {
            double rot = e.getPreciseWheelRotation();
            if (rot == 0) return;
            double factor = Math.pow(1.15, rot);
            int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
            boolean yZoom = (e.getModifiersEx() & menuMask) != 0 || e.getX() < plotRect.x;
            if (yZoom) {
                PaneBox pb = paneAt(e.getPoint());
                if (pb == null) return;
                double anchor = pb.valueOf(e.getY());
                ScopeConfig.PaneScale ps = config.getPaneScale(pb.pane());
                ps.setAuto(false);
                ps.setRange(anchor - (anchor - pb.vMin()) * factor, anchor + (pb.vMax() - anchor) * factor);
                repaint();
            } else if (e.isShiftDown()) {
                panTime(rot * 0.1);
            } else {
                zoomTime(factor, plotRect.contains(e.getPoint()) ? tOf(e.getX()) : Double.NaN);
            }
        }

        private void showPlotMenu(MouseEvent e) {
            Point p = e.getPoint();
            double t = tOf(p.x);
            PaneBox pb = paneAt(p);
            JPopupMenu m = new JPopupMenu();

            JMenuItem fit = new JMenuItem("Fit All");
            fit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_HOME, 0));
            fit.addActionListener(ev -> fitAll());
            m.add(fit);
            JMenuItem fol = new JMenuItem("Follow");
            fol.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_END, 0));
            fol.setEnabled(!follow);
            fol.addActionListener(ev -> setFollow(true));
            m.add(fol);

            if (pb != null) {
                m.addSeparator();
                ScopeConfig.PaneScale ps = config.getPaneScale(pb.pane());
                JMenu scale = new JMenu("Pane " + (pb.pane() + 1) + " Scale");
                JRadioButtonMenuItem auto = new JRadioButtonMenuItem("Auto", ps.isAuto());
                auto.addActionListener(ev -> {
                    ps.setAuto(true);
                    repaint();
                });
                scale.add(auto);
                JRadioButtonMenuItem fixed = new JRadioButtonMenuItem("Fixed...", !ps.isAuto());
                fixed.addActionListener(ev -> promptFixedScale(pb));
                scale.add(fixed);
                JMenuItem hold = new JMenuItem("Hold Current Range");
                hold.addActionListener(ev -> {
                    ps.setAuto(false);
                    ps.setRange(pb.vMin(), pb.vMax());
                    repaint();
                });
                scale.add(hold);
                m.add(scale);
            }

            m.addSeparator();
            JMenuItem cur = new JMenuItem(cursorsOn ? "Hide Cursors" : "Show Cursors");
            cur.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, 0));
            cur.addActionListener(ev -> setCursors(!cursorsOn));
            m.add(cur);
            if (plotRect.contains(p)) {
                JMenuItem a = new JMenuItem("Cursor A Here");
                a.addActionListener(ev -> {
                    if (!cursorsOn) setCursors(true);
                    cursorA = t - vzero;
                    lastStatsMs = 0;
                    refreshLive();
                });
                m.add(a);
                JMenuItem b = new JMenuItem("Cursor B Here");
                b.addActionListener(ev -> {
                    if (!cursorsOn) setCursors(true);
                    cursorB = t - vzero;
                    lastStatsMs = 0;
                    refreshLive();
                });
                m.add(b);
            }

            int tch = triggerChannel();
            if (pb != null && tch >= 0 && config.getChannels().get(tch).getPane() == pb.pane()) {
                m.addSeparator();
                double lv = pb.valueOf(p.y);
                JMenuItem lvl = new JMenuItem("Trigger Level " + fmtNum(lv));
                lvl.addActionListener(ev -> setTriggerLevel(lv));
                m.add(lvl);
            }

            m.addSeparator();
            JMenuItem add = new JMenuItem("Add Channels...");
            add.addActionListener(ev -> openChannelPicker());
            m.add(add);
            JMenu export = new JMenu("Export");
            JPopupMenu ep = export.getPopupMenu();
            addExportItems(ep);
            m.add(export);
            JMenuItem clr = new JMenuItem("Clear");
            clr.addActionListener(ev -> clearHistory());
            m.add(clr);
            m.show(this, p.x, p.y);
        }

        private void promptFixedScale(PaneBox pb) {
            ScopeConfig.PaneScale ps = config.getPaneScale(pb.pane());
            JTextField minF = new JTextField(fmtNum(pb.vMin()), 10);
            JTextField maxF = new JTextField(fmtNum(pb.vMax()), 10);
            JPanel p = new JPanel(new java.awt.GridLayout(2, 2, 6, 6));
            p.add(new JLabel("Max:"));
            p.add(maxF);
            p.add(new JLabel("Min:"));
            p.add(minF);
            int res = JOptionPane.showConfirmDialog(ScopePanel.this, p, "Pane " + (pb.pane() + 1) + " Scale",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (res != JOptionPane.OK_OPTION) return;
            try {
                double mn = Double.parseDouble(minF.getText().trim().replace(',', '.'));
                double mx = Double.parseDouble(maxF.getText().trim().replace(',', '.'));
                if (!(mx > mn)) throw new NumberFormatException();
                ps.setAuto(false);
                ps.setRange(mn, mx);
                repaint();
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(ScopePanel.this, "Max must be a number greater than Min.",
                        "Pane Scale", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
}
