package io.tallygarden.ledger;

import org.junit.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.tallygarden.ledger.WalletTotals.Metric.*;
import static org.junit.Assert.*;

public class WalletTotalsTest {
    private static Ledger.Account account(int id, String currency, boolean tracked) {
        return new Ledger.Account(id, "账户" + id, 0, id == 2 ? "信用卡" : "储蓄卡", "", currency,
                "", 0, tracked, null, null, new Ledger.CardTerms(null, null, 900000L, 22));
    }

    private static DebtPages.Debt loan(String currency, long total, long paid) {
        return new DebtPages.Debt(1, "车贷", "LOAN", currency, "", "", total, paid, 0, 0, null, null);
    }

    @Test public void cyclesInOrderAndRestoresAValidMetric() {
        assertSame(ASSETS, NET.next());
        assertSame(LIABILITIES, ASSETS.next());
        assertSame(NET, LIABILITIES.next());
        assertSame(NET, restore(""));
        assertSame(NET, restore("FUTURE"));
        assertSame(LIABILITIES, restore(LIABILITIES.name()));
    }

    @Test public void debtsIncludeOverdraftsAndOnlyTheUnpaidPartOfStandaloneLoans() {
        List<Ledger.Account> accounts = Arrays.asList(account(1,"CNY", true), account(2,"USD", true),
                account(3,"CNY", true), account(4,"USD", false), account(5,"USD", true));
        Map<Long, Long> balances = new HashMap<>();
        balances.put(1L, 100000L);
        balances.put(2L, -5000L);
        balances.put(3L, -100L);
        balances.put(4L, 90000000L);
        balances.put(5L, 150L);
        WalletTotals totals = new WalletTotals(accounts, balances, Arrays.asList(
                loan("USD", 12000, 500), loan("CNY", 20, 20), loan("CNY", 10, 12)),
                code -> "USD".equals(code) ? new BigDecimal("7.15") : BigDecimal.ONE);
        assertEquals(101072L, totals.value(ASSETS));
        assertEquals(118075L, totals.value(LIABILITIES));
        assertEquals(-17003L, totals.value(NET));
        assertEquals(0, totals.missing(NET));
    }

    @Test public void roundsOncePerSideAndReportsMissingRatesOnlyForAffectedTotals() {
        Map<Long, Long> balances = new HashMap<>();
        balances.put(1L, 1L);
        balances.put(2L, 1L);
        balances.put(3L, 250L);
        balances.put(4L, -700L);
        WalletTotals totals = new WalletTotals(Arrays.asList(account(1,"GBP", true), account(2,"GBP", true),
                account(3,"ETH", true), account(4,"BTC", true), account(5,"BTC", false)), balances,
                Arrays.asList(loan("ETH",10,0), loan("ETH",10,10), loan("GBP",1,0)),
                code -> "GBP".equals(code) ? new BigDecimal("9.49") : null);
        assertEquals(19, totals.value(ASSETS));
        assertEquals(9, totals.value(LIABILITIES));
        assertEquals(10, totals.value(NET));
        assertEquals(1, totals.missing(ASSETS));
        assertEquals(2, totals.missing(LIABILITIES));
        assertEquals(3, totals.missing(NET));
    }

    @Test public void emptyWalletHasNoDebtAndNoAssets() {
        WalletTotals empty = new WalletTotals(Collections.emptyList(), Collections.emptyMap(),
                Collections.emptyList(), ignored -> null);
        for (WalletTotals.Metric metric : WalletTotals.Metric.values()) {
            assertEquals(0, empty.value(metric));
            assertEquals(0, empty.missing(metric));
        }
    }
}
