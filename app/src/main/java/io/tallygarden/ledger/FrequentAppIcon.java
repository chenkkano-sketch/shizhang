package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.widget.ImageView;

/** Shared white frame, with room inside the view for the shadow on all four sides. */
// The app uses the platform Material theme, including the system gallery placeholder.
// AppCompat is only a transitive dependency and its widgets require an AppCompat theme.
@android.annotation.SuppressLint("AppCompatCustomView")
final class FrequentAppIcon extends ImageView {
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF outer = new RectF(), inner = new RectF();
    private final Path clip = new Path();
    private FrequentApps.Item item;
    private Bitmap artwork;
    private int selectionColor;

    FrequentAppIcon(Context context) {
        super(context);
        frame.setColor(Color.WHITE);
        if (Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    void bind(FrequentApps.Item value) {
        item = value;
        artwork = null;
        invalidate();
    }

    void bindBitmap(Bitmap bitmap) {
        item = null;
        artwork = bitmap;
        invalidate();
    }

    void setSelectionColor(int color) {
        selectionColor = color;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float side = Math.min(w, h) * .8f;
        outer.set((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2);
        frame.setShadowLayer(side * .116f, 0, side * .035f, 0x39000000);
        inner.set(outer);
        inner.inset(side * .073f, side * .073f);
        clip.rewind();
        clip.addRoundRect(inner, side * .18f, side * .18f, Path.Direction.CW);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (item == null && artwork == null) {
            super.onDraw(canvas);
            return;
        }
        // Only visible cells decode artwork. The bounded shared cache owns the bitmaps.
        Bitmap bitmap = item == null ? artwork : FrequentApps.bitmap(getContext(), item);
        float radius = outer.width() * .25f;
        canvas.drawRoundRect(outer, radius, radius, frame);
        if (selectionColor != 0) {
            image.setStyle(Paint.Style.STROKE);
            image.setStrokeWidth(outer.width() * .045f);
            image.setColor(selectionColor);
            canvas.drawRoundRect(outer, radius, radius, image);
            image.setStyle(Paint.Style.FILL);
            image.setColor(Color.WHITE);
        }
        if (bitmap != null) {
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(bitmap, null, inner, image);
            canvas.restore();
        }
    }
}
