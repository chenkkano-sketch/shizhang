package io.tallygarden.ledger;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The tap-to-read allowlist is deliberately independent of automatic payment detection. */
final class FloatingBill {
    static final String JD = "com.jingdong.app.mall";
    static final String PDD = "com.xunmeng.pinduoduo";
    static final List<String> PACKAGES = Collections.unmodifiableList(Arrays.asList(
            PaymentPage.TAOBAO, PaymentPage.ALIPAY, JD, PaymentPage.MEITUAN, PDD));

    private static final Pattern PRIVATE = Pattern.compile(
            "密码|验证码|身份验证|验证身份|安全验证|指纹验证|人脸识别|登录|付款码|收款码|支付码|扫一扫|"
            + "按住说话|聊天记录|输入消息|发送消息|群聊");
    private static final Pattern NOT_A_BILL = Pattern.compile(
            "待支付|待付款|等待付款|等待买家付款|未付款|未支付|去支付|去付款|立即支付|立即付款|确认付款|确认支付|"
            + "支付失败|付款失败|交易失败|交易关闭|订单关闭|已关闭|已取消|取消成功|订单取消|已退款|退款中|"
            + "退款成功|退款完成|部分退款|已申请退款|退款到账|退款处理中|提交订单|确认订单|收银台|"
            + "全部订单|我的订单|订单列表|搜索订单|账单列表|筛选账单|搜索账单|月账单|"
            + "预估实付|预计实付|USD|HKD|JPY|EUR|美元|港币|港元|日元|欧元|[$€£₩]");
    private static final Pattern LABEL = Pattern.compile(
            "(?m)(?:^|[ :])(?:(?:订单|合计|总计|总)?实付(?:款|合计|总额|金额)?|实际付款|实际支付(?:金额)?|"
            + "已支付|已付款|付款金额|支付金额|支付成功|付款成功|交易金额|支出(?:金额)?|收入(?:金额)?|收款成功)"
            + "[:\\s]*[+\\-]?(?:¥|人民币|CNY)?[+\\-]?\\s*\\d");
    private static final Pattern SIGNED = Pattern.compile("(?m)^(?:¥?[-+]|[-+]¥)\\s*\\d");
    private static final Pattern CONTACT = Pattern.compile(
            "(?m)^(?:联系方式|配送地址|收货地址|收件地址|送至|配送至|收货人|收件人|联系人|手机号|取单码|取餐码)[: ]*\\n?[^\\n]*$");
    private static final Pattern PERSONAL = Pattern.compile(
            "配送地址|收件|送达地址|寄至|收货|号码保护|单元|小区|[省市区县].*[街路巷]|[街路巷].*[号栋楼室]|\\d{5}|[*•]");
    private static final Pattern MULTIPLE = Pattern.compile("(?m)^(?:订单号|订单编号|订单详情|交易单号|账单详情)");

    private FloatingBill() {}

    static boolean mayRead(String text) {
        return text != null && text.length() <= 12_000 && !PRIVATE.matcher(text.replaceAll("\\s+", "")).find();
    }

    static boolean mayCapture(String text) {
        return mayRead(text) && !NOT_A_BILL.matcher(text.replaceAll("\\s+", "")).find();
    }

    static List<String> names(String text) {
        return mayCapture(text) && !multipleOrders(PaymentPage.normalize(text))
                ? MerchantSuggestions.names(text) : Collections.emptyList();
    }

    // When a total is already available, an optional image may only add choices. Never
    // replace the amount or import a store from a different order in the same window.
    static PaymentPage combine(String pkg, PaymentPage original, String image) {
        PaymentPage scanned = parse(pkg, image);
        if (original == null) return scanned == null ? blank(pkg).withSuggestions(names(image)) : scanned;
        if (scanned == null || scanned.bill.cents != original.bill.cents || scanned.bill.income != original.bill.income
                || original.orderHash != 0 && scanned.orderHash != 0 && original.orderHash != scanned.orderHash
                || original.time != null && scanned.time != null && !original.time.equals(scanned.time)) return original;
        return original.withSuggestions(scanned.bill.merchantSuggestions);
    }

    static PaymentPage parse(String pkg, String raw) {
        if (!PACKAGES.contains(pkg) || !mayRead(raw) || raw.isEmpty()) return null;
        String text = PaymentPage.normalize(raw)
                .replaceAll("(?<=[一-龥]) +(?=[一-龥])", "")
                .replaceAll("(?<=实付)(?:金额|款)?\\s*\\((?:(?:含|免|包)运费|含配送费|含邮费|含运费[¥\\d.]+元?)\\)", "")
                .replaceAll("实付总额|实际付款", "实付金额");
        if (NOT_A_BILL.matcher(text.replaceAll("\\s+", "")).find() || multipleOrders(text)) return null;

        // Prefer the strict order totals (in particular, Taobao delivery subtotals are not bills).
        PaymentPage strict = PaymentPage.parse(pkg, text);
        if (strict == null && PaymentPage.TAOBAO.equals(pkg)) strict = TaobaoOrder.parse(text);
        if (strict != null) {
            if (PaymentPage.MEITUAN.equals(pkg) && !text.contains("外卖") && !text.contains("骑手")) {
                return page(pkg, text, strict.bill);
            }
            return strict;
        }
        boolean wallet = PaymentPage.ALIPAY.equals(pkg);
        if (!LABEL.matcher(text).find() && !(wallet && (text.contains("账单详情") || text.contains("交易详情"))
                && SIGNED.matcher(text).find())) return null;
        if (OrderText.FLASH.matcher(text).find() && !text.matches("(?s).*(?:价格明细|费用明细|总优惠|合计实付|订单实付).*")) return null;
        AutoBillParser.Result draft = AutoBillParser.parse(CONTACT.matcher(text).replaceAll(""));
        if (draft.cents <= 0 || (!wallet && draft.income)) return null;
        return page(pkg, text, draft);
    }

    // A number and a title often coexist on a single order. Two of either indicate a list.
    private static boolean multipleOrders(String text) {
        boolean title = false, number = false;
        Matcher match = MULTIPLE.matcher(text);
        while (match.find()) {
            if (match.group().endsWith("详情")) {
                if (title) return true;
                title = true;
            } else {
                if (number) return true;
                number = true;
            }
        }
        return false;
    }

    static PaymentPage blank(String pkg) {
        return page(pkg, "", new AutoBillParser.Result(0, "", false));
    }

    private static PaymentPage page(String pkg, String text, AutoBillParser.Result draft) {
        String name, icon, category = "shopping";
        switch (pkg) {
            case PaymentPage.TAOBAO: name = "淘宝"; icon = "taobao"; break;
            case PaymentPage.ALIPAY: name = "支付宝"; icon = "alipay"; category = "other"; break;
            case PaymentPage.MEITUAN: name = "美团"; icon = "meituan"; category = "food"; break;
            case JD: name = "京东"; icon = "jd"; break;
            case PDD: name = "拼多多"; icon = "pinduoduo"; break;
            default: throw new IllegalArgumentException("不支持此应用");
        }
        String shop = PERSONAL.matcher(draft.merchant).find() ? "" : PaymentPage.clean(draft.merchant);
        String remark = PERSONAL.matcher(draft.remark).find() ? "" : PaymentPage.clean(draft.remark);
        return new PaymentPage(name, name, icon, category, text,
                new AutoBillParser.Result(draft.cents, remark, draft.income, shop));
    }
}
