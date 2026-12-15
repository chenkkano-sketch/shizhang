package io.tallygarden.ledger;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class DemoDataTest {
    private static LedgerBackup.Snapshot sample(LocalDate today, LocalTime now) throws IOException {
        Path asset = Paths.get("src/main/assets/demo-ledger.json");
        if (!Files.isRegularFile(asset)) asset = Paths.get("app").resolve(asset);
        String json = DemoData.forDate(new String(Files.readAllBytes(asset), UTF_8), today, now);
        return LedgerBackup.readWithRates(new ByteArrayInputStream(json.getBytes(UTF_8)), code -> null);
    }

    @Test public void dailyExamplesCoverTheLastFiveMonthsAndTodayWithoutFutureTransactions() throws Exception {
        LocalTime early = LocalTime.of(0, 2);
        for (String day : new String[]{"2026-12-12", "2027-01-01", "2027-02-28", "2028-02-29", "2028-03-31"}) {
            LocalDate today = LocalDate.parse(day);
            LedgerBackup.Snapshot book = sample(today, early);
            Set<LocalDate> dates = new HashSet<>();
            Set<String> categories = new HashSet<>();
            long income = 0, expenses = 0;
            for (Ledger.Entry entry : book.entries) {
                assertFalse(entry.date.isAfter(today));
                dates.add(entry.date);
                if (!entry.date.equals(today)) continue;
                assertFalse(entry.time.isAfter(early));
                categories.add(entry.categoryPath());
                if (entry.cents > 0) income += entry.cents;
                else expenses -= entry.cents;
            }
            for (LocalDate date = today.withDayOfMonth(1).minusMonths(5); !date.isAfter(today); date = date.plusDays(1)) {
                assertTrue("Missing example on " + date, dates.contains(date));
            }
            assertEquals(17860, expenses);
            assertEquals(35800, income);
            assertTrue(categories.contains("购物 · 超市"));
            assertTrue(categories.contains("兼职 · 项目"));
            assertTrue(categories.contains("餐饮 · 外卖"));
        }
    }

    @Test public void walletShowcasesDesignsWithAndWithoutDecorationsAndKeepsLinkedAccounts() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 31);
        LedgerBackup.Snapshot book = sample(today, LocalTime.NOON);
        assertTrue(book.demo);
        Ledger.Account first = book.accounts.get(0);
        assertEquals("日常开支", first.name);
        assertEquals(CardFace.LANDSCAPE, CardFace.of(first));
        assertEquals("gold", first.cardTerms.chip);
        assertEquals("unionpay", first.cardTerms.network);
        Ledger.Account credit = book.accounts.get(1);
        assertEquals(CardFace.PEONY, CardFace.of(credit));
        assertEquals("silver", credit.cardTerms.chip);
        assertEquals("mastercard", credit.cardTerms.network);
        Set<Long> ids = new HashSet<>();
        Set<CardFace> designs = new HashSet<>();
        for (Ledger.Account account : book.accounts) {
            ids.add(account.id);
            assertTrue(designs.add(CardFace.of(account)));
            long balance = Ledger.accountBalance(account, book.entries, today);
            if (account.isCredit()) assertTrue(balance < 0 && -balance <= account.cardTerms.limit);
            else if (account.trackBalance) assertTrue(account.name, balance > 0);
        }
        assertTrue(designs.contains(CardFace.ALIPAY));
        assertTrue(designs.contains(CardFace.WECHAT));
        assertTrue(designs.contains(CardFace.PREFERRED));
        assertNull(book.accounts.get(5).cardTerms.network);
        assertNull(book.accounts.get(5).cardTerms.chip);
        for (Ledger.Rule rule : book.rules) assertTrue(ids.contains(rule.account));
        for (Ledger.Entry entry : book.entries) assertTrue(ids.contains(entry.account));
    }
}
