package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Map;

/** Optional overlays shared by card previews, editor swatches and the wallet. */
final class CardDecoration {
    private CardDecoration() {}

    static void drawChip(Canvas canvas, String id, RectF bounds) {
        if (id == null || bounds == null || bounds.isEmpty()) return;
        Chip chip;
        switch (id) {
            case "gold": chip = Chip.GOLD; break;
            case "silver": chip = Chip.SILVER; break;
            case "rose": chip = Chip.ROSE; break;
            case "black": chip = Chip.BLACK; break;
            default: return;
        }
        int save = center(canvas, bounds, 52, 40);
        chip.draw(canvas);
        canvas.restoreToCount(save);
    }

    static void drawNetwork(Context context, Canvas canvas, String id, RectF bounds) {
        if (id == null || bounds == null || bounds.isEmpty()) return;
        Bitmap logo = Logos.get(context, id);
        if (logo == null) return;
        int save = center(canvas, bounds, logo.getWidth(), logo.getHeight());
        canvas.drawBitmap(logo, Logos.IDENTITY, Logos.FILTER);
        canvas.restoreToCount(save);
    }

    private static int center(Canvas canvas, RectF bounds, float width, float height) {
        int save = canvas.save();
        float scale = Math.min(bounds.width() / width, bounds.height() / height);
        canvas.translate(bounds.centerX() - width * scale / 2, bounds.centerY() - height * scale / 2);
        canvas.scale(scale, scale);
        return save;
    }

    private enum Chip {
        GOLD(0xff795021, 0xffd7a949, 0xffffe398, 0xfffff9d8, 0xff70431b),
        SILVER(0xff626976, 0xff9fa7b2, 0xffe5e8ec, 0xffffffff, 0xff505462),
        ROSE(0xff864b3b, 0xffda8e72, 0xffffc6af, 0xffffefe5, 0xff743c32),
        BLACK(0xff0e1015, 0xff252934, 0xff535d6a, 0xff9199a4, 0xff0d1016);

        private final Paint metal = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tracks = new Path();
        private final int groove;

        Chip(int dark, int mid, int light, int shine, int groove) {
            this.groove = groove;
            metal.setShader(new LinearGradient(4, 0, 48, 40,
                    new int[]{dark, light, shine, light, mid, light, shine, dark},
                    new float[]{0, .14f, .29f, .34f, .57f, .75f, .85f, 1}, Shader.TileMode.CLAMP));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        static {
            GOLD.tracks.addRoundRect(15, 7, 37, 33, 5, 5, Path.Direction.CW);
            GOLD.line(10, 1, 18, 7.5f);
            GOLD.line(42, 1, 34, 7.5f);
            GOLD.line(10, 39, 18, 32.5f);
            GOLD.line(42, 39, 34, 32.5f);
            GOLD.contacts(15);

            // The silver contacts curve around two open channels.
            for (int side : new int[]{1, -1}) {
                float edge = 26 - side * 25, inner = 26 - side * 10;
                SILVER.tracks.moveTo(26 - side * 17, 1);
                SILVER.tracks.cubicTo(inner, 5, inner, 11, inner - side * 4, 14);
                SILVER.tracks.lineTo(edge, 14);
                SILVER.tracks.moveTo(inner - side * 4, 14);
                SILVER.tracks.cubicTo(inner + side * 1.5f, 16, inner + side * 1.5f, 24, inner - side * 4, 26);
                SILVER.tracks.lineTo(edge, 26);
                SILVER.tracks.moveTo(inner - side * 4, 26);
                SILVER.tracks.cubicTo(inner, 29, inner, 35, 26 - side * 17, 39);
            }
            SILVER.line(19, 6, 33, 6);
            SILVER.line(19, 34, 33, 34);

            ROSE.tracks.moveTo(20, 9);
            ROSE.tracks.lineTo(32, 9);
            ROSE.tracks.lineTo(38, 15);
            ROSE.tracks.lineTo(38, 25);
            ROSE.tracks.lineTo(32, 31);
            ROSE.tracks.lineTo(20, 31);
            ROSE.tracks.lineTo(14, 25);
            ROSE.tracks.lineTo(14, 15);
            ROSE.tracks.close();
            for (int x : new int[]{20, 32}) {
                ROSE.line(x, 1, x, 9);
                ROSE.line(x, 31, x, 39);
            }
            ROSE.contacts(15);

            BLACK.tracks.addRoundRect(17, 6, 35, 34, 3, 3, Path.Direction.CW);
            BLACK.contacts(17);
            for (int x : new int[]{9, 43}) {
                BLACK.line(x, 1, x, 14);
                BLACK.line(x, 26, x, 39);
            }
        }

        private void contacts(float end) {
            line(1, 14, end, 14);
            line(1, 26, end, 26);
            line(52 - end, 14, 51, 14);
            line(52 - end, 26, 51, 26);
        }

        private void line(float x, float y, float toX, float toY) {
            tracks.moveTo(x, y);
            tracks.lineTo(toX, toY);
        }

        private void draw(Canvas canvas) {
            stroke.setStrokeWidth(1.6f);
            stroke.setColor(0x84080e19);
            canvas.drawRoundRect(1, 1, 51, 39, 6, 6, stroke);
            canvas.drawRoundRect(1, 1, 51, 39, 6, 6, metal);
            stroke.setColor(this == BLACK ? 0xc2e4ebf5 : 0xa8ffffff);
            stroke.setStrokeWidth(.75f);
            canvas.drawRoundRect(1.6f, 1.6f, 50.4f, 38.4f, 5.4f, 5.4f, stroke);
            // A lit edge along the channels suggests recesses in the contact plate.
            stroke.setStrokeWidth(this == BLACK ? 2.1f : 1.7f);
            canvas.translate(.15f, .34f);
            canvas.drawPath(tracks, stroke);
            canvas.translate(-.15f, -.34f);
            stroke.setColor(groove);
            stroke.setStrokeWidth(1.06f);
            canvas.drawPath(tracks, stroke);
        }
    }

    private static final class Logos {
        // This drawBitmap overload leaves density handling entirely to the caller's transform.
        private static final Matrix IDENTITY = new Matrix();
        private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);
        private static final Map<String, Bitmap> CACHE = new HashMap<>(5);

        static synchronized Bitmap get(Context context, String id) {
            Bitmap logo = CACHE.get(id);
            if (logo != null) return logo;
            switch (id) {
                case "unionpay": logo = vector(context, R.drawable.card_unionpay, 384, 240); break;
                case "jcb": logo = vector(context, R.drawable.card_jcb, 292, 220); break;
                case "amex": logo = vector(context, R.drawable.card_amex, 384, 140); break;
                case "mastercard": logo = ReferenceAssets.brand(context, "mastercard_mark"); break;
                case "visa": logo = outlinedVisa(context); break;
                default: return null;
            }
            if (logo != null) CACHE.put(id, logo);
            return logo;
        }

        private static Bitmap vector(Context context, int resource, int width, int height) {
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Drawable mark = context.getDrawable(resource);
            mark.setBounds(0, 0, width, height);
            mark.draw(new Canvas(bitmap));
            return bitmap;
        }

        // The white keyline follows the letters, so both dark and pale prints stay legible.
        private static Bitmap outlinedVisa(Context context) {
            Bitmap letters = ReferenceAssets.brand(context, "visa_mark");
            if (letters == null) return null;
            int inset = Math.round(letters.getWidth() * .016f);
            Bitmap logo = Bitmap.createBitmap(letters.getWidth() + inset * 2,
                    letters.getHeight() + inset * 2, Bitmap.Config.ARGB_8888);
            Canvas target = new Canvas(logo);
            RectF area = new RectF(0, 0, letters.getWidth(), letters.getHeight());
            for (int i = 0; i < 12; i++) {
                double angle = i * Math.PI / 6;
                area.offsetTo(inset + inset * (float) Math.cos(angle), inset + inset * (float) Math.sin(angle));
                target.drawBitmap(letters, null, area, FILTER);
            }
            Paint ink = new Paint(Paint.FILTER_BITMAP_FLAG);
            ink.setColorFilter(new PorterDuffColorFilter(0xff14348f, PorterDuff.Mode.SRC_IN));
            area.offsetTo(inset, inset);
            target.drawBitmap(letters, null, area, ink);
            return logo;
        }
    }
}
