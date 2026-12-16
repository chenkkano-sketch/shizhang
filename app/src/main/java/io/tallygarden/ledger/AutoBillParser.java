package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts an editable CNY draft from OCR lines in reading order. */
final class AutoBillParser {
    private AutoBillParser() {}

    static final class Result {
        final long cents;
        final String remark;
        final boolean income;
        final String merchant;
        final List<String> merchantSuggestions;

        Result(long cents, String remark, boolean income) {
            this(cents, remark, income, "");
        }

        Result(long cents, String remark, boolean income, String merchant) {
            this(cents, remark, income, merchant, Collections.emptyList());
        }

        Result(long cents, String remark, boolean income, String merchant, List<String> merchantSuggestions) {
            this.cents = cents;
            this.remark = remark;
            this.income = income;
            this.merchant = merchant;
            this.merchantSuggestions = merchantSuggestions;
        }
    }

    // Require a whole token. Never match the tail of a date, a long ID or a malformed price.
    private static final Pattern MONEY = Pattern.compile(
            "(?<![0-9.,+/-])(?<![0-9]:)([+-]?(?:¥|人民币|CNY)?[+-]?)"
            + "((?:[0-9]{1,3}(?:,[0-9]{3}){1,2}|[0-9]{1,9})(?:\\.[0-9]{1,2})?)(?!元[宝气素旦年件宵券])(元|圆|CNY)?"
            + "(?![0-9.,:/%年月日时分折万亿-]|[A-Z]{3}|[美港日澳欧]元|港币|英镑)");
    private static final String END = "(?:\\(元\\))?:?$";
    private static final Pattern PAID = Pattern.compile(
            "(?:实付(?:款|金额)?|实际支付(?:金额)?|实际付款|实收(?:金额)?|已付款|支付成功|付款成功)" + END);
    // Taobao uses 实付 for individual items and delivery too. Only the order summary
    // outranks these prices. ML Kit can put its labels and numbers on separate lines.
    private static final Pattern SUMMARY = Pattern.compile("价格明细|费用明细|总优惠|共优惠|合计优惠|优惠总额");
    private static final Pattern SUMMARY_COLUMNS = Pattern.compile("(总优惠|共优惠|合计优惠|优惠总额):?(实付(?:款|金额)?):?(.*)$");
    private static final Pattern TWO_PRICES = Pattern.compile("([-+]?¥[0-9.,]+元?)(¥[0-9.,]+元?)");
    private static final Pattern SUMMARY_PART = Pattern.compile("^(?:实付(?:款|金额)?|实际支付|总优惠|[¥元0-9.,:+-])+$");
    private static final Pattern ORDER_PAID = Pattern.compile(
            "(?:(?:订单|合计|总计|共|总)实付(?:款|金额)?|实付合计|实付款)" + END);
    private static final Pattern FEE = Pattern.compile("(?:配送费|打包费|包装费|运费|服务费)(?:实付(?:款|金额)?)?" + END);
    // A Meituan voucher shows a list price and membership rewards next to the real payment.
    private static final Pattern DEAL = Pattern.compile("团购详情|适用门店|美团券|到店吃|过期自动退");
    private static final Pattern BUSINESS = Pattern.compile("营业中|营业时间|营业至|休息中|已打烊|暂停营业|即将营业");
    private static final Pattern DISTANCE = Pattern.compile("距你[0-9.]+(?:km|m|公里|米)|导航联系商家", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAL_NOISE = Pattern.compile(
            "适用门店|家门店|黄金会员|成长值|保级|评价有礼|写评价|评分|很糟|很棒|较差|^一般$|^还行$|已使用|待使用|"
            + "免预约|随时退|到店吃|过期自动退|安心吃保障|导航|距你|再来一单|美团券|^美团$|^单人[·•.]|^双人[·•.]");
    private static final Pattern OTHER = Pattern.compile(
            "余额|可用|剩余|优惠|减免|抵扣|折扣|已省|立减|满减|共减|到手|商品合计|淘金币|红包抵|运费|手续费|服务费|原价|单价|总价|已下满|实付满|"
            + "编号|订单号|流水号|单号|手机号|卡号|尾号|银行卡|信用卡|储蓄卡|付款方式|时间|日期|积分|成长值|券|返现|找零");
    private static final Pattern PAYMENT = Pattern.compile(
            "(?:(?:支付|付款|交易|消费|转账|收款|到账|退款|入账|支出|收入)金额|"
            + "收款到账|收款成功|到账|退款成功|收入|支出|已支付|已收款)" + END);
    private static final Pattern DUE = Pattern.compile("(?:应付(?:款|金额)?|待支付|需支付)" + END);
    private static final Pattern TOTAL = Pattern.compile("(?:合计|总计|总额|金额)" + END);
    private static final Pattern ORDER_TOTAL = Pattern.compile("^(?:订单|实付款:?)?合计" + END);
    private static final int ORDER_TOTAL_RANK = 6;
    private static final Pattern INCOME = Pattern.compile(
            "微信收款|收款到账|收款成功|收款金额|入账金额|到账金额|已到账|收到转账|退款成功|退款金额|已退款|收入|实收|^已收款");
    private static final Pattern BILL = Pattern.compile("支付成功|付款成功|交易成功|账单详情|交易详情|收款成功|微信支付");

    // Capture note labels, merchant labels and the value separately. A product or
    // a user's note may look like a shop name but must never seed merchant rules.
    private static final Pattern FIELD = Pattern.compile(
            "^(?:(交易备注|转账备注|付款备注|订单备注|收款方备注|付款方备注|备注|付款说明|转账说明|留言)|"
            + "(商户名称|商户全称|商家名称|商家全称|收款方全称|收款方(?!式)|收款人|付款给|交易对方|店铺名称|门店名称|"
            + "(?:商家|商户|店铺|门店)(?=[:\\s]|$))|付款方(?!式)|付款人|转账给|转账-转给|"
            + "商品说明|商品描述|商品名称|商品(?=[:\\s]|$))[:\\s]*(.*)");
    private static final Pattern SHOP = Pattern.compile("(?:店|餐厅|超市|商城|便利蜂|公司|咖啡|食堂|药房)\\)?$");
    private static final Pattern FLASH_BADGE = Pattern.compile(OrderText.DELIVERY_BADGE + "$");
    private static final Pattern FLASH_HEADER = Pattern.compile("^(?:淘宝)?闪购.+[>›»〉》]$|" + FLASH_BADGE.pattern());
    private static final Pattern SHOP_BADGE = Pattern.compile(
            "^(?:淘宝)?闪购 *|[>›»〉》| ]*(?:" + OrderText.DELIVERY_BADGE + "|准时达|进店|直播中)[>›»〉》| ]*$|[>›»〉》 ]+$");
    private static final Pattern NOISE = Pattern.compile(
            "^(?:无|暂无|完成|返回|支付宝|淘宝|微信|零钱|花呗|转账|详情|更多|交易关闭|收付款|闪购|准时达|专送|进店|评价|客服|添加)$|"
            + "详情|订单号|单号|编号|流水|方式|状态|时间|日期|银行卡|余额|支付成功|交易成功|付款成功|"
            + "微信支付|收款成功|已付款|已收款|已到账|退款成功|金额|实付|合计|优惠|联系商家|查看|"
            + "订单已送达|申请售后|再买一单|联系骑士|收货信息|收货地址|配送地址|淘金币|多单挑战|"
            + "送至|收货人|取单码|取餐码|收单机构|全部账单|商家正在|改订单信息|取消订单|[0-9][*•]{2,}[0-9]|"
            + "依据餐量提供餐具|添加备注|填写备注|[¥@]|(?:[0-9][ -]?){5}|^[^a-zA-Z一-龥]+$");

    static Result parse(String text) {
        return parse(text, true);
    }

    static Result parse(String text, boolean allowBareAmounts) {
        String normalized = OrderText.normalize(Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC)
                .replace('−', '-').replace('—', '-').replaceAll("[ \\t]+", " ")
                .replaceAll("(?m)^[ ]+|[ ]+$", "").replaceAll("¥[\\r\\n]+(?=[0-9])", "¥").trim());
        String[] lines = OrderText.joinBranches(normalized).split("[\\r\\n]+");
        String compact = normalized.replace(" ", "");
        boolean deal = DEAL.matcher(compact).find()
                || (BUSINESS.matcher(compact).find() && DISTANCE.matcher(compact).find());
        int best = 0, row = -1;
        long cents = 0;
        boolean income = false;
        boolean summary = false;
        String previous = "";
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replace(" ", "");
            // If OCR read both labels before either price, the first price is the discount.
            if (summary && SUMMARY_COLUMNS.matcher(previous).find()) {
                line = previous + line;
                previous = "";
            }
            Matcher columns = SUMMARY_COLUMNS.matcher(line);
            if (columns.find() && !columns.group(3).isEmpty()) {
                Matcher pair = TWO_PRICES.matcher(columns.group(3));
                if (!pair.matches()) {
                    // A lone price beneath two labels could be either amount.
                    previous = "";
                    continue;
                }
                line = columns.group(1) + pair.group(1) + columns.group(2) + pair.group(2);
            }
            summary = SUMMARY.matcher(line).find() || (summary && SUMMARY_PART.matcher(line).matches());
            Matcher money = MONEY.matcher(line);
            int start = 0;
            while (money.find()) {
                String label = money.start() == 0 ? previous : line.substring(start, money.start());
                start = money.end();
                int rank = rank(label, money, line, summary);
                if (rank == 0 || rank < best || (deal && rank < 5)) continue;
                // A score (+20) or rating (4.8) needs receipt context. Match the currency
                // on this price so an unrelated balance or discount cannot qualify it.
                if (!allowBareAmounts && !clearAmount(rank, label, money)) continue;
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
            // A split summary may end in an unmatched label, e.g. 总优惠¥25.7 实付 / ¥26.2.
            previous = line.substring(start);
        }
        if (row < 0 || cents == 0 || OrderText.brokenPaid(normalized)) {
            cents = 0;
            income = false;
            row = -1;
        }
        return details(lines, row, BILL.matcher(normalized).find(), deal, cents, income);
    }

    private static boolean clearAmount(int rank, String label, Matcher money) {
        if (rank > ORDER_TOTAL_RANK || label.contains("金额") || label.contains("(元)")) return true;
        if (rank == ORDER_TOTAL_RANK && money.group(2).contains(".")) return true;
        String prefix = money.group(1);
        return prefix.contains("¥") || prefix.contains("人民币") || prefix.contains("CNY") || money.group(3) != null;
    }

    private static int rank(String label, Matcher money, String line, boolean summary) {
        if (FEE.matcher(label).find()) return 0;
        if (summary && PAID.matcher(label).find()) return 11;
        if (ORDER_PAID.matcher(label).find()) return 10;
        if (PAID.matcher(label).find()) return 9;
        if (OTHER.matcher(label).find()) return 0;
        if (PAYMENT.matcher(label).find()) return 8;
        if (DUE.matcher(label).find()) return 7;
        if (ORDER_TOTAL.matcher(label).matches()) return ORDER_TOTAL_RANK;
        if (TOTAL.matcher(label).find()) return 5;
        String prefix = money.group(1);
        if (prefix.contains("+") || prefix.contains("-")) return 4;
        if (!prefix.isEmpty() || money.group(3) != null) return 3;
        if (money.group().equals(line) && line.contains(".")) return 1;
        return 0;
    }

    // The product is at the top of a deal page. The shop heading sits just above its opening hours.
    private static String dealShop(String[] lines, int index) {
        String title = lines[index];
        String next = index + 1 < lines.length ? lines[index + 1].replace(" ", "") : "";
        String heading = title.replaceAll("(?<=[一-龥]) (?=[一-龥])", "");
        Matcher hours = BUSINESS.matcher(heading);
        if (hours.find()) {
            title = heading.substring(0, hours.start()).trim();
        } else if (!BUSINESS.matcher(next).find() && !DISTANCE.matcher(next).find()) {
            return "";
        }
        if (title.startsWith("(") && index > 0) title = lines[index - 1] + title;
        title = title.replaceFirst("[>›»〉》 ]+$", "");
        // Some OCR engines render a cropped branch's ellipsis as a separate dash.
        boolean cropped = title.lastIndexOf('(') > title.lastIndexOf(')');
        if (cropped) title = title.replaceFirst(" [一—-]$", "");
        title = title.replaceAll("(?<=[一-龥()·]) (?=[一-龥()·])", "").replaceFirst("(?: *[.。]){2,}$", "…");
        if (title.length() < 2 || DEAL_NOISE.matcher(title).find() || BUSINESS.matcher(title).find()) return "";
        if (cropped) title += title.endsWith("…") ? ")" : "…)";
        return title;
    }

    private static Result details(String[] lines, int row, boolean bill, boolean deal, long cents, boolean income) {
        String remark = "", merchant = "";
        String heading = bill && !income && row > 0 ? lines[row - 1].replace(" ", "") : "";
        int bestNote = 0, bestMerchant = 0;
        for (int i = 0; i < lines.length; i++) {
            String value = lines[i];
            if (FLASH_BADGE.matcher(value.replace(" ", "")).matches()) continue;
            if (i == row && value.contains("¥")) value = value.substring(0, value.indexOf('¥')).trim();
            Matcher field = FIELD.matcher(value);
            if (!field.matches() && value.contains(" ")) {
                value = value.replaceAll("(?<=[一-龥()]) (?=[一-龥()])", "");
                field = FIELD.matcher(value);
            }
            int notePriority = 0, shopPriority = 0;
            if (field.matches()) {
                value = field.group(3);
                if (value.isEmpty() && i + 1 < lines.length && !FIELD.matcher(lines[i + 1]).matches()) {
                    value = lines[++i];
                }
                if (field.group(2) != null) {
                    value = SHOP_BADGE.matcher(value).replaceAll("").trim();
                    // WeChat can wrap the legal name mid-word. Prefer its matching display name.
                    if (field.group(2).endsWith("全称") && heading.length() >= 2 && value.startsWith(heading)) {
                        value = heading;
                    }
                    shopPriority = 3;
                } else {
                    notePriority = field.group(1) != null ? 3 : 2;
                }
            } else if (deal) {
                value = dealShop(lines, i);
                if (value.isEmpty()) continue;
                shopPriority = 2;
            } else {
                boolean flash = FLASH_HEADER.matcher(value).find()
                        || (i + 1 < lines.length && FLASH_BADGE.matcher(lines[i + 1].replace(" ", "")).matches());
                String original = value;
                value = SHOP_BADGE.matcher(value).replaceAll("").trim();
                boolean header = !value.equals(original) || value.endsWith("店)");
                if (flash || ((header || row >= 0) && SHOP.matcher(value).find())) {
                    shopPriority = flash || header ? 2 : 1;
                } else if (row >= 0 && bill && Math.abs(row - i) == 1) {
                    notePriority = 1;
                } else continue;
            }
            if (shopPriority > 0) value = value.replace(" · ", "·");
            if (value.isEmpty() || value.length() > 64 || NOISE.matcher(value.replace(" ", "")).find()
                    || FIELD.matcher(value).matches()) continue;
            if (shopPriority > 0 && shopPriority >= bestMerchant) {
                // An ambiguous multi-store order must not acquire one store's defaults.
                merchant = shopPriority == bestMerchant && !merchant.equals(value) ? "" : value;
                bestMerchant = shopPriority;
            }
            if (notePriority > bestNote) {
                remark = value;
                bestNote = notePriority;
            }
        }
        // Alipay labels the platform above the amount and names the store in 商品说明.
        if (bestMerchant == 0 && bestNote == 2 && remark.endsWith("外卖订单")
                && heading.matches("淘宝闪购|饿了么|美团外卖")) {
            merchant = remark.substring(0, remark.length() - "外卖订单".length()).trim();
        }
        // Preserve the old merchant fallback when no explicit note or product was found.
        if (bestNote < 2 && bestMerchant > 0) remark = merchant;
        return new Result(cents, remark, income, merchant);
    }
}
