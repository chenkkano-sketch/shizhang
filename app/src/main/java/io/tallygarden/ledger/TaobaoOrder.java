package io.tallygarden.ledger;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Taobao can expose the order list behind an open detail sheet to accessibility. */
final class TaobaoOrder {
    private TaobaoOrder() {}

    private static final Pattern BLOCKED = Pattern.compile(
            "密码|验证码|身份验证|人脸识别|登录|聊天|按住说话|发送消息|输入消息|输入内容|群聊|"
            + "结算|提交订单|确认订单|立即购买|确认支付|确认付款|去支付|立即支付|去付款|收银台");
    private static final Pattern LIST = Pattern.compile("全部订单|我的订单|订单列表|搜索订单|筛选订单|批量管理");
    private static final Pattern NOT_PAID = Pattern.compile(
            "待付款|待支付|未付款|未支付|已取消|交易关闭|已退款|已申请退款|退款(?:中|处理中|成功|完成)");
    private static final Pattern STATUS = Pattern.compile(
            "待发货|待收货|已发货|已签收|已完成|交易成功|支付成功|付款成功|已支付|已付款");
    private static final Pattern DETAIL = Pattern.compile("商品总价|订单信息|订单编号|订单号");
    private static final Pattern TOTAL = Pattern.compile(
            "订单实付(?:款|金额)?|实付款|实付金额|实际支付(?:金额)?|合计实付|实付合计");
    // Keep a split or ambiguous second number from turning into an integer-only payment.
    private static final Pattern VALUE = Pattern.compile(
            "[:\\s]*(?:(?:¥|人民币|CNY)\\s*)?\\d[\\d.,]* *元?[ >›〉|]*(?:\\n(?![¥\\d.,])|$)");
    private static final Pattern PRIVATE = Pattern.compile(
            "收件|配送|送到|寄至|号码保护|单元|小区|[省市区县].*[街路巷]|[街路巷].*[号栋楼室]|\\d{3}|[＊*•]");

    static boolean candidate(String text) {
        if (text == null || text.isEmpty() || text.length() > 12_000) return false;
        String compact = text.replaceAll("[\\s\\p{Z}\\u200B-\\u200F\\uFEFF]", "");
        if (BLOCKED.matcher(compact).find()) return false;
        if (LIST.matcher(compact).find()) {
            // 待付款 may be a tab. Only the separately read, visible image may yield a draft.
            Matcher paid = TOTAL.matcher(compact);
            return compact.contains("待发货") && compact.contains("待收货") && paid.find() && paid.find();
        }
        if (NOT_PAID.matcher(compact).find()) return false;
        return (DETAIL.matcher(compact).find() || compact.contains("订单详情"))
                && (STATUS.matcher(compact).find() || TOTAL.matcher(compact).find());
    }

    static PaymentPage parse(String ocrText) {
        if (ocrText == null || ocrText.isEmpty() || ocrText.length() > 12_000) return null;
        String text = Normalizer.normalize(ocrText, Normalizer.Form.NFKC)
                .replace('\r', '\n').replaceAll("[\\u200B-\\u200F\\uFEFF]", "")
                .replaceAll("[\\p{Z}\\t]+", " ").replaceAll("(?m)^ +| +$", "")
                .replaceAll("(?<=[一-龥]) +(?=[一-龥])", "")
                .replaceAll("实\\s*付\\s*款", "实付款")
                .replaceAll("商\\s*品\\s*总\\s*价", "商品总价")
                .replaceAll("订\\s*单\\s*信\\s*息", "订单信息")
                .replaceAll("待\\s*发\\s*货|等待[卖商]家发货", "待发货")
                .replaceAll("待\\s*收\\s*货|等待买家确认收货", "待收货")
                .replaceAll("(?<=实付款)[:\\s]*[Yy](?=\\s*\\d)", "¥")
                .replaceAll("(?<=\\d)\\s*[.·。•]\\s*(?=\\d)", ".")
                .replaceAll("(?<!\\d\\d)(?<=\\d) +(?=\\d(?!\\d))", "")
                .replaceAll("(?<=\\d) +(?=订单信息|订单编号|订单号)", "\n");
        String compact = text.replaceAll("\\s+", "");
        if (BLOCKED.matcher(compact).find() || LIST.matcher(compact).find()
                || NOT_PAID.matcher(compact).find() || compact.contains("待发货待收货")
                || !DETAIL.matcher(text).find() || !STATUS.matcher(text).find()) return null;
        // Even identical totals can belong to separate orders. 实付价 is only a product price.
        Matcher paid = TOTAL.matcher(text);
        if (!paid.find() || !VALUE.matcher(text).region(paid.end(), text.length()).lookingAt() || paid.find()) return null;
        PaymentPage page = PaymentPage.parse(PaymentPage.TAOBAO, text);
        if (page == null || !"taobao".equals(page.icon) || PRIVATE.matcher(page.bill.merchant).find()) return null;
        return page;
    }
}
