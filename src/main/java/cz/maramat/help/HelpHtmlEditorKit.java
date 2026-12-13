package cz.maramat.help;

import cz.maramat.help.diagram.ArchDiagramRenderer;
import cz.maramat.help.diagram.FbdDiagramRenderer;
import cz.maramat.help.diagram.LdDiagramRenderer;

import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.Position;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.image.BufferedImage;

/**
 * {@link HTMLEditorKit} with a custom {@link ViewFactory} that renders
 * {@code <img src="diagram:<hash>">} elements directly from {@link FbdDiagramRenderer}.
 */
public final class HelpHtmlEditorKit extends HTMLEditorKit {

    private final int gridPx;

    public HelpHtmlEditorKit(int gridPx) {
        this.gridPx = gridPx;
    }

    @Override
    public ViewFactory getViewFactory() {
        ViewFactory defaultFactory = super.getViewFactory();
        return elem -> {
            Object nameAttr = elem.getAttributes().getAttribute(javax.swing.text.StyleConstants.NameAttribute);
            if (nameAttr == HTML.Tag.IMG) {
                Object src = elem.getAttributes().getAttribute(HTML.Attribute.SRC);
                if (src != null && src.toString().startsWith("diagram:")) {
                    String hash = src.toString().substring("diagram:".length());
                    return new DiagramImageView(elem, hash, gridPx);
                }
            }
            return defaultFactory.create(elem);
        };
    }

    /**
     * Left plus right space around a diagram in the help page CSS: body {@code margin: 12px 16px},
     * {@code .diagram} padding 4px, plus a little air so no horizontal scrollbar appears.
     */
    private static final int BODY_SIDE_MARGINS = 56;

    /**
     * FBD diagrams are rendered at twice the grid and drawn at half size, so they stay sharp
     * on HiDPI screens and when a wide diagram is shrunk to fit the page.
     */
    private static final int FBD_DENSITY = 2;

    private static final class DiagramImageView extends View {
        private final String hash;
        private final int gridPx;

        DiagramImageView(Element elem, String hash, int gridPx) {
            super(elem);
            this.hash = hash;
            this.gridPx = gridPx;
        }

        private boolean isFbd() {
            return !hash.startsWith("ld_") && !hash.startsWith("arch_");
        }

        private BufferedImage image() {
            if (hash.startsWith("ld_")) {
                return LdDiagramRenderer.getOrRenderByHash(hash);
            }
            if (hash.startsWith("arch_")) {
                return ArchDiagramRenderer.getOrRenderByHash(hash);
            }
            return FbdDiagramRenderer.getOrRenderByHash(hash, gridPx * FBD_DENSITY);
        }

        /** Size of the diagram at 100 % (logical pixels), before any fitting. */
        private double naturalSpan(BufferedImage img, int axis) {
            double d = isFbd() ? FBD_DENSITY : 1;
            return (axis == X_AXIS ? img.getWidth() : img.getHeight()) / d;
        }

        /** Room for a diagram: the visible width of the help page minus the body margins. */
        private int availableWidth() {
            java.awt.Container c = getContainer();
            if (c == null) return Integer.MAX_VALUE;
            int w = (c.getParent() instanceof javax.swing.JViewport vp) ? vp.getExtentSize().width : c.getWidth();
            if (w <= 0) return Integer.MAX_VALUE;
            java.awt.Insets in = c.getInsets();
            return Math.max(120, w - in.left - in.right - BODY_SIDE_MARGINS);
        }

        /** Factor (at most 1) that fits the diagram into the page width; wide diagrams shrink instead of being cut off. */
        private double fitScale(BufferedImage img) {
            return Math.min(1.0, availableWidth() / naturalSpan(img, X_AXIS));
        }

        @Override
        public float getPreferredSpan(int axis) {
            BufferedImage img = image();
            if (img == null) {
                return axis == X_AXIS ? 120f : 60f;
            }
            double k = fitScale(img);
            return (float) Math.floor(naturalSpan(img, axis) * k);
        }

        @Override
        public float getMinimumSpan(int axis) {
            return getPreferredSpan(axis);
        }

        @Override
        public float getMaximumSpan(int axis) {
            return getPreferredSpan(axis);
        }

        @Override
        public void setSize(float width, float height) {
            // The page was resized: the fitted size may change, so ask for a new layout.
            BufferedImage img = image();
            if (img != null && Math.abs(getPreferredSpan(X_AXIS) - lastWidth) > 0.5f) {
                lastWidth = getPreferredSpan(X_AXIS);
                preferenceChanged(null, true, true);
            }
            super.setSize(width, height);
        }

        private float lastWidth = -1f;

        @Override
        public void paint(Graphics g, Shape allocation) {
            BufferedImage img = image();
            if (img == null) return;
            Rectangle r = allocation.getBounds();
            int w = (int) getPreferredSpan(X_AXIS);
            int h = (int) getPreferredSpan(Y_AXIS);
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            if (w != img.getWidth()) {
                g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
            }
            g2.drawImage(img, r.x, r.y, w, h, null);
            g2.dispose();
        }

        @Override
        public Shape modelToView(int pos, Shape a, Position.Bias b) throws BadLocationException {
            int p0 = getStartOffset();
            int p1 = getEndOffset();
            if (pos >= p0 && pos <= p1) {
                Rectangle r = a.getBounds();
                if (pos == p1) {
                    r.x += r.width;
                }
                r.width = 0;
                return r;
            }
            throw new BadLocationException(pos + " not in range " + p0 + "," + p1, pos);
        }

        @Override
        public int viewToModel(float x, float y, Shape a, Position.Bias[] bias) {
            Rectangle r = a.getBounds();
            if (x < r.x + r.width / 2f) {
                bias[0] = Position.Bias.Forward;
                return getStartOffset();
            }
            bias[0] = Position.Bias.Backward;
            return getEndOffset();
        }
    }
}
