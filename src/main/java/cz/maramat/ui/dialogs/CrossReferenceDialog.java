package cz.maramat.ui.dialogs;

import cz.maramat.model.xref.CrossReference;
import cz.maramat.model.xref.CrossReference.Symbol;
import cz.maramat.model.xref.CrossReference.SymbolKind;
import cz.maramat.model.xref.CrossReference.Use;
import cz.maramat.model.xref.ProjectText.Access;
import cz.maramat.settings.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Every symbol of the project with its reads, writes and declarations. */
public class CrossReferenceDialog extends JDialog {

    private final ProjectHost host;
    private final JTextField filter = new JTextField(18);
    private final JComboBox<Object> kindBox = new JComboBox<>();
    private final SymbolModel symbols = new SymbolModel();
    private final JTable symbolTable = new JTable(symbols);
    private final UseModel uses = new UseModel();
    private final JTable useTable = new JTable(uses);
    private final JButton renameBtn = new JButton("Rename...");
    private final JLabel summary = new JLabel(" ");
    private Map<Symbol, List<Use>> data = Map.of();

    public CrossReferenceDialog(Window owner, ProjectHost host) {
        super(owner, "Cross Reference", ModalityType.MODELESS);
        this.host = host;
        setDefaultCloseOperation(HIDE_ON_CLOSE);

        kindBox.addItem("All Kinds");
        for (SymbolKind k : SymbolKind.values()) kindBox.addItem(k);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        filter.putClientProperty("JTextField.placeholderText", "Filter");
        filter.putClientProperty("JTextField.showClearButton", true);
        top.add(filter);
        top.add(kindBox);
        JButton refresh = new JButton("Refresh");
        refresh.addActionListener(e -> reload());
        top.add(refresh);
        top.add(renameBtn);

        setupTable(symbolTable, new int[]{170, 90, 50, 50, 50});
        symbolTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TableRowSorter<SymbolModel> sorter = new TableRowSorter<>(symbols);
        symbolTable.setRowSorter(sorter);
        symbolTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showUses();
        });
        setupTable(useTable, new int[]{95, 190, 140, 40, 320});
        useTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) goToUse();
            }
        });
        useTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "goto");
        useTable.getActionMap().put("goto", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                goToUse();
            }
        });

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, scroll(symbolTable), scroll(useTable));
        split.setResizeWeight(0.35);
        split.setBorder(BorderFactory.createEmptyBorder());

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(4, 10, 6, 10));
        south.add(summary, BorderLayout.CENTER);

        JPanel root = new JPanel(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);

        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilter();
            }
        });
        kindBox.addActionListener(e -> applyFilter());
        renameBtn.addActionListener(e -> renameSelected());
        getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setSize(AppSettings.get().scale(1000), AppSettings.get().scale(520));
        setLocationRelativeTo(owner);
    }

    private static JScrollPane scroll(JTable t) {
        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Separator.foreground")));
        return sp;
    }

    private static void setupTable(JTable t, int[] widths) {
        t.setFillsViewportHeight(true);
        t.setShowGrid(false);
        t.setRowHeight(AppSettings.get().scale(20));
        t.getTableHeader().setReorderingAllowed(false);
        for (int i = 0; i < widths.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(widths[i]));
        DefaultTableCellRenderer r = new DefaultTableCellRenderer();
        t.setDefaultRenderer(Object.class, r);
    }

    /** Opens the window, optionally on one symbol. */
    public void open(Symbol select) {
        setVisible(true);
        toFront();
        reload();
        if (select != null) {
            filter.setText("");
            kindBox.setSelectedIndex(0);
            for (int i = 0; i < symbols.rows.size(); i++) {
                Symbol s = symbols.rows.get(i);
                if (s.kind() == select.kind() && s.name().equalsIgnoreCase(select.name())) {
                    int v = symbolTable.convertRowIndexToView(i);
                    if (v >= 0) {
                        symbolTable.setRowSelectionInterval(v, v);
                        symbolTable.scrollRectToVisible(symbolTable.getCellRect(v, 0, true));
                    }
                    return;
                }
            }
        }
    }

    public void reload() {
        Symbol keep = selectedSymbol();
        data = CrossReference.build(host.project());
        List<Symbol> rows = new ArrayList<>(data.keySet());
        rows.sort(Comparator.comparing((Symbol s) -> s.kind().ordinal()).thenComparing(s -> s.name().toLowerCase(Locale.ROOT)));
        symbols.rows = rows;
        symbols.fireTableDataChanged();
        applyFilter();
        if (keep != null) {
            int i = rows.indexOf(keep);
            if (i >= 0) {
                int v = symbolTable.convertRowIndexToView(i);
                if (v >= 0) symbolTable.setRowSelectionInterval(v, v);
            }
        }
        summary.setText(rows.size() + " symbols");
    }

    @SuppressWarnings("unchecked")
    private void applyFilter() {
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        Object k = kindBox.getSelectedItem();
        ((TableRowSorter<SymbolModel>) symbolTable.getRowSorter()).setRowFilter(new javax.swing.RowFilter<>() {
            @Override
            public boolean include(Entry<? extends SymbolModel, ? extends Integer> e) {
                Symbol s = symbols.rows.get(e.getIdentifier());
                if (k instanceof SymbolKind sk && s.kind() != sk) return false;
                return q.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(q);
            }
        });
    }

    private Symbol selectedSymbol() {
        int r = symbolTable.getSelectedRow();
        return r < 0 ? null : symbols.rows.get(symbolTable.convertRowIndexToModel(r));
    }

    private void showUses() {
        Symbol s = selectedSymbol();
        uses.rows = s == null ? List.of() : data.getOrDefault(s, List.of());
        uses.fireTableDataChanged();
        renameBtn.setEnabled(s != null && CrossReference.canRename(s));
    }

    private void goToUse() {
        int r = useTable.getSelectedRow();
        if (r < 0) return;
        Use u = uses.rows.get(r);
        host.navigate(ProjectHost.locationOf(u.field(), u.line()));
    }

    private void renameSelected() {
        Symbol s = selectedSymbol();
        if (s == null || !CrossReference.canRename(s)) return;
        String name = (String) JOptionPane.showInputDialog(this, "New name for " + s.kind().toString().toLowerCase(Locale.ROOT)
                + " " + s.name() + ":", "Rename", JOptionPane.PLAIN_MESSAGE, null, null, s.name());
        if (name == null || name.trim().equals(s.name())) return;
        name = name.trim();
        if (!CrossReference.isValidName(name)) {
            JOptionPane.showMessageDialog(this, "A name starts with a letter or underscore and holds letters, digits and underscores.",
                    "Rename", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String finalName = name;
        host.edit("Rename " + s.name() + " to " + finalName, () -> CrossReference.rename(host.project(), s, finalName));
        reload();
        open(new Symbol(s.kind(), finalName));
    }

    private final class SymbolModel extends AbstractTableModel {
        List<Symbol> rows = List.of();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 5;
        }

        @Override
        public String getColumnName(int c) {
            return switch (c) {
                case 0 -> "Name";
                case 1 -> "Kind";
                case 2 -> "Reads";
                case 3 -> "Writes";
                default -> "Uses";
            };
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c >= 2 ? Integer.class : String.class;
        }

        @Override
        public Object getValueAt(int r, int c) {
            Symbol s = rows.get(r);
            List<Use> u = data.getOrDefault(s, List.of());
            return switch (c) {
                case 0 -> s.name();
                case 1 -> s.kind().toString();
                case 2 -> (int) u.stream().filter(x -> x.access() == Access.READ || x.access() == Access.MONITOR).count();
                case 3 -> (int) u.stream().filter(x -> x.access() == Access.WRITE || x.access() == Access.EXTERNAL).count();
                default -> (int) u.stream().filter(x -> x.access() != Access.DECLARE).count();
            };
        }
    }

    private static final class UseModel extends AbstractTableModel {
        List<Use> rows = List.of();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 5;
        }

        @Override
        public String getColumnName(int c) {
            return switch (c) {
                case 0 -> "Access";
                case 1 -> "Location";
                case 2 -> "Field";
                case 3 -> "Line";
                default -> "Context";
            };
        }

        @Override
        public Object getValueAt(int r, int c) {
            Use u = rows.get(r);
            return switch (c) {
                case 0 -> u.access().toString();
                case 1 -> u.field().location();
                case 2 -> u.detail().isEmpty() ? u.field().what() : u.field().what() + "  " + u.detail();
                case 3 -> u.line() > 0 ? Integer.toString(u.line()) : "";
                default -> u.context();
            };
        }
    }
}
