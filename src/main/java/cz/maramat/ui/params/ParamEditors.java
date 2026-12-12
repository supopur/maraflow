package cz.maramat.ui.params;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.Project;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.params.ParamKind;
import cz.maramat.model.params.ParamOption;
import cz.maramat.model.params.ParamSpec;
import cz.maramat.settings.AppSettings;

import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableCellEditor;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Builds the editor for a block parameter from its {@link ParamSpec}. A kind always gets the same
 * control: pins are a fixed list showing the other users of each pin, numbers are spinners with
 * their range and unit, lists are drop-downs, and so on.
 */
public final class ParamEditors {

    private ParamEditors() {}

    public static final String[] DAY_NAMES = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    /**
     * What an editor may look at besides its own value.
     *
     * @param project  for tag names, may be null
     * @param block    the block being edited, may be null in tables
     * @param usage    pins claimed in the project, see {@link BlockParams#pinUsage}
     * @param siblings current values of the block's other parameters
     */
    public record Context(Project project, BlockInstance block, Map<String, List<BlockParams.PinUse>> usage,
                          Supplier<Map<String, String>> siblings) {
        Map<String, String> sib() {
            Map<String, String> m = siblings == null ? null : siblings.get();
            return m == null ? Collections.emptyMap() : m;
        }
    }

    /** Editor for the parameter, or null for kinds a dialog handles itself (lookup tables, hidden values). */
    public static ParamEditor create(ParamSpec spec, String value, Context ctx) {
        return switch (spec.kind()) {
            case HIDDEN, LOOKUP_TABLE -> null;
            case INT -> intEditor(spec, value);
            case BOOL -> boolEditor(spec, value);
            case TIME_OF_DAY -> timeEditor(spec, value);
            case WEEK_DAYS -> maskEditor(spec, value, new String[]{"Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"});
            case DIGIT_MASK -> maskEditor(spec, value, new String[]{"D0", "D1", "D2", "D3"});
            case ENUM_EDITABLE, ONE_WIRE_ROM -> editableComboEditor(spec, value, ctx, spec.options());
            case I2C_ADDRESS -> spec.options().isEmpty() ? textEditor(spec, value, ctx)
                    : editableComboEditor(spec, value, ctx, spec.options());
            case TAG -> editableComboEditor(spec, value, ctx, tagOptions(ctx));
            case TEXT, FLOAT, URL, IP_ADDRESS, HEX_BYTE -> textEditor(spec, value, ctx);
            default -> listEditor(spec, value, ctx);
        };
    }

    /** Switches editors on and off by their controlling sibling and refreshes options that depend on one. */
    public static void link(Map<String, ParamEditor> editors) {
        for (ParamEditor e : editors.values()) {
            String sk = e.spec().enabledByKey();
            ParamEditor s = sk == null ? null : editors.get(sk);
            if (s != null) {
                Runnable r = () -> e.setEnabled(e.spec().isEnabledBy(s.value()));
                r.run();
                s.addChangeListener(r);
            }
        }
        ParamEditor channel = editors.get("Channel");
        ParamEditor pwmMode = editors.get("PwmMode");
        if (channel != null && pwmMode != null && channel.spec().kind() == ParamKind.PWM_CHANNEL) {
            pwmMode.addChangeListener(channel::refresh);
        }
        // Pin usage notes depend on the other pins of the same block.
        for (ParamEditor e : editors.values()) {
            if (!e.spec().kind().isPin()) continue;
            for (ParamEditor o : editors.values()) {
                if (o != e && o.spec().kind().isPin()) o.addChangeListener(e::refresh);
            }
        }
    }

    // ------------------------------------------------------------------ kinds

    private static ParamEditor intEditor(ParamSpec spec, String value) {
        long min = Double.isNaN(spec.min()) ? Integer.MIN_VALUE : (long) spec.min();
        long max = Double.isNaN(spec.max()) ? Integer.MAX_VALUE : (long) spec.max();
        long cur = parseLong(value, Math.max(min, Math.min(max, 0)));
        cur = Math.clamp(cur, min, max);
        JSpinner sp = new JSpinner(new SpinnerNumberModel(Long.valueOf(cur), Long.valueOf(min), Long.valueOf(max), Long.valueOf(1)));
        JSpinner.NumberEditor ne = new JSpinner.NumberEditor(sp, "#");
        sp.setEditor(ne);
        ne.getTextField().setColumns(8);
        ParamEditor ed = new ParamEditor(spec, withUnit(sp, spec.unit()), sp, () -> {
            try {
                sp.commitEdit();
            } catch (java.text.ParseException ignored) {
                // keeps the last valid value
            }
            return String.valueOf(((Number) sp.getValue()).longValue());
        }, v -> sp.setValue(Math.clamp(parseLong(v, min), min, max)));
        sp.addChangeListener(e -> ed.fireChanged());
        String tip = rangeText(spec);
        if (!tip.isEmpty()) {
            sp.setToolTipText(tip);
            ne.getTextField().setToolTipText(tip);
        }
        return ed;
    }

    private static ParamEditor boolEditor(ParamSpec spec, String value) {
        JCheckBox cb = new JCheckBox();
        cb.setSelected("true".equals(BlockParams.canonical(spec, value, null)));
        ParamEditor ed = new ParamEditor(spec, cb, cb, () -> Boolean.toString(cb.isSelected()),
                v -> cb.setSelected("true".equals(BlockParams.canonical(spec, v, null))));
        cb.addItemListener(e -> ed.fireChanged());
        return ed;
    }

    private static ParamEditor timeEditor(ParamSpec spec, String value) {
        SpinnerDateModel model = new SpinnerDateModel(toDate(value), null, null, Calendar.MINUTE);
        JSpinner sp = new JSpinner(model);
        JSpinner.DateEditor de = new JSpinner.DateEditor(sp, "HH:mm");
        sp.setEditor(de);
        de.getTextField().setColumns(5);
        ParamEditor ed = new ParamEditor(spec, sp, sp, () -> {
            try {
                sp.commitEdit();
            } catch (java.text.ParseException ignored) {
                // keeps the last valid value
            }
            Calendar c = Calendar.getInstance();
            c.setTime((Date) sp.getValue());
            return String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        }, v -> sp.setValue(toDate(v)));
        sp.addChangeListener(e -> ed.fireChanged());
        return ed;
    }

    private static ParamEditor maskEditor(ParamSpec spec, String value, String[] names) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JCheckBox[] boxes = new JCheckBox[names.length];
        String v = value == null ? "" : value.trim();
        for (int i = 0; i < names.length; i++) {
            boxes[i] = new JCheckBox(names[i], i < v.length() && v.charAt(i) == '1');
            boxes[i].setMargin(new java.awt.Insets(0, 0, 0, 2));
            p.add(boxes[i]);
        }
        ParamEditor ed = new ParamEditor(spec, p, p, () -> {
            StringBuilder sb = new StringBuilder(names.length);
            for (JCheckBox b : boxes) sb.append(b.isSelected() ? '1' : '0');
            return sb.toString();
        }, nv -> {
            String s = nv == null ? "" : nv.trim();
            for (int i = 0; i < boxes.length; i++) boxes[i].setSelected(i < s.length() && s.charAt(i) == '1');
        });
        for (JCheckBox b : boxes) b.addItemListener(e -> ed.fireChanged());
        ed.onEnabled = () -> {
            for (JCheckBox b : boxes) b.setEnabled(p.isEnabled());
        };
        return ed;
    }

    private static ParamEditor textEditor(ParamSpec spec, String value, Context ctx) {
        JTextField tf = new JTextField(value == null ? "" : value, spec.kind() == ParamKind.URL ? 22 : 12);
        ParamEditor ed = new ParamEditor(spec, withUnit(tf, spec.unit()), tf, () -> tf.getText().trim(), tf::setText);
        Runnable check = () -> markError(tf, BlockParams.validate(spec, tf.getText(), ctx.sib()), rangeText(spec));
        tf.getDocument().addDocumentListener(onChange(() -> {
            check.run();
            ed.fireChanged();
        }));
        check.run();
        return ed;
    }

    private static ParamEditor editableComboEditor(ParamSpec spec, String value, Context ctx, List<ParamOption> options) {
        JComboBox<Object> box = new JComboBox<>(options.toArray());
        box.setEditable(true);
        String cur = BlockParams.canonical(spec, value, ctx.sib());
        selectEditable(box, options, cur);
        JTextComponent text = (JTextComponent) box.getEditor().getEditorComponent();
        Supplier<String> get = () -> {
            Object item = box.getEditor().getItem();
            if (item instanceof ParamOption o) return o.value();
            String s = item == null ? "" : item.toString().trim();
            for (ParamOption o : options) if (o.label().equals(s)) return o.value();
            return BlockParams.canonical(spec, s, ctx.sib());
        };
        ParamEditor ed = new ParamEditor(spec, withUnit(box, spec.unit()), box, get, v -> selectEditable(box, options, v));
        Runnable check = () -> markError(box, BlockParams.validate(spec, get.get(), ctx.sib()), "");
        box.addActionListener(e -> {
            check.run();
            ed.fireChanged();
        });
        text.getDocument().addDocumentListener(onChange(check));
        check.run();
        return ed;
    }

    private static void selectEditable(JComboBox<Object> box, List<ParamOption> options, String value) {
        for (ParamOption o : options) {
            if (o.value().equals(value)) {
                box.setSelectedItem(o);
                return;
            }
        }
        box.setSelectedItem(value == null ? "" : value);
    }

    private static ParamEditor listEditor(ParamSpec spec, String value, Context ctx) {
        JComboBox<ParamOption> box = new JComboBox<>();
        Runnable[] reload = new Runnable[1];
        reload[0] = () -> {
            ParamOption prev = (ParamOption) box.getSelectedItem();
            String want = prev == null ? BlockParams.canonical(spec, value, ctx.sib()) : prev.value();
            List<ParamOption> opts = BlockParams.options(spec, ctx.sib());
            DefaultComboBoxModel<ParamOption> m = new DefaultComboBoxModel<>(opts.toArray(ParamOption[]::new));
            ParamOption pick = findOption(opts, want);
            if (pick == null && prev != null && spec.kind().isPin()) {
                // Same physical pin in the new list, e.g. PWM4 to SOFTPWM4.
                String phys = BlockParams.physicalPin(want);
                for (ParamOption o : opts) {
                    if (phys != null && phys.equals(BlockParams.physicalPin(o.value()))) {
                        pick = o;
                        break;
                    }
                }
                if (pick == null && !opts.isEmpty()) pick = opts.getFirst();
            }
            if (pick == null && !want.isEmpty()) {
                pick = new ParamOption(want, want);
                m.addElement(pick);
            }
            box.setModel(m);
            if (pick != null) box.setSelectedItem(pick);
            box.repaint();
        };
        reload[0].run();
        if (spec.kind().isPin()) {
            box.setRenderer(new PinRenderer(spec, ctx));
            box.setMaximumRowCount(16);
        }
        ParamEditor ed = new ParamEditor(spec, withUnit(box, spec.unit()), box, () -> {
            ParamOption o = (ParamOption) box.getSelectedItem();
            return o == null ? "" : o.value();
        }, v -> {
            ParamOption o = findOption(BlockParams.options(spec, ctx.sib()), BlockParams.canonical(spec, v, ctx.sib()));
            if (o != null) box.setSelectedItem(o);
        });
        Runnable tip = () -> {
            if (!spec.kind().isPin() || ctx.usage() == null) return;
            ParamOption o = (ParamOption) box.getSelectedItem();
            String users = o == null ? "" : BlockParams.usageNote(ctx.usage(), ctx.block(), spec.key(), o.value());
            box.setToolTipText(users.isEmpty() ? null : "Also used by " + users);
        };
        ed.onRefresh = () -> {
            if (spec.kind() == ParamKind.PWM_CHANNEL) reload[0].run();
            tip.run();
            box.repaint();
        };
        box.addActionListener(e -> {
            tip.run();
            ed.fireChanged();
        });
        tip.run();
        return ed;
    }

    private static ParamOption findOption(List<ParamOption> opts, String value) {
        for (ParamOption o : opts) if (o.value().equals(value)) return o;
        return null;
    }

    private static List<ParamOption> tagOptions(Context ctx) {
        List<String> names = ctx.project() != null ? ctx.project().getAllKnownRegisterAndTagNames()
                : List.of("REG_0", "REG_1", "REG_2", "REG_3");
        return names.stream().map(ParamOption::of).toList();
    }

    // ---------------------------------------------------------------- helpers

    /** Renders a pin option with the blocks already using it; conflicts in red. */
    private static final class PinRenderer extends JPanel implements ListCellRenderer<ParamOption> {
        private final ParamSpec spec;
        private final Context ctx;
        private final JLabel name = new JLabel();
        private final JLabel note = new JLabel();

        PinRenderer(ParamSpec spec, Context ctx) {
            super(new BorderLayout(12, 0));
            this.spec = spec;
            this.ctx = ctx;
            setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
            add(name, BorderLayout.WEST);
            add(note, BorderLayout.EAST);
            note.setFont(note.getFont().deriveFont(note.getFont().getSize2D() - 1f));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends ParamOption> list, ParamOption value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            name.setText(value == null ? "" : value.label());
            String users = value == null || ctx.usage() == null ? ""
                    : BlockParams.usageNote(ctx.usage(), ctx.block(), spec.key(), value.value());
            boolean conflict = value != null && ctx.usage() != null
                    && BlockParams.isConflict(ctx.usage(), ctx.block(), spec, value.value());
            String n = users;
            // The closed combo shows only the name, red on a conflict; the list shows the details.
            note.setText(index < 0 ? "" : n);
            Color bg = isSelected ? list.getSelectionBackground() : list.getBackground();
            Color fg = isSelected ? list.getSelectionForeground() : list.getForeground();
            setBackground(bg);
            setOpaque(true);
            name.setForeground(index < 0 && conflict ? errorFg() : fg);
            note.setForeground(conflict ? errorFg() : isSelected ? fg : Color.GRAY);
            name.setFont(list.getFont());
            setEnabled(list.isEnabled());
            return this;
        }
    }

    static Color errorFg() {
        return AppSettings.get().isDarkMode() ? new Color(0xFF, 0x80, 0x80) : new Color(0xC0, 0x20, 0x20);
    }

    private static void markError(JComponent c, String err, String okTip) {
        c.putClientProperty("JComponent.outline", err == null ? null : "error");
        c.setToolTipText(err != null ? err : (okTip == null || okTip.isEmpty() ? null : okTip));
        c.repaint();
    }

    private static JComponent withUnit(JComponent c, String unit) {
        if (unit == null || unit.isEmpty()) return c;
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(c, BorderLayout.CENTER);
        p.add(new JLabel(unit), BorderLayout.EAST);
        return p;
    }

    /** Range of a numeric spec for a tooltip, empty when unbounded. */
    public static String rangeText(ParamSpec spec) {
        if (!spec.hasRange()) return "";
        boolean intKind = spec.kind() == ParamKind.INT;
        String lo = Double.isNaN(spec.min()) ? "" : intKind ? Long.toString((long) spec.min()) : num(spec.min());
        String hi = Double.isNaN(spec.max()) || spec.max() >= Integer.MAX_VALUE ? "" : intKind ? Long.toString((long) spec.max()) : num(spec.max());
        if (lo.isEmpty() && hi.isEmpty()) return "";
        String u = spec.unit().isEmpty() ? "" : " " + spec.unit();
        if (hi.isEmpty()) return "From " + lo + u;
        if (lo.isEmpty()) return "Up to " + hi + u;
        return lo + " to " + hi + u;
    }

    private static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? Long.toString((long) d) : Double.toString(d);
    }

    private static long parseLong(String s, long dflt) {
        try {
            return Long.parseLong(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            try {
                return Math.round(Double.parseDouble(s == null ? "" : s.trim()));
            } catch (NumberFormatException e2) {
                return dflt;
            }
        }
    }

    private static Date toDate(String hhmm) {
        int m = BlockParams.parseMinutes(hhmm);
        if (m < 0) m = 0;
        return new GregorianCalendar(2000, Calendar.JANUARY, 1, m / 60, m % 60).getTime();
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

    // ------------------------------------------------------------------ tables

    /** Text of a stored value as a table cell shows it. */
    public static String display(ParamSpec spec, String value, Map<String, String> siblings) {
        if (value == null) return "";
        return switch (spec.kind()) {
            case BOOL -> "true".equals(BlockParams.canonical(spec, value, siblings)) ? "Yes" : "No";
            case WEEK_DAYS -> {
                StringBuilder sb = new StringBuilder();
                String v = value.trim();
                for (int i = 0; i < DAY_NAMES.length; i++) {
                    if (i < v.length() && v.charAt(i) == '1') {
                        if (!sb.isEmpty()) sb.append(' ');
                        sb.append(DAY_NAMES[i]);
                    }
                }
                yield sb.isEmpty() ? "None" : sb.toString();
            }
            case INT, FLOAT -> spec.unit().isEmpty() || value.isBlank() ? value : value.trim() + " " + spec.unit();
            default -> spec.kind().isClosedList() || !spec.options().isEmpty()
                    ? BlockParams.labelOf(spec, value, siblings) : value;
        };
    }

    /**
     * Cell editor for list kinds: a drop-down of the options that returns the stored value.
     * Returns null for kinds a free text editor suits better.
     */
    public static TableCellEditor cellEditor(ParamSpec spec, Context ctx) {
        if (!spec.kind().isClosedList()) return null;
        return new ListCellEditor(spec, ctx);
    }

    private static final class ListCellEditor extends AbstractCellEditor implements TableCellEditor {
        private final ParamSpec spec;
        private final Context ctx;
        private final JComboBox<ParamOption> box = new JComboBox<>();

        ListCellEditor(ParamSpec spec, Context ctx) {
            this.spec = spec;
            this.ctx = ctx;
            box.addActionListener(e -> {
                if (box.isPopupVisible() || !box.isShowing()) return;
                fireEditingStopped();
            });
            box.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                }

                @Override
                public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                    javax.swing.SwingUtilities.invokeLater(() -> {
                        if (box.isShowing()) fireEditingStopped();
                    });
                }

                @Override
                public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
                }
            });
            if (spec.kind().isPin()) {
                box.setRenderer(new PinRenderer(spec, ctx));
                box.setMaximumRowCount(16);
            }
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            List<ParamOption> opts = BlockParams.options(spec, ctx.sib());
            DefaultComboBoxModel<ParamOption> m = new DefaultComboBoxModel<>(opts.toArray(ParamOption[]::new));
            String cur = BlockParams.canonical(spec, value == null ? "" : value.toString(), ctx.sib());
            ParamOption pick = findOption(opts, cur);
            if (pick == null && !cur.isEmpty()) {
                pick = new ParamOption(cur, cur);
                m.addElement(pick);
            }
            box.setModel(m);
            if (pick != null) box.setSelectedItem(pick);
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (box.isShowing() && !box.isPopupVisible()) box.showPopup();
            });
            return box;
        }

        /** Double-click or a key starts editing, the same as the text cells. */
        @Override
        public boolean isCellEditable(java.util.EventObject e) {
            return !(e instanceof java.awt.event.MouseEvent me) || me.getClickCount() >= 2;
        }

        @Override
        public Object getCellEditorValue() {
            ParamOption o = (ParamOption) box.getSelectedItem();
            return o == null ? "" : o.value();
        }
    }
}
