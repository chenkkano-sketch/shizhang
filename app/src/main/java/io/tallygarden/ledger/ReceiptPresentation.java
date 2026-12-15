package io.tallygarden.ledger;

import android.content.Context;

import org.json.JSONObject;

final class ReceiptPresentation {
    final String title, merchant, remark;

    private ReceiptPresentation(String title, String merchant, String remark) {
        this.title = title;
        this.merchant = merchant;
        this.remark = remark;
    }

    ReceiptPresentation withoutRemark() {
        return new ReceiptPresentation(title, merchant, "");
    }

    int categoryBackdropColor(Context context, Ledger.Entry entry) {
        if (entry.transfer != 0 || entry.rule != 0 || !entry.appName.isEmpty() || !merchant.isEmpty()) return 0;
        CategoryCatalog.Item item = new CategoryCatalog(context).forEntry(entry);
        return item == null ? 0 : item.color;
    }

    static JSONObject retained(Ledger.Entry entry, JSONObject transactions) {
        JSONObject saved = transactions == null ? null : transactions.optJSONObject(Long.toString(entry.id));
        return saved != null && entry.note.equals(value(saved, "text")) ? saved.optJSONObject("raw") : null;
    }

    static ReceiptPresentation from(Context context, Ledger.Entry entry, JSONObject transactions) {
        if (entry.refundOf != 0) {
            return new ReceiptPresentation(entry.appName.isEmpty() ? "退款到账" : entry.appName + "退款", "", entry.note);
        }
        String category = entry.transfer == 0 ? entry.categoryPath() : "转账";
        String fallback = entry.appName.isEmpty() ? category : entry.appName;
        JSONObject saved = retained(entry, transactions);
        if (saved != null) {
            String title = value(saved, "title");
            String merchant = value(saved, "merchant");
            String remark = value(saved, "note");
            if (title.isEmpty() && !merchant.isEmpty()) title = ReferenceAssets.merchantTitle(context, merchant);
            if (title.isEmpty()) title = remark.isEmpty() ? fallback : remark;
            return new ReceiptPresentation(title, merchant, remark);
        }
        // With an explicit app, a separate merchant would have its own receipt metadata.
        // A remark such as "淘宝" is still just a remark.
        if (!entry.appName.isEmpty()) {
            return new ReceiptPresentation(entry.note.isEmpty() ? fallback : entry.note, "", entry.note);
        }
        String merchant = ReferenceAssets.entryMerchant(context, entry.note);
        String title = merchant.isEmpty() ? ReferenceAssets.entryTitle(entry.note, category) : ReferenceAssets.merchantTitle(context, merchant);
        return new ReceiptPresentation(title, merchant, ReferenceAssets.entryRemark(entry.note, merchant));
    }

    private static String value(JSONObject object, String key) {
        return object.isNull(key) ? "" : object.optString(key, "");
    }
}
