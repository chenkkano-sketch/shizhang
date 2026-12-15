package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Full-bleed artwork in 360 × 226 print units, rasterized once at the requested resolution. */
final class PatternArtwork {
    private final Canvas canvas;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    private PatternArtwork(Canvas canvas) {
        this.canvas = canvas;
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    static void draw(Context context, Canvas canvas, CardFace face) {
        PatternArtwork art = new PatternArtwork(canvas);
        switch (face) {
            case CMB_SUN: case CMB_BLUE: art.sunflower(face == CardFace.CMB_BLUE); break;
            case COMM_WAVE: art.pacific(); break;
            case SIMPLE: art.rose(); break;
            case DBS: art.skyline(); break;
            case PREFERRED: art.sapphire(); break;
            case RESERVE: art.facets(); break;
            case VENTURE: art.midnight(); break;
            case SAVOR: art.copper(); break;
            case SILVER: art.silver(); break;
            case WECHAT: case ALIPAY: art.payment(context, face == CardFace.WECHAT); break;
            default: throw new IllegalArgumentException("Missing pattern for " + face);
        }
    }

    private static Shader blend(float x, float y, float endX, float endY, int... colors) {
        return new LinearGradient(x, y, endX, endY, colors, null, Shader.TileMode.CLAMP);
    }

    private static Shader glow(float x, float y, float radius, int... colors) {
        return new RadialGradient(x, y, radius, colors, null, Shader.TileMode.CLAMP);
    }

    private void fill(Shader shader) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shader);
        canvas.drawRect(0, 0, 360, 226, paint);
    }

    private void stroke(float width, Shader shader) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setShader(shader);
    }

    private void sunflower(boolean silver) {
        final float x = 249, y = 90;
        fill(silver
                ? glow(x, y, 280, 0xff1486c1, 0xff0062a5, 0xff003879, 0xff051e58)
                : glow(x, y, 280, 0xfffe8730, 0xffdb231e, 0xffae061c, 0xff720321));
        Shader foil = silver
                ? blend(181, 21, 322, 151, 0xff80c3ed, 0xfff5fbff, 0xff81d5ec, 0xfff1dafa, 0xfff5ffff, 0xff6cb0ed)
                : blend(188, 24, 324, 138, 0xffde802b, 0xffffe693, 0xffffb336, 0xfffff2a7, 0xfff5a137);

        // Alternating curved petals and radial dots, all under the same sweep of foil.
        Path petals = new Path();
        Path dots = new Path();
        for (int i = 0; i < 48; i++) {
            double a = Math.PI * i / 24;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            float length = i % 2 == 0 ? 84 : 72;
            float tipX = x + dx * length - dy * 7, tipY = y + dy * length + dx * 7;
            petals.moveTo(x + dx * 41, y + dy * 41);
            petals.cubicTo(x + dx * 47 + dy * 6, y + dy * 47 - dx * 6,
                    x + dx * 63 + dy * 4, y + dy * 63 - dx * 4, tipX, tipY);
            petals.quadTo(x + dx * 61 - dy * 3, y + dy * 61 + dx * 3, x + dx * 41, y + dy * 41);
            petals.close();
            for (int j = 0; j < (silver ? 3 : 9); j++) {
                float r = length + 4 + j * 5;
                dots.addCircle(x + dx * r - dy * 8, y + dy * r + dx * 8, 1.35f - .12f * j, Path.Direction.CW);
            }
        }
        paint.setShader(foil);
        canvas.drawPath(petals, paint);
        paint.setAlpha(168);
        canvas.drawPath(dots, paint);
        paint.setAlpha(255);
        stroke(1.6f, foil);
        canvas.drawCircle(x, y, 38, paint);
        if (silver) {
            int save = canvas.save();
            canvas.rotate(-24, x, y);
            stroke(.92f, foil);
            for (int i = 1; i <= 3; i++) {
                float r = 37 * (float) Math.sin(i * Math.PI / 8);
                canvas.drawOval(x - r, y - 37, x + r, y + 37, paint);
                float h = (float) Math.sqrt(37 * 37 - r * r);
                canvas.drawLine(x - h, y - r, x + h, y - r, paint);
                canvas.drawLine(x - h, y + r, x + h, y + r, paint);
            }
            canvas.drawLine(x - 37, y, x + 37, y, paint);
            canvas.drawLine(x, y - 37, x, y + 37, paint);
            canvas.restoreToCount(save);
        } else {
            paint.setStyle(Paint.Style.FILL);
            // Golden-angle packing keeps the seed spacing uniform across the disc.
            for (int i = 0; i < 310; i++) {
                double a = i * 2.39996323;
                float r = 2 * (float) Math.sqrt(i);
                canvas.drawCircle(x + r * (float) Math.cos(a), y + r * (float) Math.sin(a), 1.34f, paint);
            }
        }
    }

    private void pacific() {
        fill(blend(80, 0, 86, 226, 0xff044d9c, 0xff1a97d3, 0xff005cac, 0xff042f78));
        fill(glow(247, 91, 163, 0xffdbffff, 0x875fd6ff, 0x005fd6ff));
        Path wave = new Path();
        // Two banks of whitecaps cross as they move towards the horizon.
        for (int bank = 0; bank < 2; bank++) {
            int save = canvas.save();
            if (bank != 0) canvas.scale(-1, 1, 180, 0);
            Shader foam = blend(12, 0, 361, 0, 0x80abf1ff, 0xe0ffffff, 0x62bfefff, 0xeaffffff);
            for (int i = 0; i < 35; i++) {
                float t = i / 34f;
                wave.rewind();
                wave.moveTo(-2, 65 + 109 * t);
                wave.cubicTo(123, 44 + 72 * t, 164, 150 - 96 * t, 242, 93 + 8 * t);
                wave.cubicTo(294, 55 + 79 * t, 325, 52 + 23 * t, 362, 68 + 91 * t);
                stroke(.42f + .9f * t * t * t, foam);
                paint.setAlpha(120 + Math.round(115 * t));
                canvas.drawPath(wave, paint);
            }
            canvas.restoreToCount(save);
        }
        paint.setAlpha(255);
        fill(glow(245, 93, 40, 0xffffffff, 0x72f4fffc, 0x00b7ecff));
    }

    private void rose() {
        fill(blend(25, 17, 330, 195, 0xffeae6f1, 0xfffaf8f6, 0xfffff6ef, 0xffeadddf));
        Path bloom = new Path();
        bloom.moveTo(215, 200);
        bloom.cubicTo(229, 163, 212, 119, 227, 88);
        bloom.cubicTo(197, 80, 210, 55, 192, 38);
        bloom.cubicTo(215, 39, 233, 48, 227, 59);
        bloom.cubicTo(220, 66, 216, 46, 237, 43);
        bloom.cubicTo(256, 41, 233, 54, 219, 43);
        bloom.cubicTo(228, 22, 274, 35, 247, 54);
        bloom.cubicTo(230, 65, 229, 69, 228, 77);
        bloom.cubicTo(238, 66, 250, 62, 263, 62);
        bloom.cubicTo(243, 74, 252, 90, 227, 88);
        bloom.moveTo(206, 44);
        bloom.cubicTo(208, 35, 218, 33, 228, 35);
        bloom.moveTo(229, 88);
        bloom.quadTo(240, 86, 246, 95);
        bloom.quadTo(235, 95, 229, 88);
        bloom.moveTo(220, 137);
        bloom.cubicTo(228, 119, 250, 111, 270, 114);
        bloom.cubicTo(251, 120, 256, 135, 227, 129);
        Shader foil = blend(193, 65, 263, 99, 0xff794788, 0xffb34d7e, 0xffd65751, 0xffc99432, 0xffa46b22);
        stroke(2.35f, foil);
        canvas.drawPath(bloom, paint);
        Path leaf = new Path();
        leaf.moveTo(221, 158);
        leaf.quadTo(212, 135, 184, 139);
        leaf.cubicTo(198, 142, 196, 158, 221, 158);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(leaf, paint);
    }

    private void skyline() {
        fill(blend(0, 65, 344, 165, 0xffa6acb7, 0xffd0d7e3, 0xfffafbff, 0xffc8d8e4, 0xff979faa));
        Path city = new Path();
        city.moveTo(-1, 111);
        city.lineTo(100, 111);
        city.arcTo(90, 71, 134, 115, 122, 296, false);
        city.lineTo(142, 111);
        city.quadTo(137, 106, 135, 98);
        city.quadTo(145, 98, 149, 102);
        city.lineTo(154, 94);
        city.lineTo(158, 102);
        city.lineTo(161, 77);
        city.quadTo(152, 75, 148, 68);
        city.quadTo(182, 72, 211, 68);
        city.quadTo(211, 74, 203, 77);
        city.lineTo(206, 111);
        city.lineTo(213, 111);
        city.lineTo(213, 88);
        city.lineTo(219, 88);
        city.lineTo(219, 82);
        city.lineTo(228, 82);
        city.lineTo(228, 111);
        city.lineTo(247, 111);
        city.lineTo(253, 98);
        city.cubicTo(244, 93, 245, 82, 254, 79);
        city.lineTo(255, 62);
        city.cubicTo(249, 59, 249, 51, 256, 50);
        city.lineTo(258, 26);
        city.lineTo(260, 50);
        city.cubicTo(267, 51, 267, 59, 261, 62);
        city.lineTo(262, 79);
        city.cubicTo(271, 82, 272, 93, 263, 98);
        city.lineTo(269, 111);
        city.lineTo(274, 111);
        city.lineTo(277, 67);
        city.lineTo(289, 61);
        city.lineTo(289, 81);
        city.lineTo(294, 79);
        city.lineTo(294, 58);
        city.lineTo(302, 46);
        city.lineTo(304, 32);
        city.lineTo(306, 46);
        city.lineTo(314, 58);
        city.lineTo(314, 74);
        city.lineTo(320, 72);
        city.lineTo(318, 38);
        city.lineTo(339, 35);
        city.lineTo(336, 73);
        city.lineTo(361, 77);
        city.moveTo(324, 43);
        city.lineTo(334, 41.5f);
        city.lineTo(333, 48);
        city.lineTo(325, 49);
        city.close();
        for (int x = 170; x <= 188; x += 18) {
            city.moveTo(x, 78);
            city.lineTo(x - 1, 111);
            city.lineTo(x + 8, 111);
            city.lineTo(x + 6, 78);
            city.close();
        }
        stroke(3.6f, blend(0, 70, 355, 70, 0x60ffffff, 0xffffffff, 0x70ffffff));
        canvas.drawPath(city, paint);
        Shader ink = blend(90, 76, 341, 72, 0xffbf1525, 0xffdf342b, 0xff513b67, 0xff183867, 0xff0d7486);
        stroke(1.7f, ink);
        canvas.drawPath(city, paint);
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * i / 12;
            canvas.drawCircle(112 + 22 * (float) Math.cos(a), 93 + 22 * (float) Math.sin(a), .82f, paint);
        }
        int save = canvas.save();
        canvas.scale(1, -.58f, 0, 115);
        paint.setAlpha(41);
        canvas.drawPath(city, paint);
        canvas.restoreToCount(save);
    }

    private void sapphire() {
        fill(blend(47, 24, 337, 208, 0xff01071f, 0xff03254f, 0xff0a72a5, 0xff042448, 0xff010619));
        Shader halo = glow(189, 109, 185, 0x7866eaff, 0x1600dcff, 0x0000dcff);
        Shader beam = glow(189, 109, 192, 0xffefffff, 0xff5aecff, 0x20a1edff);
        for (int i = 0; i < 2; i++) {
            stroke(i == 0 ? 4.3f : 1.28f, i == 0 ? halo : beam);
            canvas.drawLine(16, 227, 263, -1, paint);
            canvas.drawLine(116, 227, 297, -1, paint);
            canvas.drawLine(54, 227, 362, 48, paint);
        }
    }

    private void facets() {
        fill(glow(371, -27, 310, 0xffffeed6, 0xffaa9682, 0xff3e536f, 0xff0c1c36, 0xff04091a, 0xff010210));
        int save = canvas.save();
        canvas.rotate(-18, 273, 83);
        Path grid = new Path();
        for (int row = -10; row < 21; row++) {
            int y = row * 13;
            // Offset alternating rows so neighbouring facets share all three edges.
            for (float x = (row & 1) * 7.5f + 60; x < 430; x += 15) {
                grid.moveTo(x, y);
                grid.lineTo(x + 7.5f, y + 4);
                grid.lineTo(x + 15, y);
                grid.moveTo(x + 7.5f, y + 4);
                grid.lineTo(x + 7.5f, y + 13);
                grid.moveTo(x, y);
                grid.lineTo(x, y + 9);
                grid.lineTo(x + 7.5f, y + 13);
                grid.lineTo(x + 15, y + 9);
            }
        }
        stroke(.52f, glow(365, 6, 240, 0xe0fffada, 0x78dbe9ff, 0x00c8d6eb));
        canvas.drawPath(grid, paint);
        canvas.translate(.64f, .64f);
        stroke(.53f, glow(365, 6, 230, 0x70062233, 0x00062233));
        canvas.drawPath(grid, paint);
        canvas.restoreToCount(save);
    }

    private void midnight() {
        fill(blend(77, 175, 279, -63, 0xff031329, 0xff082c48, 0xff09496f, 0xff17759c));
        stroke(.57f, blend(74, 0, 340, 0, 0x00629dca, 0x30629dca, 0x85c2eaff));
        Path orbit = new Path();
        for (int i = 0; i < 38; i++) {
            orbit.moveTo(44, 183 + i * 1.2f);
            orbit.cubicTo(180, 64 + i * 2.7f, 271, 98 + i, 371, -28 + i * 1.5f);
        }
        canvas.drawPath(orbit, paint);
        fill(glow(287, 49, 106, 0x5844bcf9, 0x0044bcf9));
    }

    private void copper() {
        fill(blend(217, -12, 176, 244, 0xffa24422, 0xff872915, 0xffac3c21, 0xffcc7134));
        fill(glow(270, 42, 182, 0xb2ffbc7a, 0x30ffab49, 0x00ffab49));
        stroke(.55f, blend(164, 36, 351, 121, 0x00ffdeaa, 0x94ffd494, 0x24ffdeaa));
        for (int i = 1; i < 76; i++) canvas.drawCircle(276, 43, i * 2.1f, paint);
    }

    private void silver() {
        fill(blend(143, -12, 226, 211, 0xff45566c, 0xff8797a9, 0xffc4d0da, 0xff737f90, 0xff495569));
        fill(blend(167, 143, 281, 46, 0x26ffffff, 0x00ffffff, 0x72072037, 0x00ffffff, 0x50ffffff));
        stroke(.47f, blend(0, 0, 360, 0, 0x15ffffff, 0x56ffffff, 0x10ffffff));
        for (int y = -2; y < 265; y++) canvas.drawLine(0, y, 360, y - 39, paint);
    }

    // Keep the two 1.4.0 payment illustrations, including the watermark and wordmark.
    private void payment(Context context, boolean wechat) {
        Paint p = paint;
        p.setStrokeCap(Paint.Cap.BUTT);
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
}
