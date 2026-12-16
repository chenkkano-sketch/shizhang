package io.tallygarden.ledger;

import java.util.regex.Pattern;

/** Shared receipt fragments for accessibility text, screenshots and window OCR. */
final class OrderText {
    private OrderText() {}

    static final String DELIVERY_BADGE = "(?:闪购(?:准时达|专送)|商[家户]自(?:行配送|配送|送)(?![费用]))";
    static final Pattern FLASH = Pattern.compile("闪购|饿了么|商家正在备餐|骑手已取餐|订单已送到指定位置|" + DELIVERY_BADGE);
    private static final Pattern BRANCH = Pattern.compile(
            "(?<=[\\p{L}\\d])\\r?\\n(?=\\([^()\\r\\n]{1,24}(?:店|分部)\\))");
    private static final Pattern WRAPPED = Pattern.compile(
            "(\\([^()\\r\\n]{1,20})\\r?\\n([^()\\r\\n]{1,20}(?:店|分部)\\))");
    private static final Pattern DECIMAL = Pattern.compile("(?<=\\d)\\s*[.·。•‧∙⋅]\\s*(?=\\d)");
    private static final Pattern YUAN = Pattern.compile("(实付(?:款|金额)?|实际支付|付款金额|支付金额|合计)[:\\s]*[Yy](?=\\s*\\d)");
    // JD can expose both column titles before the two prices, even in separate nodes.
    private static final Pattern SAVINGS_COLUMNS = Pattern.compile(
            "共减[:\\s]*合计[:\\s]*([-+]?¥?\\s*[0-9.,]+元?)(?:\\s+|(?=¥))(¥?\\s*[0-9.,]+元?)(?=$|[\\s>›»〉》])");
    private static final Pattern SHOP_DOT = Pattern.compile("(?<=\\p{L}) *[•·∙] *(?=\\p{L})");
    private static final Pattern BROKEN_PAID = Pattern.compile(
            "(?:实付(?:款|金额)?|实际支付(?:金额)?|实际付款|付款金额|支付金额|交易金额|合计)[:\\s]*¥?\\s*"
            + "(?:\\d[\\d.,]*[a-zA-Z](?![a-zA-Z])|\\d{1,9}\\s+\\d{1,2}(?= *元? *(?:[>›»〉》\\n]|$)))");

    static String joinBranches(String text) {
        String unwrapped = WRAPPED.matcher(text).replaceAll("$1$2");
        return BRANCH.matcher(unwrapped).replaceAll("");
    }

    // Only interpret a mark as a decimal between digits. Keep the separators of
    // shop names and grouped thousands independent from price punctuation.
    static String normalize(String text) {
        String joined = DECIMAL.matcher(text).replaceAll(".");
        if (joined.contains("计")) {
            joined = joined.replaceAll("合\\s+计", "合计").replaceAll("共\\s+减", "共减");
            joined = SAVINGS_COLUMNS.matcher(joined).replaceAll("共减$1 合计$2");
            // A lone value after both headings is ambiguous. Never take it as a total.
            joined = joined.replaceAll("共减[:\\s]*合计", "共减");
        }
        joined = YUAN.matcher(joined).replaceAll("$1¥");
        return SHOP_DOT.matcher(joined).replaceAll("·");
    }

    // Never read the "1" of "¥1Z4" or silently concatenate two fragments of an
    // uncertain total. An image-backed restoration already supplies the dot here.
    static boolean brokenPaid(String text) {
        return BROKEN_PAID.matcher(text).find();
    }
}
