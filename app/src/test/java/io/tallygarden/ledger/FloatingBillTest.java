package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static io.tallygarden.ledger.FloatingBill.*;
import static org.junit.Assert.*;

public class FloatingBillTest {
    @Test public void fiveMainAppsOnlyAndNoAdditionalAutomaticReaders() {
        assertEquals(Arrays.asList("com.taobao.taobao", "com.eg.android.AlipayGphone", "com.jingdong.app.mall",
                "com.sankuai.meituan", "com.xunmeng.pinduoduo"), PACKAGES);
        assertFalse(PaymentPage.PACKAGES.contains(JD));
        assertFalse(PaymentPage.PACKAGES.contains(PDD));
        for (String pkg : new String[]{PaymentPage.WECHAT, PaymentPage.WAIMAI, PaymentPage.ELEME, JD + ".clone", "other"}) {
            assertNull(parse(pkg, "订单详情\n已完成\n订单实付 ¥32.10"));
        }
    }

    @Test public void jdSeparatesActualPaymentFromPriceCouponAndDelivery() {
        String order = "订单详情\n已完成\n店铺名称：青禾文具旗舰店\n商品名称：旅行手账本\n"
                + "商品总额 ¥208.80\n运费 ¥6.00\n优惠 -¥40.00\n实付款\n￥174.80\n"
                + "下单时间 2026-10-31 23:56:12\n支付时间 2026-11-01 00:01:29\n订单编号 1234567890123";
        PaymentPage page = require(JD, order, "京东", "jd", 17480);
        assertEquals("青禾文具旗舰店", page.bill.merchant);
        assertEquals("旅行手账本", page.bill.remark);
        assertEquals("shopping", page.categoryId);
        assertEquals(LocalDateTime.of(2026, 11, 1, 0, 1, 29), page.time);
        assertFalse(page.bill.income);
        require(JD, order.replace("实付款\n￥174.80", "实付总额：¥1,274.80"), "京东", "jd", 127480);
    }

    private static String jdDelivery(String summary) {
        return "完成\n已准时送达\n您的订单已签收\n自营 京东\n到手¥7.9 ¥11.9\n2元券\n到手¥28.11 ¥35.9\n"
                + summary + "\n订单编号 1234567890123\n支付方式 银行卡支付\n全部订单信息\n更多 退款/售后";
    }

    @Test public void jdUsesOrderTotalAcrossRowsAndColumnsInsteadOfItemPricesOrSavings() {
        for (String summary : new String[] {
                "实付款 共减¥11.83 合计¥35.97 >",
                "实付款\n共减\n￥11.83\n合计\n￥35.97\n>",
                "实\n付\n款\n共\n减\n￥11.83\n合\n计\n￥\n3\n5\n.97\n〉",
                "实付款\n共减 合计\n¥11.83 ¥35.97",
                "实付款\n共减\n合计\n¥11.83\n¥35.97"
        }) {
            String order = jdDelivery(summary);
            assertTrue(order, jdSafe(order));
            PaymentPage page = require(JD, order, "京东", "jd", 3597);
            assertFalse(page.bill.income);
            assertEquals("shopping", page.categoryId);
        }
        require(JD, jdDelivery("商品合计 ¥47.80\n优惠合计 ¥11.83\n合计 ¥35.97\n实付款 ¥33.97"), "京东", "jd", 3397);
    }

    @Test public void jdSpokenPricesCanFillGapsButNotSupersedeReadableTotals() {
        String visible = jdDelivery("实付款");
        for (String summary : new String[] {
                jdSpokenNode("实付款", "共减￥11.83，合计￥35.97"),
                jdSpokenNode("合计", "￥35.97"), jdSpokenNode("35.97元", "合计"),
                jdSpokenNode("实付款", "35.97元")
        }) {
            PaymentPage page = jdNodes(visible, jdDelivery(summary));
            assertNotNull(summary, page);
            assertEquals(summary, 3597, page.bill.cents);
        }
        assertEquals(3597, jdNodes(jdDelivery("实付款 ¥35.97"), jdDelivery("实付款 ¥700")).bill.cents);
        assertNull(jdNodes(visible, jdDelivery("共减 ¥11.83")));
        assertNull(jdNodes("订单列表\n" + visible, jdDelivery("实付款 ¥35.97")));
        assertNull(jdNodes(visible, "请输入验证码\n" + jdDelivery("实付款 ¥35.97")));
    }

    @Test public void jdRechecksClippedTotalOnlyForTheSameOrderAndMatchingSuffix() {
        String clipped = jdDelivery("实付款 共减¥11.83 合计¥5.97 〉");
        assertNull(parse(JD, clipped));
        assertEquals(3597, jdNodes(clipped, clipped.replace("合计¥5.97", "合计¥35.97")).bill.cents);
        String order = "订单详情\n店铺名称：青禾文具店\n实付款 共减¥11.83 合计¥5.97\n订单编号 1234567890123";
        String complete = order.replace("合计¥5.97", "合计¥35.97");
        PaymentPage first = require(JD, order, "京东", "jd", 597);
        assertTrue(verifyJdTotal(order, first));
        assertEquals(3597, combine(JD, first, complete).bill.cents);
        assertEquals(3597, jdNodes(order, complete).bill.cents);
        assertSame(first, combine(JD, first, complete.replace("1234567890123", "1234567890124")));
        assertSame(first, combine(JD, first, complete.replace("1234567890123", "")));
        assertSame(first, combine(JD, first, complete.replace("35.97", "35.98")));
        assertSame(first, combine(JD, first, complete.replace("共减¥11.83 合计", "")));
        assertSame(first, combine(JD, first, "订单列表\n" + complete));
        assertSame(first, combine(PDD, first, complete));
    }

    @Test public void jdRejectsMissingPaymentUnpaidAndOrderLists() {
        for (String summary : new String[] {
                "商品合计 ¥47.80", "优惠合计 ¥11.83", "实付款\n共减 ¥11.83", "实付款\n共减 合计\n¥11.83"
        }) assertNull(summary, parse(JD, jdDelivery(summary)));
        String paid = jdDelivery("实付款 共减¥11.83 合计¥35.97 >");
        for (String prefix : new String[] {"待付款", "未支付", "全部订单", "订单列表", "筛选订单", "订单编号 1111111111111"}) {
            assertNull(prefix, parse(JD, prefix + "\n" + paid));
            assertFalse(prefix, jdSafe(prefix + "\n" + paid));
        }
        assertNull(parse(JD, "购物车\n合计 ¥35.97\n去结算"));
        assertFalse(mayCapture("全部订单信息"));
    }

    @Test public void pinduoduoLabelsAndGroupedDescriptions() {
        String order = "订单详情，拼单成功，春风生活旗舰店，商品金额，¥89.00，优惠券，-¥16.80，实付（含运费），￥72.20，待发货";
        PaymentPage page = require(PDD, order, "拼多多", "pinduoduo", 7220);
        assertEquals("春风生活旗舰店", page.bill.merchant);
        require(PDD, "订单详情\n实付¥27.80(免运费)\n申请售后", "拼多多", "pinduoduo", 2780);
        require(PDD, "订单详情\n实际付款: 21.66元\n已签收", "拼多多", "pinduoduo", 2166);
    }

    @Test public void existingAppsKeepPaymentDatesAndAvoidUnitPrices() {
        String ali = "账单详情\n青禾茶馆\n支出21.79元\n支付成功\n支付时间\n2026-10-06 12:30:01\n付款方式\n余额";
        PaymentPage page = require(PaymentPage.ALIPAY, ali, "支付宝", "alipay", 2179);
        assertEquals("青禾茶馆", page.bill.merchant);
        assertEquals(LocalDateTime.of(2026,10,6,12,30,1), page.time);
        assertTrue(require(PaymentPage.ALIPAY, "账单详情\n收入 15.88元\n收款成功", "支付宝", "alipay", 1588).bill.income);
        require(PaymentPage.MEITUAN, "订单详情\n已完成\n春风小吃店\n取餐码 8251\n¥96.50\n实付\n¥49.90",
                "美团", "meituan", 4990);
        require(PaymentPage.TAOBAO, "待发货\n青禾服饰旗舰店\n实付价 ¥17.00\n商品总价\n¥100\n实付款\n¥57.60\n订单信息",
                "淘宝", "taobao", 5760);
        require(PaymentPage.TAOBAO, "商家正在备餐\n订单详情\n闪购\n青禾茶馆\n闪购专送\n实付 ¥12\n配送费 实付 ¥0\n"
                + "价格明细\n总优惠 ¥8\n实付 ¥35.70", "淘宝闪购", "eleme", 3570);
    }

    @Test public void noPriceGuessOnListsConflictingAmountsOrSensitiveScreens() {
        for (String pkg : PACKAGES) {
            for (String page : new String[]{"", "新品推荐\n¥18.70", "原价 ¥100\n配送费 ¥7.00",
                    "待付款\n实付 ¥33", "已取消\n实付款 ¥2.20", "退款成功\n实付 ¥33", "立即支付\n支付金额 ¥22",
                    "输入支付密码\n实付 ¥35", "聊天记录\n支出18.78元", "账单详情\n验证码\n支出 ¥35",
                    "全部订单\n已完成\n实付 ¥9", "订单详情\n实付款 ¥18\n实付款 ¥19",
                    "订单详情\n实付 ¥8\n订单详情\n实付 ¥8", "订单详情\n预估实付 ¥18", "订单详情\n实付 ¥0.00",
                    "订单详情\n已完成\n实付款 ¥100.001", "订单详情\n实付 HKD 12.90"}) {
                assertNull(pkg + " " + page, parse(pkg, page));
            }
            assertEquals(0, blank(pkg).bill.cents);
        }
        assertFalse(mayCapture("验证码\n账单详情"));
        assertFalse(mayCapture("请输入支付密码"));
        assertTrue(mayCapture("订单详情"));
    }

    @Test public void noPhoneAddressOrOrderNumberInFields() {
        String page = "订单详情\n配送地址\n春风路便利店\n手机号 138****0000\n订单号 20261213123456\n实付款 ￥79.50";
        PaymentPage draft = require(JD, page, "京东", "jd", 7950);
        assertEquals("", draft.bill.merchant);
        assertEquals("", draft.bill.remark);
        assertEquals("", parse(PDD, page + "\n商品说明 春风小区8号楼").bill.remark);
    }

    private PaymentPage require(String pkg, String text, String app, String icon, long cents) {
        PaymentPage page = parse(pkg, text);
        assertNotNull(text, page);
        assertEquals(app, page.platform);
        assertEquals(icon, page.icon);
        assertEquals(cents, page.bill.cents);
        return page;
    }
}
