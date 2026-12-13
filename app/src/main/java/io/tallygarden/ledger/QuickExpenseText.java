package io.tallygarden.ledger;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A stricter check for skipping review. A rejected screenshot still gets the regular editor. */
final class QuickExpenseText {
    private QuickExpenseText() {}

    private static final Pattern UNSAFE = Pattern.compile(
            "待付|待支付|待买家付款|未付|未支付|去付|去支付|立即付|立即支付|确认付|确认支付|支付中|付款中|等待支付|"
            + "交易中|失败|关闭|取消|撤销|退款|退货中|已退|退回|转账|转入|转出|转给|收入|入账|到账|"
            + "收款成功|收款金额|微信收款|实收|(?<!对方)已收款|付款码|收款码|密码|验证码|聊天|按住说话|"
            + "购物车|结算|收银台|提交订单|确认订单|立即购买|商品详情|预估实付|预计实付|单品实付|待下单|"
            + "全部订单|我的订单|订单列表|搜索订单|账单列表|交易列表|搜索账单|筛选账单|本月支出|支出合计|总支出|支出明细|"
            + "美元|美金|欧元|港元|港币|英镑|日元|韩元|澳元|台币|加元|新币|外币|汇率|[$€£₩]|"
            + "USD|EUR|JPY|HKD|GBP|AUD|CAD|TWD|KRW|SGD|THB", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNCERTAIN = Pattern.compile(
            "未知|不详|未识别|未填写|无商家|其他商家|点击|添加商家|付款码|收款码|地址|收件|收货|单元|"
            + "[街路巷].*[号栋楼室]|\\.{2}|[?*•…]|\\d{5}|^(?:商家|商户|店铺|门店|个人|其他|淘宝闪购|美团外卖)$");
    private static final Pattern SUCCESS = Pattern.compile("支付成功|交易成功|付款成功");
    private static final Pattern BILL = Pattern.compile("账单详情|交易详情");
    private static final Pattern ORDER = Pattern.compile("订单详情");
    private static final Pattern OWNER = Pattern.compile(
            "(?m)^(?:商户名称|商家名称|商户全称|商家全称|收款方(?!式)|交易对方|店铺名称|门店名称)");
    private static final Pattern CREDIT = Pattern.compile("(?m)^\\+¥?\\d|^¥\\+\\d");
    private static final Pattern PRICE = Pattern.compile(
            "(?m)-?¥-?\\d[\\d,.]*|^-?\\d[\\d,]*\\.\\d{1,2}$|^-\\d+$|\\d[\\d,.]*元");
    private static final Pattern CONTEXT = Pattern.compile(
            "(?:实付(?:款|金额)?|实际支付|实际付款|已付款|已支付|付款成功|支付成功|交易成功|"
            + "支出(?:金额)?|付款金额|支付金额|交易金额|优惠|折扣|余额|抵扣|红包|运费|原价|商品总价)(?:\\(元\\))?:?$");
    private static final Pattern CHARGE = Pattern.compile(
            "(?:实付(?:款|金额|合计)?|实际支付(?:金额)?|实际付款|已付款|已支付|付款成功|支付成功|交易成功|"
            + "(?:付款|支付|交易|消费)金额|支出(?:金额)?)(?:\\(元\\))?[:\\s]*(?=[+-]?(?:¥|人民币|CNY|[Yy]?\\d))");
    private static final Pattern PAID_LINE = Pattern.compile(
            "(?m)^(?:(?:合计|订单|总计|共|总)?实付(?:款|金额|合计)?|实际支付(?:金额)?|实际付款|已付款|已支付|"
            + "付款成功|支付成功|交易成功|支出(?:金额)?)(?:\\(元\\))?[:\\s]*(?:¥|人民币|CNY)?"
            + "(?:\\d{1,3}(?:,\\d{3}){1,2}|\\d{1,9})(?:\\.\\d{1,2})?(?:元|圆|CNY)?[>›〉]?$");
    private static final Pattern FLASH = Pattern.compile("闪购|饿了么|商家正在备餐|骑手已取餐|订单已送到指定位置");
    private static final Pattern SUMMARY = Pattern.compile(
            "(?:价格明细|费用明细|总优惠|共优惠|优惠总额)[\\s:¥元\\d.,+\\-∧∨^]*实付|订单实付|合计实付|实付合计");
    private static final Pattern SPLIT_PRICE = Pattern.compile(
            "(?:¥|实付(?:款|金额)?|付款金额|支付金额|交易金额|支出)[:\\s]*\\d[\\d.,]*\\s+\\d");

    static boolean certainMerchant(String merchant) {
        return merchant != null && merchant.trim().length() >= 2 && !UNCERTAIN.matcher(merchant).find();
    }

    static boolean eligible(String ocrText, AutoBillParser.Result draft) {
        if (ocrText == null || ocrText.isEmpty() || ocrText.length() > 12_000 || draft == null || draft.income
                || draft.cents <= 0 || !certainMerchant(draft.merchant)) return false;
        String raw = Normalizer.normalize(ocrText, Normalizer.Form.NFKC)
                .replace('−', '-').replace('—', '-').replace('\r', '\n')
                .replaceAll("[\\u200B-\\u200F\\uFEFF]", "").replaceAll("[\\p{Z}\\t]+", " ")
                .replaceAll("(?<=\\d)\\s*[.·。•]\\s*(?=\\d)", ".")
                .replaceAll("(?<!\\d\\d)(?<=\\d) +(?=\\d(?!\\d))", "");
        if (SPLIT_PRICE.matcher(raw).find()) return false;
        String lines = raw.replace(" ", "").replaceAll("\\n+", "\n").trim();
        String compact = lines.replace("\n", "");
        // These are actions on already paid orders, not their current status.
        boolean shopping = compact.contains("商品总价") && compact.contains("订单信息")
                && (compact.contains("待发货") || compact.contains("待收货") || compact.contains("已发货"));
        if (shopping) compact = compact.replace("加入购物车退款商品总价", "商品总价");
        if (compact.contains("商家正在备餐")) compact = compact.replaceAll("取消订单(?!成功|中|已)", "");
        if (UNSAFE.matcher(compact).find() || CREDIT.matcher(lines).find()
                || multiple(SUCCESS, lines) || multiple(BILL, lines) || multiple(ORDER, lines)
                || multiple(OWNER, lines)) return false;

        AutoBillParser.Result actual = AutoBillParser.parse(ocrText);
        if (actual.income || actual.cents != draft.cents || !draft.merchant.equals(actual.merchant)) return false;
        String shop = draft.merchant.replace(" ", "");
        if (compact.contains("送至" + shop) || compact.contains("收货地址" + shop)
                || compact.contains("配送地址" + shop)) return false;

        boolean success = SUCCESS.matcher(lines).find();
        if (!success && FLASH.matcher(compact).find()) {
            // Ignore individual dishes only when there is one independently readable order total.
            Matcher summary = SUMMARY.matcher(lines);
            if (!summary.find()) return false;
            String total = lines.substring(summary.start());
            return !summary.find() && CHARGE.matcher(total).find() && !multiple(CHARGE, total)
                    && AutoBillParser.parse(total).cents == draft.cents;
        }
        if (multiple(CHARGE, lines)) return false;
        if (shopping) return matches(TaobaoOrder.parse(raw), draft);
        boolean order = ORDER.matcher(lines).find() && (compact.contains("实付款") || compact.contains("订单信息"));
        if (!order && (compact.contains("商品明细") || compact.contains("单价")
                || compact.contains("配送费") || compact.contains("商品清单"))) return false;
        if (compact.contains("团购详情") || compact.contains("美团券")) {
            return (compact.contains("已使用") || compact.contains("待使用"))
                    && compact.contains("实付") && CHARGE.matcher(lines).find();
        }
        if (!order && hasExtraPrice(lines, success)) return false;
        if (success && matches(PaymentPage.parse(PaymentPage.ALIPAY, raw), draft)) return true;
        // Other apps and cropped receipts must show a standalone, explicit debit. A price,
        // a due amount or a product line ending in 实付 is insufficient.
        Matcher paid = PAID_LINE.matcher(lines.replaceAll("(?m)^(支出(?:金额)?:?)-(?!-)", "$1"));
        return paid.find() && AutoBillParser.parse(paid.group()).cents == draft.cents;
    }

    private static boolean hasExtraPrice(String lines, boolean success) {
        // A wallet's signed headline may be the one amount without a label of its own.
        boolean allowHeadline = success && !CHARGE.matcher(lines).find();
        Matcher prices = PRICE.matcher(lines);
        while (prices.find()) {
            int end = prices.start();
            if (end > 0 && lines.charAt(end - 1) == '\n') end--;
            if (CONTEXT.matcher(lines.substring(lines.lastIndexOf('\n', end - 1) + 1, end)).find()) continue;
            if (!allowHeadline) return true;
            allowHeadline = false;
        }
        return false;
    }

    private static boolean matches(PaymentPage page, AutoBillParser.Result draft) {
        return page != null && page.bill.cents == draft.cents && draft.merchant.equals(page.bill.merchant);
    }

    private static boolean multiple(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() && matcher.find();
    }
}
