package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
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
    private static final int MAX_ITEMS = 150;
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
        final String id, name, icon;
        final int color;
        final boolean hidden, builtIn;

        Item(String id, String name, String icon, int color, boolean hidden, boolean builtIn) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.color = color;
            this.hidden = hidden;
            this.builtIn = builtIn;
        }
    }

    private final SharedPreferences storage, legacy;

    CategoryCatalog(Context context) {
        Context app = context.getApplicationContext();
        storage = app.getSharedPreferences("ledger_categories", Context.MODE_PRIVATE);
        legacy = app.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
    }

    List<Item> items(boolean income) {
        synchronized (LOCK) {
            String raw = storage.getString(key(income), null);
            if (raw == null) return migrate(income);
            try {
                return decode(new JSONArray(raw), income);
            } catch (JSONException | IllegalArgumentException invalid) {
                return defaults(income);
            }
        }
    }

    List<Item> visible(boolean income) {
        List<Item> result = new ArrayList<>();
        for (Item item : items(income)) if (!item.hidden) result.add(item);
        return result;
    }

    Item find(boolean income, String nameOrId) {
        for (Item item : items(income)) if (item.name.equals(nameOrId) || item.id.equals(nameOrId)) return item;
        return null;
    }

    Item save(boolean income, String id, String name, String icon, int color, boolean hidden) {
        return save(income, id, name, icon, color, hidden, null);
    }

    Item save(boolean income, String id, String name, String icon, int color, boolean hidden,
              BiConsumer<String, String> renameHistory) {
        String clean = cleanName(name);
        if (icon == null || !icon.matches("[a-zA-Z][a-zA-Z0-9_-]{0,31}")) throw new IllegalArgumentException("请选择有效的分类图标");
        if ((color >>> 24) != 255) throw new IllegalArgumentException("请选择有效的分类颜色");
        synchronized (LOCK) {
            List<Item> items = items(income);
            for (Item item : items) {
                if (item.name.equals(clean) && !item.id.equals(id)) throw new IllegalArgumentException("已经有同名分类");
            }
            int index = indexOf(items, id);
            if (id != null && index < 0) throw new IllegalArgumentException("分类已移除");
            if (index < 0 && items.size() >= MAX_ITEMS) throw new IllegalArgumentException("已达到分类数量上限");
            Item previous = index >= 0 ? items.get(index) : null;
            Item result = new Item(index < 0 ? newId() : id, clean, icon, color, hidden,
                    previous != null && previous.builtIn);
            if (index >= 0) items.set(index, result);
            else items.add(result);
            requireVisible(items);
            if (previous != null && renameHistory != null && !previous.name.equals(result.name)) {
                renameHistory.accept(previous.name, result.name);
            }
            store(income, items);
            return result;
        }
    }

    void setHidden(boolean income, Item item, boolean hidden) {
        save(income, item.id, item.name, item.icon, item.color, hidden);
    }

    void remove(boolean income, String id) {
        synchronized (LOCK) {
            List<Item> items = items(income);
            int index = indexOf(items, id);
            if (index < 0) return;
            if (items.get(index).builtIn) throw new IllegalArgumentException("内置分类可以隐藏");
            items.remove(index);
            requireVisible(items);
            store(income, items);
        }
    }

    void move(boolean income, String id, String target, boolean after) {
        if (id.equals(target)) return;
        synchronized (LOCK) {
            List<Item> items = items(income);
            int from = indexOf(items, id);
            if (from < 0 || indexOf(items, target) < 0) return;
            Item moved = items.remove(from);
            int to = indexOf(items, target);
            items.add(after ? to + 1 : to, moved);
            store(income, items);
        }
    }

    void moveBy(boolean income, String id, int direction) {
        synchronized (LOCK) {
            List<Item> items = items(income);
            int from = indexOf(items, id);
            int to = from + direction;
            if (from < 0 || to < 0 || to >= items.size()) return;
            Collections.swap(items, from, to);
            store(income, items);
        }
    }

    JSONObject backup() {
        synchronized (LOCK) {
            try {
                return new JSONObject().put(EXPENSE, encode(items(false))).put(INCOME, encode(items(true)));
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    void restore(JSONObject snapshot) throws JSONException {
        List<Item> expenses = decode(snapshot.getJSONArray(EXPENSE), false);
        List<Item> income = decode(snapshot.getJSONArray(INCOME), true);
        synchronized (LOCK) {
            storage.edit().putString(EXPENSE, encode(expenses).toString()).putString(INCOME, encode(income).toString()).apply();
        }
    }

    static void validateSnapshot(JSONObject snapshot) throws JSONException {
        decode(snapshot.getJSONArray(EXPENSE), false);
        decode(snapshot.getJSONArray(INCOME), true);
    }

    private List<Item> migrate(boolean income) {
        List<Item> items = defaults(income);
        Set<String> existing = new HashSet<>();
        for (Item item : items) existing.add(item.name);
        Set<String> old = legacy.getStringSet("editor-custom-categories-" + (income ? "1" : "0"), Collections.emptySet());
        for (String name : new TreeSet<>(old)) {
            if (items.size() >= MAX_ITEMS) break;
            try {
                String clean = cleanName(name);
                if (existing.add(clean)) items.add(new Item(newId(), clean, "other", 0xff818389, false, false));
            } catch (IllegalArgumentException ignored) {
                // Ignore only obsolete names that the current category editor cannot represent.
            }
        }
        store(income, items);
        return items;
    }

    private void store(boolean income, List<Item> items) {
        try {
            storage.edit().putString(key(income), encode(items).toString()).apply();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static JSONArray encode(List<Item> items) throws JSONException {
        JSONArray rows = new JSONArray();
        for (Item item : items) {
            rows.put(new JSONObject().put("id", item.id).put("name", item.name).put("icon", item.icon)
                    .put("color", Integer.toUnsignedLong(item.color)).put("hidden", item.hidden));
        }
        return rows;
    }

    private static List<Item> decode(JSONArray rows, boolean income) throws JSONException {
        if (rows.length() > MAX_ITEMS) throw new IllegalArgumentException("备份中的分类过多");
        Item[] defaults = income ? INCOMING : OUTGOING;
        List<Item> items = new ArrayList<>();
        Set<String> ids = new HashSet<>(), names = new HashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.getJSONObject(index);
            String id = row.getString("id");
            boolean builtIn = isBuiltIn(defaults, id);
            if (!ids.add(id) || !builtIn && !id.matches("custom-[a-f0-9]{32}")) throw new IllegalArgumentException("备份中的分类 ID 无效");
            String name = cleanName(row.getString("name"));
            if (!names.add(name)) throw new IllegalArgumentException("备份中有同名分类");
            String icon = row.getString("icon");
            if (!icon.matches("[a-zA-Z][a-zA-Z0-9_-]{0,31}")) throw new IllegalArgumentException("备份中的分类图标无效");
            long color = row.getLong("color");
            if (color < 0xff000000L || color > 0xffffffffL) throw new IllegalArgumentException("备份中的分类颜色无效");
            items.add(new Item(id, name, icon, (int) color, row.optBoolean("hidden", false), builtIn));
        }
        for (Item item : defaults) {
            if (ids.contains(item.id)) continue;
            if (names.add(item.name)) items.add(item);
            else items.add(new Item(item.id, item.name + "（内置）", item.icon, item.color, true, true));
        }
        requireVisible(items);
        return items;
    }

    private static boolean isBuiltIn(Item[] defaults, String id) {
        for (Item item : defaults) if (item.id.equals(id)) return true;
        return false;
    }

    private static void requireVisible(List<Item> items) {
        for (Item item : items) if (!item.hidden) return;
        throw new IllegalArgumentException("至少保留一个可用分类");
    }

    private static List<Item> defaults(boolean income) {
        List<Item> result = new ArrayList<>();
        Collections.addAll(result, income ? INCOMING : OUTGOING);
        return result;
    }

    private static String newId() {
        return "custom-" + UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
    }

    private static String cleanName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > 24 || clean.indexOf('\0') >= 0 || clean.indexOf('\n') >= 0) {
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
