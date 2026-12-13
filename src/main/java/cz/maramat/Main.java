package cz.maramat;

import cz.maramat.settings.AppSettings;
import cz.maramat.ui.AppIcon;
import cz.maramat.ui.DisplayWakeRepaintFix;
import cz.maramat.ui.MainWindow;

import javax.swing.SwingUtilities;

public class Main {

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--classroom-setup")) {
            cz.maramat.classroom.ClassroomSetupTool.main(java.util.Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        System.setProperty("apple.awt.application.name", "MaraFlow");
        if (cz.maramat.ui.input.Platform.MAC) {
            // Read before the toolkit starts, so a change applies at the next launch.
            System.setProperty("apple.laf.useScreenMenuBar", String.valueOf(AppSettings.get().isMacScreenMenuBar()));
        }
        AppIcon.applyDockIcon();
        AppSettings.get().applyLookAndFeel();

        SwingUtilities.invokeLater(() -> {
            DisplayWakeRepaintFix.install();
            MainWindow window = new MainWindow();
            window.setVisible(true);
            window.reopenLastProjectIfWanted();
            window.startUpdateChecks();
        });
    }
}
