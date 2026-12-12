package cz.maramat.ui.render;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.AppFonts;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lays out and paints Ladder Diagram pages as networks: a left power rail per network, elements in
 * series, parallel branches that nest, coils anywhere in the flow, and boxes with operand pins.
 * Shared by {@link cz.maramat.ui.canvas.LadderCanvas}, export and the help diagrams.
 */
public final class LdRenderer {

    public static final Color COLOR_RAIL = new Color(0x1E, 0x29, 0x3B);
    public static final Color COLOR_WIRE_OFF = new Color(0x33, 0x33, 0x33);
    public static final Color COLOR_POWER_ON = new Color(0x1E, 0x84, 0x49);
    public static final Color COLOR_ELEMENT_SELECTED = new Color(0x00, 0x66, 0xCC);
    private static final Color COLOR_MISSING = new Color(0xC6, 0x28, 0x28);

    public static final int RAIL_X = 44;
    private static final int GAP = 18;
    private static final int TOP = 40;
    private static final int HEADER_H = 24;
    private static final int NET_GAP = 10;
    private static final int NET_PAD = 12;
    private static final int EMPTY_BRANCH_W = 36;
    private static final int EMPTY_NETWORK_W = 160;
    private static final int PIN_ROW = 20;
    private static final int PIN_STUB = 10;

    /** Pin codes of {@link OperandBox}: the element operand, the move source, the box name, inputs, outputs. */
    public static final int PIN_OPERAND = -1;
    public static final int PIN_SOURCE = -2;
    public static final int PIN_NAME = -3;
    public static final int PIN_OUTPUT_BASE = 1000;

    private LdRenderer() {}

    // ------------------------------------------------------------------ options and results

    /** An insertion point: before node {@code index} of a series list. */
    public record Slot(LadderRung rung, List<LadderNode> series, int index) {
        public boolean same(Slot o) {
            return o != null && o.series == series && o.index == index;
        }
    }

    public record RenderOptions(
            boolean liveSim,
            boolean showExecutionInfo,
            boolean exporting,
            int selectedRungIndex,
            Set<LadderNode> selected,
            Slot selectedSlot,
            Slot dropSlot,
            LadderElement editingElement,
            int editingPin
    ) {
        public static RenderOptions forExport(boolean liveSim, boolean showExecutionInfo) {
            return new RenderOptions(liveSim, showExecutionInfo, true, -1, Set.of(), null, null, null, 0);
        }

        public static RenderOptions forDiagram(boolean liveSim, boolean showExecutionInfo) {
            return forExport(liveSim, showExecutionInfo);
        }

        boolean isSelected(LadderNode n) {
            return !exporting && selected != null && selected.contains(n);
        }
    }

    public record NetworkBox(int index, LadderRung rung, Rectangle bounds, Rectangle header) {}

    public record NodeBox(int rungIndex, LadderRung rung, LadderNode node, List<LadderNode> series, int index, Rectangle bounds) {}

    /** How far right of a network's last wire a click still picks the spot at its end. */
    private static final int END_REACH = 120;

    public record SlotBox(int rungIndex, Slot slot, int x, int y, Rectangle area) {}

    public record OperandBox(int rungIndex, LadderRung rung, LadderElement element, int pin, Rectangle bounds) {}

    /** Geometry of one painted page, for hit testing. */
    public static final class Layout {
        public final List<NetworkBox> networks = new ArrayList<>();
        public final List<NodeBox> nodes = new ArrayList<>();
        public final List<SlotBox> slots = new ArrayList<>();
        public final List<OperandBox> operands = new ArrayList<>();
        public int width;
        public int height;
    }

    // ------------------------------------------------------------------ theme

    private static boolean isDark(RenderOptions opts) {
        return (opts == null || !opts.exporting()) && AppSettings.get().isDarkMode();
    }

    private static Color ink(boolean dark) {
        return dark ? new Color(0xE8, 0xEC, 0xF2) : new Color(0x1A, 0x1A, 0x1A);
    }

    private static Color wireOff(boolean dark) {
        return dark ? new Color(0xB8, 0xC2, 0xD0) : COLOR_WIRE_OFF;
    }

    private static Color muted(boolean dark) {
        return dark ? new Color(0x9A, 0xA4, 0xB2) : new Color(0x6B, 0x76, 0x84);
    }

    private static Color headerFill(boolean dark, boolean selected) {
        if (dark) return selected ? new Color(0x28, 0x38, 0x4E) : new Color(0x25, 0x29, 0x32);
        return selected ? new Color(0xE1, 0xEC, 0xFA) : new Color(0xEE, 0xF2, 0xF7);
    }

    private static Font operandFont() {
        return AppFonts.ui(Font.PLAIN, 11);
    }

    private static Font smallFont() {
        return AppFonts.ui(Font.PLAIN, 10);
    }

    private static Font boldFont() {
        return AppFonts.ui(Font.BOLD, 11);
    }

    private static final Graphics2D MEASURE = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();

    private static synchronized int textW(Font f, String s) {
        if (s == null || s.isEmpty()) return 0;
        return MEASURE.getFontMetrics(f).stringWidth(s);
    }

    // ------------------------------------------------------------------ measuring

    private record Size(int w, int h) {}

    private static Size measureSeries(List<LadderNode> series, boolean branch, boolean root, RenderOptions o) {
        if (series.isEmpty()) {
            return new Size(root ? EMPTY_NETWORK_W : (branch ? EMPTY_BRANCH_W : GAP), TOP + 22);
        }
        int w = GAP;
        int h = TOP + 22;
        for (LadderNode n : series) {
            Size s = measure(n, o);
            w += s.w + GAP;
            h = Math.max(h, s.h);
        }
        return new Size(w, h);
    }

    private static Size measure(LadderNode n, RenderOptions o) {
        if (n instanceof LadderParallel p) {
            int w = 0;
            int h = 0;
            for (List<LadderNode> b : p.getBranches()) {
                Size s = measureSeries(b, true, false, o);
                w = Math.max(w, s.w);
                h += s.h;
            }
            return new Size(w, h);
        }
        LadderElement el = (LadderElement) n;
        if (el.getKind().isBox() && el.getBlockInstance() != null) {
            BoxGeom g = boxGeom(el, o);
            return new Size(g.total, TOP + g.rows * PIN_ROW - PIN_ROW + 16 + 8);
        }
        if (el.getKind() == LadderElement.Kind.ANALOG_COIL) {
            BoxGeom g = boxGeom(el, o);
            return new Size(g.total, TOP + g.rows * PIN_ROW - PIN_ROW + 16 + 8);
        }
        int w = Math.max(56, textW(operandFont(), operandText(el, o)) + 14);
        int h = TOP + 22 + (el.getComment().isBlank() ? 0 : 12);
        return new Size(w, h);
    }

    private static String operandText(LadderElement el, RenderOptions o) {
        String op = el.getOperand() == null ? "" : el.getOperand();
        return op.isBlank() ? "??" : op;
    }

    /** One pin row of a box: pin name inside the body and the operand outside. */
    private record PinRow(int pin, String name, String operand, String value, DataType type, boolean unset) {}

    private record BoxGeom(String title, String name, PinRow powerIn, PinRow powerOut, List<PinRow> left, List<PinRow> right,
                           int leftLabelW, int bodyW, int rightLabelW, int rows, int total) {}

    private static BoxGeom boxGeom(LadderElement el, RenderOptions o) {
        List<PinRow> left = new ArrayList<>();
        List<PinRow> right = new ArrayList<>();
        PinRow powerIn;
        PinRow powerOut;
        String title;
        String name;
        if (el.getKind() == LadderElement.Kind.ANALOG_COIL) {
            title = "MOVE";
            name = "";
            powerIn = new PinRow(Integer.MIN_VALUE, "EN", "", "", DataType.BOOL, false);
            powerOut = new PinRow(Integer.MIN_VALUE, "ENO", "", "", DataType.BOOL, false);
            String src = el.getSourceOperand();
            left.add(new PinRow(PIN_SOURCE, "IN", src, "", DataType.INT, src == null || src.isBlank()));
            String dst = el.getOperand();
            String val = o.liveSim() ? formatValue(el.getNumericRuntimeValue(), DataType.INT) : "";
            right.add(new PinRow(PIN_OPERAND, "OUT", dst, val, DataType.INT, dst == null || dst.isBlank()));
        } else {
            BlockInstance b = el.getBlockInstance();
            title = LadderBoxes.title(b);
            name = b.getName();
            int pp = LadderBoxes.powerPinIndex(b);
            int q = LadderBoxes.powerOutIndex(b);
            powerIn = pp >= 0
                    ? new PinRow(pp, b.getInputs().get(pp).getShortName().toUpperCase(Locale.ROOT), "", "", DataType.BOOL, false)
                    : new PinRow(Integer.MIN_VALUE, "EN", "", "", DataType.BOOL, false);
            powerOut = q >= 0
                    ? new PinRow(PIN_OUTPUT_BASE + q, b.getOutputs().get(q).getShortName().toUpperCase(Locale.ROOT), "", "", DataType.BOOL, false)
                    : new PinRow(Integer.MIN_VALUE, "ENO", "", "", DataType.BOOL, false);
            for (int i : LadderBoxes.operandInputs(b)) {
                PinInstance p = b.getInputs().get(i);
                boolean unset = LadderBoxes.isUnset(p.getLadderOperand());
                String val = o.liveSim() && !unset && !isLiteral(p.getLadderOperand()) ? formatValue(p.getRuntimeValue(), p.getDataType()) : "";
                left.add(new PinRow(i, p.getShortName().toUpperCase(Locale.ROOT), unset ? "" : p.getLadderOperand().trim(), val, p.getDataType(), unset));
            }
            for (int i : LadderBoxes.operandOutputs(b)) {
                PinInstance p = b.getOutputs().get(i);
                boolean unset = !LadderBoxes.hasOutputTarget(p.getLadderOperand());
                String val = o.liveSim() ? formatValue(p.getRuntimeValue(), p.getDataType()) : "";
                right.add(new PinRow(PIN_OUTPUT_BASE + i, p.getShortName().toUpperCase(Locale.ROOT), unset ? "" : p.getLadderOperand().trim(), val, p.getDataType(), unset));
            }
        }
        Font f = operandFont();
        int leftLabelW = 0;
        for (PinRow r : left) leftLabelW = Math.max(leftLabelW, labelW(r, f));
        int rightLabelW = 0;
        for (PinRow r : right) rightLabelW = Math.max(rightLabelW, labelW(r, f));
        Font pf = smallFont();
        int pinNamesL = textW(pf, powerIn.name);
        for (PinRow r : left) pinNamesL = Math.max(pinNamesL, textW(pf, r.name));
        int pinNamesR = textW(pf, powerOut.name);
        for (PinRow r : right) pinNamesR = Math.max(pinNamesR, textW(pf, r.name));
        int bodyW = Math.max(Math.max(64, textW(boldFont(), title) + 20), pinNamesL + pinNamesR + 22);
        int rows = 1 + Math.max(left.size(), right.size());
        if (leftLabelW > 0) leftLabelW += 6;
        if (rightLabelW > 0) rightLabelW += 6;
        int total = leftLabelW + PIN_STUB + bodyW + PIN_STUB + rightLabelW;
        total = Math.max(total, textW(operandFont(), name) + 8);
        return new BoxGeom(title, name, powerIn, powerOut, left, right, leftLabelW, bodyW, rightLabelW, rows, total);
    }

    private static int labelW(PinRow r, Font f) {
        int w = textW(f, r.unset ? "..." : r.operand);
        if (!r.value.isEmpty()) w += 8 + textW(f, r.value) + 6;
        return w;
    }

    public static String formatValue(double v, DataType t) {
        if (t == DataType.BOOL) return v != 0.0 ? "TRUE" : "FALSE";
        if (t == DataType.FLOAT) return String.format(Locale.US, "%.2f", v);
        return Long.toString(Math.round(v));
    }

    // ------------------------------------------------------------------ page layout and paint

    public static Rectangle computeExportBounds(Page page) {
        Layout l = layout(page, RenderOptions.forExport(false, true), 0);
        return new Rectangle(0, 0, Math.max(420, l.width + 16), Math.max(120, l.height + 8));
    }

    public static void paintPageForExport(Graphics2D g2, Page page, RenderOptions opts) {
        if (page == null) return;
        Layout l = layout(page, opts, 0);
        paint(g2, page, l, opts, Math.max(420, l.width + 16));
    }

    /** Computes geometry without painting. */
    public static Layout layout(Page page, RenderOptions o, int minWidth) {
        Layout l = new Layout();
        if (page == null) return l;
        int y = 8;
        int maxW = minWidth;
        for (int ri = 0; ri < page.getRungs().size(); ri++) {
            LadderRung rung = page.getRungs().get(ri);
            Size s = measureSeries(rung.getNetwork(), false, true, o);
            int netW = RAIL_X + s.w + 40;
            maxW = Math.max(maxW, netW);
            int h = HEADER_H + 6 + s.h + NET_PAD;
            l.networks.add(new NetworkBox(ri, rung, new Rectangle(0, y, 0, h), new Rectangle(0, y, 0, HEADER_H)));
            y += h + NET_GAP;
        }
        for (NetworkBox nb : l.networks) {
            nb.bounds().width = maxW;
            nb.header().width = maxW;
        }
        l.width = maxW;
        l.height = y;
        return l;
    }

    /**
     * Paints the page into a layout built by {@link #layout}; node, slot and operand boxes are
     * filled while painting so they match what is drawn.
     */
    public static void paint(Graphics2D g2, Page page, Layout l, RenderOptions o, int width) {
        if (page == null) return;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        l.nodes.clear();
        l.slots.clear();
        l.operands.clear();
        boolean dark = isDark(o);
        for (NetworkBox nb : l.networks) {
            nb.bounds().width = Math.max(nb.bounds().width, width);
            nb.header().width = nb.bounds().width;
            paintNetwork(g2, nb, l, o, dark);
        }
    }

    private static void paintNetwork(Graphics2D g2, NetworkBox nb, Layout l, RenderOptions o, boolean dark) {
        LadderRung rung = nb.rung();
        boolean sel = !o.exporting() && nb.index() == o.selectedRungIndex();
        Rectangle hb = nb.header();
        g2.setColor(headerFill(dark, sel));
        g2.fillRect(hb.x, hb.y, hb.width, hb.height);
        g2.setColor(sel ? COLOR_ELEMENT_SELECTED : (dark ? new Color(0x45, 0x4B, 0x54) : new Color(0xC5, 0xCE, 0xD8)));
        g2.drawLine(hb.x, hb.y + hb.height, hb.x + hb.width, hb.y + hb.height);

        g2.setFont(boldFont());
        FontMetrics fm = g2.getFontMetrics();
        int base = hb.y + (hb.height + fm.getAscent() - fm.getDescent()) / 2;
        String title = "Network " + (nb.index() + 1);
        g2.setColor(sel ? (dark ? new Color(0x64, 0xB5, 0xF6) : COLOR_ELEMENT_SELECTED) : ink(dark));
        g2.drawString(title, 10, base);
        int tx = 10 + fm.stringWidth(title) + 14;
        if (!rung.getComment().isBlank()) {
            g2.setFont(operandFont());
            g2.setColor(ink(dark));
            g2.drawString(rung.getComment(), tx, base);
        }
        if (o.showExecutionInfo()) {
            g2.setFont(smallFont());
            String info = "Thread " + rung.getThreadId() + "   Order " + rung.getOrder();
            g2.setColor(muted(dark));
            int iw = g2.getFontMetrics().stringWidth(info);
            g2.drawString(info, Math.max(tx + 40, hb.x + hb.width - iw - 12), base);
        }

        int top = hb.y + HEADER_H + 6;
        int wireY = top + TOP;
        int bottom = nb.bounds().y + nb.bounds().height - 4;
        boolean live = o.liveSim();
        Stroke old = g2.getStroke();
        g2.setStroke(new BasicStroke(3f));
        g2.setColor(live ? COLOR_POWER_ON : (dark ? new Color(0xD8, 0xDE, 0xE9) : COLOR_RAIL));
        g2.drawLine(RAIL_X, top + 4, RAIL_X, bottom);
        g2.setStroke(old);

        paintSeries(g2, nb.index(), rung, rung.getNetwork(), RAIL_X, top, true, true, false, l, o, dark);
    }

    /**
     * Paints a series whose first slot starts at {@code x} with its wire row at {@code top + TOP}.
     * Returns the x where the series ends.
     */
    private static int paintSeries(Graphics2D g2, int ri, LadderRung rung, List<LadderNode> series, int x, int top,
                                   boolean powerIn, boolean root, boolean branch, Layout l, RenderOptions o, boolean dark) {
        int wireY = top + TOP;
        boolean live = o.liveSim();
        if (series.isEmpty()) {
            int w = root ? EMPTY_NETWORK_W : (branch ? EMPTY_BRANCH_W : GAP);
            wire(g2, x, wireY, x + w, wireY, live && powerIn, dark);
            addSlot(l, ri, rung, series, 0, x, x + w, x, x + w, wireY, o, g2);
            return x + w;
        }
        int cx = x;
        boolean power = powerIn;
        int leadOut = 0;
        for (int i = 0; i < series.size(); i++) {
            LadderNode n = series.get(i);
            wire(g2, cx, wireY, cx + GAP, wireY, live && power, dark);
            addSlot(l, ri, rung, series, i, cx, cx + GAP, cx - leadOut, cx + GAP + boxLead(n, o, true), wireY, o, g2);
            cx += GAP;
            Size s = measure(n, o);
            boolean openEnd = root && i == series.size() - 1 && n instanceof LadderParallel;
            Rectangle r = new Rectangle(cx, top, s.w, s.h);
            if (n instanceof LadderParallel p) {
                paintParallel(g2, ri, rung, p, cx, top, s.w, openEnd, l, o, dark);
            } else {
                paintElement(g2, ri, rung, (LadderElement) n, cx, top, s.w, l, o, dark);
            }
            l.nodes.add(new NodeBox(ri, rung, n, series, i, r));
            if (o.isSelected(n)) {
                g2.setColor(COLOR_ELEMENT_SELECTED);
                g2.setStroke(new BasicStroke(1.5f));
                g2.drawRoundRect(r.x - 3, r.y + 2, r.width + 6, r.height - 4, 6, 6);
                g2.setStroke(new BasicStroke(1f));
            }
            power = n.isEnergizedOut();
            cx += s.w;
            leadOut = boxLead(n, o, false);
            if (openEnd && i == series.size() - 1) {
                addSlot(l, ri, rung, series, series.size(), cx, cx + GAP, cx - leadOut, cx + GAP, wireY, o, g2);
                return cx + GAP;
            }
        }
        wire(g2, cx, wireY, cx + GAP, wireY, live && power, dark);
        addSlot(l, ri, rung, series, series.size(), cx, cx + GAP, cx - leadOut, cx + GAP + (root ? END_REACH : 0), wireY, o, g2);
        return cx + GAP;
    }

    private static void paintParallel(Graphics2D g2, int ri, LadderRung rung, LadderParallel p, int x, int top, int w,
                                      boolean openEnd, Layout l, RenderOptions o, boolean dark) {
        boolean live = o.liveSim();
        int y = top;
        List<Integer> rowY = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        for (List<LadderNode> b : p.getBranches()) {
            Size s = measureSeries(b, true, false, o);
            rowY.add(y + TOP);
            int end = paintSeries(g2, ri, rung, b, x, y, p.isEnergizedIn(), false, true, l, o, dark);
            ends.add(end);
            y += s.h;
        }
        int n = rowY.size();
        for (int k = 1; k < n; k++) {
            wire(g2, x, rowY.get(k - 1), x, rowY.get(k), live && p.isEnergizedIn(), dark);
        }
        if (openEnd) return;
        int right = x + w;
        for (int k = 0; k < n; k++) {
            if (ends.get(k) < right) {
                wire(g2, ends.get(k), rowY.get(k), right, rowY.get(k), live && p.isBranchEnergizedOut(k), dark);
            }
        }
        for (int k = n - 1; k >= 1; k--) {
            boolean on = false;
            for (int j = k; j < n; j++) on |= p.isBranchEnergizedOut(j);
            wire(g2, right, rowY.get(k), right, rowY.get(k - 1), live && on, dark);
        }
    }

    /**
     * Length of the plain wire a box draws inside its own bounds before its body, or after it when
     * {@code in} is false. Clicks there pick the wire spot next to the box, not the box.
     */
    private static boolean isLiteral(String operand) {
        return operand != null && operand.trim().matches("[-+]?\\d+(\\.\\d+)?");
    }

    private static int boxLead(LadderNode n, RenderOptions o, boolean in) {
        if (!(n instanceof LadderElement el)) return 0;
        boolean box = (el.getKind().isBox() && el.getBlockInstance() != null) || el.getKind() == LadderElement.Kind.ANALOG_COIL;
        if (!box) {
            int half = el.getKind().isContact() ? 8 : 11;
            return Math.max(0, measure(n, o).w / 2 - half - 6);
        }
        BoxGeom g = boxGeom(el, o);
        int lead = in ? g.leftLabelW + PIN_STUB : g.total - g.leftLabelW - PIN_STUB - g.bodyW;
        return Math.max(0, lead - 2);
    }

    private static void addSlot(Layout l, int ri, LadderRung rung, List<LadderNode> series, int index,
                                int x0, int x1, int hitX0, int hitX1, int wireY, RenderOptions o, Graphics2D g2) {
        Slot slot = new Slot(rung, series, index);
        l.slots.add(new SlotBox(ri, slot, (x0 + x1) / 2, wireY, new Rectangle(hitX0, wireY - 8, hitX1 - hitX0, 16)));
        if (o.exporting()) return;
        if (slot.same(o.selectedSlot())) {
            g2.setColor(COLOR_ELEMENT_SELECTED);
            g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(x0 + 3, wireY, x1 - 3, wireY);
            g2.setStroke(new BasicStroke(1f));
        }
        if (slot.same(o.dropSlot())) {
            int cx = (x0 + x1) / 2;
            g2.setColor(COLOR_ELEMENT_SELECTED);
            g2.setStroke(new BasicStroke(3f));
            g2.drawLine(cx, wireY - 14, cx, wireY + 14);
            g2.setStroke(new BasicStroke(1f));
            Polygon tri = new Polygon(new int[]{cx - 6, cx + 6, cx}, new int[]{wireY - 22, wireY - 22, wireY - 14}, 3);
            g2.fillPolygon(tri);
        }
    }

    private static void wire(Graphics2D g2, int x0, int y0, int x1, int y1, boolean on, boolean dark) {
        g2.setColor(on ? COLOR_POWER_ON : wireOff(dark));
        g2.setStroke(new BasicStroke(on ? 2.5f : 1.3f));
        g2.drawLine(x0, y0, x1, y1);
        g2.setStroke(new BasicStroke(1f));
    }

    // ------------------------------------------------------------------ elements

    private static void paintElement(Graphics2D g2, int ri, LadderRung rung, LadderElement el, int x, int top, int w,
                                     Layout l, RenderOptions o, boolean dark) {
        if ((el.getKind().isBox() && el.getBlockInstance() != null) || el.getKind() == LadderElement.Kind.ANALOG_COIL) {
            paintBox(g2, ri, rung, el, x, top, l, o, dark);
            return;
        }
        int wireY = top + TOP;
        boolean live = o.liveSim();
        boolean inOn = live && el.isEnergizedIn();
        boolean outOn = live && el.isEnergizedOut();
        boolean opHigh = live && el.isOperandState();
        int mid = x + w / 2;
        boolean contact = el.getKind().isContact();
        int half = contact ? 8 : 11;
        wire(g2, x, wireY, mid - half, wireY, inOn, dark);
        wire(g2, mid + half, wireY, x + w, wireY, outOn, dark);

        Color sym = outOn || (!contact && inOn) ? COLOR_POWER_ON : ink(dark);
        g2.setColor(sym);
        g2.setStroke(new BasicStroke(2f));
        if (contact) {
            g2.drawLine(mid - half, wireY - 11, mid - half, wireY + 11);
            g2.drawLine(mid + half, wireY - 11, mid + half, wireY + 11);
            if (live && opHigh) {
                g2.setColor(new Color(COLOR_POWER_ON.getRed(), COLOR_POWER_ON.getGreen(), COLOR_POWER_ON.getBlue(), 60));
                g2.fillRect(mid - half + 1, wireY - 10, 2 * half - 2, 21);
                g2.setColor(sym);
            }
        } else {
            g2.drawArc(mid - half - 2, wireY - 11, 12, 22, 110, 140);
            g2.drawArc(mid + half - 10, wireY - 11, 12, 22, -70, 140);
        }
        g2.setStroke(new BasicStroke(1.6f));
        String mark = switch (el.getKind()) {
            case NC_CONTACT -> "/";
            case POS_EDGE_CONTACT, POS_EDGE_COIL -> "P";
            case NEG_EDGE_CONTACT, NEG_EDGE_COIL -> "N";
            case NEGATED_COIL -> "/";
            case SET_COIL -> "S";
            case RESET_COIL -> "R";
            default -> "";
        };
        if (mark.equals("/")) {
            g2.drawLine(mid - half + 3, wireY + 9, mid + half - 3, wireY - 9);
        } else if (!mark.isEmpty()) {
            g2.setFont(boldFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(mark, mid - fm.stringWidth(mark) / 2, wireY + (fm.getAscent() - fm.getDescent()) / 2);
        }
        g2.setStroke(new BasicStroke(1f));

        String op = operandText(el, o);
        boolean missing = el.getOperand() == null || el.getOperand().isBlank();
        g2.setFont(operandFont());
        FontMetrics fm = g2.getFontMetrics();
        int tw = fm.stringWidth(op);
        Rectangle opRect = new Rectangle(mid - Math.max(tw, 30) / 2 - 3, wireY - 30, Math.max(tw, 30) + 6, 16);
        l.operands.add(new OperandBox(ri, rung, el, PIN_OPERAND, opRect));
        if (!(el == o.editingElement() && o.editingPin() == PIN_OPERAND)) {
            g2.setColor(missing ? COLOR_MISSING : (opHigh ? COLOR_POWER_ON : ink(dark)));
            g2.drawString(op, mid - tw / 2, wireY - 18);
        }
        if (!el.getComment().isBlank()) {
            g2.setFont(smallFont());
            FontMetrics cfm = g2.getFontMetrics();
            g2.setColor(muted(dark));
            g2.drawString(el.getComment(), mid - cfm.stringWidth(el.getComment()) / 2, wireY + 26);
        }
    }

    private static void paintBox(Graphics2D g2, int ri, LadderRung rung, LadderElement el, int x, int top,
                                 Layout l, RenderOptions o, boolean dark) {
        BoxGeom g = boxGeom(el, o);
        int wireY = top + TOP;
        boolean live = o.liveSim();
        int bodyX = x + g.leftLabelW + PIN_STUB;
        int bodyTop = wireY - 22;
        int bodyBottom = wireY + (g.rows - 1) * PIN_ROW + 12;
        int bodyR = bodyX + g.bodyW;
        int totalR = x + g.total;

        wire(g2, x, wireY, bodyX, wireY, live && el.isEnergizedIn(), dark);
        wire(g2, bodyR, wireY, totalR, wireY, live && el.isEnergizedOut(), dark);

        Color header = el.getBlockInstance() != null ? el.getBlockInstance().getHeaderColor().getColor() : new Color(0x2E, 0x5C, 0x8A);
        g2.setColor(dark ? new Color(0x3A, 0x3F, 0x48) : new Color(0xC0, 0xC0, 0xC0));
        g2.fillRect(bodyX, bodyTop, g.bodyW, bodyBottom - bodyTop);
        g2.setColor(header);
        g2.fillRect(bodyX, bodyTop, g.bodyW, 16);
        g2.setColor(dark ? new Color(0x60, 0x66, 0x70) : new Color(0x88, 0x88, 0x88));
        g2.drawRect(bodyX, bodyTop, g.bodyW, bodyBottom - bodyTop);

        g2.setFont(boldFont());
        FontMetrics bfm = g2.getFontMetrics();
        g2.setColor(Color.WHITE);
        g2.drawString(g.title, bodyX + (g.bodyW - bfm.stringWidth(g.title)) / 2, bodyTop + 12);

        if (!g.name.isEmpty()) {
            g2.setFont(operandFont());
            FontMetrics nfm = g2.getFontMetrics();
            int nw = nfm.stringWidth(g.name);
            int nx = bodyX + (g.bodyW - nw) / 2;
            Rectangle nr = new Rectangle(nx - 3, bodyTop - 17, Math.max(nw, 30) + 6, 15);
            l.operands.add(new OperandBox(ri, rung, el, PIN_NAME, nr));
            if (!(el == o.editingElement() && o.editingPin() == PIN_NAME)) {
                g2.setColor(ink(dark));
                g2.drawString(g.name, nx, bodyTop - 5);
            }
        }

        Font pf = smallFont();
        g2.setFont(pf);
        FontMetrics pfm = g2.getFontMetrics();
        g2.setColor(dark ? Color.WHITE : Color.BLACK);
        g2.drawString(g.powerIn.name, bodyX + 4, wireY + 4);
        g2.drawString(g.powerOut.name, bodyR - 4 - pfm.stringWidth(g.powerOut.name), wireY + 4);

        for (int k = 0; k < g.left.size(); k++) {
            PinRow r = g.left.get(k);
            int py = wireY + (k + 1) * PIN_ROW;
            g2.setColor(dark ? Color.WHITE : Color.BLACK);
            g2.setFont(pf);
            g2.drawString(r.name, bodyX + 4, py + 4);
            wire(g2, bodyX - PIN_STUB, py, bodyX, py, false, dark);
            paintPinLabel(g2, ri, rung, el, r, bodyX - PIN_STUB - 4, py, true, l, o, dark);
        }
        for (int k = 0; k < g.right.size(); k++) {
            PinRow r = g.right.get(k);
            int py = wireY + (k + 1) * PIN_ROW;
            g2.setColor(dark ? Color.WHITE : Color.BLACK);
            g2.setFont(pf);
            g2.drawString(r.name, bodyR - 4 - pfm.stringWidth(r.name), py + 4);
            wire(g2, bodyR, py, bodyR + PIN_STUB, py, false, dark);
            paintPinLabel(g2, ri, rung, el, r, bodyR + PIN_STUB + 4, py, false, l, o, dark);
        }
    }

    /** Draws a pin operand; {@code anchorX} is its right end for inputs and its left end for outputs. */
    private static void paintPinLabel(Graphics2D g2, int ri, LadderRung rung, LadderElement el, PinRow r, int anchorX, int py,
                                      boolean input, Layout l, RenderOptions o, boolean dark) {
        Font f = operandFont();
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();
        String text = r.unset ? "..." : r.operand;
        int tw = fm.stringWidth(text);
        int vw = r.value.isEmpty() ? 0 : fm.stringWidth(r.value) + 6;
        int total = tw + (vw > 0 ? vw + 8 : 0);
        int x0 = input ? anchorX - total : anchorX;
        int base = py + (fm.getAscent() - fm.getDescent()) / 2;
        Rectangle rect = new Rectangle(input ? anchorX - Math.max(total, 30) - 2 : anchorX - 2, py - 8, Math.max(total, 30) + 4, 16);
        l.operands.add(new OperandBox(ri, rung, el, r.pin, rect));
        boolean editing = el == o.editingElement() && o.editingPin() == r.pin;
        int tx = input ? anchorX - tw : x0;
        if (!editing) {
            g2.setColor(r.unset ? muted(dark) : ink(dark));
            g2.drawString(text, tx, base);
        }
        if (vw > 0) {
            int vx = input ? x0 : x0 + tw + 8;
            g2.setColor(dark ? new Color(0x1F, 0x3A, 0x2A) : new Color(0xE3, 0xF4, 0xEA));
            g2.fillRoundRect(vx, py - 7, vw, 14, 4, 4);
            g2.setColor(COLOR_POWER_ON);
            g2.drawString(r.value, vx + 3, base);
        }
    }

    /** All nodes of a page in drawing order, for code that walks the tree without painting. */
    public static List<LadderNode> flatten(List<LadderNode> series) {
        List<LadderNode> out = new ArrayList<>();
        for (LadderNode n : series) {
            out.add(n);
            if (n instanceof LadderParallel p) for (List<LadderNode> b : p.getBranches()) out.addAll(flatten(b));
        }
        return out;
    }

    static Set<LadderNode> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }
}
