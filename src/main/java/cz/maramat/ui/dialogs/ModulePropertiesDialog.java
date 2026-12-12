package cz.maramat.ui.dialogs;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.HeaderColor;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.PlcThread;
import cz.maramat.model.Project;
import cz.maramat.model.params.BlockParams;
import cz.maramat.model.params.ParamKind;
import cz.maramat.model.params.ParamSpec;
import cz.maramat.ui.params.ParamEditor;
import cz.maramat.ui.params.ParamEditors;
import cz.maramat.ui.icons.VectorIcons;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ModulePropertiesDialog extends JDialog {
    private boolean confirmed = false;
    private final Project project;
    private final BlockInstance block;
    private final Page page;

    private String editedName;
    private PlcThread editedThread;
    private int editedOrder;
    private HeaderColor editedColor;
    private String editedDescription;

    private final Map<String, JComponent> specificControls = new LinkedHashMap<>();
    private final Map<String, ParamEditor> paramEditors = new LinkedHashMap<>();
    private JTable propTable;
    private JTable macroPinTable;
    private MacroPinsTableModel macroPinsModel;

    public ModulePropertiesDialog(Frame owner, Page page, BlockInstance block) {
        this(owner, null, page, block);
    }

    public ModulePropertiesDialog(Frame owner, Project project, Page page, BlockInstance block) {
        super(owner, "Module properties", true);
        this.project = project;
        this.page = page;
        this.block = block;

        this.editedName = block.getName();
        this.editedThread = PlcThread.fromId(block.getThreadId());
        this.editedOrder = block.getOrder();
        this.editedColor = block.getHeaderColor();
        this.editedDescription = block.getDescription();

        buildUi();
        pack();
        setMinimumSize(new Dimension(620, 380));
        setLocationRelativeTo(owner);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // 1. Left: Standard Properties Table (Property | Value)
        StandardPropsTableModel tableModel = new StandardPropsTableModel();
        JComboBox<PlcThread> threadCombo = new JComboBox<>(PlcThread.values());
        JComboBox<HeaderColor> colorCombo = new JComboBox<>(HeaderColor.values());

        propTable = new JTable(tableModel) {
            @Override
            public TableCellEditor getCellEditor(int row, int column) {
                if (column == 1) {
                    if (row == 1) return new DefaultCellEditor(threadCombo);
                    if (row == 3) return new DefaultCellEditor(colorCombo);
                }
                return super.getCellEditor(row, column);
            }
        };
        propTable.setRowHeight(22);
        propTable.setShowGrid(true);
        propTable.setGridColor(new Color(0xDC, 0xDC, 0xDC));
        propTable.getTableHeader().setReorderingAllowed(false);
        propTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        JScrollPane tableScroll = new JScrollPane(propTable);
        tableScroll.setPreferredSize(new Dimension(265, 240));

        // 2. Right: Block-Specific Configuration Panel
        JPanel specificsPanel = buildBlockSpecificsPanel();
        JScrollPane specificsScroll = new JScrollPane(specificsPanel);
        specificsScroll.setBorder(BorderFactory.createTitledBorder(block.getTypeName() + " Parameters"));
        specificsScroll.setPreferredSize(new Dimension(285, 240));

        JPanel centerSplit = new JPanel(new BorderLayout(8, 0));
        centerSplit.add(tableScroll, BorderLayout.WEST);
        centerSplit.add(specificsScroll, BorderLayout.CENTER);
        root.add(centerSplit, BorderLayout.CENTER);

        // 3. Bottom: OK and Cancel buttons with Vector Icons ({ICON} {Text})
        JPanel bottomBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 2));
        JButton okBtn = new JButton("OK", VectorIcons.greenCheckIcon());
        okBtn.setPreferredSize(new Dimension(96, 28));
        okBtn.addActionListener(e -> onConfirm());

        JButton cancelBtn = new JButton("Cancel", VectorIcons.redCrossIcon());
        cancelBtn.setPreferredSize(new Dimension(96, 28));
        cancelBtn.addActionListener(e -> dispose());

        bottomBar.add(okBtn);
        bottomBar.add(cancelBtn);
        root.add(bottomBar, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(okBtn);
        setContentPane(root);
    }

    private JPanel buildBlockSpecificsPanel() {
        String defId = block.getDefinitionId();
        if ("Macro.MacroIn".equals(defId) || "Macro.MacroOut".equals(defId)) {
            return buildMacroBoundaryPanel("Macro.MacroIn".equals(defId));
        }

        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;

        int row = 0;

        if ("Main.Timers.DecodeDate".equals(defId) || "Main.Timers.EncodeDate".equals(defId)) {
            cz.maramat.model.TimeZoneRule curRule = cz.maramat.model.TimeZoneRule.fromBlock(block);
            List<String> tzIds = new ArrayList<>(cz.maramat.model.TimeZoneRule.PRESETS.keySet());
            tzIds.add("Custom");
            JComboBox<String> tzBox = new JComboBox<>(tzIds.toArray(new String[0]));
            tzBox.setSelectedItem(tzIds.contains(curRule.id()) ? curRule.id() : "Custom");
            addRow(p, gbc, row++, "Time Zone:", tzBox);
            specificControls.put("TimeZone", tzBox);

            JSpinner stdSp = new JSpinner(new SpinnerNumberModel(curRule.stdOffsetMin(), -720, 840, 15));
            JSpinner dstSp = new JSpinner(new SpinnerNumberModel(curRule.dstOffsetMin(), -120, 120, 15));
            JSpinner sMonSp = new JSpinner(new SpinnerNumberModel(curRule.startMonth(), 0, 12, 1));
            JSpinner sWkSp  = new JSpinner(new SpinnerNumberModel(curRule.startWeek(), -1, 4, 1));
            JSpinner sDowSp = new JSpinner(new SpinnerNumberModel(curRule.startDow(), 0, 31, 1));
            JSpinner sHrSp  = new JSpinner(new SpinnerNumberModel(curRule.startHour(), 0, 24, 1));
            JSpinner eMonSp = new JSpinner(new SpinnerNumberModel(curRule.endMonth(), 0, 12, 1));
            JSpinner eWkSp  = new JSpinner(new SpinnerNumberModel(curRule.endWeek(), -1, 4, 1));
            JSpinner eDowSp = new JSpinner(new SpinnerNumberModel(curRule.endDow(), 0, 31, 1));
            JSpinner eHrSp  = new JSpinner(new SpinnerNumberModel(curRule.endHour(), 0, 24, 1));

            addRow(p, gbc, row++, "Std Offset (min):", stdSp);
            addRow(p, gbc, row++, "DST Delta (min):", dstSp);
            addRow(p, gbc, row++, "DST Start Month (0=Off):", sMonSp);
            addRow(p, gbc, row++, "DST Start Week (-1=Last):", sWkSp);
            addRow(p, gbc, row++, "DST Start DoW/Day:", sDowSp);
            addRow(p, gbc, row++, "DST Start Hour:", sHrSp);
            addRow(p, gbc, row++, "DST End Month:", eMonSp);
            addRow(p, gbc, row++, "DST End Week (-1=Last):", eWkSp);
            addRow(p, gbc, row++, "DST End DoW/Day:", eDowSp);
            addRow(p, gbc, row++, "DST End Hour:", eHrSp);

            specificControls.put("TzStdOffsetMin", stdSp);
            specificControls.put("TzDstOffsetMin", dstSp);
            specificControls.put("TzDstStartMonth", sMonSp);
            specificControls.put("TzDstStartWeek", sWkSp);
            specificControls.put("TzDstStartDow", sDowSp);
            specificControls.put("TzDstStartHour", sHrSp);
            specificControls.put("TzDstEndMonth", eMonSp);
            specificControls.put("TzDstEndWeek", eWkSp);
            specificControls.put("TzDstEndDow", eDowSp);
            specificControls.put("TzDstEndHour", eHrSp);

            Runnable syncEditable = () -> {
                boolean custom = "Custom".equals(tzBox.getSelectedItem());
                for (JSpinner sp : List.of(stdSp, dstSp, sMonSp, sWkSp, sDowSp, sHrSp, eMonSp, eWkSp, eDowSp, eHrSp)) {
                    sp.setEnabled(custom);
                }
                if (!custom) {
                    cz.maramat.model.TimeZoneRule preset = cz.maramat.model.TimeZoneRule.PRESETS.getOrDefault(
                            String.valueOf(tzBox.getSelectedItem()), cz.maramat.model.TimeZoneRule.UTC);
                    stdSp.setValue(preset.stdOffsetMin());
                    dstSp.setValue(preset.dstOffsetMin());
                    sMonSp.setValue(preset.startMonth());
                    sWkSp.setValue(preset.startWeek());
                    sDowSp.setValue(preset.startDow());
                    sHrSp.setValue(preset.startHour());
                    eMonSp.setValue(preset.endMonth());
                    eWkSp.setValue(preset.endWeek());
                    eDowSp.setValue(preset.endDow());
                    eHrSp.setValue(preset.endHour());
                }
            };
            syncEditable.run();
            tzBox.addActionListener(ev -> syncEditable.run());
        }

        {
            Map<String, String> props = BlockParams.valuesWithDefaults(block);
            ParamEditors.Context ctx = new ParamEditors.Context(project, block,
                    BlockParams.pinUsage(project), this::currentParamValues);
            for (ParamSpec spec : BlockParams.specsFor(block)) {
                String k = spec.key();
                // The time zone section above edits these together.
                if (k.equals("TimeZone") || k.startsWith("Tz")) continue;
                String v = props.get(k);
                if (spec.kind() == ParamKind.LOOKUP_TABLE) {
                    JPanel lutPanel = new JPanel(new BorderLayout(6, 0));
                    JTextField summaryField = new JTextField(formatLutSummary(v), 18);
                    summaryField.setEditable(false);
                    lutPanel.putClientProperty("lutTableData", v != null ? v : "");
                    JButton editBtn = new JButton("Edit Table...");
                    editBtn.addActionListener(ev -> {
                        String curData = String.valueOf(lutPanel.getClientProperty("lutTableData"));
                        String updated = openLutTableDialog(curData);
                        if (updated != null) {
                            lutPanel.putClientProperty("lutTableData", updated);
                            summaryField.setText(formatLutSummary(updated));
                        }
                    });
                    lutPanel.add(summaryField, BorderLayout.CENTER);
                    lutPanel.add(editBtn, BorderLayout.EAST);
                    addRow(p, gbc, row++, spec.label() + ":", lutPanel);
                    specificControls.put(k, lutPanel);
                    continue;
                }
                ParamEditor ed = ParamEditors.create(spec, v, ctx);
                if (ed == null) continue;
                JComponent comp = ed.component();
                if (spec.kind() == ParamKind.ONE_WIRE_ROM && ed.control() instanceof JComboBox<?> romBox) {
                    JButton scanBtn = new JButton("Scan");
                    @SuppressWarnings("unchecked")
                    JComboBox<Object> rb = (JComboBox<Object>) romBox;
                    scanBtn.addActionListener(ev -> scanOneWireIntoCombo(rb));
                    JPanel romPanel = new JPanel(new BorderLayout(4, 0));
                    romPanel.add(comp, BorderLayout.CENTER);
                    romPanel.add(scanBtn, BorderLayout.EAST);
                    comp = romPanel;
                }
                addRow(p, gbc, row++, spec.label() + ":", comp);
                specificControls.put(k, ed.control());
                paramEditors.put(k, ed);
            }
            ParamEditors.link(paramEditors);
        }

        if (defId.startsWith("Visual.Vars.")
                && specificControls.get("InputType") instanceof JComboBox<?> inputBox) {
            Runnable syncXVarControls = () -> {
                String mode = String.valueOf(inputBox.getSelectedItem());
                boolean isSwitch = "Switch".equalsIgnoreCase(mode);
                boolean isSlider = "Slider".equalsIgnoreCase(mode);
                JComponent swComp = specificControls.get("SwitchMode");
                if (swComp != null) {
                    swComp.setEnabled(isSwitch);
                    swComp.setToolTipText(isSwitch ? "Toggle or Momentary push behavior" : "Only used in Switch input mode");
                }
                JComponent valAComp = specificControls.get("ValA");
                if (valAComp != null) {
                    valAComp.setEnabled(isSwitch || isSlider);
                    valAComp.setToolTipText(isSwitch ? "Value when OFF / Released" : (isSlider ? "Slider minimum value" : "Not used in Dialog mode"));
                }
                JComponent valBComp = specificControls.get("ValB");
                if (valBComp != null) {
                    valBComp.setEnabled(isSwitch || isSlider);
                    valBComp.setToolTipText(isSwitch ? "Value when ON / Pressed" : (isSlider ? "Slider maximum value" : "Not used in Dialog mode"));
                }
            };
            syncXVarControls.run();
            inputBox.addActionListener(ev -> syncXVarControls.run());
        }

        if (row == 0) {
            gbc.gridx = 0;
            gbc.gridy = 0;
            gbc.gridwidth = 2;
            JLabel noneLabel = new JLabel("Standard execution block.");
            noneLabel.setFont(noneLabel.getFont().deriveFont(Font.ITALIC));
            noneLabel.setForeground(new Color(0x66, 0x66, 0x66));
            p.add(noneLabel, gbc);
        }

        // Push rows to top
        gbc.gridx = 0;
        gbc.gridy = row + 1;
        gbc.weighty = 1.0;
        p.add(new JPanel(), gbc);
        return p;
    }

    private boolean readingParamValues;

    /**
     * Block parameters as the editors currently show them. An editor that asks for its siblings
     * while being read gets the stored values, which stops the lookup from going round in circles.
     */
    private Map<String, String> currentParamValues() {
        Map<String, String> m = BlockParams.valuesWithDefaults(block);
        if (readingParamValues) return m;
        readingParamValues = true;
        try {
            for (Map.Entry<String, ParamEditor> e : paramEditors.entrySet()) m.put(e.getKey(), e.getValue().value());
        } finally {
            readingParamValues = false;
        }
        return m;
    }

    private void scanOneWireIntoCombo(JComboBox<Object> romBox) {
        int dioPin = 13;
        JComponent pinComp = specificControls.get("OneWirePin");
        if (pinComp instanceof JComboBox<?> pb && pb.getSelectedItem() != null) {
            String digits = pb.getSelectedItem().toString().replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                try { dioPin = Integer.parseInt(digits); } catch (NumberFormatException ignored) {}
            }
        }
        Frame owner = cz.maramat.ui.AppFonts.resolveFrameOwner(this);
        if (!CommunicationDialog.ensureCommConfigured(owner, project)) {
            return;
        }

        try (cz.maramat.comm.MaraProtClient client = new cz.maramat.comm.MaraProtClient(
                CommunicationDialog.createConfiguredTransport(), CommunicationDialog.getConfiguredStationId())) {
            client.connect();
            client.authenticate(CommunicationDialog.getConfiguredPassword());
            java.util.List<String> roms = client.scanOneWireBus(dioPin);
            if (roms.isEmpty()) {
                JOptionPane.showMessageDialog(this, "No DS18B20 sensors found on DIO" + dioPin + ".", "1-Wire Bus Scan", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            Object cur = romBox.getEditor().getItem();
            romBox.removeAllItems();
            for (String r : roms) romBox.addItem(r);
            romBox.addItem("AUTO:0");
            romBox.addItem("AUTO:1");
            romBox.setSelectedItem(roms.getFirst());
            JOptionPane.showMessageDialog(this, "Found " + roms.size() + " DS18B20 sensor(s) on DIO" + dioPin + ".", "1-Wire Bus Scan", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Scan failed: " + ex.getMessage(), "1-Wire Bus Scan", JOptionPane.ERROR_MESSAGE);
        }
    }

    private JPanel buildMacroBoundaryPanel(boolean isMacroIn) {
        JPanel panel = new JPanel(new BorderLayout(4, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        JLabel title = new JLabel(isMacroIn
                ? "Macro Input Pins (exposed on left of Macro):"
                : "Macro Output Pins (exposed on right of Macro):");
        title.setFont(new Font("SansSerif", Font.BOLD, 11));
        panel.add(title, BorderLayout.NORTH);

        List<PinInstance> existingPins = isMacroIn ? block.getOutputs() : block.getInputs();
        macroPinsModel = new MacroPinsTableModel(existingPins, isMacroIn);
        JComboBox<DataType> dtCombo = new JComboBox<>(DataType.values());

        macroPinTable = new JTable(macroPinsModel) {
            @Override
            public TableCellEditor getCellEditor(int row, int column) {
                if (column == 1) {
                    return new DefaultCellEditor(dtCombo);
                }
                return super.getCellEditor(row, column);
            }
        };
        macroPinTable.setRowHeight(22);
        macroPinTable.setShowGrid(true);
        macroPinTable.setGridColor(new Color(0xDC, 0xDC, 0xDC));
        macroPinTable.getTableHeader().setReorderingAllowed(false);
        macroPinTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        JScrollPane scroll = new JScrollPane(macroPinTable);
        scroll.setPreferredSize(new Dimension(280, 150));
        panel.add(scroll, BorderLayout.CENTER);

        JPanel btnBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton addBtn = new JButton("+ Pin");
        JButton remBtn = new JButton("- Pin");
        JButton upBtn = new JButton("Up");
        JButton downBtn = new JButton("Down");

        for (JButton b : new JButton[]{addBtn, remBtn, upBtn, downBtn}) {
            b.setMargin(new Insets(2, 6, 2, 6));
            b.setFont(new Font("SansSerif", Font.PLAIN, 11));
            btnBar.add(b);
        }

        addBtn.addActionListener(e -> {
            if (macroPinTable.isEditing()) macroPinTable.getCellEditor().stopCellEditing();
            macroPinsModel.addPin();
            int last = macroPinsModel.getRowCount() - 1;
            if (last >= 0) macroPinTable.setRowSelectionInterval(last, last);
        });
        remBtn.addActionListener(e -> {
            if (macroPinTable.isEditing()) macroPinTable.getCellEditor().stopCellEditing();
            int sel = macroPinTable.getSelectedRow();
            macroPinsModel.removePin(sel);
            int rows = macroPinsModel.getRowCount();
            if (rows > 0) {
                int nextSel = Math.min(sel, rows - 1);
                if (nextSel >= 0) macroPinTable.setRowSelectionInterval(nextSel, nextSel);
            }
        });
        upBtn.addActionListener(e -> {
            if (macroPinTable.isEditing()) macroPinTable.getCellEditor().stopCellEditing();
            int sel = macroPinTable.getSelectedRow();
            if (macroPinsModel.movePin(sel, -1)) {
                macroPinTable.setRowSelectionInterval(sel - 1, sel - 1);
            }
        });
        downBtn.addActionListener(e -> {
            if (macroPinTable.isEditing()) macroPinTable.getCellEditor().stopCellEditing();
            int sel = macroPinTable.getSelectedRow();
            if (macroPinsModel.movePin(sel, 1)) {
                macroPinTable.setRowSelectionInterval(sel + 1, sel + 1);
            }
        });

        panel.add(btnBar, BorderLayout.SOUTH);
        return panel;
    }

    private void addRow(JPanel panel, GridBagConstraints gbc, int row, String labelText, JComponent comp) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        panel.add(new JLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(comp, gbc);
    }

    private void onConfirm() {
        if (propTable.isEditing()) {
            propTable.getCellEditor().stopCellEditing();
        }
        if (macroPinTable != null && macroPinTable.isEditing()) {
            macroPinTable.getCellEditor().stopCellEditing();
        }
        String trimmedName = editedName == null ? "" : editedName.trim();
        if (trimmedName.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Block Name cannot be empty.", "Validation Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        for (BlockInstance other : page.getBlocks()) {
            if (other != block && other.getName().equalsIgnoreCase(trimmedName)) {
                JOptionPane.showMessageDialog(this, "A block named '" + trimmedName + "' already exists on this page.", "Validation Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        if (editedOrder < 0) {
            JOptionPane.showMessageDialog(this, "Execution Order cannot be negative.", "Validation Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        Map<String, String> paramValues = currentParamValues();
        Map<String, String> original = BlockParams.valuesWithDefaults(block);
        Map<String, String> changedParams = new LinkedHashMap<>();
        List<String> paramErrors = new ArrayList<>();
        for (Map.Entry<String, ParamEditor> e : paramEditors.entrySet()) {
            ParamEditor ed = e.getValue();
            if (!ed.isEnabled()) continue;
            String val = ed.value();
            String err = BlockParams.validate(ed.spec(), val, paramValues);
            if (err != null) {
                paramErrors.add(ed.spec().label() + ": " + err);
                continue;
            }
            String canon = BlockParams.canonical(ed.spec(), val, paramValues);
            if (!canon.equals(BlockParams.canonical(ed.spec(), original.get(e.getKey()), original))) {
                changedParams.put(e.getKey(), canon);
            }
        }
        if (!paramErrors.isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", paramErrors), "Validation Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (macroPinsModel != null) {
            String err = macroPinsModel.validatePins();
            if (err != null) {
                JOptionPane.showMessageDialog(this, err, "Macro Pin Validation Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }

        block.setName(trimmedName);
        block.setThreadId(editedThread.getId());
        block.setOrder(editedOrder);
        block.setHeaderColor(editedColor);
        block.setDescription(editedDescription);

        // Apply macro pins if editing MacroIn or MacroOut
        if (macroPinsModel != null) {
            boolean isMacroIn = "Macro.MacroIn".equals(block.getDefinitionId());
            List<PinInstance> targetList = isMacroIn ? block.getOutputs() : block.getInputs();

            List<PinInstance> updatedPins = new ArrayList<>();
            List<MacroPinRow> rows = macroPinsModel.getRows();
            for (int i = 0; i < rows.size(); i++) {
                MacroPinRow r = rows.get(i);
                String name = r.name.trim();
                String shortName = name.length() > 3 ? name.substring(0, 3) : name;
                String defVal = r.defaultVal == null || r.defaultVal.isBlank() ? "0" : r.defaultVal.trim();
                try {
                    defVal = r.dataType.validateAndNormalizeConstant(defVal);
                } catch (IllegalArgumentException ex) {
                    defVal = "0";
                }
                PinInstance p = new PinInstance(shortName, name, r.dataType, !isMacroIn, defVal);
                updatedPins.add(p);
            }
            targetList.clear();
            targetList.addAll(updatedPins);

            int maxPinCount = updatedPins.size();
            if (isMacroIn) {
                page.getWires().removeIf(w -> w.getSourceBlockId().equals(block.getId()) && w.getSourcePinIndex() >= maxPinCount);
            } else {
                page.getWires().removeIf(w -> w.getTargetBlockId().equals(block.getId()) && w.getTargetPinIndex() >= maxPinCount);
            }
        }

        // Apply specific controls
        BlockParams.applyChanges(page, block, changedParams);
        for (Map.Entry<String, JComponent> entry : specificControls.entrySet()) {
            String key = entry.getKey();
            JComponent comp = entry.getValue();
            if (paramEditors.containsKey(key)) continue;
            if (key.equals("InputCount") && comp instanceof JSpinner sp) {
                int newCount = (Integer) sp.getValue();
                block.setVariableInputCount(newCount);
            } else if (key.equals("OutputCount") && comp instanceof JSpinner sp) {
                int newCount = (Integer) sp.getValue();
                block.configureDemuxOutputs(newCount);
                page.getWires().removeIf(w -> w.getSourceBlockId().equals(block.getId()) && w.getSourcePinIndex() >= newCount);
            } else if (key.equals("ModuloOut") && comp instanceof javax.swing.JCheckBox cb) {
                boolean enabled = cb.isSelected();
                block.setDivModuloOut(enabled);
                if (!enabled) {
                    page.getWires().removeIf(w -> w.getSourceBlockId().equals(block.getId()) && w.getSourcePinIndex() >= 2);
                }
            } else if (key.equals("DataType") && comp instanceof JComboBox<?> cb) {
                DataType dt = (DataType) cb.getSelectedItem();
                if (dt != null) {
                    block.setPrimaryDataType(dt);
                }
            } else if (comp instanceof JComboBox<?> cb) {
                Object sel = cb.isEditable() ? cb.getEditor().getItem() : cb.getSelectedItem();
                if (sel != null) {
                    String val = sel.toString().trim();
                    if (key.equals("Channel") && block.isIoRef()) {
                        block.setIoRefChannel(val);
                    } else if (key.equals("DeviceAddressHex") && ("Comm.I2C.TMP75".equals(block.getDefinitionId()) || "Comm.I2C.BME280".equals(block.getDefinitionId()) || "Comm.I2C.SHT40".equals(block.getDefinitionId()))) {
                        block.getCustomProperties().put(key, val.split("\\s+")[0]);
                    } else {
                        block.getCustomProperties().put(key, val);
                    }
                }
            } else if (comp instanceof JPanel pnl && pnl.getClientProperty("lutTableData") instanceof String lutData) {
                block.getCustomProperties().put(key, lutData);
            } else if (comp instanceof JPanel pnl && pnl.getClientProperty("digitCheckboxes") instanceof javax.swing.JCheckBox[] cbs) {
                StringBuilder sb = new StringBuilder(4);
                for (javax.swing.JCheckBox cb : cbs) {
                    sb.append(cb.isSelected() ? '1' : '0');
                }
                block.getCustomProperties().put(key, sb.toString());
            } else if (comp instanceof JSpinner sp) {
                block.getCustomProperties().put(key, String.valueOf(sp.getValue()));
            } else if (comp instanceof JTextField tf) {
                block.getCustomProperties().put(key, tf.getText().trim());
            }
        }

        if ("Main.System.SystemCmd".equals(block.getDefinitionId())) {
            block.syncSystemCmdVisualPin();
        }

        page.updateWiresForBlock(block);
        if (project != null && page.isMacro()) {
            BlockCatalog.syncMacrosFromProject(project);
        }
        confirmed = true;
        dispose();
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    private class StandardPropsTableModel extends AbstractTableModel {
        private final String[] propNames = {"Name", "ThreadId", "Order", "Color", "Description"};

        @Override
        public int getRowCount() {
            return propNames.length;
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Property" : "Value";
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 1;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            if (columnIndex == 0) return propNames[rowIndex];
            return switch (rowIndex) {
                case 0 -> editedName;
                case 1 -> editedThread;
                case 2 -> editedOrder;
                case 3 -> editedColor;
                case 4 -> editedDescription;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex != 1 || aValue == null) return;
            switch (rowIndex) {
                case 0 -> editedName = aValue.toString();
                case 1 -> {
                    if (aValue instanceof PlcThread pt) editedThread = pt;
                }
                case 2 -> {
                    try {
                        int v = Integer.parseInt(aValue.toString().trim());
                        if (v < 0) {
                            JOptionPane.showMessageDialog(ModulePropertiesDialog.this,
                                    "Order cannot be below 0.", "Invalid Order", JOptionPane.ERROR_MESSAGE);
                        } else {
                            editedOrder = v;
                        }
                    } catch (NumberFormatException ex) {
                        JOptionPane.showMessageDialog(ModulePropertiesDialog.this,
                                "Order must be a valid integer.", "Invalid Order", JOptionPane.ERROR_MESSAGE);
                    }
                }
                case 3 -> {
                    if (aValue instanceof HeaderColor hc) editedColor = hc;
                }
                case 4 -> editedDescription = aValue.toString();
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    private static class MacroPinRow {
        String name;
        DataType dataType;
        String defaultVal;

        MacroPinRow(String name, DataType dataType, String defaultVal) {
            this.name = name;
            this.dataType = dataType;
            this.defaultVal = defaultVal;
        }
    }

    private class MacroPinsTableModel extends AbstractTableModel {
        private final String[] cols = {"Pin Name", "Data Type", "Default"};
        private final List<MacroPinRow> rows = new ArrayList<>();
        private final boolean isMacroIn;

        MacroPinsTableModel(List<PinInstance> existingPins, boolean isMacroIn) {
            this.isMacroIn = isMacroIn;
            for (PinInstance p : existingPins) {
                String n = (p.getFullName() != null && !p.getFullName().isBlank()) ? p.getFullName() : p.getShortName();
                rows.add(new MacroPinRow(n, p.getDataType(), p.getConstantValue()));
            }
            if (rows.isEmpty()) {
                rows.add(new MacroPinRow(isMacroIn ? "X1" : "Y1", DataType.INT, "0"));
            }
        }

        List<MacroPinRow> getRows() {
            return rows;
        }

        void addPin() {
            String prefix = isMacroIn ? "X" : "Y";
            int idx = rows.size() + 1;
            String candidate = prefix + idx;
            while (containsName(candidate)) {
                idx++;
                candidate = prefix + idx;
            }
            rows.add(new MacroPinRow(candidate, DataType.INT, "0"));
            fireTableRowsInserted(rows.size() - 1, rows.size() - 1);
        }

        private boolean containsName(String name) {
            for (MacroPinRow r : rows) {
                if (r.name != null && r.name.equalsIgnoreCase(name)) return true;
            }
            return false;
        }

        void removePin(int idx) {
            if (rows.size() <= 1) {
                JOptionPane.showMessageDialog(ModulePropertiesDialog.this,
                        "A Macro boundary block must have at least 1 pin.",
                        "Cannot Remove Pin", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (idx >= 0 && idx < rows.size()) {
                rows.remove(idx);
                fireTableRowsDeleted(idx, idx);
            }
        }

        boolean movePin(int idx, int delta) {
            int target = idx + delta;
            if (idx < 0 || idx >= rows.size() || target < 0 || target >= rows.size()) {
                return false;
            }
            MacroPinRow tmp = rows.get(idx);
            rows.set(idx, rows.get(target));
            rows.set(target, tmp);
            fireTableRowsUpdated(Math.min(idx, target), Math.max(idx, target));
            return true;
        }

        String validatePins() {
            if (rows.isEmpty()) {
                return "At least one pin is required.";
            }
            for (int i = 0; i < rows.size(); i++) {
                MacroPinRow r = rows.get(i);
                String n = r.name == null ? "" : r.name.trim();
                if (n.isEmpty()) {
                    return "Pin name on row " + (i + 1) + " cannot be empty.";
                }
                if (n.equalsIgnoreCase("En")) {
                    return "Pin name 'En' is reserved for the Macro execution enable input.";
                }
                for (int j = i + 1; j < rows.size(); j++) {
                    if (n.equalsIgnoreCase(rows.get(j).name.trim())) {
                        return "Duplicate pin name '" + n + "'.";
                    }
                }
            }
            return null;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int column) {
            return cols[column];
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            MacroPinRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.name;
                case 1 -> r.dataType;
                case 2 -> r.defaultVal;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (aValue == null || rowIndex < 0 || rowIndex >= rows.size()) return;
            MacroPinRow r = rows.get(rowIndex);
            switch (columnIndex) {
                case 0 -> r.name = aValue.toString().trim();
                case 1 -> {
                    if (aValue instanceof DataType dt) r.dataType = dt;
                }
                case 2 -> r.defaultVal = aValue.toString().trim();
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    private static String formatLutSummary(String rawData) {
        if (rawData == null || rawData.isBlank()) return "0 entries";
        String[] parts = rawData.split("[,;\\n]+");
        int count = 0;
        for (String p : parts) {
            if (p.contains("=") || p.contains(":")) count++;
        }
        return count + (count == 1 ? " entry" : " entries");
    }

    private String openLutTableDialog(String currentData) {
        javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(
                new String[]{"X (Input)", "Y (Output)"}, 0
        );
        if (currentData != null && !currentData.isBlank()) {
            for (String tok : currentData.split("[,;\\n]+")) {
                String t = tok.trim();
                int eq = t.indexOf('=');
                if (eq < 0) eq = t.indexOf(':');
                if (eq > 0 && eq < t.length() - 1) {
                    model.addRow(new Object[]{t.substring(0, eq).trim(), t.substring(eq + 1).trim()});
                }
            }
        }
        javax.swing.JTable table = new javax.swing.JTable(model);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setRowHeight(24);

        JDialog dlg = new JDialog(this, "Edit Lookup Table (LUT)", true);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(new javax.swing.JScrollPane(table), BorderLayout.CENTER);

        JPanel rowBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton addBtn = new JButton("+ Row");
        addBtn.addActionListener(e -> model.addRow(new Object[]{"0", "0"}));
        JButton delBtn = new JButton("- Remove");
        delBtn.addActionListener(e -> {
            int sel = table.getSelectedRow();
            if (sel >= 0) model.removeRow(sel);
        });
        JButton segBtn = new JButton("7-Seg Preset (0-9)");
        segBtn.addActionListener(e -> {
            model.setRowCount(0);
            int[] seg = {63, 6, 91, 79, 102, 109, 125, 7, 127, 111};
            for (int i = 0; i < seg.length; i++) {
                model.addRow(new Object[]{Integer.toString(i), Integer.toString(seg[i])});
            }
        });
        rowBtns.add(addBtn);
        rowBtns.add(delBtn);
        rowBtns.add(segBtn);

        final String[] result = {null};
        JPanel okCancel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton okBtn = new JButton("OK");
        okBtn.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            StringBuilder sb = new StringBuilder();
            for (int r = 0; r < model.getRowCount(); r++) {
                String xs = String.valueOf(model.getValueAt(r, 0)).trim();
                String ys = String.valueOf(model.getValueAt(r, 1)).trim();
                try {
                    Double.parseDouble(xs);
                    Double.parseDouble(ys);
                    if (!sb.isEmpty()) sb.append(", ");
                    sb.append(xs).append("=").append(ys);
                } catch (NumberFormatException ignored) {}
            }
            result[0] = sb.toString();
            dlg.dispose();
        });
        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> dlg.dispose());
        okCancel.add(okBtn);
        okCancel.add(cancelBtn);

        JPanel south = new JPanel(new BorderLayout());
        south.add(rowBtns, BorderLayout.WEST);
        south.add(okCancel, BorderLayout.EAST);
        root.add(south, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setSize(460, 340);
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        return result[0];
    }
}
