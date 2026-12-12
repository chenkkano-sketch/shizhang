package io.tallygarden.ledger;

/** Joins a Xiaomi preview and its MediaStore publication into a single consent prompt. */
final class ScreenshotRequest {
    private static final long PREVIEW_DELAY_MS = 1_500;
    private static final long DUPLICATE_EVENT_MS = 200;
    private static final long CLOCK_SKEW_MS = 50;
    private final long detectedAt;
    private final long earliestCapture;
    private long mediaId;

    private ScreenshotRequest(long detectedAt, long earliestCapture, long mediaId) {
        this.detectedAt = detectedAt;
        this.earliestCapture = earliestCapture;
        this.mediaId = mediaId;
    }

    static ScreenshotRequest preview(long at, ScreenshotRequest previous) {
        long earliest = at - PREVIEW_DELAY_MS;
        // A late file from the previous preview must not inherit a newer tap.
        if (previous != null && previous.awaitingPublication(at)) {
            earliest = Math.max(earliest, previous.detectedAt + CLOCK_SKEW_MS + 1);
        }
        return new ScreenshotRequest(at, earliest, 0);
    }

    static ScreenshotRequest published(long at, long id) {
        return new ScreenshotRequest(at, 0, id);
    }

    long mediaId() {
        return mediaId;
    }

    boolean samePreview(long eventAt) {
        // Media may have been delivered before a queued preview event. A later
        // preview, however, may represent a second rapid screenshot.
        return eventAt >= detectedAt - PREVIEW_DELAY_MS && eventAt <= detectedAt + DUPLICATE_EVENT_MS;
    }

    boolean awaitingPublication(long now) {
        return mediaId == 0 && now >= detectedAt && now - detectedAt <= ScreenshotRules.MAX_AGE_MS;
    }

    boolean tooEarly(long takenAt) {
        return takenAt > 0 && takenAt < earliestCapture;
    }

    boolean attach(long id, long takenAt, long now) {
        // A picture taken after the preview cannot be the one the user accepted.
        if (!awaitingPublication(now) || id <= 0 || takenAt <= 0
                || tooEarly(takenAt) || takenAt > detectedAt + CLOCK_SKEW_MS) return false;
        mediaId = id;
        return true;
    }
}
