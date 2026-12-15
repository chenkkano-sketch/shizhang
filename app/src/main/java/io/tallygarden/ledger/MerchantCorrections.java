package io.tallygarden.ledger;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Per-ledger defaults for recognized expenses. No image, amount or note is retained here. */
final class MerchantCorrections {
    private static final String ENABLED = "merchant-corrections";
    private static final String QUICK = "quick-merchant-expense";
    static final String BACKUP = "merchantCorrections";
    // Separate rows keep a single lookup independent of the size of the receipt archive.
    private static final String PREFIX = "merchant.";
    private static final String[] ALL = {PREFIX + "*"};
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern OCR_GAP = Pattern.compile("(?<=[\\p{IsHan}()]) | (?=[\\p{IsHan}()])");

    private MerchantCorrections() {}

    static boolean enabled(Context host) {
        return AutoBooking.preferences(host).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context host, boolean enabled) {
        SharedPreferences.Editor edit = AutoBooking.preferences(host).edit().putBoolean(ENABLED, enabled);
        if (!enabled) edit.remove(QUICK);
        edit.apply();
    }

    static boolean quickEnabled(Context host) {
        return enabled(host) && AutoBooking.preferences(host).getBoolean(QUICK, false);
    }

    static void setQuickEnabled(Context host, boolean value) {
        AutoBooking.preferences(host).edit().putBoolean(QUICK, value && enabled(host)).apply();
    }

    // Old ledgers have explicit merchant fields but no manual/automatic source flag.
    // Match live entries, so deleted rows and a merchant's name in a free-form note never count.
    static boolean hasHistory(List<Ledger.Entry> entries, JSONObject transactions, String merchant) {
        String target = key(merchant);
        if (target.isEmpty() || transactions == null) return false;
        long first = 0;
        for (Ledger.Entry entry : entries) {
            if (entry.id <= 0 || entry.nativeCents >= 0 || entry.transfer != 0 || entry.rule != 0) continue;
            JSONObject raw = ReceiptPresentation.retained(entry, transactions);
            if (raw == null || !(raw.opt("merchant") instanceof String)
                    || !target.equals(key(raw.optString("merchant")))) continue;
            if (first != 0 && first != entry.id) return true;
            first = entry.id;
        }
        return false;
    }

    // Retain branch names and punctuation. OCR often inserts spaces around Han characters.
    static String key(String merchant) {
        if (merchant == null || merchant.length() > 160) return "";
        String normalized = Normalizer.normalize(merchant, Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);
        return OCR_GAP.matcher(SPACES.matcher(normalized).replaceAll(" ")).replaceAll("");
    }

    static final class Rule {
        final String merchant, categoryId;
        final long accountId;

        Rule(String merchant, String categoryId, long accountId) {
            this.merchant = merchant;
            this.categoryId = categoryId;
            this.accountId = accountId;
        }

        CategoryCatalog.Item category(List<CategoryCatalog.Item> categories) {
            for (CategoryCatalog.Item item : categories) {
                if (!item.hidden && item.id.equals(categoryId)) return item;
            }
            return null;
        }

        long account(List<Ledger.Account> accounts) {
            if (accountId == Ledger.UNASSIGNED_ACCOUNT) return accountId;
            for (Ledger.Account account : accounts) {
                if (account.id == accountId && "CNY".equals(account.currency)) return accountId;
            }
            return 0;
        }

        JSONObject json() throws JSONException {
            return new JSONObject().put("merchant", merchant).put("category", categoryId).put("account", accountId);
        }
    }

    static Rule lookup(Context host, String merchant) {
        if (key(merchant).isEmpty() || !enabled(host)) return null;
        try (Ledger ledger = new Ledger(host)) {
            return lookup(ledger.getReadableDatabase(), merchant);
        }
    }

    static Rule lookup(SQLiteDatabase db, String merchant) {
        try (Cursor cursor = db.rawQuery("SELECT value FROM ledger_extras WHERE key = ?",
                new String[]{PREFIX + key(merchant)})) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    private static Rule read(Cursor cursor) {
        try {
            JSONObject row = new JSONObject(cursor.getString(0));
            return new Rule(row.getString("merchant"), row.getString("category"), row.getLong("account"));
        } catch (JSONException invalid) {
            return null;
        }
    }

    static List<Rule> list(Ledger ledger) {
        return list(ledger.getReadableDatabase());
    }

    private static List<Rule> list(SQLiteDatabase db) {
        List<Rule> items = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT value FROM ledger_extras WHERE key GLOB ? ORDER BY rowid DESC", ALL)) {
            while (cursor.moveToNext()) {
                Rule rule = read(cursor);
                if (rule != null) items.add(rule);
            }
        }
        return items;
    }

    static Rule expense(Ledger.Entry entry, String merchant, List<CategoryCatalog.Item> categories) {
        if (entry.nativeCents >= 0 || entry.transfer != 0 || entry.rule != 0 || key(merchant).isEmpty()) return null;
        String categoryId = "";
        for (CategoryCatalog.Item item : categories) {
            if (!item.hidden && item.name.equals(entry.category)) {
                categoryId = item.id;
                break;
            }
        }
        long account = "CNY".equals(entry.currency) ? entry.account : 0;
        if (categoryId.isEmpty() && account == 0) return null;
        return new Rule(merchant.trim(), categoryId, account);
    }

    static void update(Ledger ledger, String merchant, String categoryId, long accountId) {
        if (key(merchant).isEmpty()) throw new IllegalArgumentException("请填写商家名称");
        if (!"CNY".equals(ledger.account(accountId).currency)) throw new IllegalArgumentException("请选择人民币账户");
        put(ledger.getWritableDatabase(), new Rule(merchant, categoryId, accountId));
    }

    static void put(SQLiteDatabase db, Rule rule) {
        ContentValues values = new ContentValues();
        values.put("key", PREFIX + key(rule.merchant));
        try {
            values.put("value", rule.json().toString());
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存商家记忆", error);
        }
        db.insertWithOnConflict("ledger_extras", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    static void remove(Ledger ledger, String merchant) {
        ledger.getWritableDatabase().delete("ledger_extras", "key = ?", new String[]{PREFIX + key(merchant)});
    }

    static void clear(Ledger ledger) {
        SQLiteDatabase db = ledger.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("ledger_extras", "key GLOB ?", ALL);
            MerchantNames.clear(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // Deleted account IDs can be reissued. Preserve the category but forget the link immediately.
    static void detachAccount(SQLiteDatabase db, long id) {
        for (Rule rule : list(db)) {
            if (rule.accountId == id) put(db, new Rule(rule.merchant, rule.categoryId, 0));
        }
    }

    // Account IDs are reassigned in wallet order on import. Names are unique within a ledger.
    static JSONArray backup(List<Rule> items, List<Ledger.Account> accounts) throws JSONException {
        Map<Long, String> names = new HashMap<>();
        for (Ledger.Account account : accounts) names.put(account.id, account.name);
        JSONArray rows = new JSONArray();
        for (Rule rule : items) {
            JSONObject row = rule.json();
            if (rule.accountId > 0) row.put("account", names.get(rule.accountId));
            rows.put(row);
        }
        return rows;
    }

    static List<Rule> restore(JSONArray rows, List<Ledger.Account> accounts) {
        List<Rule> items = new ArrayList<>();
        if (rows == null) return items;
        Map<String, Long> ids = new HashMap<>();
        for (Ledger.Account account : accounts) {
            if ("CNY".equals(account.currency)) ids.put(account.name, account.id);
        }
        for (int i = rows.length() - 1; i >= 0; i--) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            if (!(row.opt("merchant") instanceof String) || !(row.opt("category") instanceof String)) continue;
            String merchant = row.optString("merchant");
            String categoryId = row.optString("category");
            if (key(merchant).isEmpty() || categoryId.length() > 64) continue;
            Object account = row.opt("account");
            long id = account instanceof String ? ids.getOrDefault(account, 0L)
                    : row.optLong("account", 0) == Ledger.UNASSIGNED_ACCOUNT ? Ledger.UNASSIGNED_ACCOUNT : 0;
            items.add(new Rule(merchant, categoryId, id));
        }
        return items;
    }
}
