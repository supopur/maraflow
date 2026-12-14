package cz.maramat.ui.dialogs;

import cz.maramat.comm.MaraProtClient;
import cz.maramat.model.EStopConfig;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.MqttConfig;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.UnitConfig;
import cz.maramat.model.UnitConfigExt;
import cz.maramat.ui.AppFonts;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class PlcConfigDialog extends JDialog {
    private final Project project;
    private final Consumer<Page> onOpenPageCallback;
    private final MaraProtClient connectedClient;
    private final MaraProtClient.PlcInfo unitInfo;
    private final boolean supportsUnitConfigExt;

    // Unit Config fields
    private JComboBox<String> platformCombo;
    private JTextField unitNameField;
    private JTextField stationIdField;
    private JComboBox<UnitConfig.IpMode> ipModeCombo;
    private JTextField staticIpField;
    private JTextField subnetMaskField;
    private JTextField gatewayField;
    private JTextField dnsServerField;
    private JTextField tcpPortField;
    private JComboBox<UtcOffsetItem> utcOffsetCombo;
    private JComboBox<UnitConfigExt.DstRule> dstRuleCombo;
    private JComboBox<String> runOutCombo;
    private JComboBox<String> faultOutCombo;
    private JComboBox<String> estopOutCombo;
    private JComboBox<UnitConfig.BootMode> bootModeCombo;
    private JCheckBox safeOutputsCheck;
    private JCheckBox watchdogCheck;
    private JCheckBox ntpEnabledCheck;
    private JTextField ntpServerField;
    private JComboBox<UnitConfig.Rs485Mode> rs485ModeCombo;
    private JComboBox<Integer> rs485BaudCombo;
    private JPasswordField accessPassField;
    private JCheckBox accessClearPassCheck;
    private JPasswordField operatorPinField;
    private JCheckBox operatorClearPinCheck;
    private int initialUtcOffsetMin;
    private UnitConfigExt.DstRule initialDstRule;
    private String initialDnsServer;
    private JTable rulesTable;
    private JTable modbusTable;
    private JTable mqttTable;

    private record UtcOffsetItem(int minutes) {
        @Override
        public String toString() {
            return UnitConfigExt.formatUtcOffset(minutes);
        }
    }

    // E-Stop fields
    private JCheckBox eStopEnabledCheck;
    private JComboBox<EStopConfig.Mode> eStopModeCombo;
    private JCheckBox manualResetCheck;
    private JTextField eStopPageField;
    private final List<EStopConfig.InputRule> workingRules = new ArrayList<>();
    private EStopRulesTableModel rulesTableModel;
    private final List<UnitConfig.ModbusSlaveEntry> workingModbusMap = new ArrayList<>();
    private ModbusMapTableModel modbusMapTableModel;

    // MQTT publisher fields
    private JCheckBox mqttEnabledCheck;
    private JTextField mqttHostField;
    private JTextField mqttPortField;
    private JTextField mqttClientIdField;
    private JTextField mqttUserField;
    private JPasswordField mqttPassField;
    private JCheckBox mqttClearPassCheck;
    private JTextField mqttBaseTopicField;
    private JComboBox<MqttConfig.Trigger> mqttTriggerCombo;
    private JTextField mqttIntervalField;
    private JTextField mqttMinGapField;
    private JTextField mqttKeepAliveField;
    private final List<MqttConfig.PublishEntry> workingMqttMap = new ArrayList<>();
    private MqttMapTableModel mqttMapTableModel;

    private static final String[] TARGET_PLATFORMS = {"Duino - S"};

    private static final String[] DI_CHANNELS = cz.maramat.model.TargetPinMap.diChannels();

    private static final String[] DO_CHANNELS = cz.maramat.model.TargetPinMap.doChannelsWithNone();

    private static final String[] POLARITY_OPTIONS = {
            "Active Low",
            "Active High"
    };

    public PlcConfigDialog(Frame owner, Project project) {
        this(owner, project, null, null);
    }

    public PlcConfigDialog(Frame owner, Project project, Consumer<Page> onOpenPageCallback) {
        this(owner, project, onOpenPageCallback, null);
    }

    public PlcConfigDialog(Frame owner, Project project, Consumer<Page> onOpenPageCallback, MaraProtClient connectedClient) {
        super(owner, connectedClient != null ? "Unit Config (Connected)" : "Unit Config", true);
        this.project = project;
        this.onOpenPageCallback = onOpenPageCallback;
        this.connectedClient = connectedClient;
        MaraProtClient.PlcInfo info = (connectedClient != null) ? connectedClient.getCachedInfo() : null;
        if (connectedClient != null && info == null) {
            try {
                info = connectedClient.getInfo();
                if (info.supportsUnitConfigExt()) {
                    connectedClient.readUnitConfigExt(project.getUnitConfig().getExt());
                }
            } catch (Exception ignored) {
            }
        }
        this.unitInfo = info;
        this.supportsUnitConfigExt = (connectedClient == null) || (info != null && info.supportsUnitConfigExt());
        for (EStopConfig.InputRule r : project.getEStopConfig().getInputRules()) {
            workingRules.add(r.copy());
        }
        for (UnitConfig.ModbusSlaveEntry e : project.getUnitConfig().getModbusSlaveMap()) {
            workingModbusMap.add(e.copy());
        }
        for (MqttConfig.PublishEntry e : project.getUnitConfig().getMqtt().getPublishMap()) {
            workingMqttMap.add(e.copy());
        }
        buildUi();
        pack();
        setMinimumSize(new Dimension(AppFonts.scaled(640), AppFonts.scaled(480)));
        setLocationRelativeTo(owner);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(new EmptyBorder(10, 10, 10, 10));

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(AppFonts.uiBold());
        JScrollPane unitScroll = new JScrollPane(buildUnitConfigTab());
        unitScroll.setBorder(null);
        unitScroll.getVerticalScrollBar().setUnitIncrement(16);
        tabs.addTab("Unit Config", unitScroll);
        tabs.addTab("Modbus Slave Map", buildModbusMapTab());
        tabs.addTab("MQTT Publisher", buildMqttTab());
        if (onOpenPageCallback != null) {
            tabs.addTab("E-Stop", buildEStopTab());
        }
        if (connectedClient != null) {
            tabs.addTab("Diagnostics & Actions", buildDiagnosticsTab());
        }
        root.add(tabs, BorderLayout.CENTER);

        JPanel btnBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 2));
        JButton okBtn = new JButton(connectedClient != null ? "Write to Unit" : "OK", VectorIcons.greenCheckIcon());
        okBtn.setPreferredSize(new Dimension(AppFonts.scaled(125), AppFonts.scaled(28)));
        okBtn.addActionListener(e -> applyAndClose());

        JButton cancelBtn = new JButton("Cancel", VectorIcons.redCrossIcon());
        cancelBtn.setPreferredSize(new Dimension(AppFonts.scaled(100), AppFonts.scaled(28)));
        cancelBtn.addActionListener(e -> {
            closeClientQuietly();
            dispose();
        });

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                closeClientQuietly();
            }
        });

        btnBar.add(okBtn);
        btnBar.add(cancelBtn);
        root.add(btnBar, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(okBtn);
        getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F1, 0), "helpF1");
        getRootPane().getActionMap().put("helpF1", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                int idx = tabs.getSelectedIndex();
                String title = idx >= 0 ? tabs.getTitleAt(idx) : "";
                String pageId = switch (title) {
                    case "Modbus Slave Map" -> "getting-started/rs485-and-modbus#modbus-slave-map";
                    case "MQTT Publisher" -> "getting-started/mqtt";
                    default -> "getting-started/unit-config";
                };
                cz.maramat.ui.help.HelpWindow.open(null, pageId);
            }
        });
        setContentPane(root);
    }

    private JPanel buildUnitConfigTab() {
        UnitConfig ucfg = project.getUnitConfig();
        UnitConfigExt ext = ucfg.getExt();
        this.initialUtcOffsetMin = ext.getUtcOffsetMin();
        this.initialDstRule = ext.getDstRule();
        this.initialDnsServer = ext.getDnsServer();

        JPanel container = new JPanel(new GridBagLayout());
        container.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints rootGc = new GridBagConstraints();
        rootGc.gridx = 0;
        rootGc.weightx = 1.0;
        rootGc.fill = GridBagConstraints.HORIZONTAL;
        rootGc.insets = new Insets(4, 2, 4, 2);

        // 1. Identity & Hardware
        JPanel idPanel = new JPanel(new GridBagLayout());
        idPanel.setBorder(BorderFactory.createTitledBorder("Hardware & Identity"));
        GridBagConstraints g1 = createGbc();
        platformCombo = new JComboBox<>(TARGET_PLATFORMS);
        platformCombo.setSelectedItem(project.getTargetPlatform());
        unitNameField = createByteLimitedField(ucfg.getUnitName(), 16, 15);
        stationIdField = createDigitsOnlyField(String.valueOf(ucfg.getStationId()), 6);
        addRow(idPanel, g1, 0, "PLC Model:", platformCombo);
        addRow(idPanel, g1, 1, "Unit Name:", unitNameField);
        addRow(idPanel, g1, 2, "Station ID:", stationIdField);
        rootGc.gridy = 0;
        container.add(idPanel, rootGc);

        // 2. Network / IP Config
        JPanel netPanel = new JPanel(new GridBagLayout());
        netPanel.setBorder(BorderFactory.createTitledBorder("Network / IP Configuration"));
        GridBagConstraints g2 = createGbc();
        ipModeCombo = new JComboBox<>(UnitConfig.IpMode.values());
        ipModeCombo.setSelectedItem(ucfg.getIpMode());
        staticIpField = new JTextField(ucfg.getStaticIp(), 16);
        subnetMaskField = new JTextField(ucfg.getSubnetMask(), 16);
        gatewayField = new JTextField(ucfg.getGateway(), 16);
        dnsServerField = new JTextField(ext.getDnsServer(), 16);
        dnsServerField.putClientProperty("JTextField.placeholderText", "Automatic (0.0.0.0)");
        dnsServerField.setToolTipText("Leave empty for automatic DNS (DHCP or gateway / 1.1.1.1), or enter an IPv4 address.");
        tcpPortField = createDigitsOnlyField(String.valueOf(ucfg.getTcpPort()), 8);
        Runnable syncIpEnabled = () -> {
            boolean isStatic = ipModeCombo.getSelectedItem() == UnitConfig.IpMode.STATIC;
            staticIpField.setEnabled(isStatic);
            subnetMaskField.setEnabled(isStatic);
            gatewayField.setEnabled(isStatic);
        };
        ipModeCombo.addActionListener(e -> syncIpEnabled.run());
        syncIpEnabled.run();
        addRow(netPanel, g2, 0, "IP Mode:", ipModeCombo);
        addRow(netPanel, g2, 1, "Static IPv4:", staticIpField);
        addRow(netPanel, g2, 2, "Subnet Mask:", subnetMaskField);
        addRow(netPanel, g2, 3, "Gateway:", gatewayField);
        int netRow = 4;
        if (supportsUnitConfigExt) {
            addRow(netPanel, g2, netRow++, "DNS Server:", dnsServerField);
        }
        addRow(netPanel, g2, netRow++, "MaraProt TCP Port:", tcpPortField);
        ntpEnabledCheck = new JCheckBox("Enable NTP Clock Sync", ucfg.isNtpEnabled());
        ntpServerField = createByteLimitedField(ucfg.getNtpServer(), 18, 31);
        ntpServerField.setEnabled(ucfg.isNtpEnabled());
        ntpEnabledCheck.addActionListener(e -> ntpServerField.setEnabled(ntpEnabledCheck.isSelected()));
        g2.gridx = 0;
        g2.gridy = netRow++;
        g2.gridwidth = 2;
        netPanel.add(ntpEnabledCheck, g2);
        g2.gridwidth = 1;
        addRow(netPanel, g2, netRow++, "NTP Server:", ntpServerField);

        utcOffsetCombo = new JComboBox<>();
        UtcOffsetItem selectedTz = null;
        for (int m = UnitConfigExt.MIN_UTC_OFFSET_MIN; m <= UnitConfigExt.MAX_UTC_OFFSET_MIN; m += 15) {
            UtcOffsetItem item = new UtcOffsetItem(m);
            utcOffsetCombo.addItem(item);
            if (m == ext.getUtcOffsetMin()) {
                selectedTz = item;
            }
        }
        if (selectedTz == null) {
            selectedTz = new UtcOffsetItem(ext.getUtcOffsetMin());
            utcOffsetCombo.addItem(selectedTz);
        }
        utcOffsetCombo.setSelectedItem(selectedTz);
        utcOffsetCombo.setToolTipText("Standard time UTC offset used by the WeeklySchedule block (hardware RTC stays UTC).");

        dstRuleCombo = new JComboBox<>(UnitConfigExt.DstRule.values());
        dstRuleCombo.setSelectedItem(ext.getDstRule());
        dstRuleCombo.setToolTipText("Daylight saving rule applied on top of the UTC offset for WeeklySchedule.");

        if (supportsUnitConfigExt) {
            addRow(netPanel, g2, netRow++, "Time Zone (UTC):", utcOffsetCombo);
            addRow(netPanel, g2, netRow++, "Daylight Saving:", dstRuleCombo);
        }

        rootGc.gridy = 1;
        container.add(netPanel, rootGc);

        // 2b. RS-485 / Serial Configuration
        JPanel rs485Panel = new JPanel(new GridBagLayout());
        rs485Panel.setBorder(BorderFactory.createTitledBorder("RS-485 / Serial Bus Configuration"));
        GridBagConstraints gRs = createGbc();
        rs485ModeCombo = new JComboBox<>(UnitConfig.Rs485Mode.values());
        rs485ModeCombo.setSelectedItem(ucfg.getRs485Mode());
        rs485BaudCombo = new JComboBox<>();
        for (int b : UnitConfig.RS485_BAUD_RATES) {
            rs485BaudCombo.addItem(b);
        }
        rs485BaudCombo.setSelectedItem(ucfg.getRs485BaudRate());
        addRow(rs485Panel, gRs, 0, "RS-485 Mode:", rs485ModeCombo);
        addRow(rs485Panel, gRs, 1, "RS-485 Baud Rate:", rs485BaudCombo);
        rootGc.gridy = 2;
        container.add(rs485Panel, rootGc);

        // 3. Status Outputs & Startup
        JPanel ioPanel = new JPanel(new GridBagLayout());
        ioPanel.setBorder(BorderFactory.createTitledBorder("Status Outputs, Boot & Security"));
        GridBagConstraints g3 = createGbc();
        runOutCombo = new JComboBox<>(DO_CHANNELS);
        runOutCombo.setSelectedItem(ucfg.getRunOutputPin());
        faultOutCombo = new JComboBox<>(DO_CHANNELS);
        faultOutCombo.setSelectedItem(ucfg.getFaultOutputPin());
        estopOutCombo = new JComboBox<>(DO_CHANNELS);
        estopOutCombo.setSelectedItem(ucfg.getEstopOutputPin());
        bootModeCombo = new JComboBox<>(UnitConfig.BootMode.values());
        bootModeCombo.setSelectedItem(ucfg.getBootMode());
        safeOutputsCheck = new JCheckBox("Force Outputs to Safe State on STOP / Fault", ucfg.isSafeOutputsOnStop());
        watchdogCheck = new JCheckBox("Enable Hardware Watchdog", ucfg.isWatchdogEnabled());

        int maxPwBytes = supportsUnitConfigExt ? UnitConfigExt.MAX_PASSWORD_BYTES : UnitConfigExt.LEGACY_MAX_PASSWORD_BYTES;
        accessPassField = createByteLimitedPasswordField(14, maxPwBytes);
        accessPassField.putClientProperty("JTextField.placeholderText", "Leave blank to keep current");
        accessPassField.setToolTipText("Leave blank to keep the PLC's current password. Up to " + maxPwBytes + " UTF-8 bytes.");
        accessClearPassCheck = new JCheckBox("Clear password (disable auth)");
        if (connectedClient != null && unitInfo != null && unitInfo.transportKind() != MaraProtClient.TRANSPORT_USB_CDC) {
            accessClearPassCheck.setEnabled(false);
            accessClearPassCheck.setToolTipText("Clearing the admin password is only allowed when connected over USB CDC.");
        }
        accessClearPassCheck.addActionListener(e -> {
            boolean clear = accessClearPassCheck.isSelected();
            accessPassField.setEnabled(!clear);
            if (clear) accessPassField.setText("");
        });

        operatorPinField = createByteLimitedPasswordField(14, UnitConfigExt.MAX_PIN_BYTES);
        operatorPinField.putClientProperty("JTextField.placeholderText",
                ext.isOperatorPinSetOnUnit() ? "PIN set (leave blank to keep)" : "Optional (not set)");
        operatorPinField.setToolTipText("Optional Web HMI operator PIN for slot writes (up to 16 UTF-8 bytes).");
        operatorClearPinCheck = new JCheckBox("Clear PIN");
        operatorClearPinCheck.addActionListener(e -> {
            boolean clear = operatorClearPinCheck.isSelected();
            operatorPinField.setEnabled(!clear);
            if (clear) operatorPinField.setText("");
        });

        addRow(ioPanel, g3, 0, "RUN Output:", runOutCombo);
        addRow(ioPanel, g3, 1, "FAULT Output:", faultOutCombo);
        addRow(ioPanel, g3, 2, "E-STOP Output:", estopOutCombo);
        addRow(ioPanel, g3, 3, "Power-On Boot Mode:", bootModeCombo);
        JPanel pwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        pwRow.add(accessPassField);
        pwRow.add(accessClearPassCheck);
        int ioRow = 4;
        addRow(ioPanel, g3, ioRow++, "Access Password:", pwRow);

        if (!supportsUnitConfigExt) {
            JLabel fwNote = new JLabel("<html><i>PLC firmware update required for longer passwords (up to 32 bytes), operator PIN, DNS, and time zone settings.</i></html>");
            g3.gridx = 1;
            g3.gridy = ioRow++;
            g3.gridwidth = 1;
            g3.weightx = 1.0;
            ioPanel.add(fwNote, g3);
        } else {
            JPanel pinRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            pinRow.add(operatorPinField);
            pinRow.add(operatorClearPinCheck);
            addRow(ioPanel, g3, ioRow++, "Web HMI Operator PIN:", pinRow);
        }

        g3.gridx = 0;
        g3.gridy = ioRow++;
        g3.gridwidth = 2;
        ioPanel.add(safeOutputsCheck, g3);
        g3.gridy = ioRow;
        ioPanel.add(watchdogCheck, g3);

        rootGc.gridy = 3;
        rootGc.weighty = 1.0;
        rootGc.anchor = GridBagConstraints.NORTH;
        container.add(ioPanel, rootGc);

        return container;
    }

    private JPanel buildEStopTab() {
        JPanel tab = new JPanel(new BorderLayout(8, 8));
        tab.setBorder(new EmptyBorder(6, 6, 6, 6));

        EStopConfig cfg = project.getEStopConfig();

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("E-Stop Reaction & Reset Policy"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(4, 6, 4, 6);
        gc.anchor = GridBagConstraints.WEST;
        gc.fill = GridBagConstraints.HORIZONTAL;

        eStopEnabledCheck = new JCheckBox("Enable E-Stop Supervision", cfg.isEnabled());
        eStopEnabledCheck.setFont(AppFonts.uiBold());
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 3;
        form.add(eStopEnabledCheck, gc);

        gc.gridwidth = 1;
        gc.gridx = 0;
        gc.gridy = 1;
        form.add(new JLabel("Reaction Mode:"), gc);

        eStopModeCombo = new JComboBox<>(EStopConfig.Mode.values());
        eStopModeCombo.setSelectedItem(cfg.getMode());
        gc.gridx = 1;
        gc.gridy = 1;
        gc.gridwidth = 2;
        gc.weightx = 1.0;
        form.add(eStopModeCombo, gc);

        gc.gridwidth = 1;
        gc.weightx = 0;
        gc.gridx = 0;
        gc.gridy = 2;
        form.add(new JLabel("Dedicated E-Stop Page:"), gc);

        eStopPageField = new JTextField(cfg.getDedicatedEStopPageName(), 14);
        gc.gridx = 1;
        gc.gridy = 2;
        gc.weightx = 1.0;
        form.add(eStopPageField, gc);

        JButton openOrCreatePageBtn = new JButton("Create / Open Page...");
        openOrCreatePageBtn.addActionListener(e -> ensureAndOpenEStopPage());
        gc.gridx = 2;
        gc.gridy = 2;
        gc.weightx = 0;
        form.add(openOrCreatePageBtn, gc);

        manualResetCheck = new JCheckBox("Require Manual Reset", cfg.isRequireManualReset());
        gc.gridx = 0;
        gc.gridy = 3;
        gc.gridwidth = 3;
        form.add(manualResetCheck, gc);

        tab.add(form, BorderLayout.NORTH);

        JPanel tablePanel = new JPanel(new BorderLayout(4, 4));
        tablePanel.setBorder(BorderFactory.createTitledBorder("E-Stop Input Channels"));

        rulesTableModel = new EStopRulesTableModel();
        rulesTable = new JTable(rulesTableModel);
        rulesTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        rulesTable.setRowHeight(AppFonts.scaled(22));
        rulesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JComboBox<String> chCombo = new JComboBox<>(DI_CHANNELS);
        rulesTable.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(chCombo));

        JComboBox<String> polCombo = new JComboBox<>(POLARITY_OPTIONS);
        rulesTable.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(polCombo));

        rulesTable.getColumnModel().getColumn(0).setPreferredWidth(AppFonts.scaled(65));
        rulesTable.getColumnModel().getColumn(1).setPreferredWidth(AppFonts.scaled(95));
        rulesTable.getColumnModel().getColumn(2).setPreferredWidth(AppFonts.scaled(140));
        rulesTable.getColumnModel().getColumn(3).setPreferredWidth(AppFonts.scaled(260));

        tablePanel.add(new JScrollPane(rulesTable), BorderLayout.CENTER);

        JPanel ruleBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton addRuleBtn = new JButton("+ Add Input");
        addRuleBtn.addActionListener(e -> {
            if (workingRules.size() >= 4) {
                JOptionPane.showMessageDialog(
                        this,
                        "Hardware E-Stop supports at most 4 input rules.",
                        "E-Stop Limit",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            int[] validDios = cz.maramat.model.TargetPinMap.VALID_DIO_NUMBERS;
            int ch = validDios[Math.min(workingRules.size(), validDios.length - 1)];
            workingRules.add(new EStopConfig.InputRule("DI" + ch, true, true, ""));
            rulesTableModel.fireTableDataChanged();
        });
        JButton removeRuleBtn = new JButton("- Remove Selected");
        removeRuleBtn.addActionListener(e -> {
            int row = rulesTable.getSelectedRow();
            if (row >= 0 && row < workingRules.size()) {
                workingRules.remove(row);
                rulesTableModel.fireTableDataChanged();
            }
        });
        ruleBtns.add(addRuleBtn);
        ruleBtns.add(removeRuleBtn);
        tablePanel.add(ruleBtns, BorderLayout.SOUTH);

        tab.add(tablePanel, BorderLayout.CENTER);
        return tab;
    }

    private void ensureAndOpenEStopPage() {
        String rawName = eStopPageField.getText().trim();
        if (rawName.isEmpty()) rawName = "!EStop";
        if (!rawName.startsWith("!")) rawName = "!" + rawName;
        eStopPageField.setText(rawName);

        Page existing = null;
        for (Page p : project.getPages()) {
            if (p.getName().equalsIgnoreCase(rawName) || p.isEStopPage()) {
                existing = p;
                break;
            }
        }

        if (existing == null) {
            IecLanguage[] langs = IecLanguage.values();
            IecLanguage chosen = (IecLanguage) JOptionPane.showInputDialog(
                    this,
                    "Select language for E-Stop Page:",
                    "Create E-Stop Page",
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    langs,
                    project.getPrimaryLanguage()
            );
            if (chosen == null) return;

            existing = new Page(rawName, chosen);
            existing.setEStopPage(true);
            project.getPages().add(existing);
            project.setDirty(true);
        }

        applyChangesToProject();
        dispose();
        if (onOpenPageCallback != null) {
            onOpenPageCallback.accept(existing);
        }
    }

    private void applyChangesToProject() {
        String sel = (String) platformCombo.getSelectedItem();
        if (sel != null && !sel.equals(project.getTargetPlatform())) {
            project.setTargetPlatform(sel);
        }

        UnitConfig ucfg = project.getUnitConfig();
        ucfg.setUnitName(unitNameField.getText());
        ucfg.setStationId(parseIntOrDefault(stationIdField.getText(), ucfg.getStationId()));
        ucfg.setIpMode((UnitConfig.IpMode) ipModeCombo.getSelectedItem());
        ucfg.setStaticIp(staticIpField.getText());
        ucfg.setSubnetMask(subnetMaskField.getText());
        ucfg.setGateway(gatewayField.getText());
        ucfg.setTcpPort(parseIntOrDefault(tcpPortField.getText(), ucfg.getTcpPort()));
        ucfg.setNtpEnabled(ntpEnabledCheck.isSelected());
        ucfg.setNtpServer(ntpServerField.getText());
        ucfg.setRunOutputPin(String.valueOf(runOutCombo.getSelectedItem()));
        ucfg.setFaultOutputPin(String.valueOf(faultOutCombo.getSelectedItem()));
        ucfg.setEstopOutputPin(String.valueOf(estopOutCombo.getSelectedItem()));
        ucfg.setBootMode((UnitConfig.BootMode) bootModeCombo.getSelectedItem());
        ucfg.setSafeOutputsOnStop(safeOutputsCheck.isSelected());
        ucfg.setWatchdogEnabled(watchdogCheck.isSelected());
        ucfg.setRs485Mode((UnitConfig.Rs485Mode) rs485ModeCombo.getSelectedItem());
        Object selBaud = rs485BaudCombo.getSelectedItem();
        if (selBaud instanceof Integer b) {
            ucfg.setRs485BaudRate(b);
        }
        String typedAccessPw = new String(accessPassField.getPassword());
        UnitConfigExt ext = ucfg.getExt();
        ext.clearPendingChanges();

        if (supportsUnitConfigExt) {
            int selOffset = (utcOffsetCombo.getSelectedItem() instanceof UtcOffsetItem item)
                    ? item.minutes()
                    : initialUtcOffsetMin;
            UnitConfigExt.DstRule selDst = (UnitConfigExt.DstRule) dstRuleCombo.getSelectedItem();
            if (selDst == null) selDst = UnitConfigExt.DstRule.NONE;
            if (selOffset != initialUtcOffsetMin || selDst != initialDstRule) {
                ext.requestTimeZoneChange(selOffset, selDst);
            } else {
                ext.setUtcOffsetMin(selOffset);
                ext.setDstRule(selDst);
            }

            String dns = dnsServerField.getText().trim();
            if ("0.0.0.0".equals(dns)) dns = "";
            if (!dns.equals(initialDnsServer)) {
                ext.requestDnsChange(dns);
            } else {
                ext.setDnsServer(dns);
            }

            String typedPin = new String(operatorPinField.getPassword());
            if (operatorClearPinCheck.isSelected()) {
                ext.requestOperatorPinChange("");
            } else if (!typedPin.isEmpty()) {
                ext.requestOperatorPinChange(typedPin);
            }

            if (connectedClient != null) {
                // Extended firmware uses 0x5A for passwords (up to 32 bytes) so 0x52 does not truncate them to 10 bytes.
                ucfg.setPasswordChangeRequested(false);
                ucfg.setClearPasswordRequested(false);
                if (!typedAccessPw.isEmpty()) {
                    ucfg.setAccessPassword(typedAccessPw);
                    ext.requestAdminPasswordChange(typedAccessPw);
                } else if (accessClearPassCheck.isSelected()) {
                    ucfg.setAccessPassword("");
                    ext.requestAdminPasswordChange("");
                }
            } else {
                applyLegacyPasswordRequest(ucfg, typedAccessPw);
            }
        } else {
            applyLegacyPasswordRequest(ucfg, typedAccessPw);
        }

        EStopConfig cfg = project.getEStopConfig();
        cfg.setEnabled(eStopEnabledCheck.isSelected());
        cfg.setMode((EStopConfig.Mode) eStopModeCombo.getSelectedItem());
        cfg.setRequireManualReset(manualResetCheck.isSelected());
        cfg.setDedicatedEStopPageName(eStopPageField.getText());
        cfg.getInputRules().clear();
        for (EStopConfig.InputRule r : workingRules) {
            cfg.getInputRules().add(r.copy());
        }
        ucfg.getModbusSlaveMap().clear();
        for (UnitConfig.ModbusSlaveEntry e : workingModbusMap) {
            ucfg.getModbusSlaveMap().add(e.copy());
        }

        MqttConfig mq = ucfg.getMqtt();
        mq.setEnabled(mqttEnabledCheck.isSelected());
        mq.setBrokerHost(mqttHostField.getText());
        mq.setBrokerPort(parseIntOrDefault(mqttPortField.getText(), mq.getBrokerPort()));
        mq.setClientId(mqttClientIdField.getText());
        mq.setUsername(mqttUserField.getText());
        String typedPw = new String(mqttPassField.getPassword());
        if (!typedPw.isEmpty()) {
            mq.setPassword(typedPw);
        } else if (mqttClearPassCheck.isSelected()
                || (mq.getPassword() != null && !mq.getPassword().isEmpty())) {
            mq.setPassword("");   // cleared explicitly, or the user erased a password typed earlier
        }                         // otherwise null: keep whatever the unit has stored
        mq.setBaseTopic(mqttBaseTopicField.getText());
        mq.setTrigger((MqttConfig.Trigger) mqttTriggerCombo.getSelectedItem());
        mq.setIntervalMs(parseIntOrDefault(mqttIntervalField.getText(), mq.getIntervalMs()));
        mq.setMinGapMs(parseIntOrDefault(mqttMinGapField.getText(), mq.getMinGapMs()));
        mq.setKeepAliveSec(parseIntOrDefault(mqttKeepAliveField.getText(), mq.getKeepAliveSec()));
        mq.getPublishMap().clear();
        for (MqttConfig.PublishEntry e : workingMqttMap) {
            mq.getPublishMap().add(e.copy());
        }
        project.setDirty(true);
    }

    private static void stopTableEditing(JTable t) {
        if (t != null && t.isEditing() && t.getCellEditor() != null) {
            t.getCellEditor().stopCellEditing();
        }
    }

    private void applyLegacyPasswordRequest(UnitConfig ucfg, String typedAccessPw) {
        if (!typedAccessPw.isEmpty()) {
            ucfg.setAccessPassword(typedAccessPw);
            ucfg.setPasswordChangeRequested(true);
            ucfg.setClearPasswordRequested(false);
        } else if (accessClearPassCheck.isSelected()) {
            ucfg.setAccessPassword("");
            ucfg.setPasswordChangeRequested(true);
            ucfg.setClearPasswordRequested(true);
        } else {
            ucfg.setPasswordChangeRequested(false);
            ucfg.setClearPasswordRequested(false);
        }
    }

    private boolean validateUnitConfigInputs() {
        int stId = parseIntOrDefault(stationIdField.getText(), -1);
        if (stId < 1 || stId > 247) {
            JOptionPane.showMessageDialog(this, "Station ID must be between 1 and 247.",
                    "Invalid Unit Config", JOptionPane.ERROR_MESSAGE);
            stationIdField.requestFocusInWindow();
            return false;
        }
        int port = parseIntOrDefault(tcpPortField.getText(), -1);
        if (port < 1 || port > 65535) {
            JOptionPane.showMessageDialog(this, "MaraProt TCP Port must be between 1 and 65535.",
                    "Invalid Unit Config", JOptionPane.ERROR_MESSAGE);
            tcpPortField.requestFocusInWindow();
            return false;
        }
        if (ipModeCombo.getSelectedItem() == UnitConfig.IpMode.STATIC) {
            String netErr = UnitConfigExt.validateStaticNetwork(
                    staticIpField.getText(), subnetMaskField.getText(), gatewayField.getText());
            if (netErr != null) {
                JOptionPane.showMessageDialog(this, netErr,
                        "Invalid Network Configuration", JOptionPane.ERROR_MESSAGE);
                staticIpField.requestFocusInWindow();
                return false;
            }
        }
        if (supportsUnitConfigExt) {
            String dnsErr = UnitConfigExt.validateDnsServer(dnsServerField.getText());
            if (dnsErr != null) {
                JOptionPane.showMessageDialog(this, dnsErr,
                        "Invalid DNS Server", JOptionPane.ERROR_MESSAGE);
                dnsServerField.requestFocusInWindow();
                return false;
            }
        }
        return true;
    }

    private void applyAndClose() {
        stopTableEditing(rulesTable);
        stopTableEditing(modbusTable);
        stopTableEditing(mqttTable);
        if (!validateUnitConfigInputs()) {
            return;
        }
        String typedAccessPw = new String(accessPassField.getPassword());
        boolean pwChanged = !typedAccessPw.isEmpty() || accessClearPassCheck.isSelected();
        String effectiveNewPw = accessClearPassCheck.isSelected() ? "" : typedAccessPw;

        applyChangesToProject();
        if (connectedClient != null) {
            try {
                connectedClient.writeUnitConfig(project.getUnitConfig());
                if (supportsUnitConfigExt && project.getUnitConfig().getExt().getPendingSetFlags() != 0) {
                    connectedClient.writeUnitConfigExt(project.getUnitConfig().getExt());
                }
                if (pwChanged) {
                    String storedPw = supportsUnitConfigExt
                            ? MqttConfig.truncateUtf8(effectiveNewPw, UnitConfigExt.MAX_PASSWORD_BYTES)
                            : MqttConfig.truncateUtf8(effectiveNewPw, UnitConfigExt.LEGACY_MAX_PASSWORD_BYTES);
                    CommunicationDialog.setConfiguredPassword(storedPw);
                }
                connectedClient.writeModbusMap(project.getUnitConfig(), project);
                writeMqttToUnit();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(
                        this,
                        "Failed to write Unit Config to unit:\n" + ex.getMessage(),
                        "Write Error",
                        JOptionPane.ERROR_MESSAGE
                );
                return;
            }
            closeClientQuietly();
        }
        dispose();
    }

    /** Writes MQTT settings + map, unless the unit's firmware has no MQTT support and nothing is configured. */
    private void writeMqttToUnit() throws java.io.IOException {
        MqttConfig mq = project.getUnitConfig().getMqtt();
        boolean unitSupportsMqtt = mq.getLastStatus() != null;
        if (!unitSupportsMqtt) {
            if (mq.isEnabled() || !mq.getPublishMap().isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "This unit's firmware does not support MQTT, so the MQTT settings were saved\n"
                                + "in the project only. Update the firmware to use the MQTT publisher.",
                        "MQTT Not Supported", JOptionPane.WARNING_MESSAGE);
            }
            return;
        }
        connectedClient.writeMqttConfig(project.getUnitConfig());
        connectedClient.writeMqttMap(project.getUnitConfig(), project);
        if (mq.getPassword() != null) {
            mq.setPasswordStoredOnUnit(!mq.getPassword().isEmpty());
            mq.setPassword(null);   // don't keep the secret around once the unit has it
        }
    }

    private void closeClientQuietly() {
        if (connectedClient != null) {
            try { connectedClient.close(); } catch (Exception ignored) {}
        }
    }

    private static GridBagConstraints createGbc() {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 6, 3, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;
        return gbc;
    }

    private static void addRow(JPanel panel, GridBagConstraints gbc, int row, String label, java.awt.Component comp) {
        gbc.gridwidth = 1;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(comp, gbc);
    }

    public static JTextField createDigitsOnlyField(String initial, int cols) {
        JTextField tf = new JTextField(initial, cols);
        ((AbstractDocument) tf.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
                if (string != null && string.chars().allMatch(Character::isDigit)) {
                    super.insertString(fb, offset, string, attr);
                }
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                if (text != null && text.chars().allMatch(Character::isDigit)) {
                    super.replace(fb, offset, length, text, attrs);
                }
            }
        });
        return tf;
    }

    private static int parseIntOrDefault(String s, int def) {
        if (s == null || s.isBlank()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    private final class EStopRulesTableModel extends AbstractTableModel {
        private final String[] cols = {"Enabled", "Input Pin", "Trip Polarity", "Description"};

        @Override
        public int getRowCount() { return workingRules.size(); }

        @Override
        public int getColumnCount() { return cols.length; }

        @Override
        public String getColumnName(int column) { return cols[column]; }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) { return true; }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            EStopConfig.InputRule r = workingRules.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.isEnabled();
                case 1 -> r.getInputChannel();
                case 2 -> r.isActiveLow() ? POLARITY_OPTIONS[0] : POLARITY_OPTIONS[1];
                case 3 -> r.getDescription();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            EStopConfig.InputRule r = workingRules.get(rowIndex);
            switch (columnIndex) {
                case 0 -> r.setEnabled(Boolean.TRUE.equals(aValue));
                case 1 -> r.setInputChannel(String.valueOf(aValue));
                case 2 -> r.setActiveLow(String.valueOf(aValue).startsWith("Active Low"));
                case 3 -> r.setDescription(String.valueOf(aValue));
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }

    private JPanel buildModbusMapTab() {
        JPanel tab = new JPanel(new BorderLayout(8, 8));
        tab.setBorder(new EmptyBorder(6, 6, 6, 6));

        JLabel info = new JLabel("Map Modbus RTU Slave addresses (up to 64 entries) to any PLC I/O pin, Virtual Register, or VM slot (BOOL:N / INT:N / FLOAT:N).");
        tab.add(info, BorderLayout.NORTH);

        modbusMapTableModel = new ModbusMapTableModel();
        JTable table = new JTable(modbusMapTableModel);
        this.modbusTable = table;
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setRowHeight(AppFonts.scaled(22));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JComboBox<UnitConfig.ModbusTable> tblCombo = new JComboBox<>(UnitConfig.ModbusTable.values());
        table.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(tblCombo));

        JComboBox<String> targetCombo = new JComboBox<>(buildTargetChoices());
        targetCombo.setEditable(true);
        table.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(targetCombo));

        table.getColumnModel().getColumn(0).setPreferredWidth(AppFonts.scaled(160));
        table.getColumnModel().getColumn(1).setPreferredWidth(AppFonts.scaled(110));
        table.getColumnModel().getColumn(2).setPreferredWidth(AppFonts.scaled(180));
        table.getColumnModel().getColumn(3).setPreferredWidth(AppFonts.scaled(80));

        tab.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton addBtn = new JButton("+ Add Mapping");
        addBtn.addActionListener(e -> {
            if (workingModbusMap.size() >= 64) {
                JOptionPane.showMessageDialog(this, "Maximum 64 Modbus Slave mappings supported.", "Limit Reached", JOptionPane.WARNING_MESSAGE);
                return;
            }
            int nextAddr = workingModbusMap.size();
            workingModbusMap.add(new UnitConfig.ModbusSlaveEntry(UnitConfig.ModbusTable.HOLDING_REGISTER, nextAddr, "INT:0", false));
            modbusMapTableModel.fireTableDataChanged();
        });
        JButton removeBtn = new JButton("- Remove Selected");
        removeBtn.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0 && row < workingModbusMap.size()) {
                workingModbusMap.remove(row);
                modbusMapTableModel.fireTableDataChanged();
            }
        });
        btns.add(addBtn);
        btns.add(removeBtn);
        tab.add(btns, BorderLayout.SOUTH);
        return tab;
    }

    /** PLC I/O, markers, registers and every block pin of the project, for target pickers. */
    private String[] buildTargetChoices() {
        java.util.LinkedHashSet<String> targets = new java.util.LinkedHashSet<>();
        for (int i = 0; i <= 27; i++) targets.add("DI" + i);
        for (int i = 0; i <= 27; i++) targets.add("DO" + i);
        for (int i = 0; i <= 3; i++) targets.add("AI" + i);
        for (int i = 0; i <= 1; i++) targets.add("AO" + i);
        for (int i = 0; i < 32; i++) targets.add("M" + i);
        for (int i = 0; i < 16; i++) targets.add("REG_" + i);
        for (Page p : project.getPages()) {
            for (var b : p.getAllBlockInstances()) {
                if (b.getDefinitionId().startsWith("Visual.Vars.") && !b.getOutputs().isEmpty()) {
                    targets.add(b.getName() + "." + b.getOutputs().getFirst().getShortName());
                } else {
                    for (var out : b.getOutputs()) {
                        targets.add(b.getName() + "." + out.getShortName());
                    }
                    for (int ii = 0; ii < b.getInputs().size(); ii++) {
                        Project.PinDriverInfo drv = project.getInputPinDriver(p, b, ii);
                        if (!drv.isDriven() || drv.kind() == Project.PinDriverKind.MODBUS) {
                            targets.add(b.getName() + "." + b.getInputs().get(ii).getShortName());
                        }
                    }
                }
                if (b.getDefinitionId().equals("Main.Execution.ReadReg") || b.getDefinitionId().equals("Main.Execution.WriteReg")) {
                    String rn = b.getCustomProperties().get("RegisterName");
                    if (rn != null && !rn.isBlank()) targets.add(rn.trim().toUpperCase());
                }
            }
        }
        return targets.toArray(new String[0]);
    }

    private final class ModbusMapTableModel extends AbstractTableModel {
        private final String[] cols = {"Modbus Table", "Address (0..65535)", "PLC Target", "Read-Only"};

        @Override
        public int getRowCount() { return workingModbusMap.size(); }

        @Override
        public int getColumnCount() { return cols.length; }

        @Override
        public String getColumnName(int column) { return cols[column]; }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return switch (columnIndex) {
                case 0 -> UnitConfig.ModbusTable.class;
                case 3 -> Boolean.class;
                default -> String.class;
            };
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) { return true; }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            UnitConfig.ModbusSlaveEntry e = workingModbusMap.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> e.getTable();
                case 1 -> e.getTable().formatAddress(e.getModbusAddr());
                case 2 -> e.getTargetRef();
                case 3 -> e.isReadOnly();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            UnitConfig.ModbusSlaveEntry e = workingModbusMap.get(rowIndex);
            switch (columnIndex) {
                case 0 -> {
                    if (aValue instanceof UnitConfig.ModbusTable t) e.setTable(t);
                }
                case 1 -> {
                    try {
                        String digits = String.valueOf(aValue).replaceAll("[^0-9]", "");
                        if (!digits.isEmpty()) e.setModbusAddr(Integer.parseInt(digits));
                    } catch (NumberFormatException ignored) {}
                }
                case 2 -> e.setTargetRef(String.valueOf(aValue));
                case 3 -> e.setReadOnly(Boolean.TRUE.equals(aValue));
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }

    private JPanel buildMqttTab() {
        MqttConfig mq = project.getUnitConfig().getMqtt();
        JPanel tab = new JPanel(new BorderLayout(8, 8));
        tab.setBorder(new EmptyBorder(6, 6, 6, 6));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Broker Connection (MQTT 3.1.1, plain TCP, Ethernet mode)"));
        GridBagConstraints g = createGbc();

        mqttEnabledCheck = new JCheckBox("Enable MQTT Publisher", mq.isEnabled());
        mqttEnabledCheck.setFont(AppFonts.uiBold());
        mqttHostField = createByteLimitedField(mq.getBrokerHost(), 18, MqttConfig.MAX_HOST_BYTES);
        mqttHostField.setToolTipText("Host name or IPv4 address of the MQTT broker");
        mqttPortField = createDigitsOnlyField(String.valueOf(mq.getBrokerPort()), 6);
        mqttClientIdField = createByteLimitedField(mq.getClientId(), 14, MqttConfig.MAX_CLIENT_ID_BYTES);
        mqttClientIdField.setToolTipText("Leave empty to use <unit name>-<last 3 MAC bytes>");
        mqttUserField = createByteLimitedField(mq.getUsername(), 14, MqttConfig.MAX_USER_BYTES);
        mqttUserField.setToolTipText("Leave empty for brokers without authentication");
        mqttPassField = new JPasswordField(mq.getPassword() == null ? "" : mq.getPassword(), 14);
        mqttClearPassCheck = new JCheckBox("Clear stored password");
        mqttClearPassCheck.setVisible(mq.isPasswordStoredOnUnit());
        mqttBaseTopicField = createByteLimitedField(mq.getBaseTopic(), 14, MqttConfig.MAX_BASE_TOPIC_BYTES);
        mqttTriggerCombo = new JComboBox<>(MqttConfig.Trigger.values());
        mqttTriggerCombo.setSelectedItem(mq.getTrigger());
        mqttIntervalField = createDigitsOnlyField(String.valueOf(mq.getIntervalMs()), 8);
        mqttMinGapField = createDigitsOnlyField(String.valueOf(mq.getMinGapMs()), 6);
        mqttMinGapField.setToolTipText("Minimum time between two on-change messages of the same row");
        mqttKeepAliveField = createDigitsOnlyField(String.valueOf(mq.getKeepAliveSec()), 6);

        JPanel passRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        passRow.add(mqttPassField);
        if (mq.isPasswordStoredOnUnit()) {
            passRow.add(new JLabel("(stored on unit, leave blank to keep)"));
            passRow.add(mqttClearPassCheck);
        }

        g.gridx = 0;
        g.gridy = 0;
        g.gridwidth = 4;
        form.add(mqttEnabledCheck, g);
        g.gridwidth = 1;
        addRow2(form, g, 1, "Broker Host:", mqttHostField, "Port:", mqttPortField);
        addRow2(form, g, 2, "Username:", mqttUserField, "Client ID:", mqttClientIdField);
        g.gridx = 0;
        g.gridy = 3;
        g.weightx = 0;
        form.add(new JLabel("Password:"), g);
        g.gridx = 1;
        g.gridwidth = 3;
        g.weightx = 1;
        form.add(passRow, g);
        g.gridwidth = 1;
        addRow2(form, g, 4, "Base Topic:", mqttBaseTopicField, "Keep-Alive (s):", mqttKeepAliveField);
        addRow2(form, g, 5, "Publish Trigger:", mqttTriggerCombo, "Interval (ms):", mqttIntervalField);
        addRow2(form, g, 6, "", new JLabel(), "Min. Gap (ms):", mqttMinGapField);

        JLabel statusLbl = new JLabel(mq.getLastStatus() != null
                ? "Unit status: " + mq.getLastStatus().describe()
                : (connectedClient != null ? "Unit status: firmware without MQTT support" : "Unit status: not connected"));
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        statusRow.add(statusLbl);
        if (connectedClient != null && mq.getLastStatus() != null) {
            JButton refreshBtn = new JButton("Refresh");
            refreshBtn.addActionListener(e -> {
                try {
                    UnitConfig scratch = new UnitConfig();
                    connectedClient.readMqttConfig(scratch);
                    statusLbl.setText("Unit status: " + scratch.getMqtt().getLastStatus().describe());
                } catch (Exception ex) {
                    statusLbl.setText("Unit status: " + ex.getMessage());
                }
            });
            statusRow.add(refreshBtn);
        }
        g.gridx = 0;
        g.gridy = 7;
        g.gridwidth = 4;
        form.add(statusRow, g);

        Runnable syncEnabled = () -> {
            boolean onChange = mqttTriggerCombo.getSelectedItem() != MqttConfig.Trigger.INTERVAL;
            boolean interval = mqttTriggerCombo.getSelectedItem() != MqttConfig.Trigger.ON_CHANGE;
            mqttIntervalField.setEnabled(interval);
            mqttMinGapField.setEnabled(onChange);
        };
        mqttTriggerCombo.addActionListener(e -> syncEnabled.run());
        syncEnabled.run();
        tab.add(form, BorderLayout.NORTH);

        JPanel mapPanel = new JPanel(new BorderLayout(4, 4));
        mapPanel.setBorder(BorderFactory.createTitledBorder(
                "Publish Map (up to " + MqttConfig.MAX_ENTRIES + " values, topic = <base>/<unit name>/<topic name>)"));
        mqttMapTableModel = new MqttMapTableModel();
        JTable table = new JTable(mqttMapTableModel);
        this.mqttTable = table;
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setRowHeight(AppFonts.scaled(22));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JComboBox<String> targetCombo = new JComboBox<>(buildTargetChoices());
        targetCombo.setEditable(true);
        table.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(targetCombo));
        JComboBox<Integer> decCombo = new JComboBox<>(new Integer[]{0, 1, 2, 3, 4, 5, 6});
        table.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(decCombo));
        int[] widths = {170, 130, 55, 75, 65, 230};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(AppFonts.scaled(widths[i]));
        }
        // Topic previews follow edits of the unit name and base topic.
        javax.swing.event.DocumentListener previewRefresh = new javax.swing.event.DocumentListener() {
            private void refresh() { mqttMapTableModel.fireTableDataChanged(); }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { refresh(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { refresh(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { refresh(); }
        };
        mqttBaseTopicField.getDocument().addDocumentListener(previewRefresh);
        unitNameField.getDocument().addDocumentListener(previewRefresh);
        mapPanel.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton addBtn = new JButton("+ Add Value");
        addBtn.addActionListener(e -> {
            if (workingMqttMap.size() >= MqttConfig.MAX_ENTRIES) {
                JOptionPane.showMessageDialog(this, "Maximum " + MqttConfig.MAX_ENTRIES + " MQTT values supported.",
                        "Limit Reached", JOptionPane.WARNING_MESSAGE);
                return;
            }
            workingMqttMap.add(new MqttConfig.PublishEntry("DI2", "", false, 0.0, 2));
            mqttMapTableModel.fireTableDataChanged();
        });
        JButton removeBtn = new JButton("- Remove Selected");
        removeBtn.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0 && row < workingMqttMap.size()) {
                workingMqttMap.remove(row);
                mqttMapTableModel.fireTableDataChanged();
            }
        });
        btns.add(addBtn);
        btns.add(removeBtn);
        btns.add(new JLabel("  Values are plain text: booleans 0/1, numbers in decimal. Deadband applies to on-change publishing."));
        mapPanel.add(btns, BorderLayout.SOUTH);
        tab.add(mapPanel, BorderLayout.CENTER);
        return tab;
    }

    private static void addRow2(JPanel panel, GridBagConstraints gbc, int row,
                                String label1, java.awt.Component comp1, String label2, java.awt.Component comp2) {
        addRow(panel, gbc, row, label1, comp1);
        gbc.gridx = 2;
        gbc.weightx = 0.0;
        panel.add(new JLabel(label2), gbc);
        gbc.gridx = 3;
        gbc.weightx = 1.0;
        panel.add(comp2, gbc);
    }

    /** Text field that refuses input beyond a UTF-8 byte budget (the firmware's fixed field size). */
    private static JTextField createByteLimitedField(String initial, int cols, int maxBytes) {
        JTextField tf = new JTextField(initial, cols);
        installByteLimitFilter(tf, maxBytes);
        return tf;
    }

    /** Password field that refuses input beyond a UTF-8 byte budget (the firmware's fixed field size). */
    private static JPasswordField createByteLimitedPasswordField(int cols, int maxBytes) {
        JPasswordField pf = new JPasswordField(cols);
        installByteLimitFilter(pf, maxBytes);
        return pf;
    }

    private static void installByteLimitFilter(javax.swing.text.JTextComponent tc, int maxBytes) {
        ((AbstractDocument) tc.getDocument()).setDocumentFilter(new DocumentFilter() {
            private boolean fits(FilterBypass fb, int offset, int removeLen, String text) throws BadLocationException {
                String cur = fb.getDocument().getText(0, fb.getDocument().getLength());
                String next = cur.substring(0, offset) + (text == null ? "" : text) + cur.substring(offset + removeLen);
                return next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= maxBytes;
            }

            @Override
            public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
                if (fits(fb, offset, 0, string)) super.insertString(fb, offset, string, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                if (fits(fb, offset, length, text)) super.replace(fb, offset, length, text, attrs);
            }
        });
    }

    private final class MqttMapTableModel extends AbstractTableModel {
        private final String[] cols = {"PLC Target", "Topic Name", "Retain", "Deadband", "Decimals", "Full Topic"};

        @Override
        public int getRowCount() { return workingMqttMap.size(); }

        @Override
        public int getColumnCount() { return cols.length; }

        @Override
        public String getColumnName(int column) { return cols[column]; }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return switch (columnIndex) {
                case 2 -> Boolean.class;
                case 4 -> Integer.class;
                default -> String.class;
            };
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) { return columnIndex != 5; }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            MqttConfig.PublishEntry e = workingMqttMap.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> e.getTargetRef();
                case 1 -> e.getTopicName();
                case 2 -> e.isRetain();
                case 3 -> e.getDeadband() == 0.0 ? "any change" : String.valueOf(e.getDeadband());
                case 4 -> e.getDecimals();
                case 5 -> previewTopic(e);
                default -> "";
            };
        }

        private String previewTopic(MqttConfig.PublishEntry e) {
            MqttConfig preview = new MqttConfig();
            preview.setBaseTopic(mqttBaseTopicField.getText());
            return preview.topicFor(unitNameField.getText(), e);
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            MqttConfig.PublishEntry e = workingMqttMap.get(rowIndex);
            switch (columnIndex) {
                case 0 -> e.setTargetRef(String.valueOf(aValue));
                case 1 -> e.setTopicName(String.valueOf(aValue));
                case 2 -> e.setRetain(Boolean.TRUE.equals(aValue));
                case 3 -> {
                    String t = String.valueOf(aValue).trim().replace(',', '.');
                    try {
                        e.setDeadband(t.isEmpty() || t.startsWith("any") ? 0.0 : Double.parseDouble(t));
                    } catch (NumberFormatException ignored) {}
                }
                case 4 -> {
                    if (aValue instanceof Integer d) e.setDecimals(d);
                }
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
        }
    }

    private JPanel buildDiagnosticsTab() {
        JPanel tab = new JPanel(new BorderLayout(8, 8));
        tab.setBorder(new EmptyBorder(10, 10, 10, 10));

        JLabel diagLabel = new JLabel("Loading PLC diagnostics...");
        tab.add(diagLabel, BorderLayout.CENTER);

        Runnable refreshDiag = () -> {
            try {
                var info = connectedClient.getInfo();
                var st = connectedClient.getVmStatus();
                long rtcSec = connectedClient.getRtcUnixSec();
                String stateName = switch (st.runState()) {
                    case 0 -> "STOPPED";
                    case 1 -> "RUNNING";
                    case 2 -> "PAUSED";
                    case 3 -> "FAULT";
                    case 4 -> "E-STOP";
                    default -> "UNKNOWN(" + st.runState() + ")";
                };
                String rtcStr = java.time.Instant.ofEpochSecond(rtcSec).toString();
                diagLabel.setText("<html>"
                        + "<b>Model:</b> " + info.modelName() + "<br>"
                        + "<b>Firmware:</b> " + cz.maramat.update.UpdateManifest.firmwareVersionString(info.fwVersion()) + "<br>"
                        + "<b>VM State:</b> " + stateName + " (E-Stop: " + (st.estopActive() ? "ACTIVE" : "OK") + ")<br>"
                        + "<b>Scan Count:</b> " + st.scanCount() + "<br>"
                        + "<b>Last Fault:</b> code=" + st.lastFaultCode() + ", PC=0x" + String.format("%04X", st.lastFaultPc()) + "<br>"
                        + "<b>PLC RTC (UTC):</b> " + rtcStr
                        + "</html>");
            } catch (Exception ex) {
                diagLabel.setText("Failed to read diagnostics: " + ex.getMessage());
            }
        };
        refreshDiag.run();

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        JButton refreshBtn = new JButton("Refresh");
        refreshBtn.addActionListener(e -> refreshDiag.run());
        JButton stopBtn = new JButton("Stop VM");
        stopBtn.addActionListener(e -> {
            try { connectedClient.controlVm(MaraProtClient.CTRL_STOP); refreshDiag.run(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Stop VM failed: " + ex.getMessage(), "PLC Error", JOptionPane.ERROR_MESSAGE); }
        });
        JButton clrFaultBtn = new JButton("Clear Fault");
        clrFaultBtn.addActionListener(e -> {
            try { connectedClient.controlVm(MaraProtClient.CTRL_CLEAR_FAULT); refreshDiag.run(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Clear Fault failed: " + ex.getMessage(), "PLC Error", JOptionPane.ERROR_MESSAGE); }
        });
        JButton rstEstopBtn = new JButton("Reset E-Stop");
        rstEstopBtn.addActionListener(e -> {
            try { connectedClient.controlVm(MaraProtClient.CTRL_ESTOP_RESET); refreshDiag.run(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Reset E-Stop failed: " + ex.getMessage(), "PLC Error", JOptionPane.ERROR_MESSAGE); }
        });
        JButton syncRtcBtn = new JButton("Sync RTC Now");
        syncRtcBtn.addActionListener(e -> {
            try { connectedClient.setRtcUnixSec(java.time.Instant.now().getEpochSecond()); refreshDiag.run(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Sync RTC failed: " + ex.getMessage(), "PLC Error", JOptionPane.ERROR_MESSAGE); }
        });
        actions.add(refreshBtn);
        actions.add(stopBtn);
        actions.add(clrFaultBtn);
        actions.add(rstEstopBtn);
        actions.add(syncRtcBtn);
        tab.add(actions, BorderLayout.SOUTH);
        return tab;
    }
}
