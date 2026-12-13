package io.tallygarden.ledger;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Gate window capture using accessibility text, then independently check the visible OCR result. */
final class PaymentWindowText {
    private PaymentWindowText() {}

    private static final Pattern BLOCKED = Pattern.compile(
            "密码|验证码|身份验证|验证身份|安全验证|人脸识别|指纹验证|登录|聊天|群聊|按住说话|发送消息|输入消息|"
            + "输入内容|发消息|发送给|朋友圈|付款码|收款码|扫一扫|转账|结算|提交订单|确认订单|确认付款|确认支付|"
            + "立即购买|立即支付|立即付款|去支付|去付款|收银台|未支付|未付款|支付失败|付款失败|交易失败|"
            + "交易关闭|已取消|订单取消|已退款|已申请退款|退款成功|退款中|退款处理中|退款完成|部分退款|收款成功|收款到账");
    private static final Pattern LIST = Pattern.compile(
            "账单列表|搜索账单|筛选账单|月账单|全部订单|我的订单|订单列表|搜索订单|筛选订单|批量管理");
    private static final Pattern BILL_TITLE = Pattern.compile(
            "(?m)^(?:微信支付|支付宝)?(?:账单详情|交易详情|支付详情)(?:全部账单)?$");
    private static final Pattern SUCCESS = Pattern.compile(
            "(?m)^(?:(?:当前状态|交易状态)[:：]?|微信|支付宝)?(?:支付成功|付款成功|交易成功)(?=$|[:：￥¥0-9０-９])");
    private static final Pattern BILL_FIELD = Pattern.compile(
            "当前状态|支付时间|付款时间|交易单号|商户全称|付款方式|支付方式|商户名称|收款方|商品说明|返回商[家户]");
    private static final Pattern ORDER_TITLE = Pattern.compile("(?m)^(?:外卖|美团|淘宝闪购|饿了么)?订单详情$");
    private static final Pattern ORDER_STATUS = Pattern.compile(
            "已完成|已送达|订单已送到指定位置|已取餐|待取餐|待自提|已接单|正在备餐|备餐中|配送中|正在配送|骑手已取餐|"
            + "已支付|已付款|支付成功|付款成功|交易成功");
    private static final Pattern ORDER_FIELD = Pattern.compile(
            "订单信息|订单号|订单编号|下单时间|取[餐单]码|商品明细|价格明细|费用明细|闪购专送|闪购准时达");
    private static final Pattern FLASH = Pattern.compile("闪购|饿了么|商家正在备餐|骑手已取餐|订单已送到指定位置");
    private static final Pattern SUMMARY = Pattern.compile(
            "(?:价格明细|费用明细|总优惠|共优惠|优惠总额)[\\s:¥元\\d.,+\\-∧∨^]*实付|订单实付|合计实付|实付合计|实际支付");
    private static final Pattern DEBIT = Pattern.compile("(?m)^(?:-|¥\\s*-|支出)\\s*¥?\\s*\\d");
    // 改订单信息 is a button near the top of a Taobao delivery, not a second order.
    private static final Pattern ORDER_INFO = Pattern.compile("(?m)^订单信息");
    private static final Pattern MEAL = Pattern.compile("(?m)^实付(?:款|金额)?[:\\s]*¥?\\s*\\d");
    private static final Pattern SPLIT_NUMBER = Pattern.compile(
            "(?:¥|实付(?:款|金额)?|付款金额|支付金额|交易金额|支出)[:\\s]*\\d[\\d.,]*\\s+\\d");
    private static final Pattern PRIVATE = Pattern.compile(
            "收件|配送地址|送到|寄至|号码保护|单元|小区|[省市区县].*[街路巷]|[街路巷].*[号栋楼室]|\\d{5}|[＊*•]");

    static boolean candidate(String pkg, String text) {
        if (!PaymentPage.PACKAGES.contains(pkg) || text == null || text.isEmpty() || text.length() > 12_000) return false;
        String lines = text.replaceAll("[\\p{Z}\\t\\u200B-\\u200F\\uFEFF]", "").replaceAll("[，,\\r]", "\n");
        String compact = lines.replaceAll("\\s+", "");
        if (compact.isEmpty() || BLOCKED.matcher(compact).find()) return false;
        // Taobao sometimes exposes the list under a detail sheet. Only its own narrowly
        // identified list qualifies for a check; a list in the image never creates a bill.
        if (PaymentPage.TAOBAO.equals(pkg) && TaobaoOrder.candidate(text)) return true;
        if (LIST.matcher(compact).find() || compact.contains("待付款") || compact.contains("待支付")) return false;
        if (wallet(pkg)) {
            return BILL_TITLE.matcher(lines).find()
                    || (SUCCESS.matcher(lines).find() && BILL_FIELD.matcher(compact).find())
                    || (compact.contains("全部账单") && compact.contains("支付时间") && compact.contains("当前状态"));
        }
        return ORDER_TITLE.matcher(lines).find()
                || (ORDER_STATUS.matcher(compact).find() && ORDER_FIELD.matcher(compact).find());
    }

    static PaymentPage parse(String pkg, String raw) {
        if (!candidate(pkg, raw)) return null;
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
                .replace('\r', '\n').replace('−', '-').replace('—', '-')
                .replaceAll("[\\u200B-\\u200F\\uFEFF]", "").replaceAll("[\\p{Z}\\t]+", " ")
                .replaceAll("(?m)^ +| +$", "").replaceAll("(?<=[一-龥()]) +(?=[一-龥()])", "")
                .replaceAll("实\\s*付", "实付").replaceAll("总\\s*优\\s*惠", "总优惠")
                .replaceAll("(?<=实付)[:\\s]*[Yy](?=\\s*\\d)", "¥")
                .replaceAll("(?<=\\d)\\s*[.·。•]\\s*(?=\\d)", ".")
                .replaceAll("(?<!\\d\\d)(?<=\\d) +(?=\\d(?!\\d))", "");
        String compact = text.replaceAll("\\s+", "");
        if (LIST.matcher(compact).find() || BLOCKED.matcher(compact).find()) return null;
        if (PaymentPage.TAOBAO.equals(pkg) && !FLASH.matcher(compact).find()) {
            return TaobaoOrder.parse(text);
        }
        if (SPLIT_NUMBER.matcher(text).find()) return null;
        if (wallet(pkg)) {
            if (multiple(BILL_TITLE, text) || multiple(SUCCESS, text) || multiple(DEBIT, text)) return null;
        } else {
            if (multiple(ORDER_TITLE, text) || multiple(ORDER_INFO, text) || multiple(SUMMARY, text)) return null;
            boolean summary = SUMMARY.matcher(text).find();
            if (PaymentPage.TAOBAO.equals(pkg) || PaymentPage.ELEME.equals(pkg)) {
                // Even a single visible 实付 can be a dish or a delivery fee.
                if (!summary) return null;
            } else if (!summary && multiple(MEAL, text)) return null;
        }
        // Reuse only the strict paid-page parser. Manual OCR's lone-price fallback is unsafe here.
        PaymentPage page = PaymentPage.parse(pkg, text);
        if (page == null || "taobao".equals(page.icon) || PRIVATE.matcher(page.bill.merchant).find()
                || PRIVATE.matcher(page.bill.remark).find()) return null;
        return page;
    }

    private static boolean wallet(String pkg) {
        return PaymentPage.WECHAT.equals(pkg) || PaymentPage.ALIPAY.equals(pkg);
    }

    private static boolean multiple(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() && matcher.find();
    }
}
