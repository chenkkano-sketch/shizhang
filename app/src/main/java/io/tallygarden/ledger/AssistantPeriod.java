package io.tallygarden.ledger;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Inclusive calendar periods for local ledger questions. A missing date is distinct from an invalid one. */
final class AssistantPeriod {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu年M月d日", Locale.CHINA);
    private static final String NUMBER = "(?:[0-9]++|[零一二三四五六七八九十两]{1,3})";
    private static final String YEAR = "(?:[0-9]++|今|去|前|明|后)年";
    private static final String RELATIVE = "(上上|下下|上|本|这|下)个?";
    private static final Pattern RECENT = Pattern.compile("(?:最近|过去|近|这)\\s*(" + NUMBER + ")\\s*个?(天|日|周|星期|月|年)");
    // “本周一共” and “本周日均” refer to the whole week, not Monday or Sunday.
    private static final String WEEKDAY = "(?!一[共笔天]|日[均用常])([一二三四五六日天])";
    private static final Pattern WEEK = Pattern.compile(RELATIVE + "(?:周|星期|礼拜)(?:" + WEEKDAY + ")?"
            + "|(?:周|星期|礼拜)" + WEEKDAY);
    private static final Pattern MONTH = Pattern.compile("(?:(" + YEAR + ")?(" + NUMBER + ")|" + RELATIVE
            + ")月份?(?:(" + NUMBER + ")(?:[日号]|(?=到|至|[~～—]|$)))?");
    private static final Pattern NUMERIC = Pattern.compile("(?:([0-9]{4})[-/]([0-9]++)(?:[-/]([0-9]++))?"
            + "|([0-9]{1,2})/([0-9]++))[日号]?");
    private static final String TOKEN = RECENT + "|" + WEEK + "|" + MONTH + "|" + NUMERIC + "|" + YEAR
            + "|" + NUMBER + "[日号]|大前天|前天|昨[天日]|今[天日]|明[天日]|后天";
    private static final Pattern PERIOD = Pattern.compile("(?<![0-9])(?:从)?(?<first>" + TOKEN + ")"
            + "(?:\\s*(?:到|至|[-~～—])\\s*(?<last>现在|" + TOKEN + "))?");

    final LocalDate start, end;
    final String label;
    private final ChronoUnit unit;

    private AssistantPeriod(LocalDate start, LocalDate end, String label, ChronoUnit unit) {
        if (end.isBefore(start)) throw new IllegalArgumentException("结束日期早于开始日期，请核对起止年月日。");
        if (end.isAfter(start.plusYears(100))) throw new IllegalArgumentException("请将查询时间缩短到 100 年以内。");
        this.start = start;
        this.end = end;
        this.label = label;
        this.unit = unit;
    }

    static AssistantPeriod month(YearMonth month) {
        return new AssistantPeriod(month.atDay(1), month.atEndOfMonth(),
                month.getYear() + "年" + month.getMonthValue() + "月", ChronoUnit.MONTHS);
    }

    private static AssistantPeriod range(LocalDate start, LocalDate end) {
        String label = start.equals(end) ? DATE.format(start) : DATE.format(start) + "至" + DATE.format(end);
        return new AssistantPeriod(start, end, label, ChronoUnit.DAYS);
    }

    private static AssistantPeriod day(LocalDate date) {
        return range(date, date);
    }

    AssistantPeriod previous() {
        if (unit == ChronoUnit.MONTHS) return month(YearMonth.from(start).minusMonths(1));
        if (unit == ChronoUnit.YEARS) return range(start.minusYears(1), end.minusYears(1));
        if (unit == ChronoUnit.WEEKS) return range(start.minusWeeks(1), end.minusWeeks(1));
        return range(start.minusDays(ChronoUnit.DAYS.between(start, end) + 1), start.minusDays(1));
    }

    AssistantPeriod through(LocalDate date) {
        return date.isBefore(end) ? range(start, date) : this;
    }

    String withoutTime(String question) {
        return PERIOD.matcher(question).replaceAll("");
    }

    static AssistantPeriod parse(String question, LocalDate today) {
        Matcher matcher = PERIOD.matcher(question);
        return matcher.find() ? read(matcher, today) : null;
    }

    static AssistantPeriod parseSecond(String question, LocalDate today) {
        Matcher matcher = PERIOD.matcher(question);
        return matcher.find() && matcher.find() ? read(matcher, today) : null;
    }

    private static AssistantPeriod read(Matcher matcher, LocalDate today) {
        try {
            AssistantPeriod first = resolve(matcher.group("first"), today, today);
            String last = matcher.group("last");
            if (last == null) return first;
            // In “去年3月1日到5日” the final day inherits both year and month from the start.
            return range(first.start, resolve(last, today, first.start).end);
        } catch (DateTimeException | NumberFormatException invalid) {
            throw new IllegalArgumentException("「" + matcher.group() + "」日期无效，请核对年月日。");
        }
    }

    private static AssistantPeriod resolve(String token, LocalDate today, LocalDate anchor) {
        Matcher recent = RECENT.matcher(token);
        if (recent.matches()) {
            int count = number(recent.group(1));
            if (count < 1 || count > 36600) throw new IllegalArgumentException("请指定有效的时间，例如「最近 7 天」。");
            LocalDate after = today.plusDays(1);
            LocalDate start;
            switch (recent.group(2)) {
                case "年": start = after.minusYears(count); break;
                case "月": start = after.minusMonths(count); break;
                case "周": case "星期": start = after.minusWeeks(count); break;
                default: start = after.minusDays(count);
            }
            return new AssistantPeriod(start, today, token, ChronoUnit.DAYS);
        }
        Matcher week = WEEK.matcher(token);
        if (week.matches()) {
            LocalDate base = week.group(1) == null ? anchor : today.plusWeeks(offset(week.group(1)));
            LocalDate monday = base.minusDays(base.getDayOfWeek().getValue() - 1);
            String weekday = week.group(1) == null ? week.group(3) : week.group(2);
            if (weekday != null) return day(monday.plusDays("一二三四五六日".indexOf(weekday.replace('天', '日'))));
            return new AssistantPeriod(monday, base.equals(today) ? today : monday.plusDays(6), token, ChronoUnit.WEEKS);
        }
        Matcher month = MONTH.matcher(token);
        if (month.matches()) {
            YearMonth value = month.group(3) == null
                    ? YearMonth.of(month.group(1) == null ? anchor.getYear() : year(month.group(1), today), number(month.group(2)))
                    : YearMonth.from(today).plusMonths(offset(month.group(3)));
            return month.group(4) == null ? month(value) : day(value.atDay(number(month.group(4))));
        }
        Matcher numeric = NUMERIC.matcher(token);
        if (numeric.matches()) {
            if (numeric.group(1) == null) {
                return day(LocalDate.of(anchor.getYear(), number(numeric.group(4)), number(numeric.group(5))));
            }
            YearMonth value = YearMonth.of(year(numeric.group(1) + "年", today), number(numeric.group(2)));
            return numeric.group(3) == null ? month(value) : day(value.atDay(number(numeric.group(3))));
        }
        if (token.endsWith("年")) {
            LocalDate start = LocalDate.of(year(token, today), 1, 1);
            return new AssistantPeriod(start, token.equals("今年") ? today : start.withMonth(12).withDayOfMonth(31),
                    token, ChronoUnit.YEARS);
        }
        LocalDate day;
        switch (token) {
            case "大前天": day = today.minusDays(3); break;
            case "前天": day = today.minusDays(2); break;
            case "昨天": case "昨日": day = today.minusDays(1); break;
            case "今天": case "今日": case "现在": day = today; break;
            case "明天": case "明日": day = today.plusDays(1); break;
            case "后天": day = today.plusDays(2); break;
            default: return day(anchor.withDayOfMonth(number(token.substring(0, token.length() - 1))));
        }
        return new AssistantPeriod(day, day, token, ChronoUnit.DAYS);
    }

    private static int offset(String relative) {
        if (relative.startsWith("上")) return -relative.length();
        if (relative.startsWith("下")) return relative.length();
        return 0;
    }

    private static int year(String token, LocalDate today) {
        int index = "前去今明后".indexOf(token.charAt(0));
        if (index >= 0) return today.getYear() + index - 2;
        if (token.length() != 5 || token.equals("0000年")) throw new NumberFormatException();
        return Integer.parseInt(token.substring(0, 4));
    }

    private static int number(String text) {
        if (Character.isDigit(text.charAt(0))) return Integer.parseInt(text);
        String digits = "零一二三四五六七八九";
        text = text.replace('两', '二');
        int ten = text.indexOf('十');
        if (ten < 0 && text.length() == 1) return digits.indexOf(text);
        if (ten < 0 || ten > 1 || text.length() > ten + 2 || ten != text.lastIndexOf('十')) throw new NumberFormatException();
        int tens = ten == 0 ? 1 : digits.indexOf(text.charAt(0));
        return tens * 10 + (text.endsWith("十") ? 0 : digits.indexOf(text.charAt(ten + 1)));
    }
}
