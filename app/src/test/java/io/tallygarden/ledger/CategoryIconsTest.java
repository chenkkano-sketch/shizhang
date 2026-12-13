package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.tallygarden.ledger.CategoryIconLibrary.Icon;

import static org.junit.Assert.*;

public class CategoryIconsTest {
    @Test public void requestedGroupsHaveDistinctSelectableIcons() {
        String groups = "收入 餐饮 宠物 服饰 公司 家庭 交通 理财 美妆 母婴 其他 汽车 人情 日常 生活 数码 校园 兴趣 医疗 娱乐 园艺 运动 装修";
        assertEquals(Arrays.asList(groups.split(" ")), Arrays.asList(CategoryIconLibrary.GROUPS.toArray()));
        Set<String> keys = new HashSet<>(), glyphs = new HashSet<>();
        for (String group : CategoryIconLibrary.GROUPS) {
            List<Icon> list = CategoryIconLibrary.search(group, "");
            assertTrue(group, list.size() >= 5);
            for (Icon icon : list) {
                assertEquals(group, icon.group);
                assertTrue(icon.key, keys.add(icon.key));
                assertEquals(icon.key, 1, icon.glyph.codePointCount(0, icon.glyph.length()));
                assertEquals(icon.key, Character.PRIVATE_USE, Character.getType(icon.glyph.codePointAt(0)));
                assertTrue(icon.key, glyphs.add(icon.glyph));
                assertTrue(icon.key, CategoryIcons.valid(icon.key));
                assertSame(icon, CategoryIconLibrary.find(icon.key));
            }
        }
        assertEquals(217, glyphs.size());
        assertEquals(keys.size(), CategoryIconLibrary.search("", "").size());
    }

    @Test public void searchCoversNamesGroupsAliasesAndExistingArtwork() {
        assertEquals("pic:奶茶", CategoryIconLibrary.search("", " 奶茶 ").get(0).key);
        assertEquals("pic:打车", CategoryIconLibrary.search("", "出租车").get(0).key);
        assertEquals("pic:唱歌", CategoryIconLibrary.search("", "ktv").get(0).key);
        assertEquals("meal", CategoryIconLibrary.search("", "餐具").get(0).key);
        assertEquals(CategoryIconLibrary.search("园艺", ""), CategoryIconLibrary.search("", "园艺"));
        assertTrue(CategoryIconLibrary.search("园艺", "奶茶").isEmpty());
        assertTrue(CategoryIconLibrary.search("", "不会命中的搜索词").isEmpty());
    }

    @Test public void textIconsCountUnicodeCharactersAndRejectBlankOrBrokenValues() {
        for (String key : new String[]{"text:早", "text:水果", "text:AB", "text:🍎茶", "text:🧁🍰",
                "coffee", "old-icon_1", "pic:礼金"}) {
            assertTrue(key, CategoryIcons.valid(key));
        }
        for (String key : new String[]{null, "", "text:", "text:　", "text: A", "text:A\n", "text:ABC",
                "text:\u200b", "text:\ud800", "pic:", "pic:图标不存在", "content://pictures/1", "image:",
                "image:broken", "image:9768fa3b-cab1-4219-b8bb-f1581dcd280c"}) {
            assertFalse(key, CategoryIcons.valid(key));
        }
    }
}
