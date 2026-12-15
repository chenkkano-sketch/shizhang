package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A confirmed payment or paid order. Unlike manual OCR, guessing from a lone price is unsafe here. */
final class PaymentPage {
    static final String WECHAT = "com.tencent.mm", ALIPAY = "com.eg.android.AlipayGphone";
    static final String MEITUAN = "com.sankuai.meituan", WAIMAI = "com.sankuai.meituan.takeoutnew";
    static final String TAOBAO = "com.taobao.taobao", ELEME = "me.ele";
    static final List<String> PACKAGES = Collections.unmodifiableList(
            Arrays.asList(WECHAT, ALIPAY, MEITUAN, WAIMAI, TAOBAO, ELEME));

    final String source, platform, icon, categoryId;
    final LocalDateTime time;
    final AutoBillParser.Result bill;
    final int orderHash;

    private PaymentPage(String source, String platform, String icon, String categoryId,
                        String text, long cents, String merchant, String product) {
        this(source, platform, icon, categoryId, text, new AutoBillParser.Result(cents, product, false, merchant));
    }

    PaymentPage(String source, String platform, String icon, String categoryId, String text,
                AutoBillParser.Result bill) {
        this.source = source;
        this.platform = platform;
        this.icon = icon;
        this.categoryId = categoryId;
        this.bill = MerchantSuggestions.enrich(text, bill);
        this.time = readTime(text);
        // Only used to distinguish two purchases from the same store. Never put IDs in the ledger.
        Matcher id = ORDER_ID.matcher(text);
        this.orderHash = id.find() ? id.group(1).hashCode() : 0;
    }

    private PaymentPage(PaymentPage page, AutoBillParser.Result combined) {
        source = page.source;
        platform = page.platform;
        icon = page.icon;
        categoryId = page.categoryId;
        time = page.time;
        orderHash = page.orderHash;
        bill = combined;
    }

    PaymentPage withSuggestions(List<String> names) {
        if (names.isEmpty()) return this;
        return new PaymentPage(this, new AutoBillParser.Result(bill.cents, bill.remark, bill.income,
                bill.merchant, MerchantSuggestions.merge(bill.merchantSuggestions, names)));
    }

    PaymentPage withBill(AutoBillParser.Result reviewed) {
        return bill == reviewed ? this : new PaymentPage(this, reviewed);
    }

    private static final Pattern EXCLUDED = Pattern.compile(
            "待支付|待付款|等待付款|等待买家付款|未付款|未支付|去支付|立即支付|确认付款|支付密码|输入密码|验证码|"
            + "支付失败|付款失败|交易失败|交易关闭|已关闭|已取消|取消成功|订单取消|退款成功|退款中|退款完成|已退款|"
            + "部分退款|已申请退款|已全额退|退款到账|退款处理中|收款成功|收款到账|已收款|转账给|收到转账|"
            + "全部订单|我的订单|购物车结算|提交订单|按住说话|聊天记录|发送消息|群聊|USD|HKD|EUR|JPY|美元|港币|港元|欧元|日元");
    private static final Pattern SUCCESS = Pattern.compile(
            "(?m)(?:^|[:\\s])(?:当前状态|交易状态|微信|支付宝)?(?:支付成功|付款成功|交易成功)(?=$|[:\\s¥\\d])");
    private static final Pattern WALLET_PROOF = Pattern.compile(
            "账单详情|全部账单|交易详情|交易单号|商户全称|当前状态|支付时间|付款时间|支付方式|付款方式|"
            + "收款方|商户名称|付款给|返回商[户家]|(?m:^完成$)");
    private static final Pattern ORDER_STATUS = Pattern.compile(
            "订单已完成|已完成|交易成功|支付成功|付款成功|已支付|已付款|待发货|已发货|待收货|已签收|"
            + "待取餐|待自提|已取餐|已送达|已送餐|订单已送到指定位置|已接单|正在备餐|备餐中|配送中|正在配送|骑手已取餐");
    private static final Pattern ORDER_PROOF = Pattern.compile(
            "订单详情|订单信息|订单编号|订单号|商品明细|商品总价|下单时间|取[单餐]码|配送费|" + OrderText.DELIVERY_BADGE);
    private static final Pattern FLASH = Pattern.compile(
            "淘宝闪购|(?m:^闪购)|饿了么|商家正在备餐|骑手已取餐|订单已送到指定位置|" + OrderText.DELIVERY_BADGE);
    private static final Pattern ORDER_ID = Pattern.compile(
            "(?:交易单号|交易号|订单编号|订单号|订单信息(?:\\s*共\\d+项)?)[:\\s]*([A-Za-z0-9_-]{8,64})");
    private static final Pattern TIME = Pattern.compile(
            "(支付|付款|交易|下单|创建)时间[:\\s]*(20\\d\\d)[年./-](\\d{1,2})[月./-](\\d{1,2})日?"
            + "\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?![:\\d])");
    private static final String NUMBER = "(?:\\d{1,3}(?:,\\d{3}){1,2}|\\d{1,9})(?:\\.\\d{1,2})?";
    private static final String PRICE = "(" + NUMBER + ")(?:\\s*元)?(?=$|[\\s>›〉|])";
    private static final String YUAN = "(?:¥|人民币|CNY)\\s*";
    private static final Pattern CREDIT = Pattern.compile(
            "(?m)^\\+\\s*¥?\\s*\\d|^¥\\s*\\+\\s*\\d|^收入[:\\s]*(?:" + YUAN + ")?\\d");
    private static final String PAID = "[:\\s]*(?:" + YUAN + ")?" + PRICE;
    // Alipay exposes the signed headline to screen readers as “支出18.78元”.
    private static final Pattern DEBIT = Pattern.compile(
            "(?m)^(?:(?:-\\s*|支出[:\\s]*)(?:" + YUAN + ")?|" + YUAN + "-\\s*)" + PRICE + " *$");
    private static final Pattern RESULT = Pattern.compile("(?m)(?:支付成功|付款成功|交易成功|支付金额|付款金额|实付金额|交易金额)" + PAID);
    private static final Pattern CASH = Pattern.compile("(?m)^" + YUAN + PRICE + "(?=\\n(?:支付成功|付款成功|交易成功))");
    private static final Pattern TOTAL = Pattern.compile(
            "(?m)(?:订单实付(?:金额|款)?|实付款|实付金额|实付合计|合计实付|实际支付(?:金额)?)" + PAID);
    private static final String DISCOUNT = "(?:总优惠|共优惠|优惠总额)";
    private static final Pattern COLUMNS = Pattern.compile(DISCOUNT + "[:\\s]*实付(?:款|金额)?[:\\s]*");
    private static final Pattern PAIR = Pattern.compile("(?m)-?¥?\\s*" + NUMBER + "元?(?:\\s+|(?=¥))¥?\\s*" + PRICE);
    private static final Pattern SUMMARY = Pattern.compile(
            "(?m)(?:价格明细|费用明细|" + DISCOUNT + ")[\\s:¥元\\d.,+\\-∧∨^]*实付(?:金额|款)?" + PAID);
    private static final Pattern MEAL = Pattern.compile("(?m)^实付(?:金额|款)?" + PAID);
    private static final Pattern NON_PAYMENT = Pattern.compile(
            "优惠|减免|红包|原价|折扣|奖励|积分|余额|运费|配送费|打包费|包装费|服务费|手续费|返现|抵扣|立减");
    private static final Pattern CONTACT = Pattern.compile(
            "(?m)^(?:配送地址|收货地址|送至|配送至|收货人|联系人|手机号|取单码|取餐码)[: ]*(?:\\n)?[^\\n]*$");
    private static final Pattern MERCHANT = Pattern.compile(
            "(?m)^(?:商户名称|商家名称|收款方(?!式)|交易对方|付款给|商户全称|店铺名称|门店名称)[:\\s]*([^\\n]+)");
    private static final Pattern PRODUCT = Pattern.compile("(?m)^(?:商品说明|商品描述|商品名称|商品(?=[:\\s]))[:\\s]*([^\\n]+)");
    private static final Pattern PRIVATE_OR_UI = Pattern.compile(
            "地址|收货|配送至|送至|手机号|电话|联系人|取[单餐]码|验证码|尾号|银行卡|储蓄卡|信用卡|订单号|单号|"
            + "备注|时间|方式|状态|详情|全部账单|支付成功|付款成功|交易成功|支付奖励|付款金额|支付金额|返回商[户家]|"
            + "^(?:完成|返回|更多|微信支付|微信|支付宝|零钱|余额|花呗|当前状态|商家|商品|订单信息)$|"
            + "[¥@*•\\p{Cc}]|(?:\\d[ -]?){5}|^[^\\p{L}]+$");

    static PaymentPage parse(String pkg, String visible) {
        if (!PACKAGES.contains(pkg) || visible == null || visible.isEmpty() || visible.length() > 12_000) return null;
        String text = normalize(visible);
        if (EXCLUDED.matcher(text).find() || OrderText.brokenPaid(text)) return null;
        if (WECHAT.equals(pkg) || ALIPAY.equals(pkg)) return wallet(WECHAT.equals(pkg), text);
        return order(pkg, text);
    }

    static String normalize(String visible) {
        return OrderText.normalize(Normalizer.normalize(visible, Normalizer.Form.NFKC)
                .replace('−', '-').replace('—', '-').replace('\r', '\n')
                .replaceAll("[\\u200B-\\u200F\\uFEFF]", "").replaceAll("[ \\t]+", " ")
                // Grouped accessibility descriptions often use commas between fields.
                .replaceAll("(?<!\\d),|,(?!\\d)", "\n")
                .replaceAll("(?m)^ +| +$", "").replaceAll("\\n+", "\n")
                .replaceAll("(?<=[\\p{L})]) +(?=-[¥\\d])|(?<=\\d) +(?=交易成功|当前状态|支付成功|付款成功)", "\n")
                .replaceAll("(?<=\\))\\n外卖订单", "外卖订单").trim());
    }

    private static PaymentPage wallet(boolean wechat, String text) {
        if (!SUCCESS.matcher(text).find() || !WALLET_PROOF.matcher(text).find() || CREDIT.matcher(text).find()) return null;
        long cents = uniquePrice(RESULT, text);
        long debitAmount = uniquePrice(DEBIT, text);
        if (debitAmount < 0 || (cents > 0 && debitAmount > 0 && cents != debitAmount)) return null;
        if (cents == 0) cents = debitAmount;
        if (cents == 0) cents = uniquePrice(CASH, text);
        if (cents <= 0) return null;

        String merchant = field(MERCHANT, text);
        Matcher debit = DEBIT.matcher(text);
        while (debit.find()) {
            if (debit.start() == 0 || amount(debit) != cents) continue;
            String heading = clean(previousLine(text, debit.start()));
            if (!heading.isEmpty() && (merchant.isEmpty() || merchant.startsWith(heading))) merchant = heading;
            break;
        }
        String product = field(PRODUCT, text);
        String source = wechat ? "微信支付" : "支付宝";
        String platform = wechat ? "微信" : "支付宝";
        String icon = wechat ? "wechat" : "alipay";
        String category = product.contains("通行费") || product.contains("ETC") ? "transport" : "";
        if (merchant.matches("淘宝闪购|饿了么|美团外卖")) {
            boolean meituan = merchant.equals("美团外卖");
            platform = meituan ? "美团外卖" : "淘宝闪购";
            icon = meituan ? "meituanwaimai" : "eleme";
            category = "food";
            merchant = product.endsWith("外卖订单") ? clean(product.substring(0, product.length() - 4)) : "";
        }
        return new PaymentPage(source, platform, icon, category, text, cents, merchant, product);
    }

    private static PaymentPage order(String pkg, String text) {
        if (!ORDER_STATUS.matcher(text).find() || !ORDER_PROOF.matcher(text).find()) return null;
        boolean meituan = MEITUAN.equals(pkg) || WAIMAI.equals(pkg);
        boolean flash = !meituan && (ELEME.equals(pkg) || FLASH.matcher(text.replace(" ", "")).find());
        long cents = flash || meituan ? summaryPrice(text) : 0;
        if (cents == 0) cents = uniquePrice(TOTAL, text);
        if (cents == 0 && meituan) cents = uniquePrice(MEAL, text);
        if (cents <= 0) return null;
        // Reuse the shop-badge rules, never the generic OCR price or arbitrary order notes.
        String merchant = clean(AutoBillParser.parse(CONTACT.matcher(text).replaceAll("")).merchant);
        if (MerchantSuggestions.address(merchant)) return null;
        if (meituan) return new PaymentPage("美团外卖", "美团外卖", "meituanwaimai", "food", text, cents, merchant, "");
        if (flash) return new PaymentPage("淘宝闪购", "淘宝闪购", "eleme", "food", text, cents, merchant, "");
        return new PaymentPage("淘宝购物", "淘宝", "taobao", "shopping", text, cents, merchant, "");
    }

    // Some accessibility trees emit both column headings, then both values in reading order.
    private static long summaryPrice(String text) {
        Matcher columns = COLUMNS.matcher(text);
        if (!columns.find()) return uniquePrice(SUMMARY, text);
        Matcher pair = PAIR.matcher(text).region(columns.end(), text.length());
        if (!pair.lookingAt() || columns.find()) return -1;
        long value = amount(pair);
        return value == 0 ? -1 : value;
    }

    private static String previousLine(String text, int start) {
        if (start <= 0) return "";
        return text.substring(text.lastIndexOf('\n', start - 2) + 1, start - 1);
    }

    private static long amount(Matcher match) {
        return new BigDecimal(match.group(1).replace(",", "")).movePointRight(2).longValueExact();
    }

    // 0 means the label was absent. A zero payment or conflicting amounts must stop all fallbacks.
    private static long uniquePrice(Pattern pattern, String text) {
        long amount = 0;
        Matcher match = pattern.matcher(text);
        while (match.find()) {
            if ((pattern == DEBIT || pattern == MEAL || pattern == CASH)
                    && NON_PAYMENT.matcher(previousLine(text, match.start())).find()) continue;
            long value = amount(match);
            if (value == 0 || (amount != 0 && amount != value)) return -1;
            amount = value;
        }
        return amount;
    }

    private static String field(Pattern label, String text) {
        Matcher match = label.matcher(text);
        return match.find() ? clean(match.group(1)) : "";
    }

    static String clean(String raw) {
        String value = raw.trim().replaceFirst("[>›»〉》 ]+$", "").replace(" · ", "·");
        return value.length() > 64 || PRIVATE_OR_UI.matcher(value).find()
                || NON_PAYMENT.matcher(value).find() ? "" : value;
    }

    private static LocalDateTime readTime(String text) {
        Matcher match = TIME.matcher(text);
        LocalDateTime fallback = null;
        while (match.find()) {
            try {
                LocalDateTime date = LocalDateTime.of(Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)),
                        Integer.parseInt(match.group(4)), Integer.parseInt(match.group(5)), Integer.parseInt(match.group(6)),
                        match.group(7) == null ? 0 : Integer.parseInt(match.group(7)));
                if (match.group(1).matches("支付|付款|交易")) return date;
                fallback = date;
            } catch (DateTimeException ignored) {
                // Omit invalid dates; the editor still lets the user pick the day.
            }
        }
        return fallback;
    }
}
