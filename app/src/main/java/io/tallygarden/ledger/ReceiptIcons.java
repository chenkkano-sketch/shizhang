package io.tallygarden.ledger;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keep one copy of each imported thumbnail, even if its shortcut is later renamed or removed. */
final class ReceiptIcons {
    private static final String BACKUP = "receiptIcons";

    private ReceiptIcons() {}

    static Bitmap custom(Context context, String name, String key) {
        boolean demo = DemoMode.enabled(context);
        return FrequentApps.customBitmap(demo, key, () -> {
            FrequentApps.Item app = FrequentApps.find(context, name, demo);
            if (app != null && key.equals(app.iconKey)) return app.icon;
            try (Ledger ledger = new Ledger(context, demo)) {
                return read(ledger.getReadableDatabase(), key);
            }
        });
    }

    private static String read(SQLiteDatabase db, String key) {
        try (Cursor rows = db.rawQuery("SELECT value FROM ledger_extras WHERE key = ?", new String[]{key})) {
            return rows.moveToFirst() ? rows.getString(0) : null;
        }
    }

    private static void put(SQLiteDatabase db, String key, String icon) {
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("value", icon);
        db.insertWithOnConflict("ledger_extras", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    static void remember(SQLiteDatabase db, Context context, String name, String key, boolean demo) {
        if (!key.startsWith(FrequentApps.IMAGE)) return;
        FrequentApps.Item app = FrequentApps.find(context, name, demo);
        if (app != null && app.iconKey.equals(key)) put(db, key, app.icon);
        else if (read(db, key) == null) throw new IllegalArgumentException("平台图标已更改，请重新选择平台");
    }

    static void rememberTemplates(SQLiteDatabase db, Context context, JSONArray templates, boolean demo) {
        for (int i = 0; templates != null && i < templates.length(); i++) {
            JSONObject row = templates.optJSONObject(i);
            if (row != null) remember(db, context, row.optString("appName"), row.optString("appIcon"), demo);
        }
    }

    private static Set<String> usedKeys(LedgerBackup.Snapshot snapshot) {
        Set<String> keys = new HashSet<>();
        for (Ledger.Entry entry : snapshot.entries) {
            if (entry.appIcon.startsWith(FrequentApps.IMAGE)) keys.add(entry.appIcon);
        }
        JSONArray templates = snapshot.extras.optJSONArray("quick");
        for (int i = 0; templates != null && i < templates.length(); i++) {
            JSONObject template = templates.optJSONObject(i);
            if (template == null) continue;
            String key = template.optString("appIcon");
            if (key.startsWith(FrequentApps.IMAGE)) keys.add(key);
        }
        return keys;
    }

    static void backup(Ledger ledger, LedgerBackup.Snapshot snapshot, List<FrequentApps.Item> apps) throws JSONException {
        Set<String> keys = usedKeys(snapshot);
        // The settings already contain the current shortcuts, including their image data.
        for (FrequentApps.Item app : apps) keys.remove(app.iconKey);
        if (keys.isEmpty()) return;
        JSONObject icons = new JSONObject();
        for (String key : keys) {
            String icon = read(ledger.getReadableDatabase(), key);
            if (icon == null) throw new IllegalArgumentException("缺少流水的平台图标");
            icons.put(key, icon);
        }
        snapshot.settings.put(BACKUP, icons);
    }

    static void validate(LedgerBackup.Snapshot snapshot) throws JSONException {
        Set<String> keys = usedKeys(snapshot);
        if (keys.isEmpty()) return;
        if (snapshot.settings.has("frequentApps")) {
            for (FrequentApps.Item app : FrequentApps.decode(snapshot.settings.getJSONArray("frequentApps"))) {
                keys.remove(app.iconKey);
            }
        }
        JSONObject icons = snapshot.settings.optJSONObject(BACKUP);
        for (String key : keys) {
            String icon = icons == null ? null : icons.optString(key, null);
            if (icon == null || !FrequentApps.validImage(icon) || !key.equals(FrequentApps.iconKey(icon))) {
                throw new IllegalArgumentException("备份中的流水图标无效");
            }
        }
    }

    static void restore(SQLiteDatabase db, LedgerBackup.Snapshot snapshot) {
        Set<String> keys = usedKeys(snapshot);
        if (keys.isEmpty()) return;
        JSONArray apps = snapshot.settings.optJSONArray("frequentApps");
        for (int i = 0; apps != null && i < apps.length(); i++) {
            String icon = apps.optJSONObject(i).optString("icon");
            if (!icon.startsWith(FrequentApps.IMAGE)) continue;
            String key = FrequentApps.iconKey(icon);
            if (keys.remove(key)) put(db, key, icon);
        }
        JSONObject icons = snapshot.settings.optJSONObject(BACKUP);
        for (String key : keys) {
            if (icons == null || icons.isNull(key)) throw new IllegalArgumentException("备份缺少流水的平台图标");
            put(db, key, icons.optString(key));
        }
    }
}
