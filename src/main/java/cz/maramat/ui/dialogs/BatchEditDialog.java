package cz.maramat.ui.dialogs;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.HeaderColor;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.PlcThread;
import cz.maramat.model.Project;
import cz.maramat.model.Wire;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.params.ParamKind;
import cz.maramat.model.params.ParamSpec;
import cz.maramat.ui.params.ParamEditors;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Spreadsheet-style editor for many blocks and pins of one page at once.
 * Edits are staged in the table and applied as one undo step.
 */
public class BatchEditDialog extends JDialog {

    /** Callbacks into the canvas that owns the page. */
    public interface Host {
        /** Runs the mutation as one undoable page edit. */
        void applyEdit(String actionName, Runnable mutation);

        boolean isOnScope(String ref);

        void setOnScope(String ref, boolean on);

        void selectOnCanvas(Set<String> blockIds);

        void onBlockRenamed(String oldName, String newName);
    }

    public static final int TAB_BLOCKS = 0;
    public static final int TAB_PINS = 1;

    /** Parameters that hold runtime state or structured data not editable as one cell. */

    private static final String SCOPE_SELECTED = "Selected blocks";
    private static final String SCOPE_PAGE = "All blocks on page";

    private final Project project;
    private final Page page;
    private final Set<String> selectedIds;
    private final Host host;

    private final List<BlockRow> blockRows = new ArrayList<>();
    private final List<PinRow> pinRows = new ArrayList<>();
    private final Map<String, Boolean> typeEnabled = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    private final BlockModel blockModel = new BlockModel();
    private final PinModel pinModel = new PinModel();
    private final TypeModel typeModel = new TypeModel();
    private FillTable blockTable;
    private FillTable pinTable;
    private JTable typeTable;
    private JComboBox<String> scopeCombo;
    private JComboBox<String> dirCombo;
    private JComboBox<String> connCombo;
    private JTextField filterField;
    private JTabbedPane tabs;
    private JLabel changesLabel;

    public BatchEditDialog(Window owner, Project project, Page page, Set<String> selectedIds, int initialTab, Host host) {
        super(owner, "Edit Blocks - " + page.getName(), ModalityType.APPLICATION_MODAL);
        this.project = project;
        this.page = page;
        this.selectedIds = new HashSet<>(selectedIds);
        this.host = host;

        loadRows();
        buildUi(initialTab);
        rebuildTypes();
        refreshAll();

        setSize(AppSettings.get().scale(1120), AppSettings.get().scale(560));
        setMinimumSize(new Dimension(640, 320));
        setLocationRelativeTo(owner);
    }

    // =========================================================================
    // Rows
    // =========================================================================

    private static final class BlockRow {
        final BlockInstance block;
        String name, origName;
        PlcThread thread, origThread;
        int order, origOrder;
        HeaderColor color, origColor;
        String desc, origDesc;
        final Map<String, String> params = new LinkedHashMap<>();
        final Map<String, String> origParams = new LinkedHashMap<>();

        BlockRow(BlockInstance b) {
            this.block = b;
            name = origName = b.getName();
            thread = origThread = PlcThread.fromId(b.getThreadId());
            order = origOrder = b.getOrder();
            color = origColor = b.getHeaderColor();
            desc = origDesc = b.getDescription() == null ? "" : b.getDescription();
            for (Map.Entry<String, String> e : BlockParams.valuesWithDefaults(b).entrySet()) {
                String k = e.getKey();
                if (BlockParams.spec(b.getDefinitionId(), k).kind() == ParamKind.HIDDEN) continue;
                params.put(k, e.getValue() == null ? "" : e.getValue());
            }
            origParams.putAll(params);
        }

        boolean dirty() {
            return !name.equals(origName) || thread != origThread || order != origOrder
                    || color != origColor || !desc.equals(origDesc) || !params.equals(origParams);
        }
    }

    private final class PinRow {
        final BlockRow owner;
        final PinInstance pin;
        final int index;
        final String source;
        String constant, origConstant;
        boolean negated, origNegated;
        boolean scope, origScope;

        PinRow(BlockRow owner, PinInstance pin, int index) {
            this.owner = owner;
            this.pin = pin;
            this.index = index;
            this.source = describeConnection(owner.block, pin, index);
            constant = origConstant = pin.getConstantValue() == null ? "" : pin.getConstantValue();
            negated = origNegated = pin.isNegated();
            scope = origScope = host.isOnScope(ref());
        }

        String ref() {
            return owner.block.getName() + "." + pin.getShortName();
        }

        boolean connected() {
            return !source.isEmpty();
        }

        boolean dirty() {
            return !constant.equals(origConstant) || negated != origNegated || scope != origScope;
        }
    }

    private String describeConnection(BlockInstance b, PinInstance pin, int index) {
        if (pin.isInput()) {
            Wire w = page.findWireToInputPin(b.getId(), index);
            if (w == null) return "";
            BlockInstance src = page.findBlockById(w.getSourceBlockId());
            if (src == null || w.getSourcePinIndex() >= src.getOutputs().size()) return "?";
            return src.getName() + "." + src.getOutputs().get(w.getSourcePinIndex()).getShortName();
        }
        List<String> targets = new ArrayList<>();
        for (Wire w : page.getWires()) {
            if (!w.getSourceBlockId().equals(b.getId()) || w.getSourcePinIndex() != index) continue;
            BlockInstance dst = page.findBlockById(w.getTargetBlockId());
            if (dst == null || w.getTargetPinIndex() >= dst.getInputs().size()) continue;
            targets.add(dst.getName() + "." + dst.getInputs().get(w.getTargetPinIndex()).getShortName());
        }
        return String.join(", ", targets);
    }

    private void loadRows() {
        blockRows.clear();
        pinRows.clear();
        pinUsageDirty = true;
        for (BlockInstance b : page.getAllBlockInstances()) {
            BlockRow br = new BlockRow(b);
            blockRows.add(br);
            for (int i = 0; i < b.getInputs().size(); i++) pinRows.add(new PinRow(br, b.getInputs().get(i), i));
            for (int i = 0; i < b.getOutputs().size(); i++) pinRows.add(new PinRow(br, b.getOutputs().get(i), i));
        }
    }

    private boolean inScope(BlockRow r) {
        boolean sel = SCOPE_SELECTED.equals(scopeCombo.getSelectedItem());
        return !sel || selectedIds.contains(r.block.getId());
    }

    private boolean passesTypes(BlockRow r) {
        return typeEnabled.getOrDefault(r.block.getTypeName(), true);
    }

    // =========================================================================
    // UI
    // =========================================================================

    private void buildUi(int initialTab) {
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        // Top bar
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        scopeCombo = new JComboBox<>(new String[]{SCOPE_SELECTED, SCOPE_PAGE});
        scopeCombo.setSelectedItem(selectedIds.isEmpty() ? SCOPE_PAGE : SCOPE_SELECTED);
        scopeCombo.setEnabled(!selectedIds.isEmpty());
        scopeCombo.addActionListener(e -> {
            rebuildTypes();
            refreshAll();
        });
        top.add(new JLabel("Show:"));
        top.add(scopeCombo);
        top.add(new JLabel("  Filter:"));
        filterField = new JTextField(22);
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilters();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilters();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilters();
            }
        });
        top.add(filterField);

        JButton copyTableBtn = new JButton("Copy Table");
        copyTableBtn.addActionListener(e -> copyWholeTable(activeTable()));
        top.add(copyTableBtn);
        JButton pasteBtn = new JButton("Paste");
        pasteBtn.addActionListener(e -> pasteIntoTable(activeTable()));
        top.add(pasteBtn);
        JButton selectBtn = new JButton("Select on Canvas");
        selectBtn.addActionListener(e -> selectRowsOnCanvas());
        top.add(selectBtn);
        root.add(top, BorderLayout.NORTH);

        // Left: types filter
        typeTable = new JTable(typeModel);
        typeTable.setRowHeight(AppSettings.get().scale(20));
        typeTable.setShowGrid(false);
        typeTable.setTableHeader(null);
        typeTable.getColumnModel().getColumn(0).setMaxWidth(AppSettings.get().scale(24));
        typeTable.getColumnModel().getColumn(2).setMaxWidth(AppSettings.get().scale(40));
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(JLabel.RIGHT);
        typeTable.getColumnModel().getColumn(2).setCellRenderer(right);
        JPanel typePanel = new JPanel(new BorderLayout(0, 2));
        JPanel typeHead = new JPanel(new BorderLayout());
        typeHead.add(new JLabel("Block types"), BorderLayout.WEST);
        JPanel typeBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        JButton allT = smallButton("All");
        allT.addActionListener(e -> setAllTypes(true));
        JButton noneT = smallButton("None");
        noneT.addActionListener(e -> setAllTypes(false));
        typeBtns.add(allT);
        typeBtns.add(noneT);
        typeHead.add(typeBtns, BorderLayout.EAST);
        typePanel.add(typeHead, BorderLayout.NORTH);
        typePanel.add(new JScrollPane(typeTable), BorderLayout.CENTER);
        typePanel.setPreferredSize(new Dimension(AppSettings.get().scale(190), 100));

        // Center: tabs
        blockTable = new FillTable(blockModel);
        blockModel.addTableModelListener(e -> {
            // A pin change can clear or raise a conflict on another row.
            pinUsageDirty = true;
            blockTable.repaint();
        });
        configureTable(blockTable);
        BlockCellRenderer blockRenderer = new BlockCellRenderer();
        blockTable.setDefaultRenderer(Object.class, blockRenderer);
        blockTable.setDefaultRenderer(Integer.class, blockRenderer);
        installBlockEditors();

        pinTable = new FillTable(pinModel);
        configureTable(pinTable);
        pinTable.setDefaultRenderer(Object.class, new PinCellRenderer());
        pinTable.setDefaultRenderer(Boolean.class, new PinBoolRenderer());
        int[] pw = {110, 90, 46, 150, 40, 56, 170, 90, 60, 50};
        for (int i = 0; i < pw.length; i++) {
            pinTable.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(pw[i]));
        }

        JPanel pinTab = new JPanel(new BorderLayout(0, 4));
        JPanel pinBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        dirCombo = new JComboBox<>(new String[]{"Inputs and outputs", "Inputs", "Outputs"});
        dirCombo.addActionListener(e -> applyFilters());
        connCombo = new JComboBox<>(new String[]{"Connected and open", "Open only", "Connected only"});
        connCombo.addActionListener(e -> applyFilters());
        pinBar.add(dirCombo);
        pinBar.add(connCombo);
        pinTab.add(pinBar, BorderLayout.NORTH);
        pinTab.add(new JScrollPane(pinTable), BorderLayout.CENTER);

        tabs = new JTabbedPane();
        tabs.addTab("Blocks", new JScrollPane(blockTable));
        tabs.addTab("Pins", pinTab);
        tabs.setSelectedIndex(initialTab == TAB_PINS ? 1 : 0);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, typePanel, tabs);
        split.setDividerLocation(AppSettings.get().scale(190));
        split.setBorder(BorderFactory.createEmptyBorder());
        root.add(split, BorderLayout.CENTER);

        // Bottom
        JPanel bottom = new JPanel(new BorderLayout());
        changesLabel = new JLabel(" ");
        bottom.add(changesLabel, BorderLayout.WEST);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton revertBtn = new JButton("Revert");
        revertBtn.addActionListener(e -> {
            stopEditing();
            loadRows();
            refreshAll();
        });
        JButton applyBtn = new JButton("Apply");
        applyBtn.addActionListener(e -> apply());
        JButton okBtn = new JButton("OK", VectorIcons.greenCheckIcon());
        okBtn.setPreferredSize(new Dimension(AppSettings.get().scale(96), AppSettings.get().scale(28)));
        okBtn.addActionListener(e -> {
            if (apply()) dispose();
        });
        JButton cancelBtn = new JButton("Cancel", VectorIcons.redCrossIcon());
        cancelBtn.setPreferredSize(new Dimension(AppSettings.get().scale(96), AppSettings.get().scale(28)));
        cancelBtn.addActionListener(e -> dispose());
        btns.add(revertBtn);
        btns.add(applyBtn);
        btns.add(okBtn);
        btns.add(cancelBtn);
        bottom.add(btns, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);

        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setContentPane(root);
    }

    private static JButton smallButton(String text) {
        JButton b = new JButton(text);
        b.setMargin(new java.awt.Insets(0, 4, 0, 4));
        b.setFocusable(false);
        return b;
    }

    private void configureTable(FillTable t) {
        t.setRowHeight(AppSettings.get().scale(21));
        t.setShowGrid(true);
        t.setGridColor(AppSettings.get().isDarkMode() ? new Color(0x3A, 0x3F, 0x47) : new Color(0xDC, 0xDC, 0xDC));
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        t.setCellSelectionEnabled(true);
        t.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        t.setAutoCreateRowSorter(true);
        t.setSurrendersFocusOnKeystroke(true);
        t.getTableHeader().setReorderingAllowed(true);
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int menu = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_V, menu), "batchPaste");
        t.getActionMap().put("batchPaste", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                pasteIntoTable(t);
            }
        });
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_C, menu), "batchCopy");
        t.getActionMap().put("batchCopy", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                copySelection(t);
            }
        });
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "batchRevertCells");
        t.getActionMap().put("batchRevertCells", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                revertSelectedCells(t);
            }
        });
        t.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }

            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int r = t.rowAtPoint(e.getPoint());
                int c = t.columnAtPoint(e.getPoint());
                if (r >= 0 && c >= 0 && !t.isCellSelected(r, c)) t.changeSelection(r, c, false, false);
                showTableMenu(t, e.getX(), e.getY());
            }
        });
    }

    private JTable activeTable() {
        return tabs.getSelectedIndex() == 1 ? pinTable : blockTable;
    }

    private void stopEditing() {
        if (blockTable.isEditing()) blockTable.getCellEditor().stopCellEditing();
        if (pinTable.isEditing()) pinTable.getCellEditor().stopCellEditing();
    }

    // =========================================================================
    // Types filter
    // =========================================================================

    private void rebuildTypes() {
        Map<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (BlockRow r : blockRows) {
            if (inScope(r)) counts.merge(r.block.getTypeName(), 1, Integer::sum);
        }
        Map<String, Boolean> keep = new HashMap<>(typeEnabled);
        typeEnabled.clear();
        for (String t : counts.keySet()) typeEnabled.put(t, keep.getOrDefault(t, true));
        typeModel.counts = counts;
        typeModel.fireTableDataChanged();
    }

    private void setAllTypes(boolean on) {
        typeEnabled.replaceAll((k, v) -> on);
        typeModel.fireTableDataChanged();
        refreshAll();
    }

    private final class TypeModel extends AbstractTableModel {
        Map<String, Integer> counts = new TreeMap<>();

        private String typeAt(int r) {
            return new ArrayList<>(counts.keySet()).get(r);
        }

        @Override
        public int getRowCount() {
            return counts.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == 0 ? Boolean.class : c == 2 ? Integer.class : String.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c == 0;
        }

        @Override
        public Object getValueAt(int r, int c) {
            String t = typeAt(r);
            return switch (c) {
                case 0 -> typeEnabled.getOrDefault(t, true);
                case 1 -> t;
                default -> counts.get(t);
            };
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (c != 0) return;
            typeEnabled.put(typeAt(r), Boolean.TRUE.equals(v));
            refreshAll();
        }
    }

    // =========================================================================
    // Block table
    // =========================================================================

    private static final int B_NAME = 0, B_TYPE = 1, B_THREAD = 2, B_ORDER = 3, B_COLOR = 4, B_DESC = 5, B_FIRST_PARAM = 6;

    private final class BlockModel extends AbstractTableModel {
        List<String> paramKeys = new ArrayList<>();

        @Override
        public int getRowCount() {
            return blockRows.size();
        }

        @Override
        public int getColumnCount() {
            return B_FIRST_PARAM + paramKeys.size();
        }

        @Override
        public String getColumnName(int c) {
            return switch (c) {
                case B_NAME -> "Name";
                case B_TYPE -> "Type";
                case B_THREAD -> "Thread";
                case B_ORDER -> "Order";
                case B_COLOR -> "Color";
                case B_DESC -> "Description";
                default -> paramLabel(paramKeys.get(c - B_FIRST_PARAM));
            };
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == B_ORDER ? Integer.class : Object.class;
        }

        String paramKey(int c) {
            return c >= B_FIRST_PARAM ? paramKeys.get(c - B_FIRST_PARAM) : null;
        }

        boolean applicable(int r, int c) {
            String k = paramKey(c);
            return k == null || blockRows.get(r).params.containsKey(k);
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            if (c == B_TYPE) return false;
            String k = paramKey(c);
            if (k == null) return true;
            BlockRow row = blockRows.get(r);
            return row.params.containsKey(k) && specOf(row, k).kind() != ParamKind.LOOKUP_TABLE;
        }

        boolean modified(int r, int c) {
            BlockRow b = blockRows.get(r);
            return switch (c) {
                case B_NAME -> !b.name.equals(b.origName);
                case B_THREAD -> b.thread != b.origThread;
                case B_ORDER -> b.order != b.origOrder;
                case B_COLOR -> b.color != b.origColor;
                case B_DESC -> !b.desc.equals(b.origDesc);
                case B_TYPE -> false;
                default -> !Objects.equals(b.params.get(paramKey(c)), b.origParams.get(paramKey(c)));
            };
        }

        @Override
        public Object getValueAt(int r, int c) {
            BlockRow b = blockRows.get(r);
            return switch (c) {
                case B_NAME -> b.name;
                case B_TYPE -> b.block.getTypeName();
                case B_THREAD -> b.thread;
                case B_ORDER -> b.order;
                case B_COLOR -> b.color;
                case B_DESC -> b.desc;
                default -> b.params.getOrDefault(paramKey(c), "");
            };
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (v == null || !isCellEditable(r, c)) return;
            BlockRow b = blockRows.get(r);
            String s = v.toString().trim();
            switch (c) {
                case B_NAME -> {
                    if (!s.isEmpty()) b.name = s;
                }
                case B_THREAD -> {
                    PlcThread t = v instanceof PlcThread pt ? pt : parseThread(s);
                    if (t != null) b.thread = t;
                    else Toolkit.getDefaultToolkit().beep();
                }
                case B_ORDER -> {
                    try {
                        int o = v instanceof Number n ? n.intValue() : Integer.parseInt(s);
                        if (o >= 0) b.order = o;
                        else Toolkit.getDefaultToolkit().beep();
                    } catch (NumberFormatException ex) {
                        Toolkit.getDefaultToolkit().beep();
                    }
                }
                case B_COLOR -> {
                    HeaderColor hc = v instanceof HeaderColor h ? h : parseColor(s);
                    if (hc != null) b.color = hc;
                    else Toolkit.getDefaultToolkit().beep();
                }
                case B_DESC -> b.desc = v.toString();
                default -> b.params.put(paramKey(c), s);
            }
            fireTableRowsUpdated(r, r);
            updateChangesLabel();
        }
    }

    private static PlcThread parseThread(String s) {
        String t = s.trim();
        if (t.isEmpty()) return null;
        int end = 0;
        while (end < t.length() && Character.isDigit(t.charAt(end))) end++;
        if (end == 0) return null;
        int id = Integer.parseInt(t.substring(0, end));
        for (PlcThread pt : PlcThread.values()) if (pt.getId() == id) return pt;
        return null;
    }

    private static HeaderColor parseColor(String s) {
        for (HeaderColor hc : HeaderColor.values()) {
            if (hc.getLabel().equalsIgnoreCase(s) || hc.name().equalsIgnoreCase(s) || hc.toString().equalsIgnoreCase(s)
                    || hc.getLabel().equalsIgnoreCase("cl" + s)) {
                return hc;
            }
        }
        return null;
    }

    private Map<String, List<BlockParams.PinUse>> pinUsageCache = Map.of();
    private boolean pinUsageDirty = true;

    /** Pin usage over the whole project, with the values edited here and not yet applied. */
    private Map<String, List<BlockParams.PinUse>> pinUsage() {
        if (pinUsageDirty) {
            Map<BlockInstance, Map<String, String>> pending = new java.util.IdentityHashMap<>();
            for (BlockRow r : blockRows) pending.put(r.block, r.params);
            pinUsageCache = BlockParams.pinUsage(project, pending::get);
            pinUsageDirty = false;
        }
        return pinUsageCache;
    }

    private static ParamSpec specOf(BlockRow r, String key) {
        return BlockParams.spec(r.block.getDefinitionId(), key);
    }

    /** Header of a parameter column, from the first block type that has it. */
    private String paramLabel(String key) {
        for (BlockRow r : blockRows) {
            if (r.params.containsKey(key)) return specOf(r, key).label();
        }
        return key;
    }

    private ParamEditors.Context contextFor(BlockRow r) {
        return new ParamEditors.Context(project, r.block, pinUsage(), () -> r.params);
    }

    /** Drop-down editor for list parameters of this row, null to use the column's text editor. */
    private TableCellEditor paramCellEditor(int viewRow, int viewCol) {
        int mc = blockTable.convertColumnIndexToModel(viewCol);
        String key = blockModel.paramKey(mc);
        if (key == null) return null;
        BlockRow r = blockRows.get(blockTable.convertRowIndexToModel(viewRow));
        if (!r.params.containsKey(key)) return null;
        return ParamEditors.cellEditor(specOf(r, key), contextFor(r));
    }

    private void rebuildParamColumns() {
        Set<String> keys = new LinkedHashSet<>();
        for (BlockRow r : blockRows) {
            if (inScope(r) && passesTypes(r)) keys.addAll(r.params.keySet());
        }
        List<String> newKeys = new ArrayList<>(keys);
        if (newKeys.equals(blockModel.paramKeys)) return;
        if (blockTable.isEditing()) blockTable.getCellEditor().cancelCellEditing();
        blockModel.paramKeys = newKeys;
        blockModel.fireTableStructureChanged();
        installBlockEditors();
    }

    private void installBlockEditors() {
        int[] w = {110, 100, 86, 56, 80, 160};
        for (int i = 0; i < w.length && i < blockTable.getColumnCount(); i++) {
            blockTable.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(w[i]));
        }
        blockTable.getColumnModel().getColumn(B_THREAD).setCellEditor(new DefaultCellEditor(new JComboBox<>(PlcThread.values())));
        blockTable.getColumnModel().getColumn(B_COLOR).setCellEditor(new DefaultCellEditor(new JComboBox<>(HeaderColor.values())));
        for (int c = B_FIRST_PARAM; c < blockTable.getColumnCount(); c++) {
            String key = blockModel.paramKey(blockTable.convertColumnIndexToModel(c));
            if (key == null) continue;
            blockTable.getColumnModel().getColumn(c).setPreferredWidth(AppSettings.get().scale(Math.max(80, paramLabel(key).length() * 8)));
            blockTable.getColumnModel().getColumn(c).setCellEditor(new SuggestionEditor(key));
        }
    }

    /** Editable combo listing every value this parameter has anywhere in the project. */
    private final class SuggestionEditor extends DefaultCellEditor {
        private final String key;

        SuggestionEditor(String key) {
            super(new JComboBox<String>());
            this.key = key;
            ((JComboBox<?>) getComponent()).setEditable(true);
            setClickCountToStart(2);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            JComboBox<String> box = (JComboBox<String>) getComponent();
            box.removeAllItems();
            Set<String> values = new TreeSet<>();
            for (Page p : project.getPages()) {
                for (BlockInstance b : p.getAllBlockInstances()) {
                    String v = b.getCustomProperties().get(key);
                    if (v != null && !v.isBlank() && v.length() < 60) values.add(v);
                }
            }
            for (BlockRow r : blockRows) {
                String v = r.params.get(key);
                if (v != null && !v.isBlank() && v.length() < 60) values.add(v);
            }
            for (String v : values) box.addItem(v);
            Component c = super.getTableCellEditorComponent(table, value, isSelected, row, column);
            box.setSelectedItem(value);
            return c;
        }
    }

    private Color modifiedBg() {
        return AppSettings.get().isDarkMode() ? new Color(0x4A, 0x43, 0x20) : new Color(0xFF, 0xF3, 0xB8);
    }

    private Color naBg() {
        return AppSettings.get().isDarkMode() ? new Color(0x26, 0x29, 0x2E) : new Color(0xEE, 0xEE, 0xEE);
    }

    private Color errorBg() {
        return AppSettings.get().isDarkMode() ? new Color(0x5C, 0x24, 0x24) : new Color(0xF8, 0xC8, 0xC8);
    }

    private final class BlockCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            int mr = table.convertRowIndexToModel(row);
            int mc = table.convertColumnIndexToModel(column);
            boolean na = !blockModel.applicable(mr, mc);
            BlockRow br = blockRows.get(mr);
            String pkey = blockModel.paramKey(mc);
            ParamSpec pspec = !na && pkey != null ? specOf(br, pkey) : null;
            Object shown = na ? "" : pspec != null ? ParamEditors.display(pspec, value == null ? "" : value.toString(), br.params) : value;
            super.getTableCellRendererComponent(table, shown, isSelected, hasFocus, row, column);
            boolean mod = !na && blockModel.modified(mr, mc);
            String errText = mc == B_NAME ? nameError(br)
                    : pspec != null && pspec.isEnabledBy(br.params.get(pspec.enabledByKey()))
                    ? BlockParams.validate(pspec, value == null ? "" : value.toString(), br.params) : null;
            boolean conflict = errText == null && pspec != null && pspec.kind().isPin()
                    && BlockParams.isConflict(pinUsage(), br.block, pspec, value == null ? "" : value.toString());
            if (conflict) errText = "Also used by " + BlockParams.usageNote(pinUsage(), br.block, pkey, value.toString());
            boolean err = errText != null;
            setFont(mod ? getFont().deriveFont(Font.BOLD) : getFont().deriveFont(Font.PLAIN));
            setHorizontalAlignment(mc == B_ORDER ? RIGHT : LEFT);
            if (!isSelected) {
                setBackground(err ? errorBg() : mod ? modifiedBg() : na ? naBg() : table.getBackground());
                setForeground(mc == B_TYPE || (mc >= B_FIRST_PARAM && !blockModel.isCellEditable(mr, mc))
                        ? Color.GRAY : table.getForeground());
            }
            setToolTipText(errText);
            if (mc == B_COLOR && value instanceof HeaderColor hc && !na) {
                setIcon(new ColorSwatch(hc.getColor()));
            } else {
                setIcon(null);
            }
            return this;
        }
    }

    private record ColorSwatch(Color color) implements javax.swing.Icon {
        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            g.setColor(color);
            g.fillRect(x, y + 1, 12, 11);
            g.setColor(Color.BLACK);
            g.drawRect(x, y + 1, 12, 11);
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 13;
        }
    }

    private String nameError(BlockRow r) {
        if (r.name.isBlank()) return "Empty name";
        for (BlockRow o : blockRows) {
            if (o != r && o.name.equalsIgnoreCase(r.name)) return "Duplicate name";
        }
        return null;
    }

    // =========================================================================
    // Pin table
    // =========================================================================

    private static final int P_BLOCK = 0, P_TYPE = 1, P_PIN = 2, P_FULL = 3, P_DIR = 4, P_DATA = 5,
            P_CONN = 6, P_CONST = 7, P_NEG = 8, P_SCOPE = 9;

    private final class PinModel extends AbstractTableModel {
        private final String[] cols = {"Block", "Type", "Pin", "Pin Name", "Dir", "Data", "Connection", "Constant", "Negated", "Scope"};

        @Override
        public int getRowCount() {
            return pinRows.size();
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
            return (c == P_NEG || c == P_SCOPE) ? Boolean.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            PinRow p = pinRows.get(r);
            return switch (c) {
                case P_CONST -> p.pin.isInput() && !p.connected();
                case P_NEG -> p.pin.getDataType() == DataType.BOOL;
                case P_SCOPE -> true;
                default -> false;
            };
        }

        boolean modified(int r, int c) {
            PinRow p = pinRows.get(r);
            return switch (c) {
                case P_CONST -> !p.constant.equals(p.origConstant);
                case P_NEG -> p.negated != p.origNegated;
                case P_SCOPE -> p.scope != p.origScope;
                default -> false;
            };
        }

        @Override
        public Object getValueAt(int r, int c) {
            PinRow p = pinRows.get(r);
            return switch (c) {
                case P_BLOCK -> p.owner.name;
                case P_TYPE -> p.owner.block.getTypeName();
                case P_PIN -> p.pin.getShortName();
                case P_FULL -> p.pin.getFullName();
                case P_DIR -> p.pin.isInput() ? "In" : "Out";
                case P_DATA -> p.pin.getDataType().getDisplayName();
                case P_CONN -> p.source;
                case P_CONST -> p.pin.isInput() && !p.connected() ? p.constant : "";
                case P_NEG -> p.negated;
                case P_SCOPE -> p.scope;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (v == null || !isCellEditable(r, c)) return;
            PinRow p = pinRows.get(r);
            switch (c) {
                case P_CONST -> {
                    try {
                        p.constant = p.pin.getDataType().validateAndNormalizeConstant(v.toString());
                    } catch (RuntimeException ex) {
                        Toolkit.getDefaultToolkit().beep();
                    }
                }
                case P_NEG -> p.negated = parseBool(v);
                case P_SCOPE -> p.scope = parseBool(v);
                default -> {
                }
            }
            fireTableRowsUpdated(r, r);
            updateChangesLabel();
        }
    }

    private static boolean parseBool(Object v) {
        if (v instanceof Boolean b) return b;
        String s = v.toString().trim();
        return s.equals("1") || s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes") || s.equalsIgnoreCase("x");
    }

    private final class PinCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            int mr = table.convertRowIndexToModel(row);
            int mc = table.convertColumnIndexToModel(column);
            boolean mod = pinModel.modified(mr, mc);
            setFont(mod ? getFont().deriveFont(Font.BOLD) : getFont().deriveFont(Font.PLAIN));
            setHorizontalAlignment(mc == P_CONST ? RIGHT : LEFT);
            if (!isSelected) {
                PinRow p = pinRows.get(mr);
                boolean na = mc == P_CONST && !(p.pin.isInput() && !p.connected());
                setBackground(mod ? modifiedBg() : na ? naBg() : table.getBackground());
                setForeground(mc == P_DATA ? p.pin.getDataType().getWireColor()
                        : (mc == P_TYPE || mc == P_CONN) ? Color.GRAY : table.getForeground());
            }
            return this;
        }
    }

    private final class PinBoolRenderer implements TableCellRenderer {
        private final javax.swing.JCheckBox box = new javax.swing.JCheckBox();
        private final JLabel empty = new JLabel();

        PinBoolRenderer() {
            box.setHorizontalAlignment(JLabel.CENTER);
            box.setBorderPainted(false);
            box.setOpaque(true);
            empty.setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            int mr = table.convertRowIndexToModel(row);
            int mc = table.convertColumnIndexToModel(column);
            Color bg = isSelected ? table.getSelectionBackground()
                    : pinModel.modified(mr, mc) ? modifiedBg() : table.getBackground();
            if (!pinModel.isCellEditable(mr, mc)) {
                empty.setBackground(isSelected ? table.getSelectionBackground() : naBg());
                return empty;
            }
            box.setSelected(Boolean.TRUE.equals(value));
            box.setBackground(bg);
            return box;
        }
    }

    // =========================================================================
    // Filtering
    // =========================================================================

    private void refreshAll() {
        rebuildParamColumns();
        blockModel.fireTableDataChanged();
        pinModel.fireTableDataChanged();
        applyFilters();
        updateChangesLabel();
    }

    private void applyFilters() {
        String q = filterField == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        String[] terms = q.isEmpty() ? new String[0] : q.split("\\s+");

        if (blockTable.getRowSorter() instanceof TableRowSorter<?> bs) {
            @SuppressWarnings("unchecked")
            TableRowSorter<AbstractTableModel> s = (TableRowSorter<AbstractTableModel>) bs;
            s.setRowFilter(new RowFilter<>() {
                @Override
                public boolean include(Entry<? extends AbstractTableModel, ? extends Integer> e) {
                    BlockRow r = blockRows.get(e.getIdentifier());
                    if (!inScope(r) || !passesTypes(r)) return false;
                    return matchesTerms(e, terms);
                }
            });
        }
        if (pinTable.getRowSorter() instanceof TableRowSorter<?> ps) {
            @SuppressWarnings("unchecked")
            TableRowSorter<AbstractTableModel> s = (TableRowSorter<AbstractTableModel>) ps;
            int dir = dirCombo.getSelectedIndex();
            int conn = connCombo.getSelectedIndex();
            s.setRowFilter(new RowFilter<>() {
                @Override
                public boolean include(Entry<? extends AbstractTableModel, ? extends Integer> e) {
                    PinRow p = pinRows.get(e.getIdentifier());
                    if (!inScope(p.owner) || !passesTypes(p.owner)) return false;
                    if (dir == 1 && !p.pin.isInput()) return false;
                    if (dir == 2 && p.pin.isInput()) return false;
                    if (conn == 1 && p.connected()) return false;
                    if (conn == 2 && !p.connected()) return false;
                    return matchesTerms(e, terms);
                }
            });
        }
    }

    private static boolean matchesTerms(RowFilter.Entry<? extends AbstractTableModel, ? extends Integer> e, String[] terms) {
        if (terms.length == 0) return true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < e.getValueCount(); i++) sb.append(e.getStringValue(i)).append(' ');
        String row = sb.toString().toLowerCase(Locale.ROOT);
        for (String t : terms) {
            if (!row.contains(t)) return false;
        }
        return true;
    }

    private void updateChangesLabel() {
        int b = 0;
        for (BlockRow r : blockRows) if (r.dirty()) b++;
        int p = 0;
        for (PinRow r : pinRows) if (r.dirty()) p++;
        int shownB = blockTable.getRowCount();
        String text = shownB + " of " + blockRows.size() + " blocks";
        if (b + p > 0) text += "    Modified: " + b + " blocks, " + p + " pins";
        changesLabel.setText(text);
    }

    // =========================================================================
    // Table actions: fill, copy, paste, renumber
    // =========================================================================

    /** JTable that writes an edited value into every selected row of the edited column. */
    private final class FillTable extends JTable {
        FillTable(AbstractTableModel m) {
            super(m);
        }

        @Override
        public TableCellEditor getCellEditor(int row, int column) {
            if (getModel() == blockModel) {
                TableCellEditor ed = paramCellEditor(row, column);
                if (ed != null) return ed;
            }
            return super.getCellEditor(row, column);
        }

        /** Typing into a cell replaces its value; double-click or F2 keeps it for editing. */
        @Override
        public boolean editCellAt(int row, int column, java.util.EventObject e) {
            boolean ok = super.editCellAt(row, column, e);
            if (ok && e instanceof KeyEvent) {
                Component c = getEditorComponent();
                if (c instanceof JComboBox<?> box && box.isEditable()) c = box.getEditor().getEditorComponent();
                if (c instanceof javax.swing.text.JTextComponent tc) tc.setText("");
            }
            return ok;
        }

        @Override
        public void editingStopped(ChangeEvent e) {
            TableCellEditor ed = getCellEditor();
            int row = getEditingRow();
            int col = getEditingColumn();
            if (ed == null || row < 0 || col < 0) {
                super.editingStopped(e);
                return;
            }
            Object value = ed.getCellEditorValue();
            int[] rows = getSelectedRows();
            boolean fill = rows.length > 1 && isRowSelected(row);
            int mc = convertColumnIndexToModel(col);
            if (fill && getModel() == blockModel && mc == B_NAME) {
                super.editingStopped(e);
                fillNames(rows, value == null ? "" : value.toString().trim());
                return;
            }
            super.editingStopped(e);
            if (!fill) return;
            for (int vr : rows) {
                if (vr == row) continue;
                int mr = convertRowIndexToModel(vr);
                if (getModel().isCellEditable(mr, mc)) getModel().setValueAt(value, mr, mc);
            }
            repaint();
        }
    }

    /**
     * Renames rows in view order. '#' in the pattern becomes 1, 2, 3...; without '#' the number is appended.
     */
    private void fillNames(int[] viewRows, String pattern) {
        if (pattern.isEmpty()) return;
        String p = pattern.contains("#") ? pattern : pattern + "#";
        int n = 1;
        for (int vr : viewRows) {
            BlockRow r = blockRows.get(blockTable.convertRowIndexToModel(vr));
            r.name = p.replace("#", Integer.toString(n++));
        }
        blockModel.fireTableDataChanged();
        reselect(blockTable, viewRows);
        updateChangesLabel();
    }

    private static void reselect(JTable t, int[] viewRows) {
        t.clearSelection();
        for (int vr : viewRows) {
            if (vr < t.getRowCount()) t.addRowSelectionInterval(vr, vr);
        }
    }

    private void showTableMenu(JTable t, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        int menu = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenuItem copy = new JMenuItem("Copy");
        copy.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, menu));
        copy.addActionListener(e -> copySelection(t));
        m.add(copy);
        JMenuItem paste = new JMenuItem("Paste");
        paste.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, menu));
        paste.addActionListener(e -> pasteIntoTable(t));
        m.add(paste);
        JMenuItem revert = new JMenuItem("Revert Cells");
        revert.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
        revert.addActionListener(e -> revertSelectedCells(t));
        m.add(revert);
        m.addSeparator();

        if (t == blockTable) {
            JMenu thread = new JMenu("Thread");
            for (PlcThread pt : PlcThread.values()) {
                JMenuItem it = new JMenuItem(pt.getDisplayLabel());
                it.addActionListener(e -> setForSelectedRows(t, B_THREAD, pt));
                thread.add(it);
            }
            m.add(thread);
            JMenu color = new JMenu("Color");
            for (HeaderColor hc : HeaderColor.values()) {
                JMenuItem it = new JMenuItem(hc.getLabel(), new ColorSwatch(hc.getColor()));
                it.addActionListener(e -> setForSelectedRows(t, B_COLOR, hc));
                color.add(it);
            }
            m.add(color);
            JMenuItem renumber = new JMenuItem("Renumber Order...");
            renumber.addActionListener(e -> renumberOrder());
            m.add(renumber);
            JMenuItem rename = new JMenuItem("Rename with Pattern...");
            rename.addActionListener(e -> {
                int[] rows = blockTable.getSelectedRows();
                if (rows.length == 0) return;
                String pat = JOptionPane.showInputDialog(this, "Name pattern, # is the running number:",
                        blockRows.get(blockTable.convertRowIndexToModel(rows[0])).block.getTypeName() + "#");
                if (pat != null) fillNames(rows, pat.trim());
            });
            m.add(rename);
        } else {
            JMenuItem scopeOn = new JMenuItem("Add to Scope");
            scopeOn.addActionListener(e -> setForSelectedRows(t, P_SCOPE, Boolean.TRUE));
            m.add(scopeOn);
            JMenuItem scopeOff = new JMenuItem("Remove from Scope");
            scopeOff.addActionListener(e -> setForSelectedRows(t, P_SCOPE, Boolean.FALSE));
            m.add(scopeOff);
            JMenuItem negOn = new JMenuItem("Negate");
            negOn.addActionListener(e -> setForSelectedRows(t, P_NEG, Boolean.TRUE));
            m.add(negOn);
            JMenuItem negOff = new JMenuItem("Remove Negation");
            negOff.addActionListener(e -> setForSelectedRows(t, P_NEG, Boolean.FALSE));
            m.add(negOff);
            JMenuItem constant = new JMenuItem("Set Constant...");
            constant.addActionListener(e -> {
                String v = JOptionPane.showInputDialog(this, "Constant:", "0");
                if (v != null) setForSelectedRows(t, P_CONST, v.trim());
            });
            m.add(constant);
        }
        m.addSeparator();
        JMenuItem sel = new JMenuItem("Select on Canvas");
        sel.addActionListener(e -> selectRowsOnCanvas());
        m.add(sel);
        m.show(t, x, y);
    }

    private void setForSelectedRows(JTable t, int modelCol, Object value) {
        int[] rows = t.getSelectedRows();
        AbstractTableModel m = (AbstractTableModel) t.getModel();
        for (int vr : rows) {
            int mr = t.convertRowIndexToModel(vr);
            if (m.isCellEditable(mr, modelCol)) m.setValueAt(value, mr, modelCol);
        }
        t.repaint();
    }

    private void renumberOrder() {
        int[] rows = blockTable.getSelectedRows();
        if (rows.length == 0) return;
        int firstOrder = blockRows.get(blockTable.convertRowIndexToModel(rows[0])).order;
        JSpinner start = new JSpinner(new SpinnerNumberModel(Math.max(0, firstOrder), 0, 99_999, 1));
        JSpinner step = new JSpinner(new SpinnerNumberModel(10, 1, 1000, 1));
        JComboBox<cz.maramat.model.OrderSequence> seq = new JComboBox<>(cz.maramat.model.OrderSequence.values());
        seq.setSelectedItem(cz.maramat.model.OrderSequence.CURRENT);
        JPanel p = new JPanel(new GridLayout(3, 2, 6, 6));
        p.add(new JLabel("Sequence:"));
        p.add(seq);
        p.add(new JLabel("Start:"));
        p.add(start);
        p.add(new JLabel("Step:"));
        p.add(step);
        int res = JOptionPane.showConfirmDialog(this, p, "Renumber Order", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        int v = (Integer) start.getValue();
        int s = (Integer) step.getValue();
        List<BlockRow> picked = new ArrayList<>();
        for (int vr : rows) picked.add(blockRows.get(blockTable.convertRowIndexToModel(vr)));
        cz.maramat.model.OrderSequence order = (cz.maramat.model.OrderSequence) seq.getSelectedItem();
        if (order != cz.maramat.model.OrderSequence.CURRENT) {
            java.util.Comparator<BlockInstance> c = order.comparator();
            picked.sort((a, b) -> c.compare(a.block, b.block));
        }
        for (BlockRow r : picked) {
            r.order = v;
            v += s;
        }
        blockModel.fireTableDataChanged();
        reselect(blockTable, rows);
        updateChangesLabel();
    }

    private void revertSelectedCells(JTable t) {
        if (t.isEditing()) return;
        for (int vr : t.getSelectedRows()) {
            int mr = t.convertRowIndexToModel(vr);
            for (int vc : t.getSelectedColumns()) {
                int mc = t.convertColumnIndexToModel(vc);
                if (t == blockTable) {
                    BlockRow b = blockRows.get(mr);
                    switch (mc) {
                        case B_NAME -> b.name = b.origName;
                        case B_THREAD -> b.thread = b.origThread;
                        case B_ORDER -> b.order = b.origOrder;
                        case B_COLOR -> b.color = b.origColor;
                        case B_DESC -> b.desc = b.origDesc;
                        case B_TYPE -> {
                        }
                        default -> {
                            String k = blockModel.paramKey(mc);
                            if (b.origParams.containsKey(k)) b.params.put(k, b.origParams.get(k));
                        }
                    }
                } else {
                    PinRow p = pinRows.get(mr);
                    switch (mc) {
                        case P_CONST -> p.constant = p.origConstant;
                        case P_NEG -> p.negated = p.origNegated;
                        case P_SCOPE -> p.scope = p.origScope;
                        default -> {
                        }
                    }
                }
            }
        }
        t.repaint();
        updateChangesLabel();
    }

    private static String cellText(JTable t, int vr, int vc) {
        Object v = t.getValueAt(vr, vc);
        if (v == null) return "";
        if (v instanceof Boolean b) return b ? "1" : "0";
        if (v instanceof PlcThread pt) return Integer.toString(pt.getId());
        if (v instanceof HeaderColor hc) return hc.getLabel();
        return v.toString().replace('\t', ' ').replace('\n', ' ');
    }

    private void copySelection(JTable t) {
        if (t.isEditing()) return;
        int[] rows = t.getSelectedRows();
        int[] cols = t.getSelectedColumns();
        if (rows.length == 0 || cols.length == 0) return;
        StringBuilder sb = new StringBuilder();
        for (int r : rows) {
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) sb.append('\t');
                sb.append(cellText(t, r, cols[i]));
            }
            sb.append('\n');
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sb.toString()), null);
    }

    private void copyWholeTable(JTable t) {
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < t.getColumnCount(); c++) {
            if (c > 0) sb.append('\t');
            sb.append(t.getColumnName(c));
        }
        sb.append('\n');
        for (int r = 0; r < t.getRowCount(); r++) {
            for (int c = 0; c < t.getColumnCount(); c++) {
                if (c > 0) sb.append('\t');
                sb.append(cellText(t, r, c));
            }
            sb.append('\n');
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sb.toString()), null);
    }

    /**
     * Pastes TSV at the top-left selected cell. A single copied value fills the whole selection;
     * a single copied row fills every selected row.
     */
    private void pasteIntoTable(JTable t) {
        if (t.isEditing()) return;
        String data;
        try {
            data = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (Exception ex) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        if (data == null || data.isEmpty()) return;
        List<String[]> grid = new ArrayList<>();
        for (String line : data.split("\\r?\\n", -1)) {
            if (line.isEmpty()) continue;
            grid.add(line.split("\t", -1));
        }
        if (grid.isEmpty()) return;
        int[] rows = t.getSelectedRows();
        int[] cols = t.getSelectedColumns();
        if (rows.length == 0 || cols.length == 0) return;
        AbstractTableModel m = (AbstractTableModel) t.getModel();

        boolean singleValue = grid.size() == 1 && grid.getFirst().length == 1;
        boolean singleRow = grid.size() == 1;
        if (singleValue) {
            for (int vr : rows) for (int vc : cols) pasteCell(t, m, vr, vc, grid.getFirst()[0]);
        } else if (singleRow && rows.length > 1) {
            for (int vr : rows) {
                String[] cells = grid.getFirst();
                for (int i = 0; i < cells.length && cols[0] + i < t.getColumnCount(); i++) {
                    pasteCell(t, m, vr, cols[0] + i, cells[i]);
                }
            }
        } else {
            for (int gi = 0; gi < grid.size() && rows[0] + gi < t.getRowCount(); gi++) {
                String[] cells = grid.get(gi);
                for (int i = 0; i < cells.length && cols[0] + i < t.getColumnCount(); i++) {
                    pasteCell(t, m, rows[0] + gi, cols[0] + i, cells[i]);
                }
            }
        }
        t.repaint();
        updateChangesLabel();
    }

    private static void pasteCell(JTable t, AbstractTableModel m, int vr, int vc, String text) {
        int mr = t.convertRowIndexToModel(vr);
        int mc = t.convertColumnIndexToModel(vc);
        if (m.isCellEditable(mr, mc)) m.setValueAt(text, mr, mc);
    }

    private void selectRowsOnCanvas() {
        stopEditing();
        Set<String> ids = new LinkedHashSet<>();
        JTable t = activeTable();
        int[] rows = t.getSelectedRows();
        if (rows.length == 0) {
            for (int vr = 0; vr < t.getRowCount(); vr++) rows = append(rows, vr);
        }
        for (int vr : rows) {
            int mr = t.convertRowIndexToModel(vr);
            ids.add(t == blockTable ? blockRows.get(mr).block.getId() : pinRows.get(mr).owner.block.getId());
        }
        host.selectOnCanvas(ids);
        selectedIds.clear();
        selectedIds.addAll(ids);
        scopeCombo.setEnabled(true);
    }

    private static int[] append(int[] a, int v) {
        int[] r = java.util.Arrays.copyOf(a, a.length + 1);
        r[a.length] = v;
        return r;
    }

    // =========================================================================
    // Apply
    // =========================================================================

    private boolean apply() {
        stopEditing();
        List<String> errors = new ArrayList<>();
        for (BlockRow r : blockRows) {
            String err = nameError(r);
            if (err != null && r.dirty()) errors.add(r.origName + ": " + err.toLowerCase(Locale.ROOT) + " '" + r.name + "'");
            for (Map.Entry<String, String> e : r.params.entrySet()) {
                if (Objects.equals(e.getValue(), r.origParams.get(e.getKey()))) continue;
                String perr = validateParam(r, e.getKey(), e.getValue());
                if (perr != null) errors.add(r.name + ", " + specOf(r, e.getKey()).label() + ": " + perr);
            }
        }
        if (!errors.isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", errors.subList(0, Math.min(20, errors.size())))
                    + (errors.size() > 20 ? "\n" + (errors.size() - 20) + " more" : ""), "Edit Blocks", JOptionPane.ERROR_MESSAGE);
            return false;
        }

        List<BlockRow> dirtyBlocks = new ArrayList<>();
        for (BlockRow r : blockRows) if (r.dirty()) dirtyBlocks.add(r);
        List<PinRow> dirtyPins = new ArrayList<>();
        List<PinRow> scopeChanges = new ArrayList<>();
        for (PinRow p : pinRows) {
            if (!p.constant.equals(p.origConstant) || p.negated != p.origNegated) dirtyPins.add(p);
            if (p.scope != p.origScope) scopeChanges.add(p);
        }

        Map<String, String> renames = new LinkedHashMap<>();
        if (!dirtyBlocks.isEmpty() || !dirtyPins.isEmpty()) {
            int count = dirtyBlocks.size() + (int) dirtyPins.stream().map(p -> p.owner).filter(o -> !dirtyBlocks.contains(o)).distinct().count();
            host.applyEdit("Edit " + count + (count == 1 ? " Block" : " Blocks"), () -> {
                for (BlockRow r : dirtyBlocks) {
                    applyParams(r);
                    BlockInstance b = r.block;
                    if (!b.getName().equals(r.name)) renames.put(b.getName(), r.name);
                    b.setName(r.name);
                    b.setThreadId(r.thread.getId());
                    b.setOrder(r.order);
                    b.setHeaderColor(r.color);
                    b.setDescription(r.desc);
                    page.updateWiresForBlock(b);
                }
                for (PinRow p : dirtyPins) {
                    BlockInstance b = p.owner.block;
                    boolean stillThere = p.pin.isInput() ? b.getInputs().contains(p.pin) : b.getOutputs().contains(p.pin);
                    if (!stillThere) continue;
                    if (p.negated != p.origNegated) p.pin.setNegated(p.negated);
                    if (!p.constant.equals(p.origConstant) && p.pin.isInput()) p.pin.setConstantValue(p.constant);
                }
            });
            renames.forEach(host::onBlockRenamed);
        }
        for (PinRow p : scopeChanges) {
            String oldRef = p.owner.origName + "." + p.pin.getShortName();
            String ref = renames.containsKey(p.owner.origName) ? p.owner.name + "." + p.pin.getShortName() : oldRef;
            host.setOnScope(ref, p.scope);
        }

        int keepTab = tabs.getSelectedIndex();
        loadRows();
        rebuildTypes();
        refreshAll();
        tabs.setSelectedIndex(keepTab);
        return true;
    }

    private static String validateParam(BlockRow r, String key, String value) {
        return BlockParams.validate(specOf(r, key), value, r.params);
    }

    /** Writes changed parameters and rebuilds pins where a structural one changed. */
    private void applyParams(BlockRow r) {
        Map<String, String> changed = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : r.params.entrySet()) {
            String v = e.getValue().trim();
            if (!Objects.equals(v, r.origParams.get(e.getKey()))) changed.put(e.getKey(), v);
        }
        BlockParams.applyChanges(page, r.block, changed);
    }

}
