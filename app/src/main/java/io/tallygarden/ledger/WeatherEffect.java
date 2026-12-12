package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

final class WeatherEffect {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bolt = new Path();
    private final float[] positions = new float[81];
    private final float[] offsets = new float[81];
    private final float density;
    private WeatherStore.Condition condition = WeatherStore.Condition.UNKNOWN;
    private boolean daylight = true;
    private Shader sunlight;
    private Shader mist;

    WeatherEffect(float density) {
        this.density = density;
        java.util.Random sequence = new java.util.Random(931085);
        for (int i = 0; i < positions.length; i++) {
            positions[i] = sequence.nextFloat();
            offsets[i] = sequence.nextFloat();
        }
    }

    void resize(float width, float height) {
        if (width <= 0 || height <= 0) return;
        sunlight = new RadialGradient(width * .24f, height * .07f, width * .87f,
                new int[]{0x54ffdf9e, 0x08ffdc94, 0x00ffffff}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP);
        mist = new RadialGradient(width * .4f, height * .55f, height * .61f,
                new int[]{0x88f6f9ff, 0x0ff6f9ff, 0x00ffffff}, new float[]{0, .71f, 1}, Shader.TileMode.CLAMP);
    }

    void weather(WeatherStore.Condition condition, boolean daylight) {
        this.condition = condition;
        this.daylight = daylight;
    }

    boolean isMoving() {
        switch (condition) {
            case FOG: case DRIZZLE: case RAIN: case STORM: case SNOW: case HEAVY_SNOW: return true;
            default: return false;
        }
    }

    void draw(Canvas canvas, float width, float height, float phase) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        switch (condition) {
            case CLEAR:
                if (daylight) {
                    paint.setColor(Color.WHITE);
                    paint.setShader(sunlight);
                    canvas.drawRect(0, 0, width, height, paint);
                    paint.setShader(null);
                } else {
                    tint(canvas, width, height, 0x25193569);
                }
                break;
            case CLOUD: tint(canvas, width, height, daylight ? 0x050b284d : 0x10152848); break;
            case OVERCAST: tint(canvas, width, height, daylight ? 0x1a445161 : 0x26303956); break;
            case FOG:
                paint.setColor(Color.WHITE);
                paint.setShader(mist);
                float sway = (float) Math.sin(phase * .25) * width * .16f;
                int save = canvas.save();
                canvas.translate(sway, 0);
                canvas.drawRect(-width, 0, width * 2, height, paint);
                canvas.restoreToCount(save);
                paint.setShader(null);
                break;
            case DRIZZLE:
                tint(canvas, width, height, 0x15395a84);
                rain(canvas, width, height, phase, 30, .68f, false);
                break;
            case RAIN:
                tint(canvas, width, height, daylight ? 0x23304d76 : 0x2f1c385c);
                rain(canvas, width, height, phase, 58, 1, false);
                break;
            case STORM:
                tint(canvas, width, height, 0x3e203855);
                rain(canvas, width, height, phase, 81, 1.18f, true);
                lightning(canvas, width, height, phase);
                break;
            case SNOW: case HEAVY_SNOW:
                tint(canvas, width, height, 0x37f1f8ff);
                snow(canvas, width, height, phase, condition == WeatherStore.Condition.HEAVY_SNOW ? 66 : 39);
                break;
            default:
                break;
        }
    }

    private void tint(Canvas canvas, float width, float height, int color) {
        paint.setColor(color);
        canvas.drawRect(0, 0, width, height, paint);
    }

    private void rain(Canvas canvas, float width, float height, float time, int drops, float strength, boolean windy) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < drops; i++) {
            float speed = (.43f + offsets[i] * .39f) * strength;
            float x = width * positions[i];
            float travel = fract(time * speed + offsets[(i + 29) % offsets.length]);
            float y = travel * (height + 25 * density) - 25 * density;
            float slant = density * (windy ? 8.7f : 3.2f) * strength;
            float length = density * (7 + offsets[i] * 10) * strength;
            paint.setStrokeWidth(density * (.55f + offsets[i] * .42f));
            paint.setColor(Color.argb(42 + Math.round(offsets[i] * 53 * strength), 237, 248, 255));
            canvas.drawLine(x, y, x - slant, y + length, paint);
            if (i % 7 == 0 && travel > .92f) {
                float impact = (travel - .92f) / .08f;
                float spread = density * (2 + impact * 10);
                float at = height * (.48f + positions[(i + 13) % positions.length] * .43f);
                paint.setColor(Color.argb((int) ((1 - impact) * 98), 247, 252, 255));
                canvas.drawOval(x - spread, at - spread * .35f, x + spread, at + spread * .35f, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void snow(Canvas canvas, float width, float height, float time, int flakes) {
        for (int i = 0; i < flakes; i++) {
            float p = offsets[i];
            float travel = fract(time * (.036f + p * .094f) + p);
            float x = width * positions[i] + (float) Math.sin(time * (.44 + p) + i) * density * (2 + p * 11);
            float y = travel * height;
            float radius = density * (.65f + p * 1.57f);
            paint.setColor(Color.argb(103 + Math.round(p * 138), 255, 255, 255));
            canvas.drawCircle(x, y, radius, paint);
        }
    }

    private void lightning(Canvas canvas, float width, float height, float time) {
        float flash = time % 11.2f;
        if (flash > .3f || flash < .05f) return;
        float brightness = (flash < .12f ? 1 : .45f) * (1 - flash * 2);
        tint(canvas, width, height, Color.argb(Math.round(68 * brightness), 233, 240, 255));
        paint.setColor(Color.argb(Math.round(185 * brightness), 249, 250, 255));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.3f * density);
        bolt.rewind();
        bolt.moveTo(width * .71f, 0);
        bolt.lineTo(width * .67f, height * .11f);
        bolt.lineTo(width * .70f, height * .14f);
        bolt.lineTo(width * .61f, height * .29f);
        canvas.drawPath(bolt, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    /** A bounded weather layer behind the scrolling calendar, above its static sky. */
    static final class Atmosphere extends View {
        private final WeatherEffect weather;
        private final boolean dark;
        private final Runnable refreshBackdrop;
        private final float density;
        private final long started = SystemClock.uptimeMillis();
        private final Paint skyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path beams = new Path();
        private Shader rainVeil, snowVeil, fogVeil, clearSky, sunshine, sunBeams;

        Atmosphere(Context context, boolean dark, Runnable refreshBackdrop) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            weather = new WeatherEffect(density);
            this.dark = dark;
            this.refreshBackdrop = refreshBackdrop;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setVisibility(INVISIBLE);
        }

        void update(WeatherStore.Condition condition, boolean daylight) {
            boolean changed = weather.condition != condition || weather.daylight != daylight;
            weather.weather(condition, daylight);
            setVisibility(weather.isMoving() ? VISIBLE : INVISIBLE);
            if (changed) {
                refreshBackdrop.run();
                invalidate();
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int depth = Math.max(Math.round(240 * density), Math.round(width * .8f));
            setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(depth, heightSpec));
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            if (width == 0 || height == 0) return;
            rainVeil = new LinearGradient(0, 0, 0, height,
                    dark ? new int[]{0xfc101925, 0xfc1c2a3a, 0xfa202f41, 0xfa1e2e3f,
                            0xf6182533, 0x331a2330, 0x001a2330}
                            : new int[]{0xff283a4e, 0xf6384e65, 0xf6465d74, 0xf64a627b,
                            0xf66f8297, 0x3f88a3bd, 0x0088a3bd},
                    new float[]{0, .13f, .32f, .46f, .67f, .89f, 1}, Shader.TileMode.CLAMP);
            snowVeil = new LinearGradient(0, 0, 0, height,
                    dark ? new int[]{0x68404e62, 0x38314159, 0x00314159}
                            : new int[]{0x57e2effc, 0x31eaf5ff, 0x00eef6ff},
                    new float[]{0, .53f, 1}, Shader.TileMode.CLAMP);
            fogVeil = new RadialGradient(width * .48f, height * .45f, width * .66f,
                    dark ? new int[]{0x43586579, 0x1166798c, 0x0066798c}
                            : new int[]{0x63e8eff8, 0x25e8eff8, 0x00e8eff8},
                    new float[]{0, .55f, 1}, Shader.TileMode.CLAMP);
            if (!dark) {
                clearSky = new LinearGradient(0, 0, width * .18f, height * .92f,
                        new int[]{0xff386ba0, 0xf94c7eb0, 0xf96391b8, 0xec7aa5c8, 0x008eb0ca},
                        new float[]{0, .27f, .48f, .66f, 1}, Shader.TileMode.CLAMP);
            }
            float sunX = width * .56f, sunY = height * .145f;
            sunshine = new RadialGradient(sunX, sunY, width * .23f,
                    dark ? new int[]{0x61ffedbc, 0x25f6dfac, 0x00fff4d5}
                            : new int[]{0xb8fff6d5, 0x38fff0ca, 0x00fff4d5},
                    new float[]{0, .28f, 1}, Shader.TileMode.CLAMP);
            sunBeams = new LinearGradient(0, sunY, 0, height,
                    dark ? new int[]{0x34fff4d6, 0x18fff4da, 0x00fff4da}
                            : new int[]{0x57fff4d8, 0x28fff4da, 0x00fff4da},
                    new float[]{0, .26f, 1}, Shader.TileMode.CLAMP);
            beams.rewind();
            for (int i = -3; i <= 3; i++) {
                float end = sunX + (i - .35f) * width * .127f;
                float spread = width * (.018f + .003f * Math.abs(i));
                beams.moveTo(sunX + i * density * .62f, sunY + density * 1.5f);
                beams.lineTo(end - spread, height);
                beams.lineTo(end + spread, height);
                beams.close();
            }
            refreshBackdrop.run();
        }

        void drawBackdrop(Canvas canvas) {
            if (rainVeil == null) return;
            switch (weather.condition) {
                case DRIZZLE: drawVeil(canvas, rainVeil, 205); break;
                case RAIN: case STORM: drawVeil(canvas, rainVeil, 255); break;
                case OVERCAST: drawVeil(canvas, rainVeil, 125); break;
                case SNOW: case HEAVY_SNOW: drawVeil(canvas, snowVeil, 255); break;
                case FOG: drawVeil(canvas, fogVeil, 160); break;
                case CLEAR:
                    if (weather.daylight) {
                        if (clearSky != null) drawVeil(canvas, clearSky, 255);
                        skyPaint.setShader(sunBeams);
                        skyPaint.setAlpha(255);
                        canvas.drawPath(beams, skyPaint);
                        drawVeil(canvas, sunshine, 255);
                    }
                    break;
                default: break;
            }
        }

        private void drawVeil(Canvas canvas, Shader veil, int alpha) {
            skyPaint.setShader(veil);
            skyPaint.setAlpha(alpha);
            canvas.drawRect(0, 0, getWidth(), getHeight(), skyPaint);
            skyPaint.setShader(null);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!ValueAnimator.areAnimatorsEnabled() || !weather.isMoving()) return;
            float width = getWidth(), height = getHeight();
            float phase = (SystemClock.uptimeMillis() - started) / 1000f;
            switch (weather.condition) {
                case DRIZZLE: rain(canvas, width, height, phase, 15, .62f); break;
                case RAIN: rain(canvas, width, height, phase, 29, .95f); break;
                case STORM:
                    rain(canvas, width, height, phase, 37, 1.24f);
                    weather.lightning(canvas, width, height, phase);
                    break;
                case SNOW: case HEAVY_SNOW:
                    weather.paint.setStyle(Paint.Style.FILL);
                    weather.snow(canvas, width, height, phase,
                            weather.condition == WeatherStore.Condition.HEAVY_SNOW ? 37 : 21);
                    break;
                case FOG:
                    float sway = (float) Math.sin(phase * .27) * width * .14f;
                    int translated = canvas.save();
                    canvas.translate(sway, 0);
                    drawVeil(canvas, fogVeil, 95);
                    canvas.restoreToCount(translated);
                    break;
                default: break;
            }
            if (canvas.isHardwareAccelerated() && getWindowVisibility() == VISIBLE && isShown()) {
                postInvalidateDelayed(32L);
            }
        }

        private void rain(Canvas canvas, float width, float height, float time, int count, float speed) {
            skyPaint.setShader(null);
            skyPaint.setStyle(Paint.Style.STROKE);
            skyPaint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < count; i++) {
                float seed = weather.offsets[i];
                float progress = fract(time * (.29f + .23f * seed) * speed + weather.offsets[i + 29]);
                float x = width * weather.positions[i];
                float y = progress * (height + density * 21) - density * 21;
                float length = density * (9.5f + 15.5f * seed) * speed;
                float slant = density * (1.7f + seed * 1.8f) * speed;
                float fade = Math.min(1f, 4.2f * (1f - progress));
                int alpha = Math.round((dark ? 44 + seed * 126 : 39 + seed * 117) * fade);
                skyPaint.setStrokeWidth(density * (.37f + .44f * seed));
                skyPaint.setColor(Color.argb(Math.round(alpha * .56f), 220, 233, 249));
                canvas.drawLine(x, y, x - slant * .55f, y + length * .55f, skyPaint);
                skyPaint.setColor(Color.argb(alpha, 230, 239, 249));
                canvas.drawLine(x - slant * .5f, y + length * .5f, x - slant, y + length, skyPaint);
            }
            skyPaint.setStyle(Paint.Style.FILL);
        }
    }
}
