package cz.maramat.ui.input;

import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.Dimension;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanvasNavigatorTest {

    private static final class Canvas extends JPanel implements CanvasNavigator.Zoomable {
        double zoom = 1.0;

        @Override
        public double getZoom() {
            return zoom;
        }

        @Override
        public void setZoom(double z) {
            zoom = z;
            setPreferredSize(new Dimension((int) (2000 * z), (int) (2000 * z)));
            setSize(getPreferredSize());
        }

        @Override
        public double minZoom() {
            return 0.25;
        }

        @Override
        public double maxZoom() {
            return 4.0;
        }
    }

    private static Canvas canvasInScrollPane() {
        Canvas c = new Canvas();
        c.setZoom(1.0);
        JScrollPane sp = new JScrollPane(c);
        sp.setSize(400, 300);
        sp.doLayout();
        sp.getViewport().setSize(400, 300);
        CanvasNavigator.install(c, c);
        return c;
    }

    private static void wheel(Canvas c, int modifiers, double rotation) {
        c.dispatchEvent(new MouseWheelEvent(c, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(), modifiers,
                100, 100, 100, 100, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, (int) Math.signum(rotation), rotation));
    }

    @Test
    void menuKeyWithWheelZoomsAndPlainWheelScrolls() {
        Canvas c = canvasInScrollPane();
        wheel(c, Platform.menuMask(), -3);
        assertTrue(c.zoom > 1.0, "zoom " + c.zoom);

        double z = c.zoom;
        javax.swing.JViewport vp = (javax.swing.JViewport) c.getParent();
        int y = vp.getViewPosition().y;
        wheel(c, 0, 2);
        assertEquals(z, c.zoom);
        assertTrue(vp.getViewPosition().y > y);

        int x = vp.getViewPosition().x;
        wheel(c, InputEvent.SHIFT_DOWN_MASK, 2);
        assertTrue(vp.getViewPosition().x > x);
    }
}
