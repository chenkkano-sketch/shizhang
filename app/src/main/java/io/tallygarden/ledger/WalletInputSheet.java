package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

final class WalletInputSheet extends Dialog {
    private static final int INK = 0xff1b1b1c;
    private static final int MUTED = 0xff64656b;
    private static final int PAPER = 0xfffefefe;
    private static final int TILE = 0xffefeff2;
    private final Activity host;
    private final float scale;
    private final FrameLayout stage;
    private final ScrollView container;
    private final LinearLayout panel;
    private final boolean inset;
    private String amount;
    private boolean negative;

    static void amount(Activity host, String heading, String currency, long cents, LongConsumer done) {
        currencyAmount(host, heading, currency, Math.max(0, cents), false, done);
    }

    static void balance(Activity host, String heading, String currency, long cents, LongConsumer done) {
        currencyAmount(host, heading, currency, cents, true, done);
    }

    private static void currencyAmount(Activity host, String heading, String currency, long cents, boolean signed,
                                       LongConsumer done) {
        WalletInputSheet sheet = new WalletInputSheet(host, false);
        sheet.negative = cents < 0;
        sheet.amount = BigDecimal.valueOf(cents, 2).abs().stripTrailingZeros().toPlainString();
        sheet.amountControls(heading, currency, 2, sheet.amount, signed, value -> {
            String normalized = value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
            done.accept(normalized.isEmpty() ? 0 : Ledger.parseCents((sheet.negative ? "-" : "") + normalized));
        });
        sheet.show();
    }

    static void rate(Activity host, String heading, String currency, BigDecimal current, Consumer<String> done) {
        WalletInputSheet sheet = new WalletInputSheet(host, false);
        sheet.amount = current == null ? "" : current.stripTrailingZeros().toPlainString();
        String display = sheet.amount;
        if (current != null && current.compareTo(BigDecimal.ONE) >= 0) {
            display = new BigDecimal(current.doubleValue()).setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        sheet.amountControls(heading, currency, 12, display, false, done);
        sheet.show();
    }

    static void dueDay(Activity host, Integer currentDay, Consumer<Integer> done) {
        WalletInputSheet sheet = new WalletInputSheet(host, true);
        sheet.dueDayControls(currentDay, done);
        sheet.show();
    }

    private WalletInputSheet(Activity host, boolean inset) {
        super(host, android.R.style.Theme_Material_Light_NoActionBar);
        this.host = host;
        this.inset = inset;
        int w = host.getWindow().getDecorView().getWidth();
        if (w <= 0) w = host.getResources().getDisplayMetrics().widthPixels;
        scale = w / 1080f;
        stage = new FrameLayout(host);
        stage.setOnClickListener(view -> dismiss());
        container = new ScrollView(host);
        container.setVerticalScrollBarEnabled(false);
        container.setOverScrollMode(View.OVER_SCROLL_NEVER);
        container.setBackground(shape(surface(PAPER), 90, !inset));
        container.setClipToOutline(true);
        container.setFillViewport(false);
        container.setClickable(true);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        if (inset) position.setMargins(px(30), px(38), px(30), px(30));
        else position.topMargin = px(46);
        stage.addView(container, position);
        panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(px(48), 0, px(48), px(inset ? 42 : 48));
        container.addView(panel, new ScrollView.LayoutParams(-1, -2));
        container.setOnApplyWindowInsetsListener((view, insets) -> {
            int navigation = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom : insets.getSystemWindowInsetBottom();
            panel.setPadding(px(48), 0, px(48), px(inset ? 42 : 48) + navigation);
            return insets;
        });
        setContentView(stage);

        View grip = new View(host);
        grip.setBackground(shape(inset ? surface(0xffdedee2) : textColor(MUTED), 8, false));
        grip.setContentDescription("关闭");
        grip.setOnClickListener(view -> dismiss());
        LinearLayout.LayoutParams handle = new LinearLayout.LayoutParams(px(inset ? 108 : 96), px(12));
        handle.topMargin = px(inset ? 30 : 66);
        panel.addView(grip, handle);
    }

    private void amountControls(String heading, String currency, int precision, String initial, boolean signed,
                                Consumer<String> done) {
        add(label(heading, 42, MUTED, false), 64, 60);
        boolean money = precision == 2;
        int maximum = money ? 190 : 156;
        TextView number = label("", maximum, INK, true);
        number.setTypeface(ReferenceAssets.numbers(host, 900));
        number.setAutoSizeTextTypeUniformWithConfiguration(px(51), px(maximum), 1, TypedValue.COMPLEX_UNIT_PX);
        number.setSingleLine();
        add(number, money ? 29 : 48, money ? 208 : 170);
        String symbol = ExchangeRates.symbol(currency);
        displayAmount(number, symbol, initial);
        Runnable changeSign = () -> {
            negative = !negative;
            displayAmount(number, symbol, amount);
        };
        if (signed) setOnKeyListener((dialog, key, event) -> {
            if (key != KeyEvent.KEYCODE_MINUS && key != KeyEvent.KEYCODE_NUMPAD_SUBTRACT) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) changeSign.run();
            return true;
        });
        String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {".", "0", "⌫"}};
        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(host);
            for (String key : keys[r]) {
                TextView tile = label(key, key.equals("⌫") ? 62 : 78, INK, true);
                tile.setTypeface(ReferenceAssets.numbers(host, 800));
                tile.setBackground(shape(surface(TILE), 54, false));
                if (key.equals("⌫")) tile.setContentDescription("退格");
                if (signed && key.equals(".")) {
                    tile.setContentDescription("小数点，长按切换正负");
                    tile.setOnLongClickListener(view -> {
                        changeSign.run();
                        return true;
                    });
                }
                tile.setOnClickListener(view -> {
                    if (key.equals("⌫")) {
                        if (!amount.isEmpty()) amount = amount.substring(0, amount.length() - 1);
                    } else if (key.equals(".")) {
                        if (!amount.contains(".")) amount = amount.isEmpty() ? "0." : amount + '.';
                    } else if (amount.equals("0")) amount = key;
                    else if (amount.length() < (precision == 2 ? 16 : 26) && (amount.indexOf('.') < 0
                            || amount.length() - amount.indexOf('.') <= precision)) amount += key;
                    displayAmount(number, symbol, amount);
                });
                LinearLayout.LayoutParams tileSize = new LinearLayout.LayoutParams(0, -1, 1);
                if (row.getChildCount() > 0) tileSize.leftMargin = px(30);
                row.addView(tile, tileSize);
            }
            add(row, r == 0 ? (money ? 63 : 82) : 30, 174);
        }
        TextView finish = label("完成", 50, PAPER, true);
        finish.setTextColor(ThemeColors.dark(host) ? INK : Color.WHITE);
        finish.setBackground(shape(textColor(INK), 90, false));
        finish.setOnClickListener(view -> {
            try {
                done.accept(amount);
                dismiss();
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                number.setError(precision == 2 ? "请检查金额" : "请输入有效汇率");
            }
        });
        add(finish, 42, 168);
    }

    private void displayAmount(TextView number, String symbol, String value) {
        String prefix = negative ? "−" + symbol : symbol;
        SpannableString formatted = new SpannableString(prefix + (value.isEmpty() ? "0" : value));
        formatted.setSpan(new RelativeSizeSpan(.55f), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        number.setText(formatted);
    }

    private void dueDayControls(Integer currentDay, Consumer<Integer> done) {
        add(label("每月几号还款", 49, INK, true), 38, 68);
        add(label("小月没有 29–31 号时按月底算", 38, MUTED, false), 12, 56);
        for (int week = 0; week < 5; week++) {
            LinearLayout row = new LinearLayout(host);
            for (int weekday = 1; weekday <= 7; weekday++) {
                int day = week * 7 + weekday;
                FrameLayout place = new FrameLayout(host);
                row.addView(place, new LinearLayout.LayoutParams(0, -1, 1));
                if (day > 31) continue;
                boolean selected = currentDay != null && day == currentDay;
                TextView label = label(Integer.toString(day), 53, INK, true);
                label.setTypeface(ReferenceAssets.numbers(host, 800));
                if (selected) {
                    label.setBackground(shape(textColor(INK), 66, false));
                    label.setTextColor(ThemeColors.dark(host) ? INK : Color.WHITE);
                }
                label.setSelected(selected);
                label.setContentDescription(day + " 日");
                label.setOnClickListener(view -> {
                    done.accept(day);
                    dismiss();
                });
                place.addView(label, new FrameLayout.LayoutParams(px(120), px(120), Gravity.CENTER));
            }
            add(row, week == 0 ? 48 : 24, 120);
        }
        TextView clear = label("不设", 43, MUTED, true);
        clear.setBackground(shape(surface(TILE), 75, false));
        clear.setOnClickListener(view -> {
            done.accept(null);
            dismiss();
        });
        add(clear, 38, 144);
    }

    private TextView label(String value, float size, int tint, boolean bold) {
        TextView view = new TextView(host);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(host, bold ? 700 : 400));
        view.setTextColor(textColor(tint));
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setText(value);
        return view;
    }

    private void add(View child, int above, int height) {
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, px(height));
        row.topMargin = px(above);
        panel.addView(child, row);
    }

    private GradientDrawable shape(int color, int radius, boolean topOnly) {
        GradientDrawable result = new GradientDrawable();
        int r = px(radius);
        result.setColor(color);
        if (topOnly) result.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        else result.setCornerRadius(r);
        return result;
    }

    private int px(float value) {
        return Math.round(value * scale);
    }

    private int textColor(int color) {
        return ThemeColors.text(host, color);
    }

    private int surface(int color) {
        return ThemeColors.surface(host, color);
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window == null) return;
        window.setLayout(-1, -1);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setDimAmount(.32f);
        window.setWindowAnimations(0);
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        container.setTranslationY(px(inset ? 1182 : 1542));
        container.animate().translationY(0).setDuration(345)
                .setInterpolator(new PathInterpolator(.16f, .83f, .25f, 1f)).start();
    }
}
