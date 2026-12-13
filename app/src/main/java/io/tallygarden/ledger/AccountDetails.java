package io.tallygarden.ledger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongFunction;

final class AccountDetails {
    private static final int PAPER = 0xfffefefe;
    private static final int INK = 0xff1b1b1d;
    private static final int MUTED = 0xff66666d;
    private static final int GREEN = 0xff187b3d;
    private static final int BLUE = 0xff398fec;
    private static final int SHORTFALL = 0xffbd4009;
    private static final int PREVIEW_COUNT = 5;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);

    interface Actions {
        void recurring(Ledger.Account account);
        void sortAccounts();
        void repay(Ledger.Account account);
        void adjustBalance(Ledger.Account account);
        void editAccount(Ledger.Account account);
        void openEntry(Ledger.Entry entry);
        default String debtTitle(Ledger.Entry source) { return ""; }
        default boolean isCreditRepayment(Ledger.Entry source) { return "还款".equals(source.category); }
    }

    private final Context context;
    private final Ledger.Account account;
    private final long balance;
    private final List<Ledger.Entry> all;
    private final List<Ledger.Entry> flows = new ArrayList<>();
    private final Map<Long, Ledger.Entry> transferSources = new HashMap<>();
    private final List<Ledger.Rule> rules;
    private final Map<Long, Ledger.Rule> ruleById = new HashMap<>();
    private final Map<String, CategoryCatalog.Item> expenseCategories = new HashMap<>();
    private final Map<String, CategoryCatalog.Item> incomeCategories = new HashMap<>();
    private final JSONObject originalTransactions;
    private final LongFunction<String> accountName;
    private final Actions actions;
    private final Runnable refreshScene;
    private final LocalDate today = LocalDate.now();
    private final ExchangeRates rates;
    private final String displayCurrency;
    private final int tint;
    private final Bitmap accountMark;
    private TextView outstandingDebt, availableCredit;
    private TextView projectionSummary;
    private String projectionMasked, projectionRevealed;

    AccountDetails(Context context, Ledger.Account account, long balance, List<Ledger.Entry> entries,
                   List<Ledger.Rule> rules, JSONObject originalTransactions, LongFunction<String> accountName,
                   Actions actions, Runnable refreshScene) {
        this.context = context;
        this.account = account;
        this.balance = balance;
        this.all = entries;
        this.rules = rules;
        this.originalTransactions = originalTransactions;
        this.accountName = accountName;
        this.actions = actions;
        this.refreshScene = refreshScene;
        accountMark = WalletArtwork.accountImage(context, account);
        rates = new ExchangeRates(context);
        String requestedCurrency = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        displayCurrency = rates.hasRate(requestedCurrency) ? requestedCurrency : "CNY";
        CategoryCatalog catalog = new CategoryCatalog(context);
        indexCategories(expenseCategories, catalog.items(false));
        indexCategories(incomeCategories, catalog.items(true));
        for (Ledger.Rule rule : rules) ruleById.put(rule.id, rule);
        tint = account.colorEnd != null && !ThemeColors.dark(context) ? account.colorEnd | 0xff000000
                : account.name.contains("招商") && account.color == 0 ? 0xff97152f
                : account.color != 0 ? account.color | 0xff000000
                : account.name.contains("微信") ? 0xff169357 : 0xff555eab;
        for (Ledger.Entry entry : entries) {
            if (entry.account == account.id) flows.add(entry);
            if (entry.transfer != 0 && entry.nativeCents < 0) transferSources.put(entry.transfer, entry);
        }
        flows.sort(Comparator.comparing((Ledger.Entry entry) -> entry.date)
                .thenComparing(entry -> entry.time).thenComparingLong(entry -> entry.id).reversed());
    }

    private static void indexCategories(Map<String, CategoryCatalog.Item> target, List<CategoryCatalog.Item> categories) {
        for (CategoryCatalog.Item item : categories) {
            target.put(item.name, item);
            target.put(item.id, item);
        }
    }

    void build(LinearLayout parent) {
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        padding(content, 16, 0, 16, 0);
        LinearLayout shortcuts = row();
        shortcuts.setClipChildren(false);
        shortcuts.setClipToPadding(false);
        addShortcut(shortcuts, "recurring", "周期记账", () -> actions.recurring(account));
        addShortcut(shortcuts, "sort", "排序", actions::sortAccounts);
        if (account.isCredit()) addShortcut(shortcuts, "repay", "还款", () -> actions.repay(account));
        if (account.trackBalance) addShortcut(shortcuts, "cash", account.isCredit() ? "调欠款" : "调余额",
                () -> actions.adjustBalance(account));
        addShortcut(shortcuts, "edit", "编辑", () -> actions.editAccount(account));
        add(content, shortcuts, 21, 62);
        add(content, summary(), 14, 72);
        if (account.isCredit() && account.trackBalance) add(content, creditInfo(), 14, -2);
        else if (account.trackBalance) add(content, projection(), 14, -2);
        add(content, recent(), 24, -2);
        add(parent, content, 0, -2);
    }

    private void addShortcut(LinearLayout strip, String icon, String name, Runnable tap) {
        LinearLayout tile = column();
        tile.setGravity(Gravity.CENTER);
        decorateCard(tile, 21, true);
        tile.addView(new Icon(icon, ThemeColors.text(context, INK)),
                new LinearLayout.LayoutParams(dp(23), dp(23)));
        TextView label = text(name, 14, INK, false);
        label.setTypeface(ReferenceAssets.text(context, 500));
        fit(label, 10, 14);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams textLayout = new LinearLayout.LayoutParams(-1, -2);
        textLayout.topMargin = dp(5);
        tile.addView(label, textLayout);
        LinearLayout.LayoutParams width = new LinearLayout.LayoutParams(0, -1, 1);
        if (strip.getChildCount() > 0) width.leftMargin = dp(8);
        strip.addView(tile, width);
        tile.setContentDescription(name);
        tile.setOnClickListener(view -> tap.run());
        tile.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: WalletArtwork.press(view, true); break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: WalletArtwork.press(view, false); break;
                default: break;
            }
            return false;
        });
    }

    private LinearLayout summary() {
        LinearLayout panel = row();
        decorateCard(panel, 24);
        padding(panel, 16, 13, 16, 13);
        YearMonth month = YearMonth.from(today);
        long income = 0;
        long expense = 0;
        for (Ledger.Entry entry : flows) {
            if (!month.equals(YearMonth.from(entry.date)) || entry.transfer != 0) continue;
            if (entry.accountCents > 0) income += entry.accountCents;
            else expense -= entry.accountCents;
        }
        statistic(panel, today.getMonthValue() + "月支出", money(expense), INK);
        statistic(panel, today.getMonthValue() + "月收入", money(income), income > 0 ? GREEN : INK);
        statistic(panel, "流水", flows.size() + " 笔", INK);
        return panel;
    }

    private LinearLayout projection() {
        LinearLayout panel = column();
        decorateCard(panel, 25);
        padding(panel, 16, 15, 16, 12);
        LocalDate currentMonth = YearMonth.from(today).atEndOfMonth();
        LocalDate end = YearMonth.from(today).plusMonths(1).atEndOfMonth();
        List<ForecastPoint> points = new ArrayList<>();
        long future = balance;
        ForecastPoint firstShort = null;
        int unsized = 0;
        for (Ledger.Occurrence bill : Ledger.upcoming(rules, all, today, end)) {
            if (bill.rule.account != account.id) continue;
            try {
                long change = rates.convert(bill.rule.nativeCents, bill.rule.currency, account.currency);
                future = Math.addExact(future, change);
                ForecastPoint point = new ForecastPoint(bill.date, future, BillEditor.serviceTitle(bill.rule), forecastTint(bill.rule));
                points.add(point);
                if (firstShort == null && future < 0 && change < 0) firstShort = point;
            } catch (IllegalArgumentException | ArithmeticException ignored) {
                unsized++;
            }
        }
        LinearLayout heading = row();
        heading.addView(text("余额推演", 18, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(text("到 " + end.format(DATE), 14, MUTED, false));
        add(panel, heading, 0, -2);
        String defaultLine;
        if (points.isEmpty()) defaultLine = "这段时间没有待入账的周期账单";
        else if (firstShort != null) defaultLine = firstShort.date.format(DATE) + "扣 " + firstShort.bill + " 时不够";
        else defaultLine = "扣完 " + points.size() + " 笔周期账单后余额还够";
        String balanceLine = points.isEmpty() || firstShort != null ? defaultLine
                : "扣完 " + points.size() + " 笔周期账单后还剩 " + money(future);
        if (unsized > 0) {
            String suffix = " · " + unsized + " 笔缺少汇率";
            defaultLine += suffix;
            balanceLine += suffix;
        }
        projectionMasked = defaultLine;
        projectionRevealed = balanceLine;
        int defaultColor = firstShort == null ? MUTED : shortageColor();
        projectionSummary = text(defaultLine, 14, defaultColor, false);
        projectionSummary.setSingleLine();
        projectionSummary.setEllipsize(TextUtils.TruncateAt.END);
        add(panel, projectionSummary, 8, -2);
        refreshMaskedAmounts();
        Chart chart = new Chart(points, today, end, defaultLine);
        add(panel, chart, 11, 139);
        add(panel, new ChartLabels(currentMonth, end), 1, 16);
        return panel;
    }

    private LinearLayout creditInfo() {
        LinearLayout panel = column();
        decorateCard(panel, 25);
        padding(panel, 16, 14, 16, 15);
        LinearLayout metrics = row();
        outstandingDebt = statistic(metrics, "欠款", "", INK);
        availableCredit = statistic(metrics, "可用额度", "", INK);
        LocalDate date = account.cardTerms.nextDueDate(today);
        long days = date == null ? 0 : ChronoUnit.DAYS.between(today, date);
        String due = date == null ? "没填还款日" : date.format(DATE) + (days == 0 ? " · 今天" : " · " + days + " 天后");
        TextView dueValue = statistic(metrics, "还款日", due, MUTED);
        fit(dueValue, 11, 14);
        panel.addView(metrics, new LinearLayout.LayoutParams(-1, -2));
        TextView description = text("刷卡记支出，欠款就增加；点「还款」从别的账户转进来，不算支出。", 14, MUTED, false);
        description.setLineSpacing(dp(3), 1);
        add(panel, description, 11, -2);
        refreshMaskedAmounts();
        return panel;
    }

    void refreshMaskedAmounts() {
        if (outstandingDebt == null && projectionSummary == null) return;
        SharedPreferences display = context.getSharedPreferences("ledger-display", Context.MODE_PRIVATE);
        boolean sealed = WalletArtwork.Film.enabled(context)
                && !display.getBoolean("wallet-peeled-" + account.id, false);
        boolean hidden = ThemeColors.hidden(context) || sealed
                || display.getBoolean("wallet-balance-hidden-" + account.id, false);
        if (projectionSummary != null) projectionSummary.setText(hidden ? projectionMasked : projectionRevealed);
        if (outstandingDebt == null) return;
        long owed = Math.max(0, -balance);
        outstandingDebt.setText(hidden ? "••••" : money(owed));
        Long maximum = account.cardTerms.limit;
        availableCredit.setText(maximum == null || maximum == 0 ? "—" : hidden ? "••••" : money(Math.max(0, maximum - owed)));
    }

    private LinearLayout recent() {
        LinearLayout section = column();
        LinearLayout heading = row();
        padding(heading, 4, 0, 4, 0);
        heading.addView(text("最近流水", 19, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView allButton = text("全部 " + flows.size() + " 笔 ›", 14, MUTED, false);
        heading.addView(allButton);
        add(section, heading, 0, 25);
        LinearLayout receipts = column();
        add(section, receipts, 12, -2);
        showRecentReceipts(receipts);
        if (!flows.isEmpty()) {
            allButton.setOnClickListener(view -> OverviewDaySheet.showWalletHistory((Activity) context,
                    account.name + " 的流水", flows, actions::openEntry, this::historyReceipt));
        } else {
            allButton.setText("0 笔");
        }
        return section;
    }

    private void showRecentReceipts(LinearLayout receipts) {
        if (flows.isEmpty()) {
            LinearLayout empty = column();
            decorateCard(empty, 22);
            padding(empty, 16, 16, 16, 16);
            add(empty, text("这个账户还没有流水", 14, MUTED, false), 0, -2);
            add(receipts, empty, 0, 48);
            return;
        }

        int count = Math.min(PREVIEW_COUNT, flows.size());
        for (int i = 0; i < count; i++) add(receipts, receipt(flows.get(i)), i == 0 ? 0 : 13, 84);
        receipts.post(refreshScene);
    }

    private Ledger.Entry transferSource(Ledger.Entry entry) {
        return transferSources.getOrDefault(entry.transfer, entry);
    }

    private String transferTitle(Ledger.Entry source) {
        JSONObject original = ReceiptPresentation.retained(source, originalTransactions);
        if (original != null && !original.isNull("debtId") && !original.optString("debtId").isEmpty()) {
            String debt = actions.debtTitle(source);
            if (!debt.isEmpty()) return "还款 · " + debt;
            String retainedTitle = original.optString("title");
            return retainedTitle.startsWith("还款 · ") ? retainedTitle : "还款";
        }
        return actions.isCreditRepayment(source) ? "还款" : "转账";
    }

    private String flowAmount(Ledger.Entry source, boolean transfer) {
        BigDecimal value = rates.exactCny(source.nativeCents, source.currency, source.cents);
        long cents = rates.displayCents(transfer ? value.abs() : value, displayCurrency);
        String amount = ExchangeRates.format(cents, displayCurrency);
        return !transfer && source.nativeCents > 0 ? "+" + amount : amount;
    }

    private boolean showsAccountPill() {
        return account.icon.equalsIgnoreCase("appstore") || account.type.equalsIgnoreCase("Apple Store");
    }

    private ReceiptRow historyReceipt(Ledger.Entry entry, Runnable open) {
        String time = receiptDate(entry.date) + " " + entry.time.format(TIME);
        if (entry.transfer != 0) {
            Ledger.Entry source = transferSource(entry);
            String title = transferTitle(source);
            String detail = "转账".equals(title) ? "转账" : "还款";
            return ReceiptRow.walletHistory(context, entry, null, title, time + " · " + accountName.apply(source.account),
                    flowAmount(source, true), detail, null, null, "", false, open);
        }
        ReceiptPresentation presentation = ReceiptPresentation.from(context, entry, originalTransactions);
        Ledger.Rule rule = ruleById.get(entry.rule);
        String brand = presentation.merchant.isEmpty() && rule != null ? rule.service : presentation.merchant;
        String title = flowTitle(entry, presentation, rule);
        String qualifier = entry.rule != 0 && !presentation.remark.isEmpty() ? presentation.remark : account.name;
        boolean accountPill = showsAccountPill();
        String category = entry.displayCategory();
        String detail = displayCurrency.equals(entry.currency) ? category
                : ExchangeRates.format(Math.abs(entry.nativeCents), entry.currency);
        CategoryCatalog.Item item = (entry.nativeCents > 0 ? incomeCategories : expenseCategories).get(category);
        return ReceiptRow.walletHistory(context, entry, item, title, accountPill ? time : time + " · " + qualifier,
                flowAmount(entry, false), detail, account.name, accountMark, brand, accountPill, open);
    }

    private static String flowTitle(Ledger.Entry entry, ReceiptPresentation presentation, Ledger.Rule rule) {
        if (rule != null && (entry.note.equals(rule.name) || entry.note.equals(rule.name + " · " + rule.alias))) {
            return rule.name;
        }
        return presentation.title;
    }

    private View receipt(Ledger.Entry entry) {
        boolean transfer = entry.transfer != 0;
        Ledger.Entry source = transfer ? transferSource(entry) : entry;
        boolean income = !transfer && entry.nativeCents > 0;
        boolean foreign = !displayCurrency.equals(entry.currency);
        ReceiptPresentation presentation = ReceiptPresentation.from(context, entry, originalTransactions);
        Ledger.Rule rule = ruleById.get(entry.rule);
        String name = transfer ? transferTitle(source) : flowTitle(entry, presentation, rule);
        boolean repayment = transfer && !"转账".equals(name);
        String category = transfer ? repayment ? "还款" : "转账" : entry.displayCategory();
        CategoryCatalog.Item categoryInfo = (income ? incomeCategories : expenseCategories).get(category);
        String brand = presentation.merchant.isEmpty() && rule != null ? rule.service : presentation.merchant;
        int flavor = repayment ? ReceiptRow.REPAYMENT_PURPLE : categoryTint(categoryInfo, brand, transfer, income);
        FrameLayout container = new FrameLayout(context);
        container.addView(new Receipt(flavor), new FrameLayout.LayoutParams(-1, -1));
        container.setClipChildren(false);
        LinearLayout line = row();
        FrameLayout left = new FrameLayout(context);
        left.setClipChildren(false);
        LinearLayout caption = row();
        padding(caption, 14, 0, 12, 0);
        String symbol = categoryInfo == null ? "other" : categoryInfo.icon;
        LinearLayout contextRows = column();
        padding(contextRows, 12, 0, 0, 0);
        View categoryIcon;
        if (repayment) categoryIcon = ReceiptRow.repaymentBadge(context, context.getResources().getDisplayMetrics().density);
        else if (transfer) categoryIcon = new ReceiptMark("transfer", flavor);
        else if (entry.appIcon.isEmpty() && ReferenceAssets.merchantIconKey(context, brand, name) == null) {
            categoryIcon = new ReceiptMark(symbol, flavor);
        } else categoryIcon = new ReceiptBadge(context, name, symbol, flavor, ReceiptRow.unit(context), brand, entry);
        caption.addView(categoryIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView label = text(name, 18, INK, false);
        label.setTypeface(ReferenceAssets.text(context, transfer ? 700 : 600));
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        add(contextRows, label, 0, -2);
        String time = receiptDate(entry.date) + " " + entry.time.format(TIME);
        LinearLayout metadata = row();
        boolean accountPill = !transfer && showsAccountPill();
        String qualifier = transfer ? accountName.apply(source.account)
                : entry.rule != 0 && !presentation.remark.isEmpty() ? presentation.remark : account.name;
        TextView meta = text(accountPill ? time : time + " · " + qualifier, 12, MUTED, false);
        meta.setSingleLine();
        meta.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));
        if (!transfer) addAccountBadge(metadata, accountPill);
        add(contextRows, metadata, 7, 23);
        caption.addView(contextRows, new LinearLayout.LayoutParams(0, -2, 1));
        left.addView(caption, new FrameLayout.LayoutParams(-1, -1));
        if (!transfer && entry.rule != 0) {
            FrameLayout.LayoutParams seal = new FrameLayout.LayoutParams(dp(61), dp(61), Gravity.CENTER_VERTICAL | Gravity.END);
            seal.rightMargin = dp(9);
            left.addView(new PostedStamp(context, entry.date, income,
                    context.getResources().getDisplayMetrics().density, false), seal);
        }
        line.addView(left, new LinearLayout.LayoutParams(0, -1, .68f));
        LinearLayout stub = column();
        stub.setGravity(Gravity.CENTER);
        padding(stub, 8, 0, 6, 0);
        String value = flowAmount(source, transfer);
        TextView amount = text(value, 18, transfer ? MUTED : income ? GREEN : INK, true);
        amount.setTypeface(ReferenceAssets.numbers(context, 900));
        fit(amount, 13, 18);
        amount.setGravity(Gravity.CENTER);
        add(stub, amount, 0, 25);
        String detail = foreign && !transfer ? ExchangeRates.format(Math.abs(entry.nativeCents), entry.currency) : category;
        TextView tag = text(detail, 13, MUTED, false);
        tag.setGravity(Gravity.CENTER);
        add(stub, tag, 4, -2);
        line.addView(stub, new LinearLayout.LayoutParams(0, -1, .32f));
        container.addView(line, new FrameLayout.LayoutParams(-1, -1));
        container.setContentDescription(name + "，" + time + "，" + account.name + "，" + amount.getText()
                + (entry.rule == 0 || transfer ? "" : income ? "，已收" : "，已扣"));
        container.setOnClickListener(view -> actions.openEntry(entry));
        container.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) WalletArtwork.press(view, true);
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                WalletArtwork.press(view, false);
            }
            return false;
        });
        return container;
    }

    private String receiptDate(LocalDate date) {
        long daysAgo = ChronoUnit.DAYS.between(date, today);
        if (daysAgo == 0) return "今天";
        if (daysAgo == 1) return "昨天";
        if (daysAgo == 2) return "前天";
        return date.format(DATE);
    }

    private static int forecastTint(Ledger.Rule rule) {
        switch (ReferenceAssets.brandTitle(rule.service.isEmpty() ? rule.name : rule.service)) {
            case "Claude": return 0xffdc7454;
            case "GitHub": return 0xff22282d;
            case "Firecrawl": return 0xfffd5a21;
            case "Cloudflare": return 0xfffb8522;
            case "1Password": return 0xff126ee4;
            default: return BLUE;
        }
    }

    private int shortageColor() {
        return ThemeColors.dark(context) ? 0xffff9259 : SHORTFALL;
    }

    private void addAccountBadge(LinearLayout metadata, boolean showName) {
        LinearLayout badge = row();
        if (showName) {
            GradientDrawable background = new GradientDrawable();
            background.setColor(ThemeColors.surface(context, 0xffeeeeef));
            background.setCornerRadius(dp(12));
            badge.setBackground(background);
            padding(badge, 3, 2, 6, 2);
        }
        ImageView mark = new ImageView(context);
        mark.setImageDrawable(accountMark == null ? new TransactionEditor.AccountDrawable(context, account.name)
                : new TransactionEditor.AccountDrawable(account.name, accountMark));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        badge.addView(mark, new LinearLayout.LayoutParams(dp(18), dp(18)));
        if (showName) {
            TextView label = text(account.name, 12, MUTED, false);
            label.setMaxWidth(dp(66));
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            padding(label, 4, 0, 0, 0);
            badge.addView(label);
        }
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
        size.leftMargin = dp(6);
        metadata.addView(badge, size);
    }

    private static int categoryTint(CategoryCatalog.Item category, String brand, boolean transfer, boolean income) {
        if (transfer) return 0xff748198;
        if (income) return 0xff43a773;
        switch (ReferenceAssets.brandTitle(brand)) {
            case "YouTube Premium": case "海底捞": return 0xffee5262;
            case "ChatGPT Plus": case "Spotify": return 0xff35a88d;
            case "Claude": return 0xffd37152;
            case "山姆会员店": case "盒马鲜生": return 0xff2a95ad;
            default: return category == null ? 0xff8e81c1 : category.color;
        }
    }

    private TextView statistic(LinearLayout root, String caption, String number, int color) {
        LinearLayout block = column();
        padding(block, 0, 0, 4, 0);
        add(block, text(caption, 14, MUTED, false), 0, -2);
        TextView amount = text(number, 18, color, true);
        amount.setTypeface(ReferenceAssets.numbers(context, 800));
        fit(amount, 13, 18);
        add(block, amount, 6, 23);
        root.addView(block, new LinearLayout.LayoutParams(0, -2, 1));
        return amount;
    }

    private void fit(TextView view, int minimum, int maximum) {
        view.setMaxLines(1);
        view.setAutoSizeTextTypeUniformWithConfiguration(minimum, maximum, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    private void decorateCard(View view, int radius) {
        decorateCard(view, radius, false);
    }

    private void decorateCard(View view, int radius, boolean shortcut) {
        boolean raised = shortcut && !ThemeColors.dark(context);
        GradientDrawable background = new GradientDrawable();
        background.setColor(raised ? Color.WHITE : ThemeColors.surface(context, PAPER));
        background.setCornerRadius(dp(radius));
        view.setBackground(background);
        view.setElevation(dp(raised ? 10 : 8));
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(raised ? 0xff93949e : 0xffbdc1cb);
            view.setOutlineSpotShadowColor(raised ? 0xffa5a6af : 0xffb4b6c0);
        }
    }

    private String money(long cents) {
        return ExchangeRates.format(cents, account.currency);
    }

    private LinearLayout row() {
        LinearLayout result = new LinearLayout(context);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(context);
        text.setText(ThemeColors.mask(context, value));
        text.setTextColor(color == GREEN && ThemeColors.dark(context) ? 0xff64d98d : ThemeColors.text(context, color));
        text.setTextSize(size);
        text.setIncludeFontPadding(false);
        text.setTypeface(ReferenceAssets.text(context, bold ? 700 : 400));
        return text;
    }

    private void add(LinearLayout root, View child, int top, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        params.topMargin = dp(top);
        root.addView(child, params);
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static final class ForecastPoint {
        final LocalDate date;
        final long amount;
        final String bill;
        final int color;

        ForecastPoint(LocalDate date, long amount, String bill, int color) {
            this.date = date;
            this.amount = amount;
            this.bill = bill;
            this.color = color;
        }
    }

    private final class Chart extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bank = new Path();
        private final Path step = new Path();
        private final DashPathEffect dashed = new DashPathEffect(new float[]{dp(4), dp(4)}, 0);
        private final List<ForecastPoint> points;
        private final LocalDate start;
        private final long span;
        private final long minimum;
        private final long maximum;
        Chart(List<ForecastPoint> points, LocalDate start, LocalDate end, String baseline) {
            super(context);
            this.start = start;
            this.points = points;
            span = Math.max(1, end.toEpochDay() - start.toEpochDay());
            long low = Math.min(0, balance), high = Math.max(0, balance);
            for (ForecastPoint point : points) {
                low = Math.min(low, point.amount);
                high = Math.max(high, point.amount);
            }
            minimum = low;
            maximum = high == low ? high + 1 : high;
            setContentDescription("账户余额推演 · " + baseline);
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float bottom = getHeight() - dp(3);
            float zero = y(0, bottom);
            step.rewind();
            bank.rewind();
            float lastY = y(balance, bottom);
            step.moveTo(0, lastY);
            bank.moveTo(0, zero);
            bank.lineTo(0, lastY);
            for (ForecastPoint point : points) {
                float x = x(point, width);
                step.lineTo(x, lastY);
                bank.lineTo(x, lastY);
                lastY = y(point.amount, bottom);
                step.lineTo(x, lastY);
                bank.lineTo(x, lastY);
            }
            step.lineTo(width, lastY);
            bank.lineTo(width, lastY);
            bank.lineTo(width, zero);
            bank.close();
            drawBalance(canvas, zero, bottom, true, tint);
            drawBalance(canvas, zero, bottom, false, shortageColor());
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xffc8c8ca);
            paint.setStrokeWidth(dp(1));
            paint.setPathEffect(dashed);
            canvas.drawLine(0, zero, width, zero, paint);
            paint.setPathEffect(null);
            paint.setStyle(Paint.Style.FILL);
            for (ForecastPoint point : points) {
                float x = x(point, width), y = y(point.amount, bottom);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(x, y, dp(4.3f), paint);
                paint.setColor(point.color);
                canvas.drawCircle(x, y, dp(3.3f), paint);
            }
        }

        private void drawBalance(Canvas canvas, float zero, float bottom, boolean positive, int color) {
            canvas.save();
            float top = positive ? 0 : zero;
            float limit = positive ? zero : bottom + dp(2);
            canvas.clipRect(0, top, getWidth(), limit);
            paint.setStyle(Paint.Style.FILL);
            int translucent = color & 0x00ffffff;
            int gradientStart = translucent | (positive ? 0x42000000 : 0x08000000);
            int gradientEnd = translucent | (positive ? 0x08000000 : 0x3e000000);
            paint.setShader(new LinearGradient(0, top, 0, limit, gradientStart, gradientEnd, Shader.TileMode.CLAMP));
            canvas.drawPath(bank, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color);
            paint.setStrokeWidth(dp(2.1f));
            canvas.drawPath(step, paint);
            canvas.restore();
        }

        private float x(ForecastPoint point, float width) {
            return width * (point.date.toEpochDay() - start.toEpochDay()) / span;
        }

        private float y(long count, float bottom) {
            double fraction = (maximum - (double) count) / (maximum - (double) minimum);
            return dp(6) + (float) (fraction * (bottom - dp(6)));
        }

    }

    private final class ChartLabels extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String middle, last;
        private final float monthEnd;

        ChartLabels(LocalDate currentMonthEnd, LocalDate end) {
            super(context);
            middle = currentMonthEnd.format(DATE);
            last = end.format(DATE);
            monthEnd = (float) ChronoUnit.DAYS.between(today, currentMonthEnd) / Math.max(1, ChronoUnit.DAYS.between(today, end));
            paint.setTypeface(ReferenceAssets.text(context, 400));
            paint.setTextSize(12 * context.getResources().getDisplayMetrics().scaledDensity);
            paint.setColor(ThemeColors.text(context, MUTED));
            setContentDescription("今天 · " + middle + " · " + last);
        }

        @Override protected void onDraw(Canvas canvas) {
            float labelY = getHeight() / 2f - (paint.ascent() + paint.descent()) / 2f;
            float lastX = getWidth() - paint.measureText(last);
            float middleX = getWidth() * monthEnd - paint.measureText(middle) / 2f;
            canvas.drawText("今天", 0, labelY, paint);
            if (middleX >= paint.measureText("今天") + dp(7) && middleX + paint.measureText(middle) <= lastX - dp(7)) {
                canvas.drawText(middle, middleX, labelY, paint);
            }
            canvas.drawText(last, lastX, labelY, paint);
        }
    }

    private final class Receipt extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path form = new Path();
        private final Path stubPath = new Path();
        private final RectF stub = new RectF();
        private final int accent;

        Receipt(int accent) {
            super(context);
            this.accent = accent;
            if (android.os.Build.VERSION.SDK_INT < 28) setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), joint = w * .68f;
            float top = dp(2), bottom = h - dp(4), radius = dp(19);
            if (w <= 0 || h <= 0) return;
            int paper = ThemeColors.surface(context, PAPER);
            form.rewind();
            form.moveTo(dp(2) + radius, top);
            form.lineTo(joint - dp(7), top);
            form.quadTo(joint - dp(5), top + dp(6), joint, top + dp(7));
            for (float y = top + dp(8); y < bottom - dp(7); y += dp(5)) {
                form.lineTo(joint - dp(3), y + dp(2));
                form.lineTo(joint, y + dp(5));
            }
            form.quadTo(joint - dp(5), bottom - dp(6), joint - dp(7), bottom);
            form.lineTo(dp(2) + radius, bottom);
            form.quadTo(dp(2), bottom, dp(2), bottom - radius);
            form.lineTo(dp(2), top + radius);
            form.quadTo(dp(2), top, dp(2) + radius, top);
            form.close();
            paint.setColor(paper);
            paint.setShadowLayer(dp(4), dp(1), dp(3), 0x210b1328);
            canvas.drawPath(form, paint);
            stub.set(joint + dp(3), top + dp(2), w - dp(2), bottom + dp(1));
            stubPath.rewind();
            stubPath.moveTo(stub.left + dp(5), stub.top);
            stubPath.lineTo(stub.right - radius, stub.top);
            stubPath.quadTo(stub.right, stub.top, stub.right, stub.top + radius);
            stubPath.lineTo(stub.right, stub.bottom - radius);
            stubPath.quadTo(stub.right, stub.bottom, stub.right - radius, stub.bottom);
            stubPath.lineTo(stub.left + dp(5), stub.bottom);
            stubPath.quadTo(stub.left + dp(4), stub.bottom - dp(5), stub.left, stub.bottom - dp(7));
            for (float y = stub.bottom - dp(8); y > stub.top + dp(7); y -= dp(5)) {
                stubPath.lineTo(stub.left + dp(3), y - dp(2));
                stubPath.lineTo(stub.left, y - dp(5));
            }
            stubPath.quadTo(stub.left + dp(4), stub.top + dp(6), stub.left + dp(5), stub.top);
            stubPath.close();
            paint.setColor(paper);
            canvas.drawPath(stubPath, paint);
            paint.clearShadowLayer();
            paint.setColor(accent & 0x16ffffff);
            canvas.drawPath(stubPath, paint);
        }
    }

    private final class ReceiptMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrows = new Path();
        private final String symbol;
        private final int color;

        ReceiptMark(String symbol, int color) {
            super(context);
            this.symbol = symbol;
            this.color = color;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float scale = Math.min(getWidth(), getHeight()) / 48f;
            canvas.save();
            canvas.translate((getWidth() - 48 * scale) / 2, (getHeight() - 48 * scale) / 2);
            canvas.scale(scale, scale);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawRoundRect(3, 3, 45, 45, 9, 9, paint);
            if (symbol.equals("transfer")) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3.25f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setColor(Color.WHITE);
                arrows.rewind();
                arrows.moveTo(14.5f, 18.5f);
                arrows.lineTo(39, 18.5f);
                arrows.lineTo(33, 12.5f);
                arrows.moveTo(33.5f, 29.5f);
                arrows.lineTo(9, 29.5f);
                arrows.lineTo(15, 35.5f);
                canvas.drawPath(arrows, paint);
            } else {
                TransactionEditor.drawGlyph(canvas, symbol, paint, Color.WHITE, 9, 9, 30);
            }
            canvas.restore();
        }
    }

    private final class Icon extends View {
        private final String symbol;
        private final int foreground;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(String symbol, int foreground) {
            super(context);
            this.symbol = symbol;
            this.foreground = foreground;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            int saved = canvas.save();
            canvas.scale(getWidth() / 32f, getHeight() / 32f);
            paint.setColor(foreground);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            switch (symbol) {
                case "recurring":
                    canvas.drawArc(6, 6, 26, 26, 188, 140, false, paint);
                    lines(canvas, 24.5f, 5, 24.5f, 11, 18.5f, 11);
                    canvas.drawArc(6, 6, 26, 26, 8, 140, false, paint);
                    lines(canvas, 7.5f, 27, 7.5f, 21, 13.5f, 21);
                    break;
                case "sort":
                    lines(canvas, 5, 11, 9, 7, 13, 11);
                    lines(canvas, 9, 7, 9, 25);
                    lines(canvas, 19, 21, 23, 25, 27, 21);
                    lines(canvas, 23, 7, 23, 25);
                    break;
                case "repay":
                    canvas.drawRoundRect(5, 7, 26, 24, 3.5f, 3.5f, paint);
                    lines(canvas, 5, 13, 26, 13);
                    lines(canvas, 10, 18, 12, 18);
                    canvas.save();
                    paint.setColor(ThemeColors.surface(context, PAPER));
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(17, 17, 30, 27, paint);
                    canvas.restore();
                    paint.setColor(foreground);
                    paint.setStyle(Paint.Style.STROKE);
                    lines(canvas, 17, 22, 28, 22, 24, 18);
                    lines(canvas, 28, 22, 24, 26);
                    break;
                case "cash":
                    canvas.drawCircle(16, 16, 10.5f, paint);
                    lines(canvas, 19.3f, 12, 12.8f, 12, 12.8f, 16, 19.3f, 16, 19.3f, 20, 12.6f, 20);
                    lines(canvas, 16, 10, 16, 22); break;
                case "edit":
                    lines(canvas, 8, 11, 5, 11, 5, 26, 20, 26, 20, 22);
                    lines(canvas, 11, 20, 11, 16, 22, 5, 26, 9, 15, 20, 11, 20); break;
                default: break;
            }
            canvas.restoreToCount(saved);
        }

        private void lines(Canvas canvas, float... coordinates) {
            path.rewind();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
            canvas.drawPath(path, paint);
        }
    }
}
