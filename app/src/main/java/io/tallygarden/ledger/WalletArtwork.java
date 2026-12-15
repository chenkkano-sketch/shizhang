package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

final class WalletArtwork {
    private WalletArtwork() {}

    private static final int[][] STORED_COLORS = {
            {0xffd8344b, 0xff8c1226}, {0xff403d46, 0xff15131a}, {0xff3a8dff, 0xff1556d4},
            {0xff2bc36b, 0xff0b8f45}, {0xff5566cc, 0xff27338a}, {0xffddf4ee, 0xffe6e0fa},
            {0xfffbe7de, 0xffe7e3fb}
    };
    private static final int[][] CARD_COLORS = {
            {0xffe26575, 0xffb82f44, 0xff901529}, {0xff6f6d73, 0xff34313a, 0xff18161d},
            {0xff83baff, 0xff3786ed, 0xff1862d6}, {0xff77d9a0, 0xff51bf81, 0xff35a268},
            {0xff929ee0, 0xff626dbf, 0xff3643a0}, {0xffe8f5ef, 0xffedf5f5, 0xffe9e4fa},
            {0xfffdefe8, 0xfff4f1f8, 0xffe8e5fa}, {0xffb0d3ed, 0xffb1c6dd, 0xff9babd2}
    };
    private static final int[][] STACK_COLORS = {null,
            {0xff7f7f83, 0xff606168, 0xff414047}, {0xff72b5fc, 0xff5f9be8, 0xff3d7ad6},
            {0xff70dba0, 0xff57c484, 0xff3bad69}, {0xff8a99df, 0xff6d7fc7, 0xff4e5fab},
            {0xffc2d8ef, 0xffc9dff5, 0xffb6caec}, {0xffc6cee4, 0xffccd9f3, 0xffbacde9}, null
    };
    private static final int[][] OVERLAPPED_COLORS = {
            {0xffe26575, 0xffbf3e51, 0xff901529}, {0xff706e76, 0xff46444c, 0xff1b1921},
            {0xff6faafc, 0xff3883ed, 0xff1459d1}, {0xff60d293, 0xff42bd77, 0xff239b55},
            {0xff7e8bd9, 0xff5663b7, 0xff303b98}, {0xffc6e2f1, 0xffc8ddef, 0xffb9caec},
            {0xffd4d8ea, 0xffccd8f0, 0xffb7c8eb}, null
    };
    private static final int[] DARK_STORE_FACE = {0xff66666d, 0xff4b4c53, 0xff3b3c46};
    private static final int[] DARK_STORE_STACK = {0xff6f7178, 0xff55565d, 0xff494a54};
    private static final int[] DARK_STORE_OVERLAP = {0xff6b6c73, 0xff494b53, 0xff40424b};

    static final class Palette {
        final int[] surface, stacked, overlapped;
        final boolean darkText, mistBlueFilm;

        Palette(int[] surface, int[] stacked, int[] overlapped, Boolean darkText) {
            this(surface, stacked, overlapped, darkText, false);
        }

        Palette(int[] surface, int[] stacked, int[] overlapped, Boolean darkText, boolean mistBlueFilm) {
            this.surface = surface;
            this.stacked = stacked;
            this.overlapped = overlapped;
            this.darkText = darkText == null ? Color.luminance(surface[1]) > .54f : darkText;
            this.mistBlueFilm = mistBlueFilm;
        }
    }

    static Palette palette(String name, String icon, int position, int first, Integer second, Boolean darkText) {
        return palette(name, icon, position, first, second, darkText, false);
    }

    static Palette printed(CardFace face) {
        return new Palette(new int[]{blend(face.tint, Color.WHITE, .24f), face.tint,
                blend(face.tint, Color.BLACK, .25f)}, null, null, face.pale());
    }

    static Palette palette(String name, String icon, int position, int first, Integer second,
                           Boolean darkText, boolean dark) {
        if (first == 0 && second == null) {
            int preset = legacyPalette(name, icon, position);
            return presetPalette(preset, darkText, dark);
        }
        int main = first == 0 ? second | 0xff000000 : first | 0xff000000;
        for (int index = 0; index < STORED_COLORS.length; index++) {
            if (main == STORED_COLORS[index][0] && (second == null || (second | 0xff000000) == STORED_COLORS[index][1])) {
                return presetPalette(index, darkText, dark);
            }
        }
        int tail = second == null ? Color.luminance(main) > .53f ? blend(main, 0xffd0dcfd, .64f)
                : blend(main, Color.BLACK, .24f) : second | 0xff000000;
        return new Palette(new int[]{blend(main, Color.WHITE, .27f), main, tail}, null, null, darkText);
    }

    private static Palette presetPalette(int preset, Boolean darkText, boolean dark) {
        if (dark && (preset == 5 || preset == 6)) {
            return new Palette(DARK_STORE_FACE, DARK_STORE_STACK, DARK_STORE_OVERLAP, false);
        }
        int[] face = CARD_COLORS[preset];
        int[] stack = STACK_COLORS[preset];
        int[] overlap = OVERLAPPED_COLORS[preset];
        if (dark && preset < 5) {
            face = shadeCard(face, preset == 0 ? .11f : .085f);
            stack = shadeCard(stack, .115f);
            overlap = shadeCard(overlap, .12f);
        }
        return new Palette(face, stack, overlap, darkText, !dark && (preset == 5 || preset == 6));
    }

    private static int[] shadeCard(int[] base, float amount) {
        if (base == null) return null;
        int[] shaded = new int[base.length];
        for (int index = 0; index < base.length; index++) {
            shaded[index] = blend(base[index], Color.BLACK, amount);
        }
        return shaded;
    }

    private static int legacyPalette(String name, String icon, int position) {
        if (name.contains("土耳其")) return 6;
        String brand = icon.toLowerCase(Locale.ROOT).replace(" ", "");
        if (brand.equals("cmb") || brand.contains("招商") || name.contains("招商")) return 0;
        if (brand.equals("icbc") || brand.contains("工行") || name.contains("工行") || name.contains("工商")) return 1;
        if (brand.equals("alipay") || brand.contains("支付宝") || name.contains("支付宝")) return 2;
        if (brand.equals("wechat") || brand.contains("微信") || name.contains("微信")) return 3;
        if (brand.equals("plasma") || name.toLowerCase(Locale.ROOT).contains("plasma")) return 4;
        if (brand.equals("appstore") || name.contains("美国") || name.contains("Apple")) return 5;
        if (name.contains("现金")) return 7;
        return Math.max(0, position) % CARD_COLORS.length;
    }

    private static int blend(int first, int second, float fraction) {
        return Color.rgb(Math.round(Color.red(first) + (Color.red(second) - Color.red(first)) * fraction),
                Math.round(Color.green(first) + (Color.green(second) - Color.green(first)) * fraction),
                Math.round(Color.blue(first) + (Color.blue(second) - Color.blue(first)) * fraction));
    }

    static Drawable accountIcon(Context context, Ledger.Account account, String fallbackName) {
        Bitmap image = accountImage(context, account);
        return image == null ? new TransactionEditor.AccountDrawable(context, fallbackName)
                : new TransactionEditor.AccountDrawable(fallbackName, image);
    }

    /** The badge belongs to the account. Changing the background or card title leaves it intact. */
    static ImageView cardBadge(Context context, String icon, String name, int side) {
        ImageView badge = new ImageView(context);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        boolean photo = icon.startsWith("content:");
        Bitmap image = photo ? accountPhoto(context, icon, side * 2)
                : ReferenceAssets.brand(context, icon, CardFace.brand(name));
        GradientDrawable rim = new GradientDrawable();
        rim.setColor(Color.WHITE);
        rim.setCornerRadius(side * .5f);
        badge.setBackground(rim);
        badge.setClipToOutline(true);
        int inset = photo && image != null ? 0 : Math.max(1, Math.round(side * .085f));
        badge.setPadding(inset, inset, inset, inset);
        badge.setScaleType(ImageView.ScaleType.FIT_XY);
        badge.setImageDrawable(new TransactionEditor.AccountDrawable(name, image));
        return badge;
    }

    static Bitmap accountImage(Context context, Ledger.Account account) {
        if (account == null || account.icon.isEmpty()) return null;
        return account.icon.startsWith("content:") ? accountPhoto(context, account.icon, 128)
                : ReferenceAssets.brand(context, account.icon);
    }

    static Bitmap accountPhoto(Context context, String icon, int target) {
        Uri source = Uri.parse(icon);
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), source),
                        (decoder, info, ignored) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                            int largest = Math.max(width, height);
                            if (largest > target) {
                                decoder.setTargetSize(Math.max(1, (int) ((long) width * target / largest)),
                                        Math.max(1, (int) ((long) height * target / largest)));
                            }
                        });
            } catch (IOException unavailable) {
                // Some document providers can stream a photo but cannot supply a seekable file.
            } catch (SecurityException | IllegalArgumentException denied) {
                return null;
            }
        }
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream data = context.getContentResolver().openInputStream(source)) {
                BitmapFactory.decodeStream(data, null, options);
            }
            options.inJustDecodeBounds = false;
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;
            options.inSampleSize = 1;
            int largest = Math.max(options.outWidth, options.outHeight);
            while (largest / options.inSampleSize > target * 2) options.inSampleSize *= 2;
            try (InputStream data = context.getContentResolver().openInputStream(source)) {
                return BitmapFactory.decodeStream(data, null, options);
            }
        } catch (IOException | SecurityException | IllegalArgumentException error) {
            return null;
        }
    }

    static void press(View view, boolean down) {
        view.animate().scaleX(down ? .955f : 1f).scaleY(down ? .955f : 1f)
                .setDuration(down ? 105 : 225)
                .setInterpolator(new PathInterpolator(.19f, .82f, .27f, 1f)).start();
    }

    static void pressCard(View view, boolean down) {
        view.animate().cancel();
        float scale = down ? .985f : 1f;
        float clock = animatorScale(view.getContext());
        view.animate().scaleX(scale).scaleY(scale).setStartDelay(down ? Math.round(98f / clock) : 0)
                .setDuration(Math.round((down ? 92f : 105f) / clock))
                .setInterpolator(new PathInterpolator(.21f, .55f, .32f, 1f)).start();
    }

    static float animatorScale(Context context) {
        float scale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return Math.max(.1f, scale);
    }

    static void shadow(View view, float radius, int trailingSpace, float elevation, int color) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View source, Outline outline) {
                outline.setRoundRect(0, 0, Math.max(0, source.getWidth() - trailingSpace), source.getHeight(), radius);
            }
        });
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(color);
            view.setOutlineSpotShadowColor(color);
        }
        view.setElevation(elevation);
    }

    static final class PullIndicator extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final Path arrow = new Path();
        private final boolean dark;
        private float sweep;

        PullIndicator(Context context, int size, int shadowSize) {
            super(context);
            dark = ThemeColors.dark(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setVisibility(INVISIBLE);
            WalletArtwork.shadow(this, size * .5f, 0, shadowSize, 0xff666d7b);
        }

        void update(float center, float scale, float sweep) {
            this.sweep = sweep;
            setVisibility(scale > .015f ? VISIBLE : INVISIBLE);
            if (scale <= .015f) return;
            setTranslationY(center - getHeight() * .5f);
            setScaleX(scale);
            setScaleY(scale);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float center = getWidth() * .5f;
            paint.setColor(dark ? 0xff303139 : 0xfffdfdfd);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(center, center, center, paint);
            float radius = center * .43f;
            arc.set(center - radius, center - radius, center + radius, center + radius);
            float start = -90f + sweep * 75f;
            float span = 52f + 221f * sweep;
            paint.setColor(dark ? 0xffe1e2e8 : 0xff313238);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(center * .105f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawArc(arc, start, span, false, paint);
            float radians = (float) Math.toRadians(start + span);
            float x = (float) Math.cos(radians), y = (float) Math.sin(radians);
            float endX = center + radius * x, endY = center + radius * y;
            float size = center * .19f;
            arrow.rewind();
            arrow.moveTo(endX - y * size, endY + x * size);
            arrow.lineTo(endX + x * size, endY + y * size);
            arrow.lineTo(endX - x * size, endY - y * size);
            arrow.close();
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(arrow, paint);
        }
    }

    static final class Icon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path();
        private final String glyph;
        private final int foreground;
        private final boolean glass;
        private final float iconFraction;
        private boolean alternate;
        private Shader shell, edge;

        Icon(Context context, String glyph, int foreground, float iconFraction, boolean glass) {
            super(context);
            this.glyph = glyph;
            this.foreground = foreground;
            this.glass = glass;
            this.iconFraction = iconFraction;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setAlternate(boolean alternate) {
            this.alternate = alternate;
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (!glass || w == 0 || h == 0) return;
            boolean dark = ThemeColors.dark(getContext());
            if (dark) {
                shell = new RadialGradient(w * .48f, h * .48f, Math.min(w, h) * .52f,
                        new int[]{0x05ffffff, 0x08ffffff, 0x32c0c6d6},
                        new float[]{0, .73f, 1}, Shader.TileMode.CLAMP);
                edge = new LinearGradient(0, 0, w * .35f, h,
                        new int[]{0x75e2e6f0, 0x1da1a8ba, 0x4f9fa7b8},
                        new float[]{0, .58f, 1}, Shader.TileMode.CLAMP);
            } else {
                shell = new RadialGradient(w * .48f, h * .48f, Math.min(w, h) * .53f,
                        new int[]{0xfff3f6fb, 0xfff4f6fa, 0xffffffff},
                        new float[]{0, .66f, .94f}, Shader.TileMode.CLAMP);
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (glass) {
                paint.setColor(Color.WHITE);
                paint.setShader(shell);
                paint.setStyle(Paint.Style.FILL);
                float radius = Math.min(w, h) / 2f;
                canvas.drawCircle(w / 2f, h / 2f, radius, paint);
                if (edge != null) {
                    float stroke = getResources().getDisplayMetrics().density * .7f;
                    paint.setShader(edge);
                    paint.setStrokeWidth(stroke);
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawCircle(w / 2f, h / 2f, radius - stroke / 2, paint);
                }
                paint.setShader(null);
            }
            float size = Math.min(w, h) * iconFraction;
            int save = canvas.save();
            canvas.translate((w - size) * .5f, (h - size) * .5f);
            canvas.scale(size / 24, size / 24);
            paint.setColor(foreground);
            paint.setStrokeWidth(2.15f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            switch (glyph) {
                case "settings":
                    line.rewind();
                    for (int tooth = 0; tooth < 8; tooth++) {
                        double angle = tooth * Math.PI / 4;
                        gearPoint(angle - .37, 8.3f, tooth == 0);
                        gearPoint(angle - .28, 8.3f, false);
                        gearPoint(angle - .19, 10.6f, false);
                        gearPoint(angle + .19, 10.6f, false);
                        gearPoint(angle + .28, 8.3f, false);
                        gearPoint(angle + .37, 8.3f, false);
                    }
                    line.close();
                    canvas.drawPath(line, paint);
                    canvas.drawCircle(12, 12, 3.65f, paint);
                    break;
                case "add":
                    canvas.drawLine(4, 12, 20, 12, paint);
                    canvas.drawLine(12, 4, 12, 20, paint);
                    break;
                case "card":
                    canvas.drawRoundRect(2.1f, 4.2f, 21.9f, 19.8f, 3.4f, 3.4f, paint);
                    canvas.drawLine(2.1f, 10, 21.9f, 10, paint);
                    canvas.drawPoint(6.3f, 15.6f, paint);
                    canvas.drawLine(10.8f, 15.6f, 14.2f, 15.6f, paint);
                    break;
                case "debt":
                    line.rewind();
                    line.moveTo(6.5f, 2.7f);
                    line.lineTo(13.2f, 2.7f);
                    line.lineTo(19.1f, 8.6f);
                    line.lineTo(19.1f, 19.6f);
                    line.quadTo(19.1f, 21.3f, 17.3f, 21.3f);
                    line.lineTo(6.5f, 21.3f);
                    line.quadTo(4.8f, 21.3f, 4.8f, 19.6f);
                    line.lineTo(4.8f, 4.4f);
                    line.quadTo(4.8f, 2.7f, 6.5f, 2.7f);
                    line.close();
                    line.moveTo(13.2f, 2.7f);
                    line.lineTo(13.2f, 8.6f);
                    line.lineTo(19.1f, 8.6f);
                    canvas.drawPath(line, paint);
                    canvas.drawLine(8.2f, 12.9f, 15.7f, 12.9f, paint);
                    canvas.drawLine(8.2f, 16.5f, 12.8f, 16.5f, paint);
                    break;
                case "info":
                    canvas.drawCircle(12, 12, 9.4f, paint);
                    canvas.drawPoint(12, 7.1f, paint);
                    canvas.drawLine(12, 11.2f, 12, 16.7f, paint);
                    break;
                case "eye":
                    line.rewind();
                    line.moveTo(2, 12);
                    line.cubicTo(8, 3.25f, 16, 3.25f, 22, 12);
                    line.cubicTo(16, 20.75f, 8, 20.75f, 2, 12);
                    line.close();
                    canvas.drawPath(line, paint);
                    canvas.drawCircle(12, 12, 2.7f, paint);
                    if (alternate) canvas.drawLine(3.5f, 21, 20.5f, 3, paint);
                    break;
                case "film":
                    line.rewind();
                    line.moveTo(21, 14);
                    line.lineTo(21, 5);
                    line.quadTo(21, 3, 19, 3);
                    line.lineTo(5, 3);
                    line.quadTo(3, 3, 3, 5);
                    line.lineTo(3, 19);
                    line.quadTo(3, 21, 5, 21);
                    line.lineTo(14, 21);
                    line.lineTo(21, 14);
                    line.lineTo(16.5f, 14);
                    line.quadTo(14, 14, 14, 16.5f);
                    line.lineTo(14, 21);
                    canvas.drawPath(line, paint);
                    break;
                case "forward":
                    canvas.drawLine(5, 8.5f, 12, 15.5f, paint);
                    canvas.drawLine(12, 15.5f, 19, 8.5f, paint);
                    break;
                case "back":
                    canvas.drawLine(4, 12, 21, 12, paint);
                    canvas.drawLine(4, 12, 9, 7, paint);
                    canvas.drawLine(4, 12, 9, 17, paint);
                    break;
                case "enough":
                    canvas.drawCircle(12, 12, 9.4f, paint);
                    canvas.drawLine(8.5f, 12, 11.3f, 14.8f, paint);
                    canvas.drawLine(11.3f, 14.8f, 16.2f, 9.5f, paint);
                    break;
                case "warning":
                    line.rewind();
                    line.moveTo(12, 3);
                    line.quadTo(13, 3, 14, 5);
                    line.lineTo(22, 19);
                    line.quadTo(23, 21, 21, 21);
                    line.lineTo(3, 21);
                    line.quadTo(1, 21, 2, 19);
                    line.lineTo(10, 5);
                    line.quadTo(11, 3, 12, 3);
                    line.close();
                    canvas.drawPath(line, paint);
                    canvas.drawLine(12, 9, 12, 13.4f, paint);
                    canvas.drawPoint(12, 17, paint);
                    break;
                case "due":
                    canvas.drawRoundRect(3, 5, 21, 21, 3, 3, paint);
                    canvas.drawLine(3, 11, 21, 11, paint);
                    canvas.drawLine(8, 3, 8, 8, paint);
                    canvas.drawLine(16, 3, 16, 8, paint);
                    canvas.drawCircle(12, 16, 1.15f, paint);
                    break;
                default:
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void gearPoint(double angle, float radius, boolean first) {
            float x = 12 + radius * (float) Math.cos(angle);
            float y = 12 + radius * (float) Math.sin(angle);
            if (first) line.moveTo(x, y);
            else line.lineTo(x, y);
        }
    }

    static final class Card extends View {
        private static final Bitmap GRAIN = satinGrain();

        private static Bitmap satinGrain() {
            // Fine, non-directional speckle for the polymer layer. Bake it once at screen resolution.
            int[] pixels = new int[96 * 96];
            java.util.Random noise = new java.util.Random(141);
            for (int i = 0; i < pixels.length; i++) {
                int value = noise.nextInt(12) - noise.nextInt(12);
                pixels[i] = Math.abs(value) << 24 | (value > 0 ? 0xffffff : 0x091324);
            }
            return Bitmap.createBitmap(pixels, 96, 96, Bitmap.Config.ARGB_8888);
        }

        private static final Bitmap PACKED_GRAIN = Bitmap.createBitmap(
                new int[]{0x07ffffff, 0x062a4574}, 2, 1, Bitmap.Config.ARGB_8888);
        private static final int[] FOCUSED_RED = {0xffe05467, 0xffb72e43, 0xff901024};
        private static final int[] MIST_BLUE = {
                0xffd4d9ec, 0xffd0d6e9, 0xffd7dff0, 0xffccd3e7, 0xffdde6f9, 0xffd8e2f4,
                0xffd2dcef, 0xffd8e4fa, 0xffcbd7ee, 0xffccd9f2, 0xffccdaf5, 0xffc6d4f3,
                0xffbdc9e7, 0xffd3dff9, 0xffc7d2f0, 0xffbdc9e8, 0xffc5d2f6, 0xffc3cff6
        };
        private static final float[] MIST_BLUE_STOPS = {
                0f, .085f, .171f, .236f, .295f, .321f, .363f, .415f, .473f,
                .517f, .615f, .684f, .717f, .750f, .774f, .808f, .846f, 1f
        };
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF card = new RectF();
        private final Path surface = new Path(), mistCover = new Path(), bevel = new Path();
        private Shader laminate, edgeLight, cutEdge;
        private float edgeUnit;
        private Palette palette;
        private final float corner;
        private final int tabSpace;
        private final boolean dark;
        private final BitmapShader grain = new BitmapShader(GRAIN, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        private final BitmapShader packedGrain = new BitmapShader(PACKED_GRAIN, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        private LinearGradient base, topLight, packedBase, packedReflection, overlapBase, mistBlue;
        private Shader focusedBase, upperReflection;
        private Film film;
        private CardPrint print;
        private CardFace face;
        private CardPrint.Mode mode;
        private boolean engraved;
        private String chip, network;
        private final RectF ornament = new RectF();
        private float compact, overlap, releasePhase = -1f;
        private boolean focusedShadow;

        Card(Context context, Palette palette, float corner, int tabSpace) {
            super(context);
            this.palette = palette;
            this.corner = corner;
            this.tabSpace = tabSpace;
            dark = ThemeColors.dark(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPalette(Palette updated) {
            palette = updated;
            updateColors(getWidth() - tabSpace, getHeight());
            invalidate();
        }

        void setPrint(CardFace design, CardPrint.Mode display) {
            if (face == design && mode == display) return;
            face = design;
            mode = display;
            print = design == null ? null : new CardPrint(this, design, display);
            invalidate();
        }

        void setFullPrint(boolean full) {
            setPrint(face, full ? CardPrint.Mode.WALLET : CardPrint.Mode.STACK);
        }

        void setDecorations(String chip, String network) {
            this.chip = chip;
            this.network = network;
            invalidate();
        }

        private void drawDecorations(Canvas canvas, float stack) {
            if (stack >= 1f || chip == null && network == null) return;
            float w = card.width(), h = card.height();
            float scale = Math.min(w / 360f, h / 226f);
            int save = stack > 0f ? canvas.saveLayerAlpha(card, Math.round(255 * (1 - stack))) : canvas.save();
            if (chip != null) {
                // The digital wallet wordmark occupies the left part of this row.
                float x = w * (face != null && face.group == CardFace.Group.PAY ? .32f : .06f);
                float y = h * .31f;
                ornament.set(x, y, x + 42 * scale, y + 32 * scale);
                CardDecoration.drawChip(canvas, chip, ornament);
            }
            if (network != null) {
                float right = w * .946f, bottom = h * .935f;
                ornament.set(right - 57 * scale, bottom - 36 * scale, right, bottom);
                CardDecoration.drawNetwork(getContext(), canvas, network, ornament);
            }
            canvas.restoreToCount(save);
        }

        void setClassicBank(String type) {
            boolean enabled = "储蓄卡".equals(type) || "借记卡".equals(type) || "信用卡".equals(type);
            if (engraved == enabled) return;
            engraved = enabled;
            invalidate();
        }

        void setFilm(Film film) {
            this.film = film;
        }

        void refreshFilm() {
            if (palette.mistBlueFilm) invalidate();
        }

        void setStackAppearance(float value, float overlapped) {
            if (compact == value && overlap == overlapped) return;
            compact = value;
            overlap = overlapped;
            invalidate();
        }

        void setReleasePhase(float phase) {
            if (releasePhase == phase) return;
            releasePhase = phase;
            invalidate();
        }

        void setFocusedShadow(boolean focused) {
            if (focusedShadow == focused) return;
            focusedShadow = focused;
            invalidate();
        }

        @Override protected void onSizeChanged(int width, int height, int oldW, int oldH) {
            int w = width - tabSpace;
            if (w <= 0 || height <= 0) return;
            card.set(.5f, .5f, w - .5f, height - .5f);
            float r = Math.min(corner, height * .5f);
            surface.rewind();
            surface.addRoundRect(card, r, r, Path.Direction.CW);
            // A shallow, asymmetrical bevel leaves a little more core visible along the lower edge.
            edgeUnit = Math.max(1f, Math.min(w / 330f, getResources().getDisplayMetrics().density));
            float u = edgeUnit;
            bevel.rewind();
            bevel.addRoundRect(u, u, w - u, height - 1.85f * u, r - u, r - u, Path.Direction.CW);
            cutEdge = new LinearGradient(0, 0, w * .08f, height,
                    new int[]{0x30242633, 0x170b1222, 0x40142334, 0x8d09111f},
                    new float[]{0, .34f, .84f, 1f}, Shader.TileMode.CLAMP);
            edgeLight = new LinearGradient(0, 0, w, height * .74f,
                    new int[]{0xe6fffffb, 0x50ffffff, 0xabfffaf0, 0x22dbeaff, 0x83f4faff, 0x46ffffff},
                    new float[]{0, .17f, .32f, .61f, .84f, 1}, Shader.TileMode.CLAMP);
            laminate = new LinearGradient(0, 0, w * .9f, w * .29f,
                    new int[]{0x08ffffff, 0x00ffffff, 0x19fffdf7, 0x03ffffff, 0x02091824, 0x0cffffff, 0x00ffffff},
                    new float[]{0, .12f, .30f, .36f, .55f, .82f, 1}, Shader.TileMode.CLAMP);
            topLight = new LinearGradient(0, 0, 0, height * .33f,
                    new int[]{0x20fff9fa, 0x0ffff9fa, 0x00fff9fa},
                    new float[]{0f, .46f, 1f}, Shader.TileMode.CLAMP);
            updateColors(w, height);
        }

        private void updateColors(int width, int height) {
            if (palette == null || width <= 0 || height <= 0) return;
            base = new LinearGradient(0, 0, width * .97f, height * .90f,
                    palette.surface, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            packedBase = palette.stacked == null ? null : new LinearGradient(0, 0, width, height * .15f,
                    palette.stacked, null, Shader.TileMode.CLAMP);
            overlapBase = palette.overlapped == null ? null : new LinearGradient(0, 0, width * .97f, height * .90f,
                    palette.overlapped, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            if (palette.mistBlueFilm) {
                float slope = .255f;
                float extent = width * 1.17f / (1f + slope * slope);
                mistBlue = new LinearGradient(0, 0, extent, extent * slope, MIST_BLUE, MIST_BLUE_STOPS,
                        Shader.TileMode.CLAMP);
            } else {
                mistBlue = null;
            }
            if (palette.surface == CARD_COLORS[0]) {
                focusedBase = new LinearGradient(0, 0, width * .97f, height * .90f,
                        FOCUSED_RED, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
                upperReflection = new RadialGradient(width * .20f, -height * .18f, height * .52f,
                        new int[]{0x46fff3f6, 0x16fff3f6, 0x00fff3f6},
                        new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP);
            } else {
                focusedBase = null;
                upperReflection = null;
            }
            packedReflection = createPackedReflection(width, height);
        }

        private LinearGradient createPackedReflection(float width, float height) {
            if (dark || packedBase == null) {
                return new LinearGradient(0, 0, width, height * .53f,
                        new int[]{0x08ffffff, 0x23ffffff, 0x00ffffff, 0x31ffffff, 0x02ffffff,
                                0x18ffffff, 0x00ffffff, 0x30ffffff, 0x01ffffff, 0x0bffffff},
                        new float[]{0, .13f, .25f, .39f, .51f, .56f, .68f, .82f, .94f, 1}, Shader.TileMode.CLAMP);
            }
            // Project the same diagonal highlights even when the stack shortens the card.
            float slope = .29f;
            float end = width / (1f + slope * slope);
            if (Color.luminance(palette.surface[1]) > .50f) {
                return new LinearGradient(0, 0, end, end * slope,
                        new int[]{0x58e6e3ee, 0x58e9e6f1, 0x58dfdeee, 0x58c4c4ce, 0x58e2e1ea,
                                0x58f4f3fd, 0x58e2e9f6, 0x58d0d8ed, 0x58deebff, 0x58c3cee3,
                                0x58e8eafe, 0x58f6f5ff, 0x58c6c9eb, 0x58c5c7e9},
                        new float[]{0f, .14f, .225f, .278f, .35f, .405f, .51f, .577f, .64f,
                                .747f, .84f, .885f, .94f, 1f}, Shader.TileMode.CLAMP);
            }
            return new LinearGradient(0, 0, end, end * slope,
                    new int[]{0x05ffffff, 0x16fff9fb, 0x033b4250, 0x29fffdff, 0x0b565665,
                            0x113e455f, 0x14605a61, 0x003f435b, 0x23fffafa, 0x0d3d4565, 0x00465570},
                    new float[]{0f, .13f, .25f, .385f, .49f, .56f, .67f, .755f, .86f, .93f, 1f}, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (base == null) return;
            paint.setStyle(Paint.Style.FILL);
            if (!dark && Build.VERSION.SDK_INT >= 28) {
                if (overlap > 0f) drawStackShadow(canvas);
                if (focusedShadow) drawFocusedShadow(canvas);
            }
            boolean focusedRed = focusedShadow && focusedBase != null;
            paint.setColor(Color.WHITE);
            paint.setShader(focusedRed ? focusedBase : base);
            canvas.drawPath(surface, paint);
            if (overlapBase != null && overlap > 0f) {
                paint.setAlpha(Math.round(overlap * 255));
                paint.setShader(overlapBase);
                canvas.drawPath(surface, paint);
            }
            if (packedBase != null && compact > 0f) {
                paint.setAlpha(Math.round(compact * 255));
                paint.setShader(packedBase);
                canvas.drawPath(surface, paint);
            }
            if (compact < 1f) {
                paint.setAlpha(Math.round((1f - compact) * 255));
                paint.setShader(topLight);
                canvas.drawPath(surface, paint);
                if (focusedRed) {
                    paint.setShader(upperReflection);
                    canvas.drawPath(surface, paint);
                }
            }
            float stack = Math.max(overlap, compact);
            if (print != null) {
                print.draw(canvas, surface, getWidth() - tabSpace, getHeight(), stack);
            } else if (engraved && stack < 1f) {
                paint.setShader(null);
                paint.setFilterBitmap(true);
                paint.setAlpha(Math.round((1 - stack) * 255));
                int layer = canvas.save();
                canvas.clipPath(surface);
                canvas.drawBitmap(CardPrint.engraving(), null, card, paint);
                canvas.restoreToCount(layer);
                paint.setFilterBitmap(false);
            }
            float layeredHighlight = compact + (overlapBase != null && Color.luminance(palette.surface[1]) > .5f
                    ? overlap * .48f : 0f);
            if (layeredHighlight > 0f) {
                paint.setAlpha(Math.round(layeredHighlight * 255));
                paint.setShader(packedReflection);
                canvas.drawPath(surface, paint);
            }
            drawDecorations(canvas, stack);
            paint.setShader(laminate);
            paint.setAlpha(Math.round(255 * (1 - .76f * stack)));
            canvas.drawPath(surface, paint);
            drawMistBlueFilm(canvas);
            drawReleaseLight(canvas, paint, card, surface, releasePhase);
            if (compact < 1f) {
                paint.setAlpha(Math.round(255 * (1f - compact)));
                paint.setShader(grain);
                canvas.drawPath(surface, paint);
            }
            if (compact > 0f) {
                paint.setAlpha(Math.round(255 * compact));
                paint.setShader(packedGrain);
                canvas.drawPath(surface, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setAlpha(255);
            paint.setShader(cutEdge);
            paint.setStrokeWidth(1.6f * edgeUnit);
            canvas.drawPath(bevel, paint);
            paint.setStrokeWidth(.65f * edgeUnit);
            paint.setShader(edgeLight);
            canvas.drawPath(bevel, paint);
            paint.setShader(null);
            paint.setColor(0x4d0b1120);
            paint.setStrokeWidth(.56f * edgeUnit);
            canvas.drawPath(surface, paint);
        }

        private void drawMistBlueFilm(Canvas canvas) {
            if (mistBlue == null || film == null || !film.coversCard() || compact >= 1f || overlap >= 1f) return;
            mistCover.rewind();
            mistCover.moveTo(0, 0);
            mistCover.lineTo(film.exposedFrom(0), 0);
            mistCover.lineTo(film.exposedFrom(getHeight()), getHeight());
            mistCover.lineTo(0, getHeight());
            mistCover.close();
            int state = canvas.save();
            canvas.clipPath(mistCover);
            paint.setShader(mistBlue);
            paint.setAlpha(Math.round((1f - compact) * (1f - overlap) * 148f));
            canvas.drawPath(surface, paint);
            canvas.restoreToCount(state);
        }

        private void drawFocusedShadow(Canvas canvas) {
            int mid = palette.surface[1];
            boolean warm = warmFilm(mid);
            boolean stockRed = palette.surface == CARD_COLORS[0];
            boolean stockSilver = palette.surface == CARD_COLORS[1];
            int shade = stockRed ? 0xff9b3447 : warm ? 0xff97334e : blend(mid, Color.BLACK, .24f);
            int opacity = stockRed ? 0x43 : warm ? 0x4d : stockSilver ? 0x49 : 0x35;
            drawCastShadow(canvas, shade, opacity, stockRed ? 20f : 22f, stockRed ? 8f : 7f);
        }

        private void drawStackShadow(Canvas canvas) {
            int mid = palette.surface[1];
            boolean warm = warmFilm(mid);
            int shade = warm ? 0xff763742 : blend(mid, 0xff313046, .57f);
            int opacity = Math.round((warm ? 0x48 : 0x54) * overlap * (1f - compact));
            drawCastShadow(canvas, shade, opacity, 29f, 5f);
        }

        private void drawCastShadow(Canvas canvas, int shade, int opacity, float radius, float offset) {
            float density = getResources().getDisplayMetrics().density;
            paint.setShader(null);
            paint.setColor(palette.surface[1]);
            paint.setShadowLayer(density * radius, 0f, density * offset,
                    opacity << 24 | shade & 0x00ffffff);
            canvas.drawPath(surface, paint);
            paint.clearShadowLayer();
        }
    }

    private static void drawReleaseLight(Canvas canvas, Paint paint, RectF card, Path surface, float releasePhase) {
        if (releasePhase <= .20f || releasePhase >= .75f) return;
        float center = card.width() * (.065f + 1.74f * releasePhase);
        float radius = card.width() * .29f;
        float rise = radius * .24f;
        paint.setAlpha(Math.round(255 * Math.min(1f, (releasePhase - .20f) / .14f)));
        paint.setShader(new LinearGradient(center - radius, card.centerY() - rise,
                center + radius, card.centerY() + rise,
                new int[]{0x00fff9f7, 0x22fff9f7, 0x5dfff9f7, 0x34fff9f7, 0x00fff9f7},
                new float[]{0f, .24f, .51f, .70f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(surface, paint);
    }

    private static boolean warmFilm(int color) {
        return Color.red(color) - Color.green(color) > 38 && Color.red(color) - Color.blue(color) > 24;
    }

    static final class NetAssetCover extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF capsule = new RectF();
        private final float density;
        private final boolean dark;
        private Shader sheen;

        NetAssetCover(Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            dark = ThemeColors.dark(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            float right = width - .5f;
            if (right <= 1f || height <= 1) {
                sheen = null;
                return;
            }
            capsule.set(.5f, .5f, right, height - .5f);
            int[] colors = dark
                    ? new int[]{0xff2e3442, 0xff494e5b, 0xff303644, 0xff2e3442, 0xff383d4a,
                        0xff484d59, 0xff3c4150, 0xff2e3442}
                    : new int[]{0xfff5f8fd, 0xfff8faff, 0xfff3f6fb, 0xfff7f9fe, 0xffeaedf2,
                        0xfff6f8fb, 0xffebedf2, 0xfff6f9fe};
            sheen = new LinearGradient(0, 0, right, height * .09f, colors,
                    new float[]{0, .25f, .56f, .72f, .79f, .85f, .92f, 1}, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (sheen == null) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setShader(sheen);
            float radius = capsule.height() * .5f;
            canvas.drawRoundRect(capsule, radius, radius, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dark ? .44f * density : .65f);
            paint.setColor(dark ? 0xff666d79 : 0xffdbe2ed);
            canvas.drawRoundRect(capsule, radius, radius, paint);
        }
    }

    static final class Film extends View {
        static final int DEPARTURE_MS = 600;
        private static final int HIGHLIGHT_MS = 500;

        static float highlightPhase(float departure) {
            return departure < 0f ? -1f : departure * DEPARTURE_MS / HIGHLIGHT_MS;
        }

        static boolean enabled(Context context) {
            return ThemeColors.settings(context).getBoolean(ReplicaSettings.FILM_ENABLED, true);
        }

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path cardPath = new Path();
        private final Path cover = new Path();
        private final Path curl = new Path();
        private final Path grip = new Path();
        private final Path looseSheet = new Path();
        private final RectF bounds = new RectF();
        private final int edgeSpace;
        private final float density, corner;
        private static final int[] WARM_CURL = {0x76fff8f3, 0x29fff8f5, 0x58fffafa, 0x9afffaf8, 0x71fffafa, 0xc2fffaf7, 0xf3fff6ef};
        private static final int[] MIST_CURL = {0x76c3d2f5, 0x29d3e2ff, 0x58d4e2ff, 0x9ae2eaff, 0x71dbe7ff, 0xc2e1ecff, 0xf3d3e3ff};
        private static final int[] SILVER_CURL = {0x76e8edf5, 0x29edf1f7, 0x58f5f7fb, 0x9af6f8fc, 0x71f1f3f8, 0xc2f6f8ff, 0xf3f1f5fc};
        // A white film on the pale wallet header needs a darker underside to show the fold.
        private static final int[] CAPSULE_CURL = {0xaadae4f3, 0x8893a9ca, 0xbabecfe5, 0xdae2ecfd, 0xc0e9f1ff, 0xf8ffffff, 0xfff7fbff};
        private static final int[] CURL_STREAK = {0x00fffbff, 0x09fffbff, 0x35fffdfc, 0x08fffbff, 0x00fffbff};
        private static final float[] CURL_STREAK_STOPS = {0f, .32f, .52f, .70f, 1f};
        private static final int[] WARM_LOOSE_SHEET = {0xb2f8efed, 0xadefe4e3, 0xa3e9dcdb};
        private static final int[] MIST_LOOSE_SHEET = {0xb2dbe7ff, 0xadd0defa, 0xa3c5d7f7};
        private static final int[] SILVER_LOOSE_SHEET = {0xb2e7eaf0, 0xaddadfe7, 0xa3ced3de};
        private final boolean paleSurface, dark, softRedEdge, mistBlueFilm, silverFilm;
        private final int exposedGloss;
        private Shader gloss, reflection, overlapReflection, lip, silverGlaze, spectrum, seam;
        private final Matrix reflectionShift = new Matrix();
        private final Path seal = new Path();
        private float progress, lift, compact, overlap, departure = -1f;
        private boolean handle, miniGrip, capsule;

        static Film forNetAssets(Context context, int height, int edgeSpace) {
            Film film = new Film(context, height * .5f, edgeSpace, 0xfff5f8fd, false, true);
            film.capsule = true;
            return film;
        }

        float faceWidth() {
            return getWidth() - edgeSpace;
        }

        Film(Context context, float corner, int edgeSpace, int color) {
            this(context, corner, edgeSpace, color, false, false);
        }

        Film(Context context, float corner, int edgeSpace, Palette palette) {
            this(context, corner, edgeSpace, palette.surface[1], palette.mistBlueFilm,
                    palette.surface == CARD_COLORS[1]);
        }

        private Film(Context context, float corner, int edgeSpace, int color, boolean mistBlueFilm, boolean silver) {
            super(context);
            this.corner = corner;
            this.edgeSpace = edgeSpace;
            this.mistBlueFilm = mistBlueFilm;
            this.paleSurface = Color.luminance(color) > .50f;
            dark = ThemeColors.dark(context);
            softRedEdge = !dark && color == CARD_COLORS[0][1];
            silverFilm = !dark && silver;
            int spread = Math.max(Color.red(color), Math.max(Color.green(color), Color.blue(color)))
                    - Math.min(Color.red(color), Math.min(Color.green(color), Color.blue(color)));
            exposedGloss = warmFilm(color) ? 0x17fffdfc : spread < 24 && !paleSurface ? 0x16f8f8fd : 0;
            density = getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void useMiniGrip() {
            miniGrip = true;
            invalidate();
        }

        void setStackAppearance(float value, float overlapped) {
            if (compact == value && overlap == overlapped) return;
            compact = value;
            overlap = overlapped;
            invalidate();
        }

        void update(float amount, float pullY, boolean handle, float departure) {
            progress = amount;
            lift = pullY;
            this.handle = handle;
            this.departure = departure;
            invalidate();
        }

        float exposedFrom(float y) {
            float width = getWidth() - edgeSpace, height = getHeight();
            if (height <= 0 || progress <= 0f) return Math.max(0, width);
            if (departure >= 0f || progress >= 1f) return 0;
            float dragSlope = lift / Math.max(1f, progress * width);
            float slant = Math.max(-.09f, Math.min(.09f, -.50f * dragSlope)) * height * Math.min(1f, progress * 9f);
            float early = Math.min(1f, progress / .76f);
            float lag = .14f * early * (1f - early) * (1f - .35f * early);
            lag += .138f * progress * progress * Math.min(1f, (1f - progress) * 3.4f);
            return width * (1f - progress * .94f + lag) + slant * (1 - 2 * y / height);
        }

        boolean coversCard() {
            return departure < 0f && progress < .999f;
        }

        @Override protected void onSizeChanged(int width, int height, int oldW, int oldH) {
            float w = width - edgeSpace;
            if (w <= 0 || height <= 0) return;
            bounds.set(.9f, .9f, w - .9f, height - .9f);
            float r = Math.min(corner, height * .5f);
            cardPath.rewind();
            cardPath.addRoundRect(bounds, r, r, Path.Direction.CW);
            float inset = Math.min(1.65f * density, r * .24f);
            seal.rewind();
            seal.addRoundRect(inset, inset, w - inset, height - inset, r - inset, r - inset, Path.Direction.CW);
            seam = new LinearGradient(0, 0, w * .87f, height,
                    new int[]{0xb8ffffff, 0x33cde8fd, 0x12fcfffa, 0x49f7fbff, 0xabffffff, 0x28dce2ff},
                    new float[]{0, .20f, .38f, .59f, .81f, 1}, Shader.TileMode.CLAMP);
            // Two narrow interference fringes alongside the much softer reflected light.
            spectrum = new LinearGradient(0, 0, w * .9f, height * .55f,
                    new int[]{0x00ffffff, 0x00d2f5ff, 0x1eb1e6ff, 0x40fffded, 0x20ffcec4, 0x00fff0ea,
                            0x00fff3db, 0x12ffe4b9, 0x32ecfffb, 0x11b7dafa, 0x00ececff},
                    new float[]{0, .345f, .368f, .377f, .382f, .406f, .81f, .845f, .855f, .868f, .905f},
                    Shader.TileMode.CLAMP);
            gloss = new LinearGradient(0, 0, w * .95f, height * .12f,
                    paleSurface ? new int[]{0x07ffffff, 0x0bf4faff, 0x08ffffff, 0x0ae6f1ff}
                            : new int[]{0x03fff5f8, 0x10fff7f8, 0x15fff8fa, 0x1affffff},
                    new float[]{0, .22f, .55f, 1}, Shader.TileMode.CLAMP);
            reflection = new LinearGradient(0, 0, w * .90f, height * .55f,
                    silverFilm ? new int[]{0x00f4f7ff, 0x07f4f7ff, 0x3df8f9ff, 0x21f4f7ff, 0x00f4f7ff,
                            0x00f4f7ff, 0x0cf4f7ff, 0x34f4f7ff, 0x08f4f7ff, 0x00f4f7ff}
                            : new int[]{0x00fffafb, 0x07fffafb, 0x31fff9fa, 0x0afffafb, 0x00fffafb,
                            0x00fffafb, 0x0cfffafb, 0x30fffafb, 0x08fffafb, 0x00fffafb},
                    silverFilm ? new float[]{0, .22f, .415f, .50f, .57f, .74f, .84f, .90f, .94f, .985f}
                            : new float[]{0, .25f, .401f, .49f, .58f, .77f, .84f, .876f, .917f, .963f},
                    Shader.TileMode.CLAMP);
            if (silverFilm) {
                silverGlaze = new LinearGradient(0, height * 1.08f, w * .95f, 0,
                        new int[]{0x08f7f7fd, 0x0ff7f7fd, 0x15f7f7fd, 0x20f7f7fd, 0x15f7f7fd},
                        new float[]{0f, .12f, .36f, .72f, 1f}, Shader.TileMode.CLAMP);
            }
            overlapReflection = new LinearGradient(0, 0, w * .90f, height * .58f,
                    new int[]{0x00fffafb, 0x25fffafb, 0x29fff9fa, 0x04fffafb, 0x00fffafb,
                            0x04fffafb, 0x2afffafb, 0x00fffafb},
                    new float[]{0, .16f, .27f, .43f, .62f, .77f, .86f, .99f}, Shader.TileMode.CLAMP);
            lip = new LinearGradient(0, 0, w, height,
                    mistBlueFilm ? 0xf7acc8fa : silverFilm ? 0xebedf0f7 : softRedEdge ? 0xd7f6ccc8 : 0xfffaf3ee,
                    mistBlueFilm ? 0xdeacc5f7 : silverFilm ? 0xb7e0e4ee : softRedEdge ? 0x96e4beba : 0xa5ffffff,
                    Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (gloss == null) return;
            float w = getWidth() - edgeSpace, h = getHeight(), d = density;
            if (departure >= 0f) {
                if (capsule) {
                    paint.setStyle(Paint.Style.FILL);
                    drawReleaseLight(canvas, paint, bounds, cardPath, highlightPhase(departure));
                }
                drawLooseSheet(canvas, w, h);
                return;
            }
            if (progress >= .999f) return;
            float top = exposedFrom(0), foot = exposedFrom(h);
            cover.rewind();
            cover.moveTo(0, 0);
            cover.lineTo(top, 0);
            cover.lineTo(foot, h);
            cover.lineTo(0, h);
            cover.close();
            int saved = canvas.save();
            canvas.clipPath(cardPath);
            paint.setStyle(Paint.Style.FILL);
            float faceSheen = mistBlueFilm ? 1f - (1f - compact) * (1f - overlap) : 1f;
            if (exposedGloss == 0) {
                paint.setColor(Color.WHITE);
                paint.setShader(gloss);
                paint.setAlpha(Math.round((1f - .35f * compact - .62f * overlap) * 255 * faceSheen));
                canvas.drawPath(cover, paint);
            } else {
                float exposed = (1f - compact) * (1f - overlap);
                if (exposed > 0f) {
                    paint.setShader(silverGlaze);
                    paint.setColor(silverFilm ? Color.WHITE : exposedGloss);
                    paint.setAlpha(Math.round(exposed * (silverFilm ? 255f : Color.alpha(exposedGloss))));
                    canvas.drawPath(cover, paint);
                }
                float layered = compact * .65f + overlap * .38f;
                if (layered > 0f) {
                    paint.setColor(Color.WHITE);
                    paint.setShader(gloss);
                    paint.setAlpha(Math.round(layered * 255));
                    canvas.drawPath(cover, paint);
                }
            }
            if (compact < 1f) {
                float strength = (1f - compact) * (paleSurface ? 147 : 183) * faceSheen;
                reflectionShift.setTranslate(-progress * w * .18f, lift * .15f);
                reflection.setLocalMatrix(reflectionShift);
                if (overlap < 1f) {
                    paint.setShader(reflection);
                    paint.setAlpha(Math.round((1f - overlap) * strength));
                    canvas.drawPath(cover, paint);
                    if (!capsule && !miniGrip) {
                        spectrum.setLocalMatrix(reflectionShift);
                        paint.setShader(spectrum);
                        paint.setAlpha(Math.round((1f - compact) * (1f - overlap) * (paleSurface ? 148f : 186f)));
                        canvas.drawPath(cover, paint);
                    }
                }
                if (overlap > 0f) {
                    paint.setShader(overlapReflection);
                    paint.setAlpha(Math.round(overlap * strength));
                    canvas.drawPath(cover, paint);
                }
            }
            paint.setShader(null);
            canvas.restoreToCount(saved);
            saved = canvas.save();
            canvas.clipPath(cover);
            paint.setShader(lip);
            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round((capsule ? 255 : 122) * (1f - .25f * compact)));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d * (capsule ? .82f : .52f));
            canvas.drawPath(cardPath, paint);
            if (!capsule) {
                paint.setShader(seam);
                paint.setAlpha(Math.round(182f * (1 - .64f * compact)));
                paint.setStrokeWidth(Math.max(1f, d * .46f));
                canvas.drawPath(seal, paint);
            }
            paint.setShader(null);
            canvas.restoreToCount(saved);
            if (progress > .004f) {
                drawFold(canvas, w, h, top, foot);
            } else if (handle) {
                drawGrip(canvas, w - (capsule ? 1.5f * d : .8f), h * .5f, 1f);
            }
        }

        private void drawFold(Canvas canvas, float width, float height, float top, float foot) {
            float lipWidth = Math.min(width, height * 2.6f) * Math.min(.38f, progress * .56f);
            float middle = (top + foot) * .5f;
            float lipCenter = middle - lipWidth * .91f;
            float rim = Math.min(height * .035f, lipWidth * .12f);
            float gripY = height * .5f + lift * .48f;
            curl.rewind();
            curl.moveTo(top, -rim);
            curl.lineTo(foot, height + rim);
            curl.quadTo(foot - lipWidth * .88f, height + rim, foot - lipWidth * .89f, height - rim);
            curl.cubicTo(lipCenter - lipWidth * .08f, height * .74f, lipCenter - lipWidth * .06f, height * .27f,
                    top - lipWidth * .85f, rim);
            curl.quadTo(top - lipWidth * .76f, -rim, top, -rim);
            curl.close();
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
            float gradientWidth = Math.max(1f, middle - lipCenter);
            float gradientRise = (top - foot) * gradientWidth / height;
            // The translucent lifted sheet casts a short, soft shadow onto the newly exposed surface.
            float reach = Math.min(12 * density, lipWidth * .21f);
            if (reach > .5f) {
                int saved = canvas.save();
                canvas.clipPath(cardPath);
                paint.setShader(new LinearGradient(middle - reach * .35f, height * .5f, middle + reach,
                        height * .5f + 1.35f * reach * (top - foot) / height,
                        new int[]{0x00122639, 0x4d102136, 0x1d102136, 0x00122639},
                        new float[]{0, .265f, .49f, 1}, Shader.TileMode.CLAMP));
                canvas.drawPath(cardPath, paint);
                canvas.restoreToCount(saved);
            }
            paint.setShader(new LinearGradient(lipCenter, height * .5f, lipCenter + gradientWidth, height * .5f + gradientRise,
                    capsule && !dark ? CAPSULE_CURL : silverFilm ? SILVER_CURL : mistBlueFilm ? MIST_CURL : WARM_CURL,
                    new float[]{0f, .34f, .64f, .79f, .89f, .96f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawPath(curl, paint);
            float reflectionY = height * .43f + lift * .3f;
            float reflectionX = lipCenter + lipWidth * .45f;
            paint.setAlpha(Math.round(255f * Math.min(1f, progress * 10f)));
            paint.setShader(new LinearGradient(reflectionX - height * .16f, reflectionY - height * .14f,
                    reflectionX + height * .16f, reflectionY + height * .14f, CURL_STREAK, CURL_STREAK_STOPS,
                    Shader.TileMode.CLAMP));
            canvas.drawPath(curl, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density * .8f);
            paint.setColor(silverFilm ? 0x91e3eaf7 : mistBlueFilm ? 0x91c2d5ff : 0x91fff6f0);
            canvas.drawPath(curl, paint);
            paint.setStrokeWidth(density * .65f);
            paint.setColor(silverFilm ? 0xd6f3f6fd : mistBlueFilm ? 0xd6e0eaff : 0xd6fff9f4);
            canvas.drawLine(top, -.11f * lipWidth, foot, height + .11f * lipWidth, paint);
            if (handle) {
                canvas.save();
                canvas.scale(-1, 1, lipCenter, gripY);
                drawGrip(canvas, lipCenter, gripY, Math.min(1f, progress * 25f));
                canvas.restore();
            }
        }

        private void drawLooseSheet(Canvas canvas, float width, float height) {
            float phase = departure;
            float fade = 1f - phase * phase;
            float sheetWidth = width * (1f - progress * .40f);
            float drift = Math.min(.81f, phase);
            float exit = Math.max(0f, (phase - .81f) / .19f);
            float horizontal = drift * (.455f + drift * (1.005f - 1.02f * drift)) + .12f * exit * exit;
            float right = width * (.80f + (.63f - progress) * .78f - horizontal);
            float fall = height * .74f * (float) Math.pow(phase, 2.9f);
            canvas.save();
            canvas.translate(right, fall + lift * .12f);
            canvas.rotate(-1.7f - 50f * phase);
            looseSheet.rewind();
            looseSheet.addRoundRect(-sheetWidth, 0, 0, height, Math.min(corner, sheetWidth * .14f), corner * .78f,
                    Path.Direction.CW);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setShader(new LinearGradient(-sheetWidth, 0, 0, height,
                    silverFilm ? SILVER_LOOSE_SHEET : mistBlueFilm ? MIST_LOOSE_SHEET : WARM_LOOSE_SHEET,
                    null, Shader.TileMode.CLAMP));
            paint.setAlpha(Math.round(fade * 255));
            canvas.drawPath(looseSheet, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density * .8f);
            paint.setColor(silverFilm ? 0xb3eceff7 : mistBlueFilm ? 0xb3dfeaff : 0xb3fff7f1);
            paint.setAlpha(Math.round(fade * 175));
            canvas.drawPath(looseSheet, paint);
            float gripY = height * .5f;
            canvas.scale(-1f, 1f, -sheetWidth, gripY);
            drawGrip(canvas, -sheetWidth, gripY, fade);
            canvas.restore();
        }

        private void drawGrip(Canvas canvas, float x, float y, float fade) {
            float d = density;
            int state = canvas.save();
            if (miniGrip) canvas.scale(.53f, .47f, x, y);
            if (capsule) canvas.scale(.90f, .56f, x, y);
            boolean blue = miniGrip || mistBlueFilm;
            boolean silver = silverFilm && !miniGrip;
            grip.rewind();
            grip.moveTo(x, y - 18 * d);
            grip.cubicTo(x + d, y - 8 * d, x + 6 * d, y - 11 * d, x + 10 * d, y - 8 * d);
            grip.cubicTo(x + 16 * d, y - 5 * d, x + 16 * d, y + 5 * d, x + 10 * d, y + 8 * d);
            grip.cubicTo(x + 6 * d, y + 11 * d, x + d, y + 8 * d, x, y + 18 * d);
            grip.quadTo(x + 1.1f * d, y, x, y - 18 * d);
            grip.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setShader(new LinearGradient(x, y - 9 * d, x + 10 * d, y + 10 * d,
                    silver ? new int[]{0xdcebf1ff, 0x9db3bfce, 0xeeffffff, 0xbea3b0c5}
                            : blue ? new int[]{0xd7d4ebff, 0xb9acc5ed, 0xeaf3f9ff, 0xda9baeda}
                            : new int[]{0xd9ffefe3, 0xabc9c3c6, 0xedfffffd, 0xc6d3c2bd},
                    new float[]{0, .36f, .66f, 1}, Shader.TileMode.CLAMP));
            paint.setAlpha(Math.round(fade * 255));
            canvas.drawPath(grip, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d * .65f);
            paint.setColor(silver ? 0xeef2f5fa : blue ? 0xd8d0dfff : 0xd8fff2ef);
            paint.setAlpha(Math.round(fade * (silver ? 233 : 216)));
            canvas.drawPath(grip, paint);
            paint.setStrokeWidth(d * .85f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 3; i++) {
                float notch = x + (3.5f + i * 3.2f) * d;
                float depth = (5.2f - .84f * i) * d;
                paint.setColor(silver ? 0xff6e7d94 : blue ? 0xff5071a6 : 0xff8b7b77);
                paint.setAlpha(Math.round(fade * 210));
                canvas.drawLine(notch, y - depth, notch, y + depth, paint);
                paint.setColor(0xc5ffffff);
                paint.setAlpha(Math.round(fade * 197));
                canvas.drawLine(notch + .8f * d, y - depth, notch + .8f * d, y + depth, paint);
            }
            paint.setStrokeCap(Paint.Cap.BUTT);
            canvas.restoreToCount(state);
        }
    }
}
