package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.Consumer;

final class BaseCurrencySheet extends Dialog {
    private static final int INK = 0xff1c1c1e, MUTED = 0xff64656b, PAPER = 0xfffefefe;
    private final Activity host;
    private final float unit;
    private final boolean dark;
    private final FrameLayout stage;
    private final LinearLayout panel;
    private boolean closing;

    static void show(Activity host, String base, Consumer<String> chosen) {
        new BaseCurrencySheet(host, base, chosen).show();
    }

    private BaseCurrencySheet(Activity host, String base, Consumer<String> chosen) {
        super(host, android.R.style.Theme_Material_Light_NoActionBar);
        this.host = host;
        unit = host.getResources().getDisplayMetrics().density * (11f / 12f);
        dark = ThemeColors.dark(host);
        stage = new FrameLayout(host);
        stage.setOnClickListener(view -> dismiss());
        panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        stage.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        panel.setBackground(surface(ThemeColors.surface(host, PAPER), 34, 0, true));
        if (Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle("本位币");

        FrameLayout gripArea = new FrameLayout(host);
        gripArea.setContentDescription("关闭本位币");
        gripArea.setOnClickListener(view -> dismiss());
        View grip = new View(host);
        grip.setBackground(surface(ThemeColors.text(host, MUTED), 4, 0, false));
        FrameLayout.LayoutParams gripLayout = new FrameLayout.LayoutParams(dp(35), dp(4.5f),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        gripLayout.topMargin = dp(24);
        gripArea.addView(grip, gripLayout);
        panel.addView(gripArea, new LinearLayout.LayoutParams(-1, dp(45)));
        gripArea.setOnTouchListener(new View.OnTouchListener() {
            private float start;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        start = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        panel.setTranslationY(Math.max(0, event.getRawY() - start));
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (panel.getTranslationY() > dp(55)) dismiss();
                        else if (panel.getTranslationY() < dp(5)) view.performClick();
                        else resetPosition();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        resetPosition();
                        return true;
                    default:
                        return true;
                }
            }
        });

        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout choices = new LinearLayout(host);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setPadding(dp(13), 0, dp(13), dp(16));
        scroll.addView(choices, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        addHeading(choices, "本位币", 19, INK, true, 6, 0);
        addHeading(choices, "概览、日历、报告、净资产和预算都折算成本位币来算。账户、每一笔流水和周期账单还是原来的币种，不会改",
                14, MUTED, false, 7, 23);

        ExchangeRates rates = new ExchangeRates(host);
        for (int i = 0; i < ExchangeRates.FIAT.length; i++) {
            String code = ExchangeRates.FIAT[i];
            boolean selected = code.equals(base);
            String summary = selected ? "现在用的" : rateLabel(rates, code, base);
            LinearLayout line = currencyRow(code, summary, selected);
            line.setMinimumHeight(dp(79));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = dp(i == 0 ? 12 : 2);
            choices.addView(line, size);
            line.setOnClickListener(view -> {
                close(() -> chosen.accept(code));
            });
        }
        stage.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                left = safe.left;
                top = safe.top;
                right = safe.right;
                bottom = safe.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            // Keep the grip below the status bar and constrain only the scrollable list.
            stage.setPadding(left, Math.max(dp(67), top + dp(27)), right, 0);
            panel.setPadding(0, 0, 0, bottom);
            return insets;
        });
        setContentView(stage);
    }

    private void addHeading(LinearLayout choices, String value, float size, int tint, boolean bold, int top, int sides) {
        TextView title = label(value, size, tint, bold);
        title.setGravity(Gravity.CENTER);
        title.setLineSpacing(dp(2), 1);
        title.setPadding(dp(sides), 0, dp(sides), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        choices.addView(title, params);
    }

    private LinearLayout currencyRow(String code, String subheading, boolean selected) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(8), dp(26), dp(8));
        if (selected) row.setBackground(surface(ThemeColors.surface(host, 0xffefeff2), 20, 0, false));
        row.setSelected(selected);
        String symbol = symbol(code);
        TextView mark = label(symbol, symbol.length() > 1 ? 13 : 18, INK, true);
        mark.setTypeface(ReferenceAssets.numbers(host, 900));
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(surface(ThemeColors.surface(host, PAPER), 13, dark ? 0xff48484d : 0xffe8e8ea, false));
        row.addView(mark, new LinearLayout.LayoutParams(dp(43), dp(43)));
        LinearLayout labels = new LinearLayout(host);
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams width = new LinearLayout.LayoutParams(0, -2, 1);
        width.leftMargin = dp(18);
        row.addView(labels, width);
        labels.addView(label(ExchangeRates.currencyName(code) + " " + code, 19, INK, true));
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
        line.topMargin = dp(4);
        labels.addView(label(subheading, 14, MUTED, false), line);
        if (selected) {
            View tick = new View(host) {
                private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    TransactionEditor.drawGlyph(canvas, "check", paint, ThemeColors.text(host, 0xff0966e9),
                            dp(2), dp(2), dp(20));
                }
            };
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(tick, new LinearLayout.LayoutParams(dp(24), dp(24)));
        }
        return row;
    }

    private static String rateLabel(ExchangeRates rates, String code, String base) {
        BigDecimal rate = rates.relative(code, base);
        if (rate == null) return "未设置汇率";
        int precision = rate.compareTo(new BigDecimal("0.1")) < 0 ? 4 : 3;
        return "1 " + ExchangeRates.currencyName(code) + " = " + symbol(base)
                + rate.setScale(precision, RoundingMode.HALF_UP).toPlainString();
    }

    private static String symbol(String code) {
        return code.equals("USD") ? "$" : ExchangeRates.symbol(code);
    }

    private TextView label(String value, float size, int tint, boolean bold) {
        TextView text = new TextView(host);
        text.setText(value);
        text.setTextSize(size * (11f / 12f));
        text.setTextColor(ThemeColors.text(host, tint));
        text.setIncludeFontPadding(false);
        text.setTypeface(ReferenceAssets.text(host, bold ? 700 : 400));
        return text;
    }

    private GradientDrawable surface(int tint, int radius, int stroke, boolean topOnly) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(tint);
        int r = dp(radius);
        if (topOnly) drawable.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        else drawable.setCornerRadius(r);
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * unit);
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        window.setWindowAnimations(0);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(.30f);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) controller.setSystemBarsAppearance(
                    dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        } else {
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | (dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR));
        }
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        panel.setTranslationY(host.getResources().getDisplayMetrics().heightPixels);
        resetPosition();
    }

    private void resetPosition() {
        panel.animate().translationY(0f).setDuration(390)
                .setInterpolator(new PathInterpolator(.16f, .91f, .25f, 1f)).start();
    }

    @Override public void dismiss() {
        close(null);
    }

    private void close(Runnable done) {
        if (closing || !isShowing()) return;
        closing = true;
        panel.animate().translationY(stage.getHeight()).setDuration(260)
                .setInterpolator(new PathInterpolator(.36f, 0f, .72f, .72f)).withEndAction(() -> {
                    super.dismiss();
                    if (done != null) done.run();
                }).start();
    }
}
