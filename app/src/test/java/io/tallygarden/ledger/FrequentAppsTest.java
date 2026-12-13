package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class FrequentAppsTest {
    @Test public void defaultsKeepTheirOrderAndIcons() {
        String[] names = "淘宝 京东 拼多多 美团 饿了么 麦当劳 肯德基 瑞幸咖啡 星巴克 喜茶 蜜雪冰城 滴滴出行 铁路12306 携程旅行 盒马 山姆会员超市 猫眼".split(" ");
        String[] icons = ("taobao jd pinduoduo meituan eleme mcdonalds kfc luckin starbucks heytea "
                + "mixue didi railway12306 ctrip hema samsclub maoyan").split(" ");
        List<FrequentApps.Item> items = FrequentApps.defaults();
        assertEquals(names.length, items.size());
        for (int i = 0; i < names.length; i++) {
            assertEquals(names[i], items.get(i).name);
            assertEquals(icons[i], items.get(i).iconKey);
            assertEquals(names[i], ReferenceAssets.entryTitle(names[i] + " · 备注", "其他"));
        }
    }

    @Test public void everyPresetHasItsOwnIconAndCanBeSaved() throws Exception {
        Set<String> keys = new HashSet<>();
        for (FrequentApps.Item item : FrequentApps.catalog()) {
            assertTrue(item.icon, keys.add(item.icon));
            assertTrue(item.icon.matches("[a-z0-9_]+"));
            assertTrue(FrequentApps.validName(item.name));
            assertTrue(FrequentApps.validIconKey(item.iconKey));
        }
        assertTrue(keys.containsAll(Arrays.asList("meituanwaimai", "meituan", "chagee", "damai", "fliggy")));
        assertEquals(keys.size(), FrequentApps.decode(FrequentApps.encode(FrequentApps.catalog())).size());
    }

    @Test public void libraryGroupsAreOrderedAndIndependentOfLedgerCategories() {
        List<String> groups = Arrays.asList("AI工具", "开发", "视频", "音乐", "购物", "游戏", "出行",
                "美食", "云与存储", "服务器与代理", "通讯", "社交", "效率", "学习");
        assertArrayEquals(groups.toArray(), AppIconCatalog.GROUPS.toArray());
        Set<String> seen = new HashSet<>();
        for (FrequentApps.Item item : FrequentApps.catalog()) {
            assertTrue(item.name, groups.contains(item.group));
            seen.add(item.group);
            if ("luckin".equals(item.icon)) {
                assertEquals("美食", item.group);
            }
            if (Arrays.asList("xbox", "playstation", "nintendo").contains(item.icon)) {
                assertEquals("游戏", item.group);
            }
        }
        assertEquals(AppIconCatalog.GROUPS, seen);
        assertEquals(FrequentApps.AFTER_CATEGORIES, FrequentApps.normalizeMode(null));
    }

    @Test public void oldShortcutsIgnoreCategoriesAndOnlyPersistNamesAndIcons() throws Exception {
        JSONArray mixed = new JSONArray()
                .put(new JSONObject().put("name", "生鲜").put("icon", "hema").put("category", "deleted"))
                .put(new JSONObject().put("name", "商店").put("icon", "jd"));
        FrequentApps.validateBackup(mixed);
        JSONArray saved = FrequentApps.encode(FrequentApps.decode(mixed));
        assertEquals(2, saved.length());
        assertEquals("生鲜", saved.getJSONObject(0).getString("name"));
        assertEquals("hema", saved.getJSONObject(0).getString("icon"));
        assertEquals("商店", saved.getJSONObject(1).getString("name"));
        assertEquals("jd", saved.getJSONObject(1).getString("icon"));
        assertFalse(saved.getJSONObject(0).has("category"));
        assertFalse(saved.getJSONObject(1).has("category"));
    }

    @Test public void customIconsKeepStableCompactKeysAcrossPlatformRenames() throws Exception {
        String icon = "image:YWJjZA==";
        FrequentApps.Item first = new FrequentApps.Item("自定义平台", icon);
        FrequentApps.Item next = new FrequentApps.Item("重命名", icon);
        assertEquals(first.iconKey, next.iconKey);
        assertEquals(first.iconKey, FrequentApps.decode(
                FrequentApps.encode(Collections.singletonList(first))).get(0).iconKey);
        assertTrue(FrequentApps.validIconKey(first.iconKey));
        assertFalse(FrequentApps.validIconKey(icon));
        assertFalse(FrequentApps.validIconKey("image:"));
        assertFalse(FrequentApps.validIconKey("image:1-1-1-1-1"));
        assertFalse(FrequentApps.validIconKey("content://untrusted/file"));
        assertFalse(FrequentApps.validIconKey(null));
        assertFalse(FrequentApps.validImage("image:@@"));
        assertFalse(FrequentApps.validImage("jd"));
        assertFalse(FrequentApps.validName(" app "));
        assertFalse(FrequentApps.validName(null));
    }

    @Test public void orderEditsAndEmptyListSurviveSerialization() throws Exception {
        List<FrequentApps.Item> order = FrequentApps.defaults();
        order.add(0, order.remove(16));
        order.remove(1);
        order.add(new FrequentApps.Item("  拿铁  ", "luckin"));
        List<FrequentApps.Item> appList = FrequentApps.decode(new JSONArray(FrequentApps.encode(order).toString()));
        assertEquals("猫眼", appList.get(0).name);
        assertEquals("京东", appList.get(1).name);
        assertEquals("拿铁", appList.get(16).name);
        assertEquals("luckin", appList.get(16).icon);
        assertTrue(FrequentApps.decode(new JSONArray()).isEmpty());
        assertEquals("淘宝", FrequentApps.defaults().get(0).name);
    }

    @Test public void rejectsAmbiguousNamesAndUnrecognizedImages() {
        List<FrequentApps.Item> items = FrequentApps.defaults();
        for (String name : Arrays.asList(" ", "淘宝", "店名 · 商品", "店\n铺")) {
            items.add(new FrequentApps.Item(name, "kfc"));
            assertThrows(IllegalArgumentException.class, () -> FrequentApps.encode(items));
            items.remove(items.size() - 1);
        }
        items.add(new FrequentApps.Item("面馆", "content://untrusted/file"));
        assertThrows(IllegalArgumentException.class, () -> FrequentApps.encode(items));
    }

    @Test public void backupKeepsShortcutOrderAndSeparatesMerchantFromOcrNote() throws Exception {
        List<FrequentApps.Item> order = FrequentApps.defaults();
        Collections.reverse(order);
        JSONObject settings = new JSONObject().put("frequentAppsMode", FrequentApps.FIXED)
                .put("frequentApps", FrequentApps.encode(order));
        JSONObject extras = new JSONObject();
        String note = ReferenceAssets.merchantNote("猫眼", "两张电影票");
        Ledger.Entry entry = new Ledger.Entry(23, -3600, 10, 0, LocalDate.of(2026, 12, 12), "娱乐", note);
        assertTrue(LedgerBackup.saveReceiptMetadata(extras, 23, null, entry, "猫眼", "两张电影票"));
        LedgerBackup.Snapshot snapshot = new LedgerBackup.Snapshot(
                Collections.singletonList(new Ledger.Account(10, "支付宝", 20000)),
                Collections.singletonList(entry), Collections.emptyList(), extras, settings, new JSONObject(), false);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, snapshot);
        LedgerBackup.Snapshot read = LedgerBackup.readWithRates(new ByteArrayInputStream(output.toByteArray()), code -> null);
        assertEquals(FrequentApps.FIXED, read.settings.getString("frequentAppsMode"));
        assertEquals("猫眼", FrequentApps.decode(read.settings.getJSONArray("frequentApps")).get(0).name);
        JSONObject saved = ReceiptPresentation.retained(read.entries.get(0), LedgerBackup.retainedTransactions(read.extras));
        assertEquals("猫眼", saved.getString("merchant"));
        assertEquals("两张电影票", saved.getString("note"));
    }
}
