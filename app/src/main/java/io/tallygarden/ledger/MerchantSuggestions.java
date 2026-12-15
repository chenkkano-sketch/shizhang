package io.tallygarden.ledger;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Short-lived names only. A weak heading can be offered, but cannot apply merchant defaults. */
final class MerchantSuggestions {
    private static final int LIMIT = 8;
    private static final Pattern FIELD = Pattern.compile(
            "^(?:收款(?:商户|商家|单位|方)(?:名称|全称|简称|名)?|(?:商户|商家|商铺|门店|店铺|卖家)(?:名称|全称|简称|昵称|名)"
            + "|经营商家|店名|交易对方|付款给|(?:商家|商户|店铺|门店|卖家)(?:信息)?(?=[: ]|$))[: ]*(.*)$");
    private static final Pattern SKIP = Pattern.compile(
            "^(?:配送地址|收货地址|收货信息|收件地址|送达地址|送至|配送至|寄至|收货人|收件人|联系人|联系方式|电话|手机号|"
            + "取[单餐]码|备注|交易备注|付款备注|订单备注|留言|付款说明|转账说明|商品名称|商品说明|商品描述|商品|"
            + "订单编号|订单号|交易单号|收单机构|付款方式|支付方式|付款人|付款方|转账给|配送员|配送骑手|骑手)[: ]*$");
    private static final Pattern BADGE = Pattern.compile(
            "^(?:(?:淘宝)?闪购|天猫|京东自营|自营|官方补贴|品牌黑标)[ |·:]*"
            + "|[>›»〉》| ]*(?:进入店铺|进店逛逛|进店|进店看看|店铺客服|联系卖家|联系商家|" + OrderText.DELIVERY_BADGE
            + "|直播中|京东自营|自营|品牌黑标|已关注|关注)[>›»〉》| ]*$"
            + "|[>›»〉》| ]+$");
    private static final Pattern SHOP_LINK = Pattern.compile(
            "^(?:进店(?:逛逛|看看)?|进入店铺|店铺客服|联系卖家|联系商家|" + OrderText.DELIVERY_BADGE + "|京东自营|品牌黑标|[>›»〉》])$");
    private static final Pattern SHOP = Pattern.compile(
            "(?:店|餐厅|超市|商城|便利蜂|公司|咖啡|食堂|药房|茶馆|书局|书屋|茶社|面馆|饭馆|酒楼|小馆|餐饮|烘焙|"
            + "小吃|甜品|烧烤|火锅|餐馆|生鲜|果业|饼屋|百货|书城|工作室|专柜|商行|茶饮|茶坊|旗舰馆|档口|分行|分部)\\)?$");
    private static final Pattern NOISE = Pattern.compile(
            "^(?:淘宝|手机淘宝|支付宝|微信|京东|美团|拼多多|美团外卖|淘宝闪购|饿了么|天猫|美团闪购|今日|昨天|"
            + "支付|交易|付款|代付|消费|商户|商家|门店|店铺|收款方|闪购|联系|导航|展开|收起|首页|我的|进店|自营|"
            + "堂食|外卖|自提|添加|关闭|知道了|确定|取消|修改|成功|复制|去评价|无|暂无|默认|全部|其他|账单|"
            + "已完成|已支付|已付款|已签收|待发货|待收货|已发货|待评价|交易完成|拼单成功|配送中|已送达)$"
            + "|[¥$€£@*•#:/<>\\p{Cc}]|\\d+\\.\\d+|\\d{4}[-年]|\\d+元|\\d{5}|"
            + "订单|金额|优惠|退款|退货|售后|服务费|收货|收件|配送|号码|地址|骑手|付款|支付|收款|交易|"
            + "购买|发票|评价|客服|联系|取餐|取单|适用门店|商品|物流|实付|明细|会员|已省|再来一单|再买|查看|"
            + "备注|商家正在|验证码|密码|手机号码|银行卡|送至|寄至|其他服务|坏单包退|去领奖|淘金币|多单挑战|^共\\d+件$");
    private static final Pattern ADDRESS = Pattern.compile("单元|\\d+号(?:楼|室|栋)|[路街巷]\\d+号|[省市区县].*[街路巷].*号");
    private static final Pattern HAN_GAP = Pattern.compile("(?<=[一-龥()·]) +(?=[一-龥()·])");

    private MerchantSuggestions() {}

    static boolean address(String name) { return ADDRESS.matcher(name).find(); }

    private static String clean(String raw) {
        if (raw.length() > 96) return "";
        String name = PaymentPage.clean(BADGE.matcher(raw).replaceAll("").trim());
        if (name.length() < 2 || address(name) || NOISE.matcher(name.replace(" ", "")).find()
                || FIELD.matcher(name).matches() || name.startsWith("(")) return "";
        return name;
    }

    private static void add(Map<String, String> names, String name) {
        if (names.size() == LIMIT || name.isEmpty()) return;
        String key = MerchantCorrections.key(name);
        if (!key.isEmpty()) names.putIfAbsent(key, name);
    }

    // Keep the branch as the default. A known brand printed in the heading can also
    // be chosen explicitly, without applying a different branch's learned settings.
    private static void addStore(Map<String, String> names, String name) {
        add(names, name);
        int branch = name.lastIndexOf('(');
        if (name.isEmpty() || names.size() >= LIMIT) return;
        boolean hasBranch = branch >= 2 && name.endsWith("店)");
        String brand = hasBranch ? name.substring(0, branch).trim() : name;
        String suggestion = "";
        for (FrequentApps.Item item : AppIconCatalog.ALL) {
            if (brand.equalsIgnoreCase(item.name)) {
                if (hasBranch) add(names, brand);
                return;
            }
            // A single missing character in a known brand is a choice only.
            // Never change the primary merchant or a spending rule from a guess.
            if (item.group.equals("美食") && missingLetter(brand, item.name)) {
                if (!suggestion.isEmpty()) return;
                suggestion = item.name;
            }
        }
        if (!suggestion.isEmpty()) {
            if (hasBranch) add(names, suggestion + name.substring(branch));
            add(names, suggestion);
        }
    }

    private static boolean missingLetter(String shorter, String brand) {
        if (shorter.length() < 3 || brand.length() != shorter.length() + 1
                || shorter.charAt(0) != brand.charAt(0)) return false;
        int i = 1;
        while (i < shorter.length() && shorter.charAt(i) == brand.charAt(i)) i++;
        return i < shorter.length() && brand.regionMatches(i + 1, shorter, i, shorter.length() - i);
    }

    private static List<String> values(Map<String, String> names) {
        return Collections.unmodifiableList(new ArrayList<>(names.values()));
    }

    static List<String> merge(List<String> first, List<String> second) {
        Map<String, String> all = new LinkedHashMap<>();
        for (String name : first) add(all, name);
        for (String name : second) add(all, name);
        return values(all);
    }

    static List<String> names(String raw) {
        if (raw == null || raw.isEmpty() || !FloatingBill.mayRead(raw)) return Collections.emptyList();
        return enrich(PaymentPage.normalize(raw), new AutoBillParser.Result(0, "", false)).merchantSuggestions;
    }

    static AutoBillParser.Result enrich(String text, AutoBillParser.Result draft) {
        if (text == null || text.isEmpty() || text.length() > 12_000) return draft;
        Map<String, String> labeled = new LinkedHashMap<>(), headings = new LinkedHashMap<>();
        // A branch suffix can be a separate accessibility node, or split midway by the OCR.
        String[] rows = OrderText.joinBranches(HAN_GAP.matcher(text).replaceAll("")).split("\\n");
        String existing = draft.merchant;
        String current = clean(existing);
        for (int i = 0; i < rows.length; i++) {
            String line = rows[i].trim();
            if (line.isEmpty() || line.length() > 96) continue;
            String next = i + 1 < rows.length ? rows[i + 1].trim() : "";
            Matcher label = FIELD.matcher(line);
            if (label.matches()) {
                String value = label.group(1).trim();
                if (value.isEmpty()) value = next;
                add(labeled, clean(value));
                continue;
            }
            if (i > 0 && SKIP.matcher(rows[i - 1]).matches()) {
                if (line.endsWith("外卖订单") && rows[i - 1].startsWith("商品"))
                    add(headings, clean(line.substring(0, line.length() - 4)));
                continue;
            }
            String name = clean(line);
            if (name.isEmpty()) continue;
            if (SHOP.matcher(name).find() || !line.equals(name) || SHOP_LINK.matcher(next).matches()) {
                add(headings, name);
            }
        }
        // Keep a matching short display name over the full registered name.
        if (labeled.size() > 1) current = "";
        else if (labeled.size() == 1) {
            String name = labeled.values().iterator().next();
            if (current.isEmpty() || !name.startsWith(current) || name.startsWith(current + "(")) current = name;
        } else if (headings.size() == 1) {
            String name = headings.values().iterator().next();
            if (!current.isEmpty() && name.startsWith(current + "(")) current = name;
        }
        Map<String, String> all = new LinkedHashMap<>();
        addStore(all, current);
        for (String name : labeled.values()) addStore(all, name);
        for (String name : headings.values()) addStore(all, name);
        String remark = !existing.isEmpty() && existing.equals(draft.remark) ? current : draft.remark;
        return new AutoBillParser.Result(draft.cents, remark, draft.income, current, values(all));
    }

    // Newest first within each group. Only use explicit names from live, matching receipts.
    static List<String> recent(List<Ledger.Entry> entries, JSONObject transactions, String platform,
                               boolean income, List<String> alreadyShown) {
        if (transactions == null) return Collections.emptyList();
        Map<String, String> skip = new LinkedHashMap<>(), same = new LinkedHashMap<>(), other = new LinkedHashMap<>();
        for (String name : alreadyShown) add(skip, name);
        for (Ledger.Entry entry : entries) {
            if (entry.id <= 0 || entry.transfer != 0 || entry.rule != 0 || entry.refundOf != 0
                    || (entry.nativeCents > 0) != income) continue;
            JSONObject raw = ReceiptPresentation.retained(entry, transactions);
            if (raw == null || !(raw.opt("merchant") instanceof String)) continue;
            String name = raw.optString("merchant").trim();
            if (name.length() > 80 || name.contains(" · ") || name.indexOf('\n') >= 0
                    || name.indexOf('\r') >= 0 || name.indexOf('\0') >= 0 || skip.containsKey(MerchantCorrections.key(name))) continue;
            add(platform.isEmpty() || platform.equals(entry.appName) ? same : other, name);
            if (same.size() == LIMIT) break;
        }
        return merge(values(same), values(other));
    }
}
