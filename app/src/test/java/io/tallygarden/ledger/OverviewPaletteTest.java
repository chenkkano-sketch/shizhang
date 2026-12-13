package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.*;

public final class OverviewPaletteTest {
    @Test public void logoColorIgnoresWhiteBackgroundAndTransparentPixels() {
        int blue = 0xff1974fe;
        int[] icon = {0xffffffff, 0xffffffff, 0x00ff0000, 0x24ff0000, 0xff121212, blue};
        assertEquals(blue, OverviewPalette.iconColor(icon, 0xfffd5900));
    }

    @Test public void neighboringRedsWinOverSmallerYellowAccent() {
        int[] icon = {0xffff0400, 0xffff0004, 0xffff0e00, 0xffffff00, 0xffffff00, 0xffffffff};
        int color = OverviewPalette.iconColor(icon, 0xff76acff);
        assertEquals(255, color >> 16 & 255);
        assertTrue((color >> 8 & 255) < 10);
        assertTrue((color & 255) < 10);
    }

    @Test public void emptyIconFallsBackToCategoryAndMonochromeStaysNeutral() {
        int category = 0xffdc4e88;
        assertEquals(category, OverviewPalette.iconColor(new int[]{0x00000000, 0x00ff0000}, category));
        int neutral = OverviewPalette.iconColor(new int[]{0xffffffff, 0xff000000}, category);
        for (int tone : OverviewPalette.backdrop(neutral, false)) {
            assertTrue(Math.abs((tone >> 16 & 255) - (tone & 255)) < 25);
        }
    }

    @Test public void distinctHuesReachAllFourGradientStopsAndTicketPaperInBothThemes() {
        for (boolean dark : new boolean[]{false, true}) {
            int[] green = OverviewPalette.backdrop(0xff006443, dark);
            int[] red = OverviewPalette.backdrop(0xffcd1132, dark);
            assertEquals(4, green.length);
            for (int i = 0; i < 4; i++) {
                assertEquals(255, green[i] >>> 24);
                assertTrue((green[i] >> 8 & 255) > (green[i] >> 16 & 255));
                assertTrue((red[i] >> 16 & 255) > (red[i] >> 8 & 255));
                if (dark) assertTrue((green[i] >> 8 & 255) < 100);
            }
            assertNotEquals(OverviewPalette.shade(green[1], 240, 255),
                    OverviewPalette.shade(red[1], 240, 255));
        }
    }
}
