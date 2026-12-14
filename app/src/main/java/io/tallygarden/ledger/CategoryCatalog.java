package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiConsumer;

final class CategoryCatalog {
    private static final Object LOCK = new Object();
    private static final int MAX_ITEMS = 150, MAX_TOTAL = 1000;
    private static final int MAX_ICON_CHARS = 3 * 1024 * 1024;
    private static final String EXPENSE = "expense", INCOME = "income";
    private static final Item[] OUTGOING = {
            entry("food", "餐饮", "meal", 0xffe66212),
            entry("drink", "咖啡饮品", "coffee", 0xff9c6a50),
            entry("transport", "交通", "bus", 0xff2a7fec),
            entry("shopping", "购物", "bag", 0xffe0457b),
            entry("daily", "日用", "basket", 0xff1ba16b),
            entry("housing", "居住", "home", 0xff08a0a3),
            entry("fun", "娱乐", "game", 0xff8854ec),
            entry("pet", "宠物", "paw", 0xffe77a58),
            entry("telecom", "通讯", "phone", 0xff526af2),
            entry("health", "医疗", "health", 0xffe94556),
            entry("learning", "教育", "study", 0xffa068ce),
            entry("travel", "旅行", "plane", 0xff179a9b),
            entry("subscription", "订阅", "calendar", 0xff4d7bd6),
            entry("gift", "人情", "gift", 0xffea7857),
            entry("other", "其他", "other", 0xff818389)
    };
    private static final Item[] INCOMING = {
            entry("salary", "工资", "bills", 0xff16a34a),
            entry("bonus", "奖金", "award", 0xffc28408),
            entry("side", "兼职", "case", 0xff0097cd),
            entry("invest", "理财", "trend", 0xff8958fb),
            entry("redpacket", "红包", "gift", 0xffeb424d),
            entry("refund", "退款", "return", 0xff64748b),
            entry("other", "其他", "other", 0xff818389)
    };

    static final class Item {
        final String id, name, icon, parentId;
        final int color, background;
        final boolean hidden, builtIn;

        Item(String id, String name, String icon, int color, boolean hidden, boolean builtIn) {
            this(id, name, icon, color, hidden, builtIn, "");
        }

        Item(String id, String name, String icon, int color, boolean hidden, boolean builtIn, String parentId) {
            this(id, name, icon, color, hidden, builtIn, parentId, 0xffffffff);
        }

        Item(String id, String name, String icon, int color, boolean hidden, boolean builtIn, String parentId, int background) {
            this.background = background;
            this.parentId = parentId;
            this.id = id;
            this.name = name;
            this.icon = icon;
            Integer photoTint = CategoryIcons.foreground(icon);
            this.color = photoTint == null ? color : photoTint;
            this.hidden = hidden;
            this.builtIn = builtIn;
        }
    }

    // SharedPreferences returns the same String until a write. Keep one immutable decoded
    // snapshot per direction, including when rendering many individual receipts.
    private static final Snapshot[] cached = new Snapshot[2];
    private static final class Snapshot {
        final SharedPreferences source;
        final String raw;
        final List<Item> items;
        final Map<String, Item> byId = new HashMap<>();
        final Map<String, Map<String, Item>> byParent = new HashMap<>();

        Snapshot(SharedPreferences source, String raw, List<Item> items) {
            this.source = source;
            this.raw = raw;
            this.items = Collections.unmodifiableList(items);
            for (Item item : items) {
                byId.put(item.id, item);
                byParent.computeIfAbsent(item.parentId, k -> new HashMap<>()).put(item.name, item);
            }
        }

        Item named(String parentId, String name) {
            Map<String, Item> siblings = byParent.get(parentId);
            return siblings == null ? null : siblings.get(name);
        }
    }

    private final SharedPreferences storage, legacy;

    CategoryCatalog(Context context) {
        this(context, DemoMode.enabled(context));
    }

    CategoryCatalog(Context context, boolean demo) {
        Context app = context.getApplicationContext();
        CategoryIcons.initialize(app);
        storage = DemoMode.storage(app, "ledger_categories", demo);
        legacy = DemoMode.storage(app, "MainActivity", demo);
    }

    private Snapshot snapshot(boolean income) {
        // Saving a transaction can read the catalog from inside SQLite. Never wait
        // for a writer that may in turn be renaming historical entries in SQLite.
        synchronized (cached) {
            int slot = income ? 1 : 0;
            String raw = storage.getString(key(income), null);
            if (raw == null) {
                migrate(income);
                raw = storage.getString(key(income), null);
            }
            Snapshot existing = cached[slot];
            if (existing != null && existing.source == storage && existing.raw == raw) return existing;
            try {
                cached[slot] = new Snapshot(storage, raw, decode(new JSONArray(raw), income));
            } catch (JSONException | IllegalArgumentException invalid) {
                cached[slot] = new Snapshot(storage, raw, defaults(income));
            }
            return cached[slot];
        }
    }

    List<Item> all(boolean income) {
        return snapshot(income).items;
    }

    List<Item> items(boolean income) {
        return children(income, "");
    }

    List<Item> children(boolean income, String parentId) {
        List<Item> result = new ArrayList<>();
        for (Item item : all(income)) if (item.parentId.equals(parentId)) result.add(item);
        return result;
    }

    List<Item> visible(boolean income) {
        List<Item> result = new ArrayList<>();
        for (Item item : all(income)) if (item.parentId.isEmpty() && !item.hidden) result.add(item);
        return result;
    }

    Item find(boolean income, String nameOrId) {
        Snapshot index = snapshot(income);
        Item item = index.byId.get(nameOrId);
        return item == null ? index.named("", nameOrId) : item;
    }

    Item parentNamed(boolean income, String name) {
        return snapshot(income).named("", name);
    }

    Item forEntry(Ledger.Entry entry) {
        Snapshot index = snapshot(entry.nativeCents > 0);
        Item parent = index.named("", entry.displayCategory());
        if (parent == null || entry.subcategory.isEmpty()) return parent;
        Item child = index.named(parent.id, entry.subcategory);
        return child == null ? parent : child;
    }

    Item save(boolean income, String id, String name, String icon, int color, boolean hidden) {
        return save(income, id, name, icon, color, hidden, null);
    }

    Item save(boolean income, String id, String name, String icon, int color, boolean hidden,
              BiConsumer<String, String> renameHistory) {
        return saveItem(income, "", id, name, icon, color, null, hidden, renameHistory);
    }

    Item saveChild(boolean income, String parentId, String id, String name, String icon, int color,
                   boolean hidden, BiConsumer<String, String> renameHistory) {
        if (parentId == null || parentId.isEmpty()) throw new IllegalArgumentException("请选择一级分类");
        return saveItem(income, parentId, id, name, icon, color, null, hidden, renameHistory);
    }

    Item saveItem(boolean income, String parentId, String id, String name, String icon, int color,
                  Integer background, boolean hidden, BiConsumer<String, String> renameHistory) {
        String clean = cleanName(name);
        if (!CategoryIcons.valid(icon)) throw new IllegalArgumentException("请选择有效的分类图标");
        if ((color >>> 24) != 255 || background != null && (background >>> 24) != 255) throw new IllegalArgumentException("请选择有效的分类颜色");
        synchronized (LOCK) {
            List<Item> items = new ArrayList<>(all(income));
            if (!parentId.isEmpty()) {
                int parent = indexOf(items, parentId);
                if (parent < 0 || !items.get(parent).parentId.isEmpty()) throw new IllegalArgumentException("一级分类已移除");
            }
            int siblings = 0;
            for (Item item : items) {
                if (!item.parentId.equals(parentId)) continue;
                siblings++;
                if (item.name.equals(clean) && !item.id.equals(id)) throw new IllegalArgumentException("已经有同名分类");
            }
            int index = indexOf(items, id);
            if (id != null && (index < 0 || !items.get(index).parentId.equals(parentId))) {
                throw new IllegalArgumentException("分类已移除");
            }
            if (index < 0 && (siblings >= MAX_ITEMS || items.size() >= MAX_TOTAL)) {
                throw new IllegalArgumentException("已达到分类数量上限");
            }
            Item previous = index >= 0 ? items.get(index) : null;
            int surface = background != null ? background : previous == null ? 0xffffffff : previous.background;
            Item result = new Item(index < 0 ? newId() : id, clean, icon, color, hidden,
                    previous != null && previous.builtIn, parentId, surface);
            if (index >= 0) items.set(index, result);
            else items.add(result);
            validateLimits(items);
            if (previous != null && renameHistory != null && !previous.name.equals(result.name)) {
                renameHistory.accept(previous.name, result.name);
            }
            store(income, items);
            return result;
        }
    }

    void setHidden(boolean income, Item item, boolean hidden) {
        saveItem(income, item.parentId, item.id, item.name, item.icon, item.color, item.background, hidden, null);
    }

    void remove(boolean income, String id) {
        synchronized (LOCK) {
            List<Item> items = new ArrayList<>(all(income));
            int index = indexOf(items, id);
            if (index < 0) return;
            if (items.get(index).builtIn) throw new IllegalArgumentException("内置分类可以隐藏");
            for (Item item : items) {
                if (item.parentId.equals(id)) throw new IllegalArgumentException("请先移除该分类下的二级分类");
            }
            items.remove(index);
            validateLimits(items);
            store(income, items);
        }
    }

    void move(boolean income, String id, String target, boolean after) {
        if (id.equals(target)) return;
        synchronized (LOCK) {
            List<Item> items = new ArrayList<>(all(income));
            int from = indexOf(items, id);
            if (from < 0) return;
            Item moved = items.remove(from);
            int to = indexOf(items, target);
            if (to < 0 || !moved.parentId.equals(items.get(to).parentId)) return;
            items.add(after ? to + 1 : to, moved);
            store(income, items);
        }
    }

    void moveBy(boolean income, String id, int direction) {
        synchronized (LOCK) {
            Item item = find(income, id);
            if (item == null) return;
            List<Item> siblings = children(income, item.parentId);
            int to = indexOf(siblings, id) + direction;
            if (to >= 0 && to < siblings.size()) move(income, id, siblings.get(to).id, direction > 0);
        }
    }

    JSONObject backup() {
        synchronized (LOCK) {
            try {
                return new JSONObject().put(EXPENSE, encode(all(false))).put(INCOME, encode(all(true)));
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    void restore(JSONObject snapshot) throws JSONException {
        List<Item> expenses = decode(snapshot.getJSONArray(EXPENSE), false);
        List<Item> income = decode(snapshot.getJSONArray(INCOME), true);
        synchronized (LOCK) {
            synchronized (cached) {
                storage.edit().putString(EXPENSE, encode(expenses).toString()).putString(INCOME, encode(income).toString()).apply();
            }
        }
    }

    static void validateSnapshot(JSONObject snapshot) throws JSONException {
        decode(snapshot.getJSONArray(EXPENSE), false);
        decode(snapshot.getJSONArray(INCOME), true);
    }

    private void migrate(boolean income) {
        List<Item> items = defaults(income);
        Set<String> existing = new HashSet<>();
        for (Item item : items) if (item.parentId.isEmpty()) existing.add(item.name);
        Set<String> old = legacy.getStringSet("editor-custom-categories-" + (income ? "1" : "0"), Collections.emptySet());
        for (String name : new TreeSet<>(old)) {
            if (existing.size() >= MAX_ITEMS) break;
            try {
                String clean = cleanName(name);
                if (existing.add(clean)) items.add(new Item(newId(), clean, "other", 0xff818389, false, false));
            } catch (IllegalArgumentException ignored) {
                // Ignore only obsolete names that the current category editor cannot represent.
            }
        }
        store(income, items);
    }

    private void store(boolean income, List<Item> items) {
        try {
            storage.edit().putString(key(income), encode(items).toString()).apply();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static JSONObject encodeItem(Item item) throws JSONException {
        return new JSONObject().put("id", item.id).put("name", item.name).put("icon", item.icon)
                .put("color", Integer.toUnsignedLong(item.color)).put("background", Integer.toUnsignedLong(item.background))
                .put("hidden", item.hidden);
    }

    static JSONArray encode(List<Item> items) throws JSONException {
        JSONArray rows = new JSONArray();
        Map<String, JSONArray> children = new HashMap<>();
        for (Item item : items) {
            if (!item.parentId.isEmpty()) continue;
            JSONArray list = new JSONArray();
            children.put(item.id, list);
            rows.put(encodeItem(item).put("children", list));
        }
        for (Item item : items) {
            if (!item.parentId.isEmpty()) children.get(item.parentId).put(encodeItem(item));
        }
        return rows;
    }

    private static Item decodeItem(JSONObject row, Item[] defaults, String parentId, Set<String> ids,
                                   Set<String> names) throws JSONException {
        String id = row.getString("id");
        boolean builtIn = parentId.isEmpty() && isBuiltIn(defaults, id);
        if (!ids.add(id) || !builtIn && !id.matches("custom-[a-f0-9]{32}")) {
            throw new IllegalArgumentException("备份中的分类 ID 无效");
        }
        if (!parentId.isEmpty() && row.has("children")) throw new IllegalArgumentException("仅支持两级分类");
        String name = cleanName(row.getString("name"));
        if (!names.add(name)) throw new IllegalArgumentException("备份中有同名分类");
        String icon = row.getString("icon");
        if (!CategoryIcons.valid(icon)) throw new IllegalArgumentException("备份中的分类图标无效");
        long color = row.getLong("color");
        if (color < 0xff000000L || color > 0xffffffffL) throw new IllegalArgumentException("备份中的分类颜色无效");
        long background = row.has("background") ? row.getLong("background") : 0xffffffffL;
        if (background < 0xff000000L || background > 0xffffffffL) throw new IllegalArgumentException("备份中的图标底色无效");
        return new Item(id, name, icon, (int) color, row.optBoolean("hidden", false), builtIn, parentId, (int) background);
    }

    static List<Item> decode(JSONArray rows, boolean income) throws JSONException {
        if (rows.length() > MAX_ITEMS) throw new IllegalArgumentException("备份中的分类过多");
        Item[] defaults = income ? INCOMING : OUTGOING;
        List<Item> items = new ArrayList<>();
        Set<String> ids = new HashSet<>(), names = new HashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.getJSONObject(index);
            Item parent = decodeItem(row, defaults, "", ids, names);
            items.add(parent);
            // Missing children marks a legacy catalog. An explicit [] means the user removed them.
            if (!row.has("children")) {
                addSuggestions(items, parent, ids);
                continue;
            }
            JSONArray children = row.getJSONArray("children");
            if (children.length() > MAX_ITEMS || items.size() + children.length() > MAX_TOTAL) {
                throw new IllegalArgumentException("备份中的二级分类过多");
            }
            Set<String> siblings = new HashSet<>();
            for (int j = 0; j < children.length(); j++) {
                items.add(decodeItem(children.getJSONObject(j), defaults, parent.id, ids, siblings));
            }
        }
        for (Item item : defaults) {
            if (ids.contains(item.id)) continue;
            Item parent = item;
            if (!names.add(item.name)) {
                String label = item.name + "（内置）";
                for (int n = 2; !names.add(label); n++) label = item.name + "（内置" + n + "）";
                parent = new Item(item.id, label, item.icon, item.color, true, true);
            }
            items.add(parent);
            addSuggestions(items, parent, ids);
        }
        validateLimits(items);
        return items;
    }

    private static final int[] SUGGESTION_INKS = {
            0xffcf790e, 0xff15896e, 0xffc74d61, 0xff3272d0, 0xff8658c2, 0xffb24d8f, 0xff107d9a
    };

    private static void addSuggestions(List<Item> items, Item parent, Set<String> ids) {
        String names;
        switch (parent.id) {
            case "food": names = "早餐 午餐 晚餐 外卖"; break;
            case "drink": names = "咖啡 奶茶"; break;
            case "transport": names = "公交 地铁 打车 停车"; break;
            case "shopping": names = "服饰 超市 网购 数码"; break;
            case "daily": names = "日用 快递 维修"; break;
            case "housing": names = "房租 水电 网费 维修"; break;
            case "fun": names = "电影 游戏 音乐 运动"; break;
            case "pet": names = "宠粮 玩具 护理 体检"; break;
            case "telecom": names = "话费 网费"; break;
            case "health": names = "门诊 买药 体检 保险"; break;
            case "learning": names = "文具 书籍 学费"; break;
            case "travel": names = "机票 酒店 景点"; break;
            case "subscription": names = "会员 音乐 游戏"; break;
            case "gift": names = "礼物 礼金 聚餐 红包"; break;
            case "salary": names = "基本工资 加班 补贴 提成"; break;
            case "bonus": names = "年终奖 项目"; break;
            case "side": names = "项目 二手"; break;
            case "invest": names = "股票 利息 分红 租金"; break;
            case "redpacket": names = "礼金 红包"; break;
            case "refund": names = "退货 报销"; break;
            default: return;
        }
        int offset = parent.id.equals("food") ? 0 : Math.floorMod(parent.id.hashCode(), SUGGESTION_INKS.length);
        for (String name : names.split(" ")) {
            UUID uuid = UUID.nameUUIDFromBytes((parent.id + "/" + name).getBytes(StandardCharsets.UTF_8));
            String id = "custom-" + uuid.toString().replace("-", "");
            if (!ids.add(id)) throw new IllegalArgumentException("备份中的分类 ID 重复");
            String icon = name.equals("基本工资") ? "pic:工资" : name.equals("数码") ? "phone" : "pic:" + name;
            int ink = SUGGESTION_INKS[offset++ % SUGGESTION_INKS.length];
            items.add(new Item(id, name, icon, ink, false, false, parent.id));
        }
    }

    private static boolean isBuiltIn(Item[] defaults, String id) {
        for (Item item : defaults) if (item.id.equals(id)) return true;
        return false;
    }

    private static void validateLimits(List<Item> items) {
        int roots = 0, iconChars = 0;
        boolean visible = false;
        for (Item item : items) {
            if (item.parentId.isEmpty()) {
                roots++;
                if (!item.hidden) visible = true;
            }
            iconChars += item.icon.length();
        }
        if (!visible) throw new IllegalArgumentException("至少保留一个可用的一级分类");
        if (roots > MAX_ITEMS || items.size() > MAX_TOTAL) throw new IllegalArgumentException("分类数量超出上限");
        if (iconChars > MAX_ICON_CHARS) throw new IllegalArgumentException("图片图标过多，请更换部分图标后重试");
    }

    private static List<Item> defaults(boolean income) {
        List<Item> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Item item : income ? INCOMING : OUTGOING) {
            result.add(item);
            addSuggestions(result, item, ids);
        }
        return result;
    }

    private static String newId() {
        return "custom-" + UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
    }

    static String cleanName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > 24 || clean.indexOf('\0') >= 0 || clean.indexOf('\n') >= 0 || clean.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("请输入 1 至 24 个字符的分类名称");
        }
        return clean;
    }

    private static int indexOf(List<Item> items, String id) {
        if (id == null) return -1;
        for (int index = 0; index < items.size(); index++) if (id.equals(items.get(index).id)) return index;
        return -1;
    }

    private static String key(boolean income) {
        return income ? INCOME : EXPENSE;
    }

    private static Item entry(String id, String name, String icon, int color) {
        return new Item(id, name, icon, color, false, true);
    }
}
