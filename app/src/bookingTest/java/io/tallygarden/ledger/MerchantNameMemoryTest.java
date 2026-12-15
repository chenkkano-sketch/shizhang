package io.tallygarden.ledger;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;

import io.tallygarden.ledger.MerchantNames.Change;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "zh-rCN")
public class MerchantNameMemoryTest {
    private Ledger ledger;
    private SQLiteDatabase db;
    private Application app;
    private long account;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        ledger = new Ledger(app, false);
        db = ledger.getWritableDatabase();
        account = ledger.accounts().get(0).id;
    }

    @After public void close() { ledger.close(); }

    private Ledger.Entry draft(long id, String name) {
        return new Ledger.Entry(id, -2980, account, 0, LocalDate.now(), "餐饮", name);
    }

    @Test public void nameEditedAfterSavingCanTeachOrUndoOnlyForRecognizedReceipts() {
        ledger.saveRecognizedTransaction(draft(0, "瑞咖啡"), "瑞咖啡", "", new Change("瑞咖啡", "瑞咖啡"));
        assertTrue(MerchantNames.list(ledger).isEmpty());
        long id = ledger.entries().get(0).id;
        ledger.saveTransaction(draft(id, "瑞幸咖啡"), "瑞幸咖啡", "");
        assertEquals("瑞幸咖啡", MerchantNames.lookup(db, "瑞 咖啡"));
        ledger.saveTransaction(draft(id, "咖啡馆"), "咖啡馆", "");
        assertEquals("咖啡馆", MerchantNames.lookup(db, "瑞咖啡"));
        assertEquals("瑞幸咖啡", MerchantNames.lookup(db, "瑞幸咖啡"));
        ledger.saveTransaction(draft(id, "瑞咖啡"), "瑞咖啡", "");
        assertTrue(MerchantNames.list(ledger).isEmpty());
        assertEquals(1, ledger.entries().size());
        ledger.saveTransaction(draft(0, "手动商家"), "手动商家", "");
        long manual = ledger.entries().stream().filter(e -> e.note.equals("手动商家")).findFirst().get().id;
        ledger.saveTransaction(draft(manual, "手动修改"), "手动修改", "");
        assertTrue(MerchantNames.list(ledger).isEmpty());
    }

    @Test public void screenshotKeepsAmountAndIndependentRemarksAndDoesNotPromoteWeakCandidates() {
        MerchantNames.put(db, new Change("瑞咖啡", "瑞幸咖啡"));
        AutoBillParser.Result raw = AutoBillParser.parse("支付成功 ¥17.40\n商户名称 瑞咖啡\n备注 一杯拿铁");
        AutoBillParser.Result fixed = MerchantNames.apply(db, raw);
        assertEquals("瑞幸咖啡", fixed.merchant);
        assertEquals("一杯拿铁", fixed.remark);
        assertEquals(1740L, fixed.cents);
        assertEquals(Arrays.asList("瑞幸咖啡", "瑞咖啡"), fixed.merchantSuggestions);
        AutoBillParser.Result fallback = AutoBillParser.parse("实付款 ¥29.8\n商户名称 瑞咖啡");
        assertEquals("瑞幸咖啡", MerchantNames.apply(db, fallback).remark);
        AutoBillParser.Result weak = new AutoBillParser.Result(2980, "瑞咖啡", false, "",
                Arrays.asList("瑞咖啡", "北门便利店"));
        AutoBillParser.Result choices = MerchantNames.apply(db, weak);
        assertEquals("", choices.merchant);
        assertEquals("瑞咖啡", choices.remark);
        assertEquals(Arrays.asList("瑞幸咖啡", "瑞咖啡", "北门便利店"), choices.merchantSuggestions);
        AutoBillParser.Result credit = new AutoBillParser.Result(2980, "", true, "瑞咖啡");
        assertSame(credit, MerchantNames.apply(db, credit));
    }

    @Test public void ruleChangesAreLocalExactAndIndependentOfEarlierEntries() {
        ledger.saveTransaction(draft(0, "小南店"), "小南店", "");
        Change first = new Change("小南店", "南门店");
        MerchantNames.update(ledger, null, first);
        assertEquals("南门店", MerchantNames.lookup(db, "小 南 店"));
        assertEquals("小南店(东门店)", MerchantNames.lookup(db, "小南店(东门店)"));
        assertEquals("小南店", ledger.entries().get(0).note);
        Change updated = new Change("小南店", "南门超市");
        MerchantNames.update(ledger, first, updated);
        assertEquals("南门超市", MerchantNames.lookup(db, "小南店"));
        MerchantNames.update(ledger, null, new Change("南门超市", "别的店"));
        assertEquals("南门超市", MerchantNames.lookup(db, "小南店"));
        assertThrows(IllegalArgumentException.class, () ->
                MerchantNames.update(ledger, updated, new Change("南门超市", "冲突的名称")));
        assertEquals("南门超市", MerchantNames.lookup(db, "小南店"));
        MerchantNames.remove(db, "小南店");
        assertEquals("小南店", MerchantNames.lookup(db, "小南店"));
        assertEquals("小南店", ledger.entries().get(0).note);
        assertEquals("别的店", MerchantNames.lookup(db, "南门超市"));
        try (Ledger demo = new Ledger(app, true)) {
            assertTrue(MerchantNames.list(demo).isEmpty());
        }
    }

    @Test public void memoryAndOriginalSourceRoundTripAlongsideOtherDefaults() throws Exception {
        ledger.saveRecognizedTransaction(draft(0, "瑞幸咖啡"), "瑞幸咖啡", "", new Change("瑞咖啡", "瑞咖啡"));
        JSONObject settings = new JSONObject()
                .put(MerchantCorrections.BACKUP, MerchantCorrections.backup(MerchantCorrections.list(ledger), ledger.accounts()))
                .put(MerchantNames.BACKUP, MerchantNames.backup(MerchantNames.list(ledger)));
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        LedgerBackup.write(backup, new LedgerBackup.Snapshot(ledger.accounts(), ledger.entries(),
                Collections.emptyList(), ledger.extras(), settings, new JSONObject(), false));
        MerchantCorrections.clear(ledger);
        assertTrue(MerchantNames.list(ledger).isEmpty());
        assertTrue(MerchantCorrections.list(ledger).isEmpty());
        LedgerBackup.Snapshot restored = LedgerBackup.readWithRates(new ByteArrayInputStream(backup.toByteArray()), code -> null);
        ledger.replaceAll(restored, LocalDate.now());
        assertEquals("瑞幸咖啡", MerchantNames.lookup(db, "瑞咖啡"));
        assertNotNull(MerchantCorrections.lookup(db, "瑞幸咖啡"));
        Ledger.Entry saved = ledger.entries().get(0);
        assertEquals("瑞幸咖啡", saved.note);
        ledger.saveTransaction(draft(saved.id, "瑞幸"), "瑞幸", "");
        assertEquals("瑞幸", MerchantNames.lookup(db, "瑞咖啡"));
        assertEquals(1, MerchantNames.list(ledger).size());
    }

    @Test public void invalidInputAndFailedChangesLeaveExistingRulesIntact() throws Exception {
        assertTrue(MerchantNames.restore(null).isEmpty());
        JSONArray invalid = new JSONArray().put("invalid").put(new JSONObject().put("source", 123).put("target", "店"))
                .put(new JSONObject().put("source", "某 店").put("target", "某店"))
                .put(new JSONObject().put("source", "某店").put("target", "商户 · 备注"));
        assertTrue(MerchantNames.restore(invalid).isEmpty());
        Change original = new Change("错名", "正名");
        MerchantNames.update(ledger, null, original);
        assertThrows(IllegalArgumentException.class, () -> MerchantNames.update(ledger, original, new Change("其他", "")));
        assertEquals("正名", MerchantNames.lookup(db, "错名"));
        MerchantNames.remember(db, new Change("错名", "正名"), "");
        assertEquals("正名", MerchantNames.lookup(db, "错名"));
        MerchantNames.remove(db, "错名");
        MerchantNames.remember(db, new Change("错名", "正名"), "正名");
        assertEquals("错名", MerchantNames.lookup(db, "错名"));
    }
}
