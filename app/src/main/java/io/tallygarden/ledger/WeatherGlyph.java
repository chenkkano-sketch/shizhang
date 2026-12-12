package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

final class WeatherGlyph extends View {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final String symbol;

    WeatherGlyph(Context context, String symbol, int color) {
        super(context);
        this.symbol = symbol;
        stroke.setColor(color);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.8f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        int save = canvas.save();
        canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
        canvas.scale(size / 24, size / 24);
        switch (symbol) {
            case "pin": pin(canvas); break;
            case "target":
                canvas.drawCircle(12, 12, 8.1f, stroke);
                canvas.drawCircle(12, 12, 2.5f, stroke);
                canvas.drawLine(1, 12, 3.5f, 12, stroke);
                canvas.drawLine(20.5f, 12, 23, 12, stroke);
                canvas.drawLine(12, 1, 12, 3.5f, stroke);
                canvas.drawLine(12, 20.5f, 12, 23, stroke);
                break;
            case "search":
                canvas.drawCircle(10, 10, 7, stroke);
                canvas.drawLine(15.1f, 15.1f, 22, 22, stroke);
                break;
            case "refresh":
                canvas.drawArc(4, 4, 20, 20, 213, 139, false, stroke);
                canvas.drawArc(4, 4, 20, 20, 33, 139, false, stroke);
                lines(canvas, 5, 4, 5, 8, 9, 8);
                lines(canvas, 19, 20, 19, 16, 15, 16);
                break;
            case "thermometer":
                path.reset();
                path.moveTo(10, 14);
                path.lineTo(10, 4);
                path.cubicTo(10, 1, 14, 1, 14, 4);
                path.lineTo(14, 14);
                path.cubicTo(20, 17, 16, 22, 12, 22);
                path.cubicTo(8, 22, 4, 17, 10, 14);
                canvas.drawPath(path, stroke);
                canvas.drawLine(10, 7, 14, 7, stroke);
                break;
            case "drop": drop(canvas, 12, 2, 20); break;
            case "wind":
                path.reset();
                path.moveTo(3, 8); path.lineTo(14, 8); path.cubicTo(19, 8, 18, 2, 15, 4);
                path.moveTo(2, 12); path.lineTo(19, 12); path.cubicTo(24, 12, 24, 17, 20, 17);
                path.moveTo(4, 16); path.lineTo(12, 16); path.cubicTo(17, 16, 17, 22, 13, 21);
                canvas.drawPath(path, stroke);
                break;
            case "sun":
                canvas.drawCircle(12, 12, 5, stroke);
                for (int index = 0; index < 8; index++) {
                    canvas.save();
                    canvas.rotate(index * 45, 12, 12);
                    canvas.drawLine(12, 1.4f, 12, 3.9f, stroke);
                    canvas.restore();
                }
                break;
            case "moon": moon(canvas); break;
            case "cloud-moon":
                canvas.save();
                canvas.translate(9, 0);
                canvas.scale(.60f, .60f);
                moon(canvas);
                canvas.restore();
                canvas.translate(-1, 4);
                canvas.scale(.83f, .83f);
                cloud(canvas);
                break;
            case "fog":
                lines(canvas, 4, 7, 21, 7);
                lines(canvas, 2, 12, 19, 12);
                lines(canvas, 6, 17, 23, 17);
                break;
            case "drizzle":
                path.reset();
                path.moveTo(5.9f, 15.3f);
                path.cubicTo(1.2f, 14.8f, 2.4f, 8.1f, 7.2f, 8.5f);
                path.cubicTo(8.5f, 2.1f, 18.3f, 1.8f, 19.1f, 10f);
                path.cubicTo(23.8f, 10.1f, 23.3f, 16.2f, 19.9f, 16.2f);
                canvas.drawPath(path, stroke);
                canvas.drawLine(8.9f, 13.3f, 8.9f, 16.1f, stroke);
                canvas.drawLine(13.4f, 11.8f, 13.4f, 14.5f, stroke);
                canvas.drawLine(13.4f, 18.3f, 13.4f, 20.7f, stroke);
                canvas.drawLine(17.6f, 14.7f, 17.6f, 17.9f, stroke);
                break;
            case "rain":
                drop(canvas, 12, 2, 7);
                drop(canvas, 6, 12, 8);
                drop(canvas, 18, 12, 8);
                break;
            case "snow":
                for (int arm = 0; arm < 3; arm++) {
                    canvas.save();
                    canvas.rotate(arm * 60, 12, 12);
                    canvas.drawLine(12, 1, 12, 23, stroke);
                    lines(canvas, 9, 4.5f, 12, 7, 15, 4.5f);
                    lines(canvas, 9, 19.5f, 12, 17, 15, 19.5f);
                    canvas.restore();
                }
                break;
            case "storm":
                lines(canvas, 13, 2, 5, 13, 12, 13, 10, 22, 19, 10, 12, 10, 13, 2);
                break;
            default: cloud(canvas); break;
        }
        canvas.restoreToCount(save);
    }

    private void pin(Canvas canvas) {
        path.reset();
        path.moveTo(12, 22);
        path.cubicTo(9, 19, 4.5f, 15, 4.5f, 9.7f);
        path.cubicTo(4.5f, 0, 19.5f, 0, 19.5f, 9.7f);
        path.cubicTo(19.5f, 15, 15, 19, 12, 22);
        canvas.drawPath(path, stroke);
        canvas.drawCircle(12, 9.4f, 2.6f, stroke);
    }

    private void moon(Canvas canvas) {
        path.reset();
        path.moveTo(18, 3);
        path.cubicTo(9, 4, 10, 17, 21, 15);
        path.cubicTo(18, 24, 4, 22, 4, 12);
        path.cubicTo(3, 4, 11, .5f, 18, 3);
        canvas.drawPath(path, stroke);
    }

    private void cloud(Canvas canvas) {
        path.reset();
        path.moveTo(6, 19);
        path.cubicTo(1, 19, 1, 12, 6, 11);
        path.cubicTo(8, 4, 19, 4, 19, 12);
        path.cubicTo(25, 12, 24, 19, 20, 19);
        path.close();
        canvas.drawPath(path, stroke);
    }

    private void drop(Canvas canvas, float x, float top, float height) {
        path.reset();
        path.moveTo(x, top);
        path.cubicTo(x - height * .19f, top + height * .22f, x - height * .32f, top + height * .48f,
                x - height * .32f, top + height * .65f);
        path.cubicTo(x - height * .32f, top + height * 1.08f, x + height * .32f, top + height * 1.08f,
                x + height * .32f, top + height * .65f);
        path.cubicTo(x + height * .32f, top + height * .48f, x + height * .19f, top + height * .22f, x, top);
        canvas.drawPath(path, stroke);
    }

    private void lines(Canvas canvas, float... points) {
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        canvas.drawPath(path, stroke);
    }
}
