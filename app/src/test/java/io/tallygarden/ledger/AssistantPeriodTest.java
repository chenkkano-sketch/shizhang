package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.Assert.*;

public final class AssistantPeriodTest {
    private static final LocalDate TODAY = LocalDate.of(2024, 3, 6);

    @Test public void timeIsOptionalAndDoesNotSwallowSubjectOrIntent() {
        for (String query : new String[]{"外卖呢", "还有哪些周期账单", "查日用开销", "现在想查一下余额", "大于100元的支出"}) {
            assertNull(query, AssistantPeriod.parse(query, TODAY));
        }
        String query = "从去年3月1日到5日的咖啡花了多少";
        assertEquals("的咖啡花了多少", AssistantPeriod.parse(query, TODAY).withoutTime(query));
    }

    @Test public void relativePeriodsUseCalendarBoundaries() {
        check("昨日", "2024-03-05", "2024-03-05");
        check("前天支出", "2024-03-04", "2024-03-04");
        check("本周一共消费多少", "2024-03-04", "2024-03-06");
        check("这周日均支出", "2024-03-04", "2024-03-06");
        check("上星期", "2024-02-26", "2024-03-03");
        check("上周四", "2024-02-29", "2024-02-29");
        check("上个月咖啡", "2024-02-01", "2024-02-29");
        check("下月待扣", "2024-04-01", "2024-04-30");
        check("今年收入", "2024-01-01", "2024-03-06");
        check("去年结余", "2023-01-01", "2023-12-31");
    }

    @Test public void rollingPeriodsIncludeToday() {
        check("最近 7 天", "2024-02-29", "2024-03-06");
        check("近三十天的餐饮", "2024-02-06", "2024-03-06");
        check("过去两周", "2024-02-22", "2024-03-06");
        check("最近一个月", "2024-02-07", "2024-03-06");
    }

    @Test public void exactDatesAndInclusiveRanges() {
        check("2024-02-29", "2024-02-29", "2024-02-29");
        check("2024/2/29", "2024-02-29", "2024-02-29");
        check("二月二十九号", "2024-02-29", "2024-02-29");
        check("2023年12月", "2023-12-01", "2023-12-31");
        check("3月1日到5日", "2024-03-01", "2024-03-05");
        check("3月1到5号", "2024-03-01", "2024-03-05");
        check("去年3月1日到5日", "2023-03-01", "2023-03-05");
        check("上月28号至本月1号", "2024-02-28", "2024-03-01");
        check("从上周一到周五", "2024-02-26", "2024-03-01");
        check("2023-12-31 ~ 2024-01-02", "2023-12-31", "2024-01-02");
    }

    @Test public void comparisonDatesAreSeparateFromRanges() {
        String query = "本月比上月外卖多多少";
        AssistantPeriod first = AssistantPeriod.parse(query, TODAY);
        assertEquals("比外卖多多少", first.withoutTime(query));
        assertEquals(LocalDate.of(2024, 3, 1), first.start);
        assertEquals(first.previous().end, AssistantPeriod.parseSecond(query, TODAY).end);
        assertNull(AssistantPeriod.parseSecond("3月1日至5日的消费", TODAY));
        assertEquals(LocalDate.of(2023, 12, 31), AssistantPeriod.month(YearMonth.of(2024, 1)).previous().end);
        assertEquals(LocalDate.of(2024, 2, 28), AssistantPeriod.parse("本周", TODAY).previous().end);
        assertEquals(LocalDate.of(2023, 3, 6), AssistantPeriod.parse("今年", TODAY).previous().end);
        assertEquals(LocalDate.of(2024, 2, 22), AssistantPeriod.parse("最近7天", TODAY).previous().start);
    }

    @Test public void invalidInputNeverFallsBackToCurrentMonth() {
        for (String query : new String[]{"2023年2月29日", "2024-02-30", "13月", "本月32号", "3月5日到1日",
                "3月1日至4月31日", "近0天", "近零天", "最近999999999999天", "近200年", "0000-01-01"}) {
            assertThrows(query, IllegalArgumentException.class, () -> AssistantPeriod.parse(query, TODAY));
        }
    }

    private static void check(String query, String start, String end) {
        AssistantPeriod period = AssistantPeriod.parse(query, TODAY);
        assertNotNull(query, period);
        assertEquals(query, LocalDate.parse(start), period.start);
        assertEquals(query, LocalDate.parse(end), period.end);
    }
}
