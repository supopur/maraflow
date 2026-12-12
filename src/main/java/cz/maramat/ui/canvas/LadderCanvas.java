package cz.maramat.ui.canvas;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderEdit;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderOperands;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.PlcThread;
import cz.maramat.model.Project;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.input.CanvasNavigator;
import cz.maramat.ui.input.Keymap;
import cz.maramat.ui.input.Platform;
import cz.maramat.sim.SimulationEngine;
import cz.maramat.ui.AppFonts;
import cz.maramat.ui.render.LdRenderer;
import cz.maramat.ui.render.LdRenderer.Slot;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.JWindow;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Ladder Diagram editor in the style of TIA Portal networks. Elements are inserted at the selected
 * wire spot or after the selected element, from the favorites bar, number keys, the library or by
 * dragging; operands are typed in place with suggestions; branches open around a selection and nest;
 * elements are moved by dragging them to another spot. While a simulation or a PLC watch runs, the
 * network shows power flow and values, and a click on an operand modifies it.
 */
public class LadderCanvas extends JPanel {

    private Project project;
    private int activePageIndex = 0;
    private Page forcedPage = null;
    private final SimulationEngine simEngine;
    private final FbdCanvas.CanvasEditListener editListener;

    private static final double MIN_ZOOM = 0.35;
    private static final double MAX_ZOOM = 3.0;
    private double zoom = Math.clamp(AppSettings.get().getDefaultZoomPercent() / 100.0, MIN_ZOOM, MAX_ZOOM);
    private CanvasNavigator navigator;
    private boolean showExecutionInfo = true;

    private int selectedRung = 0;
    private final List<LadderNode> selected = new ArrayList<>();
    private LadderNode anchor;
    private Slot selectedSlot;
    private Slot dropSlot;
    private LdRenderer.Layout layout = new LdRenderer.Layout();

    private LdRenderer.NodeBox pressNode;
    private Point pressPoint;
    private boolean dragging;
    private long lastPopupTime;

    private JTextField editField;
    private LadderElement editEl;
    private int editPin;
    private LadderRung editRung;
    private boolean editComment;
    private LadderOperands.Need editNeed;
    private boolean editClosing;
    private JWindow suggestWindow;
    private JList<LadderOperands.Suggestion> suggestList;
    private DefaultListModel<LadderOperands.Suggestion> suggestModel;

    private static List<LadderNode> clipboardNodes = List.of();
    private static LadderRung clipboardRung;

    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static boolean isPopupTrigger(MouseEvent e) {
        return Platform.isPopup(e);
    }

    public LadderCanvas(Project project, SimulationEngine simEngine, FbdCanvas.CanvasEditListener editListener) {
        super(null);
        this.project = project;
        this.simEngine = simEngine;
        this.editListener = editListener;
        applyThemeColors();
        setFocusable(true);
        installMouseHandlers();
        installKeys();
        installDropTarget();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        applyThemeColors();
    }

    private void applyThemeColors() {
        setBackground(AppSettings.get().isDarkMode() ? new Color(0x1B, 0x1D, 0x21) : Color.WHITE);
    }

    // =====================================================================
    // Page and selection
    // =====================================================================

    public void setForcedPage(Page page) {
        this.forcedPage = page;
        refreshLayout();
        repaint();
    }

    public Page getActivePage() {
        if (forcedPage != null) return forcedPage;
        if (project == null || project.getPages().isEmpty()) return null;
        int idx = Math.clamp(activePageIndex, 0, project.getPages().size() - 1);
        return project.getPages().get(idx);
    }

    public void setProjectAndPage(Project project, int pageIndex) {
        cancelEdit();
        this.project = project;
        this.activePageIndex = pageIndex;
        Page page = getActivePage();
        if (page != null && page.getLanguage() == IecLanguage.LD && page.getRungs().isEmpty()) {
            page.getRungs().add(new LadderRung(project.getDefaultThreadId(), 10, ""));
        }
        selectedRung = 0;
        clearSelection();
        refreshLayout();
        repaint();
    }

    public int getSelectedRungIndex() {
        Page p = getActivePage();
        if (p == null || p.getRungs().isEmpty()) return -1;
        return Math.clamp(selectedRung, 0, p.getRungs().size() - 1);
    }

    private LadderRung selectedRungOrNull() {
        int i = getSelectedRungIndex();
        return i < 0 ? null : getActivePage().getRungs().get(i);
    }

    private void clearSelection() {
        selected.clear();
        anchor = null;
        selectedSlot = null;
    }

    private Set<LadderNode> selectedSet() {
        Set<LadderNode> s = Collections.newSetFromMap(new IdentityHashMap<>());
        s.addAll(selected);
        return s;
    }

    private void selectOnly(LadderNode n, int rungIndex) {
        clearSelection();
        if (n != null) selected.add(n);
        anchor = n;
        selectedRung = rungIndex;
    }

    public void selectAndCenterRung(int rungIndex) {
        Page p = getActivePage();
        if (p == null || rungIndex < 0 || rungIndex >= p.getRungs().size()) return;
        selectedRung = rungIndex;
        clearSelection();
        refreshLayout();
        for (LdRenderer.NetworkBox nb : layout.networks) {
            if (nb.index() == rungIndex) scrollToLogical(nb.bounds());
        }
        repaint();
    }

    /** Selects the element or box with this id and scrolls to it; falls back to the network. */
    public void revealItem(int rungIndex, String itemId) {
        selectAndCenterRung(rungIndex);
        if (itemId == null) return;
        for (LdRenderer.NodeBox nb : layout.nodes) {
            if (nb.rungIndex() != rungIndex || !(nb.node() instanceof LadderElement el)) continue;
            boolean hit = itemId.equals(el.getId())
                    || (el.getBlockInstance() != null && itemId.equals(el.getBlockInstance().getId()));
            if (hit) {
                selectOnly(el, rungIndex);
                scrollToLogical(nb.bounds());
                repaint();
                return;
            }
        }
    }

    private void scrollToLogical(Rectangle r) {
        Rectangle s = new Rectangle((int) (r.x * zoom), (int) (r.y * zoom) - 30, (int) (r.width * zoom), (int) (r.height * zoom) + 60);
        if (getParent() instanceof JViewport vp) {
            Rectangle view = vp.getViewRect();
            if (!view.contains(s)) {
                vp.setViewPosition(new Point(Math.max(0, Math.min(s.x - 40, view.x)), Math.max(0, s.y)));
            }
        } else {
            scrollRectToVisible(s);
        }
    }

    private boolean isLive() {
        return simEngine.isShowingLiveOutputs();
    }

    private boolean canModify() {
        return simEngine.getState() == SimulationEngine.State.RUNNING
                || simEngine.getState() == SimulationEngine.State.WATCH_MODE;
    }

    // =====================================================================
    // Editing commands
    // =====================================================================

    private void commitEdit(String actionName, Page before) {
        if (simEngine.getState() != SimulationEngine.State.STOPPED && simEngine.getState() != SimulationEngine.State.WATCH_MODE) {
            simEngine.stopSimulation(project);
        }
        Page page = getActivePage();
        if (page == null) return;
        editListener.onAfterPageEdit(actionName, before, page.copy());
        refreshLayout();
        revalidate();
        repaint();
    }

    private LadderRung ensureRung() {
        Page page = getActivePage();
        if (page.getRungs().isEmpty()) {
            page.getRungs().add(new LadderRung(project.getDefaultThreadId(), 10, ""));
            selectedRung = 0;
        }
        return selectedRungOrNull();
    }

    /** Where a new node goes: the selected wire spot, after the selected element, or into the selected network. */
    private Slot insertionSlot(LadderNode node) {
        Page page = getActivePage();
        if (selectedSlot != null && page.getRungs().contains(selectedSlot.rung())) return selectedSlot;
        LadderRung rung = ensureRung();
        if (!selected.isEmpty()) {
            LadderNode last = selected.getLast();
            for (LadderRung r : page.getRungs()) {
                LadderEdit.Where w = LadderEdit.locate(r.getNetwork(), last);
                if (w != null) return new Slot(r, w.series(), w.index() + 1);
            }
        }
        List<LadderNode> root = rung.getNetwork();
        boolean isCoil = node instanceof LadderElement el && el.getKind().isCoil();
        if (!isCoil) {
            for (int i = 0; i < root.size(); i++) {
                if (root.get(i) instanceof LadderElement el && el.getKind().isCoil()) return new Slot(rung, root, i);
            }
        }
        return new Slot(rung, root, root.size());
    }

    private void insertNode(LadderNode node, String action, boolean editOperand) {
        Page page = getActivePage();
        if (page == null) return;
        cancelEdit();
        Page before = page.copy();
        Slot at = insertionSlot(node);
        LadderEdit.insert(at.series(), at.index(), node);
        selectOnly(node, page.getRungs().indexOf(at.rung()));
        commitEdit(action, before);
        if (editOperand && AppSettings.get().isLdEditOperandOnInsert() && node instanceof LadderElement el) {
            int pin = el.getKind().isBox() ? -999 : (el.getKind() == LadderElement.Kind.ANALOG_COIL ? LdRenderer.PIN_SOURCE : LdRenderer.PIN_OPERAND);
            if (pin != -999) startEdit(el, pin);
        }
    }

    public void insertContactOnSelectedRung(LadderElement.Kind kind) {
        insertNode(LadderElement.blank(kind), "Insert " + kind.getDisplayName(), true);
    }

    public void insertCoilOnSelectedRung(LadderElement.Kind kind) {
        insertNode(LadderElement.blank(kind), "Insert " + kind.getDisplayName(), true);
    }

    public void insertBox(LadderBoxes.Type type) {
        if (getActivePage() == null) return;
        insertNode(LadderBoxes.create(type, project), "Insert " + type.title, false);
    }

    /** Inserts what a library entry or favorites button names, such as Ladder.Contact.NO or Ladder.Box.TON. */
    public boolean insertLibraryItem(String id) {
        LadderElement el = libraryElement(id);
        if (el == null) return false;
        insertNode(el, "Insert " + (el.getKind().isBox() ? LadderBoxes.title(el.getBlockInstance()) : el.getKind().getDisplayName()),
                !el.getKind().isBox());
        return true;
    }

    private LadderElement libraryElement(String id) {
        if (id == null) return null;
        LadderBoxes.Type t = LadderBoxes.Type.fromLibraryId(id);
        if (t != null) return LadderBoxes.create(t, project);
        LadderElement.Kind k = switch (id) {
            case "Ladder.Contact.NO" -> LadderElement.Kind.NO_CONTACT;
            case "Ladder.Contact.NC" -> LadderElement.Kind.NC_CONTACT;
            case "Ladder.Contact.POS" -> LadderElement.Kind.POS_EDGE_CONTACT;
            case "Ladder.Contact.NEG" -> LadderElement.Kind.NEG_EDGE_CONTACT;
            case "Ladder.Coil.NORMAL" -> LadderElement.Kind.NORMAL_COIL;
            case "Ladder.Coil.NEGATED" -> LadderElement.Kind.NEGATED_COIL;
            case "Ladder.Coil.SET" -> LadderElement.Kind.SET_COIL;
            case "Ladder.Coil.RESET" -> LadderElement.Kind.RESET_COIL;
            case "Ladder.Coil.POS" -> LadderElement.Kind.POS_EDGE_COIL;
            case "Ladder.Coil.NEG" -> LadderElement.Kind.NEG_EDGE_COIL;
            case "Ladder.Coil.ANALOG" -> LadderElement.Kind.ANALOG_COIL;
            default -> null;
        };
        return k == null ? null : LadderElement.blank(k);
    }

    /** Opens a branch around the selected elements, or around the element before the selected wire spot. */
    public void addParallelBranchOnSelectedRung() {
        Page page = getActivePage();
        if (page == null) return;
        LadderRung rung;
        List<LadderNode> series;
        int from;
        int to;
        Range range = selectionRange();
        if (range != null) {
            rung = range.rung;
            series = range.series;
            from = range.from;
            to = range.to;
        } else if (selectedSlot != null) {
            rung = selectedSlot.rung();
            series = selectedSlot.series();
            int i = selectedSlot.index();
            from = to = Math.max(0, Math.min(i == 0 ? 0 : i - 1, series.size() - 1));
        } else {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        Page before = page.copy();
        List<LadderNode> branch = LadderEdit.openBranch(series, from, to);
        clearSelection();
        selectedRung = page.getRungs().indexOf(rung);
        selectedSlot = new Slot(rung, branch, 0);
        commitEdit("Open Branch", before);
    }

    private record Range(LadderRung rung, List<LadderNode> series, int from, int to) {}

    /** The selection as one contiguous run of a series, or null when it is not one. */
    private Range selectionRange() {
        if (selected.isEmpty()) return null;
        Page page = getActivePage();
        for (LadderRung r : page.getRungs()) {
            LadderEdit.Where first = LadderEdit.locate(r.getNetwork(), selected.getFirst());
            if (first == null) continue;
            int lo = first.index();
            int hi = first.index();
            for (LadderNode n : selected) {
                LadderEdit.Where w = LadderEdit.locate(r.getNetwork(), n);
                if (w == null || w.series() != first.series()) return null;
                lo = Math.min(lo, w.index());
                hi = Math.max(hi, w.index());
            }
            if (hi - lo + 1 != selected.size()) return null;
            return new Range(r, first.series(), lo, hi);
        }
        return null;
    }

    public void addNewRungBelowSelected() {
        insertNetwork(getSelectedRungIndex() + 1);
    }

    private void insertNetwork(int at) {
        Page page = getActivePage();
        if (page == null) return;
        cancelEdit();
        Page before = page.copy();
        int tid = project != null ? project.getDefaultThreadId() : 2;
        LadderRung r = new LadderRung(tid, 10, "");
        int idx = Math.clamp(at, 0, page.getRungs().size());
        page.getRungs().add(idx, r);
        renumberOrders(page);
        clearSelection();
        selectedRung = idx;
        selectedSlot = new Slot(r, r.getNetwork(), 0);
        commitEdit("Insert Network", before);
        refreshLayout();
        for (LdRenderer.NetworkBox nb : layout.networks) if (nb.rung() == r) scrollToLogical(nb.bounds());
    }

    public void deleteSelection() {
        Page page = getActivePage();
        if (page == null || page.getRungs().isEmpty()) return;
        cancelEdit();
        if (!selected.isEmpty()) {
            Page before = page.copy();
            for (LadderNode n : new ArrayList<>(selected)) {
                for (LadderRung r : page.getRungs()) {
                    if (LadderEdit.remove(r.getNetwork(), n)) break;
                }
            }
            clearSelection();
            commitEdit("Delete", before);
            return;
        }
        if (selectedSlot != null) {
            LadderEdit.Where w = LadderEdit.locateSeries(selectedSlot.rung().getNetwork(), selectedSlot.series());
            if (w != null && w.parent() != null && selectedSlot.series().isEmpty()) {
                Page before = page.copy();
                LadderEdit.removeBranch(selectedSlot.rung().getNetwork(), w.parent(), selectedSlot.series());
                selectedSlot = null;
                commitEdit("Delete Branch", before);
            } else {
                Toolkit.getDefaultToolkit().beep();
            }
            return;
        }
        int idx = getSelectedRungIndex();
        if (idx < 0) return;
        Page before = page.copy();
        page.getRungs().remove(idx);
        if (page.getRungs().isEmpty()) page.getRungs().add(new LadderRung(project.getDefaultThreadId(), 10, ""));
        renumberOrders(page);
        selectedRung = Math.min(idx, page.getRungs().size() - 1);
        commitEdit("Delete Network", before);
    }

    public void duplicateSelectedRung() {
        Page page = getActivePage();
        int idx = getSelectedRungIndex();
        if (page == null || idx < 0) return;
        Page before = page.copy();
        LadderRung src = page.getRungs().get(idx);
        LadderRung copy = freshRung(src);
        page.getRungs().add(idx + 1, copy);
        renumberOrders(page);
        clearSelection();
        selectedRung = idx + 1;
        commitEdit("Duplicate Network", before);
    }

    public void moveSelectedRung(int delta) {
        Page page = getActivePage();
        int idx = getSelectedRungIndex();
        if (page == null || idx < 0) return;
        int to = idx + delta;
        if (to < 0 || to >= page.getRungs().size()) return;
        Page before = page.copy();
        LadderRung r = page.getRungs().remove(idx);
        page.getRungs().add(to, r);
        renumberOrders(page);
        selectedRung = to;
        commitEdit("Move Network", before);
    }

    private void renumberOrders(Page page) {
        int order = 10;
        for (LadderRung r : page.getRungs()) {
            r.setOrder(order);
            order += 10;
        }
    }

    // ------------------------------------------------------------------ clipboard

    public void copySelection() {
        if (!selected.isEmpty()) {
            List<LadderNode> copies = new ArrayList<>();
            for (LadderNode n : orderedSelection()) copies.add(n.copy());
            clipboardNodes = copies;
            clipboardRung = null;
        } else {
            LadderRung r = selectedRungOrNull();
            if (r == null) return;
            clipboardRung = r.copy();
            clipboardNodes = List.of();
        }
    }

    public void cutSelection() {
        copySelection();
        deleteSelection();
    }

    public void pasteClipboard() {
        Page page = getActivePage();
        if (page == null) return;
        if (clipboardRung != null && selected.isEmpty() && selectedSlot == null) {
            Page before = page.copy();
            int at = getSelectedRungIndex() + 1;
            page.getRungs().add(at, freshRung(clipboardRung));
            renumberOrders(page);
            selectedRung = at;
            commitEdit("Paste Network", before);
            return;
        }
        if (clipboardNodes.isEmpty()) return;
        Page before = page.copy();
        Slot at = insertionSlot(clipboardNodes.getFirst());
        List<LadderNode> pasted = new ArrayList<>();
        int i = at.index();
        for (LadderNode n : clipboardNodes) {
            LadderNode f = fresh(n);
            LadderEdit.insert(at.series(), i++, f);
            pasted.add(f);
        }
        clearSelection();
        selected.addAll(pasted);
        selectedRung = page.getRungs().indexOf(at.rung());
        commitEdit("Paste", before);
    }

    private List<LadderNode> orderedSelection() {
        Range r = selectionRange();
        if (r != null) return new ArrayList<>(r.series.subList(r.from, r.to + 1));
        return new ArrayList<>(selected);
    }

    private LadderRung freshRung(LadderRung src) {
        LadderRung copy = new LadderRung(src.getThreadId(), src.getOrder(), src.getComment());
        for (LadderNode n : src.getNetwork()) copy.getNetwork().add(fresh(n));
        return copy;
    }

    /** A deep copy with new ids, where every box gets the next free instance name. */
    private LadderNode fresh(LadderNode n) {
        LadderNode c = n.copy();
        renew(c);
        return c;
    }

    private void renew(LadderNode n) {
        if (n instanceof LadderParallel p) {
            p.setId(UUID.randomUUID().toString());
            for (List<LadderNode> b : p.getBranches()) for (LadderNode x : b) renew(x);
        } else if (n instanceof LadderElement el) {
            el.setId(UUID.randomUUID().toString());
            BlockInstance b = el.getBlockInstance();
            if (b != null) {
                b.setId(UUID.randomUUID().toString());
                String def = b.getDefinitionId();
                String prefix = def.contains("Counter") ? "C" : (def.contains("Timer") || def.contains("TONR") ? "T" : "B");
                b.setName(LadderBoxes.nextInstanceName(project, prefix));
                el.setOperand(b.getName());
            }
        }
    }

    // =====================================================================
    // Mouse
    // =====================================================================

    private Point logical(Point screen) {
        return new Point((int) Math.round(screen.x / zoom), (int) Math.round(screen.y / zoom));
    }

    private LdRenderer.OperandBox operandAt(Point p) {
        for (LdRenderer.OperandBox ob : layout.operands) if (ob.bounds().contains(p)) return ob;
        return null;
    }

    private LdRenderer.NodeBox nodeAt(Point p) {
        for (LdRenderer.NodeBox nb : layout.nodes) {
            if (nb.node() instanceof LadderElement && nb.bounds().contains(p)) return nb;
        }
        LdRenderer.NodeBox best = null;
        for (LdRenderer.NodeBox nb : layout.nodes) {
            if (nb.node() instanceof LadderParallel && nb.bounds().contains(p)) {
                if (best == null || best.bounds().contains(nb.bounds())) best = nb;
            }
        }
        return best;
    }

    private LdRenderer.SlotBox slotAt(Point p) {
        for (LdRenderer.SlotBox sb : layout.slots) if (sb.area().contains(p)) return sb;
        return null;
    }

    private LdRenderer.NetworkBox networkAt(Point p) {
        for (LdRenderer.NetworkBox nb : layout.networks) if (nb.bounds().contains(p)) return nb;
        return null;
    }

    private LdRenderer.NodeBox boxOf(LadderElement el) {
        for (LdRenderer.NodeBox nb : layout.nodes) if (nb.node() == el) return nb;
        return null;
    }

    /** The wire spot nearest to a point, skipping spots inside or next to {@code moving}. */
    private Slot nearestSlot(Point p, LadderNode moving) {
        LadderEdit.Where from = null;
        if (moving != null) {
            for (LadderRung r : getActivePage().getRungs()) {
                from = LadderEdit.locate(r.getNetwork(), moving);
                if (from != null) break;
            }
        }
        Slot best = null;
        double bestD = Double.MAX_VALUE;
        for (LdRenderer.SlotBox sb : layout.slots) {
            Slot s = sb.slot();
            if (moving != null && LadderEdit.contains(moving, s.series())) continue;
            if (from != null && from.series() == s.series() && (s.index() == from.index() || s.index() == from.index() + 1)) continue;
            Rectangle a = sb.area();
            double dx = p.x < a.x ? a.x - p.x : (p.x > a.x + a.width ? p.x - a.x - a.width : 0);
            double dy = Math.abs(p.y - sb.y());
            double d = dx + dy * 1.5;
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return bestD < 160 ? best : null;
    }

    private void installMouseHandlers() {
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (navigator.mousePressed(e)) return;
                if (SwingUtilities.isMiddleMouseButton(e)) return;
                if (isPopupTrigger(e)) {
                    lastPopupTime = System.currentTimeMillis();
                    showPopup(e);
                    return;
                }
                Point p = logical(e.getPoint());
                pressNode = null;
                pressPoint = p;
                dragging = false;

                LdRenderer.OperandBox ob = operandAt(p);
                if (ob != null) {
                    if (isLive() && canModify() && ob.pin() != LdRenderer.PIN_NAME) {
                        modifyOperand(ob, e);
                        return;
                    }
                    if (e.getClickCount() >= 2) {
                        startEdit(ob.element(), ob.pin());
                        return;
                    }
                    LdRenderer.NodeBox owner = boxOf(ob.element());
                    if (owner != null) {
                        pressSelect(owner, e);
                        pressNode = owner;
                    }
                    repaint();
                    return;
                }
                LdRenderer.SlotBox sb = slotAt(p);
                if (sb != null) {
                    clearSelection();
                    selectedSlot = sb.slot();
                    selectedRung = sb.rungIndex();
                    repaint();
                    return;
                }
                LdRenderer.NodeBox nb = nodeAt(p);
                if (nb != null) {
                    if (isLive() && canModify() && nb.node() instanceof LadderElement el && el.getKind().isContact()) {
                        toggleOperand(el.getOperand());
                        return;
                    }
                    if (e.getClickCount() >= 2 && nb.node() instanceof LadderElement el) {
                        if (el.getKind().isBox()) startEdit(el, LdRenderer.PIN_NAME);
                        else if (el.getKind() == LadderElement.Kind.ANALOG_COIL) startEdit(el, LdRenderer.PIN_SOURCE);
                        else startEdit(el, LdRenderer.PIN_OPERAND);
                        return;
                    }
                    pressSelect(nb, e);
                    pressNode = nb;
                    repaint();
                    return;
                }
                LdRenderer.NetworkBox net = networkAt(p);
                if (net != null) {
                    clearSelection();
                    selectedRung = net.index();
                    if (e.getClickCount() >= 2 && net.header().contains(p)) startCommentEdit(net);
                    repaint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (navigator.mouseDragged(e)) return;
                if (pressNode == null || pressPoint == null || isLive()) return;
                Point p = logical(e.getPoint());
                if (!dragging && p.distance(pressPoint) < 6) return;
                dragging = true;
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                dropSlot = nearestSlot(p, pressNode.node());
                scrollRectToVisible(new Rectangle(e.getX() - 20, e.getY() - 20, 40, 40));
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (navigator.mouseReleased(e)) return;
                if (dragging && pressNode != null && dropSlot != null) {
                    moveNode(pressNode.node(), dropSlot, Platform.isCopyDrag(e));
                }
                dragging = false;
                pressNode = null;
                dropSlot = null;
                setCursor(Cursor.getDefaultCursor());
                if (isPopupTrigger(e) && System.currentTimeMillis() - lastPopupTime > 250) {
                    lastPopupTime = System.currentTimeMillis();
                    showPopup(e);
                }
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean hand = isLive() && canModify() && operandAt(logical(e.getPoint())) != null;
                setCursor(hand ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }

        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        navigator = CanvasNavigator.install(this, new CanvasNavigator.Zoomable() {
            @Override
            public double getZoom() {
                return zoom;
            }

            @Override
            public void setZoom(double z) {
                applyZoom(z);
            }

            @Override
            public double minZoom() {
                return MIN_ZOOM;
            }

            @Override
            public double maxZoom() {
                return MAX_ZOOM;
            }
        });
    }

    private void pressSelect(LdRenderer.NodeBox nb, MouseEvent e) {
        if (e.isShiftDown() && anchor != null && nb.rungIndex() == selectedRung) {
            LadderEdit.Where a = LadderEdit.locate(nb.rung().getNetwork(), anchor);
            if (a != null && a.series() == nb.series()) {
                selected.clear();
                selectedSlot = null;
                int lo = Math.min(a.index(), nb.index());
                int hi = Math.max(a.index(), nb.index());
                selected.addAll(nb.series().subList(lo, hi + 1));
                return;
            }
        }
        if (Platform.isToggleSelect(e) && nb.rungIndex() == selectedRung) {
            selectedSlot = null;
            if (!selected.remove(nb.node())) {
                selected.add(nb.node());
                anchor = nb.node();
            }
            return;
        }
        if (selected.contains(nb.node()) && selected.size() > 1) return;
        selectOnly(nb.node(), nb.rungIndex());
    }

    private void moveNode(LadderNode node, Slot target, boolean copy) {
        Page page = getActivePage();
        Page before = page.copy();
        if (copy) {
            LadderNode f = fresh(node);
            LadderEdit.insert(target.series(), target.index(), f);
            selectOnly(f, page.getRungs().indexOf(target.rung()));
            commitEdit("Copy", before);
            return;
        }
        LadderRung src = null;
        for (LadderRung r : page.getRungs()) {
            if (LadderEdit.locate(r.getNetwork(), node) != null) src = r;
        }
        if (src == null) return;
        boolean moved;
        if (src == target.rung()) {
            moved = LadderEdit.move(src.getNetwork(), node, target.series(), target.index());
        } else {
            LadderEdit.remove(src.getNetwork(), node);
            LadderEdit.insert(target.series(), target.index(), node);
            moved = true;
        }
        if (!moved) return;
        selectOnly(node, page.getRungs().indexOf(target.rung()));
        commitEdit("Move", before);
    }

    // ------------------------------------------------------------------ online modify

    private void toggleOperand(String op) {
        if (op == null || op.isBlank() || !LadderOperands.isKnown(project, op) || isConstant(op)) return;
        simEngine.toggleBooleanOperand(project, op);
        repaint();
    }

    private static boolean isConstant(String op) {
        String t = op.trim();
        return t.equalsIgnoreCase("TRUE") || t.equalsIgnoreCase("FALSE") || t.matches("[-+]?\\d+(\\.\\d+)?");
    }

    private void modifyOperand(LdRenderer.OperandBox ob, MouseEvent e) {
        String op = operandOf(ob.element(), ob.pin());
        DataType type = typeOf(ob.element(), ob.pin());
        if (op == null || op.isBlank() || isConstant(op)) return;
        if (type == DataType.BOOL) {
            toggleOperand(op);
            return;
        }
        double cur = simEngine.getOperandValue(project, op);
        JPopupMenu pm = new JPopupMenu();
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        row.add(new JLabel(op), BorderLayout.WEST);
        JTextField f = new JTextField(LdRenderer.formatValue(cur, type), 8);
        row.add(f, BorderLayout.CENTER);
        pm.add(row);
        f.addActionListener(ev -> {
            try {
                simEngine.setOperandValue(project, op, Double.parseDouble(f.getText().trim().replace(',', '.')));
                pm.setVisible(false);
                repaint();
            } catch (NumberFormatException ex) {
                Toolkit.getDefaultToolkit().beep();
            }
        });
        pm.show(this, e.getX(), e.getY() + 8);
        SwingUtilities.invokeLater(() -> {
            f.requestFocusInWindow();
            f.selectAll();
        });
    }

    // =====================================================================
    // Inline operand editing
    // =====================================================================

    private String operandOf(LadderElement el, int pin) {
        if (pin == LdRenderer.PIN_OPERAND) return el.getOperand();
        if (pin == LdRenderer.PIN_SOURCE) return el.getSourceOperand();
        if (pin == LdRenderer.PIN_NAME) return el.getBlockInstance() == null ? "" : el.getBlockInstance().getName();
        BlockInstance b = el.getBlockInstance();
        if (b == null) return "";
        if (pin >= LdRenderer.PIN_OUTPUT_BASE) {
            String v = b.getOutputs().get(pin - LdRenderer.PIN_OUTPUT_BASE).getLadderOperand();
            return LadderBoxes.hasOutputTarget(v) ? v.trim() : "";
        }
        String v = b.getInputs().get(pin).getLadderOperand();
        return v == null ? "" : v.trim();
    }

    private DataType typeOf(LadderElement el, int pin) {
        if (pin == LdRenderer.PIN_OPERAND) return el.getKind() == LadderElement.Kind.ANALOG_COIL ? DataType.INT : DataType.BOOL;
        if (pin == LdRenderer.PIN_SOURCE) return DataType.INT;
        BlockInstance b = el.getBlockInstance();
        if (b == null || pin == LdRenderer.PIN_NAME) return DataType.BOOL;
        if (pin >= LdRenderer.PIN_OUTPUT_BASE) return b.getOutputs().get(pin - LdRenderer.PIN_OUTPUT_BASE).getDataType();
        return b.getInputs().get(pin).getDataType();
    }

    private LadderOperands.Need needOf(LadderElement el, int pin) {
        if (pin == LdRenderer.PIN_NAME) return null;
        boolean write = pin >= LdRenderer.PIN_OUTPUT_BASE
                || (pin == LdRenderer.PIN_OPERAND && el.getKind().isCoil());
        return LadderOperands.Need.of(typeOf(el, pin), write);
    }

    private Rectangle operandRect(LadderElement el, int pin) {
        for (LdRenderer.OperandBox ob : layout.operands) {
            if (ob.element() == el && ob.pin() == pin) return ob.bounds();
        }
        return null;
    }

    public void editSelectedOperand() {
        if (selected.size() != 1 || !(selected.getFirst() instanceof LadderElement el)) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        if (el.getKind().isBox()) {
            BlockInstance b = el.getBlockInstance();
            List<Integer> ins = LadderBoxes.operandInputs(b);
            startEdit(el, ins.isEmpty() ? LdRenderer.PIN_NAME : ins.getFirst());
        } else if (el.getKind() == LadderElement.Kind.ANALOG_COIL) {
            startEdit(el, LdRenderer.PIN_SOURCE);
        } else {
            startEdit(el, LdRenderer.PIN_OPERAND);
        }
    }

    private void startEdit(LadderElement el, int pin) {
        cancelEdit();
        refreshLayout();
        Rectangle r = operandRect(el, pin);
        if (r == null) return;
        editEl = el;
        editPin = pin;
        editComment = false;
        editNeed = needOf(el, pin);
        for (LdRenderer.NodeBox nb : layout.nodes) if (nb.node() == el) editRung = nb.rung();
        openField(operandOf(el, pin), r, pin < LdRenderer.PIN_OUTPUT_BASE && pin >= 0 ? SwingConstants.RIGHT : SwingConstants.CENTER);
    }

    private void startCommentEdit(LdRenderer.NetworkBox net) {
        cancelEdit();
        editEl = null;
        editRung = net.rung();
        editComment = true;
        editNeed = null;
        Rectangle h = net.header();
        openField(net.rung().getComment(), new Rectangle(110, h.y + 2, Math.max(300, h.width / 2), h.height - 4), SwingConstants.LEADING);
    }

    private void openField(String text, Rectangle logicalRect, int align) {
        editClosing = false;
        JTextField f = new JTextField(text == null ? "" : text);
        f.setFont(AppFonts.ui(Font.PLAIN, (float) (11 * zoom)));
        f.setHorizontalAlignment(align);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(LdRenderer.COLOR_ELEMENT_SELECTED, 1),
                BorderFactory.createEmptyBorder(0, 3, 0, 3)));
        int w = (int) Math.max(logicalRect.width * zoom + 16, editComment ? 200 : 120);
        int h = (int) Math.max(logicalRect.height * zoom + 4, 20);
        int x = (int) (logicalRect.x * zoom) - (align == SwingConstants.RIGHT ? (w - (int) (logicalRect.width * zoom)) : 0);
        if (align == SwingConstants.CENTER) x = (int) ((logicalRect.x + logicalRect.width / 2.0) * zoom - w / 2.0);
        f.setBounds(Math.max(0, x), (int) (logicalRect.y * zoom) - 2, w, h);
        editField = f;
        add(f);
        f.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { updateSuggestions(); }
            public void removeUpdate(DocumentEvent e) { updateSuggestions(); }
            public void changedUpdate(DocumentEvent e) { updateSuggestions(); }
        });
        f.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_ESCAPE -> {
                        cancelEdit();
                        e.consume();
                    }
                    case KeyEvent.VK_ENTER -> {
                        finishEdit(false);
                        e.consume();
                    }
                    case KeyEvent.VK_TAB -> {
                        finishEdit(true);
                        e.consume();
                    }
                    case KeyEvent.VK_DOWN -> {
                        moveSuggestion(1);
                        e.consume();
                    }
                    case KeyEvent.VK_UP -> {
                        moveSuggestion(-1);
                        e.consume();
                    }
                    default -> {}
                }
            }
        });
        f.setFocusTraversalKeysEnabled(false);
        f.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!editClosing && editField == f) finishEdit(false);
            }
        });
        repaint();
        f.requestFocusInWindow();
        f.selectAll();
        updateSuggestions();
    }

    private void moveSuggestion(int delta) {
        if (suggestWindow == null || !suggestWindow.isVisible() || suggestModel.isEmpty()) return;
        int i = suggestList.getSelectedIndex() + delta;
        i = Math.clamp(i, 0, suggestModel.size() - 1);
        suggestList.setSelectedIndex(i);
        suggestList.ensureIndexIsVisible(i);
    }

    private void updateSuggestions() {
        if (editField == null || editNeed == null) {
            hideSuggestions();
            return;
        }
        List<LadderOperands.Suggestion> items = LadderOperands.suggest(project, editField.getText(), editNeed, AppSettings.get().getLdSuggestionLimit());
        if (items.isEmpty()) {
            hideSuggestions();
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        if (owner == null) return;
        if (suggestWindow == null) {
            suggestWindow = new JWindow(owner);
            suggestWindow.setType(Window.Type.POPUP);
            suggestWindow.setFocusableWindowState(false);
            suggestWindow.setAutoRequestFocus(false);
            suggestModel = new DefaultListModel<>();
            suggestList = new JList<>(suggestModel);
            suggestList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            suggestList.setFont(AppFonts.ui(Font.PLAIN, 12));
            suggestList.setFixedCellHeight(AppFonts.scaled(20));
            suggestList.setCellRenderer(new SuggestionRenderer());
            suggestList.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int i = suggestList.locationToIndex(e.getPoint());
                    if (i >= 0) {
                        suggestList.setSelectedIndex(i);
                        finishEdit(true);
                    }
                }
            });
            JScrollPane sp = new JScrollPane(suggestList);
            sp.setBorder(BorderFactory.createLineBorder(new Color(0x60, 0x75, 0x90), 1));
            suggestWindow.setContentPane(sp);
        }
        suggestModel.clear();
        for (LadderOperands.Suggestion s : items) suggestModel.addElement(s);
        suggestList.clearSelection();
        int rows = Math.min(10, items.size());
        suggestWindow.setSize(AppFonts.scaled(300), rows * AppFonts.scaled(20) + 4);
        Point at = new Point(editField.getX(), editField.getY() + editField.getHeight());
        SwingUtilities.convertPointToScreen(at, this);
        suggestWindow.setLocation(at);
        suggestWindow.setVisible(true);
    }

    private void hideSuggestions() {
        if (suggestWindow != null) suggestWindow.setVisible(false);
    }

    /** Applies the field. {@code pickFirst} takes the first suggestion when none is selected, as Tab does. */
    private void finishEdit(boolean pickFirst) {
        if (editField == null || editClosing) return;
        editClosing = true;
        String typed = editField.getText().trim();
        LadderOperands.Suggestion chosen = null;
        if (suggestWindow != null && suggestWindow.isVisible() && !suggestModel.isEmpty()) {
            int i = suggestList.getSelectedIndex();
            if (i < 0 && pickFirst) i = 0;
            if (i >= 0) chosen = suggestModel.get(i);
        }
        LadderElement el = editEl;
        int pin = editPin;
        LadderRung rung = editRung;
        boolean comment = editComment;
        LadderOperands.Need need = editNeed;
        closeField();

        Page page = getActivePage();
        if (page == null) return;
        if (comment) {
            if (rung != null && !typed.equals(rung.getComment())) {
                Page before = page.copy();
                rung.setComment(typed);
                commitEdit("Edit Network Comment", before);
            }
            return;
        }
        if (el == null) return;
        if (pin == LdRenderer.PIN_NAME) {
            renameBox(el, typed);
            return;
        }
        String value = typed;
        boolean createTag = false;
        DataType tagType = need == null ? DataType.BOOL : need.defaultType();
        if (chosen != null) {
            value = chosen.name();
            createTag = chosen.create();
        } else if (!value.isEmpty() && need != null) {
            for (LadderOperands.Suggestion s : LadderOperands.all(project, need)) {
                if (s.name().equalsIgnoreCase(value)) {
                    value = s.name();
                    break;
                }
            }
            createTag = !LadderOperands.isKnown(project, value) && LadderOperands.canCreateTag(value);
        }
        if (value.equals(operandOf(el, pin))) return;
        if (value.isEmpty() && (pin == LdRenderer.PIN_OPERAND || pin == LdRenderer.PIN_SOURCE)) return;
        Page before = page.copy();
        if (createTag && project.getSymbolicTags().keySet().stream().noneMatch(value::equalsIgnoreCase)) {
            project.putSymbolicTag(value, tagType, "");
            project.setDirty(true);
        }
        setOperand(el, pin, value);
        commitEdit("Edit Operand", before);
    }

    private void setOperand(LadderElement el, int pin, String value) {
        if (pin == LdRenderer.PIN_OPERAND) {
            el.setOperand(value);
        } else if (pin == LdRenderer.PIN_SOURCE) {
            el.setSourceOperand(value);
        } else if (el.getBlockInstance() != null) {
            BlockInstance b = el.getBlockInstance();
            PinInstance p = pin >= LdRenderer.PIN_OUTPUT_BASE ? b.getOutputs().get(pin - LdRenderer.PIN_OUTPUT_BASE) : b.getInputs().get(pin);
            p.setLadderOperand(value);
        }
    }

    /** Renames a box and every ladder operand that reads one of its outputs, such as T1.Q. */
    private void renameBox(LadderElement el, String newName) {
        BlockInstance b = el.getBlockInstance();
        if (b == null || newName.equals(b.getName())) return;
        if (!IDENT.matcher(newName).matches() || nameTaken(newName, b)) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        Page page = getActivePage();
        Page before = page.copy();
        String oldPrefix = b.getName().toUpperCase(Locale.ROOT) + ".";
        for (Page pg : project.getPages()) {
            for (LadderRung r : pg.getRungs()) {
                for (LadderElement e : r.allElements()) {
                    if (e.getOperand() != null && e.getOperand().toUpperCase(Locale.ROOT).startsWith(oldPrefix)) {
                        e.setOperand(newName + e.getOperand().substring(oldPrefix.length() - 1));
                    }
                    if (e.getSourceOperand() != null && e.getSourceOperand().toUpperCase(Locale.ROOT).startsWith(oldPrefix)) {
                        e.setSourceOperand(newName + e.getSourceOperand().substring(oldPrefix.length() - 1));
                    }
                    if (e.getBlockInstance() != null) {
                        for (PinInstance p : e.getBlockInstance().getInputs()) {
                            String v = p.getLadderOperand();
                            if (v != null && v.toUpperCase(Locale.ROOT).startsWith(oldPrefix)) {
                                p.setLadderOperand(newName + v.substring(oldPrefix.length() - 1));
                            }
                        }
                    }
                }
            }
        }
        String old = b.getName();
        b.setName(newName);
        el.setOperand(newName);
        commitEdit("Rename " + old, before);
    }

    private boolean nameTaken(String name, BlockInstance self) {
        for (Page pg : project.getPages()) {
            for (BlockInstance o : pg.getAllBlockInstances()) {
                if (o != self && o.getName().equalsIgnoreCase(name)) return true;
            }
        }
        return project.getSymbolicTags().keySet().stream().anyMatch(name::equalsIgnoreCase);
    }

    private void cancelEdit() {
        if (editField == null) return;
        editClosing = true;
        closeField();
    }

    private void closeField() {
        JTextField f = editField;
        editField = null;
        editEl = null;
        editRung = null;
        editComment = false;
        editNeed = null;
        hideSuggestions();
        if (f != null) {
            remove(f);
            requestFocusInWindow();
        }
        repaint();
    }

    private static final class SuggestionRenderer extends JPanel implements ListCellRenderer<LadderOperands.Suggestion> {
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();
        private final JLabel type = new JLabel();

        SuggestionRenderer() {
            super(new BorderLayout(AppFonts.scaled(8), 0));
            setBorder(BorderFactory.createEmptyBorder(0, AppFonts.scaled(6), 0, AppFonts.scaled(8)));
            JPanel right = new JPanel(new BorderLayout(AppFonts.scaled(8), 0));
            right.setOpaque(false);
            right.add(detail, BorderLayout.CENTER);
            right.add(type, BorderLayout.EAST);
            add(name, BorderLayout.CENTER);
            add(right, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends LadderOperands.Suggestion> list, LadderOperands.Suggestion s,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            Color bg = isSelected ? list.getSelectionBackground() : list.getBackground();
            Color fg = isSelected ? list.getSelectionForeground() : list.getForeground();
            Color dim = isSelected ? fg : UIManager.getColor("Label.disabledForeground");
            setBackground(bg);
            name.setFont(list.getFont().deriveFont(s.create() ? Font.BOLD : Font.PLAIN));
            name.setText(s.create() ? "New tag " + s.name() : s.name());
            name.setForeground(fg);
            detail.setFont(list.getFont().deriveFont(list.getFont().getSize2D() - 1f));
            detail.setText(s.create() ? "" : s.detail());
            detail.setForeground(dim);
            type.setFont(list.getFont().deriveFont(Font.BOLD, list.getFont().getSize2D() - 2f));
            type.setText(s.type().name());
            type.setForeground(dim);
            return this;
        }
    }

    // =====================================================================
    // Keyboard
    // =====================================================================

    private void installKeys() {
        bind("ld.no", () -> insertContactOnSelectedRung(LadderElement.Kind.NO_CONTACT));
        bind("ld.nc", () -> insertContactOnSelectedRung(LadderElement.Kind.NC_CONTACT));
        bind("ld.coil", () -> insertCoilOnSelectedRung(LadderElement.Kind.NORMAL_COIL));
        bind("ld.box", () -> insertBox(LadderBoxes.Type.TON));
        bind("ld.branch", this::addParallelBranchOnSelectedRung);
        bind("ld.network", this::addNewRungBelowSelected);
        bind("ld.edit", this::editSelectedOperand);
        bind("ld.deselect", () -> {
            clearSelection();
            repaint();
        });
        bind("ld.prev", () -> step(-1));
        bind("ld.next", () -> step(1));
        bind("ld.prevNetwork", () -> stepNetwork(-1));
        bind("ld.nextNetwork", () -> stepNetwork(1));
        bind("ld.moveUp", () -> moveSelectedRung(-1));
        bind("ld.moveDown", () -> moveSelectedRung(1));
    }

    private void bind(String command, Runnable r) {
        Keymap.get().bind(this, JComponent.WHEN_FOCUSED, command, () -> {
            if (editField == null) r.run();
        });
    }

    /** Moves the selection along the wire: element, spot after it, next element. */
    private void step(int dir) {
        refreshLayout();
        List<Object> order = new ArrayList<>();
        int ri = getSelectedRungIndex();
        List<LdRenderer.SlotBox> slots = layout.slots.stream().filter(s -> s.rungIndex() == ri).toList();
        List<LdRenderer.NodeBox> nodes = layout.nodes.stream().filter(n -> n.rungIndex() == ri && n.node() instanceof LadderElement).toList();
        List<Object[]> items = new ArrayList<>();
        for (LdRenderer.SlotBox s : slots) items.add(new Object[]{s, s.x(), s.y()});
        for (LdRenderer.NodeBox n : nodes) items.add(new Object[]{n, n.bounds().x + n.bounds().width / 2, n.bounds().y + 40});
        items.sort((a, b) -> {
            int c = Integer.compare((int) a[2], (int) b[2]);
            return c != 0 ? c : Integer.compare((int) a[1], (int) b[1]);
        });
        for (Object[] it : items) order.add(it[0]);
        if (order.isEmpty()) return;
        int cur = -1;
        for (int i = 0; i < order.size(); i++) {
            Object o = order.get(i);
            if (o instanceof LdRenderer.SlotBox s && s.slot().same(selectedSlot)) cur = i;
            if (o instanceof LdRenderer.NodeBox n && selected.size() == 1 && selected.getFirst() == n.node()) cur = i;
        }
        int next = Math.clamp(cur < 0 ? (dir > 0 ? 0 : order.size() - 1) : cur + dir, 0, order.size() - 1);
        Object o = order.get(next);
        if (o instanceof LdRenderer.SlotBox s) {
            clearSelection();
            selectedSlot = s.slot();
        } else if (o instanceof LdRenderer.NodeBox n) {
            selectOnly(n.node(), ri);
        }
        repaint();
    }

    private void stepNetwork(int dir) {
        Page page = getActivePage();
        if (page == null || page.getRungs().isEmpty()) return;
        selectAndCenterRung(Math.clamp(getSelectedRungIndex() + dir, 0, page.getRungs().size() - 1));
    }

    // =====================================================================
    // Drag and drop from the library and the favorites bar
    // =====================================================================

    private void installDropTarget() {
        setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.stringFlavor) && !isLive();
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) return false;
                try {
                    String id = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                    LadderElement el = libraryElement(id);
                    if (el == null) {
                        if (BlockCatalog.getById(id) != null) Toolkit.getDefaultToolkit().beep();
                        return false;
                    }
                    Point p = logical(support.getDropLocation().getDropPoint());
                    Slot s = nearestSlot(p, null);
                    dropSlot = null;
                    if (s != null) {
                        clearSelection();
                        selectedSlot = s;
                        selectedRung = getActivePage().getRungs().indexOf(s.rung());
                    }
                    insertNode(el, "Insert " + (el.getKind().isBox() ? LadderBoxes.title(el.getBlockInstance()) : el.getKind().getDisplayName()),
                            !el.getKind().isBox());
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            }
        });
        try {
            getDropTarget().addDropTargetListener(new DropTargetAdapter() {
                @Override
                public void dragOver(DropTargetDragEvent e) {
                    Slot s = nearestSlot(logical(e.getLocation()), null);
                    if (s != dropSlot) {
                        dropSlot = s;
                        repaint();
                    }
                }

                @Override
                public void dragExit(DropTargetEvent e) {
                    dropSlot = null;
                    repaint();
                }

                @Override
                public void drop(DropTargetDropEvent e) {
                    dropSlot = null;
                }
            });
        } catch (java.util.TooManyListenersException ignored) {
            // The transfer handler's own listener stays; only the drop marker is lost.
        }
    }

    // =====================================================================
    // Context menus
    // =====================================================================

    private void showPopup(MouseEvent e) {
        cancelEdit();
        Point p = logical(e.getPoint());
        JPopupMenu menu = new JPopupMenu();
        LdRenderer.OperandBox ob = operandAt(p);
        LdRenderer.SlotBox sb = ob == null ? slotAt(p) : null;
        LdRenderer.NodeBox nb = ob != null ? boxOf(ob.element()) : sb == null ? nodeAt(p) : null;
        LdRenderer.NetworkBox net = networkAt(p);
        if (nb != null) {
            if (!selected.contains(nb.node())) selectOnly(nb.node(), nb.rungIndex());
            buildNodeMenu(menu, nb, ob);
        } else if (sb != null) {
            clearSelection();
            selectedSlot = sb.slot();
            selectedRung = sb.rungIndex();
            buildSlotMenu(menu, sb);
        } else if (net != null) {
            clearSelection();
            selectedRung = net.index();
        }
        if (menu.getComponentCount() > 0) menu.addSeparator();
        buildNetworkMenu(menu, net);
        repaint();
        menu.show(this, e.getX(), e.getY());
    }

    private JMenuItem item(String text, Runnable r) {
        JMenuItem it = new JMenuItem(text);
        it.addActionListener(ev -> r.run());
        return it;
    }

    private void buildNodeMenu(JPopupMenu menu, LdRenderer.NodeBox nb, LdRenderer.OperandBox ob) {
        if (nb.node() instanceof LadderElement el) {
            if (ob != null && ob.pin() != LdRenderer.PIN_NAME) {
                menu.add(item("Edit Operand", () -> startEdit(el, ob.pin())));
            } else if (!el.getKind().isBox()) {
                menu.add(item("Edit Operand", this::editSelectedOperand));
            }
            if (el.getKind().isBox()) {
                menu.add(item("Rename", () -> startEdit(el, LdRenderer.PIN_NAME)));
                BlockInstance b = el.getBlockInstance();
                if ("Main.Timers.Timer".equals(b.getDefinitionId())) {
                    JMenu type = new JMenu("Timer Type");
                    for (String m : new String[]{"TON", "TOF", "TP"}) {
                        type.add(item(m, () -> {
                            Page before = getActivePage().copy();
                            b.getCustomProperties().put("TimerMode", LadderBoxes.timerMode(m));
                            commitEdit("Timer Type " + m, before);
                        }));
                    }
                    menu.add(type);
                }
            }
            if (el.getKind().isContact()) {
                menu.add(kindMenu("Contact Type", el, LadderElement.Kind.NO_CONTACT, LadderElement.Kind.NC_CONTACT,
                        LadderElement.Kind.POS_EDGE_CONTACT, LadderElement.Kind.NEG_EDGE_CONTACT));
            } else if (el.getKind().isCoil() && el.getKind() != LadderElement.Kind.ANALOG_COIL) {
                menu.add(kindMenu("Coil Type", el, LadderElement.Kind.NORMAL_COIL, LadderElement.Kind.NEGATED_COIL,
                        LadderElement.Kind.SET_COIL, LadderElement.Kind.RESET_COIL,
                        LadderElement.Kind.POS_EDGE_COIL, LadderElement.Kind.NEG_EDGE_COIL));
            }
            menu.add(item("Comment...", () -> {
                String c = (String) JOptionPane.showInputDialog(this, "Comment", "Element Comment",
                        JOptionPane.PLAIN_MESSAGE, null, null, el.getComment());
                if (c != null && !c.equals(el.getComment())) {
                    Page before = getActivePage().copy();
                    el.setComment(c.trim());
                    commitEdit("Element Comment", before);
                }
            }));
            menu.addSeparator();
        }
        menu.add(item("Open Branch", this::addParallelBranchOnSelectedRung));
        if (nb.node() instanceof LadderParallel par) {
            menu.add(item("Add Branch", () -> {
                Page before = getActivePage().copy();
                List<LadderNode> b = par.addBranch();
                clearSelection();
                selectedSlot = new Slot(nb.rung(), b, 0);
                commitEdit("Add Branch", before);
            }));
        }
        menu.addSeparator();
        menu.add(item("Cut", this::cutSelection));
        menu.add(item("Copy", this::copySelection));
        menu.add(item("Delete", this::deleteSelection));
    }

    private JMenu kindMenu(String title, LadderElement el, LadderElement.Kind... kinds) {
        JMenu m = new JMenu(title);
        for (LadderElement.Kind k : kinds) {
            JMenuItem it = item(k.getDisplayName(), () -> {
                if (el.getKind() == k) return;
                Page before = getActivePage().copy();
                el.setKind(k);
                commitEdit(k.getDisplayName(), before);
            });
            it.setEnabled(el.getKind() != k);
            m.add(it);
        }
        return m;
    }

    private void buildSlotMenu(JPopupMenu menu, LdRenderer.SlotBox sb) {
        JMenu insert = new JMenu("Insert");
        insert.add(item("Normally Open Contact", () -> insertContactOnSelectedRung(LadderElement.Kind.NO_CONTACT)));
        insert.add(item("Normally Closed Contact", () -> insertContactOnSelectedRung(LadderElement.Kind.NC_CONTACT)));
        insert.add(item("Rising Edge Contact", () -> insertContactOnSelectedRung(LadderElement.Kind.POS_EDGE_CONTACT)));
        insert.add(item("Falling Edge Contact", () -> insertContactOnSelectedRung(LadderElement.Kind.NEG_EDGE_CONTACT)));
        insert.addSeparator();
        for (LadderElement.Kind k : new LadderElement.Kind[]{LadderElement.Kind.NORMAL_COIL, LadderElement.Kind.NEGATED_COIL,
                LadderElement.Kind.SET_COIL, LadderElement.Kind.RESET_COIL, LadderElement.Kind.POS_EDGE_COIL,
                LadderElement.Kind.NEG_EDGE_COIL, LadderElement.Kind.ANALOG_COIL}) {
            insert.add(item(k == LadderElement.Kind.ANALOG_COIL ? "Move" : k.getDisplayName(), () -> insertCoilOnSelectedRung(k)));
        }
        insert.addSeparator();
        for (LadderBoxes.Type t : LadderBoxes.Type.values()) insert.add(item(t.title, () -> insertBox(t)));
        menu.add(insert);
        if (!sb.slot().series().isEmpty() || sb.slot().series() != sb.slot().rung().getNetwork()) {
            menu.add(item("Open Branch", this::addParallelBranchOnSelectedRung));
        }
        LadderEdit.Where w = LadderEdit.locateSeries(sb.slot().rung().getNetwork(), sb.slot().series());
        if (w != null && w.parent() != null && sb.slot().series().isEmpty()) {
            menu.add(item("Delete Branch", this::deleteSelection));
        }
        if (!clipboardNodes.isEmpty()) menu.add(item("Paste", this::pasteClipboard));
    }

    private void buildNetworkMenu(JPopupMenu menu, LdRenderer.NetworkBox net) {
        int idx = net != null ? net.index() : getSelectedRungIndex();
        menu.add(item("Insert Network Above", () -> insertNetwork(idx)));
        menu.add(item("Insert Network Below", () -> insertNetwork(idx + 1)));
        menu.add(item("Duplicate Network", () -> {
            selectedRung = idx;
            duplicateSelectedRung();
        }));
        menu.add(item("Move Network Up", () -> {
            selectedRung = idx;
            moveSelectedRung(-1);
        }));
        menu.add(item("Move Network Down", () -> {
            selectedRung = idx;
            moveSelectedRung(1);
        }));
        if (net != null) {
            menu.add(item("Edit Comment", () -> startCommentEdit(net)));
            menu.add(item("Thread and Order...", () -> editNetworkProperties(net.index())));
        }
        menu.addSeparator();
        menu.add(item("Delete Network", () -> {
            clearSelection();
            selectedRung = idx;
            deleteSelection();
        }));
    }

    private void editNetworkProperties(int idx) {
        Page page = getActivePage();
        if (page == null || idx < 0 || idx >= page.getRungs().size()) return;
        LadderRung rung = page.getRungs().get(idx);
        JPanel p = new JPanel(new GridLayout(2, 2, 6, 6));
        JComboBox<PlcThread> threadBox = new JComboBox<>(PlcThread.values());
        threadBox.setSelectedItem(PlcThread.fromId(rung.getThreadId()));
        JSpinner orderSpin = new JSpinner(new SpinnerNumberModel(rung.getOrder(), 1, 9999, 10));
        p.add(new JLabel("Thread"));
        p.add(threadBox);
        p.add(new JLabel("Order"));
        p.add(orderSpin);
        int res = JOptionPane.showConfirmDialog(this, p, "Network " + (idx + 1), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        Page before = page.copy();
        if (threadBox.getSelectedItem() instanceof PlcThread t) rung.setThreadId(t.getId());
        rung.setOrder((Integer) orderSpin.getValue());
        commitEdit("Network Properties", before);
    }

    // =====================================================================
    // Zoom and view
    // =====================================================================

    public void zoomIn() {
        navigator.zoomTo(zoom * 1.15);
    }

    public void zoomOut() {
        navigator.zoomTo(zoom / 1.15);
    }

    public void zoom100() {
        navigator.zoomTo(1.0);
    }

    public double getZoom() {
        return zoom;
    }

    public void fitToScreen() {
        if (getParent() instanceof JViewport vp && layout.width > 0) {
            applyZoom(Math.clamp(vp.getWidth() / (double) (layout.width + 20), MIN_ZOOM, 1.6));
            vp.setViewPosition(new Point(0, 0));
        } else {
            applyZoom(1.0);
        }
    }

    private void applyZoom(double z) {
        double nz = Math.clamp(z, MIN_ZOOM, MAX_ZOOM);
        if (nz == zoom) return;
        cancelEdit();
        zoom = nz;
        refreshLayout();
        revalidate();
        repaint();
    }

    public void setShowGrid(boolean showGrid) {
        repaint();
    }

    public void setShowExecutionInfo(boolean show) {
        this.showExecutionInfo = show;
        refreshLayout();
        repaint();
    }

    // =====================================================================
    // Painting
    // =====================================================================

    public Rectangle computeExportBounds(Page page) {
        return LdRenderer.computeExportBounds(page);
    }

    public void paintPageForExport(Graphics2D g2, Page page) {
        LdRenderer.paintPageForExport(g2, page, LdRenderer.RenderOptions.forExport(simEngine.isShowingLiveOutputs(), showExecutionInfo));
    }

    private LdRenderer.RenderOptions options() {
        return new LdRenderer.RenderOptions(isLive(), showExecutionInfo, false, getSelectedRungIndex(), selectedSet(),
                selectedSlot, dropSlot, editEl, editPin);
    }

    private int viewWidthLogical() {
        int w = getParent() instanceof JViewport vp ? vp.getWidth() : getWidth();
        return (int) Math.ceil(Math.max(w, 400) / zoom);
    }

    /** Recomputes geometry so hit testing matches the model before the next paint. */
    private void refreshLayout() {
        Page page = getActivePage();
        LdRenderer.RenderOptions o = options();
        layout = LdRenderer.layout(page, o, viewWidthLogical());
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        LdRenderer.paint(g, page, layout, o, viewWidthLogical());
        g.dispose();
        Dimension d = new Dimension((int) Math.ceil(layout.width * zoom), (int) Math.ceil((layout.height + 80) * zoom));
        if (!d.equals(getPreferredSize())) {
            setPreferredSize(d);
            revalidate();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Page page = getActivePage();
        if (page == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.scale(zoom, zoom);
        LdRenderer.RenderOptions o = options();
        LdRenderer.Layout l = LdRenderer.layout(page, o, viewWidthLogical());
        LdRenderer.paint(g2, page, l, o, viewWidthLogical());
        layout = l;
        g2.dispose();
        Dimension d = new Dimension((int) Math.ceil(l.width * zoom), (int) Math.ceil((l.height + 80) * zoom));
        if (!d.equals(getPreferredSize())) {
            setPreferredSize(d);
            SwingUtilities.invokeLater(this::revalidate);
        }
    }

    static boolean isLibraryLadderId(String id) {
        return id != null && id.startsWith("Ladder.");
    }
}
