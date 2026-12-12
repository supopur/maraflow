package cz.maramat.ui.input;

import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Locale;

/**
 * Platform conventions for modifiers and shortcut text. On macOS the command key is the menu key,
 * Control with a click opens a context menu, and shortcuts are written with the usual symbols.
 */
public final class Platform {
    public static final boolean MAC = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");

    private Platform() {}

    /** Command on macOS, Control elsewhere. */
    public static int menuMask() {
        return MAC ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
    }

    /** Right button, the platform popup trigger, or Control with a click on macOS. */
    public static boolean isPopup(MouseEvent e) {
        return e.isPopupTrigger()
                || SwingUtilities.isRightMouseButton(e)
                || (MAC && e.isControlDown() && SwingUtilities.isLeftMouseButton(e));
    }

    /** Adds or removes one item from a selection: Command-click on macOS, Control-click elsewhere. */
    public static boolean isToggleSelect(MouseEvent e) {
        return MAC ? e.isMetaDown() : e.isControlDown();
    }

    /** Extends a selection: Shift-click everywhere. */
    public static boolean isExtendSelect(MouseEvent e) {
        return e.isShiftDown();
    }

    /** Any selection modifier, used where adding and toggling behave the same, such as a marquee. */
    public static boolean isAddToSelection(MouseEvent e) {
        return isExtendSelect(e) || isToggleSelect(e);
    }

    /** Copies instead of moving while dragging: Option on macOS, Alt elsewhere. */
    public static boolean isCopyDrag(MouseEvent e) {
        return e.isAltDown();
    }

    /** Text for a key stroke, such as the command symbol followed by S on macOS or Ctrl+S elsewhere. */
    public static String text(KeyStroke ks) {
        if (ks == null) return "";
        int m = ks.getModifiers();
        StringBuilder sb = new StringBuilder();
        if (MAC) {
            if ((m & InputEvent.CTRL_DOWN_MASK) != 0) sb.append('⌃');
            if ((m & InputEvent.ALT_DOWN_MASK) != 0) sb.append('⌥');
            if ((m & InputEvent.SHIFT_DOWN_MASK) != 0) sb.append('⇧');
            if ((m & InputEvent.META_DOWN_MASK) != 0) sb.append('⌘');
            sb.append(keyName(ks.getKeyCode()));
        } else {
            if ((m & InputEvent.CTRL_DOWN_MASK) != 0) sb.append("Ctrl+");
            if ((m & InputEvent.ALT_DOWN_MASK) != 0) sb.append("Alt+");
            if ((m & InputEvent.SHIFT_DOWN_MASK) != 0) sb.append("Shift+");
            if ((m & InputEvent.META_DOWN_MASK) != 0) sb.append("Meta+");
            sb.append(keyName(ks.getKeyCode()));
        }
        return sb.toString();
    }

    static String keyName(int code) {
        return switch (code) {
            case KeyEvent.VK_BACK_SPACE -> MAC ? "⌫" : "Backspace";
            case KeyEvent.VK_DELETE -> MAC ? "⌦" : "Delete";
            case KeyEvent.VK_ENTER -> MAC ? "↩" : "Enter";
            case KeyEvent.VK_ESCAPE -> "Esc";
            case KeyEvent.VK_TAB -> "Tab";
            case KeyEvent.VK_SPACE -> "Space";
            case KeyEvent.VK_LEFT -> "←";
            case KeyEvent.VK_RIGHT -> "→";
            case KeyEvent.VK_UP -> "↑";
            case KeyEvent.VK_DOWN -> "↓";
            case KeyEvent.VK_PAGE_UP -> "PgUp";
            case KeyEvent.VK_PAGE_DOWN -> "PgDn";
            case KeyEvent.VK_HOME -> "Home";
            case KeyEvent.VK_END -> "End";
            case KeyEvent.VK_EQUALS -> "=";
            case KeyEvent.VK_PLUS -> "+";
            case KeyEvent.VK_MINUS -> "-";
            case KeyEvent.VK_COMMA -> ",";
            case KeyEvent.VK_PERIOD -> ".";
            case KeyEvent.VK_SLASH -> "/";
            case KeyEvent.VK_BACK_SLASH -> "\\";
            case KeyEvent.VK_SEMICOLON -> ";";
            case KeyEvent.VK_QUOTE -> "'";
            case KeyEvent.VK_OPEN_BRACKET -> "[";
            case KeyEvent.VK_CLOSE_BRACKET -> "]";
            case KeyEvent.VK_BACK_QUOTE -> "`";
            default -> KeyEvent.getKeyText(code);
        };
    }
}
