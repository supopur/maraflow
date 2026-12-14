package cz.maramat.compiler;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.model.Wire;
import cz.maramat.vm.NativeMaraVm;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;

// Emits a valid MFLW v1 binary image and SlotSymbolTable for MaraVm (Java & STM32F407).
public final class MflwEmitter {

    public record ResourceCounts(
            int boolSlots,
            int intSlots,
            int longSlots,
            int floatSlots,
            int stateSlots,
            int pidCount,
            int movingAvgCount,
            int stepperCount,
            int encoderCount,
            int arrayCount
    ) {}

    public record EmittedProgram(
            byte[] image,
            Map<String, Integer> operandToSlot,
            Map<Integer, String> slotToOperand,
            ResourceCounts resources
    ) {
        public EmittedProgram(byte[] image, Map<String, Integer> operandToSlot, Map<Integer, String> slotToOperand) {
            this(image, operandToSlot, slotToOperand, new ResourceCounts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        }
    }

    private final int[] nextSlotIndex = new int[4];
    private int nextStateIdx = 0;
    private int nextMovAvgIdx = 0;
    private int nextPidIdx = 0;
    private int nextStepperIdx = 0;
    private int nextEncoderIdx = 0;
    private final Map<String, Integer> arrayNameToIdx = new LinkedHashMap<>();
    private final Map<String, Integer> regNameToSlot = new LinkedHashMap<>();
    private final Map<String, Integer> operandToSlot = new LinkedHashMap<>();
    private final Map<Integer, String> slotToOperand = new LinkedHashMap<>();
    private final List<InitEntry> initEntries = new ArrayList<>();
    private final Map<ConstKey, Integer> constPool = new HashMap<>();
    private final java.util.Set<String> emittedIoReads = new java.util.HashSet<>();
    private Project currentProject;
    private int currentIrefTid = 1;
    private boolean currentInMacro = false;

    private record InitEntry(int slotId, long rawBits) {}
    private record ConstKey(int vmType, long rawBits) {}

    private MflwEmitter() {}

    public static EmittedProgram emit(Project project) {
        return new MflwEmitter().build(project);
    }

    private EmittedProgram build(Project project) {
        this.currentProject = project;
        Page dedicatedEStop = project.findEStopPage();
        // 1. Allocate output slots for all FBD blocks and record symbol mappings
        Map<String, Integer> blockPinSlot = new HashMap<>();
        Map<String, Integer> irefThreadSlot = new HashMap<>();
        for (Page page : project.getPages()) {
            if (page.isMacro() || page.getLanguage() != IecLanguage.FBD) continue;
            boolean isEStopPage = (page == dedicatedEStop || page.isEStopPage());
            for (BlockInstance b : page.getAllBlockInstances()) {
                int tid = isEStopPage ? 0 : Math.clamp(b.getThreadId(), 1, 5);
                for (int i = 0; i < b.getOutputs().size(); i++) {
                    PinInstance out = b.getOutputs().get(i);
                    int slotId;
                    if (b.isInputRef() && i == 0 && !out.isNegated()) {
                        String ioCh = b.getIoRefLabel().trim().toUpperCase();
                        String cacheKey = tid + ":" + ioCh;
                        slotId = !ioCh.isBlank()
                                ? irefThreadSlot.computeIfAbsent(cacheKey, k -> allocSlot(out.getDataType()))
                                : allocSlot(out.getDataType());
                    } else {
                        slotId = allocSlot(out.getDataType());
                    }
                    String key = b.getName() + "." + out.getShortName();
                    blockPinSlot.put(b.getId() + ":OUT:" + i, slotId);
                    operandToSlot.put(key, slotId);
                    slotToOperand.putIfAbsent(slotId, key);
                    if (b.isInputRef()) {
                        String ioCh = b.getIoRefLabel();
                        if (!ioCh.isBlank()) {
                            operandToSlot.putIfAbsent(ioCh, slotId);
                        }
                    }

                    // Visual.Vars initial value
                    if (b.getDefinitionId().startsWith("Visual.Vars.")) {
                        String valStr = b.getCustomProperties().getOrDefault("CurrentValue", out.getConstantValue());
                        if (out.isNegated() && out.getDataType() == DataType.BOOL) {
                            double v = out.getDataType().toNumericValue(valStr);
                            valStr = (v == 0.0) ? "1" : "0";
                        }
                        addInitEntry(slotId, out.getDataType(), valStr);
                    } else if (out.isNegated() && out.getDataType() == DataType.BOOL) {
                        addInitEntry(slotId, DataType.BOOL, "1");
                    }
                }
            }
        }

        // 2. Index incoming wires per (targetBlockId, targetPinIndex)
        Map<String, Integer> wiredSourceSlot = new HashMap<>();
        for (Page page : project.getPages()) {
            if (page.isMacro() || page.getLanguage() != IecLanguage.FBD) continue;
            for (Wire w : page.getWires()) {
                Integer srcSlot = blockPinSlot.get(w.getSourceBlockId() + ":OUT:" + w.getSourcePinIndex());
                if (srcSlot != null) {
                    wiredSourceSlot.put(w.getTargetBlockId() + ":IN:" + w.getTargetPinIndex(), srcSlot);
                }
            }
        }

        // 3. Emit bytecode per thread (1..5)
        ByteArrayOutputStream[] threadStreams = new ByteArrayOutputStream[NativeMaraVm.THREAD_COUNT];
        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) {
            threadStreams[t] = new ByteArrayOutputStream();
        }

        for (Page page : project.getPages()) {
            if (page.isMacro()) continue;
            boolean isEStopPage = (page == dedicatedEStop || page.isEStopPage());
            if (page.getLanguage() == IecLanguage.ST) {
                int tid = isEStopPage ? 0 : Math.clamp(page.getStThreadId(), 1, 5);
                emitStPage(threadStreams[tid], page);
                continue;
            }
            if (page.getLanguage() == IecLanguage.LD) {
                if (isEStopPage) {
                    emitLdPageToSingleStream(threadStreams[0], page);
                } else {
                    emitLdPage(threadStreams, page);
                }
                continue;
            }
            if (page.getLanguage() != IecLanguage.FBD) continue;
            List<BlockInstance> sorted = new ArrayList<>(page.getAllBlockInstances());
            sorted.sort(Comparator.comparingInt(BlockInstance::getOrder));
            for (BlockInstance b : sorted) {
                int tid = isEStopPage ? 0 : Math.clamp(b.getThreadId(), 1, 5);
                this.currentIrefTid = tid;
                this.currentInMacro = false;
                emitFbdBlock(threadStreams[tid], b, blockPinSlot, wiredSourceSlot);
            }
        }

        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) {
            writeWord(threadStreams[t], NativeMaraVm.OP_HALT, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, 0, 0);
        }

        // 4. Assemble MFLW image: [72B Header] [InitTable] [Thread 0..5 Bytecode]
        int initTableOffset = NativeMaraVm.HEADER_SIZE_BYTES;
        int initTableBytes = initEntries.size() * 12;
        int cursor = initTableOffset + initTableBytes;
        int[] threadOffsets = new int[NativeMaraVm.THREAD_COUNT];
        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) {
            if (t == 0 && threadStreams[0].size() <= 8) {
                threadOffsets[0] = 0;
                continue;
            }
            threadOffsets[t] = cursor;
            cursor += threadStreams[t].size();
        }

        ByteBuffer img = ByteBuffer.allocate(cursor).order(ByteOrder.LITTLE_ENDIAN);
        img.putInt(0, NativeMaraVm.MAGIC_MFLW);
        img.putShort(4, (short) NativeMaraVm.FORMAT_VERSION);
        img.putShort(6, (short) 0x0407);
        img.putInt(8, cursor);
        // CRC32 filled after payload is written
        img.putInt(16, project.getProjectName() != null ? project.getProjectName().hashCode() : 0);
        img.putShort(20, (short) nextSlotIndex[NativeMaraVm.TYPE_BOOL]);
        img.putShort(22, (short) nextSlotIndex[NativeMaraVm.TYPE_INT]);
        img.putShort(24, (short) nextSlotIndex[NativeMaraVm.TYPE_LONG]);
        img.putShort(26, (short) nextSlotIndex[NativeMaraVm.TYPE_FLOAT]);
        img.putShort(28, (short) nextStateIdx);
        img.putInt(32, encodeEStopConfig(project.getEStopConfig()));
        img.putInt(36, initTableOffset);
        img.putInt(40, initEntries.size());
        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) {
            img.putInt(44 + (t * 4), threadOffsets[t]);
        }

        int pos = initTableOffset;
        for (InitEntry e : initEntries) {
            img.putShort(pos, (short) e.slotId);
            img.putShort(pos + 2, (short) 0);
            img.putLong(pos + 4, e.rawBits);
            pos += 12;
        }
        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) {
            if (threadOffsets[t] == 0) continue;
            byte[] bc = threadStreams[t].toByteArray();
            System.arraycopy(bc, 0, img.array(), threadOffsets[t], bc.length);
        }

        byte[] raw = img.array();
        int crc32 = NativeMaraVm.calcCrc32(raw, NativeMaraVm.HEADER_SIZE_BYTES, raw.length - NativeMaraVm.HEADER_SIZE_BYTES);
        img.putInt(12, crc32);

        ResourceCounts counts = new ResourceCounts(
                nextSlotIndex[NativeMaraVm.TYPE_BOOL],
                nextSlotIndex[NativeMaraVm.TYPE_INT],
                nextSlotIndex[NativeMaraVm.TYPE_LONG],
                nextSlotIndex[NativeMaraVm.TYPE_FLOAT],
                nextStateIdx,
                nextPidIdx,
                nextMovAvgIdx,
                nextStepperIdx,
                nextEncoderIdx,
                arrayNameToIdx.size()
        );
        return new EmittedProgram(raw, Map.copyOf(operandToSlot), Map.copyOf(slotToOperand), counts);
    }

    private static int encodeEStopConfig(cz.maramat.model.EStopConfig cfg) {
        if (cfg == null || !cfg.isEnabled()) return 0;
        int packed = 0x01;
        if (cfg.getMode() == cz.maramat.model.EStopConfig.Mode.DEDICATED_ESTOP_PAGE) {
            packed |= 0x02;
        }
        if (cfg.isManualResetRequired()) {
            packed |= 0x04;
        }
        List<cz.maramat.model.EStopConfig.InputRule> rules = cfg.getInputRules();
        for (int i = 0; i < Math.min(4, rules.size()); i++) {
            cz.maramat.model.EStopConfig.InputRule r = rules.get(i);
            int ch = parseDiChannel(r.getInputChannel());
            if (!r.isEnabled() || ch < 0 || ch > 31) continue;
            int ruleBits = 0x01 | (r.isActiveLow() ? 0x02 : 0) | ((ch & 0x1F) << 2);
            packed |= (ruleBits << (4 + i * 7));
        }
        return packed;
    }

    private static int parseDiChannel(String ch) {
        if (ch == null) return -1;
        String u = ch.trim().toUpperCase();
        if (!u.startsWith("DI")) return -1;
        try {
            return Integer.parseInt(u.substring(2));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void emitLdPageToSingleStream(ByteArrayOutputStream out, Page page) {
        ByteArrayOutputStream[] tmp = new ByteArrayOutputStream[NativeMaraVm.THREAD_COUNT];
        for (int t = 0; t < NativeMaraVm.THREAD_COUNT; t++) tmp[t] = out;
        emitLdPage(tmp, page);
    }

    private void emitFbdBlock(ByteArrayOutputStream out, BlockInstance b,
                              Map<String, Integer> blockPinSlot, Map<String, Integer> wiredSourceSlot) {
        String id = b.getDefinitionId();
        if (id == null || id.startsWith("Visual.Vars.")) return;

        int[] inSlots = resolveAllInputs(out, b, wiredSourceSlot);
        // Snapshot any input slot that aliases one of this block's own output slots (self-loop z^-1 safety)
        int outCount = b.getOutputs().size();
        for (int i = 0; i < inSlots.length; i++) {
            int inSlot = inSlots[i];
            if (inSlot == 0 || inSlot == NativeMaraVm.SLOT_ALWAYS_ENABLED) continue;
            for (int o = 0; o < outCount; o++) {
                Integer outSlot = blockPinSlot.get(b.getId() + ":OUT:" + o);
                if (outSlot != null && outSlot == inSlot) {
                    DataType pinDt = b.getInputs().get(i).getDataType();
                    int snapSlot = allocSlot(pinDt);
                    writeWord(out, NativeMaraVm.OP_MOV, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, snapSlot, inSlot);
                    inSlots[i] = snapSlot;
                    break;
                }
            }
        }
        emitFbdBlockWithInputs(out, b, inSlots, blockPinSlot);
    }

    private void emitFbdBlockWithInputs(ByteArrayOutputStream out, BlockInstance b,
                                        int[] inSlots, Map<String, Integer> blockPinSlot) {
        String id = b.getDefinitionId();
        if (id == null || id.startsWith("Visual.Vars.")) return;

        boolean hasEn = !b.getInputs().isEmpty() && "En".equals(b.getInputs().get(0).getShortName());
        int enSlot = hasEn ? inSlots[0] : NativeMaraVm.SLOT_ALWAYS_ENABLED;
        int firstArg = hasEn ? 1 : 0;

        switch (id) {
            case "Bool.And", "Bool.Nand", "Bool.Or", "Bool.Nor", "Bool.Xor", "Bool.Xnor" -> {
                int op = switch (id) {
                    case "Bool.And" -> NativeMaraVm.OP_AND;
                    case "Bool.Nand" -> NativeMaraVm.OP_NAND;
                    case "Bool.Or" -> NativeMaraVm.OP_OR;
                    case "Bool.Nor" -> NativeMaraVm.OP_NOR;
                    case "Bool.Xor" -> NativeMaraVm.OP_XOR;
                    default -> NativeMaraVm.OP_XNOR;
                };
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int argc = Math.max(2, b.getInputs().size() - firstArg);
                int srcA = inSlotAt(inSlots, firstArg);
                writeWord(out, op, argc, enSlot, dst, srcA);
                int extraSlots = argc - 1;
                int extraWords = (extraSlots + 1) / 2;
                for (int w = 0; w < extraWords; w++) {
                    int s1 = (1 + (w * 2) < argc) ? inSlotAt(inSlots, firstArg + 1 + (w * 2)) : 0;
                    int s2 = (2 + (w * 2) < argc) ? inSlotAt(inSlots, firstArg + 2 + (w * 2)) : 0;
                    writeU16(out, s1);
                    writeU16(out, s2);
                }
            }
            case "Bool.Not" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int srcA = inSlotAt(inSlots, firstArg);
                writeWord(out, NativeMaraVm.OP_NOT, 0, enSlot, dst, srcA);
            }
            case "Bool.RS", "Bool.SR" -> {
                int op = id.equals("Bool.RS") ? NativeMaraVm.OP_RS : NativeMaraVm.OP_SR;
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int nq = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int s = inSlotAt(inSlots, firstArg);
                int r = inSlotAt(inSlots, firstArg + 1);
                boolean qNeg = !b.getOutputs().isEmpty() && b.getOutputs().get(0).isNegated();
                boolean nqNeg = b.getOutputs().size() > 1 && b.getOutputs().get(1).isNegated();
                int latchQ = qNeg ? allocSlot(DataType.BOOL) : q;
                writeWord(out, op, 0, enSlot, latchQ, s);
                writeU16(out, r);
                writeU16(out, nq);
                if (qNeg) {
                    writeWord(out, NativeMaraVm.OP_NOT, 0, enSlot, q, latchQ);
                }
                if (nqNeg && nq != NativeMaraVm.SLOT_ALWAYS_ENABLED) {
                    writeWord(out, NativeMaraVm.OP_NOT, 0, enSlot, nq, nq);
                }
                return;
            }
            case "Math.Add", "Math.Sub", "Math.Mul", "Math.Min", "Math.Max" -> {
                int op = switch (id) {
                    case "Math.Add" -> NativeMaraVm.OP_ADD;
                    case "Math.Sub" -> NativeMaraVm.OP_SUB;
                    case "Math.Mul" -> NativeMaraVm.OP_MUL;
                    case "Math.Min" -> NativeMaraVm.OP_MIN;
                    default -> NativeMaraVm.OP_MAX;
                };
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                DataType outDt = b.getOutputs().isEmpty() ? DataType.INT : b.getOutputs().getFirst().getDataType();
                int argc = Math.max(2, b.getInputs().size() - firstArg);
                int acc = inSlotAt(inSlots, firstArg);
                for (int i = 1; i < argc; i++) {
                    int rhs = inSlotAt(inSlots, firstArg + i);
                    int target = (i == argc - 1) ? dst : allocSlot(outDt);
                    writeWord(out, op, 0, enSlot, target, acc);
                    writeU16(out, rhs);
                    writeU16(out, 0);
                    acc = target;
                }
            }
            case "Math.Div", "Math.Mod" -> {
                int op = id.equals("Math.Div") ? NativeMaraVm.OP_DIV : NativeMaraVm.OP_MOD;
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int err = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int a = inSlotAt(inSlots, firstArg);
                int bIn = inSlotAt(inSlots, firstArg + 1);
                writeWord(out, op, 0, enSlot, dst, a);
                writeU16(out, bIn);
                writeU16(out, err);
                if ("Math.Div".equals(id)) {
                    Integer modSlot = blockPinSlot.get(b.getId() + ":OUT:2");
                    if (modSlot != null) {
                        writeWord(out, NativeMaraVm.OP_MOD, 0, enSlot, modSlot, a);
                        writeU16(out, bIn);
                        writeU16(out, NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    }
                }
            }
            case "Math.Abs", "Math.Neg", "Math.Sqrt", "Math.Sin", "Math.Cos",
                    "Math.Tan", "Math.Asin", "Math.Acos", "Math.Ln", "Math.Log10", "Math.Exp" -> {
                int op = switch (id) {
                    case "Math.Abs" -> NativeMaraVm.OP_ABS;
                    case "Math.Neg" -> NativeMaraVm.OP_NEG;
                    case "Math.Sqrt" -> NativeMaraVm.OP_SQRT;
                    case "Math.Sin" -> NativeMaraVm.OP_SIN;
                    case "Math.Cos" -> NativeMaraVm.OP_COS;
                    case "Math.Tan" -> NativeMaraVm.OP_TAN;
                    case "Math.Asin" -> NativeMaraVm.OP_ASIN;
                    case "Math.Acos" -> NativeMaraVm.OP_ACOS;
                    case "Math.Ln" -> NativeMaraVm.OP_LN;
                    case "Math.Log10" -> NativeMaraVm.OP_LOG10;
                    default -> NativeMaraVm.OP_EXP;
                };
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int a = inSlotAt(inSlots, firstArg);
                writeWord(out, op, 0, enSlot, dst, a);
            }
            case "Math.Pow" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int a = inSlotAt(inSlots, firstArg);
                int bS = inSlotAt(inSlots, firstArg + 1);
                writeWord(out, NativeMaraVm.OP_POW, 0, enSlot, dst, a);
                writeU16(out, bS);
                writeU16(out, 0);
            }
            case "Math.Atan2" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int yS = inSlotAt(inSlots, firstArg);
                int xS = inSlotAt(inSlots, firstArg + 1);
                writeWord(out, NativeMaraVm.OP_ATAN2, 0, enSlot, dst, yS);
                writeU16(out, xS);
                writeU16(out, 0);
            }
            case "Math.Bitwise" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int aS = inSlotAt(inSlots, firstArg);
                int bS = inSlotAt(inSlots, firstArg + 1);
                String opName = b.getCustomProperties().getOrDefault("BitOp", "BAND").trim().toUpperCase();
                int bitFlag = switch (opName) {
                    case "BOR" -> 1;
                    case "BXOR" -> 2;
                    case "BNOT" -> 3;
                    case "SHL" -> 4;
                    case "SHR" -> 5;
                    case "ROL" -> 6;
                    case "ROR" -> 7;
                    case "BSET" -> 8;
                    case "BCLR" -> 9;
                    case "BTST" -> 10;
                    default -> 0;
                };
                writeWord(out, NativeMaraVm.OP_BITWISE, bitFlag, enSlot, dst, aS);
                writeU16(out, bS);
                writeU16(out, 0);
            }
            case "Main.Conversion.WordSwap" -> {
                int yS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int hiS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int w0 = inSlotAt(inSlots, firstArg);
                int w1 = inSlotAt(inSlots, firstArg + 1);
                String opName = b.getCustomProperties().getOrDefault("WordOp", "PackWords").trim();
                int wFlag = "UnpackWords".equalsIgnoreCase(opName) ? 1 : ("SwapBytes".equalsIgnoreCase(opName) ? 2 : 0);
                writeWord(out, NativeMaraVm.OP_WORDSWAP, wFlag, enSlot, yS, w0);
                writeU16(out, w1);
                writeU16(out, hiS);
            }
            case "Bool.R_TRIG" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int clk = inSlotAt(inSlots, firstArg);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_ONE_SHOT, 0, enSlot, q, clk);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Bool.F_TRIG" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int clk = inSlotAt(inSlots, firstArg);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_F_TRIG, 0, enSlot, q, clk);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Bool.Toggle" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int nq = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int clk = inSlotAt(inSlots, firstArg);
                int s = inSlotAt(inSlots, firstArg + 1);
                int r = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_TOGGLE, 0, enSlot, q, clk);
                writeU16(out, s);
                writeU16(out, r);
                writeU16(out, nq);
                writeU16(out, stIdx);
            }
            case "Math.Clamp" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int minS = inSlotAt(inSlots, firstArg + 1);
                int maxS = inSlotAt(inSlots, firstArg + 2);
                writeWord(out, NativeMaraVm.OP_CLAMP, 0, enSlot, dst, inS);
                writeU16(out, minS);
                writeU16(out, maxS);
            }
            case "Math.Scale" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int iLo = inSlotAt(inSlots, firstArg + 1);
                int iHi = inSlotAt(inSlots, firstArg + 2);
                int oLo = inSlotAt(inSlots, firstArg + 3);
                int oHi = inSlotAt(inSlots, firstArg + 4);
                writeWord(out, NativeMaraVm.OP_SCALE, 0, enSlot, dst, inS);
                writeU16(out, iLo);
                writeU16(out, iHi);
                writeU16(out, oLo);
                writeU16(out, oHi);
            }
            case "Math.Random" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int trigS = inSlotAt(inSlots, firstArg);
                int minS = inSlotAt(inSlots, firstArg + 1);
                int maxS = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_RANDOM, 0, enSlot, dst, trigS);
                writeU16(out, minS);
                writeU16(out, maxS);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Math.PID" -> {
                int outSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int errSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int limSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);

                int pvSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "PV"));
                int spSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "SP"));
                int kpSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "Kp"));
                int kiSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "Ki"));
                int kdSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "Kd"));
                int rstSlot = Math.max(0, findInputSlotByShortName(b, inSlots, "Rst"));

                int manFound = findInputSlotByShortName(b, inSlots, "Man");
                int manSlot = manFound >= 0 ? manFound : NativeMaraVm.SLOT_ALWAYS_ENABLED;
                int minFound = findInputSlotByShortName(b, inSlots, "MIn");
                if (minFound < 0) minFound = findInputSlotByShortName(b, inSlots, "ManOut");
                int manOutSlot = minFound >= 0 ? minFound : NativeMaraVm.SLOT_ALWAYS_ENABLED;
                int ffFound = findInputSlotByShortName(b, inSlots, "FF");
                int ffSlot = ffFound >= 0 ? ffFound : NativeMaraVm.SLOT_ALWAYS_ENABLED;

                int outMinSlot = findInputSlotByShortName(b, inSlots, "Min");
                if (outMinSlot < 0) outMinSlot = findInputSlotByShortName(b, inSlots, "OutMin");
                if (outMinSlot < 0) {
                    outMinSlot = allocSlot(DataType.FLOAT);
                    addInitEntry(outMinSlot, DataType.FLOAT, b.getCustomProperties().getOrDefault("OutMin", "0"));
                }
                int outMaxSlot = findInputSlotByShortName(b, inSlots, "Max");
                if (outMaxSlot < 0) outMaxSlot = findInputSlotByShortName(b, inSlots, "OutMax");
                if (outMaxSlot < 0) {
                    outMaxSlot = allocSlot(DataType.FLOAT);
                    addInitEntry(outMaxSlot, DataType.FLOAT, b.getCustomProperties().getOrDefault("OutMax", "100"));
                }

                boolean direct = b.getCustomProperties().getOrDefault("Action", "Reverse").startsWith("Direct");
                boolean isa = b.getCustomProperties().getOrDefault("GainForm", "Parallel").startsWith("ISA");
                boolean derivOnErr = b.getCustomProperties().getOrDefault("DerivSource", "On Measurement").contains("Error");
                int pidFlags = (direct ? 0x01 : 0) | (isa ? 0x02 : 0) | (derivOnErr ? 0x04 : 0);

                float tfSec = (float) parseDoublePropOrDefault(b.getCustomProperties().get("DerivFilterTf"), 0.05);
                float deadband = (float) parseDoublePropOrDefault(b.getCustomProperties().get("Deadband"), 0.0);
                int pidIdx = Math.min(nextPidIdx++, 15);

                writeWord(out, NativeMaraVm.OP_PID_EX, pidFlags, enSlot, outSlot, pvSlot);
                writeU16(out, spSlot);
                writeU16(out, kpSlot);
                writeU16(out, kiSlot);
                writeU16(out, kdSlot);
                writeU16(out, manSlot);
                writeU16(out, manOutSlot);
                writeU16(out, outMinSlot);
                writeU16(out, outMaxSlot);
                writeU16(out, ffSlot);
                writeU16(out, rstSlot);
                writeU16(out, errSlot);
                writeU16(out, limSlot);
                writeU16(out, pidIdx);
                writeU16(out, 0);
                int tfBits = Float.floatToRawIntBits(tfSec);
                int dbBits = Float.floatToRawIntBits(deadband);
                writeU16(out, tfBits & 0xFFFF);
                writeU16(out, (tfBits >>> 16) & 0xFFFF);
                writeU16(out, dbBits & 0xFFFF);
                writeU16(out, (dbBits >>> 16) & 0xFFFF);
            }
            case "Main.Comparators.EQ", "Main.Comparators.NE", "Main.Comparators.GT",
                 "Main.Comparators.GE", "Main.Comparators.LT", "Main.Comparators.LE" -> {
                int op = switch (id) {
                    case "Main.Comparators.EQ" -> NativeMaraVm.OP_CMP_EQ;
                    case "Main.Comparators.NE" -> NativeMaraVm.OP_CMP_NE;
                    case "Main.Comparators.GT" -> NativeMaraVm.OP_CMP_GT;
                    case "Main.Comparators.GE" -> NativeMaraVm.OP_CMP_GE;
                    case "Main.Comparators.LT" -> NativeMaraVm.OP_CMP_LT;
                    default -> NativeMaraVm.OP_CMP_LE;
                };
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int a = inSlotAt(inSlots, firstArg);
                int bIn = inSlotAt(inSlots, firstArg + 1);
                writeWord(out, op, 0, enSlot, dst, a);
                writeU16(out, bIn);
                writeU16(out, 0);
            }
            case "Main.Comparators.InRange" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int minS = inSlotAt(inSlots, firstArg + 1);
                int maxS = inSlotAt(inSlots, firstArg + 2);
                writeWord(out, NativeMaraVm.OP_IN_RANGE, 0, enSlot, dst, inS);
                writeU16(out, minS);
                writeU16(out, maxS);
            }
            case "Main.Comparators.Hysteresis" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int loS = inSlotAt(inSlots, firstArg + 1);
                int hiS = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_HYSTERESIS, 0, enSlot, dst, inS);
                writeU16(out, loS);
                writeU16(out, hiS);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Main.Filters.LowPass" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int alpS = inSlotAt(inSlots, firstArg + 1);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_LOWPASS, 0, enSlot, dst, inS);
                writeU16(out, alpS);
                writeU16(out, stIdx);
            }
            case "Main.Filters.MovingAvg" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int rstS = inSlotAt(inSlots, firstArg + 1);
                int winSize = 8;
                try {
                    winSize = Math.clamp(Integer.parseInt(b.getCustomProperties().getOrDefault("WindowSize", "8").trim()), 1, 64);
                } catch (NumberFormatException ignored) {}
                int maIdx = nextMovAvgIdx++;
                writeWord(out, NativeMaraVm.OP_MOVING_AVG, winSize, enSlot, dst, inS);
                writeU16(out, rstS);
                writeU16(out, maIdx);
            }
            case "Main.Filters.Debounce" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int tmsS = inSlotAt(inSlots, firstArg + 1);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_DEBOUNCE, 0, enSlot, dst, inS);
                writeU16(out, tmsS);
                writeU16(out, stIdx);
            }
            case "Main.Switches.Sel" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int g = inSlotAt(inSlots, firstArg);
                int x0 = inSlotAt(inSlots, firstArg + 1);
                int x1 = inSlotAt(inSlots, firstArg + 2);
                writeWord(out, NativeMaraVm.OP_SEL, 0, enSlot, dst, g);
                writeU16(out, x0);
                writeU16(out, x1);
            }
            case "Main.Switches.Mux" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int selSlot = inSlotAt(inSlots, firstArg);
                int dataCount = Math.max(0, inSlots.length - (firstArg + 1));
                if (dataCount > 0) {
                    int loSlot = getOrAllocConstSlot(DataType.INT, "0");
                    int hiSlot = getOrAllocConstSlot(DataType.INT, Integer.toString(dataCount - 1));
                    int clampedSel = allocSlot(DataType.INT);
                    writeWord(out, NativeMaraVm.OP_CLAMP, 0, enSlot, clampedSel, selSlot);
                    writeU16(out, loSlot);
                    writeU16(out, hiSlot);
                    for (int idx = 0; idx < dataCount; idx++) {
                        int idxConstSlot = getOrAllocConstSlot(DataType.INT, Integer.toString(idx));
                        int condSlot = allocSlot(DataType.BOOL);
                        writeWord(out, NativeMaraVm.OP_CMP_EQ, 0, enSlot, condSlot, clampedSel);
                        writeU16(out, idxConstSlot);
                        writeU16(out, 0);
                        int gatedCond = condSlot;
                        if (enSlot != NativeMaraVm.SLOT_ALWAYS_ENABLED) {
                            gatedCond = allocSlot(DataType.BOOL);
                            writeWord(out, NativeMaraVm.OP_AND, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, gatedCond, enSlot);
                            writeU16(out, condSlot);
                            writeU16(out, 0);
                        }
                        writeWord(out, NativeMaraVm.OP_MOV, 0, gatedCond, dst, inSlotAt(inSlots, firstArg + 1 + idx));
                    }
                }
            }
            case "Main.Switches.Demux" -> {
                int adrSlot = inSlotAt(inSlots, firstArg);
                int inS = inSlotAt(inSlots, firstArg + 1);
                int zeroSlot = getOrAllocConstSlot(DataType.INT, "0");
                for (int idx = 0; idx < b.getOutputs().size(); idx++) {
                    int outSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:" + idx, 0);
                    int idxConstSlot = getOrAllocConstSlot(DataType.INT, Integer.toString(idx));
                    int eqSlot = allocSlot(DataType.BOOL);
                    writeWord(out, NativeMaraVm.OP_CMP_EQ, 0, enSlot, eqSlot, adrSlot);
                    writeU16(out, idxConstSlot);
                    writeU16(out, 0);
                    writeWord(out, NativeMaraVm.OP_MOV, 0, enSlot, outSlot, zeroSlot);
                    int gatedEq = eqSlot;
                    if (enSlot != NativeMaraVm.SLOT_ALWAYS_ENABLED) {
                        gatedEq = allocSlot(DataType.BOOL);
                        writeWord(out, NativeMaraVm.OP_AND, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, gatedEq, enSlot);
                        writeU16(out, eqSlot);
                        writeU16(out, 0);
                    }
                    writeWord(out, NativeMaraVm.OP_MOV, 0, gatedEq, outSlot, inS);
                }
            }
            case "Main.Timers.Timer" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int et = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int inS = inSlotAt(inSlots, firstArg);
                int ptS = inSlotAt(inSlots, firstArg + 1);
                String modeStr = b.getCustomProperties().getOrDefault("TimerMode", "TON").trim().toUpperCase();
                int modeFlag = modeStr.startsWith("TOF") ? 1 : (modeStr.startsWith("TP") ? 2 : 0);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_TON, modeFlag, enSlot, q, inS);
                writeU16(out, ptS);
                writeU16(out, et);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Main.Timers.PulseGen" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int tHiS = inSlotAt(inSlots, firstArg);
                int tLoS = inSlotAt(inSlots, firstArg + 1);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_PULSE_GEN, 0, enSlot, q, tHiS);
                writeU16(out, tLoS);
                writeU16(out, stIdx);
            }
            case "Main.Timers.PulseLen" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int lenS = inSlotAt(inSlots, firstArg + 1);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_PULSE_LEN, 0, enSlot, q, inS);
                writeU16(out, lenS);
                writeU16(out, stIdx);
            }
            case "Main.Timers.SinglePulse" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_ONE_SHOT, 0, enSlot, q, inS);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Main.Timers.Counter" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int cv = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", 0);
                int cu = inSlotAt(inSlots, firstArg);
                int cd = inSlotAt(inSlots, firstArg + 1);
                int r = inSlotAt(inSlots, firstArg + 2);
                int pv = inSlotAt(inSlots, firstArg + 3);
                int stIdx = nextStateIdx++;
                int ld = findInputSlotByShortName(b, inSlots, "LD");
                int lv = Math.max(0, findInputSlotByShortName(b, inSlots, "LV"));
                if (ld >= 0) {
                    writeWord(out, NativeMaraVm.OP_CTUD, 1, enSlot, q, cu);
                    writeU16(out, cd);
                    writeU16(out, r);
                    writeU16(out, pv);
                    writeU16(out, cv);
                    writeU16(out, stIdx);
                    writeU16(out, ld);
                    writeU16(out, lv);
                    writeU16(out, 0);
                } else {
                    writeWord(out, NativeMaraVm.OP_CTUD, 0, enSlot, q, cu);
                    writeU16(out, cd);
                    writeU16(out, r);
                    writeU16(out, pv);
                    writeU16(out, cv);
                    writeU16(out, stIdx);
                    writeU16(out, 0);
                }
            }
            case "Main.Conversion.PackBits" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int msbFlag = "MSB".equalsIgnoreCase(b.getCustomProperties().getOrDefault("BitOrder", "LSB")) ? 1 : 0;
                writeWord(out, NativeMaraVm.OP_PACK8, msbFlag, enSlot, dst, inSlotAt(inSlots, firstArg));
                for (int i = 1; i < 8; i++) {
                    writeU16(out, inSlotAt(inSlots, firstArg + i));
                }
                writeU16(out, 0);
            }
            case "Main.Conversion.UnpackBits" -> {
                int src = inSlotAt(inSlots, firstArg);
                int msbFlag = "MSB".equalsIgnoreCase(b.getCustomProperties().getOrDefault("BitOrder", "LSB")) ? 1 : 0;
                int b0 = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                writeWord(out, NativeMaraVm.OP_UNPACK8, msbFlag, enSlot, b0, src);
                for (int i = 1; i < 8; i++) {
                    writeU16(out, blockPinSlot.getOrDefault(b.getId() + ":OUT:" + i, 0));
                }
                writeU16(out, 0);
            }
            case "Main.Timers.DateTime" -> {
                int ts = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                writeWord(out, NativeMaraVm.OP_RTC_GET, 0, enSlot, ts, 0);
            }
            case "Main.Timers.DecodeDate" -> {
                int ts  = inSlotAt(inSlots, firstArg);
                int yr  = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int mon = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", 0);
                int day = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", 0);
                int hr  = blockPinSlot.getOrDefault(b.getId() + ":OUT:3", 0);
                int min = blockPinSlot.getOrDefault(b.getId() + ":OUT:4", 0);
                int sec = blockPinSlot.getOrDefault(b.getId() + ":OUT:5", 0);
                writeWord(out, NativeMaraVm.OP_DECODE_DATE, 0, enSlot, yr, ts);
                writeU16(out, mon);
                writeU16(out, day);
                writeU16(out, hr);
                writeU16(out, min);
                writeU16(out, sec);
                emitTimeZoneRule(out, cz.maramat.model.TimeZoneRule.fromBlock(b));
            }
            case "Main.Timers.EncodeDate" -> {
                int yr  = inSlotAt(inSlots, firstArg);
                int mon = inSlotAt(inSlots, firstArg + 1);
                int day = inSlotAt(inSlots, firstArg + 2);
                int hr  = inSlotAt(inSlots, firstArg + 3);
                int min = inSlotAt(inSlots, firstArg + 4);
                int sec = inSlotAt(inSlots, firstArg + 5);
                int ts  = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                writeWord(out, NativeMaraVm.OP_ENCODE_DATE, 0, enSlot, ts, yr);
                writeU16(out, mon);
                writeU16(out, day);
                writeU16(out, hr);
                writeU16(out, min);
                writeU16(out, sec);
                emitTimeZoneRule(out, cz.maramat.model.TimeZoneRule.fromBlock(b));
            }
            case "IO.IREF" -> {
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                String ref = b.getIoRefLabel();
                boolean neg = !b.getOutputs().isEmpty() && b.getOutputs().getFirst().isNegated();
                if (!currentInMacro && !neg && !ref.isBlank()) {
                    String cacheKey = currentIrefTid + ":" + ref.trim().toUpperCase();
                    if (!emittedIoReads.add(cacheKey)) {
                        // Already read this channel into the shared slot in this thread
                        return;
                    }
                }
                int ch = parseIoChannel(ref);
                int kind = isAnalogRef(ref) ? NativeMaraVm.IO_AI : NativeMaraVm.IO_DI;
                writeWord(out, NativeMaraVm.OP_IO_READ, kind, NativeMaraVm.SLOT_ALWAYS_ENABLED, dst, ch);
            }
            case "IO.OREF" -> {
                int srcA = inSlotAt(inSlots, 0);
                String ref = b.getIoRefLabel();
                if (!ref.isBlank()) {
                    operandToSlot.putIfAbsent(ref, srcA);
                }
                int ch = parseIoChannel(ref);
                int kind = isAnalogRef(ref) ? NativeMaraVm.IO_AO : NativeMaraVm.IO_DO;
                writeWord(out, NativeMaraVm.OP_IO_WRITE, kind, NativeMaraVm.SLOT_ALWAYS_ENABLED, ch, srcA);
            }
            case "IO.PWM" -> {
                int act = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                String rawCh = b.getIoRefLabel();
                boolean forceSoft = "Software PWM".equals(b.getCustomProperties().getOrDefault("PwmMode", "Hardware Timer"));
                var spec = cz.maramat.model.TargetPinMap.parsePwmChannel(rawCh, forceSoft);
                int pwmFlags = NativeMaraVm.PWM_FLAG_DIRECT_DIO | (spec.softPwm() ? NativeMaraVm.PWM_FLAG_SOFT : 0);
                int frq = inSlotAt(inSlots, firstArg);
                int dty = inSlotAt(inSlots, firstArg + 1);
                if (!rawCh.isBlank()) {
                    operandToSlot.putIfAbsent(rawCh.trim().toUpperCase(), dty);
                    slotToOperand.putIfAbsent(dty, rawCh.trim().toUpperCase());
                }
                writeWord(out, NativeMaraVm.OP_IO_PWM, pwmFlags, enSlot, act, spec.dioNum());
                writeU16(out, frq);
                writeU16(out, dty);
            }
            case "IO.StepperCoil" -> {
                int axisIdx = Math.min(nextStepperIdx++, 3);
                int coilCount = parseIntPropOrDefault(b.getCustomProperties().get("CoilCount"), 4, 3, 5);
                String stepMode = b.getCustomProperties().getOrDefault("StepMode", "Full-Step 2-Phase");
                int seqBits = stepMode.startsWith("Half") ? 2 : (stepMode.startsWith("Wave") ? 1 : 0);
                String ctrlMode = b.getCustomProperties().getOrDefault("CtrlMode", "Relative Steps");
                int ctrlBits = ctrlMode.startsWith("Vel") ? 2 : (ctrlMode.startsWith("Abs") ? 1 : 0);
                int flags = (seqBits & 0x03) | ((coilCount & 0x07) << 2) | ((ctrlBits & 0x03) << 5);
                int posS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int bsyS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int dnS  = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int errS = blockPinSlot.getOrDefault(b.getId() + ":OUT:3", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_STEPPER_COIL, flags, enSlot, posS, axisIdx);
                writeU16(out, inSlotAt(inSlots, firstArg));     // Run
                writeU16(out, inSlotAt(inSlots, firstArg + 1)); // Tgt
                writeU16(out, inSlotAt(inSlots, firstArg + 2)); // Spd
                writeU16(out, inSlotAt(inSlots, firstArg + 3)); // Acc
                writeU16(out, inSlotAt(inSlots, firstArg + 4)); // Dir
                writeU16(out, inSlotAt(inSlots, firstArg + 5)); // Hld
                writeU16(out, inSlotAt(inSlots, firstArg + 6)); // Rst
                writeU16(out, bsyS);
                writeU16(out, dnS);
                writeU16(out, errS);
                out.write(parseOptionalDoByte(b.getCustomProperties().get("CoilA"), 2));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("CoilB"), 3));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("CoilC"), 13));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("CoilD"), 16));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("CoilE"), 0xFF));
                out.write(0);
                out.write(0);
                out.write(0);
            }
            case "IO.StepperStepDir" -> {
                int axisIdx = Math.min(nextStepperIdx++, 3);
                String ctrlMode = b.getCustomProperties().getOrDefault("CtrlMode", "Relative Steps");
                int ctrlBits = ctrlMode.startsWith("Vel") ? 2 : (ctrlMode.startsWith("Abs") ? 1 : 0);
                boolean enLow = !"false".equalsIgnoreCase(b.getCustomProperties().getOrDefault("EnActiveLow", "true"));
                int flags = (ctrlBits & 0x03) | (enLow ? 0x04 : 0);
                int posS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int bsyS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int dnS  = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int errS = blockPinSlot.getOrDefault(b.getId() + ":OUT:3", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_STEPPER_SD, flags, enSlot, posS, axisIdx);
                writeU16(out, inSlotAt(inSlots, firstArg));     // Run
                writeU16(out, inSlotAt(inSlots, firstArg + 1)); // Tgt
                writeU16(out, inSlotAt(inSlots, firstArg + 2)); // Spd
                writeU16(out, inSlotAt(inSlots, firstArg + 3)); // Acc
                writeU16(out, inSlotAt(inSlots, firstArg + 4)); // Dir
                writeU16(out, inSlotAt(inSlots, firstArg + 5)); // Rst
                writeU16(out, bsyS);
                writeU16(out, dnS);
                writeU16(out, errS);
                out.write(parseOptionalDoByte(b.getCustomProperties().get("StepPin"), 2));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("DirPin"), 3));
                out.write(parseOptionalDoByte(b.getCustomProperties().get("EnPin"), 0xFF));
                out.write(0);
                out.write(0);
                out.write(0);
            }
            case "IO.ServoPwm" -> {
                var spec = cz.maramat.model.TargetPinMap.parsePwmChannel(
                        b.getCustomProperties().getOrDefault("Channel", "PWM4"), false);
                int freqHz = parseIntPropOrDefault(b.getCustomProperties().get("FreqHz"), 50, 20, 400);
                int minUs  = parseIntPropOrDefault(b.getCustomProperties().get("MinUs"), 500, 200, 3000);
                int maxUs  = parseIntPropOrDefault(b.getCustomProperties().get("MaxUs"), 2500, 200, 3000);
                float minVal = (float) parseDoublePropOrDefault(b.getCustomProperties().get("MinVal"), 0.0);
                float maxVal = (float) parseDoublePropOrDefault(b.getCustomProperties().get("MaxVal"), 180.0);
                int curS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int actS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_SERVO_PWM, 0, enSlot, curS, spec.dioNum());
                writeU16(out, inSlotAt(inSlots, firstArg));     // Pos
                writeU16(out, inSlotAt(inSlots, firstArg + 1)); // Spd
                writeU16(out, actS);
                writeU16(out, freqHz);
                writeU16(out, minUs);
                writeU16(out, maxUs);
                writeU16(out, stIdx);
                writeU16(out, 0);
                int minBits = Float.floatToRawIntBits(minVal);
                int maxBits = Float.floatToRawIntBits(maxVal);
                writeU16(out, minBits & 0xFFFF);
                writeU16(out, (minBits >>> 16) & 0xFFFF);
                writeU16(out, maxBits & 0xFFFF);
                writeU16(out, (maxBits >>> 16) & 0xFFFF);
            }
            case "IO.Encoder" -> {
                int encIdx = Math.min(nextEncoderIdx++, 3);
                boolean swMode = b.getCustomProperties().getOrDefault("EncMode", "HW").startsWith("SW");
                int pinA = parseOptionalDoByte(b.getCustomProperties().get("PinA"), 4);
                int pinB = parseOptionalDoByte(b.getCustomProperties().get("PinB"), 5);
                int cntS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int velS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_ENCODER, swMode ? 1 : 0, enSlot, cntS, encIdx);
                writeU16(out, inSlotAt(inSlots, firstArg)); // Rst
                writeU16(out, velS);
                writeU16(out, pinA);
                writeU16(out, pinB);
                writeU16(out, 0);
                writeU16(out, 0);
            }
            case "IO.Tachometer" -> {
                int dioPin = parseOptionalDoByte(b.getCustomProperties().get("InputPin"), 2);
                String edgeMode = b.getCustomProperties().getOrDefault("TriggerEdge", "RISING").trim().toUpperCase();
                int edgeFlags = "FALLING".equals(edgeMode) ? 1 : ("BOTH".equals(edgeMode) ? 2 : 0);
                int ppr = parseIntPropOrDefault(b.getCustomProperties().get("PulsesPerRev"), 2, 1, 1000);
                int timeoutMs = parseIntPropOrDefault(b.getCustomProperties().get("TimeoutMs"), 1000, 50, 60000);
                int minPulseUs = parseIntPropOrDefault(b.getCustomProperties().get("MinPulseUs"), 50, 0, 65535);
                int rpmS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int hzS  = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int cntS = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_TACHOMETER, edgeFlags, enSlot, rpmS, dioPin);
                writeU16(out, inSlotAt(inSlots, firstArg)); // Rst
                writeU16(out, hzS);
                writeU16(out, cntS);
                writeU16(out, stIdx);
                writeU16(out, ppr);
                writeU16(out, timeoutMs);
                writeU16(out, minPulseUs);
                writeU16(out, 0);
            }
            case "Comm.ModbusRTU.MbRtuRead", "Comm.ModbusRTU.MbRtuWrite" -> {
                boolean isWrite = b.getDefinitionId().endsWith("Write");
                int slaveId = parseIntPropOrDefault(b.getCustomProperties().get("SlaveId"), 1, 1, 247);
                int regType = parseModbusRegType(b.getCustomProperties().get("RegisterType"));
                int regAddr = parseIntPropOrDefault(b.getCustomProperties().get("RegisterAddress"), 0, 0, 65535);
                DataType valDt = isWrite
                        ? (b.getInputs().size() > 1 ? b.getInputs().get(1).getDataType() : DataType.INT)
                        : (b.getOutputs().isEmpty() ? DataType.INT : b.getOutputs().getFirst().getDataType());
                boolean is32Bit = (valDt == DataType.FLOAT || valDt == DataType.LONG);
                int srcA = (slaveId & 0xFF) | ((regType & 0x03) << 8) | ((isWrite ? 1 : 0) << 10) | ((is32Bit ? 1 : 0) << 11);
                if (isWrite) {
                    int valSlot = findInputSlotByShortName(b, inSlots, "Val");
                    int okSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                    int errSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_MODBUS_RTU, enSlot, okSlot, srcA);
                    writeU16(out, regAddr);
                    writeU16(out, valSlot);
                    writeU16(out, errSlot);
                    writeU16(out, 0);
                } else {
                    int valSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                    int okSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    int errSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_MODBUS_RTU, enSlot, valSlot, srcA);
                    writeU16(out, regAddr);
                    writeU16(out, okSlot);
                    writeU16(out, errSlot);
                    writeU16(out, 0);
                }
            }
            case "Comm.REST.RestGet", "Comm.REST.RestPost" -> {
                boolean isPost = b.getDefinitionId().endsWith("Post");
                byte[] urlBytes = b.getCustomProperties().getOrDefault("EndpointUrl", "http://192.168.1.100/api/val")
                        .trim().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                byte[] keyBytes = b.getCustomProperties().getOrDefault("JsonKey", "value")
                        .trim().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                int urlLen = Math.min(urlBytes.length, 200);
                int keyLen = Math.min(keyBytes.length, 64);
                int rawLen = urlLen + keyLen;
                int paddedLen = (rawLen + 3) & ~3;
                int timeoutMs = parseIntPropOrDefault(b.getCustomProperties().get("TimeoutMs"), 1000, 100, 10000);
                if (isPost) {
                    int valSlot = findInputSlotByShortName(b, inSlots, "Val");
                    int stsSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                    int rdySlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_REST_POST, enSlot, stsSlot, timeoutMs);
                    writeU16(out, valSlot);
                    writeU16(out, rdySlot);
                } else {
                    int outSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                    int stsSlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    int rdySlot = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                    writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_REST_GET, enSlot, outSlot, timeoutMs);
                    writeU16(out, stsSlot);
                    writeU16(out, rdySlot);
                }
                out.write(urlLen & 0xFF);
                out.write(keyLen & 0xFF);
                writeU16(out, paddedLen);
                out.write(urlBytes, 0, urlLen);
                out.write(keyBytes, 0, keyLen);
                for (int p = rawLen; p < paddedLen; p++) {
                    out.write(0);
                }
            }
            case "Comm.I2C.TMP75" -> {
                int tmp = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int ok = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int addr7 = parseHexByteOrDefault(b.getCustomProperties().get("DeviceAddressHex"), 0x48);
                writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_TMP75, enSlot, tmp, addr7);
                writeU16(out, ok);
                writeU16(out, 0);
            }
            case "Comm.I2C.BME280" -> {
                int tmp = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int hum = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int prs = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int ok  = blockPinSlot.getOrDefault(b.getId() + ":OUT:3", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int addr7 = parseHexByteOrDefault(b.getCustomProperties().get("DeviceAddressHex"), 0x76);
                writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_BME280, enSlot, tmp, addr7);
                writeU16(out, hum);
                writeU16(out, prs);
                writeU16(out, ok);
                writeU16(out, 0);
            }
            case "Comm.I2C.SHT40" -> {
                int tmp = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int hum = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int ok  = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int addr7 = parseHexByteOrDefault(b.getCustomProperties().get("DeviceAddressHex"), 0x44);
                writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_SHT40, enSlot, tmp, addr7);
                writeU16(out, hum);
                writeU16(out, ok);
            }
            case "Comm.DS18B20.DS18B20Read" -> {
                int tmp = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int ok = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int dioPin = parseDioOrDefault(b.getCustomProperties().get("OneWirePin"), 13);
                String romProp = b.getCustomProperties().getOrDefault("RomAddress", "AUTO:0").trim();
                int busIdx = 0;
                long rom64 = 0L;
                if (romProp.toUpperCase().startsWith("AUTO:")) {
                    try {
                        busIdx = Math.clamp(Integer.parseInt(romProp.substring(5).replaceAll("[^0-9]", "")), 0, 7);
                    } catch (Exception ignored) {
                        busIdx = 0;
                    }
                } else {
                    rom64 = parseOneWireRom64(romProp);
                }
                int resBits = 12;
                try {
                    resBits = Math.clamp(Integer.parseInt(b.getCustomProperties().getOrDefault("ResolutionBits", "12").trim()), 9, 12);
                } catch (Exception ignored) {}
                int srcA = (dioPin & 0xFF) | ((busIdx & 0xFF) << 8);
                writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_DS18B20, enSlot, tmp, srcA);
                writeU16(out, ok);
                writeU16(out, resBits);
                writeU64(out, rom64);
            }
            case "IO.CH455G" -> {
                int act = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int sclDio = parseDioOrDefault(b.getCustomProperties().get("SclPin"), 2);
                int sdaDio = parseDioOrDefault(b.getCustomProperties().get("SdaPin"), 3);
                String modeStr = b.getCustomProperties().getOrDefault("DisplayMode", "Number (Float / Int)");
                boolean isRaw = modeStr.startsWith("Raw");
                int digitMask = BlockInstance.parseDigitMaskBits(b.getCustomProperties().get("DigitMask"));
                int modeAndMask = (isRaw ? 1 : 0) | ((digitMask & 0xF) << 4);
                int srcA = (sclDio & 0xFF) | ((sdaDio & 0xFF) << 8);

                int s0 = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, s5 = 0;
                if (isRaw) {
                    s0 = findInputSlotByShortName(b, inSlots, "D0");
                    s1 = findInputSlotByShortName(b, inSlots, "D1");
                    s2 = findInputSlotByShortName(b, inSlots, "D2");
                    s3 = findInputSlotByShortName(b, inSlots, "D3");
                    s4 = findInputSlotByShortName(b, inSlots, "DpMask");
                    s5 = findInputSlotByShortName(b, inSlots, "Brt");
                } else {
                    s0 = findInputSlotByShortName(b, inSlots, "Val");
                    s1 = findInputSlotByShortName(b, inSlots, "Dec");
                    s2 = findInputSlotByShortName(b, inSlots, "Brt");
                }
                writeWord(out, NativeMaraVm.OP_COMM_EXEC, NativeMaraVm.COMM_CH455G, enSlot, act, srcA);
                writeU16(out, modeAndMask);
                writeU16(out, s0);
                writeU16(out, s1);
                writeU16(out, s2);
                writeU16(out, s3);
                writeU16(out, s4);
                writeU16(out, s5);
                writeU16(out, 0);
            }
            case "Main.Execution.ReadReg" -> {
                String regName = b.getCustomProperties().getOrDefault("RegisterName", "REG_0").trim().toUpperCase();
                DataType outDt = b.getOutputs().isEmpty() ? DataType.INT : b.getOutputs().getFirst().getDataType();
                int regSlot = getOrAllocRegSlot(regName, outDt);
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                String trigMode = b.getCustomProperties().getOrDefault("TriggerMode", "Continuous (While En=1)");
                int effEn = enSlot;
                if (trigMode.startsWith("Rising") && enSlot != NativeMaraVm.SLOT_ALWAYS_ENABLED) {
                    int pulseEn = allocSlot(DataType.BOOL);
                    int stIdx = nextStateIdx++;
                    writeWord(out, NativeMaraVm.OP_ONE_SHOT, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, pulseEn, enSlot);
                    writeU16(out, stIdx);
                    writeU16(out, 0);
                    effEn = pulseEn;
                }
                if ("true".equalsIgnoreCase(b.getCustomProperties().get("RetentiveEeprom"))) {
                    int paramId = Math.clamp(parseIoChannel(regName), 0, 255);
                    writeWord(out, NativeMaraVm.OP_RET_READ, 0, effEn, regSlot, paramId);
                }
                writeWord(out, NativeMaraVm.OP_MOV, 0, effEn, dst, regSlot);
            }
            case "Main.Execution.WriteReg" -> {
                String regName = b.getCustomProperties().getOrDefault("RegisterName", "REG_0").trim().toUpperCase();
                DataType inDt = b.getInputs().size() > 1 ? b.getInputs().get(1).getDataType() : DataType.INT;
                int regSlot = getOrAllocRegSlot(regName, inDt);
                int inS = inSlotAt(inSlots, firstArg);
                int dst = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", -1);
                String trigMode = b.getCustomProperties().getOrDefault("TriggerMode", "Continuous (While En=1)");
                int effEn = enSlot;
                if (trigMode.startsWith("Rising") && enSlot != NativeMaraVm.SLOT_ALWAYS_ENABLED) {
                    int pulseEn = allocSlot(DataType.BOOL);
                    int stIdx = nextStateIdx++;
                    writeWord(out, NativeMaraVm.OP_ONE_SHOT, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, pulseEn, enSlot);
                    writeU16(out, stIdx);
                    writeU16(out, 0);
                    effEn = pulseEn;
                }
                writeWord(out, NativeMaraVm.OP_MOV, 0, effEn, regSlot, inS);
                if ("true".equalsIgnoreCase(b.getCustomProperties().get("RetentiveEeprom"))) {
                    int paramId = Math.clamp(parseIoChannel(regName), 0, 255);
                    writeWord(out, NativeMaraVm.OP_RET_WRITE, 0, effEn, regSlot, paramId);
                }
                if (dst >= 0) {
                    writeWord(out, NativeMaraVm.OP_MOV, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, dst, regSlot);
                }
            }
            case "Main.Arrays.ArrayRead" -> {
                String arrName = b.getCustomProperties().getOrDefault("ArrayName", "ARR_0").trim().toUpperCase();
                int arrIdx = arrayNameToIdx.computeIfAbsent(arrName, k -> Math.min(arrayNameToIdx.size(), 7));
                int idxS = inSlotAt(inSlots, firstArg);
                int valS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int oobS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_ARRAY_READ, arrIdx, enSlot, valS, idxS);
                writeU16(out, oobS);
                writeU16(out, 0);
            }
            case "Main.Arrays.ArrayWrite" -> {
                String arrName = b.getCustomProperties().getOrDefault("ArrayName", "ARR_0").trim().toUpperCase();
                int arrIdx = arrayNameToIdx.computeIfAbsent(arrName, k -> Math.min(arrayNameToIdx.size(), 7));
                int idxS = inSlotAt(inSlots, firstArg);
                int valS = inSlotAt(inSlots, firstArg + 1);
                int oobS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_ARRAY_WRITE, arrIdx, enSlot, oobS, idxS);
                writeU16(out, valS);
                writeU16(out, 0);
            }
            case "Main.Safety.EStop" -> {
                int safeS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int tripS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int srcS = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int rstS = inSlotAt(inSlots, firstArg);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_ESTOP_CHECK, 0, enSlot, safeS, rstS);
                writeU16(out, tripS);
                writeU16(out, srcS);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            case "Main.Execution.Interrupt" -> {
                String source = b.getCustomProperties().getOrDefault("InterruptSource", "DI2").trim().toUpperCase();
                if (source.startsWith("EXTI_")) {
                    source = source.substring("EXTI_".length()).trim();
                }
                String edgeMode = b.getCustomProperties().getOrDefault("TriggerEdge", "RISING").trim().toUpperCase();
                String capMode = b.getCustomProperties().getOrDefault("CaptureMode", "Pulse Width (us)").trim().toUpperCase();
                String latchPolicy = b.getCustomProperties().getOrDefault("LatchPolicy", "HOLD_FIRST_UNTIL_RST").trim().toUpperCase();
                int capBits = (capMode.contains("EDGE")) ? 1
                        : (capMode.contains("GPIO") ? 2 : (capMode.contains("PERIOD") ? 3 : 0));
                int edgeBits = "FALLING".equals(edgeMode) ? 1 : ("BOTH".equals(edgeMode) ? 2 : 0);
                int latchBit = "OVERWRITE_LATEST".equals(latchPolicy) ? 1 : 0;
                int flags = (capBits & 0x03) | ((edgeBits & 0x03) << 2) | ((latchBit & 0x01) << 4);
                int diChan = source.startsWith("DI") ? parseIoChannel(source) : 0xFFFF;
                int minPulseUs = parseIntPropOrDefault(b.getCustomProperties().get("MinPulseUs"), 50, 0, 65535);
                int valS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int flgS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int rstS = inSlotAt(inSlots, firstArg);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_INT_CAPTURE, flags, enSlot, valS, rstS);
                writeU16(out, flgS);
                writeU16(out, diChan);
                writeU16(out, stIdx);
                writeU16(out, minPulseUs);
            }
            case "Main.Timers.TONR" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int et = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int inS = inSlotAt(inSlots, firstArg);
                int ptS = inSlotAt(inSlots, firstArg + 1);
                int rS = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_TONR, 0, enSlot, q, inS);
                writeU16(out, ptS);
                writeU16(out, rS);
                writeU16(out, et);
                writeU16(out, stIdx);
            }
            case "Main.Timers.WeeklySchedule" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                String maskStr = b.getCustomProperties().getOrDefault("DaysMask", "1111100").trim();
                int daysMask = 0;
                for (int i = 0; i < Math.min(7, maskStr.length()); i++) {
                    if (maskStr.charAt(i) == '1') daysMask |= (1 << i);
                }
                int onMin = parseHhMmToMinutes(b.getCustomProperties().getOrDefault("OnTime", "08:00"), 480);
                int offMin = parseHhMmToMinutes(b.getCustomProperties().getOrDefault("OffTime", "17:00"), 1020);
                writeWord(out, NativeMaraVm.OP_WEEKLY_SCHED, daysMask, enSlot, q, 0);
                writeU16(out, onMin);
                writeU16(out, offMin);
            }
            case "Main.Counters.CTU" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int cv = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int cu = inSlotAt(inSlots, firstArg);
                int r = inSlotAt(inSlots, firstArg + 1);
                int pv = inSlotAt(inSlots, firstArg + 2);
                int ld = findInputSlotByShortName(b, inSlots, "LD");
                int lv = Math.max(0, findInputSlotByShortName(b, inSlots, "LV"));
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_CTU, 0, enSlot, q, cu);
                writeU16(out, r);
                writeU16(out, pv);
                writeU16(out, cv);
                writeU16(out, stIdx);
                writeU16(out, ld >= 0 ? ld : NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeU16(out, lv);
            }
            case "Main.Counters.CTD" -> {
                int q = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int cv = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int cd = inSlotAt(inSlots, firstArg);
                int ld = inSlotAt(inSlots, firstArg + 1);
                int pv = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_CTD, 0, enSlot, q, cd);
                writeU16(out, ld);
                writeU16(out, pv);
                writeU16(out, cv);
                writeU16(out, stIdx);
            }
            case "Control.Ramp" -> {
                int outS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int upS = inSlotAt(inSlots, firstArg + 1);
                int dnS = inSlotAt(inSlots, firstArg + 2);
                int rstS = inSlotAt(inSlots, firstArg + 3);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_RAMP, 0, enSlot, outS, inS);
                writeU16(out, upS);
                writeU16(out, dnS);
                writeU16(out, rstS);
                writeU16(out, stIdx);
            }
            case "Control.LookupTable" -> {
                int yS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int errS = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int xS = inSlotAt(inSlots, firstArg);
                boolean interp = b.getCustomProperties().getOrDefault("LutMode", "Table").toLowerCase().contains("interp");
                List<float[]> pairs = parseLutPairs(b.getCustomProperties().getOrDefault("TableData", ""));
                int count = Math.min(pairs.size(), 64);
                writeWord(out, NativeMaraVm.OP_LUT, interp ? 1 : 0, enSlot, yS, xS);
                writeU16(out, errS);
                writeU16(out, count);
                for (int i = 0; i < count; i++) {
                    writeU32(out, Float.floatToRawIntBits(pairs.get(i)[0]));
                    writeU32(out, Float.floatToRawIntBits(pairs.get(i)[1]));
                }
            }
            case "Control.Deadband" -> {
                int outS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int dbS = inSlotAt(inSlots, firstArg + 1);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_DEADBAND, 0, enSlot, outS, inS);
                writeU16(out, dbS);
                writeU16(out, stIdx);
            }
            case "Control.SplitRange" -> {
                int y1S = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int y2S = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int inS = inSlotAt(inSlots, firstArg);
                int midS = inSlotAt(inSlots, firstArg + 1);
                writeWord(out, NativeMaraVm.OP_SPLITRANGE, 0, enSlot, y1S, inS);
                writeU16(out, midS);
                writeU16(out, y2S);
            }
            case "Control.PWM_SSR" -> {
                int qS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int prdS = inSlotAt(inSlots, firstArg + 1);
                int minOn = parseIntPropOrDefault(b.getCustomProperties().get("MinOnMs"), 50, 0, 60000);
                int minOff = parseIntPropOrDefault(b.getCustomProperties().get("MinOffMs"), 50, 0, 60000);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_PWM_SSR, 0, enSlot, qS, inS);
                writeU16(out, prdS);
                writeU16(out, minOn);
                writeU16(out, minOff);
                writeU16(out, stIdx);
            }
            case "Control.Totalizer" -> {
                int totS = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int inS = inSlotAt(inSlots, firstArg);
                int rstS = inSlotAt(inSlots, firstArg + 1);
                String tu = b.getCustomProperties().getOrDefault("TimeUnit", "per Second").toLowerCase();
                int unitFlag = tu.contains("hour") ? 2 : (tu.contains("min") ? 1 : 0);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_TOTALIZER, unitFlag, enSlot, totS, inS);
                writeU16(out, rstS);
                writeU16(out, stIdx);
            }
            case "Main.System.ScanInfo" -> {
                int scn = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int fst = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int tck = blockPinSlot.getOrDefault(b.getId() + ":OUT:2", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int eth = blockPinSlot.getOrDefault(b.getId() + ":OUT:3", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int stn = blockPinSlot.getOrDefault(b.getId() + ":OUT:4", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int est = blockPinSlot.getOrDefault(b.getId() + ":OUT:5", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int up = blockPinSlot.getOrDefault(b.getId() + ":OUT:6", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                writeWord(out, NativeMaraVm.OP_SCAN_INFO, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, scn, fst);
                writeU16(out, tck);
                writeU16(out, eth);
                writeU16(out, stn);
                writeU16(out, est);
                writeU16(out, up);
                writeU16(out, 0);
            }
            case "Main.System.SetInfo" -> {
                int dn = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int err = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int trg = inSlotAt(inSlots, firstArg);
                int rtc = inSlotAt(inSlots, firstArg + 1);
                int stn = inSlotAt(inSlots, firstArg + 2);
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_SET_INFO, 0, enSlot, dn, trg);
                writeU16(out, rtc);
                writeU16(out, stn);
                writeU16(out, err);
                writeU16(out, stIdx);
            }
            case "Main.System.SystemCmd" -> {
                int dn = blockPinSlot.getOrDefault(b.getId() + ":OUT:0", 0);
                int err = blockPinSlot.getOrDefault(b.getId() + ":OUT:1", NativeMaraVm.SLOT_ALWAYS_ENABLED);
                int trg = inSlotAt(inSlots, firstArg);
                // firstArg + 1 is visual-only Cmd pin; Arg is firstArg + 2
                int arg = inSlotAt(inSlots, firstArg + 2);
                String cmdStr = b.getCustomProperties().getOrDefault("SysCmd", "FAULT").trim().toUpperCase();
                int cmdCode = switch (cmdStr) {
                    case "STOP" -> 1;
                    case "PAUSE" -> 2;
                    case "ESTOP" -> 3;
                    case "CLEAR_RETENTIVE" -> 4;
                    case "FLUSH_RETENTIVE" -> 5;
                    case "REBOOT" -> 6;
                    case "ENTER_DFU" -> 7;
                    default -> 0; // FAULT
                };
                int stIdx = nextStateIdx++;
                writeWord(out, NativeMaraVm.OP_SYSTEM_CMD, cmdCode, enSlot, dn, trg);
                writeU16(out, arg);
                writeU16(out, err);
                writeU16(out, stIdx);
                writeU16(out, 0);
            }
            default -> {
                if (id.startsWith("Macro.User.")) {
                    emitMacroInstance(out, b, id.substring("Macro.User.".length()), enSlot, firstArg, inSlots, blockPinSlot);
                } else if ("Visual.Value".equals(id) && !b.getInputs().isEmpty()) {
                    int srcA = inSlotAt(inSlots, 0);
                    operandToSlot.put(b.getName() + ".In", srcA);
                } else if ("Visual.Segment".equals(id)) {
                    for (int i = 0; i < b.getInputs().size(); i++) {
                        operandToSlot.put(b.getName() + "." + b.getInputs().get(i).getShortName(), inSlotAt(inSlots, i));
                    }
                }
            }
        }

        boolean alwaysEnOut = "Main.Timers.Timer".equals(id)
                || "Main.Timers.TONR".equals(id)
                || "Main.Timers.WeeklySchedule".equals(id)
                || "Main.Timers.PulseGen".equals(id)
                || "Main.Timers.PulseLen".equals(id)
                || "Main.Timers.SinglePulse".equals(id)
                || "Main.Counters.CTU".equals(id)
                || "Main.Counters.CTD".equals(id)
                || "Bool.Toggle".equals(id)
                || "Control.PWM_SSR".equals(id)
                || "Main.System.ScanInfo".equals(id)
                || "IO.PWM".equals(id);
        int outNegEnSlot = alwaysEnOut ? NativeMaraVm.SLOT_ALWAYS_ENABLED : enSlot;
        for (int i = 0; i < b.getOutputs().size(); i++) {
            PinInstance outPin = b.getOutputs().get(i);
            if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                Integer outSlot = blockPinSlot.get(b.getId() + ":OUT:" + i);
                if (outSlot != null) {
                    writeWord(out, NativeMaraVm.OP_NOT, 0, outNegEnSlot, outSlot, outSlot);
                }
            }
        }
    }

    private void emitMacroInstance(ByteArrayOutputStream out, BlockInstance b, String macroName,
                                   int enSlot, int firstArg, int[] inSlots,
                                   Map<String, Integer> blockPinSlot) {
        if (currentProject == null) return;
        Page macroPage = null;
        for (Page p : currentProject.getPages()) {
            if (p.isMacro()) {
                String clean = p.getName().startsWith("*") ? p.getName().substring(1).trim() : p.getName().trim();
                if (clean.equalsIgnoreCase(macroName)) {
                    macroPage = p;
                    break;
                }
            }
        }
        if (macroPage == null) return;
        if (macroPage.getLanguage() == IecLanguage.ST) {
            emitStMacroInstance(out, b, macroPage, enSlot, firstArg, inSlots, blockPinSlot);
        } else if (macroPage.getLanguage() == IecLanguage.FBD) {
            emitFbdMacroInstance(out, b, macroPage, enSlot, firstArg, inSlots, blockPinSlot);
        }
    }

    private void emitFbdMacroInstance(ByteArrayOutputStream out, BlockInstance callerBlock, Page macroPage,
                                      int enSlot, int firstArg, int[] inSlots,
                                      Map<String, Integer> callerPinSlot) {
        Map<String, Integer> macroPinSlot = new HashMap<>();
        for (BlockInstance mb : macroPage.getAllBlockInstances()) {
            for (int i = 0; i < mb.getOutputs().size(); i++) {
                PinInstance outPin = mb.getOutputs().get(i);
                int slotId = allocSlot(outPin.getDataType());
                macroPinSlot.put(mb.getId() + ":OUT:" + i, slotId);
                if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                    addInitEntry(slotId, DataType.BOOL, "1");
                }
            }
        }

        // Copy caller inputs -> MacroIn output pin slots (cumulative across MacroIn blocks)
        int inOffset = 0;
        Map<String, Integer> macroOutBaseOffset = new HashMap<>();
        int outOffset = 0;
        for (BlockInstance mb : macroPage.getAllBlockInstances()) {
            if ("Macro.MacroIn".equals(mb.getDefinitionId())) {
                for (int i = 0; i < mb.getOutputs().size(); i++) {
                    Integer dstSlot = macroPinSlot.get(mb.getId() + ":OUT:" + i);
                    int callerIdx = firstArg + inOffset + i;
                    if (dstSlot != null && callerIdx < inSlots.length) {
                        writeWord(out, NativeMaraVm.OP_MOV, 0, enSlot, dstSlot, inSlotAt(inSlots, callerIdx));
                    }
                }
                inOffset += mb.getOutputs().size();
            } else if ("Macro.MacroOut".equals(mb.getDefinitionId())) {
                macroOutBaseOffset.put(mb.getId(), outOffset);
                outOffset += mb.getInputs().size();
            }
        }

        Map<String, Integer> macroWiredSlot = new HashMap<>();
        for (Wire w : macroPage.getWires()) {
            Integer srcSlot = macroPinSlot.get(w.getSourceBlockId() + ":OUT:" + w.getSourcePinIndex());
            if (srcSlot != null) {
                macroWiredSlot.put(w.getTargetBlockId() + ":IN:" + w.getTargetPinIndex(), srcSlot);
            }
        }

        boolean prevInMacro = this.currentInMacro;
        this.currentInMacro = true;
        try {
            List<BlockInstance> sorted = new ArrayList<>(macroPage.getAllBlockInstances());
            sorted.sort(Comparator.comparingInt(BlockInstance::getOrder));
            for (BlockInstance mb : sorted) {
                String mDef = mb.getDefinitionId();
                if ("Macro.MacroIn".equals(mDef)) continue;
                if ("Macro.MacroOut".equals(mDef)) {
                    int[] mIns = resolveAllInputs(out, mb, macroWiredSlot);
                    int base = macroOutBaseOffset.getOrDefault(mb.getId(), 0);
                    for (int i = 0; i < mb.getInputs().size(); i++) {
                        Integer dstSlot = callerPinSlot.get(callerBlock.getId() + ":OUT:" + (base + i));
                        if (dstSlot != null && i < mIns.length) {
                            writeWord(out, NativeMaraVm.OP_MOV, 0, enSlot, dstSlot, mIns[i]);
                        }
                    }
                    continue;
                }
                emitFbdBlock(out, mb, macroPinSlot, macroWiredSlot);
            }
        } finally {
            this.currentInMacro = prevInMacro;
        }
    }

    private void emitStMacroInstance(ByteArrayOutputStream out, BlockInstance b, Page macroPage,
                                     int enSlot, int firstArg, int[] inSlots,
                                     Map<String, Integer> blockPinSlot) {

        Map<String, Integer> varSlots = new HashMap<>();
        Map<String, DataType> varTypes = new HashMap<>();
        for (StVariable v : macroPage.getStVariables()) {
            int slotId = allocSlot(v.getDataType());
            varSlots.put(v.getName().toUpperCase(), slotId);
            varTypes.put(v.getName().toUpperCase(), v.getDataType());
            addInitEntry(slotId, v.getDataType(), v.getInitialValue());
        }

        // Copy FBD block inputs -> VAR_INPUT slots
        for (int i = firstArg; i < b.getInputs().size(); i++) {
            PinInstance inPin = b.getInputs().get(i);
            Integer dstSlot = varSlots.get(inPin.getShortName().toUpperCase());
            if (dstSlot != null) {
                int srcSlot = inSlotAt(inSlots, i);
                writeWord(out, NativeMaraVm.OP_MOV, 0, enSlot, dstSlot, srcSlot);
            }
        }

        // Compile ST body
        StBytecodeCompiler.compile(macroPage.getStCode(), out, varSlots, varTypes, new StBytecodeCompiler.SlotAllocator() {
            @Override
            public int allocTempSlot(DataType dt) {
                return allocSlot(dt);
            }

            @Override
            public void addConstInit(int slotId, DataType dt, String valStr) {
                addInitEntry(slotId, dt, valStr);
            }

            @Override
            public int allocConstSlot(DataType dt, String valStr) {
                return getOrAllocConstSlot(dt, valStr);
            }

            @Override
            public int allocStateIdx() {
                return nextStateIdx++;
            }

            @Override
            public void emitIoReadPrefix(String name, int slotId) {
                emitStIoReadPrefix(out, name, slotId);
            }

            @Override
            public void emitIoWriteSuffix(String name, int slotId) {
                emitStIoWriteSuffix(out, name, slotId);
            }

            @Override
            public int getOrAllocGlobalSlot(String name, DataType dt) {
                return getOrAllocRegSlot(name, dt);
            }

            @Override
            public DataType projectGlobalType(String upperName) {
                return projectGlobals().get(upperName);
            }
        });

        // Copy VAR_OUTPUT slots -> FBD block output pin slots
        for (int i = 0; i < b.getOutputs().size(); i++) {
            PinInstance outPin = b.getOutputs().get(i);
            Integer srcSlot = varSlots.get(outPin.getShortName().toUpperCase());
            Integer dstSlot = blockPinSlot.get(b.getId() + ":OUT:" + i);
            if (srcSlot != null && dstSlot != null) {
                writeWord(out, NativeMaraVm.OP_MOV, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, dstSlot, srcSlot);
            }
        }
    }

    private void emitStPage(ByteArrayOutputStream out, Page page) {
        Map<String, Integer> varSlots = new HashMap<>();
        Map<String, DataType> varTypes = new HashMap<>();
        for (StVariable v : page.getStVariables()) {
            int slotId = allocSlot(v.getDataType());
            varSlots.put(v.getName().toUpperCase(), slotId);
            varTypes.put(v.getName().toUpperCase(), v.getDataType());
            addInitEntry(slotId, v.getDataType(), v.getInitialValue());
            operandToSlot.put(page.getName() + "." + v.getName(), slotId);
            operandToSlot.putIfAbsent(v.getName(), slotId);
            slotToOperand.put(slotId, page.getName() + "." + v.getName());
        }
        StBytecodeCompiler.compile(page.getStCode(), out, varSlots, varTypes, new StBytecodeCompiler.SlotAllocator() {
            @Override
            public int allocTempSlot(DataType dt) {
                return allocSlot(dt);
            }

            @Override
            public void addConstInit(int slotId, DataType dt, String valStr) {
                addInitEntry(slotId, dt, valStr);
            }

            @Override
            public int allocConstSlot(DataType dt, String valStr) {
                return getOrAllocConstSlot(dt, valStr);
            }

            @Override
            public int allocStateIdx() {
                return nextStateIdx++;
            }

            @Override
            public void emitIoReadPrefix(String name, int slotId) {
                emitStIoReadPrefix(out, name, slotId);
            }

            @Override
            public void emitIoWriteSuffix(String name, int slotId) {
                emitStIoWriteSuffix(out, name, slotId);
            }

            @Override
            public int getOrAllocGlobalSlot(String name, DataType dt) {
                return getOrAllocRegSlot(name, dt);
            }

            @Override
            public DataType projectGlobalType(String upperName) {
                return projectGlobals().get(upperName);
            }
        });
    }

    private Map<String, DataType> projectGlobalsCache;

    /** Tags, registers, ladder coil names and memory bits, shared by every page. */
    private Map<String, DataType> projectGlobals() {
        if (projectGlobalsCache == null) {
            projectGlobalsCache = currentProject == null ? Map.of() : currentProject.getGlobalSymbols();
        }
        return projectGlobalsCache;
    }

    private int getOrAllocRegSlot(String name, DataType dt) {
        String key = name.trim().toUpperCase();
        Integer existing = regNameToSlot.get(key);
        if (existing != null) return existing;
        int slot = allocSlot(dt);
        regNameToSlot.put(key, slot);
        operandToSlot.putIfAbsent(name.trim(), slot);
        operandToSlot.putIfAbsent(key, slot);
        slotToOperand.putIfAbsent(slot, key);
        return slot;
    }

    private void emitLdPage(ByteArrayOutputStream[] threadStreams, Page page) {
        List<LadderRung> rungs = new ArrayList<>(page.getRungs());
        rungs.sort(Comparator.comparingInt(LadderRung::getOrder));

        for (LadderRung rung : rungs) {
            int tid = Math.clamp(rung.getThreadId(), 1, 5);
            ByteArrayOutputStream out = threadStreams[tid];
            emitLdSeries(out, rung.getNetwork(), getOrAllocConstSlot(DataType.BOOL, "1"));
        }
    }

    /** Emits a series list and returns the slot holding the power that leaves its end. */
    private int emitLdSeries(ByteArrayOutputStream out, List<LadderNode> series, int powerIn) {
        int power = powerIn;
        for (LadderNode node : series) {
            if (node instanceof LadderParallel par) {
                int merged = -1;
                for (List<LadderNode> branch : par.getBranches()) {
                    int bo = emitLdSeries(out, branch, power);
                    if (merged < 0) {
                        merged = bo;
                    } else {
                        int or = allocSlot(DataType.BOOL);
                        writeWord(out, NativeMaraVm.OP_OR, 2, NativeMaraVm.SLOT_ALWAYS_ENABLED, or, merged);
                        writeU16(out, bo);
                        writeU16(out, 0);
                        merged = or;
                    }
                }
                if (merged >= 0) power = merged;
            } else if (node instanceof LadderElement el) {
                if (el.getKind().isCoil()) {
                    emitLdCoil(out, el, power);
                } else {
                    power = emitLdSeriesElement(out, el, power);
                }
            }
        }
        return power;
    }

    private int emitLdSeriesElement(ByteArrayOutputStream out, LadderElement el, int powerInSlot) {
        LadderElement.Kind kind = el.getKind();
        if (kind.isContact()) {
            int opSlot = resolveLdOperandOrConst(out, el.getOperand(), DataType.BOOL);
            int flag = switch (kind) {
                case NO_CONTACT -> 0;
                case NC_CONTACT -> 1;
                case POS_EDGE_CONTACT -> 2;
                case NEG_EDGE_CONTACT -> 3;
                default -> 0;
            };
            int outSlot = allocSlot(DataType.BOOL);
            int stIdx = (flag >= 2) ? nextStateIdx++ : 0;
            writeWord(out, NativeMaraVm.OP_LD_CONTACT, flag, powerInSlot, outSlot, opSlot);
            writeU16(out, stIdx);
            writeU16(out, 0);
            return outSlot;
        }
        if (kind == LadderElement.Kind.FUNCTION_BLOCK && el.getBlockInstance() != null) {
            BlockInstance b = el.getBlockInstance();
            // Box outputs live in named slots, so T1.Q or C1.CV read the same value from any rung or page.
            Map<String, Integer> fbPinSlot = new HashMap<>();
            for (int i = 0; i < b.getOutputs().size(); i++) {
                PinInstance outPin = b.getOutputs().get(i);
                int slotId = getOrAllocRegSlot(b.getName() + "." + outPin.getShortName(), outPin.getDataType());
                fbPinSlot.put(b.getId() + ":OUT:" + i, slotId);
            }
            int powerPin = LadderBoxes.powerPinIndex(b);
            List<PinInstance> ins = b.getInputs();
            int[] inSlots = new int[ins.size()];
            for (int i = 0; i < ins.size(); i++) {
                PinInstance pin = ins.get(i);
                if (i == powerPin) {
                    inSlots[i] = powerInSlot;
                } else if (LadderBoxes.isEn(pin)) {
                    inSlots[i] = NativeMaraVm.SLOT_ALWAYS_ENABLED;
                } else {
                    inSlots[i] = resolveLdOperandOrConst(out, pin.getLadderOperand(), pin.getDataType());
                }
            }
            emitFbdBlockWithInputs(out, b, inSlots, fbPinSlot);

            for (int i = 0; i < b.getOutputs().size(); i++) {
                PinInstance outPin = b.getOutputs().get(i);
                String targetOp = outPin.getLadderOperand();
                if (LadderBoxes.hasOutputTarget(targetOp)) {
                    Integer outSlot = fbPinSlot.get(b.getId() + ":OUT:" + i);
                    if (outSlot != null) {
                        emitLdWriteOperand(out, targetOp, outPin.getDataType(), NativeMaraVm.SLOT_ALWAYS_ENABLED, outSlot);
                    }
                }
            }
            int q = LadderBoxes.powerOutIndex(b);
            if (q < 0) return powerInSlot;
            int qSlot = fbPinSlot.get(b.getId() + ":OUT:" + q);
            if (powerPin >= 0 && LadderBoxes.isEn(ins.get(powerPin))) {
                int outPower = allocSlot(DataType.BOOL);
                writeWord(out, NativeMaraVm.OP_AND, 2, NativeMaraVm.SLOT_ALWAYS_ENABLED, outPower, powerInSlot);
                writeU16(out, qSlot);
                writeU16(out, 0);
                return outPower;
            }
            return qSlot;
        }
        return powerInSlot;
    }

    private void emitLdCoil(ByteArrayOutputStream out, LadderElement coil, int finalPower) {
        if (coil.getKind() == LadderElement.Kind.ANALOG_COIL) {
            int srcSlot = resolveLdOperandOrConst(out, coil.getSourceOperand(), DataType.INT);
            emitLdWriteOperand(out, coil.getOperand(), DataType.INT, finalPower, srcSlot);
            return;
        }
        String op = coil.getOperand();
        int dstSlot = getOrAllocRegSlot(op, DataType.BOOL);
        int flag = switch (coil.getKind()) {
            case NORMAL_COIL -> 0;
            case NEGATED_COIL -> 1;
            case SET_COIL -> 2;
            case RESET_COIL -> 3;
            case POS_EDGE_COIL -> 4;
            case NEG_EDGE_COIL -> 5;
            default -> 0;
        };
        int stIdx = (flag >= 4) ? nextStateIdx++ : 0;
        writeWord(out, NativeMaraVm.OP_LD_COIL, flag, finalPower, dstSlot, 0);
        writeU16(out, stIdx);
        writeU16(out, 0);

        String u = op.trim().toUpperCase();
        if (u.matches("^(DO|DIO)\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_WRITE, NativeMaraVm.IO_DO, NativeMaraVm.SLOT_ALWAYS_ENABLED, parseIoChannel(u), dstSlot);
        }
    }

    private int resolveLdOperandOrConst(ByteArrayOutputStream out, String raw, DataType dt) {
        if (raw == null || raw.isBlank()) {
            int s = allocSlot(dt);
            addInitEntry(s, dt, "0");
            return s;
        }
        String t = raw.trim();
        String u = t.toUpperCase();
        if ("TRUE".equals(u) || "FALSE".equals(u)) {
            int s = allocSlot(DataType.BOOL);
            addInitEntry(s, DataType.BOOL, u);
            return s;
        }
        try {
            Double.parseDouble(t);
            int s = allocSlot(dt);
            addInitEntry(s, dt, t);
            return s;
        } catch (NumberFormatException ignored) {}

        if (u.matches("^DI\\d+$")) {
            int s = getOrAllocRegSlot(u, DataType.BOOL);
            writeWord(out, NativeMaraVm.OP_IO_READ, NativeMaraVm.IO_DI, NativeMaraVm.SLOT_ALWAYS_ENABLED, s, parseIoChannel(u));
            return s;
        }
        if (u.matches("^AI\\d+$")) {
            int s = getOrAllocRegSlot(u, DataType.INT);
            writeWord(out, NativeMaraVm.OP_IO_READ, NativeMaraVm.IO_AI, NativeMaraVm.SLOT_ALWAYS_ENABLED, s, parseIoChannel(u));
            return s;
        }
        return getOrAllocRegSlot(t, dt);
    }

    private void emitLdWriteOperand(ByteArrayOutputStream out, String targetOp, DataType dt, int enSlot, int srcSlot) {
        String u = targetOp.trim().toUpperCase();
        int dstSlot = getOrAllocRegSlot(targetOp, dt);
        writeWord(out, NativeMaraVm.OP_MOV, 0, enSlot, dstSlot, srcSlot);
        if (u.matches("^(DO|DIO)\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_WRITE, NativeMaraVm.IO_DO, enSlot, parseIoChannel(u), srcSlot);
        } else if (u.matches("^AO\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_WRITE, NativeMaraVm.IO_AO, enSlot, parseIoChannel(u), srcSlot);
        } else if (u.matches("^(PWM|SOFTPWM)\\d+$")) {
            var spec = cz.maramat.model.TargetPinMap.parsePwmChannel(u, u.startsWith("SOFTPWM"));
            int pwmFlags = NativeMaraVm.PWM_FLAG_DIRECT_DIO | (spec.softPwm() ? NativeMaraVm.PWM_FLAG_SOFT : 0);
            int frqSlot = allocSlot(DataType.INT);
            addInitEntry(frqSlot, DataType.INT, spec.softPwm() ? "2" : "1000");
            int actSlot = allocSlot(DataType.BOOL);
            writeWord(out, NativeMaraVm.OP_IO_PWM, pwmFlags, enSlot, actSlot, spec.dioNum());
            writeU16(out, frqSlot);
            writeU16(out, srcSlot);
        }
    }

    private static int inSlotAt(int[] inSlots, int idx) {
        return (idx >= 0 && idx < inSlots.length) ? inSlots[idx] : 0;
    }

    private int[] resolveAllInputs(ByteArrayOutputStream out, BlockInstance b, Map<String, Integer> wiredSourceSlot) {
        int n = b.getInputs().size();
        int[] slots = new int[n];
        for (int i = 0; i < n; i++) {
            slots[i] = resolveInput(out, b, i, wiredSourceSlot);
        }
        return slots;
    }

    private int resolveInput(ByteArrayOutputStream out, BlockInstance b, int pinIndex, Map<String, Integer> wiredSourceSlot) {
        PinInstance pin = (pinIndex < b.getInputs().size()) ? b.getInputs().get(pinIndex) : null;
        boolean negate = pin != null && pin.isNegated() && pin.getDataType() == DataType.BOOL;
        Integer wired = wiredSourceSlot.get(b.getId() + ":IN:" + pinIndex);
        if (wired != null) {
            int resultSlot = wired;
            if (negate) {
                int negSlot = allocSlot(DataType.BOOL);
                writeWord(out, NativeMaraVm.OP_NOT, 0, NativeMaraVm.SLOT_ALWAYS_ENABLED, negSlot, wired);
                resultSlot = negSlot;
            }
            if (pin != null) {
                String key = b.getName() + "." + pin.getShortName();
                operandToSlot.putIfAbsent(key, resultSlot);
            }
            return resultSlot;
        }
        if (pin == null) return 0;
        String constVal = pin.getConstantValue();
        if (negate) {
            double v = pin.getDataType().toNumericValue(constVal);
            constVal = (v == 0.0) ? "1" : "0";
        }
        int constSlot = getOrAllocConstSlot(pin.getDataType(), constVal);
        String key = b.getName() + "." + pin.getShortName();
        operandToSlot.putIfAbsent(key, constSlot);
        return constSlot;
    }

    private int getOrAllocConstSlot(DataType dt, String valStr) {
        int vmType = switch (dt) {
            case BOOL -> NativeMaraVm.TYPE_BOOL;
            case INT -> NativeMaraVm.TYPE_INT;
            case LONG -> NativeMaraVm.TYPE_LONG;
            case FLOAT -> NativeMaraVm.TYPE_FLOAT;
        };
        long rawBits = parseRawBits(dt, valStr);
        return constPool.computeIfAbsent(new ConstKey(vmType, rawBits), k -> {
            int s = allocSlot(dt);
            if (rawBits != 0L) {
                initEntries.add(new InitEntry(s, rawBits));
            }
            return s;
        });
    }

    private int allocSlot(DataType dt) {
        int type = switch (dt) {
            case BOOL -> NativeMaraVm.TYPE_BOOL;
            case INT -> NativeMaraVm.TYPE_INT;
            case LONG -> NativeMaraVm.TYPE_LONG;
            case FLOAT -> NativeMaraVm.TYPE_FLOAT;
        };
        int idx = nextSlotIndex[type]++;
        return NativeMaraVm.makeSlotId(type, idx);
    }

    private static long parseRawBits(DataType dt, String valStr) {
        double parsed = 0.0;
        if (valStr != null && !valStr.isBlank()) {
            try {
                if ("true".equalsIgnoreCase(valStr.trim())) parsed = 1.0;
                else if ("false".equalsIgnoreCase(valStr.trim())) parsed = 0.0;
                else parsed = Double.parseDouble(valStr.trim());
            } catch (NumberFormatException ignored) {}
        }
        return switch (dt) {
            case BOOL -> (parsed != 0.0) ? 1L : 0L;
            case INT -> Integer.toUnsignedLong((int) Math.round(parsed));
            case LONG -> Math.round(parsed);
            case FLOAT -> Integer.toUnsignedLong(Float.floatToRawIntBits((float) parsed));
        };
    }

    private void addInitEntry(int slotId, DataType dt, String valStr) {
        long rawBits = parseRawBits(dt, valStr);
        if (rawBits != 0L) {
            initEntries.add(new InitEntry(slotId, rawBits));
        }
    }

    private static int parseOptionalDoByte(String raw, int defVal) {
        if (raw == null || raw.isBlank() || "None".equalsIgnoreCase(raw.trim())) return 0xFF;
        String digits = raw.trim().replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return defVal;
        try {
            int n = Integer.parseInt(digits);
            return (n >= 0 && n <= 254) ? n : defVal;
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private static boolean hasInputPin(BlockInstance b, String shortName) {
        for (PinInstance p : b.getInputs()) {
            if (p.getShortName().equals(shortName)) return true;
        }
        return false;
    }

    private static double parseDoublePropOrDefault(String raw, double defVal) {
        if (raw == null || raw.isBlank()) return defVal;
        try { return Double.parseDouble(raw.trim()); } catch (NumberFormatException e) { return defVal; }
    }

    private static int findInputSlotByShortName(BlockInstance b, int[] inSlots, String shortName) {
        for (int i = 0; i < b.getInputs().size() && i < inSlots.length; i++) {
            if (shortName.equalsIgnoreCase(b.getInputs().get(i).getShortName())) {
                return inSlots[i];
            }
        }
        return -1;
    }

    private static int parseDioOrDefault(String raw, int defVal) {
        if (raw == null || raw.isBlank()) return defVal;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return defVal;
        try {
            return Math.clamp(Integer.parseInt(digits), 2, 27);
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private static int parseIntPropOrDefault(String raw, int defVal, int minVal, int maxVal) {
        if (raw == null || raw.isBlank()) return defVal;
        try {
            return Math.clamp(Integer.parseInt(raw.trim()), minVal, maxVal);
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private static int parseModbusRegType(String raw) {
        if (raw == null) return 2;
        String u = raw.toUpperCase();
        if (u.startsWith("MCO") || u.contains("COIL") || u.contains("0X")) return 0;
        if (u.startsWith("MDI") || u.contains("DISCRETE") || u.contains("1X")) return 1;
        if (u.startsWith("MIR") || u.contains("INPUT REG") || u.contains("3X")) return 3;
        return 2; // MHR - Modbus Holding Register
    }

    private static int parseHexByteOrDefault(String raw, int defVal) {
        if (raw == null || raw.isBlank()) return defVal;
        String token = raw.trim().split("\\s+")[0];
        if (token.startsWith("0x") || token.startsWith("0X")) {
            token = token.substring(2);
        }
        try {
            return Integer.parseInt(token, 16) & 0x7F;
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private static long parseOneWireRom64(String raw) {
        if (raw == null || raw.isBlank()) return 0L;
        String hex = raw.trim().replace("-", "").replace(":", "").replace(" ", "");
        if (hex.length() < 16) return 0L;
        long rom64 = 0L;
        try {
            for (int i = 0; i < 8; i++) {
                int b = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16) & 0xFF;
                rom64 |= ((long) b) << (i * 8);
            }
        } catch (NumberFormatException e) {
            return 0L;
        }
        return rom64;
    }

    private static void writeU64(ByteArrayOutputStream out, long val) {
        for (int i = 0; i < 8; i++) {
            out.write((int) ((val >>> (i * 8)) & 0xFFL));
        }
    }

    private static int parseIoChannel(String ref) {
        if (ref == null) return 0;
        String digits = ref.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return 0;
        try { return Integer.parseInt(digits); } catch (NumberFormatException e) { return 0; }
    }

    private static boolean isAnalogRef(String ref) {
        if (ref == null) return false;
        String u = ref.toUpperCase();
        return u.startsWith("AI") || u.startsWith("AO");
    }

    private static void emitTimeZoneRule(ByteArrayOutputStream out, cz.maramat.model.TimeZoneRule tz) {
        writeU16(out, tz.stdOffsetMin() & 0xFFFF);
        writeU16(out, tz.dstOffsetMin() & 0xFFFF);
        out.write(tz.startMonth() & 0xFF);
        out.write(tz.startWeek() & 0xFF);
        out.write(tz.startDow() & 0xFF);
        out.write(tz.startHour() & 0xFF);
        out.write(tz.endMonth() & 0xFF);
        out.write(tz.endWeek() & 0xFF);
        out.write(tz.endDow() & 0xFF);
        out.write(tz.endHour() & 0xFF);
        writeU16(out, 0); // reserved
    }

    private static void writeWord(ByteArrayOutputStream out, int op, int flags, int enSlot, int dst, int srcA) {
        out.write(op & 0xFF);
        out.write(flags & 0xFF);
        writeU16(out, enSlot);
        writeU16(out, dst);
        writeU16(out, srcA);
    }

    private static void writeU16(ByteArrayOutputStream out, int val) {
        out.write(val & 0xFF);
        out.write((val >>> 8) & 0xFF);
    }

    private static void writeU32(ByteArrayOutputStream out, int val) {
        out.write(val & 0xFF);
        out.write((val >>> 8) & 0xFF);
        out.write((val >>> 16) & 0xFF);
        out.write((val >>> 24) & 0xFF);
    }

    private void emitStIoReadPrefix(ByteArrayOutputStream out, String name, int slotId) {
        String u = name.toUpperCase();
        if (u.matches("^DI\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_READ, NativeMaraVm.IO_DI, NativeMaraVm.SLOT_ALWAYS_ENABLED, slotId, parseIoChannel(u));
        } else if (u.matches("^AI\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_READ, NativeMaraVm.IO_AI, NativeMaraVm.SLOT_ALWAYS_ENABLED, slotId, parseIoChannel(u));
        }
    }

    private void emitStIoWriteSuffix(ByteArrayOutputStream out, String name, int slotId) {
        String u = name.toUpperCase();
        if (u.matches("^(DO|DIO)\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_WRITE, NativeMaraVm.IO_DO, NativeMaraVm.SLOT_ALWAYS_ENABLED, parseIoChannel(u), slotId);
        } else if (u.matches("^AO\\d+$")) {
            writeWord(out, NativeMaraVm.OP_IO_WRITE, NativeMaraVm.IO_AO, NativeMaraVm.SLOT_ALWAYS_ENABLED, parseIoChannel(u), slotId);
        } else if (u.matches("^(PWM|SOFTPWM)\\d+$")) {
            var spec = cz.maramat.model.TargetPinMap.parsePwmChannel(u, u.startsWith("SOFTPWM"));
            int pwmFlags = NativeMaraVm.PWM_FLAG_DIRECT_DIO | (spec.softPwm() ? NativeMaraVm.PWM_FLAG_SOFT : 0);
            int frqSlot = allocSlot(DataType.INT);
            addInitEntry(frqSlot, DataType.INT, spec.softPwm() ? "2" : "1000");
            int actSlot = allocSlot(DataType.BOOL);
            writeWord(out, NativeMaraVm.OP_IO_PWM, pwmFlags, NativeMaraVm.SLOT_ALWAYS_ENABLED, actSlot, spec.dioNum());
            writeU16(out, frqSlot);
            writeU16(out, slotId);
        }
    }

    private static int parseHhMmToMinutes(String hhmm, int defMin) {
        if (hhmm == null || hhmm.isBlank()) return defMin;
        String[] parts = hhmm.trim().split(":");
        if (parts.length != 2) return defMin;
        try {
            int h = Math.clamp(Integer.parseInt(parts[0].trim()), 0, 23);
            int m = Math.clamp(Integer.parseInt(parts[1].trim()), 0, 59);
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return defMin;
        }
    }

    private static List<float[]> parseLutPairs(String tableData) {
        List<float[]> pairs = new ArrayList<>();
        if (tableData == null || tableData.isBlank()) return pairs;
        for (String tok : tableData.split("[,;\\n]+")) {
            String t = tok.trim();
            if (t.isEmpty()) continue;
            int eq = t.indexOf('=');
            if (eq < 0) eq = t.indexOf(':');
            if (eq <= 0 || eq >= t.length() - 1) continue;
            try {
                float x = Float.parseFloat(t.substring(0, eq).trim());
                float y = Float.parseFloat(t.substring(eq + 1).trim());
                pairs.add(new float[]{x, y});
            } catch (NumberFormatException ignored) {}
        }
        return pairs;
    }
}
