package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public final class QuickMerchantTest {
    private final List<Ledger.Account> accounts = Collections.singletonList(new Ledger.Account(1, "日常", 0));

    private BookExtras book(JSONObject extras) {
        return new BookExtras(null, null, accounts, Collections.emptyList(), extras);
    }

    private static QuickPages.Template template(String id, String merchant) {
        return new QuickPages.Template(id, "咖啡", 1590, "CNY", "咖啡饮品", 1, merchant);
    }

    @Test public void legacyAliasAndLiteralMerchantStayDistinctAfterReorderAndEdit() throws Exception {
        JSONObject legacy = new JSONObject().put("id", "old").put("name", "咖啡").put("amount", 15.90)
                .put("category", "coffee").put("merchant", "luckin").put("customField", "keep");
        JSONObject archive = new JSONObject().put("quick", new JSONArray().put(legacy));
        BookExtras extras = book(archive);
        QuickPages.Template old = extras.templates().get(0);
        assertEquals("瑞幸咖啡", old.merchant);
        assertEquals("drink", old.categoryId);
        assertEquals("", old.subcategoryId);
        assertEquals("咖啡饮品", old.categoryPath());
        assertEquals("", old.appName);
        assertEquals("", old.appIcon);

        JSONArray rows = extras.templateRows(Arrays.asList(template("new", "luckin"), old, template("plain", "")));
        assertEquals("luckin", rows.getJSONObject(1).getString("merchant"));
        assertEquals("keep", rows.getJSONObject(1).getString("customField"));
        archive.put("quick", rows);
        List<QuickPages.Template> loaded = book(archive).templates();
        assertEquals("luckin", loaded.get(0).merchant);
        assertEquals("瑞幸咖啡", loaded.get(1).merchant);
        assertEquals("", loaded.get(2).merchant);

        archive.put("quick", extras.templateRows(Collections.singletonList(template("new", "瑞幸咖啡"))));
        assertEquals("瑞幸咖啡", book(archive).templates().get(0).merchant);
    }

    @Test public void childIdFollowsRenamesAndReorderingButClearsWhenOnlyParentIsSelected() throws Exception {
        String childId = "custom-0123456789abcdef0123456789abcdef";
        QuickPages.Template coffee = new QuickPages.Template("local", "每周拿铁", 1590, "CNY", "咖啡饮品", 1,
                "楼下咖啡店", "drink", "美团", "meituan", null, childId, "咖啡");
        JSONObject archive = new JSONObject();
        archive.put("quick", book(archive).templateRows(Arrays.asList(coffee, template("plain", ""))));
        assertTrue(BookExtras.rebindQuickCategory(archive, "咖啡饮品", "饮料", "drink"));
        List<QuickPages.Template> templates = book(archive).templates();
        Collections.reverse(templates);
        archive.put("quick", book(archive).templateRows(templates));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, new LedgerBackup.Snapshot(accounts, Collections.emptyList(),
                Collections.emptyList(), archive, new JSONObject(), new JSONObject(), false));
        LedgerBackup.Snapshot restored = LedgerBackup.readWithRates(
                new ByteArrayInputStream(output.toByteArray()), code -> null);
        QuickPages.Template saved = book(restored.extras).templates().get(1);
        assertEquals(childId, saved.subcategoryId);
        CategoryCatalog.Item parent = new CategoryCatalog.Item("drink", "饮料", "coffee", 0xff996644, false, true);
        CategoryCatalog.Item renamed = new CategoryCatalog.Item(childId, "现磨咖啡", "coffee", 0xff996644, false, false, "drink");
        QuickPages.TemplateCategories categories = new QuickPages.TemplateCategories(Arrays.asList(parent, renamed));
        QuickPages.Template resolved = categories.resolve(saved);
        assertEquals("饮料 · 现磨咖啡", resolved.categoryPath());
        assertEquals("楼下咖啡店", resolved.merchant);
        assertEquals("美团", resolved.appName);
        assertEquals("饮料", categories.resolve(book(restored.extras).templates().get(0)).categoryPath());
        JSONArray cleared = book(restored.extras).templateRows(Collections.singletonList(template("local", "")));
        assertFalse(cleared.getJSONObject(0).has("replicaSubcategoryId"));
    }

    @Test public void hiddenDeletedAndUnrelatedChildrenCannotBePostedByShortcut() {
        QuickPages.Template saved = new QuickPages.Template("s", "拿铁", 1590, "CNY", "咖啡饮品", 1,
                "", "drink", "", "", null, "child", "拿铁");
        CategoryCatalog.Item parent = new CategoryCatalog.Item("drink", "咖啡饮品", "coffee", 0xff996644, false, true);
        CategoryCatalog.Item hidden = new CategoryCatalog.Item("child", "拿铁", "coffee", 0xff996644, true, false, "drink");
        CategoryCatalog.Item unrelated = new CategoryCatalog.Item("child", "拿铁", "coffee", 0xff996644, false, false, "food");
        CategoryCatalog.Item replacement = new CategoryCatalog.Item("new", "拿铁", "coffee", 0xff996644, false, false, "drink");
        for (CategoryCatalog.Item item : Arrays.asList(hidden, unrelated, replacement)) {
            QuickPages.TemplateCategories catalog = new QuickPages.TemplateCategories(Arrays.asList(parent, item));
            QuickPages.Template safe = catalog.resolve(saved);
            assertEquals("咖啡饮品", safe.categoryPath());
            assertEquals("", safe.subcategory);
            assertEquals("child", safe.subcategoryId);
        }
    }

    @Test public void platformSurvivesCategoryRenameReorderAndBackupWithoutChangingMerchant() throws Exception {
        QuickPages.Template coffee = new QuickPages.Template("latte", "拿铁", 1590, "CNY", "咖啡饮品", 1,
                "瑞幸咖啡", "drink", "美团", "meituan", null);
        QuickPages.Template ticket = new QuickPages.Template("ticket", "电影票", 3990, "CNY", "娱乐", 1,
                "", "fun", "美团", "meituan", null);
        JSONObject archive = new JSONObject();
        archive.put("quick", book(archive).templateRows(Arrays.asList(coffee, ticket)));
        assertTrue(BookExtras.rebindQuickCategory(archive, "咖啡饮品", "饮料", "drink"));
        List<QuickPages.Template> templates = book(archive).templates();
        Collections.reverse(templates);
        archive.put("quick", book(archive).templateRows(templates));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, new LedgerBackup.Snapshot(accounts, Collections.emptyList(),
                Collections.emptyList(), archive, new JSONObject(), new JSONObject(), false));
        LedgerBackup.Snapshot restored = LedgerBackup.readWithRates(
                new ByteArrayInputStream(output.toByteArray()), code -> null);
        List<QuickPages.Template> saved = book(restored.extras).templates();
        assertEquals("娱乐", saved.get(0).category);
        assertEquals("", saved.get(0).merchant);
        assertEquals("饮料", saved.get(1).category);
        assertEquals("瑞幸咖啡", saved.get(1).merchant);
        for (QuickPages.Template item : saved) {
            assertEquals("美团", item.appName);
            assertEquals("meituan", item.appIcon);
        }
    }

    @Test public void clearingPlatformRemovesSavedIconAndKeepsMerchantAndCategory() throws Exception {
        String icon = "image:2681e8b3-330f-4c5e-b931-1c6976215340";
        QuickPages.Template item = new QuickPages.Template("local", "咖啡", 1590, "CNY", "咖啡饮品", 1,
                "楼下咖啡店", "drink", "外卖", icon, null);
        JSONObject archive = new JSONObject();
        archive.put("quick", book(archive).templateRows(Collections.singletonList(item)));
        assertEquals(icon, book(archive).templates().get(0).appIcon);
        JSONArray rows = book(archive).templateRows(Collections.singletonList(template("local", item.merchant)));
        assertFalse(rows.getJSONObject(0).has("appName"));
        assertFalse(rows.getJSONObject(0).has("appIcon"));
        archive.put("quick", rows);
        QuickPages.Template cleared = book(archive).templates().get(0);
        assertEquals("", cleared.appName);
        assertEquals("", cleared.appIcon);
        assertEquals(item.merchant, cleared.merchant);
        assertEquals(item.categoryId, cleared.categoryId);
    }

    @Test public void foreignCurrencyReceiptKeepsExplicitMerchantWithoutDuplicatingTheRemark() throws Exception {
        String merchant = "楼下咖啡店";
        JSONObject extras = new JSONObject();
        extras.put("quick", book(extras).templateRows(Collections.singletonList(template("local", merchant))));
        Ledger.Entry entry = new Ledger.Entry(1, -720, 1, 0, LocalDate.of(2026, 12, 12),
                "咖啡饮品", ReferenceAssets.merchantNote(merchant, ""), LocalTime.NOON, 0, -100, "USD", -720);
        assertTrue(LedgerBackup.saveReceiptMetadata(extras, entry.id, null, entry, merchant, ""));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, new LedgerBackup.Snapshot(accounts, Collections.singletonList(entry),
                Collections.emptyList(), extras, new JSONObject(), new JSONObject(), false));
        LedgerBackup.Snapshot restored = LedgerBackup.readWithRates(
                new ByteArrayInputStream(output.toByteArray()), code -> null);
        Ledger.Entry saved = restored.entries.get(0);
        assertEquals(merchant, book(restored.extras).templates().get(0).merchant);
        assertEquals(merchant, saved.note);
        assertEquals("USD", saved.currency);
        assertEquals(-100, saved.nativeCents);
        assertEquals(-720, saved.cents);
        assertEquals(-720, saved.accountCents);
        JSONObject raw = ReceiptPresentation.retained(saved, LedgerBackup.retainedTransactions(restored.extras));
        assertNotNull(raw);
        assertEquals(merchant, raw.getString("merchant"));
        assertEquals("", raw.optString("note"));
    }
}
