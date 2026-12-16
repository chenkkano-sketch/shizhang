package io.tallygarden.ledger;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

/** A small, non-focusable prompt. Touches elsewhere still go to the other app. */
final class AutoBookingPrompt extends LinearLayout {
    enum Choice { DISMISS, REVIEW, SAVE }
    private final WindowManager windows;
    private final Consumer<Choice> onChoice;
    private final boolean payment;
    private final Runnable timeout = this::dismiss;
    private boolean shown;

    AutoBookingPrompt(Context context, ScreenshotBill bill, boolean quick, Consumer<Boolean> onChoice) {
        this(context, bill == null, null, bill == null ? "这条提示不会记账"
                : quick ? "符合条件的常用商家将直接保存"
                : bill.draft.cents > 0 ? "点「是」核对账单" : "已识别商家，点「是」补填金额",
                choice -> onChoice.accept(choice == Choice.REVIEW));
    }

    AutoBookingPrompt(Context context, PaymentPage page, String summary, Consumer<Choice> onChoice) {
        this(context, false, page, summary, onChoice);
    }

    private AutoBookingPrompt(Context context, boolean test, PaymentPage page, String summary,
                              Consumer<Choice> onChoice) {
        super(context);
        this.onChoice = onChoice;
        payment = page != null;
        windows = context.getSystemService(WindowManager.class);
        int ink = ThemeColors.text(context, 0xff1b1b1d);
        int paper = ThemeColors.surface(context, 0xfffefefe);
        setOrientation(VERTICAL);
        setPadding(dp(16), dp(15), dp(16), dp(14));
        setBackground(round(paper, 22));
        setElevation(dp(12));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.app_icon);
        header.addView(logo, new LayoutParams(dp(22), dp(22)));
        String source = test ? "提示测试" : page == null ? "截屏识别" : page.source;
        int muted = ThemeColors.text(context, 0xff65666d);
        TextView label = text(context.getString(R.string.app_name) + "  ·  " + source, 13, muted);
        label.setPadding(dp(8), 0, 0, 0);
        header.addView(label);
        addView(header);
        String heading = test ? "右侧提示显示正常" : "使用自动记账吗？";
        String subtitle = summary;
        if (page != null) {
            String amount = ThemeColors.mask(context, ExchangeRates.format(page.bill.cents, "CNY"));
            heading = (page.bill.income ? "收入 " : "支出 ") + amount;
            subtitle = !page.bill.merchant.isEmpty() ? page.bill.merchant
                    : page.bill.merchantSuggestions.isEmpty() ? "未识别商家，点「修改」填写"
                    : "有 " + page.bill.merchantSuggestions.size() + " 个商家候选，点「修改」选择";
        }
        TextView title = text(heading, 18, ink);
        title.setPadding(0, dp(12), 0, dp(4));
        addView(title);
        TextView detail = text(subtitle, 13, muted);
        detail.setSingleLine();
        detail.setEllipsize(TextUtils.TruncateAt.END);
        addView(detail);
        if (payment) {
            TextView hint = text(summary, 12, muted);
            hint.setPadding(0, dp(4), 0, 0);
            hint.setMaxLines(2);
            hint.setEllipsize(TextUtils.TruncateAt.END);
            addView(hint);
        }

        LinearLayout actions = new LinearLayout(context);
        actions.setPadding(0, dp(14), 0, 0);
        if (!test) actions.addView(button(page == null ? "否" : "忽略", ink,
                ThemeColors.surface(context, 0xffefeff2), this::dismiss));
        if (payment) {
            TextView edit = button("修改", ink, ThemeColors.surface(context, 0xffefeff2), () -> choose(Choice.REVIEW));
            ((LayoutParams) edit.getLayoutParams()).leftMargin = dp(8);
            actions.addView(edit);
        }
        TextView yes = button(test ? "知道了" : payment ? "记账" : "是", paper, ink,
                () -> choose(payment ? Choice.SAVE : Choice.REVIEW));
        if (!test) ((LayoutParams) yes.getLayoutParams()).leftMargin = dp(8);
        actions.addView(yes);
        addView(actions);
    }

    void show() {
        int width = Math.min(dp(payment ? 272 : 230), getResources().getDisplayMetrics().widthPixels - dp(24));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        // Leave the upper-right corner available for the HyperOS screenshot preview.
        params.gravity = Gravity.RIGHT | Gravity.BOTTOM;
        params.x = dp(12);
        params.y = getResources().getDisplayMetrics().heightPixels / 7;
        params.setTitle(getContext().getString(R.string.auto_booking_service));
        setTranslationX(params.width);
        try {
            windows.addView(this, params);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException unavailable) {
            Toast.makeText(getContext(), "提示显示失败，请重新开启「" + getContext().getString(R.string.auto_booking_service)
                    + "」", Toast.LENGTH_LONG).show();
            onChoice.accept(Choice.DISMISS);
            return;
        }
        shown = true;
        animate().translationX(0).setDuration(265).setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1)).start();
        int duration = 10_000;
        if (Build.VERSION.SDK_INT >= 29) {
            duration = getContext().getSystemService(AccessibilityManager.class).getRecommendedTimeoutMillis(
                    duration, AccessibilityManager.FLAG_CONTENT_CONTROLS | AccessibilityManager.FLAG_CONTENT_TEXT);
        }
        postDelayed(timeout, duration);
    }

    void dismiss() {
        choose(Choice.DISMISS);
    }

    private void choose(Choice choice) {
        if (!shown) return;
        shown = false;
        removeCallbacks(timeout);
        animate().cancel();
        windows.removeViewImmediate(this);
        onChoice.accept(choice);
    }

    private TextView button(String name, int color, int fill, Runnable action) {
        TextView button = text(name, 16, color);
        button.setGravity(Gravity.CENTER);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x29808080), round(fill, 24), null));
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LayoutParams(0, dp(48), 1));
        return button;
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setTextColor(color);
        label.setTypeface(ReferenceAssets.text(getContext(), size >= 16 ? 600 : 400));
        label.setTextSize(size);
        label.setIncludeFontPadding(false);
        return label;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
