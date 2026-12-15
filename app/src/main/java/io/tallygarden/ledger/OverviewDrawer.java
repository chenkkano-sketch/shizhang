package io.tallygarden.ledger;

/** Scroll offsets for the overview. Only cash adds travel below the normal resting position. */
final class OverviewDrawer {
    private static final int PINNED = -1, AT_BOTTOM = -2;
    final int rest, pinned;

    OverviewDrawer(int rest, int pinned) {
        this.rest = rest;
        this.pinned = pinned;
    }

    // Keep the usual deck size on tall screens. Reserve some travel on shorter phones too.
    static int cashTravel(int available, int preferred) {
        return available - Math.min(preferred, Math.round(available * .82f));
    }

    // Save the two end stops independently of screen dimensions. Positive offsets continue
    // to count from the regular overview so switching between receipts and cash is seamless.
    int save(int y) {
        if (y == pinned) return PINNED;
        if (y < rest * .5f) return AT_BOTTOM;
        return Math.max(0, y - rest);
    }

    int restore(int saved) {
        return saved == PINNED ? pinned : saved == AT_BOTTOM ? 0 : rest + saved;
    }

    int tap(int y) {
        if (rest > 0) return y < rest * .5f || y > (rest + pinned) * .5f ? rest : 0;
        return y >= pinned * .53f ? 0 : pinned;
    }

    int settle(int y, float velocityY) {
        // A short flick moves one stop. A longer drag can cross the middle stop in one go.
        int lower = y < rest ? 0 : rest;
        int upper = y < rest ? rest : pinned;
        return y - velocityY * .16f >= (lower + upper) * .5f ? upper : lower;
    }
}
