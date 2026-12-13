package cz.maramat.ui;

import org.junit.jupiter.api.Test;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AppIconTest {

    @Test
    void rendersAllMacOsSizesWithRoundedTransparentCornersAndLightTile() {
        List<Image> icons = AppIcon.createIconImages();
        assertEquals(8, icons.size(), "Expected 16, 32, 48, 64, 128, 256, 512, 1024 px icons");

        // Verify bundled classpath resources for macOS (.icns), Windows (.ico), Linux (.png), and all PNG sizes
        assertNotNull(AppIcon.class.getResource("/icons/MaraFlow.icns"), "MaraFlow.icns must be bundled");
        assertNotNull(AppIcon.class.getResource("/icons/MaraFlow.ico"), "MaraFlow.ico must be bundled");
        assertNotNull(AppIcon.class.getResource("/icons/MaraFlow.png"), "MaraFlow.png must be bundled");

        BufferedImage img1024 = AppIcon.loadIcon(1024);
        assertNotNull(img1024, "icon_1024.png must load from classpath");
        assertEquals(1024, img1024.getWidth());
        assertEquals(1024, img1024.getHeight());

        // Outer corner must be transparent (macOS rounded squircle margin)
        int cornerAlpha = (img1024.getRGB(0, 0) >>> 24) & 0xFF;
        assertEquals(0, cornerAlpha, "Outer corner should be transparent");

        // Inside the tile the background is opaque and near white: the squircle has a faint
        // white-to-light-blue vertical gradient, so check top and bottom rather than exact white.
        for (int y : new int[]{150, 220, 860}) {
            int px = img1024.getRGB(220, y);
            assertEquals(0xFF, (px >>> 24) & 0xFF, "Tile should be opaque at y=" + y);
            for (int shift = 0; shift <= 16; shift += 8) {
                assertTrue(((px >> shift) & 0xFF) >= 0xE0,
                        String.format("Tile should be near white at y=%d, was %08X", y, px));
            }
        }

        // Center of MRF logo should contain #0f60aa blue pixels
        boolean foundBlue = false;
        for (int x = 200; x < 824 && !foundBlue; x += 4) {
            for (int y = 350; y < 700 && !foundBlue; y += 4) {
                if ((img1024.getRGB(x, y) & 0x00FFFFFF) == 0x0F60AA) {
                    foundBlue = true;
                }
            }
        }
        assertTrue(foundBlue, "Rendered icon should contain the #0f60aa vector logo");
    }
}
