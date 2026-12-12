package cz.maramat.ui.panels;

import cz.maramat.compiler.Problem;
import cz.maramat.compiler.Problem.Severity;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Live list of what {@link cz.maramat.compiler.ProjectChecker} found; double-click jumps there. */
public class ProblemsPanel extends JPanel {

    private final Consumer<Problem.Location> navigator;
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final Map<Severity, JToggleButton> filters = new EnumMap<>(Severity.class);
    private final JTextField search = new JTextField(16);
    private List<Problem> all = List.of();
    private Runnable onCountsChanged = () -> {
    };

    public ProblemsPanel(Consumer<Problem.Location> navigator) {
        super(new BorderLayout());
        this.navigator = navigator;

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        for (Severity s : Severity.values()) {
            JToggleButton t = new JToggleButton(s.toString(), VectorIcons.severityIcon(s), true);
            t.putClientProperty("JButton.buttonType", "toolBarButton");
            t.setFocusable(false);
            t.addActionListener(e -> refilter());
            filters.put(s, t);
            bar.add(t);
        }
        search.putClientProperty("JTextField.placeholderText", "Filter");
        search.putClientProperty("JTextField.showClearButton", true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refilter();
            }
        });
        bar.add(search);
        add(bar, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setRowHeight(AppSettings.get().scale(20));
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setMaxWidth(AppSettings.get().scale(26));
        table.getColumnModel().getColumn(0).setMinWidth(AppSettings.get().scale(26));
        table.getColumnModel().getColumn(1).setPreferredWidth(AppSettings.get().scale(520));
        table.getColumnModel().getColumn(2).setPreferredWidth(AppSettings.get().scale(90));
        table.getColumnModel().getColumn(3).setPreferredWidth(AppSettings.get().scale(200));
        table.setDefaultRenderer(Object.class, new Renderer());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1) goToSelected(0);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "goto");
        table.getActionMap().put("goto", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                goToSelected(0);
            }
        });
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createEmptyBorder());
        add(sp, BorderLayout.CENTER);
    }

    public void setOnCountsChanged(Runnable r) {
        onCountsChanged = r == null ? () -> {
        } : r;
    }

    /** Replaces the list; keeps the view as is when nothing changed. */
    public void setProblems(List<Problem> problems) {
        if (problems.equals(all)) return;
        all = List.copyOf(problems);
        for (Severity s : Severity.values()) {
            long n = all.stream().filter(p -> p.severity() == s).count();
            filters.get(s).setText(n + " " + plural(s, n));
        }
        refilter();
        onCountsChanged.run();
    }

    public List<Problem> problems() {
        return all;
    }

    public long count(Severity s) {
        return all.stream().filter(p -> p.severity() == s).count();
    }

    private static String plural(Severity s, long n) {
        String base = switch (s) {
            case ERROR -> "Error";
            case WARNING -> "Warning";
            case INFO -> "Message";
        };
        return n == 1 ? base : base + "s";
    }

    private void refilter() {
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        List<Problem> shown = new ArrayList<>();
        for (Problem p : all) {
            if (!filters.get(p.severity()).isSelected()) continue;
            if (!q.isEmpty()) {
                String hay = (p.message() + " " + p.category() + " "
                        + p.locations().stream().map(Problem.Location::label).reduce("", String::concat)).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            shown.add(p);
        }
        model.rows = shown;
        model.fireTableDataChanged();
    }

    private void goToSelected(int locIndex) {
        int r = table.getSelectedRow();
        if (r < 0) return;
        Problem p = model.rows.get(r);
        if (locIndex < p.locations().size()) navigator.accept(p.locations().get(locIndex));
    }

    private void popup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        int r = table.rowAtPoint(e.getPoint());
        if (r < 0) return;
        if (!table.isRowSelected(r)) table.setRowSelectionInterval(r, r);
        Problem p = model.rows.get(r);
        JPopupMenu m = new JPopupMenu();
        for (int i = 0; i < p.locations().size(); i++) {
            int idx = i;
            JMenuItem it = new JMenuItem("Go to " + p.locations().get(i).label());
            it.addActionListener(ev -> goToSelected(idx));
            m.add(it);
        }
        m.addSeparator();
        JMenuItem copy = new JMenuItem("Copy");
        copy.addActionListener(ev -> {
            StringBuilder sb = new StringBuilder();
            for (int vr : table.getSelectedRows()) {
                Problem q = model.rows.get(vr);
                sb.append(q.severity()).append('\t').append(q.message()).append('\t').append(q.category()).append('\t')
                        .append(q.first() == null ? "" : q.first().label()).append('\n');
            }
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sb.toString()), null);
        });
        m.add(copy);
        m.show(table, e.getX(), e.getY());
    }

    private static final class Model extends AbstractTableModel {
        List<Problem> rows = List.of();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int c) {
            return switch (c) {
                case 1 -> "Description";
                case 2 -> "Category";
                case 3 -> "Location";
                default -> "";
            };
        }

        @Override
        public Object getValueAt(int r, int c) {
            Problem p = rows.get(r);
            return switch (c) {
                case 0 -> p.severity();
                case 1 -> p.message();
                case 2 -> p.category();
                default -> {
                    Problem.Location f = p.first();
                    String s = f == null ? "" : f.label();
                    yield p.locations().size() > 1 ? s + "  +" + (p.locations().size() - 1) : s;
                }
            };
        }
    }

    private static final class Renderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, c == 0 ? "" : v, sel, false, r, c);
            l.setIcon(c == 0 && v instanceof Severity s ? icon(s) : null);
            l.setHorizontalAlignment(c == 0 ? CENTER : LEFT);
            l.setToolTipText(c == 1 ? String.valueOf(v) : null);
            return l;
        }

        private static final Map<Severity, Icon> ICONS = new EnumMap<>(Severity.class);

        private static Icon icon(Severity s) {
            return ICONS.computeIfAbsent(s, VectorIcons::severityIcon);
        }
    }
}
