package io.tallygarden.ledger;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Personal spelling corrections, separate from the category/account of the final store. */
final class MerchantNames {
    static final String BACKUP = "merchantNameCorrections";
    private static final String PREFIX = "merchantName.";
    private static final String RECEIPT_SOURCE = "kuikuiRecognizedMerchant";
    private static final String[] ALL = {PREFIX + "*"};
    private MerchantNames() {}

    static final class Change {
        final String source, target;

        Change(String source, String target) {
            this.source = source.trim();
            this.target = target.trim();
        }

        boolean valid() {
            return validName(source) && validName(target)
                    && !MerchantCorrections.key(source).equals(MerchantCorrections.key(target));
        }

        JSONObject json() throws JSONException {
            return new JSONObject().put("source", source).put("target", target);
        }
    }

    private static boolean validName(String name) {
        return name.length() <= 80 && !MerchantCorrections.key(name).isEmpty()
                && !name.contains(" · ") && !name.contains("\n") && !name.contains("\r") && name.indexOf('\0') < 0;
    }

    private static Change read(JSONObject json) {
        if (json == null || !(json.opt("source") instanceof String) || !(json.opt("target") instanceof String)) return null;
        Change change = new Change(json.optString("source"), json.optString("target"));
        return change.valid() ? change : null;
    }

    private static Change read(Cursor cursor) {
        try {
            return read(new JSONObject(cursor.getString(0)));
        } catch (JSONException invalid) {
            return null;
        }
    }

    static String lookup(SQLiteDatabase db, String source) {
        if (!validName(source)) return source;
        try (Cursor c = db.rawQuery("SELECT value FROM ledger_extras WHERE key = ?",
                new String[]{PREFIX + MerchantCorrections.key(source)})) {
            Change change = c.moveToFirst() ? read(c) : null;
            // Always use the user's exact replacement once. Never chain rules through
            // another OCR result or collapse unrelated branches to the same store.
            return change == null ? source : change.target;
        }
    }

    static AutoBillParser.Result apply(SQLiteDatabase db, AutoBillParser.Result raw) {
        if (raw.income) return raw;
        String corrected = lookup(db, raw.merchant);
        List<String> choices = new ArrayList<>();
        if (!corrected.equals(raw.merchant)) {
            choices.add(corrected);
            choices.add(raw.merchant); // Choosing the original spelling can undo this correction.
        }
        // A weak candidate stays a candidate, even if the user has corrected it before.
        for (String candidate : raw.merchantSuggestions) {
            if (candidate.equals(raw.merchant)) continue;
            String name = lookup(db, candidate);
            if (!name.equals(candidate)) choices.add(name);
        }
        if (choices.isEmpty()) return raw;
        String remark = raw.merchant.equals(raw.remark) ? corrected : raw.remark;
        return new AutoBillParser.Result(raw.cents, remark, false, corrected,
                MerchantSuggestions.merge(choices, raw.merchantSuggestions));
    }

    // Only a bill with an explicit recognition source can teach us on a later
    // edit. A hand-entered merchant, imported payee or remark is not OCR evidence.
    static Change edited(JSONObject transactions, Ledger.Entry before, String merchant) {
        if (before == null || before.nativeCents >= 0 || before.rule != 0 || before.refundOf != 0) return null;
        JSONObject receipt = ReceiptPresentation.retained(before, transactions);
        if (receipt == null || !(receipt.opt(RECEIPT_SOURCE) instanceof String)
                || !(receipt.opt("merchant") instanceof String) || receipt.has("billImportHash")) return null;
        String source = receipt.optString(RECEIPT_SOURCE), previous = receipt.optString("merchant");
        if (!validName(source) || !validName(previous) || previous.equals(merchant)) return null;
        return new Change(source, previous);
    }

    static void markReceipt(JSONObject transactions, long id, String source) throws JSONException {
        if (transactions == null || !validName(source)) return;
        JSONObject saved = transactions.optJSONObject(Long.toString(id));
        JSONObject raw = saved == null ? null : saved.optJSONObject("raw");
        if (raw != null) raw.put(RECEIPT_SOURCE, source);
    }

    static void remember(SQLiteDatabase db, Change reading, String saved) {
        // A confirmation with no name edit must not re-create a deleted rule.
        if (reading.target.equals(saved) || !validName(reading.source) || !validName(saved)) return;
        Change change = new Change(reading.source, saved);
        if (change.valid()) put(db, change);
        else remove(db, reading.source);
    }

    static void put(SQLiteDatabase db, Change change) {
        if (!change.valid()) throw new IllegalArgumentException("请填写两个不同的有效商家名称");
        ContentValues row = new ContentValues();
        row.put("key", PREFIX + MerchantCorrections.key(change.source));
        try {
            row.put("value", change.json().toString());
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("无法保存店名纠错", invalid);
        }
        db.insertWithOnConflict("ledger_extras", null, row, SQLiteDatabase.CONFLICT_REPLACE);
    }

    static void remove(SQLiteDatabase db, String source) {
        db.delete("ledger_extras", "key = ?", new String[]{PREFIX + MerchantCorrections.key(source)});
    }

    static void update(Ledger ledger, Change previous, Change next) {
        SQLiteDatabase db = ledger.getWritableDatabase();
        db.beginTransaction();
        try {
            boolean same = previous != null && MerchantCorrections.key(previous.source)
                    .equals(MerchantCorrections.key(next.source));
            if (!same && !lookup(db, next.source).equals(next.source)) {
                throw new IllegalArgumentException("这个店名已经设置了纠错，请在列表中修改");
            }
            if (previous != null && !same) remove(db, previous.source);
            put(db, next);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static void clear(SQLiteDatabase db) {
        db.delete("ledger_extras", "key GLOB ?", ALL);
    }

    static List<Change> list(Ledger ledger) {
        List<Change> changes = new ArrayList<>();
        try (Cursor c = ledger.getReadableDatabase().rawQuery(
                "SELECT value FROM ledger_extras WHERE key GLOB ? ORDER BY rowid DESC", ALL)) {
            while (c.moveToNext()) {
                Change change = read(c);
                if (change != null) changes.add(change);
            }
        }
        return changes;
    }

    static JSONArray backup(List<Change> changes) throws JSONException {
        JSONArray rows = new JSONArray();
        for (Change change : changes) rows.put(change.json());
        return rows;
    }

    static List<Change> restore(JSONArray rows) {
        if (rows == null) return Collections.emptyList();
        List<Change> changes = new ArrayList<>();
        for (int i = rows.length() - 1; i >= 0; i--) {
            Change change = read(rows.optJSONObject(i));
            if (change != null) changes.add(change);
        }
        return changes;
    }
}
