package cz.maramat.ui.input;

import org.junit.jupiter.api.Test;

import javax.swing.KeyStroke;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeymapTest {

    private static Map<String, List<KeyStroke>> defaults() {
        Map<String, List<KeyStroke>> m = new LinkedHashMap<>();
        for (Keymap.Command c : Keymap.get().commands()) m.put(c.id(), c.defaults());
        return m;
    }

    @Test
    void defaultsHaveNoConflictsInsideOneContext() {
        Map<String, List<KeyStroke>> all = defaults();
        for (Keymap.Command c : Keymap.get().commands()) {
            for (KeyStroke ks : c.defaults()) {
                assertTrue(Keymap.get().conflicts(all, c.id(), c.context(), ks).isEmpty(),
                        c.id() + " shares " + ks + " with " + Keymap.get().conflicts(all, c.id(), c.context(), ks));
            }
        }
    }

    @Test
    void idsAreUniqueAndNamesFollowTheUiRules() {
        Set<String> ids = new HashSet<>();
        for (Keymap.Command c : Keymap.get().commands()) {
            assertTrue(ids.add(c.id()), "duplicate id " + c.id());
            assertFalse(c.name().contains("(") || c.name().contains("—"), c.name());
            assertFalse(c.name().isBlank());
        }
    }

    @Test
    void encodeDecodeRoundTrip() {
        List<KeyStroke> l = List.of(
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.META_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0),
                KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK));
        assertEquals(l, Keymap.decode(Keymap.encode(l)));
        assertTrue(Keymap.decode("").isEmpty());
    }

    @Test
    void editorKeyOverGlobalKeyIsReportedAsShadow() {
        Map<String, List<KeyStroke>> all = defaults();
        KeyStroke save = Keymap.get().command("file.save").defaults().getFirst();
        all.put("ld.no", List.of(save));
        assertTrue(Keymap.get().conflicts(all, "ld.no", Keymap.Context.LD, save).isEmpty());
        assertTrue(Keymap.get().shadows(all, "ld.no", Keymap.Context.LD, save).stream()
                .anyMatch(c -> c.id().equals("file.save")));
        assertTrue(Keymap.get().shadows(all, "file.save", Keymap.Context.GLOBAL, save).stream()
                .anyMatch(c -> c.id().equals("ld.no")));
    }
}
