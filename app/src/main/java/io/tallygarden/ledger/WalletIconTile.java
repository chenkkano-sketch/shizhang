package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Shared account and debt picker. Keep the white rim even with a full-bleed app icon. */
final class WalletIconTile extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF outer = new RectF(), inner = new RectF();
    private final Bitmap image;
    private final BitmapShader shader;

    WalletIconTile(Context context, String title, String key) {
        super(context);
        setContentDescription(title);
        setFocusable(true);
        image = ReferenceAssets.brand(context, key);
        shader = image == null ? null : new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float side = Math.min(width, height);
        outer.set(0, 0, side, side);
        outer.offset((width - side) / 2, (height - side) / 2);
        inner.set(outer);
        inner.inset(side * .11f, side * .11f);
        if (shader == null) return;
        Matrix matrix = new Matrix();
        matrix.setRectToRect(new RectF(0, 0, image.getWidth(), image.getHeight()), inner, Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(matrix);
    }

    @Override protected void onDraw(Canvas canvas) {
        float radius = outer.width() * .27f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawRoundRect(outer, radius, radius, paint);
        if (shader != null) {
            paint.setShader(shader);
            float r = inner.width() * .24f;
            canvas.drawRoundRect(inner, r, r, paint);
            paint.setShader(null);
        }
        float line = outer.width() * (isSelected() ? .045f : .019f);
        paint.setColor(isSelected() || isPressed() || isFocused() ? 0xff1065da : 0xffe6e8ef);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(line);
        canvas.drawRoundRect(outer.left + line / 2, outer.top + line / 2,
                outer.right - line / 2, outer.bottom - line / 2, radius, radius, paint);
    }
}
