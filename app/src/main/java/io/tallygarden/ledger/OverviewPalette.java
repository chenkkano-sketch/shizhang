package io.tallygarden.ledger;

/** Color of the foremost badge, mapped to the deck's existing light and dark contrast ranges. */
final class OverviewPalette {
    private OverviewPalette() {}

    static int iconColor(int[] pixels, int fallback) {
        // Vote by hue so a white logo, transparent corners or a secondary brand color
        // don't wash out the dominant color. Center the first bucket on red (0/360°).
        int[] votes = new int[24], red = new int[24], green = new int[24], blue = new int[24];
        int best = 0;
        boolean visible = false;
        for (int pixel : pixels) {
            int alpha = pixel >>> 24;
            if (alpha < 96) continue;
            visible = true;
            int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
            int max = Math.max(r, Math.max(g, b));
            int range = max - Math.min(r, Math.min(g, b));
            if (range < 28) continue;
            float hue = max == r ? (g - b) / (float) range
                    : max == g ? 2 + (b - r) / (float) range : 4 + (r - g) / (float) range;
            int bucket = Math.round((hue + 6) * 4) % votes.length;
            int weight = range * alpha / 255;
            votes[bucket] += weight;
            red[bucket] += r * weight;
            green[bucket] += g * weight;
            blue[bucket] += b * weight;
            if (votes[bucket] > votes[best]) best = bucket;
        }
        int weight = votes[best];
        if (weight == 0) return visible ? 0xff818389 : fallback;
        return 0xff000000 | (red[best] / weight << 16) | (green[best] / weight << 8) | blue[best] / weight;
    }

    static int[] backdrop(int accent, boolean dark) {
        return dark
                ? new int[]{shade(accent, 17, 40), shade(accent, 31, 72),
                        shade(accent, 40, 86), shade(accent, 20, 39)}
                : new int[]{shade(accent, 44, 111), shade(accent, 83, 193),
                        shade(accent, 127, 217), shade(accent, 160, 230)};
    }

    static int shade(int color, int low, int high) {
        int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
        int min = Math.min(r, Math.min(g, b)), max = Math.max(r, Math.max(g, b));
        // Limit amplification of near-neutral icons and compression artifacts.
        float scale = (high - low) / (float) Math.max(40, max - min);
        float base = (low + high - (min + max) * scale) / 2;
        return 0xff000000 | Math.round(base + r * scale) << 16
                | Math.round(base + g * scale) << 8 | Math.round(base + b * scale);
    }
}
