package cz.maramat.compiler;

import cz.maramat.compiler.Problem.Location;
import cz.maramat.compiler.Problem.Severity;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.model.Wire;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.params.ParamKind;
import cz.maramat.model.params.ParamSpec;
import cz.maramat.sim.StInterpreter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Checks a project for mistakes the compiler accepts but the hardware does not: parameters out of
 * range, two owners of one pin, devices sharing a bus address, firmware resource pools that run
 * out, and blocks that should exist only once. Cheap enough to run after every edit.
 */
public final class ProjectChecker {

    /** Firmware pool sizes from mara_vm.h and the encoder table in plc_hal.c. */
    static final int MAX_PID = 16;
    static final int MAX_STEPPER_AXES = 4;
    static final int MAX_ENCODERS = 4;
    static final int MAX_MOVING_AVG = 8;
    static final int MAX_ARRAYS = 8;
    static final int MAX_RETENTIVE_SLOTS = 64;
    static final int MAX_BOOL_SLOTS = 2048;
    static final int MAX_INT_SLOTS = 1024;
    static final int MAX_LONG_SLOTS = 256;
    static final int MAX_FLOAT_SLOTS = 1024;
    static final int MAX_STATE_SLOTS = 512;
    static final int MAX_REST_SLOTS = 4;
    static final int MAX_REST_URL_BYTES = 128;
    static final int MAX_REST_KEY_BYTES = 32;
    static final int MAX_MODBUS_RTU_REQUESTS = 16;

    private static final Set<String> STUB_BLOCKS = Set.of(
            "Comm.ModbusTCP.MbTcpRead",
            "Comm.ModbusTCP.MbTcpWrite",
            "Comm.I2C.I2CRead",
            "Comm.I2C.I2CWrite",
            "Comm.SPI.SPITransfer"
    );

    /** Blocks that drive shared hardware and misbehave when placed more than once. */
    private static final Map<String, String> SINGLE_INSTANCE = Map.of(
            "Main.Safety.EStop", "Only one E-Stop block should supervise the machine; more of them race on the trip state.");

    private static final Set<String> I2C_SENSORS = Set.of("Comm.I2C.TMP75", "Comm.I2C.BME280", "Comm.I2C.SHT40");
    private static final Set<String> I2C_GENERIC = Set.of("Comm.I2C.I2CRead", "Comm.I2C.I2CWrite");

    /** ST validation is the slow part; reuse the last result while the code is unchanged. */
    private static final Map<String, List<StInterpreter.Diagnostic>> ST_CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<StInterpreter.Diagnostic>> e) {
            return size() > 32;
        }
    };

    private ProjectChecker() {
    }

    public static List<Problem> check(Project project) {
        List<Problem> out = new ArrayList<>();
        if (project == null) return out;
        List<Placed> allBlocks = new ArrayList<>();
        for (Page page : project.getPages()) {
            for (BlockInstance b : page.getAllBlockInstances()) allBlocks.add(new Placed(page.getName(), b));
        }
        List<Placed> runtimeBlocks = expandRuntimeBlocks(project);
        for (Page page : project.getPages()) {
            checkNames(page, out);
            checkWires(page, out);
            checkSt(page, out);
            checkLadderCoils(page, out);
        }
        checkDuplicateIdsAndCrossPageNames(project, out);
        checkStubBlocks(runtimeBlocks, out);
        checkParams(allBlocks, out);
        checkPins(project, runtimeBlocks, out);
        checkSingleInstance(runtimeBlocks, out);
        checkCh455g(runtimeBlocks, out);
        checkPools(runtimeBlocks, out);
        checkArrays(runtimeBlocks, out);
        checkRetentiveSlots(runtimeBlocks, out);
        checkI2c(runtimeBlocks, out);
        checkOneWire(runtimeBlocks, out);
        checkInterrupts(runtimeBlocks, out);
        checkEncoders(runtimeBlocks, out);
        checkRegisterWriters(runtimeBlocks, out);
        checkModbusWriters(runtimeBlocks, out);
        checkModbusRtuRequests(runtimeBlocks, out);
        checkRest(runtimeBlocks, out);
        checkVmLimits(project, out);
        out.sort(Comparator.comparing(Problem::severity));
        return out;
    }

    private static List<Placed> expandRuntimeBlocks(Project project) {
        Map<String, Page> macroByName = new HashMap<>();
        for (Page p : project.getPages()) {
            if (!p.isMacro()) continue;
            String clean = p.getName().startsWith("*") ? p.getName().substring(1).trim() : p.getName().trim();
            macroByName.put(clean.toLowerCase(Locale.ROOT), p);
        }
        List<Placed> out = new ArrayList<>();
        for (Page p : project.getPages()) {
            if (p.isMacro()) continue;
            for (BlockInstance b : p.getAllBlockInstances()) {
                expandBlock(p.getName(), b, macroByName, new LinkedHashSet<>(), out);
            }
        }
        return out;
    }

    private static void expandBlock(String pageName, BlockInstance b, Map<String, Page> macroByName,
                                    Set<String> stack, List<Placed> out) {
        String defId = b.getDefinitionId();
        if (defId != null && defId.startsWith("Macro.User.")) {
            String macroName = defId.substring("Macro.User.".length()).trim().toLowerCase(Locale.ROOT);
            Page macroPage = macroByName.get(macroName);
            if (macroPage != null && macroPage.getLanguage() == IecLanguage.FBD && stack.add(macroName)) {
                try {
                    for (BlockInstance mb : macroPage.getAllBlockInstances()) {
                        if ("Macro.MacroIn".equals(mb.getDefinitionId()) || "Macro.MacroOut".equals(mb.getDefinitionId())) {
                            continue;
                        }
                        expandBlock(pageName, mb, macroByName, stack, out);
                    }
                } finally {
                    stack.remove(macroName);
                }
                return;
            }
        }
        out.add(new Placed(pageName, b));
    }

    private record Placed(String page, BlockInstance block) {
        Location loc() {
            return Location.block(page, block);
        }

        String id() {
            return block.getDefinitionId();
        }

        String prop(String key) {
            return BlockParams.valuesWithDefaults(block).getOrDefault(key, "");
        }
    }

    // ------------------------------------------------------------------ structure

    private static void checkNames(Page page, List<Problem> out) {
        Map<String, List<BlockInstance>> byName = new LinkedHashMap<>();
        for (BlockInstance b : page.getAllBlockInstances()) {
            byName.computeIfAbsent(b.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(b);
        }
        for (List<BlockInstance> same : byName.values()) {
            if (same.size() < 2) continue;
            out.add(new Problem(Severity.ERROR, "Names",
                    same.size() + " blocks are named " + same.getFirst().getName() + "; references to it are ambiguous.",
                    same.stream().map(b -> Location.block(page.getName(), b)).toList()));
        }
    }

    private static void checkWires(Page page, List<Problem> out) {
        for (Wire w : page.getWires()) {
            BlockInstance src = page.findBlockById(w.getSourceBlockId());
            BlockInstance dst = page.findBlockById(w.getTargetBlockId());
            boolean broken = src == null || dst == null
                    || w.getSourcePinIndex() >= src.getOutputs().size()
                    || w.getTargetPinIndex() >= dst.getInputs().size();
            if (!broken) continue;
            List<Location> locs = new ArrayList<>();
            if (src != null) locs.add(Location.block(page.getName(), src));
            if (dst != null) locs.add(Location.block(page.getName(), dst));
            if (locs.isEmpty()) locs.add(new Location(page.getName(), null, null, 0));
            out.add(new Problem(Severity.ERROR, "Wiring",
                    "Wire " + w.getNetName() + " ends on a pin that no longer exists.", locs));
        }
    }

    private static void checkSt(Page page, List<Problem> out) {
        if (page.getLanguage() != IecLanguage.ST) return;
        String code = page.getStCode();
        if (code == null || code.isBlank()) return;
        StringBuilder key = new StringBuilder(code);
        for (StVariable v : page.getStVariables()) key.append('\u0000').append(v.getName()).append(':').append(v.getDataType());
        List<StInterpreter.Diagnostic> diags;
        synchronized (ST_CACHE) {
            diags = ST_CACHE.get(key.toString());
        }
        if (diags == null) {
            diags = StInterpreter.validate(code, page.getStVariables());
            synchronized (ST_CACHE) {
                ST_CACHE.put(key.toString(), diags);
            }
        }
        for (StInterpreter.Diagnostic d : diags) {
            out.add(new Problem(Severity.ERROR, "Structured Text", d.message(),
                    List.of(new Location(page.getName(), null, null, Math.max(1, d.line())))));
        }
        checkStLoopFuel(page, code, out);
    }

    private static void checkStLoopFuel(Page page, String code, List<Problem> out) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)\\bFOR\\s+[A-Z_][A-Z0-9_]*\\s*:=\\s*(-?\\d+)\\s+TO\\s+(-?\\d+)(?:\\s+BY\\s+(-?\\d+))?\\s+DO\\b")
                .matcher(code);
        while (m.find()) {
            try {
                long from = Long.parseLong(m.group(1));
                long to = Long.parseLong(m.group(2));
                long step = m.group(3) != null ? Long.parseLong(m.group(3)) : 1L;
                if (step == 0) continue;
                long iters = ((to - from) / step) + 1;
                if (iters > 4096) {
                    out.add(new Problem(Severity.WARNING, "Structured Text",
                            "FOR loop runs ~" + iters + " iterations, exceeding the PLC limit of 4096 backward jumps per scan (will FAULT the PLC).",
                            List.of(new Location(page.getName(), null, null, 1))));
                }
            } catch (NumberFormatException ignored) {}
        }
    }

    private static void checkLadderCoils(Page page, List<Problem> out) {
        if (page.getLanguage() != IecLanguage.LD) return;
        Map<String, List<LadderElement>> writers = new LinkedHashMap<>();
        for (LadderRung r : page.getRungs()) {
            for (LadderElement el : coilsOf(r)) {
                LadderElement.Kind k = el.getKind();
                if (k != LadderElement.Kind.NORMAL_COIL && k != LadderElement.Kind.NEGATED_COIL) continue;
                String op = el.getOperand();
                if (op == null || op.isBlank()) continue;
                writers.computeIfAbsent(op.trim().toUpperCase(Locale.ROOT), x -> new ArrayList<>()).add(el);
            }
        }
        List<Location> missing = new ArrayList<>();
        for (LadderRung r : page.getRungs()) {
            for (LadderElement el : r.allElements()) {
                if (el.getKind().isBox()) continue;
                boolean blank = el.getOperand() == null || el.getOperand().isBlank();
                if (el.getKind() == LadderElement.Kind.ANALOG_COIL) {
                    blank |= el.getSourceOperand() == null || el.getSourceOperand().isBlank();
                }
                if (blank) missing.add(new Location(page.getName(), el.getId(), el.getKind().getDisplayName(), 0));
            }
        }
        if (!missing.isEmpty()) {
            out.add(new Problem(Severity.ERROR, "Ladder",
                    missing.size() == 1 ? "A ladder element has no operand." : missing.size() + " ladder elements have no operand.",
                    missing));
        }
        for (Map.Entry<String, List<LadderElement>> e : writers.entrySet()) {
            if (e.getValue().size() < 2) continue;
            out.add(new Problem(Severity.WARNING, "Ladder",
                    e.getValue().size() + " coils write " + e.getKey() + "; only the last network wins.",
                    e.getValue().stream().map(el -> new Location(page.getName(), el.getId(), e.getKey(), 0)).toList()));
        }
    }

    static List<LadderElement> coilsOf(LadderRung r) {
        return r.coils();
    }

    // ------------------------------------------------------------------ parameters and pins

    private static void checkParams(List<Placed> blocks, List<Problem> out) {
        for (Placed p : blocks) {
            Map<String, String> values = BlockParams.valuesWithDefaults(p.block());
            for (ParamSpec s : BlockParams.specsFor(p.block())) {
                if (!values.containsKey(s.key())) continue;
                if (s.enabledByKey() != null && !s.isEnabledBy(values.get(s.enabledByKey()))) continue;
                String err = BlockParams.validate(s, values.get(s.key()), values);
                if (err != null) {
                    out.add(new Problem(Severity.ERROR, "Parameters",
                            p.block().getName() + " " + s.label() + ": " + err, List.of(p.loc())));
                }
            }
        }
    }

    private static void checkPins(Project project, List<Placed> blocks, List<Problem> out) {
        Map<BlockInstance, String> pageOf = new HashMap<>();
        for (Placed p : blocks) pageOf.put(p.block(), p.page());
        Map<String, List<BlockParams.PinUse>> usage = BlockParams.pinUsage(project);
        // Ladder coils on board outputs drive the pin as well.
        Map<String, List<Location>> coilDrivers = new LinkedHashMap<>();
        for (Page page : project.getPages()) {
            if (page.getLanguage() != IecLanguage.LD) continue;
            for (LadderRung r : page.getRungs()) {
                for (LadderElement el : coilsOf(r)) {
                    String phys = BlockParams.physicalPin(el.getOperand());
                    if (phys == null || !el.getOperand().trim().toUpperCase(Locale.ROOT).startsWith("DO")) continue;
                    coilDrivers.computeIfAbsent(phys, k -> new ArrayList<>())
                            .add(new Location(page.getName(), el.getId(), el.getOperand(), 0));
                }
            }
        }
        Set<String> pins = new LinkedHashSet<>(usage.keySet());
        pins.addAll(coilDrivers.keySet());
        for (String pin : pins) {
            List<BlockParams.PinUse> uses = usage.getOrDefault(pin, List.of());
            List<Location> coils = coilDrivers.getOrDefault(pin, List.of());
            // Several coils on one output are reported by the ladder check.
            boolean ladderOnly = uses.isEmpty();
            if (ladderOnly) continue;
            int users = uses.size() + (coils.isEmpty() ? 0 : 1);
            if (users < 2) continue;
            boolean drives = !coils.isEmpty() || uses.stream().anyMatch(BlockParams.PinUse::drives);
            if (!drives) continue;
            if (coils.isEmpty() && isSharedBus(uses)) continue;
            List<Location> locs = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (BlockParams.PinUse u : uses) {
                locs.add(Location.block(pageOf.getOrDefault(u.block(), ""), u.block()));
                names.add(u.block().getName());
            }
            for (Location c : coils) {
                locs.add(c);
                names.add("a ladder coil");
            }
            out.add(new Problem(Severity.ERROR, "Pins",
                    pin + " is claimed by " + joinNames(names) + "; a pin can have only one owner when any of them drives it.",
                    dedupe(locs)));
        }
    }

    /** One-wire and software I2C lines are buses: several blocks of the same kind may share them. */
    private static boolean isSharedBus(List<BlockParams.PinUse> uses) {
        String key = uses.getFirst().key();
        if (!key.equals("OneWirePin") && !key.equals("SclPin") && !key.equals("SdaPin")) return false;
        String def = uses.getFirst().block().getDefinitionId();
        for (BlockParams.PinUse u : uses) {
            if (!u.key().equals(key) || !u.block().getDefinitionId().equals(def)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ hardware resources

    private static void checkDuplicateIdsAndCrossPageNames(Project project, List<Problem> out) {
        Map<String, List<Location>> byId = new LinkedHashMap<>();
        for (Page page : project.getPages()) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                if (b.getId() != null) {
                    byId.computeIfAbsent(b.getId(), k -> new ArrayList<>()).add(Location.block(page.getName(), b));
                }
            }
        }
        for (Map.Entry<String, List<Location>> e : byId.entrySet()) {
            if (e.getValue().size() > 1) {
                out.add(new Problem(Severity.ERROR, "Structure",
                        "Duplicate block ID detected across pages (duplicate/import); re-creating or saving may miswire blocks.",
                        e.getValue()));
            }
        }
    }

    private static void checkStubBlocks(List<Placed> blocks, List<Problem> out) {
        for (Placed p : blocks) {
            if (STUB_BLOCKS.contains(p.id())) {
                out.add(new Problem(Severity.ERROR, "Hardware",
                        p.block().getTypeName() + " (" + p.block().getName() + ") is not implemented in the PLC firmware and will do nothing.",
                        List.of(p.loc())));
            }
        }
    }

    private static void checkArrays(List<Placed> blocks, List<Problem> out) {
        Map<String, List<Location>> byName = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!"Main.Arrays.ArrayRead".equals(p.id()) && !"Main.Arrays.ArrayWrite".equals(p.id())) continue;
            String name = p.prop("ArrayName").trim().toUpperCase(Locale.ROOT);
            if (!name.isEmpty()) {
                byName.computeIfAbsent(name, k -> new ArrayList<>()).add(p.loc());
            }
        }
        if (byName.size() > MAX_ARRAYS) {
            List<Location> extraLocs = byName.values().stream().skip(MAX_ARRAYS).flatMap(List::stream).toList();
            out.add(new Problem(Severity.ERROR, "Hardware",
                    "The PLC supports at most " + MAX_ARRAYS + " distinct arrays (" + byName.size() + " used); extra arrays share array 7.",
                    dedupe(extraLocs)));
        }
    }

    private static void checkRetentiveSlots(List<Placed> blocks, List<Problem> out) {
        Map<Integer, Map<String, List<Location>>> bySlot = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!"Main.Execution.ReadReg".equals(p.id()) && !"Main.Execution.WriteReg".equals(p.id())) continue;
            if (!"true".equalsIgnoreCase(p.prop("RetentiveEeprom"))) continue;
            String regName = p.prop("RegisterName").trim().toUpperCase(Locale.ROOT);
            String digits = regName.replaceAll("[^0-9]", "");
            int slotId = 0;
            if (!digits.isEmpty()) {
                try { slotId = Integer.parseInt(digits); } catch (NumberFormatException ignored) {}
            }
            if (slotId < 0 || slotId >= MAX_RETENTIVE_SLOTS) {
                out.add(new Problem(Severity.ERROR, "Registers",
                        "Retentive register '" + regName + "' maps to EEPROM slot " + slotId + ", which is outside 0..63 and will not be retained.",
                        List.of(p.loc())));
                continue;
            }
            bySlot.computeIfAbsent(slotId, k -> new LinkedHashMap<>())
                    .computeIfAbsent(regName, k -> new ArrayList<>()).add(p.loc());
        }
        for (Map.Entry<Integer, Map<String, List<Location>>> e : bySlot.entrySet()) {
            if (e.getValue().size() > 1) {
                List<Location> locs = e.getValue().values().stream().flatMap(List::stream).toList();
                out.add(new Problem(Severity.ERROR, "Registers",
                        "Retentive registers " + joinNames(new ArrayList<>(e.getValue().keySet()))
                                + " share EEPROM slot " + e.getKey() + " (derived from digits in the register name).",
                        dedupe(locs)));
            }
        }
    }

    private static void checkVmLimits(Project project, List<Problem> out) {
        MflwEmitter.EmittedProgram prog = MflwEmitter.emit(project);
        MflwEmitter.ResourceCounts rc = prog.resources();
        if (prog.image().length > cz.maramat.vm.NativeMaraVm.MAX_IMAGE_BYTES) {
            out.add(new Problem(Severity.ERROR, "Hardware",
                    "Compiled bytecode image (" + prog.image().length + " B) exceeds the PLC limit of "
                            + cz.maramat.vm.NativeMaraVm.MAX_IMAGE_BYTES + " B.",
                    List.of()));
        }
        if (rc.boolSlots() > MAX_BOOL_SLOTS) {
            out.add(new Problem(Severity.ERROR, "Hardware", "BOOL slots (" + rc.boolSlots() + ") exceed PLC limit (" + MAX_BOOL_SLOTS + ").", List.of()));
        }
        if (rc.intSlots() > MAX_INT_SLOTS) {
            out.add(new Problem(Severity.ERROR, "Hardware", "INT slots (" + rc.intSlots() + ") exceed PLC limit (" + MAX_INT_SLOTS + ").", List.of()));
        }
        if (rc.longSlots() > MAX_LONG_SLOTS) {
            out.add(new Problem(Severity.ERROR, "Hardware", "LONG slots (" + rc.longSlots() + ") exceed PLC limit (" + MAX_LONG_SLOTS + ").", List.of()));
        }
        if (rc.floatSlots() > MAX_FLOAT_SLOTS) {
            out.add(new Problem(Severity.ERROR, "Hardware", "FLOAT slots (" + rc.floatSlots() + ") exceed PLC limit (" + MAX_FLOAT_SLOTS + ").", List.of()));
        }
        if (rc.stateSlots() > MAX_STATE_SLOTS) {
            out.add(new Problem(Severity.ERROR, "Hardware", "VM state slots (" + rc.stateSlots() + ") exceed PLC limit (" + MAX_STATE_SLOTS + ").", List.of()));
        }
    }

    private static void checkSingleInstance(List<Placed> blocks, List<Problem> out) {
        for (Map.Entry<String, String> e : SINGLE_INSTANCE.entrySet()) {
            List<Placed> found = blocks.stream().filter(p -> p.id().equals(e.getKey())).toList();
            if (found.size() < 2) continue;
            out.add(new Problem(Severity.WARNING, "Hardware", e.getValue(), found.stream().map(Placed::loc).toList()));
        }
    }

    private static void checkCh455g(List<Placed> blocks, List<Problem> out) {
        List<Placed> found = blocks.stream().filter(p -> p.id().equals("IO.CH455G")).toList();
        if (found.size() < 2) return;
        Set<String> pinPairs = new LinkedHashSet<>();
        for (Placed p : found) {
            pinPairs.add(BlockParams.physicalPin(p.prop("SclPin")) + "|" + BlockParams.physicalPin(p.prop("SdaPin")));
        }
        if (pinPairs.size() > 1) {
            out.add(new Problem(Severity.ERROR, "Hardware",
                    "Multiple CH455G display blocks use different pins; the PLC firmware has one CH455G driver instance.",
                    found.stream().map(Placed::loc).toList()));
        } else {
            out.add(new Problem(Severity.WARNING, "Hardware",
                    "Only one CH455G display driver should run; more of them interleave their scans and the digits ghost.",
                    found.stream().map(Placed::loc).toList()));
        }
    }

    private static void checkPools(List<Placed> blocks, List<Problem> out) {
        pool(blocks, out, p -> p.id().equals("Math.PID"), MAX_PID, "PID controllers");
        pool(blocks, out, p -> p.id().equals("IO.StepperCoil") || p.id().equals("IO.StepperStepDir"), MAX_STEPPER_AXES, "stepper axes");
        pool(blocks, out, p -> p.id().equals("IO.Encoder"), MAX_ENCODERS, "encoders");
        pool(blocks, out, p -> p.id().equals("Main.Filters.MovingAvg"), MAX_MOVING_AVG, "moving averages");
        pool(blocks, out, p -> p.id().equals("Comm.REST.RestGet") || p.id().equals("Comm.REST.RestPost"), MAX_REST_SLOTS, "REST blocks");
    }

    private static void pool(List<Placed> blocks, List<Problem> out, java.util.function.Predicate<Placed> match, int max, String what) {
        List<Placed> found = blocks.stream().filter(match).toList();
        if (found.size() <= max) return;
        List<Placed> extra = found.subList(max, found.size());
        out.add(new Problem(Severity.ERROR, "Hardware",
                "The PLC runs at most " + max + " " + what + "; " + joinNames(extra.stream().map(p -> p.block().getName()).toList())
                        + (extra.size() == 1 ? " shares" : " share") + " the last one and will not work.",
                extra.stream().map(Placed::loc).toList()));
    }

    private static void checkI2c(List<Placed> blocks, List<Problem> out) {
        Map<Integer, List<Placed>> byAddr = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!I2C_SENSORS.contains(p.id()) && !I2C_GENERIC.contains(p.id())) continue;
            String raw = p.prop("DeviceAddressHex").trim();
            Integer a = BlockParams.parseHex(raw.isEmpty() ? "" : raw.split("\\s+")[0]);
            if (a != null) {
                if (I2C_SENSORS.contains(p.id()) && !isSupportedSensorAddress(p.id(), a)) {
                    out.add(new Problem(Severity.ERROR, "I2C",
                            p.block().getName() + " (" + p.block().getTypeName() + ") does not support I2C address "
                                    + String.format("0x%02X", a) + "; supported addresses: "
                                    + supportedAddressesLabel(p.id()) + ".",
                            List.of(p.loc())));
                }
                byAddr.computeIfAbsent(a, k -> new ArrayList<>()).add(p);
            }
        }
        for (Map.Entry<Integer, List<Placed>> e : byAddr.entrySet()) {
            List<Placed> on = e.getValue();
            List<Placed> sensors = on.stream().filter(p -> I2C_SENSORS.contains(p.id())).toList();
            if (sensors.isEmpty()) continue;
            String addr = String.format("0x%02X", e.getKey());
            Set<String> types = sensors.stream().map(Placed::id).collect(Collectors.toSet());
            if (types.size() > 1) {
                out.add(new Problem(Severity.ERROR, "I2C",
                        "Different devices share I2C address " + addr + ": " + typeNames(sensors) + ". Change the address strap on one of them.",
                        on.stream().map(Placed::loc).toList()));
            } else if (sensors.size() > 1) {
                out.add(new Problem(Severity.WARNING, "I2C",
                        sensors.size() + " blocks read the same " + sensors.getFirst().block().getTypeName() + " at " + addr
                                + "; each read restarts the conversion, so use one block and wire its outputs.",
                        sensors.stream().map(Placed::loc).toList()));
            }
            List<Placed> generic = on.stream().filter(p -> I2C_GENERIC.contains(p.id())).toList();
            if (!generic.isEmpty()) {
                List<Placed> all = new ArrayList<>(sensors);
                all.addAll(generic);
                out.add(new Problem(Severity.WARNING, "I2C",
                        "Raw I2C access to " + addr + " also reaches the " + sensors.getFirst().block().getTypeName()
                                + " there and can disturb its readings.",
                        all.stream().map(Placed::loc).toList()));
            }
        }
    }

    private static void checkOneWire(List<Placed> blocks, List<Problem> out) {
        Map<String, List<Placed>> byDevice = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!p.id().equals("Comm.DS18B20.DS18B20Read")) continue;
            String pin = BlockParams.physicalPin(p.prop("OneWirePin"));
            String rom = p.prop("RomAddress").trim().toUpperCase(Locale.ROOT);
            byDevice.computeIfAbsent(pin + "|" + rom, k -> new ArrayList<>()).add(p);
        }
        for (List<Placed> same : byDevice.values()) {
            if (same.size() < 2) continue;
            out.add(new Problem(Severity.WARNING, "1-Wire",
                    same.size() + " blocks read the same DS18B20 on " + same.getFirst().prop("OneWirePin")
                            + "; each read starts a new conversion, so use one block and wire its outputs.",
                    same.stream().map(Placed::loc).toList()));
        }
    }

    /** The STM32 has 16 interrupt lines, one per pin number, shared by all ports. */
    private static void checkInterrupts(List<Placed> blocks, List<Problem> out) {
        Map<Integer, List<Placed>> byLine = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!p.id().equals("Main.Execution.Interrupt")) continue;
            String mcu = BlockParams.mcuPin(p.prop("InterruptSource"));
            if (mcu == null || mcu.length() < 3) continue;
            try {
                byLine.computeIfAbsent(Integer.parseInt(mcu.substring(2)), k -> new ArrayList<>()).add(p);
            } catch (NumberFormatException ignored) {
                // Not a port pin.
            }
        }
        for (List<Placed> on : byLine.values()) {
            if (on.size() < 2) continue;
            Set<String> pins = on.stream().map(p -> BlockParams.physicalPin(p.prop("InterruptSource"))).collect(Collectors.toSet());
            if (pins.size() > 1) {
                out.add(new Problem(Severity.ERROR, "Interrupts",
                        joinNames(on.stream().map(p -> p.prop("InterruptSource")).distinct().toList())
                                + " share one interrupt line on the chip; only one of them can be captured.",
                        on.stream().map(Placed::loc).toList()));
                continue;
            }
            Set<String> configs = on.stream().map(p -> p.prop("TriggerEdge") + "|" + p.prop("CaptureMode")).collect(Collectors.toSet());
            out.add(new Problem(configs.size() > 1 ? Severity.ERROR : Severity.WARNING, "Interrupts",
                    configs.size() > 1
                            ? on.size() + " interrupt blocks on " + on.getFirst().prop("InterruptSource")
                              + " use different edges or modes and reconfigure the input on every scan."
                            : on.size() + " interrupt blocks capture " + on.getFirst().prop("InterruptSource")
                              + " and share one latch; a reset in one clears the other.",
                    on.stream().map(Placed::loc).toList()));
        }
    }

    private static void checkEncoders(List<Placed> blocks, List<Problem> out) {
        for (Placed p : blocks) {
            if (!p.id().equals("IO.Encoder")) continue;
            if (p.prop("EncMode").toUpperCase(Locale.ROOT).startsWith("SW")) continue;
            String a = BlockParams.physicalPin(p.prop("PinA"));
            String b = BlockParams.physicalPin(p.prop("PinB"));
            boolean hw = ("DIO4".equals(a) && "DIO5".equals(b)) || ("DIO9".equals(a) && "DIO10".equals(b));
            if (hw) continue;
            out.add(new Problem(Severity.WARNING, "Hardware",
                    p.block().getName() + " asks for hardware counting, which needs inputs 4 and 5 or 9 and 10; on these inputs it counts in software and misses fast edges.",
                    List.of(p.loc())));
        }
    }

    private static void checkRegisterWriters(List<Placed> blocks, List<Problem> out) {
        Map<String, List<Placed>> writers = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!p.id().equals("Main.Execution.WriteReg")) continue;
            String reg = p.prop("RegisterName").trim();
            if (!reg.isEmpty()) writers.computeIfAbsent(reg.toUpperCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
        }
        for (List<Placed> w : writers.values()) {
            if (w.size() < 2) continue;
            out.add(new Problem(Severity.WARNING, "Registers",
                    w.size() + " blocks write register " + w.getFirst().prop("RegisterName") + "; the last one in execution order wins.",
                    w.stream().map(Placed::loc).toList()));
        }
    }

    private static void checkModbusWriters(List<Placed> blocks, List<Problem> out) {
        Map<String, List<Placed>> writers = new LinkedHashMap<>();
        Function<Placed, String> key = p -> p.id() + "|" + p.prop("RemoteIP") + "|" + p.prop("SlaveId") + "|"
                + p.prop("RegisterType") + "|" + p.prop("RegisterAddress");
        for (Placed p : blocks) {
            if (!p.id().equals("Comm.ModbusRTU.MbRtuWrite") && !p.id().equals("Comm.ModbusTCP.MbTcpWrite")) continue;
            writers.computeIfAbsent(key.apply(p), k -> new ArrayList<>()).add(p);
        }
        for (Map.Entry<String, List<Placed>> e : writers.entrySet()) {
            List<Placed> w = e.getValue();
            if (w.size() < 2) continue;
            Placed f = w.getFirst();
            out.add(new Problem(Severity.WARNING, "Modbus",
                    w.size() + " blocks write register " + f.prop("RegisterAddress") + " of slave " + f.prop("SlaveId")
                            + "; they overwrite each other.",
                    w.stream().map(Placed::loc).toList()));
        }
    }

    private static void checkModbusRtuRequests(List<Placed> blocks, List<Problem> out) {
        Map<String, List<Location>> byRequest = new LinkedHashMap<>();
        for (Placed p : blocks) {
            if (!"Comm.ModbusRTU.MbRtuRead".equals(p.id()) && !"Comm.ModbusRTU.MbRtuWrite".equals(p.id())) continue;
            boolean isWrite = "Comm.ModbusRTU.MbRtuWrite".equals(p.id());
            int slaveId = parseIntClamped(p.prop("SlaveId"), 1, 1, 247);
            int regType = parseModbusRegType(p.prop("RegisterType"));
            int regAddr = parseIntClamped(p.prop("RegisterAddress"), 0, 0, 65535);
            BlockInstance b = p.block();
            DataType valDt = isWrite
                    ? (b.getInputs().size() > 1 ? b.getInputs().get(1).getDataType() : DataType.INT)
                    : (b.getOutputs().isEmpty() ? DataType.INT : b.getOutputs().getFirst().getDataType());
            boolean is32Bit = (valDt == DataType.FLOAT || valDt == DataType.LONG);
            int descId = (slaveId & 0xFF) | ((regType & 0x03) << 8) | ((isWrite ? 1 : 0) << 10) | ((is32Bit ? 1 : 0) << 11);
            byRequest.computeIfAbsent(descId + ":" + regAddr, k -> new ArrayList<>()).add(p.loc());
        }
        if (byRequest.size() > MAX_MODBUS_RTU_REQUESTS) {
            List<Location> extraLocs = byRequest.values().stream().skip(MAX_MODBUS_RTU_REQUESTS).flatMap(List::stream).toList();
            out.add(new Problem(Severity.ERROR, "Modbus",
                    "The PLC supports at most " + MAX_MODBUS_RTU_REQUESTS + " distinct Modbus RTU master requests ("
                            + byRequest.size() + " configured).",
                    dedupe(extraLocs)));
        }
    }

    private static void checkRest(List<Placed> blocks, List<Problem> out) {
        for (Placed p : blocks) {
            if (!"Comm.REST.RestGet".equals(p.id()) && !"Comm.REST.RestPost".equals(p.id())) continue;
            int urlBytes = p.prop("EndpointUrl").trim().getBytes(StandardCharsets.UTF_8).length;
            if (urlBytes > MAX_REST_URL_BYTES) {
                out.add(new Problem(Severity.ERROR, "REST",
                        p.block().getName() + " Endpoint URL (" + urlBytes + " bytes) exceeds the PLC limit of "
                                + MAX_REST_URL_BYTES + " bytes and will be cut.",
                        List.of(p.loc())));
            }
            int keyBytes = p.prop("JsonKey").trim().getBytes(StandardCharsets.UTF_8).length;
            if (keyBytes > MAX_REST_KEY_BYTES) {
                out.add(new Problem(Severity.ERROR, "REST",
                        p.block().getName() + " JSON Key (" + keyBytes + " bytes) exceeds the PLC limit of "
                                + MAX_REST_KEY_BYTES + " bytes and will be cut.",
                        List.of(p.loc())));
            }
        }
    }

    private static boolean isSupportedSensorAddress(String defId, int addr) {
        return switch (defId) {
            case "Comm.I2C.SHT40" -> addr == 0x44 || addr == 0x45;
            case "Comm.I2C.TMP75" -> addr >= 0x48 && addr <= 0x4F;
            case "Comm.I2C.BME280" -> addr == 0x76 || addr == 0x77;
            default -> true;
        };
    }

    private static String supportedAddressesLabel(String defId) {
        return switch (defId) {
            case "Comm.I2C.SHT40" -> "0x44, 0x45";
            case "Comm.I2C.TMP75" -> "0x48..0x4F";
            case "Comm.I2C.BME280" -> "0x76, 0x77";
            default -> "";
        };
    }

    private static int parseIntClamped(String raw, int defVal, int minVal, int maxVal) {
        if (raw == null || raw.isBlank()) return defVal;
        try {
            return Math.clamp(Integer.parseInt(raw.trim()), minVal, maxVal);
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private static int parseModbusRegType(String raw) {
        if (raw == null) return 2;
        String u = raw.toUpperCase(Locale.ROOT);
        if (u.startsWith("MCO") || u.contains("COIL") || u.contains("0X")) return 0;
        if (u.startsWith("MDI") || u.contains("DISCRETE") || u.contains("1X")) return 1;
        if (u.startsWith("MIR") || u.contains("INPUT REG") || u.contains("3X")) return 3;
        return 2;
    }

    // ------------------------------------------------------------------ helpers

    private static String typeNames(List<Placed> ps) {
        return joinNames(ps.stream().map(p -> p.block().getTypeName() + " " + p.block().getName()).toList());
    }

    static String joinNames(List<String> names) {
        List<String> n = names.stream().filter(Objects::nonNull).distinct().toList();
        if (n.isEmpty()) return "";
        if (n.size() == 1) return n.getFirst();
        return String.join(", ", n.subList(0, n.size() - 1)) + " and " + n.getLast();
    }

    private static List<Location> dedupe(List<Location> locs) {
        return new ArrayList<>(new LinkedHashSet<>(locs));
    }
}
