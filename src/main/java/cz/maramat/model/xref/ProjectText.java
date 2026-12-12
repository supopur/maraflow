package cz.maramat.model.xref;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.GraphicElement;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.Project;
import cz.maramat.model.ScopeConfig;
import cz.maramat.model.StVariable;
import cz.maramat.model.UnitConfig;
import cz.maramat.model.Wire;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.params.ParamKind;
import cz.maramat.model.params.ParamSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Every piece of text in a project that a person typed, bound to the live model so it can be read
 * and changed in place. Find and replace, the cross-reference and renaming all work on this list.
 */
public final class ProjectText {

    /** What a field holds, which decides how find, replace and rename treat it. */
    public enum Kind {
        /** A name that others refer to; found but not replaced. */
        NAME,
        /** Free text such as a comment or a description. */
        TEXT,
        /** One operand or reference: a tag, a register, a board pin or Block.Pin. */
        REFERENCE,
        /** Structured Text source. */
        CODE
    }

    public enum Access {
        READ("Read"), WRITE("Write"), DECLARE("Declaration"), MONITOR("Monitor"), EXTERNAL("External"), NONE("");

        private final String label;

        Access(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * One text field. {@code pageIndex} is -1 for project-level fields such as the tag table.
     * {@code setter} is null where the text cannot be changed here.
     */
    public record Field(int pageIndex, String page, String itemId, String itemName, String what, Kind kind,
                        Access access, Supplier<String> getter, Consumer<String> setter) {
        public String get() {
            String v = getter.get();
            return v == null ? "" : v;
        }

        public boolean editable() {
            return setter != null;
        }

        public void set(String v) {
            if (setter != null) setter.accept(v);
        }

        public String location() {
            StringBuilder sb = new StringBuilder(page);
            if (itemName != null && !itemName.isEmpty()) sb.append(" / ").append(itemName);
            return sb.toString();
        }
    }

    private ProjectText() {
    }

    public static List<Field> fields(Project project) {
        List<Field> out = new ArrayList<>();
        if (project == null) return out;
        List<Page> pages = project.getPages();
        for (int i = 0; i < pages.size(); i++) {
            Page page = pages.get(i);
            int pi = i;
            String pn = page.getName();
            for (BlockInstance b : page.getAllBlockInstances()) addBlock(out, pi, page, b);
            for (Wire w : page.getWires()) {
                if (!w.isCustomNetName()) continue;
                out.add(new Field(pi, pn, w.getTargetBlockId(), w.getNetName(), "Net Name", Kind.TEXT, Access.NONE,
                        w::getNetName, v -> w.setNetName(v, true)));
            }
            for (GraphicElement ge : page.getGraphics()) addGraphic(out, pi, pn, ge);
            if (page.getLanguage() == IecLanguage.LD) {
                for (int r = 0; r < page.getRungs().size(); r++) addRung(out, pi, pn, r, page.getRungs().get(r));
            }
            if (page.getLanguage() == IecLanguage.ST) {
                out.add(new Field(pi, pn, null, null, "Code", Kind.CODE, Access.NONE, page::getStCode, page::setStCode));
                for (StVariable v : page.getStVariables()) {
                    out.add(new Field(pi, pn, null, v.getName(), "Variable", Kind.NAME, Access.DECLARE, v::getName, null));
                    out.add(new Field(pi, pn, null, v.getName(), "Variable Description", Kind.TEXT, Access.NONE,
                            v::getDescription, v::setDescription));
                }
            }
        }
        addProjectLevel(out, project);
        return out;
    }

    private static void addBlock(List<Field> out, int pi, Page page, BlockInstance b) {
        String pn = page.getName();
        String id = b.getId();
        String nm = b.getName();
        out.add(new Field(pi, pn, id, nm, "Block Name", Kind.NAME, Access.DECLARE, b::getName, null));
        out.add(new Field(pi, pn, id, nm, "Description", Kind.TEXT, Access.NONE, b::getDescription, b::setDescription));
        Map<String, String> values = BlockParams.valuesWithDefaults(b);
        for (ParamSpec s : BlockParams.specsFor(b)) {
            if (!values.containsKey(s.key()) || s.kind() == ParamKind.LOOKUP_TABLE) continue;
            if (s.enabledByKey() != null && !s.isEnabledBy(values.get(s.enabledByKey()))) continue;
            boolean ref = s.kind().isPin() || s.kind() == ParamKind.TAG;
            Access acc = Access.NONE;
            if (s.kind().isPin()) acc = s.kind().drivesPin() ? Access.WRITE : Access.READ;
            if (s.kind() == ParamKind.TAG) acc = b.getDefinitionId().endsWith("WriteReg") ? Access.WRITE : Access.READ;
            String key = s.key();
            // Structural parameters rebuild pins and go through the properties window instead.
            Consumer<String> set = s.structural() ? null : v -> {
                synchronized (b.getCustomProperties()) {
                    b.getCustomProperties().put(key, v);
                }
            };
            out.add(new Field(pi, pn, id, nm, s.label(), ref ? Kind.REFERENCE : Kind.TEXT, acc,
                    () -> BlockParams.valuesWithDefaults(b).getOrDefault(key, ""), set));
        }
        if (page.getLanguage() == cz.maramat.model.IecLanguage.LD) {
            // Box pins in a ladder network hold operands, not constants.
            for (int k : cz.maramat.model.LadderBoxes.operandInputs(b)) {
                PinInstance p = b.getInputs().get(k);
                out.add(new Field(pi, pn, id, nm, "Pin " + p.getShortName(), Kind.REFERENCE, Access.READ,
                        p::getLadderOperand, p::setLadderOperand));
            }
            for (int k : cz.maramat.model.LadderBoxes.operandOutputs(b)) {
                PinInstance p = b.getOutputs().get(k);
                out.add(new Field(pi, pn, id, nm, "Pin " + p.getShortName(), Kind.REFERENCE, Access.WRITE,
                        p::getLadderOperand, p::setLadderOperand));
            }
            return;
        }
        for (int k = 0; k < b.getInputs().size(); k++) {
            if (page.isInputPinConnected(id, k)) continue;
            PinInstance p = b.getInputs().get(k);
            if (p.getConstantValue() == null || p.getConstantValue().isEmpty()) continue;
            out.add(new Field(pi, pn, id, nm, "Constant " + p.getShortName(), Kind.TEXT, Access.NONE,
                    p::getConstantValue, p::setConstantValue));
        }
    }

    private static void addGraphic(List<Field> out, int pi, String pn, GraphicElement ge) {
        String id = ge.getId();
        String nm = ge.getKind().getDisplayName();
        if (ge.getKind() == GraphicElement.Kind.TEXT || ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON) {
            out.add(new Field(pi, pn, id, nm, "Text", Kind.TEXT, Access.NONE, ge::getText, ge::setText));
        }
        if (ge.getBoundTargetPin() != null && !ge.getBoundTargetPin().isBlank()) {
            out.add(new Field(pi, pn, id, nm, "Drives", Kind.REFERENCE, Access.WRITE, ge::getBoundTargetPin, ge::setBoundTargetPin));
        }
        if (ge.getIndicatorPin() != null && !ge.getIndicatorPin().isBlank()) {
            out.add(new Field(pi, pn, id, nm, "Indicator", Kind.REFERENCE, Access.READ, ge::getIndicatorPin, ge::setIndicatorPin));
        }
    }

    private static void addRung(List<Field> out, int pi, String pn, int r, LadderRung rung) {
        String rn = "Network " + (r + 1);
        out.add(new Field(pi, pn, rung.getId(), rn, "Network Comment", Kind.TEXT, Access.NONE, rung::getComment, rung::setComment));
        for (LadderElement el : rung.allElements()) {
            if (el.getKind() == LadderElement.Kind.FUNCTION_BLOCK) continue;
            String what = el.getKind().getDisplayName();
            Access acc = el.getKind().isCoil() ? Access.WRITE : Access.READ;
            out.add(new Field(pi, pn, el.getId(), rn, what, Kind.REFERENCE, acc, el::getOperand, el::setOperand));
            if (el.getKind() == LadderElement.Kind.ANALOG_COIL) {
                out.add(new Field(pi, pn, el.getId(), rn, what + " Source", Kind.REFERENCE, Access.READ,
                        el::getSourceOperand, el::setSourceOperand));
            }
            out.add(new Field(pi, pn, el.getId(), rn, what + " Comment", Kind.TEXT, Access.NONE, el::getComment, el::setComment));
        }
    }

    private static void addProjectLevel(List<Field> out, Project project) {
        for (String tag : new ArrayList<>(project.getSymbolicTags().keySet())) {
            out.add(new Field(-1, "Tags", null, tag, "Tag", Kind.NAME, Access.DECLARE, () -> tag, null));
            out.add(new Field(-1, "Tags", null, tag, "Tag Description", Kind.TEXT, Access.NONE,
                    () -> project.getSymbolicTagDescriptions().getOrDefault(tag, ""),
                    v -> project.getSymbolicTagDescriptions().put(tag, v)));
        }
        ScopeConfig sc = project.getScopeConfig();
        if (sc != null) {
            for (ScopeConfig.Channel c : sc.getChannels()) {
                out.add(new Field(-1, "Scope", null, "Channel", "Scope Channel", Kind.REFERENCE, Access.MONITOR, c::getRef, c::setRef));
            }
            if (sc.getTriggerRef() != null && !sc.getTriggerRef().isBlank()) {
                out.add(new Field(-1, "Scope", null, "Trigger", "Scope Trigger", Kind.REFERENCE, Access.MONITOR,
                        sc::getTriggerRef, sc::setTriggerRef));
            }
        }
        UnitConfig uc = project.getUnitConfig();
        if (uc != null) {
            for (UnitConfig.ModbusSlaveEntry e : uc.getModbusSlaveMap()) {
                Access acc = e.getTable() == UnitConfig.ModbusTable.COIL
                        || (e.getTable() == UnitConfig.ModbusTable.HOLDING_REGISTER && !e.isReadOnly())
                        ? Access.EXTERNAL : Access.READ;
                out.add(new Field(-1, "Modbus Map", null, e.getTable().formatAddress(e.getModbusAddr()), "Modbus Target",
                        Kind.REFERENCE, acc, e::getTargetRef, e::setTargetRef));
            }
        }
    }

    /** Copies of the project-level state that fields can change, for undo. */
    public static Runnable snapshotProjectLevel(Project project) {
        Map<String, cz.maramat.model.DataType> tags = new LinkedHashMap<>(project.getSymbolicTags());
        Map<String, String> descs = new LinkedHashMap<>(project.getSymbolicTagDescriptions());
        List<String> chRefs = new ArrayList<>();
        ScopeConfig sc = project.getScopeConfig();
        if (sc != null) for (ScopeConfig.Channel c : sc.getChannels()) chRefs.add(c.getRef());
        String trig = sc == null ? null : sc.getTriggerRef();
        List<String> mbRefs = new ArrayList<>();
        UnitConfig uc = project.getUnitConfig();
        if (uc != null) for (UnitConfig.ModbusSlaveEntry e : uc.getModbusSlaveMap()) mbRefs.add(e.getTargetRef());
        return () -> {
            project.getSymbolicTags().clear();
            project.getSymbolicTags().putAll(tags);
            project.getSymbolicTagDescriptions().clear();
            project.getSymbolicTagDescriptions().putAll(descs);
            if (sc != null) {
                for (int i = 0; i < Math.min(chRefs.size(), sc.getChannels().size()); i++) sc.getChannels().get(i).setRef(chRefs.get(i));
                sc.setTriggerRef(trig);
            }
            if (uc != null) {
                for (int i = 0; i < Math.min(mbRefs.size(), uc.getModbusSlaveMap().size()); i++) {
                    uc.getModbusSlaveMap().get(i).setTargetRef(mbRefs.get(i));
                }
            }
        };
    }
}
