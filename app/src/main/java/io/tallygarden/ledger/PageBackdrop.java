package io.tallygarden.ledger;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

final class PageBackdrop extends View {
    static final int[] OVERVIEW_WARM = {0xff6e3e2c, 0xffc17253, 0xffd99880, 0xffe3b5a2};
    static final int[] OVERVIEW_COOL = {0xff2d596f, 0xff539cc0, 0xff7bbbd8, 0xffa4c8da};
    static final int[] OVERVIEW_BLUE = {0xff2f5071, 0xff548bc1, 0xff7ca9d8, 0xffa3c6e9};
    static final int[] OVERVIEW_INDIGO = {0xff2f4671, 0xff547ac1, 0xff7c9bd7, 0xffa3bce9};
    static final int[] OVERVIEW_SLATE = {0xff494d57, 0xff808795, 0xffa2a6b0, 0xffbec4ce};
    static final int[] OVERVIEW_GOLD = {0xff6e4c2c, 0xffc18a54, 0xffd9aa80, 0xffe7c9a8};
    static final int[] OVERVIEW_IDLE = {0xff494e51, 0xff838b91, 0xffa5acb1, 0xffc6c9cc};
    static final int[] HOUSING_RECEIPT = {0xff2d6d71, 0xff56bbc1, 0xff91e5e6, 0xffbcebec};
    static final int[] TRANSFER_RECEIPT = {0xff3d485f, 0xff7887a5, 0xffb3bbcf, 0xffc4ccd9};
    static final int[] CALENDAR = {0xff3d5973, 0xff7e98af, 0xffe9ebef, 0xfff0f0f2};
    static final int[] CALENDAR_YEAR = {0xff3d4046, 0xff70747a, 0xffd5d6d8, 0xfff1f1f3};
    static final int[] REPORT = {0xffe3e0f3, 0xffeeedf5, 0xfff1f1f3, 0xfff1f1f3};
    static final int[] WALLET = {0xffd9e2f6, 0xffe7eaf6, 0xfff0f0f3, 0xfff0f0f3};
    static final int[] ASSISTANT = {0xfff4e5da, 0xfff2eeeb, 0xfff0f0f2, 0xfff0f0f2};
    static final int[] NEUTRAL = {0xfff0f0f2, 0xfff0f0f2, 0xfff0f0f2, 0xfff0f0f2};
    static final int[] DARK_WARM = {0xff23140f, 0xff452719, 0xff583823, 0xff231a17};
    static final int[] DARK_COOL = {0xff13242e, 0xff203d50, 0xff385b70, 0xff192831};
    static final int[] DARK_OVERVIEW_BLUE = {0xff0e141a, 0xff1d3043, 0xff14202c, 0xff10161d};
    static final int[] DARK_OVERVIEW_INDIGO = {0xff0e121a, 0xff1d2a43, 0xff141d2c, 0xff10141d};
    static final int[] DARK_OVERVIEW_SLATE = {0xff131416, 0xff2d2f34, 0xff1e1f23, 0xff161719};
    static final int[] DARK_GOLD = {0xff17110b, 0xff442f1c, 0xff2b1f14, 0xff0d0d0f};
    static final int[] DARK_OVERVIEW_IDLE = {0xff24292e, 0xff37424b, 0xff49535c, 0xff202328};
    static final int[] DARK_HOUSING_RECEIPT = {0xff173034, 0xff285158, 0xff3e6e74, 0xff1c363a};
    static final int[] DARK_TRANSFER_RECEIPT = {0xff232a38, 0xff364359, 0xff4b5872, 0xff242d3c};
    static final int[] DARK_CALENDAR = {0xff1b1e25, 0xff20232a, 0xff0d0d0f, 0xff0d0d0f};
    static final int[] DARK_REPORT = {0xff1f1c34, 0xff14131e, 0xff0d0d0f, 0xff0d0d0f};
    static final int[] DARK_WALLET = {0xff161e38, 0xff10131f, 0xff0d0d0f, 0xff0d0d0f};
    static final int[] DARK_NEUTRAL = {0xff0d0d0f};
    private static final float[] CATEGORY_RECEIPT_STOPS = {0f, .43f, .79f, 1f};

    private final Paint gradient = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint watermark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] current = new int[4];
    private final ArgbEvaluator evaluator = new ArgbEvaluator();
    private Runnable refresh = () -> {};
    private ValueAnimator animator;
    private boolean cloud, darkCloud, earlyFade;
    private boolean overview;
    private boolean categoryReceipt;
    private String calendarMonth;
    private float monthEdge, monthBaseline;
    private WeatherEffect.Atmosphere calendarAtmosphere;

    PageBackdrop(Context context, int[] palette) {
        super(context);
        apply(palette);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setRefreshListener(Runnable callback) {
        refresh = callback;
    }

    void setCalendarAtmosphere(WeatherEffect.Atmosphere atmosphere) {
        if (calendarAtmosphere == atmosphere) return;
        calendarAtmosphere = atmosphere;
        invalidate();
    }

    static int[] categoryReceiptColors(int categoryColor, boolean dark) {
        float[] hsv = new float[3];
        Color.colorToHSV(categoryColor, hsv);
        float hue = hsv[0];
        float chroma = Math.min(1f, hsv[1] * 3.5f);
        int start = Color.HSVToColor(new float[]{hue, chroma * (dark ? .48f : .59f), dark ? .102f : .438f});
        int middle = Color.HSVToColor(new float[]{hue, chroma * (dark ? .57f : .58f), dark ? .272f : .746f});
        int end = Color.HSVToColor(new float[]{hue, chroma * (dark ? .515f : .376f), dark ? .145f : .886f});
        return new int[]{start, middle, end, end};
    }

    void useCategoryReceiptCurve() {
        categoryReceipt = true;
        updateShaders();
    }

    void setCalendarMonth(int month) {
        float unit = getResources().getDisplayMetrics().density * (11f / 12f);
        calendarMonth = Integer.toString(month);
        monthEdge = 5 * unit;
        monthBaseline = 266 * unit;
        watermark.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        watermark.setTextAlign(Paint.Align.RIGHT);
        watermark.setTextSize(207 * unit);
        watermark.setShader(new LinearGradient(0, 95 * unit, 0, monthBaseline,
                darkCloud ? 0x16ffffff : 0x2cffffff, darkCloud ? 0x07ffffff : 0x2bffffff, Shader.TileMode.CLAMP));
        invalidate();
    }

    void apply(int[] palette) {
        if (animator != null) animator.cancel();
        cloud = palette == CALENDAR || palette == DARK_CALENDAR;
        darkCloud = palette == DARK_CALENDAR;
        earlyFade = darkCloud || palette == DARK_REPORT || palette == DARK_WALLET || palette == WALLET;
        overview = palette == OVERVIEW_WARM || isCoolOverview(palette)
                || palette == OVERVIEW_GOLD || palette == OVERVIEW_IDLE || palette == OVERVIEW_SLATE
                || palette == DARK_WARM || palette == DARK_GOLD || palette == DARK_OVERVIEW_SLATE
                || palette == DARK_OVERVIEW_IDLE;
        for (int i = 0; i < current.length; i++) current[i] = paletteColor(palette, i);
        updateShaders();
    }

    static boolean isCoolOverview(int[] palette) {
        return palette == OVERVIEW_COOL || palette == DARK_COOL
                || palette == OVERVIEW_BLUE || palette == DARK_OVERVIEW_BLUE
                || palette == OVERVIEW_INDIGO || palette == DARK_OVERVIEW_INDIGO;
    }

    void moveTo(int[] palette) {
        if (animator != null) animator.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            apply(palette);
            refresh.run();
            return;
        }
        int[] origin = current.clone();
        animator = ValueAnimator.ofFloat(0, 1);
        animator.setDuration(245);
        animator.addUpdateListener(frame -> {
            float progress = (float) frame.getAnimatedValue();
            for (int i = 0; i < current.length; i++) {
                current[i] = (int) evaluator.evaluate(progress, origin[i], paletteColor(palette, i));
            }
            updateShaders();
            refresh.run();
        });
        animator.start();
    }

    private static int paletteColor(int[] palette, int position) {
        return palette[Math.min(position, palette.length - 1)];
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        updateShaders();
    }

    private void updateShaders() {
        if (getHeight() == 0) return;
        float[] stops = categoryReceipt ? CATEGORY_RECEIPT_STOPS : overview ? new float[]{0, .44f, .68f, 1}
                : new float[]{0, .27f, earlyFade ? .55f : .66f, 1};
        gradient.setShader(new LinearGradient(0, 0, 0, getHeight(), current, stops, Shader.TileMode.CLAMP));
        if (darkCloud) {
            glow.setShader(new RadialGradient(getWidth() * .15f, getHeight() * .12f, getWidth() * .66f,
                    new int[]{0x99616b7c, 0x33353b46, 0x00353b46}, null, Shader.TileMode.CLAMP));
        } else if (cloud) {
            glow.setShader(new RadialGradient(getWidth() * .61f, getHeight() * .12f, getWidth() * .68f,
                    new int[]{0x74e6eef7, 0x28b8ccda, 0x00b8ccda}, null, Shader.TileMode.CLAMP));
        } else {
            glow.setShader(null);
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), getHeight(), gradient);
        if (cloud) canvas.drawRect(0, 0, getWidth(), getHeight(), glow);
        if (cloud && calendarAtmosphere != null) calendarAtmosphere.drawBackdrop(canvas);
        if (calendarMonth != null) canvas.drawText(calendarMonth, getWidth() - monthEdge, monthBaseline, watermark);
    }
}
