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
        if (entry.transfer != 0 || entry.rule != 0 || !merchant.isEmpty()) return 0;
        CategoryCatalog.Item item = new CategoryCatalog(context).find(entry.nativeCents > 0, entry.displayCategory());
        return item == null ? 0 : item.color;
    }

    static JSONObject retained(Ledger.Entry entry, JSONObject transactions) {
        JSONObject saved = transactions == null ? null : transactions.optJSONObject(Long.toString(entry.id));
        return saved != null && entry.note.equals(value(saved, "text")) ? saved.optJSONObject("raw") : null;
    }

    static ReceiptPresentation from(Context context, Ledger.Entry entry, JSONObject transactions) {
        String category = entry.transfer == 0 ? entry.displayCategory() : "转账";
        JSONObject saved = retained(entry, transactions);
        if (saved != null) {
            String title = value(saved, "title");
            String merchant = value(saved, "merchant");
            String remark = value(saved, "note");
            if (title.isEmpty() && !merchant.isEmpty()) title = ReferenceAssets.brandTitle(merchant);
            if (title.isEmpty()) title = remark.isEmpty() ? category : remark;
            return new ReceiptPresentation(title, merchant, remark);
        }
        String merchant = ReferenceAssets.entryMerchant(context, entry.note);
        String title = merchant.isEmpty() ? ReferenceAssets.entryTitle(entry.note, category) : ReferenceAssets.brandTitle(merchant);
        return new ReceiptPresentation(title, merchant, ReferenceAssets.entryRemark(entry.note, merchant));
    }

    private static String value(JSONObject object, String key) {
        return object.isNull(key) ? "" : object.optString(key, "");
    }
}
