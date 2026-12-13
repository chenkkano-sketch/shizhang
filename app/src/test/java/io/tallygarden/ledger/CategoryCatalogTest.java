package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class CategoryCatalogTest {
    private static JSONObject row(String id, String name) throws Exception {
        return new JSONObject().put("id", id).put("name", name).put("icon", "tag")
                .put("color", 0xff539128L).put("hidden", false);
    }

    private static JSONObject child(int n, String label) throws Exception {
        return row("custom-" + String.format(java.util.Locale.ROOT, "%032x", n), label);
    }

    @Test public void olderCatalogPreservesOrderRenamesAndHiddenFlags() throws Exception {
        JSONArray legacy = new JSONArray().put(row("pet", "猫主子").put("hidden", true))
                .put(row("food", "吃饭").put("icon", "coffee")).put(child(1, "其他花费"));
        List<CategoryCatalog.Item> all = CategoryCatalog.decode(legacy, false);
        JSONArray encoded = CategoryCatalog.encode(all);
        assertTrue(encoded.getJSONObject(0).getBoolean("hidden"));
        assertEquals("猫主子", encoded.getJSONObject(0).getString("name"));
        assertEquals("coffee", encoded.getJSONObject(1).getString("icon"));
        JSONArray suggestions = encoded.getJSONObject(1).getJSONArray("children");
        assertEquals("午餐", suggestions.getJSONObject(1).getString("name"));
        assertEquals(0, encoded.getJSONObject(2).getJSONArray("children").length());
        for (CategoryCatalog.Item item : all) {
            assertTrue(item.icon, CategoryIcons.valid(item.icon));
            assertEquals(0xffffffff, item.background);
            assertNotNull(item.icon, CategoryIconLibrary.find(item.icon));
        }
        // Loading legacy preferences again must yield the same IDs used by shortcuts.
        assertEquals(encoded.toString(), CategoryCatalog.encode(CategoryCatalog.decode(legacy, false)).toString());
    }

    @Test public void customColorsAndSameChildNamesAreScopedAndRoundTrip() throws Exception {
        JSONArray data = new JSONArray()
                .put(row("food", "餐饮").put("children", new JSONArray()
                        .put(child(1, "下午茶").put("icon", "text:茶").put("color", 0xffdc538cL)
                                .put("background", 0xfff7f4e3L).put("hidden", true)).put(child(2, "早餐"))))
                .put(row("drink", "饮品").put("children", new JSONArray().put(child(3, "下午茶"))))
                .put(row("pet", "宠物").put("children", new JSONArray()));
        List<CategoryCatalog.Item> values = CategoryCatalog.decode(data, false);
        JSONArray roundTrip = CategoryCatalog.encode(values);
        JSONObject tea = roundTrip.getJSONObject(0).getJSONArray("children").getJSONObject(0);
        assertEquals("下午茶", tea.getString("name"));
        assertTrue(tea.getBoolean("hidden"));
        assertEquals(0xffdc538cL, tea.getLong("color"));
        assertEquals(0xfff7f4e3L, tea.getLong("background"));
        assertEquals("text:茶", tea.getString("icon"));
        assertEquals(0xffffffffL, roundTrip.getJSONObject(0).getLong("background"));
        assertEquals(0, roundTrip.getJSONObject(2).getJSONArray("children").length());
        assertEquals(roundTrip.toString(), CategoryCatalog.encode(CategoryCatalog.decode(roundTrip, false)).toString());
    }

    @Test public void invalidChildCannotIntroduceAThirdLevelOrOverwriteSibling() throws Exception {
        JSONArray children = new JSONArray().put(child(1, "早餐")).put(child(2, "早餐"));
        JSONArray data = new JSONArray().put(row("food", "餐饮").put("children", children));
        assertThrows(IllegalArgumentException.class, () -> CategoryCatalog.decode(data, false));
        children.put(1, child(2, "午餐").put("children", new JSONArray()));
        assertThrows(IllegalArgumentException.class, () -> CategoryCatalog.decode(data, false));
        children.put(1, child(1, "午餐"));
        assertThrows(IllegalArgumentException.class, () -> CategoryCatalog.decode(data, false));
        children.put(1, row("salary", "午餐"));
        assertThrows(IllegalArgumentException.class, () -> CategoryCatalog.decode(data, false));
    }

    @Test public void visibleChildrenDoNotCountAsVisibleParents() throws Exception {
        JSONArray income = CategoryCatalog.encode(CategoryCatalog.decode(new JSONArray(), true));
        for (int i = 0; i < income.length(); i++) income.getJSONObject(i).put("hidden", true);
        assertThrows(IllegalArgumentException.class, () -> CategoryCatalog.decode(income, true));
    }

    @Test public void tintCanBeReplacedOrClearedButNotNested() {
        String source = FrequentApps.IMAGE + "payload";
        String key = CategoryIcons.tinted(source, 0xff1255ff);
        assertEquals(Integer.valueOf(0xff1255ff), CategoryIcons.foreground(key));
        String updated = CategoryIcons.tinted(key, 0xffabcdef);
        assertEquals(Integer.valueOf(0xffabcdef), CategoryIcons.foreground(updated));
        assertEquals(source, CategoryIcons.tinted(updated, null));
        assertFalse(CategoryIcons.valid("tint:FFFFFF:pic:猫咪"));
        assertFalse(CategoryIcons.valid("tint:123456:text:茶"));
        assertFalse(CategoryIcons.valid("tint:FFFFFF:" + key));
        assertFalse(CategoryIcons.valid("tint:ABC:tag"));
        assertFalse(CategoryIcons.valid("tint:AAAAAA:"));
        assertFalse(CategoryIcons.valid("tint:ZZZZZZ:tag"));
    }
}
