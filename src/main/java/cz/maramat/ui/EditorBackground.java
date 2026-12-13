package cz.maramat.ui;

import java.awt.Color;

/**
 * The background of the FBD, LD and ST editors. A protected (classroom test) project gets a warm
 * tint so the teacher can tell at a glance, from across the room, which screens are in test mode.
 */
public final class EditorBackground {

    private static final Color NORMAL_LIGHT = Color.WHITE;
    private static final Color NORMAL_DARK = new Color(0x1B, 0x1D, 0x21);
    private static final Color PROTECTED_LIGHT = new Color(0xFF, 0xF1, 0xD6);
    private static final Color PROTECTED_DARK = new Color(0x2E, 0x26, 0x14);

    private static volatile boolean protectedProject;

    private EditorBackground() {}

    public static boolean isProtectedProject() {
        return protectedProject;
    }

    public static void setProtectedProject(boolean value) {
        protectedProject = value;
    }

    public static Color color(boolean dark) {
        if (protectedProject) return dark ? PROTECTED_DARK : PROTECTED_LIGHT;
        return dark ? NORMAL_DARK : NORMAL_LIGHT;
    }
}
