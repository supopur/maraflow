package cz.maramat.model.xref;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.xref.CrossReference.Symbol;
import cz.maramat.model.xref.CrossReference.SymbolKind;
import cz.maramat.model.xref.CrossReference.Use;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrossReferenceTest {

    private Project project;
    private Page fbd;
    private Page ld;
    private Page st;

    @BeforeEach
    void setUp() {
        project = new Project();
        project.getPages().clear();
        project.getSymbolicTags().clear();
        project.getSymbolicTagDescriptions().clear();
        project.putSymbolicTag("PumpOn", DataType.BOOL, "Pump contactor");
        fbd = new Page("Main", IecLanguage.FBD);
        ld = new Page("Logic", IecLanguage.LD);
        st = new Page("Calc", IecLanguage.ST);
        project.getPages().add(fbd);
        project.getPages().add(ld);
        project.getPages().add(st);

        BlockInstance oref = new BlockInstance(BlockCatalog.getById("IO.OREF"), "Out1", 5, 5, 3, 10);
        oref.setIoRefChannel("DO4");
        fbd.getBlocks().add(oref);
        BlockInstance pwm = new BlockInstance(BlockCatalog.getById("IO.PWM"), "Pwm1", 20, 5, 3, 20);
        pwm.getCustomProperties().put("Channel", "PWM4");
        fbd.getBlocks().add(pwm);

        LadderRung r = new LadderRung(2, 10, "start pump");
        r.getMainElements().add(new LadderElement(LadderElement.Kind.NO_CONTACT, "DI3"));
        r.getCoils().add(new LadderElement(LadderElement.Kind.NORMAL_COIL, "PumpOn"));
        ld.getRungs().add(r);

        st.setStCode("IF PumpOn THEN\n  x := 1; // PumpOn stays\nEND_IF;\npumpon := FALSE;\n");
    }

    private List<Use> uses(SymbolKind k, String name) {
        Map<Symbol, List<Use>> x = CrossReference.build(project);
        for (Map.Entry<Symbol, List<Use>> e : x.entrySet()) {
            if (e.getKey().kind() == k && e.getKey().name().equalsIgnoreCase(name)) return e.getValue();
        }
        return List.of();
    }

    @Test
    void tagUsesAcrossLanguages() {
        List<Use> u = uses(SymbolKind.TAG, "PumpOn");
        long writes = u.stream().filter(x -> x.access() == ProjectText.Access.WRITE).count();
        long reads = u.stream().filter(x -> x.access() == ProjectText.Access.READ).count();
        long decl = u.stream().filter(x -> x.access() == ProjectText.Access.DECLARE).count();
        assertEquals(2, writes, u.toString());
        assertEquals(1, reads, u.toString());
        assertEquals(1, decl);
        assertTrue(u.stream().anyMatch(x -> x.line() == 4));
    }

    @Test
    void boardPinAliasesMeet() {
        List<Use> u = uses(SymbolKind.BOARD_PIN, "DIO4");
        assertEquals(2, u.size(), u.toString());
        assertTrue(u.stream().allMatch(x -> x.access() == ProjectText.Access.WRITE));
    }

    @Test
    void renameReachesEveryReferenceButNotComments() {
        Set<Integer> changed = CrossReference.rename(project, new Symbol(SymbolKind.TAG, "PumpOn"), "PumpRun");
        assertTrue(changed.containsAll(Set.of(-1, 1, 2)), changed.toString());
        assertTrue(project.getSymbolicTags().containsKey("PumpRun"));
        assertFalse(project.getSymbolicTags().containsKey("PumpOn"));
        assertEquals("Pump contactor", project.getSymbolicTagDescriptions().get("PumpRun"));
        assertEquals("PumpRun", ld.getRungs().getFirst().getCoils().getFirst().getOperand());
        assertEquals("IF PumpRun THEN\n  x := 1; // PumpOn stays\nEND_IF;\nPumpRun := FALSE;\n", st.getStCode());
    }

    @Test
    void findAndReplace() {
        ProjectSearch.Query q = new ProjectSearch.Query("pump", false, false, false,
                EnumSet.allOf(ProjectText.Kind.class), -1);
        List<ProjectSearch.Hit> hits = ProjectSearch.find(project, q);
        assertTrue(hits.size() >= 5, hits.toString());
        List<ProjectSearch.Hit> comment = hits.stream().filter(h -> h.field().what().equals("Rung Comment")).toList();
        assertEquals(1, comment.size());
        ProjectSearch.replace(comment, q, "fill");
        assertEquals("start fill", ld.getRungs().getFirst().getComment());

        ProjectSearch.Query whole = new ProjectSearch.Query("x", true, true, false, EnumSet.of(ProjectText.Kind.CODE), 2);
        List<ProjectSearch.Hit> xs = ProjectSearch.find(project, whole);
        assertEquals(1, xs.size());
        assertEquals(2, xs.getFirst().line());
    }

    @Test
    void regexReplacementUsesGroups() {
        ProjectSearch.Query q = new ProjectSearch.Query("DI(\\d)", true, false, true, EnumSet.of(ProjectText.Kind.REFERENCE), 1);
        List<ProjectSearch.Hit> hits = ProjectSearch.find(project, q);
        assertEquals(1, hits.size());
        ProjectSearch.replace(hits, q, "DI1$1");
        assertEquals("DI13", ld.getRungs().getFirst().getMainElements().getFirst().getOperand());
    }
}
