package io.tallygarden.ledger;

import java.util.List;
import java.util.regex.Pattern;

/** Main-thread state. Only a window ID, package and timestamps survive a node scan. */
final class WindowCaptureGate {
    private static final Pattern CARD_LINK = Pattern.compile("(?:^|[\\s,，])账单详情(?=$|[\\s,，])");
    private static final Pattern CARD_AMOUNT = Pattern.compile(
            "(?:[¥￥][\\s,，]*\\d{1,9}(?:\\.\\d{1,2})?|\\d{1,9}(?:\\.\\d{1,2})?\\s*元)(?=$|[\\s,，])");
    private String pkg;
    private int window;
    private long lastEvent, titleUntil, nextCapture, flashListUntil;
    private int flashListWindow;
    private int attempts;

    // WeChat's receipt opens an otherwise anonymous WebView. A chat link or a
    // generic WebView alone is never enough. Only the boolean leaves this call.
    static boolean receipt(List<CharSequence> parts, CharSequence description) {
        if (parts.size() > 48) return false;
        // Depending on the view, Android supplies separate fields or one comma-separated label.
        StringBuilder fields = new StringBuilder();
        for (CharSequence part : parts) {
            if (part != null && part.length() <= 512) fields.append(part).append('\n');
            if (fields.length() > 1024) return false;
        }
        if (description != null && description.length() <= 512) fields.append(description);
        return CARD_LINK.matcher(fields).find() && CARD_AMOUNT.matcher(fields).find();
    }

    static boolean title(String pkg, CharSequence value) {
        if (value == null || value.length() > 24) return false;
        String heading = value.toString().trim();
        if (PaymentPage.WECHAT.equals(pkg) || PaymentPage.ALIPAY.equals(pkg)) {
            return heading.matches("(?:微信支付|支付宝)?(?:账单详情|交易详情|支付详情)");
        }
        return PaymentPage.PACKAGES.contains(pkg) && heading.matches("(?:美团|外卖|淘宝闪购|饿了么)?订单详情");
    }

    // In Taobao the Flash order list is native, but the next mini-app window
    // can expose only a back button and menus. A mini-app alone is not a signal.
    static boolean flashList(String text) {
        return text.contains("闪购") && text.contains("全部订单") && text.contains("配送费")
                && text.contains("实付款");
    }

    void sawFlashList(int id, long now) {
        flashListWindow = id;
        flashListUntil = now + 15_000;
    }

    boolean fromFlashList(int id, long now) {
        return now < flashListUntil && id >= 0 && id != flashListWindow;
    }

    void event(String source, int id, boolean title, boolean navigation, long now) {
        if (!PaymentPage.TAOBAO.equals(source)) flashListUntil = 0;
        if (!source.equals(pkg) || window != id || navigation || now - lastEvent > 4_000) {
            titleUntil = 0;
            attempts = 2;  // One retry for a sheet or WebView still rendering over a list.
        }
        pkg = source;
        window = id;
        lastEvent = now;
        if (title) titleUntil = now + 4_000;
    }

    boolean hasTitle(long now) {
        return titleUntil != 0 && now < titleUntil;
    }

    // A delayed attempt must re-read the active tree before it can capture anything.
    long delay(long now) {
        if (attempts == 0) return -1;
        return Math.max(0, nextCapture - now);
    }

    void captured(long now) {
        attempts--;
        nextCapture = now + 2_400;
    }

    void cancel() {
        pkg = null;
        flashListUntil = 0;
        titleUntil = 0;
        attempts = 0;
        // Retain the rate limit across app switches and cancellations.
    }
}
