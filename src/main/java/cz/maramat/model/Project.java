package cz.maramat.model;

import cz.maramat.update.UpdateClient;

import java.awt.Point;
import java.awt.geom.Point2D;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public class Project {
    public static final String VERSION = "1.0.0";

    private String projectName = "test";
    private String author = "";
    private String description = "";
    private File projectFile = null;
    private boolean dirty = true;
    private String targetPlatform = "Duino - S";
    private int defaultThreadId = 2;
    private IecLanguage primaryLanguage = IecLanguage.FBD;
    private final EStopConfig eStopConfig = new EStopConfig();
    private final UnitConfig unitConfig = new UnitConfig();
    private final ScopeConfig scopeConfig = new ScopeConfig();
    private final List<Page> pages = new CopyOnWriteArrayList<>();
    private final Map<String, DataType> symbolicTags = new LinkedHashMap<>();
    private final Map<String, String> symbolicTagDescriptions = new LinkedHashMap<>();
    /** Classroom test mode: saved encrypted, openable only on its workstation and a teacher PC. */
    private boolean protectedProject = false;
    /** The workstation a protected project belongs to when a teacher PC opened it; null means this PC. */
    private String protectedOwnerMachine = null;
    private final List<AuditEntry> auditTrail = new ArrayList<>();

    public Project() {
        pages.add(new Page("Page 1", IecLanguage.FBD));
        initDefaultSymbolicTags();
    }

    public Project(String projectName, String targetPlatform, IecLanguage initialLanguage, int defaultThreadId) {
        this.projectName = (projectName == null || projectName.isBlank()) ? "Untitled" : projectName.trim();
        this.targetPlatform = normalizeTargetPlatform(targetPlatform);
        this.primaryLanguage = (initialLanguage == null) ? IecLanguage.FBD : initialLanguage;
        this.defaultThreadId = Math.clamp(defaultThreadId, 1, 5);
        initDefaultSymbolicTags();

        Page p1 = new Page("Page 1", this.primaryLanguage);
        if (this.primaryLanguage == IecLanguage.LD) {
            LadderRung r1 = new LadderRung(this.defaultThreadId, 10, "Main Rung 1");
            r1.add(new LadderElement(LadderElement.Kind.NO_CONTACT, "DI0"),
                    new LadderElement(LadderElement.Kind.NORMAL_COIL, "DO0"));
            p1.getRungs().add(r1);
        } else if (this.primaryLanguage == IecLanguage.ST) {
            p1.setStThreadId(this.defaultThreadId);
            p1.setStOrder(10);
            p1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "Counter", DataType.INT, "0", "Cycle scan counter"));
            p1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "DistanceCm", DataType.FLOAT, "0", "Calculated distance (cm)"));
            p1.setStCode("""
                    VAR
                        Counter : INT := 0; // Cycle scan counter
                        DistanceCm : FLOAT := 0; // Calculated distance (cm)
                    END_VAR

                    // IEC 61131-3 Structured Text (ST) Page
                    Counter := Counter + 1;
                    IF DI0 THEN
                        DO0 := TRUE;
                    ELSE
                        DO0 := FALSE;
                    END_IF;
                    """);
        }
        pages.add(p1);
    }

    private void initDefaultSymbolicTags() {
        symbolicTags.put("MotorRun", DataType.BOOL);
        symbolicTagDescriptions.put("MotorRun", "Main drive contactor latch state");
        symbolicTags.put("SafetyOk", DataType.BOOL);
        symbolicTagDescriptions.put("SafetyOk", "E-Stop and guard interlock healthy");
        symbolicTags.put("HighTempAlarm", DataType.BOOL);
        symbolicTagDescriptions.put("HighTempAlarm", "Over-temperature alarm coil");
        symbolicTags.put("SetpointTemp", DataType.INT);
        symbolicTagDescriptions.put("SetpointTemp", "Process temperature setpoint (deg C x10)");
    }

    public static Project createDefaultSampleProject() {
        Project p = new Project();
        p.setProjectName("test_fbd");
        p.setPrimaryLanguage(IecLanguage.FBD);
        p.setDirty(true);
        Page page1 = p.getPages().getFirst();

        BlockDefinition irefDef = BlockCatalog.getById("IO.IREF");
        BlockDefinition andDef = BlockCatalog.getById("Bool.And");
        BlockDefinition valDef = BlockCatalog.getById("Visual.Value");
        BlockDefinition segDef = BlockCatalog.getById("Visual.Segment");

        BlockInstance bDi0 = new BlockInstance(irefDef, "IREF1", 28, 33, 2, 15);
        bDi0.setIoRefChannel("DI0");
        BlockInstance bDi1 = new BlockInstance(irefDef, "IREF2", 28, 34, 2, 20);
        bDi1.setIoRefChannel("DI1");
        BlockInstance bAnd1 = new BlockInstance(andDef, "And1", 39, 30, 2, 30);
        BlockInstance bVal1 = new BlockInstance(valDef, "Value1", 58, 31, 2, 40);
        BlockInstance bAnd2 = new BlockInstance(andDef, "And2", 51, 17, 2, 10);
        BlockInstance bSeg1 = new BlockInstance(segDef, "Segment 1", 75, 11, 2, 50);

        page1.getBlocks().add(bDi0);
        page1.getBlocks().add(bDi1);
        page1.getBlocks().add(bAnd1);
        page1.getBlocks().add(bVal1);
        page1.getBlocks().add(bAnd2);
        page1.getBlocks().add(bSeg1);

        Point2D.Double s1 = bDi0.getOutputPinAnchorGrid(0);
        Point2D.Double e1 = bAnd1.getInputPinAnchorGrid(1);
        page1.getWires().add(new Wire(bDi0.getId(), 0, bAnd1.getId(), 1, "IREF1.Y", s1, e1));

        Point2D.Double s2 = bDi1.getOutputPinAnchorGrid(0);
        Point2D.Double e2 = bAnd1.getInputPinAnchorGrid(2);
        page1.getWires().add(new Wire(bDi1.getId(), 0, bAnd1.getId(), 2, "IREF2.Y", s2, e2));

        Point2D.Double s3 = bAnd1.getOutputPinAnchorGrid(0);
        Point2D.Double e3 = bVal1.getInputPinAnchorGrid(0);
        page1.getWires().add(new Wire(bAnd1.getId(), 0, bVal1.getId(), 0, "And1.Y", s3, e3));

        return p;
    }

    public static Project createDefaultLadderSampleProject() {
        Project p = new Project("motor_control_ld", "Duino - S", IecLanguage.LD, 2);
        p.setDirty(true);
        Page page1 = p.getPages().getFirst();
        page1.setName("Main_LD");
        page1.getRungs().clear();

        LadderRung r1 = new LadderRung(2, 10, "Motor start and stop with seal-in");
        r1.add(LadderParallel.of(
                        List.of(new LadderElement(LadderElement.Kind.NO_CONTACT, "DI0")),
                        List.of(new LadderElement(LadderElement.Kind.NO_CONTACT, "M0"))),
                new LadderElement(LadderElement.Kind.NC_CONTACT, "DI1"),
                LadderParallel.of(
                        List.of(new LadderElement(LadderElement.Kind.NORMAL_COIL, "M0")),
                        List.of(new LadderElement(LadderElement.Kind.NORMAL_COIL, "DO0"))));
        page1.getRungs().add(r1);

        LadderRung r2 = new LadderRung(2, 20, "Cooling fan starts 2 s after the motor");
        LadderElement fanDelay = LadderBoxes.create(LadderBoxes.Type.TON, p);
        fanDelay.getBlockInstance().getInputs().get(2).setLadderOperand("2000");
        r2.add(new LadderElement(LadderElement.Kind.NO_CONTACT, "M0"),
                fanDelay,
                new LadderElement(LadderElement.Kind.NORMAL_COIL, "DO1"));
        page1.getRungs().add(r2);

        LadderRung r3 = new LadderRung(2, 30, "Over-temperature fault latch");
        BlockDefinition gtDef = BlockCatalog.getById("Main.Comparators.GT");
        if (gtDef != null) {
            BlockInstance gtBlock = new BlockInstance(gtDef, "GT_Temp1", 0, 0, 2, 35);
            gtBlock.getInputs().get(1).setLadderOperand("AI0");
            gtBlock.getInputs().get(2).setLadderOperand("500");
            r3.add(new LadderElement(gtBlock));
        }
        r3.add(new LadderElement(LadderElement.Kind.SET_COIL, "DO2"));
        page1.getRungs().add(r3);

        LadderRung r4 = new LadderRung(2, 40, "Fault reset");
        r4.add(new LadderElement(LadderElement.Kind.POS_EDGE_CONTACT, "DI2"),
                new LadderElement(LadderElement.Kind.RESET_COIL, "DO2"));
        page1.getRungs().add(r4);

        // Also add a dedicated !EStop page in Ladder so Mode 2 E-Stop can be tested right away
        Page estopPage = new Page("!EStop", IecLanguage.LD);
        estopPage.setEStopPage(true);
        LadderRung er1 = new LadderRung(4, 10, "E-Stop: drive off, fault beacon on");
        er1.add(new LadderElement(LadderElement.Kind.NO_CONTACT, "TRUE"),
                LadderParallel.of(
                        List.of(new LadderElement(LadderElement.Kind.RESET_COIL, "DO0")),
                        List.of(new LadderElement(LadderElement.Kind.RESET_COIL, "M0")),
                        List.of(new LadderElement(LadderElement.Kind.NORMAL_COIL, "DO7"))));
        estopPage.getRungs().add(er1);
        p.getPages().add(estopPage);

        return p;
    }

    public static Project createDefaultStSampleProject() {
        Project p = new Project("ultrasonic_st_control", "Duino - S", IecLanguage.ST, 2);
        p.setDirty(true);
        Page page1 = p.getPages().getFirst();
        page1.setName("Main_ST");
        page1.getStVariables().clear();
        page1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "ScanCount", DataType.INT, "0", "Total scan cycles executed"));
        page1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "EchoUs", DataType.INT, "1160", "Captured ultrasonic echo pulse width (us)"));
        page1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "DistanceCm", DataType.FLOAT, "0", "Computed obstacle distance (cm)"));
        page1.getStVariables().add(new StVariable(StVariable.Scope.VAR, "ObstacleClose", DataType.BOOL, "0", "True when obstacle < 25 cm"));
        page1.setStCode("""
                VAR
                    ScanCount : INT := 0; // Total scan cycles executed
                    EchoUs : INT := 1160; // Captured ultrasonic echo pulse width (us)
                    DistanceCm : FLOAT := 0; // Computed obstacle distance (cm)
                    ObstacleClose : BOOL := 0; // True when obstacle < 25 cm
                END_VAR

                // IEC 61131-3 Structured Text (ST) Ultrasonic & Pump Control
                ScanCount := ScanCount + 1;
                
                // Convert ultrasonic echo pulse width (us) to centimeters
                IF EchoUs > 100 AND EchoUs < 25000 THEN
                    DistanceCm := INT_TO_FLOAT(EchoUs) / 58.0;
                ELSE
                    DistanceCm := 999.0;
                END_IF;
                
                IF DistanceCm < 25.0 THEN
                    ObstacleClose := TRUE;
                    DO0 := FALSE;
                    DO1 := TRUE;
                ELSE
                    ObstacleClose := FALSE;
                    DO0 := DI0;
                    DO1 := FALSE;
                END_IF;
                """);

        // Add an ST Macro (*UltrasonicCm) that can be dropped onto FBD or Ladder pages
        Page macroSt = new Page("*UltrasonicCm", IecLanguage.ST);
        macroSt.getStVariables().add(new StVariable(StVariable.Scope.VAR_INPUT, "PulseUs", DataType.INT, "1160", "Echo pulse width in microseconds"));
        macroSt.getStVariables().add(new StVariable(StVariable.Scope.VAR_INPUT, "Valid", DataType.BOOL, "1", "Interrupt Flag valid signal"));
        macroSt.getStVariables().add(new StVariable(StVariable.Scope.VAR_OUTPUT, "DistCm", DataType.FLOAT, "20", "Calculated distance in cm"));
        macroSt.getStVariables().add(new StVariable(StVariable.Scope.VAR_OUTPUT, "InRange", DataType.BOOL, "1", "Sensor reading within valid range"));
        macroSt.setStCode("""
                VAR_INPUT
                    PulseUs : INT := 1160; // Echo pulse width in microseconds
                    Valid : BOOL := 1; // Interrupt Flag valid signal
                END_VAR

                VAR_OUTPUT
                    DistCm : FLOAT := 20; // Calculated distance in cm
                    InRange : BOOL := 1; // Sensor reading within valid range
                END_VAR

                // ST Macro Function Block: Converts HC-SR04 echo pulse (us) to cm
                IF Valid THEN
                    IF PulseUs >= 116 AND PulseUs <= 23200 THEN
                        DistCm := INT_TO_FLOAT(PulseUs) / 58.0;
                        InRange := TRUE;
                    ELSE
                        DistCm := 0.0;
                        InRange := FALSE;
                    END_IF;
                END_IF;
                """);
        p.getPages().add(macroSt);

        // Add a dedicated !EStop page in ST
        Page estopSt = new Page("!EStop", IecLanguage.ST);
        estopSt.setEStopPage(true);
        estopSt.getStVariables().add(new StVariable(StVariable.Scope.VAR, "TripCount", DataType.INT, "0", "Safety scan cycles while E-Stop active"));
        estopSt.setStCode("""
                VAR
                    TripCount : INT := 0; // Safety scan cycles while E-Stop active
                END_VAR

                // Dedicated E-Stop Safety Handler (Executes when Mode 2 E-Stop is active)
                TripCount := TripCount + 1;
                DO0 := FALSE;
                DO1 := FALSE;
                DO7 := TRUE; // Energize E-Stop Beacon Output DO7
                """);
        p.getPages().add(estopSt);

        BlockCatalog.syncMacrosFromProject(p);
        return p;
    }

    public Page findEStopPage() {
        String target = eStopConfig.getDedicatedEStopPageName();
        for (Page p : pages) {
            if (p.getName().equalsIgnoreCase(target) || p.isEStopPage()) {
                return p;
            }
        }
        return null;
    }

    /**
     * Synchronizes all placed Macro BlockInstances across all pages with their latest Macro Page definitions.
     */
    public void syncMacroInstances() {
        for (Page page : pages) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                if (b.getDefinitionId().startsWith("Macro.User.")) {
                    BlockDefinition def = BlockCatalog.getById(b.getDefinitionId());
                    if (def != null) {
                        List<String> oldInNames = b.getInputs().stream().map(PinInstance::getShortName).toList();
                        List<String> oldOutNames = b.getOutputs().stream().map(PinInstance::getShortName).toList();
                        b.setTypeName(def.getTypeName());
                        b.syncPinsWithDefinition(def);
                        java.util.Iterator<Wire> it = page.getWires().iterator();
                        while (it.hasNext()) {
                            Wire w = it.next();
                            if (w.getSourceBlockId().equals(b.getId())) {
                                int idx = w.getSourcePinIndex();
                                String name = (idx >= 0 && idx < oldOutNames.size()) ? oldOutNames.get(idx) : null;
                                int newIdx = findPinIndexByName(b.getOutputs(), name, idx);
                                if (newIdx < 0 || newIdx >= b.getOutputs().size()) {
                                    it.remove();
                                } else {
                                    w.setSourcePinIndex(newIdx);
                                }
                            } else if (w.getTargetBlockId().equals(b.getId())) {
                                int idx = w.getTargetPinIndex();
                                String name = (idx >= 0 && idx < oldInNames.size()) ? oldInNames.get(idx) : null;
                                int newIdx = findPinIndexByName(b.getInputs(), name, idx);
                                if (newIdx < 0 || newIdx >= b.getInputs().size()) {
                                    it.remove();
                                } else {
                                    w.setTargetPinIndex(newIdx);
                                }
                            }
                        }
                        page.updateWiresForBlock(b);
                    }
                }
            }
        }
    }

    private static int findPinIndexByName(List<PinInstance> pins, String oldName, int fallbackIdx) {
        if (oldName != null) {
            for (int i = 0; i < pins.size(); i++) {
                if (oldName.equalsIgnoreCase(pins.get(i).getShortName())) return i;
            }
        }
        return (oldName == null && fallbackIdx >= 0 && fallbackIdx < pins.size()) ? fallbackIdx : -1;
    }

    /**
     * Updates placed Macro instances when a Macro page is renamed.
     */
    public void renameMacroReferences(String oldMacroName, String newMacroName) {
        if (oldMacroName == null || newMacroName == null) return;
        String oldClean = oldMacroName.startsWith("*") ? oldMacroName.substring(1).trim() : oldMacroName.trim();
        String newClean = newMacroName.startsWith("*") ? newMacroName.substring(1).trim() : newMacroName.trim();
        if (oldClean.isEmpty() || newClean.isEmpty() || oldClean.equals(newClean)) return;

        String oldDefId = "Macro.User." + oldClean;
        String newDefId = "Macro.User." + newClean;
        for (Page page : pages) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                if (b.getDefinitionId().equalsIgnoreCase(oldDefId)) {
                    b.setDefinitionId(newDefId);
                    b.setTypeName(newClean);
                }
            }
        }
    }

    private static final java.util.regex.Pattern HARDWARE_NAME =
            java.util.regex.Pattern.compile("(?i)(DI|DO|DIO|AI|AO|PWM|SOFTPWM)\\d+");

    /**
     * Names every page shares, keyed in upper case: tags with their type, register names of
     * ReadReg and WriteReg blocks, ladder coil operands, REG_0..REG_15 and M0..M15. Board pins
     * are not included; they are read and written through the I/O instructions instead.
     */
    public Map<String, DataType> getGlobalSymbols() {
        Map<String, DataType> out = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 16; i++) out.put("REG_" + i, DataType.INT);
        for (int i = 0; i < 16; i++) out.put("M" + i, DataType.BOOL);
        for (Page page : pages) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                String reg = b.getCustomProperties().get("RegisterName");
                if (reg == null || reg.isBlank()) continue;
                DataType dt = DataType.INT;
                if (b.getDefinitionId().endsWith("ReadReg") && !b.getOutputs().isEmpty()) dt = b.getOutputs().getFirst().getDataType();
                if (b.getDefinitionId().endsWith("WriteReg") && b.getInputs().size() > 1) dt = b.getInputs().get(1).getDataType();
                out.putIfAbsent(reg.trim().toUpperCase(java.util.Locale.ROOT), dt);
            }
            for (LadderRung r : page.getRungs()) {
                for (LadderElement c : r.coils()) {
                    String op = c.getOperand();
                    if (op == null || op.isBlank() || HARDWARE_NAME.matcher(op.trim()).matches()) continue;
                    DataType dt = c.getKind() == LadderElement.Kind.ANALOG_COIL ? DataType.INT : DataType.BOOL;
                    out.putIfAbsent(op.trim().toUpperCase(java.util.Locale.ROOT), dt);
                }
            }
        }
        // Declared tags win over types guessed from their users.
        for (Map.Entry<String, DataType> t : symbolicTags.entrySet()) {
            out.put(t.getKey().trim().toUpperCase(java.util.Locale.ROOT), t.getValue());
        }
        return out;
    }

    /**
     * Collects all virtual registers, memory bits, and symbolic tags known across all FBD, LD, and ST pages.
     */
    public List<String> getAllKnownRegisterAndTagNames() {
        Set<String> set = new LinkedHashSet<>();
        for (int i = 0; i < 16; i++) {
            set.add("REG_" + i);
        }
        for (Page page : pages) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                String reg = b.getCustomProperties().get("RegisterName");
                if (reg != null && !reg.isBlank()) {
                    set.add(reg.trim());
                }
            }
            for (LadderRung r : page.getRungs()) {
                for (LadderElement c : r.coils()) {
                    if (c.getOperand() != null && !c.getOperand().isBlank()) {
                        set.add(c.getOperand().trim());
                    }
                }
            }
        }
        set.addAll(symbolicTags.keySet());
        for (int i = 0; i < 16; i++) {
            set.add("M" + i);
        }
        return new ArrayList<>(set);
    }

    public String formatWindowTitle() {
        String ver = UpdateClient.displayVersion(VERSION);
        if (projectFile == null) {
            return "Unsaved* (" + projectName + ") - Maraflow V" + ver;
        }
        String star = dirty ? "*" : "";
        return projectName + star + " (" + projectFile.getParent() + ") - Maraflow V" + ver;
    }

    public String formatEditorPanelTitle() {
        String filePart = (projectFile != null) ? projectFile.getName() : (projectName + ".mfl");
        return "Project - " + filePart + (dirty ? " *" : "");
    }

    public String getProjectName() {
        return projectName;
    }

    public void setProjectName(String projectName) {
        this.projectName = (projectName == null || projectName.isBlank()) ? "Untitled" : projectName.trim();
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author == null ? "" : author.trim();
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
    }

    public File getProjectFile() {
        return projectFile;
    }

    public void setProjectFile(File projectFile) {
        this.projectFile = projectFile;
        if (projectFile != null) {
            String n = projectFile.getName();
            int dot = n.lastIndexOf('.');
            this.projectName = (dot > 0) ? n.substring(0, dot) : n;
        }
    }

    public boolean isDirty() {
        return dirty;
    }

    public boolean isProtectedProject() {
        return protectedProject;
    }

    public void setProtectedProject(boolean protectedProject) {
        this.protectedProject = protectedProject;
    }

    public String getProtectedOwnerMachine() {
        return protectedOwnerMachine;
    }

    public void setProtectedOwnerMachine(String machineId) {
        this.protectedOwnerMachine = machineId;
    }

    /** The history of a protected project, oldest first. Empty for normal projects. */
    public List<AuditEntry> getAuditTrail() {
        return auditTrail;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public String getTargetPlatform() {
        return targetPlatform;
    }

    public void setTargetPlatform(String targetPlatform) {
        this.targetPlatform = normalizeTargetPlatform(targetPlatform);
    }

    public static String normalizeTargetPlatform(String platform) {
        if (platform == null || platform.isBlank() || platform.startsWith("STM32F407-Maraflow")) {
            return "Duino - S";
        }
        return platform.trim();
    }

    public int getDefaultThreadId() {
        return defaultThreadId;
    }

    public void setDefaultThreadId(int defaultThreadId) {
        this.defaultThreadId = Math.clamp(defaultThreadId, 1, 5);
    }

    public IecLanguage getPrimaryLanguage() {
        return primaryLanguage;
    }

    public void setPrimaryLanguage(IecLanguage primaryLanguage) {
        this.primaryLanguage = (primaryLanguage == null) ? IecLanguage.FBD : primaryLanguage;
    }

    public EStopConfig getEStopConfig() {
        return eStopConfig;
    }

    public UnitConfig getUnitConfig() {
        return unitConfig;
    }

    public ScopeConfig getScopeConfig() {
        return scopeConfig;
    }

    public List<Page> getPages() {
        return pages;
    }

    public Map<String, DataType> getSymbolicTags() {
        return symbolicTags;
    }

    public Map<String, String> getSymbolicTagDescriptions() {
        return symbolicTagDescriptions;
    }

    public void putSymbolicTag(String name, DataType type, String description) {
        if (name == null || name.isBlank()) return;
        String clean = name.trim();
        symbolicTags.put(clean, type == null ? DataType.BOOL : type);
        symbolicTagDescriptions.put(clean, description == null ? "" : description.trim());
    }

    public enum PinDriverKind {
        NONE, WIRE, VISUAL_BUTTON, MODBUS
    }

    public record PinDriverInfo(PinDriverKind kind, String label) {
        public boolean isDriven() { return kind != PinDriverKind.NONE; }
    }

    /**
     * Returns the exclusive driver of a block's input pin (1-driver mutex: Wire, Visual Button, or Modbus MCO/MHR).
     */
    public PinDriverInfo getInputPinDriver(Page page, BlockInstance block, int pinIndex) {
        if (page == null || block == null || pinIndex < 0 || pinIndex >= block.getInputs().size()) {
            return new PinDriverInfo(PinDriverKind.NONE, "");
        }
        for (Wire w : page.getWires()) {
            if (block.getId().equals(w.getTargetBlockId()) && w.getTargetPinIndex() == pinIndex) {
                return new PinDriverInfo(PinDriverKind.WIRE, w.getNetName());
            }
        }
        String pinRef = block.getName() + "." + block.getInputs().get(pinIndex).getShortName();
        for (GraphicElement ge : page.getGraphics()) {
            if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON
                    && !ge.getBoundTargetPin().isBlank()
                    && ge.getBoundTargetPin().equalsIgnoreCase(pinRef)) {
                String lbl = (ge.getText() == null || ge.getText().isBlank()) ? "BTN" : ge.getText().trim();
                return new PinDriverInfo(PinDriverKind.VISUAL_BUTTON, lbl);
            }
        }
        for (UnitConfig.ModbusSlaveEntry e : unitConfig.getModbusSlaveMap()) {
            boolean isWriter = (e.getTable() == UnitConfig.ModbusTable.COIL)
                    || (e.getTable() == UnitConfig.ModbusTable.HOLDING_REGISTER && !e.isReadOnly());
            if (isWriter && e.getTargetRef().equalsIgnoreCase(pinRef)) {
                return new PinDriverInfo(PinDriverKind.MODBUS, e.getTable().formatAddress(e.getModbusAddr()));
            }
        }
        return new PinDriverInfo(PinDriverKind.NONE, "");
    }

    /**
     * Returns all Modbus Slave addresses (e.g. MDI0, MIR2) reading from a block's output pin.
     */
    public List<String> getOutputPinModbusTags(BlockInstance block, int pinIndex) {
        List<String> tags = new ArrayList<>();
        if (block == null || pinIndex < 0 || pinIndex >= block.getOutputs().size()) {
            return tags;
        }
        String pinRef = block.getName() + "." + block.getOutputs().get(pinIndex).getShortName();
        for (UnitConfig.ModbusSlaveEntry e : unitConfig.getModbusSlaveMap()) {
            if (e.getTargetRef().equalsIgnoreCase(pinRef)) {
                tags.add(e.getTable().formatAddress(e.getModbusAddr()));
            }
        }
        return tags;
    }
}
