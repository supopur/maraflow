package cz.maramat.settings;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import cz.maramat.model.HeaderColor;
import cz.maramat.sim.BlockSorter.OrderSortMode;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

public final class AppSettings {
    private static final AppSettings INSTANCE = new AppSettings();

    public enum Theme {
        LIGHT("Light"),
        DARK("Dark");

        private final String displayName;

        Theme(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    // Appearance / Visual
    private Theme theme = Theme.LIGHT;
    private int uiScalePercent = 100; // Snaps every 25: 100, 125, 150, 175, 200, 225, 250
    private HeaderColor defaultHeaderColor = HeaderColor.CL_DEFAULT;
    private boolean antialiasText = true;
    private boolean showGridByDefault = true;
    private boolean showExecInfoByDefault = true;

    // Editor & Wiring
    private boolean autoBundleBus = false;
    private int defaultZoomPercent = 100;
    private OrderSortMode defaultSortMode = OrderSortMode.LEFT_TO_RIGHT;

    // Simulation & Scope
    private int defaultThreadId = 2;
    private int scopeHistorySamples = 200_000;

    // Communication Defaults & Remembered Inputs
    private String defaultCommMethod = "USB (CDC)";
    private String rtcDefaultAction = "Ask";
    private String defaultBaudRate = "115200";
    private String defaultSerialPort = "/dev/ttyACM0";
    private boolean commConfigured = false;
    private String restSimMode = "Real client";
    private int lastUsbStationId = 1;
    private String lastRs485Port = "/dev/ttyUSB0";
    private String lastRs485Baud = "115200";
    private String lastRs485Parity = "None (8N1)";
    private int lastRs485StationId = 1;
    private String lastTcpIp = "192.168.1.50";
    private int lastTcpPort = 5020;
    private int lastTcpUnitId = 1;
    private final SecretsStore secrets = new SecretsStore("MaraFlow");

    // ST Editor & IntelliSense
    private boolean stIntelliSenseEnabled = true;
    private boolean stAutoPopup = true;
    private int stPopupDelayMs = 150;
    private boolean stRealtimeDiagnostics = true;
    private boolean stGutterMarkers = true;
    private boolean stSquigglyUnderlines = true;

    // Help
    private String helpLanguage = "auto"; // "auto", "en", "cs"

    // Navigation: mouse wheel, trackpad and panning
    private boolean wheelZooms = false;
    private boolean pinchZoom = true;
    private boolean zoomToPointer = true;
    private int zoomSpeedPercent = 100;
    private int scrollSpeedPercent = 100;
    private boolean spaceDragPan = true;
    private boolean middleDragPan = true;

    // General and files
    private boolean macScreenMenuBar = true;
    private boolean reopenLastProject = false;
    private int recentProjectsLimit = 10;
    private boolean backupOnSave = false;
    private int undoLimit = 50;

    // Ladder editor
    private boolean ldEditOperandOnInsert = true;
    private int ldSuggestionLimit = 40;

    // ST editor text
    private int stFontSize = 13;
    private int stIndentWidth = 4;

    // Recent Projects
    private final List<String> recentProjectPaths = new ArrayList<>();

    private final List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    private static final int MAX_RECENT = 30;

    private AppSettings() {
        this(true);
    }

    private AppSettings(boolean load) {
        if (load) load();
    }

    public static AppSettings get() {
        return INSTANCE;
    }

    /** A fresh instance holding every default value, for showing and restoring defaults. */
    public static AppSettings defaults() {
        return new AppSettings(false);
    }

    public float getScaleFactor() {
        return uiScalePercent / 100.0f;
    }

    public int scale(int basePx) {
        return Math.max(1, Math.round(basePx * getScaleFactor()));
    }

    public void applyLookAndFeel() {
        boolean dark = isDarkMode();
        if (dark) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }

        // Utilitarian Win95 / Win7 crossover CAD / PLC engineering look-and-feel
        UIManager.put("Component.arrowType", "triangle");
        UIManager.put("Button.arc", 0);
        UIManager.put("Component.arc", 0);
        UIManager.put("CheckBox.arc", 0);
        UIManager.put("ProgressBar.arc", 0);
        UIManager.put("TextComponent.arc", 0);
        UIManager.put("ScrollBar.width", scale(14));
        UIManager.put("ScrollBar.showButtons", true);
        UIManager.put("TabbedPane.tabHeight", scale(22));
        UIManager.put("TabbedPane.showTabSeparators", true);
        UIManager.put("TabbedPane.tabInsets", new Insets(2, 8, 2, 8));
        UIManager.put("Tree.paintLines", true);
        UIManager.put("Tree.lineTypeDashed", true);
        UIManager.put("Tree.hash", new Color(0x90, 0x90, 0x90));
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", true);

        if (dark) {
            applyDarkContrastOverrides();
        } else {
            clearDarkContrastOverrides();
            UIManager.put("TabbedPane.selectedBackground", Color.WHITE);
        }
        applyScaledFontsAndMetrics();
    }

    private static final String[] DARK_FG_KEYS = {
            "foreground", "text", "Label.foreground", "Button.foreground", "ToggleButton.foreground",
            "CheckBox.foreground", "RadioButton.foreground", "ComboBox.foreground",
            "TextField.foreground", "TextArea.foreground", "FormattedTextField.foreground",
            "PasswordField.foreground", "Spinner.foreground", "List.foreground",
            "Table.foreground", "TableHeader.foreground", "Tree.foreground", "Tree.textForeground",
            "MenuBar.foreground", "Menu.foreground", "MenuItem.foreground",
            "CheckBoxMenuItem.foreground", "RadioButtonMenuItem.foreground", "PopupMenu.foreground",
            "TabbedPane.foreground", "TabbedPane.selectedForeground", "TitledBorder.titleColor",
            "ToolTip.foreground"
    };

    private static final String[] DARK_DISABLED_FG_KEYS = {
            "Component.disabledForeground", "Label.disabledForeground",
            "Button.disabledText", "MenuItem.disabledForeground"
    };

    private static final String[] DARK_PANEL_BG_KEYS = {
            "Panel.background", "OptionPane.background", "ScrollPane.background",
            "SplitPane.background", "MenuBar.background", "ToolBar.background"
    };

    private static final String[] DARK_FIELD_BG_KEYS = {
            "Table.background", "Tree.background", "List.background",
            "TextField.background", "TextArea.background", "FormattedTextField.background",
            "PasswordField.background", "Spinner.background"
    };

    private static void applyDarkContrastOverrides() {
        Color whiteFg = new Color(0xF5, 0xF7, 0xFA);
        Color disabledFg = new Color(0xA6, 0xAE, 0xBA);
        Color panelBg = new Color(0x23, 0x26, 0x2B);
        Color fieldBg = new Color(0x1B, 0x1D, 0x21);

        for (String k : DARK_FG_KEYS) UIManager.put(k, whiteFg);
        for (String k : DARK_DISABLED_FG_KEYS) UIManager.put(k, disabledFg);
        for (String k : DARK_PANEL_BG_KEYS) UIManager.put(k, panelBg);
        for (String k : DARK_FIELD_BG_KEYS) UIManager.put(k, fieldBg);

        UIManager.put("TableHeader.background", new Color(0x2B, 0x2F, 0x36));
        UIManager.put("TabbedPane.selectedBackground", new Color(0x30, 0x35, 0x3E));
        UIManager.put("Separator.foreground", new Color(0x45, 0x4B, 0x54));
        UIManager.put("Component.borderColor", new Color(0x45, 0x4B, 0x54));
    }

    private static void clearDarkContrastOverrides() {
        for (String k : DARK_FG_KEYS) UIManager.put(k, null);
        for (String k : DARK_DISABLED_FG_KEYS) UIManager.put(k, null);
        for (String k : DARK_PANEL_BG_KEYS) UIManager.put(k, null);
        for (String k : DARK_FIELD_BG_KEYS) UIManager.put(k, null);
        UIManager.put("TableHeader.background", null);
        UIManager.put("Separator.foreground", null);
        UIManager.put("Component.borderColor", null);
    }

    private void applyScaledFontsAndMetrics() {
        float scale = getScaleFactor();
        int fontSize = Math.max(10, Math.round(11 * scale));
        Font scaledUiFont = cz.maramat.ui.AppFonts.ui(Font.PLAIN, fontSize);
        Font scaledBoldFont = cz.maramat.ui.AppFonts.ui(Font.BOLD, fontSize);

        UIManager.put("defaultFont", scaledUiFont);
        String[] fontKeys = {
                "Label.font", "Button.font", "ToggleButton.font", "ComboBox.font",
                "TextField.font", "PasswordField.font", "TextArea.font", "CheckBox.font",
                "Menu.font", "MenuItem.font", "CheckBoxMenuItem.font", "PopupMenu.font",
                "Tree.font", "Table.font", "TableHeader.font", "TabbedPane.font",
                "TitledBorder.font", "ToolTip.font", "List.font", "Spinner.font"
        };
        for (String key : fontKeys) {
            UIManager.put(key, key.equals("TitledBorder.font") ? scaledBoldFont : scaledUiFont);
        }

        UIManager.put("ScrollBar.width", scale(14));
        UIManager.put("TabbedPane.tabHeight", scale(22));
        UIManager.put("Tree.rowHeight", scale(19));
        UIManager.put("Table.rowHeight", scale(22));
    }

    public void applySettingsToUi() {
        applyLookAndFeel();

        FlatLaf.updateUI();
        for (Window w : Window.getWindows()) {
            SwingUtilities.updateComponentTreeUI(w);
            w.revalidate();
            w.repaint();
        }
        for (Runnable r : listeners) {
            r.run();
        }
    }

    public void addChangeListener(Runnable r) {
        if (r != null && !listeners.contains(r)) {
            listeners.add(r);
        }
    }

    public void removeChangeListener(Runnable r) {
        listeners.remove(r);
    }

    public Theme getTheme() {
        return theme;
    }

    public void setTheme(Theme theme) {
        this.theme = (theme != null) ? theme : Theme.LIGHT;
    }

    public boolean isDarkMode() {
        return theme == Theme.DARK;
    }

    public int getUiScalePercent() {
        return uiScalePercent;
    }

    public void setUiScalePercent(int pct) {
        int snapped = Math.round(pct / 25.0f) * 25;
        this.uiScalePercent = Math.clamp(snapped, 75, 250);
    }

    public HeaderColor getDefaultHeaderColor() {
        return defaultHeaderColor;
    }

    public void setDefaultHeaderColor(HeaderColor defaultHeaderColor) {
        this.defaultHeaderColor = defaultHeaderColor;
    }

    public boolean isAntialiasText() {
        return antialiasText;
    }

    public void setAntialiasText(boolean antialiasText) {
        this.antialiasText = antialiasText;
    }

    public boolean isShowGridByDefault() {
        return showGridByDefault;
    }

    public void setShowGridByDefault(boolean showGridByDefault) {
        this.showGridByDefault = showGridByDefault;
    }

    public boolean isShowExecInfoByDefault() {
        return showExecInfoByDefault;
    }

    public void setShowExecInfoByDefault(boolean showExecInfoByDefault) {
        this.showExecInfoByDefault = showExecInfoByDefault;
    }

    public boolean isAutoBundleBus() {
        return autoBundleBus;
    }

    public void setAutoBundleBus(boolean autoBundleBus) {
        this.autoBundleBus = autoBundleBus;
    }

    public int getDefaultZoomPercent() {
        return defaultZoomPercent;
    }

    public void setDefaultZoomPercent(int defaultZoomPercent) {
        this.defaultZoomPercent = defaultZoomPercent;
    }

    public OrderSortMode getDefaultSortMode() {
        return defaultSortMode;
    }

    public void setDefaultSortMode(OrderSortMode defaultSortMode) {
        this.defaultSortMode = defaultSortMode;
    }

    public int getDefaultThreadId() {
        return defaultThreadId;
    }

    public void setDefaultThreadId(int defaultThreadId) {
        this.defaultThreadId = Math.clamp(defaultThreadId, 1, 5);
    }

    /** Samples kept per scope channel (shared timebase ring buffer). */
    public int getScopeHistorySamples() {
        return scopeHistorySamples;
    }

    public void setScopeHistorySamples(int scopeHistorySamples) {
        this.scopeHistorySamples = Math.clamp(scopeHistorySamples, 1_000, 2_000_000);
    }

    public String getDefaultCommMethod() {
        return defaultCommMethod;
    }

    public void setDefaultCommMethod(String defaultCommMethod) {
        this.defaultCommMethod = defaultCommMethod;
    }

    public String getRtcDefaultAction() {
        return rtcDefaultAction;
    }

    public void setRtcDefaultAction(String rtcDefaultAction) {
        if ("Always sync".equals(rtcDefaultAction) || "Never sync".equals(rtcDefaultAction)) {
            this.rtcDefaultAction = rtcDefaultAction;
        } else {
            this.rtcDefaultAction = "Ask";
        }
    }

    public String getDefaultBaudRate() {
        return defaultBaudRate;
    }

    public void setDefaultBaudRate(String defaultBaudRate) {
        this.defaultBaudRate = defaultBaudRate;
    }

    public String getDefaultSerialPort() {
        return defaultSerialPort;
    }

    public void setDefaultSerialPort(String defaultSerialPort) {
        this.defaultSerialPort = defaultSerialPort;
    }

    public String getRestSimMode() {
        return restSimMode;
    }

    public void setRestSimMode(String restSimMode) {
        this.restSimMode = "Simulate".equalsIgnoreCase(restSimMode) ? "Simulate" : "Real client";
    }

    public boolean isCommConfigured() {
        return commConfigured;
    }

    public void setCommConfigured(boolean commConfigured) {
        this.commConfigured = commConfigured;
    }

    public boolean isStIntelliSenseEnabled() {
        return stIntelliSenseEnabled;
    }

    public void setStIntelliSenseEnabled(boolean stIntelliSenseEnabled) {
        this.stIntelliSenseEnabled = stIntelliSenseEnabled;
    }

    public boolean isStAutoPopup() {
        return stAutoPopup;
    }

    public void setStAutoPopup(boolean stAutoPopup) {
        this.stAutoPopup = stAutoPopup;
    }

    public int getStPopupDelayMs() {
        return stPopupDelayMs;
    }

    public void setStPopupDelayMs(int stPopupDelayMs) {
        this.stPopupDelayMs = Math.clamp(stPopupDelayMs, 50, 1000);
    }

    public boolean isStRealtimeDiagnostics() {
        return stRealtimeDiagnostics;
    }

    public void setStRealtimeDiagnostics(boolean stRealtimeDiagnostics) {
        this.stRealtimeDiagnostics = stRealtimeDiagnostics;
    }

    public boolean isStGutterMarkers() {
        return stGutterMarkers;
    }

    public void setStGutterMarkers(boolean stGutterMarkers) {
        this.stGutterMarkers = stGutterMarkers;
    }

    public boolean isStSquigglyUnderlines() {
        return stSquigglyUnderlines;
    }

    public void setStSquigglyUnderlines(boolean stSquigglyUnderlines) {
        this.stSquigglyUnderlines = stSquigglyUnderlines;
    }

    public String getHelpLanguage() {
        return helpLanguage;
    }

    public void setHelpLanguage(String helpLanguage) {
        if ("en".equals(helpLanguage) || "cs".equals(helpLanguage)) {
            this.helpLanguage = helpLanguage;
        } else {
            this.helpLanguage = "auto";
        }
    }

    public String resolveHelpLocale() {
        if ("en".equals(helpLanguage) || "cs".equals(helpLanguage)) {
            return helpLanguage;
        }
        String lang = java.util.Locale.getDefault().getLanguage();
        return "cs".equalsIgnoreCase(lang) ? "cs" : "en";
    }

    public boolean isWheelZooms() { return wheelZooms; }
    public void setWheelZooms(boolean v) { wheelZooms = v; }

    public boolean isPinchZoom() { return pinchZoom; }
    public void setPinchZoom(boolean v) { pinchZoom = v; }

    public boolean isZoomToPointer() { return zoomToPointer; }
    public void setZoomToPointer(boolean v) { zoomToPointer = v; }

    public int getZoomSpeedPercent() { return zoomSpeedPercent; }
    public void setZoomSpeedPercent(int v) { zoomSpeedPercent = Math.clamp(v, 25, 300); }

    public int getScrollSpeedPercent() { return scrollSpeedPercent; }
    public void setScrollSpeedPercent(int v) { scrollSpeedPercent = Math.clamp(v, 25, 400); }

    public boolean isSpaceDragPan() { return spaceDragPan; }
    public void setSpaceDragPan(boolean v) { spaceDragPan = v; }

    public boolean isMiddleDragPan() { return middleDragPan; }
    public void setMiddleDragPan(boolean v) { middleDragPan = v; }

    public boolean isMacScreenMenuBar() { return macScreenMenuBar; }
    public void setMacScreenMenuBar(boolean v) { macScreenMenuBar = v; }

    public boolean isReopenLastProject() { return reopenLastProject; }
    public void setReopenLastProject(boolean v) { reopenLastProject = v; }

    public int getRecentProjectsLimit() { return recentProjectsLimit; }
    public void setRecentProjectsLimit(int v) {
        recentProjectsLimit = Math.clamp(v, 1, MAX_RECENT);
        while (recentProjectPaths.size() > recentProjectsLimit) recentProjectPaths.removeLast();
    }

    public boolean isBackupOnSave() { return backupOnSave; }
    public void setBackupOnSave(boolean v) { backupOnSave = v; }

    public int getUndoLimit() { return undoLimit; }
    public void setUndoLimit(int v) { undoLimit = Math.clamp(v, 10, 500); }

    public boolean isLdEditOperandOnInsert() { return ldEditOperandOnInsert; }
    public void setLdEditOperandOnInsert(boolean v) { ldEditOperandOnInsert = v; }

    public int getLdSuggestionLimit() { return ldSuggestionLimit; }
    public void setLdSuggestionLimit(int v) { ldSuggestionLimit = Math.clamp(v, 5, 200); }

    public int getStFontSize() { return stFontSize; }
    public void setStFontSize(int v) { stFontSize = Math.clamp(v, 9, 28); }

    public int getStIndentWidth() { return stIndentWidth; }
    public void setStIndentWidth(int v) { stIndentWidth = Math.clamp(v, 2, 8); }

    /** Every setting back to its default; recent projects are kept. */
    public void resetToDefaults() {
        AppSettings d = new AppSettings(false);
        theme = d.theme; uiScalePercent = d.uiScalePercent; defaultHeaderColor = d.defaultHeaderColor;
        antialiasText = d.antialiasText; showGridByDefault = d.showGridByDefault; showExecInfoByDefault = d.showExecInfoByDefault;
        autoBundleBus = d.autoBundleBus; defaultZoomPercent = d.defaultZoomPercent; defaultSortMode = d.defaultSortMode;
        defaultThreadId = d.defaultThreadId; scopeHistorySamples = d.scopeHistorySamples;
        defaultCommMethod = d.defaultCommMethod; rtcDefaultAction = d.rtcDefaultAction; defaultBaudRate = d.defaultBaudRate;
        defaultSerialPort = d.defaultSerialPort; restSimMode = d.restSimMode;
        stIntelliSenseEnabled = d.stIntelliSenseEnabled; stAutoPopup = d.stAutoPopup; stPopupDelayMs = d.stPopupDelayMs;
        stRealtimeDiagnostics = d.stRealtimeDiagnostics; stGutterMarkers = d.stGutterMarkers; stSquigglyUnderlines = d.stSquigglyUnderlines;
        helpLanguage = d.helpLanguage;
        wheelZooms = d.wheelZooms; pinchZoom = d.pinchZoom; zoomToPointer = d.zoomToPointer; zoomSpeedPercent = d.zoomSpeedPercent;
        scrollSpeedPercent = d.scrollSpeedPercent; spaceDragPan = d.spaceDragPan; middleDragPan = d.middleDragPan;
        macScreenMenuBar = d.macScreenMenuBar; reopenLastProject = d.reopenLastProject; recentProjectsLimit = d.recentProjectsLimit;
        backupOnSave = d.backupOnSave; undoLimit = d.undoLimit;
        ldEditOperandOnInsert = d.ldEditOperandOnInsert; ldSuggestionLimit = d.ldSuggestionLimit;
        stFontSize = d.stFontSize; stIndentWidth = d.stIndentWidth;
    }

    public int getLastUsbStationId() { return lastUsbStationId; }
    public void setLastUsbStationId(int id) { this.lastUsbStationId = Math.clamp(id, 0, 254); }

    public String getLastRs485Port() { return lastRs485Port; }
    public void setLastRs485Port(String p) { if (p != null && !p.isBlank()) this.lastRs485Port = p.trim(); }

    public String getLastRs485Baud() { return lastRs485Baud; }
    public void setLastRs485Baud(String b) { if (b != null && !b.isBlank()) this.lastRs485Baud = b.trim(); }

    public String getLastRs485Parity() { return lastRs485Parity; }
    public void setLastRs485Parity(String p) { if (p != null && !p.isBlank()) this.lastRs485Parity = p.trim(); }

    public int getLastRs485StationId() { return lastRs485StationId; }
    public void setLastRs485StationId(int id) { this.lastRs485StationId = Math.clamp(id, 1, 247); }

    public String getLastTcpIp() { return lastTcpIp; }
    public void setLastTcpIp(String ip) { if (ip != null && !ip.isBlank()) this.lastTcpIp = ip.trim(); }

    public int getLastTcpPort() { return lastTcpPort; }
    public void setLastTcpPort(int port) { if (port >= 1 && port <= 65535) this.lastTcpPort = port; }

    public int getLastTcpUnitId() { return lastTcpUnitId; }
    public void setLastTcpUnitId(int id) { this.lastTcpUnitId = Math.clamp(id, 0, 254); }

    public String loadCommPassword(String profileKey, String defaultVal) {
        return secrets.loadSecret("comm." + profileKey + ".password", defaultVal);
    }

    public void saveCommPassword(String profileKey, String password) {
        secrets.saveSecret("comm." + profileKey + ".password", password);
    }

    public synchronized void load() {
        java.nio.file.Path file = OsPaths.getConfigDir("MaraFlow").resolve("settings.properties");
        if (!java.nio.file.Files.exists(file)) return;
        java.util.Properties props = new java.util.Properties();
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            props.load(in);
            try {
                theme = Theme.valueOf(props.getProperty("theme", Theme.LIGHT.name()).trim());
            } catch (IllegalArgumentException ignored) {
                theme = Theme.LIGHT;
            }
            uiScalePercent = Math.clamp(parseInt(props.getProperty("uiScalePercent"), uiScalePercent), 75, 250);
            defaultZoomPercent = parseInt(props.getProperty("defaultZoomPercent"), defaultZoomPercent);
            antialiasText = Boolean.parseBoolean(props.getProperty("antialiasText", String.valueOf(antialiasText)));
            showGridByDefault = Boolean.parseBoolean(props.getProperty("showGridByDefault", String.valueOf(showGridByDefault)));
            showExecInfoByDefault = Boolean.parseBoolean(props.getProperty("showExecInfoByDefault", String.valueOf(showExecInfoByDefault)));
            autoBundleBus = Boolean.parseBoolean(props.getProperty("autoBundleBus", String.valueOf(autoBundleBus)));
            defaultCommMethod = props.getProperty("defaultCommMethod", defaultCommMethod);
            setRtcDefaultAction(props.getProperty("rtcDefaultAction", rtcDefaultAction));
            defaultBaudRate = props.getProperty("defaultBaudRate", defaultBaudRate);
            defaultSerialPort = props.getProperty("defaultSerialPort", defaultSerialPort);
            commConfigured = Boolean.parseBoolean(props.getProperty("commConfigured", "false"));
            setRestSimMode(props.getProperty("restSimMode", restSimMode));
            lastUsbStationId = Math.clamp(parseInt(props.getProperty("lastUsbStationId"), lastUsbStationId), 0, 254);
            lastRs485Port = props.getProperty("lastRs485Port", lastRs485Port);
            lastRs485Baud = props.getProperty("lastRs485Baud", lastRs485Baud);
            lastRs485Parity = props.getProperty("lastRs485Parity", lastRs485Parity);
            lastRs485StationId = Math.clamp(parseInt(props.getProperty("lastRs485StationId"), lastRs485StationId), 1, 247);
            lastTcpIp = props.getProperty("lastTcpIp", lastTcpIp);
            lastTcpPort = Math.clamp(parseInt(props.getProperty("lastTcpPort"), lastTcpPort), 1, 65535);
            lastTcpUnitId = Math.clamp(parseInt(props.getProperty("lastTcpUnitId"), lastTcpUnitId), 0, 254);
            helpLanguage = props.getProperty("helpLanguage", helpLanguage);
            try {
                defaultHeaderColor = HeaderColor.valueOf(props.getProperty("defaultHeaderColor", defaultHeaderColor.name()).trim());
            } catch (IllegalArgumentException ignored) {}
            try {
                defaultSortMode = OrderSortMode.valueOf(props.getProperty("defaultSortMode", defaultSortMode.name()).trim());
            } catch (IllegalArgumentException ignored) {}
            defaultThreadId = Math.clamp(parseInt(props.getProperty("defaultThreadId"), defaultThreadId), 1, 5);
            scopeHistorySamples = Math.clamp(parseInt(props.getProperty("scopeHistorySamples"), scopeHistorySamples), 1_000, 2_000_000);
            stIntelliSenseEnabled = Boolean.parseBoolean(props.getProperty("stIntelliSenseEnabled", String.valueOf(stIntelliSenseEnabled)));
            stAutoPopup = Boolean.parseBoolean(props.getProperty("stAutoPopup", String.valueOf(stAutoPopup)));
            stPopupDelayMs = Math.clamp(parseInt(props.getProperty("stPopupDelayMs"), stPopupDelayMs), 0, 2000);
            stRealtimeDiagnostics = Boolean.parseBoolean(props.getProperty("stRealtimeDiagnostics", String.valueOf(stRealtimeDiagnostics)));
            stGutterMarkers = Boolean.parseBoolean(props.getProperty("stGutterMarkers", String.valueOf(stGutterMarkers)));
            stSquigglyUnderlines = Boolean.parseBoolean(props.getProperty("stSquigglyUnderlines", String.valueOf(stSquigglyUnderlines)));
            wheelZooms = bool(props, "wheelZooms", wheelZooms);
            pinchZoom = bool(props, "pinchZoom", pinchZoom);
            zoomToPointer = bool(props, "zoomToPointer", zoomToPointer);
            setZoomSpeedPercent(parseInt(props.getProperty("zoomSpeedPercent"), zoomSpeedPercent));
            setScrollSpeedPercent(parseInt(props.getProperty("scrollSpeedPercent"), scrollSpeedPercent));
            spaceDragPan = bool(props, "spaceDragPan", spaceDragPan);
            middleDragPan = bool(props, "middleDragPan", middleDragPan);
            macScreenMenuBar = bool(props, "macScreenMenuBar", macScreenMenuBar);
            reopenLastProject = bool(props, "reopenLastProject", reopenLastProject);
            recentProjectsLimit = Math.clamp(parseInt(props.getProperty("recentProjectsLimit"), recentProjectsLimit), 1, MAX_RECENT);
            backupOnSave = bool(props, "backupOnSave", backupOnSave);
            setUndoLimit(parseInt(props.getProperty("undoLimit"), undoLimit));
            ldEditOperandOnInsert = bool(props, "ldEditOperandOnInsert", ldEditOperandOnInsert);
            setLdSuggestionLimit(parseInt(props.getProperty("ldSuggestionLimit"), ldSuggestionLimit));
            setStFontSize(parseInt(props.getProperty("stFontSize"), stFontSize));
            setStIndentWidth(parseInt(props.getProperty("stIndentWidth"), stIndentWidth));
            recentProjectPaths.clear();
            int recCount = Math.clamp(parseInt(props.getProperty("recentProjectCount"), 0), 0, recentProjectsLimit);
            for (int i = 0; i < recCount; i++) {
                String p = props.getProperty("recentProject." + i);
                if (p != null && !p.isBlank()) {
                    recentProjectPaths.add(p.trim());
                }
            }
        } catch (Exception ignored) {
        }
    }

    public List<String> getRecentProjectPaths() {
        return List.copyOf(recentProjectPaths);
    }

    public void setRecentProjectPaths(List<String> paths) {
        recentProjectPaths.clear();
        if (paths != null) {
            for (int i = 0; i < Math.min(recentProjectsLimit, paths.size()); i++) {
                if (paths.get(i) != null && !paths.get(i).isBlank()) {
                    recentProjectPaths.add(paths.get(i));
                }
            }
        }
        save();
    }

    public synchronized void save() {
        java.nio.file.Path file = OsPaths.getConfigDir("MaraFlow").resolve("settings.properties");
        java.util.Properties props = new java.util.Properties();
        props.setProperty("theme", theme.name());
        props.setProperty("uiScalePercent", String.valueOf(uiScalePercent));
        props.setProperty("defaultZoomPercent", String.valueOf(defaultZoomPercent));
        props.setProperty("antialiasText", String.valueOf(antialiasText));
        props.setProperty("showGridByDefault", String.valueOf(showGridByDefault));
        props.setProperty("showExecInfoByDefault", String.valueOf(showExecInfoByDefault));
        props.setProperty("autoBundleBus", String.valueOf(autoBundleBus));
        props.setProperty("defaultHeaderColor", defaultHeaderColor.name());
        props.setProperty("defaultSortMode", defaultSortMode.name());
        props.setProperty("defaultThreadId", String.valueOf(defaultThreadId));
        props.setProperty("scopeHistorySamples", String.valueOf(scopeHistorySamples));
        props.setProperty("defaultCommMethod", defaultCommMethod);
        props.setProperty("rtcDefaultAction", rtcDefaultAction);
        props.setProperty("defaultBaudRate", defaultBaudRate);
        props.setProperty("defaultSerialPort", defaultSerialPort);
        props.setProperty("commConfigured", String.valueOf(commConfigured));
        props.setProperty("restSimMode", restSimMode);
        props.setProperty("lastUsbStationId", String.valueOf(lastUsbStationId));
        props.setProperty("lastRs485Port", lastRs485Port);
        props.setProperty("lastRs485Baud", lastRs485Baud);
        props.setProperty("lastRs485Parity", lastRs485Parity);
        props.setProperty("lastRs485StationId", String.valueOf(lastRs485StationId));
        props.setProperty("lastTcpIp", lastTcpIp);
        props.setProperty("lastTcpPort", String.valueOf(lastTcpPort));
        props.setProperty("lastTcpUnitId", String.valueOf(lastTcpUnitId));
        props.setProperty("stIntelliSenseEnabled", String.valueOf(stIntelliSenseEnabled));
        props.setProperty("stAutoPopup", String.valueOf(stAutoPopup));
        props.setProperty("stPopupDelayMs", String.valueOf(stPopupDelayMs));
        props.setProperty("stRealtimeDiagnostics", String.valueOf(stRealtimeDiagnostics));
        props.setProperty("stGutterMarkers", String.valueOf(stGutterMarkers));
        props.setProperty("stSquigglyUnderlines", String.valueOf(stSquigglyUnderlines));
        props.setProperty("helpLanguage", helpLanguage);
        props.setProperty("wheelZooms", String.valueOf(wheelZooms));
        props.setProperty("pinchZoom", String.valueOf(pinchZoom));
        props.setProperty("zoomToPointer", String.valueOf(zoomToPointer));
        props.setProperty("zoomSpeedPercent", String.valueOf(zoomSpeedPercent));
        props.setProperty("scrollSpeedPercent", String.valueOf(scrollSpeedPercent));
        props.setProperty("spaceDragPan", String.valueOf(spaceDragPan));
        props.setProperty("middleDragPan", String.valueOf(middleDragPan));
        props.setProperty("macScreenMenuBar", String.valueOf(macScreenMenuBar));
        props.setProperty("reopenLastProject", String.valueOf(reopenLastProject));
        props.setProperty("recentProjectsLimit", String.valueOf(recentProjectsLimit));
        props.setProperty("backupOnSave", String.valueOf(backupOnSave));
        props.setProperty("undoLimit", String.valueOf(undoLimit));
        props.setProperty("ldEditOperandOnInsert", String.valueOf(ldEditOperandOnInsert));
        props.setProperty("ldSuggestionLimit", String.valueOf(ldSuggestionLimit));
        props.setProperty("stFontSize", String.valueOf(stFontSize));
        props.setProperty("stIndentWidth", String.valueOf(stIndentWidth));
        props.setProperty("recentProjectCount", String.valueOf(recentProjectPaths.size()));
        for (int i = 0; i < recentProjectPaths.size(); i++) {
            props.setProperty("recentProject." + i, recentProjectPaths.get(i));
        }
        try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(file)) {
            props.store(out, "MaraFlow Application Settings");
        } catch (Exception ignored) {
        }
    }

    private static boolean bool(java.util.Properties props, String key, boolean def) {
        String v = props.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isBlank()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }
}
