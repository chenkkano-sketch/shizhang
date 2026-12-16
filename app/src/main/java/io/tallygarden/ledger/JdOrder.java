package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cross-check a clipped order total. A product price is never itself the order payment. */
final class JdOrder {
    private JdOrder() {}

    private static final String PRICE = "(\\d{1,7}(?:\\.\\d{1,2})?)(?![\\d.])";
    private static final Pattern SUMMARY = Pattern.compile(
            "共减[:\\s]*[-¥]*\\s*" + PRICE + "元?\\s*合计[:\\s]*¥?\\s*" + PRICE);
    private static final Pattern ITEM = Pattern.compile("到手价?[:\\s]*¥\\s*" + PRICE);
    private static final Pattern ORIGINAL = Pattern.compile("¥\\s*" + PRICE);
    private static final Pattern EXTRA = Pattern.compile(
            "运费|服务费|抵扣|红包|退款成功|已退款|补贴|定金|尾款|数量[:×xX*]?(?!1(?!\\d))\\d");
    private static final Pattern TOTAL = Pattern.compile(
            "合\\s*计[:：\\s]*[¥￥Yy]?\\s*([0-9０-９][0-9０-９ .．·。•]{0,16}[0-9０-９])\\s*[>›»〉》]?\\s*$");

    static String amount(String row) {
        Matcher match = TOTAL.matcher(row);
        return match.find() ? number(match.group(1)) : "";
    }

    static boolean summary(String text, long cents) {
        Matcher match = SUMMARY.matcher(PaymentPage.normalize(text).replace(" ", ""));
        return match.find() && cents(match.group(2)) == cents && !match.find();
    }

    private static String number(String value) {
        return OrderText.normalize(Normalizer.normalize(value, Normalizer.Form.NFKC))
                .replaceAll("[¥\\s]", "");
    }

    // Text alone cannot tell whether the left edge of the price is missing. If the
    // breakdown contradicts it, request the image rather than accepting a short suffix.
    static String checkTotal(String text) {
        if (!text.contains("合计")) return text;
        text = text.replaceAll("(合计[:\\s]*¥?\\s*\\d)\\s+(\\d\\.\\d{1,2})(?![\\d.])", "$1$2");
        return clippedPrice(text).isEmpty() ? text : "";
    }

    // Only repair a leading digit if the pixels prove it exists and the remaining
    // digits agree. A blank result prevents falling back to a price elsewhere.
    static String verify(String history, String row, int wholeDigits, String isolated) {
        Matcher match = TOTAL.matcher(row);
        if (!match.find()) return row;
        String before = number(match.group(1));
        if (!before.matches("\\d+\\.\\d{2}") || before.indexOf('.') + 1 != wholeDigits) return row;
        String reread = number(isolated);
        String check = clippedPrice(PaymentPage.normalize(history + "\n" + row));
        boolean valid = reread.matches("[1-9]\\d*\\.\\d{2}") && reread.indexOf('.') == wholeDigits;
        if (valid && (!reread.substring(1).equals(before) || !check.isEmpty() && !check.equals(reread))) return "";
        String full = valid ? reread : check;
        if (full.length() != before.length() + 1 || !full.endsWith(before)) return "";
        return row.substring(0, match.start(1)) + full + row.substring(match.end(1));
    }

    // Independent evidence for one missing leading digit: original prices minus
    // savings must exactly match the visible suffix. Rounded 到手 prices only
    // corroborate the scale, and never supply the final cents.
    private static String clippedPrice(String text) {
        if (!text.contains("共减") || !text.contains("到手")) return "";
        String compact = text.replace(" ", "");
        Matcher summary = SUMMARY.matcher(compact);
        if (!summary.find() || EXTRA.matcher(compact).find()) return "";
        String items = compact.substring(0, summary.start());
        String total = summary.group(2);
        long savings = cents(summary.group(1));
        if (summary.find() || !total.matches("\\d+\\.\\d{2}")) return "";
        Matcher item = ITEM.matcher(items);
        long list = 0, net = 0;
        int count = 0;
        while (item.find()) {
            int next = items.indexOf("到手", item.end());
            Matcher original = ORIGINAL.matcher(items).region(item.end(), next < 0 ? items.length() : next);
            if (!original.find()) return "";
            long price = cents(original.group(1)), discounted = cents(item.group(1));
            if (price < discounted || original.find()) return "";
            list += price;
            net += discounted;
            count++;
        }
        long expected = list - savings;
        if (count < 2 || expected <= 0 || Math.abs(expected - net) > 5L * count) return "";
        String full = BigDecimal.valueOf(expected, 2).toPlainString();
        return full.length() == total.length() + 1 && full.endsWith(total) ? full : "";
    }

    private static long cents(String value) {
        return new BigDecimal(value).movePointRight(2).longValueExact();
    }
}
