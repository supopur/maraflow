package cz.maramat.update;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dialog;
import java.awt.Window;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Checks for a newer version of this app, and on Windows downloads the NSIS installer, checks it against
 * the signed manifest and runs it silently ({@code /S /UPDATE}) after the app has been closed. The
 * installer waits for the app to exit, replaces it and starts it again. On macOS and Linux the verified
 * file is downloaded and shown, and the user installs it.
 */
public final class SoftwareUpdate {

    /** What the app must provide. */
    public interface Host {
        Window window();

        /** Asks to save unsaved work. False means the user cancelled, so nothing is installed. */
        boolean prepareExit();

        /** Closes the app for good (after {@link #prepareExit()} returned true). */
        void exitNow();
    }

    private final UpdateClient client;
    private final String productId;
    private final String displayName;
    private final Host host;

    public SoftwareUpdate(UpdateClient client, String productId, String displayName, Host host) {
        this.client = client;
        this.productId = productId;
        this.displayName = displayName;
        this.host = host;
    }

    public UpdateClient client() {
        return client;
    }

    /**
     * Background check a few seconds after start; offers the update only if there is one and it was not
     * skipped. Dev builds (no jpackage version) fetch too, so other checks can use the manifest.
     */
    public void checkOnStartup() {
        if (client == null || !client.isAutoCheck()) return;
        Thread.ofVirtual().name("update-check").start(() -> {
            try {
                Thread.sleep(4000);
                UpdateManifest m = client.fetch();
                UpdateManifest.Product p = newer(m);
                if (p != null && !client.isSkipped(productId, p.version())) {
                    SwingUtilities.invokeLater(() -> offer(p, false));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                System.err.println("Update check failed: " + e.getMessage());
            }
        });
    }

    /** Help > Check for Updates: always answers, also when there is nothing new or the check failed. */
    public void checkNow() {
        Window w = host.window();
        if (client == null) {
            JOptionPane.showMessageDialog(w, "This build of " + displayName + " has no update key, so it cannot check for updates.",
                    "Check for Updates", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Thread.ofVirtual().name("update-check").start(() -> {
            try {
                UpdateManifest m = client.fetch();
                UpdateManifest.Product p = newer(m);
                SwingUtilities.invokeLater(() -> {
                    if (p != null) {
                        offer(p, true);
                    } else {
                        String have = UpdateClient.installedAppVersion();
                        UpdateManifest.Product latest = m.product(productId);
                        JOptionPane.showMessageDialog(w, have == null
                                        ? "This is a development build; the latest release is "
                                        + (latest == null ? "not published yet" : latest.version()) + "."
                                        : displayName + " " + have + " is up to date.",
                                "Check for Updates", JOptionPane.INFORMATION_MESSAGE);
                    }
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(w,
                        "Could not check for updates:\n" + e.getMessage(), "Check for Updates", JOptionPane.WARNING_MESSAGE));
            }
        });
    }

    private UpdateManifest.Product newer(UpdateManifest m) {
        String have = UpdateClient.installedAppVersion();
        UpdateManifest.Product p = m.product(productId);
        if (have == null || p == null || p.files().get(UpdateClient.platformKey()) == null) return null;
        return UpdateManifest.compareVersions(p.version(), have) > 0 ? p : null;
    }

    private void offer(UpdateManifest.Product p, boolean manual) {
        boolean windows = UpdateClient.platformKey().startsWith("windows");
        JPanel msg = new JPanel(new BorderLayout(0, 8));
        msg.add(new JLabel("<html><b>" + displayName + " " + p.version() + "</b> is available (you have "
                + UpdateClient.installedAppVersion() + ").<br>"
                + (windows ? displayName + " will close, update and start again." : "The installer will be downloaded for you to open.")
                + "</html>"), BorderLayout.NORTH);
        if (!p.notes().isBlank()) {
            JTextArea notes = new JTextArea(p.notes(), 8, 48);
            notes.setEditable(false);
            notes.setLineWrap(true);
            notes.setWrapStyleWord(true);
            msg.add(new JScrollPane(notes), BorderLayout.CENTER);
        }
        Object[] options = manual
                ? new Object[]{windows ? "Install Now" : "Download", "Later"}
                : new Object[]{windows ? "Install Now" : "Download", "Later", "Skip This Version"};
        int choice = JOptionPane.showOptionDialog(host.window(), msg, "Update Available",
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
        if (choice == 2) {
            client.skip(productId, p.version());
            return;
        }
        if (choice != 0) return;
        UpdateManifest.Artifact a = p.files().get(UpdateClient.platformKey());
        downloadWithProgress(a, path -> {
            if (windows) install(path, a);
            else reveal(path);
        });
    }

    private interface PathAction {
        void run(Path p);
    }

    private void downloadWithProgress(UpdateManifest.Artifact a, PathAction then) {
        Window w = host.window();
        JDialog dlg = new JDialog(w, "Downloading Update", Dialog.ModalityType.APPLICATION_MODAL);
        JProgressBar bar = new JProgressBar(0, 1000);
        JLabel label = new JLabel("Downloading " + a.fileName() + "...");
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        dlg.setContentPane(p);
        dlg.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dlg.pack();
        dlg.setSize(Math.max(dlg.getWidth(), 420), dlg.getHeight());
        dlg.setLocationRelativeTo(w);
        Thread.ofVirtual().name("update-download").start(() -> {
            Path path = null;
            Exception err = null;
            try {
                path = client.download(a, n -> SwingUtilities.invokeLater(() -> bar.setValue((int) (n * 1000 / a.size()))));
            } catch (Exception e) {
                err = e;
            }
            Path done = path;
            Exception failure = err;
            SwingUtilities.invokeLater(() -> {
                dlg.dispose();
                if (failure != null) {
                    JOptionPane.showMessageDialog(w, "The update could not be downloaded:\n" + failure.getMessage(),
                            "Update", JOptionPane.ERROR_MESSAGE);
                } else {
                    then.run(done);
                }
            });
        });
        dlg.setVisible(true);
    }

    private void install(Path installer, UpdateManifest.Artifact a) {
        Window w = host.window();
        if (!host.prepareExit()) return;
        try {
            // checked again here: the file sat in a user-writable folder since the download
            if (!UpdateClient.verifyFile(installer, a)) throw new IOException("the downloaded installer changed on disk");
            launchElevated(installer);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(w, "The installer could not be started:\n" + e.getMessage(),
                    "Update", JOptionPane.ERROR_MESSAGE);
            return;
        }
        host.exitNow();
    }

    /**
     * The installer needs administrator rights, so it goes through ShellExecute with "runas" (a plain
     * CreateProcess fails with error 740). Start-Process fails if the user declines the UAC prompt, and
     * then the app stays open.
     */
    private static void launchElevated(Path installer) throws IOException, InterruptedException {
        String file = installer.toAbsolutePath().toString().replace("'", "''");
        String cmd = "Start-Process -FilePath '" + file + "' -ArgumentList '/S','/UPDATE' -Verb RunAs";
        Process proc = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", cmd)
                .redirectErrorStream(true).start();
        String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (!proc.waitFor(2, TimeUnit.MINUTES)) {
            proc.destroy();
            throw new IOException("no answer from the administrator prompt");
        }
        if (proc.exitValue() != 0) {
            throw new IOException(out.toLowerCase(Locale.ROOT).contains("cancel")
                    ? "administrator approval was declined" : (out.isEmpty() ? "exit code " + proc.exitValue() : out));
        }
    }

    private void reveal(Path file) {
        try {
            Desktop d = Desktop.getDesktop();
            if (file.getFileName().toString().endsWith(".dmg")) d.open(file.toFile());
            else d.open(file.getParent().toFile());
        } catch (Exception ignored) {
        }
        JOptionPane.showMessageDialog(host.window(), "The verified update was saved to:\n" + file
                + "\n\nClose " + displayName + " and install it from there.", "Update", JOptionPane.INFORMATION_MESSAGE);
    }
}
