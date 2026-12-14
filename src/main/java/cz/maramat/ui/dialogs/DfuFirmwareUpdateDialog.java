package cz.maramat.ui.dialogs;

import cz.maramat.comm.Dfu;
import cz.maramat.comm.MaraProtClient;
import cz.maramat.comm.MaraTransport;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.AppFonts;
import cz.maramat.update.FirmwareCheck;
import cz.maramat.update.UpdateClient;
import cz.maramat.update.UpdateManifest;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Duino - S firmware update over USB DFU, with one button. The newest firmware is downloaded from the
 * update server when the window opens (and checked against the signed manifest); a .bin file can be
 * picked instead. Flash restarts the PLC into the STM32 ROM bootloader over the connection configured in
 * Communication Settings, waits for the DFU device and writes the image. That connection must be USB:
 * otherwise the window is greyed out with an explanation.
 */
public class DfuFirmwareUpdateDialog extends JDialog {

    static final String USB_METHOD = "USB (CDC)";
    private static final int DUINO_S_MODEL_ID = 0x0407;
    private static final long DFU_APPEAR_TIMEOUT_MS = 20_000;
    private static final Color ERROR_COLOR = new Color(0xB0, 0x20, 0x20);
    private static final Color OK_COLOR = new Color(0x1E, 0x7A, 0x2E);

    private final Consumer<String> logSink;
    private final UpdateManifest.Product offered;
    private final String installedVersion;
    private final String commMethod;
    private final String port;

    private JLabel firmwareLbl;
    private JLabel notesLbl;
    private JLabel statusLbl;
    private JProgressBar progress;
    private JTextArea outputArea;
    private JButton chooseBtn;
    private JButton flashBtn;

    // the firmware to flash; artifact is set when it came from the update server (re-checked before flashing)
    private Path firmwareFile;
    private UpdateManifest.Artifact artifact;
    private String firmwareVersion;
    private volatile boolean userChoseFile;
    private boolean busy;
    private boolean finished;

    /** Communication > Firmware Update: downloads the newest published firmware. */
    public DfuFirmwareUpdateDialog(Frame owner, Consumer<String> logSink) {
        this(owner, logSink, null, null);
    }

    /**
     * From the firmware check on connect: downloads the offered version, and shows the version the PLC
     * runs now.
     */
    public DfuFirmwareUpdateDialog(Frame owner, Consumer<String> logSink,
                                   UpdateManifest.Product offered, String installedVersion) {
        super(owner, "Duino - S Firmware Update", true);
        this.logSink = logSink;
        this.offered = offered;
        this.installedVersion = installedVersion;
        AppSettings s = AppSettings.get();
        this.commMethod = s.getDefaultCommMethod();
        this.port = s.getDefaultSerialPort() == null ? "" : s.getDefaultSerialPort().trim();

        buildUi();
        pack();
        setMinimumSize(new Dimension(AppFonts.scaled(560), AppFonts.scaled(400)));
        setLocationRelativeTo(owner);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (!busy) dispose();
            }
        });

        startDownload();
    }

    /** True when the connection in Communication Settings is USB, the only one DFU works over. */
    public static boolean configuredForUsb() {
        return USB_METHOD.equals(AppSettings.get().getDefaultCommMethod());
    }

    private boolean isUsb() {
        return USB_METHOD.equals(commMethod);
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 0, 3, 10);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        top.add(new JLabel("Connection:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1; gbc.gridwidth = 2;
        top.add(new JLabel(connectionText()), gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0; gbc.gridwidth = 1;
        top.add(new JLabel("Firmware:"), gbc);
        firmwareLbl = new JLabel("none yet");
        firmwareLbl.setFont(AppFonts.uiBold());
        gbc.gridx = 1; gbc.weightx = 1;
        top.add(firmwareLbl, gbc);
        chooseBtn = linkButton("Use a .bin file...");
        chooseBtn.setToolTipText("Flash a firmware file from this computer instead of the one from the update server");
        chooseBtn.addActionListener(e -> actionChooseFile());
        gbc.gridx = 2; gbc.weightx = 0; gbc.insets = new Insets(3, 0, 3, 0);
        top.add(chooseBtn, gbc);

        notesLbl = new JLabel();
        notesLbl.setFont(AppFonts.uiSmall().deriveFont(Font.ITALIC));
        notesLbl.setVisible(false);
        gbc.gridx = 1; gbc.gridy = 2; gbc.gridwidth = 2; gbc.insets = new Insets(2, 0, 3, 0);
        top.add(notesLbl, gbc);
        root.add(top, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 6));
        JPanel statusBox = new JPanel(new BorderLayout(0, 4));
        statusLbl = new JLabel(" ");
        progress = new JProgressBar(0, 100);
        progress.setVisible(false);
        statusBox.add(statusLbl, BorderLayout.NORTH);
        statusBox.add(progress, BorderLayout.SOUTH);
        center.add(statusBox, BorderLayout.NORTH);

        outputArea = new JTextArea(9, 60);
        outputArea.setEditable(false);
        outputArea.setLineWrap(true);
        outputArea.setFont(AppFonts.mono(Font.PLAIN, AppFonts.scaled(11)));
        center.add(new JScrollPane(outputArea), BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        JPanel btnBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        flashBtn = new JButton("Flash");
        flashBtn.setFont(AppFonts.uiBold());
        flashBtn.setPreferredSize(new Dimension(AppFonts.scaled(120), flashBtn.getPreferredSize().height + AppFonts.scaled(6)));
        flashBtn.setToolTipText("Restarts the PLC into bootloader mode and writes the firmware");
        flashBtn.setEnabled(false);
        flashBtn.addActionListener(e -> {
            if (finished) dispose();
            else actionFlash();
        });
        btnBar.add(flashBtn);
        root.add(btnBar, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(flashBtn);

        setContentPane(root);
        if (FirmwareCheck.client() == null) {
            setStatus("This build has no update key, so it cannot download firmware. Use a .bin file.", null);
        }
    }

    private String connectionText() {
        if (!isUsb()) return commMethod + " (Communication Settings)";
        if (port.isEmpty()) return "USB, no port set in Communication Settings";
        boolean present = MaraTransport.listSerialPorts().contains(port);
        return "USB, " + port + (present ? "" : " (not connected)");
    }

    private static JButton linkButton(String text) {
        JButton b = new JButton("<html><u>" + text + "</u></html>");
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setMargin(new Insets(0, 0, 0, 0));
        Color link = UIManager.getColor("Component.linkColor");
        b.setForeground(link != null ? link : new Color(0x0F, 0x60, 0xAA));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private void setStatus(String text, Color color) {
        statusLbl.setText("<html>" + escape(text) + "</html>");
        statusLbl.setForeground(color != null ? color : UIManager.getColor("Label.foreground"));
    }

    private void refreshButtons() {
        flashBtn.setEnabled(finished || (!busy && firmwareFile != null && isUsb()));
        chooseBtn.setEnabled(!busy && !finished && isUsb());
    }

    private static void setEnabledDeep(Container c, boolean on) {
        for (Component child : c.getComponents()) {
            child.setEnabled(on);
            if (child instanceof Container cc) setEnabledDeep(cc, on);
        }
    }

    // ------------------------------------------------------------------ firmware source

    private void startDownload() {
        UpdateClient updates = FirmwareCheck.client();
        if (updates == null) return;
        setStatus("Looking for the newest firmware...", null);
        progress.setIndeterminate(true);
        progress.setVisible(true);
        Thread.ofVirtual().name("firmware-download").start(() -> {
            try {
                UpdateManifest.Product p = offered != null ? offered
                        : updates.fetch().product(FirmwareCheck.productId(DUINO_S_MODEL_ID));
                if (p == null || p.files().get("bin") == null) {
                    throw new IOException("no firmware is published on the update server");
                }
                UpdateManifest.Artifact a = p.files().get("bin");
                SwingUtilities.invokeLater(() -> {
                    if (userChoseFile) return;
                    setStatus("Downloading firmware " + p.version() + "...", null);
                    progress.setIndeterminate(false);
                    progress.setValue(0);
                });
                Path file = updates.download(a, n -> SwingUtilities.invokeLater(() -> {
                    if (!userChoseFile) progress.setValue((int) Math.min(100, n * 100 / Math.max(1, a.size())));
                }));
                SwingUtilities.invokeLater(() -> {
                    if (userChoseFile) return;
                    firmwareFile = file;
                    artifact = a;
                    firmwareVersion = p.version();
                    firmwareLbl.setText(p.version() + " from the update server"
                            + (installedVersion != null ? "   (the PLC runs " + installedVersion + ")" : ""));
                    if (!p.notes().isBlank()) {
                        notesLbl.setText("<html><div style='width:" + AppFonts.scaled(420) + "px'>"
                                + escape(p.notes()) + "</div></html>");
                        notesLbl.setVisible(true);
                    }
                    appendLine("Firmware " + p.version() + " downloaded, signature and sha256 OK: " + file);
                    progress.setVisible(false);
                    setStatus("Ready. Flash restarts the PLC into bootloader mode and writes the new firmware. "
                            + "The PLC program and settings are kept.", null);
                    refreshButtons();
                    if (isDisplayable()) pack();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (userChoseFile) return;
                    progress.setVisible(false);
                    firmwareLbl.setText("not downloaded");
                    setStatus("The firmware could not be downloaded: " + ex.getMessage() + ". Use a .bin file instead.", ERROR_COLOR);
                    appendLine("Download failed: " + ex.getMessage());
                });
            }
        });
    }

    private void actionChooseFile() {
        JFileChooser fc = new JFileChooser();
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(new FileNameExtensionFilter("Duino - S firmware (*.bin)", "bin"));
        if (firmwareFile != null && artifact == null && firmwareFile.getParent() != null) {
            fc.setCurrentDirectory(firmwareFile.getParent().toFile());
        }
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        Path path = f.toPath();
        Dfu.FirmwareTag tag;
        try {
            String problem = Dfu.rawImageProblem(path);
            if (problem != null) {
                setStatus(f.getName() + " cannot be flashed: " + problem + ".", ERROR_COLOR);
                return;
            }
            tag = Dfu.readTag(path);
        } catch (IOException ex) {
            setStatus("Cannot read " + f.getName() + ": " + ex.getMessage(), ERROR_COLOR);
            return;
        }
        if (tag != null && tag.model() != DUINO_S_MODEL_ID) {
            setStatus(f.getName() + " is firmware for another PLC model, not Duino - S.", ERROR_COLOR);
            return;
        }
        if (tag == null && JOptionPane.showConfirmDialog(this,
                f.getName() + " does not carry a Duino - S firmware version.\n"
                        + "It may be an old build or a file for another device. Flash it anyway?",
                "Firmware Update", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        userChoseFile = true;
        firmwareFile = path;
        artifact = null;
        firmwareVersion = tag != null ? tag.version() : null;
        firmwareLbl.setText(f.getName() + (tag != null ? ", version " + tag.version() : "") + " (file on this computer)");
        notesLbl.setVisible(false);
        progress.setVisible(false);
        setStatus("Ready. Flash restarts the PLC into bootloader mode and writes this file.", null);
        appendLine("Selected firmware file: " + path);
        refreshButtons();
    }

    // ------------------------------------------------------------------ flashing

    private void actionFlash() {
        if (busy || firmwareFile == null) return;
        busy = true;
        refreshButtons();
        progress.setIndeterminate(true);
        progress.setVisible(true);
        Path file = firmwareFile;
        UpdateManifest.Artifact checkAgainst = artifact;
        String version = firmwareVersion;
        Thread.ofVirtual().name("firmware-flash").start(() -> {
            String error = null;
            try {
                error = flash(file, checkAgainst);
            } catch (Exception ex) {
                error = ex.getMessage();
            }
            String failure = error;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                progress.setVisible(false);
                if (failure == null) {
                    finished = true;
                    flashBtn.setText("Close");
                    setStatus("Done. The PLC restarts with firmware" + (version != null ? " " + version : "")
                            + ". Connect again once it is up (a few seconds).", OK_COLOR);
                } else {
                    setStatus(failure, ERROR_COLOR);
                }
                refreshButtons();
            });
        });
    }

    /** Runs the whole update off the EDT. Returns null on success, else the message for the user. */
    private String flash(Path file, UpdateManifest.Artifact checkAgainst) throws IOException, InterruptedException {
        if (!Files.isRegularFile(file)) return "The firmware file is gone: " + file;
        if (checkAgainst != null && !UpdateClient.verifyFile(file, checkAgainst)) {
            return "The downloaded firmware changed on disk, so it is not flashed. Open this window again to download it anew.";
        }
        String problem = Dfu.rawImageProblem(file);
        if (problem != null) return file.getFileName() + " cannot be flashed: " + problem + ".";
        List<String> tools = Dfu.detectTools();
        if (tools.isEmpty()) {
            appendLine("No DFU tool found. " + Dfu.installHint().replace('\n', ' '));
            return "No DFU tool found on this computer. " + Dfu.installHint().replace('\n', ' ');
        }
        appendLine("DFU tools: " + String.join(", ", tools));

        Dfu.Probe probe = Dfu.probe(tools);
        String tool = null;
        if (probe.status() == Dfu.Status.ATTACHED) {
            tool = probe.tool();
            appendLine("The PLC is already in bootloader mode (found via " + tool + ").");
        } else if (probe.status() == Dfu.Status.NO_PERMISSION && isLinux()) {
            appendLine(Dfu.linuxUdevHint());
            return Dfu.linuxUdevHint();
        } else {
            status("Restarting the PLC into bootloader mode...");
            String err = rebootIntoDfu();
            if (err != null) return err;
            status("Waiting for the PLC's bootloader...");
            long until = System.currentTimeMillis() + DFU_APPEAR_TIMEOUT_MS;
            int noPermCount = 0;
            while (System.currentTimeMillis() < until) {
                Thread.sleep(700);
                probe = Dfu.probe(tools);
                if (probe.status() == Dfu.Status.ATTACHED) {
                    tool = probe.tool();
                    break;
                }
                if (probe.status() == Dfu.Status.NO_PERMISSION && isLinux()) {
                    if (++noPermCount >= 3) {
                        appendLine(Dfu.linuxUdevHint());
                        return Dfu.linuxUdevHint();
                    }
                } else {
                    noPermCount = 0;
                }
            }
            if (tool == null) {
                if (probe.status() == Dfu.Status.NO_PERMISSION && isLinux()) {
                    appendLine(Dfu.linuxUdevHint());
                    return Dfu.linuxUdevHint();
                }
                appendLine("No DFU device (" + Dfu.DFU_VID_PID + ") appeared within " + DFU_APPEAR_TIMEOUT_MS / 1000 + " s.");
                return "The PLC did not appear in bootloader mode. Check the USB cable"
                        + (isWindows() ? "; the USB driver for the STM32 bootloader may be missing, and reinstalling MaraFlow installs it" : "")
                        + ", then click Flash again.";
            }
            appendLine("Bootloader found (via " + tool + ").");
        }

        String activeTool = tool;
        status("Writing the firmware...");
        SwingUtilities.invokeLater(() -> {
            progress.setIndeterminate(false);
            progress.setValue(0);
        });
        List<String> cmd = Dfu.flashCommand(activeTool, file);
        appendLine("Running: " + String.join(" ", cmd));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        Thread reader = Thread.ofVirtual().name("dfu-output").start(() -> {
            try {
                readToolOutput(activeTool, p.getInputStream());
            } catch (IOException ignored) {}
        });
        if (!p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS)) {
            p.destroyForcibly();
            reader.join(500);
            return "The DFU tool timed out after 120 seconds and was stopped.";
        }
        reader.join(500);
        int code = p.exitValue();
        if (code != 0) {
            appendLine("The DFU tool exited with code " + code + ".");
            return "Flashing failed (exit code " + code + "); details are in the log below. Click Flash to try again.";
        }
        appendLine("Firmware written; the PLC is starting.");
        return null;
    }

    /** Asks the PLC over the configured connection to restart into the ROM bootloader. */
    private String rebootIntoDfu() {
        if (isUsb()) {
            if (port.isEmpty()) return "No USB port is set in Communication Settings.";
            if (!MaraTransport.listSerialPorts().contains(port)) {
                appendLine("Port " + port + " is not present.");
                return "The PLC is not connected on " + port + ". Plug in the USB cable (or pick the right port "
                        + "in Communication Settings), then click Flash again.";
            }
        }
        String targetDesc = isUsb() ? port : commMethod;
        appendLine("Sending the bootloader command via " + targetDesc + "...");
        MaraTransport transport = CommunicationDialog.createConfiguredTransport();
        try (MaraProtClient client = new MaraProtClient(transport, CommunicationDialog.getConfiguredStationId())) {
            client.connect();
            client.authenticate(CommunicationDialog.getConfiguredPassword());
            client.enterRomDfu();
            appendLine("The PLC accepted the command and is restarting (connect USB for DFU).");
            return null;
        } catch (Exception ex) {
            appendLine("Bootloader command failed: " + ex.getMessage());
            return "Cannot reach the PLC via " + targetDesc + ": " + ex.getMessage()
                    + ". Check the cable/network and Communication Settings.";
        }
    }

    /** Logs the tool's output line by line and turns its progress bars into the progress bar. */
    private void readToolOutput(String tool, InputStream in) throws IOException {
        StringBuilder seg = new StringBuilder();
        int lastPct = -1;
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            int ch;
            while ((ch = r.read()) != -1) {
                if (ch != '\r' && ch != '\n') {
                    seg.append((char) ch);
                    continue;
                }
                String line = seg.toString();
                seg.setLength(0);
                int pct = Dfu.progressPercent(tool, line);
                if (pct >= 0) {
                    if (pct != lastPct) {
                        lastPct = pct;
                        SwingUtilities.invokeLater(() -> progress.setValue(pct));
                    }
                    if (ch == '\n' && !line.isBlank()) appendLine(line.strip());
                } else if (!line.isBlank()) {
                    appendLine(line.strip());
                }
            }
            if (!seg.isEmpty()) appendLine(seg.toString().strip());
        }
    }

    private void status(String text) {
        appendLine(text);
        SwingUtilities.invokeLater(() -> setStatus(text, null));
    }

    private void appendLine(String line) {
        SwingUtilities.invokeLater(() -> {
            outputArea.append(line + "\n");
            outputArea.setCaretPosition(outputArea.getDocument().getLength());
            if (logSink != null) logSink.accept("[Firmware] " + line);
        });
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    /** Greys the window out and explains that DFU needs a USB connection. */
    private static final class UsbOnlyOverlay extends JComponent {
        UsbOnlyOverlay(String method) {
            setOpaque(false);
            setLayout(new GridBagLayout());
            MouseAdapter swallow = new MouseAdapter() {};
            addMouseListener(swallow);
            addMouseMotionListener(swallow);
            addMouseWheelListener(swallow);

            JPanel card = new JPanel(new BorderLayout(0, 8));
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(0x99, 0x99, 0x99)),
                    BorderFactory.createEmptyBorder(16, 20, 16, 20)));
            JLabel title = new JLabel("Firmware updates work only over USB");
            title.setFont(AppFonts.uiBold().deriveFont(AppFonts.uiBold().getSize2D() * 1.15f));
            JLabel body = new JLabel("<html><div style='width:" + AppFonts.scaled(340) + "px'>"
                    + "The active connection in Communication Settings is <b>" + escape(method) + "</b>. "
                    + "Connect the PLC to this computer with a USB cable, choose USB in Communication Settings, "
                    + "and open this window again.</div></html>");
            card.add(title, BorderLayout.NORTH);
            card.add(body, BorderLayout.CENTER);
            add(card);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(new Color(90, 90, 90, 150));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }
}
