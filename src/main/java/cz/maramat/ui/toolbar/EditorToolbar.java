package cz.maramat.ui.toolbar;

import cz.maramat.model.GraphicElement;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderElement;
import cz.maramat.model.PlcThread;
import cz.maramat.settings.AppSettings;
import cz.maramat.sim.BlockSorter.OrderSortMode;
import cz.maramat.sim.SimulationEngine;
import cz.maramat.ui.AppFonts;
import cz.maramat.ui.icons.VectorIcons;
import cz.maramat.undo.UndoManager50;
import cz.maramat.undo.UndoManager50.HistoryEntry;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

public class EditorToolbar extends JToolBar {

    public enum ToolMode {
        CURSOR,
        LINE,
        POLYGON_SHAPE,
        CIRCLE_SHAPE,
        TEXT,
        VISUAL_BUTTON
    }

    public interface ToolbarListener {
        void onToolChanged(ToolMode mode, GraphicElement.Kind shapeKind, int customNgonSides);
        void onUndoSteps(int count);
        void onRedoSteps(int count);
        void onSimPlay();
        void onSimPause();
        void onSimStop();
        void onSimSpeedChanged(double multiplier);
        void onSortGraphically();
        void onSortExecutionOrder(OrderSortMode sortMode);
        void onCompile();
        void onUpload();
        void onWatchToggle();
        void onPlcConfig();
        void onDefaultThreadChanged(int threadId);

        // Ladder (LD) specific toolbar actions
        default void onLadderAddRung() {}
        default void onLadderInsertContact(LadderElement.Kind contactKind) {}
        default void onLadderInsertCoil(LadderElement.Kind coilKind) {}
        default void onLadderAddParallelBranch() {}
        default void onLadderInsertBox(cz.maramat.model.LadderBoxes.Type type) {}

        // Safety E-Stop & Hardware Interrupt simulation controls
        default void onEStopToggled(boolean mushroomPressed) {}
        default void onEStopManualReset() {}
        default void onFireInterruptPulse() {}
        default void onFireInterruptPulse(String specificSource) { onFireInterruptPulse(); }
        default boolean isSafetyPlcEnabled() { return false; }
        default void onToggleSafetyPlc(boolean enabled) {}
        default List<String> getListeningInterruptSources() { return List.of(); }
    }

    private final ToolbarListener listener;
    private final UndoManager50 undoManager;

    private ToolMode currentToolMode = ToolMode.CURSOR;
    private GraphicElement.Kind currentPolygonKind = GraphicElement.Kind.RECTANGLE;
    private GraphicElement.Kind currentCircleKind = GraphicElement.Kind.CIRCLE;
    private int customNgonSides = 6;
    private OrderSortMode currentOrderSortMode = OrderSortMode.LEFT_TO_RIGHT;

    private final List<JComponent> fbdToolButtons = new ArrayList<>();
    private final List<JComponent> ladderToolButtons = new ArrayList<>();

    private JToggleButton cursorBtn;
    private JToggleButton lineBtn;
    private JToggleButton polyFlyoutBtn;
    private JToggleButton circleFlyoutBtn;
    private JToggleButton textBtn;
    private JToggleButton visualButtonBtn;

    private JButton undoMainBtn;
    private JButton undoDropBtn;
    private JButton redoMainBtn;
    private JButton redoDropBtn;

    private JButton playPauseBtn;
    private JButton stopBtn;
    private SimulationEngine.State currentSimState = SimulationEngine.State.STOPPED;
    private JToggleButton eStopBtn;
    private JButton watchBtn;
    private JComboBox<PlcThread> threadCombo;

    public EditorToolbar(UndoManager50 undoManager, ToolbarListener listener) {
        this.undoManager = undoManager;
        this.listener = listener;

        setFloatable(false);
        setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0xB8, 0xB8, 0xB8)));
        setMargin(new Insets(2, 4, 2, 4));

        buildToolbar();
        undoManager.addChangeListener(this::refreshUndoRedoButtons);
        refreshUndoRedoButtons();
    }

    private void buildToolbar() {
        ButtonGroup toolGroup = new ButtonGroup();

        // 1. Cursor Tool
        cursorBtn = createToggleToolButton(VectorIcons.cursorToolIcon(), "Cursor / Select Tool");
        cursorBtn.setSelected(true);
        cursorBtn.addActionListener(e -> selectTool(ToolMode.CURSOR, GraphicElement.Kind.RECTANGLE));
        toolGroup.add(cursorBtn);
        add(cursorBtn);

        // 2. FBD Graphical Tools (Directly added to JToolBar so everything stays strictly left-aligned)
        lineBtn = createToggleToolButton(VectorIcons.lineToolIcon(), "Graphical Line Tool");
        lineBtn.addActionListener(e -> selectTool(ToolMode.LINE, GraphicElement.Kind.LINE));
        toolGroup.add(lineBtn);
        fbdToolButtons.add(lineBtn);
        add(lineBtn);

        polyFlyoutBtn = createToggleToolButton(
                VectorIcons.shapeToolIcon(currentPolygonKind, true),
                "Graphical Shape Tool (Hold LMB or Right-Click for Polygon/N-Gon Submenu)"
        );
        polyFlyoutBtn.addActionListener(e -> selectTool(ToolMode.POLYGON_SHAPE, currentPolygonKind));
        installPhotoshopFlyout(polyFlyoutBtn, new GraphicElement.Kind[]{
                GraphicElement.Kind.RECTANGLE,
                GraphicElement.Kind.ROUNDED_RECTANGLE,
                GraphicElement.Kind.TRIANGLE,
                GraphicElement.Kind.PENTAGON,
                GraphicElement.Kind.HEXAGON,
                GraphicElement.Kind.OCTAGON,
                GraphicElement.Kind.CUSTOM_NGON
        }, true);
        toolGroup.add(polyFlyoutBtn);
        fbdToolButtons.add(polyFlyoutBtn);
        add(polyFlyoutBtn);

        circleFlyoutBtn = createToggleToolButton(
                VectorIcons.shapeToolIcon(currentCircleKind, true),
                "Graphical Circle/Oval Tool (Hold LMB or Right-Click for Submenu)"
        );
        circleFlyoutBtn.addActionListener(e -> selectTool(ToolMode.CIRCLE_SHAPE, currentCircleKind));
        installPhotoshopFlyout(circleFlyoutBtn, new GraphicElement.Kind[]{
                GraphicElement.Kind.CIRCLE,
                GraphicElement.Kind.ELLIPSE,
                GraphicElement.Kind.ARC,
                GraphicElement.Kind.SECTOR
        }, false);
        toolGroup.add(circleFlyoutBtn);
        fbdToolButtons.add(circleFlyoutBtn);
        add(circleFlyoutBtn);

        textBtn = createToggleToolButton(VectorIcons.textToolIcon(), "Text Annotation Tool");
        textBtn.addActionListener(e -> selectTool(ToolMode.TEXT, GraphicElement.Kind.TEXT));
        toolGroup.add(textBtn);
        fbdToolButtons.add(textBtn);
        add(textBtn);

        visualButtonBtn = createToggleToolButton(VectorIcons.visualButtonToolIcon(), "Visual Button Tool (Interactive Input Driver)");
        visualButtonBtn.addActionListener(e -> selectTool(ToolMode.VISUAL_BUTTON, GraphicElement.Kind.VISUAL_BUTTON));
        toolGroup.add(visualButtonBtn);
        fbdToolButtons.add(visualButtonBtn);
        add(visualButtonBtn);

        // 3. Ladder favorites, in the TIA Portal order. Each button inserts at the selection,
        // has a number key, and can be dragged onto a network.
        addLadderFavorite(VectorIcons.ladderContactIcon(false, ""), "Normally Open Contact", "ld.no", "Ladder.Contact.NO",
                () -> listener.onLadderInsertContact(LadderElement.Kind.NO_CONTACT), new Object[][]{
                        {"Normally Open Contact", LadderElement.Kind.NO_CONTACT},
                        {"Rising Edge Contact", LadderElement.Kind.POS_EDGE_CONTACT},
                        {"Falling Edge Contact", LadderElement.Kind.NEG_EDGE_CONTACT}});
        addLadderFavorite(VectorIcons.ladderContactIcon(true, ""), "Normally Closed Contact", "ld.nc", "Ladder.Contact.NC",
                () -> listener.onLadderInsertContact(LadderElement.Kind.NC_CONTACT), null);
        addLadderFavorite(VectorIcons.ladderCoilIcon(""), "Coil", "ld.coil", "Ladder.Coil.NORMAL",
                () -> listener.onLadderInsertCoil(LadderElement.Kind.NORMAL_COIL), new Object[][]{
                        {"Coil", LadderElement.Kind.NORMAL_COIL},
                        {"Negated Coil", LadderElement.Kind.NEGATED_COIL},
                        {"Set Coil", LadderElement.Kind.SET_COIL},
                        {"Reset Coil", LadderElement.Kind.RESET_COIL},
                        {"Rising Edge Coil", LadderElement.Kind.POS_EDGE_COIL},
                        {"Falling Edge Coil", LadderElement.Kind.NEG_EDGE_COIL},
                        {"Move", LadderElement.Kind.ANALOG_COIL}});
        Object[][] boxes = new Object[LadderBoxes.Type.values().length][];
        for (int i = 0; i < boxes.length; i++) {
            LadderBoxes.Type t = LadderBoxes.Type.values()[i];
            boxes[i] = new Object[]{t.title, t};
        }
        addLadderFavorite(VectorIcons.ladderBoxIcon("TON"), "Timer or Counter Box", "ld.box", "Ladder.Box.TON",
                () -> listener.onLadderInsertBox(LadderBoxes.Type.TON), boxes);
        addLadderFavorite(VectorIcons.ladderParallelBranchIcon(), "Open Branch", "ld.branch", null,
                listener::onLadderAddParallelBranch, null);

        JButton addRungBtn = createActionBtn(VectorIcons.ladderAddRungIcon(), "Insert Network");
        shortcutTooltip(addRungBtn, "Insert Network", "ld.network");
        addRungBtn.addActionListener(e -> listener.onLadderAddRung());
        ladderToolButtons.add(addRungBtn);
        add(addRungBtn);

        for (JComponent c : ladderToolButtons) {
            c.setVisible(false);
        }

        addToolbarSplitter();

        // 7. Undo + 50-op dropdown
        undoMainBtn = createActionBtn(VectorIcons.undoIcon(), "Undo");
        shortcutTooltip(undoMainBtn, "Undo", "edit.undo");
        undoMainBtn.addActionListener(e -> listener.onUndoSteps(1));
        add(undoMainBtn);

        undoDropBtn = createDropArrowBtn("Undo History (Last 50 Operations)");
        undoDropBtn.addActionListener(e -> showHistoryDropdown(undoDropBtn, undoManager.getUndoEntries(), "Undo", listener::onUndoSteps));
        add(undoDropBtn);

        add(Box.createHorizontalStrut(2));

        // 8. Redo + 50-op dropdown
        redoMainBtn = createActionBtn(VectorIcons.redoIcon(), "Redo");
        shortcutTooltip(redoMainBtn, "Redo", "edit.redo");
        redoMainBtn.addActionListener(e -> listener.onRedoSteps(1));
        add(redoMainBtn);

        redoDropBtn = createDropArrowBtn("Redo History (Last 50 Operations)");
        redoDropBtn.addActionListener(e -> showHistoryDropdown(redoDropBtn, undoManager.getRedoEntries(), "Redo", listener::onRedoSteps));
        add(redoDropBtn);

        addToolbarSplitter();

        // 9. Simulation Tools: Play/Pause, Halt/Stop, Sim Speed Multiplier Dropdown
        playPauseBtn = createActionBtn(VectorIcons.playIcon(), "Play Simulation");
        playPauseBtn.addActionListener(e -> {
            if (currentSimState == SimulationEngine.State.RUNNING) {
                listener.onSimPause();
            } else {
                listener.onSimPlay();
            }
        });
        add(playPauseBtn);

        stopBtn = createActionBtn(VectorIcons.stopIcon(), "Halt / Stop Simulation");
        stopBtn.addActionListener(e -> listener.onSimStop());
        add(stopBtn);

        add(Box.createHorizontalStrut(3));
        eStopBtn = new JToggleButton(VectorIcons.eStopIcon());
        eStopBtn.setFocusable(false);
        eStopBtn.setMargin(new Insets(2, 4, 2, 4));
        eStopBtn.setPreferredSize(new Dimension(AppSettings.get().scale(30), AppSettings.get().scale(26)));
        eStopBtn.setMaximumSize(new Dimension(AppSettings.get().scale(30), AppSettings.get().scale(26)));
        eStopBtn.setToolTipText("Emergency Stop Mushroom Button (Click to Trip/Release E-Stop, Right-Click to configure Safety PLC)");
        eStopBtn.addActionListener(e -> {
            if (!listener.isSafetyPlcEnabled()) {
                int res = JOptionPane.showConfirmDialog(
                        this,
                        "Safety PLC / E-Stop supervision is currently turned OFF.\nWould you like to turn on Safety PLC mode?",
                        "Enable Safety PLC",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.QUESTION_MESSAGE
                );
                if (res == JOptionPane.YES_OPTION) {
                    listener.onToggleSafetyPlc(true);
                } else {
                    eStopBtn.setSelected(false);
                    return;
                }
            }
            updateEStopButtonVisual(eStopBtn.isSelected());
            listener.onEStopToggled(eStopBtn.isSelected());
        });
        eStopBtn.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    JPopupMenu pm = new JPopupMenu();
                    JCheckBoxMenuItem safetyToggle = new JCheckBoxMenuItem("Enable Safety PLC Mode", listener.isSafetyPlcEnabled());
                    safetyToggle.addActionListener(ev -> {
                        listener.onToggleSafetyPlc(safetyToggle.isSelected());
                        updateEStopButtonVisual(eStopBtn.isSelected());
                    });
                    JMenuItem rstItem = new JMenuItem("Manual Reset E-Stop Latch");
                    rstItem.addActionListener(ev -> {
                        eStopBtn.setSelected(false);
                        updateEStopButtonVisual(false);
                        listener.onEStopManualReset();
                    });
                    JMenuItem cfgItem = new JMenuItem("Configure Safety PLC & E-Stop...");
                    cfgItem.addActionListener(ev -> listener.onPlcConfig());

                    pm.add(safetyToggle);
                    pm.addSeparator();
                    pm.add(rstItem);
                    pm.add(cfgItem);
                    pm.show(eStopBtn, 0, eStopBtn.getHeight());
                }
            }
        });
        add(eStopBtn);

        JButton intPulseBtn = createActionBtn(VectorIcons.interruptPulseIcon(), "Fire Simulated Hardware Interrupt Pulse");
        intPulseBtn.addActionListener(e -> {
            List<String> sources = listener.getListeningInterruptSources();
            if (sources == null || sources.isEmpty()) {
                JOptionPane.showMessageDialog(
                        this,
                        "There are no active Hardware Interrupt blocks in the current project.",
                        "Interrupts",
                        JOptionPane.INFORMATION_MESSAGE
                );
                return;
            }
            if (sources.size() == 1) {
                listener.onFireInterruptPulse(sources.getFirst());
                return;
            }
            JPopupMenu pm = new JPopupMenu();
            JMenuItem allItem = new JMenuItem("Fire All (" + sources.size() + " interrupts)");
            allItem.setFont(AppFonts.uiBold());
            allItem.addActionListener(ev -> listener.onFireInterruptPulse(null));
            pm.add(allItem);
            pm.addSeparator();
            for (String srcName : sources) {
                JMenuItem item = new JMenuItem("Fire " + srcName);
                item.addActionListener(ev -> listener.onFireInterruptPulse(srcName));
                pm.add(item);
            }
            pm.show(intPulseBtn, 0, intPulseBtn.getHeight());
        });
        add(intPulseBtn);

        add(Box.createHorizontalStrut(4));
        String[] speedLabels = {
                "0.01x", "0.1x", "0.25x", "0.5x", "1x (Real-time)",
                "2x", "5x", "10x", "60x (1m/s)", "3600x (1h/s)", "Max Speed"
        };
        double[] speedValues = {
                0.01, 0.1, 0.25, 0.5, 1.0,
                2.0, 5.0, 10.0, 60.0, 3600.0, 10000.0
        };
        JComboBox<String> simSpeedCombo = new JComboBox<>(speedLabels);
        simSpeedCombo.setSelectedIndex(4);
        simSpeedCombo.setMaximumSize(new Dimension(115, 22));
        simSpeedCombo.setToolTipText("Global Simulation Speed Multiplier");
        simSpeedCombo.addActionListener(e -> {
            int idx = simSpeedCombo.getSelectedIndex();
            if (idx >= 0 && idx < speedValues.length) {
                listener.onSimSpeedChanged(speedValues[idx]);
            }
        });
        add(simSpeedCombo);

        addToolbarSplitter();

        // 10. Sorting Tools: Sort Blocks Graphically, Sort Block Execution Order (with dropdown)
        JButton sortGraphBtn = createActionBtn(VectorIcons.sortGraphicallyIcon(), "Sort Blocks Graphically into Columns");
        sortGraphBtn.addActionListener(e -> listener.onSortGraphically());
        add(sortGraphBtn);

        add(Box.createHorizontalStrut(2));

        JButton sortOrderBtn = createActionBtn(VectorIcons.sortExecutionOrderIcon(), "Sort Block Execution Order (Increments of 10)");
        sortOrderBtn.addActionListener(e -> listener.onSortExecutionOrder(currentOrderSortMode));
        add(sortOrderBtn);

        JButton sortOrderDropBtn = createDropArrowBtn("Select Execution Order Sort Algorithm");
        sortOrderDropBtn.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            for (OrderSortMode m : OrderSortMode.values()) {
                JMenuItem item = new JMenuItem((m == currentOrderSortMode ? "* " : "  ") + m.getLabel());
                item.addActionListener(ev -> {
                    currentOrderSortMode = m;
                    listener.onSortExecutionOrder(currentOrderSortMode);
                });
                menu.add(item);
            }
            menu.show(sortOrderDropBtn, 0, sortOrderDropBtn.getHeight());
        });
        add(sortOrderDropBtn);

        addToolbarSplitter();

        // 11. Hardware PLC Options: Compile, Upload, Watch, Unit/PLC Config
        JButton compileBtn = createActionBtn(VectorIcons.compileIcon(), "Compile");
        shortcutTooltip(compileBtn, "Compile", "project.compile");
        compileBtn.addActionListener(e -> listener.onCompile());
        add(compileBtn);

        JButton uploadBtn = createActionBtn(VectorIcons.uploadIcon(), "Upload Compiled Bytecode to PLC");
        uploadBtn.addActionListener(e -> listener.onUpload());
        add(uploadBtn);

        watchBtn = createActionBtn(VectorIcons.watchGlassesIcon(), "Watch PLC Live Variables & Block Outputs");
        watchBtn.addActionListener(e -> listener.onWatchToggle());
        add(watchBtn);

        JButton plcConfigBtn = createActionBtn(VectorIcons.plcConfigGearIcon(), "Unit Config");
        plcConfigBtn.addActionListener(e -> listener.onPlcConfig());
        add(plcConfigBtn);

        addToolbarSplitter();

        // 12. Default Thread Selector
        add(new JLabel(" Thread: "));
        threadCombo = new JComboBox<>(PlcThread.values());
        threadCombo.setSelectedItem(PlcThread.THREAD_2);
        threadCombo.setMaximumSize(new Dimension(115, 22));
        threadCombo.setToolTipText("Default ThreadId assigned to newly placed blocks/rungs");
        threadCombo.addActionListener(e -> {
            PlcThread sel = (PlcThread) threadCombo.getSelectedItem();
            if (sel != null) {
                listener.onDefaultThreadChanged(sel.getId());
            }
        });
        add(threadCombo);

        // Push everything strictly to the left
        add(Box.createHorizontalGlue());

        errorsButton.setIcon(cz.maramat.ui.icons.VectorIcons.severityIcon(cz.maramat.compiler.Problem.Severity.ERROR));
        warningsButton.setIcon(cz.maramat.ui.icons.VectorIcons.severityIcon(cz.maramat.compiler.Problem.Severity.WARNING));
        for (javax.swing.JButton b : new javax.swing.JButton[]{errorsButton, warningsButton}) {
            b.setFocusable(false);
            b.putClientProperty("JButton.buttonType", "toolBarButton");
            b.addActionListener(e -> problemsAction.run());
            add(b);
        }
        errorsButton.setToolTipText("Errors");
        warningsButton.setToolTipText("Warnings");
        add(Box.createHorizontalStrut(4));
        setProblemCounts(0, 0);
        updateSimState(SimulationEngine.State.STOPPED);
    }

    private final javax.swing.JButton errorsButton = new javax.swing.JButton();
    private final javax.swing.JButton warningsButton = new javax.swing.JButton();
    private Runnable problemsAction = () -> {
    };

    public void setProblemsAction(Runnable r) {
        problemsAction = r == null ? () -> {
        } : r;
    }

    /** Shows the live error and warning counts; both disappear when the project is clean. */
    public void setProblemCounts(long errors, long warnings) {
        errorsButton.setText(Long.toString(errors));
        warningsButton.setText(Long.toString(warnings));
        errorsButton.setVisible(errors > 0);
        warningsButton.setVisible(warnings > 0);
    }

    public void setActivePageLanguage(IecLanguage language) {
        boolean isFbd = (language == null || language == IecLanguage.FBD);
        boolean isLd = (language == IecLanguage.LD);
        for (JComponent c : fbdToolButtons) {
            c.setVisible(isFbd);
        }
        for (JComponent c : ladderToolButtons) {
            c.setVisible(isLd);
        }
        revalidate();
        repaint();
    }

    public void updateEStopButtonVisual(boolean tripped) {
        if (eStopBtn == null) return;
        boolean safetyOn = listener != null && listener.isSafetyPlcEnabled();
        if (tripped) {
            eStopBtn.setBackground(new Color(0xD3, 0x2F, 0x2F));
            eStopBtn.setToolTipText("E-STOP TRIPPED! (Click to Release, Right-Click for menu)");
        } else if (!safetyOn) {
            eStopBtn.setBackground(null);
            eStopBtn.setToolTipText("Emergency Stop (Safety PLC is OFF — Click or Right-Click to enable)");
        } else {
            eStopBtn.setBackground(null);
            eStopBtn.setToolTipText("Emergency Stop (Safety PLC is ON — Click to Trip)");
        }
        eStopBtn.setText(null);
    }

    private void installPhotoshopFlyout(JToggleButton btn, GraphicElement.Kind[] kinds, boolean isPolygonGroup) {
        Timer holdTimer = new Timer(250, e -> showShapeFlyoutPopup(btn, kinds, isPolygonGroup));
        holdTimer.setRepeats(false);

        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    holdTimer.stop();
                    showShapeFlyoutPopup(btn, kinds, isPolygonGroup);
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    holdTimer.restart();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                holdTimer.stop();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                holdTimer.stop();
            }
        });
    }

    private void showShapeFlyoutPopup(JToggleButton btn, GraphicElement.Kind[] kinds, boolean isPolygonGroup) {
        JPopupMenu popup = new JPopupMenu();
        for (GraphicElement.Kind k : kinds) {
            JMenuItem item = new JMenuItem(k.getDisplayName(), VectorIcons.shapeToolIcon(k, false));
            item.addActionListener(e -> {
                if (k == GraphicElement.Kind.CUSTOM_NGON) {
                    String in = JOptionPane.showInputDialog(btn, "Enter number of polygon sides (3..32):", customNgonSides);
                    if (in != null) {
                        try {
                            customNgonSides = Math.clamp(Integer.parseInt(in.trim()), 3, 32);
                        } catch (NumberFormatException ignored) {}
                    }
                }
                if (isPolygonGroup) {
                    currentPolygonKind = k;
                    btn.setIcon(VectorIcons.shapeToolIcon(k, true));
                    btn.setSelected(true);
                    selectTool(ToolMode.POLYGON_SHAPE, k);
                } else {
                    currentCircleKind = k;
                    btn.setIcon(VectorIcons.shapeToolIcon(k, true));
                    btn.setSelected(true);
                    selectTool(ToolMode.CIRCLE_SHAPE, k);
                }
            });
            popup.add(item);
        }
        popup.show(btn, 0, btn.getHeight());
    }

    private void showHistoryDropdown(JButton anchorBtn, List<HistoryEntry> entries, String verb, IntConsumer stepCallback) {
        if (entries.isEmpty()) return;
        JPopupMenu popup = new JPopupMenu();
        popup.setBorder(BorderFactory.createLineBorder(new Color(0x88, 0x88, 0x88)));

        JPanel listPanel = new JPanel(new GridLayout(entries.size(), 1, 0, 0));
        JLabel summaryLabel = new JLabel(" " + verb + " 1 operation", JLabel.LEFT);
        summaryLabel.setFont(new Font("SansSerif", Font.BOLD, 11));
        summaryLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xCC, 0xCC, 0xCC)),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)
        ));
        summaryLabel.setOpaque(true);
        boolean dark = AppSettings.get().isDarkMode();
        summaryLabel.setBackground(dark ? new Color(0x2B, 0x2F, 0x36) : new Color(0xEE, 0xF2, 0xF7));
        summaryLabel.setForeground(dark ? new Color(0xF5, 0xF7, 0xFA) : Color.BLACK);

        List<JLabel> rowLabels = new ArrayList<>();
        Color highlightBg = new Color(0x00, 0x66, 0xCC);
        Color normalBg = dark ? new Color(0x1E, 0x21, 0x26) : Color.WHITE;
        Color normalFg = dark ? new Color(0xF5, 0xF7, 0xFA) : Color.BLACK;

        for (int i = 0; i < entries.size(); i++) {
            final int stepCount = i + 1;
            HistoryEntry entry = entries.get(i);
            JLabel row = new JLabel("  " + stepCount + ". " + entry.actionName() + "  ");
            row.setOpaque(true);
            row.setBackground(i == 0 ? highlightBg : normalBg);
            row.setForeground(i == 0 ? Color.WHITE : normalFg);
            row.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 12));
            row.setFont(new Font("SansSerif", Font.PLAIN, 11));

            row.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    for (int j = 0; j < rowLabels.size(); j++) {
                        boolean hl = (j < stepCount);
                        rowLabels.get(j).setBackground(hl ? highlightBg : normalBg);
                        rowLabels.get(j).setForeground(hl ? Color.WHITE : normalFg);
                    }
                    summaryLabel.setText(" " + verb + " " + stepCount + " operation" + (stepCount > 1 ? "s" : ""));
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    popup.setVisible(false);
                    stepCallback.accept(stepCount);
                }
            });
            rowLabels.add(row);
            listPanel.add(row);
        }

        JPanel container = new JPanel(new BorderLayout());
        container.add(listPanel, BorderLayout.CENTER);
        container.add(summaryLabel, BorderLayout.SOUTH);
        popup.add(container);
        popup.show(anchorBtn, 0, anchorBtn.getHeight());
    }

    public void selectCursorTool() {
        cursorBtn.setSelected(true);
        selectTool(ToolMode.CURSOR, GraphicElement.Kind.RECTANGLE);
    }

    private void selectTool(ToolMode mode, GraphicElement.Kind kind) {
        this.currentToolMode = mode;
        listener.onToolChanged(mode, kind, customNgonSides);
    }

    public void refreshUndoRedoButtons() {
        boolean canU = undoManager.canUndo();
        boolean canR = undoManager.canRedo();
        if (undoMainBtn != null) undoMainBtn.setEnabled(canU);
        if (undoDropBtn != null) undoDropBtn.setEnabled(canU);
        if (redoMainBtn != null) redoMainBtn.setEnabled(canR);
        if (redoDropBtn != null) redoDropBtn.setEnabled(canR);
    }

    public void updateSimState(SimulationEngine.State state) {
        this.currentSimState = state;
        boolean watching = (state == SimulationEngine.State.WATCH_MODE);
        boolean running = (state == SimulationEngine.State.RUNNING);
        watchBtn.setBackground(watching
                ? (AppSettings.get().isDarkMode() ? new Color(0x1E, 0x5E, 0x3A) : new Color(0xB8, 0xE6, 0xC8))
                : null);
        playPauseBtn.setEnabled(!watching);
        if (running) {
            playPauseBtn.setIcon(VectorIcons.pauseIcon());
            playPauseBtn.setToolTipText("Pause Simulation");
        } else {
            playPauseBtn.setIcon(VectorIcons.playIcon());
            playPauseBtn.setToolTipText(state == SimulationEngine.State.PAUSED ? "Resume Simulation" : "Play Simulation");
        }
        stopBtn.setEnabled(state != SimulationEngine.State.STOPPED);
    }

    public void setDefaultThreadSelection(int threadId) {
        threadCombo.setSelectedItem(PlcThread.fromId(threadId));
    }

    private JToggleButton createToggleToolButton(javax.swing.Icon icon, String tooltip) {
        JToggleButton b = new JToggleButton(icon);
        b.setFocusable(false);
        b.setToolTipText(tooltip);
        b.setMargin(new Insets(3, 4, 3, 4));
        return b;
    }

    /**
     * A favorites button: a click inserts {@code primary}; a right click lists {@code variants}
     * (label and kind or box type); dragging it onto a network drops {@code libraryId} there.
     */
    private static void shortcutTooltip(JComponent c, String name, String command) {
        cz.maramat.ui.input.Keymap.get().tooltip(c, name, command);
    }

    private void addLadderFavorite(javax.swing.Icon icon, String name, String command, String libraryId, Runnable primary, Object[][] variants) {
        JButton btn = createActionBtn(icon, name);
        shortcutTooltip(btn, name, command);
        btn.addActionListener(e -> primary.run());
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (variants == null || !(SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger())) return;
                JPopupMenu pm = new JPopupMenu();
                for (Object[] v : variants) {
                    JMenuItem item = new JMenuItem((String) v[0]);
                    item.addActionListener(ev -> {
                        if (v[1] instanceof LadderElement.Kind k) {
                            if (k.isContact()) listener.onLadderInsertContact(k);
                            else listener.onLadderInsertCoil(k);
                        } else if (v[1] instanceof LadderBoxes.Type t) {
                            listener.onLadderInsertBox(t);
                        }
                    });
                    pm.add(item);
                }
                pm.show(btn, 0, btn.getHeight());
            }
        });
        if (libraryId != null) {
            btn.setTransferHandler(new javax.swing.TransferHandler() {
                @Override
                public int getSourceActions(JComponent c) {
                    return COPY;
                }

                @Override
                protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                    return new java.awt.datatransfer.StringSelection(libraryId);
                }
            });
            btn.addMouseMotionListener(new MouseAdapter() {
                @Override
                public void mouseDragged(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        btn.getModel().setArmed(false);
                        btn.getModel().setPressed(false);
                        btn.getTransferHandler().exportAsDrag(btn, e, javax.swing.TransferHandler.COPY);
                    }
                }
            });
        }
        ladderToolButtons.add(btn);
        add(btn);
    }

    private JButton createActionBtn(javax.swing.Icon icon, String tooltip) {
        JButton b = new JButton(icon);
        b.setFocusable(false);
        b.setToolTipText(tooltip);
        b.setMargin(new Insets(3, 4, 3, 4));
        return b;
    }

    private JButton createDropArrowBtn(String tooltip) {
        JButton b = new JButton(VectorIcons.smallDownArrowIcon());
        b.setFocusable(false);
        b.setToolTipText(tooltip);
        b.setMargin(new Insets(3, 1, 3, 1));
        return b;
    }

    private void addToolbarSplitter() {
        add(Box.createHorizontalStrut(4));
        JToolBar.Separator sep = new JToolBar.Separator(new Dimension(6, 20));
        add(sep);
        add(Box.createHorizontalStrut(4));
    }
}
