package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

final class ReceiptBadge extends View {
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF logoBounds = new RectF();
    private final Path logoClip = new Path();
    private final Bitmap logo;
    private final String glyph;
    private final int color;
    private Shader fill;

    ReceiptBadge(Context context, String title, String glyph, int color, float unit, String merchant) {
        this(context, title, glyph, color, unit, merchant, null);
    }

    ReceiptBadge(Context context, String title, String glyph, int color, float unit, String merchant, Ledger.Entry entry) {
        super(context);
        logo = ReferenceAssets.receiptIcon(context, entry, merchant, title);
        this.glyph = glyph;
        this.color = color;
        setElevation(unit * 5);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        GradientDrawable frame = new GradientDrawable();
        frame.setCornerRadius(width * .26f);
        frame.setColor(ThemeColors.dark(getContext()) ? 0xff36363c : Color.WHITE);
        setBackground(frame);
        int lighter = Color.rgb(Color.red(color) + (255 - Color.red(color)) / 8,
                Color.green(color) + (255 - Color.green(color)) / 8,
                Color.blue(color) + (255 - Color.blue(color)) / 8);
        fill = new LinearGradient(0, 0, Math.max(1, width), Math.max(1, height), lighter, color, Shader.TileMode.CLAMP);
        float inset = width / 15f;
        logoBounds.set(inset, inset, width - inset, height - inset);
        logoClip.rewind();
        float rounding = logoBounds.width() * .22f;
        logoClip.addRoundRect(logoBounds, rounding, rounding, Path.Direction.CW);
    }

    @Override protected void onDraw(Canvas canvas) {
        float inset = getWidth() / 15f;
        float side = getWidth() - inset * 2;
        if (logo != null) {
            canvas.save();
            canvas.clipPath(logoClip);
            canvas.drawBitmap(logo, null, logoBounds, brush);
            canvas.restore();
            return;
        }
        brush.setShader(fill);
        brush.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(inset, inset, inset + side, inset + side, side * .22f, side * .22f, brush);
        brush.setShader(null);
        float glyphSize = side * .5f;
        float glyphInset = (getWidth() - glyphSize) * .5f;
        TransactionEditor.drawGlyph(canvas, glyph, brush, Color.WHITE, glyphInset, glyphInset, glyphSize);
    }
}
