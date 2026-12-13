package io.tallygarden.ledger;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** A resolved question, independent of the reply text and any remote model. */
final class AssistantQuery {
    enum Metric {
        SPENT("支出"), RECEIVED("收入"), BOTH("收支"), NET("结余");
        final String label;
        Metric(String label) { this.label = label; }
    }

    enum Mode { TOTAL, DAILY, PER_ENTRY, CATEGORIES, SHARE, LARGEST, DETAILS, BALANCE, BUDGET, BILLS }

    private static final Pattern SPACE = Pattern.compile("[\\s　，。？！、,.?!「」“”]+");
    private static final Pattern RECENT = Pattern.compile("最近(?![0-9零一二三四五六七八九十两])(?:几天)?");
    private static final Pattern BALANCE_WORDS = Pattern.compile("总?余额|净资产|还有多少钱|还剩多少钱|我的|当前|各个|每个");
    private static final Pattern WORDS = Pattern.compile(
            "能不能|能否|麻烦|请问|帮我|我想知道|我想看|查一下|看一下|算一下|分析一下|统计一下|"
            + "查一查|算一算|查查|看看|算算|查询|统计|分析|总结|列出|列一下|显示|告诉我|换成|以来|"
            + "到目前为止|现在|目前|情况|怎么样|如何|大概|具体|有没有|一下|是什么|"
            + "多少[笔次钱元块]?|几[笔次块]|哪一?笔|哪[个种类项]|哪些|一共|总共|合计|总计|总额|金额|"
            + "按分类|分类|类别|排行榜?|排名|分布|占比|占|比例|构成|去向|花[在到去]?哪[儿里]?|"
            + "最多|最大|最高|最贵|第一|单笔|平均|日均|每天|每一?笔|一笔|明细|列表|"
            + "收支|收入|进账|入账|支出|开支|开销|花销|花费|消费|花钱|付款|支付了|"
            + "结余|净收入|攒下|存下|流水|记录|账单|交易|账户|账号|"
            + "比较|对比|环比|相比|同期|多花|少花|增加|减少|差额|相差|差了|多了|少了|"
            + "所有|全部|总的|花(?!呗)[得的]?|赚|用了|付了|买了?|吃了|喝了|坐了|这笔");
    private static final Pattern EDGES = Pattern.compile("^[请那再也我你用从在到里把想查问看有和跟与较比是的都了共]+"
            + "|[呢吗吧啊呀了的都钱元块有是为和跟与较比上中里]+$");

    final AssistantPeriod period, comparison;
    final Ledger.Account account;
    final String subject;
    final Metric metric;
    final Mode mode;

    private AssistantQuery(AssistantPeriod period, AssistantPeriod comparison, Ledger.Account account,
                           String subject, Metric metric, Mode mode) {
        this.period = period;
        this.comparison = comparison;
        this.account = account;
        this.subject = subject;
        this.metric = metric;
        this.mode = mode;
    }

    static AssistantQuery parse(String question, LocalDate today, List<Ledger.Account> accounts, AssistantQuery last) {
        String q = RECENT.matcher(compact(question)).replaceAll("最近7天");
        AssistantPeriod period = AssistantPeriod.parse(q, today);
        AssistantPeriod second = AssistantPeriod.parseSecond(q, today);
        String words = period == null ? q : period.withoutTime(q);
        Ledger.Account account = null;
        String name = "";
        for (Ledger.Account item : accounts) {
            String candidate = compact(item.name);
            if (candidate.length() > name.length() && words.contains(candidate)) {
                account = item;
                name = candidate;
            }
        }
        if (account != null) words = words.replace(name, "");
        Mode mode = mode(words);
        Metric metric = metric(words);
        boolean timeOnly = words.isEmpty() || words.equals("呢") || words.equals("那呢") || words.equals("那");
        boolean explain = has(words, "怎么省", "如何省", "省钱建议", "怎么节省", "如何节省", "为什么这么多", "为什么这么高");
        boolean compare = second != null || has(words, "环比", "对比", "相比")
                || period != null && has(words, "比", "较") && !has(words, "占比", "比例");
        boolean shortQuestion = words.isEmpty() || words.startsWith("那") || has(words, "呢", "也看看", "再看", "换成");
        boolean refinement = mode == Mode.DETAILS || mode == Mode.LARGEST || mode == Mode.DAILY || mode == Mode.PER_ENTRY;
        boolean follow = last != null && (shortQuestion || second == null && compare || (refinement || explain) && period == null);
        if (compare && second == null && period != null && (q.startsWith("比") || q.startsWith("较")
                || q.startsWith("和") || q.startsWith("跟") || q.startsWith("与"))) {
            second = period;
            period = null;
        }
        if (period == null) period = follow ? last.period : AssistantPeriod.month(YearMonth.from(today));
        if (compare && second == null) second = period.previous();
        if (second != null && words.contains("同期") && !period.start.isAfter(today) && !period.end.isBefore(today)) {
            period = period.through(today);
            second = second.through(second.start.plusDays(today.toEpochDay() - period.start.toEpochDay()));
        }

        if (mode == Mode.BALANCE && account == null) {
            String unmatched = subject(BALANCE_WORDS.matcher(words).replaceAll(""));
            if (!unmatched.isEmpty()) throw new IllegalArgumentException("没有匹配到这个账户，请使用钱包里的账户全名查询余额。");
        }
        if (mode == Mode.BUDGET || mode == Mode.BILLS || mode == Mode.BALANCE) {
            if (account == null && follow && mode == last.mode) account = last.account;
            return new AssistantQuery(period, null, account, "", Metric.SPENT, mode);
        }
        // Remove only query language. An unfamiliar shop or note must stay a filter,
        // even if it has no matches, rather than turning into a ledger-wide total.
        String subject = subject(words);
        if (explain || has(words, "花哪", "花到哪", "花在哪", "钱都去哪", "钱去哪", "花在什么地方")
                || subject.equals("钱") || subject.equals("笔") || subject.equals("次数")) subject = "";
        if (explain) mode = Mode.CATEGORIES;
        if (follow && !has(words, "全部", "所有", "总的")) {
            if (account == null && (subject.isEmpty() || shortQuestion)) account = last.account;
            if (subject.isEmpty() && (metric == null || metric == last.metric) && mode != Mode.CATEGORIES
                    && !has(words, "流水", "收支")) {
                subject = last.subject;
            }
            if (metric == null && (subject.equals(last.subject) || subject.isEmpty())) metric = last.metric;
            if (mode == Mode.TOTAL && timeOnly && !compare) mode = last.mode;
        }
        if (!subject.isEmpty() && has(words, "占比", "比例", "占多少")) mode = Mode.SHARE;
        if (metric == null) metric = subject.isEmpty() && (mode == Mode.TOTAL || mode == Mode.DETAILS) && !compare
                ? Metric.BOTH : Metric.SPENT;
        return new AssistantQuery(period, second, account, subject, metric, mode);
    }

    private static String subject(String words) {
        return EDGES.matcher(WORDS.matcher(words).replaceAll("")).replaceAll("");
    }

    private static Mode mode(String words) {
        if (has(words, "预算", "还能花", "还可以花", "每天可花")) return Mode.BUDGET;
        if (has(words, "余额", "净资产", "还有多少钱", "还剩多少钱")) return Mode.BALANCE;
        if (has(words, "固定支出", "待扣", "要扣", "还会扣", "周期账单", "即将扣", "待付款")) return Mode.BILLS;
        if (has(words, "哪一笔", "哪笔")) return Mode.LARGEST;
        if (has(words, "排行", "排名", "分类", "类别", "分布", "构成", "占比", "去向", "花哪", "花到哪", "花在什么地方",
                "花在哪", "钱去哪", "钱都去哪", "最多", "分析", "总结")) return Mode.CATEGORIES;
        if (has(words, "最大", "最高", "最贵")) return Mode.LARGEST;
        if (has(words, "日均", "每天", "平均每天")) return Mode.DAILY;
        if (has(words, "平均", "每笔")) return Mode.PER_ENTRY;
        if (has(words, "明细", "列表", "列出", "列一下", "哪些", "每一笔")) return Mode.DETAILS;
        return Mode.TOTAL;
    }

    private static Metric metric(String words) {
        if (has(words, "结余", "净收入", "存下", "攒下")) return Metric.NET;
        boolean income = has(words, "收入", "进账", "入账", "赚", "工资", "薪水", "奖金", "退款", "兼职");
        boolean expense = has(words.replace("花呗", ""), "支出", "花", "消费", "开支", "开销", "付款", "用了");
        if (words.contains("收支") || income && expense) return Metric.BOTH;
        if (income) return Metric.RECEIVED;
        if (expense) return Metric.SPENT;
        return null;
    }

    static String compact(String text) {
        return SPACE.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    static boolean has(String text, String... choices) {
        for (String value : choices) if (text.contains(value)) return true;
        return false;
    }
}
