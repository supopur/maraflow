package cz.maramat.ui.dialogs;

import cz.maramat.model.DataType;
import cz.maramat.model.Project;
import cz.maramat.model.xref.CrossReference;
import cz.maramat.model.xref.CrossReference.Symbol;
import cz.maramat.model.xref.CrossReference.SymbolKind;
import cz.maramat.model.xref.CrossReference.Use;
import cz.maramat.model.xref.ProjectText.Access;
import cz.maramat.settings.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The project's symbolic tags: type, description and where each is used. Renaming updates every use. */
public class TagManagerDialog extends JDialog {

    private final ProjectHost host;
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final JTextField filter = new JTextField(18);
    private final JLabel summary = new JLabel(" ");
    private Map<String, List<Use>> usesByTag = Map.of();

    public TagManagerDialog(Window owner, ProjectHost host) {
        super(owner, "Tags", ModalityType.MODELESS);
        this.host = host;
        setDefaultCloseOperation(HIDE_ON_CLOSE);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        filter.putClientProperty("JTextField.placeholderText", "Filter");
        filter.putClientProperty("JTextField.showClearButton", true);
        top.add(filter);
        JButton add = new JButton("Add");
        JButton delete = new JButton("Delete");
        JButton usages = new JButton("Find Usages");
        top.add(add);
        top.add(delete);
        top.add(usages);

        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setRowHeight(AppSettings.get().scale(22));
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowSorter(new TableRowSorter<>(model));
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int[] w = {170, 70, 320, 50, 50};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(w[i]));
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(new JComboBox<>(DataType.values())));
        table.setDefaultRenderer(Object.class, new Renderer());
        table.setDefaultRenderer(Integer.class, new Renderer());

        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Separator.foreground")));
        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(4, 10, 6, 10));
        south.add(summary, BorderLayout.CENTER);

        JPanel root = new JPanel(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        root.add(sp, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);

        add.addActionListener(e -> addTag());
        delete.addActionListener(e -> deleteSelected());
        usages.addActionListener(e -> {
            String t = selectedTag();
            if (t != null) host.showUsages(new Symbol(SymbolKind.TAG, t));
        });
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
        getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "del");
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "del");
        table.getActionMap().put("del", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!table.isEditing()) deleteSelected();
            }
        });

        setSize(AppSettings.get().scale(760), AppSettings.get().scale(460));
        setLocationRelativeTo(owner);
    }

    public void open() {
        setVisible(true);
        toFront();
        reload();
    }

    public void reload() {
        if (table.isEditing()) table.getCellEditor().cancelCellEditing();
        Project p = host.project();
        Map<String, List<Use>> m = new HashMap<>();
        for (Map.Entry<Symbol, List<Use>> e : CrossReference.build(p).entrySet()) {
            if (e.getKey().kind() == SymbolKind.TAG) m.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getValue());
        }
        usesByTag = m;
        model.rows = new ArrayList<>(p.getSymbolicTags().keySet());
        model.fireTableDataChanged();
        long unused = model.rows.stream().filter(t -> count(t, true) + count(t, false) == 0).count();
        summary.setText(model.rows.size() + (model.rows.size() == 1 ? " tag" : " tags") + (unused > 0 ? ", " + unused + " unused" : ""));
    }

    @SuppressWarnings("unchecked")
    private void applyFilter() {
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        ((TableRowSorter<Model>) table.getRowSorter()).setRowFilter(q.isEmpty() ? null : new javax.swing.RowFilter<>() {
            @Override
            public boolean include(Entry<? extends Model, ? extends Integer> e) {
                String t = model.rows.get(e.getIdentifier());
                String d = host.project().getSymbolicTagDescriptions().getOrDefault(t, "");
                return t.toLowerCase(Locale.ROOT).contains(q) || d.toLowerCase(Locale.ROOT).contains(q);
            }
        });
    }

    private int count(String tag, boolean reads) {
        List<Use> u = usesByTag.getOrDefault(tag.toLowerCase(Locale.ROOT), List.of());
        return (int) u.stream().filter(x -> reads
                ? x.access() == Access.READ || x.access() == Access.MONITOR
                : x.access() == Access.WRITE || x.access() == Access.EXTERNAL).count();
    }

    private String selectedTag() {
        int r = table.getSelectedRow();
        return r < 0 ? null : model.rows.get(table.convertRowIndexToModel(r));
    }

    private void addTag() {
        Project p = host.project();
        int i = 1;
        while (p.getSymbolicTags().containsKey("Tag" + i)) i++;
        String name = "Tag" + i;
        host.edit("Add Tag " + name, () -> {
            p.putSymbolicTag(name, DataType.BOOL, "");
            return Set.of(-1);
        });
        reload();
        int idx = model.rows.indexOf(name);
        if (idx >= 0) {
            int v = table.convertRowIndexToView(idx);
            if (v >= 0) {
                table.setRowSelectionInterval(v, v);
                table.scrollRectToVisible(table.getCellRect(v, 0, true));
                table.editCellAt(v, 0);
                Component ed = table.getEditorComponent();
                if (ed != null) {
                    ed.requestFocusInWindow();
                    if (ed instanceof JTextField tf) tf.selectAll();
                }
            }
        }
    }

    private void deleteSelected() {
        int[] rows = table.getSelectedRows();
        if (rows.length == 0) return;
        List<String> tags = new ArrayList<>();
        for (int r : rows) tags.add(model.rows.get(table.convertRowIndexToModel(r)));
        int used = 0;
        for (String t : tags) used += count(t, true) + count(t, false);
        if (used > 0) {
            int ok = JOptionPane.showConfirmDialog(this,
                    (tags.size() == 1 ? tags.getFirst() + " is" : "These tags are") + " used in " + used
                            + (used == 1 ? " place" : " places") + ". Those operands stay but no longer name a tag.",
                    "Delete Tags", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) return;
        }
        Project p = host.project();
        host.edit(tags.size() == 1 ? "Delete Tag " + tags.getFirst() : "Delete " + tags.size() + " Tags", () -> {
            for (String t : tags) {
                p.getSymbolicTags().remove(t);
                p.getSymbolicTagDescriptions().remove(t);
            }
            return Set.of(-1);
        });
        reload();
    }

    private void rename(String old, String name) {
        if (name.equals(old)) return;
        if (!CrossReference.isValidName(name)) {
            JOptionPane.showMessageDialog(this, "A name starts with a letter or underscore and holds letters, digits and underscores.",
                    "Rename Tag", JOptionPane.WARNING_MESSAGE);
            return;
        }
        boolean clash = host.project().getSymbolicTags().keySet().stream()
                .anyMatch(t -> !t.equals(old) && t.equalsIgnoreCase(name));
        if (clash) {
            JOptionPane.showMessageDialog(this, "A tag named " + name + " already exists.", "Rename Tag", JOptionPane.WARNING_MESSAGE);
            return;
        }
        host.edit("Rename Tag " + old + " to " + name,
                () -> CrossReference.rename(host.project(), new Symbol(SymbolKind.TAG, old), name));
        reload();
    }

    private final class Model extends AbstractTableModel {
        List<String> rows = List.of();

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
                case 1 -> "Type";
                case 2 -> "Description";
                case 3 -> "Reads";
                default -> "Writes";
            };
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c >= 3 ? Integer.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c <= 2;
        }

        @Override
        public Object getValueAt(int r, int c) {
            String t = rows.get(r);
            Project p = host.project();
            return switch (c) {
                case 0 -> t;
                case 1 -> p.getSymbolicTags().get(t);
                case 2 -> p.getSymbolicTagDescriptions().getOrDefault(t, "");
                case 3 -> count(t, true);
                default -> count(t, false);
            };
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            String t = rows.get(r);
            Project p = host.project();
            switch (c) {
                case 0 -> javax.swing.SwingUtilities.invokeLater(() -> rename(t, String.valueOf(v).trim()));
                case 1 -> {
                    if (v instanceof DataType dt && dt != p.getSymbolicTags().get(t)) {
                        host.edit("Change Type of " + t, () -> {
                            p.getSymbolicTags().put(t, dt);
                            return Set.of(-1);
                        });
                    }
                }
                default -> {
                    String d = v == null ? "" : v.toString();
                    if (!d.equals(p.getSymbolicTagDescriptions().getOrDefault(t, ""))) {
                        host.edit("Describe " + t, () -> {
                            p.getSymbolicTagDescriptions().put(t, d);
                            return Set.of(-1);
                        });
                    }
                }
            }
        }
    }

    private final class Renderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, focus, r, c);
            String tag = model.rows.get(t.convertRowIndexToModel(r));
            boolean unused = count(tag, true) + count(tag, false) == 0;
            if (!sel) l.setForeground(unused && c == 0 ? UIManager.getColor("Label.disabledForeground") : t.getForeground());
            l.setHorizontalAlignment(c >= 3 ? RIGHT : LEFT);
            l.setToolTipText(unused && c == 0 ? "Not used anywhere" : null);
            return l;
        }
    }
}
