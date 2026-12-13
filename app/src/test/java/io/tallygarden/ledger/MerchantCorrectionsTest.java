package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

import io.tallygarden.ledger.MerchantCorrections.Rule;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class MerchantCorrectionsTest {
    private static final String SHOP = "茶语(北门店)";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 12);
    private static final CategoryCatalog.Item DRINK = category("drink", "咖啡饮品", false);
    private static final Ledger.Account FOREIGN = new Ledger.Account(1, "日常", 0, "", "", "USD", "", 0, true);

    private static CategoryCatalog.Item category(String id, String name, boolean hidden) {
        return new CategoryCatalog.Item(id, name, "coffee", 0xff9c6a50, hidden, true);
    }

    private static Ledger.Entry entry(long cents, long rule, long transfer) {
        return new Ledger.Entry(5, cents, 1, rule, DAY, DRINK.name, "少冰", LocalTime.NOON, transfer);
    }

    @Test public void quickExpenseNeedsTwoDistinctPreviousPurchasesInThisLedger() throws Exception {
        Ledger.Entry first = new Ledger.Entry(1, -320, 1, 0, DAY, DRINK.name, "旧备注");
        Ledger.Entry second = entry(-1500, 0, 0);
        JSONObject extras = new JSONObject();
        LedgerBackup.saveReceiptMetadata(extras, first.id, null, first, "茶 语（北门店）", "旧备注");
        LedgerBackup.saveReceiptMetadata(extras, second.id, null, second, SHOP, "少冰");
        JSONObject rows = LedgerBackup.retainedTransactions(extras);
        List<Ledger.Entry> both = Arrays.asList(first, second);
        assertTrue(MerchantCorrections.hasHistory(both, rows, SHOP));
        assertFalse(MerchantCorrections.hasHistory(both, rows, "茶语(南门店)"));
        assertFalse(MerchantCorrections.hasHistory(both, rows, ""));
        assertFalse(MerchantCorrections.hasHistory(both, null, SHOP));
        assertFalse(MerchantCorrections.hasHistory(singletonList(first), rows, SHOP));
        assertFalse(MerchantCorrections.hasHistory(Arrays.asList(first, first), rows, SHOP));
        for (Ledger.Entry other : Arrays.asList(entry(100, 0, 0), entry(0, 0, 0),
                entry(-100, 1, 0), entry(-100, 0, 1),
                new Ledger.Entry(5, -100, 1, 0, DAY, DRINK.name, "改过的流水"),
                new Ledger.Entry(6, -100, 1, 0, DAY, DRINK.name, SHOP))) {
            assertFalse(MerchantCorrections.hasHistory(Arrays.asList(first, other), rows, SHOP));
        }
        LedgerBackup.saveReceiptMetadata(extras, second.id, second, second, "茶语(南门店)", "少冰");
        assertFalse(MerchantCorrections.hasHistory(both, rows, SHOP));
    }

    @Test public void normalizesOcrSpacingAndFullWidthTextButKeepsBranchesAndPunctuation() {
        assertEquals(SHOP, MerchantCorrections.key(" 茶  语 （ 北 门 店 ）　"));
        assertEquals("coffee republic", MerchantCorrections.key("Ｃoffee   REPUBLIC"));
        assertEquals("春熹·老北京", MerchantCorrections.key("春 熹 · 老 北 京"));
        assertNotEquals(MerchantCorrections.key(SHOP), MerchantCorrections.key("茶语（南门店）"));
        assertNotEquals(MerchantCorrections.key("甲·乙"), MerchantCorrections.key("甲乙"));
    }

    @Test public void learnsOnlyOrdinaryExpensesWithAnExplicitMerchant() {
        List<CategoryCatalog.Item> categories = singletonList(DRINK);
        assertNull(MerchantCorrections.expense(entry(2620, 0, 0), SHOP, categories));
        assertNull(MerchantCorrections.expense(entry(0, 0, 0), SHOP, categories));
        assertNull(MerchantCorrections.expense(entry(-2620, 0, 7), SHOP, categories));
        assertNull(MerchantCorrections.expense(entry(-2620, 8, 0), SHOP, categories));
        assertNull(MerchantCorrections.expense(entry(-2620, 0, 0), null, categories));
        assertNull(MerchantCorrections.expense(entry(-2620, 0, 0), " \t　", categories));
    }

    @Test public void storesOnlyMerchantCategoryIdAndAccountId() throws Exception {
        Rule rule = MerchantCorrections.expense(entry(-2620, 0, 0), " " + SHOP + " ", singletonList(DRINK));
        assertNotNull(rule);
        JSONObject row = rule.json();
        assertEquals(3, row.length());
        assertEquals(SHOP, row.getString("merchant"));
        assertEquals("drink", row.getString("category"));
        assertEquals(1, row.getLong("account"));
    }

    @Test public void renamedDefaultsFollowIdsWhileHiddenDeletedOrForeignDefaultsAreSkipped() {
        Rule rule = new Rule(SHOP, "drink", 1);
        CategoryCatalog.Item renamed = category("drink", "下午茶", false);
        CategoryCatalog.Item replacement = category("food", DRINK.name, false);
        assertSame(renamed, rule.category(Arrays.asList(replacement, renamed)));
        assertNull(rule.category(singletonList(category("drink", "下午茶", true))));
        assertNull(rule.category(singletonList(replacement)));

        Ledger.Account other = new Ledger.Account(2, "日常", 0);
        assertEquals(1, rule.account(Arrays.asList(other, new Ledger.Account(1, "饭卡", 0))));
        assertEquals(0, rule.account(singletonList(other)));
        assertEquals(0, rule.account(Arrays.asList(FOREIGN, other)));
    }

    @Test public void categoryAndAssetCanBeLearnedIndependently() {
        CategoryCatalog.Item hidden = category("drink", DRINK.name, true);
        Rule accountOnly = MerchantCorrections.expense(entry(-2620, 0, 0), SHOP, singletonList(hidden));
        assertNotNull(accountOnly);
        assertEquals("", accountOnly.categoryId);
        assertEquals(1, accountOnly.accountId);
        Ledger.Entry foreign = new Ledger.Entry(5, -720, 1, 0, DAY, DRINK.name, "少冰",
                LocalTime.NOON, 0, -100, "USD", -100);
        Rule categoryOnly = MerchantCorrections.expense(foreign, SHOP, singletonList(DRINK));
        assertNotNull(categoryOnly);
        assertEquals("drink", categoryOnly.categoryId);
        assertEquals(0, categoryOnly.accountId);
        assertNull(MerchantCorrections.expense(foreign, SHOP, emptyList()));
    }

    @Test public void backupRemapsAccountByNameAfterWalletOrderChanges() throws Exception {
        List<Ledger.Account> wallet = Arrays.asList(new Ledger.Account(2, "饭卡", 0), new Ledger.Account(1, "日常", 0));
        JSONArray rows = MerchantCorrections.backup(singletonList(new Rule(SHOP, "drink", 1)), wallet);
        assertEquals("日常", rows.getJSONObject(0).getString("account"));
        JSONObject settings = new JSONObject().put(MerchantCorrections.BACKUP, rows);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, new LedgerBackup.Snapshot(wallet, emptyList(), emptyList(),
                new JSONObject(), settings, new JSONObject(), false));
        LedgerBackup.Snapshot snapshot = LedgerBackup.readWithRates(
                new ByteArrayInputStream(output.toByteArray()), code -> null);
        List<Rule> restored = MerchantCorrections.restore(
                snapshot.settings.getJSONArray(MerchantCorrections.BACKUP), snapshot.accounts);
        assertEquals(1, restored.size());
        Rule rule = restored.get(0);
        assertEquals(SHOP, rule.merchant);
        assertEquals("drink", rule.categoryId);
        assertEquals("日常", snapshot.accounts.get(1).name);
        assertEquals(2, rule.account(snapshot.accounts));
    }

    @Test public void missingOrForeignWalletIsDistinctFromExplicitlyUnassigned() throws Exception {
        List<Ledger.Account> wallet = singletonList(new Ledger.Account(1, "日常", 0));
        JSONArray rows = MerchantCorrections.backup(singletonList(new Rule(SHOP, "drink", 1)), wallet);
        Rule missing = MerchantCorrections.restore(rows, singletonList(new Ledger.Account(1, "其他", 0))).get(0);
        assertEquals("drink", missing.categoryId);
        assertEquals(0, missing.accountId);
        assertEquals(0, MerchantCorrections.restore(rows, singletonList(FOREIGN)).get(0).accountId);

        Rule unassigned = new Rule(SHOP, "drink", Ledger.UNASSIGNED_ACCOUNT);
        JSONArray unassignedRows = MerchantCorrections.backup(singletonList(unassigned), wallet);
        assertEquals(Ledger.UNASSIGNED_ACCOUNT, MerchantCorrections.restore(unassignedRows, wallet).get(0).account(wallet));
        assertTrue(MerchantCorrections.restore(null, wallet).isEmpty());
    }
}
