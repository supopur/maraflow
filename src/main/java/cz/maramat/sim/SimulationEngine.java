package cz.maramat.sim;

import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.EStopConfig;
import cz.maramat.model.GraphicElement;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.PlcThread;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.model.Wire;

import javax.swing.SwingUtilities;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class SimulationEngine {
    public enum State {
        STOPPED,
        RUNNING,
        PAUSED,
        WATCH_MODE
    }
    
    private volatile State state = State.STOPPED;
    private volatile double speedMultiplier = 1.0;
    private volatile boolean manualEStopButtonPressed = false;
    private volatile boolean eStopActive = false;
    private volatile int eStopTrippedMask = 0;
    private final AtomicInteger simulatedInterruptPulseCounter = new AtomicInteger(0);
    private final Map<String, Integer> simulatedInterruptPulseCounters = new ConcurrentHashMap<>();

    private final AtomicBoolean workerRunning = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();
    private final Object pauseLock = new Object();
    private volatile Project activeProject;
    private Thread virtualSimThread;
    private final Map<String, Double> virtualRegisters = new ConcurrentHashMap<>();
    private final Map<String, Page> macroRuntimePages = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Double>> stPersistentVars = new ConcurrentHashMap<>();
    private final Map<String, java.util.ArrayDeque<Double>> movingAvgWindows = new ConcurrentHashMap<>();
    private final Map<String, double[]> arrayRegisters = new ConcurrentHashMap<>();
    private final Map<String, Integer> blockLastInterruptPulseSeen = new ConcurrentHashMap<>();
    private final Map<String, Boolean> blockPendingRstClear = new ConcurrentHashMap<>();
    private final Map<String, Double> pidDerivPrev = new ConcurrentHashMap<>();
    private final Map<String, RestSimState> restSimStates = new ConcurrentHashMap<>();
    private final java.net.http.HttpClient restHttpClient = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofMillis(2000))
            .build();
    private final Set<String> externallyDrivenInputPins = ConcurrentHashMap.newKeySet();

    private static final class RestSimState {
        volatile boolean inFlight;
        volatile boolean done;
        volatile double lastOut;
        volatile int lastStatus = 200;
    }
    private final Runnable uiRepaintCallback;
    private final List<ScopeSampleListener> scopeListeners = new CopyOnWriteArrayList<>();
    private volatile boolean externalWatchActive = false;
    private volatile java.util.function.BiConsumer<String, Double> watchWriteForwarder;
    private volatile Runnable onStopHook;

    public interface ScopeSampleListener {
        void onScanCompleted(Project project, double simTimeSeconds);
    }

    public SimulationEngine(Runnable uiRepaintCallback) {
        this.uiRepaintCallback = uiRepaintCallback;
    }

    private static double getSimOut(BlockInstance b, String pinShortName, double defVal) {
        String raw = b.getCustomProperties().get("SimOut." + pinShortName);
        if (raw == null || raw.isBlank()) return defVal;
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private void launchAsyncRestCall(RestSimState st, boolean isPost, String url, String jsonKey, int timeoutMs, double txVal) {
        try {
            java.net.http.HttpRequest.Builder reqB = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(url))
                    .timeout(java.time.Duration.ofMillis(timeoutMs));
            if (isPost) {
                String body = jsonKey.isEmpty()
                        ? String.format(java.util.Locale.ROOT, "%.4f", txVal)
                        : String.format(java.util.Locale.ROOT, "{\"%s\":%.4f}", jsonKey, txVal);
                reqB.header("Content-Type", "application/json")
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body));
            } else {
                reqB.header("Accept", "application/json").GET();
            }
            restHttpClient.sendAsync(reqB.build(), java.net.http.HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        if (err != null || resp == null) {
                            st.lastStatus = -1;
                        } else {
                            st.lastStatus = resp.statusCode();
                            if (!isPost && resp.body() != null) {
                                Double parsed = parseJsonFloat(resp.body(), jsonKey);
                                if (parsed != null) st.lastOut = parsed;
                            }
                        }
                        st.done = true;
                        st.inFlight = false;
                    });
        } catch (Exception ex) {
            st.lastStatus = -1;
            st.done = true;
            st.inFlight = false;
        }
    }

    private static Double parseJsonFloat(String body, String key) {
        if (body == null || body.isBlank()) return null;
        String target = body;
        if (key != null && !key.isEmpty()) {
            java.util.regex.Matcher km = java.util.regex.Pattern
                    .compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"?([-+]?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?)\"?")
                    .matcher(body);
            if (km.find()) {
                try { return Double.parseDouble(km.group(1)); } catch (NumberFormatException ignored) {}
            }
            return null;
        }
        java.util.regex.Matcher nm = java.util.regex.Pattern
                .compile("([-+]?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?)")
                .matcher(target.trim());
        if (nm.find()) {
            try { return Double.parseDouble(nm.group(1)); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    public void addScopeListener(ScopeSampleListener l) {
        if (l != null && !scopeListeners.contains(l)) {
            scopeListeners.add(l);
        }
    }

    public void removeScopeListener(ScopeSampleListener l) {
        scopeListeners.remove(l);
    }

    public State getState() {
        return state;
    }

    public boolean isShowingLiveOutputs() {
        return state == State.RUNNING || state == State.PAUSED || state == State.WATCH_MODE;
    }

    public double getSpeedMultiplier() {
        return speedMultiplier;
    }

    public void setSpeedMultiplier(double speedMultiplier) {
        this.speedMultiplier = Math.max(0.001, speedMultiplier);
    }

    public double getOperandValue(Project project, String operand) {
        if (operand == null || operand.isBlank()) return 0.0;
        String key = operand.trim();

        // Check if operand is a BlockName.PinName or PageName.StVarName reference
        int dot = key.indexOf('.');
        if (dot > 0 && project != null) {
            String left = key.substring(0, dot);
            String right = key.substring(dot + 1);
            for (Page page : project.getPages()) {
                BlockInstance b = page.findBlockByName(left);
                if (b != null) {
                    for (PinInstance out : b.getOutputs()) {
                        if (out.getShortName().equalsIgnoreCase(right)) {
                            return out.getRuntimeValue();
                        }
                    }
                    for (PinInstance in : b.getInputs()) {
                        if (in.getShortName().equalsIgnoreCase(right)) {
                            return in.getRuntimeValue();
                        }
                    }
                }
                if (page.getName() != null && page.getName().equalsIgnoreCase(left)) {
                    StVariable stVar = page.findStVariableByName(right);
                    if (stVar != null) {
                        return stVar.getRuntimeValue();
                    }
                }
            }
        }

        // Check ST variables across pages first (single source of truth, O(1) per page)
        if (project != null) {
            for (Page page : project.getPages()) {
                StVariable stVar = page.findStVariableByName(key);
                if (stVar != null) {
                    return stVar.getRuntimeValue();
                }
            }
        }

        // Check virtual registers / hardware I/O / memory bits
        Double regVal = virtualRegisters.get(key.toUpperCase());
        if (regVal != null) return regVal;
        regVal = virtualRegisters.get(key);
        if (regVal != null) return regVal;

        // Otherwise try numeric literal
        try {
            if ("TRUE".equalsIgnoreCase(key)) return 1.0;
            if ("FALSE".equalsIgnoreCase(key)) return 0.0;
            return Double.parseDouble(key);
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    public void setOperandValue(String operand, double value) {
        setOperandValue(activeProject, operand, value);
    }

    public void setOperandValue(Project project, String operand, double value) {
        applyOperandValue(project, operand, value, true);
    }

    public void setOperandValueFromPlc(Project project, String operand, double value) {
        if (state != State.WATCH_MODE) return;
        applyOperandValue(project, operand, value, false);
    }

    private void applyOperandValue(Project project, String operand, double value, boolean forwardToPlc) {
        if (operand == null || operand.isBlank()) return;
        if (!forwardToPlc && state != State.WATCH_MODE) return;
        String key = operand.trim();
        if (forwardToPlc && state == State.WATCH_MODE && externalWatchActive) {
            var fwd = this.watchWriteForwarder;
            if (fwd != null) {
                fwd.accept(key, value);
            }
        }
        virtualRegisters.put(key, value);
        virtualRegisters.put(key.toUpperCase(), value);

        if (project != null) {
            int dot = key.indexOf('.');
            if (dot > 0) {
                String left = key.substring(0, dot);
                String right = key.substring(dot + 1);
                for (Page page : project.getPages()) {
                    BlockInstance b = page.findBlockByName(left);
                    if (b != null) {
                        if (b.getDefinitionId() != null && b.getDefinitionId().startsWith("Visual.Vars.")
                                && !b.getOutputs().isEmpty()) {
                            PinInstance out = b.getOutputs().getFirst();
                            double converted = DataType.convertValue(value, DataType.FLOAT, out.getDataType());
                            b.getCustomProperties().put("CurrentValue", formatOperandValue(out.getDataType(), converted));
                            if (out.isNegated() && out.getDataType() == DataType.BOOL) {
                                converted = (converted == 0.0) ? 1.0 : 0.0;
                            }
                            out.setRuntimeValue(converted);
                            String fullPin = (b.getName() + "." + out.getShortName()).toUpperCase();
                            for (GraphicElement ge : page.getGraphics()) {
                                if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON
                                        && ge.getBoundTargetPin().equalsIgnoreCase(fullPin)) {
                                    ge.setActiveState(converted != 0.0);
                                }
                            }
                            if (!forwardToPlc) {
                                propagateWatchedOutputWires(page, b, 0, out);
                            }
                        } else {
                            for (int oi = 0; oi < b.getOutputs().size(); oi++) {
                                PinInstance out = b.getOutputs().get(oi);
                                if (out.getShortName().equalsIgnoreCase(right)) {
                                    double converted = DataType.convertValue(value, DataType.FLOAT, out.getDataType());
                                    if (b.isInputRef()) {
                                        if (out.isNegated() && out.getDataType() == DataType.BOOL) {
                                            converted = (converted == 0.0) ? 1.0 : 0.0;
                                        }
                                        externallyDrivenInputPins.add((b.getName() + "." + out.getShortName()).toUpperCase());
                                    }
                                    out.setRuntimeValue(converted);
                                    if (b.isInputRef()) {
                                        String ch = b.getIoRefLabel();
                                        if (!ch.isBlank()) {
                                            virtualRegisters.put(ch, converted);
                                            virtualRegisters.put(ch.toUpperCase(), converted);
                                        }
                                    }
                                    if (!forwardToPlc) {
                                        propagateWatchedOutputWires(page, b, oi, out);
                                    }
                                }
                            }
                            for (PinInstance in : b.getInputs()) {
                                if (in.getShortName().equalsIgnoreCase(right)) {
                                    double converted = DataType.convertValue(value, DataType.FLOAT, in.getDataType());
                                    double effectiveIn = (in.isNegated() && in.getDataType() == DataType.BOOL)
                                            ? (converted == 0.0 ? 1.0 : 0.0)
                                            : converted;
                                    in.setRuntimeValue(effectiveIn);
                                    String fullPin = (b.getName() + "." + in.getShortName()).toUpperCase();
                                    externallyDrivenInputPins.add(fullPin);
                                    for (GraphicElement ge : page.getGraphics()) {
                                        if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON
                                                && ge.getBoundTargetPin().equalsIgnoreCase(fullPin)) {
                                            ge.setActiveState(converted != 0.0);
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (page.getName() != null && page.getName().equalsIgnoreCase(left)) {
                        StVariable stVar = page.findStVariableByName(right);
                        if (stVar != null) {
                            double converted = DataType.convertValue(value, DataType.FLOAT, stVar.getDataType());
                            stVar.setRuntimeValue(converted);
                            virtualRegisters.put(stVar.getName(), converted);
                            virtualRegisters.put(stVar.getName().toUpperCase(), converted);
                            updateStPersistentVar(page, stVar.getName(), converted);
                        }
                    }
                }
            } else {
                for (Page page : project.getPages()) {
                    StVariable stVar = page.findStVariableByName(key);
                    if (stVar != null) {
                        double converted = DataType.convertValue(value, DataType.FLOAT, stVar.getDataType());
                        stVar.setRuntimeValue(converted);
                        updateStPersistentVar(page, stVar.getName(), converted);
                    }
                }
            }
        }

        requestUiRepaint();
    }

    private void propagateWatchedOutputWires(Page page, BlockInstance srcBlock, int srcPinIdx, PinInstance srcOutPin) {
        for (Wire w : page.getWires()) {
            if (w.getSourceBlockId().equals(srcBlock.getId()) && w.getSourcePinIndex() == srcPinIdx) {
                BlockInstance dstBlock = page.findBlockById(w.getTargetBlockId());
                if (dstBlock != null && w.getTargetPinIndex() < dstBlock.getInputs().size()) {
                    PinInstance inPin = dstBlock.getInputs().get(w.getTargetPinIndex());
                    double converted = DataType.convertValue(srcOutPin.getRuntimeValue(), srcOutPin.getDataType(), inPin.getDataType());
                    if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                        converted = (converted == 0.0) ? 1.0 : 0.0;
                    }
                    inPin.setRuntimeValue(converted);
                    if (dstBlock.isOutputRef()) {
                        String ch = dstBlock.getIoRefLabel();
                        if (!ch.isBlank()) {
                            virtualRegisters.put(ch, converted);
                            virtualRegisters.put(ch.toUpperCase(), converted);
                        }
                    }
                }
            }
        }
    }

    private void updateStPersistentVar(Page page, String varName, double converted) {
        if (page == null || varName == null) return;
        Map<String, Double> localMap = stPersistentVars.get("PAGE:" + (page.getName() != null ? page.getName() : ""));
        if (localMap != null) {
            localMap.put(varName, converted);
        }
    }

    private static String formatOperandValue(DataType type, double value) {
        if (type == DataType.BOOL) {
            return (value != 0.0) ? "1" : "0";
        }
        if (type == DataType.INT || type == DataType.LONG) {
            return Long.toString(Math.round(value));
        }
        return Double.toString(value);
    }

    public void toggleBooleanOperand(Project project, String operand) {
        if (operand == null || operand.isBlank()) return;
        double cur = getOperandValue(project, operand);
        setOperandValue(project, operand, (cur != 0.0) ? 0.0 : 1.0);
    }

    public void startSimulation(Project project) {
        synchronized (lifecycleLock) {
            if (state == State.RUNNING) return;
            this.activeProject = project;
            if (state == State.STOPPED || state == State.WATCH_MODE) {
                resetAllBlocks(project);
            }
            state = State.RUNNING;
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
            if (workerRunning.compareAndSet(false, true)) {
                virtualSimThread = Thread.ofVirtual().name("Maraflow-Sim-Engine").start(() -> runLoop(project));
            }
        }
        requestUiRepaint();
    }

    public void pauseSimulation() {
        synchronized (lifecycleLock) {
            if (state == State.RUNNING) {
                state = State.PAUSED;
                requestUiRepaint();
            }
        }
    }

    public void stopSimulation(Project project) {
        Runnable hook = this.onStopHook;
        if (hook != null) {
            hook.run();
        }
        synchronized (lifecycleLock) {
            this.activeProject = project;
            state = State.STOPPED;
            this.externalWatchActive = false;
            this.watchWriteForwarder = null;
            this.restSimStates.clear();
            workerRunning.set(false);
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
            Thread t = virtualSimThread;
            if (t != null) {
                t.interrupt();
                if (t != Thread.currentThread()) {
                    try {
                        t.join(250);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
                virtualSimThread = null;
            }
            resetAllBlocks(project);
        }
        requestUiRepaint();
    }

    public void setOnStopHook(Runnable onStopHook) {
        this.onStopHook = onStopHook;
    }

    public void setExternalWatchActive(boolean externalWatchActive) {
        this.externalWatchActive = externalWatchActive;
    }

    public void setWatchWriteForwarder(java.util.function.BiConsumer<String, Double> forwarder) {
        this.watchWriteForwarder = forwarder;
    }

    public void enterWatchMode(Project project) {
        synchronized (lifecycleLock) {
            stopSimulation(project);
            this.activeProject = project;
            state = State.WATCH_MODE;
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
            if (workerRunning.compareAndSet(false, true)) {
                virtualSimThread = Thread.ofVirtual().name("Maraflow-Watch-Poller").start(() -> runLoop(project));
            }
        }
        requestUiRepaint();
    }

    public synchronized void setManualEStopButtonPressed(boolean pressed) {
        this.manualEStopButtonPressed = pressed;
        if (pressed) {
            this.eStopActive = true;
            this.eStopTrippedMask |= 0x8000;
        }
        requestUiRepaint();
    }

    public synchronized void manualResetEStop() {
        this.manualEStopButtonPressed = false;
        this.eStopActive = false;
        this.eStopTrippedMask = 0;
        requestUiRepaint();
    }

    public boolean isEStopActive() {
        return eStopActive;
    }

    public int getEStopTrippedMask() {
        return eStopTrippedMask;
    }

    public void fireSimulatedInterruptPulse() {
        fireSimulatedInterruptPulse(null);
    }

    public void fireSimulatedInterruptPulse(String targetSource) {
        if (targetSource == null || "ALL".equalsIgnoreCase(targetSource)) {
            this.simulatedInterruptPulseCounter.incrementAndGet();
            for (String k : simulatedInterruptPulseCounters.keySet()) {
                simulatedInterruptPulseCounters.merge(k, 1, Integer::sum);
            }
        } else {
            simulatedInterruptPulseCounters.merge(targetSource.toUpperCase(), 1, Integer::sum);
        }
        requestUiRepaint();
    }

    public static List<String> getListeningInterruptSources(Project project) {
        if (project == null) return List.of();
        Set<String> set = new LinkedHashSet<>();
        for (Page p : project.getPages()) {
            for (BlockInstance b : p.getBlocks()) {
                if ("Main.Execution.Interrupt".equals(b.getDefinitionId())) {
                    String src = b.getCustomProperties().getOrDefault("InterruptSource", "TIM_IC1");
                    if (!src.isBlank()) {
                        set.add(src.trim());
                    }
                }
            }
        }
        return new ArrayList<>(set);
    }

    private void resetAllBlocks(Project project) {
        virtualRegisters.clear();
        macroRuntimePages.clear();
        stPersistentVars.clear();
        movingAvgWindows.clear();
        arrayRegisters.clear();
        blockLastInterruptPulseSeen.clear();
        blockPendingRstClear.clear();
        pidDerivPrev.clear();
        externallyDrivenInputPins.clear();
        simulatedInterruptPulseCounters.clear();
        synchronized (this) {
            eStopActive = manualEStopButtonPressed;
            eStopTrippedMask = manualEStopButtonPressed ? 0x8000 : 0;
        }
        if (project == null) return;

        // Initialize Active-Low (NC) E-Stop channels to 1.0 (Closed = Safe) by default on reset
        EStopConfig cfg = project.getEStopConfig();
        if (cfg.isEnabled()) {
            for (EStopConfig.InputRule r : cfg.getInputRules()) {
                if (r.isEnabled() && r.isActiveLow()) {
                    virtualRegisters.put(r.getInputChannel().toUpperCase(), 1.0);
                }
            }
        }

        for (Page page : project.getPages()) {
            for (BlockInstance b : page.getBlocks()) {
                b.resetRuntimeState();
            }
            for (LadderRung r : page.getRungs()) {
                r.resetRuntimeState();
            }
            for (StVariable v : page.getStVariables()) {
                v.resetRuntimeState();
            }
            for (GraphicElement ge : page.getGraphics()) {
                ge.setActiveState(false);
            }
        }
    }

    private void updateEStopSupervision(Project project) {
        if (project == null) return;
        EStopConfig cfg = project.getEStopConfig();

        int mask = manualEStopButtonPressed ? 0x8000 : 0;
        if (cfg.isEnabled()) {
            List<EStopConfig.InputRule> rules = cfg.getInputRules();
            for (int i = 0; i < rules.size(); i++) {
                EStopConfig.InputRule rule = rules.get(i);
                if (!rule.isEnabled()) continue;
                double v = getOperandValue(project, rule.getInputChannel());
                boolean high = Math.abs(v) >= 0.5;
                boolean tripped = rule.isActiveLow() ? !high : high;
                if (tripped) {
                    mask |= (1 << Math.min(14, i));
                }
            }
        }

        if (mask != 0) {
            eStopActive = true;
            eStopTrippedMask = mask;
        } else if (!cfg.isEnabled() || !cfg.isRequireManualReset()) {
            eStopActive = false;
            eStopTrippedMask = 0;
        }
    }

    private void forceAllHardwareOutputsZero() {
        for (int i = 0; i < 28; i++) {
            virtualRegisters.put("DO" + i, 0.0);
        }
        for (int i = 0; i < 8; i++) {
            virtualRegisters.put("AO" + i, 0.0);
            virtualRegisters.put("PWM" + i, 0.0);
        }
    }

    private void runLoop(Project project) {
        double[] threadAccumMs = new double[6];
        double simTimeSeconds = 0.0;
        long lastWallNs = System.nanoTime();
        long lastUiRepaintMs = 0L;

        while (workerRunning.get()) {
            if (state != State.RUNNING && state != State.WATCH_MODE) {
                synchronized (pauseLock) {
                    while (workerRunning.get() && state != State.RUNNING && state != State.WATCH_MODE) {
                        try {
                            pauseLock.wait(100);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
                lastWallNs = System.nanoTime();
                continue;
            }

            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                break;
            }
            long nowNs = System.nanoTime();
            double wallDeltaMs = (nowNs - lastWallNs) / 1_000_000.0;
            lastWallNs = nowNs;

            if (state != State.RUNNING && state != State.WATCH_MODE) {
                continue;
            }

            if (!(state == State.WATCH_MODE && externalWatchActive)) {
                updateEStopSupervision(project);
                double effectiveMult = (state == State.WATCH_MODE) ? 1.0 : speedMultiplier;
                double simDeltaMs = wallDeltaMs * effectiveMult;
                simTimeSeconds += simDeltaMs / 1000.0;

                for (PlcThread pt : PlcThread.values()) {
                    int tid = pt.getId();
                    threadAccumMs[tid] += simDeltaMs;
                    double period = pt.getPeriodMs();
                    if (threadAccumMs[tid] >= period) {
                        int cycles = (int) Math.min(20, Math.floor(threadAccumMs[tid] / period));
                        threadAccumMs[tid] -= cycles * period;
                        try {
                            for (int c = 0; c < cycles; c++) {
                                executeThreadScan(project, tid, period, simTimeSeconds);
                            }
                        } catch (Exception ex) {
                            System.err.println("Simulation error in thread " + tid + ": " + ex.getMessage());
                            stopSimulation(project);
                            requestUiRepaint();
                            return;
                        }
                    }
                }
            } else {
                simTimeSeconds += wallDeltaMs / 1000.0;
            }

            for (ScopeSampleListener l : scopeListeners) {
                l.onScanCompleted(project, simTimeSeconds);
            }

            long nowMs = System.currentTimeMillis();
            if (nowMs - lastUiRepaintMs >= 33) {
                lastUiRepaintMs = nowMs;
                requestUiRepaint();
            }
        }
    }

    void stepOnceForTesting(Project project, double dtMs) {
        this.activeProject = project;
        updateEStopSupervision(project);
        for (int t = 0; t < 6; t++) {
            executeThreadScan(project, t, dtMs, 0.0);
        }
    }

    private void executeThreadScan(Project project, int threadId, double dtMs, double simTimeSeconds) {
        EStopConfig cfg = project.getEStopConfig();

        if (eStopActive) {
            if (cfg.getMode() == EStopConfig.Mode.DISABLE_OUTPUTS_AND_STOP) {
                forceAllHardwareOutputsZero();
                return;
            }
            // Mode 2: DEDICATED_ESTOP_PAGE -> Normal thread code stops immediately; execute ONLY dedicated E-Stop page(s)
            if (threadId == 1) {
                Page dedicated = project.findEStopPage();
                for (Page page : project.getPages()) {
                    if (page.isMacro()) continue;
                    if (page == dedicated || page.isEStopPage()) {
                        executeSinglePageScan(project, page, threadId, dtMs, simTimeSeconds, true);
                    }
                }
                flushPendingInterruptResets(project);
            }
            return;
        }

        // Normal operation: Execute all non-macro, non-EStop pages in project order
        for (Page page : project.getPages()) {
            if (page.isMacro() || page.isEStopPage()) continue;
            executeSinglePageScan(project, page, threadId, dtMs, simTimeSeconds, false);
        }

        flushPendingInterruptResets(project);
    }

    private void executeSinglePageScan(Project project, Page page, int threadId, double dtMs, double simTimeSeconds, boolean ignoreThreadFilterForEStop) {
        if (page.getLanguage() == IecLanguage.LD) {
            executeLadderPageScan(project, page, ignoreThreadFilterForEStop ? -1 : threadId, dtMs, simTimeSeconds);
            return;
        }
        if (page.getLanguage() == IecLanguage.ST) {
            if (ignoreThreadFilterForEStop || page.getStThreadId() == threadId) {
                executeStPageScan(project, page, dtMs);
            }
            return;
        }

        // FBD page execution
        PageScanIndex index = buildPageScanIndex(page);
        for (GraphicElement ge : page.getGraphics()) {
            if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON && !ge.getBoundTargetPin().isBlank()) {
                String target = ge.getBoundTargetPin();
                int dot = target.indexOf('.');
                if (dot > 0) {
                    String bName = target.substring(0, dot);
                    String pName = target.substring(dot + 1);
                    BlockInstance targetBlock = page.findBlockByName(bName);
                    if (targetBlock != null) {
                        for (int i = 0; i < targetBlock.getInputs().size(); i++) {
                            PinInstance pin = targetBlock.getInputs().get(i);
                            if (pin.getShortName().equalsIgnoreCase(pName)) {
                                double v = ge.isActiveState() ? 1.0 : 0.0;
                                if (pin.isNegated() && pin.getDataType() == DataType.BOOL) {
                                    v = (v == 0.0) ? 1.0 : 0.0;
                                }
                                pin.setRuntimeValue(v);
                            }
                        }
                        if (targetBlock.isInputRef()) {
                            for (PinInstance outPin : targetBlock.getOutputs()) {
                                if (outPin.getShortName().equalsIgnoreCase(pName)) {
                                    double v = ge.isActiveState() ? 1.0 : 0.0;
                                    if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                                        v = (v == 0.0) ? 1.0 : 0.0;
                                    }
                                    outPin.setRuntimeValue(v);
                                }
                            }
                        }
                    }
                }
            }
        }

        List<BlockInstance> threadBlocks = new ArrayList<>();
        for (BlockInstance b : page.getBlocks()) {
            if (ignoreThreadFilterForEStop || b.getThreadId() == threadId) {
                threadBlocks.add(b);
            }
        }
        threadBlocks.sort(Comparator.comparingInt(BlockInstance::getOrder));

        for (BlockInstance b : threadBlocks) {
            evaluateBlock(project, page, index, b, dtMs, simTimeSeconds, true, 0);
        }
    }

    private record PageScanIndex(
            Map<String, BlockInstance> blocksById,
            Map<String, Wire> wireByTargetPin,
            Set<String> visualButtonTargetsUpper
    ) {}

    private static PageScanIndex buildPageScanIndex(Page page) {
        List<BlockInstance> blocks = page.getBlocks();
        Map<String, BlockInstance> blocksById = new HashMap<>(Math.max(16, blocks.size() * 2));
        for (BlockInstance b : blocks) {
            blocksById.put(b.getId(), b);
        }
        List<Wire> wires = page.getWires();
        Map<String, Wire> wireByTargetPin = new HashMap<>(Math.max(16, wires.size() * 2));
        for (Wire w : wires) {
            wireByTargetPin.put(w.getTargetBlockId() + ":" + w.getTargetPinIndex(), w);
        }
        Set<String> visualTargets = new java.util.HashSet<>();
        for (GraphicElement ge : page.getGraphics()) {
            if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON && !ge.getBoundTargetPin().isBlank()) {
                visualTargets.add(ge.getBoundTargetPin().toUpperCase());
            }
        }
        return new PageScanIndex(blocksById, wireByTargetPin, visualTargets);
    }

    private void executeStPageScan(Project project, Page page, double dtMs) {
        Map<String, Double> localMap = stPersistentVars.computeIfAbsent(
                "PAGE:" + (page.getName() != null ? page.getName() : ""),
                k -> new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER)
        );
        for (StVariable v : page.getStVariables()) {
            if (v.getScope() == StVariable.Scope.VAR_TEMP) {
                localMap.put(v.getName(), v.getDataType().toNumericValue(v.getInitialValue()));
            } else {
                localMap.put(v.getName(), v.getRuntimeValue());
            }
        }

        StInterpreter.execute(page.getStCode(), localMap, new StInterpreter.OperandAccessor() {
            @Override
            public double readOperand(String name) {
                return getOperandValue(project, name);
            }

            @Override
            public void writeOperand(String name, double value) {
                setOperandValue(project, name, value);
            }
        }, dtMs);

        for (StVariable v : page.getStVariables()) {
            Double updated = localMap.get(v.getName());
            if (updated != null) {
                double converted = DataType.convertValue(updated, DataType.FLOAT, v.getDataType());
                v.setRuntimeValue(converted);
            }
        }
    }

    private void flushPendingInterruptResets(Project project) {
        if (blockPendingRstClear.isEmpty() || project == null) return;
        for (Page page : project.getPages()) {
            for (BlockInstance b : page.getAllBlockInstances()) {
                if ("Main.Execution.Interrupt".equals(b.getDefinitionId())
                        && Boolean.TRUE.equals(blockPendingRstClear.remove(b.getId()))) {
                    if (b.getCustomProperties().getOrDefault("CaptureMode", "").toUpperCase().contains("EDGE")) {
                        b.setInternalState1(0.0);
                        if (!b.getOutputs().isEmpty()) {
                            b.getOutputs().get(0).setRuntimeValue(0.0);
                        }
                    }
                    b.setInternalState2(0.0);
                    if (b.getOutputs().size() > 1) {
                        PinInstance flgOut = b.getOutputs().get(1);
                        flgOut.setRuntimeValue((flgOut.isNegated() && flgOut.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                    }
                }
            }
        }
    }

    private void executeLadderPageScan(Project project, Page page, int threadId, double dtMs, double simTimeSeconds) {
        List<LadderRung> threadRungs = new ArrayList<>();
        for (LadderRung rung : page.getRungs()) {
            if (threadId == -1 || rung.getThreadId() == threadId) {
                threadRungs.add(rung);
            }
        }
        threadRungs.sort(Comparator.comparingInt(LadderRung::getOrder));

        for (LadderRung rung : threadRungs) {
            boolean out = evaluateLadderSeries(project, page, rung.getNetwork(), true, dtMs, simTimeSeconds);
            rung.setRungOutputEnergized(out);
        }
    }

    /** Evaluates a series list from left to right and returns the power leaving its end. */
    private boolean evaluateLadderSeries(Project project, Page page, List<LadderNode> series, boolean powerIn, double dtMs, double simTimeSeconds) {
        boolean power = powerIn;
        for (LadderNode node : series) {
            if (node instanceof LadderParallel par) {
                par.setEnergizedIn(power);
                boolean any = false;
                for (List<LadderNode> branch : par.getBranches()) {
                    any |= evaluateLadderSeries(project, page, branch, power, dtMs, simTimeSeconds);
                }
                par.setEnergizedOut(any);
                power = any;
            } else if (node instanceof LadderElement el) {
                if (el.getKind().isCoil()) {
                    evaluateLadderCoil(project, el, power);
                    // A coil passes the power on unchanged, so elements may follow it.
                    el.setEnergizedOut(power);
                } else {
                    power = evaluateLadderSeriesElement(project, page, el, power, dtMs, simTimeSeconds);
                }
            }
        }
        return power;
    }

    private boolean evaluateLadderSeriesElement(Project project, Page page, LadderElement el, boolean powerIn, double dtMs, double simTimeSeconds) {
        el.setEnergizedIn(powerIn);
        LadderElement.Kind kind = el.getKind();

        if (kind.isContact()) {
            boolean rawVal = getOperandValue(project, el.getOperand()) != 0.0;
            el.setOperandState(rawVal);
            boolean prev = el.isPrevEdgeInput();
            el.setPrevEdgeInput(rawVal);

            boolean conducts = switch (kind) {
                case NO_CONTACT -> rawVal;
                case NC_CONTACT -> !rawVal;
                case POS_EDGE_CONTACT -> rawVal && !prev;
                case NEG_EDGE_CONTACT -> !rawVal && prev;
                default -> false;
            };
            boolean out = powerIn && conducts;
            el.setEnergizedOut(out);
            return out;
        }

        if (kind == LadderElement.Kind.FUNCTION_BLOCK && el.getBlockInstance() != null) {
            BlockInstance b = el.getBlockInstance();
            List<PinInstance> ins = b.getInputs();
            int powerPin = LadderBoxes.powerPinIndex(b);
            for (int i = 0; i < ins.size(); i++) {
                PinInstance pin = ins.get(i);
                if (i == powerPin) {
                    pin.setRuntimeValue(powerIn ? 1.0 : 0.0);
                } else if (LadderBoxes.isEn(pin)) {
                    // The box always runs; the power flow drives its IN, CU or CD pin.
                    pin.setRuntimeValue(1.0);
                } else {
                    pin.setRuntimeValue(getOperandValue(project, pin.getLadderOperand()));
                }
            }
            evaluateBlock(project, page, null, b, dtMs, simTimeSeconds, false, 0);

            for (PinInstance outPin : b.getOutputs()) {
                String targetOp = outPin.getLadderOperand();
                if (LadderBoxes.hasOutputTarget(targetOp)) {
                    setOperandValue(project, targetOp, outPin.getRuntimeValue());
                }
            }

            int q = LadderBoxes.powerOutIndex(b);
            boolean outPower;
            if (q < 0) {
                outPower = powerIn;
            } else if (powerPin >= 0 && LadderBoxes.isEn(ins.get(powerPin))) {
                outPower = powerIn && b.getOutputs().get(q).getRuntimeValue() != 0.0;
            } else {
                outPower = b.getOutputs().get(q).getRuntimeValue() != 0.0;
            }
            el.setOperandState(outPower);
            el.setEnergizedOut(outPower);
            return outPower;
        }

        el.setEnergizedOut(powerIn);
        return powerIn;
    }

    private void evaluateLadderCoil(Project project, LadderElement coil, boolean rungPower) {
        coil.setEnergizedIn(rungPower);
        boolean prev = coil.isPrevEdgeInput();
        coil.setPrevEdgeInput(rungPower);

        String op = coil.getOperand();
        switch (coil.getKind()) {
            case NORMAL_COIL -> {
                setOperandValue(project, op, rungPower ? 1.0 : 0.0);
                coil.setOperandState(rungPower);
                coil.setEnergizedOut(rungPower);
            }
            case NEGATED_COIL -> {
                boolean v = !rungPower;
                setOperandValue(project, op, v ? 1.0 : 0.0);
                coil.setOperandState(v);
                coil.setEnergizedOut(v);
            }
            case SET_COIL -> {
                if (rungPower) {
                    setOperandValue(project, op, 1.0);
                }
                boolean cur = getOperandValue(project, op) != 0.0;
                coil.setOperandState(cur);
                coil.setEnergizedOut(rungPower);
            }
            case RESET_COIL -> {
                if (rungPower) {
                    setOperandValue(project, op, 0.0);
                }
                boolean cur = getOperandValue(project, op) != 0.0;
                coil.setOperandState(cur);
                coil.setEnergizedOut(rungPower);
            }
            case POS_EDGE_COIL -> {
                boolean pulse = rungPower && !prev;
                setOperandValue(project, op, pulse ? 1.0 : 0.0);
                coil.setOperandState(pulse);
                coil.setEnergizedOut(pulse);
            }
            case NEG_EDGE_COIL -> {
                boolean pulse = !rungPower && prev;
                setOperandValue(project, op, pulse ? 1.0 : 0.0);
                coil.setOperandState(pulse);
                coil.setEnergizedOut(pulse);
            }
            case ANALOG_COIL -> {
                double srcVal = getOperandValue(project, coil.getSourceOperand());
                if (rungPower) {
                    setOperandValue(project, op, srcVal);
                }
                double curOut = getOperandValue(project, op);
                coil.setNumericRuntimeValue(curOut);
                coil.setOperandState(rungPower);
                coil.setEnergizedOut(rungPower);
            }
            default -> {}
        }
    }

    private static boolean isPinDrivenByVisualButton(Page page, PageScanIndex index, String targetPinKeyUpper) {
        if (index != null) {
            return !index.visualButtonTargetsUpper().isEmpty()
                    && index.visualButtonTargetsUpper().contains(targetPinKeyUpper);
        }
        for (GraphicElement ge : page.getGraphics()) {
            if (ge.getKind() == GraphicElement.Kind.VISUAL_BUTTON
                    && ge.getBoundTargetPin().equalsIgnoreCase(targetPinKeyUpper)) {
                return true;
            }
        }
        return false;
    }

    private void evaluateBlock(Project project, Page page, PageScanIndex index, BlockInstance b, double dtMs, double simTimeSeconds, boolean propagateFbdWires, int depth) {
        if (depth > 8) return;
        List<PinInstance> ins = b.getInputs();
        if (propagateFbdWires) {
            for (int i = 0; i < ins.size(); i++) {
                PinInstance inPin = ins.get(i);
                String targetPinKey = (b.getName() + "." + inPin.getShortName()).toUpperCase();
                boolean drivenByVisualButton = isPinDrivenByVisualButton(page, index, targetPinKey);
                boolean drivenExternally = externallyDrivenInputPins.contains(targetPinKey);

                Wire w = (index != null)
                        ? index.wireByTargetPin().get(b.getId() + ":" + i)
                        : page.findWireToInputPin(b.getId(), i);
                if (w != null) {
                    BlockInstance srcBlock = (index != null)
                            ? index.blocksById().get(w.getSourceBlockId())
                            : page.findBlockById(w.getSourceBlockId());
                    if (srcBlock != null && w.getSourcePinIndex() >= 0 && w.getSourcePinIndex() < srcBlock.getOutputs().size()) {
                        PinInstance outPin = srcBlock.getOutputs().get(w.getSourcePinIndex());
                        if (drivenByVisualButton || drivenExternally) {
                            if (srcBlock.isInputRef()) {
                                double rawDriven = inPin.getRuntimeValue();
                                if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                                    rawDriven = (rawDriven == 0.0) ? 1.0 : 0.0;
                                }
                                outPin.setRuntimeValue(DataType.convertValue(rawDriven, inPin.getDataType(), outPin.getDataType()));
                            }
                            continue;
                        }
                        if (srcBlock.isInputRef()) {
                            String ch = srcBlock.getCustomProperties().getOrDefault("Channel", "DI0").trim();
                            String irefOutKey = (srcBlock.getName() + "." + outPin.getShortName()).toUpperCase();
                            boolean chDriven = !ch.isEmpty() && (virtualRegisters.containsKey(ch.toUpperCase()) || virtualRegisters.containsKey(ch));
                            boolean irefPinDriven = externallyDrivenInputPins.contains(irefOutKey) || isPinDrivenByVisualButton(page, index, irefOutKey);
                            if (!chDriven && !irefPinDriven) {
                                double constVal = inPin.getDataType().toNumericValue(inPin.getConstantValue());
                                if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                                    constVal = (constVal == 0.0) ? 1.0 : 0.0;
                                }
                                inPin.setRuntimeValue(constVal);
                                continue;
                            }
                        }
                        double converted = DataType.convertValue(outPin.getRuntimeValue(), outPin.getDataType(), inPin.getDataType());
                        if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                            converted = (converted == 0.0) ? 1.0 : 0.0;
                        }
                        inPin.setRuntimeValue(converted);
                    }
                } else if (!drivenByVisualButton && !drivenExternally) {
                    double constVal = inPin.getDataType().toNumericValue(inPin.getConstantValue());
                    if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                        constVal = (constVal == 0.0) ? 1.0 : 0.0;
                    }
                    inPin.setRuntimeValue(constVal);
                }
            }
        }

        boolean hasEn = !ins.isEmpty() && ins.getFirst().getShortName().equals("En");
        boolean enHigh = !hasEn || (ins.getFirst().getRuntimeValue() != 0.0);
        boolean enRisingEdge = enHigh && !b.isPrevEnState();
        b.setPrevEnState(enHigh);

        String defId = b.getDefinitionId();

        if (defId.equals("Main.Execution.WriteReg")) {
            String regName = b.getCustomProperties().getOrDefault("RegisterName", "REG_0");
            String trigMode = b.getCustomProperties().getOrDefault("TriggerMode", "Continuous (While En=1)");
            boolean shouldWrite = trigMode.startsWith("Rising") ? enRisingEdge : enHigh;
            if (shouldWrite && ins.size() > 1) {
                double val = ins.get(1).getRuntimeValue();
                setOperandValue(project, regName, val);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance outPin = b.getOutputs().getFirst();
                    outPin.setRuntimeValue(DataType.convertValue(val, ins.get(1).getDataType(), outPin.getDataType()));
                }
            } else if (!b.getOutputs().isEmpty()) {
                PinInstance outPin = b.getOutputs().getFirst();
                double cur = getOperandValue(project, regName);
                outPin.setRuntimeValue(DataType.convertValue(cur, DataType.FLOAT, outPin.getDataType()));
            }
            if (propagateFbdWires) {
                applyOutputPinNegations(b);
            }
            return;
        }
        if (defId.equals("Main.Execution.ReadReg")) {
            String regName = b.getCustomProperties().getOrDefault("RegisterName", "REG_0");
            String trigMode = b.getCustomProperties().getOrDefault("TriggerMode", "Continuous (While En=1)");
            boolean shouldRead = trigMode.startsWith("Rising") ? enRisingEdge : enHigh;
            if (shouldRead && !b.getOutputs().isEmpty()) {
                PinInstance outPin = b.getOutputs().getFirst();
                double raw = getOperandValue(project, regName);
                outPin.setRuntimeValue(DataType.convertValue(raw, DataType.FLOAT, outPin.getDataType()));
                if (propagateFbdWires) {
                    applyOutputPinNegations(b);
                }
            }
            return;
        }

        if (!enHigh) {
            if ("Main.Timers.SinglePulse".equals(defId)) {
                b.setPrevTriggerState(false);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance firstOut = b.getOutputs().getFirst();
                    firstOut.setRuntimeValue((propagateFbdWires && firstOut.isNegated() && firstOut.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                }
            } else if ("IO.CH455G".equals(defId) && !b.getOutputs().isEmpty()) {
                b.getOutputs().getFirst().setRuntimeValue(0.0);
            } else if ("IO.PWM".equals(defId)) {
                String ch = b.getCustomProperties().getOrDefault("Channel", "PWM4");
                setOperandValue(project, ch, 0.0);
                if (!b.getOutputs().isEmpty()) {
                    b.getOutputs().getFirst().setRuntimeValue(0.0);
                }
            } else if ("Math.PID".equals(defId)) {
                b.setPrevTriggerState(false);
                // Firmware retains integral (internalState1) when En=0
                pidDerivPrev.remove(b.getId());
                for (int oi = 0; oi < b.getOutputs().size(); oi++) {
                    b.getOutputs().get(oi).setRuntimeValue(0.0);
                }
            } else if ("Main.Timers.Timer".equals(defId)) {
                String mode = b.getCustomProperties().getOrDefault("TimerMode", "TON").trim().toUpperCase();
                if ("TOF".equals(mode)) {
                    double pt = ins.size() > 2 ? ins.get(2).getRuntimeValue() : 1000.0;
                    b.setInternalState1(pt);
                    b.setPrevTriggerState(false);
                } else {
                    b.setInternalState1(0.0);
                    b.setPrevTriggerState(false);
                }
                if (b.getOutputs().size() > 0) {
                    PinInstance q = b.getOutputs().get(0);
                    q.setRuntimeValue((propagateFbdWires && q.isNegated() && q.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                }
                if (b.getOutputs().size() > 1) b.getOutputs().get(1).setRuntimeValue(b.getInternalState1());
            } else if ("Main.Timers.PulseGen".equals(defId) || "Main.Timers.PulseLen".equals(defId)) {
                b.setInternalState1(0.0);
                b.setPrevTriggerState(false);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance q = b.getOutputs().getFirst();
                    q.setRuntimeValue((propagateFbdWires && q.isNegated() && q.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                }
            } else if ("Bool.F_TRIG".equals(defId)) {
                boolean pulse = b.isPrevTriggerState();
                b.setPrevTriggerState(false);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance q = b.getOutputs().getFirst();
                    boolean neg = propagateFbdWires && q.isNegated() && q.getDataType() == DataType.BOOL;
                    q.setRuntimeValue((pulse ^ neg) ? 1.0 : 0.0);
                }
            } else if ("Bool.R_TRIG".equals(defId) || "Bool.Toggle".equals(defId)) {
                b.setPrevTriggerState(false);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance q = b.getOutputs().getFirst();
                    q.setRuntimeValue((propagateFbdWires && q.isNegated() && q.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                }
            } else if ("Control.SplitRange".equals(defId)) {
                if (b.getOutputs().size() > 0) b.getOutputs().get(0).setRuntimeValue(0.0);
                if (b.getOutputs().size() > 1) b.getOutputs().get(1).setRuntimeValue(0.0);
            } else if ("Control.PWM_SSR".equals(defId)) {
                b.setInternalState1(0.0);
                if (!b.getOutputs().isEmpty()) {
                    PinInstance q = b.getOutputs().getFirst();
                    q.setRuntimeValue((propagateFbdWires && q.isNegated() && q.getDataType() == DataType.BOOL) ? 1.0 : 0.0);
                }
            } else if ("IO.ServoPwm".equals(defId)) {
                String ch = b.getCustomProperties().getOrDefault("Channel", "PWM4");
                setOperandValue(project, ch, 0.0);
                if (b.getOutputs().size() > 1) {
                    b.getOutputs().get(1).setRuntimeValue(0.0);
                }
            } else if ("IO.StepperCoil".equals(defId) || "IO.StepperStepDir".equals(defId)) {
                if (b.getOutputs().size() > 1) b.getOutputs().get(1).setRuntimeValue(0.0);
                if (b.getOutputs().size() > 2) b.getOutputs().get(2).setRuntimeValue(0.0);
            }
            return;
        }

        if (defId.startsWith("Macro.User.")) {
            evaluateMacroBlock(project, b, dtMs, simTimeSeconds, depth);
            return;
        }

        List<PinInstance> outs = b.getOutputs();
        switch (defId) {
            case "IO.IREF" -> {
                String ch = b.getCustomProperties().getOrDefault("Channel", "DI0").trim();
                if (!outs.isEmpty()) {
                    PinInstance outPin = outs.getFirst();
                    String irefOutKey = (b.getName() + "." + outPin.getShortName()).toUpperCase();
                    if (externallyDrivenInputPins.contains(irefOutKey) || isPinDrivenByVisualButton(page, index, irefOutKey)) {
                        return;
                    }
                    boolean chDriven = !ch.isEmpty() && (virtualRegisters.containsKey(ch.toUpperCase()) || virtualRegisters.containsKey(ch));
                    if (chDriven) {
                        double val = getOperandValue(project, ch);
                        outPin.setRuntimeValue(outPin.getDataType() == DataType.BOOL ? (val != 0.0 ? 1.0 : 0.0) : val);
                    } else {
                        for (Wire w : page.getWires()) {
                            if (w.getSourceBlockId().equals(b.getId()) && w.getSourcePinIndex() == 0) {
                                BlockInstance dst = (index != null)
                                        ? index.blocksById().get(w.getTargetBlockId())
                                        : page.findBlockById(w.getTargetBlockId());
                                if (dst != null && w.getTargetPinIndex() < dst.getInputs().size()) {
                                    PinInstance dstIn = dst.getInputs().get(w.getTargetPinIndex());
                                    String dstKey = (dst.getName() + "." + dstIn.getShortName()).toUpperCase();
                                    if (externallyDrivenInputPins.contains(dstKey) || isPinDrivenByVisualButton(page, index, dstKey)) {
                                        double raw = dstIn.getRuntimeValue();
                                        if (dstIn.isNegated() && dstIn.getDataType() == DataType.BOOL) {
                                            raw = (raw == 0.0) ? 1.0 : 0.0;
                                        }
                                        outPin.setRuntimeValue(DataType.convertValue(raw, dstIn.getDataType(), outPin.getDataType()));
                                        return;
                                    }
                                }
                            }
                        }
                        return;
                    }
                }
            }
            case "IO.OREF" -> {
                String ch = b.getCustomProperties().getOrDefault("Channel", "DO0");
                if (!ins.isEmpty()) {
                    PinInstance inPin = ins.getFirst();
                    double val = inPin.getRuntimeValue();
                    setOperandValue(project, ch, inPin.getDataType() == DataType.BOOL ? (val != 0.0 ? 1.0 : 0.0) : val);
                }
            }
            case "IO.PWM" -> {
                String ch = b.getCustomProperties().getOrDefault("Channel", "PWM4");
                double freq = ins.size() > 1 ? ins.get(1).getRuntimeValue() : 0.0;
                double rawDuty = ins.size() > 2 ? ins.get(2).getRuntimeValue() : 0.0;
                if (Double.isNaN(freq) || Double.isInfinite(freq) || freq <= 0.0) {
                    setOperandValue(project, ch, 0.0);
                    if (!outs.isEmpty()) {
                        outs.getFirst().setRuntimeValue(0.0);
                    }
                } else {
                    double duty = (Double.isNaN(rawDuty) || Double.isInfinite(rawDuty))
                            ? 0.0
                            : Math.max(0.0, Math.min(100.0, rawDuty));
                    setOperandValue(project, ch, duty);
                    if (!outs.isEmpty()) {
                        outs.getFirst().setRuntimeValue(duty > 0.0 ? 1.0 : 0.0);
                    }
                }
            }
            case "IO.CH455G" -> {
                if (!outs.isEmpty()) {
                    outs.getFirst().setRuntimeValue(1.0);
                }
            }
            case "IO.StepperCoil", "IO.StepperStepDir" -> {
                boolean isCoil = "IO.StepperCoil".equals(defId);
                boolean run = findInputVal(ins, "Run", 0.0) != 0.0;
                long tgt = (long) findInputVal(ins, "Tgt", 0.0);
                double spd = Math.max(0.0, findInputVal(ins, "Spd", isCoil ? 200.0 : 800.0));
                boolean dir = findInputVal(ins, "Dir", 0.0) != 0.0;
                boolean hld = isCoil && findInputVal(ins, "Hld", 0.0) != 0.0;
                boolean rst = findInputVal(ins, "Rst", 0.0) != 0.0;
                String ctrlMode = b.getCustomProperties().getOrDefault("CtrlMode", "Relative Steps");
                double dtSec = Math.max(0.001, dtMs / 1000.0);

                double pos = rst ? 0.0 : b.getInternalState1();
                double rem = rst ? 0.0 : b.getInternalState2();
                boolean prevRun = b.isPrevTriggerState();
                b.setPrevTriggerState(run);
                boolean busy = false;
                boolean done = false;

                if (ctrlMode.startsWith("Vel")) {
                    if (run && spd > 0.0) {
                        pos += (dir ? -1.0 : 1.0) * spd * dtSec;
                        busy = true;
                    }
                } else if (ctrlMode.startsWith("Abs")) {
                    double diff = tgt - pos;
                    if (run && Math.abs(diff) >= 0.5 && spd > 0.0) {
                        double step = Math.min(Math.abs(diff), spd * dtSec);
                        pos += (diff > 0 ? step : -step);
                        busy = Math.abs(tgt - pos) >= 0.5;
                        done = !busy;
                    } else if (run && Math.abs(diff) < 0.5) {
                        pos = tgt;
                        done = true;
                    }
                } else {
                    if (run && !prevRun && tgt != 0 && spd > 0.0) {
                        rem = (dir ? -tgt : tgt);
                    }
                    if (Math.abs(rem) >= 0.5 && spd > 0.0) {
                        double step = Math.min(Math.abs(rem), spd * dtSec);
                        double signedStep = (rem > 0 ? step : -step);
                        pos += signedStep;
                        rem -= signedStep;
                        busy = Math.abs(rem) >= 0.5;
                        done = !busy;
                    }
                }
                b.setInternalState1(pos);
                b.setInternalState2(rem);

                if (isCoil) {
                    int coilCount = Integer.parseInt(b.getCustomProperties().getOrDefault("CoilCount", "4").replaceAll("[^0-9]", ""));
                    if (coilCount < 3 || coilCount > 5) coilCount = 4;
                    String[] coilKeys = {"CoilA", "CoilB", "CoilC", "CoilD", "CoilE"};
                    if (!busy && !hld) {
                        for (int ci = 0; ci < coilCount; ci++) {
                            setOperandValue(project, b.getCustomProperties().getOrDefault(coilKeys[ci], "None"), 0.0);
                        }
                    } else {
                        int phase = Math.floorMod((int) Math.round(pos), coilCount);
                        for (int ci = 0; ci < coilCount; ci++) {
                            setOperandValue(project, b.getCustomProperties().getOrDefault(coilKeys[ci], "None"), ci == phase ? 1.0 : 0.0);
                        }
                    }
                }

                if (outs.size() > 0) outs.get(0).setRuntimeValue(Math.round(pos));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(busy ? 1.0 : 0.0);
                if (outs.size() > 2) outs.get(2).setRuntimeValue(done ? 1.0 : 0.0);
                if (outs.size() > 3) outs.get(3).setRuntimeValue(0.0);
            }
            case "IO.ServoPwm" -> {
                String ch = b.getCustomProperties().getOrDefault("Channel", "PWM4");
                double minVal = parseDoubleOr(b.getCustomProperties().get("MinVal"), 0.0);
                double maxVal = parseDoubleOr(b.getCustomProperties().get("MaxVal"), 180.0);
                double lo = Math.min(minVal, maxVal), hi = Math.max(minVal, maxVal);
                double target = Math.max(lo, Math.min(hi, findInputVal(ins, "Pos", 90.0)));
                double spd = Math.max(0.0, findInputVal(ins, "Spd", 0.0));
                double dtSec = Math.max(0.001, dtMs / 1000.0);
                double cur = (!b.isPrevTriggerState() || spd <= 0.0) ? target : b.getInternalState1();
                if (b.isPrevTriggerState() && spd > 0.0) {
                    double maxStep = spd * dtSec;
                    double diff = target - cur;
                    cur += Math.abs(diff) <= maxStep ? diff : (diff > 0 ? maxStep : -maxStep);
                }
                b.setPrevTriggerState(true);
                b.setInternalState1(cur);
                double span = maxVal - minVal;
                double norm = Math.abs(span) > 1e-6 ? Math.max(0.0, Math.min(1.0, (cur - minVal) / span)) : 0.5;
                int freqHz = (int) Math.max(20, parseDoubleOr(b.getCustomProperties().get("FreqHz"), 50.0));
                double minUs = parseDoubleOr(b.getCustomProperties().get("MinUs"), 500.0);
                double maxUs = parseDoubleOr(b.getCustomProperties().get("MaxUs"), 2500.0);
                double pulseUs = minUs + norm * (maxUs - minUs);
                double dutyPct = (pulseUs / (1_000_000.0 / freqHz)) * 100.0;
                setOperandValue(project, ch, dutyPct);
                if (outs.size() > 0) outs.get(0).setRuntimeValue(cur);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(1.0);
            }
            case "IO.Encoder" -> {
                boolean rst = findInputVal(ins, "Rst", 0.0) != 0.0;
                String pinA = b.getCustomProperties().getOrDefault("PinA", "DI4");
                String pinB = b.getCustomProperties().getOrDefault("PinB", "DI5");
                boolean a = getOperandValue(project, pinA) != 0.0;
                boolean bSig = getOperandValue(project, pinB) != 0.0;
                int ab = (a ? 2 : 0) | (bSig ? 1 : 0);
                long cnt = rst ? 0L : (long) b.getInternalState1();
                if (!b.isPrevTriggerState()) {
                    b.setPrevTriggerState(true);
                    b.setInternalState2(ab);
                } else if (!rst) {
                    int prevAb = (int) b.getInternalState2();
                    int[] quad = {0, -1, 1, 0, 1, 0, 0, -1, -1, 0, 0, 1, 0, 1, -1, 0};
                    cnt += quad[((prevAb & 3) << 2) | ab];
                    b.setInternalState2(ab);
                }
                b.setInternalState1(cnt);
                if (outs.size() > 0) outs.get(0).setRuntimeValue(cnt);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(0.0);
            }
            case "IO.Tachometer" -> {
                boolean rst = findInputVal(ins, "Rst", 0.0) != 0.0;
                String pin = b.getCustomProperties().getOrDefault("InputPin", "DI2");
                String edgeMode = b.getCustomProperties().getOrDefault("TriggerEdge", "RISING").trim();
                double ppr = Math.max(1.0, parseDoubleOr(b.getCustomProperties().get("PulsesPerRev"), 2.0));
                boolean cur = getOperandValue(project, pin) != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(cur);
                boolean edge = "BOTH".equalsIgnoreCase(edgeMode) ? (cur != prev)
                        : ("FALLING".equalsIgnoreCase(edgeMode) ? (!cur && prev) : (cur && !prev));
                long cnt = rst ? 0L : (long) b.getInternalState1();
                double hz = rst ? 0.0 : b.getInternalState2();
                if (edge && !rst) {
                    cnt++;
                    hz = 1000.0 / Math.max(1.0, dtMs);
                } else if (!edge) {
                    hz *= 0.85;
                    if (hz < 0.05) hz = 0.0;
                }
                b.setInternalState1(cnt);
                b.setInternalState2(hz);
                if (outs.size() > 0) outs.get(0).setRuntimeValue((hz * 60.0) / ppr);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(hz);
                if (outs.size() > 2) outs.get(2).setRuntimeValue(cnt);
            }
            case "Comm.ModbusRTU.MbRtuRead", "Comm.ModbusRTU.MbRtuWrite" -> {
                boolean isWrite = defId.endsWith("Write");
                int slaveId = 1;
                int regAddr = 0;
                try { slaveId = Integer.parseInt(b.getCustomProperties().getOrDefault("SlaveId", "1").trim()); } catch (NumberFormatException ignored) {}
                try { regAddr = Integer.parseInt(b.getCustomProperties().getOrDefault("RegisterAddress", "0").trim()); } catch (NumberFormatException ignored) {}
                String key = "MB_RTU_" + slaveId + "_" + regAddr;
                if (isWrite) {
                    double v = ins.size() > 1 ? ins.get(1).getRuntimeValue() : 0.0;
                    virtualRegisters.put(key, v);
                    if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 1.0));
                    if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 0.0));
                } else {
                    double v = getSimOut(b, outs.isEmpty() ? "Val" : outs.get(0).getShortName(), virtualRegisters.getOrDefault(key, 0.0));
                    if (outs.size() > 0) outs.get(0).setRuntimeValue(v);
                    if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 1.0));
                    if (outs.size() > 2) outs.get(2).setRuntimeValue(getSimOut(b, outs.get(2).getShortName(), 0.0));
                }
            }
            case "Comm.REST.RestGet", "Comm.REST.RestPost" -> {
                boolean isPost = defId.endsWith("Post");
                if ("Simulate".equalsIgnoreCase(cz.maramat.settings.AppSettings.get().getRestSimMode())) {
                    if (isPost) {
                        if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 200.0));
                        if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 1.0));
                    } else {
                        if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 0.0));
                        if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 200.0));
                        if (outs.size() > 2) outs.get(2).setRuntimeValue(getSimOut(b, outs.get(2).getShortName(), 1.0));
                    }
                } else {
                    RestSimState st = restSimStates.computeIfAbsent(b.getId(), k -> new RestSimState());
                    if (st.done) {
                        st.done = false;
                        if (isPost) {
                            if (outs.size() > 0) outs.get(0).setRuntimeValue(st.lastStatus);
                            if (outs.size() > 1) outs.get(1).setRuntimeValue(1.0);
                        } else {
                            if (outs.size() > 0) outs.get(0).setRuntimeValue(st.lastOut);
                            if (outs.size() > 1) outs.get(1).setRuntimeValue(st.lastStatus);
                            if (outs.size() > 2) outs.get(2).setRuntimeValue(1.0);
                        }
                    } else {
                        if (!st.inFlight) {
                            st.inFlight = true;
                            String url = b.getCustomProperties().getOrDefault("EndpointUrl", "http://192.168.1.100/api/val").trim();
                            String key = b.getCustomProperties().getOrDefault("JsonKey", "value").trim();
                            int timeoutMs = 1000;
                            try {
                                timeoutMs = Math.clamp(Integer.parseInt(b.getCustomProperties().getOrDefault("TimeoutMs", "1000").trim()), 100, 10000);
                            } catch (Exception ignored) {}
                            double txVal = (isPost && ins.size() > 1) ? ins.get(1).getRuntimeValue() : 0.0;
                            launchAsyncRestCall(st, isPost, url, key, timeoutMs, txVal);
                        }
                        if (isPost) {
                            if (outs.size() > 0) outs.get(0).setRuntimeValue(st.lastStatus);
                            if (outs.size() > 1) outs.get(1).setRuntimeValue(0.0);
                        } else {
                            if (outs.size() > 0) outs.get(0).setRuntimeValue(st.lastOut);
                            if (outs.size() > 1) outs.get(1).setRuntimeValue(st.lastStatus);
                            if (outs.size() > 2) outs.get(2).setRuntimeValue(0.0);
                        }
                    }
                }
            }
            case "Comm.I2C.TMP75" -> {
                if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 25.0));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 1.0));
            }
            case "Comm.I2C.BME280" -> {
                if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 24.5));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 48.0));
                if (outs.size() > 2) outs.get(2).setRuntimeValue(getSimOut(b, outs.get(2).getShortName(), 1013.25));
                if (outs.size() > 3) outs.get(3).setRuntimeValue(getSimOut(b, outs.get(3).getShortName(), 1.0));
            }
            case "Comm.I2C.SHT40" -> {
                if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 24.5));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 48.0));
                if (outs.size() > 2) outs.get(2).setRuntimeValue(getSimOut(b, outs.get(2).getShortName(), 1.0));
            }
            case "Comm.DS18B20.DS18B20Read" -> {
                if (outs.size() > 0) outs.get(0).setRuntimeValue(getSimOut(b, outs.get(0).getShortName(), 22.5));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(getSimOut(b, outs.get(1).getShortName(), 1.0));
            }
            case "Bool.And", "Bool.Nand" -> {
                boolean res = true;
                for (int i = 1; i < ins.size(); i++) {
                    res &= (ins.get(i).getRuntimeValue() != 0.0);
                }
                if (defId.endsWith("Nand")) res = !res;
                outs.getFirst().setRuntimeValue(res ? 1.0 : 0.0);
            }
            case "Bool.Or", "Bool.Nor" -> {
                boolean res = false;
                for (int i = 1; i < ins.size(); i++) {
                    res |= (ins.get(i).getRuntimeValue() != 0.0);
                }
                if (defId.endsWith("Nor")) res = !res;
                outs.getFirst().setRuntimeValue(res ? 1.0 : 0.0);
            }
            case "Bool.Xor", "Bool.Xnor" -> {
                boolean res = false;
                for (int i = 1; i < ins.size(); i++) {
                    res ^= (ins.get(i).getRuntimeValue() != 0.0);
                }
                if (defId.endsWith("Xnor")) res = !res;
                outs.getFirst().setRuntimeValue(res ? 1.0 : 0.0);
            }
            case "Bool.Not" -> {
                boolean x = ins.get(1).getRuntimeValue() != 0.0;
                outs.getFirst().setRuntimeValue(x ? 0.0 : 1.0);
            }
            case "Bool.RS" -> {
                boolean s = ins.get(1).getRuntimeValue() != 0.0;
                boolean r = ins.get(2).getRuntimeValue() != 0.0;
                boolean q = b.getInternalState1() != 0.0;
                if (r) q = false;
                else if (s) q = true;
                b.setInternalState1(q ? 1.0 : 0.0);
                outs.get(0).setRuntimeValue(q ? 1.0 : 0.0);
                outs.get(1).setRuntimeValue(q ? 0.0 : 1.0);
            }
            case "Bool.SR" -> {
                boolean s = ins.get(1).getRuntimeValue() != 0.0;
                boolean r = ins.get(2).getRuntimeValue() != 0.0;
                boolean q = b.getInternalState1() != 0.0;
                if (s) q = true;
                else if (r) q = false;
                b.setInternalState1(q ? 1.0 : 0.0);
                outs.get(0).setRuntimeValue(q ? 1.0 : 0.0);
                outs.get(1).setRuntimeValue(q ? 0.0 : 1.0);
            }
            case "Bool.R_TRIG" -> {
                boolean cur = ins.get(1).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(cur);
                outs.get(0).setRuntimeValue(cur && !prev ? 1.0 : 0.0);
            }
            case "Bool.F_TRIG" -> {
                boolean cur = ins.get(1).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(cur);
                outs.get(0).setRuntimeValue(!cur && prev ? 1.0 : 0.0);
            }
            case "Bool.Toggle" -> {
                boolean clk = ins.get(1).getRuntimeValue() != 0.0;
                boolean s = ins.size() > 2 && ins.get(2).getRuntimeValue() != 0.0;
                boolean r = ins.size() > 3 && ins.get(3).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(clk);
                boolean q = b.getInternalState1() != 0.0;
                if (r) q = false;
                else if (s) q = true;
                else if (clk && !prev) q = !q;
                b.setInternalState1(q ? 1.0 : 0.0);
                outs.get(0).setRuntimeValue(q ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(q ? 0.0 : 1.0);
            }
            case "Math.Add" -> {
                double sum = 0.0;
                for (int i = 1; i < ins.size(); i++) sum += ins.get(i).getRuntimeValue();
                outs.getFirst().setRuntimeValue(DataType.convertValue(sum, DataType.FLOAT, outs.getFirst().getDataType()));
            }
            case "Math.Sub" -> {
                double res = ins.size() > 1 ? ins.get(1).getRuntimeValue() : 0.0;
                for (int i = 2; i < ins.size(); i++) res -= ins.get(i).getRuntimeValue();
                outs.getFirst().setRuntimeValue(DataType.convertValue(res, DataType.FLOAT, outs.getFirst().getDataType()));
            }
            case "Math.Mul" -> {
                double prod = 1.0;
                for (int i = 1; i < ins.size(); i++) prod *= ins.get(i).getRuntimeValue();
                outs.getFirst().setRuntimeValue(DataType.convertValue(prod, DataType.FLOAT, outs.getFirst().getDataType()));
            }
            case "Math.Div" -> {
                double a = ins.get(1).getRuntimeValue();
                double d = ins.get(2).getRuntimeValue();
                if (Math.abs(d) < 1e-12) {
                    outs.get(0).setRuntimeValue(0.0);
                    outs.get(1).setRuntimeValue(1.0);
                    if (outs.size() > 2) outs.get(2).setRuntimeValue(0.0);
                } else {
                    outs.get(0).setRuntimeValue(DataType.convertValue(a / d, DataType.FLOAT, outs.get(0).getDataType()));
                    outs.get(1).setRuntimeValue(0.0);
                    if (outs.size() > 2) {
                        double rem = (outs.get(2).getDataType() == DataType.FLOAT)
                                ? (a % d)
                                : (double) ((long) a % (long) d);
                        outs.get(2).setRuntimeValue(DataType.convertValue(rem, DataType.FLOAT, outs.get(2).getDataType()));
                    }
                }
            }
            case "Math.Mod" -> {
                double a = ins.get(1).getRuntimeValue();
                double d = ins.get(2).getRuntimeValue();
                if (outs.get(0).getDataType() == DataType.FLOAT) {
                    if (Math.abs(d) < 1e-12) {
                        outs.get(0).setRuntimeValue(0.0);
                        outs.get(1).setRuntimeValue(1.0);
                    } else {
                        outs.get(0).setRuntimeValue(DataType.convertValue(a % d, DataType.FLOAT, DataType.FLOAT));
                        outs.get(1).setRuntimeValue(0.0);
                    }
                } else {
                    long la = (long) a;
                    long ld = (long) d;
                    if (ld == 0) {
                        outs.get(0).setRuntimeValue(0.0);
                        outs.get(1).setRuntimeValue(1.0);
                    } else {
                        outs.get(0).setRuntimeValue((double) (la % ld));
                        outs.get(1).setRuntimeValue(0.0);
                    }
                }
            }
            case "Math.Min" -> {
                double m = ins.get(1).getRuntimeValue();
                for (int i = 2; i < ins.size(); i++) m = Math.min(m, ins.get(i).getRuntimeValue());
                outs.getFirst().setRuntimeValue(m);
            }
            case "Math.Max" -> {
                double m = ins.get(1).getRuntimeValue();
                for (int i = 2; i < ins.size(); i++) m = Math.max(m, ins.get(i).getRuntimeValue());
                outs.getFirst().setRuntimeValue(m);
            }
            case "Math.Abs" -> outs.getFirst().setRuntimeValue(Math.abs(ins.get(1).getRuntimeValue()));
            case "Math.Neg" -> outs.getFirst().setRuntimeValue(-ins.get(1).getRuntimeValue());
            case "Math.Sqrt" -> outs.getFirst().setRuntimeValue(Math.sqrt(Math.max(0.0, ins.get(1).getRuntimeValue())));
            case "Math.Sin" -> outs.getFirst().setRuntimeValue(Math.sin(ins.get(1).getRuntimeValue()));
            case "Math.Cos" -> outs.getFirst().setRuntimeValue(Math.cos(ins.get(1).getRuntimeValue()));
            case "Math.Tan" -> outs.getFirst().setRuntimeValue(Math.tan(ins.get(1).getRuntimeValue()));
            case "Math.Asin" -> outs.getFirst().setRuntimeValue(Math.asin(Math.clamp(ins.get(1).getRuntimeValue(), -1.0, 1.0)));
            case "Math.Acos" -> outs.getFirst().setRuntimeValue(Math.acos(Math.clamp(ins.get(1).getRuntimeValue(), -1.0, 1.0)));
            case "Math.Atan2" -> outs.getFirst().setRuntimeValue(Math.atan2(ins.get(1).getRuntimeValue(), ins.get(2).getRuntimeValue()));
            case "Math.Ln" -> {
                double a = ins.get(1).getRuntimeValue();
                outs.getFirst().setRuntimeValue(a > 0.0 ? Math.log(a) : 0.0);
            }
            case "Math.Log10" -> {
                double a = ins.get(1).getRuntimeValue();
                outs.getFirst().setRuntimeValue(a > 0.0 ? Math.log10(a) : 0.0);
            }
            case "Math.Exp" -> outs.getFirst().setRuntimeValue(Math.exp(ins.get(1).getRuntimeValue()));
            case "Math.Pow" -> {
                double r = Math.pow(ins.get(1).getRuntimeValue(), ins.get(2).getRuntimeValue());
                outs.getFirst().setRuntimeValue((Double.isNaN(r) || Double.isInfinite(r)) ? 0.0 : r);
            }
            case "Math.Bitwise" -> {
                int a = (int) ins.get(1).getRuntimeValue();
                int bVal = (int) ins.get(2).getRuntimeValue();
                int sh = bVal & 31;
                String op = b.getCustomProperties().getOrDefault("BitOp", "BAND").trim().toUpperCase();
                int r = switch (op) {
                    case "BOR" -> a | bVal;
                    case "BXOR" -> a ^ bVal;
                    case "BNOT" -> ~a;
                    case "SHL" -> a << sh;
                    case "SHR" -> a >>> sh;
                    case "ROL" -> Integer.rotateLeft(a, sh);
                    case "ROR" -> Integer.rotateRight(a, sh);
                    case "BSET" -> a | (1 << sh);
                    case "BCLR" -> a & ~(1 << sh);
                    case "BTST" -> (a >>> sh) & 1;
                    default -> a & bVal;
                };
                outs.getFirst().setRuntimeValue(r);
            }
            case "Math.Clamp" -> {
                double v = ins.get(1).getRuntimeValue();
                double lo = ins.get(2).getRuntimeValue();
                double hi = ins.get(3).getRuntimeValue();
                outs.getFirst().setRuntimeValue(Math.clamp(v, Math.min(lo, hi), Math.max(lo, hi)));
            }
            case "Math.Random" -> {
                boolean trig = ins.get(1).getRuntimeValue() != 0.0;
                boolean prevTrig = b.isPrevTriggerState();
                b.setPrevTriggerState(trig);

                double lo = ins.get(2).getRuntimeValue();
                double hi = ins.get(3).getRuntimeValue();
                double minVal = Math.min(lo, hi);
                double maxVal = Math.max(lo, hi);

                boolean shouldSample = (trig && !prevTrig) || (b.getInternalState2() < 0.5);
                if (shouldSample) {
                    double r;
                    if (outs.getFirst().getDataType() == DataType.FLOAT) {
                        r = minVal + Math.random() * (maxVal - minVal);
                    } else {
                        long minI = (long) Math.floor(minVal);
                        long maxI = (long) Math.floor(maxVal);
                        if (maxI <= minI) {
                            r = minI;
                        } else {
                            r = minI + (long) (Math.random() * (maxI - minI + 1));
                        }
                    }
                    b.setInternalState1(r);
                    b.setInternalState2(1.0); // Marks that initial sample occurred
                }
                double currentVal = b.getInternalState1();
                outs.getFirst().setRuntimeValue(DataType.convertValue(currentVal, DataType.FLOAT, outs.getFirst().getDataType()));
            }
            case "Math.Scale" -> {
                double inVal = ins.get(1).getRuntimeValue();
                double iLo = ins.get(2).getRuntimeValue();
                double iHi = ins.get(3).getRuntimeValue();
                double oLo = ins.get(4).getRuntimeValue();
                double oHi = ins.get(5).getRuntimeValue();
                double span = iHi - iLo;
                double scaled = (Math.abs(span) < 1e-12) ? oLo : (oLo + ((inVal - iLo) / span) * (oHi - oLo));
                outs.getFirst().setRuntimeValue(DataType.convertValue(scaled, DataType.FLOAT, outs.getFirst().getDataType()));
            }
            case "Math.PID" -> {
                double pv = findInputVal(ins, "PV", 0.0);
                double sp = findInputVal(ins, "SP", 0.0);
                double kp = findInputVal(ins, "Kp", 1.0);
                double ki = findInputVal(ins, "Ki", 0.0);
                double kd = findInputVal(ins, "Kd", 0.0);
                boolean man = findInputVal(ins, "Man", 0.0) != 0.0;
                double manOut = findInputVal(ins, "MIn", findInputVal(ins, "ManOut", 0.0));
                double defMin = parseDoubleOr(b.getCustomProperties().get("OutMin"), 0.0);
                double defMax = parseDoubleOr(b.getCustomProperties().get("OutMax"), 100.0);
                double minRaw = findInputVal(ins, "Min", findInputVal(ins, "OutMin", defMin));
                double maxRaw = findInputVal(ins, "Max", findInputVal(ins, "OutMax", defMax));
                double lo = Math.min(minRaw, maxRaw);
                double hi = Math.max(minRaw, maxRaw);
                double ff = findInputVal(ins, "FF", 0.0);
                boolean rst = findInputVal(ins, "Rst", 0.0) != 0.0;

                boolean direct = b.getCustomProperties().getOrDefault("Action", "Reverse").startsWith("Direct");
                boolean isa = b.getCustomProperties().getOrDefault("GainForm", "Parallel").startsWith("ISA");
                boolean derivOnErr = b.getCustomProperties().getOrDefault("DerivSource", "On Measurement").contains("Error");
                double tfSec = Math.max(0.0, parseDoubleOr(b.getCustomProperties().get("DerivFilterTf"), 0.05));
                double deadband = Math.max(0.0, parseDoubleOr(b.getCustomProperties().get("Deadband"), 0.0));
                double dtSec = Math.max(0.0005, dtMs / 1000.0);

                if (rst) {
                    b.setInternalState1(0.0);
                    b.setInternalState2(derivOnErr ? 0.0 : pv);
                    b.setPrevTriggerState(true);
                    double outZ = Math.max(lo, Math.min(hi, ff));
                    if (outs.size() > 0) outs.get(0).setRuntimeValue(outZ);
                    if (outs.size() > 1) outs.get(1).setRuntimeValue(0.0);
                    if (outs.size() > 2) outs.get(2).setRuntimeValue((outZ <= lo || outZ >= hi) ? 1.0 : 0.0);
                    break;
                }

                double rawErr = direct ? (pv - sp) : (sp - pv);
                double effErr = rawErr;
                if (deadband > 0.0) {
                    if (Math.abs(rawErr) <= deadband) {
                        effErr = 0.0;
                    } else {
                        effErr = rawErr > 0.0 ? (rawErr - deadband) : (rawErr + deadband);
                    }
                }
                double kiEff = isa ? (ki > 1e-6 ? kp / ki : 0.0) : ki;
                double kdEff = isa ? (kp * kd) : kd;

                if (!b.isPrevTriggerState()) {
                    b.setInternalState2(derivOnErr ? effErr : pv);
                    b.setInternalState1(Math.max(lo, Math.min(hi, b.getInternalState1())));
                    b.setPrevTriggerState(true);
                }

                double pTerm = kp * effErr;
                double outVal;
                boolean saturated;
                if (man) {
                    outVal = Math.max(lo, Math.min(hi, manOut));
                    double iTrack = Math.max(lo - pTerm - ff, Math.min(hi - pTerm - ff, outVal - pTerm - ff));
                    b.setInternalState1(iTrack);
                    b.setInternalState2(derivOnErr ? effErr : pv);
                    saturated = (manOut <= lo || manOut >= hi);
                } else {
                    double prevSample = b.getInternalState2();
                    double measDelta = direct ? (pv - prevSample) : -(pv - prevSample);
                    double delta = derivOnErr ? (effErr - prevSample) : measDelta;
                    double dPrev = pidDerivPrev.getOrDefault(b.getId(), 0.0);
                    double dTerm = (tfSec > 1e-5)
                            ? ((tfSec * dPrev + kdEff * delta) / (tfSec + dtSec))
                            : ((kdEff * delta) / dtSec);
                    pidDerivPrev.put(b.getId(), dTerm);
                    b.setInternalState2(derivOnErr ? effErr : pv);

                    double iTerm = b.getInternalState1();
                    if (kiEff == 0.0) {
                        iTerm = 0.0;
                    } else {
                        double iCand = iTerm + kiEff * effErr * dtSec;
                        double unsat = pTerm + iCand + dTerm + ff;
                        if (!((unsat > hi && effErr > 0.0) || (unsat < lo && effErr < 0.0))) {
                            iTerm = Math.max(lo - pTerm - ff, Math.min(hi - pTerm - ff, iCand));
                        }
                    }
                    b.setInternalState1(iTerm);
                    double rawOut = pTerm + iTerm + dTerm + ff;
                    outVal = Math.max(lo, Math.min(hi, rawOut));
                    saturated = (rawOut <= lo || rawOut >= hi);
                }

                if (outs.size() > 0) outs.get(0).setRuntimeValue(outVal);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(rawErr);
                if (outs.size() > 2) outs.get(2).setRuntimeValue(saturated ? 1.0 : 0.0);
            }
            case "Main.Comparators.EQ" -> outs.getFirst().setRuntimeValue(Math.abs(ins.get(1).getRuntimeValue() - ins.get(2).getRuntimeValue()) < 1e-6 ? 1.0 : 0.0);
            case "Main.Comparators.NE" -> outs.getFirst().setRuntimeValue(Math.abs(ins.get(1).getRuntimeValue() - ins.get(2).getRuntimeValue()) >= 1e-6 ? 1.0 : 0.0);
            case "Main.Comparators.GT" -> outs.getFirst().setRuntimeValue(ins.get(1).getRuntimeValue() > ins.get(2).getRuntimeValue() ? 1.0 : 0.0);
            case "Main.Comparators.GE" -> outs.getFirst().setRuntimeValue(ins.get(1).getRuntimeValue() >= ins.get(2).getRuntimeValue() ? 1.0 : 0.0);
            case "Main.Comparators.LT" -> outs.getFirst().setRuntimeValue(ins.get(1).getRuntimeValue() < ins.get(2).getRuntimeValue() ? 1.0 : 0.0);
            case "Main.Comparators.LE" -> outs.getFirst().setRuntimeValue(ins.get(1).getRuntimeValue() <= ins.get(2).getRuntimeValue() ? 1.0 : 0.0);
            case "Main.Comparators.InRange" -> {
                double in = ins.get(1).getRuntimeValue();
                double min = ins.get(2).getRuntimeValue();
                double max = ins.get(3).getRuntimeValue();
                double lo = Math.min(min, max);
                double hi = Math.max(min, max);
                outs.getFirst().setRuntimeValue((in >= lo && in <= hi) ? 1.0 : 0.0);
            }
            case "Main.Comparators.Hysteresis" -> {
                double in = ins.get(1).getRuntimeValue();
                double lo = ins.get(2).getRuntimeValue();
                double hi = ins.get(3).getRuntimeValue();
                boolean q = b.getInternalState1() != 0.0;
                if (in >= hi) q = true;
                else if (in <= lo) q = false;
                b.setInternalState1(q ? 1.0 : 0.0);
                outs.getFirst().setRuntimeValue(q ? 1.0 : 0.0);
            }
            case "Main.Filters.MovingAvg" -> {
                double in = ins.get(1).getRuntimeValue();
                boolean rst = ins.size() > 2 && ins.get(2).getRuntimeValue() != 0.0;
                int winSize = 8;
                try {
                    winSize = Math.max(1, Math.min(256, Integer.parseInt(b.getCustomProperties().getOrDefault("WindowSize", "8").trim())));
                } catch (NumberFormatException ignored) {}
                java.util.ArrayDeque<Double> win = movingAvgWindows.computeIfAbsent(b.getId(), k -> new java.util.ArrayDeque<>());
                if (rst) win.clear();
                win.addLast(in);
                while (win.size() > winSize) win.removeFirst();
                double sum = 0.0;
                for (double v : win) sum += v;
                outs.getFirst().setRuntimeValue(win.isEmpty() ? in : sum / win.size());
            }
            case "Main.Filters.LowPass" -> {
                double in = ins.get(1).getRuntimeValue();
                double alpha = Math.clamp(ins.get(2).getRuntimeValue(), 0.0, 1.0);
                double y;
                if (b.getInternalState2() < 0.5) {
                    y = in;
                    b.setInternalState2(1.0);
                } else {
                    double prev = b.getInternalState1();
                    y = prev + alpha * (in - prev);
                }
                b.setInternalState1(y);
                outs.getFirst().setRuntimeValue(y);
            }
            case "Main.Filters.Debounce" -> {
                boolean in = ins.get(1).getRuntimeValue() != 0.0;
                double tMs = Math.max(0.0, ins.get(2).getRuntimeValue());
                boolean outState = b.getInternalState2() != 0.0;
                double et = b.getInternalState1();
                if (in != outState) {
                    et += dtMs;
                    if (et >= tMs) {
                        outState = in;
                        et = 0.0;
                    }
                } else {
                    et = 0.0;
                }
                b.setInternalState1(et);
                b.setInternalState2(outState ? 1.0 : 0.0);
                outs.getFirst().setRuntimeValue(outState ? 1.0 : 0.0);
            }
            case "Main.Arrays.ArrayRead" -> {
                String arrName = b.getCustomProperties().getOrDefault("ArrayName", "ARR_0");
                double[] arr = arrayRegisters.computeIfAbsent(arrName, k -> new double[64]);
                int idx = (int) Math.floor(ins.get(1).getRuntimeValue());
                boolean oob = idx < 0 || idx >= arr.length;
                if (outs.size() > 0) outs.get(0).setRuntimeValue(oob ? 0.0 : DataType.convertValue(arr[idx], DataType.FLOAT, outs.get(0).getDataType()));
                if (outs.size() > 1) outs.get(1).setRuntimeValue(oob ? 1.0 : 0.0);
            }
            case "Main.Arrays.ArrayWrite" -> {
                String arrName = b.getCustomProperties().getOrDefault("ArrayName", "ARR_0");
                double[] arr = arrayRegisters.computeIfAbsent(arrName, k -> new double[64]);
                int idx = (int) Math.floor(ins.get(1).getRuntimeValue());
                double val = ins.size() > 2 ? ins.get(2).getRuntimeValue() : 0.0;
                boolean oob = idx < 0 || idx >= arr.length;
                if (!oob) arr[idx] = val;
                if (!outs.isEmpty()) outs.getFirst().setRuntimeValue(oob ? 1.0 : 0.0);
            }
            case "Main.Switches.Sel" -> {
                boolean g = ins.get(1).getRuntimeValue() != 0.0;
                outs.getFirst().setRuntimeValue(g ? ins.get(3).getRuntimeValue() : ins.get(2).getRuntimeValue());
            }
            case "Main.Switches.Mux" -> {
                int adr = (int) ins.get(1).getRuntimeValue();
                int channelCount = ins.size() - 2;
                if (channelCount > 0) {
                    int idx = Math.clamp(adr, 0, channelCount - 1);
                    outs.getFirst().setRuntimeValue(ins.get(2 + idx).getRuntimeValue());
                }
            }
            case "Main.Switches.Demux" -> {
                int adr = (int) ins.get(1).getRuntimeValue();
                double in = ins.size() > 2 ? ins.get(2).getRuntimeValue() : 0.0;
                for (int i = 0; i < outs.size(); i++) {
                    outs.get(i).setRuntimeValue(i == adr ? in : 0.0);
                }
            }
            case "Main.Timers.Timer" -> {
                boolean in = ins.get(1).getRuntimeValue() != 0.0;
                double pt = Math.max(0.0, ins.get(2).getRuntimeValue());
                String mode = b.getCustomProperties().getOrDefault("TimerMode", "TON").trim().toUpperCase();
                double et = b.getInternalState1();
                boolean qOut;
                if (mode.startsWith("TOF")) {
                    boolean everHigh = b.getInternalState2() != 0.0;
                    if (in) {
                        et = 0.0;
                        everHigh = true;
                        qOut = true;
                    } else if (everHigh) {
                        et = Math.min(pt, et + dtMs);
                        if (et >= pt) {
                            everHigh = false;
                            qOut = false;
                        } else {
                            qOut = true;
                        }
                    } else {
                        et = 0.0;
                        qOut = false;
                    }
                    b.setInternalState2(everHigh ? 1.0 : 0.0);
                } else if (mode.startsWith("TP")) {
                    boolean prevIn = b.isPrevTriggerState();
                    b.setPrevTriggerState(in);
                    boolean active = b.getInternalState2() != 0.0;
                    if (!active && in && !prevIn) {
                        active = true;
                        et = 0.0;
                    }
                    if (active) {
                        et += dtMs;
                        if (et >= pt) {
                            active = false;
                            et = pt;
                        }
                    }
                    b.setInternalState2(active ? 1.0 : 0.0);
                    qOut = active;
                } else {
                    if (in) {
                        et = Math.min(pt, et + dtMs);
                    } else {
                        et = 0.0;
                    }
                    qOut = in && et >= pt;
                }
                b.setInternalState1(et);
                outs.get(0).setRuntimeValue(qOut ? 1.0 : 0.0);
                outs.get(1).setRuntimeValue((int) et);
            }
            case "Main.Timers.TONR" -> {
                boolean in = ins.get(1).getRuntimeValue() != 0.0;
                double pt = Math.max(0.0, ins.get(2).getRuntimeValue());
                boolean rst = ins.size() > 3 && ins.get(3).getRuntimeValue() != 0.0;
                double et = b.getInternalState1();
                if (rst) et = 0.0;
                else if (in) et = Math.min(pt, et + dtMs);
                b.setInternalState1(et);
                outs.get(0).setRuntimeValue((pt > 0.0 && et >= pt) ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue((int) et);
            }
            case "Main.Timers.WeeklySchedule" -> {
                java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
                int dow = now.getDayOfWeek().getValue() - 1; // 0=Mon..6=Sun
                int minOfDay = now.getHour() * 60 + now.getMinute();
                String mask = b.getCustomProperties().getOrDefault("DaysMask", "1111100").trim();
                boolean dayOk = dow >= 0 && dow < mask.length() && mask.charAt(dow) == '1';
                int onMin = 480, offMin = 1020;
                try {
                    String[] p1 = b.getCustomProperties().getOrDefault("OnTime", "08:00").trim().split(":");
                    onMin = Integer.parseInt(p1[0]) * 60 + Integer.parseInt(p1[1]);
                } catch (Exception ignored) {}
                try {
                    String[] p2 = b.getCustomProperties().getOrDefault("OffTime", "17:00").trim().split(":");
                    offMin = Integer.parseInt(p2[0]) * 60 + Integer.parseInt(p2[1]);
                } catch (Exception ignored) {}
                boolean inWin = (onMin <= offMin) ? (minOfDay >= onMin && minOfDay < offMin) : (minOfDay >= onMin || minOfDay < offMin);
                outs.get(0).setRuntimeValue((dayOk && inWin) ? 1.0 : 0.0);
            }
            case "Main.Counters.CTU" -> {
                boolean cu = ins.get(1).getRuntimeValue() != 0.0;
                boolean r = ins.get(2).getRuntimeValue() != 0.0;
                int pv = (int) ins.get(3).getRuntimeValue();
                boolean ld = ins.size() > 4 && ins.get(4).getRuntimeValue() != 0.0;
                int lv = ins.size() > 5 ? (int) ins.get(5).getRuntimeValue() : 0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(cu);
                int cv = (int) b.getInternalState1();
                if (r) cv = 0;
                else if (ld) cv = lv;
                else if (cu && !prev) cv++;
                b.setInternalState1(cv);
                outs.get(0).setRuntimeValue(cv >= pv ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(cv);
            }
            case "Main.Counters.CTD" -> {
                boolean cd = ins.get(1).getRuntimeValue() != 0.0;
                boolean ld = ins.get(2).getRuntimeValue() != 0.0;
                int pv = (int) ins.get(3).getRuntimeValue();
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(cd);
                int cv = (int) b.getInternalState1();
                if (ld) cv = pv;
                else if (cd && !prev && cv > 0) cv--;
                b.setInternalState1(cv);
                outs.get(0).setRuntimeValue(cv <= 0 ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(cv);
            }
            case "Main.Conversion.WordSwap" -> {
                int w0 = (int) ins.get(1).getRuntimeValue();
                int w1 = ins.size() > 2 ? (int) ins.get(2).getRuntimeValue() : 0;
                String op = b.getCustomProperties().getOrDefault("WordOp", "PackWords").trim();
                if ("UnpackWords".equalsIgnoreCase(op)) {
                    outs.get(0).setRuntimeValue(w0 & 0xFFFF);
                    if (outs.size() > 1) outs.get(1).setRuntimeValue((w0 >>> 16) & 0xFFFF);
                } else if ("SwapBytes".equalsIgnoreCase(op)) {
                    outs.get(0).setRuntimeValue(((w0 & 0x00FF) << 8) | ((w0 & 0xFF00) >>> 8));
                } else {
                    outs.get(0).setRuntimeValue(((w1 & 0xFFFF) << 16) | (w0 & 0xFFFF));
                }
            }
            case "Control.Ramp" -> {
                double target = ins.get(1).getRuntimeValue();
                double upRate = Math.abs(ins.get(2).getRuntimeValue());
                double dnRate = Math.abs(ins.get(3).getRuntimeValue());
                boolean rst = ins.size() > 4 && ins.get(4).getRuntimeValue() != 0.0;
                double cur = b.getInternalState1();
                if (rst || b.getInternalState2() == 0.0) {
                    cur = target;
                    b.setInternalState2(1.0);
                } else {
                    double dtS = dtMs * 0.001;
                    if (target > cur) {
                        double step = upRate > 0.0 ? upRate * dtS : (target - cur);
                        cur = Math.min(target, cur + step);
                    } else if (target < cur) {
                        double step = dnRate > 0.0 ? dnRate * dtS : (cur - target);
                        cur = Math.max(target, cur - step);
                    }
                }
                b.setInternalState1(cur);
                outs.get(0).setRuntimeValue(cur);
            }
            case "Control.LookupTable" -> {
                double x = ins.get(1).getRuntimeValue();
                boolean interp = b.getCustomProperties().getOrDefault("LutMode", "Table").toLowerCase().contains("interp");
                String data = b.getCustomProperties().getOrDefault("TableData", "");
                java.util.List<double[]> pairs = new java.util.ArrayList<>();
                for (String tok : data.split("[,;\\n]+")) {
                    String t = tok.trim();
                    int eq = t.indexOf('=');
                    if (eq < 0) eq = t.indexOf(':');
                    if (eq > 0 && eq < t.length() - 1) {
                        try {
                            pairs.add(new double[]{Double.parseDouble(t.substring(0, eq).trim()), Double.parseDouble(t.substring(eq + 1).trim())});
                        } catch (NumberFormatException ignored) {}
                    }
                }
                double yOut = 0.0;
                boolean err = true;
                if (!pairs.isEmpty()) {
                    if (!interp) {
                        for (double[] pr : pairs) {
                            if (Math.abs(pr[0] - x) < 0.5) { yOut = pr[1]; err = false; break; }
                        }
                    } else {
                        err = false;
                        if (x <= pairs.get(0)[0] || pairs.size() == 1) yOut = pairs.get(0)[1];
                        else {
                            boolean found = false;
                            for (int i = 0; i + 1 < pairs.size(); i++) {
                                if (x <= pairs.get(i + 1)[0]) {
                                    double dx = pairs.get(i + 1)[0] - pairs.get(i)[0];
                                    yOut = Math.abs(dx) < 1e-9 ? pairs.get(i)[1] : pairs.get(i)[1] + ((x - pairs.get(i)[0]) / dx) * (pairs.get(i + 1)[1] - pairs.get(i)[1]);
                                    found = true;
                                    break;
                                }
                            }
                            if (!found) yOut = pairs.get(pairs.size() - 1)[1];
                        }
                    }
                }
                outs.get(0).setRuntimeValue(yOut);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(err ? 1.0 : 0.0);
            }
            case "Control.Deadband" -> {
                double in = ins.get(1).getRuntimeValue();
                double db = Math.abs(ins.get(2).getRuntimeValue());
                double cur = b.getInternalState1();
                if (b.getInternalState2() == 0.0) {
                    cur = in;
                    b.setInternalState2(1.0);
                } else if (Math.abs(in - cur) > db) {
                    cur = in;
                }
                b.setInternalState1(cur);
                outs.get(0).setRuntimeValue(cur);
            }
            case "Control.SplitRange" -> {
                double in = ins.get(1).getRuntimeValue();
                double mid = Math.clamp(ins.get(2).getRuntimeValue(), 0.0, 100.0);
                double y1 = (in < mid && mid > 0.0) ? Math.min(100.0, ((mid - in) / mid) * 100.0) : 0.0;
                double y2 = (in > mid && mid < 100.0) ? Math.min(100.0, ((in - mid) / (100.0 - mid)) * 100.0) : 0.0;
                outs.get(0).setRuntimeValue(y1);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(y2);
            }
            case "Control.PWM_SSR" -> {
                double duty = Math.clamp(ins.get(1).getRuntimeValue(), 0.0, 100.0);
                double prdMs = Math.max(100.0, ins.get(2).getRuntimeValue());
                double minOn = parseDoubleOr(b.getCustomProperties().get("MinOnMs"), 50.0);
                double minOff = parseDoubleOr(b.getCustomProperties().get("MinOffMs"), 50.0);
                double pos = (b.getInternalState1() + dtMs) % prdMs;
                b.setInternalState1(pos);
                double onMs = (duty / 100.0) * prdMs;
                if (onMs > 0.0 && onMs < minOn) {
                    onMs = (duty >= 50.0) ? minOn : 0.0;
                }
                if (onMs < prdMs && (prdMs - onMs) < minOff) {
                    onMs = (duty >= 50.0) ? prdMs : Math.max(0.0, prdMs - minOff);
                }
                outs.get(0).setRuntimeValue(pos < onMs ? 1.0 : 0.0);
            }
            case "Control.Totalizer" -> {
                boolean rst = ins.size() > 2 && ins.get(2).getRuntimeValue() != 0.0;
                double tot = b.getInternalState1();
                if (rst) tot = 0.0;
                else {
                    String tu = b.getCustomProperties().getOrDefault("TimeUnit", "per Second").toLowerCase();
                    double div = tu.contains("hour") ? 3600.0 : (tu.contains("min") ? 60.0 : 1.0);
                    tot += ins.get(1).getRuntimeValue() * ((dtMs * 0.001) / div);
                }
                b.setInternalState1(tot);
                outs.get(0).setRuntimeValue(tot);
            }
            case "Main.System.ScanInfo" -> {
                long scn = (long) b.getInternalState1() + 1L;
                b.setInternalState1(scn);
                if (outs.size() > 0) outs.get(0).setRuntimeValue(scn);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(scn == 1L ? 1.0 : 0.0);
                if (outs.size() > 2) outs.get(2).setRuntimeValue(dtMs);
                if (outs.size() > 3) outs.get(3).setRuntimeValue(1.0);
                if (outs.size() > 4) outs.get(4).setRuntimeValue(1.0);
                if (outs.size() > 5) outs.get(5).setRuntimeValue(0.0);
                if (outs.size() > 6) outs.get(6).setRuntimeValue((scn * dtMs) / 1000.0);
            }
            case "Main.System.SetInfo" -> {
                boolean trg = ins.get(1).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(trg);
                outs.get(0).setRuntimeValue((trg && !prev) ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(0.0);
            }
            case "Main.System.SystemCmd" -> {
                boolean trg = ins.get(1).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(trg);
                boolean fired = trg && !prev;
                outs.get(0).setRuntimeValue(fired ? 1.0 : 0.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(0.0);
            }
            case "Main.Timers.PulseGen" -> {
                double tHi = Math.max(1.0, ins.get(1).getRuntimeValue());
                double tLo = Math.max(1.0, ins.get(2).getRuntimeValue());
                double cycle = tHi + tLo;
                double pos = (b.getInternalState1() + dtMs) % cycle;
                b.setInternalState1(pos);
                outs.getFirst().setRuntimeValue(pos < tHi ? 1.0 : 0.0);
            }
            case "Main.Timers.PulseLen" -> {
                boolean in = ins.get(1).getRuntimeValue() != 0.0;
                double len = Math.max(0.0, ins.get(2).getRuntimeValue());
                boolean prevIn = b.isPrevTriggerState();
                b.setPrevTriggerState(in);
                double et = b.getInternalState1();
                boolean active = b.getInternalState2() != 0.0;

                if (!active && in && !prevIn) {
                    active = true;
                    et = 0.0;
                }
                if (active) {
                    et += dtMs;
                    if (et >= len) {
                        active = false;
                        et = len;
                    }
                }
                b.setInternalState1(et);
                b.setInternalState2(active ? 1.0 : 0.0);
                outs.getFirst().setRuntimeValue(active ? 1.0 : 0.0);
            }
            case "Main.Timers.SinglePulse" -> {
                boolean in = ins.get(1).getRuntimeValue() != 0.0;
                boolean prev = b.isPrevTriggerState();
                b.setPrevTriggerState(in);
                outs.getFirst().setRuntimeValue((in && !prev) ? 1.0 : 0.0);
            }
            case "Main.Timers.Counter" -> {
                boolean cu = ins.get(1).getRuntimeValue() != 0.0;
                boolean cd = ins.get(2).getRuntimeValue() != 0.0;
                boolean rst = ins.get(3).getRuntimeValue() != 0.0;
                double pv = ins.get(4).getRuntimeValue();
                boolean ld = ins.size() > 5 && ins.get(5).getRuntimeValue() != 0.0;
                double lv = ins.size() > 6 ? ins.get(6).getRuntimeValue() : 0.0;

                int prevFlags = (int) b.getInternalState2();
                boolean prevCu = (prevFlags & 1) != 0;
                boolean prevCd = (prevFlags & 2) != 0;

                double cv = b.getInternalState1();
                if (rst) {
                    cv = 0.0;
                } else if (ld) {
                    cv = lv;
                } else {
                    if (cu && !prevCu) cv++;
                    if (cd && !prevCd && cv > 0) cv--;
                }

                int newFlags = (cu ? 1 : 0) | (cd ? 2 : 0);
                b.setInternalState1(cv);
                b.setInternalState2(newFlags);

                outs.get(0).setRuntimeValue(cv >= pv ? 1.0 : 0.0);
                outs.get(1).setRuntimeValue(DataType.convertValue(cv, DataType.INT, outs.get(1).getDataType()));
            }
            case "Main.Timers.DateTime" -> {
                outs.getFirst().setRuntimeValue((double) (System.currentTimeMillis() / 1000L));
            }
            case "Main.Timers.DecodeDate" -> {
                long ts = (long) (ins.size() > 1 ? ins.get(1).getRuntimeValue() : 0.0);
                cz.maramat.model.TimeZoneRule tz = cz.maramat.model.TimeZoneRule.fromBlock(b);
                long localTs = ts + tz.totalOffsetSecondsAtUtc(ts);
                ZonedDateTime dt = Instant.ofEpochSecond(localTs).atZone(ZoneOffset.UTC);
                if (outs.size() > 0) outs.get(0).setRuntimeValue(dt.getYear());
                if (outs.size() > 1) outs.get(1).setRuntimeValue(dt.getMonthValue());
                if (outs.size() > 2) outs.get(2).setRuntimeValue(dt.getDayOfMonth());
                if (outs.size() > 3) outs.get(3).setRuntimeValue(dt.getHour());
                if (outs.size() > 4) outs.get(4).setRuntimeValue(dt.getMinute());
                if (outs.size() > 5) outs.get(5).setRuntimeValue(dt.getSecond());
            }
            case "Main.Timers.EncodeDate" -> {
                int yr = (int) (ins.size() > 1 ? ins.get(1).getRuntimeValue() : 2026);
                int mon = Math.clamp((int) (ins.size() > 2 ? ins.get(2).getRuntimeValue() : 1), 1, 12);
                int day = Math.clamp((int) (ins.size() > 3 ? ins.get(3).getRuntimeValue() : 1), 1, 31);
                int hr = (int) (ins.size() > 4 ? ins.get(4).getRuntimeValue() : 0);
                int min = (int) (ins.size() > 5 ? ins.get(5).getRuntimeValue() : 0);
                int sec = (int) (ins.size() > 6 ? ins.get(6).getRuntimeValue() : 0);
                try {
                    cz.maramat.model.TimeZoneRule tz = cz.maramat.model.TimeZoneRule.fromBlock(b);
                    long epoch = tz.localToUtc(yr, mon, day, hr, min, sec);
                    outs.getFirst().setRuntimeValue(DataType.convertValue(epoch, DataType.LONG, outs.getFirst().getDataType()));
                } catch (Exception ignored) {
                    outs.getFirst().setRuntimeValue(0.0);
                }
            }
            case "Main.Conversion.PackBits" -> {
                boolean msb = "MSB".equalsIgnoreCase(b.getCustomProperties().getOrDefault("BitOrder", "LSB"));
                int count = ins.size() - 1;
                long packed = 0;
                for (int i = 1; i < ins.size(); i++) {
                    if (ins.get(i).getRuntimeValue() != 0.0) {
                        int bitIdx = msb ? (count - i) : (i - 1);
                        packed |= (1L << bitIdx);
                    }
                }
                outs.getFirst().setRuntimeValue(DataType.convertValue(packed, DataType.LONG, outs.getFirst().getDataType()));
            }
            case "Main.Conversion.UnpackBits" -> {
                boolean msb = "MSB".equalsIgnoreCase(b.getCustomProperties().getOrDefault("BitOrder", "LSB"));
                int count = outs.size();
                long val = (long) (ins.size() > 1 ? ins.get(1).getRuntimeValue() : 0.0);
                for (int i = 0; i < count; i++) {
                    int bitIdx = msb ? (count - 1 - i) : i;
                    boolean bitSet = ((val >> bitIdx) & 1L) != 0L;
                    outs.get(i).setRuntimeValue(bitSet ? 1.0 : 0.0);
                }
            }
            case "Visual.Vars.BoolVar", "Visual.Vars.IntVar", "Visual.Vars.LongVar", "Visual.Vars.FloatVar" -> {
                PinInstance out = outs.getFirst();
                double v = out.getDataType().toNumericValue(b.getCustomProperties().getOrDefault("CurrentValue", "0"));
                out.setRuntimeValue(v);
            }
            case "Main.Execution.Interrupt" -> {
                evaluateInterruptBlock(project, b, ins, outs);
            }
            case "Main.Safety.EStop" -> {
                boolean rst = ins.size() > 1 && ins.get(1).getRuntimeValue() != 0.0;
                boolean prevRst = b.isPrevTriggerState();
                b.setPrevTriggerState(rst);
                if (rst && !prevRst && !manualEStopButtonPressed) {
                    manualResetEStop();
                }
                if (outs.size() > 0) outs.get(0).setRuntimeValue(eStopActive ? 0.0 : 1.0);
                if (outs.size() > 1) outs.get(1).setRuntimeValue(eStopActive ? 1.0 : 0.0);
                if (outs.size() > 2) outs.get(2).setRuntimeValue(eStopTrippedMask);
            }
            default -> {
            }
        }
        if (propagateFbdWires) {
            applyOutputPinNegations(b);
        }
    }

    private static void applyOutputPinNegations(BlockInstance b) {
        for (PinInstance outPin : b.getOutputs()) {
            if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                outPin.setRuntimeValue(outPin.getRuntimeValue() == 0.0 ? 1.0 : 0.0);
            }
        }
    }

    private static double findInputVal(List<PinInstance> ins, String shortName, double defVal) {
        for (PinInstance p : ins) {
            if (p.getShortName().equals(shortName)) {
                double v = p.getRuntimeValue();
                return (Double.isNaN(v) || Double.isInfinite(v)) ? defVal : v;
            }
        }
        return defVal;
    }

    private static double parseDoubleOr(String raw, double defVal) {
        if (raw == null || raw.isBlank()) return defVal;
        try {
            double v = Double.parseDouble(raw.trim());
            return (Double.isNaN(v) || Double.isInfinite(v)) ? defVal : v;
        } catch (NumberFormatException e) {
            return defVal;
        }
    }

    private void evaluateInterruptBlock(Project project, BlockInstance b, List<PinInstance> ins, List<PinInstance> outs) {
        String source = b.getCustomProperties().getOrDefault("InterruptSource", "DI2").trim().toUpperCase();
        if (source.startsWith("EXTI_")) source = source.substring("EXTI_".length()).trim();
        String edgeMode = b.getCustomProperties().getOrDefault("TriggerEdge", "RISING");
        String capMode = b.getCustomProperties().getOrDefault("CaptureMode", "Pulse Width (us)");
        String latchPolicy = b.getCustomProperties().getOrDefault("LatchPolicy", "HOLD_FIRST_UNTIL_RST");
        String simPulseRaw = b.getCustomProperties().getOrDefault("SimPulseValue", "1160");

        double simPulseVal = 1160.0;
        try {
            simPulseVal = Double.parseDouble(simPulseRaw.trim());
        } catch (NumberFormatException ignored) {}

        // Detect whether a new hardware edge or simulated pulse occurred since last scan
        boolean eventTriggered = false;
        double capturedValue = simPulseVal;

        int globalCount = this.simulatedInterruptPulseCounter.get();
        int specificCount = simulatedInterruptPulseCounters.getOrDefault(source.toUpperCase(), 0);
        int currentPulseCount = globalCount + specificCount;
        int prevPulseCount = blockLastInterruptPulseSeen.getOrDefault(b.getId(), currentPulseCount);
        blockLastInterruptPulseSeen.put(b.getId(), currentPulseCount);
        if (currentPulseCount != prevPulseCount) {
            eventTriggered = true;
        }

        // Check DIx edge transition
        if (source.startsWith("DI")) {
            String diChannel = source;
            boolean curHigh = getOperandValue(project, diChannel) != 0.0;
            boolean prevHigh = b.isPrevTriggerState();
            b.setPrevTriggerState(curHigh);
            boolean rising = curHigh && !prevHigh;
            boolean falling = !curHigh && prevHigh;
            if (("RISING".equalsIgnoreCase(edgeMode) && rising)
                    || ("FALLING".equalsIgnoreCase(edgeMode) && falling)
                    || ("BOTH".equalsIgnoreCase(edgeMode) && (rising || falling))) {
                eventTriggered = true;
                if (capMode.toUpperCase().contains("GPIO")) {
                    capturedValue = curHigh ? 1.0 : 0.0;
                }
            }
        }

        boolean alreadyLatched = b.getInternalState2() >= 0.5;
        if (eventTriggered) {
            if (capMode.toUpperCase().contains("EDGE")) {
                double nextCount = b.getInternalState1() + 1.0;
                b.setInternalState1(nextCount);
                b.setInternalState2(1.0);
            } else if (!alreadyLatched || "OVERWRITE_LATEST".equalsIgnoreCase(latchPolicy)) {
                b.setInternalState1(capturedValue);
                b.setInternalState2(1.0);
            }
        }

        double outVal = b.getInternalState1();
        double outFlg = b.getInternalState2() >= 0.5 ? 1.0 : 0.0;

        if (outs.size() > 0) {
            outs.get(0).setRuntimeValue(DataType.convertValue(outVal, DataType.FLOAT, outs.get(0).getDataType()));
        }
        if (outs.size() > 1) {
            outs.get(1).setRuntimeValue(outFlg);
        }

        // Clear-at-end-of-scan Rst behavior: when Rst is high on Scan N, Val and Flg remain valid for downstream blocks during Scan N
        boolean rstHigh = ins.size() > 1 && ins.get(1).getRuntimeValue() != 0.0;
        if (rstHigh && outFlg >= 0.5) {
            blockPendingRstClear.put(b.getId(), Boolean.TRUE);
        }
    }

    private void evaluateMacroBlock(Project project, BlockInstance macroBlock, double dtMs, double simTimeSeconds, int depth) {
        if (project == null) return;
        String macroCleanName = macroBlock.getDefinitionId().substring("Macro.User.".length());
        Page macroDefPage = null;
        for (Page p : project.getPages()) {
            if (p.isMacro() && p.getCleanName().equalsIgnoreCase(macroCleanName)) {
                macroDefPage = p;
                break;
            }
        }
        if (macroDefPage == null) return;

        if (macroDefPage.getLanguage() == IecLanguage.ST) {
            evaluateStMacroBlock(project, macroDefPage, macroBlock, dtMs);
            return;
        }

        final Page defRef = macroDefPage;
        Page rtPage = macroRuntimePages.compute(macroBlock.getId(), (k, existing) -> {
            if (existing == null || existing.getBlocks().size() != defRef.getBlocks().size()) {
                return defRef.copy();
            }
            return existing;
        });
        PageScanIndex rtIndex = buildPageScanIndex(rtPage);

        // 1. Copy macro instance input pins (after En at index 0) into MacroIn block outputs on rtPage
        List<BlockInstance> macroInBlocks = new ArrayList<>();
        List<BlockInstance> macroOutBlocks = new ArrayList<>();
        List<BlockInstance> innerExecBlocks = new ArrayList<>();

        for (BlockInstance ib : rtPage.getBlocks()) {
            if ("Macro.MacroIn".equals(ib.getDefinitionId())) {
                macroInBlocks.add(ib);
            } else if ("Macro.MacroOut".equals(ib.getDefinitionId())) {
                macroOutBlocks.add(ib);
            } else {
                innerExecBlocks.add(ib);
            }
        }
        macroInBlocks.sort(Comparator.comparingInt(BlockInstance::getOrder).thenComparingInt(BlockInstance::getGridY));
        macroOutBlocks.sort(Comparator.comparingInt(BlockInstance::getOrder).thenComparingInt(BlockInstance::getGridY));
        innerExecBlocks.sort(Comparator.comparingInt(BlockInstance::getOrder));

        int macroInputPinIdx = 1; // index 0 is En
        for (BlockInstance inBlock : macroInBlocks) {
            for (PinInstance outPin : inBlock.getOutputs()) {
                if (macroInputPinIdx < macroBlock.getInputs().size()) {
                    PinInstance srcIn = macroBlock.getInputs().get(macroInputPinIdx++);
                    double converted = DataType.convertValue(srcIn.getRuntimeValue(), srcIn.getDataType(), outPin.getDataType());
                    if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                        converted = (converted == 0.0) ? 1.0 : 0.0;
                    }
                    outPin.setRuntimeValue(converted);
                }
            }
        }

        // 2. Evaluate all inner blocks in execution order
        for (BlockInstance inner : innerExecBlocks) {
            evaluateBlock(project, rtPage, rtIndex, inner, dtMs, simTimeSeconds, true, depth + 1);
        }

        // 3. Propagate wires into MacroOut blocks and copy their input values to the macro instance's output pins
        int macroOutputPinIdx = 0;
        for (BlockInstance outBlock : macroOutBlocks) {
            List<PinInstance> mIns = outBlock.getInputs();
            for (int i = 0; i < mIns.size(); i++) {
                PinInstance inPin = mIns.get(i);
                Wire w = rtIndex.wireByTargetPin().get(outBlock.getId() + ":" + i);
                if (w != null) {
                    BlockInstance srcBlock = rtIndex.blocksById().get(w.getSourceBlockId());
                    if (srcBlock != null && w.getSourcePinIndex() >= 0 && w.getSourcePinIndex() < srcBlock.getOutputs().size()) {
                        PinInstance srcOut = srcBlock.getOutputs().get(w.getSourcePinIndex());
                        double converted = DataType.convertValue(srcOut.getRuntimeValue(), srcOut.getDataType(), inPin.getDataType());
                        inPin.setRuntimeValue(converted);
                    }
                } else {
                    inPin.setRuntimeValue(inPin.getDataType().toNumericValue(inPin.getConstantValue()));
                }
                if (inPin.isNegated() && inPin.getDataType() == DataType.BOOL) {
                    inPin.setRuntimeValue(inPin.getRuntimeValue() == 0.0 ? 1.0 : 0.0);
                }

                if (macroOutputPinIdx < macroBlock.getOutputs().size()) {
                    PinInstance dstOut = macroBlock.getOutputs().get(macroOutputPinIdx++);
                    double converted = DataType.convertValue(inPin.getRuntimeValue(), inPin.getDataType(), dstOut.getDataType());
                    if (dstOut.isNegated() && dstOut.getDataType() == DataType.BOOL) {
                        converted = (converted == 0.0) ? 1.0 : 0.0;
                    }
                    dstOut.setRuntimeValue(converted);
                }
            }
        }

        // 4. Mirror runtime pin states onto macroDefPage so live inspection of the *Macro tab displays live values
        List<BlockInstance> defBlocks = macroDefPage.getBlocks();
        List<BlockInstance> rtBlocks = rtPage.getBlocks();
        int count = Math.min(defBlocks.size(), rtBlocks.size());
        for (int i = 0; i < count; i++) {
            BlockInstance db = defBlocks.get(i);
            BlockInstance rb = rtBlocks.get(i);
            for (int p = 0; p < Math.min(db.getInputs().size(), rb.getInputs().size()); p++) {
                db.getInputs().get(p).setRuntimeValue(rb.getInputs().get(p).getRuntimeValue());
            }
            for (int p = 0; p < Math.min(db.getOutputs().size(), rb.getOutputs().size()); p++) {
                db.getOutputs().get(p).setRuntimeValue(rb.getOutputs().get(p).getRuntimeValue());
            }
        }
    }

    private void evaluateStMacroBlock(Project project, Page macroDefPage, BlockInstance macroBlock, double dtMs) {
        final Page defRef = macroDefPage;
        Page rtPage = macroRuntimePages.compute(macroBlock.getId(), (k, existing) -> {
            if (existing == null || existing.getStVariables().size() != defRef.getStVariables().size()) {
                return defRef.copy();
            }
            return existing;
        });

        Map<String, Double> localMap = stPersistentVars.computeIfAbsent(
                macroBlock.getId(),
                k -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER)
        );
        int inPinIdx = 1; // index 0 is En
        for (int i = 0; i < defRef.getStVariables().size(); i++) {
            StVariable defVar = defRef.getStVariables().get(i);
            StVariable rtVar = rtPage.getStVariables().get(i);
            if (defVar.getScope() == StVariable.Scope.VAR_INPUT) {
                double val = (inPinIdx < macroBlock.getInputs().size())
                        ? macroBlock.getInputs().get(inPinIdx++).getRuntimeValue()
                        : defVar.getDataType().toNumericValue(defVar.getInitialValue());
                localMap.put(defVar.getName(), val);
                rtVar.setRuntimeValue(val);
                defVar.setRuntimeValue(val);
            } else if (defVar.getScope() == StVariable.Scope.VAR_TEMP) {
                localMap.put(defVar.getName(), defVar.getDataType().toNumericValue(defVar.getInitialValue()));
            } else {
                localMap.put(defVar.getName(), rtVar.getRuntimeValue());
            }
        }

        StInterpreter.execute(defRef.getStCode(), localMap, new StInterpreter.OperandAccessor() {
            @Override
            public double readOperand(String name) {
                return getOperandValue(project, name);
            }

            @Override
            public void writeOperand(String name, double value) {
                setOperandValue(project, name, value);
            }
        }, dtMs);

        int outPinIdx = 0;
        for (int i = 0; i < defRef.getStVariables().size(); i++) {
            StVariable defVar = defRef.getStVariables().get(i);
            StVariable rtVar = rtPage.getStVariables().get(i);
            Double val = localMap.get(defVar.getName());
            if (val != null) {
                double converted = DataType.convertValue(val, DataType.FLOAT, defVar.getDataType());
                rtVar.setRuntimeValue(converted);
                defVar.setRuntimeValue(converted);
                if (defVar.getScope() == StVariable.Scope.VAR_OUTPUT && outPinIdx < macroBlock.getOutputs().size()) {
                    PinInstance outPin = macroBlock.getOutputs().get(outPinIdx++);
                    double outVal = DataType.convertValue(converted, defVar.getDataType(), outPin.getDataType());
                    if (outPin.isNegated() && outPin.getDataType() == DataType.BOOL) {
                        outVal = (outVal == 0.0) ? 1.0 : 0.0;
                    }
                    outPin.setRuntimeValue(outVal);
                }
            }
        }
    }

    private void requestUiRepaint() {
        if (uiRepaintCallback != null) {
            SwingUtilities.invokeLater(uiRepaintCallback);
        }
    }
}
