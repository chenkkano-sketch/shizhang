package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class OverviewPanel extends LinearLayout {
    static final int DRAWER_RADIUS_DP = 34;
    static final int CASH_HANDLE_DP = 44;
    private static final int INK = 0xff1b1b1e, MUTED = 0xff66676e, BLUE = 0xff0964e8, GREEN = 0xff147b38;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final int RECENT_LIMIT = 5, UPCOMING_LIMIT = 4;
    private int drawerTint;
    private GradientDrawable drawerBackground;
    private int pinnedOffset;
    private float bodyAlpha = 1f;
    private final ExchangeRates rates;
    private final String baseCurrency;

    interface Actions {
        void toggleDrawer();
        void clearDemo();
        void budget();
        boolean hasQuickTemplates();
        View quickStrip();
        void quickManager();
        void amountVisibility();
        void wallet(long accountId);
        void report();
        void bills();
        void calendar();
        void openRecent(Ledger.Entry entry);
        void openUpcoming(Ledger.Occurrence occurrence);
        void addFirstEntry();
        void addBill();
    }

    OverviewPanel(Context context, boolean demo, boolean cash, int tint, long budget, List<Ledger.Entry> entries,
            List<Ledger.Account> accounts, List<Ledger.Rule> rules, List<DebtPages.Debt> debts,
            JSONObject originalTransactions, Actions actions) {
        super(context);
        rates = new ExchangeRates(context);
        String base = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        baseCurrency = rates.hasRate(base) ? base : "CNY";
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        setDrawerTint(tint);
        setClipChildren(false);
        LocalDate today = LocalDate.now();
        YearMonth month = YearMonth.from(today);
        List<Ledger.Entry> current = new ArrayList<>();
        CashflowTotals cashflow = new CashflowTotals(rates);
        for (Ledger.Entry entry : entries) {
            if (entry.transfer != 0 || !YearMonth.from(entry.date).equals(month)) continue;
            current.add(entry);
            cashflow.accept(entry);
        }

        LinearLayout handleZone = new LinearLayout(context);
        handleZone.setGravity(Gravity.CENTER);
        View handle = new View(context);
        handle.setBackground(shape(0x47514b48, 4));
        handleZone.addView(handle, new LayoutParams(dp(38), dp(5)));
        handleZone.setContentDescription("展开或收起概览");
        handleZone.setOnClickListener(v -> actions.toggleDrawer());
        addView(handleZone, new LayoutParams(-1, dp(cash ? CASH_HANDLE_DP : 26)));

        if (demo) addDemoBanner(actions);
        addTotals(month, cashflow, demo, actions);
        BigDecimal pending = budget > 0 ? BigDecimal.ZERO
                : CashflowTotals.scheduledExpense(rates, Ledger.upcoming(rules, entries, today, month.atEndOfMonth()));
        BudgetTicket ticket = new BudgetTicket(cashflow.expense, budget, pending);
        addInset(ticket, 16, 9, 64);
        ticket.setOnClickListener(v -> actions.budget());

        if (actions.hasQuickTemplates()) {
            addSection("随手记 · 点一下记一笔，长按可改", "管理 ›", actions::quickManager);
            addView(actions.quickStrip(), new LayoutParams(-1, -2));
        } else {
            addInset(actions.quickStrip(), 16, 14, 92);
        }
        LedgerPages.WalletProjection projection = new LedgerPages.WalletProjection(accounts, entries, rules, today, rates);
        addAccountHighlights(accounts, current, projection, actions);
        addInset(new OverviewInsights(context, today, entries, accounts, debts, projection, rates, baseCurrency,
                actions::calendar, () -> actions.wallet(0)), 16, accounts.isEmpty() ? 28 : 13, 135);
        addRecent(entries, accounts, originalTransactions, today, actions);
        addUpcoming(entries, accounts, rules, today, actions);
        addFooter(ReportInsights.preview(context, rates, baseCurrency, entries, rules, accounts, today, budget,
                originalTransactions, projection), demo, actions);
        addView(new View(context), new LayoutParams(1, dp(demo ? 99 : 63)));
    }

    private void addRecent(List<Ledger.Entry> entries, List<Ledger.Account> accounts, JSONObject originalTransactions,
                           LocalDate today, Actions actions) {
        Context context = getContext();
        List<Ledger.Entry> recent = recentEntries(entries, today);
        if (recent.isEmpty()) {
            addReceiptHeading("最近记账", null, 21, null);
            addEmptyRecent(actions::addFirstEntry);
            return;
        }
        addReceiptHeading("最近记账", "去日历看全部 ›", 21, actions::calendar);

        CategoryCatalog catalog = new CategoryCatalog(context);
        for (Ledger.Entry entry : recent) {
            Ledger.Account account = findAccount(accounts, entry.account);
            ReceiptPresentation receipt = ReceiptPresentation.from(context, entry, originalTransactions);
            String metadata = recentDate(entry.date, today) + " " + entry.time.format(TIME);
            if (!receipt.remark.isEmpty() && !receipt.remark.equals(receipt.title)) metadata += " · " + receipt.remark;
            else if (!receipt.title.equals(entry.categoryPath())) metadata += " · " + entry.categoryPath();
            CategoryCatalog.Item category = catalog.forEntry(entry);
            long value = rates.displayCents(rates.exactCny(entry.nativeCents, entry.currency, entry.cents), baseCurrency);
            String amount = (entry.nativeCents > 0 ? "+" : "") + ExchangeRates.format(value, baseCurrency).replace('−', '-');
            String detail = baseCurrency.equals(entry.currency) ? entry.categoryPath()
                    : ExchangeRates.format(Math.abs(entry.nativeCents), entry.currency);
            ReceiptRow row = ReceiptRow.overviewRecent(context, entry, category, receipt.title, metadata, amount, detail,
                    account == null ? null : account.name, WalletArtwork.accountImage(context, account), receipt.merchant,
                    () -> actions.openRecent(entry));
            addView(row, new LayoutParams(-1, ReceiptRow.height(context)));
        }
    }

    static List<Ledger.Entry> recentEntries(List<Ledger.Entry> entries, LocalDate today) {
        List<Ledger.Entry> recent = new ArrayList<>();
        for (Ledger.Entry entry : entries) if (entry.transfer == 0 && !entry.date.isAfter(today)) recent.add(entry);
        recent.sort(Comparator.comparing((Ledger.Entry entry) -> entry.date)
                .thenComparing(entry -> entry.time).thenComparingLong(entry -> entry.id).reversed());
        return recent.subList(0, Math.min(RECENT_LIMIT, recent.size()));
    }

    private static String recentDate(LocalDate date, LocalDate today) {
        if (date.equals(today)) return "今天";
        if (date.equals(today.minusDays(1))) return "昨天";
        if (date.equals(today.minusDays(2))) return "前天";
        return date.format(DAY);
    }

    private void addUpcoming(List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules,
                             LocalDate today, Actions actions) {
        List<Ledger.Occurrence> upcoming = upcomingEntries(rules, entries, today);
        if (rules.isEmpty()) {
            addReceiptHeading("周期账单", null, 14, null);
            addEmptyBills(actions::addBill);
            return;
        }
        int active = 0;
        for (Ledger.Rule rule : rules) if (rule.active) active++;
        addReceiptHeading("待扣账单", active + " 个周期账单 ›", 18, actions::bills);
        Context context = getContext();
        CategoryCatalog catalog = new CategoryCatalog(context);
        for (Ledger.Occurrence occurrence : upcoming) {
            Ledger.Rule rule = occurrence.rule;
            Ledger.Account account = findAccount(accounts, rule.account);
            boolean showAccountName = account != null && ("appstore".equalsIgnoreCase(account.icon)
                    || "Apple Store".equalsIgnoreCase(account.type));
            long days = ChronoUnit.DAYS.between(today, occurrence.date);
            String subtitle = occurrence.date.format(DAY) + " · " + (days == 0 ? "今天" : days + " 天后");
            String nativeAmount = rule.currency.equals(baseCurrency) ? ""
                    : ExchangeRates.format(Math.abs(rule.nativeCents), rule.currency);
            String amount = money(rates.exactCny(rule.nativeCents, rule.currency, rule.cents).abs());
            ReceiptRow row = ReceiptRow.overviewUpcoming(context, occurrence, catalog.find(false, rule.category),
                    account == null ? null : account.name, WalletArtwork.accountImage(context, account), subtitle,
                    amount, nativeAmount, showAccountName, () -> actions.openUpcoming(occurrence));
            addView(row, new LayoutParams(-1, ReceiptRow.height(context)));
        }
    }

    static List<Ledger.Occurrence> upcomingEntries(List<Ledger.Rule> rules, List<Ledger.Entry> entries, LocalDate today) {
        List<Ledger.Occurrence> next = new ArrayList<>();
        Set<Long> shown = new HashSet<>();
        for (Ledger.Occurrence occurrence : Ledger.upcoming(rules, entries, today, today.plusYears(1))) {
            if (occurrence.rule.nativeCents >= 0 || !shown.add(occurrence.rule.id)) continue;
            next.add(occurrence);
            if (next.size() == UPCOMING_LIMIT) break;
        }
        return next;
    }

    private static Ledger.Account findAccount(List<Ledger.Account> accounts, long id) {
        for (Ledger.Account account : accounts) if (account.id == id) return account;
        return null;
    }

    private void addReceiptHeading(String title, String action, int top, Runnable open) {
        LinearLayout heading = line();
        heading.addView(text(title, 17, INK, true), new LayoutParams(0, -2, 1));
        if (action != null) {
            TextView link = text(action, 14, MUTED, false);
            link.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            link.setOnClickListener(view -> open.run());
            heading.addView(link, new LayoutParams(-2, -1));
        }
        addInset(heading, 21, top, 36);
    }

    private void addEmptyRecent(Runnable open) {
        LinearLayout empty = vertical();
        empty.setGravity(Gravity.CENTER);
        decorateOverviewCard(empty);
        empty.addView(new DashboardMark("receipt", MUTED), new LayoutParams(dp(30), dp(30)));
        TextView title = centeredText("还没有记账", 16, INK, true);
        LayoutParams titleSize = new LayoutParams(-2, -2);
        titleSize.topMargin = dp(7);
        empty.addView(title, titleSize);
        TextView detail = centeredText("点这里或右上角 ＋ 记第一笔", 13, MUTED, false);
        LayoutParams detailSize = new LayoutParams(-2, -2);
        detailSize.topMargin = dp(5);
        empty.addView(detail, detailSize);
        empty.setOnClickListener(view -> open.run());
        addInset(empty, 16, 2, 136);
    }

    private void addEmptyBills(Runnable open) {
        LinearLayout card = line();
        decorateOverviewCard(card);
        pad(card, 16, 0, 16, 0);
        View calendar = new DashboardMark("cycle", 0xffb94420);
        calendar.setBackground(shape(0xfffae9e2, 14));
        LayoutParams markSize = new LayoutParams(dp(44), dp(44));
        markSize.rightMargin = dp(13);
        card.addView(calendar, markSize);
        LinearLayout labels = vertical();
        labels.addView(text("有固定收支要按周期记？", 16, INK, true));
        TextView detail = text("订阅、房租、话费、工资……记成周期账单，到期自动记一笔", 13, MUTED, false);
        LayoutParams detailSize = new LayoutParams(-1, -2);
        detailSize.topMargin = dp(4);
        labels.addView(detail, detailSize);
        card.addView(labels, new LayoutParams(0, -2, 1));
        card.addView(centeredText("＋", 23, MUTED, false), new LayoutParams(dp(20), -2));
        card.setOnClickListener(view -> open.run());
        addInset(card, 16, 2, 94);
    }

    private TextView centeredText(String value, int size, int color, boolean bold) {
        TextView label = text(value, size, color, bold);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private void decorateOverviewCard(View card) {
        card.setBackground(shape(Color.WHITE, 24));
        WalletArtwork.shadow(card, dp(24), 0, dp(7), ThemeColors.dark(getContext()) ? Color.BLACK : 0xffa4a7b0);
    }

    private void addFooter(ReportInsights.Preview preview, boolean demo, Actions actions) {
        if (preview != null) {
            LinearLayout footer = line();
            decorateOverviewCard(footer);
            pad(footer, 16, 0, 17, 0);
            View bulb = new DashboardMark("bulb", 0xffb57509);
            bulb.setBackground(shape(0xffffefd4, 14));
            LayoutParams bulbSize = new LayoutParams(dp(40), dp(40));
            bulbSize.rightMargin = dp(13);
            footer.addView(bulb, bulbSize);
            LinearLayout labels = vertical();
            TextView title = text(preview.title, 15, INK, true);
            title.setMaxLines(2);
            labels.addView(title);
            if (preview.additional > 0) {
                TextView detail = text("还有 " + preview.additional + " 条账本洞察和省钱建议", 13, MUTED, false);
                LayoutParams detailSize = new LayoutParams(-1, -2);
                detailSize.topMargin = dp(4);
                labels.addView(detail, detailSize);
            }
            footer.addView(labels, new LayoutParams(0, -2, 1));
            TextView arrow = text("›", 23, MUTED, false);
            arrow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            footer.addView(arrow, new LayoutParams(dp(17), -1));
            footer.setOnClickListener(view -> actions.report());
            addInset(footer, 16, 16, 70);
        }
        if (demo) {
            TextView note = text(DemoMode.enabled(getContext())
                    ? "正在展示独立的示例账本。\n可在「钱包 › 设置 › 数据」切回原账本。"
                    : "以上是虚构的示例账目，可点顶部提示条\n或在 钱包 › 设置 › 数据 里清空。", 12, MUTED, false);
            note.setGravity(Gravity.CENTER);
            note.setLineSpacing(dp(3), 1f);
            addInset(note, 16, 19, -2);
        }
    }

    private final class DashboardMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String glyph;
        private final int color;

        DashboardMark(String glyph, int color) {
            super(OverviewPanel.this.getContext());
            this.glyph = glyph;
            this.color = color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(Math.min(getWidth(), getHeight()), dp(glyph.equals("receipt") ? 26 : 22));
            canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24, size / 24);
            paint.setColor(ThemeColors.text(getContext(), color));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(glyph.equals("bulb") ? 1.85f : 2.3f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            path.reset();
            if (glyph.equals("receipt")) {
                path.moveTo(4, 22); path.lineTo(4, 4); path.quadTo(4, 2, 6, 2); path.lineTo(18, 2);
                path.quadTo(20, 2, 20, 4); path.lineTo(20, 22); path.lineTo(16, 19); path.lineTo(12, 22);
                path.lineTo(8, 19); path.close();
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                paint.setTextSize(13);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText("$", 12, 15.8f, paint);
            } else if (glyph.equals("cycle")) {
                canvas.drawRoundRect(3, 5, 20, 20, 3, 3, paint);
                canvas.drawLine(3, 10, 20, 10, paint);
                canvas.drawLine(8, 3, 8, 7, paint);
                canvas.drawLine(15, 3, 15, 7, paint);
                path.moveTo(11, 17); path.lineTo(21, 17); path.lineTo(18, 14);
                path.moveTo(21, 17); path.lineTo(18, 20);
                canvas.drawPath(path, paint);
            } else {
                path.moveTo(9, 17); path.cubicTo(9, 14.5f, 7, 14, 7, 10.5f); path.cubicTo(7, 4, 17, 4, 17, 10.5f);
                path.cubicTo(17, 14, 15, 14.5f, 15, 17); path.lineTo(15, 19);
                path.quadTo(12, 23, 9, 19); path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(9, 17, 15, 17, paint);
                canvas.drawLine(12, 1.5f, 12, 3, paint);
                canvas.drawLine(2, 11, 3.5f, 11, paint);
                canvas.drawLine(20.5f, 11, 22, 11, paint);
                canvas.drawLine(4.5f, 4.2f, 5.8f, 5.5f, paint);
                canvas.drawLine(18.2f, 5.5f, 19.5f, 4.2f, paint);
            }
            canvas.restore();
        }
    }

    void setDrawerTint(int tint) {
        if (drawerTint == tint) return;
        drawerTint = tint;
        updateDrawerBackground();
    }

    private void updateDrawerBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        int paper = ThemeColors.dark(getContext()) ? 0xff121215 : 0xfff0f0f2;
        int[] colors = {drawerTint, paper, paper};
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            float fade = Math.max(.015f, Math.min(.70f, dp(167f) / (float) Math.max(1, getHeight())));
            background.setColors(colors, new float[]{0, fade, 1});
        } else {
            background.setColors(colors);
        }
        float corner = dp(DRAWER_RADIUS_DP);
        background.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
        background.setBounds(0, 0, getWidth(), getHeight());
        drawerBackground = background;
        invalidate();
    }

    void setPinnedOffset(int offset) {
        if (pinnedOffset == offset) return;
        pinnedOffset = offset;
        invalidate();
    }

    // Leave only the handle when the drawer reaches the floating navigation bar.
    void setCashReveal(int y, int travel) {
        float alpha = travel == 0 ? 1f : Math.min(1f, y / (float) Math.min(dp(60), travel));
        if (alpha == bodyAlpha) return;
        bodyAlpha = alpha;
        getChildAt(0).setContentDescription(alpha == 0f ? "展开概览" : "展开或收起概览");
        for (int i = 1; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.setAlpha(alpha);
            child.setVisibility(alpha == 0f ? INVISIBLE : VISIBLE);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (drawerBackground == null) return;
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.translate(0, pinnedOffset);
        drawerBackground.draw(canvas);
        canvas.restoreToCount(save);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (height != oldHeight || width != oldWidth) updateDrawerBackground();
    }

    private void addDemoBanner(Actions actions) {
        LinearLayout banner = line();
        GradientDrawable outline = shape(0xfffffafa, 14);
        outline.setStroke(dp(1), 0xffbdd5fa);
        banner.setBackground(outline);
        pad(banner, 13, 0, 12, 0);
        TextView spark = text("✧", 19, BLUE, true);
        banner.addView(spark, new LayoutParams(dp(20), -2));
        boolean presenting = DemoMode.enabled(getContext());
        TextView title = text(presenting ? "正在使用示例数据" : "当前账本含有示例数据", 12, MUTED, true);
        title.setSingleLine(true);
        banner.addView(title, new LayoutParams(0, -2, 1));
        TextView action = text(presenting ? "演示设置 ›" : "清空整个账本 ›", 12, BLUE, true);
        action.setSingleLine(true);
        banner.addView(action);
        banner.setOnClickListener(v -> actions.clearDemo());
        addInset(banner, 16, 0, 38);
    }

    private void addTotals(YearMonth month, CashflowTotals cashflow, boolean demo, Actions actions) {
        LinearLayout totals = line();
        boolean showsIncome = cashflow.income.signum() > 0;
        if (!showsIncome) totals.setGravity(Gravity.BOTTOM);
        LinearLayout expenses = vertical();
        LinearLayout expenseHeading = line();
        expenseHeading.addView(text(month.getMonthValue() + "月支出", 15, MUTED, false));
        View eye = new EyeMark();
        LayoutParams eyeSize = new LayoutParams(dp(14), dp(14));
        eyeSize.leftMargin = dp(5);
        expenseHeading.addView(eye, eyeSize);
        expenses.addView(expenseHeading);
        TextView amount = text("", 36, INK, true);
        amount.setTypeface(ReferenceAssets.numbers(getContext(), 900));
        amount.setText(largeAmount(rates.displayCents(cashflow.expense, baseCurrency), baseCurrency));
        fitAmount(amount, 18, 36);
        expenses.addView(amount, new LayoutParams(-1, -2));
        expenseHeading.setContentDescription("显示或隐藏总支出");
        expenseHeading.setOnClickListener(v -> actions.amountVisibility());
        totals.addView(expenses, new LayoutParams(0, -2, 1));
        LinearLayout other = vertical();
        other.setGravity(Gravity.END);
        if (showsIncome) {
            TextView earnings = text("", 13, MUTED, false);
            SpannableString colored = new SpannableString("收入  +" + money(cashflow.income));
            colored.setSpan(new android.text.style.ForegroundColorSpan(GREEN), 4, colored.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            earnings.setText(colored);
            fitAmount(earnings, 9, 13);
            earnings.setGravity(Gravity.END);
            other.addView(earnings, new LayoutParams(-1, -2));
        }
        TextView number = text(cashflow.count + " 笔", 15, MUTED, false);
        LayoutParams countParams = new LayoutParams(-2, -2);
        if (showsIncome) countParams.topMargin = dp(9);
        else countParams.bottomMargin = dp(2);
        other.addView(number, countParams);
        totals.addView(other, new LayoutParams(dp(122), -2));
        addInset(totals, 22, demo ? 15 : 7, -2);
    }

    private void addAccountHighlights(List<Ledger.Account> accounts, List<Ledger.Entry> current,
            LedgerPages.WalletProjection projection, Actions actions) {
        if (accounts.isEmpty()) return;
        Context context = getContext();
        SharedPreferences display = DemoMode.storage(context, "ledger-display");
        LinearLayout row = line();
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (boolean needsFunds : new boolean[]{true, false}) {
            for (int index = 0; index < accounts.size() && row.getChildCount() < 2; index++) {
                Ledger.Account account = accounts.get(index);
                LedgerPages.PendingBalance shortage = projection.shortages.get(account.id);
                if (!account.trackBalance || needsFunds != (shortage != null)
                        || (!needsFunds && account.isCredit())) continue;
                LayoutParams size = new LayoutParams(0, dp(120), 1);
                // The card owns the 8 dp projecting grip, so touches on the tab reach the film.
                if (row.getChildCount() > 0) size.leftMargin = dp(4);
                row.addView(highlight(account, index, projection.balances.get(account.id), shortage, current,
                        display, actions), size);
            }
        }
        if (row.getChildCount() > 0) {
            LayoutParams bounds = new LayoutParams(-1, -2);
            bounds.setMargins(dp(16), dp(13), dp(8), 0);
            addView(row, bounds);
        }
    }

    private View highlight(Ledger.Account account, int index, long balance, LedgerPages.PendingBalance shortage,
            List<Ledger.Entry> current, SharedPreferences display, Actions actions) {
        Context context = getContext();
        boolean dark = ThemeColors.dark(context);
        CardFace face = CardFace.of(account);
        WalletArtwork.Palette palette = face == null ? WalletArtwork.palette(account.name, account.icon, index,
                account.color, account.colorEnd, account.darkText, dark) : WalletArtwork.printed(face);
        boolean pale = palette.darkText;
        if (pale && palette.stacked != null && Color.luminance(palette.surface[1]) > .65f) {
            palette = new WalletArtwork.Palette(palette.stacked, palette.stacked, palette.overlapped, pale);
        }
        int ink = pale ? 0xff2c3850 : Color.WHITE;
        int soft = pale ? 0xff647287 : 0xf1ffffff;
        int radius = dp(12);
        AccountHighlight highlight = new AccountHighlight(context, account.id, display, palette, radius);
        highlight.artwork.setPrint(face, CardPrint.Mode.OVERVIEW);
        highlight.setOnClickListener(v -> actions.wallet(account.id));
        WalletArtwork.shadow(highlight, radius, dp(8), dp(5), dark ? Color.BLACK : palette.surface[1]);

        LinearLayout content = vertical();
        pad(content, 14, 14, 20, 12);
        highlight.addView(content, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout identity = line();
        int side = dp(24);
        LayoutParams size = new LayoutParams(side, side);
        size.rightMargin = dp(6);
        identity.addView(WalletArtwork.cardBadge(context, account.icon, account.name, side), size);
        TextView name = text(account.cardTerms.displayTitle(account.name), 16, ink, true);
        fitAmount(name, 11, 16);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(name, new LayoutParams(0, -2, 1));
        content.addView(identity, new LayoutParams(-1, dp(28)));

        FrameLayout readout = highlight.readout;
        LayoutParams readoutBounds = new LayoutParams(-1, dp(30));
        readoutBounds.topMargin = dp(13);
        content.addView(readout, readoutBounds);
        String status = shortage == null ? "余额已贴膜保护" : shortage.date.format(DAY) + "不足";
        TextView detail = text("", 13, soft, false);
        detail.setGravity(Gravity.CENTER_VERTICAL);
        fitAmount(detail, 9, 13);
        content.addView(detail, new LayoutParams(-1, dp(18)));
        TextView hint = text("←  撕膜查看", 12, pale ? 0xff2d4f93 : 0xf2ffffff, false);
        pad(hint, 10, 0, 10, 0);
        hint.setGravity(Gravity.CENTER);
        GradientDrawable chip = shape(pale ? 0x355b81ce : 0x31ffffff, 9);
        chip.setStroke(dp(.5f), pale ? 0x676c94e2 : 0x3fffffff);
        hint.setBackground(chip);
        hint.setContentDescription("撕膜查看" + account.name + (account.isCredit() ? "欠款" : "余额"));
        hint.setOnClickListener(v -> highlight.commitPeel(true));
        readout.addView(hint, new FrameLayout.LayoutParams(-2, dp(26)));

        LinearLayout figures = line();
        readout.addView(figures, new FrameLayout.LayoutParams(-1, -1));
        TextView value = text("", 26, ink, true);
        value.setGravity(Gravity.CENTER_VERTICAL);
        value.setTypeface(ReferenceAssets.numbers(context, 900));
        fitAmount(value, 13, 26);
        value.setMaxWidth(dp(99));
        figures.addView(value, new LayoutParams(-2, -1));
        FrameLayout eyeTarget = new FrameLayout(context);
        WalletArtwork.Icon eye = new WalletArtwork.Icon(context, "eye", soft, .9f, false);
        eyeTarget.addView(eye, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        figures.addView(eyeTarget, new LayoutParams(dp(27), -1));
        long amount = account.isCredit() ? Math.max(0, -balance) : balance;
        String visibleDetail = highlightDetail(account, amount, shortage, status, current);
        String hiddenDetail = shortage == null ? "" : status;
        highlight.bind(hint, figures, () -> {
            boolean sealed = highlight.sealed();
            boolean global = ThemeColors.hidden(context);
            boolean hidden = global || display.getBoolean(highlight.balanceKey, false);
            value.setText(figures.getVisibility() != VISIBLE ? "" : hidden ? "••••" : largeAmount(amount, account.currency));
            detail.setText(sealed ? status : hidden ? hiddenDetail : visibleDetail);
            eye.setAlternate(hidden);
            eyeTarget.setVisibility(global ? INVISIBLE : VISIBLE);
            eyeTarget.setContentDescription(hidden ? "显示余额" : highlight.filmEnabled ? "贴回膜" : "隐藏余额");
        });
        eyeTarget.setOnClickListener(v -> highlight.toggle());
        return highlight;
    }

    private static final class AccountHighlight extends LedgerPages.PeelSurface {
        final boolean filmEnabled;
        final String filmKey, balanceKey;
        final FrameLayout readout;
        private final SharedPreferences display;
        private final WalletArtwork.Card artwork;
        private final Rect hintClip = new Rect(), amountClip = new Rect();
        private View hint, figures;
        private Runnable update;

        AccountHighlight(Context context, long id, SharedPreferences display, WalletArtwork.Palette palette, int radius) {
            super(context, 1f);
            this.display = display;
            filmKey = "wallet-peeled-" + id;
            balanceKey = "wallet-balance-hidden-" + id;
            filmEnabled = WalletArtwork.Film.enabled(context) && !ThemeColors.hidden(context);
            peeled = display.getBoolean(filmKey, false);
            peelProgress = sealed() ? 0f : 1f;
            setClipChildren(false);
            setClipToPadding(false);
            readout = new FrameLayout(context);
            artwork = new WalletArtwork.Card(context, palette, radius, dp(8));
            film = new WalletArtwork.Film(context, radius, dp(8), palette.surface[1]);
            film.useMiniGrip();
            artwork.setFilm(film);
            addView(artwork, new LayoutParams(-1, -1));
        }

        boolean sealed() { return filmEnabled && !peeled; }

        void bind(View hint, View figures, Runnable update) {
            this.hint = hint;
            this.figures = figures;
            this.update = update;
            addView(film, new LayoutParams(-1, -1));
            drawFilmFrame();
            update.run();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && sealed()) {
                float y = event.getY();
                boolean grip = event.getX() >= film.faceWidth() - dp(24) && Math.abs(y - getHeight() / 2f) <= dp(24);
                // The account name remains a normal link to its wallet details.
                if (grip || y >= readout.getTop() - dp(9)) return beginPeel(event, grip);
            }
            if (peelPointer != -1) return handlePeel(event, action);
            return super.dispatchTouchEvent(event);
        }

        @Override void onPeelTap() { hint.performClick(); }

        @Override void commitPeel(boolean remove) {
            if (remove && sealed() && !ThemeColors.hidden(getContext())) {
                peeled = true;
                display.edit().putBoolean(filmKey, true).remove(balanceKey).apply();
                updateGripExclusion(false, dp(8));
                update.run();
            }
            settleFilm(peeled ? 1f : 0f, false);
        }

        void toggle() {
            if (ThemeColors.hidden(getContext()) || sealed()) return;
            boolean hidden = display.getBoolean(balanceKey, false);
            if (filmEnabled && !hidden) {
                peeled = false;
                display.edit().remove(filmKey).apply();
                updateGripExclusion(true, dp(8));
                settleFilm(0f, true);
            } else {
                display.edit().putBoolean(balanceKey, !hidden).apply();
            }
            update.run();
        }

        @Override void drawFilmFrame() {
            boolean covered = sealed();
            boolean lifting = covered && peelProgress > .004f;
            artwork.setReleasePhase(WalletArtwork.Film.highlightPhase(filmDeparture));
            film.setVisibility(covered || filmDeparture >= 0f ? VISIBLE : INVISIBLE);
            film.update(peelProgress, pullHeight, covered, filmDeparture);
            artwork.refreshFilm();
            hint.setVisibility(covered ? VISIBLE : INVISIBLE);
            figures.setImportantForAccessibility(covered ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            int visible = !covered || lifting ? VISIBLE : INVISIBLE;
            if (figures.getVisibility() != visible) {
                figures.setVisibility(visible);
                update.run();
            }
            if (lifting) {
                float y = readout.getTop() + readout.getHeight() * .5f;
                int split = Math.round(film.exposedFrom(y)) - readout.getLeft();
                amountClip.set(Math.max(0, Math.min(figures.getWidth(), split)), 0, figures.getWidth(), figures.getHeight());
                hintClip.set(0, 0, Math.max(0, Math.min(hint.getWidth(), split)), hint.getHeight());
            }
            figures.setClipBounds(lifting ? amountClip : null);
            hint.setClipBounds(lifting ? hintClip : null);
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            updateGripExclusion(sealed(), dp(8));
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            peelProgress = sealed() ? 0f : 1f;
            drawFilmFrame();
        }
    }

    private String highlightDetail(Ledger.Account account, long balance, LedgerPages.PendingBalance shortage,
            String status, List<Ledger.Entry> current) {
        if (!baseCurrency.equals(account.currency)) {
            Long equivalent = LedgerPages.convertible(rates, balance, account.currency, baseCurrency);
            if (equivalent == null) return shortage == null ? "" : status;
            String amount = ExchangeRates.format(equivalent, baseCurrency);
            return shortage == null ? amount : status + " · " + amount;
        }
        if (shortage != null) return status;
        long expense = 0;
        for (Ledger.Entry entry : current) {
            if (entry.account == account.id && entry.accountCents < 0 && !Ledger.marksRepayment(entry)) {
                expense -= entry.accountCents;
            }
        }
        return "本月支出 " + ExchangeRates.format(expense, account.currency);
    }

    private void addSection(String title, String action, Runnable click) {
        LinearLayout head = line();
        head.addView(text(title, 13, MUTED, false), new LayoutParams(0, -2, 1));
        if (action != null) {
            TextView button = text(action, 13, MUTED, false);
            button.setOnClickListener(v -> click.run());
            head.addView(button);
        }
        addInset(head, 22, 16, 31);
    }

    private void addInset(View child, int horizontal, int top, int height) {
        LayoutParams params = new LayoutParams(-1, height < 0 ? height : dp(height));
        params.setMargins(dp(horizontal), dp(top), dp(horizontal), 0);
        addView(child, params);
    }

    private TextView text(CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(getContext());
        view.setText(ThemeColors.mask(getContext(), value.toString()));
        view.setTextSize(size);
        view.setTextColor(ThemeColors.text(getContext(), color));
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(getContext(), bold ? 600 : 400));
        return view;
    }

    private LinearLayout line() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout vertical() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        return column;
    }

    private LinearLayout card() {
        LinearLayout card = vertical();
        card.setBackground(shape(Color.WHITE, 22));
        pad(card, 17, 12, 17, 12);
        return card;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(ThemeColors.surface(getContext(), color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private CharSequence largeAmount(long amount, String currency) {
        if (ThemeColors.hidden(getContext())) return "••••";
        String value = ExchangeRates.format(amount, currency);
        SpannableString styled = new SpannableString(value);
        int prefix = ExchangeRates.symbol(currency).length() + (amount < 0 ? 1 : 0);
        styled.setSpan(new RelativeSizeSpan(.57f), 0, prefix, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        styled.setSpan(new RelativeSizeSpan(.57f), value.lastIndexOf('.'), value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    private String money(BigDecimal cents) {
        return ThemeColors.mask(getContext(), ExchangeRates.format(rates.displayCents(cents, baseCurrency), baseCurrency));
    }

    private void fitAmount(TextView text, int minimum, int preferred) {
        text.setMaxLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setAutoSizeTextTypeUniformWithConfiguration(minimum, preferred, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void pad(View v, int left, int top, int right, int bottom) {
        v.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private final class EyeMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();

        EyeMark() { super(OverviewPanel.this.getContext()); }

        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() * .5f;
            float cy = getHeight() * .5f;
            float rx = cx * .84f;
            float ry = cy * .53f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.3f));
            paint.setColor(MUTED);
            outline.rewind();
            outline.moveTo(cx - rx, cy);
            outline.quadTo(cx, cy - ry * 2, cx + rx, cy);
            outline.quadTo(cx, cy + ry * 2, cx - rx, cy);
            canvas.drawPath(outline, paint);
            canvas.drawCircle(cx, cy, rx * .25f, paint);
        }
    }

    private final class BudgetTicket extends LinearLayout {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final float spentFraction;
        private final boolean dark;

        BudgetTicket(BigDecimal spent, long budget, BigDecimal pending) {
            super(OverviewPanel.this.getContext());
            dark = ThemeColors.dark(getContext());
            boolean hasBudget = budget > 0;
            spentFraction = hasBudget ? (float) (spent.doubleValue() / budget) : .5f;
            BigDecimal available = hasBudget ? BigDecimal.valueOf(budget).subtract(spent) : pending;
            setWillNotDraw(false);
            setGravity(Gravity.CENTER_VERTICAL);
            pad(this, 22, 0, 20, 0);
            LinearLayout used = vertical();
            String spentLabel = hasBudget ? "已花 " + Math.round(spentFraction * 100d) + "%" : "已花";
            used.addView(text(spentLabel, 13, dark ? 0xffa9aacc : 0xff525784, false));
            used.addView(text(money(spent), 19, dark ? 0xffdedefa : 0xff2a3065, true));
            addView(used, new LayoutParams(0, -2, 1));
            LinearLayout rest = vertical();
            rest.setGravity(Gravity.END);
            String restLabel = hasBudget ? (available.signum() < 0 ? "预算超出" : "预算还剩") : "待扣账单";
            rest.addView(text(restLabel, 13, MUTED, false));
            rest.addView(text(money(available.abs()), 19, INK, true));
            addView(rest);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float split = width * Math.min(.86f, Math.max(.36f, spentFraction));
            clip.rewind();
            clip.setFillType(Path.FillType.EVEN_ODD);
            clip.addRoundRect(new RectF(0, 0, width, height), dp(16), dp(16), Path.Direction.CW);
            clip.addCircle(0, height * .5f, dp(9), Path.Direction.CW);
            clip.addCircle(width, height * .5f, dp(9), Path.Direction.CW);
            canvas.save();
            canvas.clipRect(0, 0, width, height);
            canvas.clipPath(clip);
            canvas.drawColor(dark ? 0xff232327 : 0xfff0f0f0);
            canvas.save();
            canvas.clipRect(split, 0, width, height);
            fill.setColor(dark ? 0xff424245 : 0xffc8c8c8);
            fill.setStrokeWidth(dp(1.25f));
            for (float x = split - height; x < width + height; x += dp(6.5f)) {
                canvas.drawLine(x, height, x + height, 0, fill);
            }
            canvas.restore();
            fill.setShader(new android.graphics.LinearGradient(0, 0, split, height,
                    dark ? 0xff3d4079 : 0xffe6e7fd, dark ? 0xff2c2f60 : 0xffdadcf6,
                    android.graphics.Shader.TileMode.CLAMP));
            Path used = new Path();
            used.moveTo(0, 0);
            used.lineTo(split, 0);
            for (float y = dp(3); y <= height; y += dp(3)) {
                used.lineTo(split + (Math.round(y / dp(3)) % 2 == 0 ? 0 : -dp(3)), y);
            }
            used.lineTo(0, height);
            used.close();
            canvas.drawPath(used, fill);
            fill.setShader(null);
            canvas.restore();
        }
    }
}
