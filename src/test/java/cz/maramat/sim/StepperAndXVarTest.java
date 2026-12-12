package cz.maramat.sim;

import cz.maramat.compiler.BytecodeCompiler;
import cz.maramat.compiler.MflwEmitter;
import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.Wire;
import cz.maramat.vm.NativeMaraVm;
import org.junit.jupiter.api.Test;

import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class StepperAndXVarTest {

    @Test
    void stepperCoilCoils3567EmitsCorrectFlagsAndPinsAndStepsInOrder() {
        Project project = new Project();
        Page page = project.getPages().getFirst();

        BlockInstance runVar = new BlockInstance(BlockCatalog.getById("Visual.Vars.BoolVar"), "RunBtn", 2, 2, 1, 1);
        runVar.getCustomProperties().put("CurrentValue", "1");

        BlockInstance tgtVar = new BlockInstance(BlockCatalog.getById("Visual.Vars.LongVar"), "Steps", 2, 6, 1, 2);
        tgtVar.getCustomProperties().put("CurrentValue", "4");

        BlockInstance spdVar = new BlockInstance(BlockCatalog.getById("Visual.Vars.FloatVar"), "Speed", 2, 10, 1, 3);
        spdVar.getCustomProperties().put("CurrentValue", "100.0");

        BlockInstance stepper = new BlockInstance(BlockCatalog.getById("IO.StepperCoil"), "Stp1", 10, 2, 1, 4);
        stepper.getCustomProperties().put("CoilA", "DO3");
        stepper.getCustomProperties().put("CoilB", "DO5");
        stepper.getCustomProperties().put("CoilC", "DO6");
        stepper.getCustomProperties().put("CoilD", "DO7");
        stepper.getCustomProperties().put("CoilE", "None");
        stepper.getCustomProperties().put("CoilCount", "4");
        stepper.getCustomProperties().put("StepMode", "Wave 1-Phase");
        stepper.getCustomProperties().put("CtrlMode", "Relative Steps");
        stepper.getInputs().get(6).setConstantValue("1"); // Hld = 1 so final step holds DO3 energized

        page.getBlocks().add(runVar);
        page.getBlocks().add(tgtVar);
        page.getBlocks().add(spdVar);
        page.getBlocks().add(stepper);

        page.getWires().add(new Wire(runVar.getId(), 0, stepper.getId(), 1, "w1", new Point(2, 2), new Point(10, 2)));
        page.getWires().add(new Wire(tgtVar.getId(), 0, stepper.getId(), 2, "w2", new Point(2, 6), new Point(10, 2)));
        page.getWires().add(new Wire(spdVar.getId(), 0, stepper.getId(), 3, "w3", new Point(2, 10), new Point(10, 2)));

        MflwEmitter.EmittedProgram prog = BytecodeCompiler.compileProgram(project);
        assertNotNull(prog.image());

        // Verify OP_STEPPER_COIL flags & coil bytes in emitted bytecode
        byte[] img = prog.image();
        int foundAt = -1;
        for (int i = 0; i <= img.length - 36; i++) {
            if ((img[i] & 0xFF) == NativeMaraVm.OP_STEPPER_COIL) {
                foundAt = i;
                break;
            }
        }
        assertTrue(foundAt >= 0, "OP_STEPPER_COIL should be emitted");
        int flags = img[foundAt + 1] & 0xFF;
        // Wave 1-Phase -> seq=1 (bits 0..1), CoilCount=4 -> 4<<2=16 (bits 2..4), Relative -> 0 (bits 5..6)
        assertEquals(1 | (4 << 2), flags, "flags must encode seq=1 (Wave) in bits 0..1 and coilCount=4 in bits 2..4");
        assertEquals(3, img[foundAt + 28] & 0xFF);
        assertEquals(5, img[foundAt + 29] & 0xFF);
        assertEquals(6, img[foundAt + 30] & 0xFF);
        assertEquals(7, img[foundAt + 31] & 0xFF);
        assertEquals(0xFF, img[foundAt + 32] & 0xFF);

        // Verify NativeMaraVm executes OP_STEPPER_COIL and advances Pos
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            assertEquals(0, vm.stepThread(1, 10_000));
            int posSlot = prog.operandToSlot().get("Stp1.Pos");
            assertEquals(4.0, vm.readSlotAsDouble(posSlot));
        }

        // Verify SimulationEngine steps DO3 -> DO5 -> DO6 -> DO7 in order
        SimulationEngine sim = new SimulationEngine(() -> {});
        List<String> energizedOrder = new ArrayList<>();
        String[] coils = {"DO3", "DO5", "DO6", "DO7"};
        boolean sawDone = false;
        for (int tick = 0; tick < 10; tick++) {
            sim.stepOnceForTesting(project, 10.0);
            if (stepper.getOutputs().get(2).getRuntimeValue() == 1.0) sawDone = true;
            for (String c : coils) {
                if (sim.getOperandValue(project, c) != 0.0) {
                    if (energizedOrder.isEmpty() || !energizedOrder.getLast().equals(c)) {
                        energizedOrder.add(c);
                    }
                }
            }
        }
        assertEquals(List.of("DO5", "DO6", "DO7", "DO3"), energizedOrder,
                "Coils should step in 3->5->6->7 order across steps 1..4");
        assertEquals(4.0, stepper.getOutputs().get(0).getRuntimeValue(), 0.001);
        assertTrue(sawDone, "Done output should pulse when move completes");
    }

    @Test
    void intLongFloatVarsForwardUpdatesToWatchForwarder() {
        Project project = new Project();
        Page page = project.getPages().getFirst();

        BlockInstance iv = new BlockInstance(BlockCatalog.getById("Visual.Vars.IntVar"), "Int1", 2, 2, 1, 1);
        BlockInstance lv = new BlockInstance(BlockCatalog.getById("Visual.Vars.LongVar"), "Long1", 2, 6, 1, 2);
        BlockInstance fv = new BlockInstance(BlockCatalog.getById("Visual.Vars.FloatVar"), "Float1", 2, 10, 1, 3);
        page.getBlocks().add(iv);
        page.getBlocks().add(lv);
        page.getBlocks().add(fv);

        SimulationEngine sim = new SimulationEngine(() -> {});
        Map<String, Double> sentToPlc = new ConcurrentHashMap<>();
        sim.enterWatchMode(project);
        sim.setExternalWatchActive(true);
        sim.setWatchWriteForwarder(sentToPlc::put);

        sim.setOperandValue(project, "Int1.Y", 42.0);
        sim.setOperandValue(project, "Long1.Y", 123456.0);
        sim.setOperandValue(project, "Float1.Y", 3.25);

        assertEquals(42.0, sentToPlc.get("Int1.Y"), 1e-6);
        assertEquals(123456.0, sentToPlc.get("Long1.Y"), 1e-6);
        assertEquals(3.25, sentToPlc.get("Float1.Y"), 1e-6);
        sim.stopSimulation(project);
    }
}
