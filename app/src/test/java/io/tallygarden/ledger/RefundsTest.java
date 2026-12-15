package io.tallygarden.ledger;

import org.junit.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public final class RefundsTest {
    private static final LocalDate DAY = LocalDate.of(2026, 1, 15);
    private static final LocalTime TIME = LocalTime.of(15, 24);
    private static final Ledger.Entry BILL = new Ledger.Entry(41, -12620, 1, 0, DAY, "购物", "超市", TIME);
    private static final Ledger.Entry FOREIGN = new Ledger.Entry(52, -7, 2, 5, DAY, "订阅", "工具", TIME,
            0, -3, "HKD", -5, "应用", "asset", "");

    private static Ledger.Entry withId(long id, Ledger.Entry credit) {
        return new Ledger.Entry(id, credit.cents, credit.account, credit.rule, credit.date, credit.category,
                credit.note, credit.time, credit.transfer, credit.nativeCents, credit.currency, credit.accountCents,
                credit.appName, credit.appIcon, credit.subcategory, credit.refundOf);
    }

    @Test public void partialThenFullThenUndoAndRepost() throws IOException {
        Refunds start = new Refunds(BILL, Collections.emptyList());
        assertEquals("未退款", start.status());
        Ledger.Entry part = withId(44, start.create(2620, DAY, TIME, "退牛奶"));
        assertEquals(41, part.refundOf);
        assertEquals("退款", part.category);
        assertEquals("退牛奶", part.note);
        assertEquals(BILL.account, part.account);
        assertEquals(2620, part.accountCents);
        assertEquals(0, part.rule);
        Refunds afterPart = new Refunds(BILL, Arrays.asList(part, BILL));
        assertEquals("部分退款", afterPart.status());
        assertEquals(10000, afterPart.remaining());
        assertEquals(1, afterPart.history.size());
        Ledger.Entry rest = withId(45, afterPart.create(10000, DAY.plusDays(2), TIME, ""));
        List<Ledger.Entry> entries = Arrays.asList(rest, part, BILL);
        Refunds.validateLinks(entries);
        Refunds all = new Refunds(BILL, entries);
        assertEquals(0, all.remaining());
        assertEquals("全额退款", all.status());
        assertThrows(IllegalArgumentException.class, () -> all.create(1, DAY, TIME, ""));
        assertTrue(Refunds.deletionMessage(BILL, entries).contains("2 笔退款"));
        Refunds afterUndoFirst = new Refunds(BILL, Collections.singletonList(rest));
        assertEquals(2620, afterUndoFirst.remaining());
        Ledger.Entry replacement = withId(46, afterUndoFirst.create(2620, DAY.plusDays(3), TIME, ""));
        Refunds.validateLinks(Arrays.asList(replacement, rest, BILL));
    }

    @Test public void refundOnlyEligibleForExpensesAndValidAmountsAndDates() {
        assertFalse(Refunds.eligible(null));
        assertFalse(Refunds.eligible(new Ledger.Entry(0, -7, 1, 0, DAY, "餐饮", "")));
        assertFalse(Refunds.eligible(new Ledger.Entry(2, 10, 1, 0, DAY, "工资", "")));
        assertFalse(Refunds.eligible(new Ledger.Entry(3, -10, 1, 0, DAY, "转账", "", TIME, 2)));
        assertTrue(Refunds.eligible(FOREIGN));
        Refunds start = new Refunds(BILL, Collections.emptyList());
        for (long value : new long[]{0, -1, 12621, Long.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> start.create(value, DAY, TIME, ""));
        }
        assertThrows(IllegalArgumentException.class, () -> start.create(1, DAY.minusDays(1), TIME, ""));
        assertFalse(Refunds.eligible(withId(45, start.create(10, DAY, TIME, ""))));
    }

    @Test public void separateCurrencyTotalsReconcileAfterSeveralPartialRefunds() throws IOException {
        Ledger.Entry one = withId(55, new Refunds(FOREIGN, Collections.emptyList()).create(1, DAY, TIME, ""));
        Ledger.Entry two = withId(62, new Refunds(FOREIGN, Collections.singletonList(one)).create(1, DAY, TIME, ""));
        Ledger.Entry three = withId(63, new Refunds(FOREIGN, Arrays.asList(two, one)).create(1, DAY, TIME, ""));
        assertEquals("HKD", three.currency);
        assertEquals(0, three.rule);
        assertEquals(FOREIGN.appName, three.appName);
        assertEquals(7, one.cents + two.cents + three.cents);
        assertEquals(5, one.accountCents + two.accountCents + three.accountCents);
        List<Ledger.Entry> entries = Arrays.asList(three, two, BILL, one, FOREIGN);
        Refunds.validateLinks(entries);
        Map<Long, Long> converted = Refunds.revalue(entries, FOREIGN.account, cny -> Math.round(cny * .25));
        assertEquals(4, converted.size());
        assertEquals(-2, converted.get(FOREIGN.id).longValue());
        assertEquals(0, converted.values().stream().mapToLong(v -> v).sum());
        assertEquals(2, Refunds.share(5, 1, 2));
        assertEquals(20_000_000_000L, Refunds.share(40_000_000_000L, 35_000_000_000L, 70_000_000_000L));
    }

    @Test public void rejectOrphanDuplicateMismatchedOrIncompleteCredits() {
        Ledger.Entry credit = withId(45, new Refunds(BILL, Collections.emptyList()).create(12620, DAY, TIME, ""));
        assertThrows(IOException.class, () -> Refunds.validateLinks(Collections.singletonList(credit)));
        assertThrows(IOException.class, () -> Refunds.validateLinks(Arrays.asList(BILL, credit, withId(46, credit))));
        for (int i = 0; i < 6; i++) {
            Ledger.Entry wrong = new Ledger.Entry(46, i == 0 ? 12000 : 12620, i == 1 ? 5 : BILL.account, i == 2 ? 8 : 0,
                    i == 3 ? DAY.minusDays(1) : DAY, "退款", "", TIME, 0, 12620, i == 4 ? "EUR" : "CNY",
                    i == 5 ? 12621 : 12620, "", "", "", BILL.id);
            assertThrows(IOException.class, () -> Refunds.validateLinks(Arrays.asList(BILL, wrong)));
        }
    }
}
