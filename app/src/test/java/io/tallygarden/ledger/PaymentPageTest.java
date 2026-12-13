package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDateTime;

import static io.tallygarden.ledger.PaymentPage.*;
import static org.junit.Assert.*;

public final class PaymentPageTest {
    // Sanitized, in accessibility reading order. Do not put phone numbers or real order IDs in fixtures.
    private static final String STORE = "南城烧鹅(春风路店)";
    @Test public void spokenWalletDirectionIsNotAListOrAnIncome() {
        String page = "青禾商店\n支出21.79元\n支付成功\n支付时间\n2025-03-06 12:30:01\n付款方式\n余额\n"
                + "支付奖励\n交易详情\n账单管理\n账单分类\n账单详情\n全部账单";
        check(ALIPAY, page, 2179, "青禾商店");
        check(ALIPAY, page.replace("支出21.79元", "支出：￥21.79 元"), 2179, "青禾商店");
        assertNull(parse(ALIPAY, page.replace("支出", "收入")));
        assertNull(parse(ALIPAY, page + "\n收入 20.00元"));
        assertNull(parse(ALIPAY, page + "\n支出1.00元"));
        assertNull(parse(ALIPAY, page + "\n交易金额 ¥199"));
        assertNull(parse(ALIPAY, "账单详情\n支出21.79元"));
    }
    private static final String TOLL = "全部账单\n东城高速\n−3.80\n当前状态\n支付成功\n支付时间\n2025年03月02日 09:10:11\n"
            + "商品\nETC通行费代扣\n商户全称\n东城高速信联支付有限公司电子收费中心\n支付方式\n零钱\n交易单号\n1234567890";
    private static final String ALI = "账单详情\n全部账单\n淘宝闪购\n-18.78\n交易成功\n支付时间\n2025-03-06 12:30:01\n"
            + "付款方式\n储蓄卡(0000)\n商品说明\n" + STORE + "外卖订单\n支付奖励\n立即领取2积分\n账单分类\n餐饮美食\n备注\n添加";
    private static final String PICKUP = "订单详情\n已完成\n取单码\n1234\n汉堡王（晴川广场店）\n联系\n地址\n商品明细\n"
            + "【双人餐】随心搭7件\n¥96.5\n¥49.9\n实付\n￥\n49.9\n订单信息\n美团订单号\n1234567890\n"
            + "付款方式\n微信支付\n手机号\n138****0000\n就餐方式\n堂食\n下单时间\n2025.03.07 08:40:15\n再来一单";
    private static final String ITEMS = "商家正在备餐\n送至\n春风路便利店\n修改\n联系商家\n取消订单\n开发票\n闪购\n"
            + STORE + "\n闪购专送\n肉卷\n实付\n￥0.55\n￥3\n卤肉饭\n实付\n¥16.23\n¥25.9\n打包费\n¥2\n配送费\n实付\n¥0\n￥4\n";
    private static final String FLASH_ORDER = ITEMS + "价格明细\n总优惠\n¥16.12\n实付\n¥18.78\n总价\n¥34.9\n"
            + "商品优惠\n-¥2.12\n配送费优惠\n-¥4.0\n红包/抵用券\n-¥10.0\n备注\n依据餐量提供餐具\n订单号\n9876543210";
    private static final String SHOP = "待发货\n预计明天发货\n送至\n春风路便利店\n号码保护中\n青禾服饰旗舰店\n直播中\n"
            + "保暖上衣\n¥178\nx1\n实付价\n¥137.16\n价格明细\n更换款式\n加入购物车\n退款\n商品总价\n共1件\n¥178\n"
            + "店铺优惠\n-¥13\n平台优惠\n-¥27.84\n共减¥40.84\n优惠解析\n实付款\n¥137.16\n订单信息\n共5项\n8888888888\n催发货";

    @Test public void wechatDebitUsesShortNameProductAndPaymentTime() {
        PaymentPage p = check(WECHAT, TOLL, 380, "东城高速");
        assertEquals("微信支付", p.source);
        assertEquals("ETC通行费代扣", p.bill.remark);
        assertEquals("transport", p.categoryId);
        assertEquals(LocalDateTime.of(2025,3,2,9,10,11), p.time);
        check(WECHAT, TOLL.replace("−3.80", "−\n３\n．\n８０"), 380, "东城高速");
    }

    @Test public void alipayUsesTheUnderlyingDeliveryStore() {
        PaymentPage p = check(ALIPAY, ALI, 1878, STORE);
        assertEquals("支付宝", p.source);
        assertEquals("淘宝闪购", p.platform);
        assertEquals("food", p.categoryId);
        assertEquals(LocalDateTime.of(2025,3,6,12,30,1), p.time);
        check(ALIPAY, ALI.replace("外卖订单", "\n外卖订单"), 1878, STORE);
    }

    @Test public void groupedAccessibilityLabelsKeepThousandsSeparators() {
        check(WECHAT, TOLL.replace("\n", "，"), 380, "东城高速");
        check(ALIPAY, "账单详情，淘宝闪购 -18.78 交易成功，商品说明，" + STORE + "外卖订单", 1878, STORE);
        check(ALIPAY, "账单详情，文具店，-1,234.56，交易成功，付款方式，余额", 123456, "文具店");
        check(TAOBAO, FLASH_ORDER.replace("\n", "，"), 1878, STORE);
        check(TAOBAO, SHOP.replace("\n", "，"), 13716, "青禾服饰旗舰店");
    }

    @Test public void meituanDoesNotTreatPickupCodeOrListPriceAsPayment() {
        for (String pkg : new String[] {MEITUAN, WAIMAI}) {
            PaymentPage p = check(pkg, PICKUP, 4990, "汉堡王(晴川广场店)");
            assertEquals("美团外卖", p.source);
            assertEquals("", p.bill.remark);
            assertEquals(LocalDateTime.of(2025,3,7,8,40,15), p.time);
        }
        assertNull(parse(WAIMAI, PICKUP.replace("实付", "原价")));
        assertNull(parse(MEITUAN, "订单详情\n已完成\n配送费\n实付\n￥2"));
    }

    @Test public void flashSummaryBeatsIndividualChargesIncludingSplitNodes() {
        for (String pkg : new String[] {TAOBAO, ELEME}) {
            PaymentPage p = check(pkg, FLASH_ORDER, 1878, STORE);
            assertEquals("淘宝闪购", p.source);
            assertEquals("", p.bill.remark);
            assertNull(p.time);
            check(pkg, ITEMS + "价格明细 总优惠￥16.12 实付￥18.78", 1878, STORE);
            check(pkg, ITEMS + "价格明细\n总优惠\n实付\n¥16.12\n¥18.78", 1878, STORE);
            check(pkg, ITEMS.replace("实付", "实付款") + "总优惠 ¥16.12 实付 ¥18.78", 1878, STORE);
            assertNull(parse(pkg, ITEMS));
            assertNull(parse(pkg, ITEMS + "价格明细\n总优惠\n实付\n¥16.12"));
            assertNull(parse(pkg, ITEMS + "总优惠￥16.12 实付￥0"));
            assertNull(parse(pkg, ITEMS + "价格明细 实付 ¥18.78\n价格明细 实付 ¥28.78"));
        }
    }

    @Test public void taobaoUsesOrderTotalAndIgnoresRefundButton() {
        PaymentPage p = check(TAOBAO, SHOP, 13716, "青禾服饰旗舰店");
        assertEquals("淘宝购物", p.source);
        assertEquals("shopping", p.categoryId);
        assertEquals("taobao", p.icon);
        assertNull(parse(TAOBAO, SHOP.replace("实付款", "合计")));
        check(TAOBAO, SHOP.replace("实付款\n¥137.16", "实付款\n¥137\n.\n16"), 13716, "青禾服饰旗舰店");
        check(TAOBAO, SHOP.replace("青禾服饰旗舰店", ""), 13716, "");
    }

    @Test public void walletSuccessIsSeparateFromDiscountsAndBalances() {
        check(WECHAT, "支付成功\n¥28.00\n商户名称\n小区超市\n支付方式\n零钱\n优惠\n-¥5.00\n完成", 2800, "小区超市");
        check(ALIPAY, "交易成功\n账单详情\n付款金额\n¥19.80\n优惠券\n-¥0.20", 1980, "");
        check(WECHAT, "微信支付\n付款成功\n￥1,234.56\n收款方：面馆\n完成", 123456, "面馆");
        check(ALIPAY, "支付成功 ¥20\n付款方式 花呗\n商户名称 小店\n商品说明 138****0000", 2000, "小店");
        assertNull(parse(WECHAT, "当前状态\n支付成功\n余额\n￥1200\n付款时间"));
        assertNull(parse(WECHAT, "微信支付\n支付成功\n优惠券\n¥10\n完成"));
        assertNull(parse(ALIPAY, "账单详情\n交易成功\n优惠\n-¥0.20"));
    }

    @Test public void quietOnUnrelatedUnpaidCancelledOrAmbiguousScreens() {
        assertNull(parse("com.tencent.mm.clone", TOLL));
        assertNull(parse("com.example", SHOP));
        assertNull(parse(WECHAT, SHOP));
        assertNull(parse(TAOBAO, ALI));
        assertNull(parse(ALIPAY, null));
        assertNull(parse(WECHAT, "张三\n支付成功了吗？\n¥128\n完成"));
        assertNull(parse(WECHAT, "微信支付\n支付成功\n¥8.00"));
        assertNull(parse(ALIPAY, "收款成功\n+¥20\n交易成功\n账单详情"));
        assertNull(parse(WECHAT, TOLL.replace("−3.80", "+3.80")));
        assertNull(parse(ALIPAY, ALI + "\n-80.00"));
        for (String state : new String[]{"待付款","支付失败","已申请退款","已取消","交易关闭","退款中",
                "退款成功","全部订单","输入支付密码","未支付","提交订单","按住说话"}) {
            assertNull(state, parse(TAOBAO, SHOP + "\n" + state));
            assertNull(state, parse(WECHAT, TOLL + "\n" + state));
        }
        for (String invalid : new String[]{"¥0","¥18.888","¥19.90%","¥1234567890","¥2.80 USD","¥29,99","¥-8"}) {
            assertNull(invalid, parse(TAOBAO, SHOP.replace("¥137.16", invalid)));
        }
    }

    @Test public void promptHistoryCorrelatesDeliveryAndWalletButNotDifferentOrders() {
        PaymentPageHistory history = new PaymentPageHistory();
        PaymentPage delivery = parse(TAOBAO, FLASH_ORDER);
        assertTrue(history.offer(delivery, 0));
        assertFalse(history.offer(delivery, 5_000));
        assertFalse(history.offer(parse(ALIPAY, ALI), 8_000));
        assertTrue(history.offer(parse(TAOBAO, FLASH_ORDER.replace("9876543210","9876543211")), 10_000));
        assertTrue(history.offer(parse(ALIPAY, ALI.replace(STORE, "青禾小馆")), 12_000));
        assertTrue(history.offer(delivery, 120_000));
        history = new PaymentPageHistory();
        assertTrue(history.offer(parse(ALIPAY, ALI), 0));
        assertFalse(history.offer(parse(ELEME, FLASH_ORDER + "\n下单时间\n2025-03-06 12:29:30"), 15_000));
        assertTrue(history.offer(parse(ALIPAY, ALI.replace("12:30:01", "12:30:02")), 16_000));
    }

    @Test public void badDatesDoNotPoisonTheDraftAndPaymentTimeHasPriority() {
        assertNull(parse(WECHAT, TOLL.replace("03月02日", "02月31日")).time);
        assertEquals(LocalDateTime.of(2025,3,7,8,41,0),
                parse(WAIMAI, PICKUP + "\n支付时间 2025/03/07 08:41").time);
    }

    private static PaymentPage check(String pkg, String text, long cents, String merchant) {
        PaymentPage page = parse(pkg, text);
        assertNotNull(pkg, page);
        assertEquals(cents, page.bill.cents);
        assertEquals(merchant, page.bill.merchant);
        assertFalse(page.bill.income);
        return page;
    }
}
