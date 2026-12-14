package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;

/** The printed layer sits under the wallet's existing grain, light and peelable film. */
final class CardPrint {
    enum Mode { WALLET, OVERVIEW, SAMPLE }

    private static final LruCache<CardFace, Bitmap> PRINTS = new LruCache<CardFace, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(CardFace face, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private static Bitmap engraving;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect source = new Rect();
    private final RectF destination = new RectF();
    private final Bitmap image;
    private final CardFace face;
    private final Mode mode;
    private final Shader shade, stack;

    CardPrint(Context context, CardFace face, Mode mode) {
        this.face = face;
        this.mode = mode;
        Bitmap print = PRINTS.get(face);
        if (print == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false; // Crops use source pixels, independently of screen density.
            print = face.image == 0 ? payment(context, face)
                    : BitmapFactory.decodeResource(context.getResources(), face.image, options);
            if (print != null) PRINTS.put(face, print);
        }
        image = print;
        if (image != null) {
            int[] crop = face.crop;
            if (crop.length == 4) source.set(crop[0], crop[1], crop[2], crop[3]);
            else source.set(0, 0, image.getWidth(), image.getHeight());
        }
        boolean pale = face.pale();
        int[] stops = pale ? new int[]{0x00f6f8fc, 0x2ef6f8fc, 0xcff6f8fc, 0xe2f6f8fc}
                : new int[]{0x00060c1a, 0x28060c1a, 0xbb060c1a, 0xd8060c1a};
        if (face.issuer.equals("Capital One")) {
            // The product name is printed directly behind the first line of the readout.
            stops[2] = 0xfa060c1a;
        }
        Shader lower = new LinearGradient(0, 86, 0, 226, stops,
                new float[]{0, .17f, .33f, 1}, Shader.TileMode.CLAMP);
        if (face.rightMark() || face == CardFace.WORLD) {
            Shader corner = new RadialGradient(face == CardFace.WORLD ? 39 : 336, 197, 88,
                    new int[]{0xf0ffffff, 0xafffffff, 0}, new float[]{0, .41f, 1}, Shader.TileMode.CLAMP);
            shade = new ComposeShader(lower, corner, PorterDuff.Mode.DST_OUT);
        } else {
            shade = lower;
        }
        stack = new LinearGradient(0, 0, 360, 0, pale ? new int[]{0xfdf2f4fb, 0x88f2f4fb, 0xecf2f4fb}
                : new int[]{0xf00a1122, 0x7d0a1122, 0xbd0a1122}, new float[]{0, .65f, 1}, Shader.TileMode.CLAMP);
    }

    void draw(Canvas canvas, Path outline, float width, float height, float stacked) {
        if (image == null || width <= 0 || height <= 0) return;
        int save = canvas.save();
        canvas.clipPath(outline);
        canvas.scale(width / 360f, height / 226f);
        boolean payment = face.group == CardFace.Group.PAY;
        // In the fan, use a detail from the artwork behind the normal account header.
        // This keeps printed bank names and chips from running through the user's name.
        float fold = mode == Mode.OVERVIEW ? 1f : stacked;
        float h = Math.max(226f, width / height * 138f * fold);
        destination.set(-177 * fold, -h * .35f * fold, 360 + 29 * fold, h * (1 + .22f * fold));
        paint.setShader(null);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(image, source, destination, paint);
        if (mode != Mode.SAMPLE) {
            if (!payment && fold < 1f) {
                paint.setShader(shade);
                paint.setAlpha(Math.round((1 - fold) * 255));
                canvas.drawRect(0, 0, 360, 226, paint);
            }
            if (fold > 0f) {
                paint.setShader(stack);
                paint.setAlpha(Math.round(fold * (payment ? 154 : face.pale() ? 245 : 210)));
                canvas.drawRect(0, 0, 360, 226, paint);
            }
        }
        canvas.restoreToCount(save);
    }

    // Draw each digital wallet once at print resolution. No enlarged launcher icon or version banner.
    private static Bitmap payment(Context context, CardFace face) {
        boolean wechat = face == CardFace.WECHAT;
        Bitmap bitmap = Bitmap.createBitmap(900, 565, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(2.5f, 2.5f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colors = wechat ? new int[]{0xff00b569, 0xff008150, 0xff004738}
                : new int[]{0xff168bff, 0xff085ada, 0xff052883};
        p.setShader(new LinearGradient(80, -10, 156, 232, colors, null, Shader.TileMode.CLAMP));
        canvas.drawPaint(p);
        p.setShader(new RadialGradient(308, 48, 181, wechat ? 0xb481ffae : 0xc77adbff,
                Color.TRANSPARENT, Shader.TileMode.CLAMP));
        canvas.drawPaint(p);
        Path curve = new Path();
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.48f);
        for (int i = 0; i < 52; i++) {
            curve.rewind();
            if (wechat) {
                curve.addCircle(304 - i * 1.15f, 85 + i * .42f, 102 + i * 2.1f, Path.Direction.CW);
            } else {
                curve.moveTo(-8, 97 + 2.7f * i);
                curve.cubicTo(142, 189 - i * 2.2f, 187, 38 + i * 4.2f, 370, 118 + i * 1.8f);
            }
            p.setColor((42 - i / 2) << 24 | 0xffffff);
            canvas.drawPath(curve, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        if (wechat) {
            bubble(canvas, p, 245, 90, 55, false);
            bubble(canvas, p, 296, 129, 46, true);
        } else {
            p.setShader(new LinearGradient(238, 58, 323, 177,
                    new int[]{0xf0ffffff, 0xb8ffffff, 0x42ffffff}, null, Shader.TileMode.CLAMP));
            curve.rewind();
            curve.setFillType(Path.FillType.EVEN_ODD);
            curve.moveTo(260, 59);
            curve.lineTo(280, 59); curve.lineTo(280, 78); curve.lineTo(320, 78);
            curve.lineTo(320, 85); curve.lineTo(280, 85); curve.lineTo(280, 97);
            curve.lineTo(313, 97); curve.quadTo(309, 115, 299, 132);
            curve.quadTo(337, 146, 366, 150); curve.lineTo(366, 179);
            curve.quadTo(320, 161, 289, 145);
            curve.cubicTo(254, 190, 193, 177, 202, 143);
            curve.cubicTo(211, 111, 256, 121, 283, 128);
            curve.quadTo(290, 115, 292, 104);
            curve.lineTo(227, 104); curve.lineTo(227, 97); curve.lineTo(260, 97);
            curve.lineTo(260, 85); curve.lineTo(219, 85); curve.lineTo(219, 78);
            curve.lineTo(260, 78); curve.close();
            curve.moveTo(274, 138);
            curve.cubicTo(229, 116, 202, 137, 213, 153);
            curve.cubicTo(224, 169, 256, 161, 274, 138);
            curve.close();
            canvas.drawPath(curve, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setColor(0xccffffff);
        p.setTypeface(ReferenceAssets.numbers(context, 800));
        p.setLetterSpacing(.13f);
        p.setTextSize(10);
        canvas.drawText(wechat ? "WECHAT PAY" : "ALIPAY", 23, 91, p);
        return bitmap;
    }

    private static void bubble(Canvas canvas, Paint paint, float x, float y, float radius, boolean small) {
        int save = canvas.save();
        canvas.translate(x, y);
        canvas.scale(small ? -radius : radius, radius);
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.moveTo(-.58f, .66f);
        path.cubicTo(-1.42f, .17f, -1f, -.82f, 0, -.82f);
        path.cubicTo(1.35f, -.82f, 1.35f, .82f, 0, .82f);
        path.quadTo(-.20f, .82f, -.34f, .77f);
        path.lineTo(-.68f, .97f);
        path.close();
        path.addCircle(-.34f, -.18f, .098f, Path.Direction.CW);
        path.addCircle(.34f, -.18f, .098f, Path.Direction.CW);
        paint.setShader(new LinearGradient(0, -.83f, 0, .91f,
                small ? 0xe0ffffff : 0xa1e4ffcc, small ? 0x61d6fff2 : 0x32beffea, Shader.TileMode.CLAMP));
        canvas.drawPath(path, paint);
        canvas.restoreToCount(save);
    }

    /** Transparent foil shared by classic bank colours. Wallets and cash do not have a chip. */
    static Bitmap engraving() {
        if (engraving != null) return engraving;
        Bitmap bitmap = Bitmap.createBitmap(900, 565, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(2.5f, 2.5f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.48f);
        Path waves = new Path();
        for (int i = 0; i < 56; i++) {
            waves.moveTo(-12, 138 - i * 1.6f);
            waves.cubicTo(112, 2 + i * 3.7f, 236, 202 - i * 3.9f, 373, 18 + i * 2.15f);
        }
        p.setShader(new LinearGradient(48, 0, 345, 0, new int[]{0x10ffffff, 0x3effffff, 0x14ffffff},
                null, Shader.TileMode.CLAMP));
        canvas.drawPath(waves, p);
        canvas.translate(22, 68);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x550c0e20);
        canvas.drawRoundRect(-.8f, -.8f, 36.8f, 28.8f, 5.8f, 5.8f, p);
        p.setColor(Color.WHITE);
        p.setShader(new LinearGradient(2, 0, 32, 26, new int[]{0xffb48c50, 0xffeed698, 0xfffff4cf,
                0xffc9a86c, 0xffffe7ae}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(0, 0, 36, 28, 5, 5, p);
        p.setStyle(Paint.Style.STROKE);
        p.setShader(null);
        p.setColor(0xaa6a4d29);
        p.setStrokeWidth(.78f);
        canvas.drawRoundRect(10, 5, 26, 23, 4, 4, p);
        canvas.drawLines(new float[]{0, 9, 10, 9, 0, 18, 10, 18, 26, 9, 36, 9, 26, 18, 36, 18,
                7, 0, 13, 5, 29, 0, 23, 5, 7, 28, 13, 23, 29, 28, 23, 23}, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.7f);
        p.setColor(0xd9ffffff);
        for (int i = 0; i < 4; i++) {
            float radius = 6f + i * 3.6f;
            canvas.drawArc(39 - radius, 14 - radius, 39 + radius, 14 + radius, -35, 70, false, p);
        }
        return engraving = bitmap;
    }
}
