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
