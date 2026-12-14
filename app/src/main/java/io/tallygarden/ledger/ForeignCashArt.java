package io.tallygarden.ledger;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;

import static io.tallygarden.ledger.OverviewPalette.shade;

/** Prints original illustrations into the overview's reusable face bitmaps. */
final class ForeignCashArt {
    private static final int BLUE = 0xff1f5099, TEAL = 0xff026b76, GREEN = 0xff23734f,
            RED = 0xffa72343, AMBER = 0xffbe831c, ORANGE = 0xffbf5627, BROWN = 0xff81462f,
            VIOLET = 0xff654398, GREY = 0xff51606c, PINE = 0xff325b47;
    private static final Typeface SERIF = Typeface.create("serif", Typeface.BOLD);

    // Art order follows cash_world.jpg, two engravings across by five down.
    private enum Design {
        USD("UNITED STATES", "DOLLARS", 100, TEAL, 50, PINE, 20, GREEN, 10, BROWN, 5, GREY, 2, PINE, 1, PINE),
        EUR("BCE · ECB · EZB", "EURO", 200, AMBER, 100, GREEN, 50, ORANGE, 20, BLUE, 10, RED, 5, GREY),
        GBP("BANK OF ENGLAND", "POUNDS", 50, RED, 20, VIOLET, 10, ORANGE, 5, TEAL),
        HKD("香 港", "港 元", 1000, AMBER, 500, BROWN, 100, RED, 50, GREEN, 20, BLUE, 10, VIOLET),
        TWD("中 央 銀 行", "新 臺 幣", 2000, VIOLET, 1000, BLUE, 500, BROWN, 200, GREEN, 100, RED),
        JPY("日 本 銀 行 券", "円", 10000, BROWN, 5000, VIOLET, 2000, GREEN, 1000, BLUE),
        KRW("한 국 은 행", "원", 50000, AMBER, 10000, GREEN, 5000, ORANGE, 1000, BLUE),
        CAD("C A N A D A", "DOLLARS", 100, BROWN, 50, RED, 20, GREEN, 10, VIOLET, 5, BLUE),
        TRY("TÜRKİYE", "TÜRK LİRASI", 200, VIOLET, 100, BLUE, 50, ORANGE, 20, GREEN, 10, RED, 5, VIOLET);

        final String title, unit;
        final int[] inks;

        Design(String title, String unit, int... inks) {
            this.title = title;
            this.unit = unit;
            this.inks = inks;
        }

        int ink(int value) {
            for (int i = 0; i < inks.length; i += 2) if (inks[i] == value) return inks[i + 1];
            return GREY;
        }
    }

    static void drawNote(Canvas canvas, Bitmap sheet, String currency, CashBreakdown.Piece piece) {
        Design design = Design.valueOf(currency);
        int value = piece.cents / 100;
        int ink = design.ink(value), dark = shade(ink, 12, 88), tint = shade(ink, 150, 228);
        int accent = ink == BLUE || ink == VIOLET || ink == TEAL ? 0xfff7cc99 : 0xffb2dfd7;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new LinearGradient(0, 0, 600, 90, new int[]{tint, 0xfffffbeb, accent, tint,
                0xfffef8ef, shade(ink, 178, 245), tint}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 600, 286, p);
        p.setShader(null);

        // Convert the line drawing to ink coverage, letting the tinted paper show between strokes.
        int x = design.ordinal() % 2 * sheet.getWidth() / 2;
        int y = design.ordinal() / 2 * sheet.getHeight() / 5;
        p.setColorFilter(new ColorMatrixColorFilter(new float[]{
                0, 0, 0, 0, Color.red(dark), 0, 0, 0, 0, Color.green(dark),
                0, 0, 0, 0, Color.blue(dark), -1, 0, 0, 0, 255}));
        canvas.drawBitmap(sheet, new Rect(x, y, x + sheet.getWidth() / 2, y + sheet.getHeight() / 5),
                new Rect(0, 0, 600, 286), p);
        p.setColorFilter(null);

        p.setStyle(Paint.Style.STROKE);
        p.setColor(ink);
        p.setAlpha(91);
        int save = canvas.save();
        for (int i = 0; i < 36; i++) {
            canvas.drawOval(46, 93, 188, 185, p);
            canvas.rotate(5, 117, 139);
        }
        canvas.restoreToCount(save);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setShader(new LinearGradient(200, 0, 218, 0, new int[]{ink, accent, 0xfffdf9dd, tint, dark},
                null, Shader.TileMode.CLAMP));
        for (int i = 19; i < 256; i += 37) canvas.drawRect(200, i, 218, i + 25, p);
        p.setShader(null);

        String digits = Integer.toString(value);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(SERIF);
        p.setColor(dark);
        fit(p, design.title, 18, 135);
        canvas.drawText(design.title, 117, 58, p);
        fit(p, digits, 103, 151);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5);
        p.setColor(0xfffffce9);
        canvas.drawText(digits, 117, 164, p);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 92, 0, 163, new int[]{dark, ink, dark}, null, Shader.TileMode.CLAMP));
        canvas.drawText(digits, 117, 164, p);
        p.setShader(null);
        p.setColor(dark);
        String unit = design == Design.USD && value == 1 ? "DOLLAR" : design.unit;
        fit(p, unit, 22, 140);
        canvas.drawText(unit, 117, 198, p);
        p.setTypeface(Typeface.MONOSPACE);
        String mark = currency + " · SPECIMEN";
        fit(p, mark, 14, 133);
        canvas.drawText(mark, 117, 233, p);
        p.setTypeface(SERIF);
        fit(p, digits, 52, 114);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6);
        canvas.drawText(digits, 519, 251, p);
        p.setColor(0xfffff7d8);
        p.setStyle(Paint.Style.FILL);
        canvas.drawText(digits, 519, 251, p);
    }

    private static void fit(Paint p, String text, float size, float width) {
        p.setTextSize(size);
        p.setTextScaleX(1);
        p.setTextScaleX(Math.min(1, width / p.measureText(text)));
    }

    private static final int SILVER = 0xffadb2ba, BRASS = 0xffdbab50, COPPER = 0xffc5825b;

    private static int metal(Design design, int cents) {
        switch (design) {
            case USD: return cents == 1 ? COPPER : SILVER;
            case EUR: return cents <= 5 ? COPPER : cents == 200 ? SILVER : BRASS;
            case GBP: return cents <= 2 ? COPPER : cents < 100 ? SILVER : BRASS;
            case CAD: return cents == 100 ? BRASS : SILVER;
            case HKD: return cents < 100 ? BRASS : SILVER;
            case TWD: return cents == 100 ? COPPER : cents == 5000 ? BRASS : SILVER;
            case JPY: return cents == 1000 ? COPPER : cents == 500 || cents == 50000 ? BRASS : SILVER;
            case KRW: return cents == 1000 ? COPPER : cents == 500 ? BRASS : SILVER;
            default: return cents == 50 ? SILVER : BRASS;
        }
    }

    static void drawCoin(Canvas canvas, String currency, CashBreakdown.Piece piece) {
        Design design = Design.valueOf(currency);
        int cents = piece.cents, rim = metal(design, cents);
        boolean twoTone = ((design == Design.EUR || design == Design.GBP) && cents >= 100)
                || (design == Design.TRY && cents >= 50) || (design == Design.CAD && cents == 200)
                || (design == Design.TWD && cents == 2000) || (design == Design.JPY && cents == 50000);
        int core = twoTone ? (rim == BRASS ? SILVER : BRASS) : rim;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int edge = shade(rim, 27, 65), glint = shade(rim, 194, 255);
        p.setShader(new SweepGradient(98, 95, new int[]{edge, rim, glint, edge, rim, glint, edge, rim, edge}, null));
        canvas.drawCircle(98, 98, 98, p);
        p.setShader(null);
        p.setColor(edge);
        canvas.drawCircle(98, 95, 90, p);
        p.setShader(new LinearGradient(32, 12, 169, 167, new int[]{rim, glint, rim,
                shade(rim, 64, 147), glint, rim}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(98, 95, 88, p);
        p.setShader(null);
        for (int i = 0; i < 72; i++) {
            double angle = Math.PI * i / 36;
            float x = 98 + (float) Math.cos(angle) * 82, y = 95 + (float) Math.sin(angle) * 82;
            p.setColor(edge);
            canvas.drawCircle(x, y + 1, 2, p);
            p.setColor(glint);
            canvas.drawCircle(x, y - 1, 2, p);
        }
        int low = shade(core, 26, 66), high = shade(core, 210, 255);
        p.setColor(twoTone ? edge : 0x58473929);
        canvas.drawCircle(98, 95, 73, p);
        p.setShader(new LinearGradient(63, 24, 136, 174, new int[]{shade(core, 64, 160), core, high,
                core, shade(core, 53, 135)}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(98, 96, 71, p);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        String digits = Integer.toString(cents >= 100 ? cents / 100 : cents);
        String unit = cents >= 100 ? design.unit : cents == 1 ? "CENT" : "CENTS";
        if (design == Design.GBP) {
            unit = cents >= 100 ? (cents == 100 ? "POUND" : "POUNDS") : (cents == 1 ? "PENNY" : "PENCE");
        } else if (design == Design.TRY) unit = cents < 100 ? "KURUŞ" : "LİRA";
        else if (design == Design.CAD && cents == 100) unit = "DOLLAR";
        emboss(canvas, p, digits, 94, 112, 116, low, high, core);
        emboss(canvas, p, unit, 21, 139, 84, low, high, core);
    }

    private static void emboss(Canvas canvas, Paint p, String text, int size, int y, int width,
            int low, int high, int metal) {
        fit(p, text, size, width);
        float bevel = size * .035f;
        p.setShader(null);
        p.setColor(low);
        canvas.drawText(text, 98 + bevel, y + bevel, p);
        p.setColor(high);
        canvas.drawText(text, 98 - bevel, y - bevel, p);
        p.setShader(new LinearGradient(98, y - size * .75f, 107, y, new int[]{low, metal, low},
                null, Shader.TileMode.CLAMP));
        canvas.drawText(text, 98, y, p);
    }
}
