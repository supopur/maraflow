package cz.maramat.ui;

import cz.maramat.comm.MaraProtClient;
import cz.maramat.compiler.BytecodeCompiler;
import cz.maramat.compiler.BytecodeCompiler.CompilationReport;
import cz.maramat.compiler.MflwEmitter;
import cz.maramat.vm.NativeMaraVm;
import cz.maramat.help.HelpContext;
import cz.maramat.help.diagram.HelpCodeExporter;
import cz.maramat.io.MflProjectSerializer;
import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.GraphicElement;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.settings.AppSettings;
import cz.maramat.sim.BlockSorter;
import cz.maramat.sim.BlockSorter.OrderSortMode;
import cz.maramat.sim.SimulationEngine;
import cz.maramat.sim.SimulatorBridgeServer;
import cz.maramat.ui.canvas.FbdCanvas;
import cz.maramat.ui.input.Keymap;
import cz.maramat.ui.input.Platform;
import cz.maramat.ui.canvas.FloatingPageWindow;
import cz.maramat.ui.canvas.LadderCanvas;
import cz.maramat.ui.canvas.PageTabBar;
import cz.maramat.ui.canvas.StEditorPanel;
import cz.maramat.ui.dialogs.CommunicationDialog;
import cz.maramat.ui.dialogs.CompilationResultsDialog;
import cz.maramat.ui.dialogs.NewProjectWizardDialog;
import cz.maramat.ui.dialogs.PlcConfigDialog;
import cz.maramat.ui.dialogs.SettingsDialog;
import cz.maramat.ui.help.HelpWindow;
import cz.maramat.ui.panels.DockableSectionPanel;
import cz.maramat.ui.panels.HomeScreenPanel;
import cz.maramat.ui.panels.LibraryTreePanel;
import cz.maramat.ui.panels.PlcLogPanel;
import cz.maramat.ui.panels.ScopePanel;
import cz.maramat.ui.toolbar.EditorToolbar;
import cz.maramat.ui.toolbar.EditorToolbar.ToolMode;
import cz.maramat.undo.UndoManager50;
import cz.maramat.undo.UndoManager50.HistoryEntry;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MainWindow extends JFrame {

    private static final String CARD_HOME = "HOME";
    private static final String CARD_IDE = "IDE";
    private static final String EDITOR_CARD_FBD = "FBD";
    private static final String EDITOR_CARD_LD = "LD";
    private static final String EDITOR_CARD_ST = "ST";

    private Project project;
    private boolean projectOpen = false;
    private final UndoManager50 undoManager = new UndoManager50();
    private EditorToolbar.ToolbarListener toolbarListener;
    private final SimulationEngine simEngine;
    private final SimulatorBridgeServer simBridgeServer;
    private final cz.maramat.update.SoftwareUpdate softwareUpdate;

    private final CardLayout rootCardLayout = new CardLayout();
    private final JPanel rootCardPanel = new JPanel(rootCardLayout);
    private final HomeScreenPanel homeScreenPanel;

    private final LibraryTreePanel libraryTreePanel;
    private final DockableSectionPanel libraryDock;
    private final DockableSectionPanel editorDock;
    private final PlcLogPanel plcLogPanel;
    private final DockableSectionPanel plcLogDock;
    private final ScopePanel scopePanel;
    private final DockableSectionPanel scopeDock;

    private final JSplitPane horizontalSplit;
    private final JSplitPane verticalSplit;
    private final JSplitPane bottomHorizontalSplit;

    private final EditorToolbar editorToolbar;
    private final PageTabBar pageTabBar;
    private final CardLayout canvasCardLayout = new CardLayout();
    private final JPanel canvasCardPanel = new JPanel(canvasCardLayout);
    private final FbdCanvas fbdCanvas;
    private final LadderCanvas ladderCanvas;
    private final StEditorPanel stEditorPanel;

    private JCheckBoxMenuItem windowLibraryItem;
    private JCheckBoxMenuItem windowPlcLogItem;
    private JCheckBoxMenuItem windowScopeItem;
    private JCheckBoxMenuItem windowProblemsItem;
    private final cz.maramat.ui.panels.ProblemsPanel problemsPanel;
    private final DockableSectionPanel problemsDock;
    private javax.swing.Timer problemsTimer;
    private cz.maramat.ui.dialogs.FindReplaceDialog findReplaceDialog;
    private cz.maramat.ui.dialogs.CrossReferenceDialog crossReferenceDialog;
    private cz.maramat.ui.dialogs.TagManagerDialog tagManagerDialog;
    private final cz.maramat.ui.dialogs.ProjectHost projectHost = new cz.maramat.ui.dialogs.ProjectHost() {
        @Override
        public Project project() {
            return project;
        }

        @Override
        public int activePageIndex() {
            return pageTabBar.getActivePageIndex();
        }

        @Override
        public void navigate(cz.maramat.compiler.Problem.Location location) {
            navigateToProblem(location);
        }

        @Override
        public java.util.Set<Integer> edit(String actionName, java.util.function.Supplier<java.util.Set<Integer>> change) {
            return applyProjectEdit(actionName, change);
        }

        @Override
        public void showUsages(cz.maramat.model.xref.CrossReference.Symbol symbol) {
            openCrossReference(symbol);
        }
    };
    private JSplitPane bottomInnerSplit;
    private JMenu recentProjectsMenu;
    private final List<File> recentFiles = new ArrayList<>();
    private final List<FloatingPageWindow> floatingPageWindows = new ArrayList<>();

    public MainWindow() {
        cz.maramat.update.UpdateClient updates = cz.maramat.update.UpdateClient.forApp(
                "MaraFlow", cz.maramat.settings.OsPaths.getConfigDir("MaraFlow"));
        cz.maramat.update.FirmwareCheck.init(updates);
        this.softwareUpdate = new cz.maramat.update.SoftwareUpdate(updates, "maraflow", "MaraFlow",
                new cz.maramat.update.SoftwareUpdate.Host() {
                    @Override public java.awt.Window window() { return MainWindow.this; }
                    @Override public boolean prepareExit() { return confirmExitApplication(); }
                    @Override public void exitNow() { exitApplication(); }
                });
        this.project = Project.createDefaultSampleProject();
        this.plcLogPanel = new PlcLogPanel();
        this.problemsPanel = new cz.maramat.ui.panels.ProblemsPanel(this::navigateToProblem);
        this.simEngine = new SimulationEngine(this::onSimulationTickUiUpdate);
        this.scopePanel = new ScopePanel(() -> this.project, this.simEngine);

        this.simEngine.setOnStopHook(this::stopPlcWatchLoop);
        this.simEngine.addScopeListener(scopePanel::recordSample);
        this.simBridgeServer = new SimulatorBridgeServer(
                this.simEngine,
                () -> this.project,
                () -> SwingUtilities.invokeLater(this::onRemoteSimStateChanged)
        );
        this.simBridgeServer.startQuietly(SimulatorBridgeServer.DEFAULT_PORT);

        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                attemptExitApplication();
            }
        });
        setSize(1360, 840);
        setLayout(new BorderLayout());
        AppIcon.apply(this);

        // 0. Build Homescreen Panel
        homeScreenPanel = new HomeScreenPanel(new HomeScreenPanel.HomeScreenListener() {
            @Override
            public void onNewProjectWizard(IecLanguage preselectedLanguage) {
                actionNewProjectWizard(preselectedLanguage);
            }

            @Override
            public void onOpenProjectDialog() {
                actionOpenProject();
            }

            @Override
            public void onOpenRecentFile(File file) {
                openProjectFromFile(file);
            }

            @Override
            public void onClearRecentFiles() {
                recentFiles.clear();
                AppSettings.get().setRecentProjectPaths(List.of());
                homeScreenPanel.setRecentFiles(recentFiles);
                rebuildRecentProjectsMenu();
            }
        });
        for (String path : AppSettings.get().getRecentProjectPaths()) {
            File f = new File(path);
            if (f.exists()) {
                recentFiles.add(f);
            }
        }
        homeScreenPanel.setRecentFiles(recentFiles);

        // 1. Build Library Dock (Left — Pop-Outable / Undockable)
        libraryTreePanel = new LibraryTreePanel();
        libraryDock = new DockableSectionPanel(
                "Library",
                libraryTreePanel,
                () -> {
                    windowLibraryItem.setSelected(false);
                    updateLibraryDockLayout();
                },
                true,
                this::updateLibraryDockLayout,
                () -> {
                    windowLibraryItem.setSelected(true);
                    updateLibraryDockLayout();
                }
        );
        libraryDock.setPreferredSize(new Dimension(215, 0));

        // 2. Build Main FBD + Ladder (LD) + Structured Text (ST) Editor Section (Center)
        toolbarListener = createToolbarListener();
        editorToolbar = new EditorToolbar(undoManager, toolbarListener);
        FbdCanvas.CanvasEditListener editListener = createCanvasEditListener();
        fbdCanvas = new FbdCanvas(project, simEngine, editListener);
        ladderCanvas = new LadderCanvas(project, simEngine, editListener);
        fbdCanvas.setFindUsagesHandler(name -> projectHost.showUsages(
                new cz.maramat.model.xref.CrossReference.Symbol(cz.maramat.model.xref.CrossReference.SymbolKind.BLOCK, name)));
        stEditorPanel = new StEditorPanel(project, project.getPages().getFirst(), () -> {
            if (simEngine.getState() != SimulationEngine.State.STOPPED) {
                simEngine.stopSimulation(project);
                if (MainWindow.this.stEditorPanel != null) {
                    MainWindow.this.stEditorPanel.resetVariableTable();
                }
                editorToolbar.updateSimState(simEngine.getState());
                plcLogPanel.appendLog("Simulation / Watch stopped due to ST edit.");
            }
            // Only a macro's declarations change what the library offers.
            Page active = getActivePage();
            if (active != null && active.isMacro()) libraryTreePanel.rebuildTree();
            refreshTitles();
        });
        stEditorPanel.setUndoFallback(() -> performUndo(1), () -> performRedo(1));
        stEditorPanel.setGlobalNavigator(name -> {
            boolean tag = project.getSymbolicTags().keySet().stream().anyMatch(t -> t.equalsIgnoreCase(name));
            openCrossReference(new cz.maramat.model.xref.CrossReference.Symbol(
                    tag ? cz.maramat.model.xref.CrossReference.SymbolKind.TAG : cz.maramat.model.xref.CrossReference.SymbolKind.REGISTER, name));
        });
        stEditorPanel.setMacroNavigator(macroName -> editListener.onInspectMacroPage(macroName));

        JScrollPane fbdScroll = new JScrollPane(fbdCanvas);
        fbdScroll.setBorder(null);
        fbdScroll.getVerticalScrollBar().setUnitIncrement(16);
        fbdScroll.getHorizontalScrollBar().setUnitIncrement(16);

        JScrollPane ldScroll = new JScrollPane(ladderCanvas);
        ldScroll.setBorder(null);
        ldScroll.getVerticalScrollBar().setUnitIncrement(16);
        ldScroll.getHorizontalScrollBar().setUnitIncrement(16);

        canvasCardPanel.add(fbdScroll, EDITOR_CARD_FBD);
        canvasCardPanel.add(ldScroll, EDITOR_CARD_LD);
        canvasCardPanel.add(stEditorPanel, EDITOR_CARD_ST);

        pageTabBar = new PageTabBar(project, new PageTabBar.PageTabListener() {
            @Override
            public void onActivePageChanged(int pageIndex) {
                syncActivePageToCanvases(pageIndex);
            }

            @Override
            public void onPagesStructureChanged() {
                undoManager.clear();
                for (FloatingPageWindow fpw : new ArrayList<>(floatingPageWindows)) {
                    if (!project.getPages().contains(fpw.getPage())) {
                        fpw.closeWindow();
                    } else {
                        fpw.refreshTitle();
                    }
                }
                libraryTreePanel.rebuildTree();
                refreshTitles();
            }

            @Override
            public void onPagePoppedOut(int pageIndex, Point screenPt) {
                actionPopOutPage(pageIndex, screenPt);
            }
        });

        JPanel topEditorChrome = new JPanel(new BorderLayout());
        topEditorChrome.add(editorToolbar, BorderLayout.NORTH);
        topEditorChrome.add(pageTabBar, BorderLayout.SOUTH);

        JPanel editorBody = new JPanel(new BorderLayout());
        editorBody.add(topEditorChrome, BorderLayout.NORTH);
        editorBody.add(canvasCardPanel, BorderLayout.CENTER);

        editorDock = new DockableSectionPanel(project.formatEditorPanelTitle(), editorBody, null);

        // 3. Build Scope Dock (Docked at Bottom by Default — Pop-Outable / Undockable)
        scopeDock = new DockableSectionPanel(
                "Scope",
                scopePanel,
                () -> {
                    windowScopeItem.setSelected(false);
                    updateBottomDockLayout();
                },
                true,
                this::updateBottomDockLayout,
                () -> {
                    windowScopeItem.setSelected(true);
                    updateBottomDockLayout();
                }
        );
        scopeDock.setPreferredSize(new Dimension(0, 195));

        // 4. Build PLC Log Dock (Pop-Outable / Undockable)
        plcLogDock = new DockableSectionPanel(
                "PLC Log",
                plcLogPanel,
                () -> {
                    windowPlcLogItem.setSelected(false);
                    updateBottomDockLayout();
                },
                true,
                this::updateBottomDockLayout,
                () -> {
                    windowPlcLogItem.setSelected(true);
                    updateBottomDockLayout();
                }
        );
        plcLogDock.setPreferredSize(new Dimension(360, 195));

        // 4b. Problems Dock: live project check
        problemsDock = new DockableSectionPanel(
                "Problems",
                problemsPanel,
                () -> {
                    windowProblemsItem.setSelected(false);
                    updateBottomDockLayout();
                },
                true,
                this::updateBottomDockLayout,
                () -> {
                    windowProblemsItem.setSelected(true);
                    updateBottomDockLayout();
                }
        );
        problemsDock.setPreferredSize(new Dimension(420, 195));
        editorToolbar.setProblemsAction(this::showProblemsDock);
        problemsPanel.setOnCountsChanged(() -> editorToolbar.setProblemCounts(
                problemsPanel.count(cz.maramat.compiler.Problem.Severity.ERROR),
                problemsPanel.count(cz.maramat.compiler.Problem.Severity.WARNING)));
        problemsTimer = new javax.swing.Timer(900, e -> runProjectCheck());
        problemsTimer.setRepeats(true);
        problemsTimer.start();

        bottomHorizontalSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        bottomHorizontalSplit.setBorder(null);
        bottomHorizontalSplit.setResizeWeight(0.65);

        verticalSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editorDock, null);
        verticalSplit.setBorder(null);
        verticalSplit.setDividerSize(0);
        verticalSplit.setResizeWeight(1.0);

        horizontalSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, libraryDock, verticalSplit);
        horizontalSplit.setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        horizontalSplit.setBackground(new Color(0x7A, 0x8A, 0x99));
        horizontalSplit.setDividerSize(4);
        horizontalSplit.setDividerLocation(215);

        rootCardPanel.add(homeScreenPanel, CARD_HOME);
        rootCardPanel.add(horizontalSplit, CARD_IDE);
        add(rootCardPanel, BorderLayout.CENTER);

        // 5. Top Menu Bar & Keybindings
        setJMenuBar(buildMenuBar());
        installDesktopHandlers();
        updateBottomDockLayout();

        // Show Homescreen on initial startup
        showHomeScreen();
        setLocationRelativeTo(null);
    }

    private boolean confirmDiscardUnsavedChanges(String actionTitle) {
        if (!projectOpen || project == null || !project.isDirty()) {
            return true;
        }
        Object[] options = {"Save", "Discard", "Cancel"};
        int choice = JOptionPane.showOptionDialog(
                this,
                "You have unsaved changes in '" + project.getProjectName() + "'.\nSave before continuing?",
                actionTitle,
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[0]
        );
        if (choice == 0) {
            return actionSaveProject(false);
        }
        return choice == 1;
    }

    private void showHomeScreen() {
        if (!confirmDiscardUnsavedChanges("Close Project")) return;
        for (FloatingPageWindow fpw : new ArrayList<>(floatingPageWindows)) {
            fpw.closeWindow();
        }
        floatingPageWindows.clear();
        simEngine.stopSimulation(project);
        projectOpen = false;
        refreshProjectTools();
        applyProtectedTint(false);
        homeScreenPanel.setRecentFiles(recentFiles);
        rootCardLayout.show(rootCardPanel, CARD_HOME);
        setTitle("Maraflow V" + cz.maramat.update.UpdateClient.displayVersion(Project.VERSION) + " - PLC Programming Environment");
    }

    private void loadProjectIntoWorkspace(Project newProj) {
        for (FloatingPageWindow fpw : new ArrayList<>(floatingPageWindows)) {
            fpw.closeWindow();
        }
        floatingPageWindows.clear();
        simEngine.stopSimulation(project);
        this.project = newProj;
        scopePanel.loadProject(newProj);
        this.projectOpen = true;
        undoManager.clear();
        BlockCatalog.syncMacrosFromProject(project);
        libraryTreePanel.rebuildTree();
        pageTabBar.setProject(project);
        editorToolbar.setDefaultThreadSelection(project.getDefaultThreadId());
        syncActivePageToCanvases(0);
        rootCardLayout.show(rootCardPanel, CARD_IDE);
        refreshProjectTools();
        refreshTitles();
        applyProtectedTint(project.isProtectedProject());
    }

    /** Tints the editors while a protected (classroom test) project is open. */
    private void applyProtectedTint(boolean protectedProject) {
        if (EditorBackground.isProtectedProject() == protectedProject) return;
        EditorBackground.setProtectedProject(protectedProject);
        SwingUtilities.updateComponentTreeUI(this);
        repaint();
    }

    private void syncActivePageToCanvases(int pageIndex) {
        if (project == null || project.getPages().isEmpty()) return;
        int idx = Math.clamp(pageIndex, 0, project.getPages().size() - 1);
        Page activePage = project.getPages().get(idx);
        libraryTreePanel.setActivePage(activePage);
        fbdCanvas.setProjectAndPage(project, idx);
        ladderCanvas.setProjectAndPage(project, idx);
        stEditorPanel.setPage(project, activePage);
        editorToolbar.setActivePageLanguage(activePage.getLanguage());
        if (activePage.getLanguage() == IecLanguage.LD) {
            canvasCardLayout.show(canvasCardPanel, EDITOR_CARD_LD);
            ladderCanvas.requestFocusInWindow();
        } else if (activePage.getLanguage() == IecLanguage.ST) {
            canvasCardLayout.show(canvasCardPanel, EDITOR_CARD_ST);
            stEditorPanel.focusCode();
        } else {
            canvasCardLayout.show(canvasCardPanel, EDITOR_CARD_FBD);
            fbdCanvas.requestFocusInWindow();
        }
        refreshTitles();
    }

    private boolean isActivePageLadder() {
        if (project == null || project.getPages().isEmpty()) return false;
        int idx = Math.clamp(pageTabBar.getActivePageIndex(), 0, project.getPages().size() - 1);
        return project.getPages().get(idx).getLanguage() == IecLanguage.LD;
    }

    private boolean isActivePageSt() {
        if (project == null || project.getPages().isEmpty()) return false;
        int idx = Math.clamp(pageTabBar.getActivePageIndex(), 0, project.getPages().size() - 1);
        return project.getPages().get(idx).getLanguage() == IecLanguage.ST;
    }

    private void actionCopyHelpCode() {
        if (project == null || project.getPages().isEmpty()) return;
        int idx = Math.clamp(pageTabBar.getActivePageIndex(), 0, project.getPages().size() - 1);
        Page activePage = project.getPages().get(idx);
        boolean includeLive = simEngine.getState() != SimulationEngine.State.STOPPED;

        String exported;
        if (activePage.getLanguage() == IecLanguage.LD) {
            exported = HelpCodeExporter.exportLd(activePage, includeLive);
        } else if (activePage.getLanguage() == IecLanguage.ST) {
            exported = HelpCodeExporter.exportSt(activePage.getStCode());
        } else {
            exported = HelpCodeExporter.exportFbd(
                    activePage,
                    fbdCanvas.getSelectedBlockIds(),
                    fbdCanvas.getSelectedGraphicIds(),
                    includeLive
            );
        }

        if (exported == null || exported.isBlank()) {
            JOptionPane.showMessageDialog(this, "Nothing to export on the active page.", "Copy Help Code", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(exported), null);
        JOptionPane.showMessageDialog(this, "Help Markdown code copied to clipboard.", "Copy Help Code", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onRemoteSimStateChanged() {
        if (editorToolbar != null) {
            editorToolbar.updateSimState(simEngine.getState());
            editorToolbar.updateEStopButtonVisual(simEngine.isEStopActive());
        }
        onSimulationTickUiUpdate();
    }

    private void onSimulationTickUiUpdate() {
        boolean stopped = simEngine.getState() == SimulationEngine.State.STOPPED;
        if (fbdCanvas != null) {
            fbdCanvas.repaint();
        }
        if (ladderCanvas != null) {
            ladderCanvas.repaint();
        }
        if (stEditorPanel != null) {
            if (stopped) {
                stEditorPanel.resetVariableTable();
            } else {
                stEditorPanel.refreshRuntimeValues();
            }
        }
        for (FloatingPageWindow fpw : floatingPageWindows) {
            fpw.refreshSimulationState(stopped);
        }
        if (editorToolbar != null) {
            editorToolbar.updateSimState(simEngine.getState());
            editorToolbar.updateEStopButtonVisual(simEngine.isEStopActive());
        }
    }

    private void actionPopOutPage(int pageIndex, Point screenPt) {
        if (project == null || pageIndex < 0 || pageIndex >= project.getPages().size()) return;
        Page page = project.getPages().get(pageIndex);

        // Check if window already open for this page
        for (FloatingPageWindow fpw : floatingPageWindows) {
            if (fpw.getPage() == page) {
                fpw.setVisible(true);
                return;
            }
        }

        final FloatingPageWindow[] holder = new FloatingPageWindow[1];
        FbdCanvas.CanvasEditListener baseListener = createCanvasEditListener();
        FbdCanvas.CanvasEditListener floatingListener = new FbdCanvas.CanvasEditListener() {
            @Override public void onBeforePageEdit(String actionName, Page snapshotBefore) {
                baseListener.onBeforePageEdit(actionName, snapshotBefore);
            }
            @Override public void onAfterPageEdit(String actionName, Page snapshotBefore, Page snapshotAfter) {
                int idx = holder[0] != null ? project.getPages().indexOf(holder[0].getPage()) : -1;
                if (idx < 0) idx = pageTabBar.getActivePageIndex();
                project.setDirty(true);
                undoManager.recordPageAction(actionName, idx, snapshotBefore, snapshotAfter);
                if (actionName.contains("Macro") || actionName.contains("Rename")) {
                    libraryTreePanel.rebuildTree();
                }
                refreshTitles();
                editorToolbar.updateSimState(simEngine.getState());
            }
            @Override public void onTriggerFind() { baseListener.onTriggerFind(); }
            @Override public void onResetToolToCursor() { baseListener.onResetToolToCursor(); }
            @Override public void onInspectMacroPage(String macroTypeName) { baseListener.onInspectMacroPage(macroTypeName); }
            @Override public boolean isPinOnScope(String pinRef) { return baseListener.isPinOnScope(pinRef); }
            @Override public void onTogglePinOnScope(String pinRef) { baseListener.onTogglePinOnScope(pinRef); }
            @Override public void onBlockRenamed(String oldName, String newName) { baseListener.onBlockRenamed(oldName, newName); }
        };
        FloatingPageWindow fpw = new FloatingPageWindow(
                this,
                project,
                page,
                simEngine,
                floatingListener,
                () -> floatingPageWindows.remove(holder[0])
        );
        fpw.setWindowActions(() -> performUndo(1), () -> performRedo(1), () -> actionSaveProject(false));
        holder[0] = fpw;
        floatingPageWindows.add(fpw);
        if (screenPt != null) {
            fpw.setLocation(screenPt.x - 40, screenPt.y - 12);
        } else {
            fpw.setLocation(getX() + 80, getY() + 80);
        }
        fpw.setVisible(true);

        // If user popped out the currently active tab and we have multiple pages,
        // switch main window to another page so both can be viewed at once!
        if (pageTabBar.getActivePageIndex() == pageIndex && project.getPages().size() > 1) {
            int altIndex = (pageIndex == 0) ? 1 : pageIndex - 1;
            pageTabBar.setActivePageIndex(altIndex);
        }
    }

    /** Set by the classroom simulator (test sources) so the simulated PCs' windows are told apart. */
    private static final String TITLE_SUFFIX = System.getProperty("maraflow.titleSuffix", "");

    @Override
    public void setTitle(String title) {
        super.setTitle(TITLE_SUFFIX.isEmpty() ? title : title + "   [" + TITLE_SUFFIX + "]");
    }

    private void refreshTitles() {
        if (!projectOpen) {
            setTitle("Maraflow V" + cz.maramat.update.UpdateClient.displayVersion(Project.VERSION) + " - PLC Programming Environment");
            return;
        }
        setTitle(project.formatWindowTitle());
        editorDock.setTitleText(project.formatEditorPanelTitle());
    }

    // =========================================================================
    // Top Menu Bar (File, Edit, View, Project, Communication, Options, Window, Help)
    // =========================================================================

    /** True when macOS shows the menus at the top of the screen, with Quit, Settings and About in the app menu. */
    private static boolean macAppMenu() {
        return Platform.MAC && Boolean.getBoolean("apple.laf.useScreenMenuBar");
    }

    private void installDesktopHandlers() {
        if (!java.awt.Desktop.isDesktopSupported()) return;
        java.awt.Desktop d = java.awt.Desktop.getDesktop();
        if (d.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
            d.setQuitHandler((e, response) -> {
                attemptExitApplication();
                response.cancelQuit();
            });
        }
        if (d.isSupported(java.awt.Desktop.Action.APP_PREFERENCES)) d.setPreferencesHandler(e -> actionOpenSettings());
        if (d.isSupported(java.awt.Desktop.Action.APP_ABOUT)) d.setAboutHandler(e -> showAbout());
    }

    private void showAbout() {
        JOptionPane.showMessageDialog(this,
                "Maraflow V" + cz.maramat.update.UpdateClient.displayVersion(Project.VERSION) + "\nFBD, Ladder and Structured Text PLC IDE\nTarget: STM32F407, FreeRTOS bytecode VM",
                "About Maraflow", JOptionPane.INFORMATION_MESSAGE);
    }

    /** Puts a menu item under the keymap: its shortcut shows on the item and follows the settings. */
    private void km(JMenuItem item, String id) {
        Keymap.get().bindMenu(getRootPane(), item, id);
    }

    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();
        bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0xB8, 0xB8, 0xB8)));

        // 1. File
        JMenu fileMenu = new JMenu("File");
        JMenuItem newItem = new JMenuItem("New Project...");
        km(newItem, "file.new");
        newItem.addActionListener(e -> actionNewProjectWizard(IecLanguage.FBD));
        fileMenu.add(newItem);

        JMenuItem openItem = new JMenuItem("Open Project...");
        km(openItem, "file.open");
        openItem.addActionListener(e -> actionOpenProject());
        fileMenu.add(openItem);

        recentProjectsMenu = new JMenu("Recent Projects");
        rebuildRecentProjectsMenu();
        fileMenu.add(recentProjectsMenu);

        fileMenu.addSeparator();

        JMenuItem saveItem = new JMenuItem("Save");
        km(saveItem, "file.save");
        saveItem.addActionListener(e -> actionSaveProject(false));
        fileMenu.add(saveItem);

        JMenuItem saveAsItem = new JMenuItem("Save As...");
        km(saveAsItem, "file.saveAs");
        saveAsItem.addActionListener(e -> actionSaveProject(true));
        fileMenu.add(saveAsItem);

        fileMenu.addSeparator();

        JMenuItem importPageItem = new JMenuItem("Import Page / Macro...");
        km(importPageItem, "file.import");
        importPageItem.addActionListener(e -> actionImportPageOrMacro());
        fileMenu.add(importPageItem);

        JMenuItem exportPdfItem = new JMenuItem("Export Project to PDF...");
        km(exportPdfItem, "file.exportPdf");
        exportPdfItem.addActionListener(e -> actionExportPdf());
        fileMenu.add(exportPdfItem);

        JMenuItem exportSvgItem = new JMenuItem("Export All Pages to SVG...");
        km(exportSvgItem, "file.exportSvg");
        exportSvgItem.addActionListener(e -> actionExportAllSvg());
        fileMenu.add(exportSvgItem);

        JMenuItem exportPngItem = new JMenuItem("Export All Pages to PNG...");
        km(exportPngItem, "file.exportPng");
        exportPngItem.addActionListener(e -> actionExportAllPng());
        fileMenu.add(exportPngItem);

        fileMenu.addSeparator();

        JMenuItem closeProjItem = new JMenuItem("Close Project");
        km(closeProjItem, "file.close");
        closeProjItem.addActionListener(e -> showHomeScreen());
        fileMenu.add(closeProjItem);

        JMenuItem exitItem = new JMenuItem("Exit");
        km(exitItem, "file.exit");
        exitItem.addActionListener(e -> attemptExitApplication());
        if (!macAppMenu()) fileMenu.add(exitItem);
        bar.add(fileMenu);

        // 2. Edit
        JMenu editMenu = new JMenu("Edit");
        JMenuItem undoItem = new JMenuItem("Undo");
        km(undoItem, "edit.undo");
        undoItem.addActionListener(e -> performUndo(1));
        editMenu.add(undoItem);

        JMenuItem redoItem = new JMenuItem("Redo");
        km(redoItem, "edit.redo");
        redoItem.addActionListener(e -> performRedo(1));
        editMenu.add(redoItem);

        editMenu.addSeparator();

        JMenuItem cutItem = new JMenuItem("Cut");
        km(cutItem, "edit.cut");
        cutItem.addActionListener(e -> {
            if (isActivePageSt()) stEditorPanel.cutEditorSelection();
            else if (isActivePageLadder()) ladderCanvas.cutSelection();
            else fbdCanvas.cutSelection();
        });
        editMenu.add(cutItem);

        JMenuItem copyItem = new JMenuItem("Copy");
        km(copyItem, "edit.copy");
        copyItem.addActionListener(e -> {
            if (isActivePageSt()) stEditorPanel.copyEditorSelection();
            else if (isActivePageLadder()) ladderCanvas.copySelection();
            else fbdCanvas.copySelection();
        });
        editMenu.add(copyItem);

        JMenuItem pasteItem = new JMenuItem("Paste");
        km(pasteItem, "edit.paste");
        pasteItem.addActionListener(e -> {
            if (isActivePageSt()) stEditorPanel.pasteEditorSelection();
            else if (isActivePageLadder()) ladderCanvas.pasteClipboard();
            else fbdCanvas.pasteClipboard();
        });
        editMenu.add(pasteItem);

        JMenuItem dupItem = new JMenuItem("Duplicate");
        km(dupItem, "edit.duplicate");
        dupItem.addActionListener(e -> {
            if (isActivePageLadder()) {
                ladderCanvas.duplicateSelectedRung();
            } else if (!isActivePageSt()) {
                fbdCanvas.duplicateSelection();
            }
        });
        editMenu.add(dupItem);

        JMenuItem delItem = new JMenuItem("Delete");
        km(delItem, "edit.delete");
        delItem.addActionListener(e -> {
            if (isActivePageSt()) {
                stEditorPanel.deleteEditorSelection();
            } else if (isActivePageLadder()) {
                ladderCanvas.deleteSelection();
            } else {
                fbdCanvas.deleteSelection();
            }
        });
        editMenu.add(delItem);

        editMenu.addSeparator();

        JMenuItem selAllItem = new JMenuItem("Select All");
        km(selAllItem, "edit.selectAll");
        selAllItem.addActionListener(e -> {
            if (isActivePageSt()) stEditorPanel.selectAllEditorText();
            else if (!isActivePageLadder()) fbdCanvas.selectAll();
        });
        editMenu.add(selAllItem);

        JMenuItem batchEditItem = new JMenuItem("Edit Blocks...");
        km(batchEditItem, "edit.editBlocks");
        batchEditItem.addActionListener(e -> {
            if (!isActivePageSt() && !isActivePageLadder()) fbdCanvas.openBatchEditor(cz.maramat.ui.dialogs.BatchEditDialog.TAB_BLOCKS);
        });
        editMenu.add(batchEditItem);

        JMenuItem findItem = new JMenuItem("Find Block / Text...");
        km(findItem, "edit.find");
        findItem.addActionListener(e -> actionFind());
        editMenu.add(findItem);

        JMenuItem findProjectItem = new JMenuItem("Find in Project...");
        km(findProjectItem, "edit.findInProject");
        findProjectItem.addActionListener(e -> openFindInProject(false));
        editMenu.add(findProjectItem);

        JMenuItem replaceProjectItem = new JMenuItem("Replace in Project...");
        km(replaceProjectItem, "edit.replaceInProject");
        replaceProjectItem.addActionListener(e -> openFindInProject(true));
        editMenu.add(replaceProjectItem);

        editMenu.addSeparator();

        JMenuItem copyHelpCodeItem = new JMenuItem("Copy Help Code");
        km(copyHelpCodeItem, "edit.copyHelpCode");
        copyHelpCodeItem.addActionListener(e -> actionCopyHelpCode());
        editMenu.add(copyHelpCodeItem);

        bar.add(editMenu);

        // 3. View
        JMenu viewMenu = new JMenu("View");
        JMenuItem zoomInItem = new JMenuItem("Zoom In");
        km(zoomInItem, "view.zoomIn");
        zoomInItem.addActionListener(e -> {
            if (isActivePageLadder()) ladderCanvas.zoomIn();
            else fbdCanvas.zoomIn();
        });
        viewMenu.add(zoomInItem);

        JMenuItem zoomOutItem = new JMenuItem("Zoom Out");
        km(zoomOutItem, "view.zoomOut");
        zoomOutItem.addActionListener(e -> {
            if (isActivePageLadder()) ladderCanvas.zoomOut();
            else fbdCanvas.zoomOut();
        });
        viewMenu.add(zoomOutItem);

        JMenuItem zoom100Item = new JMenuItem("Actual Size");
        km(zoom100Item, "view.zoom100");
        zoom100Item.addActionListener(e -> {
            if (isActivePageLadder()) ladderCanvas.zoom100();
            else fbdCanvas.zoom100();
        });
        viewMenu.add(zoom100Item);

        JMenuItem fitItem = new JMenuItem("Fit to Window");
        km(fitItem, "view.fit");
        fitItem.addActionListener(e -> {
            if (isActivePageLadder()) ladderCanvas.fitToScreen();
            else fbdCanvas.fitToScreen();
        });
        viewMenu.add(fitItem);

        viewMenu.addSeparator();

        JCheckBoxMenuItem gridToggle = new JCheckBoxMenuItem("Show Placement Grid", true);
        km(gridToggle, "view.grid");
        gridToggle.addActionListener(e -> {
            fbdCanvas.setShowGrid(gridToggle.isSelected());
            ladderCanvas.setShowGrid(gridToggle.isSelected());
        });
        viewMenu.add(gridToggle);

        JCheckBoxMenuItem execInfoToggle = new JCheckBoxMenuItem("Show Thread and Order", true);
        km(execInfoToggle, "view.execInfo");
        execInfoToggle.addActionListener(e -> {
            fbdCanvas.setShowExecutionInfo(execInfoToggle.isSelected());
            ladderCanvas.setShowExecutionInfo(execInfoToggle.isSelected());
        });
        viewMenu.add(execInfoToggle);
        bar.add(viewMenu);

        // 4. Project
        JMenu projectMenu = new JMenu("Project");
        JMenuItem compileItem = new JMenuItem("Compile Program");
        km(compileItem, "project.compile");
        compileItem.addActionListener(e -> actionCompile());
        projectMenu.add(compileItem);

        projectMenu.addSeparator();

        JMenuItem sortGraphItem = new JMenuItem("Sort Blocks Graphically");
        km(sortGraphItem, "project.sortGraphically");
        sortGraphItem.addActionListener(e -> actionSortGraphically());
        projectMenu.add(sortGraphItem);

        JMenuItem sortOrderItem = new JMenuItem("Sort Execution Order");
        km(sortOrderItem, "project.sortOrder");
        sortOrderItem.addActionListener(e -> actionSortExecutionOrder(AppSettings.get().getDefaultSortMode()));
        projectMenu.add(sortOrderItem);

        projectMenu.addSeparator();

        JMenuItem xrefItem = new JMenuItem("Cross Reference...");
        km(xrefItem, "project.xref");
        xrefItem.addActionListener(e -> openCrossReference(null));
        projectMenu.add(xrefItem);

        JMenuItem tagsItem = new JMenuItem("Tags...");
        km(tagsItem, "project.tags");
        tagsItem.addActionListener(e -> openTagManager());
        projectMenu.add(tagsItem);

        projectMenu.addSeparator();

        JMenuItem addFbdPageItem = new JMenuItem("Add FBD Page...");
        km(addFbdPageItem, "project.addFbd");
        addFbdPageItem.addActionListener(e -> pageTabBar.addNewPageWithLanguage(false, IecLanguage.FBD));
        projectMenu.add(addFbdPageItem);

        JMenuItem addLdPageItem = new JMenuItem("Add Ladder (LD) Page...");
        km(addLdPageItem, "project.addLd");
        addLdPageItem.addActionListener(e -> pageTabBar.addNewPageWithLanguage(false, IecLanguage.LD));
        projectMenu.add(addLdPageItem);

        JMenuItem addStPageItem = new JMenuItem("Add Structured Text (ST) Page...");
        km(addStPageItem, "project.addSt");
        addStPageItem.addActionListener(e -> pageTabBar.addNewPageWithLanguage(false, IecLanguage.ST));
        projectMenu.add(addStPageItem);

        JMenuItem addMacroItem = new JMenuItem("Add Macro...");
        km(addMacroItem, "project.addMacro");
        addMacroItem.addActionListener(e -> pageTabBar.addNewPage(true));
        projectMenu.add(addMacroItem);

        JMenuItem addEStopItem = new JMenuItem("Add E-Stop Page...");
        km(addEStopItem, "project.addEStop");
        addEStopItem.addActionListener(e -> pageTabBar.addDedicatedEStopPage());
        projectMenu.add(addEStopItem);
        bar.add(projectMenu);

        JMenu simMenu = new JMenu("Simulation");
        JMenuItem simStartItem = new JMenuItem("Start");
        km(simStartItem, "sim.start");
        simStartItem.addActionListener(e -> { if (projectOpen) toolbarListener.onSimPlay(); });
        simMenu.add(simStartItem);
        JMenuItem simPauseItem = new JMenuItem("Pause");
        km(simPauseItem, "sim.pause");
        simPauseItem.addActionListener(e -> { if (projectOpen) toolbarListener.onSimPause(); });
        simMenu.add(simPauseItem);
        JMenuItem simStopItem = new JMenuItem("Stop");
        km(simStopItem, "sim.stop");
        simStopItem.addActionListener(e -> { if (projectOpen) toolbarListener.onSimStop(); });
        simMenu.add(simStopItem);
        bar.add(simMenu);

        // 5. Communication
        JMenu commMenu = new JMenu("Communication");
        JMenuItem commSettingsItem = new JMenuItem("Communication Settings...");
        km(commSettingsItem, "comm.settings");
        commSettingsItem.addActionListener(e -> {
            CommunicationDialog dlg = new CommunicationDialog(this, project, CommunicationDialog.Mode.SETTINGS_ONLY);
            dlg.setVisible(true);
        });
        commMenu.add(commSettingsItem);

        JMenuItem plcCfgItem = new JMenuItem("Unit Config...");
        km(plcCfgItem, "comm.unitConfig");
        plcCfgItem.addActionListener(e -> actionOpenPlcConfig());
        commMenu.add(plcCfgItem);

        JMenuItem uploadItem = new JMenuItem("Upload to PLC...");
        km(uploadItem, "comm.upload");
        uploadItem.addActionListener(e -> actionUpload());
        commMenu.add(uploadItem);

        JMenuItem uploadWatchItem = new JMenuItem("Upload and Watch...");
        km(uploadWatchItem, "comm.uploadWatch");
        uploadWatchItem.addActionListener(e -> actionUploadAndWatch());
        commMenu.add(uploadWatchItem);

        JMenuItem watchItem = new JMenuItem("Watch PLC");
        km(watchItem, "comm.watch");
        watchItem.addActionListener(e -> actionToggleWatchMode());
        commMenu.add(watchItem);

        JMenuItem disconnectItem = new JMenuItem("Disconnect");
        km(disconnectItem, "comm.disconnect");
        disconnectItem.addActionListener(e -> {
            simEngine.stopSimulation(project);
            plcLogPanel.appendLog("Disconnected from PLC.");
        });
        commMenu.add(disconnectItem);

        commMenu.addSeparator();

        JMenuItem readPlcItem = new JMenuItem("Read Program from PLC...");
        readPlcItem.setEnabled(false);
        readPlcItem.setToolTipText("Program readback from PLC is not supported in this firmware version");
        commMenu.add(readPlcItem);

        JMenuItem syncRtcItem = new JMenuItem("Set PLC Clock");
        km(syncRtcItem, "comm.rtc");
        syncRtcItem.addActionListener(e -> actionSyncRtc());
        commMenu.add(syncRtcItem);

        commMenu.addSeparator();

        JMenuItem dfuItem = new JMenuItem("Firmware Update...");
        km(dfuItem, "comm.dfu");
        dfuItem.addActionListener(e -> {
            // Watch Mode holds the USB port that the flasher needs for the bootloader command
            if (simEngine.getState() == SimulationEngine.State.WATCH_MODE
                    && cz.maramat.ui.dialogs.DfuFirmwareUpdateDialog.configuredForUsb()) {
                stopPlcWatchLoop();
                simEngine.stopSimulation(project);
                stEditorPanel.resetVariableTable();
                editorToolbar.updateSimState(simEngine.getState());
                plcLogPanel.appendLog("Exited PLC Watch Mode for the firmware update.");
            }
            new cz.maramat.ui.dialogs.DfuFirmwareUpdateDialog(this, plcLogPanel::appendLog).setVisible(true);
        });
        commMenu.add(dfuItem);
        bar.add(commMenu);

        // 6. Options (Ctrl/Cmd + , opens settings)
        JMenu optionsMenu = new JMenu("Options");
        JMenuItem settingsItem = new JMenuItem("Settings...");
        km(settingsItem, "app.settings");
        settingsItem.addActionListener(e -> actionOpenSettings());
        optionsMenu.add(settingsItem);
        if (!macAppMenu()) bar.add(optionsMenu);

        // 7. Window (Library, Scope [Docked by default], PLC Log, Homescreen, Reset Layout)
        JMenu windowMenu = new JMenu("Window");
        windowLibraryItem = new JCheckBoxMenuItem("Library", true);
        km(windowLibraryItem, "window.library");
        windowLibraryItem.addActionListener(e -> {
            if (!windowLibraryItem.isSelected() && libraryDock.isFloating()) {
                libraryDock.closeSection();
            } else {
                updateLibraryDockLayout();
            }
        });
        windowMenu.add(windowLibraryItem);

        windowScopeItem = new JCheckBoxMenuItem("Scope", false);
        km(windowScopeItem, "window.scope");
        windowScopeItem.addActionListener(e -> {
            if (!windowScopeItem.isSelected() && scopeDock.isFloating()) {
                scopeDock.closeSection();
            } else {
                updateBottomDockLayout();
            }
        });
        windowMenu.add(windowScopeItem);

        windowPlcLogItem = new JCheckBoxMenuItem("PLC Log", false);
        km(windowPlcLogItem, "window.log");
        windowPlcLogItem.addActionListener(e -> {
            if (!windowPlcLogItem.isSelected() && plcLogDock.isFloating()) {
                plcLogDock.closeSection();
            } else {
                updateBottomDockLayout();
            }
        });
        windowMenu.add(windowPlcLogItem);

        windowProblemsItem = new JCheckBoxMenuItem("Problems", false);
        km(windowProblemsItem, "window.problems");
        windowProblemsItem.addActionListener(e -> {
            if (!windowProblemsItem.isSelected() && problemsDock.isFloating()) {
                problemsDock.closeSection();
            } else {
                updateBottomDockLayout();
            }
        });
        windowMenu.add(windowProblemsItem);

        windowMenu.addSeparator();

        JMenuItem showHomeItem = new JMenuItem("Homescreen");
        km(showHomeItem, "window.home");
        showHomeItem.addActionListener(e -> showHomeScreen());
        windowMenu.add(showHomeItem);

        JMenuItem resetLayoutItem = new JMenuItem("Reset Window Layout");
        km(resetLayoutItem, "window.resetLayout");
        resetLayoutItem.addActionListener(e -> {
            if (libraryDock.isFloating()) libraryDock.redockToMainWindow();
            if (scopeDock.isFloating()) scopeDock.redockToMainWindow();
            if (plcLogDock.isFloating()) plcLogDock.redockToMainWindow();
            if (problemsDock.isFloating()) problemsDock.redockToMainWindow();
            windowLibraryItem.setSelected(true);
            windowScopeItem.setSelected(false);
            windowPlcLogItem.setSelected(false);
            windowProblemsItem.setSelected(false);
            updateLibraryDockLayout();
            updateBottomDockLayout();
        });
        windowMenu.add(resetLayoutItem);
        bar.add(windowMenu);

        // 8. Help
        JMenu helpMenu = new JMenu("Help");
        JMenuItem contentsItem = new JMenuItem("Help Contents");
        km(contentsItem, "help.contents");
        contentsItem.addActionListener(e -> HelpWindow.open(
                this,
                HelpContext.resolvePageId(fbdCanvas, libraryTreePanel, stEditorPanel, ladderCanvas)
        ));
        HelpWindow.setOpenStSnippetHandler(code -> javax.swing.SwingUtilities.invokeLater(() -> {
            if (project == null || !projectOpen) {
                JOptionPane.showMessageDialog(this, "Open or create a project first.", "Maraflow", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int beforeCount = project.getPages().size();
            pageTabBar.addNewPageWithLanguage(false, IecLanguage.ST);
            if (project.getPages().size() <= beforeCount) {
                return;
            }
            int idx = Math.clamp(pageTabBar.getActivePageIndex(), 0, project.getPages().size() - 1);
            Page active = project.getPages().get(idx);
            if (active != null && active.getLanguage() == IecLanguage.ST) {
                active.setStCode(code);
                project.setDirty(true);
                stEditorPanel.setPage(project, active);
                refreshTitles();
                this.toFront();
            }
        }));
        helpMenu.add(contentsItem);
        helpMenu.addSeparator();
        JMenuItem updateItem = new JMenuItem("Check for Updates...");
        updateItem.addActionListener(e -> softwareUpdate.checkNow());
        helpMenu.add(updateItem);
        javax.swing.JCheckBoxMenuItem autoUpdateItem = new javax.swing.JCheckBoxMenuItem("Check for Updates Automatically");
        autoUpdateItem.setToolTipText("Looks for new MaraFlow and PLC firmware versions at start-up and when connecting to a PLC");
        autoUpdateItem.setSelected(softwareUpdate.client() != null && softwareUpdate.client().isAutoCheck());
        autoUpdateItem.setEnabled(softwareUpdate.client() != null);
        autoUpdateItem.addActionListener(e -> softwareUpdate.client().setAutoCheck(autoUpdateItem.isSelected()));
        helpMenu.add(autoUpdateItem);
        helpMenu.addSeparator();
        JMenuItem aboutItem = new JMenuItem("About Maraflow");
        aboutItem.addActionListener(e -> showAbout());
        if (!macAppMenu()) helpMenu.add(aboutItem);
        bar.add(helpMenu);

        return bar;
    }


    private void updateLibraryDockLayout() {
        boolean showDocked = windowLibraryItem.isSelected() && !libraryDock.isFloating();
        if (showDocked) {
            horizontalSplit.setLeftComponent(libraryDock);
            horizontalSplit.setDividerSize(4);
            horizontalSplit.setDividerLocation(AppSettings.get().scale(215));
        } else {
            horizontalSplit.setLeftComponent(null);
            horizontalSplit.setDividerSize(0);
        }
        horizontalSplit.revalidate();
        horizontalSplit.repaint();
    }

    private void updateBottomDockLayout() {
        List<java.awt.Component> docked = new ArrayList<>();
        if (windowScopeItem != null && windowScopeItem.isSelected() && !scopeDock.isFloating()) docked.add(scopeDock);
        if (windowProblemsItem != null && windowProblemsItem.isSelected() && !problemsDock.isFloating()) docked.add(problemsDock);
        if (windowPlcLogItem != null && windowPlcLogItem.isSelected() && !plcLogDock.isFloating()) docked.add(plcLogDock);

        java.awt.Component bottom;
        if (docked.isEmpty()) {
            bottom = null;
        } else if (docked.size() == 1) {
            bottom = docked.getFirst();
        } else {
            java.awt.Component right;
            if (docked.size() == 3) {
                if (bottomInnerSplit == null) {
                    bottomInnerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
                    bottomInnerSplit.setBorder(null);
                    bottomInnerSplit.setResizeWeight(0.6);
                    bottomInnerSplit.setDividerSize(4);
                }
                bottomInnerSplit.setLeftComponent(docked.get(1));
                bottomInnerSplit.setRightComponent(docked.get(2));
                bottomInnerSplit.setDividerLocation((int) (getWidth() * 0.25));
                right = bottomInnerSplit;
            } else {
                right = docked.get(1);
            }
            bottomHorizontalSplit.setLeftComponent(docked.getFirst());
            bottomHorizontalSplit.setRightComponent(right);
            bottomHorizontalSplit.setDividerSize(4);
            bottomHorizontalSplit.setDividerLocation((int) (getWidth() * (docked.size() == 3 ? 0.4 : 0.55)));
            bottom = bottomHorizontalSplit;
        }
        verticalSplit.setBottomComponent(bottom);
        if (bottom == null) {
            verticalSplit.setDividerSize(0);
        } else {
            verticalSplit.setDividerSize(4);
            verticalSplit.setDividerLocation(Math.max(300, getHeight() - AppSettings.get().scale(250)));
        }
        verticalSplit.revalidate();
        verticalSplit.repaint();
    }

    private void showProblemsDock() {
        if (windowProblemsItem == null) return;
        if (problemsDock.isFloating()) {
            problemsDock.toFrontIfFloating();
            return;
        }
        if (!windowProblemsItem.isSelected()) {
            windowProblemsItem.setSelected(true);
            updateBottomDockLayout();
        }
    }

    /** Runs the project check and pushes the result to the Problems panel and the canvases. */
    private void runProjectCheck() {
        if (!projectOpen || project == null) {
            problemsPanel.setProblems(List.of());
            return;
        }
        List<cz.maramat.compiler.Problem> found;
        try {
            found = cz.maramat.compiler.ProjectChecker.check(project);
        } catch (RuntimeException ex) {
            // The model is mid-edit; the next tick sees it settled.
            return;
        }
        problemsPanel.setProblems(found);
        fbdCanvas.setProblems(found);
    }

    private void navigateToProblem(cz.maramat.compiler.Problem.Location loc) {
        if (loc == null || !projectOpen) return;
        int pageIdx = -1;
        for (int i = 0; i < project.getPages().size(); i++) {
            if (project.getPages().get(i).getName().equals(loc.page())) {
                pageIdx = i;
                break;
            }
        }
        if (pageIdx < 0) {
            switch (loc.page()) {
                case "Tags" -> openTagManager();
                case "Scope" -> showScopeDock();
                case "Modbus Map" -> actionOpenPlcConfig();
                default -> {
                }
            }
            return;
        }
        if (pageTabBar.getActivePageIndex() != pageIdx) pageTabBar.setActivePageIndex(pageIdx);
        Page page = project.getPages().get(pageIdx);
        switch (page.getLanguage()) {
            case ST -> {
                if (loc.line() > 0) stEditorPanel.goToLine(loc.line());
            }
            case LD -> {
                for (int r = 0; r < page.getRungs().size(); r++) {
                    LadderRung rung = page.getRungs().get(r);
                    if (rungContains(rung, loc.itemId()) || (loc.itemId() != null && loc.itemId().equals(rung.getId()))) {
                        ladderCanvas.revealItem(r, loc.itemId());
                        ladderCanvas.requestFocusInWindow();
                        return;
                    }
                }
            }
            default -> {
                BlockInstance b = loc.itemId() == null ? null : page.findBlockById(loc.itemId());
                if (b != null) {
                    fbdCanvas.selectAndCenterBlock(b);
                } else if (loc.itemId() != null) {
                    page.getGraphics().stream().filter(g -> loc.itemId().equals(g.getId())).findFirst()
                            .ifPresent(fbdCanvas::selectAndCenterGraphic);
                }
                fbdCanvas.requestFocusInWindow();
            }
        }
    }

    private void openFindInProject(boolean replace) {
        if (!projectOpen) return;
        if (findReplaceDialog == null) findReplaceDialog = new cz.maramat.ui.dialogs.FindReplaceDialog(this, projectHost);
        String seed = null;
        if (isActivePageSt()) seed = stEditorPanel.getSelectedText();
        findReplaceDialog.open(seed, replace);
    }

    private void openCrossReference(cz.maramat.model.xref.CrossReference.Symbol select) {
        if (!projectOpen) return;
        if (crossReferenceDialog == null) crossReferenceDialog = new cz.maramat.ui.dialogs.CrossReferenceDialog(this, projectHost);
        crossReferenceDialog.open(select);
    }

    private void openTagManager() {
        if (!projectOpen) return;
        if (tagManagerDialog == null) tagManagerDialog = new cz.maramat.ui.dialogs.TagManagerDialog(this, projectHost);
        tagManagerDialog.open();
    }

    /**
     * Runs a change that may touch any page and the project-level state as one undo step,
     * then refreshes the editors and the open project tools.
     */
    private java.util.Set<Integer> applyProjectEdit(String actionName, java.util.function.Supplier<java.util.Set<Integer>> change) {
        simEngine.stopSimulation(project);
        List<Page> before = new ArrayList<>();
        for (Page pg : project.getPages()) before.add(pg.copy());
        Runnable restoreBefore = cz.maramat.model.xref.ProjectText.snapshotProjectLevel(project);
        java.util.Set<Integer> changed = change.get();
        if (changed.isEmpty()) return changed;
        List<cz.maramat.undo.UndoManager50.PageChange> pageChanges = new ArrayList<>();
        int active = pageTabBar.getActivePageIndex();
        for (int idx : changed) {
            if (idx >= 0 && idx < before.size()) {
                cz.maramat.undo.UndoManager50.PageChange pc =
                        new cz.maramat.undo.UndoManager50.PageChange(idx, before.get(idx), project.getPages().get(idx));
                if (idx == active) pageChanges.addFirst(pc);
                else pageChanges.add(pc);
            }
        }
        Runnable restoreAfter = cz.maramat.model.xref.ProjectText.snapshotProjectLevel(project);
        boolean projectLevel = changed.contains(-1);
        undoManager.recordProjectAction(actionName, pageChanges,
                projectLevel ? () -> { restoreBefore.run(); refreshProjectTools(); } : this::refreshProjectTools,
                projectLevel ? () -> { restoreAfter.run(); refreshProjectTools(); } : this::refreshProjectTools);
        project.setDirty(true);
        syncActivePageToCanvases(active);
        syncFloatingWindowsToProject();
        refreshTitles();
        if (scopePanel != null) scopePanel.repaint();
        problemsTimer.restart();
        javax.swing.SwingUtilities.invokeLater(this::refreshProjectTools);
        return changed;
    }

    private void refreshProjectTools() {
        if (crossReferenceDialog != null && crossReferenceDialog.isVisible()) crossReferenceDialog.reload();
        if (tagManagerDialog != null && tagManagerDialog.isVisible()) tagManagerDialog.reload();
        if (findReplaceDialog != null && findReplaceDialog.isVisible()) findReplaceDialog.search();
    }

    private static boolean rungContains(LadderRung r, String id) {
        if (id == null) return false;
        for (LadderElement el : r.allElements()) {
            if (id.equals(el.getId())) return true;
            if (el.getBlockInstance() != null && id.equals(el.getBlockInstance().getId())) return true;
        }
        return false;
    }

    // =========================================================================
    // Toolbar & Canvas Callbacks
    // =========================================================================

    private EditorToolbar.ToolbarListener createToolbarListener() {
        return new EditorToolbar.ToolbarListener() {
            @Override
            public void onToolChanged(ToolMode mode, GraphicElement.Kind shapeKind, int customNgonSides) {
                fbdCanvas.setToolMode(mode, shapeKind, customNgonSides);
            }

            @Override
            public void onUndoSteps(int count) {
                performUndo(count);
            }

            @Override
            public void onRedoSteps(int count) {
                performRedo(count);
            }

            @Override
            public void onSimPlay() {
                simEngine.startSimulation(project);
                plcLogPanel.appendLog("Local simulation started.");
                editorToolbar.updateSimState(simEngine.getState());
            }

            @Override
            public void onSimPause() {
                simEngine.pauseSimulation();
                plcLogPanel.appendLog("Local simulation paused.");
                editorToolbar.updateSimState(simEngine.getState());
            }

            @Override
            public void onSimStop() {
                simEngine.stopSimulation(project);
                stEditorPanel.resetVariableTable();
                plcLogPanel.appendLog("Simulation / Watch stopped.");
                editorToolbar.updateSimState(simEngine.getState());
            }

            @Override
            public void onSimSpeedChanged(double multiplier) {
                simEngine.setSpeedMultiplier(multiplier);
                plcLogPanel.appendLog("Simulation speed multiplier set to " + multiplier + "x.");
            }

            @Override
            public void onSortGraphically() {
                actionSortGraphically();
            }

            @Override
            public void onSortExecutionOrder(OrderSortMode sortMode) {
                actionSortExecutionOrder(sortMode);
            }

            @Override
            public void onCompile() {
                actionCompile();
            }

            @Override
            public void onUpload() {
                actionUpload();
            }

            @Override
            public void onWatchToggle() {
                actionToggleWatchMode();
            }

            @Override
            public void onPlcConfig() {
                actionOpenPlcConfig();
            }

            @Override
            public void onDefaultThreadChanged(int threadId) {
                project.setDefaultThreadId(threadId);
            }

            @Override
            public void onLadderAddRung() {
                ladderCanvas.addNewRungBelowSelected();
            }

            @Override
            public void onLadderInsertContact(LadderElement.Kind contactKind) {
                ladderCanvas.insertContactOnSelectedRung(contactKind);
            }

            @Override
            public void onLadderInsertCoil(LadderElement.Kind coilKind) {
                ladderCanvas.insertCoilOnSelectedRung(coilKind);
            }

            @Override
            public void onLadderAddParallelBranch() {
                ladderCanvas.addParallelBranchOnSelectedRung();
            }

            @Override
            public void onLadderInsertBox(cz.maramat.model.LadderBoxes.Type type) {
                ladderCanvas.insertBox(type);
            }

            @Override
            public void onEStopToggled(boolean mushroomPressed) {
                simEngine.setManualEStopButtonPressed(mushroomPressed);
                if (mushroomPressed) {
                    plcLogPanel.appendLog("SAFETY TRIP: Emergency Stop (E-Stop) mushroom button activated! Mode: "
                            + project.getEStopConfig().getMode().getDisplayName());
                } else {
                    plcLogPanel.appendLog("Emergency Stop mushroom button released.");
                }
            }

            @Override
            public void onEStopManualReset() {
                simEngine.manualResetEStop();
                plcLogPanel.appendLog("Safety E-Stop latch manually reset.");
            }

            @Override
            public void onFireInterruptPulse() {
                onFireInterruptPulse(null);
            }

            @Override
            public void onFireInterruptPulse(String specificSource) {
                simEngine.fireSimulatedInterruptPulse(specificSource);
                if (specificSource != null) {
                    plcLogPanel.appendLog("Fired simulated hardware Interrupt pulse for '" + specificSource + "'.");
                } else {
                    plcLogPanel.appendLog("Fired simulated hardware Interrupt pulse to all Main.Execution.Interrupt blocks.");
                }
            }

            @Override
            public List<String> getListeningInterruptSources() {
                return SimulationEngine.getListeningInterruptSources(project);
            }

            @Override
            public boolean isSafetyPlcEnabled() {
                return project != null && project.getEStopConfig().isEnabled();
            }

            @Override
            public void onToggleSafetyPlc(boolean enabled) {
                if (project != null) {
                    project.getEStopConfig().setEnabled(enabled);
                    project.setDirty(true);
                    editorToolbar.updateEStopButtonVisual(simEngine.isEStopActive());
                    plcLogPanel.appendLog("Safety PLC mode is now " + (enabled ? "ENABLED" : "DISABLED") + ".");
                }
            }
        };
    }

    private FbdCanvas.CanvasEditListener createCanvasEditListener() {
        return new FbdCanvas.CanvasEditListener() {
            @Override
            public void onBeforePageEdit(String actionName, Page snapshotBefore) {}

            @Override
            public void onAfterPageEdit(String actionName, Page snapshotBefore, Page snapshotAfter) {
                project.setDirty(true);
                undoManager.recordPageAction(actionName, pageTabBar.getActivePageIndex(), snapshotBefore, snapshotAfter);
                if (actionName.contains("Macro") || actionName.contains("Rename")) {
                    libraryTreePanel.rebuildTree();
                }
                refreshTitles();
                editorToolbar.updateSimState(simEngine.getState());
            }

            @Override
            public void onTriggerFind() {
                actionFind();
            }

            @Override
            public void onResetToolToCursor() {
                editorToolbar.selectCursorTool();
            }

            @Override
            public void onInspectMacroPage(String macroTypeName) {
                for (int i = 0; i < project.getPages().size(); i++) {
                    Page p = project.getPages().get(i);
                    if (p.isMacro() && p.getName().substring(1).trim().equalsIgnoreCase(macroTypeName)) {
                        pageTabBar.setActivePageIndex(i);
                        return;
                    }
                }
            }

            @Override
            public boolean isPinOnScope(String pinRef) {
                return scopePanel.isPinSelected(pinRef);
            }

            @Override
            public void onTogglePinOnScope(String pinRef) {
                scopePanel.togglePinSelection(pinRef);
                project.setDirty(true);
                refreshTitles();
                if (scopePanel.isPinSelected(pinRef)) showScopeDock();
            }

            @Override
            public void onBlockRenamed(String oldName, String newName) {
                scopePanel.renameBlockRefs(oldName, newName);
            }
        };
    }

    private void showScopeDock() {
        if (windowScopeItem == null || windowScopeItem.isSelected()) return;
        windowScopeItem.setSelected(true);
        updateBottomDockLayout();
    }

    private void syncFloatingWindowsToProject() {
        for (FloatingPageWindow fpw : new ArrayList<>(floatingPageWindows)) {
            Page oldPage = fpw.getPage();
            Page match = null;
            for (Page p : project.getPages()) {
                if (p == oldPage || p.getName().equals(oldPage.getName())) {
                    match = p;
                    break;
                }
            }
            if (match != null) {
                fpw.syncPage(project, match);
            } else {
                fpw.closeWindow();
            }
        }
    }

    private void performUndo(int count) {
        if (isActivePageSt() && stEditorPanel.canUndo()) {
            for (int i = 0; i < count && stEditorPanel.canUndo(); i++) {
                stEditorPanel.undo();
            }
            return;
        }
        if (!undoManager.canUndo()) return;
        simEngine.stopSimulation(project);
        HistoryEntry last = undoManager.undoSteps(count, project.getPages());
        if (last != null) {
            project.setDirty(true);
            BlockCatalog.syncMacrosFromProject(project);
            libraryTreePanel.rebuildTree();
            int idx = last.pageIndex() >= 0 ? last.pageIndex() : pageTabBar.getActivePageIndex();
            pageTabBar.setActivePageIndex(idx);
            syncActivePageToCanvases(idx);
            syncFloatingWindowsToProject();
            refreshProjectTools();
            refreshTitles();
        }
    }

    private void performRedo(int count) {
        if (isActivePageSt() && stEditorPanel.canRedo()) {
            for (int i = 0; i < count && stEditorPanel.canRedo(); i++) {
                stEditorPanel.redo();
            }
            return;
        }
        if (!undoManager.canRedo()) return;
        simEngine.stopSimulation(project);
        HistoryEntry last = undoManager.redoSteps(count, project.getPages());
        if (last != null) {
            project.setDirty(true);
            BlockCatalog.syncMacrosFromProject(project);
            libraryTreePanel.rebuildTree();
            int idx = last.pageIndex() >= 0 ? last.pageIndex() : pageTabBar.getActivePageIndex();
            pageTabBar.setActivePageIndex(idx);
            syncActivePageToCanvases(idx);
            syncFloatingWindowsToProject();
            refreshProjectTools();
            refreshTitles();
        }
    }

    // =========================================================================
    // Project, Wizard, Sorting, Compilation, Upload, Watch, & Settings Actions
    // =========================================================================

    private void actionNewProjectWizard(IecLanguage preselectedLanguage) {
        if (!confirmDiscardUnsavedChanges("New Project")) return;
        NewProjectWizardDialog wiz = new NewProjectWizardDialog(this, preselectedLanguage);
        wiz.setVisible(true);
        Project created = wiz.getCreatedProject();
        if (created != null) {
            if (created.getProjectFile() != null) {
                addRecentFile(created.getProjectFile());
            }
            loadProjectIntoWorkspace(created);
            plcLogPanel.appendLog("Created new project '" + created.getProjectName()
                    + "' (" + created.getPrimaryLanguage().getShortCode() + ", " + created.getTargetPlatform() + ").");
        }
    }

    private void actionOpenProject() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Maraflow Project (*.mfl)", "mfl"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            openProjectFromFile(fc.getSelectedFile());
        }
    }

    /** Opens the most recent project at startup when the settings ask for it. */
    public void reopenLastProjectIfWanted() {
        if (!AppSettings.get().isReopenLastProject() || recentFiles.isEmpty()) return;
        File last = recentFiles.getFirst();
        if (last.isFile()) openProjectFromFile(last);
    }

    private void openProjectFromFile(File file) {
        if (!confirmDiscardUnsavedChanges("Open Project")) return;
        try {
            Project loaded = MflProjectSerializer.loadProject(file);
            addRecentFile(file);
            loadProjectIntoWorkspace(loaded);
            plcLogPanel.appendLog("Loaded project: " + file.getAbsolutePath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to open project:\n" + ex.getMessage(), "Open Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void attemptExitApplication() {
        if (confirmExitApplication()) exitApplication();
    }

    /** Looks for a newer MaraFlow and fetches the manifest the firmware check on connect uses. */
    public void startUpdateChecks() {
        softwareUpdate.checkOnStartup();
    }

    /** Asks to save unsaved changes; false when the user cancelled. */
    private boolean confirmExitApplication() {
        if (projectOpen && project != null && project.isDirty()) {
            Object[] options = {"Save", "Exit", "Cancel"};
            int choice = JOptionPane.showOptionDialog(
                    this,
                    "You have unsaved changes in '" + project.getProjectName() + "'.\nAre you sure you want to exit?",
                    "Unsaved Changes",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                    null,
                    options,
                    options[0]
            );
            if (choice == 0) {
                return actionSaveProject(false);
            }
            return choice == 1;
        }
        return true;
    }

    private void exitApplication() {
        if (simBridgeServer != null) {
            simBridgeServer.stop();
        }
        if (simEngine != null && project != null) {
            simEngine.stopSimulation(project);
        }
        dispose();
        System.exit(0);
    }

    private boolean actionSaveProject(boolean saveAs) {
        if (!projectOpen) return false;
        File target = project.getProjectFile();
        if (saveAs || target == null) {
            JFileChooser fc = new JFileChooser();
            fc.setFileFilter(new FileNameExtensionFilter("Maraflow Project (*.mfl)", "mfl"));
            fc.setSelectedFile(new File(project.getProjectName() + ".mfl"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                return false;
            }
            target = fc.getSelectedFile();
            if (!target.getName().toLowerCase().endsWith(".mfl")) {
                target = new File(target.getParentFile(), target.getName() + ".mfl");
            }
            if (target.exists()) {
                int ans = JOptionPane.showConfirmDialog(this,
                        "File '" + target.getName() + "' already exists.\nOverwrite it?",
                        "Confirm Overwrite",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE);
                if (ans != JOptionPane.YES_OPTION) {
                    return false;
                }
            }
        }
        try {
            if (AppSettings.get().isBackupOnSave() && target.isFile()) {
                java.nio.file.Files.copy(target.toPath(), new File(target.getPath() + ".bak").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            MflProjectSerializer.saveProject(project, target);
            addRecentFile(target);
            refreshTitles();
            pageTabBar.rebuildTabs();
            plcLogPanel.appendLog("Saved project to " + target.getAbsolutePath());
            return true;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to save project:\n" + ex.getMessage(), "Save Error", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void actionImportPageOrMacro() {
        if (!projectOpen) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Select .mfl Project to Import Page/Macro From");
        fc.setFileFilter(new FileNameExtensionFilter("Maraflow Project (*.mfl)", "mfl"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;

        try {
            Project externalProj = MflProjectSerializer.loadProject(fc.getSelectedFile());
            if (project.isProtectedProject() && !externalProj.isProtectedProject()) {
                project.getAuditTrail().add(cz.maramat.classroom.Classroom.current()
                        .auditEntry("import blocked: " + fc.getSelectedFile().getName()));
                project.setDirty(true);
                JOptionPane.showMessageDialog(this,
                        "Pages can only be imported into a protected project from another protected project.",
                        "Import Page / Macro", JOptionPane.WARNING_MESSAGE);
                return;
            }
            String[] pageNames = externalProj.getPages().stream().map(Page::getName).toArray(String[]::new);
            if (pageNames.length == 0) return;

            String chosen = (String) JOptionPane.showInputDialog(
                    this,
                    "Select Page or Macro to import:",
                    "Import Page / Macro",
                    JOptionPane.PLAIN_MESSAGE,
                    null,
                    pageNames,
                    pageNames[0]
            );
            if (chosen != null) {
                for (Page p : externalProj.getPages()) {
                    if (p.getName().equals(chosen)) {
                        Page imported = p.duplicateCopy();
                        project.getPages().add(imported);
                        project.setDirty(true);
                        BlockCatalog.syncMacrosFromProject(project);
                        libraryTreePanel.rebuildTree();
                        pageTabBar.setActivePageIndex(project.getPages().size() - 1);
                        refreshTitles();
                        plcLogPanel.appendLog("Imported page/macro '" + chosen + "' from " + fc.getSelectedFile().getName());
                        break;
                    }
                }
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Import failed:\n" + ex.getMessage(), "Import Error", JOptionPane.ERROR_MESSAGE);
        } finally {
            BlockCatalog.syncMacrosFromProject(project);
        }
    }

    private void actionExportPdf() {
        if (!projectOpen || project == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Export Project to PDF");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PDF Documents (*.pdf)", "pdf"));
        fc.setSelectedFile(new File(project.getProjectName() + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File out = fc.getSelectedFile();
            if (!out.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
                out = new File(out.getParentFile(), out.getName() + ".pdf");
            }
            try {
                cz.maramat.io.ProjectExporter.exportProjectToPdf(project, fbdCanvas, ladderCanvas, out);
                plcLogPanel.appendLog("Exported project PDF to " + out.getAbsolutePath());
                JOptionPane.showMessageDialog(this, "Exported PDF:\n" + out.getAbsolutePath(), "Export Complete", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "PDF export failed:\n" + ex.getMessage(), "Export Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void actionExportAllSvg() {
        if (!projectOpen || project == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Select Folder for SVG Export");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File dir = fc.getSelectedFile();
            try {
                java.util.List<File> files = cz.maramat.io.ProjectExporter.exportAllPagesToSvg(project, fbdCanvas, ladderCanvas, dir);
                plcLogPanel.appendLog("Exported " + files.size() + " SVG sheet(s) to " + dir.getAbsolutePath());
                JOptionPane.showMessageDialog(this, "Exported " + files.size() + " SVG sheet(s) to:\n" + dir.getAbsolutePath(),
                        "Export Complete", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "SVG export failed:\n" + ex.getMessage(), "Export Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void actionExportAllPng() {
        if (!projectOpen || project == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Select Folder for PNG Export");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File dir = fc.getSelectedFile();
            try {
                java.util.List<File> files = cz.maramat.io.ProjectExporter.exportAllPagesToPng(project, fbdCanvas, ladderCanvas, dir);
                plcLogPanel.appendLog("Exported " + files.size() + " PNG sheet(s) to " + dir.getAbsolutePath());
                JOptionPane.showMessageDialog(this, "Exported " + files.size() + " PNG sheet(s) to:\n" + dir.getAbsolutePath(),
                        "Export Complete", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "PNG export failed:\n" + ex.getMessage(), "Export Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private Page getActivePage() {
        if (project == null || project.getPages().isEmpty()) return null;
        int idx = Math.clamp(pageTabBar.getActivePageIndex(), 0, project.getPages().size() - 1);
        return project.getPages().get(idx);
    }

    private void actionFind() {
        if (!projectOpen) return;
        Page page = getActivePage();
        if (page == null) return;

        if (page.getLanguage() == IecLanguage.ST) {
            stEditorPanel.openFindBar(false);
            return;
        }

        if (page.getLanguage() == IecLanguage.LD) {
            actionFindInLadder(page);
            return;
        }

        actionFindInFbd(page);
    }

    private void actionFindInFbd(Page page) {
        if (page.getBlocks().isEmpty()) {
            JOptionPane.showMessageDialog(this, "The active page has no blocks to search.", "Find Block", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String q = JOptionPane.showInputDialog(this, "Find Block in '" + page.getName() + "':\n(Matches name, type, pin name, or register)", "");
        if (q == null || q.isBlank()) return;
        String query = q.trim().toLowerCase();

        List<BlockInstance> matches = new ArrayList<>();
        for (BlockInstance b : page.getBlocks()) {
            boolean matched = b.getName().toLowerCase().contains(query)
                    || b.getTypeName().toLowerCase().contains(query)
                    || b.getDefinitionId().toLowerCase().contains(query)
                    || b.getCustomProperties().values().stream().anyMatch(v -> v.toLowerCase().contains(query))
                    || b.getInputs().stream().anyMatch(p -> p.getShortName().toLowerCase().contains(query) || p.getFullName().toLowerCase().contains(query))
                    || b.getOutputs().stream().anyMatch(p -> p.getShortName().toLowerCase().contains(query) || p.getFullName().toLowerCase().contains(query));
            if (matched) {
                matches.add(b);
            }
        }

        if (matches.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No blocks matching '" + q.trim() + "' found on active page.", "Find Block", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        BlockInstance first = matches.getFirst();
        fbdCanvas.selectAndCenterBlock(first);
        if (matches.size() == 1) {
            plcLogPanel.appendLog("Found and focused block: " + first.getName() + " (" + first.getTypeName() + ")");
        } else {
            plcLogPanel.appendLog("Found " + matches.size() + " blocks matching '" + q.trim() + "'. Focused: " + first.getName());
            showFindResultsDialog(matches);
        }
    }

    private void showFindResultsDialog(List<BlockInstance> matches) {
        String[] options = matches.stream()
                .map(b -> b.getName() + "  [" + b.getTypeName() + "] (T:" + b.getThreadId() + ", O:" + b.getOrder() + ")")
                .toArray(String[]::new);
        JComboBox<String> combo = new JComboBox<>(options);
        combo.addActionListener(e -> {
            int sel = combo.getSelectedIndex();
            if (sel >= 0 && sel < matches.size()) {
                fbdCanvas.selectAndCenterBlock(matches.get(sel));
            }
        });
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("Multiple matching blocks found. Select one to focus:"), BorderLayout.NORTH);
        p.add(combo, BorderLayout.CENTER);
        JOptionPane.showMessageDialog(this, p, "Find Matches (" + matches.size() + ")", JOptionPane.PLAIN_MESSAGE);
    }

    private void actionFindInLadder(Page page) {
        if (page.getRungs().isEmpty()) {
            JOptionPane.showMessageDialog(this, "The active Ladder page has no rungs.", "Find in Ladder", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String q = JOptionPane.showInputDialog(this, "Find in Ladder '" + page.getName() + "':\n(Matches operand, coil, contact, comment, or block)", "");
        if (q == null || q.isBlank()) return;
        String query = q.trim().toLowerCase();

        List<Integer> matchingRungIndices = new ArrayList<>();
        for (int i = 0; i < page.getRungs().size(); i++) {
            LadderRung r = page.getRungs().get(i);
            boolean match = r.getComment().toLowerCase().contains(query)
                    || ("network " + (i + 1)).contains(query)
                    || r.allElements().stream().anyMatch(el -> elMatches(el, query));
            if (match) {
                matchingRungIndices.add(i);
            }
        }

        if (matchingRungIndices.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No ladder elements matching '" + q.trim() + "' found.", "Find in Ladder", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int firstRung = matchingRungIndices.getFirst();
        ladderCanvas.selectAndCenterRung(firstRung);
        plcLogPanel.appendLog("Found match in Network " + (firstRung + 1) + " for '" + q.trim() + "' (" + matchingRungIndices.size() + " matches total).");
    }

    private boolean elMatches(LadderElement el, String query) {
        if (el == null) return false;
        if (el.getOperand() != null && el.getOperand().toLowerCase().contains(query)) return true;
        if (el.getSourceOperand() != null && el.getSourceOperand().toLowerCase().contains(query)) return true;
        if (el.getBlockInstance() != null) {
            BlockInstance b = el.getBlockInstance();
            return b.getName().toLowerCase().contains(query)
                    || b.getTypeName().toLowerCase().contains(query)
                    || b.getInputs().stream().anyMatch(p -> p.getConstantValue() != null && p.getConstantValue().toLowerCase().contains(query));
        }
        return false;
    }

    private void actionSortGraphically() {
        if (!projectOpen || isActivePageLadder()) return;
        Page page = fbdCanvas.getActivePage();
        if (page == null || page.getBlocks().isEmpty()) return;
        simEngine.stopSimulation(project);
        Page before = page.copy();
        BlockSorter.sortBlocksGraphically(page);
        project.setDirty(true);
        undoManager.recordPageAction("Sort Blocks Graphically", pageTabBar.getActivePageIndex(), before, page);
        fbdCanvas.updateCanvasPreferredSize();
        fbdCanvas.repaint();
        refreshTitles();
    }

    private void actionSortExecutionOrder(OrderSortMode mode) {
        if (!projectOpen) return;
        if (isActivePageLadder()) {
            ladderCanvas.repaint();
            return;
        }
        Page page = fbdCanvas.getActivePage();
        if (page == null || page.getBlocks().isEmpty()) return;
        simEngine.stopSimulation(project);
        Page before = page.copy();
        BlockSorter.sortExecutionOrder(page, mode);
        project.setDirty(true);
        undoManager.recordPageAction("Sort Execution Order (" + mode.getLabel() + ")", pageTabBar.getActivePageIndex(), before, page);
        fbdCanvas.repaint();
        refreshTitles();
    }

    private void actionCompile() {
        if (!projectOpen) return;
        CompilationReport report = BytecodeCompiler.compile(project);
        List<cz.maramat.compiler.Problem> found = cz.maramat.compiler.ProjectChecker.check(project);
        problemsPanel.setProblems(found);
        fbdCanvas.setProblems(found);
        int at = Math.min(2, report.logLines().size());
        for (cz.maramat.compiler.Problem p : found) {
            if (p.severity() == cz.maramat.compiler.Problem.Severity.INFO) continue;
            String where = p.first() == null ? "" : " [" + p.first().label() + "]";
            report.logLines().add(at++, p.severity() + where + ": " + p.message());
        }
        if (found.stream().anyMatch(p -> p.severity() != cz.maramat.compiler.Problem.Severity.INFO)) showProblemsDock();
        for (String line : report.logLines()) {
            plcLogPanel.appendLog(line);
        }
        CompilationResultsDialog dlg = new CompilationResultsDialog(this, report);
        dlg.setVisible(true);

        if (dlg.getNextAction() == CompilationResultsDialog.NextAction.UPLOAD) {
            actionUpload();
        } else if (dlg.getNextAction() == CompilationResultsDialog.NextAction.UPLOAD_AND_WATCH) {
            actionUploadAndWatch();
        }
    }

    private void actionSyncRtc() {
        MaraProtClient liveClient = activeWatchClient;
        if (liveClient != null) {
            Thread.ofVirtual().name("MaraProt-RtcSync").start(() -> {
                try {
                    long epochSec = java.time.Instant.now().getEpochSecond();
                    liveClient.setRtcUnixSec(epochSec);
                    javax.swing.SwingUtilities.invokeLater(() -> {
                        plcLogPanel.appendLog("Synchronized STM32F407 hardware RTC with host time (" + epochSec + ").");
                        JOptionPane.showMessageDialog(this, "PLC RTC synchronized to host system clock.", "RTC Sync", JOptionPane.INFORMATION_MESSAGE);
                    });
                } catch (Exception ex) {
                    javax.swing.SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, "Failed to sync PLC RTC:\n" + ex.getMessage(), "RTC Sync Error", JOptionPane.ERROR_MESSAGE)
                    );
                }
            });
            return;
        }
        CommunicationDialog dlg = CommunicationDialog.runConfigured(this, project, CommunicationDialog.Mode.SYNC_RTC);
        if (dlg.isConnectionSucceeded()) {
            plcLogPanel.appendLog("Synchronized STM32F407 hardware RTC with host time.");
            JOptionPane.showMessageDialog(this, "PLC RTC synchronized to host system clock.", "RTC Sync", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void exitWatchModeIfActive() {
        if (simEngine.getState() == SimulationEngine.State.WATCH_MODE) {
            stopPlcWatchLoop();
            simEngine.stopSimulation(project);
            stEditorPanel.resetVariableTable();
            editorToolbar.updateSimState(simEngine.getState());
        }
    }

    private void actionUpload() {
        if (!projectOpen) return;
        exitWatchModeIfActive();
        CommunicationDialog commDlg = CommunicationDialog.runConfigured(this, project, CommunicationDialog.Mode.UPLOAD);
        if (commDlg.isConnectionSucceeded()) {
            plcLogPanel.appendLog("Bytecode uploaded to PLC (" + project.getTargetPlatform() + ").");
        }
    }

    private volatile MaraProtClient activeWatchClient;
    private volatile Thread activeWatchThread;

    private void actionUploadAndWatch() {
        if (!projectOpen) return;
        exitWatchModeIfActive();
        CommunicationDialog commDlg = CommunicationDialog.runConfigured(this, project, CommunicationDialog.Mode.UPLOAD_AND_WATCH);
        if (commDlg.isConnectionSucceeded()) {
            plcLogPanel.appendLog("Bytecode uploaded. Transitioning into PLC Watch Mode (MaraProt delta polling).");
            simEngine.enterWatchMode(project);
            editorToolbar.updateSimState(simEngine.getState());
            startPlcWatchLoop(commDlg.getConnectedClient(), commDlg.getCompiledProgram());
        }
    }

    private void actionToggleWatchMode() {
        if (!projectOpen) return;
        if (simEngine.getState() == SimulationEngine.State.WATCH_MODE) {
            stopPlcWatchLoop();
            simEngine.stopSimulation(project);
            stEditorPanel.resetVariableTable();
            plcLogPanel.appendLog("Exited PLC Watch Mode.");
            editorToolbar.updateSimState(simEngine.getState());
            return;
        }
        CommunicationDialog commDlg = CommunicationDialog.runConfigured(this, project, CommunicationDialog.Mode.WATCH);
        if (commDlg.isConnectionSucceeded()) {
            plcLogPanel.appendLog("Connected to PLC. Editor transitioned into Watch Mode (editing any block exits Watch Mode).");
            simEngine.enterWatchMode(project);
            editorToolbar.updateSimState(simEngine.getState());
            startPlcWatchLoop(commDlg.getConnectedClient(), commDlg.getCompiledProgram());
        }
    }

    private void stopPlcWatchLoop() {
        stopPlcWatchLoop(null);
    }

    private void stopPlcWatchLoop(MaraProtClient onlyIfClient) {
        if (onlyIfClient != null && activeWatchClient != onlyIfClient) {
            return;
        }
        simEngine.setWatchWriteForwarder(null);
        simEngine.setExternalWatchActive(false);
        Thread t = activeWatchThread;
        activeWatchThread = null;
        if (t != null) t.interrupt();
        MaraProtClient c = activeWatchClient;
        activeWatchClient = null;
        if (c != null) {
            try { c.close(); } catch (Exception ignored) {}
        }
    }

    private void startPlcWatchLoop(MaraProtClient client, MflwEmitter.EmittedProgram program) {
        stopPlcWatchLoop();
        if (client == null || program == null) return;
        activeWatchClient = client;
        simEngine.setExternalWatchActive(true);
        java.util.concurrent.ExecutorService writeExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread wt = new Thread(r, "MaraProt-Write");
            wt.setDaemon(true);
            return wt;
        });
        simEngine.setWatchWriteForwarder((operand, val) -> {
            if (activeWatchClient != client) return;
            Integer slotId = program.operandToSlot().get(operand);
            if (slotId == null) {
                for (var e : program.operandToSlot().entrySet()) {
                    if (e.getKey().equalsIgnoreCase(operand)) {
                        slotId = e.getValue();
                        break;
                    }
                }
            }
            if (slotId != null) {
                int targetSlot = slotId;
                writeExec.execute(() -> {
                    if (activeWatchClient != client) return;
                    try {
                        int applied = client.writeSlot(targetSlot, val);
                        if (applied == 0) {
                            javax.swing.SwingUtilities.invokeLater(() ->
                                    plcLogPanel.appendLog("Watch write ignored by PLC for " + operand));
                        }
                    } catch (Exception ex) {
                        javax.swing.SwingUtilities.invokeLater(() ->
                                plcLogPanel.appendLog("Watch write failed for " + operand + ": " + ex.getMessage()));
                    }
                });
            }
        });
        activeWatchThread = Thread.ofVirtual().name("MaraProt-Watch").start(() -> {
            try {
                int[] slotIds = program.slotToOperand().keySet().stream().mapToInt(Integer::intValue).toArray();
                if (slotIds.length > 256) {
                    int totalSlots = slotIds.length;
                    javax.swing.SwingUtilities.invokeLater(() ->
                            plcLogPanel.appendLog("Warning: program has " + totalSlots + " watchable slots; PLC watches the first 256."));
                }
                client.watchSubscribe(slotIds);
                int epoch = 0; // 0 forces a full initial snapshot from the PLC
                while (simEngine.getState() == SimulationEngine.State.WATCH_MODE
                        && activeWatchClient == client
                        && !Thread.currentThread().isInterrupted()) {
                    MaraProtClient.WatchUpdate upd = client.watchPoll(epoch);
                    if (simEngine.getState() != SimulationEngine.State.WATCH_MODE
                            || activeWatchClient != client
                            || Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    epoch = upd.newEpoch();
                    if (!upd.changedSlots().isEmpty()) {
                        for (var entry : upd.changedSlots().entrySet()) {
                            String operand = program.slotToOperand().get(entry.getKey());
                            if (operand != null) {
                                double val = decodeSlotValue(entry.getKey(), entry.getValue());
                                simEngine.setOperandValueFromPlc(project, operand, val);
                            }
                        }
                    }
                    Thread.sleep(50);
                }
            } catch (InterruptedException ignored) {
            } catch (Exception ex) {
                javax.swing.SwingUtilities.invokeLater(() -> {
                    if (activeWatchClient != client) return;
                    plcLogPanel.appendLog("Watch Mode disconnected: " + ex.getMessage());
                    simEngine.stopSimulation(project);
                    stEditorPanel.resetVariableTable();
                    editorToolbar.updateSimState(simEngine.getState());
                });
            } finally {
                writeExec.shutdownNow();
                stopPlcWatchLoop(client);
            }
        });
    }

    private static double decodeSlotValue(int slotId, byte[] raw) {
        int type = (slotId >>> NativeMaraVm.SLOT_TYPE_SHIFT) & 0x3;
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        return switch (type) {
            case NativeMaraVm.TYPE_BOOL -> (raw[0] != 0) ? 1.0 : 0.0;
            case NativeMaraVm.TYPE_INT -> bb.getInt(0);
            case NativeMaraVm.TYPE_LONG -> (double) bb.getLong(0);
            case NativeMaraVm.TYPE_FLOAT -> bb.getFloat(0);
            default -> 0.0;
        };
    }

    private void actionOpenPlcConfig() {
        Project targetProj = (projectOpen && project != null) ? project : new Project();
        CommunicationDialog connDlg = CommunicationDialog.runConfigured(this, targetProj, CommunicationDialog.Mode.UNIT_CONFIG);
        if (!connDlg.isConnectionSucceeded()) {
            return;
        }
        PlcConfigDialog dlg = new PlcConfigDialog(this, targetProj, projectOpen ? (page -> {
            pageTabBar.rebuildTabs();
            int idx = project.getPages().indexOf(page);
            if (idx >= 0) {
                pageTabBar.setActivePageIndex(idx);
            }
        }) : null, connDlg.getConnectedClient());
        dlg.setVisible(true);
        if (projectOpen) {
            pageTabBar.rebuildTabs();
            refreshTitles();
        }
    }

    private void actionOpenSettings() {
        SettingsDialog dlg = new SettingsDialog(this, () -> {
            fbdCanvas.setShowGrid(AppSettings.get().isShowGridByDefault());
            fbdCanvas.setShowExecutionInfo(AppSettings.get().isShowExecInfoByDefault());
            ladderCanvas.setShowGrid(AppSettings.get().isShowGridByDefault());
            ladderCanvas.setShowExecutionInfo(AppSettings.get().isShowExecInfoByDefault());
            editorToolbar.setDefaultThreadSelection(project.getDefaultThreadId());
            updateLibraryDockLayout();
            updateBottomDockLayout();
            fbdCanvas.repaint();
            ladderCanvas.repaint();
        });
        dlg.setVisible(true);
    }

    private void addRecentFile(File f) {
        recentFiles.remove(f);
        recentFiles.addFirst(f);
        while (recentFiles.size() > AppSettings.get().getRecentProjectsLimit()) {
            recentFiles.removeLast();
        }
        AppSettings.get().setRecentProjectPaths(recentFiles.stream().map(File::getAbsolutePath).toList());
        homeScreenPanel.setRecentFiles(recentFiles);
        rebuildRecentProjectsMenu();
    }

    private void rebuildRecentProjectsMenu() {
        if (recentProjectsMenu == null) return;
        recentProjectsMenu.removeAll();
        if (recentFiles.isEmpty()) {
            JMenuItem none = new JMenuItem("No Recent Projects");
            none.setEnabled(false);
            recentProjectsMenu.add(none);
            return;
        }
        for (File f : recentFiles) {
            JMenuItem item = new JMenuItem(f.getAbsolutePath());
            item.addActionListener(e -> openProjectFromFile(f));
            recentProjectsMenu.add(item);
        }
    }
}
