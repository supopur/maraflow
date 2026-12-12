package cz.maramat.sim;

import cz.maramat.compiler.BytecodeCompiler;
import cz.maramat.compiler.MflwEmitter;
import cz.maramat.help.diagram.HelpCodeExporter;
import cz.maramat.help.diagram.LdDiagramRenderer;
import cz.maramat.io.MflProjectSerializer;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderBoxes;
import cz.maramat.model.LadderEdit;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.vm.NativeMaraVm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ladder networks: nested branches, coils mid-network, timer and counter boxes. */
class LadderNetworkTest {

    private static LadderElement no(String op) {
        return new LadderElement(LadderElement.Kind.NO_CONTACT, op);
    }

    private static LadderElement nc(String op) {
        return new LadderElement(LadderElement.Kind.NC_CONTACT, op);
    }

    private static LadderElement coil(String op) {
        return new LadderElement(LadderElement.Kind.NORMAL_COIL, op);
    }

    /**
     * Network 1: ((DI0 and (DI1 or DI2)) or M1) -> M1 -> not DI3 -> DO0, a seal-in with a nested
     * branch and a coil in the middle. Network 2: DI4 -> CTU C1 with PV 2 -> DO2. Network 3: M1 ->
     * TON T1 200 ms -> DO1. Network 4: T1.Q -> DO3, reading a box output from another network.
     */
    private static Project project() {
        Project p = new Project();
        p.getPages().clear();
        Page ld = new Page("Logic", IecLanguage.LD);
        p.getPages().add(ld);
        LadderRung r1 = new LadderRung(2, 10, "");
        r1.add(LadderParallel.of(
                        List.of(no("DI0"), LadderParallel.of(List.of(no("DI1")), List.of(no("DI2")))),
                        List.of(no("M1"))),
                coil("M1"), nc("DI3"), coil("DO0"));
        LadderRung r2 = new LadderRung(2, 20, "");
        LadderElement ctu = LadderBoxes.create(LadderBoxes.Type.CTU, p);
        ctu.getBlockInstance().getInputs().stream().filter(x -> x.getShortName().equals("PV")).findFirst().orElseThrow().setLadderOperand("2");
        r2.add(no("DI4"), ctu, coil("DO2"));
        ld.getRungs().add(r1);
        ld.getRungs().add(r2);
        LadderRung r3 = new LadderRung(2, 30, "");
        LadderElement ton = LadderBoxes.create(LadderBoxes.Type.TON, p);
        ton.getBlockInstance().getInputs().get(2).setLadderOperand("200");
        r3.add(no("M1"), ton, coil("DO1"));
        LadderRung r4 = new LadderRung(2, 40, "");
        r4.add(no("T1.Q"), coil("DO3"));
        ld.getRungs().add(r3);
        ld.getRungs().add(r4);
        return p;
    }

    @Test
    void boxesGetInstanceNames() {
        Project p = project();
        List<String> names = new ArrayList<>();
        for (LadderRung r : p.getPages().getFirst().getRungs()) {
            for (LadderElement e : r.allElements()) if (e.getBlockInstance() != null) names.add(e.getBlockInstance().getName());
        }
        assertEquals(List.of("C1", "T1"), names);
    }

    @Test
    void simulatorEvaluatesNetworks() {
        Project p = project();
        SimulationEngine sim = new SimulationEngine(() -> {});
        sim.setOperandValue(p, "DI0", 1);
        sim.setOperandValue(p, "DI2", 1);
        sim.stepOnceForTesting(p, 10);
        assertEquals(1.0, sim.getOperandValue(p, "M1"));
        assertEquals(1.0, sim.getOperandValue(p, "DO0"));
        sim.setOperandValue(p, "DI0", 0);
        sim.setOperandValue(p, "DI2", 0);
        sim.stepOnceForTesting(p, 10);
        assertEquals(1.0, sim.getOperandValue(p, "DO0"), "seal-in holds");
        sim.setOperandValue(p, "DI3", 1);
        sim.stepOnceForTesting(p, 10);
        assertEquals(0.0, sim.getOperandValue(p, "DO0"), "the contact after the mid coil breaks DO0");
        assertEquals(1.0, sim.getOperandValue(p, "M1"), "the mid coil is before DI3");

        assertEquals(0.0, sim.getOperandValue(p, "DO1"));
        for (int i = 0; i < 25; i++) sim.stepOnceForTesting(p, 10);
        assertEquals(1.0, sim.getOperandValue(p, "DO1"), "timer Q drives the next coil");
        assertEquals(1.0, sim.getOperandValue(p, "DO3"), "T1.Q is readable from another network");

        for (int i = 0; i < 2; i++) {
            sim.setOperandValue(p, "DI4", 1);
            sim.stepOnceForTesting(p, 10);
            sim.setOperandValue(p, "DI4", 0);
            sim.stepOnceForTesting(p, 10);
        }
        assertEquals(1.0, sim.getOperandValue(p, "DO2"), "counter reached PV");
    }

    @Test
    void compiledProgramMatches() {
        Project p = project();
        MflwEmitter.EmittedProgram emitted = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(emitted.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            vm.setVirtualDi(0, true);
            vm.setVirtualDi(2, true);
            vm.stepThread(2, 100_000);
            assertTrue(vm.getVirtualDo(0));
            vm.setVirtualDi(0, false);
            vm.setVirtualDi(2, false);
            vm.stepThread(2, 100_000);
            assertTrue(vm.getVirtualDo(0), "seal-in holds");
            vm.setVirtualDi(3, true);
            vm.stepThread(2, 100_000);
            assertFalse(vm.getVirtualDo(0));
            for (int i = 0; i < 2; i++) {
                vm.setVirtualDi(4, true);
                vm.stepThread(2, 100_000);
                vm.setVirtualDi(4, false);
                vm.stepThread(2, 100_000);
            }
            assertTrue(vm.getVirtualDo(2), "counter reached PV");
        }
    }

    @Test
    void networkSurvivesSaveAndLoad(@TempDir Path dir) throws Exception {
        Project p = project();
        File f = dir.resolve("ld.mfl").toFile();
        MflProjectSerializer.saveProject(p, f);
        Project loaded = MflProjectSerializer.loadProject(f);
        String before = HelpCodeExporter.formatLdSeries(p.getPages().getFirst().getRungs().getFirst().getNetwork());
        String after = HelpCodeExporter.formatLdSeries(loaded.getPages().getFirst().getRungs().getFirst().getNetwork());
        assertEquals(before, after);
        assertEquals("(no DI0 -> (no DI1 | no DI2) | no M1) -> coil M1 -> nc DI3 -> coil DO0", after);
        LadderElement box = loaded.getPages().getFirst().getRungs().get(2).allElements().get(1);
        assertEquals("T1", box.getBlockInstance().getName());
        assertEquals("200", box.getBlockInstance().getInputs().get(2).getLadderOperand());
    }

    @Test
    void helpSyntaxRoundTrips() {
        String src = "rung \"x\"\n  (no DI0 | no DO0 | wire) -> nc DI1 -> box TON T5 PT=500 -> (coil DO0 | set M3)\n";
        Page page = LdDiagramRenderer.parse(src).page();
        List<LadderNode> net = page.getRungs().getFirst().getNetwork();
        assertEquals("(no DI0 | no DO0 | wire) -> nc DI1 -> box TON T5 PT=500 -> (coil DO0 | set M3)",
                HelpCodeExporter.formatLdSeries(net));
    }

    @Test
    void editingKeepsTheTreeTidy() {
        LadderElement a = no("A");
        LadderElement b = no("B");
        LadderElement c = coil("C");
        List<LadderNode> root = new ArrayList<>(List.of(a, b, c));
        List<LadderNode> branch = LadderEdit.openBranch(root, 0, 1);
        assertEquals(2, root.size());
        LadderParallel par = assertInstanceOf(LadderParallel.class, root.getFirst());
        LadderElement d = no("D");
        branch.add(d);
        assertEquals("(no A -> no B | no D) -> coil C", HelpCodeExporter.formatLdSeries(root));
        assertTrue(LadderEdit.move(root, c, branch, 1));
        assertEquals("(no A -> no B | no D -> coil C)", HelpCodeExporter.formatLdSeries(root));
        assertFalse(LadderEdit.move(root, par, branch, 0), "a group cannot move into itself");
        LadderEdit.remove(root, d);
        LadderEdit.remove(root, c);
        assertEquals("no A -> no B", HelpCodeExporter.formatLdSeries(root), "emptied branch is removed and the group dissolves");
    }
}
