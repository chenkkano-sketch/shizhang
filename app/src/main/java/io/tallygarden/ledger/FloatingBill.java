package io.tallygarden.ledger;

import java.math.BigDecimal;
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
    // A JD detail footer can read “实付款  共减¥11.83  合计¥35.97  >”.
    private static final Pattern JD_TOTAL = Pattern.compile(
            "(?m)(?:^|[0-9元]|实付款:?|订单)合计(?:\\(元\\))?[:\\s]*(?:¥|人民币|CNY)?\\s*\\d");
    private static final Pattern JD_DETAIL = Pattern.compile(
            "订单详情|订单编号|订单号|全部订单信息|支付方式|付款方式|已签收|已送达|实付");
    private static final Pattern JD_LIST = Pattern.compile("筛选订单|批量管理");
    private static final Pattern JD_FIELD = Pattern.compile("(?:订单)?(?:合计|实付(?:款|金额|总额)?|共减)[:：]?");
    private static final Pattern JD_PRICE = Pattern.compile("(?:[¥￥]|人民币|CNY)?\\s*[\\d.,]+元?");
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

    // “全部订单信息” expands one JD order. “全部订单” by itself is a list.
    static boolean jdSafe(String text) {
        if (!mayRead(text)) return false;
        String compact = text.replaceAll("\\s+", "").replace("全部订单信息", "");
        return !NOT_A_BILL.matcher(compact).find() && !JD_LIST.matcher(compact).find()
                && !multipleOrders(PaymentPage.normalize(text));
    }

    // Some versions expose a label as the node text and its price as the spoken label,
    // or vice versa. Keep a separate reading so prices are never counted twice.
    static String jdSpokenNode(String text, String description) {
        if (JD_FIELD.matcher(text).matches() && (JD_PRICE.matcher(description).matches()
                || description.startsWith("共减"))) {
            return text + " " + description;
        }
        if (JD_FIELD.matcher(description).matches() && JD_PRICE.matcher(text).matches()) {
            return description + " " + text;
        }
        return description;
    }

    static PaymentPage jdNodes(String visible, String spoken) {
        PaymentPage primary = parse(JD, visible);
        if (spoken.isEmpty()) return primary;
        if (!jdSafe(visible) || !jdSafe(spoken)) return null;
        if (primary == null) return parse(JD, spoken);
        return combine(JD, primary, spoken);
    }

    static List<String> names(String text) {
        return mayCapture(text) && !multipleOrders(PaymentPage.normalize(text))
                ? MerchantSuggestions.names(text) : Collections.emptyList();
    }

    // An optional image normally adds only store choices. A clipped JD total needs
    // both matching order metadata and an independently readable longer price.
    static PaymentPage combine(String pkg, PaymentPage original, String image) {
        PaymentPage scanned = parse(pkg, image);
        if (original == null) return scanned == null ? blank(pkg).withSuggestions(names(image)) : scanned;
        if (scanned == null || scanned.bill.income != original.bill.income
                || original.orderHash != 0 && scanned.orderHash != 0 && original.orderHash != scanned.orderHash
                || original.time != null && scanned.time != null && !original.time.equals(scanned.time)) return original;
        if (scanned.bill.cents != original.bill.cents) {
            if (!JD.equals(pkg) || !fullJdTotal(image, original, scanned)) return original;
            AutoBillParser.Result prior = original.bill;
            original = original.withBill(new AutoBillParser.Result(scanned.bill.cents, prior.remark, false,
                    prior.merchant, prior.merchantSuggestions));
        }
        return original.withSuggestions(scanned.bill.merchantSuggestions);
    }

    static boolean verifyJdTotal(String text, PaymentPage page) {
        return page != null && page.bill.cents < 1000 && JdOrder.summary(text, page.bill.cents);
    }

    private static boolean fullJdTotal(String image, PaymentPage original, PaymentPage scanned) {
        boolean sameOrder = original.orderHash != 0 && original.orderHash == scanned.orderHash;
        boolean samePurchase = original.time != null && original.time.equals(scanned.time)
                && !original.bill.merchant.isEmpty() && original.bill.merchant.equals(scanned.bill.merchant);
        if (!sameOrder && !samePurchase) return false;
        String before = BigDecimal.valueOf(original.bill.cents, 2).toPlainString();
        String after = BigDecimal.valueOf(scanned.bill.cents, 2).toPlainString();
        return after.length() == before.length() + 1 && after.endsWith(before) && JdOrder.summary(image, scanned.bill.cents);
    }

    static PaymentPage parse(String pkg, String raw) {
        if (!PACKAGES.contains(pkg) || !mayRead(raw) || raw.isEmpty()) return null;
        String text = PaymentPage.normalize(raw)
                .replaceAll("(?<=[一-龥]) +(?=[一-龥])", "")
                .replaceAll("(?<=实付)(?:金额|款)?\\s*\\((?:(?:含|免|包)运费|含配送费|含邮费|含运费[¥\\d.]+元?)\\)", "")
                .replaceAll("实付总额|实际付款", "实付金额");
        if (JD.equals(pkg)) {
            if (!jdSafe(text)) return null;
            text = text.replaceAll("实\\s*付\\s*款", "实付款")
                    .replaceAll("实\\s*付\\s*金\\s*额", "实付金额")
                    .replaceAll("(实付(?:款|金额)?[:\\s]*¥?\\s*\\d)\\s+(\\d\\.\\d{1,2})(?![\\d.])", "$1$2");
            text = JdOrder.checkTotal(text);
            if (text.isEmpty()) return null;
        } else if (NOT_A_BILL.matcher(text.replaceAll("\\s+", "")).find() || multipleOrders(text)) return null;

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
        boolean jdTotal = JD.equals(pkg) && JD_DETAIL.matcher(text).find() && JD_TOTAL.matcher(text.replace(" ", "")).find();
        if (!jdTotal && !LABEL.matcher(text).find() && !(wallet && (text.contains("账单详情") || text.contains("交易详情"))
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
