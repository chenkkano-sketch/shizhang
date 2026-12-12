package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ScreenshotRequestTest {
    private static final long CAPTURE = LocalDateTime.of(2026, 12, 12, 10, 11, 12, 123_000_000)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();

    @Test public void redmiPreviewCanPrecedePublicationBySeveralSeconds() {
        ScreenshotRequest request = ScreenshotRequest.preview(CAPTURE + 240, null);
        long published = CAPTURE + 6500;
        long taken = ScreenshotRules.captureTime("Screenshot_2026-12-12-10-11-12-123_com.tencent.mm.jpg",
                published);
        assertEquals(CAPTURE, taken);
        assertEquals(0, request.mediaId());
        assertTrue(request.attach(47, taken, published));
        assertFalse(request.attach(48, taken, published + 1));
        assertEquals(47, request.mediaId());
    }

    @Test public void mediaFirstAndRepeatedPreviewNeedOnlyOnePrompt() {
        ScreenshotRequest request = ScreenshotRequest.published(CAPTURE, 44);
        assertTrue(request.samePreview(CAPTURE - 300));
        assertTrue(request.samePreview(CAPTURE + 100));
        assertFalse(request.samePreview(CAPTURE + 700));
        assertFalse(request.samePreview(CAPTURE + 2500));
        assertFalse(request.attach(45, CAPTURE, CAPTURE + 800));
        assertEquals(44, request.mediaId());
    }

    @Test public void neverAttachAnUnrelatedOrExpiredCapture() {
        ScreenshotRequest request = ScreenshotRequest.preview(CAPTURE, null);
        assertFalse(request.attach(1, CAPTURE - 3000, CAPTURE + 100));
        assertFalse(request.attach(2, CAPTURE + 600, CAPTURE + 750));
        assertFalse(request.attach(2, 0, CAPTURE + 750));
        assertFalse(request.attach(2, CAPTURE + 3000, CAPTURE + 3100));
        assertFalse(request.attach(3, CAPTURE, CAPTURE + ScreenshotRules.MAX_AGE_MS + 1));
        assertEquals(0, request.mediaId());
    }

    @Test public void secondPreviewDoesNotPickUpTheFirstFile() {
        ScreenshotRequest first = ScreenshotRequest.preview(CAPTURE + 150, null);
        ScreenshotRequest second = ScreenshotRequest.preview(CAPTURE + 950, first);
        assertFalse(second.attach(47, CAPTURE, CAPTURE + 1800));
        assertTrue(second.attach(48, CAPTURE + 750, CAPTURE + 4000));
        assertEquals(48, second.mediaId());
    }

    @Test public void otherFilenamesUseMediaTimestamps() {
        assertEquals(CAPTURE, ScreenshotRules.captureTime("Screenshot_2026-99-99-33-11-42-888.jpg", CAPTURE));
        assertEquals(CAPTURE - 123, ScreenshotRules.captureTime(null, CAPTURE / 1000));
        assertEquals(0, ScreenshotRules.captureTime("截屏.jpg", 0));
    }
}
