package cz.maramat.sim;

import cz.maramat.model.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class SimulationEngineTest {

    @Test
    void testCounterBlockSimulation() {
        Project project = new Project();
        Page page = new Page("MainPage", IecLanguage.FBD);
        project.getPages().add(page);

        BlockDefinition counterDef = BlockCatalog.getAllDefinitions().get("Main.Timers.Counter");
        assertNotNull(counterDef);

        BlockInstance counter = new BlockInstance(counterDef, "Cntr1", 5, 5, 0, 1);
        page.getBlocks().add(counter);

        SimulationEngine sim = new SimulationEngine(() -> {});

        // En = 1, PV = 3
        counter.getInputs().get(0).setConstantValue("1"); // En
        counter.getInputs().get(1).setConstantValue("0"); // CU
        counter.getInputs().get(2).setConstantValue("0"); // CD
        counter.getInputs().get(3).setConstantValue("0"); // R
        counter.getInputs().get(4).setConstantValue("3"); // PV

        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, counter.getOutputs().get(1).getRuntimeValue(), "Initial CV should be 0");
        assertEquals(0.0, counter.getOutputs().get(0).getRuntimeValue(), "Initial Q should be 0");

        // 1st rising edge on CU
        counter.getInputs().get(1).setConstantValue("1");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should be 1 after 1st CU edge");
        assertEquals(0.0, counter.getOutputs().get(0).getRuntimeValue(), "Q should be 0");

        // CU stays high (no edge)
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should remain 1 when CU stays high");

        // CU falling edge
        counter.getInputs().get(1).setConstantValue("0");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should remain 1 on CU falling edge");

        // 2nd rising edge on CU
        counter.getInputs().get(1).setConstantValue("1");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(2.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should be 2 after 2nd CU edge");
        assertEquals(0.0, counter.getOutputs().get(0).getRuntimeValue(), "Q should be 0");

        // 3rd rising edge on CU
        counter.getInputs().get(1).setConstantValue("0");
        sim.stepOnceForTesting(project, 10.0);
        counter.getInputs().get(1).setConstantValue("1");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(3.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should be 3 after 3rd CU edge");
        assertEquals(1.0, counter.getOutputs().get(0).getRuntimeValue(), "Q should be 1 when CV >= PV");

        // Rising edge on CD (count down)
        counter.getInputs().get(1).setConstantValue("0"); // CU down
        counter.getInputs().get(2).setConstantValue("1"); // CD up
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(2.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should decrement to 2 after CD edge");
        assertEquals(0.0, counter.getOutputs().get(0).getRuntimeValue(), "Q should be 0 when CV < PV");

        // Reset
        counter.getInputs().get(3).setConstantValue("1"); // R up
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, counter.getOutputs().get(1).getRuntimeValue(), "CV should be 0 after reset");
        assertEquals(0.0, counter.getOutputs().get(0).getRuntimeValue(), "Q should be 0 after reset");
    }

    @Test
    void testSinglePulseBlockSimulation() {
        Project project = new Project();
        Page page = new Page("MainPage", IecLanguage.FBD);
        project.getPages().add(page);

        BlockDefinition pulseDef = BlockCatalog.getAllDefinitions().get("Main.Timers.SinglePulse");
        assertNotNull(pulseDef);

        BlockInstance pulse = new BlockInstance(pulseDef, "Pulse1", 5, 5, 0, 1);
        page.getBlocks().add(pulse);

        SimulationEngine sim = new SimulationEngine(() -> {});

        // En = 1, In = 0
        pulse.getInputs().get(0).setConstantValue("1"); // En
        pulse.getInputs().get(1).setConstantValue("0"); // In
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, pulse.getOutputs().getFirst().getRuntimeValue(), "Q should be 0 when In is 0");

        // Rising edge on In
        pulse.getInputs().get(1).setConstantValue("1");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, pulse.getOutputs().getFirst().getRuntimeValue(), "Q should be 1 on rising edge of In");

        // In stays high -> Q should return to 0 (single-cycle pulse)
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, pulse.getOutputs().getFirst().getRuntimeValue(), "Q must return to 0 on subsequent scan cycle");

        // In goes low
        pulse.getInputs().get(1).setConstantValue("0");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, pulse.getOutputs().getFirst().getRuntimeValue(), "Q should remain 0");

        // In goes high again -> new pulse
        pulse.getInputs().get(1).setConstantValue("1");
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, pulse.getOutputs().getFirst().getRuntimeValue(), "Q should be 1 on new rising edge of In");
    }

    @Test
    void testFbdPinNegationOnInputsAndOutputs() throws Exception {
        Project project = new Project();
        Page page = new Page("MainPage", IecLanguage.FBD);
        project.getPages().clear();
        project.getPages().add(page);

        BlockDefinition andDef = BlockCatalog.getById("Bool.And");
        BlockDefinition orDef = BlockCatalog.getById("Bool.Or");
        assertNotNull(andDef);
        assertNotNull(orDef);

        BlockInstance and1 = new BlockInstance(andDef, "And1", 4, 4, 2, 10);
        BlockInstance or1 = new BlockInstance(orDef, "Or1", 16, 4, 2, 20);
        page.getBlocks().add(and1);
        page.getBlocks().add(or1);

        Wire w = new Wire(and1.getId(), 0, or1.getId(), 1, "And1.Y",
                and1.getOutputPinAnchorGrid(0), or1.getInputPinAnchorGrid(1));
        page.getWires().add(w);

        // And1 has X1 = 1, X2 = 0 (unconnected constant), but X2 is negated -> effective X2 = 1 -> And1 raw Y = 1
        and1.getInputs().get(1).setConstantValue("1");
        and1.getInputs().get(2).setConstantValue("0");
        and1.getInputs().get(2).setNegated(true);
        assertTrue(and1.getInputs().get(2).isNegated());

        SimulationEngine sim = new SimulationEngine(() -> {});
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, and1.getInputs().get(2).getRuntimeValue(), "Negated X2(=0) should evaluate to 1.0");
        assertEquals(1.0, and1.getOutputs().get(0).getRuntimeValue(), "And1.Y should be 1.0");
        assertEquals(1.0, or1.getInputs().get(1).getRuntimeValue(), "Or1.X1 should receive 1.0 from And1.Y");
        assertEquals(1.0, or1.getOutputs().get(0).getRuntimeValue(), "Or1.Y should be 1.0");

        // Now negate And1.Y output pin -> And1.Y becomes 0.0 -> Or1.X1 receives 0.0 -> Or1.Y becomes 0.0
        and1.getOutputs().get(0).setNegated(true);
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(0.0, and1.getOutputs().get(0).getRuntimeValue(), "Negated And1.Y should be 0.0");
        assertEquals(0.0, or1.getInputs().get(1).getRuntimeValue(), "Or1.X1 should receive 0.0");
        assertEquals(0.0, or1.getOutputs().get(0).getRuntimeValue(), "Or1.Y should be 0.0");

        // Now also negate Or1.X1 (wired input) -> Or1.X1 inverts 0.0 back to 1.0 -> Or1.Y becomes 1.0
        or1.getInputs().get(1).setNegated(true);
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(1.0, or1.getInputs().get(1).getRuntimeValue(), "Negated Or1.X1 should invert wired 0.0 to 1.0");
        assertEquals(1.0, or1.getOutputs().get(0).getRuntimeValue(), "Or1.Y should be 1.0");

        // Verify non-BOOL pins cannot be negated
        BlockInstance add1 = new BlockInstance(BlockCatalog.getById("Math.Add"), "Add1", 4, 12, 2, 30);
        add1.getInputs().get(1).setNegated(true);
        assertFalse(add1.getInputs().get(1).isNegated(), "INT pin should not allow negation");

        // Verify .mfl serialization round-trip preserves pin negation
        java.io.File tempFile = java.io.File.createTempFile("maraflow_neg_test_", ".mfl");
        try {
            cz.maramat.io.MflProjectSerializer.saveProject(project, tempFile);
            Project loaded = cz.maramat.io.MflProjectSerializer.loadProject(tempFile);
            Page loadedPage = loaded.getPages().getFirst();
            BlockInstance loadedAnd = loadedPage.findBlockByName("And1");
            BlockInstance loadedOr = loadedPage.findBlockByName("Or1");
            assertNotNull(loadedAnd);
            assertNotNull(loadedOr);
            assertFalse(loadedAnd.getInputs().get(1).isNegated());
            assertTrue(loadedAnd.getInputs().get(2).isNegated());
            assertTrue(loadedAnd.getOutputs().get(0).isNegated());
            assertTrue(loadedOr.getInputs().get(1).isNegated());
        } finally {
            tempFile.delete();
        }
    }

    @Test
    void testWatchModeStopResetsVariableTable() {
        Project project = new Project();
        Page stPage = new Page("ControlST", IecLanguage.ST);
        StVariable vCount = new StVariable(StVariable.Scope.VAR, "Count", DataType.INT, "10", "");
        StVariable vFlag = new StVariable(StVariable.Scope.VAR, "Active", DataType.BOOL, "0", "");
        stPage.getStVariables().add(vCount);
        stPage.getStVariables().add(vFlag);
        project.getPages().clear();
        project.getPages().add(stPage);

        java.util.concurrent.atomic.AtomicBoolean stopHookCalled = new java.util.concurrent.atomic.AtomicBoolean(false);
        SimulationEngine sim = new SimulationEngine(() -> {});
        sim.setOnStopHook(() -> stopHookCalled.set(true));

        sim.setExternalWatchActive(true);
        sim.enterWatchMode(project);
        sim.setExternalWatchActive(true);

        sim.setOperandValueFromPlc(project, "ControlST.Count", 99.0);
        sim.setOperandValueFromPlc(project, "ControlST.Active", 1.0);
        assertEquals(99.0, vCount.getRuntimeValue());
        assertEquals(1.0, vFlag.getRuntimeValue());

        // Stop watch mode -> variables must reset to initial values and stop hook must fire
        stopHookCalled.set(false);
        sim.stopSimulation(project);
        assertTrue(stopHookCalled.get(), "onStopHook must run when watch mode is stopped");
        assertEquals(10.0, vCount.getRuntimeValue(), "Count must reset to initial value 10");
        assertEquals(0.0, vFlag.getRuntimeValue(), "Active must reset to initial value 0");

        // Late PLC watch packet arriving after stop must be ignored
        sim.setOperandValueFromPlc(project, "ControlST.Count", 123.0);
        assertEquals(10.0, vCount.getRuntimeValue(), "Late PLC update after watch stop must be ignored");
    }

    @Test
    void testManualEStopWorksAndEmitsHardwareHeader() {
        Project project = Project.createDefaultSampleProject();
        project.getEStopConfig().setEnabled(false);

        SimulationEngine sim = new SimulationEngine(() -> {});
        sim.setOperandValue(project, "DO20", 1.0);
        sim.setManualEStopButtonPressed(true);
        sim.stepOnceForTesting(project, 10.0);
        assertTrue(sim.isEStopActive(), "Manual E-Stop must remain active even when hardware supervision is disabled");
        assertEquals(0.0, sim.getOperandValue(project, "DO20"), "E-Stop must force DO20 to 0");

        sim.manualResetEStop();
        sim.stepOnceForTesting(project, 10.0);
        assertEquals(false, sim.isEStopActive());

        // Verify MflwEmitter packs EStopConfig into header offset 32
        project.getEStopConfig().setEnabled(true);
        project.getEStopConfig().setMode(cz.maramat.model.EStopConfig.Mode.DEDICATED_ESTOP_PAGE);
        project.getEStopConfig().setManualResetRequired(true);
        project.getEStopConfig().getInputRules().add(new cz.maramat.model.EStopConfig.InputRule(true, "DI3", true, "E-Stop"));
        byte[] img = cz.maramat.compiler.MflwEmitter.emit(project).image();
        int packed = java.nio.ByteBuffer.wrap(img).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(32);
        assertTrue((packed & 0x01) != 0, "Enabled bit must be set");
        assertTrue((packed & 0x02) != 0, "Dedicated page mode bit must be set");
        assertTrue((packed & 0x04) != 0, "Manual reset bit must be set");
        int rule0 = (packed >>> 4) & 0x7F;
        assertEquals(1, rule0 & 0x01, "Rule 0 enabled");
        assertEquals(2, rule0 & 0x02, "Rule 0 activeLow");
        assertEquals(3, (rule0 >>> 2) & 0x1F, "Rule 0 channel DI3");
    }

    @Test
    void testPidDerivativeSignAllModes() {
        for (boolean direct : new boolean[]{false, true}) {
            for (boolean onError : new boolean[]{false, true}) {
                Project project = new Project();
                project.getPages().clear();
                Page page = new Page("Main", IecLanguage.FBD);
                project.getPages().add(page);

                BlockInstance pid = new BlockInstance(BlockCatalog.getById("Math.PID"), "Pid1", 5, 5, 2, 1);
                pid.getCustomProperties().put("Action", direct ? "Direct (Cooling)" : "Reverse (Heating)");
                pid.getCustomProperties().put("DerivSource", onError ? "On Error" : "On Measurement");
                pid.getCustomProperties().put("OutMin", "-100");
                pid.getCustomProperties().put("OutMax", "100");
                pid.getCustomProperties().put("DerivFilterTf", "0");
                pid.getInputs().get(0).setConstantValue("1");  // En
                pid.getInputs().get(1).setConstantValue("10"); // PV
                pid.getInputs().get(2).setConstantValue("50"); // SP
                pid.getInputs().get(3).setConstantValue("0");  // Kp
                pid.getInputs().get(4).setConstantValue("0");  // Ki
                pid.getInputs().get(5).setConstantValue("1");  // Kd
                page.getBlocks().add(pid);

                SimulationEngine sim = new SimulationEngine(() -> {});
                sim.stepOnceForTesting(project, 100.0);
                assertEquals(0.0, pid.getOutputs().get(0).getRuntimeValue(), 1e-6);

                // Ramp PV from 10 -> 20 at constant SP=50 with dt=0.1 s => |D| = 100
                pid.getInputs().get(1).setConstantValue("20");
                sim.stepOnceForTesting(project, 100.0);
                double out = pid.getOutputs().get(0).getRuntimeValue();
                double expected = direct ? 100.0 : -100.0;
                assertEquals(expected, out, 1e-6,
                        "direct=" + direct + " onError=" + onError + " should match On Error sign");
            }
        }
    }

    @Test
    void testEncodeDateRolloverAndClampingMatchesPlc() {
        Project project = new Project();
        project.getPages().clear();
        Page page = new Page("Main", IecLanguage.FBD);
        project.getPages().add(page);

        BlockInstance enc = new BlockInstance(BlockCatalog.getById("Main.Timers.EncodeDate"), "Enc1", 5, 5, 2, 1);
        enc.getCustomProperties().put("TimeZone", "UTC");
        page.getBlocks().add(enc);

        SimulationEngine sim = new SimulationEngine(() -> {});
        enc.getInputs().get(0).setConstantValue("1");
        enc.getInputs().get(1).setConstantValue("2026");
        enc.getInputs().get(2).setConstantValue("2");
        enc.getInputs().get(3).setConstantValue("30"); // 30 Feb -> 2 March
        enc.getInputs().get(4).setConstantValue("0");
        enc.getInputs().get(5).setConstantValue("0");
        enc.getInputs().get(6).setConstantValue("0");
        sim.stepOnceForTesting(project, 20.0);
        double feb30 = enc.getOutputs().getFirst().getRuntimeValue();

        enc.getInputs().get(2).setConstantValue("3");
        enc.getInputs().get(3).setConstantValue("2");
        sim.stepOnceForTesting(project, 20.0);
        double mar2 = enc.getOutputs().getFirst().getRuntimeValue();
        assertEquals(mar2, feb30, "30 Feb 2026 must roll over to 2 March 2026");

        // Day > 31 clamps to 31 like mara_vm.c
        enc.getInputs().get(2).setConstantValue("2");
        enc.getInputs().get(3).setConstantValue("35");
        sim.stepOnceForTesting(project, 20.0);
        double feb35 = enc.getOutputs().getFirst().getRuntimeValue();
        enc.getInputs().get(3).setConstantValue("31");
        sim.stepOnceForTesting(project, 20.0);
        double feb31 = enc.getOutputs().getFirst().getRuntimeValue();
        assertEquals(feb31, feb35, "Day > 31 must clamp to 31");
    }

    @Test
    void testTachometerBothEdgesInSimulator() {
        Project project = new Project();
        project.getPages().clear();
        Page page = new Page("Main", IecLanguage.FBD);
        project.getPages().add(page);

        BlockInstance tach = new BlockInstance(BlockCatalog.getById("IO.Tachometer"), "T1", 5, 5, 2, 1);
        tach.getCustomProperties().put("InputPin", "DI2");
        tach.getCustomProperties().put("TriggerEdge", "BOTH");
        page.getBlocks().add(tach);

        SimulationEngine sim = new SimulationEngine(() -> {});
        sim.setOperandValue(project, "DI2", 0.0);
        sim.stepOnceForTesting(project, 20.0);
        assertEquals(0.0, tach.getOutputs().get(2).getRuntimeValue());

        sim.setOperandValue(project, "DI2", 1.0);
        sim.stepOnceForTesting(project, 20.0);
        assertEquals(1.0, tach.getOutputs().get(2).getRuntimeValue());

        sim.setOperandValue(project, "DI2", 0.0);
        sim.stepOnceForTesting(project, 20.0);
        assertEquals(2.0, tach.getOutputs().get(2).getRuntimeValue());
    }
}
