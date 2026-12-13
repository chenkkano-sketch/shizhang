package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts an editable CNY draft from OCR lines in reading order. */
final class AutoBillParser {
    private AutoBillParser() {}

    static final class Result {
        final long cents;
        final String remark;
        final boolean income;

        Result(long cents, String remark, boolean income) {
            this.cents = cents;
            this.remark = remark;
            this.income = income;
        }
    }

    // Require a whole token. Never match the tail of a date, a long ID or a malformed price.
    private static final Pattern MONEY = Pattern.compile(
            "(?<![0-9.,+/-])(?<![0-9]:)([+-]?(?:¥|人民币|CNY)?[+-]?)"
            + "((?:[0-9]{1,3}(?:,[0-9]{3}){1,2}|[0-9]{1,9})(?:\\.[0-9]{1,2})?)(元|圆|CNY)?"
            + "(?![0-9.,:/%年月日时分折万亿-]|[A-Z]{3}|[美港日澳欧]元|港币|英镑)");
    private static final String END = "(?:\\(元\\))?:?$";
    private static final Pattern PAID = Pattern.compile(
            "(?:实付(?:款|金额)?|实际支付(?:金额)?|实际付款|实收(?:金额)?|已付款|支付成功|付款成功)" + END);
    private static final Pattern OTHER = Pattern.compile(
            "余额|可用|剩余|优惠|减免|抵扣|折扣|已省|立减|满减|淘金币|红包抵|运费|手续费|服务费|原价|单价|商品总价|"
            + "编号|订单号|流水号|单号|手机号|卡号|尾号|银行卡|信用卡|储蓄卡|付款方式|时间|日期|积分|券|返现|找零");
    private static final Pattern PAYMENT = Pattern.compile(
            "(?:(?:支付|付款|交易|消费|转账|收款|到账|退款|入账|支出|收入)金额|"
            + "收款到账|收款成功|到账|退款成功|收入|支出|已支付|已收款)" + END);
    private static final Pattern DUE = Pattern.compile("(?:应付(?:款|金额)?|待支付|需支付)" + END);
    private static final Pattern TOTAL = Pattern.compile("(?:合计|总计|总额|金额)" + END);
    private static final Pattern INCOME = Pattern.compile(
            "微信收款|收款到账|收款成功|收款金额|入账金额|到账金额|已到账|收到转账|退款成功|退款金额|已退款|收入|实收|^已收款");
    private static final Pattern BILL = Pattern.compile("支付成功|付款成功|交易成功|账单详情|交易详情|收款成功|微信支付");

    private static final Pattern FIELD = Pattern.compile(
            "^(?:(交易备注|转账备注|付款备注|订单备注|收款方备注|付款方备注|备注|付款说明|转账说明|留言)|"
            + "商户名称|商户全称|商家名称|商家全称|收款方全称|[收付]款方(?!式)|[收付]款人|付款给|转账给|转账-转给|"
            + "交易对方|店铺名称|商品说明|商品描述|商品名称|(?:商家|商户|店铺|商品)(?=[:\\s]|$))[:\\s]*(.*)");
    private static final Pattern SHOP = Pattern.compile("(?:店|餐厅|超市|商城|便利蜂|公司|咖啡|食堂|药房)$");
    private static final Pattern CJK_SPACE = Pattern.compile("(?<=[一-龥]) (?=[一-龥])");
    private static final String FLASH_DELIVERY = "闪购专送";
    private static final Pattern FLASH_ORDER = Pattern.compile("(?m)^(?:淘宝)?闪购|" + FLASH_DELIVERY + "$");
    private static final Pattern FLASH_SUMMARY = Pattern.compile("价格明细|总优惠");
    private static final Pattern FLASH_PREFIX = Pattern.compile("^(?:淘宝)?闪购 *");
    private static final Pattern FLASH_ARROW = Pattern.compile("[>›»〉| ]+$");
    private static final Pattern FLASH_SKIP = Pattern.compile(
            "^(?:送至|配送至|配送地址|收货地址|收货人|商家正在|改订单信息|取消订单|【)");
    private static final Pattern NOISE = Pattern.compile(
            "^(?:无|暂无|完成|返回|支付宝|淘宝|微信|零钱|花呗|转账|详情|更多|交易关闭|收付款)$|"
            + "详情|订单号|单号|编号|流水|方式|状态|时间|日期|银行卡|余额|支付成功|交易成功|付款成功|"
            + "微信支付|收款成功|已付款|已收款|已到账|退款成功|金额|实付|合计|优惠|联系商家|查看|"
            + "添加备注|填写备注|[¥@]|(?:[0-9][ -]?){5}|^[^a-zA-Z一-龥]+$");

    static Result parse(String text) {
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC)
                .replace('−', '-').replace('—', '-').replaceAll("[ \\t]+", " ")
                .replaceAll("(?m)^[ ]+|[ ]+$", "").replaceAll("¥[\\r\\n]+(?=[0-9])", "¥").trim();
        boolean flashOrder = FLASH_ORDER.matcher(normalized.replace(" ", "")).find();
        if (flashOrder) {
            // A discount amount can precede the label, with the actual payment on the next line.
            normalized = normalized.replaceAll("(实 ?付:?)[\\r\\n]+(?=[¥0-9])", "$1");
        }
        String[] lines = normalized.split("[\\r\\n]+");
        int best = 0, row = -1;
        long cents = 0;
        boolean income = false;
        String previous = "";
        boolean previousSummary = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replace(" ", "").replace('。', '.');
            // Flash orders label each item and the delivery fee as 实付 too.
            boolean summaryLine = flashOrder && FLASH_SUMMARY.matcher(line).find();
            boolean summary = summaryLine || (previousSummary && line.startsWith("实付"));
            previousSummary = summaryLine;
            Matcher money = MONEY.matcher(line);
            int start = 0;
            while (money.find()) {
                String label = money.start() == 0 ? previous : line.substring(start, money.start());
                start = money.end();
                int rank = rank(label, money, line, summary);
                if (rank == 0 || rank < best) continue;
                long value = new BigDecimal(money.group(2).replace(",", "")).movePointRight(2).longValueExact();
                if (rank == best) {
                    // Conflicting prices of equal priority are left for manual input.
                    if (value != cents) row = -1;
                    continue;
                }
                best = rank;
                row = i;
                cents = value;
                String sign = money.group(1);
                boolean received = INCOME.matcher(label).find() || INCOME.matcher(previous).find();
                income = sign.contains("+") || (!sign.contains("-") && received);
            }
            previous = start == 0 ? line : "";
        }
        if (row < 0 || cents == 0) {
            cents = 0;
            income = false;
            row = -1;
        }
        return new Result(cents, remark(lines, row, BILL.matcher(normalized).find(), flashOrder), income);
    }

    private static int rank(String label, Matcher money, String line, boolean summary) {
        if (PAID.matcher(label).find()) return summary && label.contains("实付") ? 9 : 8;
        if (OTHER.matcher(label).find()) return 0;
        if (PAYMENT.matcher(label).find()) return 7;
        if (DUE.matcher(label).find()) return 6;
        if (TOTAL.matcher(label).find()) return 5;
        String prefix = money.group(1);
        if (prefix.contains("+") || prefix.contains("-")) return 4;
        if (!prefix.isEmpty() || money.group(3) != null) return 3;
        if (money.group().equals(line) && line.contains(".")) return 1;
        return 0;
    }

    // The logo and delivery badge may share the shop row or appear on adjacent OCR lines.
    private static String flashShop(String[] lines, int i) {
        String value = CJK_SPACE.matcher(lines[i]).replaceAll("");
        boolean delivery = value.endsWith(FLASH_DELIVERY);
        if (delivery) value = value.substring(0, value.length() - FLASH_DELIVERY.length()).trim();
        String title = FLASH_PREFIX.matcher(value).replaceFirst("");
        boolean logo = !title.equals(value) || (i > 0 && FLASH_PREFIX.matcher(lines[i - 1].replace(" ", "")).matches());
        boolean badgeBelow = i + 1 < lines.length && FLASH_DELIVERY.equals(lines[i + 1].replace(" ", ""));
        if (!logo && !delivery && !badgeBelow) return "";
        String name = FLASH_ARROW.matcher(title).replaceFirst("").replaceAll(" *\\( *", "(").replace(" )", ")");
        if (delivery || (logo && badgeBelow) || FLASH_ARROW.matcher(title).find()
                || name.endsWith("店)") || SHOP.matcher(name).find()) return name;
        return "";
    }

    private static boolean usableRemark(String value) {
        return !value.isEmpty() && value.length() <= 64 && !NOISE.matcher(value).find() && !FIELD.matcher(value).matches();
    }

    private static String remark(String[] lines, int row, boolean bill, boolean flashOrder) {
        String result = "";
        int best = 0;
        for (int i = 0; i < lines.length; i++) {
            if (flashOrder) {
                if (FLASH_SKIP.matcher(lines[i].replace(" ", "")).find()) continue;
                String shop = flashShop(lines, i);
                if (usableRemark(shop)) return shop;
            }
            String value = lines[i].replaceFirst("[>›» ]+$", "");
            if (i == row && value.contains("¥")) value = value.substring(0, value.indexOf('¥')).trim();
            Matcher field = FIELD.matcher(value);
            if (!field.matches() && value.contains(" ")) {
                value = CJK_SPACE.matcher(value).replaceAll("");
                field = FIELD.matcher(value);
            }
            int priority;
            if (field.matches()) {
                value = field.group(2);
                if (value.isEmpty() && i + 1 < lines.length) value = lines[i + 1];
                if (flashOrder && ("备注".equals(field.group(1)) || "订单备注".equals(field.group(1)))
                        && (value.contains("餐具") || value.endsWith("修改"))) continue;
                priority = field.group(1) == null ? 3 : 4;
            } else if (row >= 0 && (SHOP.matcher(value).find() || (flashOrder && value.endsWith("店)")))) {
                priority = 2;
            } else if (row >= 0 && bill && Math.abs(row - i) == 1) {
                priority = 1;
            } else continue;
            if (priority <= best || !usableRemark(value)) continue;
            result = value;
            best = priority;
        }
        return result;
    }
}
