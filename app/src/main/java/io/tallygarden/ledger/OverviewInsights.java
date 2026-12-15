package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class OverviewInsights extends LinearLayout {
    private static final String[] WEEKDAYS = {"一", "二", "三", "四", "五", "六", "日"};
    private final Context context;
    private final boolean dark;
    private final int ink, muted, warning, track;

    OverviewInsights(Context context, LocalDate today, List<Ledger.Entry> entries, List<Ledger.Account> accounts,
                     List<DebtPages.Debt> debts, LedgerPages.WalletProjection projection, ExchangeRates rates, String currency,
                     Runnable showWeek, Runnable showShortage) {
        super(context);
        this.context = context;
        dark = ThemeColors.dark(context);
        ink = ThemeColors.text(context, 0xff1b1b1e);
        muted = ThemeColors.text(context, 0xff66676e);
        warning = dark ? 0xffff9259 : 0xffc2410c;
        track = dark ? 0xff38383a : 0xffebebeb;
        setClipChildren(false);
        setClipToPadding(false);

        LinearLayout week = weekCard(today, entries, rates, currency);
        addView(week, new LayoutParams(0, -1, 1));
        if (showWeek != null) week.setOnClickListener(view -> showWeek.run());

        LinearLayout shortage = shortageCard(accounts, debts, projection, rates, currency);
        LayoutParams shortageSize = new LayoutParams(0, -1, 1);
        shortageSize.setMarginStart(dp(12));
        addView(shortage, shortageSize);
        if (showShortage != null) shortage.setOnClickListener(view -> showShortage.run());
    }

    private LinearLayout weekCard(LocalDate today, List<Ledger.Entry> entries, ExchangeRates rates, String currency) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        BigDecimal[] daily = new BigDecimal[WEEKDAYS.length];
        Arrays.fill(daily, BigDecimal.ZERO);
        BigDecimal total = BigDecimal.ZERO;
        for (Ledger.Entry entry : entries) {
            if (entry.transfer != 0 || entry.nativeCents >= 0 || entry.date.isAfter(today)) continue;
            long day = ChronoUnit.DAYS.between(monday, entry.date);
            if (day < 0 || day >= daily.length) continue;
            BigDecimal expense = rates.exactCny(entry.nativeCents, entry.currency, entry.cents).abs();
            daily[(int) day] = daily[(int) day].add(expense);
            total = total.add(expense);
        }
        LinearLayout card = card();
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("本周", 13, muted, false), new LayoutParams(-2, -2));
        String amount = ThemeColors.mask(context, ExchangeRates.format(rates.displayCents(total, currency), currency));
        TextView value = label(amount, 14, ink, true);
        value.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        fit(value, 10, 14);
        LayoutParams valueSize = new LayoutParams(0, -1, 1);
        valueSize.setMarginStart(dp(4));
        head.addView(value, valueSize);
        card.addView(head, new LayoutParams(-1, dp(21)));
        LayoutParams chartSize = new LayoutParams(-1, 0, 1);
        chartSize.topMargin = dp(7);
        card.addView(new WeekChart(daily, today.getDayOfWeek().getValue() - 1), chartSize);
        card.setContentDescription("本周支出 " + amount);
        return card;
    }

    private LinearLayout shortageCard(List<Ledger.Account> accounts, List<DebtPages.Debt> debts,
                                      LedgerPages.WalletProjection projection, ExchangeRates rates, String currency) {
        List<int[]> cards = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (int index = 0; index < accounts.size(); index++) {
            Ledger.Account account = accounts.get(index);
            LedgerPages.PendingBalance pending = projection.shortages.get(account.id);
            if (pending == null) continue;
            BigDecimal rate = rates.relative(account.currency, currency);
            if (rate == null) continue;
            total = total.add(BigDecimal.valueOf(pending.amount).multiply(rate));
            count++;
            if (cards.size() < 3) {
                WalletArtwork.Palette palette = WalletArtwork.palette(account.name, account.icon, index,
                        account.color, account.colorEnd, account.darkText);
                int first = account.color == 0 ? palette.surface[1] : account.color | 0xff000000;
                int last = account.colorEnd == null ? palette.surface[2] : account.colorEnd | 0xff000000;
                cards.add(new int[]{first, last});
            }
        }
        if (count == 0) {
            WalletTotals totals = new WalletTotals(accounts, projection.balances, debts, code -> rates.relative(code, currency));
            return netAssetsCard(accounts.size(), totals.value(WalletTotals.Metric.NET), currency);
        }
        long amount = total.setScale(0, RoundingMode.HALF_EVEN).longValue();
        String formatted = ThemeColors.mask(context, ExchangeRates.format(amount, currency));
        LinearLayout card = card();
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new ShortageCards(cards), new LayoutParams(dp(45), dp(24)));
        TextView countLabel = label(count + " 张不足", 13, muted, false);
        countLabel.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        head.addView(countLabel, new LayoutParams(0, -1, 1));
        card.addView(head, new LayoutParams(-1, dp(24)));
        card.addView(new View(context), new LayoutParams(1, 0, 1));
        card.addView(label("账单缺口", 12, muted, false), new LayoutParams(-1, dp(16)));
        TextView amountView = label("", 30, warning, true);
        amountView.setGravity(Gravity.CENTER_VERTICAL);
        amountView.setText(styledAmount(formatted, currency));
        fit(amountView, 16, 30);
        card.addView(amountView, new LayoutParams(-1, dp(32)));
        float fraction = count / (float) Math.max(1, accounts.size());
        LayoutParams progressSize = new LayoutParams(-1, dp(6));
        progressSize.topMargin = dp(8);
        card.addView(new ShortageBar(fraction), progressSize);
        card.setContentDescription(countLabel.getText() + "，账单缺口 " + formatted);
        return card;
    }

    private LinearLayout netAssetsCard(int accounts, long balance, String currency) {
        LinearLayout card = card();
        int green = dark ? 0xff4ad68c : 0xff15803d;
        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        WalletArtwork.Icon check = new WalletArtwork.Icon(context, "enough", green, 1f, false);
        heading.addView(check, new LayoutParams(dp(22), dp(22)));
        TextView count = label(accounts + " 个账户", 13, muted, false);
        count.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        heading.addView(count, new LayoutParams(0, -1, 1));
        card.addView(heading, new LayoutParams(-1, dp(24)));
        card.addView(new View(context), new LayoutParams(1, 0, 1));

        LinearLayout visibility = new LinearLayout(context);
        visibility.setGravity(Gravity.CENTER_VERTICAL);
        visibility.addView(label("净资产", 12, muted, false), new LayoutParams(-2, -2));
        WalletArtwork.Icon eye = new WalletArtwork.Icon(context, "eye", muted, 1f, false);
        LayoutParams eyeSize = new LayoutParams(dp(13), dp(13));
        eyeSize.setMarginStart(dp(4));
        visibility.addView(eye, eyeSize);
        card.addView(visibility, new LayoutParams(-2, dp(17)));

        TextView amount = label("", 26, ink, true);
        amount.setGravity(Gravity.CENTER_VERTICAL);
        fit(amount, 15, 26);
        TextView prompt = label("←  撕膜查看", 12, muted, false);
        prompt.setGravity(Gravity.CENTER_VERTICAL);
        String formatted = ExchangeRates.format(balance, currency);
        LedgerPages.WalletTotalFilm total = new LedgerPages.WalletTotalFilm(
                amount, styledAmount(formatted, currency), prompt, true);
        card.addView(total, new LayoutParams(-1, dp(30)));
        TextView status = label("账单都够扣", 12, green, false);
        status.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(status, new LayoutParams(-1, dp(17)));
        SharedPreferences display = DemoMode.storage(context, "ledger-display");
        total.onChange = () -> {
            boolean global = ThemeColors.hidden(context);
            boolean hidden = global || display.getBoolean("wallet-hidden", false) && !total.peeled;
            boolean cover = hidden && !global && WalletArtwork.Film.enabled(context);
            String value = hidden ? ExchangeRates.symbol(currency) + "••••" : formatted;
            total.display(cover, styledAmount(value, currency));
            eye.setAlternate(hidden);
            visibility.setContentDescription(global ? "已藏起全部金额" : hidden ? "显示净资产" : "隐藏净资产");
            card.setContentDescription(count.getText() + "，净资产 " + value + "，账单都够扣");
        };
        visibility.setOnClickListener(view -> {
            if (ThemeColors.hidden(context)) return;
            boolean hide = total.peeled || !display.getBoolean("wallet-hidden", false);
            display.edit().putBoolean("wallet-hidden", hide).apply();
            total.reset();
        });
        total.reset();
        return card;
    }

    private CharSequence styledAmount(String value, String currency) {
        SpannableString amount = new SpannableString(value);
        String symbol = ExchangeRates.symbol(currency);
        int sign = value.startsWith("−") ? 1 : 0;
        if (!value.startsWith(symbol, sign)) return amount;
        int prefix = sign + symbol.length();
        amount.setSpan(new RelativeSizeSpan(.58f), 0, prefix, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int point = value.lastIndexOf('.');
        if (point >= prefix) {
            amount.setSpan(new RelativeSizeSpan(.58f), point, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return amount;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(14));
        GradientDrawable paper = new GradientDrawable();
        paper.setColor(dark ? 0xff1c1c1f : Color.WHITE);
        paper.setCornerRadius(dp(24));
        card.setBackground(paper);
        if (!dark) WalletArtwork.shadow(card, dp(24), 0, dp(5), 0xff9a9aa2);
        return card;
    }

    private TextView label(String value, int size, int color, boolean numeric) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setIncludeFontPadding(false);
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setTypeface(numeric ? ReferenceAssets.numbers(context, 800) : ReferenceAssets.text(context, 400));
        return text;
    }

    private void fit(TextView text, int minimum, int maximum) {
        text.setAutoSizeTextTypeUniformWithConfiguration(minimum, maximum, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class WeekChart extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] heights = new float[WEEKDAYS.length];
        private final int selected;

        WeekChart(BigDecimal[] daily, int selected) {
            super(context);
            this.selected = selected;
            BigDecimal maximum = BigDecimal.ZERO;
            for (BigDecimal amount : daily) maximum = maximum.max(amount);
            if (maximum.signum() > 0) {
                for (int day = 0; day < daily.length; day++) {
                    heights[day] = daily[day].divide(maximum, 8, RoundingMode.HALF_EVEN).floatValue();
                }
            }
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth() / (float) WEEKDAYS.length;
            float half = Math.min(dp(4.5f), width * .28f);
            float barEnd = getHeight() - dp(14);
            float baseline = getHeight() - dp(1);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(Math.min(dp(11), width * .7f));
            for (int day = 0; day < WEEKDAYS.length; day++) {
                float x = width * (day + .5f);
                paint.setColor(dark ? 0xff29292c : 0xfff5f5f5);
                canvas.drawRoundRect(x - half, 0, x + half, barEnd, half, half, paint);
                if (heights[day] > 0) {
                    paint.setColor(dark ? 0xff8088f2 : 0xff5b63d6);
                    float height = Math.min(barEnd, Math.max(dp(10), barEnd * heights[day]));
                    canvas.drawRoundRect(x - half, barEnd - height, x + half, barEnd, half, half, paint);
                }
                paint.setTypeface(ReferenceAssets.text(context, day == selected ? 700 : 400));
                paint.setColor(day == selected ? ink : muted);
                canvas.drawText(WEEKDAYS[day], x, baseline, paint);
            }
        }
    }

    private final class ShortageCards extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<int[]> colors;
        private final List<Shader> shaders = new ArrayList<>();

        ShortageCards(List<int[]> colors) {
            super(context);
            this.colors = colors;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            shaders.clear();
            for (int position = 0; position < colors.size(); position++) {
                float x = dp(position * 8);
                shaders.add(new LinearGradient(x, 0, x + dp(30), height, colors.get(position),
                        null, Shader.TileMode.CLAMP));
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            for (int position = shaders.size() - 1; position >= 0; position--) {
                float x = dp(position * 8);
                float inset = dp(1) * .5f;
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(shaders.get(position));
                canvas.drawRoundRect(x + inset, inset, x + dp(30) - inset, getHeight() - inset, dp(5), dp(5), paint);
                paint.setShader(null);
                if (!dark) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1));
                    paint.setColor(Color.WHITE);
                    canvas.drawRoundRect(x + inset, inset, x + dp(30) - inset, getHeight() - inset, dp(5), dp(5), paint);
                }
            }
        }
    }

    private final class ShortageBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float fraction;

        ShortageBar(float fraction) {
            super(context);
            this.fraction = fraction;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float radius = getHeight() * .5f;
            paint.setColor(track);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            if (fraction <= 0) return;
            canvas.save();
            canvas.clipRect(0, 0, Math.min(getWidth(), radius + fraction * getWidth()), getHeight());
            paint.setColor(dark ? 0xffd78053 : 0xffca6339);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            canvas.restore();
        }
    }
}
