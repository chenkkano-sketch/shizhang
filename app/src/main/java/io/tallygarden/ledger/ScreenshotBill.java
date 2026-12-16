package io.tallygarden.ledger;

import java.util.regex.Pattern;

/** A prompt may keep a draft for review, never the screenshot or full OCR text. */
final class ScreenshotBill {
    private static final Pattern RECEIPT = Pattern.compile(
            "账单详情|交易详情|订单详情|团购详情|微信支付|支付成功|付款成功|交易成功|收款成功|收款到账|退款成功|"
            + "收到转账|转账-?转给|付款方式|支付方式|" + OrderText.DELIVERY_BADGE + "|"
            + "(?m)^(?:交易对方|付款给|收款(?:人|方(?!式)|单位|商户|商家)|店名|经营商家|"
            + "(?:商家|商户|商铺|店铺|门店|卖家)(?:名称|全称|简称|昵称|名|信息|[: ]|$))");

    final AutoBillParser.Result draft;
    final boolean quickEligible;

    private ScreenshotBill(AutoBillParser.Result draft, boolean quickEligible) {
        this.draft = draft;
        this.quickEligible = quickEligible;
    }

    static ScreenshotBill parse(String text, boolean allowQuick) {
        if (!FloatingBill.mayRead(text) || text.trim().isEmpty()) return null;
        String normalized = PaymentPage.normalize(text);
        if (normalized.contains("合计")) {
            String checked = JdOrder.checkTotal(normalized);
            if (checked.isEmpty()) return null;
            if (!checked.equals(normalized)) {
                normalized = text = checked;
                allowQuick = false;
            }
        }
        boolean receipt = RECEIPT.matcher(normalized).find() || RECEIPT.matcher(normalized.replace(" ", "")).find();
        AutoBillParser.Result raw = AutoBillParser.parse(text, receipt);
        AutoBillParser.Result draft = MerchantSuggestions.enrich(normalized, raw);
        // A heading such as 游戏商店, a note or a list of suggestions alone is insufficient.
        if (draft.cents == 0 && (!receipt || !QuickExpenseText.certainMerchant(draft.merchant))) return null;
        boolean quick = allowQuick && raw.merchant.equals(draft.merchant) && QuickExpenseText.eligible(text, raw);
        return new ScreenshotBill(draft, quick);
    }
}
