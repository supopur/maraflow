package cz.maramat.ui.panels;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockDefinition;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.Page;
import cz.maramat.settings.AppSettings;
import cz.maramat.ui.AppFonts;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.KeyEvent;
import java.io.InputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

public class LibraryTreePanel extends JPanel {

    private static final Set<String> STUB_BLOCK_IDS = Set.of(
            "Comm.ModbusTCP.MbTcpRead",
            "Comm.ModbusTCP.MbTcpWrite",
            "Comm.I2C.I2CRead",
            "Comm.I2C.I2CWrite",
            "Comm.SPI.SPITransfer"
    );

    private final JTree tree;
    private final DefaultMutableTreeNode rootNode;
    private final DefaultTreeModel treeModel;
    private final JTextField searchField;
    private final JPanel searchBarPanel;

    private Page activePage = null;
    private boolean wasSearching = false;
    private boolean lastIsLd = false;
    private Set<String> savedNormalExpandedPaths = null;
    private Properties blockSummaries = null;
    private KeyEventDispatcher keyDispatcher = null;

    public LibraryTreePanel() {
        super(new BorderLayout());
        rootNode = new DefaultMutableTreeNode("Library");
        treeModel = new DefaultTreeModel(rootNode);
        tree = new JTree(treeModel);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(18);
        tree.putClientProperty("JTree.lineStyle", "Angled");
        tree.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        installTreeRenderer();

        // Standard file-like drag and drop for implemented leaf nodes only
        tree.setDragEnabled(true);
        tree.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent c) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                TreePath path = tree.getSelectionPath();
                if (path == null) return null;
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                if (!node.isLeaf()) return null;
                Object userObj = node.getUserObject();
                if (userObj instanceof BlockDefinition def && !isStubBlock(def.getId())) {
                    return new StringSelection(def.getId());
                }
                return null;
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                // Reset search mode only after a completed drop, without stealing focus from drop target
                if (data != null && action != TransferHandler.NONE && !searchField.getText().isEmpty()) {
                    searchField.setText("");
                }
            }
        });

        searchField = new JTextField();
        searchField.setFont(AppFonts.uiPlain());
        searchField.putClientProperty("JTextField.placeholderText", "Search blocks...");
        searchField.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onSearchChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { onSearchChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { onSearchChanged(); }
        });

        searchBarPanel = new JPanel(new BorderLayout());
        searchBarPanel.add(searchField, BorderLayout.CENTER);
        updateSearchBarChrome();

        rebuildTree();

        JScrollPane scroll = new JScrollPane(tree);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);
        add(searchBarPanel, BorderLayout.SOUTH);
    }

    public static boolean isStubBlock(String defId) {
        return defId != null && STUB_BLOCK_IDS.contains(defId);
    }

    private void installTreeRenderer() {
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean expanded,
                                                          boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(t, value, sel, expanded, leaf, row, hasFocus);
                setFont(AppFonts.ui(Font.PLAIN, 11));
                setOpenIcon(null);
                setClosedIcon(null);
                setLeafIcon(null);
                if (value instanceof DefaultMutableTreeNode dmtn
                        && dmtn.getUserObject() instanceof BlockDefinition def
                        && isStubBlock(def.getId())) {
                    if (!sel) {
                        Color dis = UIManager.getColor("Label.disabledForeground");
                        setForeground(dis != null ? dis : Color.GRAY);
                    }
                    setToolTipText("Not implemented yet");
                } else {
                    setToolTipText(null);
                }
                return this;
            }
        });
    }

    private void updateSearchBarChrome() {
        if (searchBarPanel == null) return;
        boolean dark = AppSettings.get().isDarkMode();
        Color borderCol = dark ? new Color(0x45, 0x4B, 0x54) : new Color(0x9A, 0xA6, 0xB4);
        searchBarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, borderCol),
                BorderFactory.createEmptyBorder(3, 4, 3, 4)
        ));
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (tree != null) {
            installTreeRenderer();
        }
        if (searchField != null) {
            searchField.setFont(AppFonts.uiPlain());
        }
        updateSearchBarChrome();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (keyDispatcher == null) {
            keyDispatcher = this::dispatchLibraryKeyEvent;
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);
        }
    }

    @Override
    public void removeNotify() {
        if (keyDispatcher != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
            keyDispatcher = null;
        }
        super.removeNotify();
    }

    private boolean dispatchLibraryKeyEvent(KeyEvent e) {
        if (!isShowing()) return false;
        Container rootScope = SwingUtilities.getAncestorOfClass(DockableSectionPanel.class, this);
        if (rootScope == null) rootScope = this;

        KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        Window libWin = SwingUtilities.getWindowAncestor(rootScope);
        Component focusOwner = kfm.getFocusOwner();
        boolean libFocused = libWin != null && kfm.getActiveWindow() == libWin
                && focusOwner != null && SwingUtilities.isDescendingFrom(focusOwner, rootScope);
        if (!libFocused) return false;

        boolean inSearchField = (focusOwner == searchField);
        if (e.getID() == KeyEvent.KEY_PRESSED && e.getKeyCode() == KeyEvent.VK_ESCAPE) {
            if (!searchField.getText().isEmpty()) {
                searchField.setText("");
                tree.requestFocusInWindow();
                return true;
            }
            return false;
        }

        if (inSearchField) {
            if (e.getID() == KeyEvent.KEY_PRESSED &&
                    (e.getKeyCode() == KeyEvent.VK_DOWN || e.getKeyCode() == KeyEvent.VK_UP)) {
                moveLeafSelection(e.getKeyCode() == KeyEvent.VK_DOWN ? 1 : -1);
                return true;
            }
            return false;
        }

        // Redirect typing when Library is focused AND mouse pointer is over the Library sub-window
        if (!isMouseOver(rootScope)) return false;
        if (e.isControlDown() || e.isMetaDown() || (e.isAltDown() && !e.isAltGraphDown())) {
            return false;
        }

        if (e.getID() == KeyEvent.KEY_PRESSED && e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
            String cur = searchField.getText();
            if (!cur.isEmpty()) {
                searchField.setText(cur.substring(0, cur.length() - 1));
            }
            focusSearchFieldAtEnd();
            e.consume();
            return true;
        }

        if (e.getID() == KeyEvent.KEY_TYPED) {
            char ch = e.getKeyChar();
            if (ch >= 32 && ch != 127 && !Character.isISOControl(ch)) {
                searchField.setText(searchField.getText() + ch);
                focusSearchFieldAtEnd();
                e.consume();
                return true;
            }
        }
        return false;
    }

    private void focusSearchFieldAtEnd() {
        searchField.requestFocusInWindow();
        searchField.setCaretPosition(searchField.getDocument().getLength());
        SwingUtilities.invokeLater(() -> {
            if (searchField.hasFocus()) {
                searchField.setCaretPosition(searchField.getDocument().getLength());
            }
        });
    }

    private static boolean isMouseOver(Container comp) {
        if (!comp.isShowing()) return false;
        try {
            PointerInfo pi = MouseInfo.getPointerInfo();
            if (pi == null) return false;
            Point pt = new Point(pi.getLocation());
            SwingUtilities.convertPointFromScreen(pt, comp);
            return new Rectangle(0, 0, comp.getWidth(), comp.getHeight()).contains(pt);
        } catch (Exception ex) {
            return false;
        }
    }

    private void moveLeafSelection(int delta) {
        int rows = tree.getRowCount();
        if (rows == 0) return;
        int cur = tree.getMinSelectionRow();
        int idx = (cur < 0) ? (delta > 0 ? 0 : rows - 1) : cur + delta;
        while (idx >= 0 && idx < rows) {
            TreePath tp = tree.getPathForRow(idx);
            if (tp != null && tp.getLastPathComponent() instanceof DefaultMutableTreeNode dmtn && dmtn.isLeaf()) {
                tree.setSelectionPath(tp);
                tree.scrollPathToVisible(tp);
                return;
            }
            idx += delta;
        }
    }

    private void onSearchChanged() {
        rebuildTree();
    }

    public void setActivePage(Page activePage) {
        this.activePage = activePage;
        boolean isLd = (activePage != null && activePage.getLanguage() == IecLanguage.LD);
        if (isLd != lastIsLd) {
            savedNormalExpandedPaths = null;
            lastIsLd = isLd;
        }
        rebuildTree();
    }

    public void rebuildTree() {
        String query = searchField != null ? searchField.getText().trim().toLowerCase(Locale.ROOT) : "";
        boolean isSearching = !query.isEmpty();

        Set<String> expandedToRestore = null;
        if (isSearching && !wasSearching) {
            savedNormalExpandedPaths = getExpandedPathStrings();
        } else if (!isSearching && wasSearching) {
            expandedToRestore = savedNormalExpandedPaths;
            savedNormalExpandedPaths = null;
        } else if (!isSearching) {
            expandedToRestore = getExpandedPathStrings();
        }
        wasSearching = isSearching;

        rootNode.removeAllChildren();
        Map<String, DefaultMutableTreeNode> folderNodes = new LinkedHashMap<>();

        boolean isLd = (activePage != null && activePage.getLanguage() == IecLanguage.LD);
        boolean isMacroPage = (activePage != null && activePage.isMacro());
        String currentMacroCleanName = isMacroPage && activePage.getName().length() > 1
                ? activePage.getName().substring(1).trim()
                : "";
        String[] tokens = isSearching ? query.split("\\s+") : new String[0];

        if (isLd) {
            if (!isSearching) {
                DefaultMutableTreeNode ldRoot = new DefaultMutableTreeNode("Ladder (LD)");
                folderNodes.put("Ladder (LD)", ldRoot);
                rootNode.add(ldRoot);
            }

            for (BlockDefinition def : BlockCatalog.getAllDefinitions().values()) {
                if (!def.getId().startsWith("Ladder.")) continue;
                if (isSearching && !matchesQuery(def, tokens)) continue;
                addDefToTree(def, folderNodes);
            }

            treeModel.reload();
            if (isSearching) {
                expandAllRowsAndSelectFirstLeaf();
            } else if (expandedToRestore != null && !expandedToRestore.isEmpty()) {
                restoreExpandedPathStrings(expandedToRestore);
            } else {
                for (int i = 0; i < tree.getRowCount(); i++) {
                    tree.expandRow(i);
                }
            }
            return;
        }

        if (!isSearching) {
            String[] topCategories = {
                    "Bool",
                    "Math",
                    "Control",
                    "I/O",
                    "Communication",
                    "Main",
                    "Macro",
                    "Visual"
            };
            for (String cat : topCategories) {
                DefaultMutableTreeNode n = new DefaultMutableTreeNode(cat);
                folderNodes.put(cat, n);
                rootNode.add(n);
            }
        }

        for (BlockDefinition def : BlockCatalog.getAllDefinitions().values()) {
            String id = def.getId();
            if (id.startsWith("Ladder.")) continue;
            if ((id.equals("Macro.MacroIn") || id.equals("Macro.MacroOut")) && !isMacroPage) {
                continue;
            }
            if (isMacroPage && id.startsWith("Macro.User.") && def.getTypeName().equalsIgnoreCase(currentMacroCleanName)) {
                continue;
            }
            if (isSearching && !matchesQuery(def, tokens)) {
                continue;
            }
            addDefToTree(def, folderNodes);
        }

        treeModel.reload();
        if (isSearching) {
            expandAllRowsAndSelectFirstLeaf();
        } else if (expandedToRestore != null && !expandedToRestore.isEmpty()) {
            restoreExpandedPathStrings(expandedToRestore);
        } else {
            for (int i = 0; i < tree.getRowCount(); i++) {
                TreePath tp = tree.getPathForRow(i);
                if (tp != null) {
                    String seg = tp.getLastPathComponent().toString();
                    if (seg.equals("Bool") || seg.equals("Visual") || seg.equals("Macro")) {
                        tree.expandRow(i);
                    }
                }
            }
        }
    }

    private void expandAllRowsAndSelectFirstLeaf() {
        for (int i = 0; i < tree.getRowCount(); i++) {
            tree.expandRow(i);
        }
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath tp = tree.getPathForRow(i);
            if (tp != null && tp.getLastPathComponent() instanceof DefaultMutableTreeNode dmtn && dmtn.isLeaf()) {
                tree.setSelectionPath(tp);
                tree.scrollPathToVisible(tp);
                break;
            }
        }
    }

    private boolean matchesQuery(BlockDefinition def, String[] tokens) {
        StringBuilder hay = new StringBuilder();
        hay.append(def.getTypeName()).append(' ')
                .append(def.getId()).append(' ')
                .append(def.getCategoryPath()).append(' ')
                .append(def.getInstancePrefix()).append(' ');
        for (BlockDefinition.PinSpec p : def.getDefaultInputs()) {
            hay.append(p.shortName()).append(' ').append(p.fullName()).append(' ');
        }
        for (BlockDefinition.PinSpec p : def.getDefaultOutputs()) {
            hay.append(p.shortName()).append(' ').append(p.fullName()).append(' ');
        }
        String summary = getSummaries().getProperty(def.getId());
        if (summary != null) {
            hay.append(summary);
        }
        String haystack = hay.toString().toLowerCase(Locale.ROOT);
        for (String tok : tokens) {
            if (!tok.isEmpty() && !haystack.contains(tok)) {
                return false;
            }
        }
        return true;
    }

    private Properties getSummaries() {
        if (blockSummaries != null) return blockSummaries;
        blockSummaries = new Properties();
        try (InputStream in = LibraryTreePanel.class.getResourceAsStream("/help/en/blocks/_summaries.properties")) {
            if (in != null) {
                blockSummaries.load(in);
            }
        } catch (Exception ignored) {
        }
        return blockSummaries;
    }

    private Set<String> getExpandedPathStrings() {
        Set<String> set = new HashSet<>();
        for (int i = 0; i < tree.getRowCount(); i++) {
            if (tree.isExpanded(i)) {
                TreePath path = tree.getPathForRow(i);
                if (path != null) {
                    set.add(pathToString(path));
                }
            }
        }
        return set;
    }

    private String pathToString(TreePath path) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < path.getPathCount(); i++) {
            if (i > 0) sb.append("/");
            sb.append(path.getPathComponent(i).toString());
        }
        return sb.toString();
    }

    private void restoreExpandedPathStrings(Set<String> expanded) {
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath path = tree.getPathForRow(i);
            if (path != null && expanded.contains(pathToString(path))) {
                tree.expandRow(i);
            }
        }
    }

    private void addDefToTree(BlockDefinition def, Map<String, DefaultMutableTreeNode> folderNodes) {
        String path = def.getCategoryPath();
        String[] parts = path.equals("I/O") ? new String[]{"I/O"} : path.split("/");
        DefaultMutableTreeNode parent = rootNode;
        String accum = "";
        for (String part : parts) {
            accum = accum.isEmpty() ? part : (accum + "/" + part);
            DefaultMutableTreeNode folder = folderNodes.get(accum);
            if (folder == null) {
                folder = new DefaultMutableTreeNode(part);
                folderNodes.put(accum, folder);
                parent.add(folder);
            }
            parent = folder;
        }
        parent.add(new DefaultMutableTreeNode(def));
    }

    public String getSelectedBlockDefinitionId() {
        TreePath path = tree.getSelectionPath();
        if (path == null) return null;
        if (path.getLastPathComponent() instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof BlockDefinition def) {
            return def.getId();
        }
        return null;
    }

    public boolean isTreeFocused() {
        return tree.hasFocus() || (searchField != null && searchField.hasFocus());
    }
}
