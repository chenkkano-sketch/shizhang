package io.tallygarden.ledger;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.SparseArray;

/** One set of face textures shared by all visible dates. Never retains an activity or ledger data. */
final class CashArtwork {
    private static final int NOTE_WIDTH = 600, NOTE_HEIGHT = 286, COIN = 196;
    private static final int MARGIN = 34, RIM = 20;
    private static final RectF NOTE = new RectF(0, 0, NOTE_WIDTH, NOTE_HEIGHT);
    private static final RectF DISC = new RectF(0, 0, COIN, COIN);
    private static final RectF NOTE_PADDED = new RectF(-MARGIN, -MARGIN, NOTE_WIDTH + MARGIN, NOTE_HEIGHT + MARGIN);
    private static final RectF DISC_PADDED = new RectF(-RIM, -RIM, COIN + RIM, COIN + RIM);
    // Pixel bounds in cash_cny.jpg (notes) and cash_cny_coins.jpg (coins).
    private static Rect specimen(int cents) {
        switch (cents) {
            case 10000: return new Rect(25, 152, 612, 449);
            case 5000: return new Rect(641, 152, 1228, 449);
            case 2000: return new Rect(25, 493, 612, 788);
            case 1000: return new Rect(641, 493, 1228, 788);
            case 500: return new Rect(25, 835, 612, 1130);
            case 100: return new Rect(42, 30, 487, 484);
            case 50: return new Rect(539, 29, 985, 487);
            case 10: return new Rect(1039, 36, 1482, 487);
            case 5: return new Rect(37, 535, 477, 989);
            case 2: return new Rect(543, 536, 980, 989);
            case 1: return new Rect(1047, 537, 1486, 990);
            default: throw new IllegalArgumentException("Unknown CNY denomination " + cents);
        }
    }

    private final SparseArray<Bitmap> images = new SparseArray<>();
    private final SparseArray<YuanPrint> prints = new SparseArray<>();
    private final boolean yuan;
    private final String currency;
    private final Resources resources;
    private Bitmap sheet, coins;

    CashArtwork(Resources resources, String currency) {
        this.resources = resources;
        this.currency = currency;
        yuan = "CNY".equals(currency);
    }

    private Bitmap decode(int id, int sample) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        options.inSampleSize = sample;
        return BitmapFactory.decodeResource(resources, id, options);
    }

    // Bake shadows once in software, including on Android 8 where hardware shape shadows are limited.
    private Bitmap render(CashBreakdown.Piece piece) {
        RectF face = piece.coin ? DISC : NOTE;
        int pad = piece.coin ? RIM : MARGIN;
        Bitmap image = Bitmap.createBitmap((int) face.width() + pad * 2, (int) face.height() + pad * 2,
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(image);
        c.translate(pad, pad);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (piece.coin) {
            float r = COIN / 2f;
            p.setColor(yuan ? 0xff626268 : 0xff695745);
            p.setShadowLayer(10, 1, 5, 0x770f1019);
            c.drawCircle(r, r + 4, r, p);
            p.clearShadowLayer();
            if (yuan) {
                Path clip = new Path();
                clip.addCircle(r, r, r, Path.Direction.CW);
                c.clipPath(clip);
                // Half resolution still gives each 196 px disc over 215 px of detail.
                if (coins == null) coins = decode(R.raw.cash_cny_coins, 2);
                Rect src = specimen(piece.cents);
                src.set(src.left / 2, src.top / 2, src.right / 2, src.bottom / 2);
                c.drawBitmap(coins, src, face, p);
            } else {
                ForeignCashArt.drawCoin(c, currency, piece);
            }
        } else {
            p.setColor(0xfffffcf7);
            p.setShadowLayer(21, 1, 9, yuan ? 0x39362822 : 0x50362822);
            c.drawRect(-2, -2, NOTE_WIDTH + 2, NOTE_HEIGHT + 3, p);
            p.clearShadowLayer();
            if (sheet == null) sheet = decode(yuan ? R.raw.cash_cny : R.raw.cash_world, 1);
            if (yuan) {
                c.drawBitmap(sheet, specimen(piece.cents), NOTE, p);
                prints.put(piece.cents, new YuanPrint(c, image, pad, piece.cents / 100));
            } else {
                ForeignCashArt.drawNote(c, sheet, currency, piece);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setColor(Color.argb(80, 255, 255, 249));
            c.drawRect(face, p);
        }
        return image;
    }

    void draw(Canvas canvas, CashBreakdown.Piece piece, float x, float y, float width,
            float angle, Paint paint) {
        draw(canvas, piece, x, y, width, angle, paint, 0);
    }

    void draw(Canvas canvas, CashBreakdown.Piece piece, float x, float y, float width,
            float angle, Paint paint, float light) {
        Bitmap image = images.get(piece.cents);
        if (image == null) {
            image = render(piece);
            images.put(piece.cents, image);
        }
        RectF face = piece.coin ? DISC : NOTE;
        int save = canvas.save();
        canvas.translate(x, y);
        if (angle != 0) canvas.rotate(angle);
        float scale = width / face.width();
        canvas.scale(scale, scale);
        canvas.translate(-face.centerX(), -face.centerY());
        canvas.drawBitmap(image, null, piece.coin ? DISC_PADDED : NOTE_PADDED, paint);
        if (yuan && !piece.coin && light > 0) prints.get(piece.cents).reflect(canvas, light);
        canvas.restoreToCount(save);
    }
}
