package cz.maramat.ui.dialogs;

import cz.maramat.comm.MaraProtClient;
import cz.maramat.comm.MaraTransport;
import cz.maramat.compiler.BytecodeCompiler;
import cz.maramat.update.FirmwareCheck;
import cz.maramat.compiler.MflwEmitter;
import cz.maramat.compiler.SlotMapFile;
import java.io.IOException;
import cz.maramat.model.Project;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

public class CommunicationDialog extends JDialog {
    public enum Mode {
        SETTINGS_ONLY,
        UPLOAD,
        UPLOAD_AND_WATCH,
        WATCH,
        SYNC_RTC,
        UNIT_CONFIG
    }

    private static volatile String sessionRtcAction = null; // null, "SYNC", or "SKIP"

    private boolean connectionSucceeded = false;
    private MaraProtClient connectedClient;
    private MflwEmitter.EmittedProgram compiledProgram;
    private final Mode mode;
    private final Project project;

    private JTabbedPane methodTabs;
    private JComboBox<String> usbPortBox;
    private JComboBox<String> usbBaudBox;
    private JSpinner usbAddrSpinner;
    private JPasswordField usbPassField;

    private JComboBox<String> rs485PortBox;
    private JComboBox<String> rs485BaudBox;
    private JComboBox<String> rs485ParityBox;
    private JSpinner rs485StationSpinner;
    private JPasswordField rs485PassField;

    private JTextField ethIpField;
    private JTextField ethPortField;
    private JSpinner ethUnitSpinner;
    private JPasswordField ethPassField;
    private JComboBox<String> detectedPlcTargetBox;

    private static final String[] BAUD_RATES = {
            "9600", "19200", "38400", "57600", "115200", "230400", "460800", "921600"
    };
    private static final String[] SERIAL_PORTS = {
            "/dev/ttyACM0", "/dev/ttyUSB0", "/dev/ttyUSB1", "COM1", "COM3", "COM4"
    };
    private static final String[] TARGET_PLATFORMS = {
            "Duino - S"
    };

    public CommunicationDialog(Frame owner, Project project, Mode mode) {
        this(owner, project, mode, false);
    }

    private CommunicationDialog(Frame owner, Project project, Mode mode, boolean headlessAutoRun) {
        super(owner, switch (mode) {
            case UPLOAD -> "Communication - Upload Bytecode to PLC";
            case UPLOAD_AND_WATCH -> "Communication - Upload & Watch Mode";
            case WATCH -> "Communication - Connect Watch Mode";
            case SYNC_RTC -> "Communication - Set PLC RTC / Time";
            case UNIT_CONFIG -> "Communication - Connect to Unit";
            case SETTINGS_ONLY -> "Communication Settings";
        }, true);
        this.project = project;
        this.mode = mode;
        if (!headlessAutoRun) {
            buildUi();
            pack();
            setMinimumSize(new Dimension(450, 320));
            setLocationRelativeTo(owner);
        }
    }

    /**
     * Ensures communication settings have been configured; if not, opens Communication Settings first.
     */
    public static boolean ensureCommConfigured(Frame owner, Project project) {
        if (AppSettings.get().isCommConfigured()) {
            return true;
        }
        CommunicationDialog dlg = new CommunicationDialog(owner, project, Mode.SETTINGS_ONLY);
        dlg.setVisible(true);
        return dlg.isConnectionSucceeded();
    }

    /**
     * Executes a PLC communication action using the persisted Communication Settings,
     * prompting for Communication Settings first if none have been saved yet.
     */
    public static CommunicationDialog runConfigured(Frame owner, Project project, Mode mode) {
        if (!ensureCommConfigured(owner, project)) {
            return new CommunicationDialog(owner, project, mode, true);
        }
        CommunicationDialog runner = new CommunicationDialog(owner, project, mode, true);
        runner.executeConfigured(owner);
        return runner;
    }

    public static MaraTransport createConfiguredTransport() {
        AppSettings s = AppSettings.get();
        String method = s.getDefaultCommMethod();
        if ("Ethernet (TCP)".equals(method)) {
            return new MaraTransport.TcpTransport(s.getLastTcpIp(), s.getLastTcpPort());
        }
        if ("RS485 (Serial)".equals(method)) {
            int baud = 115200;
            try { baud = Integer.parseInt(s.getLastRs485Baud().trim()); } catch (NumberFormatException ignored) {}
            return new MaraTransport.SerialCdcTransport(s.getLastRs485Port(), baud);
        }
        int baud = 115200;
        try { baud = Integer.parseInt(s.getDefaultBaudRate().trim()); } catch (NumberFormatException ignored) {}
        return new MaraTransport.SerialCdcTransport(s.getDefaultSerialPort(), baud);
    }

    public static int getConfiguredStationId() {
        AppSettings s = AppSettings.get();
        String method = s.getDefaultCommMethod();
        if ("RS485 (Serial)".equals(method)) return s.getLastRs485StationId();
        if ("Ethernet (TCP)".equals(method)) return s.getLastTcpUnitId();
        return 0;
    }

    public static String getConfiguredProfileKey() {
        String method = AppSettings.get().getDefaultCommMethod();
        if ("RS485 (Serial)".equals(method)) return "rs485";
        if ("Ethernet (TCP)".equals(method)) return "tcp";
        return "usb";
    }

    public static String getConfiguredPassword() {
        return AppSettings.get().loadCommPassword(getConfiguredProfileKey(), "admin");
    }

    public static void setConfiguredPassword(String password) {
        AppSettings.get().saveCommPassword(getConfiguredProfileKey(), password == null ? "" : password);
    }

    private void executeConfigured(java.awt.Component parentForDialogs) {
        MaraTransport transport = createConfiguredTransport();
        int stationId = getConfiguredStationId();
        String password = getConfiguredPassword();
        MaraProtClient client = new MaraProtClient(transport, stationId);

        if (mode == Mode.UPLOAD || mode == Mode.UPLOAD_AND_WATCH) {
            executeUploadWithProgress(client, password);
            return;
        }

        java.awt.Window effectiveOwner = cz.maramat.ui.AppFonts.resolveWindowOwner(
                parentForDialogs != null ? parentForDialogs : (this.isShowing() ? this : getOwner()));
        JDialog waitDlg = new JDialog(effectiveOwner, "Connecting to PLC", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JPanel wp = new JPanel(new BorderLayout(8, 8));
        wp.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        wp.add(new JLabel("Connecting to PLC..."), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        bar.setPreferredSize(new Dimension(280, 18));
        wp.add(bar, BorderLayout.CENTER);
        waitDlg.setContentPane(wp);
        waitDlg.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        waitDlg.pack();
        waitDlg.setLocationRelativeTo(effectiveOwner);

        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                client.connect();
                var info = client.getInfo();
                client.authenticate(password);
                if (mode == Mode.SYNC_RTC) {
                    long epochSec = java.time.Instant.now().getEpochSecond();
                    client.setRtcUnixSec(epochSec);
                    client.close();
                } else if (mode == Mode.UNIT_CONFIG) {
                    checkAndPromptRtcDrift(client, waitDlg);
                    FirmwareCheck.checkOnConnect(info, waitDlg);
                    client.readUnitConfig(project.getUnitConfig());
                    if (info.supportsUnitConfigExt()) {
                        client.readUnitConfigExt(project.getUnitConfig().getExt());
                    }
                    try { client.readModbusMap(project.getUnitConfig()); } catch (Exception ignored) {}
                    readMqttQuietly(client);
                    connectedClient = client;
                } else {
                    checkAndPromptRtcDrift(client, waitDlg);
                    FirmwareCheck.checkOnConnect(info, waitDlg);
                    MflwEmitter.EmittedProgram prog = BytecodeCompiler.compileProgram(project);
                    byte[] img = prog.image();
                    int expectedCrc = img.length >= 16
                            ? java.nio.ByteBuffer.wrap(img).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(12)
                            : 0;
                    if (info.activeProgCrc32() != expectedCrc) {
                        int[] ans = {JOptionPane.YES_OPTION};
                        SwingUtilities.invokeAndWait(() -> ans[0] = JOptionPane.showConfirmDialog(
                                waitDlg,
                                "The PLC is running a different program than the open project.\n"
                                        + "Watch values and writes may target the wrong variables.\n\nContinue anyway?",
                                "Program Mismatch",
                                JOptionPane.YES_NO_OPTION,
                                JOptionPane.WARNING_MESSAGE));
                        if (ans[0] != JOptionPane.YES_OPTION) {
                            client.close();
                            return false;
                        }
                    }
                    compiledProgram = prog;
                    connectedClient = client;
                }
                return true;
            }

            @Override
            protected void done() {
                waitDlg.dispose();
                try {
                    connectionSucceeded = Boolean.TRUE.equals(get());
                } catch (Exception ex) {
                    try { client.close(); } catch (Exception ignored) {}
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (cause instanceof FirmwareCheck.UpdateRequested req) {
                        FirmwareCheck.openFlasher(parentForDialogs instanceof Frame f ? f : null, req);
                        return;
                    }
                    int choice = JOptionPane.showConfirmDialog(
                            parentForDialogs,
                            "MaraProt communication failed:\n" + cause.getMessage() + "\n\nOpen Communication Settings?",
                            "Communication Error",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.ERROR_MESSAGE
                    );
                    if (choice == JOptionPane.YES_OPTION) {
                        Frame owner = (parentForDialogs instanceof Frame f) ? f : null;
                        CommunicationDialog cfg = new CommunicationDialog(owner, project, Mode.SETTINGS_ONLY);
                        cfg.setVisible(true);
                        if (cfg.isConnectionSucceeded()) {
                            executeConfigured(parentForDialogs);
                        }
                    }
                }
            }
        };
        worker.execute();
        waitDlg.setVisible(true);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        java.util.List<String> detectedPorts = MaraTransport.listSerialPorts();
        methodTabs = new JTabbedPane();
        methodTabs.addTab("USB (CDC)", buildUsbPanel(detectedPorts));
        methodTabs.addTab("RS485 (Serial)", buildRs485Panel(detectedPorts));
        methodTabs.addTab("Ethernet (TCP)", buildEthernetPanel());

        String defMethod = AppSettings.get().getDefaultCommMethod();
        if ("RS485 (Serial)".equals(defMethod)) {
            methodTabs.setSelectedIndex(1);
        } else if ("Ethernet (TCP)".equals(defMethod)) {
            methodTabs.setSelectedIndex(2);
        } else {
            methodTabs.setSelectedIndex(0);
        }

        root.add(methodTabs, BorderLayout.CENTER);

        JPanel targetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        targetRow.setBorder(BorderFactory.createTitledBorder("Target PLC Verification"));
        targetRow.add(new JLabel("Detected PLC Model:"));
        detectedPlcTargetBox = new JComboBox<>(TARGET_PLATFORMS);
        detectedPlcTargetBox.setSelectedItem(project.getTargetPlatform());
        targetRow.add(detectedPlcTargetBox);

        JPanel southContainer = new JPanel(new BorderLayout(0, 6));
        southContainer.add(targetRow, BorderLayout.NORTH);

        JPanel btnBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 2));
        String okLabel = switch (mode) {
            case UPLOAD -> "Upload";
            case UPLOAD_AND_WATCH -> "Upload & Watch";
            case WATCH -> "Connect & Watch";
            case SYNC_RTC -> "Set RTC Time";
            case UNIT_CONFIG -> "Connect & Read";
            case SETTINGS_ONLY -> "OK";
        };
        JButton okBtn = new JButton(okLabel, VectorIcons.greenCheckIcon());
        okBtn.setPreferredSize(new Dimension(150, 28));
        okBtn.addActionListener(e -> onExecute());

        JButton cancelBtn = new JButton("Cancel", VectorIcons.redCrossIcon());
        cancelBtn.setPreferredSize(new Dimension(105, 28));
        cancelBtn.addActionListener(e -> dispose());

        btnBar.add(okBtn);
        btnBar.add(cancelBtn);
        southContainer.add(btnBar, BorderLayout.SOUTH);

        root.add(southContainer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(okBtn);
        getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F1, 0), "helpF1");
        getRootPane().getActionMap().put("helpF1", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                int idx = methodTabs.getSelectedIndex();
                String pageId = (idx == 1) ? "getting-started/rs485-and-modbus" : "getting-started/upload";
                cz.maramat.ui.help.HelpWindow.open(null, pageId);
            }
        });
        setContentPane(root);
    }

    private JPanel buildUsbPanel(java.util.List<String> detectedPorts) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gbc = createGbc();

        usbPortBox = createSerialPortComboBox(detectedPorts, AppSettings.get().getDefaultSerialPort());
        usbBaudBox = new JComboBox<>(BAUD_RATES);
        usbBaudBox.setSelectedItem(AppSettings.get().getDefaultBaudRate());
        usbAddrSpinner = new JSpinner(new SpinnerNumberModel(AppSettings.get().getLastUsbStationId(), 0, 254, 1));
        usbPassField = new JPasswordField(AppSettings.get().loadCommPassword("usb", "admin"), 14);

        addRow(p, gbc, 0, "USB Port:", usbPortBox);
        addRow(p, gbc, 1, "Baud Rate:", usbBaudBox);
        addRow(p, gbc, 2, "PLC Address:", usbAddrSpinner);
        addRow(p, gbc, 3, "PLC Password:", usbPassField);
        return p;
    }

    private JPanel buildRs485Panel(java.util.List<String> detectedPorts) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gbc = createGbc();

        rs485PortBox = createSerialPortComboBox(detectedPorts, AppSettings.get().getLastRs485Port());
        rs485BaudBox = new JComboBox<>(BAUD_RATES);
        rs485BaudBox.setSelectedItem(AppSettings.get().getLastRs485Baud());
        rs485ParityBox = new JComboBox<>(new String[]{"None (8N1)", "Even (8E1)", "Odd (8O1)"});
        rs485ParityBox.setSelectedItem(AppSettings.get().getLastRs485Parity());
        rs485StationSpinner = new JSpinner(new SpinnerNumberModel(AppSettings.get().getLastRs485StationId(), 1, 247, 1));
        rs485PassField = new JPasswordField(AppSettings.get().loadCommPassword("rs485", "admin"), 14);

        addRow(p, gbc, 0, "RS485 Port:", rs485PortBox);
        addRow(p, gbc, 1, "Baud Rate:", rs485BaudBox);
        addRow(p, gbc, 2, "Framing / Parity:", rs485ParityBox);
        addRow(p, gbc, 3, "Station Address:", rs485StationSpinner);
        addRow(p, gbc, 4, "PLC Password:", rs485PassField);
        return p;
    }

    private JComboBox<String> createSerialPortComboBox(java.util.List<String> detectedPorts, String savedPort) {
        String[] portItems = detectedPorts.isEmpty() ? SERIAL_PORTS : detectedPorts.toArray(new String[0]);
        JComboBox<String> box = new JComboBox<>(portItems);
        box.setEditable(true);
        if (savedPort != null && !savedPort.isBlank()) {
            box.setSelectedItem(savedPort);
        } else if (!detectedPorts.isEmpty()) {
            box.setSelectedIndex(0);
        }
        return box;
    }

    private JPanel buildEthernetPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gbc = createGbc();

        ethIpField = new JTextField(AppSettings.get().getLastTcpIp(), 15);
        ethPortField = PlcConfigDialog.createDigitsOnlyField(String.valueOf(AppSettings.get().getLastTcpPort()), 8);
        ethUnitSpinner = new JSpinner(new SpinnerNumberModel(AppSettings.get().getLastTcpUnitId(), 0, 254, 1));
        ethPassField = new JPasswordField(AppSettings.get().loadCommPassword("tcp", "admin"), 14);

        addRow(p, gbc, 0, "PLC IP Address:", ethIpField);
        addRow(p, gbc, 1, "TCP Port:", ethPortField);
        addRow(p, gbc, 2, "Unit / Station ID:", ethUnitSpinner);
        addRow(p, gbc, 3, "PLC Password:", ethPassField);
        return p;
    }

    private GridBagConstraints createGbc() {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        return gbc;
    }

    private void addRow(JPanel p, GridBagConstraints gbc, int row, String label, java.awt.Component comp) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        p.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        p.add(comp, gbc);
    }

    private void onExecute() {
        String detected = (String) detectedPlcTargetBox.getSelectedItem();
        if (detected != null && !detected.equals(project.getTargetPlatform())) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "Warning: Project target platform (" + project.getTargetPlatform()
                            + ") does not match connected PLC hardware (" + detected + ").\n"
                            + "Proceed anyway?",
                    "Target Platform Mismatch Warning",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }
        saveInputsToSettings();
        if (mode == Mode.SETTINGS_ONLY) {
            connectionSucceeded = true;
            dispose();
            return;
        }

        MaraTransport transport = createSelectedTransport();
        int stationId = getSelectedStationId();
        String password = getSelectedPassword();
        MaraProtClient client = new MaraProtClient(transport, stationId);

        if (mode == Mode.UPLOAD || mode == Mode.UPLOAD_AND_WATCH) {
            executeUploadWithProgress(client, password);
            return;
        }

        try {
            client.connect();
            var info = client.getInfo();
            client.authenticate(password);
            if (mode == Mode.SYNC_RTC) {
                long epochSec = java.time.Instant.now().getEpochSecond();
                client.setRtcUnixSec(epochSec);
                client.close();
            } else if (mode == Mode.UNIT_CONFIG) {
                checkAndPromptRtcDrift(client, this);
                FirmwareCheck.checkOnConnect(info, this);
                client.readUnitConfig(project.getUnitConfig());
                if (info.supportsUnitConfigExt()) {
                    client.readUnitConfigExt(project.getUnitConfig().getExt());
                }
                try { client.readModbusMap(project.getUnitConfig()); } catch (Exception ignored) {}
                readMqttQuietly(client);
                this.connectedClient = client;
            } else {
                checkAndPromptRtcDrift(client, this);
                FirmwareCheck.checkOnConnect(info, this);
                this.compiledProgram = BytecodeCompiler.compileProgram(project);
                this.connectedClient = client;
            }
            connectionSucceeded = true;
            dispose();
        } catch (FirmwareCheck.UpdateRequested req) {
            try { client.close(); } catch (Exception ignored) {}
            dispose();
            FirmwareCheck.openFlasher(getOwner() instanceof Frame f ? f : null, req);
        } catch (Exception ex) {
            try { client.close(); } catch (Exception ignored) {}
            JOptionPane.showMessageDialog(
                    this,
                    "MaraProt communication failed:\n" + ex.getMessage(),
                    "Communication Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    /** Reads MQTT settings + map; older firmware answers ERR_OPCODE and leaves lastStatus null. */
    private void readMqttQuietly(MaraProtClient client) {
        var mqtt = project.getUnitConfig().getMqtt();
        mqtt.setLastStatus(null);
        try {
            client.readMqttConfig(project.getUnitConfig());
            client.readMqttMap(project.getUnitConfig());
        } catch (Exception ignored) {
            // unit without MQTT support: keep the project's settings
        }
    }

    private void checkAndPromptRtcDrift(MaraProtClient client, java.awt.Component parentComp) {
        try {
            long plcSec = client.getRtcUnixSec();
            long pcSec = java.time.Instant.now().getEpochSecond();
            long diff = pcSec - plcSec;
            long absDiff = Math.abs(diff);
            if (absDiff <= 30L) {
                return;
            }
            if ("SYNC".equals(sessionRtcAction)) {
                client.setRtcUnixSec(java.time.Instant.now().getEpochSecond());
                return;
            }
            if ("SKIP".equals(sessionRtcAction)) {
                return;
            }
            String defAction = AppSettings.get().getRtcDefaultAction();
            if ("Always sync".equals(defAction)) {
                client.setRtcUnixSec(java.time.Instant.now().getEpochSecond());
                return;
            }
            if ("Never sync".equals(defAction)) {
                return;
            }

            String formatted = formatDurationSeconds(absDiff);
            String direction = (diff > 0L) ? "behind PC clock" : "ahead of PC clock";
            final boolean[] shouldSync = {false};
            Runnable prompt = () -> {
                javax.swing.JCheckBox rememberChk = new javax.swing.JCheckBox("Remember for this session");
                JPanel msgPanel = new JPanel(new BorderLayout(0, 8));
                msgPanel.add(new JLabel("<html>PLC RTC differs from PC clock by <b>" + formatted + "</b> (" + direction + ").<br>"
                        + "Do you want to synchronize the PLC clock to this PC?</html>"), BorderLayout.CENTER);
                msgPanel.add(rememberChk, BorderLayout.SOUTH);

                Object[] options = {"Sync PLC Clock", "Don't Sync"};
                JOptionPane pane = new JOptionPane(
                        msgPanel,
                        JOptionPane.WARNING_MESSAGE,
                        JOptionPane.YES_NO_OPTION,
                        null,
                        options,
                        options[0]
                );
                java.awt.Window ownerWin = cz.maramat.ui.AppFonts.resolveWindowOwner(
                        (parentComp instanceof java.awt.Window w && w.isShowing()) ? w : (this.isShowing() ? this : getOwner())
                );
                JDialog driftDlg = pane.createDialog(ownerWin, "PLC Clock Drift Detected");
                driftDlg.setAlwaysOnTop(true);
                driftDlg.setModal(true);
                cz.maramat.ui.AppFonts.showDialogInFront(driftDlg);
                Object val = pane.getValue();
                shouldSync[0] = options[0].equals(val);
                if (rememberChk.isSelected()) {
                    sessionRtcAction = shouldSync[0] ? "SYNC" : "SKIP";
                }
            };
            if (SwingUtilities.isEventDispatchThread()) {
                prompt.run();
            } else {
                SwingUtilities.invokeAndWait(prompt);
            }
            if (shouldSync[0]) {
                client.setRtcUnixSec(java.time.Instant.now().getEpochSecond());
            }
        } catch (Exception ignored) {
        }
    }

    private static String formatDurationSeconds(long totalSec) {
        long days = totalSec / 86400L;
        long rem = totalSec % 86400L;
        long hrs = rem / 3600L;
        rem %= 3600L;
        long mins = rem / 60L;
        long secs = rem % 60L;
        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hrs > 0 || days > 0) sb.append(hrs).append("h ");
        if (mins > 0 || hrs > 0 || days > 0) sb.append(mins).append("m ");
        sb.append(secs).append("s");
        return sb.toString();
    }

    private void executeUploadWithProgress(MaraProtClient client, String password) {
        java.util.List<cz.maramat.compiler.Problem> errors = cz.maramat.compiler.ProjectChecker.check(project).stream()
                .filter(p -> p.severity() == cz.maramat.compiler.Problem.Severity.ERROR)
                .toList();
        if (!errors.isEmpty()) {
            StringBuilder msg = new StringBuilder("Cannot upload because the project has errors:\n\n");
            int shown = Math.min(5, errors.size());
            for (int i = 0; i < shown; i++) {
                msg.append("• ").append(errors.get(i).message()).append('\n');
            }
            if (errors.size() > shown) {
                msg.append("...and ").append(errors.size() - shown).append(" more (see Problems panel).");
            }
            JOptionPane.showMessageDialog(
                    this.isShowing() ? this : getOwner(),
                    msg.toString(),
                    "Upload Blocked",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        this.compiledProgram = BytecodeCompiler.compileProgram(project);
        byte[] image = compiledProgram.image();

        java.awt.Window effectiveOwner = cz.maramat.ui.AppFonts.resolveWindowOwner(this.isShowing() ? this : getOwner());
        JDialog progressDlg = new JDialog(effectiveOwner, "Uploading Program to PLC", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        JLabel statusLbl = new JLabel("Connecting to PLC...");
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setStringPainted(true);
        bar.setPreferredSize(new Dimension(340, 22));
        JLabel bytesLbl = new JLabel("0 / " + image.length + " bytes");
        p.add(statusLbl, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(bytesLbl, BorderLayout.SOUTH);
        progressDlg.setContentPane(p);
        progressDlg.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progressDlg.pack();
        progressDlg.setLocationRelativeTo(effectiveOwner);

        SwingWorker<Void, int[]> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                client.connect();
                var info = client.getInfo();
                client.authenticate(password);
                SwingUtilities.invokeLater(() -> statusLbl.setText("Uploading bytecode (" + image.length + " B)..."));
                checkAndPromptRtcDrift(client, progressDlg);
                FirmwareCheck.checkOnConnect(info, progressDlg);
                client.uploadImage(image, true, pct -> {
                    int sent = (int) ((pct / 100.0) * image.length);
                    publish(new int[]{pct, sent});
                });
                try {
                    // Maraview's Web HMI export maps tags to VM slots through this file.
                    SlotMapFile.write(project.getProjectFile(), compiledProgram);
                } catch (IOException ex) {
                    System.err.println("Could not write slot map: " + ex.getMessage());
                }
                StringBuilder mapWarnings = new StringBuilder();
                try {
                    client.writeModbusMap(project.getUnitConfig(), project);
                } catch (Exception ex) {
                    mapWarnings.append("Modbus map: ").append(ex.getMessage()).append('\n');
                }
                if (!project.getUnitConfig().getMqtt().getPublishMap().isEmpty()
                        || project.getUnitConfig().getMqtt().getLastStatus() != null) {
                    // Block-pin targets map to VM slots that move with each compile.
                    try {
                        client.writeMqttMap(project.getUnitConfig(), project);
                    } catch (Exception ex) {
                        mapWarnings.append("MQTT map: ").append(ex.getMessage()).append('\n');
                    }
                }
                if (mode == Mode.UPLOAD) {
                    client.close();
                }
                if (!mapWarnings.isEmpty()) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                            effectiveOwner,
                            "Program uploaded, but updating I/O maps failed:\n" + mapWarnings,
                            "Map Update Warning",
                            JOptionPane.WARNING_MESSAGE));
                }
                return null;
            }

            @Override
            protected void process(java.util.List<int[]> chunks) {
                int[] latest = chunks.get(chunks.size() - 1);
                bar.setValue(latest[0]);
                bytesLbl.setText(latest[1] + " / " + image.length + " bytes (" + latest[0] + "%)");
                if (latest[0] >= 100) {
                    statusLbl.setText("Verifying CRC & starting VM...");
                }
            }

            @Override
            protected void done() {
                progressDlg.dispose();
                try {
                    get();
                    if (mode == Mode.UPLOAD_AND_WATCH) {
                        connectedClient = client;
                    }
                    connectionSucceeded = true;
                    dispose();
                } catch (Exception ex) {
                    try { client.close(); } catch (Exception ignored) {}
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (cause instanceof FirmwareCheck.UpdateRequested req) {
                        dispose();
                        FirmwareCheck.openFlasher(effectiveOwner instanceof Frame f ? f : null, req);
                        return;
                    }
                    JOptionPane.showMessageDialog(
                            effectiveOwner,
                            "MaraProt upload failed:\n" + cause.getMessage(),
                            "Upload Error",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
        cz.maramat.ui.AppFonts.showDialogInFront(progressDlg);
    }

    private void saveInputsToSettings() {
        AppSettings s = AppSettings.get();
        s.setCommConfigured(true);
        s.setDefaultCommMethod(methodTabs.getTitleAt(methodTabs.getSelectedIndex()));
        s.setDefaultSerialPort(String.valueOf(usbPortBox.getSelectedItem()).trim());
        s.setDefaultBaudRate(String.valueOf(usbBaudBox.getSelectedItem()).trim());
        s.setLastUsbStationId(((Number) usbAddrSpinner.getValue()).intValue());
        s.saveCommPassword("usb", new String(usbPassField.getPassword()));

        s.setLastRs485Port(String.valueOf(rs485PortBox.getSelectedItem()).trim());
        s.setLastRs485Baud(String.valueOf(rs485BaudBox.getSelectedItem()).trim());
        s.setLastRs485Parity(String.valueOf(rs485ParityBox.getSelectedItem()).trim());
        s.setLastRs485StationId(((Number) rs485StationSpinner.getValue()).intValue());
        s.saveCommPassword("rs485", new String(rs485PassField.getPassword()));

        s.setLastTcpIp(ethIpField.getText().trim());
        s.setLastTcpPort(parseTcpPort());
        s.setLastTcpUnitId(((Number) ethUnitSpinner.getValue()).intValue());
        s.saveCommPassword("tcp", new String(ethPassField.getPassword()));
        s.save();
    }

    private int parseTcpPort() {
        try {
            int p = Integer.parseInt(ethPortField.getText().trim());
            return (p >= 1 && p <= 65535) ? p : 5020;
        } catch (NumberFormatException e) {
            return 5020;
        }
    }

    private String getSelectedPassword() {
        int tab = methodTabs.getSelectedIndex();
        if (tab == 1) return new String(rs485PassField.getPassword());
        if (tab == 2) return new String(ethPassField.getPassword());
        return new String(usbPassField.getPassword());
    }

    private MaraTransport createSelectedTransport() {
        int tab = methodTabs.getSelectedIndex();
        if (tab == 2) {
            String host = ethIpField.getText().trim();
            int port = parseTcpPort();
            return new MaraTransport.TcpTransport(host, port);
        }
        if (tab == 1) {
            String port = String.valueOf(rs485PortBox.getSelectedItem()).trim();
            int baud = Integer.parseInt(String.valueOf(rs485BaudBox.getSelectedItem()).trim());
            return new MaraTransport.SerialCdcTransport(port, baud);
        }
        String port = String.valueOf(usbPortBox.getSelectedItem()).trim();
        int baud = Integer.parseInt(String.valueOf(usbBaudBox.getSelectedItem()).trim());
        return new MaraTransport.SerialCdcTransport(port, baud);
    }

    private int getSelectedStationId() {
        int tab = methodTabs.getSelectedIndex();
        if (tab == 1) return ((Number) rs485StationSpinner.getValue()).intValue();
        if (tab == 2) return ((Number) ethUnitSpinner.getValue()).intValue();
        return 0; // Point-to-point default for USB CDC
    }

    public boolean isConnectionSucceeded() {
        return connectionSucceeded;
    }

    public MaraProtClient getConnectedClient() {
        return connectedClient;
    }

    public MflwEmitter.EmittedProgram getCompiledProgram() {
        return compiledProgram;
    }
}
