package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ScreenshotCleanupTest {
    private static final String TREE = "primary:DCIM/Screenshots";
    private static final String IMAGE = TREE + "/Screenshot_2026-12-12-12-45-51-339_com.tencent.mm.jpg";

    @Test public void onlyLocalScreenshotFoldersAreAccepted() {
        assertTrue(ScreenshotCleanup.validFolder(TREE));
        assertTrue(ScreenshotCleanup.validFolder("primary:Pictures/截屏"));
        assertTrue(ScreenshotCleanup.validFolder("primary:Screenshots"));
        assertFalse(ScreenshotCleanup.validFolder("primary:DCIM"));
        assertFalse(ScreenshotCleanup.validFolder("primary:"));
        assertFalse(ScreenshotCleanup.validFolder(TREE + "/Other"));
        assertFalse(ScreenshotCleanup.validFolder("primary:Pictures/../Screenshots"));
    }

    @Test public void cannotDeleteOutsideSelectedDirectory() {
        assertTrue(ScreenshotCleanup.directChild(TREE, IMAGE));
        assertFalse(ScreenshotCleanup.directChild(TREE, TREE + "/../Camera/other.jpg"));
        assertFalse(ScreenshotCleanup.directChild(TREE, TREE + "/sub/image.jpg"));
        assertFalse(ScreenshotCleanup.directChild(TREE, "primary:DCIM/Screenshots2/other.jpg"));
        assertFalse(ScreenshotCleanup.directChild(TREE, "secondary:DCIM/Screenshots/other.jpg"));
        assertFalse(ScreenshotCleanup.directChild(TREE, TREE + "/.."));
        assertFalse(ScreenshotCleanup.directChild(TREE, TREE + "/"));
    }

    @Test public void onlyUnchangedRecognizedRowCanBeRemoved() {
        ScreenshotCleanup source = new ScreenshotCleanup(23, IMAGE, 2400, 18200);
        assertTrue(source.unchanged(new ScreenshotCleanup(23, IMAGE, 2400, 18200)));
        assertFalse(source.unchanged(null));
        assertFalse(source.unchanged(new ScreenshotCleanup(24, IMAGE, 2400, 18200)));
        assertFalse(source.unchanged(new ScreenshotCleanup(23, IMAGE + ".new", 2400, 18200)));
        assertFalse(source.unchanged(new ScreenshotCleanup(23, IMAGE, 2401, 18200)));
        assertFalse(source.unchanged(new ScreenshotCleanup(23, IMAGE, 2400, 18201)));
    }
}
