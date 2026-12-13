package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** The wallet debt receipts, debt list, and local debt editing surfaces. */
final class DebtPages {
    static final String CREDIT = "CREDIT";
    static final String INSTALLMENT = "INSTALLMENT";
    static final String LOAN = "LOAN";
    static final String PERSONAL = "PERSONAL";
    static final String OTHER = "OTHER";

    static final class Debt {
        final long id, amount, paid, monthly;
        final String name, kind, currency, icon, note;
        final int dueDay;
        final LocalDate dueDate, recorded;

        Debt(long id, String name, String kind, String currency, String icon, String note,
                long amount, long paid, long monthly, int dueDay, LocalDate dueDate, LocalDate recorded) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.currency = currency;
            this.icon = icon;
            this.note = note;
            this.amount = amount;
            this.paid = paid;
            this.monthly = monthly;
            this.dueDay = dueDay;
            this.dueDate = dueDate;
            this.recorded = recorded;
        }

        long remaining() {
            return Math.max(0, amount - paid);
        }
    }

    interface Actions {
        void openList();
        void openDebt(Debt debt);
        void save(Debt debt);
        void remove(Debt debt);
        void pay(Debt debt, long cents, long accountId, LocalDate date, String note);
        void enterRepayment(Debt debt);
        void openPayment(Ledger.Entry entry);
        void adjust(Debt debt, long remaining);
    }

    private static final int PAPER = 0xfff0f0f2;
    private static final int WHITE = 0xfffdfdfd;
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff68696f;
    private static final int GRAY = 0xffefeff1;
    private static final int GREEN = 0xff167737;
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface BLACK = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);
    private static final String[] TYPES = {CREDIT, INSTALLMENT, LOAN, PERSONAL, OTHER};
    private static final String[] TYPE_NAMES = {"信用卡", "花呗白条", "贷款", "借的钱", "其他"};
    private static final String[] FIAT = {"CNY", "USD", "EUR", "GBP", "HKD", "TWD", "JPY", "KRW", "CAD", "TRY"};
    private static final String[] CURRENCY_LABELS = {"¥ 人民币", "$ 美元", "€ 欧元", "£ 英镑", "HK$ 港币",
            "NT$ 新台币", "JP¥ 日元", "₩ 韩元", "CA$ 加拿大元", "₺ 土耳其里拉"};
    private static final String[] SYMBOLS = {"¥", "$", "€", "£", "HK$", "NT$", "JP¥", "₩", "CA$", "₺"};
    private static final String[] ASSETS = {"USDT", "USDC", "BTC", "ETH", "SOL", "BNB"};
    private static final String[] BADGES = {"", "payment", "jd", "huabei", "alipay", "bank", "person", "bag", "money"};
    private static final String[] BADGE_NAMES = {"自动", "信用卡", "京东", "花呗", "支付宝", "银行", "个人", "购物", "金额"};

    private final Activity host;
    private final List<Debt> debts;
    private final List<Ledger.Account> accounts;
    private final Actions actions;
    private String base = "CNY";
    private int creditCount;
    private long creditCents;
    private BiFunction<String, Long, Long> convert = (code, cents) -> code.equals("CNY") ? cents : null;

    DebtPages(Activity host, List<Debt> debts, List<Ledger.Account> accounts, Actions actions) {
        this.host = host;
        this.debts = debts;
        this.accounts = accounts;
        this.actions = actions;
    }

    DebtPages setSummary(String baseCurrency, int creditCount, long creditCents, BiFunction<String, Long, Long> convert) {
        this.base = baseCurrency;
        this.creditCount = creditCount;
        this.creditCents = creditCents;
        this.convert = convert;
        return this;
    }

    static int[] detailPalette(Debt debt) {
        if (debt == null) return new int[]{0xfff1e3d9, 0xfff2edef, PAPER};
        switch (debt.kind) {
            case LOAN: return new int[]{0xff2c676b, 0xff57bbbf, 0xff96e4e5};
            case CREDIT: return new int[]{0xff32487e, 0xff5b8cd6, 0xffa6c4f6};
            case INSTALLMENT: return new int[]{0xff713d69, 0xffbc72a2, 0xffedbad6};
            case PERSONAL: return new int[]{0xff864c2c, 0xffcb874f, 0xfff1c699};
            default: return new int[]{0xff4e4b62, 0xff8e86a7, 0xffcfcae4};
        }
    }

    void preview(LinearLayout parent) {
        if (debts.isEmpty()) {
            emptyPreview(parent);
            return;
        }
        LinearLayout section = vertical();
        padding(section, 16, 20, 16, 5);
        add(parent, section, 0);
        List<Debt> active = active();
        String overview = active.isEmpty() ? "查看" : active.size() + " 笔 · 还欠 " + money(totalRemaining(active), base, false);
        boolean approximate = missingRates(active);
        TextView title = text("欠款", 22, INK, ReferenceAssets.text(host, 700));
        LinearLayout header = heading(section, title, overview + (approximate ? " +" : "") + " ›", 0);
        header.setOnClickListener(view -> actions.openList());
        if (active.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("记一笔欠款", 16, INK, MEDIUM));
            empty.setOnClickListener(view -> edit(null));
            add(section, empty, 13);
            return;
        }
        for (int i = 0; i < Math.min(3, active.size()); i++) ticket(section, active.get(i), i == 0 ? 12 : 11);
    }

    private void emptyPreview(LinearLayout parent) {
        LinearLayout invite = horizontal();
        invite.setBackground(round(ThemeColors.surface(host, WHITE), 24));
        padding(invite, 16, 16, 16, 16);
        shadow(invite, 7, 0xff787c89);
        boolean dark = ThemeColors.dark(host);
        WalletArtwork.Icon receipt = new WalletArtwork.Icon(host, "debt", dark ? 0xffff9259 : 0xffbc3d08, .46f, false);
        receipt.setBackground(round(dark ? 0xff3d2a25 : 0xfff9ebe3, 15));
        invite.addView(receipt, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout textGroup = vertical();
        LinearLayout.LayoutParams textSize = new LinearLayout.LayoutParams(0, -2, 1f);
        textSize.setMargins(dp(12), 0, dp(12), 0);
        invite.addView(textGroup, textSize);
        add(textGroup, text("有没有还完的欠款？", 17, INK, ReferenceAssets.text(host, 700)), 0);
        TextView caption = text("信用卡、花呗、贷款、借朋友的钱……记下来，一笔笔还清", 13.5f, MUTED,
                ReferenceAssets.text(host, 400));
        caption.setLineSpacing(dp(2), 1);
        add(textGroup, caption, 3);
        WalletArtwork.Icon plus = new WalletArtwork.Icon(host, "add", ThemeColors.text(host, MUTED), .84f, false);
        invite.addView(plus, new LinearLayout.LayoutParams(dp(22), dp(22)));
        invite.setMinimumHeight(dp(96));
        invite.setOnClickListener(view -> edit(null));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(16), dp(24), dp(16), 0);
        parent.addView(invite, params);
    }

    void list(LinearLayout parent, Runnable back) {
        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        padding(parent, 16, 10, 16, 26);
        toolbar(parent, "欠款", back, "plus", "记一笔欠款", () -> edit(null), false);
        List<Debt> active = active();
        long unpaid = totalRemaining(active);
        LinearLayout summary = card();
        padding(summary, 18, 16, 18, 16);
        shadow(summary, 9, 0x33000000);
        summary.addView(text("一共还欠", 14, MUTED, null));
        TextView number = text("", 35, INK, BLACK);
        number.setText(richAmount(unpaid + creditCents, base));
        add(summary, number, 4);
        String description = active.size() + " 笔欠款 " + money(unpaid, base, false);
        if (creditCount > 0) description += " · " + creditCount + " 张信用卡 " + money(creditCents, base, true);
        if (missingRates(active)) description += " · 有币种尚无汇率";
        add(summary, text(description, 14, MUTED, null), 4);

        long total = 0;
        long paid = 0;
        for (Debt debt : active) {
            total += valueInBase(debt, debt.amount);
            paid += valueInBase(debt, debt.paid);
        }
        if (total > 0) {
            float progress = Math.min(1f, (float) paid / total);
            add(summary, new Progress(progress, GREEN), 14, 6);
            add(summary, text("这些欠款已还 " + money(paid, base, false) + "，共 " + money(total, base, false)
                    + "（" + Math.round(progress * 100) + "%）", 14, MUTED, null), 6);
        }
        Debt next = null;
        for (Debt debt : active) {
            LocalDate due = nextDue(debt);
            if (due != null && (next == null || due.isBefore(nextDue(next)))) next = debt;
        }
        if (next != null) {
            divider(summary, 12);
            LinearLayout row = horizontal();
            row.addView(new Mark("calendar", MUTED), new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView label = text("下一笔：" + next.name + " · " + dueText(next), 14, INK, MEDIUM);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
            labelParams.setMarginStart(dp(7));
            row.addView(label, labelParams);
            Debt target = next;
            row.setOnClickListener(view -> actions.openDebt(target));
            add(summary, row, 10);
        }
        add(parent, summary, 20);

        heading(parent, "还没还清", active.size() + " 笔", 23);
        if (active.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("目前没有欠款", 15, MUTED, null));
            add(parent, empty, 11);
        } else {
            for (int i = 0; i < active.size(); i++) ticket(parent, active.get(i), i == 0 ? 11 : 11);
        }
        List<Debt> repaid = new ArrayList<>();
        for (Debt debt : debts) if (debt.remaining() == 0) repaid.add(debt);
        if (!repaid.isEmpty()) {
            heading(parent, "已还清", repaid.size() + " 笔", 23);
            for (Debt debt : repaid) ticket(parent, debt, 11);
        }
    }

    void detail(LinearLayout parent, Debt debt, List<BookExtras.DebtPayment> history, Runnable back) {
        padding(parent, 16, 10, 16, 26);
        toolbar(parent, "", back, "edit", "编辑欠款", () -> edit(debt), true);
        Hero hero = new Hero(debt);
        LinearLayout.LayoutParams ticketSize = new LinearLayout.LayoutParams(dp(200), dp(306));
        ticketSize.gravity = Gravity.CENTER_HORIZONTAL;
        ticketSize.topMargin = dp(20);
        parent.addView(hero, ticketSize);

        TextView due = text(debt.remaining() == 0 ? "已还清" : dueText(debt), 16, INK, MEDIUM);
        due.setGravity(Gravity.CENTER);
        padding(due, 14, 5, 14, 5);
        due.setBackground(round(ThemeColors.dark(host) ? 0xff303033 : 0xdffffffF, 18));
        LinearLayout.LayoutParams dueSize = new LinearLayout.LayoutParams(-2, dp(35));
        dueSize.gravity = Gravity.CENTER_HORIZONTAL;
        dueSize.topMargin = dp(16);
        parent.addView(due, dueSize);

        LinearLayout buttons = horizontal();
        actionButton(buttons, "payment", "还一笔", () -> pay(debt), 0);
        actionButton(buttons, "money", "调欠款", () -> adjust(debt), 10);
        actionButton(buttons, "edit", "编辑", () -> edit(debt), 10);
        add(parent, buttons, 22);

        LinearLayout fields = card();
        fieldRow(fields, "类型", kindName(debt.kind));
        fieldRow(fields, "还剩", money(debt.remaining(), debt.currency, true));
        int percentage = debt.amount == 0 ? 0 : (int) Math.round(debt.paid * 100.0 / debt.amount);
        fieldRow(fields, "已还", money(debt.paid, debt.currency, true) + " · " + percentage + "%");
        fieldRow(fields, "欠款总额", money(debt.amount, debt.currency, true));
        if (debt.dueDay > 0) fieldRow(fields, "还款日", "每月 " + debt.dueDay + " 日");
        else if (debt.dueDate != null) fieldRow(fields, "还款日", debt.dueDate.format(FULL_DATE));
        if (debt.monthly > 0) fieldRow(fields, "每期还", money(debt.monthly, debt.currency, true));
        if (debt.recorded != null) fieldRow(fields, "记下", debt.recorded.format(FULL_DATE));
        if (!debt.note.isEmpty()) fieldRow(fields, "备注", debt.note);
        add(parent, fields, 16);
        if (!history.isEmpty()) {
            long total = history.stream().mapToLong(payment -> payment.amount).sum();
            heading(parent, "还款记录", history.size() + " 笔 · "
                    + ThemeColors.mask(host, money(total, debt.currency, true)), 25);
            for (BookExtras.DebtPayment payment : history) {
                String account = payment.entry == null ? null : paymentAccount(payment.entry.account);
                Runnable open = payment.entry == null ? null : () -> actions.openPayment(payment.entry);
                View row = ReceiptRow.debtRepayment(host, debt, payment, account, open);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, ReceiptRow.height(host));
                size.setMargins(-dp(16), 0, -dp(16), 0);
                parent.addView(row, size);
            }
        }
        if (debt.id != 0) {
            TextView remove = text("删除这笔欠款", 15, 0xffe6342b, MEDIUM);
            remove.setGravity(Gravity.CENTER);
            add(parent, remove, 10, 48);
            remove.setOnClickListener(view -> confirmRemove(debt, null));
        }
    }

    private String paymentAccount(long id) {
        for (Ledger.Account account : accounts) if (account.id == id) return account.name;
        return null;
    }

    private void ticket(LinearLayout parent, Debt debt, int top) {
        Ticket ticket = new Ticket(debt, false);
        ticket.setOnClickListener(view -> actions.openDebt(debt));
        add(parent, ticket, top, 85);
    }

    private List<Debt> active() {
        List<Debt> selected = new ArrayList<>();
        for (Debt debt : debts) if (debt.remaining() > 0) selected.add(debt);
        selected.sort(Comparator.comparing(DebtPages::nextDue, Comparator.nullsLast(Comparator.naturalOrder())));
        return selected;
    }

    private boolean missingRates(List<Debt> list) {
        for (Debt debt : list) if (convert.apply(debt.currency, 1L) == null) return true;
        return false;
    }

    private long totalRemaining(List<Debt> list) {
        long cents = 0;
        for (Debt debt : list) cents += valueInBase(debt, debt.remaining());
        return cents;
    }

    private long valueInBase(Debt debt, long value) {
        Long cents = convert.apply(debt.currency, value);
        return cents == null ? 0 : cents;
    }

    private static LocalDate nextDue(Debt debt) {
        LocalDate today = LocalDate.now();
        if (debt.dueDate != null) return debt.dueDate;
        if (debt.dueDay <= 0) return null;
        YearMonth month = YearMonth.from(today);
        LocalDate first = month.atDay(Math.min(month.lengthOfMonth(), debt.dueDay));
        if (!first.isBefore(today)) return first;
        month = month.plusMonths(1);
        return month.atDay(Math.min(month.lengthOfMonth(), debt.dueDay));
    }

    private static String dueText(Debt debt) {
        if (debt.remaining() == 0) return "已还清";
        LocalDate due = nextDue(debt);
        if (due == null) return "未设置还款日";
        long days = ChronoUnit.DAYS.between(LocalDate.now(), due);
        String when = days == 0 ? "今天" : days > 0 ? days + " 天后" : "逾期 " + -days + " 天";
        if (debt.monthly > 0) return due.format(SHORT_DATE) + "还 " + money(Math.min(debt.monthly, debt.remaining()),
                debt.currency, false) + " · " + when;
        return "约定 " + due.format(SHORT_DATE) + "还清 · " + when;
    }

    private static String kindName(String kind) {
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(kind)) return TYPE_NAMES[i];
        return TYPE_NAMES[4];
    }

    static int accent(Debt debt) {
        String mark = badgeMark(debt);
        if ("jd".equals(mark)) return 0xffe72345;
        if ("huabei".equals(mark) || "alipay".equals(mark)) return 0xff1677ff;
        switch (debt.kind) {
            case CREDIT: return 0xff496dd9;
            case INSTALLMENT: return 0xffe34779;
            case LOAN: return 0xff15939b;
            case PERSONAL: return 0xffe36d1a;
            default: return 0xff756da2;
        }
    }

    static String badgeMark(Debt debt) {
        if (!debt.icon.isEmpty()) return debt.icon;
        if (debt.name.contains("花呗")) return "huabei";
        if (debt.name.contains("京东") || debt.name.contains("白条")) return "jd";
        switch (debt.kind) {
            case CREDIT: return "payment";
            case INSTALLMENT: return "bag";
            case LOAN: return "bank";
            case PERSONAL: return "person";
            default: return "money";
        }
    }

    static Bitmap badgeLogo(Context context, String mark) {
        return "jd".equals(mark) || "huabei".equals(mark) || "alipay".equals(mark)
                ? ReferenceAssets.brand(context, mark) : null;
    }

    private static String symbol(String currency) {
        for (int i = 0; i < FIAT.length; i++) if (FIAT[i].equals(currency)) return SYMBOLS[i];
        return currency + " ";
    }

    private static String money(long cents, String code, boolean forceDecimals) {
        String precision = forceDecimals || cents % 100 != 0 ? "%,.2f" : "%,.0f";
        return symbol(code) + String.format(Locale.US, precision, BigDecimal.valueOf(cents, 2));
    }

    private CharSequence richAmount(long cents, String code) {
        String label = ThemeColors.mask(host, money(cents, code, true));
        if (label.equals("••••")) return label;
        int sign = symbol(code).length();
        SpannableString rich = new SpannableString(label);
        rich.setSpan(new RelativeSizeSpan(.54f), 0, sign, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int point = label.lastIndexOf('.');
        if (point >= 0) rich.setSpan(new RelativeSizeSpan(.57f), point, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return rich;
    }

    void edit(Debt existing) {
        new Editor(existing).open();
    }

    private final class Editor {
        private final Debt existing;
        private final Dialog dialog;
        private String title, kind, currency, icon, note;
        private long principal, remaining, monthly;
        private int dueDay, mode;
        private LocalDate date, recorded;
        private Ticket preview;
        private LinearLayout scheduleFields;
        private TextView outstandingValue;

        Editor(Debt debt) {
            existing = debt;
            dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
            title = debt == null ? "" : debt.name;
            kind = debt == null ? INSTALLMENT : debt.kind;
            currency = debt == null ? "CNY" : debt.currency;
            icon = debt == null ? "" : debt.icon;
            note = debt == null ? "" : debt.note;
            principal = debt == null ? 0 : debt.amount;
            remaining = debt == null ? 0 : debt.remaining();
            monthly = debt == null ? 0 : debt.monthly;
            dueDay = debt == null ? 0 : debt.dueDay;
            date = debt == null ? null : debt.dueDate;
            recorded = debt == null || debt.recorded == null ? LocalDate.now() : debt.recorded;
            mode = date != null ? 1 : dueDay > 0 || existing == null ? 0 : 2;
        }

        void open() {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            ScrollView scroll = new ScrollView(host);
            scroll.setBackgroundColor(ThemeColors.surface(host, PAPER));
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setClipToPadding(false);
            scroll.setFillViewport(true);
            LinearLayout body = vertical();
            body.setFocusableInTouchMode(true);
            body.requestFocus();
            padding(body, 16, 10, 16, 30);
            scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
            toolbar(body, existing == null ? "记一笔欠款" : "编辑欠款", dialog::dismiss, "", "", null, false);
            preview = new Ticket(draft(), true);
            add(body, preview, 20, 85);

            LinearLayout form = card();
            padding(form, 16, 18, 16, 18);
            shadow(form, 8, 0x26000000);
            form.addView(caption("类型"));
            choice(form, TYPE_NAMES, kindIndex(), index -> {
                kind = TYPES[index];
                refresh();
            }, 10);
            EditText name = input("名称，比如「花呗」「京东白条」", title);
            add(form, name, 14, 56);
            observe(name, value -> { title = value; refresh(); });

            outstandingValue = valueField(form, "现在还欠", "", () -> number("现在还欠", currency, remaining, cents -> {
                remaining = cents;
                if (principal < remaining) principal = remaining;
                refresh();
            }), 10);
            add(form, caption("币种"), 16);
            Wrap[] currencyChips = new Wrap[2];
            currencyChips[0] = choice(form, CURRENCY_LABELS, currencyIndex(), index -> {
                currency = FIAT[index];
                clearChoices(currencyChips[1]);
                refresh();
                renderSchedule();
            }, 10);
            TextView assetCaption = text("虚拟币", 13, MUTED, MEDIUM);
            add(form, assetCaption, 15);
            currencyChips[1] = choice(form, ASSETS, java.util.Arrays.asList(ASSETS).indexOf(currency), index -> {
                currency = ASSETS[index];
                clearChoices(currencyChips[0]);
                refresh();
                renderSchedule();
            }, 10);

            add(form, caption("怎么还"), 16);
            choice(form, new String[]{"每月还", "约定日期还清", "不定期"}, mode, index -> {
                mode = index;
                if (mode == 1 && date == null) date = LocalDate.now();
                renderSchedule();
                refresh();
            }, 10);
            scheduleFields = vertical();
            add(form, scheduleFields, 0);
            renderSchedule();
            add(form, caption("图标"), 16);
            Wrap badges = choice(form, BADGE_NAMES, Math.max(0, java.util.Arrays.asList(BADGES).indexOf(icon)), index -> {
                icon = BADGES[index];
                refresh();
            }, 10);
            for (int i = 0; i < BADGES.length; i++) {
                Bitmap logo = badgeLogo(host, BADGES[i]);
                if (logo == null) continue;
                BitmapDrawable image = new BitmapDrawable(host.getResources(), logo);
                image.setBounds(0, 0, dp(20), dp(20));
                TextView chip = (TextView) badges.getChildAt(i);
                chip.setCompoundDrawablesRelative(image, null, null, null);
                chip.setCompoundDrawablePadding(dp(6));
            }
            add(form, caption("备注"), 16);
            EditText memo = input("比如：每月 20 日扣款", note);
            add(form, memo, 10, 52);
            observe(memo, value -> note = value);
            add(body, form, 19);
            TextView save = blackButton("保存欠款");
            add(body, save, 20, 58);
            save.setOnClickListener(view -> commit());
            if (existing != null) {
                TextView delete = text("删除欠款", 15, 0xffe6342b, MEDIUM);
                delete.setGravity(Gravity.CENTER);
                add(body, delete, 12, 48);
                delete.setOnClickListener(view -> confirmRemove(existing, dialog));
            }
            refresh();
            dialog.setContentView(scroll);
            showFull(dialog, scroll);
            body.requestFocus();
        }

        private int kindIndex() {
            for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(kind)) return i;
            return 4;
        }

        private int currencyIndex() {
            for (int i = 0; i < FIAT.length; i++) if (FIAT[i].equals(currency)) return i;
            return -1;
        }

        private void renderSchedule() {
            scheduleFields.removeAllViews();
            if (mode == 0) {
                valueField(scheduleFields, "每月几号", dueDay == 0 ? "选一天" : dueDay + " 日", () -> {
                    WalletInputSheet.repaymentDay(host, dueDay, day -> {
                        dueDay = day;
                        renderSchedule();
                        refresh();
                    });
                }, 10);
                valueField(scheduleFields, "每期还", monthly == 0 ? "可不填" : money(monthly, currency, true), () ->
                        number("每期还", currency, monthly, cents -> {
                            monthly = cents;
                            renderSchedule();
                            refresh();
                        }), 10);
            } else if (mode == 1) {
                valueField(scheduleFields, "约定还清日期", date.format(SHORT_DATE), () -> LedgerDatePicker.show(host, "约定还清日期", date, result -> {
                    date = result;
                    renderSchedule();
                    refresh();
                }), 10);
            }
        }

        private Debt draft() {
            long total = Math.max(principal, remaining);
            return new Debt(existing == null ? 0 : existing.id, title, kind, currency, icon, note,
                    total, total - remaining, mode == 0 ? monthly : 0, mode == 0 ? dueDay : 0,
                    mode == 1 ? date : null, recorded);
        }

        private void refresh() {
            if (preview != null) preview.setDebt(draft());
            if (outstandingValue != null) outstandingValue.setText(ThemeColors.mask(host, money(remaining, currency, true)));
        }

        private void commit() {
            if (title.trim().isEmpty()) {
                toast("请填写欠款名称");
                return;
            }
            if (remaining <= 0 && existing == null) {
                toast("请填写现在还欠的金额");
                return;
            }
            title = title.trim();
            note = note.trim();
            try {
                actions.save(draft());
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                toast(error.getMessage());
            }
        }
    }

    private void confirmRemove(Debt debt, Dialog edit) {
        LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除欠款？", debt.name, "保留", "删除", () -> {
            try {
                actions.remove(debt);
                if (edit != null) edit.dismiss();
            } catch (IllegalArgumentException error) {
                toast(error.getMessage());
            }
        });
    }

    private void adjust(Debt debt) {
        number("调欠款", debt.currency, debt.remaining(), remaining -> actions.adjust(debt, remaining));
    }

    private void pay(Debt debt) {
        if (debt.remaining() == 0) {
            toast("这笔欠款已经还清");
            return;
        }
        if (!accounts.isEmpty()) {
            actions.enterRepayment(debt);
            return;
        }
        long defaultAmount = debt.monthly > 0 ? Math.min(debt.monthly, debt.remaining()) : debt.remaining();
        final long[] cents = {defaultAmount};
        final long[] account = {0};
        final LocalDate[] date = {LocalDate.now()};
        Dialog dialog = new Dialog(host);
        LinearLayout content = sheet("还一笔");
        TextView amount = valueField(content, "还款金额", money(cents[0], debt.currency, true), () ->
                number("还款金额", debt.currency, cents[0], value -> {
                    if (value <= 0 || value > debt.remaining()) throw new IllegalArgumentException("还款金额不能超过剩余欠款");
                    cents[0] = value;
                    TextView view = content.findViewWithTag("当前金额");
                    view.setText(ThemeColors.mask(host, money(value, debt.currency, true)));
                }), 12);
        amount.setTag("当前金额");
        add(content, caption("从哪个账户还"), 16);
        String[] names = new String[accounts.size() + 1];
        names[0] = "仅记录还款";
        for (int i = 0; i < accounts.size(); i++) names[i + 1] = accounts.get(i).name;
        choice(content, names, 0, item -> account[0] = item == 0 ? 0 : accounts.get(item - 1).id, 10);
        valueField(content, "日期", date[0].format(SHORT_DATE), () -> LedgerDatePicker.show(host, "还款日期", date[0], result -> {
            date[0] = result;
            TextView view = content.findViewWithTag("选择日期");
            view.setText(result.format(SHORT_DATE));
        }), 14).setTag("选择日期");
        EditText note = input("备注（可不填）", "");
        add(content, note, 10, 48);
        TextView save = blackButton("确认还款");
        add(content, save, 14, 55);
        save.setOnClickListener(view -> {
            try {
                if (cents[0] <= 0 || cents[0] > debt.remaining()) throw new IllegalArgumentException("还款金额不能超过剩余欠款");
                actions.pay(debt, cents[0], account[0], date[0], note.getText().toString().trim());
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                toast(error.getMessage());
            }
        });
        showSheet(dialog, content);
    }

    private void number(String title, String currency, long current, LongConsumer submit) {
        Dialog dialog = new Dialog(host);
        LinearLayout content = sheet(title);
        TextView display = text("", 49, INK, BLACK);
        display.setGravity(Gravity.CENTER);
        add(content, display, 15, 76);
        NumberDraft draft = new NumberDraft(current);
        Runnable update = () -> {
            String sign = symbol(currency);
            SpannableString amount = new SpannableString(sign + draft.value);
            amount.setSpan(new RelativeSizeSpan(.55f), 0, sign.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            display.setText(amount);
        };
        update.run();

        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "delete"};
        for (int i = 0; i < 4; i++) {
            LinearLayout row = horizontal();
            for (int j = 0; j < 3; j++) {
                String key = keys[i * 3 + j];
                View button;
                if (key.equals("delete")) {
                    Mark mark = new Mark("backspace", themeInk());
                    mark.setContentDescription("删除数字");
                    mark.setOnLongClickListener(view -> {
                        draft.value = "0";
                        draft.fresh = false;
                        update.run();
                        return true;
                    });
                    button = mark;
                } else {
                    TextView digit = text(key, 25, INK, BOLD);
                    digit.setGravity(Gravity.CENTER);
                    button = digit;
                }
                button.setBackground(ripple(ThemeColors.surface(host, GRAY), 18));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(55), 1);
                if (j < 2) size.setMarginEnd(dp(10));
                row.addView(button, size);
                button.setOnClickListener(view -> { draft.enter(key); update.run(); });
            }
            add(content, row, i == 0 ? 19 : 10);
        }
        TextView done = blackButton("完成");
        add(content, done, 14, 54);
        done.setOnClickListener(view -> {
            try {
                String value = draft.value.endsWith(".") ? draft.value + "0" : draft.value;
                submit.accept(Ledger.parseCents(value));
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                toast(error.getMessage());
            }
        });
        showSheet(dialog, content);
    }

    private static final class NumberDraft {
        String value;
        boolean fresh = true;

        NumberDraft(long cents) {
            value = BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
        }

        void enter(String key) {
            if (key.equals("delete")) {
                value = value.length() <= 1 ? "0" : value.substring(0, value.length() - 1);
                fresh = false;
                return;
            }
            if (fresh) {
                value = "0";
                fresh = false;
            }
            int point = value.indexOf('.');
            if (key.equals(".")) {
                if (point < 0) value += ".";
            } else if (point >= 0) {
                if (value.length() - point <= 2) value += key;
            } else if (value.equals("0")) {
                value = key;
            } else if (value.length() < 9) {
                value += key;
            }
        }
    }

    private LinearLayout sheet(String title) {
        LinearLayout content = vertical();
        padding(content, 16, 19, 16, 16);
        content.setBackground(round(ThemeColors.surface(host, WHITE), 28));
        View bar = new View(host);
        bar.setBackground(round(ThemeColors.text(host, MUTED), 2));
        LinearLayout.LayoutParams handle = new LinearLayout.LayoutParams(dp(31), dp(4));
        handle.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(bar, handle);
        TextView label = text(title, 15, MUTED, MEDIUM);
        label.setGravity(Gravity.CENTER);
        add(content, label, 18);
        return content;
    }

    private void showSheet(Dialog dialog, LinearLayout content) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        dialog.setContentView(scroll);
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(-1, -2);
        window.setGravity(Gravity.BOTTOM);
        window.setDimAmount(.34f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private void showFull(Dialog dialog, ScrollView content) {
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(ThemeColors.surface(host, PAPER)));
        window.setLayout(-1, -1);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            content.setOnApplyWindowInsetsListener((target, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                target.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom));
                return insets;
            });
            content.requestApplyInsets();
            content.post(() -> {
                WindowInsetsController controller = content.getWindowInsetsController();
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                if (controller != null) controller.setSystemBarsAppearance(ThemeColors.dark(host) ? 0 : light, light);
            });
        }
    }

    private final class Ticket extends View {
        private final boolean form;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint letters = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private Path left, right;
        private float scale, join, stubWidth;
        private Debt debt;

        Ticket(Debt debt, boolean form) {
            super(host);
            this.form = form;
            setDebt(debt);
        }

        void setDebt(Debt next) {
            debt = next;
            setContentDescription((next.name.isEmpty() ? "欠款预览" : next.name)
                    + "，还欠 " + ThemeColors.mask(host, money(next.remaining(), next.currency, true)));
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            // Widen the paper and text columns without changing the icon or text proportions.
            scale = Math.min(h / 85f, w / 288f);
            if (scale <= 0) return;
            float width = w / scale;
            stubWidth = Math.max(106, Math.min(156, width * 106 / 328));
            join = width - stubWidth;
            left = ticketLeft(join);
            right = ticketRight(stubWidth);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (scale <= 0) return;
            int save = canvas.save();
            canvas.translate(0, (getHeight() - 85 * scale) / 2);
            canvas.scale(scale, scale);
            int color = accent(debt);
            brush.setColor(ThemeColors.surface(host, WHITE));
            brush.setShadowLayer(9, 0, 3.5f, 0x2e000000);
            canvas.drawPath(left, brush);
            brush.clearShadowLayer();

            int tip = canvas.save();
            canvas.translate(join, 0);
            canvas.rotate(1.45f);
            int end = ThemeColors.dark(host) ? blend(0xff25252a, color, .2f) : blend(0xfffbfbfc, color, .105f);
            int start = ThemeColors.dark(host) ? blend(0xff212124, color, .12f) : blend(0xffffffff, color, .055f);
            brush.setShadowLayer(7, 1, 3, 0x24000000);
            brush.setShader(new LinearGradient(-1, 9, stubWidth, 73, start, end, Shader.TileMode.CLAMP));
            canvas.drawPath(right, brush);
            brush.setShader(null);
            brush.clearShadowLayer();
            String value = ThemeColors.mask(host, money(debt.remaining(), debt.currency, true));
            write(canvas, letters, value, stubWidth / 2, 39, 17, themeInk(), BLACK, Paint.Align.CENTER, stubWidth - 10);
            String total = form && debt.amount == 0 ? "还欠" : "共 " + money(debt.amount, debt.currency, false);
            write(canvas, letters, ThemeColors.mask(host, total), stubWidth / 2, 61, 13, ThemeColors.text(host, MUTED),
                    null, Paint.Align.CENTER, stubWidth - 10);
            canvas.restoreToCount(tip);

            drawBadge(canvas, brush, 14, 16, 48, color, badgeMark(debt));
            float textStart = 74, textEnd = join - 17;
            String name = debt.name.isEmpty() ? "欠谁的、什么钱" : debt.name;
            write(canvas, letters, name, textStart, 30, 16, themeInk(), MEDIUM, Paint.Align.LEFT, textEnd - textStart);
            String due = form && debt.amount == 0
                    ? kindName(debt.kind) + " · 每月还，选还款日"
                    : dueText(debt);
            due = ThemeColors.mask(host, due);
            letters.setTypeface(null);
            letters.setTextSize(11.7f);
            int divider = due.indexOf(" · ");
            if (divider > 0 && letters.measureText(due) > textEnd - textStart) due = due.substring(0, divider);
            float dueSize = letters.measureText(due) > textEnd - textStart ? 10f : 11.7f;
            write(canvas, letters, due, textStart, 52, dueSize,
                    ThemeColors.text(host, MUTED), null, Paint.Align.LEFT, textEnd - textStart);
            if (!form || debt.amount > 0) {
                float progress = debt.amount == 0 ? 0 : Math.min(1, (float) debt.paid / debt.amount);
                drawProgress(canvas, brush, textStart, 63.5f, textEnd, 67.5f, progress, color);
            }
            canvas.restoreToCount(save);
        }
    }

    private static Path ticketLeft(float join) {
        Path path = new Path();
        path.moveTo(20, 0);
        path.lineTo(join - 2, 0);
        for (int y = 2; y < 80; y += 3) path.lineTo(y % 2 == 0 ? join - 3 : join, y);
        path.lineTo(join - 4, 80);
        path.lineTo(20, 80);
        path.arcTo(0, 40, 40, 80, 90, 90, false);
        path.lineTo(0, 20);
        path.arcTo(0, 0, 40, 40, 180, 90, false);
        path.close();
        cutNotches(path, join, 0, 80, 6.7f);
        return path;
    }

    private static Path ticketRight(float width) {
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(width - 20, 0);
        path.arcTo(width - 40, 0, width, 40, -90, 90, false);
        path.lineTo(width, 60);
        path.arcTo(width - 40, 40, width, 80, 0, 90, false);
        path.lineTo(0, 80);
        for (int y = 77; y > 0; y -= 3) path.lineTo(y % 2 == 0 ? 1 : 4, y);
        path.close();
        cutNotches(path, -1, 0, 80, 6.8f);
        return path;
    }

    private static void cutNotches(Path path, float join, float top, float bottom, float radius) {
        Path openings = new Path();
        openings.addCircle(join, top, radius, Path.Direction.CW);
        openings.addCircle(join, bottom, radius, Path.Direction.CW);
        path.op(openings, Path.Op.DIFFERENCE);
    }

    private final class Hero extends View {
        private final Debt debt;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint letters = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final DashPathEffect dash = new DashPathEffect(new float[]{6.4f, 4.7f}, 0);
        private final Path outline = new Path();

        Hero(Debt debt) {
            super(host);
            this.debt = debt;
            outline.addRoundRect(new RectF(0, 0, 200, 306), 32, 32, Path.Direction.CW);
            Path openings = new Path();
            openings.addCircle(0, 193, 11, Path.Direction.CW);
            openings.addCircle(200, 193, 11, Path.Direction.CW);
            outline.op(openings, Path.Op.DIFFERENCE);
            setContentDescription(debt.name + "，还欠 " + ThemeColors.mask(host, money(debt.remaining(), debt.currency, true)));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            float scale = Math.min(getWidth() / 200f, getHeight() / 306f);
            canvas.translate((getWidth() - 200 * scale) / 2, (getHeight() - 306 * scale) / 2);
            canvas.scale(scale, scale);
            brush.setColor(ThemeColors.surface(host, 0xfff8fbfb));
            brush.setShadowLayer(20, 0, 7, 0x27001b20);
            canvas.drawPath(outline, brush);
            brush.clearShadowLayer();
            drawBadge(canvas, brush, 60, 26, 80, accent(debt), badgeMark(debt));
            write(canvas, letters, debt.name, 100, 140, 21, themeInk(), MEDIUM, Paint.Align.CENTER, 164);
            String record = debt.recorded == null ? "" : " · " + debt.recorded.format(SHORT_DATE) + "记下";
            write(canvas, letters, kindName(debt.kind) + record, 100, 167, 16, ThemeColors.text(host, MUTED),
                    null, Paint.Align.CENTER, 173);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeWidth(1.4f);
            brush.setColor(0xffc4cacc);
            brush.setPathEffect(dash);
            canvas.drawLine(20, 193, 180, 193, brush);
            brush.setPathEffect(null);
            brush.setStyle(Paint.Style.FILL);
            drawHeroAmount(canvas);
            int percent = debt.amount <= 0 ? 0 : Math.round((float) debt.paid * 100 / debt.amount);
            String footer = "已还 " + percent + "% · 共 " + money(debt.amount, debt.currency, false);
            write(canvas, letters, ThemeColors.mask(host, footer), 100, 277, 16, ThemeColors.text(host, MUTED),
                    MEDIUM, Paint.Align.CENTER, 171);
            canvas.restoreToCount(save);
        }

        private void drawHeroAmount(Canvas canvas) {
            String amount = ThemeColors.mask(host, money(debt.remaining(), debt.currency, true));
            if (amount.equals("••••")) {
                write(canvas, letters, amount, 100, 248, 34, themeInk(), BLACK, Paint.Align.CENTER, 177);
                return;
            }
            String sign = symbol(debt.currency);
            int point = amount.lastIndexOf('.');
            String fraction = amount.substring(point);
            String whole = amount.substring(sign.length(), point);
            letters.setTypeface(BLACK);
            letters.setColor(themeInk());
            letters.setTextAlign(Paint.Align.LEFT);
            letters.setTextSize(21);
            float signWidth = letters.measureText(sign);
            float fractionWidth = letters.measureText(fraction);
            letters.setTextSize(37);
            float wholeWidth = letters.measureText(whole);
            float total = signWidth + wholeWidth + fractionWidth;
            int save = canvas.save();
            float scale = Math.min(1, 177 / total);
            canvas.scale(scale, scale, 100, 235);
            float left = 100 - total / 2;
            letters.setTextSize(21);
            canvas.drawText(sign, left, 248, letters);
            letters.setTextSize(37);
            canvas.drawText(whole, left + signWidth, 248, letters);
            letters.setTextSize(21);
            canvas.drawText(fraction, left + signWidth + wholeWidth, 248, letters);
            canvas.restoreToCount(save);
        }
    }

    private void drawBadge(Canvas canvas, Paint paint, float left, float top, float size, int accent, String mark) {
        paint.setColor(Color.WHITE);
        paint.setShadowLayer(size * .17f, 0, size * .06f, 0x46000000);
        canvas.drawRoundRect(left, top, left + size, top + size, size * .24f, size * .24f, paint);
        paint.clearShadowLayer();
        float inset = size * .069f;
        Bitmap logo = badgeLogo(host, mark);
        if (logo != null) {
            RectF bounds = new RectF(left + inset, top + inset, left + size - inset, top + size - inset);
            Path clip = new Path();
            clip.addRoundRect(bounds, size * .18f, size * .18f, Path.Direction.CW);
            int state = canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(logo, null, bounds, paint);
            canvas.restoreToCount(state);
            return;
        }
        paint.setShader(new LinearGradient(left, top, left + size, top + size,
                blend(accent, Color.WHITE, .12f), accent, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(left + inset, top + inset, left + size - inset, top + size - inset,
                size * .18f, size * .18f, paint);
        paint.setShader(null);
        int scale = canvas.save();
        float span = size * .49f;
        canvas.translate(left + (size - span) / 2, top + (size - span) / 2);
        canvas.scale(span / 24, span / 24);
        drawMark(canvas, paint, mark, Color.WHITE);
        canvas.restoreToCount(scale);
    }

    private static void write(Canvas canvas, TextPaint brush, String value, float x, float baseline, float size,
            int color, Typeface face, Paint.Align align, float limit) {
        brush.setColor(color);
        brush.setTypeface(face);
        brush.setTextAlign(align);
        brush.setTextSize(size);
        CharSequence text = TextUtils.ellipsize(value, brush, limit, TextUtils.TruncateAt.END);
        canvas.drawText(text.toString(), x, baseline, brush);
    }

    private void drawProgress(Canvas canvas, Paint paint, float x, float y, float right, float bottom,
            float ratio, int color) {
        float edge = (bottom - y) / 2;
        paint.setColor(ThemeColors.surface(host, 0xffe5e5e7));
        canvas.drawRoundRect(x, y, right, bottom, edge, edge, paint);
        if (ratio <= 0) return;
        int save = canvas.save();
        canvas.clipRect(x, y, x + (right - x) * ratio, bottom);
        paint.setColor(color);
        canvas.drawRoundRect(x, y, right, bottom, edge, edge, paint);
        canvas.restoreToCount(save);
    }

    private final class Progress extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float ratio;
        private final int color;

        Progress(float ratio, int color) {
            super(host);
            this.ratio = ratio;
            this.color = color;
        }

        @Override protected void onDraw(Canvas canvas) {
            drawProgress(canvas, brush, 0, 0, getWidth(), getHeight(), ratio, color);
        }
    }

    private final class Mark extends View {
        private final String icon;
        private final int color;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);

        Mark(String icon, int color) {
            super(host);
            this.icon = icon;
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            float size = Math.min(dp(24), Math.min(getWidth(), getHeight()));
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24, size / 24);
            drawMark(canvas, brush, icon, color);
            canvas.restoreToCount(save);
        }
    }

    static void drawMark(Canvas canvas, Paint brush, String icon, int color) {
        brush.setColor(color);
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeJoin(Paint.Join.ROUND);
        brush.setStrokeWidth(1.8f);
        switch (icon) {
            case "back":
                poly(canvas, brush, 11, 6.2f, 5.2f, 12, 11, 17.8f);
                canvas.drawLine(5.7f, 12, 19.6f, 12, brush);
                break;
            case "plus":
                canvas.drawLine(5.1f, 12, 18.9f, 12, brush);
                canvas.drawLine(12, 5.1f, 12, 18.9f, brush);
                break;
            case "next":
                poly(canvas, brush, 9, 5.5f, 15.8f, 12, 9, 18.5f);
                break;
            case "calendar":
                canvas.drawRoundRect(3.8f, 5, 20.2f, 21, 2, 2, brush);
                canvas.drawLine(4, 10.3f, 20, 10.3f, brush);
                canvas.drawLine(8, 3, 8, 7.3f, brush);
                canvas.drawLine(16, 3, 16, 7.3f, brush);
                dot(canvas, brush, 12, 15.6f, 1.55f);
                break;
            case "bank":
                poly(canvas, brush, 4.9f, 7, 12, 4, 19.1f, 7);
                canvas.drawLine(3, 10.4f, 21, 10.4f, brush);
                poly(canvas, brush, 4, 10.5f, 4, 20, 20, 20, 20, 10.5f);
                for (int x = 8; x <= 16; x += 4) canvas.drawLine(x, 14, x, 16.8f, brush);
                break;
            case "bag": {
                Path bag = new Path();
                bag.moveTo(5.7f, 8.8f);
                bag.lineTo(18.4f, 8.8f);
                bag.quadTo(20.5f, 8.8f, 19.9f, 11.7f);
                bag.lineTo(18.2f, 19.9f);
                bag.quadTo(18, 21.5f, 15.7f, 21.5f);
                bag.lineTo(8, 21.5f);
                bag.quadTo(6, 21.5f, 5.6f, 19.4f);
                bag.lineTo(4.3f, 11.4f);
                bag.quadTo(4, 8.8f, 5.7f, 8.8f);
                bag.close();
                bag.moveTo(9.2f, 11.6f);
                bag.lineTo(9.2f, 6.5f);
                bag.cubicTo(9.2f, 3, 14.9f, 3, 14.9f, 6.5f);
                bag.lineTo(14.9f, 11.6f);
                canvas.drawPath(bag, brush);
                break;
            }
            case "person": {
                canvas.drawCircle(11.7f, 7, 3.9f, brush);
                Path body = new Path();
                body.moveTo(5.7f, 20);
                body.lineTo(5.7f, 17.9f);
                body.quadTo(5.8f, 13.9f, 10.6f, 14);
                body.moveTo(17.6f, 21);
                body.lineTo(14, 17.3f);
                body.cubicTo(11.7f, 14.7f, 15.7f, 12.7f, 17.6f, 15.1f);
                body.cubicTo(19.6f, 12.7f, 23.3f, 14.7f, 21.1f, 17.3f);
                body.close();
                canvas.drawPath(body, brush);
                break;
            }
            case "alipay":
                brush.setStyle(Paint.Style.FILL);
                brush.setTypeface(BOLD);
                brush.setTextAlign(Paint.Align.CENTER);
                brush.setTextSize(27);
                canvas.drawText("支", 12, 20, brush);
                break;
            case "payment":
                canvas.drawRoundRect(3.3f, 5, 20, 18.3f, 2.8f, 2.8f, brush);
                canvas.drawLine(4, 9.5f, 19.4f, 9.5f, brush);
                canvas.drawLine(6.6f, 14.7f, 9.2f, 14.7f, brush);
                poly(canvas, brush, 15, 18, 22, 18, 19, 15);
                poly(canvas, brush, 22, 18, 19, 21);
                break;
            case "money": {
                canvas.drawCircle(12, 12, 8.9f, brush);
                Path dollar = new Path();
                dollar.moveTo(14.6f, 8.7f);
                dollar.cubicTo(12.7f, 6.6f, 9.2f, 7.7f, 9.3f, 9.8f);
                dollar.cubicTo(9.7f, 12.4f, 14.7f, 10.9f, 14.7f, 14.3f);
                dollar.cubicTo(14.7f, 16.2f, 11.6f, 17.3f, 9.1f, 15.3f);
                canvas.drawPath(dollar, brush);
                canvas.drawLine(12, 6.6f, 12, 17.4f, brush);
                break;
            }
            case "edit": {
                Path box = new Path();
                box.moveTo(20, 15.1f);
                box.lineTo(20, 19.1f);
                box.quadTo(20, 20.6f, 18.1f, 20.6f);
                box.lineTo(5.2f, 20.6f);
                box.quadTo(3.6f, 20.6f, 3.6f, 18.9f);
                box.lineTo(3.6f, 7.7f);
                box.quadTo(3.6f, 5.6f, 5.9f, 5.6f);
                box.lineTo(8.2f, 5.6f);
                canvas.drawPath(box, brush);
                poly(canvas, brush, 9, 15.1f, 9, 12f, 18.1f, 3.4f, 21.2f, 6.4f, 12, 15.1f, 9, 15.1f);
                canvas.drawLine(16.5f, 5.2f, 19.4f, 8.1f, brush);
                break;
            }
            case "backspace":
                poly(canvas, brush, 3, 12, 9, 6, 20, 6, 20, 18, 9, 18, 3, 12);
                canvas.drawLine(11.5f, 10, 15.5f, 14, brush);
                canvas.drawLine(15.5f, 10, 11.5f, 14, brush);
                break;
            default:
                brush.setStyle(Paint.Style.FILL);
                brush.setTypeface(BOLD);
                brush.setTextAlign(Paint.Align.CENTER);
                brush.setTextSize(16);
                String text = new String(Character.toChars(icon.isEmpty() ? '账' : icon.codePointAt(0)));
                canvas.drawText(text, 12, 18, brush);
        }
        brush.setStyle(Paint.Style.FILL);
        brush.setShader(null);
    }

    private static void dot(Canvas canvas, Paint brush, float x, float y, float radius) {
        brush.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, radius, brush);
        brush.setStyle(Paint.Style.STROKE);
    }

    private static void poly(Canvas canvas, Paint brush, float... points) {
        Path line = new Path();
        line.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) line.lineTo(points[i], points[i + 1]);
        canvas.drawPath(line, brush);
    }

    private void toolbar(LinearLayout parent, String title, Runnable back, String right, String description,
            Runnable click, boolean bright) {
        LinearLayout row = horizontal();
        padding(row, 2, 0, 2, 0);
        row.addView(toolbarButton("back", "返回", back, bright), new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView heading = text(title, title.length() > 3 ? 19 : 23, bright ? Color.WHITE : INK, BLACK);
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(0, -2, 1);
        label.setMarginStart(dp(14));
        row.addView(heading, label);
        if (click != null) row.addView(toolbarButton(right, description, click, bright), new LinearLayout.LayoutParams(dp(46), dp(46)));
        add(parent, row, 0);
    }

    private View toolbarButton(String icon, String description, Runnable click, boolean bright) {
        GlassSurface glass = new GlassSurface(host, 24);
        glass.setTint(bright ? 0x4595e0e0 : ThemeColors.dark(host) ? 0xc82c2c31 : 0xecffffff);
        glass.setBackground(round(bright ? 0x18ffffff : 0x44ffffff, 24));
        shadow(glass, 8, 0x37000000);
        Mark mark = new Mark(icon, bright ? Color.WHITE : themeInk());
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glass.addView(mark, new FrameLayout.LayoutParams(-1, -1));
        glass.setContentDescription(description);
        glass.setOnClickListener(view -> click.run());
        return glass;
    }

    private void heading(LinearLayout parent, String title, String value, int margin) {
        heading(parent, text(title, 18, INK, BOLD), value, margin);
    }

    private LinearLayout heading(LinearLayout parent, TextView title, String value, int margin) {
        LinearLayout row = horizontal();
        padding(row, 4, 0, 4, 0);
        row.addView(title);
        TextView detail = text(value, 15, MUTED, null);
        detail.setGravity(Gravity.END);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(0, -2, 1);
        bounds.setMarginStart(dp(10));
        row.addView(detail, bounds);
        add(parent, row, margin);
        return row;
    }

    private void actionButton(LinearLayout parent, String icon, String value, Runnable click, int gap) {
        LinearLayout button = vertical();
        button.setGravity(Gravity.CENTER);
        button.setBackground(ripple(ThemeColors.surface(host, WHITE), 22));
        button.addView(new Mark(icon, themeInk()), new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView title = text(value, 14, INK, MEDIUM);
        title.setGravity(Gravity.CENTER);
        add(button, title, 3);
        LinearLayout.LayoutParams measure = new LinearLayout.LayoutParams(0, dp(64), 1);
        measure.setMarginStart(dp(gap));
        parent.addView(button, measure);
        button.setOnClickListener(view -> click.run());
    }

    private void fieldRow(LinearLayout group, String key, String value) {
        if (group.getChildCount() > 0) divider(group, 0);
        LinearLayout row = horizontal();
        padding(row, 0, 9, 0, 9);
        TextView label = text(key, 15, MUTED, null);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text(value, 15, INK, MEDIUM));
        add(group, row, 0, 42);
    }

    private TextView valueField(LinearLayout form, String title, String value, Runnable click, int top) {
        LinearLayout item = horizontal();
        padding(item, 16, 0, 16, 0);
        item.setBackground(ripple(ThemeColors.surface(host, GRAY), 18));
        item.addView(text(title, 15, MUTED, null), new LinearLayout.LayoutParams(0, -2, 1));
        TextView current = text(value, 17, INK, MEDIUM);
        item.addView(current);
        Mark next = new Mark("next", ThemeColors.text(host, 0xff919298));
        LinearLayout.LayoutParams arrow = new LinearLayout.LayoutParams(dp(16), dp(19));
        arrow.setMarginStart(dp(6));
        item.addView(next, arrow);
        item.setOnClickListener(view -> click.run());
        add(form, item, top, 52);
        return current;
    }

    private Wrap choice(LinearLayout form, String[] labels, int picked, Consumer<Integer> changed, int margin) {
        Wrap chips = new Wrap();
        for (int i = 0; i < labels.length; i++) {
            int choice = i;
            TextView chip = text(labels[i], 15, INK, MEDIUM);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            padding(chip, 14, 0, 14, 0);
            selectChip(chip, i == picked);
            chips.addView(chip);
            chip.setOnClickListener(view -> {
                for (int item = 0; item < chips.getChildCount(); item++) selectChip((TextView) chips.getChildAt(item), item == choice);
                changed.accept(choice);
            });
        }
        add(form, chips, margin);
        return chips;
    }

    private void clearChoices(Wrap group) {
        if (group == null) return;
        for (int index = 0; index < group.getChildCount(); index++) selectChip((TextView) group.getChildAt(index), false);
    }

    private void selectChip(TextView chip, boolean selected) {
        chip.setSelected(selected);
        chip.setBackground(ripple(selected ? themeInk() : ThemeColors.surface(host, GRAY), 20));
        chip.setTextColor(selected ? ThemeColors.surface(host, WHITE) : themeInk());
    }

    private final class Wrap extends ViewGroup {
        Wrap() { super(host); }

        @Override protected LayoutParams generateDefaultLayoutParams() {
            return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int x = 0, y = 0, height = dp(40), gap = dp(8);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                if (x > 0 && x + child.getMeasuredWidth() > width) {
                    x = 0;
                    y += height + gap;
                }
                x += child.getMeasuredWidth() + gap;
            }
            setMeasuredDimension(width, getChildCount() == 0 ? 0 : y + height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            int x = 0, y = 0, height = dp(40), gap = dp(8);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int childWidth = child.getMeasuredWidth();
                if (x > 0 && x + childWidth > width) {
                    x = 0;
                    y += height + gap;
                }
                child.layout(x, y, x + childWidth, y + height);
                x += childWidth + gap;
            }
        }
    }

    private TextView blackButton(String title) {
        TextView button = text(title, 17, INK, BOLD);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(ThemeColors.surface(host, WHITE));
        button.setBackground(ripple(themeInk(), 28));
        return button;
    }

    private TextView caption(String value) { return text(value, 14, MUTED, BOLD); }

    private EditText input(String hint, String content) {
        EditText input = new EditText(host);
        input.setText(hint.equals(content) ? "" : content);
        input.setHint(hint);
        input.setTextColor(themeInk());
        input.setHintTextColor(ThemeColors.text(host, 0xff919298));
        input.setTextSize(15);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setIncludeFontPadding(false);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        input.setBackground(round(ThemeColors.surface(host, GRAY), 17));
        padding(input, 16, 0, 16, 0);
        return input;
    }

    private static void observe(EditText field, Consumer<String> action) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { action.accept(value.toString()); }
            @Override public void afterTextChanged(Editable value) {}
        });
    }

    private TextView text(String value, float size, int color, Typeface face) {
        TextView view = new TextView(host);
        view.setText(ThemeColors.mask(host, value));
        view.setTextSize(size);
        view.setTextColor(ThemeColors.text(host, color));
        view.setIncludeFontPadding(false);
        if (face != null) view.setTypeface(face);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = vertical();
        card.setBackground(round(ThemeColors.surface(host, WHITE), 24));
        padding(card, 16, 12, 16, 12);
        return card;
    }

    private LinearLayout vertical() {
        LinearLayout view = new LinearLayout(host);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setClipChildren(false);
        view.setClipToPadding(false);
        return view;
    }

    private LinearLayout horizontal() {
        LinearLayout view = new LinearLayout(host);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setClipChildren(false);
        view.setClipToPadding(false);
        return view;
    }

    private void divider(LinearLayout view, int margin) {
        View line = new View(host);
        line.setBackgroundColor(ThemeColors.surface(host, 0xffe4e4e7));
        add(view, line, margin, 1);
    }

    private void add(LinearLayout group, View child, int top) { add(group, child, top, -2); }

    private void add(LinearLayout group, View child, int top, int height) {
        LinearLayout.LayoutParams measure = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        measure.topMargin = dp(top);
        group.addView(child, measure);
    }

    private int themeInk() { return ThemeColors.text(host, INK); }

    private static int blend(int from, int to, float ratio) {
        return Color.rgb(Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * ratio),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * ratio),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * ratio));
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable ripple(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x21000000), round(color, radius), round(Color.WHITE, radius));
    }

    private void shadow(View view, int elevation, int color) {
        view.setElevation(dp(elevation));
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(color);
            view.setOutlineSpotShadowColor(color);
        }
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(float size) { return Math.round(size * host.getResources().getDisplayMetrics().density); }

    private void toast(String value) {
        Toast.makeText(host, value == null ? "暂时无法保存欠款" : value, Toast.LENGTH_SHORT).show();
    }
}
