package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/** Rounded glass lens. The sampled view must sit behind this frame in the same window. */
class GlassSurface extends FrameLayout {
    private static final float SAMPLE_SCALE = .64f;
    private static final ThreadLocal<Boolean> CAPTURING = new ThreadLocal<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final Matrix matrix = new Matrix();
    private final int[] position = new int[2], foregroundPosition = new int[2];
    private final float density, radius;
    private RuntimeShader optics;
    private final boolean dark;
    private SceneSample sample;
    private final Bitmap[] sampledBitmaps = new Bitmap[2];
    private final BitmapShader[] textures = new BitmapShader[2], detailTextures = new BitmapShader[2];
    private BitmapShader backdrop, detailBackdrop;
    private View foreground, foregroundFallback;
    private Bitmap foregroundBitmap;
    private Canvas foregroundCanvas;
    private BitmapShader foregroundShader;
    private boolean foregroundDirty, foregroundRendered;
    private Shader fallbackSheen, fallbackEdge;
    private ValueAnimator pressAnimator;
    private int tint = 0x66ffffff;
    private float thickness = 1f, lowerRim, rimWidth = 1f, whiteRim, whiteSpread = 1f;
    private float colorDetail, pressGain = 1f, foregroundScale = .69f;
    private float frost = 6.6f, bend = 10f, touchX, touchY, pressure;

    GlassSurface(Context context, float radiusDp) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        radius = radiusDp * density;
        dark = ThemeColors.dark(context);
        setWillNotDraw(false);
        setClipChildren(false);
    }

    void setBackdrop(View source) {
        setBackdropSample(source == null ? null : new SceneSample(this, source, frost));
    }

    /** Editors have a plain paper background and no scene to refract. */
    static GlassSurface editorBack(Context context, int diameter, Runnable action) {
        float size = diameter / context.getResources().getDisplayMetrics().density;
        GlassSurface back = new GlassSurface(context, size / 2);
        back.setTint(0xf2ffffff);
        back.setSoftShadow(size * 8 / 46, 0xff514656);
        back.setContentDescription("返回");
        back.setOnClickListener(view -> action.run());
        View arrow = new View(context) {
            private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            {
                ink.setColor(ThemeColors.text(context, 0xff1c1c1e));
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeCap(Paint.Cap.ROUND);
                ink.setStrokeJoin(Paint.Join.ROUND);
                ink.setStrokeWidth(1.85f);
                path.moveTo(20, 12);
                path.lineTo(4, 12);
                path.lineTo(11, 5);
                path.moveTo(4, 12);
                path.lineTo(11, 19);
            }
            @Override protected void onDraw(Canvas canvas) {
                canvas.scale(getWidth() / 24f, getHeight() / 24f);
                canvas.drawPath(path, ink);
            }
        };
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int glyph = Math.round(diameter * 59f / 138);
        back.addView(arrow, new LayoutParams(glyph, glyph, android.view.Gravity.CENTER));
        return back;
    }

    /** The search lens optics, scaled for toolbar controls and high-contrast white symbols. */
    void styleControl(boolean brightIcon) {
        setTint(brightIcon ? (dark ? 0x3f292736 : 0x24ffffff) : dark ? 0x40272833 : 0x32ffffff);
        setOptics(4.2f, 11.5f);
        setThickness(1.12f);
        setRimWidth(.72f);
        setWhiteRim(brightIcon ? .78f : 1f, brightIcon ? .4f : .85f);
        setColorDetail(.55f);
        setLowerRim(.32f);
        setSoftShadow(dark ? 2.5f : 4.5f, dark ? Color.BLACK : 0xff564e5c);
    }

    void setBackdropSample(SceneSample sample) {
        this.sample = sample;
        // Compile optics only on controls that have a background to refract.
        if (sample != null && Build.VERSION.SDK_INT >= 33 && optics == null) optics = new RuntimeShader(SOURCE);
        if (sample == null) {
            for (int i = 0; i < sampledBitmaps.length; i++) {
                sampledBitmaps[i] = null;
                textures[i] = detailTextures[i] = null;
            }
            backdrop = null;
            detailBackdrop = null;
        }
        refreshBackdrop();
    }

    void setTint(int color) {
        tint = ThemeColors.surface(getContext(), color);
        invalidate();
    }

    void setOptics(float blurDp, float refractionDp) {
        frost = blurDp;
        bend = refractionDp;
        if (sample != null && sample.anchor == this) sample.setFrost(blurDp);
        refreshBackdrop();
    }

    void setThickness(float thickness) {
        this.thickness = thickness;
        postInvalidateOnAnimation();
    }

    void setLowerRim(float strength) {
        lowerRim = strength;
        postInvalidateOnAnimation();
    }

    void setRimWidth(float width) {
        rimWidth = width;
        postInvalidateOnAnimation();
    }

    void setWhiteRim(float strength) {
        setWhiteRim(strength, 1f);
    }

    void setWhiteRim(float strength, float spread) {
        whiteRim = strength;
        whiteSpread = spread;
        postInvalidateOnAnimation();
    }

    void setColorDetail(float strength) {
        colorDetail = strength;
        postInvalidateOnAnimation();
    }

    void refractForeground(View source, View fallback) {
        refractForeground(source, fallback, .69f);
    }

    void refractForeground(View source, View fallback, float scale) {
        // The moving tab lens gets its shared sample after the labels are installed.
        if (Build.VERSION.SDK_INT < 33) return;
        foreground = source;
        foregroundFallback = fallback;
        foregroundScale = scale;
        refreshForeground();
    }

    void refreshForeground() {
        if (foreground == null) return;
        foregroundDirty = true;
        postInvalidateOnAnimation();
    }

    void setPressGain(float gain) {
        pressGain = gain;
    }

    void setGesturePressure(float x, float y, float amount) {
        touchX = x;
        touchY = y;
        pressure = amount;
        postInvalidateOnAnimation();
    }

    void setSoftShadow(float elevationDp, int color) {
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                float corner = Math.min(radius, Math.min(view.getWidth(), view.getHeight()) * .5f);
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
            }
        });
        setElevation(elevationDp * density);
        if (Build.VERSION.SDK_INT >= 28) {
            setOutlineAmbientShadowColor(color);
            setOutlineSpotShadowColor(color);
        }
    }

    void refreshBackdrop() {
        if (sample != null) sample.dirty = true;
        // Scroll and tab animations already run on the UI thread. Invalidate the
        // entire rail now so the lenses join the same traversal as the page.
        if (sample != null && sample.navigation) invalidate();
        else postInvalidateOnAnimation();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        bounds.set(0, 0, w, h);
        if (sample != null) sample.dirty = true;
        if (w > 0 && h > 0) {
            if (w <= h + 1) {
                fallbackSheen = new RadialGradient(w * .5f, h * .5f, Math.max(w, h) * .6f,
                        new int[]{Color.TRANSPARENT, dark ? 0x04e5edff : 0x27ffffff,
                                dark ? 0x33e5edff : 0xbaffffff},
                        new float[]{0, .65f, 1}, Shader.TileMode.CLAMP);
            } else {
                fallbackSheen = new LinearGradient(0, 0, 0, h,
                        new int[]{dark ? 0x36e9ecff : 0xd8ffffff, dark ? 0x09ffffff : 0x17ffffff,
                                0x00ffffff, dark ? 0x1ae9ecff : 0xa0ffffff},
                        new float[]{0f, .14f, .65f, 1f}, Shader.TileMode.CLAMP);
            }
            if (dark) {
                fallbackEdge = new LinearGradient(0, 0, w * .38f, h,
                        new int[]{0x81eef0f8, 0x27a5a9b6, 0x40c5c7d0},
                        new float[]{0, .55f, 1}, Shader.TileMode.CLAMP);
            }
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchX = event.getX();
                touchY = event.getY();
                animatePressure(1f, 125);
                break;
            case MotionEvent.ACTION_MOVE:
                touchX = event.getX();
                touchY = event.getY();
                postInvalidateOnAnimation();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animatePressure(0f, 245);
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    private void animatePressure(float target, int duration) {
        if (pressAnimator != null) pressAnimator.cancel();
        pressAnimator = ValueAnimator.ofFloat(pressure, target);
        pressAnimator.setInterpolator(new DecelerateInterpolator());
        pressAnimator.setDuration(duration);
        pressAnimator.addUpdateListener(animator -> {
            pressure = (float) animator.getAnimatedValue();
            postInvalidateOnAnimation();
        });
        pressAnimator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (pressAnimator != null) pressAnimator.cancel();
        pressure = 0f;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        foregroundRendered = false;
        if (getWidth() == 0 || getHeight() == 0) return;
        boolean layeredCapture = Boolean.TRUE.equals(CAPTURING.get());
        float corner = Math.min(radius, Math.min(getWidth(), getHeight()) * .5f);
        if (!layeredCapture && sample != null) bindSample();
        if (Build.VERSION.SDK_INT >= 33 && optics != null && backdrop != null
                && canvas.isHardwareAccelerated() && !layeredCapture) {
            foregroundRendered = bindForeground();
            optics.setInputShader("content", backdrop);
            optics.setInputShader("detail", detailBackdrop == null ? backdrop : detailBackdrop);
            optics.setInputShader("foreground", foregroundRendered ? foregroundShader : backdrop);
            optics.setFloatUniform("size", getWidth(), getHeight());
            optics.setFloatUniform("corner", corner);
            optics.setFloatUniform("dp", density);
            float blur = density * frost * .28f;
            optics.setFloatUniform("blur", blur * sample.horizontalFrost, blur);
            // The shared bottom sample includes padding below the scene. Keep rays inside its real rows.
            float backdropBottom = sample.preserveDetail
                    ? (sample.sourceBottom - position[1] - .5f - sample.blurY / sample.scale)
                            / Math.max(.001f, getScaleY())
                    : 0f;
            optics.setFloatUniform("backdropBottom", backdropBottom);
            optics.setFloatUniform("bend", density * bend);
            optics.setFloatUniform("thickness", thickness);
            optics.setFloatUniform("night", dark ? 1f : 0f);
            optics.setFloatUniform("lowerRim", lowerRim);
            optics.setFloatUniform("rimWidth", rimWidth);
            optics.setFloatUniform("whiteRim", whiteRim);
            optics.setFloatUniform("whiteSpread", whiteSpread);
            optics.setFloatUniform("colorDetail", detailBackdrop == null ? 0f : colorDetail);
            optics.setFloatUniform("foregroundEnabled", foregroundRendered ? 1f : 0f);
            optics.setFloatUniform("foregroundScale", foregroundScale);
            optics.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f,
                    Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
            optics.setFloatUniform("touch", touchX, touchY, pressure * pressGain);
            paint.setShader(optics);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(bounds, corner, corner, paint);
            paint.setShader(null);
        } else {
            drawFallback(canvas, corner, !layeredCapture);
        }
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (foregroundRendered && child == foregroundFallback) return false;
        return super.drawChild(canvas, child, drawingTime);
    }

    private boolean bindForeground() {
        if (Build.VERSION.SDK_INT < 33 || foreground == null
                || foreground.getWidth() == 0 || foreground.getHeight() == 0) return false;
        float scaleX = getScaleX(), scaleY = getScaleY();
        if (scaleX <= 0f || scaleY <= 0f) return false;
        int width = foreground.getWidth(), height = foreground.getHeight();
        if (foregroundBitmap == null || foregroundBitmap.getWidth() != width || foregroundBitmap.getHeight() != height) {
            foregroundBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            foregroundCanvas = new Canvas(foregroundBitmap);
            foregroundShader = new BitmapShader(foregroundBitmap, Shader.TileMode.DECAL, Shader.TileMode.DECAL);
            foregroundShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            foregroundDirty = true;
        }
        if (foregroundDirty) {
            foregroundBitmap.eraseColor(Color.TRANSPARENT);
            foreground.draw(foregroundCanvas);
            foregroundDirty = false;
        }
        foreground.getLocationInWindow(foregroundPosition);
        matrix.setScale(1f / scaleX, 1f / scaleY);
        matrix.postTranslate((foregroundPosition[0] - position[0]) / scaleX,
                (foregroundPosition[1] - position[1]) / scaleY);
        foregroundShader.setLocalMatrix(matrix);
        return true;
    }

    private void bindSample() {
        Bitmap buffer = sample.capture();
        if (sample.navigation && sample.dirty) postInvalidateOnAnimation();
        int slot = sample.published;
        if (sampledBitmaps[slot] != buffer) {
            sampledBitmaps[slot] = buffer;
            textures[slot] = sampleTexture(buffer);
            detailTextures[slot] = buffer == null ? null : sampleTexture(sample.details[slot]);
        }
        backdrop = textures[slot];
        detailBackdrop = detailTextures[slot];
        if (backdrop == null) return;
        getLocationInWindow(position);
        float scaleX = getScaleX(), scaleY = getScaleY();
        if (scaleX <= 0f || scaleY <= 0f) return;
        matrix.setScale(1f / (sample.scale * scaleX), 1f / (sample.scale * scaleY));
        matrix.postTranslate((sample.anchorPosition[0] - position[0] - sample.margin) / scaleX,
                (sample.anchorPosition[1] - position[1] - sample.margin) / scaleY);
        backdrop.setLocalMatrix(matrix);
        if (detailBackdrop != null) detailBackdrop.setLocalMatrix(matrix);
    }

    private static BitmapShader sampleTexture(Bitmap image) {
        if (image == null) return null;
        BitmapShader texture = new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        if (Build.VERSION.SDK_INT >= 33) texture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return texture;
    }

    /** A scene capture is shared by the rail, the search button and the moving lens. */
    static final class SceneSample {
        private final View anchor;
        private final int[] anchorPosition = new int[2], sourcePosition = new int[2], dirtyPosition = new int[2];
        private final int margin, base;
        private final float horizontalFrost, scale;
        private final boolean navigation, preserveDetail;
        private int blurX, blurY, sourceBottom;
        private int[] averageX, averageY;
        private View source, outgoing;
        private Bitmap outgoingLayer;
        private final Paint fade = new Paint();
        private boolean dirty = true;
        private final Bitmap[] buffers = new Bitmap[2], details = new Bitmap[2];
        private Bitmap staging;
        private int published;
        private long capturedAt = -1;
        private Canvas canvas;
        private int[] pixels, pass;

        SceneSample(View anchor, View source, float frost) {
            this(anchor, source, frost, 1f, false);
        }

        SceneSample(View anchor, View source, float frost, float horizontalFrost, boolean navigation) {
            this.anchor = anchor;
            this.source = source;
            this.horizontalFrost = horizontalFrost;
            this.navigation = navigation;
            this.preserveDetail = navigation && Build.VERSION.SDK_INT >= 33;
            float dp = anchor.getResources().getDisplayMetrics().density;
            // Keep the rail's detail, but don't resample a soft page gradient at screen density.
            scale = navigation ? Math.min(SAMPLE_SCALE, 1.1f / dp)
                    : source instanceof PageBackdrop ? Math.min(SAMPLE_SCALE, .55f / dp) : SAMPLE_SCALE;
            margin = (int) Math.ceil(dp * 34f);
            setFrost(frost);
            base = ThemeColors.dark(anchor.getContext()) ? PageBackdrop.DARK_NEUTRAL[0] : 0xfff1f1f3;
        }

        private void setFrost(float frost) {
            float radius = anchor.getResources().getDisplayMetrics().density * frost * scale * .72f;
            blurX = Math.round(radius * horizontalFrost);
            blurY = Math.round(radius);
            averageX = averages(blurX);
            averageY = blurY == blurX ? averageX : averages(blurY);
        }

        // Each channel sum is between 0 and 255 * window. Reuse exact integer averages
        // across all four blur passes instead of dividing three times per pixel per pass.
        private static int[] averages(int radius) {
            int window = radius * 2 + 1;
            int[] values = new int[255 * window + 1];
            for (int sum = 0; sum < values.length; sum++) values[sum] = sum / window;
            return values;
        }

        void setScenes(View source, View outgoing) {
            this.source = source;
            this.outgoing = outgoing;
            outgoingLayer = null;
            dirty = true;
        }

        boolean affectsSample(View view, View target) {
            if (dirty || (view != source && view != outgoing) || !anchor.isAttachedToWindow()
                    || Boolean.TRUE.equals(CAPTURING.get())) return false;
            if (target == view || !target.isLaidOut() || !target.isAttachedToWindow()) return true;
            target.getLocationInWindow(dirtyPosition);
            int top = anchorPosition[1] - margin;
            int bottom = anchorPosition[1] + anchor.getHeight() + margin;
            return dirtyPosition[1] < bottom && dirtyPosition[1] + target.getHeight() > top;
        }

        private Bitmap capture() {
            Bitmap current = buffers[published];
            if (source == null || !source.isLaidOut() || anchor.getWidth() == 0 || anchor.getHeight() == 0) {
                return navigation ? current : null;
            }
            long frame = anchor.getDrawingTime();
            if (current != null && (!dirty || (navigation && frame == capturedAt))) return current;
            int width = (int) Math.ceil((anchor.getWidth() + margin * 2) * scale);
            int height = (int) Math.ceil((anchor.getHeight() + margin * 2) * scale);
            if (staging == null || staging.getWidth() != width || staging.getHeight() != height) {
                staging = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                canvas = new Canvas(staging);
                outgoingLayer = null;
                if (navigation) {
                    for (int i = 0; i < buffers.length; i++) {
                        buffers[i] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        if (preserveDetail) details[i] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    }
                } else {
                    buffers[0] = staging;
                }
                pixels = new int[width * height];
                pass = new int[width * height];
            }
            dirty = false;
            // The render thread may still be sampling the previous frame. Never
            // erase or draw page layers directly into a published rail texture.
            staging.eraseColor(base);
            anchor.getLocationInWindow(anchorPosition);
            CAPTURING.set(true);
            try {
                drawScene(canvas, source);
                if (outgoing != null && outgoing.getAlpha() > 0f) {
                    // The outgoing scene no longer accepts input. Fade its sampled strip
                    // without redrawing the old view hierarchy in software on every frame.
                    if (outgoingLayer == null) {
                        outgoingLayer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        drawScene(new Canvas(outgoingLayer), outgoing);
                    }
                    fade.setAlpha(Math.round(outgoing.getAlpha() * 255));
                    canvas.drawBitmap(outgoingLayer, 0, 0, fade);
                }
            } finally {
                CAPTURING.remove();
            }
            int next = navigation ? 1 - published : 0;
            boolean blur = Math.max(blurX, blurY) >= 2;
            if (blur || navigation) {
                staging.getPixels(pixels, 0, width, 0, 0, width, height);
                if (details[next] != null) details[next].setPixels(pixels, 0, width, 0, 0, width, height);
            }
            if (blur) {
                for (int i = 0; i < 2; i++) {
                    blurLines(pixels, pass, width, height, 1, width, blurX, averageX);
                    blurLines(pass, pixels, height, width, width, 1, blurY, averageY);
                }
            }
            if (blur || navigation) buffers[next].setPixels(pixels, 0, width, 0, 0, width, height);
            published = next;
            capturedAt = frame;
            return buffers[published];
        }

        private void drawScene(Canvas canvas, View view) {
            view.getLocationInWindow(sourcePosition);
            if (view == source) sourceBottom = sourcePosition[1] + view.getHeight();
            int restore = canvas.save();
            canvas.scale(scale, scale);
            canvas.translate(sourcePosition[0] - anchorPosition[0] + margin,
                    sourcePosition[1] - anchorPosition[1] + margin);
            view.draw(canvas);
            canvas.restoreToCount(restore);
        }
    }

    private static void blurLines(int[] input, int[] output, int length, int lines,
            int step, int stride, int radius, int[] average) {
        int last = length - 1;
        for (int row = 0; row < lines; row++) {
            int start = row * stride;
            int first = input[start];
            int red = ((first >> 16) & 255) * (radius + 1);
            int green = ((first >> 8) & 255) * (radius + 1);
            int blue = (first & 255) * (radius + 1);
            for (int i = 1; i <= radius; i++) {
                int color = input[start + Math.min(i, last) * step];
                red += (color >> 16) & 255;
                green += (color >> 8) & 255;
                blue += color & 255;
            }
            for (int i = 0, index = start; i < length; i++, index += step) {
                output[index] = 0xff000000 | (average[red] << 16) | (average[green] << 8) | average[blue];
                int leaving = input[start + Math.max(0, i - radius) * step];
                int entering = input[start + Math.min(last, i + radius + 1) * step];
                red += ((entering >> 16) & 255) - ((leaving >> 16) & 255);
                green += ((entering >> 8) & 255) - ((leaving >> 8) & 255);
                blue += (entering & 255) - (leaving & 255);
            }
        }
    }

    private void drawFallback(Canvas canvas, float corner, boolean allowSample) {
        if (allowSample && backdrop != null) {
            paint.setShader(backdrop);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(bounds, corner, corner, paint);
            paint.setShader(null);
        }
        paint.setColor(tint);
        canvas.drawRoundRect(bounds, corner, corner, paint);
        paint.setShader(fallbackSheen);
        paint.setColor(Color.WHITE);
        canvas.drawRoundRect(bounds, corner, corner, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        float inset = density * (rimWidth + (dark ? 0 : whiteRim * .75f)) * .5f;
        paint.setStrokeWidth(inset * 2f);
        paint.setColor(dark ? Color.WHITE : 0xd9ffffff);
        paint.setShader(fallbackEdge);
        canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset, corner, corner, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private static final String SOURCE = String.join("\n",
            "uniform shader content;",
            "uniform shader detail;",
            "uniform shader foreground;",
            "uniform float2 size;",
            "uniform float corner;",
            "uniform float dp;",
            "uniform float2 blur;",
            "uniform float backdropBottom;",
            "uniform float bend;",
            "uniform float thickness;",
            "uniform float night;",
            "uniform float lowerRim;",
            "uniform float rimWidth;",
            "uniform float whiteRim;",
            "uniform float whiteSpread;",
            "uniform float colorDetail;",
            "uniform float foregroundEnabled;",
            "uniform float foregroundScale;",
            "uniform float4 tint;",
            "uniform float3 touch;",
            "float distanceToEdge(float2 xy) {",
            "    float2 q = abs(xy - size * 0.5) - (size * 0.5 - corner);",
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;",
            "}",
            "float colorRange(half3 color) {",
            "    return float(max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b)));",
            "}",
            "float broadColor(float2 ray, half3 middle) {",
            "    if (colorRange(middle) <= 0.12) return 0.0;",
            "    float2 span = float2(4.2 * dp, 0);",
            "    half3 left = detail.eval(ray - span).rgb;",
            "    half3 right = detail.eval(ray + span).rgb;",
            "    float range = min(colorRange(middle), min(colorRange(left), colorRange(right)));",
            "    float spread = max(length(float3(left - middle)), length(float3(right - middle)));",
            "    return smoothstep(0.12, 0.23, range) * (1.0 - smoothstep(0.035, 0.13, spread));",
            "}",
            "float apertureAt(float y) {",
            "    float rounded = max(0.0, abs(y - size.y * 0.5) - (size.y * 0.5 - corner));",
            "    return size.x * 0.5 - corner + sqrt(max(0.0, corner * corner - rounded * rounded));",
            "}",
            "half4 main(float2 xy) {",
            "    float edge = max(0.0, -distanceToEdge(xy));",
            "    float2 normal = float2(distanceToEdge(xy + float2(1,0)) - distanceToEdge(xy - float2(1,0)),",
            "                          distanceToEdge(xy + float2(0,1)) - distanceToEdge(xy - float2(0,1)));",
            "    normal = normal / max(length(normal), 0.001);",
            "    float bevel = 1.0 - smoothstep(0.0, 10.0 * thickness * dp, edge);",
            "    float rim = exp(-edge / (6.4 * thickness * dp));",
            "    float2 delta = xy - touch.xy;",
            "    float stress = touch.z * exp(-dot(delta, delta) / (size.y * size.y * 0.42));",
            "    bool lifted = foregroundEnabled > 0.5;",
            "    bool lightRail = backdropBottom > 0.0 && night < 0.5;",
            "    float flank = lifted ? smoothstep(0.43, 0.91, abs(xy.x * 2.0 / size.x - 1.0)) : 0.0;",
            "    float2 fromCenter = xy - size * 0.5;",
            "    float2 p = xy + normal * bend * (pow(bevel, 1.5) * 1.3 + rim * 0.3 + stress * 0.24)",
            "                   + fromCenter * (1.0 - thickness) * 0.20 + delta * (0.055 * stress);",
            "    float2 b = blur;",
            "    float channelShift = bevel * bevel * dp * (2.0 + 8.0 * max(0.0, thickness - 1.0))",
            "                         * (1.0 - 0.39 * flank);",
            "    if (backdropBottom > 0.0) {",
            "        p.y = min(p.y, backdropBottom - max(b.y, abs(normal.y) * channelShift));",
            "    }",
            "    half3 centerRay = content.eval(p).rgb;",
            "    float pulledShadow = 0.0;",
            "    if (lifted && lightRail) {",
            "        float rayX = p.x - size.x * 0.5;",
            "        float aperture = apertureAt(xy.y);",
            "        float overflow = abs(rayX) - aperture;",
            "        if (overflow > 0.0) {",
            "            float vivid = smoothstep(0.065, 0.17, colorRange(centerRay));",
            "            float side = smoothstep(0.46, 0.82, abs(normal.x));",
            "            float containment = vivid * side * smoothstep(0.0, 1.8 * dp, overflow);",
            "            float checked = max(0.0, aperture - 4.3 * dp);",
            "            p.x = size.x * 0.5 + mix(rayX, clamp(rayX, -checked, checked), containment);",
            "            centerRay = content.eval(p).rgb;",
            "        }",
            "        float shoulder = smoothstep(0.18, 0.58, abs(fromCenter.x) * 2.0 / size.x)",
            "                         * smoothstep(0.6 * dp, 2.9 * dp, edge);",
            "        if (shoulder > 0.0) {",
            "            float2 contact = touch.xy - size * 0.5;",
            "            float engagement = smoothstep(0.0, 0.6, touch.z);",
            "            float lateral = engagement * smoothstep(0.45 * dp, 5.1 * dp, abs(contact.x));",
            "            float lower = engagement * smoothstep(0.04, 0.125, contact.y / size.y);",
            "            float projection = mix(0.56 + 0.08 * lateral, 0.51, lower);",
            "            float2 projected = float2(size.x * 0.5 + fromCenter.x * projection, p.y);",
            "            float broad = broadColor(projected, detail.eval(projected).rgb);",
            "            float sampledX = mix(p.x, projected.x, broad * shoulder);",
            "            float repair = smoothstep(0.85 * dp, 4.8 * dp, edge) * smoothstep(0.20, 0.65, flank)",
            "                           * (1.0 - smoothstep(0.10, 0.74, broad))",
            "                           * (1.0 - smoothstep(0.045, 0.135, colorRange(centerRay)));",
            "            if (repair > 0.0) {",
            "                // A second ray can carry a wide color through a clear shoulder. Require",
            "                // the same color below the output point so thin marks stay single.",
            "                float2 footprint = float2(xy.x, p.y);",
            "                half3 underneath = detail.eval(footprint).rgb;",
            "                if (colorRange(underneath) > 0.12) {",
            "                    float2 adjacent = mix(projected, footprint, 0.44);",
            "                    half3 secondary = detail.eval(adjacent).rgb;",
            "                    float match = 1.0 - smoothstep(0.045, 0.16, length(float3(underneath - secondary)));",
            "                    sampledX = mix(sampledX, adjacent.x, repair * match * broadColor(adjacent, secondary));",
            "                }",
            "            }",
            "            if (sampledX != p.x) {",
            "                p.x = sampledX;",
            "                centerRay = content.eval(p).rgb;",
            "            }",
            "        }",
            "        if (xy.y > size.y * 0.51) {",
            "            float lower = smoothstep(0.51, 0.66, xy.y / size.y);",
            "            float2 shift = fromCenter * float2(0.21, 0.14) * lower;",
            "            half3 magnifiedRay = content.eval(p - shift).rgb;",
            "            float vivid = max(colorRange(centerRay), colorRange(magnifiedRay));",
            "            float neutral = 1.0 - smoothstep(0.045, 0.13, vivid);",
            "            float shadow = float(dot(centerRay - magnifiedRay, half3(0.2126, 0.7152, 0.0722)));",
            "            pulledShadow = neutral * smoothstep(0.025, 0.11, shadow);",
            "            p -= shift * neutral;",
            "            centerRay = mix(centerRay, magnifiedRay, half(neutral));",
            "        }",
            "    }",
            "    half3 blurred = centerRay * 0.36;",
            "    blurred += content.eval(p + float2(b.x, 0)).rgb * 0.16;",
            "    blurred += content.eval(p - float2(b.x, 0)).rgb * 0.16;",
            "    blurred += content.eval(p + float2(0, b.y)).rgb * 0.16;",
            "    blurred += content.eval(p - float2(0, b.y)).rgb * 0.16;",
            "    bool darkRail = backdropBottom > 0.0 && night > 0.5;",
            "    half3 color = mix(blurred, half3(content.eval(p - normal * channelShift).r,",
            "                                      blurred.g, content.eval(p + normal * channelShift).b),",
            "                      half(bevel * (darkRail ? 0.64 : 1.0)",
            "                           * (0.36 + 0.34 * max(0.0, thickness - 1.0))));",
            "    if (colorDetail > 0.0) {",
            "        half3 direct = detail.eval(p).rgb;",
            "        float vivid = float(max(direct.r, max(direct.g, direct.b)) - min(direct.r, min(direct.g, direct.b)));",
            "        float strength = smoothstep(0.045, 0.25, vivid) * smoothstep(1.5 * dp, 5.0 * dp, edge);",
            "        if (lightRail) strength *= 1.0 - smoothstep(0.10, 0.32, length(float3(direct - color)));",
            "        color = mix(color, direct, half(0.52 * colorDetail * strength));",
            "    }",
            "    float chroma = float(max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b)));",
            "    if (lightRail) {",
            "        float lightness = float(dot(color, half3(0.2126, 0.7152, 0.0722)));",
            "        float darkDetail = (1.0 - smoothstep(0.43, 0.74, lightness))",
            "                         * (1.0 - smoothstep(0.085, 0.25, chroma));",
            "        if (darkDetail > 0.01) {",
            "            float2 spread = b * float2(2.15, 2.05);",
            "            half3 soft = content.eval(p + float2(spread.x, 0)).rgb;",
            "            soft += content.eval(p - float2(spread.x, 0)).rgb;",
            "            soft += content.eval(float2(p.x, min(p.y + spread.y, backdropBottom))).rgb;",
            "            soft += content.eval(p - float2(0, spread.y)).rgb;",
            "            color = mix(color, soft * 0.25, half(0.41 * darkDetail));",
            "        }",
            "    }",
            "    color = mix(color, half3(tint.rgb), half(tint.a));",
            "    float facing = clamp(dot(normal, normalize(float2(-0.48, -0.88))), -1.0, 1.0);",
            "    float glint = pow(abs(facing), 2.3);",
            "    float edgeDepth = edge / (dp * rimWidth);",
            "    float edgeLine = exp(-edgeDepth / 0.92) * (0.62 + 0.37 * glint);",
            "    float distanceToLip = (edgeDepth - 1.45) / (2.0 + thickness);",
            "    float lip = exp(-distanceToLip * distanceToLip);",
            "    float rimLight = exp(-edgeDepth / (6.4 * thickness));",
            "    float sheen = edgeLine + lip * (0.13 + 0.30 * glint) + rimLight * (0.04 + 0.18 * glint) + stress * 0.09;",
            "    half3 highlight = mix(half3(0.92, 0.96, 1.0), half3(1.0, 0.99, 0.98), half(0.5 + facing * 0.5));",
            "    if (lightRail) {",
            "        float cool = smoothstep(0.025, 0.18, float(color.b - color.r))",
            "                   * smoothstep(-0.025, 0.04, float(color.b - color.g));",
            "        float upper = smoothstep(0.1, 0.95, -normal.y) * exp(-edgeDepth / (7.5 * thickness));",
            "        color = min(half3(1.0), color + half3(0.018, 0.030, 0.065) * half(cool));",
            "        color = mix(color, half3(0.96, 0.98, 1.0), half(0.27 * cool * upper));",
            "    }",
            "    float baseGlint = lowerRim * smoothstep(0.25, 0.96, normal.y) * exp(-edgeDepth / 2.8)",
            "                    * smoothstep(0.02, 0.16, chroma);",
            "    highlight = mix(highlight, half3(0.78, 0.95, 0.97), half(baseGlint));",
            "    if (night > 0.5) {",
            "        float upper = smoothstep(0.06, 0.9, -normal.y);",
            "        sheen = edgeLine * (0.27 + 0.15 * upper) + lip * (0.04 + 0.09 * upper)",
            "                + rimLight * (0.025 + 0.045 * upper) + stress * 0.065;",
            "        color = mix(color, max(color, half3(0.086, 0.086, 0.10)), half(0.75));",
            "        highlight = mix(half3(0.80, 0.80, 0.85), half3(0.94, 0.94, 0.97), half(upper));",
            "        if (darkRail) {",
            "            half3 luma = half3(0.2126, 0.7152, 0.0722);",
            "            float brightness = float(dot(color, luma));",
            "            float compression = smoothstep(0.15, 0.37, brightness)",
            "                                * (1.0 - 0.80 * smoothstep(0.045, 0.22, chroma));",
            "            color = mix(color, half3(0.112, 0.112, 0.125) + 0.38 * (color - half3(0.112)),",
            "                        half(compression));",
            "            float edgeDp = edge / dp;",
            "            float upperShoulder = upper * smoothstep(0.48, 0.96, edgeDp)",
            "                                  * (1.0 - smoothstep(2.65, 4.15, edgeDp));",
            "            sheen *= 1.0 - 0.42 * upperShoulder;",
            "            if (lifted) {",
            "                color = mix(color, max(color, half3(0.157, 0.157, 0.171)), half(0.78));",
            "            }",
            "            float lower = smoothstep(0.12, 0.94, normal.y);",
            "            if (lower > 0.0) {",
            "                float2 inward = xy - normal * dp * 13.5;",
            "                float reflection = smoothstep(0.08, 0.30, float(dot(content.eval(inward).rgb, luma)));",
            "                float lowerLine = exp(-edgeDepth / 0.86);",
            "                float lowerShoulder = exp(-edgeDepth / (9.0 * thickness));",
            "                sheen += lower * (lowerLine * (0.10 + 0.17 * reflection)",
            "                                  + lowerShoulder * (0.018 + 0.11 * reflection));",
            "                highlight = mix(highlight, half3(0.94, 0.77, 0.68),",
            "                                half(0.75 * lower * reflection * exp(-edgeDepth / 3.8)));",
            "            }",
            "        }",
            "    }",
            "    float coloredGlare = (night < 0.5 ? 0.24 * whiteRim : 0.0) * smoothstep(0.04, 0.21, chroma);",
            "    color = mix(color, highlight, half(clamp(sheen * (1.0 - coloredGlare), 0.0, 1.0)));",
            "    if (night < 0.5 && whiteRim > 0.0) {",
            "        float depth = edge / dp;",
            "        float neutral = 1.0 - smoothstep(0.025, 0.19, chroma);",
            "        float clearEdge = 1.0 - smoothstep(0.35, 2.15, depth);",
            "        float diffuseEdge = 1.0 - smoothstep(4.25, 8.3, depth);",
            "        color = mix(color, half3(1.0), half(whiteRim * mix(clearEdge, diffuseEdge, neutral * whiteSpread)));",
            "    }",
            "    if (lifted) {",
            "        if (lightRail) {",
            "            float neutral = 1.0 - smoothstep(0.085, 0.23, chroma);",
            "            float lower = smoothstep(0.52, 0.79, xy.y / size.y);",
            "            float diffuse = (0.56 + 0.34 * lower) * flank * neutral * (1.0 - 0.54 * pulledShadow);",
            "            color = mix(color, half3(0.995, 0.995, 1.0), half(diffuse));",
            "        }",
            "        float2 label = size * 0.5 + (xy - size * 0.5) * foregroundScale",
            "                       + normal * dp * (9.2 * bevel * bevel + 1.3 * rim) + delta * (0.035 * stress);",
            "        float2 fringe = normal * dp * (2.0 * bevel * bevel * bevel) * (1.0 - 0.47 * flank);",
            "        half4 redInk = foreground.eval(label - fringe);",
            "        half4 centerInk = foreground.eval(label);",
            "        half4 blueInk = foreground.eval(label + fringe);",
            "        half opacity = half(smoothstep(0.0, 0.9 * dp, edge) * (1.0 - 0.62 * flank));",
            "        half3 coverage = half3(redInk.a, centerInk.a, blueInk.a) * opacity;",
            "        color = color * (1.0 - coverage) + half3(redInk.r, centerInk.g, blueInk.b) * opacity;",
            "    }",
            "    return half4(color, 1.0);",
            "}");
}
