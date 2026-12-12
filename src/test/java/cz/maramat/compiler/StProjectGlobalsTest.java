package cz.maramat.compiler;

import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.sim.StLanguageServer;
import cz.maramat.vm.NativeMaraVm;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ST shares project tags, registers and ladder memory names with the other pages. */
class StProjectGlobalsTest {

    private static Project project(String stCode) {
        Project p = new Project();
        p.getPages().clear();
        p.getSymbolicTags().clear();
        p.putSymbolicTag("PumpOn", DataType.BOOL, "");
        Page st = new Page("Calc", IecLanguage.ST);
        st.setStThreadId(2);
        st.setStCode(stCode);
        Page ld = new Page("Logic", IecLanguage.LD);
        LadderRung r = new LadderRung(2, 10, "");
        r.getMainElements().add(new LadderElement(LadderElement.Kind.NO_CONTACT, "PumpOn"));
        r.getCoils().add(new LadderElement(LadderElement.Kind.NORMAL_COIL, "DO3"));
        ld.getRungs().add(r);
        LadderRung r2 = new LadderRung(2, 20, "");
        r2.getMainElements().add(new LadderElement(LadderElement.Kind.NO_CONTACT, "DI1"));
        r2.getCoils().add(new LadderElement(LadderElement.Kind.NORMAL_COIL, "Latch"));
        ld.getRungs().add(r2);
        p.getPages().add(st);
        p.getPages().add(ld);
        return p;
    }

    @Test
    void stWriteToTagDrivesLadder() {
        Project p = project("pumpon := TRUE;\n");
        MflwEmitter.EmittedProgram emitted = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(emitted.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            for (int i = 0; i < 3; i++) assertEquals(0, vm.stepThread(2, 100_000));
            assertTrue(vm.getVirtualDo(3), "ladder contact on PumpOn must see the ST write");
        }
    }

    @Test
    void editorKnowsTagsAndLadderNames() {
        Project p = project("IF Latch THEN\n  PumpOn := TRUE;\nEND_IF;\nGhost := 1;\n");
        List<StLanguageServer.Diagnostic> d = StLanguageServer.analyze(p.getPages().getFirst().getStCode(), List.of(), p);
        assertEquals(1, d.size(), d.toString());
        assertEquals(4, d.getFirst().line());
        assertTrue(StLanguageServer.getCompletions("  Pu", 4, List.of(), p).stream()
                .anyMatch(c -> c.kind() == StLanguageServer.CompletionKind.GLOBAL && c.label().equals("PumpOn")));
    }

    @Test
    void commentAndStringDetection() {
        String code = "x := 1; // note\n(* block\n still *) y := 'text';";
        assertTrue(StLanguageServer.isInCommentOrString(code, code.indexOf("note") + 2));
        assertTrue(StLanguageServer.isInCommentOrString(code, code.indexOf("still")));
        assertTrue(StLanguageServer.isInCommentOrString(code, code.indexOf("text") + 2));
        assertEquals(false, StLanguageServer.isInCommentOrString(code, code.indexOf("y :=") + 1));
        assertEquals(false, StLanguageServer.isInCommentOrString(code, 2));
    }
}
