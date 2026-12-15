package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;
import android.view.View;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Bank backgrounds have no preprinted issuer. The two digital wallets keep their original artwork. */
final class CardPrint {
    enum Mode { WALLET, STACK, OVERVIEW, SAMPLE }

    // A picker or fan can hold the whole catalogue. Only the open card needs a large print.
    private static final LruCache<CardFace, Bitmap> SMALL = cache(12);
    private static final LruCache<CardFace, Bitmap> LARGE = cache(14);
    private static final Executor RENDERER = Executors.newSingleThreadExecutor();
    private static Bitmap engraving;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF destination = new RectF();
    private final Mode mode;
    private final Shader shade, heading, stack;
    private final boolean payment;
    private Bitmap image;

    private static LruCache<CardFace, Bitmap> cache(int mib) {
        return new LruCache<CardFace, Bitmap>(mib * 1024 * 1024) {
            @Override protected int sizeOf(CardFace face, Bitmap bitmap) { return bitmap.getByteCount(); }
        };
    }

    CardPrint(View owner, CardFace face, Mode mode) {
        this.mode = mode;
        payment = face.group == CardFace.Group.PAY;
        boolean full = mode == Mode.WALLET;
        LruCache<CardFace, Bitmap> cache = full ? LARGE : SMALL;
        image = cache.get(face);
        if (image == null) {
            if (full) image = SMALL.get(face);
            Context context = owner.getContext().getApplicationContext();
            RENDERER.execute(() -> {
                Bitmap result = render(context, face, full);
                owner.post(() -> {
                    image = result;
                    owner.invalidate();
                });
            });
        }
        boolean pale = face.pale();
        heading = new LinearGradient(0, 0, 0, 85, pale
                ? new int[]{0xd4f6f8fc, 0xaff6f8fc, 0x00f6f8fc}
                : new int[]{0xa1060c1a, 0x87060c1a, 0x00060c1a},
                new float[]{0, .43f, 1}, Shader.TileMode.CLAMP);
        shade = new LinearGradient(0, 81, 0, 226, pale
                ? new int[]{0x00f6f8fc, 0x40f6f8fc, 0xd2f6f8fc, 0xe6f6f8fc}
                : new int[]{0x00060c1a, 0x33060c1a, 0xbc060c1a, 0xd8060c1a},
                new float[]{0, .15f, .34f, 1}, Shader.TileMode.CLAMP);
        stack = new LinearGradient(0, 0, 360, 0, pale
                ? new int[]{0xf0f2f4fb, 0x8af2f4fb, 0xe2f2f4fb}
                : new int[]{0xda0a1122, 0x640a1122, 0xb80a1122},
                new float[]{0, .62f, 1}, Shader.TileMode.CLAMP);
    }

    private static Bitmap render(Context context, CardFace face, boolean full) {
        LruCache<CardFace, Bitmap> cache = full ? LARGE : SMALL;
        Bitmap result = cache.get(face);
        if (result != null) return result;
        if (face.image == 0) {
            int width = full ? 1440 : 450;
            result = Bitmap.createBitmap(width, Math.round(width * 226f / 360f), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.scale(width / 360f, result.getHeight() / 226f);
            PatternArtwork.draw(context, canvas, face);
        } else {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inSampleSize = full ? 1 : 4;
            result = BitmapFactory.decodeResource(context.getResources(), face.image, options);
        }
        if (result != null) cache.put(face, result);
        return result;
    }

    void draw(Canvas canvas, Path outline, float width, float height, float stacked) {
        if (width <= 0 || height <= 0) return;
        int save = canvas.save();
        canvas.clipPath(outline);
        float fold = mode == Mode.OVERVIEW ? 1f : stacked;
        if (image != null) {
            // Fill any aspect ratio without stretching the illustration during stack transitions.
            float scale = Math.max(width / image.getWidth(), height / image.getHeight());
            float x = (width - scale * image.getWidth()) * .5f;
            float y = (height - scale * image.getHeight()) * (.5f - .2f * fold);
            destination.set(x, y, x + scale * image.getWidth(), y + scale * image.getHeight());
            if (payment && fold > 0f) {
                // Keep the original digital-wallet crop. A narrow card shows the watermark, not half a wordmark.
                float h = Math.max(226f, width / height * 138f * fold);
                destination.set(-177f * fold * width / 360f, -h * .35f * fold * height / 226f,
                        width * (1f + 29f / 360f * fold), h * (1f + .22f * fold) * height / 226f);
            }
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(image, null, destination, paint);
        }
        if (mode != Mode.SAMPLE) {
            canvas.scale(width / 360f, height / 226f);
            if (!payment && fold < 1f) {
                paint.setShader(heading);
                paint.setAlpha(Math.round((1 - fold) * 255));
                canvas.drawRect(0, 0, 360, 85, paint);
                paint.setShader(shade);
                canvas.drawRect(0, 0, 360, 226, paint);
            }
            if (fold > 0f) {
                paint.setShader(stack);
                paint.setAlpha(Math.round(fold * (payment ? 154 : 255)));
                canvas.drawRect(0, 0, 360, 226, paint);
            }
        }
        canvas.restoreToCount(save);
    }

    /** Fine linework for classic bank colours. */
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
        return engraving = bitmap;
    }
}
