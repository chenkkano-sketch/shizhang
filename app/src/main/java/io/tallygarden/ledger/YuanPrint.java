package io.tallygarden.ledger;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Decorative ink for the 600 × 286 illustrated notes. One cached print per denomination. */
final class YuanPrint {
    private static final String SERIAL = "AA0000000000";
    private static final int X = 160, Y = 74, W = 148, H = 76;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix motion = new Matrix();
    private final Bitmap digits;
    private final Path ribbon = new Path();
    private final Shader ink, glint;

    YuanPrint(Canvas c, Bitmap face, int pad, int value) {
        // Isolate the coloured numeral in the illustration, leaving the paper and outlines intact.
        int[] pixels = new int[W * H];
        face.getPixels(pixels, 0, W, pad + X, pad + Y, W, H);
        for (int i = 0; i < pixels.length; i++) {
            int coverage = Math.max(0, Math.min(255, (142 - Color.blue(pixels[i])) * 4));
            pixels[i] = coverage << 24;
        }
        digits = Bitmap.createBitmap(pixels, W, H, Bitmap.Config.ARGB_8888).extractAlpha();
        digits.setDensity(Bitmap.DENSITY_NONE);
        ink = new LinearGradient(0, 0, 6, 100,
                new int[]{0xff133f37, 0xff28815a, 0xff9dd77d, 0xfffff9ac, 0xffda9728, 0xff744310},
                new float[]{0, .20f, .32f, .39f, .56f, 1}, Shader.TileMode.CLAMP);
        glint = new LinearGradient(0, 0, 4, 96,
                new int[]{0xff4e215d, 0xff9168ba, 0xffffe5f5, 0xff783585, 0xff381437},
                null, Shader.TileMode.MIRROR);
        int color = value == 100 ? 0xffb13248 : value == 50 ? 0xff2b674c
                : value == 20 ? 0xff8a4430 : value == 10 ? 0xff294477 : 0xff54305f;
        ornaments(c, value, color);
        serial(c, value);
        if (value != 5) foil(c, value);
    }

    private void serial(Canvas c, int value) {
        paint.reset();
        paint.setAntiAlias(true);
        paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        paint.setTextSize(21);
        paint.setLetterSpacing(.095f);
        paint.setTextScaleX(110 / paint.measureText(SERIAL));
        paint.setColor(0xffbf2634);
        c.drawText(SERIAL, 0, 4, 16, 222, paint);
        paint.setColor(0xff262129);
        c.drawText(SERIAL, 4, SERIAL.length(), 16 + paint.measureText(SERIAL, 0, 4), 222, paint);
        if (value == 5) return;
        int save = c.save();
        c.rotate(-90, 578, 210);
        paint.setTextSize(18);
        paint.setColor(0xff284674);
        c.drawText(SERIAL, 578, 210, paint);
        c.restoreToCount(save);
    }

    private void ornaments(Canvas c, int value, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.15f);
        paint.setColor(0x83876c3c);
        for (int row = 0; row < 6; row++) {
            for (int i = 0; i < 6 - row; i++) {
                c.drawCircle(123 - 11 * i + (row % 2) * 4, 78 + row * 11, 1.35f, paint);
            }
        }
        // Light woven lines below the number. The simulated serial stays on clear paper.
        paint.setColor(color);
        paint.setAlpha(45);
        paint.setStrokeWidth(.7f);
        Path wave = new Path();
        for (int i = 0; i < 16; i++) {
            float y = 232 + 3 * i;
            wave.moveTo(0, y);
            wave.cubicTo(37, y - 17 + i, 85, y + 14 - i, 131, y);
        }
        c.drawPath(wave, paint);
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        if (value == 100) {
            paint.setShader(new LinearGradient(0, -11, 0, 3, 0xffc14a52, 0xffcf873b, Shader.TileMode.CLAMP));
            Path curl = new Path();
            curl.moveTo(0, 0);
            curl.lineTo(4, 0);
            curl.cubicTo(9, 0, 6, -11, 12, -11);
            curl.lineTo(15, -11);
            curl.lineTo(15, -7);
            curl.cubicTo(9, -7, 13, 4, 6, 4);
            curl.lineTo(0, 4);
            curl.close();
            int save = c.save();
            c.translate(22, 256);
            for (int i = 0; i < 3; i++) {
                c.drawPath(curl, paint);
                c.translate(17, i == 0 ? -4 : 4);
            }
            c.restoreToCount(save);
            paint.setShader(null);
            paint.setColor(color);
            for (int x = 559; x < 600; x += 24) {
                c.drawRoundRect(x - 14, 261, x + 3, 267, 2, 2, paint);
                c.drawRoundRect(x - 3, 248, x + 3, 267, 2, 2, paint);
            }
            c.drawCircle(524, 255, 3.8f, paint);
        } else {
            paint.setTypeface(Typeface.create("serif", Typeface.BOLD));
            paint.setTextSize(38);
            c.drawText(Integer.toString(value), 17, 264, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.6f);
            int save = c.save();
            for (int i = 0; i < 8; i++) {
                c.drawOval(84, 233, 94, 247, paint);
                c.rotate(45, 89, 251);
            }
            c.drawCircle(89, 251, 6, paint);
            c.restoreToCount(save);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(565, 251, 4, paint);
            c.drawCircle(580, 264, 4, paint);
        }
    }

    private void foil(Canvas c, int value) {
        int left = value == 100 ? 526 : 530;
        int right = left + (value == 100 ? 14 : 10);
        // Leave the wider top-right values clear of the ribbon.
        int start = value == 100 ? 0 : 1;
        for (int i = start; i < 5; i++) {
            int y = 20 + 47 * i;
            ribbon.addRect(left, y, right, y + 23, Path.Direction.CW);
        }
        paint.setShader(new LinearGradient(left, 0, right, 2,
                new int[]{0xff481a46, 0xff842b65, 0xff4d154d, 0xff311333}, null, Shader.TileMode.CLAMP));
        paint.setAlpha(228);
        c.drawPath(ribbon, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.9f);
        paint.setColor(0x77ffc3eb);
        for (int i = start; i < 5; i++) c.drawCircle((left + right) / 2f, 31 + 47 * i, 3.6f, paint);
    }

    // Only the two small shiny areas move. No new bitmaps, paths or shaders during a drag.
    void reflect(Canvas c, float light) {
        paint.setStyle(Paint.Style.FILL);
        paint.setFilterBitmap(true);
        paint.setAlpha(Math.round(176 * Math.min(1, light * 1.8f)));
        motion.setTranslate(0, -53 + 65 * light);
        ink.setLocalMatrix(motion);
        paint.setShader(ink);
        c.drawBitmap(digits, X, Y, paint);
        if (!ribbon.isEmpty()) {
            motion.setTranslate(526, 153 * light);
            glint.setLocalMatrix(motion);
            paint.setShader(glint);
            c.drawPath(ribbon, paint);
        }
    }
}
