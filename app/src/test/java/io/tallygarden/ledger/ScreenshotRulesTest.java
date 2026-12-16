package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ScreenshotRulesTest {
    private static final long NOW = 1_800_000_000_500L;

    @Test public void lateRedmiPublicationMustStillBelongToThisSession() {
        long capture = LocalDateTime.of(2026, 12, 12, 10, 11, 12, 123_000_000)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long saved = capture + 6500;
        String name = "Screenshot_2026-12-12-10-11-12-123_com.tencent.mm.jpg";
        long taken = ScreenshotRules.captureTime(name, saved);
        assertEquals(capture, taken);
        assertTrue(ScreenshotRules.matches(name, null, saved / 1000, taken, capture - 1, saved));
        assertFalse(ScreenshotRules.matches(name, null, saved / 1000, taken, capture + 1, saved));
        assertEquals(capture, ScreenshotRules.captureTime("Screenshot_2026-99-99-33-11-42-888.jpg", capture));
        assertEquals(capture - 123, ScreenshotRules.captureTime(null, capture / 1000));
        assertEquals(0, ScreenshotRules.captureTime("截屏.jpg", 0));
    }

    @Test public void detectsNewScreenshotsByNameOrAlbum() {
        for (String name : new String[]{"Screenshot_20261212.png", "Screen Shot.png", "screen-capture.png",
                "截屏_20261212.jpg", "屏幕截图.png", "螢幕快照.png"}) {
            assertTrue(name, recent(name, "Pictures"));
        }
        assertTrue(recent("20261212.png", "Screenshots"));
        assertTrue(recent("20261212.png", "截图"));
        assertFalse(recent("IMG_1234.jpg", "Camera"));
        assertFalse(recent("my_screenshot_guide.jpg", "Downloads"));
        assertFalse(recent(null, null));
    }

    @Test public void recognizesRedmiCapturesWithoutRestrictingAppSuffixes() {
        for (String name : new String[]{"Screenshot_2026-12-12-10-11-12-123_com.tencent.mm.jpg",
                "Screenshot_2026-12-12-10-11-12-123_com.miui.home.jpg",
                "Screenshot_2026-12-12-10-11-12-123_org.example.otherapp.png",
                "Screenshot_2026-12-12-10-11-12-123.jpg"}) {
            assertTrue(name, recent(name, null));
        }
        assertTrue(ScreenshotRules.matches("20261212.jpg", null, "DCIM/Screenshots/",
                NOW / 1000, NOW, NOW - 1000, NOW));
    }

    @Test public void recognizesVendorAndLongCaptureFilenames() {
        for (String name : new String[]{"SCREEN_CAP_20261212.jpg", "LongScreenshot_20261212.png", "Long_shot_1200.jpg",
                "20261212_101112_Screenshot.jpg", "超级截屏_20261212.jpg", "长截图20261212.png",
                "滚动截屏_20261212.jpg", "螢幕截圖 2026-12-12.png", "螢幕擷取畫面.png"}) {
            assertTrue(name, recent(name, "Pictures"));
        }
        for (String name : new String[]{"20261212_101112.jpg", "mmexport123456.jpg", "ScreenshotGuide.jpg",
                "ScreenRecorder_20261212.jpg", "IMG_20261212_screenshot.jpg"}) {
            assertFalse(name, recent(name, "Camera"));
        }
    }

    @Test public void recognizesOnlyCompleteCaptureDirectorySegments() {
        for (String path : new String[]{"Pictures/Screenshots/", "DCIM/ScreenCapture",
                "Pictures/Screen Shots/WeChat/", "DCIM\\截屏\\", "Pictures/超级截屏/"}) {
            assertTrue(path, ScreenshotRules.matches("20261212.png", null, path,
                    NOW / 1000, NOW, NOW - 1000, NOW));
        }
        for (String path : new String[]{"DCIM/Camera/", "Pictures/MyScreenshots/", "Pictures/Screenshots_backup/"}) {
            assertFalse(path, ScreenshotRules.matches("IMG_1234.jpg", "Camera", path,
                    NOW / 1000, NOW, NOW - 1000, NOW));
        }
        assertFalse(ScreenshotRules.matches(null, null, "DCIM/Screenshots/",
                NOW / 1000, NOW - 60_000, NOW - 1000, NOW));
    }

    @Test public void acceptsCoarseTimestampsInEntrySecondButRejectsEarlierImages() {
        String name = "Screenshot.png";
        long entered = NOW - 350;
        long second = NOW / 1000;
        assertTrue(ScreenshotRules.matches(name, null, second, second, entered, NOW));
        assertTrue(ScreenshotRules.matches(name, null, second, second * 1000, entered, NOW));
        assertTrue(ScreenshotRules.matches(name, null, NOW, NOW, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, second, entered - 1, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, second, second - 1, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, second, (second - 1) * 1000, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, second - 1, NOW, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, second, NOW + 10_000, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, 0, NOW, entered, NOW));
    }

    @Test public void rejectsItemsOutsideTheSession() {
        String name = "Screenshot_20261212.png";
        long entered = NOW - 2000;
        assertFalse(ScreenshotRules.matches(name, null, NOW / 1000, entered - 1, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, NOW / 1000 - 5, 0, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, NOW / 1000 + 50, 0, entered, NOW));
        assertFalse(ScreenshotRules.matches(name, null, NOW / 1000 - 60, 0, NOW - 90_000, NOW));
        assertFalse(ScreenshotRules.matches(name, null, NOW / 1000, NOW - 60_000, NOW - 90_000, NOW));
        assertTrue(ScreenshotRules.matches(name, null, NOW / 1000, NOW - 1, entered, NOW));
    }

    private static boolean recent(String name, String album) {
        return ScreenshotRules.matches(name, album, NOW / 1000, 0, NOW - 1000, NOW);
    }
}
