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
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

final class WalletInputSheet extends Dialog {
    private static final int INK = 0xff1b1b1c;
    private static final int MUTED = 0xff64656b;
    private static final int PAPER = 0xfffefefe;
    private static final int TILE = 0xffefeff2;
    private final Activity host;
    private final float scale;
    private final ScrollView container;
    private final LinearLayout panel;
    private String amount;
    private boolean negative, replaceBalance;

    static void amount(Activity host, String heading, String currency, long cents, LongConsumer done) {
        currencyAmount(host, heading, currency, Math.max(0, cents), false, done);
    }

    static void balance(Activity host, String heading, String currency, long cents, LongConsumer done) {
        currencyAmount(host, heading, currency, cents, true, done);
    }

    private static void currencyAmount(Activity host, String heading, String currency, long cents, boolean signed,
                                       LongConsumer done) {
        WalletInputSheet sheet = new WalletInputSheet(host);
        sheet.negative = cents < 0;
        sheet.amount = BigDecimal.valueOf(cents, 2).abs().stripTrailingZeros().toPlainString();
        sheet.amountControls(heading, currency, 2, sheet.amount, signed, value -> {
            String normalized = value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
            done.accept(normalized.isEmpty() ? 0 : Ledger.parseCents((sheet.negative ? "-" : "") + normalized));
        });
        sheet.show();
    }

    static void rate(Activity host, String heading, String currency, BigDecimal current, Consumer<String> done) {
        WalletInputSheet sheet = new WalletInputSheet(host);
        sheet.amount = current == null ? "" : current.stripTrailingZeros().toPlainString();
        String display = sheet.amount;
        if (current != null && current.compareTo(BigDecimal.ONE) >= 0) {
            display = new BigDecimal(current.doubleValue()).setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        sheet.amountControls(heading, currency, 12, display, false, done);
        sheet.show();
    }

    static void dueDay(Activity host, Integer currentDay, Consumer<Integer> done) {
        monthlyDay(host, currentDay == null ? 0 : currentDay, done::accept, () -> done.accept(null));
    }

    static void repaymentDay(Activity host, int currentDay, IntConsumer done) {
        monthlyDay(host, currentDay, done, null);
    }

    private static void monthlyDay(Activity host, int currentDay, IntConsumer done, Runnable clear) {
        LedgerModal modal = new LedgerModal(host, "每月还款日");
        TextView note = modal.text("小月没有 29–31 号时按月底算", 13, modal.muted, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, 0, 0, modal.dp(12));
        modal.body.addView(note);
        for (int first = 1; first <= 31; first += 7) {
            LinearLayout row = new LinearLayout(host);
            row.setWeightSum(7);
            row.setGravity(Gravity.CENTER_VERTICAL);
            modal.body.addView(row, new LinearLayout.LayoutParams(-1, modal.dp(46)));
            for (int column = 0; column < 7 && first + column <= 31; column++) {
                int day = first + column;
                boolean selected = day == currentDay;
                FrameLayout cell = new FrameLayout(host);
                cell.setContentDescription(day + " 日");
                cell.setSelected(selected);
                cell.setBackground(modal.press(Color.TRANSPARENT, 23));
                cell.setOnClickListener(view -> {
                    modal.dismiss();
                    done.accept(day);
                });
                TextView number = modal.text(String.valueOf(day), 16, selected ? Color.WHITE : modal.ink, false);
                number.setTypeface(ReferenceAssets.numbers(host, selected ? 900 : 700));
                number.setGravity(Gravity.CENTER);
                number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                number.setMaxLines(1);
                number.setAutoSizeTextTypeUniformWithConfiguration(12, 16, 1, TypedValue.COMPLEX_UNIT_SP);
                if (selected) number.setBackground(modal.round(modal.primary, 18));
                cell.addView(number, new FrameLayout.LayoutParams(modal.dp(36), modal.dp(36), Gravity.CENTER));
                row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            }
            if (first == 29 && clear != null) {
                boolean selected = currentDay == 0;
                TextView unset = modal.text("不设", 15, selected ? Color.WHITE : modal.ink, true);
                unset.setSelected(selected);
                unset.setGravity(Gravity.CENTER);
                unset.setBackground(modal.press(selected ? modal.primary : modal.tile, 20));
                unset.setOnClickListener(view -> {
                    modal.dismiss();
                    clear.run();
                });
                FrameLayout slot = new FrameLayout(host);
                FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-1, modal.dp(40), Gravity.CENTER);
                size.setMargins(modal.dp(6), 0, modal.dp(4), 0);
                slot.addView(unset, size);
                row.addView(slot, new LinearLayout.LayoutParams(0, -1, 4));
            }
        }
        modal.cancelAction("取消");
        modal.show();
    }

    private WalletInputSheet(Activity host) {
        super(host, android.R.style.Theme_Material_Light_NoActionBar);
        this.host = host;
        int w = host.getWindow().getDecorView().getWidth();
        if (w <= 0) w = host.getResources().getDisplayMetrics().widthPixels;
        scale = w / 1080f;
        FrameLayout stage = new FrameLayout(host);
        stage.setOnClickListener(view -> dismiss());
        container = new ScrollView(host);
        container.setVerticalScrollBarEnabled(false);
        container.setOverScrollMode(View.OVER_SCROLL_NEVER);
        container.setBackground(shape(surface(PAPER), 90, true));
        container.setClipToOutline(true);
        container.setFillViewport(false);
        container.setClickable(true);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        position.topMargin = px(46);
        stage.addView(container, position);
        panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(px(48), 0, px(48), px(48));
        container.addView(panel, new ScrollView.LayoutParams(-1, -2));
        container.setOnApplyWindowInsetsListener((view, insets) -> {
            int navigation = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom : insets.getSystemWindowInsetBottom();
            panel.setPadding(px(48), 0, px(48), px(48) + navigation);
            return insets;
        });
        setContentView(stage);

        View grip = new View(host);
        grip.setBackground(shape(textColor(MUTED), 8, false));
        grip.setContentDescription("关闭");
        grip.setOnClickListener(view -> dismiss());
        LinearLayout.LayoutParams handle = new LinearLayout.LayoutParams(px(96), px(12));
        handle.topMargin = px(66);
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
        TextView error = label("", 38, ThemeColors.dark(host) ? 0xffff827a : 0xffc3312b, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(error, 0, 56);
        // The balance editor used to select its initial value on focus.
        replaceBalance = signed;
        if (replaceBalance && !amount.equals("0")) {
            error.setTextColor(textColor(MUTED));
            error.setText("输入数字替换当前余额");
        }
        Runnable changeSign = () -> {
            negative = !negative;
            error.setText("");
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
                if (key.equals("⌫")) {
                    tile.setContentDescription("退格，长按清空");
                    tile.setOnLongClickListener(view -> {
                        replaceBalance = false;
                        negative = false;
                        amount = "";
                        error.setText("");
                        displayAmount(number, symbol, amount);
                        return true;
                    });
                }
                if (signed && key.equals(".")) {
                    tile.setContentDescription("小数点，长按切换正负");
                    tile.setOnLongClickListener(view -> {
                        changeSign.run();
                        return true;
                    });
                }
                tile.setOnClickListener(view -> {
                    error.setText("");
                    if (replaceBalance) {
                        amount = "";
                        replaceBalance = false;
                    }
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
            add(row, r == 0 ? (money ? 12 : 26) : 30, 174);
        }
        LinearLayout actions = new LinearLayout(host);
        if (signed) {
            TextView sign = label("切换正负", 42, INK, true);
            sign.setBackground(shape(surface(TILE), 90, false));
            sign.setOnClickListener(view -> changeSign.run());
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(px(308), -1);
            size.rightMargin = px(30);
            actions.addView(sign, size);
        }
        TextView finish = label("完成", 50, PAPER, true);
        finish.setTextColor(ThemeColors.dark(host) ? INK : Color.WHITE);
        finish.setBackground(shape(textColor(INK), 90, false));
        finish.setOnClickListener(view -> {
            try {
                done.accept(amount);
                dismiss();
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                error.setTextColor(ThemeColors.dark(host) ? 0xffff827a : 0xffc3312b);
                error.setText(money ? "请检查金额，整数最多 9 位" : "请输入有效汇率");
            }
        });
        actions.addView(finish, new LinearLayout.LayoutParams(0, -1, 1));
        add(actions, 42, 168);
    }

    private void displayAmount(TextView number, String symbol, String value) {
        String prefix = negative ? "−" + symbol : symbol;
        SpannableString formatted = new SpannableString(prefix + (value.isEmpty() ? "0" : value));
        formatted.setSpan(new RelativeSizeSpan(.55f), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        number.setText(formatted);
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
        container.setTranslationY(px(1542));
        container.animate().translationY(0).setDuration(345)
                .setInterpolator(new PathInterpolator(.16f, .83f, .25f, 1f)).start();
    }
}
