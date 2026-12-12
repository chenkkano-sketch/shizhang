package io.tallygarden.ledger;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AuxPages {
    private static final int WHITE = 0xfffdfdfd;
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff66676d;
    private static final int PLACEHOLDER = 0xff92939a;
    private static final String GREETING = "你好，我能帮你翻翻账本。点下面的问题试试，也可以直接问，比如「上个月咖啡花了多少」「这周外卖」。";
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final Pattern EXPLICIT_DATE = Pattern.compile("(?:(\\d{4})[年/-])?(?:(\\d{1,2})[月/-])?(\\d{1,2})[日号]");
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final String[] SUBJECTS = {"咖啡", "早饭", "早餐", "午餐", "晚餐", "外卖", "地铁", "打车", "房租", "订阅", "工资", "购物", "餐饮", "交通", "娱乐", "日用", "医保"};

    private final Context context;
    private final List<Ledger.Entry> entries;
    private final List<Ledger.Account> accounts;
    private final List<Ledger.Rule> rules;
    private final long budgetCents;
    private final ExchangeRates rates;
    private final String baseCurrency;
    private final JSONObject retainedTransactions;
    private final Map<Long, ReceiptPresentation> presentations = new HashMap<>();

    AuxPages(Context context, List<Ledger.Entry> entries, List<Ledger.Account> accounts,
            List<Ledger.Rule> rules, long budgetCents, JSONObject retainedTransactions) {
        this.context = context;
        this.entries = entries;
        this.accounts = accounts;
        this.rules = rules;
        this.budgetCents = budgetCents;
        this.retainedTransactions = retainedTransactions;
        rates = new ExchangeRates(context);
        String preferred = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        baseCurrency = rates.hasRate(preferred) ? preferred : "CNY";
    }

    void assistant(LinearLayout parent, Runnable back) {
        AiGateway.Config aiConfig = AiGateway.config(context);
        boolean cloud = aiConfig.keyPresent && ThemeColors.settings(context).getBoolean(ReplicaSettings.AI_ONLINE, false)
                && ThemeColors.settings(context).getBoolean(ReplicaSettings.NETWORK_ENABLED, false);
        parent.setFocusableInTouchMode(true);
        parent.setClipChildren(false);
        LinearLayout screen = column();
        screen.setClipChildren(false);
        screen.setClipToPadding(false);
        parent.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout header = row();
        header.setGravity(Gravity.TOP);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        padding(header, 16, 10, 16, 8);
        GlassSurface goBack = new GlassSurface(context, 24);
        goBack.setTint(0xdbffffff);
        goBack.setSoftShadow(10, 0x4d514656);
        goBack.setContentDescription("返回");
        Icon arrow = new Icon("back", INK);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        goBack.addView(arrow, new FrameLayout.LayoutParams(-1, -1));
        header.addView(goBack, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout title = column();
        TextView heading = text("助手", 20, INK, true);
        heading.setTypeface(ReferenceAssets.text(context, 700));
        title.addView(heading);
        title.setTranslationY(-dp(2));
        TextView online = text(cloud ? AiGateway.providerLabel(aiConfig.provider) + " · 联网问答"
                : "本机问答 · 不联网", 13, MUTED, false);
        online.setLetterSpacing(.026f);
        LinearLayout.LayoutParams detail = new LinearLayout.LayoutParams(-2, -2);
        detail.topMargin = dp(1);
        title.addView(online, detail);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.setMarginStart(dp(14));
        header.addView(title, titleParams);
        screen.addView(header);

        ScrollView messages = new ScrollView(context);
        messages.setVerticalScrollBarEnabled(false);
        messages.setClipChildren(false);
        messages.setClipToPadding(false);
        screen.addView(messages, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout thread = column();
        thread.setClipChildren(false);
        thread.setClipToPadding(false);
        padding(thread, 16, 7, 16, 10);
        messages.addView(thread, new ScrollView.LayoutParams(-1, -2));
        addMessage(thread, GREETING, false, false);
        Runnable scrollToReply = () -> messages.smoothScrollTo(0, thread.getHeight());
        messages.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int oldHeight = oldBottom - oldTop;
            if (bottom - top < oldHeight && messages.getScrollY() + oldHeight >= thread.getHeight() - dp(8)) {
                messages.post(scrollToReply);
            }
        });

        HorizontalScrollView hints = new HorizontalScrollView(context);
        hints.setHorizontalScrollBarEnabled(false);
        hints.setClipToPadding(false);
        LinearLayout questions = row();
        padding(questions, 16, 0, 16, 0);
        hints.addView(questions, new HorizontalScrollView.LayoutParams(-2, dp(44)));
        screen.addView(hints, new LinearLayout.LayoutParams(-1, dp(44)));

        LinearLayout composer = row();
        padding(composer, 16, 10, 16, 12);
        EditText field = input("问问你的账本...", 16, EditorInfo.IME_ACTION_SEND);
        field.setLetterSpacing(.033f);
        padding(field, 18, 0, 16, 0);
        field.setBackground(round(WHITE, 28));
        softShadow(field, 5);
        composer.addView(field, new LinearLayout.LayoutParams(0, dp(52), 1));
        Icon send = new Icon("send", Color.WHITE);
        send.setBackground(ripple(0x44ffffff, INK, 26));
        send.setContentDescription("发送");
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(52), dp(52));
        sendParams.setMarginStart(dp(10));
        composer.addView(send, sendParams);
        screen.addView(composer);

        goBack.setOnClickListener(view -> {
            hideKeyboard(field);
            back.run();
        });
        Consumer<String> ask = question -> {
            String trimmed = question.trim();
            if (trimmed.isEmpty() || !send.isEnabled()) return;
            field.setText("");
            hideKeyboard(field);
            parent.requestFocus();
            addMessage(thread, trimmed, true, true);
            String local = answer(trimmed);
            if (cloud) {
                send.setEnabled(false);
                TextView pending = addMessage(thread, "正在查账…", false, true);
                AiGateway.answer(context, trimmed, local, answer -> {
                    if (!pending.isAttachedToWindow()) return;
                    pending.setText(ThemeColors.mask(context, answer));
                    send.setEnabled(true);
                    messages.post(scrollToReply);
                }, error -> {
                    if (!pending.isAttachedToWindow()) return;
                    pending.setText(ThemeColors.mask(context, error + "。\n\n" + local));
                    send.setEnabled(true);
                    messages.post(scrollToReply);
                });
            } else addMessage(thread, local, false, true);
            messages.post(scrollToReply);
        };
        send.setOnClickListener(view -> ask.accept(field.getText().toString()));
        field.setOnEditorActionListener((view, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEND && (event == null || event.getKeyCode() != KeyEvent.KEYCODE_ENTER
                    || event.getAction() != KeyEvent.ACTION_DOWN)) return false;
            ask.accept(field.getText().toString());
            return true;
        });
        for (String item : new String[]{"这个月花了多少？", "预算还剩多少？", "钱都花哪了？",
                "今天花了多少？", "还有哪些固定支出？", "账户余额多少？"}) {
            TextView suggestion = text(item, 14, INK, true);
            padding(suggestion, 15, 0, 15, 0);
            suggestion.setLetterSpacing(.012f);
            suggestion.setGravity(Gravity.CENTER);
            suggestion.setSingleLine(true);
            suggestion.setBackground(ripple(0x1a000000, WHITE, 24, 0xffe8e8e9));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(44));
            params.setMarginEnd(dp(8));
            questions.addView(suggestion, params);
            suggestion.setOnClickListener(view -> ask.accept(item));
        }
        parent.requestFocus();
        enter(screen);
    }

    private TextView addMessage(LinearLayout thread, String message, boolean outgoing, boolean animate) {
        TextView bubble = text(message, 15.25f, outgoing ? Color.WHITE : INK, false);
        padding(bubble, 15, 12, 15, 13);
        bubble.setLetterSpacing(.025f);
        bubble.setLineSpacing(dp(1), 1f);
        bubble.setMaxWidth(Math.max(dp(200), Math.round(context.getResources().getDisplayMetrics().widthPixels * .80f)));
        GradientDrawable shape = round(outgoing ? INK : WHITE, 20);
        float corner = dp(20);
        float tail = dp(6);
        shape.setCornerRadii(new float[]{corner, corner, corner, corner,
                outgoing ? tail : corner, outgoing ? tail : corner,
                outgoing ? corner : tail, outgoing ? corner : tail});
        bubble.setBackground(shape);
        if (!outgoing) softShadow(bubble, 5);
        LinearLayout.LayoutParams measure = new LinearLayout.LayoutParams(-2, -2);
        measure.gravity = outgoing ? Gravity.END : Gravity.START;
        measure.topMargin = thread.getChildCount() == 0 ? 0 : dp(10);
        thread.addView(bubble, measure);
        if (animate) enter(bubble);
        return bubble;
    }

    String answer(String question) {
        LocalDate now = LocalDate.now();
        DateRange range = DateRange.parse(question, now);
        if (question.contains("预算")) {
            Totals month = flow(DateRange.month(YearMonth.from(now)), "");
            if (budgetCents <= 0) return "还没有设置本月预算。本月已支出 " + money(month.spent) + "。";
            long remaining = budgetCents - month.spent;
            long share = Math.round(month.spent * 100d / budgetCents);
            int days = now.lengthOfMonth() - now.getDayOfMonth() + 1;
            long daily = Math.round(Math.max(0, remaining) / (double) days);
            return "本月预算 " + money(budgetCents) + "，已花 " + money(month.spent) + "（" + share + "%）"
                    + (remaining >= 0 ? "，还剩 " : "，已超出 ") + money(Math.abs(remaining)) + "。\n剩下 "
                    + days + " 天，每天可花 " + money(daily) + "。";
        }
        if (question.contains("余额") || question.contains("净资产")) return balanceAnswer(question, now);
        if (question.contains("还要扣") || question.contains("待扣") || question.contains("固定支出")
                || question.contains("周期账单") || question.contains("订阅要扣")) {
            return remainingBills(now);
        }
        if (question.contains("花哪") || question.contains("花在") || question.contains("支出排行")) {
            return categoryAnswer(range, flow(range, ""));
        }

        String subject = findSubject(question);
        Totals filtered = flow(range, subject);
        if (question.contains("收入") || question.contains("进账") || question.contains("赚")
                || question.contains("工资") || question.contains("奖金") || question.contains("薪水")) {
            return describeSingle(range.caption, subject, "收入", filtered.received, filtered.incomeCount);
        }
        if (!subject.isEmpty() || question.contains("支出") || question.contains("花") || question.contains("消费")
                || question.contains("流水") || question.contains("结余") || question.contains("多少笔")) {
            if (!subject.isEmpty()) {
                return describeSingle(range.caption, subject, "支出", filtered.spent, filtered.expenseCount);
            }
            String summary = range.caption + "已记 " + filtered.count + " 笔：支出 " + money(filtered.spent)
                    + "，收入 " + money(filtered.received) + "，结余 " + money(filtered.received - filtered.spent) + "。";
            if (YearMonth.from(now).atDay(1).equals(range.start)) {
                String pending = remainingBills(now);
                if (!"月底前没有要扣的固定支出。".equals(pending)) summary += "\n" + pending;
            }
            return summary;
        }
        return "我可以按时间、分类和商户帮你查账。试试「这个月花了多少」「这周外卖」或「账户余额多少」。";
    }

    private String findSubject(String question) {
        String subject = "";
        for (String candidate : SUBJECTS) {
            if (candidate.length() > subject.length() && question.contains(candidate)) subject = candidate;
        }
        for (Ledger.Entry entry : entries) {
            ReceiptPresentation item = presentation(entry);
            for (String candidate : new String[]{entry.category, item.title, item.remark,
                    ReferenceAssets.brandTitle(item.merchant), entry.note}) {
                if (candidate.length() > subject.length() && question.contains(candidate)) subject = candidate;
            }
        }
        if (subject.isEmpty()) {
            String brand = ReferenceAssets.brandKey(context, question);
            if (brand != null) return ReferenceAssets.brandTitle(brand);
        }
        return subject;
    }

    private Totals flow(DateRange range, String subject) {
        Totals totals = new Totals();
        String brand = ReferenceAssets.brandKey(context, subject);
        for (Ledger.Entry entry : entries) {
            if (entry.transfer != 0 || entry.date.isBefore(range.start) || entry.date.isAfter(range.end)) continue;
            if (!subject.isEmpty() && !matchesSubject(entry, subject, brand)) continue;
            totals.add(entry);
        }
        return totals;
    }

    private boolean matchesSubject(Ledger.Entry entry, String subject, String brand) {
        ReceiptPresentation item = presentation(entry);
        if (entry.note.contains(subject) || entry.category.contains(subject)
                || item.title.contains(subject) || item.remark.contains(subject)
                || ReferenceAssets.brandTitle(item.merchant).contains(subject)) return true;
        return brand != null && brand.equals(ReferenceAssets.brandKey(context, item.merchant));
    }

    private ReceiptPresentation presentation(Ledger.Entry entry) {
        return presentations.computeIfAbsent(entry.id, ignored -> ReceiptPresentation.from(context, entry, retainedTransactions));
    }

    private String describeSingle(String window, String subject, String metric, long amount, int count) {
        String category = subject.isEmpty() ? "" : "与「" + subject + "」有关的";
        if (count == 0) return "没有找到" + window + category + metric + "。";
        return window + category + metric + "共 " + count + " 笔，合计 " + money(amount) + "。";
    }

    private String balanceAnswer(String question, LocalDate now) {
        Ledger.Account selected = null;
        for (Ledger.Account account : accounts) {
            if (question.contains(account.name) && (selected == null || account.name.length() > selected.name.length())) {
                selected = account;
            }
        }
        if (selected != null) {
            long cents = Ledger.accountBalance(selected, entries, now);
            return selected.trackBalance ? selected.name + "当前余额 " + ExchangeRates.format(cents, selected.currency) + "。"
                    : selected.name + "未开启余额跟踪。";
        }
        long balance = 0;
        for (Ledger.Account account : accounts) {
            if (account.trackBalance && rates.hasRate(account.currency)) {
                balance += rates.convert(Ledger.accountBalance(account, entries, now), account.currency, "CNY");
            }
        }
        return "你有 " + accounts.size() + " 个账户，当前合计余额 " + money(balance) + "。";
    }

    private String remainingBills(LocalDate now) {
        long sum = 0;
        int count = 0;
        for (Ledger.Occurrence item : Ledger.upcoming(rules, entries, now, YearMonth.from(now).atEndOfMonth())) {
            if (item.rule.cents < 0) {
                sum -= item.rule.cents;
                count++;
            }
        }
        return count == 0 ? "月底前没有要扣的固定支出。"
                : "月底前还有 " + count + " 个固定支出，约 " + money(sum) + "。";
    }

    private String categoryAnswer(DateRange range, Totals totals) {
        if (totals.spent == 0) return range.caption + "还没有支出。";
        List<Map.Entry<String, Long>> categories = new ArrayList<>(totals.categories.entrySet());
        categories.sort(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        StringBuilder result = new StringBuilder(range.caption + "共支出 " + money(totals.spent) + "，主要花在：");
        int shown = Math.min(5, categories.size());
        for (int index = 0; index < shown; index++) {
            Map.Entry<String, Long> item = categories.get(index);
            result.append("\n").append(index + 1).append(". ").append(item.getKey()).append(" ").append(money(item.getValue()));
        }
        return result.toString();
    }

    private static final class Totals {
        long spent;
        long received;
        int count;
        int expenseCount;
        int incomeCount;
        final Map<String, Long> categories = new HashMap<>();

        void add(Ledger.Entry entry) {
            count++;
            if (entry.cents < 0) {
                expenseCount++;
                spent -= entry.cents;
                categories.merge(entry.category, -entry.cents, Long::sum);
            } else if (entry.cents > 0) {
                incomeCount++;
                received += entry.cents;
            }
        }
    }

    private static final class DateRange {
        final LocalDate start;
        final LocalDate end;
        final String caption;

        DateRange(LocalDate start, LocalDate end, String caption) {
            this.start = start;
            this.end = end;
            this.caption = caption;
        }

        static DateRange month(YearMonth month) {
            return new DateRange(month.atDay(1), month.atEndOfMonth(), month.getMonthValue() + "月");
        }

        static DateRange parse(String sentence, LocalDate today) {
            Matcher exact = ISO_DATE.matcher(sentence);
            if (exact.find()) {
                try {
                    LocalDate date = LocalDate.parse(exact.group());
                    return new DateRange(date, date, date.format(SHORT_DATE));
                } catch (DateTimeException ignored) {
                    // The phrase can still contain a valid relative period.
                }
            }
            Matcher day = EXPLICIT_DATE.matcher(sentence);
            if (day.find()) {
                try {
                    LocalDate date = LocalDate.of(day.group(1) == null ? today.getYear() : Integer.parseInt(day.group(1)),
                            day.group(2) == null ? today.getMonthValue() : Integer.parseInt(day.group(2)),
                            Integer.parseInt(day.group(3)));
                    return new DateRange(date, date, date.format(SHORT_DATE));
                } catch (DateTimeException ignored) {
                    // Fall back to the best supported period.
                }
            }
            if (sentence.contains("前天")) return singleDay(today.minusDays(2), "前天");
            if (sentence.contains("昨天") || sentence.contains("昨日")) return singleDay(today.minusDays(1), "昨天");
            if (sentence.contains("今天") || sentence.contains("今日")) return singleDay(today, "今天");
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (sentence.contains("上周")) return new DateRange(monday.minusWeeks(1), monday.minusDays(1), "上周");
            if (sentence.contains("这周") || sentence.contains("本周")) return new DateRange(monday, today, "本周");
            if (sentence.contains("上个月") || sentence.contains("上月")) return month(YearMonth.from(today).minusMonths(1));
            if (sentence.contains("今年")) return new DateRange(today.withDayOfYear(1), today, "今年");
            return month(YearMonth.from(today));
        }

        private static DateRange singleDay(LocalDate date, String caption) {
            return new DateRange(date, date, caption);
        }
    }

    private String money(long cents) {
        return ExchangeRates.format(rates.convert(cents, "CNY", baseCurrency), baseCurrency);
    }

    private void hideKeyboard(EditText input) {
        InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    private EditText input(String placeholder, float size, int action) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
        input.setTextSize(size);
        input.setTypeface(ReferenceAssets.text(context, 400));
        input.setTextColor(ThemeColors.text(context, INK));
        input.setHintTextColor(PLACEHOLDER);
        input.setHint(placeholder);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setIncludeFontPadding(false);
        input.setBackgroundColor(Color.TRANSPARENT);
        padding(input, 0, 0, 0, 0);
        return input;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(ThemeColors.mask(context, value));
        view.setTextSize(size);
        view.setTextColor(ThemeColors.text(context, color));
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(context, bold ? 600 : 400));
        return view;
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private LinearLayout row() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        return group;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ThemeColors.surface(context, color));
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable ripple(int ripple, int background, int radius) {
        return ripple(ripple, background, radius, Color.TRANSPARENT);
    }

    private RippleDrawable ripple(int ripple, int background, int radius, int border) {
        GradientDrawable surface = round(background, radius);
        if (border != Color.TRANSPARENT) surface.setStroke(dp(1), border);
        return new RippleDrawable(ColorStateList.valueOf(ripple), surface, round(Color.WHITE, radius));
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private void softShadow(View view, float depth) {
        view.setElevation(dp(depth));
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(0x42000000);
            view.setOutlineSpotShadowColor(0x35000000);
        }
    }

    private void enter(View view) {
        view.setAlpha(0);
        view.setTranslationY(dp(6));
        view.animate().alpha(1).translationY(0).setInterpolator(new DecelerateInterpolator()).setDuration(205).start();
    }

    private int dp(float points) {
        return Math.round(points * context.getResources().getDisplayMetrics().density);
    }

    private final class Icon extends View {
        private final String shape;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(String shape, int color) {
            super(context);
            this.shape = shape;
            ink.setColor(color);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.8f);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = Math.min(Math.min(getWidth(), getHeight()), dp(24));
            int save = canvas.save();
            canvas.translate((getWidth() - width) / 2, (getHeight() - width) / 2);
            canvas.scale(width / 24, width / 24);
            switch (shape) {
                case "back":
                    poly(canvas, 11, 6.4f, 5.4f, 12, 11, 17.6f);
                    canvas.drawLine(5.8f, 12, 19, 12, ink);
                    break;
                case "send":
                    poly(canvas, 6, 11.3f, 12, 5.3f, 18, 11.3f);
                    canvas.drawLine(12, 5.8f, 12, 19.2f, ink);
                    break;
                default:
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void poly(Canvas canvas, float... points) {
            path.reset();
            path.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
            canvas.drawPath(path, ink);
        }
    }
}
