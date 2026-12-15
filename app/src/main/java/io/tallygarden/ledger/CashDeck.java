package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.List;

/** Cash and its legend live above the existing day ruler in OverviewHero's 1000-unit space. */
final class CashDeck {
    private static final float CENTER = 500f, AMOUNT_SIZE = 126f;
    private static final int MAX_YUAN_NOTES = 20;
    private final String currency, symbol;
    private final int ink, secondary;
    private final Typeface number, fraction, medium;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sprite = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix sweep = new Matrix();
    private CashArtwork art;

    CashDeck(Context context, String currency, boolean dark) {
        this.currency = currency;
        symbol = ExchangeRates.symbol(currency);
        ink = dark ? 0xfffafafd : 0xff17181c;
        secondary = dark ? 0xffe3e4eb : 0xff454952;
        number = ReferenceAssets.numbers(context, 900);
        fraction = ReferenceAssets.numbers(context, 700);
        medium = ReferenceAssets.text(context, 500);
        art = new CashArtwork(context.getResources(), currency);
        sheen.setShader(new LinearGradient(-135, -45, 135, 45,
                new int[]{0x00d7f8ff, 0x38ccefff, 0x94fffffa, 0x20ffe3b5, 0x00fff4d2, 0x35ffffff, 0x00ffffff},
                new float[]{0, .29f, .44f, .57f, .66f, .77f, 1}, Shader.TileMode.CLAMP));
        sheen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
    }

    void inheritArtwork(CashDeck previous) {
        if (previous != null && previous.currency.equals(currency)) art = previous.art;
    }

    /** The labels and their measurements are stable throughout a drag. */
    final class Page {
        final List<CashBreakdown.Piece> pieces;
        final int[] layers;
        final int notes, split;
        final String[] counts;
        final String remainder, caption, description;
        final String integer, decimal;
        final float amountWidth, symbolWidth, integerWidth;

        Page(long amount, String integer, String decimal, String kind, String title, String side) {
            this.integer = integer;
            this.decimal = amount % 100 == 0 ? "" : decimal;
            CashBreakdown cash = CashBreakdown.of(currency, amount);
            pieces = cash.pieces;
            remainder = cash.remainderCents == 0 ? "" : "余 " + ExchangeRates.format(cash.remainderCents, currency);
            String suffix = side.isEmpty() ? "" : "    " + side;
            font(36, medium, secondary);
            String prefix = kind + " · ";
            float available = Math.max(80, 880 - text.measureText(prefix + suffix));
            caption = prefix + TextUtils.ellipsize(title, text, available, TextUtils.TruncateAt.END) + suffix;
            StringBuilder spoken = new StringBuilder(caption).append("，").append(kind)
                    .append(ExchangeRates.format(amount, currency));
            counts = new String[pieces.size()];
            layers = new int[pieces.size()];
            int bills = 0;
            for (int i = 0; i < counts.length; i++) {
                CashBreakdown.Piece p = pieces.get(i);
                if (!p.coin) bills++;
                counts[i] = "×" + p.count;
                layers[i] = visibleCopies(currency, p, i);
                spoken.append("，").append(p.label).append(" ").append(p.count).append(p.coin ? " 枚" : " 张");
            }
            if (!remainder.isEmpty()) spoken.append("，").append(remainder);
            description = spoken.toString();
            notes = bills;
            int items = pieces.size() + (remainder.isEmpty() ? 0 : 1);
            split = items <= 5 ? items : notes >= 2 && notes <= 7 && items - notes <= 6
                    ? notes : (items + 1) / 2;
            font(66, fraction, secondary);
            symbolWidth = text.measureText(symbol) + 8;
            font(AMOUNT_SIZE, number, ink);
            integerWidth = text.measureText(integer);
            font(88, fraction, ink);
            amountWidth = symbolWidth + integerWidth + text.measureText(this.decimal);
        }

        boolean hasCash() {
            return !pieces.isEmpty();
        }
    }

    private static final float CAPTION_BASE = 698;
    static float labelScale(float reveal) {
        return 1 - .18f * reveal;
    }

    static float labelY(float y, float reveal) {
        return CAPTION_BASE + (y - CAPTION_BASE) / labelScale(reveal);
    }

    void draw(Canvas canvas, Page page, float offset, float shine, float entry, float labels,
              float extra, float reveal, float viewport) {
        float distance = Math.abs(offset);
        int save = canvas.save();
        // The caption follows the finger. Coins travel a little farther than the paper above it.
        canvas.translate(offset * 965, distance * 28);
        float scale = 1 - distance * .18f;
        canvas.scale(scale, scale, CENTER, 360 + extra * .5f);
        // Only allocate the compositing layer for the brief sweep. Its alpha mask is the
        // original stack, so neither the background nor the amount and labels light up.
        boolean shining = shine > 0 && shine < 1;
        int pile = shining ? canvas.saveLayer(null, null) : canvas.save();
        canvas.rotate(9 * offset, CENTER, 410 + extra * .5f);
        float labelScale = labelScale(reveal);
        float room = extra + (CAPTION_BASE - 452) * (1 - labelScale);
        drawNotes(canvas, page, offset, entry, room, reveal, viewport);
        drawCoins(canvas, page, offset, entry, room, reveal, viewport);
        if (shining) {
            float travel = viewport + 480 + room / 3;
            sweep.setTranslate(CENTER + (shine - .5f) * travel, 220 + room * .5f);
            sheen.getShader().setLocalMatrix(sweep);
            canvas.drawPaint(sheen);
        }
        canvas.restoreToCount(pile);
        canvas.translate(0, extra);
        canvas.scale(labelScale, labelScale, CENTER, CAPTION_BASE);
        drawLegend(canvas, page, labels);
        int amount = canvas.save();
        canvas.scale(1 - .15f * reveal, 1 - .15f * reveal, CENTER, 586);
        drawAmount(canvas, page);
        canvas.restoreToCount(amount);
        font(36, medium, secondary);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.scale(Math.min(1, 895 / text.measureText(page.caption)), 1, CENTER, CAPTION_BASE);
        canvas.drawText(page.caption, CENTER, CAPTION_BASE, text);
        canvas.restoreToCount(save);
    }

    // Only the artwork is bounded. The legend and accessibility text always use the full count.
    static int visibleCopies(String currency, CashBreakdown.Piece piece, int index) {
        if ("CNY".equals(currency)) {
            // Only hundreds can exceed the limit. Change includes up to four identical coins.
            return (int) Math.min(piece.count, MAX_YUAN_NOTES);
        }
        int limit = piece.coin ? 3 : index == 0 ? 4 : 2;
        return (int) Math.min(piece.count, limit);
    }

    private void drawNotes(Canvas c, Page page, float offset, float entry, float extra,
                           float reveal, float viewport) {
        if (page.notes == 0) return;
        CashBreakdown.Piece leading = page.pieces.get(0);
        boolean change = page.notes < page.pieces.size();
        boolean single = page.notes == 1 && !change;
        int layers = page.layers[0];
        float x = change ? 474 : 500;
        float y = (single ? 211 : 182) + extra * (single ? .50f : .41f);
        float light = Math.min(1, Math.max(0, 1.6f * Math.abs(offset) + (1 - entry)));
        // Open longer stacks towards both sides without reducing the size of the notes.
        float spread = 55;
        if (layers > 4) {
            spread += Math.min(184, (layers - 4) * 24);
            x += .5f * spread * Math.min(1, (layers - 4) / 5f);
        }
        // As the drawer descends, spread the pile vertically and use the freed width for larger notes.
        spread += (Math.min(spread, 116) - spread) * reveal;
        float fan = layers == 1 ? 0 : spread;
        x += (CENTER + fan * .5f - x) * reveal;
        float base = single ? 657 : 595;
        float maxWidth = (viewport - 60 - fan) / 1.09f;
        float width = Math.min(base + extra * .96f, maxWidth);
        float stagger = Math.min(.044f, .42f / Math.max(1, layers - 1));
        for (int i = layers - 1; i >= 0; i--) {
            float depth = layers == 1 ? 0 : i / (float) (layers - 1);
            float drop = arrival(entry, i * stagger);
            float angle = (layers == 1 && single ? -3 : 5.4f) - depth * 13;
            if (layers > 10) angle += i < 10 ? -2.5f : 2.5f;
            art.draw(c, leading, x - depth * spread - offset * 52 * depth,
                    y + (.5f - depth) * Math.min(extra * .31f, (layers - 1) * 39) - depth * 8
                            - drop * 35, width, angle - drop * 11, sprite, i == 0 ? light : 0);
        }
        int additional = page.notes - 1;
        for (int i = 0; i < additional; i++) {
            CashBreakdown.Piece piece = page.pieces.get(i + 1);
            float position = additional == 1 ? .5f : i / (float) (additional - 1);
            float drop = arrival(entry, .12f + .04f * i);
            float span = Math.min(386, 116 + additional * 60);
            float center = (change ? 374 : 456) + (position - .5f) * span;
            float w = additional < 3 ? 346 : additional == 3 ? 280 : additional == 4 ? 229 : 202;
            w *= 1 + Math.min(.52f, extra * .0017f);
            float clearance = w * .56f + 25 + (page.layers[i + 1] - 1) * 14;
            center = Math.max(center, CENTER - viewport / 2 + clearance);
            float rotation = -9 + position * 12;
            for (int copy = page.layers[i + 1] - 1; copy >= 0; copy--) {
                art.draw(c, piece, center - copy * 14 + offset * 42,
                        306 + extra * (change ? .63f : .68f) + position * 14 - copy * 7 - drop * 98,
                        w, rotation - 5 * copy + drop * 14, sprite, copy == 0 ? light : 0);
            }
        }
    }

    private void drawCoins(Canvas c, Page page, float offset, float entry, float extra,
                           float reveal, float viewport) {
        int n = page.pieces.size() - page.notes;
        boolean alone = page.notes == 0;
        for (int i = 0; i < n; i++) {
            CashBreakdown.Piece piece = page.pieces.get(i + page.notes);
            float position = n == 1 ? .5f : i / (float) (n - 1);
            float arc = 4 * position * (1 - position);
            float spread = alone ? Math.min(590, 163 * (n - 1)) : Math.min(345, 95 * (n - 1));
            float size = alone ? Math.max(152, 292 - n * 22) : Math.max(94, 155 - n * 10);
            size *= 1 + Math.min(n >= 4 ? .42f : .66f, extra * .0023f);
            if (alone && n == 1) size = Math.min(size, (viewport - 80) / (1 + .41f * (page.layers[i] - 1)));
            float diameter = size * (1.08f - .21f * position);
            float x = (alone ? CENTER : page.notes == 1 ? 631 : 720)
                    + (position - .5f) * spread;
            if (!alone) {
                float right = CENTER + viewport * .5f - 25 - diameter * .75f;
                x = Math.min(right, x + (35 + (position - .5f) * 42) * reveal);
            }
            float y = alone ? 186 + arc * 53 : 309 + arc * 32;
            y += extra * (alone ? .52f : .74f);
            float drop = arrival(entry, .24f + i * .04f);
            if (n == 1) y += alone ? 20 : 14;
            int copies = page.layers[i + page.notes];
            float spacing = n == 1 && alone ? .28f : copies == 4 ? .15f : .085f;
            float center = (n == 1 && alone) || copies == 4 ? (copies - 1) * .5f : 0;
            for (int j = copies - 1; j >= 0; j--) {
                art.draw(c, piece, x + offset * (72 + 10 * i) + (center - j) * diameter * spacing,
                        y - drop * 160 - j * diameter * .07f,
                        diameter, (position - .5f) * 19 + 53 * offset - 58 * drop - j * 11, sprite);
            }
        }
    }

    // Stagger the landing by depth. Each object stops moving before the entry animator ends.
    private static float arrival(float time, float delay) {
        float t = Math.max(0, Math.min(1, (time - delay) / .52f));
        return (1 - t) * (1 - t) * (1 - 2.8f * t);
    }

    private void drawLegend(Canvas c, Page page, float labels) {
        int end = page.pieces.size() + (page.remainder.isEmpty() ? 0 : 1);
        boolean twoRows = page.split < end;
        if (labels < 1) drawRows(c, page, end, twoRows, false, 1 - labels);
        if (labels > 0) drawRows(c, page, end, twoRows, true, labels);
    }

    private void drawRows(Canvas c, Page page, int end, boolean twoRows, boolean spelled, float opacity) {
        int alpha = Math.round(255 * opacity);
        sprite.setAlpha(alpha);
        font(twoRows ? 34 : 39, medium, secondary);
        text.setAlpha(alpha);
        text.setTextAlign(Paint.Align.LEFT);
        legendLine(c, page, 0, page.split, twoRows ? 452 : 475, spelled);
        if (twoRows) legendLine(c, page, page.split, end, 505, spelled);
        sprite.setAlpha(255);
    }

    private void legendLine(Canvas c, Page page, int start, int end, float y, boolean spelled) {
        float gap = 28, width = -gap;
        for (int i = start; i < end; i++) {
            width += gap;
            if (i == page.pieces.size()) width += text.measureText(page.remainder);
            else width += faceWidth(page.pieces.get(i), spelled) + text.measureText(page.counts[i]);
        }
        if (width <= 0) return;
        float x = CENTER - width * .5f;
        float baseline = y + .35f * text.getTextSize();
        int save = c.save();
        float scale = Math.min(1, 900 / width);
        c.scale(scale, scale, CENTER, y);
        for (int i = start; i < end; i++) {
            if (i == page.pieces.size()) {
                c.drawText(page.remainder, x, baseline, text);
                break;
            }
            CashBreakdown.Piece piece = page.pieces.get(i);
            float face = faceWidth(piece, spelled);
            if (spelled) c.drawText(piece.label, x, baseline, text);
            else art.draw(c, piece, x + (face - 9) * .5f, y, face - 9, piece.coin ? 0 : -5, sprite);
            x += face;
            c.drawText(page.counts[i], x, baseline, text);
            x += text.measureText(page.counts[i]) + gap;
        }
        c.restoreToCount(save);
    }

    private float faceWidth(CashBreakdown.Piece piece, boolean spelled) {
        return spelled ? text.measureText(piece.label) + 8 : piece.coin ? 50 : 84;
    }

    private void drawAmount(Canvas c, Page page) {
        float left = CENTER - page.amountWidth / 2;
        float baseline = 633;
        int save = c.save();
        float scale = Math.min(1, 901 / page.amountWidth);
        c.scale(scale, Math.max(.65f, scale), CENTER, baseline - 45);
        text.setTextAlign(Paint.Align.LEFT);
        font(66, fraction, secondary);
        c.drawText(symbol, left, baseline, text);
        font(AMOUNT_SIZE, number, ink);
        c.drawText(page.integer, left + page.symbolWidth, baseline, text);
        font(88, fraction, ink);
        c.drawText(page.decimal, left + page.symbolWidth + page.integerWidth, baseline, text);
        c.restoreToCount(save);
    }

    private void font(float size, Typeface typeface, int color) {
        text.setTypeface(typeface);
        text.setTextSize(size);
        text.setColor(color);
    }
}
