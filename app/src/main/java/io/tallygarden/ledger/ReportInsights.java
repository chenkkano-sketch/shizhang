package io.tallygarden.ledger;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

final class ReportInsights {
    private static final int INK = 0xff19191d;
    private static final int MUTED = 0xff68676d;
    private static final int PURPLE = 0xff5c5fd5;
    private static final int ORANGE = 0xffbe420d;
    private static final int[] CURRENCY_COLORS = {PURPLE, 0xffe48c60, 0xff27a17e, 0xff3583db, 0xff8b67cc, 0xffbe5886};
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);

    private final Context context;
    private final ExchangeRates rates;
    private final String base;

    static void append(LinearLayout parent, ExchangeRates rates, String base, List<Ledger.Entry> entries,
                       List<Ledger.Rule> rules, List<Ledger.Account> accounts, YearMonth month, boolean annual, long budget,
                       JSONObject archive, Consumer<Ledger.Entry> openReceipt, Runnable openBills, LongConsumer openWalletAccount) {
        LocalDate today = LocalDate.now();
        LedgerPages.WalletProjection projection = new LedgerPages.WalletProjection(accounts, entries, rules, today, rates);
        new ReportInsights(parent.getContext(), rates, base)
                .render(parent, entries, rules, accounts, today, month, annual, budget,
                        LedgerBackup.retainedTransactions(archive), projection, openReceipt, openBills, openWalletAccount);
    }

    static final class Preview {
        final String title;
        final int additional;

        Preview(String title, int additional) {
            this.title = title;
            this.additional = additional;
        }
    }

    static Preview preview(Context context, ExchangeRates rates, String base, List<Ledger.Entry> entries,
                           List<Ledger.Rule> rules, List<Ledger.Account> accounts, LocalDate today, long budget,
                           JSONObject originalRows, LedgerPages.WalletProjection projection) {
        return new ReportInsights(context, rates, base).render(null, entries, rules, accounts, today, YearMonth.from(today),
                false, budget, originalRows, projection, null, null, null);
    }

    private ReportInsights(Context context, ExchangeRates rates, String base) {
        this.context = context;
        this.rates = rates;
        this.base = base;
    }

    private Preview render(LinearLayout parent, List<Ledger.Entry> entries, List<Ledger.Rule> rules, List<Ledger.Account> accounts,
                        LocalDate today, YearMonth selected, boolean annual, long budget, JSONObject originalRows,
                        LedgerPages.WalletProjection projection, Consumer<Ledger.Entry> openReceipt, Runnable openBills,
                        LongConsumer openWalletAccount) {
        YearMonth first = annual ? YearMonth.of(selected.getYear(), 1) : selected;
        YearMonth last = annual ? first.plusMonths(11) : first;
        LocalDate start = first.atDay(1);
        LocalDate end = last.atEndOfMonth();
        YearMonth insightMonth = annual ? YearMonth.from(today) : selected;
        LocalDate insightStart = insightMonth.atDay(1);
        LocalDate insightEnd = insightMonth.atEndOfMonth();
        Map<Long, Ledger.Rule> rulesById = new HashMap<>();
        for (Ledger.Rule rule : rules) rulesById.put(rule.id, rule);
        Map<String, Spend> merchants = new LinkedHashMap<>();
        Map<String, Spend> currencies = new LinkedHashMap<>();
        Map<String, BigDecimal> byCategory = new HashMap<>();
        Spend takeout = new Spend("", "", "");
        Set<String> deliveryBrands = new LinkedHashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal monthTotal = BigDecimal.ZERO;
        for (Ledger.Entry entry : entries) {
            if (!isExpense(entry)) continue;
            boolean inPeriod = parent != null && between(entry.date, start, end);
            boolean inInsightMonth = between(entry.date, insightStart, insightEnd);
            if (!inPeriod && !inInsightMonth) continue;
            BigDecimal cost = expense(entry);
            Place place = place(entry, rulesById.get(entry.rule), originalRows);
            String category = entry.displayCategory();
            if (inPeriod) {
                total = total.add(cost);
                currencies.computeIfAbsent(entry.currency, code -> new Spend(code, "", "")).add(entry, cost);
                if (!place.name.isEmpty()) {
                    merchants.computeIfAbsent(place.key, key -> new Spend(place.name, place.brand, category)).add(entry, cost);
                }
            }
            if (!inInsightMonth) continue;
            monthTotal = monthTotal.add(cost);
            byCategory.merge(category, cost, BigDecimal::add);
            if (place.remark.contains("外卖") || (category.equals("餐饮") && isDelivery(place.brand))) {
                takeout.add(entry, cost);
                if (!place.brand.isEmpty()) deliveryBrands.add(place.brand);
            }
        }
        List<RecurringExpense> recurring = activeExpenses(rules);
        BigDecimal monthlyFixed = sumMonthly(recurring);
        List<Suggestion> insights = insights(entries, accounts, today, insightStart, insightEnd, budget, monthTotal,
                byCategory, takeout, deliveryBrands, recurring, monthlyFixed, openBills);
        appendShortageSuggestions(insights, accounts, projection, openWalletAccount);
        if (parent != null) {
            String period = LedgerPages.reportPeriodLabel(selected, annual, today);
            if (!merchants.isEmpty()) section(parent, merchants(ranked(merchants), period, accounts, originalRows, openReceipt), 15, 17);
            if (!currencies.isEmpty()) section(parent, currencies(ranked(currencies), total), 15, 17);
            if (!recurring.isEmpty()) section(parent, fixedExpenses(recurring, monthlyFixed, total, annual, openBills), 15, 17);
            if (!insights.isEmpty()) {
                section(parent, text("洞察与建议", 20, INK, 700), 27, 22);
                for (int i = 0; i < insights.size(); i++) section(parent, insights.get(i).view(), i == 0 ? 12 : 11, 17);
                TextView note = text("洞察基于你记下的账；周期账单的建议参考了目录里的公开价格，实际以各服务为准。", 13, MUTED, 400);
                note.setGravity(Gravity.CENTER);
                note.setLineSpacing(dp(3), 1);
                section(parent, note, 16, 24);
            }
        }
        return insights.isEmpty() ? null : new Preview(insights.get(0).title, insights.size() - 1);
    }

    private List<Suggestion> insights(List<Ledger.Entry> entries, List<Ledger.Account> accounts, LocalDate today,
                                LocalDate start, LocalDate end, long budget, BigDecimal monthTotal,
                                Map<String, BigDecimal> byCategory, Spend takeout, Set<String> deliveryBrands,
                                List<RecurringExpense> recurring, BigDecimal monthlyFixed, Runnable openBills) {
        List<Suggestion> insights = new ArrayList<>();
        if (between(today, start, end) && budget > 0) {
            long days = ChronoUnit.DAYS.between(today, end) + 1;
            BigDecimal limit = BigDecimal.valueOf(budget);
            BigDecimal remaining = limit.subtract(monthTotal);
            String title = remaining.signum() >= 0 ? "本月预算还剩 " + money(remaining) : "本月预算超出 " + money(remaining.abs());
            String detail = "已用 " + share(monthTotal, limit) + "，剩下 " + days + " 天，每天可花 "
                    + money(divide(remaining.max(BigDecimal.ZERO), days));
            insights.add(new Suggestion("target", PURPLE, title, detail, Collections::emptyList, null, null));
        }
        BigDecimal rise = BigDecimal.ZERO;
        String higherCategory = "";
        BigDecimal latest = BigDecimal.ZERO;
        BigDecimal previous = BigDecimal.ZERO;
        if (!today.isBefore(start) && !byCategory.isEmpty()) {
            LocalDate previousStart = start.minusMonths(1);
            LocalDate previousEnd = today.isBefore(end) ? today.minusMonths(1) : previousStart.withDayOfMonth(previousStart.lengthOfMonth());
            Map<String, BigDecimal> previousByCategory = categories(entries, previousStart, previousEnd);
            for (Map.Entry<String, BigDecimal> current : byCategory.entrySet()) {
                BigDecimal before = previousByCategory.getOrDefault(current.getKey(), BigDecimal.ZERO);
                BigDecimal change = current.getValue().subtract(before);
                if (before.signum() == 0 || change.compareTo(rise) <= 0) continue;
                rise = change;
                higherCategory = current.getKey();
                latest = current.getValue();
                previous = before;
            }
        }
        if (!higherCategory.isEmpty()) {
            insights.add(new Suggestion("trend", ORANGE, higherCategory + "比上月同期多 " + money(rise),
                    "本月 " + money(latest) + "，上月同期 " + money(previous), Collections::emptyList, null, null));
        }
        if (takeout.count > 0) {
            insights.add(new Suggestion("coffee", 0xff8b6049, "点了 " + takeout.count + " 次外卖",
                    "一共 " + money(takeout.amount) + "，平均每单 " + money(divide(takeout.amount, takeout.count)),
                    () -> deliveryMarks(deliveryBrands), null, null));
        }
        if (!recurring.isEmpty()) {
            insights.add(new Suggestion("recurring", 0xffb35333, recurring.size() + " 个周期账单，每月 " + money(monthlyFixed),
                    fixedDetail(monthlyFixed, monthTotal, false, true), () -> recurringMarks(recurring), null, openBills));
        }
        List<RecurringExpense> ai = new ArrayList<>();
        List<RecurringExpense> appStore = new ArrayList<>();
        List<RecurringExpense> music = new ArrayList<>();
        Set<Long> appStoreAccounts = new LinkedHashSet<>();
        for (Ledger.Account account : accounts) {
            if (account.icon.equalsIgnoreCase("appstore") || account.type.equalsIgnoreCase("app store")
                    || account.name.toLowerCase(Locale.ROOT).contains("app store")) appStoreAccounts.add(account.id);
        }
        for (RecurringExpense expense : recurring) {
            if (expense.rule.category.equals("音乐")) music.add(expense);
            if (expense.rule.category.equals("AI 工具") || expense.rule.category.equals("AI")) {
                ai.add(expense);
                if (appStoreAccounts.contains(expense.rule.account)) appStore.add(expense);
            }
        }
        addOverlap(insights, ai, "AI 助手", openBills);
        if (!appStore.isEmpty()) {
            BigDecimal saving = sumMonthly(appStore).multiply(TWELVE).multiply(new BigDecimal("0.2"));
            insights.add(new Suggestion("appstore", 0xff1b6bd3, appStore.size() + " 个订阅走 App Store",
                    serviceNames(appStore) + " 在官网订阅通常便宜约两成（按 20% 估算）",
                    () -> recurringMarks(appStore), saving, openBills));
        }
        addOverlap(insights, music, "音乐", openBills);
        for (RecurringExpense expense : recurring) {
            long annualCents = BillEditor.annualPlanCents(expense.rule);
            if (annualCents <= 0) continue;
            if (!rates.hasRate(expense.rule.currency)) continue;
            BigDecimal annualPrice = rates.exactCny(annualCents, expense.rule.currency, 0);
            BigDecimal now = expense.monthly.multiply(TWELVE);
            if (now.compareTo(annualPrice) <= 0) continue;
            String nativeCurrency = expense.rule.currency;
            long nativeAnnual = Math.abs(expense.rule.nativeCents) * 12;
            insights.add(new Suggestion("calendar", 0xff2c815d, BillEditor.serviceTitle(expense.rule) + " 改年付",
                    "月付一年 " + ExchangeRates.format(nativeAnnual, nativeCurrency)
                            + "，年付 " + ExchangeRates.format(annualCents, nativeCurrency),
                    () -> recurringMarks(Collections.singletonList(expense)),
                    now.subtract(annualPrice), openBills));
        }
        return insights;
    }

    private void appendShortageSuggestions(List<Suggestion> insights, List<Ledger.Account> accounts,
                                           LedgerPages.WalletProjection projection, LongConsumer openWalletAccount) {
        for (Ledger.Account account : accounts) {
            LedgerPages.PendingBalance shortage = projection.shortages.get(account.id);
            if (shortage == null) continue;
            String title = account.name + " " + shortage.date.format(DAY) + "不足";
            String service = BillEditor.serviceTitle(shortage.rule);
            String detail = "到下个月底还差 " + ExchangeRates.format(shortage.amount, account.currency) + "，" + service + " 可能扣款失败";
            String icon = account.icon.isEmpty() ? account.name : account.icon;
            Runnable open = openWalletAccount == null ? null : () -> openWalletAccount.accept(account.id);
            insights.add(new Suggestion("warning", ORANGE, title, detail,
                    () -> Collections.singletonList(new Mark(icon, "wallet", ORANGE, wash(ORANGE), 6)), null, open));
        }
    }

    private void addOverlap(List<Suggestion> insights, List<RecurringExpense> rows, String category, Runnable open) {
        if (rows.size() < 2) return;
        rows.sort(Comparator.comparing(row -> row.monthly));
        BigDecimal monthly = sumMonthly(rows);
        BigDecimal savings = monthly.subtract(rows.get(rows.size() - 1).monthly).multiply(TWELVE);
        insights.add(new Suggestion("overlap", 0xff7159c9, rows.size() + " 个" + category + "同时在扣",
                serviceNames(rows) + "，每月共 " + money(monthly) + "。只留一个的话，最多每年省 " + money(savings),
                () -> recurringMarks(rows), savings, open));
    }

    private List<View> deliveryMarks(Set<String> names) {
        List<View> marks = new ArrayList<>();
        List<String> brands = new ArrayList<>(names);
        brands.sort(Comparator.comparing(brand -> !"meituan".equals(ReferenceAssets.brandKey(context, brand))));
        for (String brand : brands.subList(0, Math.min(3, brands.size()))) {
            marks.add(new Mark(brand, "coffee", 0xff8b6049, 0xfff1e9e4, 6));
        }
        return marks;
    }

    private final class Suggestion {
        final String glyph, title, detail;
        final int color;
        final Supplier<List<View>> marks;
        final BigDecimal saving;
        final Runnable action;

        Suggestion(String glyph, int color, String title, String detail, Supplier<List<View>> marks,
                   BigDecimal saving, Runnable action) {
            this.glyph = glyph;
            this.color = color;
            this.title = title;
            this.detail = detail;
            this.marks = marks;
            this.saving = saving;
            this.action = action;
        }

        View view() {
            return insight(glyph, color, title, detail, marks.get(), saving, action);
        }
    }

    private static BigDecimal sumMonthly(List<RecurringExpense> rows) {
        BigDecimal sum = BigDecimal.ZERO;
        for (RecurringExpense expense : rows) sum = sum.add(expense.monthly);
        return sum;
    }

    private static String serviceNames(List<RecurringExpense> rows) {
        List<String> names = new ArrayList<>();
        for (RecurringExpense row : rows) {
            Ledger.Rule rule = row.rule;
            String service = rule.service.equals("gemini") ? "Gemini" : BillEditor.serviceTitle(rule);
            names.add(service);
        }
        return String.join("、", names);
    }

    private LinearLayout merchants(List<Spend> ranking, String period, List<Ledger.Account> accounts,
                                   JSONObject originalTransactions, Consumer<Ledger.Entry> openReceipt) {
        Map<String, CategoryCatalog.Item> categories = new HashMap<>();
        for (CategoryCatalog.Item category : new CategoryCatalog(context).items(false)) {
            categories.put(category.name, category);
            categories.put(category.id, category);
        }
        LinearLayout card = card(18, 18, 18, 20);
        stack(card, text("钱花在哪些地方", 18, INK, 700), 0, -2);
        for (int i = 0; i < Math.min(ranking.size(), 5); i++) {
            Spend place = ranking.get(i);
            CategoryCatalog.Item category = categories.get(place.category);
            int fallback = category == null ? PURPLE : category.color;
            int tint = placeColor(place.brand, fallback);
            LinearLayout row = row();
            Mark mark = new Mark(place.brand, category == null ? "other" : category.icon, fallback,
                    category == null ? Color.WHITE : category.background, 7);
            LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(35), dp(35));
            icon.setMargins(dp(3), 0, dp(16), 0);
            row.addView(mark, icon);
            LinearLayout right = column();
            LinearLayout line = row();
            TextView name = text(place.name, 16, INK, 600);
            singleLine(name);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = number(place.count + " 次", 14, MUTED, 600);
            count.setPadding(dp(5), 0, dp(10), 0);
            line.addView(count);
            line.addView(number(money(place.amount), 15, INK, 700));
            stack(right, line, 0, -2);
            BigDecimal firstAmount = ranking.get(0).amount;
            float portion = firstAmount.signum() == 0 ? 0 : place.amount.divide(firstAmount, MathContext.DECIMAL128).floatValue();
            stack(right, new Segments(new float[]{portion}, new int[]{tint}, false), 7, 5.3f);
            row.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
            row.setFocusable(true);
            row.setOnClickListener(view -> OverviewDaySheet.showReport((Activity) context,
                    place.name + " · " + period, place.entries, accounts, originalTransactions, openReceipt));
            stack(card, row, i == 0 ? 21 : 22, -2);
        }
        return card;
    }

    private LinearLayout currencies(List<Spend> ranking, BigDecimal total) {
        LinearLayout card = card(18, 18, 18, 18);
        stack(card, text("币种", 18, INK, 700), 0, -2);
        float[] portions = new float[ranking.size()];
        int[] colors = new int[ranking.size()];
        for (int i = 0; i < ranking.size(); i++) {
            portions[i] = total.signum() > 0 ? ranking.get(i).amount.divide(total, MathContext.DECIMAL128).floatValue() : 0;
            colors[i] = CURRENCY_COLORS[i % CURRENCY_COLORS.length];
        }
        stack(card, new Segments(portions, colors, true), 15, 13);
        for (int i = 0; i < ranking.size(); i++) {
            Spend item = ranking.get(i);
            LinearLayout line = row();
            View marker = new View(context);
            marker.setBackground(shape(colors[i], 8));
            LinearLayout.LayoutParams dot = new LinearLayout.LayoutParams(dp(10), dp(10));
            dot.rightMargin = dp(8);
            line.addView(marker, dot);
            TextView name = text(ExchangeRates.currencyName(item.name), 15, INK, 400);
            line.addView(name);
            String original = item.name.equals(base) ? ""
                    : ThemeColors.mask(context, ExchangeRates.format(item.nativeCents, item.name));
            TextView nativeMoney = number(original, 14, MUTED, 600);
            nativeMoney.setPadding(dp(6), 0, dp(3), 0);
            singleLine(nativeMoney);
            line.addView(nativeMoney, new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(number(money(item.amount), 15, INK, 700));
            stack(card, line, i == 0 ? 15 : 10, -2);
        }
        stack(card, text(rateStatus(), 13, MUTED, 400), 12, -2);
        return card;
    }

    private LinearLayout fixedExpenses(List<RecurringExpense> recurring, BigDecimal monthly, BigDecimal total,
                                       boolean annual, Runnable openBills) {
        LinearLayout card = card(17, 16, 17, 16);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout marks = new FrameLayout(context);
        marks.setClipChildren(false);
        marks.setClipToPadding(false);
        int count = Math.min(3, recurring.size());
        for (int i = count - 1; i >= 0; i--) {
            Ledger.Rule rule = recurring.get(i).rule;
            View mark = new ReceiptBadge(context, BillEditor.serviceTitle(rule), "calendar", PURPLE, dp(1), rule.service);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER_VERTICAL);
            params.leftMargin = dp(i * 17);
            marks.addView(mark, params);
        }
        LinearLayout.LayoutParams marksLayout = new LinearLayout.LayoutParams(dp(28 + (count - 1) * 17), dp(36));
        marksLayout.rightMargin = dp(14);
        card.addView(marks, marksLayout);
        LinearLayout labels = column();
        TextView headline = text("固定支出 " + recurring.size() + " 个 · 每月\n" + money(monthly), 17, INK, 700);
        headline.setLineSpacing(dp(1), 1);
        stack(labels, headline, 0, -2);
        stack(labels, text(fixedDetail(monthly, total, annual, false), 14, MUTED, 400), 4, -2);
        card.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (openBills != null) {
            card.addView(new Mark("", "chevron", 0xff919198, Color.TRANSPARENT, 0), new LinearLayout.LayoutParams(dp(22), dp(22)));
            clickable(card, openBills);
        }
        return card;
    }

    private LinearLayout insight(String glyph, int color, String title, String detail, List<View> marks,
                                 BigDecimal saving, Runnable open) {
        LinearLayout card = card(15, 15, 15, 15);
        card.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(43), dp(43));
        icon.rightMargin = dp(13);
        card.addView(new Mark("", glyph, color, wash(color), 13), icon);
        LinearLayout labels = column();
        stack(labels, text(title, 17, INK, 700), 0, -2);
        TextView summary = text(detail, 14, MUTED, 400);
        summary.setLineSpacing(dp(3), 1);
        stack(labels, summary, 5, -2);
        if (!marks.isEmpty() || saving != null) {
            LinearLayout footer = row();
            LinearLayout brandRow = row();
            for (View mark : marks) {
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(24), dp(24));
                params.rightMargin = dp(8);
                brandRow.addView(mark, params);
            }
            footer.addView(brandRow, new LinearLayout.LayoutParams(0, -2, 1));
            if (saving != null) {
                TextView badge = text("每年省 " + money(saving), 14, 0xff15783e, 700);
                badge.setBackground(shape(wash(0xff299259), 16));
                badge.setPadding(dp(10), dp(5), dp(10), dp(5));
                footer.addView(badge);
            }
            stack(labels, footer, 13, -2);
        }
        card.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (open != null) clickable(card, open);
        return card;
    }

    private List<View> recurringMarks(List<RecurringExpense> rows) {
        List<View> marks = new ArrayList<>();
        for (int i = 0; i < Math.min(rows.size(), 3); i++) {
            Ledger.Rule rule = rows.get(i).rule;
            String brand = rule.service.isEmpty() ? BillEditor.serviceTitle(rule) : rule.service;
            marks.add(new Mark(brand, "calendar", PURPLE, wash(PURPLE), 6));
        }
        return marks;
    }

    private String fixedDetail(BigDecimal monthly, BigDecimal total, boolean annual, boolean insight) {
        BigDecimal yearly = monthly.multiply(TWELVE);
        if (total.signum() == 0) return "一年 " + money(yearly);
        String period = insight ? "本月支出" : "月支出";
        return "约占" + period + "的 " + share(annual ? yearly : monthly, total) + "，一年 " + money(yearly);
    }

    private String rateStatus() {
        String label = rates.updatedLabel();
        String source = rates.sourceLabel();
        try {
            LocalDate date = LocalDate.parse(label);
            return "汇率：" + (source.isEmpty() ? "" : source + " · ")
                    + date.getMonthValue() + "月" + date.getDayOfMonth() + "日更新";
        } catch (DateTimeParseException builtIn) {
            return "汇率：" + (source.isEmpty() ? "内置" : source);
        }
    }

    private Map<String, BigDecimal> categories(List<Ledger.Entry> entries, LocalDate start, LocalDate end) {
        Map<String, BigDecimal> result = new HashMap<>();
        for (Ledger.Entry entry : entries) {
            if (isExpense(entry) && between(entry.date, start, end)) {
                result.merge(entry.displayCategory(), expense(entry), BigDecimal::add);
            }
        }
        return result;
    }

    private Place place(Ledger.Entry entry, Ledger.Rule rule, JSONObject originalRows) {
        JSONObject raw = ReceiptPresentation.retained(entry, originalRows);
        String brand = raw == null ? (entry.appName.isEmpty() ? ReferenceAssets.entryMerchant(context, entry.note) : "")
                : stringValue(raw, "merchant");
        String title = raw == null ? "" : stringValue(raw, "title");
        String remark = raw == null ? ReferenceAssets.entryRemark(entry.note, brand) : stringValue(raw, "note");
        if (rule != null) return new Place("rule:" + rule.id, rule.name, rule.service.isEmpty() ? brand : rule.service, remark);
        if (!brand.isEmpty()) {
            String brandName = ReferenceAssets.merchantTitle(context, brand);
            if (brandName.equals("美团外卖")) brandName = "美团";
            if (brandName.equals("盒马鲜生")) brandName = "盒马";
            return new Place("brand:" + brandName, brandName, brand, remark);
        }
        if (!entry.appName.isEmpty()) {
            return new Place("platform:" + entry.appName, entry.appName + "（平台）", entry.appName, remark);
        }
        String label = (title.isEmpty() ? remark : title).trim();
        return new Place("text:" + label, label, "", remark);
    }

    private static String stringValue(JSONObject row, String key) {
        Object value = row == null ? null : row.opt(key);
        return value instanceof String ? (String) value : "";
    }

    private static int placeColor(String brand, int fallback) {
        switch (ReferenceAssets.brandTitle(brand)) {
            case "Claude": return 0xffbb4e2e;
            case "山姆会员超市": case "山姆会员店": return 0xff006b95;
            case "海底捞": return 0xffe82e26;
            case "美团外卖": return 0xff8d7206;
            case "盒马": case "盒马鲜生": return 0xff197ca4;
            case "京东": return 0xffe7281b;
            default: return fallback;
        }
    }

    private static boolean isDelivery(String brand) {
        String name = ReferenceAssets.brandTitle(brand);
        return name.equals("美团外卖") || name.equals("饿了么");
    }

    private static boolean isExpense(Ledger.Entry entry) {
        return entry.transfer == 0 && entry.nativeCents < 0;
    }

    private static boolean between(LocalDate date, LocalDate start, LocalDate end) {
        return !date.isBefore(start) && !date.isAfter(end);
    }

    private BigDecimal expense(Ledger.Entry entry) {
        return rates.exactCny(entry.nativeCents, entry.currency, entry.cents).negate();
    }

    private BigDecimal monthlyExpense(Ledger.Rule rule) {
        BigDecimal value = rates.exactCny(rule.nativeCents, rule.currency, rule.cents).negate();
        return divide(value.multiply(BigDecimal.valueOf(rule.paymentsPerYear())), 12);
    }

    private List<RecurringExpense> activeExpenses(List<Ledger.Rule> rules) {
        List<RecurringExpense> result = new ArrayList<>();
        for (Ledger.Rule rule : rules) {
            if (rule.active && rule.nativeCents < 0) result.add(new RecurringExpense(rule, monthlyExpense(rule)));
        }
        result.sort(Comparator.comparing((RecurringExpense expense) -> expense.monthly).reversed());
        return result;
    }

    private static List<Spend> ranked(Map<String, Spend> values) {
        List<Spend> result = new ArrayList<>(values.values());
        result.sort(Comparator.comparing((Spend item) -> item.amount).reversed().thenComparing(item -> item.name));
        return result;
    }

    private static BigDecimal divide(BigDecimal amount, long divisor) {
        return amount.divide(BigDecimal.valueOf(divisor), MathContext.DECIMAL128);
    }

    private static String share(BigDecimal amount, BigDecimal total) {
        return amount.scaleByPowerOfTen(2).divide(total, 0, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private String money(BigDecimal cents) {
        return ExchangeRates.format(rates.displayCents(cents, base), base);
    }

    private LinearLayout card(int left, int top, int right, int bottom) {
        LinearLayout card = column();
        card.setBackground(shape(Color.WHITE, 26));
        card.setPadding(dp(left), dp(top), dp(right), dp(bottom));
        card.setElevation(dp(4));
        if (Build.VERSION.SDK_INT >= 28) {
            card.setOutlineAmbientShadowColor(0xffafb2bc);
            card.setOutlineSpotShadowColor(0xffabaeb9);
        }
        return card;
    }

    private void clickable(LinearLayout card, Runnable action) {
        card.setForeground(new RippleDrawable(ColorStateList.valueOf(0x1719191d), null, shape(Color.WHITE, 26)));
        card.setOnClickListener(view -> action.run());
    }

    private TextView text(String value, float size, int color, int weight) {
        TextView view = new TextView(context);
        view.setIncludeFontPadding(false);
        view.setTextSize(size * (11f / 12f));
        view.setTextColor(ThemeColors.text(context, color));
        view.setText(ThemeColors.mask(context, value));
        view.setTypeface(ReferenceAssets.text(context, weight));
        return view;
    }

    private TextView number(String value, float size, int color, int weight) {
        TextView view = text(value, size, color, weight);
        view.setTypeface(ReferenceAssets.numbers(context, weight));
        view.setSingleLine(true);
        return view;
    }

    private static void singleLine(TextView view) {
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void stack(LinearLayout parent, View child, float top, float height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? (int) height : dp(height));
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    private void section(LinearLayout parent, View child, float top, float sides) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(sides), dp(top), dp(sides), 0);
        parent.addView(child, params);
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ThemeColors.surface(context, color));
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int wash(int color) {
        int neutral = ThemeColors.dark(context) ? 28 : 255;
        return Color.rgb((neutral * 7 + Color.red(color)) / 8, (neutral * 7 + Color.green(color)) / 8,
                (neutral * 7 + Color.blue(color)) / 8);
    }

    private int dp(float value) {
        return Math.round(value * (11f / 12f) * context.getResources().getDisplayMetrics().density);
    }

    private static final class Spend {
        final String name, brand, category;
        final List<Ledger.Entry> entries = new ArrayList<>();
        BigDecimal amount = BigDecimal.ZERO;
        long nativeCents;
        int count;

        Spend(String name, String brand, String category) {
            this.name = name;
            this.brand = brand;
            this.category = category;
        }

        void add(Ledger.Entry entry, BigDecimal cost) {
            amount = amount.add(cost);
            nativeCents -= entry.nativeCents;
            entries.add(entry);
            count++;
        }
    }

    private static final class Place {
        final String key, name, brand, remark;

        Place(String key, String name, String brand, String remark) {
            this.key = key;
            this.name = name;
            this.brand = brand;
            this.remark = remark;
        }
    }

    private static final class RecurringExpense {
        final Ledger.Rule rule;
        final BigDecimal monthly;

        RecurringExpense(Ledger.Rule rule, BigDecimal monthly) {
            this.rule = rule;
            this.monthly = monthly;
        }
    }

    private final class Segments extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();
        private final float[] proportions;
        private final int[] colors;
        private final boolean dividers;

        Segments(float[] proportions, int[] colors, boolean dividers) {
            super(context);
            this.proportions = proportions;
            this.colors = colors;
            this.dividers = dividers;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            outline.rewind();
            outline.addRoundRect(0, 0, width, height, height * .5f, height * .5f, Path.Direction.CW);
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setColor(ThemeColors.surface(context, 0xffeeeeee));
            canvas.drawPath(outline, paint);
            if (ThemeColors.hidden(context)) return;
            canvas.save();
            canvas.clipPath(outline);
            float left = 0;
            for (int i = 0; i < proportions.length; i++) {
                float step = getWidth() * proportions[i];
                float right = Math.min(getWidth(), left + step);
                float gap = dividers && i < proportions.length - 1 ? Math.min(dp(2), step * .3f) : 0;
                paint.setColor(colors[i]);
                canvas.drawRect(left, 0, Math.max(left, right - gap), getHeight(), paint);
                if (gap > 0) {
                    paint.setColor(ThemeColors.surface(context, Color.WHITE));
                    canvas.drawRect(right - gap, 0, right, getHeight(), paint);
                }
                left = right;
            }
            canvas.restore();
        }
    }

    private final class Mark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path outline = new Path();
        private final RectF area = new RectF();
        private final Bitmap logo;
        private final String glyph;
        private final int ink, tile, corner;

        Mark(String brand, String glyph, int ink, int tile, int radius) {
            super(context);
            logo = brand.isEmpty() ? null : ReferenceAssets.merchantIcon(context, brand);
            this.glyph = glyph;
            this.ink = ink;
            this.tile = tile;
            corner = dp(radius);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            area.set(0, 0, width, height);
            outline.rewind();
            outline.addRoundRect(area, corner, corner, Path.Direction.CW);
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            if (logo != null) {
                canvas.save();
                canvas.clipPath(outline);
                canvas.drawBitmap(logo, null, area, paint);
                canvas.restore();
                return;
            }
            paint.setColor(tile);
            canvas.drawPath(outline, paint);
            float side = Math.min(getWidth(), getHeight()) * .58f;
            if (glyph.equals("target") || glyph.equals("chevron") || glyph.equals("overlap") || glyph.equals("recurring")
                    || glyph.equals("appstore") || glyph.equals("warning")) {
                drawSymbol(canvas, side);
            } else {
                TransactionEditor.drawGlyph(canvas, glyph, paint, ink, (getWidth() - side) / 2, (getHeight() - side) / 2, side);
            }
        }

        private void drawSymbol(Canvas canvas, float side) {
            canvas.save();
            canvas.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
            canvas.scale(side / 24f, side / 24f);
            paint.setColor(ink);
            paint.setStrokeWidth(1.85f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path stroke = new Path();
            switch (glyph) {
                case "warning":
                    stroke.moveTo(10, 4); stroke.quadTo(12, 1, 14, 4); stroke.lineTo(22, 18);
                    stroke.quadTo(23, 21, 20, 21); stroke.lineTo(4, 21); stroke.quadTo(1, 21, 2, 18);
                    stroke.close();
                    canvas.drawPath(stroke, paint);
                    canvas.drawLine(12, 8.5f, 12, 13.4f, paint);
                    canvas.drawPoint(12, 17, paint);
                    break;
                case "target":
                    canvas.drawCircle(12, 12, 8.7f, paint);
                    canvas.drawCircle(12, 12, 5.1f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(12, 12, 1.9f, paint);
                    break;
                case "overlap":
                    stroke.moveTo(3.5f, 16); stroke.lineTo(3.5f, 4);
                    stroke.quadTo(3.5f, 2, 5.5f, 2); stroke.lineTo(15.5f, 2); stroke.quadTo(17, 2, 17.7f, 3.5f);
                    canvas.drawPath(stroke, paint);
                    canvas.drawRoundRect(7, 6, 21, 22, 3, 3, paint);
                    break;
                case "recurring":
                    stroke.moveTo(13, 20); stroke.lineTo(5, 20); stroke.quadTo(3, 20, 3, 18); stroke.lineTo(3, 6);
                    stroke.quadTo(3, 4, 5, 4); stroke.lineTo(17, 4); stroke.quadTo(19, 4, 19, 6); stroke.lineTo(19, 9);
                    stroke.moveTo(3, 9); stroke.lineTo(16, 9);
                    stroke.moveTo(7, 2); stroke.lineTo(7, 6);
                    stroke.moveTo(15, 2); stroke.lineTo(15, 6);
                    stroke.moveTo(21, 19); stroke.cubicTo(17, 23, 13, 16, 18, 15); stroke.lineTo(22, 15);
                    stroke.moveTo(20, 12); stroke.lineTo(23, 15); stroke.lineTo(20, 17.5f);
                    canvas.drawPath(stroke, paint);
                    break;
                case "appstore":
                    canvas.drawCircle(12, 12, 8.6f, paint);
                    stroke.moveTo(8, 16); stroke.lineTo(13.3f, 7);
                    stroke.moveTo(10.6f, 7); stroke.lineTo(16.2f, 16);
                    stroke.moveTo(7.3f, 13.6f); stroke.lineTo(16.7f, 13.6f);
                    canvas.drawPath(stroke, paint);
                    break;
                default:
                    stroke.moveTo(8, 3); stroke.lineTo(17, 12); stroke.lineTo(8, 21);
                    canvas.drawPath(stroke, paint);
                    break;
            }
            canvas.restore();
        }
    }
}
