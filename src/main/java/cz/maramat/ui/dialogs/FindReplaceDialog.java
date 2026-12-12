package cz.maramat.ui.dialogs;

import cz.maramat.model.xref.ProjectSearch;
import cz.maramat.model.xref.ProjectSearch.Hit;
import cz.maramat.model.xref.ProjectSearch.Query;
import cz.maramat.model.xref.ProjectText;
import cz.maramat.settings.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.PatternSyntaxException;

/** Find and replace across all pages, the tag table, the scope and the Modbus map. */
public class FindReplaceDialog extends JDialog {

    private final ProjectHost host;
    private final JTextField findField = new JTextField(28);
    private final JTextField replaceField = new JTextField(28);
    private final JCheckBox matchCase = new JCheckBox("Match Case");
    private final JCheckBox wholeWord = new JCheckBox("Whole Word");
    private final JCheckBox regex = new JCheckBox("Regex");
    private final JComboBox<String> scope = new JComboBox<>(new String[]{"Whole Project", "Current Page"});
    private final JCheckBox inNames = new JCheckBox("Names", true);
    private final JCheckBox inRefs = new JCheckBox("Operands", true);
    private final JCheckBox inText = new JCheckBox("Comments and Text", true);
    private final JCheckBox inCode = new JCheckBox("ST Code", true);
    private final JLabel status = new JLabel(" ");
    private final JButton replaceBtn = new JButton("Replace");
    private final JButton replaceAllBtn = new JButton("Replace All");
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final Timer debounce = new Timer(220, e -> search());
    private Query lastQuery;
    /** The outcome of the last replace, shown until the search changes. */
    private String replaceNote = "";
    private Query lastQueryForNote;

    public FindReplaceDialog(Window owner, ProjectHost host) {
        super(owner, "Find in Project", ModalityType.MODELESS);
        this.host = host;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        debounce.setRepeats(false);

        JPanel top = new JPanel(new GridBagLayout());
        top.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 4, 2, 4);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        c.gridy = 0;
        top.add(new JLabel("Find:"), c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        top.add(findField, c);
        c.gridx = 2;
        c.fill = GridBagConstraints.NONE;
        c.weightx = 0;
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        opts.add(matchCase);
        opts.add(wholeWord);
        opts.add(regex);
        top.add(opts, c);
        c.gridx = 0;
        c.gridy = 1;
        top.add(new JLabel("Replace:"), c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        top.add(replaceField, c);
        c.gridx = 2;
        c.fill = GridBagConstraints.NONE;
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btns.add(replaceBtn);
        btns.add(replaceAllBtn);
        top.add(btns, c);
        c.gridx = 0;
        c.gridy = 2;
        top.add(new JLabel("In:"), c);
        c.gridx = 1;
        c.gridwidth = 2;
        JPanel where = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        where.add(scope);
        where.add(inNames);
        where.add(inRefs);
        where.add(inText);
        where.add(inCode);
        top.add(where, c);

        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setRowHeight(AppSettings.get().scale(20));
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new Renderer());
        int[] w = {170, 150, 44, 420};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(AppSettings.get().scale(w[i]));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) goToSelected();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "goto");
        table.getActionMap().put("goto", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                goToSelected();
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(4, 10, 6, 10));
        south.add(status, BorderLayout.CENTER);

        JPanel root = new JPanel(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Separator.foreground")));
        root.add(sp, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);

        DocumentListener dl = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                debounce.restart();
            }
        };
        findField.getDocument().addDocumentListener(dl);
        for (JCheckBox b : new JCheckBox[]{matchCase, wholeWord, regex, inNames, inRefs, inText, inCode}) b.addActionListener(e -> search());
        scope.addActionListener(e -> search());
        findField.addActionListener(e -> search());
        replaceBtn.addActionListener(e -> replace(selectedHits(), "Replace"));
        replaceAllBtn.addActionListener(e -> replace(model.rows, "Replace All"));
        getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setSize(AppSettings.get().scale(860), AppSettings.get().scale(460));
        setMinimumSize(new Dimension(AppSettings.get().scale(560), AppSettings.get().scale(280)));
        setLocationRelativeTo(owner);
        updateButtons();
    }

    /** Opens the dialog with the given text, focused on the find or the replace field. */
    public void open(String text, boolean focusReplace) {
        if (text != null && !text.isBlank()) findField.setText(text.trim());
        setVisible(true);
        toFront();
        (focusReplace ? replaceField : findField).requestFocusInWindow();
        findField.selectAll();
        search();
    }

    private Query query() {
        Set<ProjectText.Kind> kinds = EnumSet.noneOf(ProjectText.Kind.class);
        if (inNames.isSelected()) kinds.add(ProjectText.Kind.NAME);
        if (inRefs.isSelected()) kinds.add(ProjectText.Kind.REFERENCE);
        if (inText.isSelected()) kinds.add(ProjectText.Kind.TEXT);
        if (inCode.isSelected()) kinds.add(ProjectText.Kind.CODE);
        int page = scope.getSelectedIndex() == 1 ? host.activePageIndex() : -1;
        return new Query(findField.getText(), matchCase.isSelected(), wholeWord.isSelected(), regex.isSelected(), kinds, page);
    }

    public void search() {
        if (!isVisible()) return;
        Query q = query();
        lastQuery = q;
        findField.putClientProperty("JComponent.outline", null);
        try {
            model.rows = ProjectSearch.find(host.project(), q);
        } catch (PatternSyntaxException ex) {
            model.rows = List.of();
            findField.putClientProperty("JComponent.outline", "error");
            status.setText(ex.getDescription());
            model.fireTableDataChanged();
            updateButtons();
            return;
        }
        model.fireTableDataChanged();
        long places = model.rows.stream().map(h -> h.field().location()).distinct().count();
        long fixed = model.rows.stream().filter(h -> !h.field().editable()).count();
        if (!q.equals(lastQueryForNote)) replaceNote = "";
        lastQueryForNote = q;
        status.setText(q.text().isEmpty() ? " " : replaceNote + model.rows.size() + (model.rows.size() == 1 ? " match in " : " matches in ")
                + places + (places == 1 ? " place" : " places") + (fixed > 0 ? ", " + fixed + " read-only" : ""));
        updateButtons();
    }

    private List<Hit> selectedHits() {
        List<Hit> out = new ArrayList<>();
        for (int r : table.getSelectedRows()) out.add(model.rows.get(table.convertRowIndexToModel(r)));
        return out;
    }

    private void updateButtons() {
        boolean any = model.rows.stream().anyMatch(h -> h.field().editable());
        replaceAllBtn.setEnabled(any);
        replaceBtn.setEnabled(selectedHits().stream().anyMatch(h -> h.field().editable()));
    }

    private void replace(List<Hit> hits, String action) {
        if (hits.isEmpty() || lastQuery == null) return;
        String with = replaceField.getText();
        Query q = lastQuery;
        List<Hit> todo = List.copyOf(hits);
        Set<Integer> changed = host.edit(action + " '" + q.text() + "'", () -> ProjectSearch.replace(todo, q, with));
        int n = (int) todo.stream().filter(h -> h.field().editable()).count();
        replaceNote = changed.isEmpty() ? "Nothing replaced. " : "Replaced " + n + (n == 1 ? " match. " : " matches. ");
        search();
    }

    private void goToSelected() {
        int r = table.getSelectedRow();
        if (r < 0) return;
        Hit h = model.rows.get(table.convertRowIndexToModel(r));
        host.navigate(ProjectHost.locationOf(h.field(), h.line()));
    }

    private static final class Model extends AbstractTableModel {
        List<Hit> rows = List.of();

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
                case 0 -> "Location";
                case 1 -> "Field";
                case 2 -> "Line";
                default -> "Text";
            };
        }

        @Override
        public Object getValueAt(int r, int c) {
            Hit h = rows.get(r);
            return switch (c) {
                case 0 -> h.field().location();
                case 1 -> h.field().what();
                case 2 -> h.line() > 0 ? Integer.toString(h.line()) : "";
                default -> h;
            };
        }
    }

    private static final class Renderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            Hit h = ((Model) t.getModel()).rows.get(t.convertRowIndexToModel(r));
            Object shown = v;
            if (v instanceof Hit hit) shown = highlight(hit, sel);
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, shown, sel, false, r, c);
            if (!sel) l.setForeground(h.field().editable() ? t.getForeground() : UIManager.getColor("Label.disabledForeground"));
            l.setToolTipText(h.field().editable() ? null : "Read-only here");
            return l;
        }

        private static String highlight(Hit h, boolean sel) {
            String line = h.lineText();
            int s = Math.clamp(h.start() - h.lineStart(), 0, line.length());
            int e = Math.clamp(h.end() - h.lineStart(), s, line.length());
            int from = Math.max(0, s - 60);
            String pre = (from > 0 ? "..." : "") + esc(line.substring(from, s));
            Color mark = sel ? new Color(255, 255, 255, 70) : new Color(0xFF, 0xD5, 0x4F, 150);
            String bg = String.format("#%02x%02x%02x", mark.getRed(), mark.getGreen(), mark.getBlue());
            return "<html><nobr>" + pre + "<span style='background:" + bg + "'><b>" + esc(line.substring(s, e)) + "</b></span>"
                    + esc(line.substring(e)) + "</nobr></html>";
        }

        private static String esc(String s) {
            return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\t", "    ");
        }
    }
}
