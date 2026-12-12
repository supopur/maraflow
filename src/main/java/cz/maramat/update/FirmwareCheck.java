package cz.maramat.update;

import cz.maramat.comm.MaraProtClient;
import cz.maramat.ui.dialogs.DfuFirmwareUpdateDialog;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Window;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On every PLC connect, like the RTC drift check: compares the firmware the PLC reports in GET_INFO with
 * the signed update manifest and offers the newer image. The PLC trusts MaraFlow, so this is the only
 * place a firmware image is checked: its sha256 must match the manifest MaraFlow verified.
 */
public final class FirmwareCheck {

    /** Thrown out of a connect when the user chose to update: the caller closes the link and opens the flasher. */
    public static final class UpdateRequested extends Exception {
        public final Path file;
        public final UpdateManifest.Product product;
        public final UpdateManifest.Artifact artifact;
        public final String installedVersion;

        UpdateRequested(Path file, UpdateManifest.Product product, UpdateManifest.Artifact artifact, String installedVersion) {
            super("firmware update requested", null, false, false);
            this.file = file;
            this.product = product;
            this.artifact = artifact;
            this.installedVersion = installedVersion;
        }
    }

    private static volatile UpdateClient client;
    private static final AtomicBoolean fetchStarted = new AtomicBoolean();
    private static final Set<String> notNowThisSession = ConcurrentHashMap.newKeySet();

    private FirmwareCheck() {}

    public static void init(UpdateClient c) {
        client = c;
    }

    /** The app's update client, or null in a build without an update key. */
    public static UpdateClient client() {
        return client;
    }

    public static String productId(int modelId) {
        return String.format(Locale.ROOT, "firmware-%04x", modelId & 0xFFFF);
    }

    /**
     * Runs off the EDT right after GET_INFO. Never blocks on the network: it uses the manifest fetched at
     * startup (or starts that fetch, for the next connect). Returns normally unless the user chose to update.
     */
    public static void checkOnConnect(MaraProtClient.PlcInfo info, Component parent) throws UpdateRequested {
        UpdateClient c = client;
        if (c == null || info == null) return;
        UpdateManifest m = c.current();
        if (m == null) {
            if (c.isAutoCheck() && fetchStarted.compareAndSet(false, true)) c.refreshInBackground();
            return;
        }
        UpdateManifest.Product p = m.product(productId(info.modelId()));
        if (p == null || p.files().get("bin") == null) return;
        String have = UpdateManifest.firmwareVersionString(info.fwVersion());
        if (UpdateManifest.compareVersions(p.version(), have) <= 0) return;
        String key = p.id() + "@" + p.version();
        if (notNowThisSession.contains(key) || c.isSkipped(p.id(), p.version())) return;

        int choice = prompt(p, have, info, parent);
        if (choice == 1) {
            notNowThisSession.add(key);
            return;
        }
        if (choice == 2) {
            c.skip(p.id(), p.version());
            return;
        }
        if (choice != 0) {
            notNowThisSession.add(key);
            return;
        }
        UpdateManifest.Artifact a = p.files().get("bin");
        try {
            Path file = c.download(a, null);
            throw new UpdateRequested(file, p, a, have);
        } catch (java.io.IOException e) {
            notNowThisSession.add(key);
            showLater(parent, "The firmware could not be downloaded:\n" + e.getMessage());
        }
    }

    private static int prompt(UpdateManifest.Product p, String have, MaraProtClient.PlcInfo info, Component parent) {
        final int[] result = {1};
        Runnable r = () -> {
            JPanel msg = new JPanel(new BorderLayout(0, 8));
            String name = p.name().isBlank() ? info.modelName() : p.name();
            msg.add(new JLabel("<html>Firmware <b>" + p.version() + "</b> is available for this " + name
                    + " (it runs " + have + ").<br><br>Updating stops the PLC program and restarts the PLC in USB DFU mode:<br>"
                    + "the PLC must be connected to this PC with a USB cable. Its program and settings are kept.</html>"),
                    BorderLayout.NORTH);
            if (!p.notes().isBlank()) msg.add(new JLabel("<html><i>" + escape(p.notes()) + "</i></html>"), BorderLayout.CENTER);
            Object[] options = {"Update Firmware...", "Not Now", "Skip This Version"};
            JOptionPane pane = new JOptionPane(msg, JOptionPane.INFORMATION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, options[1]);
            Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
            JDialog dlg = pane.createDialog(owner, "PLC Firmware Update Available");
            dlg.setAlwaysOnTop(true);
            dlg.setVisible(true);
            Object v = pane.getValue();
            for (int i = 0; i < options.length; i++) if (options[i].equals(v)) result[0] = i;
        };
        runOnEdt(r);
        return result[0];
    }

    /** Opens the USB DFU flasher with the verified image filled in. Call on the EDT after the link is closed. */
    public static void openFlasher(Frame owner, UpdateRequested req) {
        String note = "Verified firmware " + req.product.version() + " for "
                + (req.product.name().isBlank() ? "this PLC" : req.product.name())
                + " (the PLC runs " + req.installedVersion + "); sha256 matches the signed update manifest.";
        new DfuFirmwareUpdateDialog(owner, null, req.file, req.artifact, note).setVisible(true);
    }

    private static void showLater(Component parent, String text) {
        runOnEdt(() -> JOptionPane.showMessageDialog(parent, text, "Firmware Update", JOptionPane.WARNING_MESSAGE));
    }

    private static void runOnEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(r);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            System.err.println("Firmware prompt failed: " + e.getCause());
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }
}
