package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.view.View;

import java.time.LocalDate;

final class PostedStamp extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path inscription = new Path();
    private final String status, date;
    private final float unit;
    private final boolean pairedDots;
    private float inscriptionLength;

    PostedStamp(Context context, LocalDate day, boolean income, float unit, boolean pairedDots) {
        super(context);
        status = income ? "已收" : "已扣";
        date = (income ? "RECEIVED · " : "PAID · ") + day.getMonthValue() + "." + day.getDayOfMonth();
        this.unit = unit;
        this.pairedDots = pairedDots;
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float radius = Math.min(width, height) * .40f;
        float x = width / 2f, y = height / 2f;
        inscription.rewind();
        inscription.addArc(x - radius, y - radius, x + radius, y + radius, 202, 136);
        inscriptionLength = new PathMeasure(inscription, false).getLength();
    }

    @Override protected void onDraw(Canvas canvas) {
        float x = getWidth() / 2f, y = getHeight() / 2f;
        float radius = Math.min(x, y);
        canvas.save();
        canvas.rotate(-12, x, y);
        paint.setColor(0xd3c44940);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.round(unit * 2));
        canvas.drawCircle(x, y, .93f * radius, paint);
        paint.setStrokeWidth(Math.round(unit * 1.15f));
        canvas.drawCircle(x, y, .70f * radius, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(ReferenceAssets.numbers(getContext(), 800));
        paint.setTextSize(radius * .23f);
        canvas.drawTextOnPath(date, inscription, inscriptionLength / 2f, -Math.round(unit * .5f), paint);
        paint.setTypeface(ReferenceAssets.text(getContext(), 700));
        paint.setTextSize(radius * .53f);
        canvas.drawText(status, x, y - (paint.ascent() + paint.descent()) / 2, paint);
        float dot = Math.round(unit * 1.15f);
        canvas.drawCircle(x + .80f * radius, y + (pairedDots ? .44f : .30f) * radius, dot, paint);
        if (pairedDots) canvas.drawCircle(x - .68f * radius, y + .47f * radius, dot, paint);
        canvas.restore();
    }
}
