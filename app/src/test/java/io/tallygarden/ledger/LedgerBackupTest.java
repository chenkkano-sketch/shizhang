package io.tallygarden.ledger;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

public final class LedgerBackupTest {
    private static final String BACKUP = "{\"version\":3,\"subs\":[],"
            + "\"methods\":[{\"id\":\"shizhang-method-1\",\"name\":\"日常\",\"balance\":42.01}],"
            + "\"txns\":[{\"id\":\"shizhang-txn-1\",\"accountId\":\"shizhang-method-1\","
            + "\"type\":\"expense\",\"amount\":12.30,\"time\":\"2026-01-02T08:10:00\",\"merchant\":\"面馆\"},"
            + "{\"id\":\"shizhang-txn-2\",\"accountId\":\"shizhang-method-1\","
            + "\"type\":\"income\",\"amount\":5.06,\"time\":\"2026-01-02T09:00:00\"}],"
            + "\"_shizhang\":{\"version\":1,\"txns\":{\"shizhang-txn-1\":"
            + "{\"base\":-1230,\"native\":-1230,\"account\":-1230,\"category\":\"早餐\",\"note\":\"豆浆和面\"}}}}";

    private static LedgerBackup.Snapshot read(String json) throws IOException {
        return LedgerBackup.readWithRates(new ByteArrayInputStream(json.getBytes(UTF_8)), code -> null);
    }

    private static String write(LedgerBackup.Snapshot snapshot) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, snapshot);
        return new String(output.toByteArray(), UTF_8);
    }

    @Test public void preservesLegacyExtensionAndOriginalReceiptThroughRoundTrip() throws Exception {
        String exported = write(read(BACKUP));
        JSONObject root = new JSONObject(exported);
        assertEquals(3, root.getInt("version"));
        assertFalse(root.has("_shizhangSourceRows"));
        JSONObject extension = root.getJSONObject("_shizhang");
        assertEquals(1, extension.getInt("version"));
        assertEquals(-1230L, extension.getJSONObject("txns").getJSONObject("shizhang-txn-1").getLong("native"));
        assertEquals("面馆", root.getJSONArray("txns").getJSONObject(0).getString("merchant"));

        LedgerBackup.Snapshot restored = read(exported);
        assertEquals(1, restored.accounts.size());
        assertEquals(4201L, restored.accounts.get(0).opening);
        assertEquals(2, restored.entries.size());
        Ledger.Entry expense = restored.entries.get(0);
        assertEquals("", expense.appName);
        assertEquals("", expense.appIcon);
        assertEquals(restored.accounts.get(0).id, expense.account);
        assertEquals("早餐", expense.category);
        assertEquals("", expense.subcategory);
        assertEquals("早餐", expense.categoryPath());
        assertEquals("豆浆和面", expense.note);
        assertEquals(-1230L, expense.cents);
        assertEquals(-1230L, expense.accountCents);
        assertEquals(506L, restored.entries.get(1).cents);
    }

    @Test public void refundReferencesSurviveRenumberingAndReverseOrder() throws Exception {
        LedgerBackup.Snapshot book = read(BACKUP);
        Ledger.Entry charge = book.entries.get(0);
        Ledger.Entry cash = new Refunds(charge, Collections.emptyList()).create(500, charge.date, charge.time, "退部分");
        book.entries.add(0, new Ledger.Entry(902, cash.cents, cash.account, 0, cash.date, "退款", cash.note,
                cash.time, 0, cash.nativeCents, cash.currency, cash.accountCents, "", "", "", cash.refundOf));
        String json = write(book);
        LedgerBackup.Snapshot copy = read(json);
        Ledger.Entry refund = copy.entries.get(0);
        assertEquals("退部分", refund.note);
        assertEquals(copy.entries.get(1).id, refund.refundOf);
        assertEquals(730, new Refunds(copy.entries.get(1), copy.entries).remaining());
        LedgerBackup.Snapshot restored = read(write(copy));
        assertEquals(restored.entries.get(1).id, restored.entries.get(0).refundOf);
        JSONObject broken = new JSONObject(json);
        String key = broken.getJSONArray("txns").getJSONObject(0).getString("id");
        broken.getJSONObject("_shizhang").getJSONObject("txns").getJSONObject(key).put("refundOf", "missing");
        assertThrows(IOException.class, () -> read(broken.toString()));
    }

    @Test public void subcategoryRoundTripsSeparatelyFromParentMerchantAndRecurringLinks() throws Exception {
        JSONObject backup = new JSONObject(BACKUP);
        JSONObject txns = backup.getJSONObject("_shizhang").getJSONObject("txns");
        txns.getJSONObject("shizhang-txn-1").put("category", "餐饮").put("subcategory", "早餐 · 外卖");
        txns.put("shizhang-txn-2", new JSONObject().put("category", "工资").put("subcategory", "基本工资"));

        String exported = write(read(backup.toString()));
        JSONObject ordinary = new JSONObject(exported).getJSONArray("txns").getJSONObject(0);
        assertEquals("food", ordinary.getString("category"));
        assertFalse(ordinary.has("subId"));
        assertEquals("面馆", ordinary.getString("merchant"));
        LedgerBackup.Snapshot copy = read(exported);
        Ledger.Entry expense = copy.entries.get(0);
        assertEquals("餐饮", expense.displayCategory());
        assertEquals("早餐 · 外卖", expense.subcategory);
        assertEquals("餐饮 · 早餐 · 外卖", expense.categoryPath());
        assertEquals("豆浆和面", expense.note);
        assertEquals("工资 · 基本工资", copy.entries.get(1).categoryPath());

        copy.entries.set(0, new Ledger.Entry(expense.id, expense.cents, expense.account, expense.rule, expense.date,
                expense.category, expense.note, expense.time));
        LedgerBackup.Snapshot cleared = read(write(copy));
        assertEquals("餐饮", cleared.entries.get(0).categoryPath());
        assertEquals("", cleared.entries.get(0).subcategory);
        assertEquals("工资 · 基本工资", cleared.entries.get(1).categoryPath());
    }

    @Test public void rejectsInvalidSubcategoryLabels() throws Exception {
        JSONObject backup = new JSONObject(BACKUP);
        JSONObject metadata = backup.getJSONObject("_shizhang").getJSONObject("txns").getJSONObject("shizhang-txn-1");
        for (Object value : new Object[]{42, "  ", "早\n餐", "1234567890123456789012345"}) {
            metadata.put("subcategory", value);
            assertThrows(IOException.class, () -> read(backup.toString()));
        }
    }

    @Test public void platformIconIsIndependentOfMerchantCategoryAndNote() throws Exception {
        JSONObject backup = new JSONObject(BACKUP);
        JSONObject metadata = backup.getJSONObject("_shizhang").getJSONObject("txns").getJSONObject("shizhang-txn-1");
        metadata.put("appName", "美团").put("appIcon", "meituan");
        backup.getJSONArray("txns").getJSONObject(0).put("note", "豆浆和面");
        LedgerBackup.Snapshot copy = read(write(read(backup.toString())));
        Ledger.Entry order = copy.entries.get(0);
        assertEquals("美团", order.appName);
        assertEquals("meituan", order.appIcon);
        assertEquals("早餐", order.category);
        assertEquals("豆浆和面", order.note);
        JSONObject raw = ReceiptPresentation.retained(order, LedgerBackup.retainedTransactions(copy.extras));
        assertEquals("面馆", raw.getString("merchant"));
        assertEquals("豆浆和面", raw.getString("note"));
        assertEquals("", copy.entries.get(1).appName);
        assertEquals("", copy.entries.get(1).appIcon);

        metadata.put("appIcon", "content://invalid/photo");
        assertThrows(IOException.class, () -> read(backup.toString()));
        metadata.remove("appIcon");
        assertThrows(IOException.class, () -> read(backup.toString()));
    }

    @Test public void platformAloneDoesNotTurnARemarkIntoAMerchant() throws Exception {
        JSONObject backup = new JSONObject(BACKUP);
        JSONObject metadata = backup.getJSONObject("_shizhang").getJSONObject("txns").getJSONObject("shizhang-txn-1");
        metadata.put("appName", "美团").put("appIcon", "meituan").put("note", "淘宝");
        JSONObject row = backup.getJSONArray("txns").getJSONObject(0);
        row.remove("merchant");
        row.put("note", "淘宝");
        LedgerBackup.Snapshot copy = read(write(read(backup.toString())));
        Ledger.Entry entry = copy.entries.get(0);
        for (JSONObject rows : new JSONObject[]{null, LedgerBackup.retainedTransactions(copy.extras)}) {
            ReceiptPresentation receipt = ReceiptPresentation.from(null, entry, rows);
            assertEquals("", receipt.merchant);
            assertEquals("淘宝", receipt.remark);
        }
        Ledger.Entry cleared = new Ledger.Entry(entry.id, entry.cents, entry.account, entry.rule, entry.date,
                entry.category, entry.note, entry.time);
        JSONObject extras = new JSONObject();
        LedgerBackup.saveReceiptMetadata(extras, entry.id, entry, cleared, "", entry.note);
        ReceiptPresentation receipt = ReceiptPresentation.from(null, cleared, LedgerBackup.retainedTransactions(extras));
        assertEquals("", receipt.merchant);
        assertEquals("淘宝", receipt.remark);
        metadata.put("note", "");
        row.remove("note");
        Ledger.Entry empty = read(backup.toString()).entries.get(0);
        assertEquals("美团", ReceiptPresentation.from(null, empty, null).title);
    }

    @Test public void walletFaceCanBeChangedAndClearedWithoutLosingOtherCardFields() throws Exception {
        JSONObject original = new JSONObject(BACKUP);
        original.getJSONArray("methods").getJSONObject(0).put("face", "cmb_classic").put("mark", "visa")
                .put("region", "HK").put("limit", 5000).put("dueDay", 18).put("custom", "保留");
        LedgerBackup.Snapshot snapshot = read(original.toString());
        assertEquals("cmb_classic", snapshot.accounts.get(0).cardTerms.face);

        for (String face : new String[]{"plain", null}) {
            Ledger.Account card = snapshot.accounts.get(0);
            Ledger.CardTerms old = card.cardTerms;
            Ledger.CardTerms changed = new Ledger.CardTerms(old.mark, old.region, old.limit, old.dueDay, face);
            snapshot.accounts.set(0, new Ledger.Account(card.id, card.name, card.opening, card.type, card.suffix,
                    card.currency, card.icon, card.color, card.trackBalance, card.colorEnd, card.darkText, changed));
            String exported = write(snapshot);
            JSONObject row = new JSONObject(exported).getJSONArray("methods").getJSONObject(0);
            assertEquals("保留", row.getString("custom"));
            if (face == null) assertFalse(row.has("face"));
            snapshot = read(exported);
            Ledger.CardTerms restored = snapshot.accounts.get(0).cardTerms;
            assertEquals(face, restored.face);
            assertEquals("visa", restored.mark);
            assertEquals("HK", restored.region);
            assertEquals(Long.valueOf(500000), restored.limit);
            assertEquals(Integer.valueOf(18), restored.dueDay);
        }
    }

    @Test public void walletFaceWorksWithoutCreditTermsOrAnOriginalRow() throws Exception {
        LedgerBackup.Snapshot snapshot = read(BACKUP);
        assertNull(snapshot.accounts.get(0).cardTerms.face);
        Ledger.CardTerms face = new Ledger.CardTerms(null, null, null, null, "wechat");
        assertFalse(face.isEmpty());
        snapshot.accounts.add(new Ledger.Account(2, "零钱", 0, "钱包", "", "CNY", "微信", 0, true, null, null, face));
        String exported = write(snapshot);
        assertFalse(new JSONObject(exported).getJSONArray("methods").getJSONObject(0).has("face"));
        Ledger.CardTerms restored = read(exported).accounts.get(1).cardTerms;
        assertEquals("wechat", restored.face);
        assertNull(restored.mark);
    }

    @Test public void decorationsCanBeSetChangedAndClearedIndependentlyOfTheLegacyMark() throws Exception {
        JSONObject original = new JSONObject(BACKUP);
        original.getJSONArray("methods").getJSONObject(0).put("face", "cmb_classic").put("mark", "visa")
                .put("region", "HK").put("limit", 5000).put("dueDay", 18);
        LedgerBackup.Snapshot snapshot = read(original.toString());
        assertNull(snapshot.accounts.get(0).cardTerms.chip);
        assertNull(snapshot.accounts.get(0).cardTerms.network);
        String[][] choices = {{"gold", "unionpay"}, {"silver", "visa"}, {null, "mastercard"},
                {"rose", "jcb"}, {"black", null}, {"gold", "amex"}, {null, null}};
        for (String[] choice : choices) {
            Ledger.Account card = snapshot.accounts.get(0);
            Ledger.CardTerms old = card.cardTerms;
            Ledger.CardTerms changed = new Ledger.CardTerms(old.mark, old.region, old.limit, old.dueDay, old.face,
                    choice[0], choice[1]);
            snapshot.accounts.set(0, new Ledger.Account(card.id, card.name, card.opening, card.type, card.suffix,
                    card.currency, card.icon, card.color, card.trackBalance, card.colorEnd, card.darkText, changed));
            String exported = write(snapshot);
            JSONObject root = new JSONObject(exported);
            assertEquals(3, root.getInt("version"));
            JSONObject row = root.getJSONArray("methods").getJSONObject(0);
            assertEquals(choice[0] != null, row.has("chip"));
            assertEquals(choice[1] != null, row.has("network"));
            snapshot = read(exported);
            Ledger.CardTerms restored = snapshot.accounts.get(0).cardTerms;
            assertEquals(choice[0], restored.chip);
            assertEquals(choice[1], restored.network);
            assertEquals("visa", restored.mark);
            assertEquals("cmb_classic", restored.face);
            assertEquals("HK", restored.region);
            assertEquals(Long.valueOf(500000), restored.limit);
            assertEquals(Integer.valueOf(18), restored.dueDay);
        }
    }

    @Test public void decorationsWorkWithoutOtherCardFieldsAndDoNotLeakToOtherAccounts() throws Exception {
        LedgerBackup.Snapshot snapshot = read(BACKUP);
        Ledger.CardTerms chip = new Ledger.CardTerms(null, null, null, null, null, "rose", null);
        Ledger.CardTerms network = new Ledger.CardTerms(null, null, null, null, null, null, "jcb");
        assertFalse(chip.isEmpty());
        assertFalse(network.isEmpty());
        snapshot.accounts.add(new Ledger.Account(2, "零钱", 0, "钱包", "", "CNY", "", 0, true, null, null, chip));
        snapshot.accounts.add(new Ledger.Account(3, "旅行", 0, "钱包", "", "CNY", "", 0, true, null, null, network));
        LedgerBackup.Snapshot restored = read(write(snapshot));
        assertNull(restored.accounts.get(0).cardTerms.chip);
        assertNull(restored.accounts.get(0).cardTerms.network);
        assertEquals("rose", restored.accounts.get(1).cardTerms.chip);
        assertNull(restored.accounts.get(1).cardTerms.network);
        assertNull(restored.accounts.get(2).cardTerms.chip);
        assertEquals("jcb", restored.accounts.get(2).cardTerms.network);
        assertNull(restored.accounts.get(2).cardTerms.mark);
    }

    @Test public void customTitleDoesNotRenameAccountAndClearingRemovesItFromRetainedJson() throws Exception {
        LedgerBackup.Snapshot snapshot = read(BACKUP);
        String name = snapshot.accounts.get(0).name;
        assertEquals(name, snapshot.accounts.get(0).cardTerms.displayTitle(name));
        for (String value : new String[]{"  招商银行  ", "江南 · 家庭备用金", "  "}) {
            Ledger.Account account = snapshot.accounts.get(0);
            Ledger.CardTerms terms = new Ledger.CardTerms(null, null, null, null, null, null, null, value);
            boolean reset = value.trim().isEmpty();
            assertEquals(reset, terms.isEmpty());
            snapshot.accounts.set(0, new Ledger.Account(account.id, account.name, account.opening, account.type,
                    account.suffix, account.currency, account.icon, account.color, account.trackBalance,
                    account.colorEnd, account.darkText, terms));
            String json = write(snapshot);
            assertEquals(!reset, new JSONObject(json).getJSONArray("methods").getJSONObject(0).has("cardTitle"));
            snapshot = read(json);
            Ledger.Account restored = snapshot.accounts.get(0);
            assertEquals(name, restored.name);
            assertEquals(reset ? name : value.trim(), restored.cardTerms.displayTitle(name));
        }
        assertNull(Ledger.CardTerms.cleanTitle("一行\n两行"));
        assertNull(Ledger.CardTerms.cleanTitle("12345678901234567890123456789012345678901"));
    }

    @Test public void unknownDecorationsRemainInTheBackupWithoutBeingDisplayed() throws Exception {
        JSONObject original = new JSONObject(BACKUP);
        original.getJSONArray("methods").getJSONObject(0).put("chip", "future-metal").put("network", "future-card");
        LedgerBackup.Snapshot snapshot = read(original.toString());
        assertNull(snapshot.accounts.get(0).cardTerms.chip);
        assertNull(snapshot.accounts.get(0).cardTerms.network);
        JSONObject row = new JSONObject(write(snapshot)).getJSONArray("methods").getJSONObject(0);
        assertEquals("future-metal", row.getString("chip"));
        assertEquals("future-card", row.getString("network"));
    }

    @Test public void preservesWalletOrderAndAccountLinksAfterReordering() throws Exception {
        JSONObject original = new JSONObject(BACKUP);
        original.getJSONArray("methods").put(new JSONObject().put("id", "travel").put("name", "旅行"));
        original.getJSONArray("subs").put(new JSONObject().put("id", "train").put("name", "通勤")
                .put("methodId", "travel").put("amount", 60).put("anchor", "2026-01-02")
                .put("cycle", new JSONObject().put("unit", "month")));
        original.getJSONArray("txns").put(new JSONObject().put("id", "move").put("type", "transfer")
                .put("accountId", "shizhang-method-1").put("toAccountId", "travel")
                .put("amount", 20).put("time", "2026-01-02T10:00:00"));
        original.getJSONObject("_shizhang").getJSONObject("txns").put("move",
                new JSONObject().put("subcategory", "早餐"));
        LedgerBackup.Snapshot snapshot = read(original.toString());
        Collections.swap(snapshot.accounts, 0, 1);

        String exported = write(snapshot);
        JSONObject root = new JSONObject(exported);
        assertEquals("travel", root.getJSONArray("methods").getJSONObject(0).getString("id"));
        assertEquals("shizhang-method-1", root.getJSONArray("methods").getJSONObject(1).getString("id"));
        LedgerBackup.Snapshot restored = read(exported);
        Ledger.Account travel = restored.accounts.get(0);
        Ledger.Account daily = restored.accounts.get(1);
        assertEquals("旅行", travel.name);
        assertFalse(travel.trackBalance);
        assertEquals("日常", daily.name);
        assertEquals(4201L, daily.opening);
        assertEquals(travel.id, restored.rules.get(0).account);
        assertEquals(daily.id, restored.entries.get(0).account);
        assertEquals(daily.id, restored.entries.get(2).account);
        assertEquals(-2000L, restored.entries.get(2).accountCents);
        assertEquals(travel.id, restored.entries.get(3).account);
        assertEquals(2000L, restored.entries.get(3).accountCents);
        assertEquals(restored.entries.get(2).transfer, restored.entries.get(3).transfer);
        assertEquals("", restored.entries.get(2).subcategory);
        assertEquals("", restored.entries.get(3).subcategory);
    }

    @Test public void readsEarlierVersionsWithoutExtension() throws Exception {
        JSONObject legacy = new JSONObject(BACKUP);
        legacy.remove("_shizhang");
        for (int version = 1; version <= 2; version++) {
            legacy.put("version", version);
            LedgerBackup.Snapshot restored = read(write(read(legacy.toString())));
            assertEquals(-1230L, restored.entries.get(0).cents);
            assertEquals(506L, restored.entries.get(1).cents);
            assertEquals("", restored.entries.get(0).subcategory);
            assertEquals("", restored.entries.get(1).subcategory);
        }
    }

    @Test public void independentBackupsMayReuseAccountAndTransactionIds() throws Exception {
        LedgerBackup.Snapshot first = read(BACKUP);
        LedgerBackup.Snapshot second = read(BACKUP.replace("日常", "旅行")
                .replace("面馆", "茶馆").replace("5.06", "9.87"));
        String firstJson = write(first);
        String secondJson = write(second);
        LedgerBackup.Snapshot restoredFirst = read(firstJson);
        LedgerBackup.Snapshot restoredSecond = read(secondJson);
        assertEquals("日常", restoredFirst.accounts.get(0).name);
        assertEquals("旅行", restoredSecond.accounts.get(0).name);
        assertEquals(506L, restoredFirst.entries.get(1).cents);
        assertEquals(987L, restoredSecond.entries.get(1).cents);
        assertEquals("面馆", new JSONObject(firstJson).getJSONArray("txns").getJSONObject(0).getString("merchant"));
        assertEquals("茶馆", new JSONObject(secondJson).getJSONArray("txns").getJSONObject(0).getString("merchant"));
    }

    @Test public void rejectsTruncatedFilesUnknownVersionsAndDuplicateIdsWithinOneFile() {
        assertThrows(IOException.class, () -> read(BACKUP.substring(0, BACKUP.length() - 1)));
        assertThrows(IOException.class, () -> read(BACKUP.replace("\"version\":3", "\"version\":4")));
        assertThrows(IOException.class, () -> read(BACKUP.replace("\"version\":1", "\"version\":2")));
        assertThrows(IOException.class, () -> read(BACKUP.replace("shizhang-txn-2", "shizhang-txn-1")));
    }
}
