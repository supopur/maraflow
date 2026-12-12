package cz.maramat.ui.input;

import cz.maramat.settings.AppSettings;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Scrolling, zooming and panning for an editor canvas inside a scroll pane, the same for every editor:
 * <ul>
 *   <li>wheel or two-finger scroll pans, Shift pans sideways;</li>
 *   <li>Command or Control with the wheel zooms, or the other way round when the settings say so;</li>
 *   <li>a trackpad pinch zooms;</li>
 *   <li>zoom keeps the point under the pointer in place;</li>
 *   <li>dragging with Space held or with the middle button pans.</li>
 * </ul>
 * The canvas forwards its mouse presses, drags and releases first and skips its own handling when they
 * return true.
 */
public final class CanvasNavigator {

    /** The zoom of a canvas. {@code 1.0} is 100%. */
    public interface Zoomable {
        double getZoom();

        /** Applies a zoom, rounded as the canvas needs, and updates its preferred size. */
        void setZoom(double zoom);

        double minZoom();

        double maxZoom();
    }

    private static final long ZOOM_RUN_NANOS = 300_000_000L;
    private static final double WHEEL_ZOOM_PER_NOTCH = 0.12;
    private static final int SCROLL_PX_PER_UNIT = 18;

    private static volatile boolean spaceDown;
    private static boolean spaceWatcherInstalled;

    private final JComponent canvas;
    private final Zoomable zoomable;
    private Point panStartScreen;
    private Point panStartView;
    private Cursor cursorBeforePan;
    private double zoomTarget;
    private long lastZoomNanos;
    private boolean pinchInstalled;

    private CanvasNavigator(JComponent canvas, Zoomable zoomable) {
        this.canvas = canvas;
        this.zoomable = zoomable;
    }

    public static CanvasNavigator install(JComponent canvas, Zoomable zoomable) {
        CanvasNavigator nav = new CanvasNavigator(canvas, zoomable);
        canvas.addMouseWheelListener(nav::wheel);
        nav.pinchInstalled = MacGestures.install(canvas, nav);
        installSpaceWatcher();
        return nav;
    }

    /** True when trackpad pinch reaches this canvas, which needs the macOS gesture API. */
    public boolean isPinchAvailable() {
        return pinchInstalled;
    }

    public static boolean isPinchSupported() {
        return MacGestures.available();
    }

    // ------------------------------------------------------------------ panning

    public boolean isPanning() {
        return panStartScreen != null;
    }

    /** Starts a pan for a middle-button press or a press with Space held. */
    public boolean mousePressed(MouseEvent e) {
        AppSettings s = AppSettings.get();
        boolean middle = SwingUtilities.isMiddleMouseButton(e) && s.isMiddleDragPan();
        boolean space = SwingUtilities.isLeftMouseButton(e) && spaceDown && s.isSpaceDragPan();
        if (!middle && !space) return false;
        JViewport vp = viewport();
        if (vp == null) return false;
        panStartScreen = e.getLocationOnScreen();
        panStartView = vp.getViewPosition();
        cursorBeforePan = canvas.getCursor();
        canvas.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        canvas.requestFocusInWindow();
        return true;
    }

    public boolean mouseDragged(MouseEvent e) {
        if (panStartScreen == null) return false;
        JViewport vp = viewport();
        if (vp == null) return true;
        Point now = e.getLocationOnScreen();
        scrollTo(vp, panStartView.x + panStartScreen.x - now.x, panStartView.y + panStartScreen.y - now.y);
        return true;
    }

    public boolean mouseReleased(MouseEvent e) {
        if (panStartScreen == null) return false;
        panStartScreen = null;
        panStartView = null;
        canvas.setCursor(cursorBeforePan != null ? cursorBeforePan : Cursor.getDefaultCursor());
        return true;
    }

    // ------------------------------------------------------------------ zoom

    /** Zooms to a value keeping the middle of the visible area in place, as menu commands do. */
    public void zoomTo(double zoom) {
        zoomAround(zoom, null);
    }

    /** Zooms keeping {@code anchor}, in canvas coordinates, under the same screen point; null means the middle. */
    public void zoomAround(double zoom, Point anchor) {
        double old = zoomable.getZoom();
        double wanted = Math.clamp(zoom, zoomable.minZoom(), zoomable.maxZoom());
        JViewport vp = viewport();
        if (vp == null) {
            zoomable.setZoom(wanted);
            return;
        }
        Rectangle visible = vp.getViewRect();
        Point a = anchor != null && AppSettings.get().isZoomToPointer() ? anchor
                : new Point(visible.x + visible.width / 2, visible.y + visible.height / 2);
        int offX = a.x - visible.x;
        int offY = a.y - visible.y;
        zoomable.setZoom(wanted);
        double applied = zoomable.getZoom();
        if (applied <= 0 || old <= 0 || Math.abs(applied - old) < 1e-9) {
            canvas.repaint();
            return;
        }
        double ratio = applied / old;
        Dimension pref = canvas.getPreferredSize();
        Dimension ext = vp.getExtentSize();
        canvas.setSize(Math.max(pref.width, ext.width), Math.max(pref.height, ext.height));
        scrollTo(vp, (int) Math.round(a.x * ratio) - offX, (int) Math.round(a.y * ratio) - offY);
        canvas.revalidate();
        canvas.repaint();
    }

    private void zoomBy(double factor, Point anchor) {
        long now = System.nanoTime();
        if (zoomTarget <= 0 || now - lastZoomNanos > ZOOM_RUN_NANOS) zoomTarget = zoomable.getZoom();
        lastZoomNanos = now;
        zoomTarget = Math.clamp(zoomTarget * factor, zoomable.minZoom(), zoomable.maxZoom());
        zoomAround(zoomTarget, anchor);
    }

    void pinchBegan() {
        zoomTarget = zoomable.getZoom();
        lastZoomNanos = System.nanoTime();
    }

    void pinch(double magnification) {
        if (!AppSettings.get().isPinchZoom()) return;
        double speed = AppSettings.get().getZoomSpeedPercent() / 100.0;
        Point p = canvas.getMousePosition();
        zoomBy(1.0 + magnification * speed, p);
    }

    // ------------------------------------------------------------------ wheel

    private void wheel(MouseWheelEvent e) {
        AppSettings s = AppSettings.get();
        boolean modifier = e.isMetaDown() || e.isControlDown();
        boolean zoom = s.isWheelZooms() != modifier;
        double rotation = e.getPreciseWheelRotation();
        if (rotation == 0) return;
        e.consume();
        if (zoom) {
            double speed = s.getZoomSpeedPercent() / 100.0;
            zoomBy(Math.exp(-rotation * WHEEL_ZOOM_PER_NOTCH * speed), e.getPoint());
            return;
        }
        JViewport vp = viewport();
        if (vp == null) return;
        double px = rotation * Math.max(1, e.getScrollAmount()) * SCROLL_PX_PER_UNIT * s.getScrollSpeedPercent() / 100.0;
        Point v = vp.getViewPosition();
        if (e.isShiftDown()) scrollTo(vp, v.x + (int) Math.round(px), v.y);
        else scrollTo(vp, v.x, v.y + (int) Math.round(px));
    }

    private void scrollTo(JViewport vp, int x, int y) {
        Dimension view = vp.getView().getSize();
        Dimension ext = vp.getExtentSize();
        int nx = Math.clamp(x, 0, Math.max(0, view.width - ext.width));
        int ny = Math.clamp(y, 0, Math.max(0, view.height - ext.height));
        vp.setViewPosition(new Point(nx, ny));
    }

    private JViewport viewport() {
        Component p = canvas.getParent();
        return p instanceof JViewport vp ? vp : null;
    }

    // ------------------------------------------------------------------ space key

    private static synchronized void installSpaceWatcher() {
        if (spaceWatcherInstalled) return;
        spaceWatcherInstalled = true;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (e.getKeyCode() != KeyEvent.VK_SPACE) return false;
            if (e.getID() == KeyEvent.KEY_RELEASED) {
                spaceDown = false;
            } else if (e.getID() == KeyEvent.KEY_PRESSED && e.getModifiersEx() == 0) {
                spaceDown = !(e.getComponent() instanceof JTextComponent);
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ trackpad

    /**
     * Pinch gestures through the macOS gesture API in java.desktop. It needs that package exported,
     * which the application jar's manifest and the packaged launcher do; without it pinch is off.
     */
    private static final class MacGestures {
        private static Boolean available;

        static synchronized boolean available() {
            if (available == null) {
                boolean ok = false;
                if (Platform.MAC) {
                    try {
                        Class<?> gu = Class.forName("com.apple.eawt.event.GestureUtilities");
                        ok = gu.getModule().isExported("com.apple.eawt.event", CanvasNavigator.class.getModule());
                    } catch (Throwable ignored) {
                        ok = false;
                    }
                }
                available = ok;
            }
            return available;
        }

        static boolean install(JComponent canvas, CanvasNavigator nav) {
            if (!available()) return false;
            try {
                Class<?> gu = Class.forName("com.apple.eawt.event.GestureUtilities");
                Class<?> listener = Class.forName("com.apple.eawt.event.GestureListener");
                Class<?> magnify = Class.forName("com.apple.eawt.event.MagnificationListener");
                Class<?> phase = Class.forName("com.apple.eawt.event.GesturePhaseListener");
                Method getMagnification = Class.forName("com.apple.eawt.event.MagnificationEvent").getMethod("getMagnification");
                Object proxy = Proxy.newProxyInstance(CanvasNavigator.class.getClassLoader(), new Class<?>[]{magnify, phase},
                        (self, m, args) -> switch (m.getName()) {
                            case "magnify" -> {
                                double d = ((Number) getMagnification.invoke(args[0])).doubleValue();
                                nav.pinch(d);
                                yield null;
                            }
                            case "gestureBegan" -> {
                                nav.pinchBegan();
                                yield null;
                            }
                            case "hashCode" -> System.identityHashCode(self);
                            case "equals" -> self == args[0];
                            case "toString" -> "CanvasNavigator pinch";
                            default -> null;
                        });
                gu.getMethod("addGestureListenerTo", JComponent.class, listener).invoke(null, canvas, proxy);
                return true;
            } catch (Throwable t) {
                return false;
            }
        }
    }
}
