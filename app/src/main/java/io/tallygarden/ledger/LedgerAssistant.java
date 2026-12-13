package io.tallygarden.ledger;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static io.tallygarden.ledger.AssistantQuery.Metric;
import static io.tallygarden.ledger.AssistantQuery.Mode;
import static io.tallygarden.ledger.AssistantQuery.compact;
import static io.tallygarden.ledger.AssistantQuery.has;

/** One in-memory conversation. Access only from the assistant's serial query worker. */
final class LedgerAssistant {
    static final class Reply {
        final String text;
        // null means local only. Never send individual receipts, rule names or their notes.
        final String aggregate;

        private Reply(String text, String aggregate) {
            this.text = text;
            this.aggregate = aggregate;
        }

        static Reply local(String text) { return new Reply(text, null); }
        static Reply summary(String text) { return new Reply(text, text); }
    }

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final String HELP = "可以按日期、账户、分类、平台、商家或备注查账。试试「上月餐饮花了多少」「最近7天日均支出」，也可以接着问「明细呢」。";
    private static final int LIMIT = 5;
    private final List<Ledger.Entry> entries;
    private final List<Ledger.Account> accounts;
    private final List<Ledger.Rule> rules;
    private final long budget;
    private final JSONObject transactions;
    private final Function<String, BigDecimal> rate;
    private final String currency;
    private AssistantQuery last;

    LedgerAssistant(List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules,
            long budget, JSONObject transactions, Function<String, BigDecimal> rate, String currency) {
        this.entries = entries;
        this.accounts = accounts;
        this.rules = rules;
        this.budget = budget;
        this.transactions = transactions;
        this.rate = rate;
        this.currency = currency;
    }

    Reply answer(String question, LocalDate today) {
        String text = compact(question);
        if (text.isEmpty() || text.equals("你好") || has(text, "你是谁", "能做什么", "怎么用", "帮助")) return Reply.local(HELP);
        if (has(text, "记一笔", "记一条", "帮我记", "帮我添加", "删除", "删掉", "修改", "改成", "设置预算")) {
            return Reply.local("我只能查询账本，没有更改任何记录。请在记账页添加或编辑流水，在报告页设置预算。");
        }
        if (has(text, "转账", "转入", "转出", "还款")) {
            return Reply.local("收支统计不计入转账和还款。要找这类流水，请在搜索页按账户或备注查找。");
        }
        try {
            AssistantQuery query = AssistantQuery.parse(question, today, accounts, last);
            Reply reply;
            switch (query.mode) {
                case BALANCE: reply = balance(query, today); break;
                case BILLS: reply = bills(query, today); break;
                case BUDGET: reply = budget(query, today); break;
                default: reply = flow(query, today, text);
            }
            if (reply.aggregate == null || !reply.aggregate.isEmpty()) last = query;
            return reply;
        } catch (IllegalArgumentException invalid) {
            return Reply.local(invalid.getMessage());
        } catch (ArithmeticException overflow) {
            return Reply.local("金额超出显示范围，请缩短时间范围或检查汇率。");
        }
    }

    private Reply flow(AssistantQuery query, LocalDate today, String question) {
        Totals total = sum(query, query.period);
        String filter = (query.account == null ? "" : query.account.name)
                + (query.subject.isEmpty() ? "" : "「" + query.subject + "」");
        String prefix = query.period.label + filter;
        Metric metric = query.metric;
        if (query.comparison != null) {
            Totals other = sum(query, query.comparison);
            if (metric == Metric.BOTH) {
                return Reply.summary(filter + compare(query, total, other, Metric.SPENT)
                        + "\n" + compare(query, total, other, Metric.RECEIVED));
            }
            return Reply.summary(filter + compare(query, total, other, metric));
        }
        int count = total.count(metric);
        if (count == 0) {
            if (!query.subject.isEmpty() && metric == Metric.SPENT && total.incomes > 0) {
                return Reply.summary(prefix + "没有支出，有 " + total.incomes + " 笔收入，共 " + money(total.income) + "。");
            }
            if (!query.subject.isEmpty() && !has(question, "花", "收", "支出", "消费", "进账", "开销", "账单", "多少", "明细")
                    && has(question, "怎么", "为什么", "如何", "能不能", "什么", "怎样", "建议", "吗")) {
                // Don't feed a bogus zero balance or the help text to the provider.
                return new Reply("我没能确定要查哪一项。" + HELP, "");
            }
            String empty = prefix + "没有找到" + metric.label + "记录。";
            if (!query.subject.isEmpty()) empty += "可以换个商户名、分类或备注关键词试试。";
            return Reply.summary(empty);
        }
        String heading = prefix + metric.label;
        BigDecimal amount = total.amount(metric);
        String result = heading + "共 " + count + " 笔，合计 " + money(amount) + "。";
        if (metric == Metric.NET || metric == Metric.BOTH) {
            result = prefix + "已记 " + count + " 笔，收入 " + money(total.income)
                    + "，支出 " + money(total.expense) + "，结余 " + money(total.income.subtract(total.expense)) + "。";
        }
        switch (query.mode) {
            case SHARE:
                if (metric == Metric.BOTH || metric == Metric.NET) return Reply.local("请指定要查收入占比还是支出占比。");
                if (total.unfiltered.signum() == 0) return Reply.summary(result);
                return Reply.summary(result + "\n占同期" + metric.label + " " + money(total.unfiltered)
                        + " 的 " + percent(amount, total.unfiltered) + "%。");
            case DAILY:
                LocalDate end = query.period.end.isBefore(today) ? query.period.end : today;
                long days = Math.max(1, ChronoUnit.DAYS.between(query.period.start, end) + 1);
                if (metric == Metric.BOTH) return Reply.summary(result + "\n按 " + days + " 天计算，日均收入 "
                        + money(divide(total.income, days)) + "，日均支出 " + money(divide(total.expense, days)) + "。");
                return Reply.summary(result + "\n按 " + days + " 天计算，日均" + metric.label + " " + money(divide(amount, days)) + "。");
            case PER_ENTRY:
                if (metric == Metric.BOTH || metric == Metric.NET) return Reply.local("请指定要算平均每笔收入还是平均每笔支出。");
                return Reply.summary(result + "\n平均每笔 " + money(divide(amount, count)) + "。");
            case CATEGORIES:
                StringBuilder breakdown = new StringBuilder(result);
                if (!total.spending.isEmpty()) breakdown.append("\n支出分类").append(categories(total.spending, total.expense));
                if (!total.earnings.isEmpty()) breakdown.append("\n收入分类").append(categories(total.earnings, total.income));
                return Reply.summary(breakdown.toString());
            case LARGEST:
                return Reply.local(heading + "最大的一笔\n" + detail(total.largest));
            case DETAILS:
                StringBuilder list = new StringBuilder(result);
                if (count > LIMIT) list.append("\n最近 ").append(LIMIT).append(" 笔");
                for (Ledger.Entry entry : total.recent) list.append("\n").append(detail(entry));
                return Reply.local(list.toString());
            default:
                return Reply.summary(result);
        }
    }

    private String compare(AssistantQuery query, Totals a, Totals b, Metric metric) {
        BigDecimal difference = a.amount(metric).subtract(b.amount(metric));
        return metric.label + "：" + query.period.label + " " + money(a.amount(metric)) + "，"
                + query.comparison.label + " " + money(b.amount(metric))
                + (difference.signum() == 0 ? "，两段时间持平。" :
                        (difference.signum() > 0 ? "，前者多 " : "，前者少 ") + money(difference.abs()) + "。");
    }

    private String categories(Map<String, BigDecimal> totals, BigDecimal total) {
        List<Map.Entry<String, BigDecimal>> sorted = new ArrayList<>(totals.entrySet());
        sorted.sort(Map.Entry.<String, BigDecimal>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < Math.min(sorted.size(), LIMIT); i++) {
            Map.Entry<String, BigDecimal> item = sorted.get(i);
            list.append("\n").append(i + 1).append(". ").append(item.getKey()).append(" ").append(money(item.getValue()));
            if (total.signum() > 0) list.append("（").append(percent(item.getValue(), total)).append("%）");
        }
        return list.toString();
    }

    private Totals sum(AssistantQuery query, AssistantPeriod period) {
        Totals total = new Totals();
        String subject = alias(query.subject);
        String brand = subject.isEmpty() ? "" : compact(ReferenceAssets.brandTitle(subject));
        for (Ledger.Entry entry : entries) {
            if (Thread.currentThread().isInterrupted()) break;
            if (entry.transfer != 0 || entry.date.isBefore(period.start) || entry.date.isAfter(period.end)) continue;
            if (query.account != null && query.account.id != entry.account) continue;
            boolean match = subject.isEmpty() || matches(entry, subject, brand);
            if (!match && query.mode != Mode.SHARE) continue;
            BigDecimal value = exact(entry.nativeCents, entry.currency, entry.cents);
            boolean income = value.signum() >= 0;
            if (query.mode == Mode.SHARE && income == (query.metric == Metric.RECEIVED)) {
                total.unfiltered = total.unfiltered.add(value.abs());
            }
            if (!match) continue;
            if (income) {
                total.incomes++;
                total.income = total.income.add(value);
            } else {
                total.expenses++;
                total.expense = total.expense.subtract(value);
            }
            if (query.metric == Metric.RECEIVED && !income || query.metric == Metric.SPENT && income) continue;
            switch (query.mode) {
                case CATEGORIES:
                    Map<String, BigDecimal> categories = income ? total.earnings : total.spending;
                    categories.merge(entry.displayCategory(), value.abs(), BigDecimal::add);
                    break;
                case LARGEST:
                    if (total.largest == null || value.abs().compareTo(total.peak) > 0) {
                        total.peak = value.abs();
                        total.largest = entry;
                    }
                    break;
                case DETAILS:
                    // Ledger.entries() is ordered newest first.
                    if (total.recent.size() < LIMIT) total.recent.add(entry);
                    break;
                default: break;
            }
        }
        return total;
    }

    private static String alias(String subject) {
        switch (subject) {
            case "吃饭": case "吃喝": case "伙食": case "饭钱": return "餐饮";
            case "早饭": return "早餐";
            case "中饭": case "午饭": return "午餐";
            case "晚饭": return "晚餐";
            case "薪水": case "薪资": return "工资";
            case "出行": return "交通";
            default: return subject;
        }
    }

    private boolean matches(Ledger.Entry entry, String subject, String brand) {
        if (entry.displayCategory().contains(subject) || entry.category.contains(subject)
                || compact(entry.note).contains(subject) || compact(entry.appName).contains(subject)) return true;
        JSONObject saved = ReceiptPresentation.retained(entry, transactions);
        if (saved != null && (compact(saved.optString("title")).contains(subject)
                || compact(saved.optString("note")).contains(subject))) return true;
        String merchant = saved == null ? ReferenceAssets.entryTitle(entry.note, "") :
                ReferenceAssets.brandTitle(saved.optString("merchant"));
        String canonical = compact(merchant);
        return canonical.contains(subject) || canonical.contains(brand)
                || subject.equals("打车") && canonical.contains("滴滴");
    }

    private String detail(Ledger.Entry entry) {
        JSONObject saved = ReceiptPresentation.retained(entry, transactions);
        String fallback = entry.appName.isEmpty() ? entry.displayCategory() : entry.appName;
        String title = saved == null ? ReferenceAssets.entryTitle(entry.note, fallback)
                : saved.optString("title", "");
        if (title.isEmpty() && saved != null) title = ReferenceAssets.brandTitle(saved.optString("merchant", ""));
        if (title.isEmpty()) title = fallback;
        if (title.length() > 32) title = title.substring(0, 32) + "…";
        return SHORT_DATE.format(entry.date) + " " + title + " " + ExchangeRates.format(entry.nativeCents, entry.currency);
    }

    private static final class Totals {
        BigDecimal income = BigDecimal.ZERO, expense = BigDecimal.ZERO, peak = BigDecimal.ZERO, unfiltered = BigDecimal.ZERO;
        int incomes, expenses;
        Ledger.Entry largest;
        final List<Ledger.Entry> recent = new ArrayList<>();
        final Map<String, BigDecimal> spending = new HashMap<>(), earnings = new HashMap<>();

        int count(Metric metric) {
            return metric == Metric.SPENT ? expenses : metric == Metric.RECEIVED ? incomes : incomes + expenses;
        }

        BigDecimal amount(Metric metric) {
            if (metric == Metric.SPENT) return expense;
            if (metric == Metric.RECEIVED) return income;
            return income.subtract(expense);
        }
    }

    private Reply balance(AssistantQuery query, LocalDate today) {
        LocalDate date = query.period.end.isBefore(today) ? query.period.end : today;
        String when = date.equals(today) ? "当前" : "截至" + date + "的";
        if (query.account != null) {
            Ledger.Account account = query.account;
            if (!account.trackBalance) return Reply.local(account.name + "未开启余额跟踪。");
            return Reply.summary(account.name + when + "余额 "
                    + ExchangeRates.format(Ledger.accountBalance(account, entries, date), account.currency) + "。");
        }
        BigDecimal balance = BigDecimal.ZERO;
        int counted = 0;
        for (Ledger.Account account : accounts) {
            if (!account.trackBalance) continue;
            BigDecimal quote = rate.apply(account.currency);
            if (quote == null) continue;
            balance = balance.add(quote.multiply(BigDecimal.valueOf(Ledger.accountBalance(account, entries, date))));
            counted++;
        }
        String skipped = counted == accounts.size() ? "" : "未计入未跟踪余额或缺少汇率的账户。";
        return Reply.summary(counted + " 个账户" + when + "合计余额 " + money(balance) + "，不含独立债务。" + skipped);
    }

    private Reply budget(AssistantQuery query, LocalDate today) {
        YearMonth month = YearMonth.from(query.period.start);
        if (!month.equals(YearMonth.from(query.period.end))) return Reply.local("预算按月计算，请指定一个月份。");
        if (query.account != null) return Reply.local("目前只有整个账本的月预算，可以问「本月预算还剩多少」。");
        AssistantPeriod period = AssistantPeriod.month(month);
        BigDecimal spent = sum(query, period).expense;
        if (budget <= 0) return Reply.summary("还没有设置月预算。" + period.label + "已支出 " + money(spent) + "。");
        BigDecimal limit = BigDecimal.valueOf(budget);
        BigDecimal left = limit.subtract(spent);
        String result = period.label + "预算 " + money(limit) + "，已花 " + money(spent) + "（" + percent(spent, limit)
                + "%），" + (left.signum() < 0 ? "已超出 " : "还剩 ") + money(left.abs()) + "。";
        if (month.equals(YearMonth.from(today)) && left.signum() > 0) {
            int days = month.lengthOfMonth() - today.getDayOfMonth() + 1;
            result += "\n含今天还剩 " + days + " 天，平均每天可花 " + money(divide(left, days)) + "。";
        }
        return Reply.summary(result);
    }

    private Reply bills(AssistantQuery query, LocalDate today) {
        LocalDate start = query.period.start.isAfter(today) ? query.period.start : today;
        LocalDate end = query.period.end;
        if (end.isBefore(today)) return Reply.local("待扣账单只能查询今天及以后的日期。过去的扣款可以查支出明细。");
        if (end.isAfter(start.plusYears(1))) return Reply.local("请把待扣账单的查询范围缩短到一年以内。");
        int count = 0;
        BigDecimal sum = BigDecimal.ZERO;
        StringBuilder list = new StringBuilder();
        for (Ledger.Occurrence due : Ledger.upcoming(rules, entries, start, end)) {
            Ledger.Rule rule = due.rule;
            if (rule.nativeCents >= 0 || query.account != null && query.account.id != rule.account) continue;
            sum = sum.subtract(exact(rule.nativeCents, rule.currency, rule.cents));
            if (++count <= LIMIT) list.append("\n").append(SHORT_DATE.format(due.date)).append(" ")
                    .append(rule.name).append(" ").append(ExchangeRates.format(-rule.nativeCents, rule.currency));
        }
        String prefix = query.period.label + (query.account == null ? "" : query.account.name);
        if (count == 0) return Reply.summary(prefix + "没有待扣的固定支出。");
        return Reply.local(prefix + "有 " + count + " 笔固定支出待扣，共 " + money(sum) + "。"
                + (count > LIMIT ? "最近 " + LIMIT + " 笔" : "") + list);
    }

    // Match the reports: keep fractional CNY cents until the final display conversion.
    private BigDecimal exact(long nativeCents, String code, long recorded) {
        BigDecimal quote = rate.apply(code);
        return quote == null ? BigDecimal.valueOf(recorded) : quote.multiply(BigDecimal.valueOf(nativeCents));
    }

    private String money(BigDecimal cents) {
        long display = cents.divide(rate.apply(currency), 0, RoundingMode.HALF_EVEN).longValueExact();
        return ExchangeRates.format(display, currency);
    }

    private static BigDecimal divide(BigDecimal amount, long count) {
        return amount.divide(BigDecimal.valueOf(count), MathContext.DECIMAL128);
    }

    private static String percent(BigDecimal part, BigDecimal total) {
        return part.movePointRight(2).divide(total, 0, RoundingMode.HALF_UP).toPlainString();
    }
}
