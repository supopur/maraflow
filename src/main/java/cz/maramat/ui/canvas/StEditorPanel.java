package cz.maramat.ui.canvas;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockDefinition;
import cz.maramat.model.DataType;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.settings.AppSettings;
import cz.maramat.sim.StDeclarationSync;
import cz.maramat.sim.StInterpreter;
import cz.maramat.sim.StLanguageServer;
import cz.maramat.ui.AppFonts;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JWindow;
import javax.swing.KeyStroke;
import cz.maramat.ui.input.Keymap;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.ToolTipManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.UndoManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Split-pane IEC 61131-3 Structured Text (ST) Editor:
 * - Top pane: Variable / Macro Pin Declaration Table (VAR_INPUT, VAR_OUTPUT, VAR, VAR_TEMP)
 * - Bottom pane: Monospaced ST Code Editor with line numbers, syntax highlighting, and live syntax diagnostics.
 */
public class StEditorPanel extends JPanel {

    private static final Set<String> ST_KEYWORDS = Set.of(
            "IF", "THEN", "ELSIF", "ELSEIF", "ELSE", "END_IF", "ENDIF",
            "CASE", "OF", "END_CASE", "ENDCASE",
            "FOR", "TO", "BY", "DO", "END_FOR", "ENDFOR",
            "WHILE", "END_WHILE", "ENDWHILE",
            "REPEAT", "UNTIL", "END_REPEAT", "ENDREPEAT",
            "EXIT", "RETURN", "AND", "OR", "XOR", "NOT", "MOD", "TRUE", "FALSE",
            "VAR", "VAR_INPUT", "VAR_OUTPUT", "VAR_TEMP", "END_VAR",
            "BOOL", "INT", "LONG", "FLOAT", "REAL", "DINT", "LINT"
    );

    private static final Set<String> ST_FUNCTIONS = Set.of(
            "ABS", "SQRT", "SIN", "COS", "TAN", "TRUNC", "ROUND",
            "INT_TO_FLOAT", "INT_TO_REAL", "FLOAT_TO_INT", "REAL_TO_INT",
            "BOOL_TO_INT", "INT_TO_BOOL", "MIN", "MAX", "LIMIT", "CLAMP", "SEL",
            "RANDOM", "RND", "SINGLEPULSE", "ONESHOT", "COUNTER", "CNTR"
    );

    private static final Pattern HW_IO_PATTERN = Pattern.compile("(?:DI|DO|AI|AO|PWM|M)\\d+|REG_\\d+");

    private static final Pattern TOKEN_PATTERN = Pattern.compile(
            "(//[^\\n]*)|(\\(\\*[\\s\\S]*?\\*\\))|(/\\*[\\s\\S]*?\\*/)|(\\b(?:16#[0-9A-Fa-f_]+|2#[01_]+|\\d+(?:\\.\\d+)?)\\b)|(\\b[A-Za-z_][A-Za-z0-9_]*\\b)"
    );

    private Project project;
    private Page page;
    private final Runnable onStateChanged;

    private final VarTableModel varTableModel = new VarTableModel();
    private final JTable varTable = new JTable(varTableModel);
    private final JComboBox<String> threadCombo = new JComboBox<>(new String[]{
            "T:1 (1000 ms)", "T:2 (100 ms)", "T:3 (20 ms)", "T:4 (5 ms Fast)", "T:5 (Idle Task)"
    });
    private final JSpinner orderSpinner = new JSpinner(new SpinnerNumberModel(10, 0, 9999, 10));

    // ST Language Server State
    private final List<StLanguageServer.Diagnostic> diagnostics = new ArrayList<>();
    private final List<Object> diagnosticHighlights = new ArrayList<>();
    private final Highlighter.HighlightPainter errorPainter = new SquigglyUnderlinePainter(new Color(0xD3, 0x2F, 0x2F));
    private final Highlighter.HighlightPainter warningPainter = new SquigglyUnderlinePainter(new Color(0xF5, 0x7C, 0x00));

    private JWindow completionWindow;
    private JScrollPane completionScroll;
    private JList<StLanguageServer.CompletionItem> completionList;
    private DefaultListModel<StLanguageServer.CompletionItem> completionModel;
    private final Timer completionDebounce = new Timer(150, e -> triggerCompletion());
    private final Timer stateChangedDebounce = new Timer(250, e -> fireStateChanged());
    /** Document range edited since the last highlight pass; restyling covers only these lines. */
    private int dirtyFrom = Integer.MAX_VALUE;
    private int dirtyTo = -1;
    private boolean fullHighlight = true;
    private Consumer<String> macroNavigator;

    private final JTextPane codePane = new JTextPane();
    private final LineNumberGutter gutter = new LineNumberGutter(codePane);
    private final JLabel statusLabel = new JLabel("ST Syntax OK");
    private final JSplitPane splitPane;

    // Find & Replace in ST
    private JPanel findBar;
    private JPanel replaceRow;
    private final JTextField findField = new JTextField(16);
    private final JTextField replaceField = new JTextField(16);
    private final JCheckBox caseCheck = new JCheckBox("Match Case");
    private final JLabel findMatchesLabel = new JLabel("0 of 0");
    private final List<int[]> currentMatches = new ArrayList<>();
    private int currentMatchIndex = -1;
    private final Highlighter.HighlightPainter matchPainter = new DefaultHighlighter.DefaultHighlightPainter(new Color(255, 255, 140));
    private final Highlighter.HighlightPainter currentMatchPainter = new DefaultHighlighter.DefaultHighlightPainter(new Color(255, 160, 50));

    private boolean suppressEvents = false;
    private boolean highlighting = false;
    private final UndoManager stUndoManager = new UndoManager();
    /** Collects the edits of one line operation, such as commenting lines, into one undo step. */
    private javax.swing.undo.CompoundEdit groupEdit;
    private final Timer highlightDebounce;

    private final Style styleDefault;
    private final Style styleKeyword;
    private final Style styleFunction;
    private final Style styleComment;
    private final Style styleNumber;
    private final Style styleHardwareIo;

    public StEditorPanel(Project project, Page page, Runnable onStateChanged) {
        super(new BorderLayout());
        this.project = project;
        this.page = page;
        this.onStateChanged = onStateChanged;

        // Configure Styles
        StyledDocument doc = codePane.getStyledDocument();
        styleDefault = codePane.addStyle("default", null);
        styleKeyword = codePane.addStyle("keyword", null);
        styleFunction = codePane.addStyle("function", null);
        styleComment = codePane.addStyle("comment", null);
        styleNumber = codePane.addStyle("number", null);
        styleHardwareIo = codePane.addStyle("hwio", null);
        applySyntaxStyles();

        // 1. Top Panel: Variable Declaration Table
        JPanel topPanel = buildVariableDeclarationPanel();

        // 2. Bottom Panel: Monospaced ST Code Editor
        JPanel bottomPanel = buildCodeEditorPanel();
        applyThemeColors();

        splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topPanel, bottomPanel);
        splitPane.setDividerSize(6);
        splitPane.setDividerLocation(AppFonts.scaled(190));
        splitPane.setResizeWeight(0.28);
        splitPane.setBorder(null);
        add(splitPane, BorderLayout.CENTER);

        highlightDebounce = new Timer(120, e -> {
            applySyntaxHighlighting();
            validateStCode();
        });
        highlightDebounce.setRepeats(false);
        stateChangedDebounce.setRepeats(false);

        doc.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markDirty(e.getOffset(), e.getOffset() + e.getLength());
                onCodeEdited();
                completionAfterEdit(e, true);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markDirty(e.getOffset(), e.getOffset());
                onCodeEdited();
                completionAfterEdit(e, false);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {}
        });

        doc.addUndoableEditListener(e -> {
            if (!suppressEvents && !highlighting) {
                if (groupEdit != null) groupEdit.addEdit(e.getEdit());
                else stUndoManager.addEdit(e.getEdit());
            }
        });

        Keymap km = Keymap.get();
        km.bind(codePane, JComponent.WHEN_FOCUSED, "edit.undo", this::undo);
        km.bind(codePane, JComponent.WHEN_FOCUSED, "edit.redo", this::redo);
        km.bind(codePane, JComponent.WHEN_FOCUSED, "edit.find", () -> openFindBar(false));
        km.bind(codePane, JComponent.WHEN_FOCUSED, "st.replace", () -> openFindBar(true));
        km.bind(codePane, JComponent.WHEN_FOCUSED, "st.format", this::actionFormatCode);
        km.bind(codePane, JComponent.WHEN_FOCUSED, "st.complete", this::triggerCompletion);
        km.bind(codePane, JComponent.WHEN_FOCUSED, "st.comment", this::toggleLineComments);
        km.bind(codePane, JComponent.WHEN_FOCUSED, "st.declaration", () -> {
            String token = extractTokenAtOffset(codePane.getText(), codePane.getCaretPosition());
            if (token != null && !token.isBlank()) jumpToDeclaration(token.trim());
        });

        completionDebounce.setRepeats(false);
        // Close suggestions whenever the editor stops being visible (tab switch ST -> FBD/LD) or loses focus
        addHierarchyListener(ev -> {
            if ((ev.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && !isShowing()) {
                hideCompletionPopup();
            }
        });
        codePane.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent ev) {
                hideCompletionPopup();
            }
        });
        Thread warm = new Thread(StLanguageServer::warmUp, "st-completion-warmup");
        warm.setDaemon(true);
        warm.start();

        codePane.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (completionWindow != null && completionWindow.isVisible()) {
                    if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                        if (completionModel != null && !completionModel.isEmpty()) {
                            if (completionList.getSelectedIndex() >= completionModel.size() - 1) {
                                loadMoreCompletions(COMPLETION_CHUNK);
                            }
                            int idx = (completionList.getSelectedIndex() + 1) % completionModel.size();
                            completionList.setSelectedIndex(idx);
                            completionList.ensureIndexIsVisible(idx);
                        }
                        e.consume();
                        return;
                    } else if (e.getKeyCode() == KeyEvent.VK_UP) {
                        if (completionModel != null && !completionModel.isEmpty()) {
                            if (completionList.getSelectedIndex() <= 0) {
                                loadMoreCompletions(Integer.MAX_VALUE); // wrap to the very end
                            }
                            int idx = (completionList.getSelectedIndex() - 1 + completionModel.size()) % completionModel.size();
                            completionList.setSelectedIndex(idx);
                            completionList.ensureIndexIsVisible(idx);
                        }
                        e.consume();
                        return;
                    } else if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_TAB) {
                        // A word typed out in full needs no completion: Enter starts the next line.
                        if (e.getKeyCode() == KeyEvent.VK_ENTER && typedWordMatchesSelection()) {
                            hideCompletionPopup();
                            insertNewlineWithIndent();
                            e.consume();
                            return;
                        }
                        insertSelectedCompletion();
                        e.consume();
                        return;
                    } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                        hideCompletionPopup();
                        e.consume();
                        return;
                    } else if (e.getKeyCode() == KeyEvent.VK_SPACE) {
                        hideCompletionPopup();
                        return; // Let space pass through to document
                    }
                }

                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    completionDebounce.stop();
                }
                if (e.getKeyCode() == KeyEvent.VK_ENTER && e.getModifiersEx() == 0) {
                    insertNewlineWithIndent();
                    e.consume();
                    return;
                }

                if (e.getKeyCode() == KeyEvent.VK_TAB && !e.isControlDown() && !e.isMetaDown() && !e.isAltDown()) {
                    if (e.isShiftDown()) outdentLines();
                    else indentAtCaret();
                    e.consume();
                }
            }
        });

        ToolTipManager.sharedInstance().registerComponent(codePane);
        codePane.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                if (page == null) return;
                try {
                    int offset = codePane.viewToModel2D(e.getPoint());
                    String token = extractTokenAtOffset(codePane.getText(), offset);

                    boolean isJumpModifier = e.isControlDown() || e.isMetaDown();
                    if (isJumpModifier && isDeclarationTarget(token)) {
                        codePane.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    } else {
                        codePane.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                    }

                    String doc = StLanguageServer.getHoverDoc(token, page.getStVariables(), project);
                    codePane.setToolTipText(doc);
                } catch (Exception ignored) {
                    codePane.setToolTipText(null);
                    codePane.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                }
            }
        });

        codePane.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                hideCompletionPopup();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 1 && (e.isControlDown() || e.isMetaDown())) {
                    try {
                        int offset = codePane.viewToModel2D(e.getPoint());
                        String token = extractTokenAtOffset(codePane.getText(), offset);
                        if (token != null && !token.isBlank()) {
                            jumpToDeclaration(token.trim());
                        }
                    } catch (Exception ignored) {}
                }
            }
        });

        km.bind(this, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, "edit.find", () -> openFindBar(false));

        setupDropTarget();
        setPage(project, page);
    }

    private JPanel varPanel;
    private JPanel varBar;
    private JPanel codePanel;
    private JPanel codeBar;
    private JPanel footerPanel;

    private JPanel buildVariableDeclarationPanel() {
        varPanel = new JPanel(new BorderLayout(0, 2));
        varPanel.setBorder(BorderFactory.createEmptyBorder(3, 4, 2, 4));

        // Toolbar above Variable Table
        varBar = new JPanel(new BorderLayout(6, 0));
        varBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)
        ));

        JPanel leftControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftControls.setOpaque(false);

        JButton addVarBtn = createBarButton("+ Variable", "Add local variable or Macro input/output pin");
        addVarBtn.addActionListener(e -> addVariableRow());
        leftControls.add(addVarBtn);

        JButton delVarBtn = createBarButton("- Variable", "Remove selected variable declaration");
        delVarBtn.addActionListener(e -> removeSelectedVariableRow());
        leftControls.add(delVarBtn);

        JButton upBtn = createBarButton("Up", "Move variable up");
        upBtn.addActionListener(e -> moveSelectedVariable(-1));
        leftControls.add(upBtn);

        JButton downBtn = createBarButton("Down", "Move variable down");
        downBtn.addActionListener(e -> moveSelectedVariable(1));
        leftControls.add(downBtn);

        varBar.add(leftControls, BorderLayout.WEST);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.setOpaque(false);
        JLabel thLbl = new JLabel("Thread:");
        thLbl.setFont(AppFonts.uiPlain());
        rightControls.add(thLbl);

        threadCombo.setFont(AppFonts.uiPlain());
        threadCombo.addActionListener(e -> {
            if (!suppressEvents && page != null) {
                page.setStThreadId(threadCombo.getSelectedIndex() + 1);
                if (project != null) project.setDirty(true);
                if (onStateChanged != null) onStateChanged.run();
            }
        });
        rightControls.add(threadCombo);

        JLabel ordLbl = new JLabel("Order:");
        ordLbl.setFont(AppFonts.uiPlain());
        rightControls.add(ordLbl);

        orderSpinner.setFont(AppFonts.uiPlain());
        orderSpinner.setPreferredSize(new Dimension(AppFonts.scaled(68), AppFonts.scaled(22)));
        orderSpinner.addChangeListener(e -> {
            if (!suppressEvents && page != null) {
                page.setStOrder(((Number) orderSpinner.getValue()).intValue());
                if (project != null) project.setDirty(true);
                if (onStateChanged != null) onStateChanged.run();
            }
        });
        rightControls.add(orderSpinner);

        varBar.add(rightControls, BorderLayout.EAST);
        varPanel.add(varBar, BorderLayout.NORTH);

        // Configure JTable
        varTable.setFont(AppFonts.uiPlain());
        varTable.getTableHeader().setFont(AppFonts.uiBold());
        varTable.setRowHeight(AppFonts.scaled(21));
        varTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        varTable.setGridColor(new Color(0xC8, 0xCC, 0xD2));
        varTable.setShowGrid(true);

        JComboBox<StVariable.Scope> scopeEditor = new JComboBox<>(StVariable.Scope.values());
        scopeEditor.setFont(AppFonts.uiPlain());
        varTable.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(scopeEditor));

        JComboBox<DataType> typeEditor = new JComboBox<>(DataType.values());
        typeEditor.setFont(AppFonts.uiPlain());
        varTable.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(typeEditor));

        varTable.getColumnModel().getColumn(0).setPreferredWidth(AppFonts.scaled(115));
        varTable.getColumnModel().getColumn(1).setPreferredWidth(AppFonts.scaled(140));
        varTable.getColumnModel().getColumn(2).setPreferredWidth(AppFonts.scaled(85));
        varTable.getColumnModel().getColumn(3).setPreferredWidth(AppFonts.scaled(95));
        varTable.getColumnModel().getColumn(4).setPreferredWidth(AppFonts.scaled(110));
        varTable.getColumnModel().getColumn(5).setPreferredWidth(AppFonts.scaled(280));

        // Custom cell renderer for Runtime Value column
        varTable.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                c.setFont(AppFonts.canvasMonoBold(11f));
                if (!isSelected) {
                    boolean dark = AppSettings.get().isDarkMode();
                    c.setBackground(dark ? new Color(0x1E, 0x2B, 0x22) : new Color(0xF0, 0xF6, 0xEC));
                    c.setForeground(dark ? new Color(0x81, 0xC7, 0x84) : new Color(0x0B, 0x5E, 0x20));
                }
                return c;
            }
        });

        JScrollPane tableScroll = new JScrollPane(varTable);
        tableScroll.setBorder(BorderFactory.createLoweredBevelBorder());
        varPanel.add(tableScroll, BorderLayout.CENTER);

        return varPanel;
    }

    private JPanel buildCodeEditorPanel() {
        codePanel = new JPanel(new BorderLayout(0, 2));
        codePanel.setBorder(BorderFactory.createEmptyBorder(2, 4, 4, 4));

        // Code Editor Snippet & Validation Bar
        codeBar = new JPanel(new BorderLayout(6, 0));
        codeBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)
        ));

        JPanel snippetPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        snippetPanel.setOpaque(false);

        JLabel stTitle = new JLabel("Structured Text:");
        stTitle.setFont(AppFonts.uiBold());
        snippetPanel.add(stTitle);

        JButton ifBtn = createBarButton("+ IF..THEN", "Insert IF / ELSE / END_IF statement");
        ifBtn.addActionListener(e -> insertSnippet("IF DI0 THEN\n    DO0 := TRUE;\nELSE\n    DO0 := FALSE;\nEND_IF;\n"));
        snippetPanel.add(ifBtn);

        JButton caseBtn = createBarButton("+ CASE", "Insert CASE / OF / END_CASE statement");
        caseBtn.addActionListener(e -> insertSnippet("CASE State OF\n    0:\n        DO0 := FALSE;\n    1:\n        DO0 := TRUE;\n    ELSE\n        DO0 := FALSE;\nEND_CASE;\n"));
        snippetPanel.add(caseBtn);

        JButton forBtn = createBarButton("+ FOR", "Insert bounded FOR / TO / DO / END_FOR loop");
        forBtn.addActionListener(e -> insertSnippet("FOR i := 0 TO 7 DO\n    REG_0 := REG_0 + 1;\nEND_FOR;\n"));
        snippetPanel.add(forBtn);

        JButton checkBtn = createBarButton("Check Syntax", "Validate ST syntax now");
        checkBtn.addActionListener(e -> validateStCode());
        snippetPanel.add(checkBtn);

        JButton formatBtn = createBarButton("Format", null);
        Keymap.get().tooltip(formatBtn, "Format the code", "st.format");
        formatBtn.addActionListener(e -> actionFormatCode());
        snippetPanel.add(formatBtn);

        JButton findBtn = createBarButton("Find...", null);
        Keymap.get().tooltip(findBtn, "Find and replace", "edit.find");
        findBtn.addActionListener(e -> openFindBar(false));
        snippetPanel.add(findBtn);

        codeBar.add(snippetPanel, BorderLayout.WEST);

        codePanel.add(codeBar, BorderLayout.NORTH);

        codePane.setFont(AppFonts.canvasMono(AppSettings.get().getStFontSize()));
        AppSettings.get().addChangeListener(() -> {
            float size = AppSettings.get().getStFontSize();
            if (codePane.getFont().getSize2D() != size) {
                codePane.setFont(AppFonts.canvasMono(size));
                gutter.revalidate();
                gutter.repaint();
            }
        });
        boolean dark = AppSettings.get().isDarkMode();
        codePane.setBackground(cz.maramat.ui.EditorBackground.color(dark));
        codePane.setForeground(dark ? new Color(0xF5, 0xF7, 0xFA) : new Color(0x14, 0x18, 0x1F));
        codePane.setCaretColor(dark ? Color.WHITE : Color.BLACK);

        JScrollPane codeScroll = new JScrollPane(codePane);
        codeScroll.setRowHeaderView(gutter);
        codeScroll.setBorder(BorderFactory.createLoweredBevelBorder());

        findBar = buildFindBar();

        JPanel editorWithFind = new JPanel(new BorderLayout());
        editorWithFind.add(findBar, BorderLayout.NORTH);
        editorWithFind.add(codeScroll, BorderLayout.CENTER);
        codePanel.add(editorWithFind, BorderLayout.CENTER);

        // Status / Diagnostic Footer
        footerPanel = new JPanel(new BorderLayout(8, 0));
        footerPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLoweredBevelBorder(),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)
        ));
        statusLabel.setFont(AppFonts.uiBold());
        statusLabel.setForeground(dark ? new Color(0x81, 0xC7, 0x84) : new Color(0x1B, 0x5E, 0x20));
        footerPanel.add(statusLabel, BorderLayout.CENTER);
        codePanel.add(footerPanel, BorderLayout.SOUTH);

        return codePanel;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (codePane != null) {
            applySyntaxStyles();
            applyThemeColors();
            if (highlightDebounce != null) {
                fullHighlight = true;
                highlightDebounce.restart();
            }
        }
    }

    private void applySyntaxStyles() {
        boolean dark = AppSettings.get().isDarkMode();
        StyleConstants.setForeground(styleDefault, dark ? new Color(0xF5, 0xF7, 0xFA) : new Color(0x14, 0x18, 0x1F));

        StyleConstants.setForeground(styleKeyword, dark ? new Color(0x64, 0xB5, 0xF6) : new Color(0x00, 0x33, 0x99));
        StyleConstants.setBold(styleKeyword, true);

        StyleConstants.setForeground(styleFunction, dark ? new Color(0x4D, 0xD0, 0xE1) : new Color(0x00, 0x66, 0x77));
        StyleConstants.setBold(styleFunction, true);

        StyleConstants.setForeground(styleComment, dark ? new Color(0x81, 0xC7, 0x84) : new Color(0x2E, 0x7D, 0x32));
        StyleConstants.setItalic(styleComment, true);

        StyleConstants.setForeground(styleNumber, dark ? new Color(0xCE, 0x93, 0xD8) : new Color(0x7B, 0x1F, 0xA2));

        StyleConstants.setForeground(styleHardwareIo, dark ? new Color(0xFF, 0xB7, 0x4D) : new Color(0x9A, 0x34, 0x12));
        StyleConstants.setBold(styleHardwareIo, true);
    }

    private void applyThemeColors() {
        boolean dark = AppSettings.get().isDarkMode();
        Color panelBg = dark ? new Color(0x23, 0x26, 0x2B) : new Color(0xEC, 0xEC, 0xEC);
        Color barBg = dark ? new Color(0x2A, 0x2E, 0x35) : new Color(0xE4, 0xE6, 0xEA);
        setBackground(panelBg);
        if (varPanel != null) varPanel.setBackground(panelBg);
        if (varBar != null) varBar.setBackground(barBg);
        if (codePanel != null) codePanel.setBackground(panelBg);
        if (codeBar != null) codeBar.setBackground(barBg);
        if (footerPanel != null) footerPanel.setBackground(dark ? new Color(0x23, 0x26, 0x2B) : new Color(0xE8, 0xEA, 0xEE));
        if (varTable != null) {
            varTable.setGridColor(dark ? new Color(0x3A, 0x3F, 0x48) : new Color(0xC8, 0xCC, 0xD2));
        }
        if (codePane != null) {
            codePane.setBackground(cz.maramat.ui.EditorBackground.color(dark));
            codePane.setForeground(dark ? new Color(0xF5, 0xF7, 0xFA) : new Color(0x14, 0x18, 0x1F));
            codePane.setCaretColor(dark ? Color.WHITE : Color.BLACK);
        }
        if (findBar != null) {
            findBar.setBackground(dark ? new Color(0x23, 0x26, 0x2B) : new Color(0xF3, 0xF5, 0xF8));
        }
        if (findMatchesLabel != null) {
            findMatchesLabel.setForeground(dark ? new Color(0xD8, 0xDE, 0xE9) : new Color(0x40, 0x45, 0x50));
        }
    }

    private JPanel buildFindBar() {
        JPanel bar = new JPanel(new BorderLayout(4, 2));
        boolean dark = AppSettings.get().isDarkMode();
        bar.setBackground(dark ? new Color(0x23, 0x26, 0x2B) : new Color(0xF3, 0xF5, 0xF8));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, dark ? new Color(0x45, 0x4B, 0x54) : new Color(0xBB, 0xC4, 0xD0)),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)
        ));

        JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        topRow.setOpaque(false);

        JLabel findLbl = new JLabel("Find:");
        findLbl.setFont(AppFonts.uiBold());
        topRow.add(findLbl);

        findField.setFont(AppFonts.canvasMono(12f));
        topRow.add(findField);

        JButton prevBtn = new JButton("▲");
        prevBtn.setMargin(new Insets(1, 4, 1, 4));
        prevBtn.setToolTipText("Previous Match   " + cz.maramat.ui.input.Platform.text(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK)));
        prevBtn.addActionListener(e -> findPrev());
        topRow.add(prevBtn);

        JButton nextBtn = new JButton("▼");
        nextBtn.setMargin(new Insets(1, 4, 1, 4));
        nextBtn.setToolTipText("Next Match (Enter)");
        nextBtn.addActionListener(e -> findNext());
        topRow.add(nextBtn);

        caseCheck.setFont(AppFonts.uiSmall());
        caseCheck.setOpaque(false);
        caseCheck.addActionListener(e -> searchMatches(true));
        topRow.add(caseCheck);

        findMatchesLabel.setFont(AppFonts.uiSmall());
        findMatchesLabel.setForeground(new Color(0x40, 0x45, 0x50));
        topRow.add(findMatchesLabel);

        replaceRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        replaceRow.setOpaque(false);

        JLabel repLbl = new JLabel("Replace:");
        repLbl.setFont(AppFonts.uiBold());
        replaceRow.add(repLbl);

        replaceField.setFont(AppFonts.canvasMono(12f));
        replaceRow.add(replaceField);

        JButton repBtn = new JButton("Replace");
        repBtn.setFont(AppFonts.uiPlain());
        repBtn.setMargin(new Insets(1, 6, 1, 6));
        repBtn.addActionListener(e -> replaceCurrentAndNext());
        replaceRow.add(repBtn);

        JButton repAllBtn = new JButton("Replace All");
        repAllBtn.setFont(AppFonts.uiPlain());
        repAllBtn.setMargin(new Insets(1, 6, 1, 6));
        repAllBtn.addActionListener(e -> replaceAll());
        replaceRow.add(repAllBtn);

        JButton toggleReplaceBtn = new JButton("Replace ▾");
        toggleReplaceBtn.setFont(AppFonts.uiSmall());
        toggleReplaceBtn.setMargin(new Insets(1, 4, 1, 4));
        toggleReplaceBtn.addActionListener(e -> {
            replaceRow.setVisible(!replaceRow.isVisible());
            revalidate();
            repaint();
        });
        topRow.add(toggleReplaceBtn);

        JButton closeBtn = new JButton("✕");
        closeBtn.setFont(AppFonts.uiBold());
        closeBtn.setMargin(new Insets(1, 4, 1, 4));
        closeBtn.setToolTipText("Close Find Bar (Escape)");
        closeBtn.addActionListener(e -> closeFindBar());

        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 1));
        rightPanel.setOpaque(false);
        rightPanel.add(closeBtn);

        JPanel mainFindContainer = new JPanel(new BorderLayout());
        mainFindContainer.setOpaque(false);
        mainFindContainer.add(topRow, BorderLayout.WEST);
        mainFindContainer.add(rightPanel, BorderLayout.EAST);

        bar.add(mainFindContainer, BorderLayout.NORTH);
        bar.add(replaceRow, BorderLayout.SOUTH);
        replaceRow.setVisible(false);

        findField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { searchMatches(true); }
            @Override
            public void removeUpdate(DocumentEvent e) { searchMatches(true); }
            @Override
            public void changedUpdate(DocumentEvent e) { searchMatches(true); }
        });

        findField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (e.isShiftDown()) findPrev();
                    else findNext();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    closeFindBar();
                    e.consume();
                }
            }
        });

        replaceField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    replaceCurrentAndNext();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    closeFindBar();
                    e.consume();
                }
            }
        });

        bar.setVisible(false);
        return bar;
    }

    public void openFindBar(boolean showReplace) {
        String selected = codePane.getSelectedText();
        if (selected != null && !selected.isBlank() && !selected.contains("\n")) {
            findField.setText(selected);
        }
        findBar.setVisible(true);
        if (showReplace) {
            replaceRow.setVisible(true);
        }
        revalidate();
        repaint();
        findField.requestFocusInWindow();
        findField.selectAll();
        searchMatches(true);
    }

    public void closeFindBar() {
        findBar.setVisible(false);
        clearFindHighlights();
        codePane.requestFocusInWindow();
    }

    private void searchMatches(boolean selectCurrent) {
        clearFindHighlights();
        currentMatches.clear();
        String q = findField.getText();
        if (q == null || q.isEmpty()) {
            findMatchesLabel.setText("0 of 0");
            currentMatchIndex = -1;
            return;
        }

        String text = codePane.getText();
        boolean matchCase = caseCheck.isSelected();
        String searchIn = matchCase ? text : text.toLowerCase();
        String searchFor = matchCase ? q : q.toLowerCase();

        int idx = 0;
        int caret = codePane.getCaretPosition();
        int closestIdx = -1;
        while ((idx = searchIn.indexOf(searchFor, idx)) >= 0) {
            currentMatches.add(new int[]{idx, idx + searchFor.length()});
            if (closestIdx == -1 && idx >= caret) {
                closestIdx = currentMatches.size() - 1;
            }
            idx += searchFor.length();
        }

        if (currentMatches.isEmpty()) {
            findMatchesLabel.setText("No matches");
            currentMatchIndex = -1;
            return;
        }

        if (currentMatchIndex < 0 || currentMatchIndex >= currentMatches.size()) {
            currentMatchIndex = closestIdx >= 0 ? closestIdx : 0;
        }

        highlightAllMatches();
        if (selectCurrent) {
            jumpToMatch(currentMatchIndex);
        } else {
            updateMatchLabel();
        }
    }

    private final List<Object> findHighlightTags = new ArrayList<>();

    private void highlightAllMatches() {
        clearFindHighlights();
        Highlighter hl = codePane.getHighlighter();
        for (int i = 0; i < currentMatches.size(); i++) {
            int[] m = currentMatches.get(i);
            try {
                Object tag = hl.addHighlight(m[0], m[1], (i == currentMatchIndex) ? currentMatchPainter : matchPainter);
                findHighlightTags.add(tag);
            } catch (BadLocationException ignored) {}
        }
        updateMatchLabel();
    }

    private void jumpToMatch(int index) {
        if (currentMatches.isEmpty() || index < 0 || index >= currentMatches.size()) return;
        currentMatchIndex = index;
        int[] m = currentMatches.get(index);
        codePane.setCaretPosition(m[0]);
        codePane.moveCaretPosition(m[1]);
        highlightAllMatches();
    }

    private void findNext() {
        if (currentMatches.isEmpty()) return;
        currentMatchIndex = (currentMatchIndex + 1) % currentMatches.size();
        jumpToMatch(currentMatchIndex);
    }

    private void findPrev() {
        if (currentMatches.isEmpty()) return;
        currentMatchIndex = (currentMatchIndex - 1 + currentMatches.size()) % currentMatches.size();
        jumpToMatch(currentMatchIndex);
    }

    private void updateMatchLabel() {
        if (currentMatches.isEmpty()) {
            findMatchesLabel.setText("No matches");
        } else {
            findMatchesLabel.setText((currentMatchIndex + 1) + " of " + currentMatches.size());
        }
    }

    private void clearFindHighlights() {
        Highlighter hl = codePane.getHighlighter();
        for (Object tag : findHighlightTags) {
            hl.removeHighlight(tag);
        }
        findHighlightTags.clear();
    }

    private void replaceCurrentAndNext() {
        if (currentMatches.isEmpty() || currentMatchIndex < 0 || currentMatchIndex >= currentMatches.size()) return;
        int[] m = currentMatches.get(currentMatchIndex);
        String rep = replaceField.getText();
        try {
            codePane.getDocument().remove(m[0], m[1] - m[0]);
            codePane.getDocument().insertString(m[0], rep, null);
            searchMatches(false);
            if (!currentMatches.isEmpty()) {
                jumpToMatch(Math.min(currentMatchIndex, currentMatches.size() - 1));
            }
        } catch (BadLocationException ignored) {}
    }

    private void replaceAll() {
        if (currentMatches.isEmpty()) return;
        String rep = replaceField.getText();
        String q = findField.getText();
        if (q == null || q.isEmpty()) return;
        boolean matchCase = caseCheck.isSelected();
        String text = codePane.getText();
        String newText = matchCase
                ? text.replace(q, rep)
                : Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE).matcher(text).replaceAll(Matcher.quoteReplacement(rep));
        replaceTextSingleUndo(newText);
        searchMatches(true);
    }

    private void replaceTextSingleUndo(String newText) {
        javax.swing.undo.CompoundEdit compound = new javax.swing.undo.CompoundEdit();
        javax.swing.text.Document doc = codePane.getDocument();
        javax.swing.event.UndoableEditListener tempListener = e -> compound.addEdit(e.getEdit());
        boolean prev = suppressEvents;
        suppressEvents = true;
        doc.addUndoableEditListener(tempListener);
        try {
            doc.remove(0, doc.getLength());
            doc.insertString(0, newText, null);
        } catch (BadLocationException ignored) {
        } finally {
            doc.removeUndoableEditListener(tempListener);
            suppressEvents = prev;
        }
        compound.end();
        stUndoManager.addEdit(compound);
        onCodeEdited();
    }

    private JButton createBarButton(String text, String tooltip) {
        JButton b = new JButton(text);
        b.setFont(AppFonts.uiPlain());
        b.setToolTipText(tooltip);
        b.setFocusPainted(false);
        b.setMargin(new java.awt.Insets(1, 6, 1, 6));
        return b;
    }

    public void setPage(Project project, Page page) {
        boolean samePage = page != null && page == this.page;
        fullHighlight = true;
        completionDebounce.stop();
        highlightDebounce.stop();
        hideCompletionPopup();
        this.project = project;
        this.page = page;
        stUndoManager.discardAllEdits();
        suppressEvents = true;
        try {
            if (page != null) {
                threadCombo.setSelectedIndex(Math.clamp(page.getStThreadId() - 1, 0, 4));
                orderSpinner.setValue(page.getStOrder());

                // If code is empty or has no declarations while variables exist, sync them to code
                if (!page.getStVariables().isEmpty() && StDeclarationSync.parseDeclarationsFromCode(page.getStCode()) == null) {
                    page.setStCode(StDeclarationSync.replaceDeclarationsInCode(page.getStCode(), page.getStVariables()));
                }

                String currentText = codePane.getText();
                if (!currentText.equals(page.getStCode())) {
                    int caret = codePane.getCaretPosition();
                    codePane.setText(page.getStCode());
                    codePane.setCaretPosition(samePage ? Math.min(caret, codePane.getDocument().getLength()) : 0);
                }
                varTableModel.fireTableDataChanged();
                applySyntaxHighlighting();
                validateStCode();
            }
        } finally {
            suppressEvents = false;
        }
    }

    public void focusCode() {
        codePane.requestFocusInWindow();
    }

    public String getSelectedText() {
        return codePane.getSelectedText();
    }

    public boolean canUndo() {
        return stUndoManager.canUndo();
    }

    public boolean canRedo() {
        return stUndoManager.canRedo();
    }

    private Runnable undoFallback;
    private Runnable redoFallback;

    /** What Cmd+Z and Cmd+Shift+Z do in the code once the editor's own history is used up. */
    public void setUndoFallback(Runnable undo, Runnable redo) {
        this.undoFallback = undo;
        this.redoFallback = redo;
    }

    private boolean undoing;

    public void undo() {
        if (stUndoManager.canUndo()) {
            undoing = true;
            try {
                stUndoManager.undo();
            } catch (CannotUndoException ignored) {
            } finally {
                undoing = false;
            }
        } else if (undoFallback != null) {
            undoFallback.run();
        }
    }

    public void redo() {
        if (stUndoManager.canRedo()) {
            undoing = true;
            try {
                stUndoManager.redo();
            } catch (CannotRedoException ignored) {
            } finally {
                undoing = false;
            }
        } else if (redoFallback != null) {
            redoFallback.run();
        }
    }

    public void refreshRuntimeValues() {
        if (page == null || page.getStVariables().isEmpty()) return;
        if (!varTable.isEditing()) {
            varTableModel.fireTableRowsUpdated(0, page.getStVariables().size() - 1);
        }
    }

    public void resetVariableTable() {
        if (varTable.isEditing()) {
            varTable.getCellEditor().cancelCellEditing();
        }
        if (page != null) {
            for (StVariable v : page.getStVariables()) {
                v.resetRuntimeState();
            }
        }
        varTableModel.fireTableDataChanged();
    }

    private void onCodeEdited() {
        if (suppressEvents || highlighting || page == null) return;
        // The window title, library and simulation follow once typing pauses, not per key.
        if (onStateChanged != null) stateChangedDebounce.restart();
        String newCode = codePane.getText();
        page.setStCode(newCode);
        if (project != null) project.setDirty(true);
        gutter.repaint();

        // Bi-directional synchronization: check if code defines VAR..END_VAR blocks
        List<StVariable> parsedVars = StDeclarationSync.parseDeclarationsFromCode(newCode);
        if (parsedVars != null && !isVariablesListIdentical(page.getStVariables(), parsedVars)) {
            // Keep existing runtime values where variable names match
            Map<String, Double> prevVals = new HashMap<>();
            for (StVariable v : page.getStVariables()) {
                prevVals.put(v.getName().toLowerCase(), v.getRuntimeValue());
            }
            for (StVariable nv : parsedVars) {
                Double prev = prevVals.get(nv.getName().toLowerCase());
                if (prev != null) nv.setRuntimeValue(prev);
            }
            page.getStVariables().clear();
            page.getStVariables().addAll(parsedVars);
            varTableModel.fireTableDataChanged();
            syncMacroCatalogIfNeeded();
        }

        highlightDebounce.restart();
    }

    private boolean isVariablesListIdentical(List<StVariable> listA, List<StVariable> listB) {
        if (listA.size() != listB.size()) return false;
        for (int i = 0; i < listA.size(); i++) {
            StVariable a = listA.get(i);
            StVariable b = listB.get(i);
            if (a.getScope() != b.getScope()
                    || !a.getName().equalsIgnoreCase(b.getName())
                    || a.getDataType() != b.getDataType()
                    || !a.getInitialValue().equals(b.getInitialValue())
                    || !a.getDescription().equals(b.getDescription())) {
                return false;
            }
        }
        return true;
    }

    private void syncTableToCode() {
        if (page == null) return;
        String updated = StDeclarationSync.replaceDeclarationsInCode(codePane.getText(), page.getStVariables());
        page.setStCode(updated);
        boolean prev = suppressEvents;
        suppressEvents = true;
        try {
            int caret = Math.min(codePane.getCaretPosition(), updated.length());
            codePane.setText(updated);
            codePane.setCaretPosition(caret);
            stUndoManager.discardAllEdits();
        } finally {
            suppressEvents = prev;
        }
        gutter.repaint();
        applySyntaxHighlighting();
        validateStCode();
    }

    private void insertSnippet(String snippet) {
        try {
            int pos = codePane.getCaretPosition();
            codePane.getDocument().insertString(pos, snippet, styleDefault);
            codePane.requestFocusInWindow();
        } catch (BadLocationException ignored) {}
    }

    private void addVariableRow() {
        if (page == null) return;
        int idx = page.getStVariables().size() + 1;
        StVariable.Scope defaultScope = page.isMacro() ? StVariable.Scope.VAR_INPUT : StVariable.Scope.VAR;
        page.getStVariables().add(new StVariable(defaultScope, "Var" + idx, DataType.INT, "0", ""));
        varTableModel.fireTableDataChanged();
        syncTableToCode();
        syncMacroCatalogIfNeeded();
    }

    private void removeSelectedVariableRow() {
        if (page == null) return;
        int row = varTable.getSelectedRow();
        if (row >= 0 && row < page.getStVariables().size()) {
            page.getStVariables().remove(row);
            varTableModel.fireTableDataChanged();
            syncTableToCode();
            syncMacroCatalogIfNeeded();
        }
    }

    private void moveSelectedVariable(int delta) {
        if (page == null) return;
        int row = varTable.getSelectedRow();
        int target = row + delta;
        if (row >= 0 && target >= 0 && target < page.getStVariables().size()) {
            StVariable v = page.getStVariables().remove(row);
            page.getStVariables().add(target, v);
            varTableModel.fireTableDataChanged();
            varTable.setRowSelectionInterval(target, target);
            syncTableToCode();
            syncMacroCatalogIfNeeded();
        }
    }

    private void syncMacroCatalogIfNeeded() {
        if (project != null) {
            project.setDirty(true);
            BlockCatalog.syncMacrosFromProject(project);
        }
        if (onStateChanged != null) {
            onStateChanged.run();
        }
    }

    private void fireStateChanged() {
        if (onStateChanged != null) onStateChanged.run();
    }

    private void markDirty(int from, int to) {
        if (highlighting) return;
        dirtyFrom = Math.min(dirtyFrom, from);
        dirtyTo = Math.max(dirtyTo, to);
    }

    private void applySyntaxHighlighting() {
        if (highlighting) return;
        SwingUtilities.invokeLater(() -> {
            if (highlighting) return;
            highlighting = true;
            try {
                StyledDocument doc = codePane.getStyledDocument();
                String text = doc.getText(0, doc.getLength());
                // Restyle only the edited lines unless the edit may have opened or closed a block comment.
                int from = 0;
                int to = text.length();
                if (!fullHighlight && dirtyTo >= 0) {
                    int a = Math.clamp(dirtyFrom, 0, text.length());
                    int b = Math.clamp(dirtyTo, a, text.length());
                    String around = text.substring(Math.max(0, a - 2), Math.min(text.length(), b + 2));
                    if (!around.contains("*")) {
                        from = text.lastIndexOf('\n', Math.max(0, a - 1)) + 1;
                        int nl = text.indexOf('\n', b);
                        to = nl < 0 ? text.length() : nl;
                    }
                }
                fullHighlight = false;
                dirtyFrom = Integer.MAX_VALUE;
                dirtyTo = -1;
                if (to > from) doc.setCharacterAttributes(from, to - from, styleDefault, true);

                Matcher m = TOKEN_PATTERN.matcher(text);
                while (m.find()) {
                    if (m.end() <= from) continue;
                    if (m.start() >= to) break;
                    int start = m.start();
                    int len = m.end() - start;
                    if (m.group(1) != null || m.group(2) != null || m.group(3) != null) {
                        doc.setCharacterAttributes(start, len, styleComment, true);
                    } else if (m.group(4) != null) {
                        doc.setCharacterAttributes(start, len, styleNumber, true);
                    } else if (m.group(5) != null) {
                        String word = m.group(5).toUpperCase();
                        if (ST_KEYWORDS.contains(word)) {
                            doc.setCharacterAttributes(start, len, styleKeyword, true);
                        } else if (ST_FUNCTIONS.contains(word)) {
                            doc.setCharacterAttributes(start, len, styleFunction, true);
                        } else if (HW_IO_PATTERN.matcher(word).matches()) {
                            doc.setCharacterAttributes(start, len, styleHardwareIo, true);
                        }
                    }
                }
            } catch (BadLocationException ignored) {
            } finally {
                highlighting = false;
            }
        });
    }

    public void setMacroNavigator(Consumer<String> macroNavigator) {
        this.macroNavigator = macroNavigator;
    }

    private void validateStCode() {
        if (page == null) return;
        if (!AppSettings.get().isStRealtimeDiagnostics()) {
            diagnostics.clear();
            gutter.setDiagnostics(List.of());
            updateDiagnosticHighlights();
            statusLabel.setText("Diagnostics disabled in Settings");
            statusLabel.setForeground(Color.GRAY);
            return;
        }

        diagnostics.clear();
        diagnostics.addAll(StLanguageServer.analyze(page.getStCode(), page.getStVariables(), project));

        if (AppSettings.get().isStGutterMarkers()) {
            gutter.setDiagnostics(diagnostics);
        } else {
            gutter.setDiagnostics(List.of());
        }

        updateDiagnosticHighlights();

        int nVars = page.getStVariables().size();
        if (diagnostics.isEmpty()) {
            statusLabel.setIcon(null);
            statusLabel.setText("No problems, " + nVars + (nVars == 1 ? " variable" : " variables"));
            statusLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        } else {
            long errors = diagnostics.stream().filter(d -> d.severity() == StLanguageServer.Severity.ERROR).count();
            long warnings = diagnostics.stream().filter(d -> d.severity() == StLanguageServer.Severity.WARNING).count();
            StLanguageServer.Diagnostic first = diagnostics.stream()
                    .filter(d -> errors == 0 || d.severity() == StLanguageServer.Severity.ERROR).findFirst().orElse(diagnostics.getFirst());
            cz.maramat.compiler.Problem.Severity sev = errors > 0 ? cz.maramat.compiler.Problem.Severity.ERROR
                    : cz.maramat.compiler.Problem.Severity.WARNING;
            statusLabel.setIcon(cz.maramat.ui.icons.VectorIcons.severityIcon(sev));
            StringBuilder sb = new StringBuilder();
            if (errors > 0) sb.append(errors).append(errors == 1 ? " error" : " errors");
            if (warnings > 0) sb.append(sb.isEmpty() ? "" : ", ").append(warnings).append(warnings == 1 ? " warning" : " warnings");
            sb.append(". Line ").append(first.line()).append(": ").append(first.message());
            statusLabel.setText(sb.toString());
            statusLabel.setForeground(UIManager.getColor("Label.foreground"));
        }
    }

    private void updateDiagnosticHighlights() {
        Highlighter hl = codePane.getHighlighter();
        for (Object tag : diagnosticHighlights) {
            hl.removeHighlight(tag);
        }
        diagnosticHighlights.clear();

        if (!AppSettings.get().isStSquigglyUnderlines()) return;

        String text = codePane.getText();
        String[] lines = text.split("\n", -1);
        int[] lineStarts = new int[lines.length + 1];
        int running = 0;
        for (int i = 0; i < lines.length; i++) {
            lineStarts[i] = running;
            running += lines[i].length() + 1;
        }

        for (StLanguageServer.Diagnostic d : diagnostics) {
            if (d.line() < 1 || d.line() > lines.length) continue;
            int lineIdx = d.line() - 1;
            int lineStart = lineStarts[lineIdx];
            int lineLen = lines[lineIdx].length();
            if (lineLen == 0) continue;

            int p0 = lineStart + Math.clamp(d.colStart(), 0, lineLen);
            int p1 = (d.colEnd() > d.colStart())
                    ? lineStart + Math.clamp(d.colEnd(), 0, lineLen)
                    : lineStart + lineLen;
            if (p1 <= p0) p1 = Math.min(p0 + 4, text.length());

            try {
                Highlighter.HighlightPainter painter = (d.severity() == StLanguageServer.Severity.ERROR)
                        ? errorPainter
                        : warningPainter;
                Object tag = hl.addHighlight(p0, p1, painter);
                diagnosticHighlights.add(tag);
            } catch (BadLocationException ignored) {}
        }
    }

    private static final int COMPLETION_CHUNK = 30;
    private List<StLanguageServer.CompletionItem> completionAll = List.of();
    private int completionLoaded = 0;

    private void triggerCompletion() {
        if (page == null || !AppSettings.get().isStIntelliSenseEnabled() || !isShowing()) return;
        int caret = codePane.getCaretPosition();
        String upToCaret;
        try {
            // Only the text up to the caret is needed for the prefix; avoids copying the whole document.
            int from = Math.max(0, caret - 64);
            upToCaret = codePane.getDocument().getText(from, caret - from);
            caret = upToCaret.length();
        } catch (BadLocationException ex) {
            hideCompletionPopup();
            return;
        }
        List<StLanguageServer.CompletionItem> items = StLanguageServer.getCompletions(upToCaret, caret, page.getStVariables(), project);
        if (items.isEmpty()) {
            hideCompletionPopup();
            return;
        }
        showCompletionPopup(items, codePane.getCaretPosition());
    }

    private void loadMoreCompletions(int count) {
        if (completionModel == null || completionLoaded >= completionAll.size()) return;
        int end = Math.min(completionAll.size(), completionLoaded + count);
        List<StLanguageServer.CompletionItem> chunk = completionAll.subList(completionLoaded, end);
        completionModel.addAll(chunk);
        completionLoaded = end;
    }

    private void showCompletionPopup(List<StLanguageServer.CompletionItem> items, int caret) {
        if (!AppSettings.get().isStIntelliSenseEnabled() || items.isEmpty()) {
            hideCompletionPopup();
            return;
        }

        Window owner = SwingUtilities.getWindowAncestor(this);
        if (owner == null) return;

        int rowHeight = AppFonts.scaled(20);
        if (completionWindow == null) {
            completionWindow = new JWindow(owner);
            completionWindow.setType(Window.Type.POPUP);
            completionWindow.setFocusableWindowState(false); // CRITICAL: Focus NEVER leaves codePane!
            completionWindow.setAutoRequestFocus(false);     // CRITICAL: Cannot steal focus!

            completionModel = new DefaultListModel<>();
            completionList = new JList<>(completionModel);
            completionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            completionList.setFont(AppFonts.canvasMono(12f));
            completionList.setCellRenderer(new CompletionCellRenderer());
            completionList.setFixedCellHeight(rowHeight); // no per-row measuring

            completionList.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 || SwingUtilities.isLeftMouseButton(e)) {
                        insertSelectedCompletion();
                    }
                }
            });

            completionScroll = new JScrollPane(completionList);
            completionScroll.setBorder(BorderFactory.createLineBorder(new Color(0x60, 0x75, 0x90), 1));
            completionScroll.getVerticalScrollBar().addAdjustmentListener(ev -> {
                JScrollBar sb = completionScroll.getVerticalScrollBar();
                if (sb.getValue() + sb.getVisibleAmount() >= sb.getMaximum() - rowHeight * 3) {
                    loadMoreCompletions(COMPLETION_CHUNK);
                }
            });
            completionWindow.setContentPane(completionScroll);
        }

        // Lazy: only the first chunk goes into the model
        completionAll = items;
        completionLoaded = 0;
        completionModel.clear();
        loadMoreCompletions(COMPLETION_CHUNK);

        int maxLen = 0;
        for (int i = 0; i < completionLoaded; i++) {
            StLanguageServer.CompletionItem item = completionAll.get(i);
            int len = item.label().length() + item.detail().length() + 10;
            if (len > maxLen) maxLen = len;
        }
        completionList.setSelectedIndex(0);
        completionList.ensureIndexIsVisible(0);

        int visibleRows = Math.clamp(items.size(), 1, 8);
        int popupH = visibleRows * rowHeight + 4;
        int popupW = Math.max(AppFonts.scaled(280), Math.min(AppFonts.scaled(520), maxLen * 8 + AppFonts.scaled(40)));
        completionList.setFixedCellWidth(popupW - 20);
        Dimension size = new Dimension(popupW, popupH);
        if (!size.equals(completionScroll.getPreferredSize())) {
            completionScroll.setPreferredSize(size);
            completionWindow.pack();
        }

        try {
            Rectangle2D r = codePane.modelToView2D(caret);
            if (r != null) {
                Point screenPt = new Point((int) r.getX(), (int) (r.getY() + r.getHeight() + 2));
                SwingUtilities.convertPointToScreen(screenPt, codePane);
                completionWindow.setLocation(screenPt);
                if (!completionWindow.isVisible()) completionWindow.setVisible(true);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Suggestions follow what was typed into the document, so they work the same for the keyboard,
     * input methods and dead keys. Pastes, undo and inserted completions do not open them.
     */
    private void completionAfterEdit(DocumentEvent e, boolean insert) {
        if (suppressEvents || highlighting || undoing || page == null) return;
        boolean visible = completionWindow != null && completionWindow.isVisible();
        if (!insert) {
            if (visible) SwingUtilities.invokeLater(this::triggerCompletion);
            return;
        }
        char c;
        try {
            c = e.getLength() == 1 ? e.getDocument().getText(e.getOffset(), 1).charAt(0) : 0;
        } catch (BadLocationException ex) {
            return;
        }
        if (!Character.isLetterOrDigit(c) && c != '_') {
            hideCompletionPopup();
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (completionSuppressedAtCaret()) {
                hideCompletionPopup();
            } else if (completionWindow != null && completionWindow.isVisible()) {
                triggerCompletion();
            } else if (AppSettings.get().isStIntelliSenseEnabled() && AppSettings.get().isStAutoPopup()) {
                completionDebounce.setInitialDelay(AppSettings.get().getStPopupDelayMs());
                completionDebounce.restart();
            }
        });
    }

    private static final Pattern INDENT_AFTER = Pattern.compile(
            "(?i)(?:\\b(?:THEN|DO|ELSE|OF|REPEAT)|^\\s*(?:VAR|VAR_INPUT|VAR_OUTPUT|VAR_IN_OUT|VAR_GLOBAL))\\s*$");
    private static final Pattern CASE_LABEL = Pattern.compile("^\\s*[^:;=]+:\\s*$");

    /** Enter keeps the line's indentation and goes one level deeper after a block opener. */
    private void insertNewlineWithIndent() {
        String text = codePane.getText();
        int caret = codePane.getSelectionStart();
        int lineStart = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        if (caret == 0) lineStart = 0;
        String before = text.substring(lineStart, caret);
        int ws = 0;
        while (ws < before.length() && (before.charAt(ws) == ' ' || before.charAt(ws) == '\t')) ws++;
        String indent = before.substring(0, ws);
        String code = before;
        int comment = code.indexOf("//");
        if (comment >= 0) code = code.substring(0, comment);
        code = code.replaceAll("\\(\\*.*?\\*\\)", "");
        // CASE labels such as "1:" or "ELSE" open a level too, but a declaration "x : INT;" does not.
        if (INDENT_AFTER.matcher(code).find() || CASE_LABEL.matcher(code).matches()) indent += indentUnit();
        codePane.replaceSelection("\n" + indent);
    }

    private static String indentUnit() {
        return " ".repeat(AppSettings.get().getStIndentWidth());
    }

    /** Tab: indents the selected lines, or inserts spaces up to the next indent stop. */
    private void indentAtCaret() {
        int selStart = codePane.getSelectionStart();
        int selEnd = codePane.getSelectionEnd();
        String text = codePane.getText();
        if (selStart != selEnd && text.substring(selStart, selEnd).contains("\n")) {
            editSelectedLines(line -> indentUnit() + line);
            return;
        }
        int lineStart = text.lastIndexOf('\n', Math.max(0, selStart - 1)) + 1;
        if (selStart == 0) lineStart = 0;
        int col = selStart - lineStart;
        int w = AppSettings.get().getStIndentWidth();
        codePane.replaceSelection(" ".repeat(w - (col % w)));
    }

    /** Shift+Tab: removes one indent level from the selected lines. */
    private void outdentLines() {
        int w = AppSettings.get().getStIndentWidth();
        editSelectedLines(line -> {
            int n = 0;
            while (n < w && n < line.length() && line.charAt(n) == ' ') n++;
            if (n == 0 && !line.isEmpty() && line.charAt(0) == '\t') n = 1;
            return line.substring(n);
        });
    }

    /** Comments the selected lines with //, or uncomments them when all of them are comments. */
    private void toggleLineComments() {
        String text = codePane.getText();
        int[] range = selectedLineRange(text);
        boolean allCommented = true;
        for (String line : text.substring(range[0], range[1]).split("\n", -1)) {
            if (!line.isBlank() && !line.stripLeading().startsWith("//")) {
                allCommented = false;
                break;
            }
        }
        boolean uncomment = allCommented;
        editSelectedLines(line -> {
            if (line.isBlank()) return line;
            int ws = line.length() - line.stripLeading().length();
            if (uncomment) {
                String rest = line.substring(ws + 2);
                return line.substring(0, ws) + (rest.startsWith(" ") ? rest.substring(1) : rest);
            }
            return line.substring(0, ws) + "// " + line.substring(ws);
        });
    }

    /** Start and end offsets of the whole lines the selection touches. */
    private int[] selectedLineRange(String text) {
        int a = codePane.getSelectionStart();
        int b = codePane.getSelectionEnd();
        if (b > a && text.charAt(b - 1) == '\n') b--;
        int start = a == 0 ? 0 : text.lastIndexOf('\n', a - 1) + 1;
        int end = text.indexOf('\n', b);
        if (end < 0) end = text.length();
        return new int[]{start, end};
    }

    /** Rewrites every line the selection touches as one undo step and keeps those lines selected. */
    private void editSelectedLines(java.util.function.UnaryOperator<String> edit) {
        String text = codePane.getText();
        int[] range = selectedLineRange(text);
        String[] lines = text.substring(range[0], range[1]).split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            sb.append(edit.apply(lines[i]));
        }
        String out = sb.toString();
        if (out.equals(text.substring(range[0], range[1]))) return;
        groupEdit = new javax.swing.undo.CompoundEdit();
        try {
            codePane.select(range[0], range[1]);
            codePane.replaceSelection(out);
        } finally {
            groupEdit.end();
            stUndoManager.addEdit(groupEdit);
            groupEdit = null;
        }
        codePane.select(range[0], range[0] + out.length());
    }

    /** True inside comments, strings and numbers, where suggestions only get in the way. */
    private boolean completionSuppressedAtCaret() {
        int caret = codePane.getCaretPosition();
        String text = codePane.getText();
        String prefix = StLanguageServer.extractPrefix(text, caret);
        if (!prefix.isEmpty() && Character.isDigit(prefix.charAt(0))) return true;
        int start = caret - prefix.length();
        if (start > 0 && text.charAt(start - 1) == '#') return true; // 16#FF
        return StLanguageServer.isInCommentOrString(text, caret);
    }

    private boolean typedWordMatchesSelection() {
        StLanguageServer.CompletionItem item = completionList != null ? completionList.getSelectedValue() : null;
        if (item == null) return false;
        String prefix = StLanguageServer.extractPrefix(codePane.getText(), codePane.getCaretPosition());
        return prefix.equalsIgnoreCase(item.insertText());
    }

    private void hideCompletionPopup() {
        completionDebounce.stop();
        if (completionWindow != null && completionWindow.isVisible()) {
            completionWindow.setVisible(false);
        }
    }

    private void insertSelectedCompletion() {
        StLanguageServer.CompletionItem item = (completionList != null) ? completionList.getSelectedValue() : null;
        if (item == null) return;
        hideCompletionPopup();

        int caret = codePane.getCaretPosition();
        String text = codePane.getText();
        String prefix = StLanguageServer.extractPrefix(text, caret);
        int replaceStart = caret - prefix.length();

        try {
            StyledDocument doc = codePane.getStyledDocument();
            doc.remove(replaceStart, prefix.length());
            doc.insertString(replaceStart, item.insertText(), styleDefault);
            codePane.setCaretPosition(replaceStart + item.insertText().length());
            codePane.requestFocusInWindow();
        } catch (BadLocationException ignored) {}
    }

    private Consumer<String> globalNavigator;

    /** Called with a tag or register name on Cmd+click, to show where it is used. */
    public void setGlobalNavigator(Consumer<String> navigator) {
        this.globalNavigator = navigator;
    }

    private boolean isProjectGlobal(String token) {
        return project != null && globalNavigator != null && !StLanguageServer.isHardwareIo(token)
                && project.getGlobalSymbols().containsKey(token.toUpperCase(java.util.Locale.ROOT));
    }

    private void jumpToDeclaration(String token) {
        if (page == null || token == null || token.isBlank()) return;
        if (isProjectGlobal(token) && page.getStVariables().stream().noneMatch(v -> v.getName().equalsIgnoreCase(token))) {
            globalNavigator.accept(token);
            return;
        }

        // 1. Check if token matches a declared variable
        List<StVariable> vars = page.getStVariables();
        for (int i = 0; i < vars.size(); i++) {
            StVariable v = vars.get(i);
            if (v.getName().equalsIgnoreCase(token)) {
                varTable.setRowSelectionInterval(i, i);
                varTable.scrollRectToVisible(varTable.getCellRect(i, 0, true));
                statusLabel.setText("Jumped to declaration of variable '" + v.getName() + "' [" + v.getScope() + " " + v.getDataType() + "]");
                statusLabel.setForeground(new Color(0x0D, 0x47, 0xA1));

                // If code also has textual VAR declaration, navigate caret to it
                Pattern varDeclPat = Pattern.compile("(?i)\\b" + Pattern.quote(token) + "\\s*:");
                Matcher m = varDeclPat.matcher(codePane.getText());
                if (m.find()) {
                    codePane.setCaretPosition(m.start());
                    codePane.requestFocusInWindow();
                }
                return;
            }
        }

        // 2. Check if token matches a project Macro
        if (project != null) {
            for (Page p : project.getPages()) {
                if (p.isMacro() && (p.getCleanName().equalsIgnoreCase(token) || p.getName().equalsIgnoreCase(token))) {
                    statusLabel.setText("Jumped to Macro definition '" + p.getName() + "'");
                    statusLabel.setForeground(new Color(0x4A, 0x14, 0x8C));
                    if (macroNavigator != null) {
                        macroNavigator.accept(p.getCleanName());
                    }
                    return;
                }
            }
        }

        // 3. Hardware I/O / Register check
        if (StLanguageServer.isHardwareIo(token)) {
            statusLabel.setText("Hardware I/O channel: " + token.toUpperCase());
            statusLabel.setForeground(new Color(0x9A, 0x34, 0x12));
        }
    }

    private boolean isDeclarationTarget(String token) {
        if (token == null || token.isBlank() || page == null) return false;
        if (isProjectGlobal(token)) return true;
        for (StVariable v : page.getStVariables()) {
            if (v.getName().equalsIgnoreCase(token)) return true;
        }
        if (project != null) {
            for (Page p : project.getPages()) {
                if (p.isMacro() && (p.getCleanName().equalsIgnoreCase(token) || p.getName().equalsIgnoreCase(token))) return true;
            }
        }
        return false;
    }

    private void setupDropTarget() {
        new DropTarget(codePane, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                try {
                    if (!dtde.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                        dtde.rejectDrop();
                        return;
                    }
                    dtde.acceptDrop(DnDConstants.ACTION_COPY);
                    String defId = (String) dtde.getTransferable().getTransferData(DataFlavor.stringFlavor);
                    if (defId == null || defId.isBlank() || defId.startsWith("Ladder.")) {
                        dtde.dropComplete(false);
                        return;
                    }
                    BlockDefinition def = BlockCatalog.getById(defId);
                    if (def == null || page == null) {
                        dtde.dropComplete(false);
                        return;
                    }

                    Point pt = dtde.getLocation();
                    int dropOffset = codePane.viewToModel2D(pt);
                    insertDroppedBlockTemplate(def, dropOffset);
                    dtde.dropComplete(true);
                } catch (Exception ex) {
                    dtde.dropComplete(false);
                }
            }
        });
    }

    private void insertDroppedBlockTemplate(BlockDefinition def, int offset) {
        if (page == null || def == null) return;
        boolean prev = suppressEvents;
        suppressEvents = true;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\n// Block: ").append(def.getId()).append("\n");

            List<BlockDefinition.PinSpec> inputs = def.getDefaultInputs().stream()
                    .filter(p -> !"En".equalsIgnoreCase(p.shortName()))
                    .toList();
            List<BlockDefinition.PinSpec> outputs = def.getDefaultOutputs();

            if (outputs.size() == 1) {
                BlockDefinition.PinSpec outPin = outputs.getFirst();
                String outVar = getUniqueVarName(page, def.getTypeName() + "_Out");
                String defVal = (outPin.defaultConstant() != null && !outPin.defaultConstant().isBlank())
                        ? outPin.defaultConstant()
                        : outPin.dataType().getDefaultConstant();
                page.getStVariables().add(new StVariable(StVariable.Scope.VAR, outVar, outPin.dataType(), defVal, "Output of " + def.getTypeName()));

                sb.append(outVar).append(" := ").append(def.getTypeName()).append("(\n");
                for (int i = 0; i < inputs.size(); i++) {
                    BlockDefinition.PinSpec inPin = inputs.get(i);
                    String val = (inPin.defaultConstant() != null && !inPin.defaultConstant().isBlank())
                            ? inPin.defaultConstant()
                            : inPin.dataType().getDefaultConstant();
                    sb.append("    ").append(inPin.shortName()).append(" := ").append(val);
                    if (i < inputs.size() - 1) sb.append(",");
                    sb.append(" // ").append(inPin.dataType()).append(": ").append(inPin.fullName()).append("\n");
                }
                sb.append(");\n");
            } else {
                String instName = getUniqueVarName(page, "Inst_" + def.getTypeName());
                page.getStVariables().add(new StVariable(StVariable.Scope.VAR, instName, DataType.INT, "0", "Instance of " + def.getTypeName()));
                List<String> outVarNames = new ArrayList<>();
                for (BlockDefinition.PinSpec outPin : outputs) {
                    String outVar = getUniqueVarName(page, def.getTypeName() + "_" + outPin.shortName());
                    String defVal = (outPin.defaultConstant() != null && !outPin.defaultConstant().isBlank())
                            ? outPin.defaultConstant()
                            : outPin.dataType().getDefaultConstant();
                    page.getStVariables().add(new StVariable(StVariable.Scope.VAR, outVar, outPin.dataType(), defVal, "Output " + outPin.fullName() + " of " + instName));
                    outVarNames.add(outVar);
                }

                sb.append(instName).append("(\n");
                int totalPins = inputs.size() + outputs.size();
                int current = 0;
                for (BlockDefinition.PinSpec inPin : inputs) {
                    String val = (inPin.defaultConstant() != null && !inPin.defaultConstant().isBlank())
                            ? inPin.defaultConstant()
                            : inPin.dataType().getDefaultConstant();
                    sb.append("    ").append(inPin.shortName()).append(" := ").append(val);
                    current++;
                    if (current < totalPins) sb.append(",");
                    sb.append(" // ").append(inPin.dataType()).append(": ").append(inPin.fullName()).append("\n");
                }
                for (int i = 0; i < outputs.size(); i++) {
                    BlockDefinition.PinSpec outPin = outputs.get(i);
                    String outVar = outVarNames.get(i);
                    sb.append("    ").append(outPin.shortName()).append(" => ").append(outVar);
                    current++;
                    if (current < totalPins) sb.append(",");
                    sb.append(" // ").append(outPin.dataType()).append(": ").append(outPin.fullName()).append("\n");
                }
                sb.append(");\n");
            }

            varTableModel.fireTableDataChanged();
            if (project != null) project.setDirty(true);

            String templateText = sb.toString();
            try {
                int insertPos = Math.clamp(offset, 0, codePane.getDocument().getLength());
                codePane.getDocument().insertString(insertPos, templateText, styleDefault);
                codePane.setCaretPosition(insertPos + templateText.length());
                codePane.requestFocusInWindow();
            } catch (BadLocationException ignored) {}

            syncTableToCode();
        } finally {
            suppressEvents = prev;
        }
        applySyntaxHighlighting();
        validateStCode();
        statusLabel.setText("Inserted template for " + def.getTypeName() + " with auto-created variables");
        statusLabel.setForeground(AppSettings.get().isDarkMode() ? new Color(0x81, 0xC7, 0x84) : new Color(0x1B, 0x5E, 0x20));
    }

    private static String getUniqueVarName(Page page, String base) {
        String sanitized = base.replaceAll("[^A-Za-z0-9_]", "_");
        if (!Character.isLetter(sanitized.charAt(0)) && sanitized.charAt(0) != '_') {
            sanitized = "V_" + sanitized;
        }
        boolean exists = false;
        if (page != null) {
            for (StVariable v : page.getStVariables()) {
                if (v.getName().equalsIgnoreCase(sanitized)) {
                    exists = true;
                    break;
                }
            }
        }
        if (!exists) return sanitized;
        int num = 1;
        while (true) {
            String cand = sanitized + "_" + num;
            boolean match = false;
            for (StVariable v : page.getStVariables()) {
                if (v.getName().equalsIgnoreCase(cand)) {
                    match = true;
                    break;
                }
            }
            if (!match) return cand;
            num++;
        }
    }

    private void actionFormatCode() {
        if (page == null) return;
        String cur = codePane.getText();
        String formatted = StLanguageServer.formatCode(cur);
        if (formatted.equals(cur)) return;
        int caret = Math.min(codePane.getCaretPosition(), formatted.length());
        page.setStCode(formatted);
        if (project != null) project.setDirty(true);
        replaceTextSingleUndo(formatted);
        codePane.setCaretPosition(caret);
        applySyntaxHighlighting();
        validateStCode();
        gutter.repaint();
    }

    private static String extractTokenAtOffset(String text, int offset) {
        if (text == null || offset < 0 || offset >= text.length()) return null;
        char c = text.charAt(offset);
        if (!Character.isLetterOrDigit(c) && c != '_') {
            if (offset > 0 && (Character.isLetterOrDigit(text.charAt(offset - 1)) || text.charAt(offset - 1) == '_')) {
                offset--;
            } else {
                return null;
            }
        }
        int start = offset;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1)) || text.charAt(start - 1) == '_')) {
            start--;
        }
        int end = offset;
        while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) {
            end++;
        }
        return text.substring(start, end);
    }

    private final class VarTableModel extends AbstractTableModel {
        private final String[] cols = {"Scope", "Name", "Type", "Initial Value", "Runtime Value", "Description"};

        @Override
        public int getRowCount() {
            return page == null ? 0 : page.getStVariables().size();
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
            if (page == null || rowIndex < 0 || rowIndex >= page.getStVariables().size()) return "";
            StVariable v = page.getStVariables().get(rowIndex);
            return switch (columnIndex) {
                case 0 -> v.getScope();
                case 1 -> v.getName();
                case 2 -> v.getDataType();
                case 3 -> v.getInitialValue();
                case 4 -> v.getDataType().formatRuntimeValue(v.getRuntimeValue(), false);
                case 5 -> v.getDescription();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (page == null || rowIndex < 0 || rowIndex >= page.getStVariables().size()) return;
            StVariable v = page.getStVariables().get(rowIndex);
            switch (columnIndex) {
                case 0 -> {
                    if (aValue instanceof StVariable.Scope s) v.setScope(s);
                }
                case 1 -> v.setName(String.valueOf(aValue));
                case 2 -> {
                    if (aValue instanceof DataType dt) v.setDataType(dt);
                }
                case 3 -> v.setInitialValue(String.valueOf(aValue));
                case 4 -> {
                    try {
                        String s = String.valueOf(aValue).trim();
                        if ("TRUE".equalsIgnoreCase(s)) v.setRuntimeValue(1.0);
                        else if ("FALSE".equalsIgnoreCase(s)) v.setRuntimeValue(0.0);
                        else v.setRuntimeValue(Double.parseDouble(s));
                    } catch (NumberFormatException ignored) {}
                }
                case 5 -> v.setDescription(String.valueOf(aValue));
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
            if (columnIndex != 4) {
                syncTableToCode();
            }
            syncMacroCatalogIfNeeded();
        }
    }

    private static final class SquigglyUnderlinePainter implements Highlighter.HighlightPainter {
        private final Color color;

        SquigglyUnderlinePainter(Color color) {
            this.color = color;
        }

        @Override
        public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
            try {
                Rectangle2D r0 = c.modelToView2D(p0);
                Rectangle2D r1 = c.modelToView2D(p1);
                if (r0 == null || r1 == null) return;
                int y = (int) (r0.getY() + r0.getHeight() - 1);
                int x1 = (int) r0.getX();
                int x2 = (int) ((r0.getY() == r1.getY()) ? r1.getX() : r0.getX() + 30);
                if (x2 <= x1) x2 = x1 + 12;
                g.setColor(color);
                for (int x = x1; x < x2; x += 4) {
                    g.drawLine(x, y, x + 2, y + 2);
                    g.drawLine(x + 2, y + 2, Math.min(x + 4, x2), y);
                }
            } catch (Exception ignored) {}
        }
    }

    /** One suggestion: a coloured kind tag, the name, and its type or signature in grey on the right. */
    private static final class CompletionCellRenderer extends JPanel implements ListCellRenderer<StLanguageServer.CompletionItem> {
        private static final Color VAR = new Color(0x8E24AA), GLOBAL = new Color(0x00838F), IO = new Color(0xE65100),
                FN = new Color(0x00897B), FB = new Color(0x1E88E5), KW = new Color(0x3949AB), SNIP = new Color(0x43A047);
        private final JLabel kind = new JLabel();
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();

        CompletionCellRenderer() {
            super(new BorderLayout(AppFonts.scaled(6), 0));
            setBorder(BorderFactory.createEmptyBorder(0, AppFonts.scaled(4), 0, AppFonts.scaled(8)));
            kind.setHorizontalAlignment(SwingConstants.CENTER);
            kind.setPreferredSize(new Dimension(AppFonts.scaled(34), 1));
            kind.setFont(AppFonts.canvasMono(9.5f).deriveFont(Font.BOLD));
            kind.setOpaque(false);
            JPanel left = new JPanel(new BorderLayout(AppFonts.scaled(6), 0));
            left.setOpaque(false);
            left.add(kind, BorderLayout.WEST);
            left.add(name, BorderLayout.CENTER);
            add(left, BorderLayout.CENTER);
            add(detail, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends StLanguageServer.CompletionItem> list,
                                                      StLanguageServer.CompletionItem item, int index, boolean isSelected, boolean cellHasFocus) {
            String tag;
            Color c;
            switch (item.kind()) {
                case VARIABLE -> { tag = "VAR"; c = VAR; }
                case GLOBAL -> { tag = "TAG"; c = GLOBAL; }
                case HARDWARE_IO -> { tag = "I/O"; c = IO; }
                case FUNCTION -> { tag = "FN"; c = FN; }
                case FUNCTION_BLOCK -> { tag = "FB"; c = FB; }
                case KEYWORD -> { tag = "KW"; c = KW; }
                default -> { tag = "SNIP"; c = SNIP; }
            }
            Color bg = isSelected ? list.getSelectionBackground() : list.getBackground();
            Color fg = isSelected ? list.getSelectionForeground() : list.getForeground();
            setBackground(bg);
            kind.setText(tag);
            kind.setForeground(isSelected ? fg : c);
            name.setFont(list.getFont());
            name.setText(item.label());
            name.setForeground(fg);
            detail.setFont(list.getFont().deriveFont(list.getFont().getSize2D() - 1f));
            detail.setText(item.detail());
            detail.setForeground(isSelected ? fg : UIManager.getColor("Label.disabledForeground"));
            setToolTipText(item.doc());
            return this;
        }
    }

    private static final class LineNumberGutter extends JPanel {
        private final JTextPane pane;
        private List<StLanguageServer.Diagnostic> diagnostics = List.of();

        LineNumberGutter(JTextPane pane) {
            this.pane = pane;
            applyGutterTheme();
            ToolTipManager.sharedInstance().registerComponent(this);
        }

        @Override
        public void updateUI() {
            super.updateUI();
            applyGutterTheme();
        }

        private void applyGutterTheme() {
            boolean dark = AppSettings.get().isDarkMode();
            setBackground(dark ? new Color(0x22, 0x25, 0x2A) : new Color(0xEC, 0xEE, 0xF2));
            setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1,
                    dark ? new Color(0x45, 0x4B, 0x54) : new Color(0xB8, 0xBE, 0xC8)));
        }

        void setDiagnostics(List<StLanguageServer.Diagnostic> diags) {
            this.diagnostics = diags == null ? List.of() : new ArrayList<>(diags);
            repaint();
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int lineHeight = pane.getFontMetrics(pane.getFont()).getHeight();
            int line = Math.max(1, e.getY() / lineHeight + 1);
            List<StLanguageServer.Diagnostic> matches = diagnostics.stream()
                    .filter(d -> d.line() == line)
                    .toList();
            if (matches.isEmpty()) return null;
            StringBuilder sb = new StringBuilder("<html><b>Line ").append(line).append(":</b><br>");
            for (StLanguageServer.Diagnostic d : matches) {
                String color = d.severity() == StLanguageServer.Severity.ERROR ? "#D32F2F" : "#E65100";
                sb.append("<span style='color:").append(color).append(";'>")
                        .append(d.severity()).append(": ").append(d.message())
                        .append("</span><br>");
            }
            sb.append("</html>");
            return sb.toString();
        }

        @Override
        public Dimension getPreferredSize() {
            int lines = Math.max(1, countLines());
            int digits = Math.max(3, String.valueOf(lines).length());
            Font f = AppFonts.canvasMono(12f);
            FontMetrics fm = getFontMetrics(f);
            int w = fm.charWidth('0') * digits + AppFonts.scaled(20);
            return new Dimension(w, pane.getPreferredSize().height);
        }

        private static final Color GUTTER_ERROR_COLOR = new Color(0xD3, 0x2F, 0x2F);
        private static final Color GUTTER_WARN_COLOR = new Color(0xF5, 0x7C, 0x00);
        private static Color gutterTextColor() {
            return AppSettings.get().isDarkMode() ? new Color(0xC8, 0xD0, 0xDC) : new Color(0x55, 0x60, 0x70);
        }

        private int countLines() {
            return Math.max(1, pane.getDocument().getDefaultRootElement().getElementCount());
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (g instanceof java.awt.Graphics2D g2) {
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            }
            Font gutterFont = AppFonts.canvasMono(12f);
            FontMetrics fm = g.getFontMetrics(gutterFont);
            FontMetrics paneFm = pane.getFontMetrics(pane.getFont());
            int lineHeight = Math.max(1, paneFm.getHeight());
            int ascent = paneFm.getAscent();
            int lines = countLines();

            java.awt.Rectangle clip = g.getClipBounds();
            int startLine = 1;
            int endLine = lines;
            if (clip != null) {
                startLine = Math.max(1, (clip.y - 2) / lineHeight + 1);
                endLine = Math.min(lines, (clip.y + clip.height) / lineHeight + 2);
            }

            java.util.Map<Integer, StLanguageServer.Severity> diagByLine = java.util.Collections.emptyMap();
            if (!diagnostics.isEmpty()) {
                diagByLine = new java.util.HashMap<>();
                for (StLanguageServer.Diagnostic d : diagnostics) {
                    diagByLine.merge(d.line(), d.severity(),
                            (a, b) -> (a == StLanguageServer.Severity.ERROR || b == StLanguageServer.Severity.ERROR)
                                    ? StLanguageServer.Severity.ERROR : a);
                }
            }

            g.setFont(gutterFont);
            int y = ascent + 2 + (startLine - 1) * lineHeight;
            for (int i = startLine; i <= endLine; i++) {
                StLanguageServer.Severity sev = diagByLine.get(i);
                if (sev != null) {
                    g.setColor(sev == StLanguageServer.Severity.ERROR ? GUTTER_ERROR_COLOR : GUTTER_WARN_COLOR);
                    g.fillOval(3, y - ascent + 2, 7, 7);
                }
                g.setColor(gutterTextColor());
                String s = Integer.toString(i);
                int x = getWidth() - fm.stringWidth(s) - 6;
                g.drawString(s, x, y);
                y += lineHeight;
            }
        }
    }

    public boolean isEditorFocused() {
        return codePane.hasFocus();
    }

    public void cutEditorSelection() {
        codePane.cut();
    }

    public void copyEditorSelection() {
        codePane.copy();
    }

    public void pasteEditorSelection() {
        codePane.paste();
    }

    /** Puts the caret at the start of a 1-based line and scrolls it into view. */
    public void goToLine(int line) {
        javax.swing.text.Element root = codePane.getDocument().getDefaultRootElement();
        int idx = Math.clamp(line - 1, 0, Math.max(0, root.getElementCount() - 1));
        javax.swing.text.Element el = root.getElement(idx);
        codePane.requestFocusInWindow();
        codePane.select(el.getStartOffset(), Math.max(el.getStartOffset(), el.getEndOffset() - 1));
        try {
            java.awt.geom.Rectangle2D r = codePane.modelToView2D(el.getStartOffset());
            if (r != null) codePane.scrollRectToVisible(r.getBounds());
        } catch (javax.swing.text.BadLocationException ignored) {
            // Line just vanished.
        }
    }

    public void selectAllEditorText() {
        codePane.selectAll();
    }

    public void deleteEditorSelection() {
        int start = codePane.getSelectionStart();
        int end = codePane.getSelectionEnd();
        if (end > start) {
            try {
                codePane.getDocument().remove(start, end - start);
            } catch (BadLocationException ignored) {}
        }
    }

    public void dispose() {
        completionDebounce.stop();
        highlightDebounce.stop();
        hideCompletionPopup();
        if (completionWindow != null) {
            completionWindow.dispose();
            completionWindow = null;
        }
    }

    public String getWordAtCaret() {
        String sel = codePane.getSelectedText();
        if (sel != null && !sel.isBlank()) {
            return sel.trim();
        }
        try {
            String text = codePane.getDocument().getText(0, codePane.getDocument().getLength());
            int pos = Math.min(codePane.getCaretPosition(), text.length());
            int start = pos;
            while (start > 0 && isIdentChar(text.charAt(start - 1))) {
                start--;
            }
            int end = pos;
            while (end < text.length() && isIdentChar(text.charAt(end))) {
                end++;
            }
            return text.substring(start, end).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
