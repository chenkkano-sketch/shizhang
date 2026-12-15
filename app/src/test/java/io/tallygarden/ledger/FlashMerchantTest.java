package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

/** Delivery receipts with the promotion, store logo, branch, shipping badge and totals.
 * Fixtures intentionally omit private order, contact, and address information. */
public class FlashMerchantTest {
    private static final String SHOP = "瑞幸咖啡(春风广场店)";
    private static final String PREFIX = "订单已送达\n再买一单 评价 联系商家 电话骑士 开发票\n评价得120淘金币\n"
            + "多单挑战\n完成挑战，恭喜获得3张1对1急送券\n实付满15即可计入任务进度\n105/105元 去领奖\n";
    private static final String SUMMARY = "\n共3件\n价格明细 总优惠¥20.2 实付¥29.8\n"
            + "收货信息\n备注 依据餐量提供餐具\n发票 未添加开票信息\n支付方式 支付宝\n订单信息";
    private static final String OCR = PREFIX + "闪购瑞幸咖啡（春风广场店） 商家自配送"
            + SUMMARY.replace("20.2 实付¥29.8", "20．2实付¥29·8");

    private static void check(AutoBillParser.Result result) {
        assertEquals(2980, result.cents);
        assertFalse(result.income);
        assertEquals(SHOP, result.merchant);
        assertEquals(Arrays.asList(SHOP, "瑞幸咖啡"), result.merchantSuggestions);
    }

    private static void checkPage(PaymentPage page) {
        assertNotNull(page);
        assertEquals("淘宝闪购", page.platform);
        assertEquals("", page.bill.remark);
        check(page.bill);
    }

    @Test public void oneOcrRowProvidesTheStoreForScreenshotsAndWindowRecognition() {
        AutoBillParser.Result screenshot = AutoBillParser.parse(OCR);
        assertEquals(2980, screenshot.cents);
        assertEquals(SHOP, screenshot.merchant);
        assertEquals(SHOP, screenshot.remark);
        check(MerchantSuggestions.enrich(PaymentPage.normalize(OCR), screenshot));
        checkPage(PaymentWindowText.parse(PaymentPage.TAOBAO, OCR));
        checkPage(FloatingBill.parse(PaymentPage.TAOBAO, OCR));
    }

    @Test public void joinedAndSplitAccessibilityHeadersGiveTheSameStore() {
        for (String heading : new String[]{
                "闪购 瑞幸咖啡（春风广场店） > 商家自配送",
                "闪购瑞幸咖啡(春风广场店)商家自配送",
                "闪购\n瑞幸咖啡(春风广场店)\n商家自配送",
                "瑞幸咖啡（春风广场店） › 商家自配送",
                "闪购，瑞幸咖啡，(春风广场店)，商家自配送",
                "淘宝闪购\n瑞幸咖啡(春风\n广场店) 〉 商家自配送",
                "闪 购 瑞 幸 咖 啡 （ 春 风 广 场 店 ） > 商 家 自 配 送"}) {
            String order = PREFIX + heading + SUMMARY;
            checkPage(PaymentPage.parse(PaymentPage.TAOBAO, order));
            checkPage(FloatingBill.parse(PaymentPage.TAOBAO, order));
            checkPage(PaymentWindowText.parse(PaymentPage.TAOBAO, order));
        }
    }

    @Test public void supplementalReadCanOfferBothNamesButCannotReplaceTheTotal() {
        PaymentPage original = PaymentPage.parse(PaymentPage.TAOBAO, PREFIX + "闪购" + SUMMARY);
        assertNotNull(original);
        assertTrue(original.bill.merchant.isEmpty());
        PaymentPage combined = FloatingBill.combine(PaymentPage.TAOBAO, original, OCR);
        assertEquals(Arrays.asList(SHOP, "瑞幸咖啡"), combined.bill.merchantSuggestions);
        assertEquals(2980, combined.bill.cents);
        assertSame(original, FloatingBill.combine(PaymentPage.TAOBAO, original, OCR.replace("29·8", "50.0")));
    }

    @Test public void fruitOrderPreservesDecimalAndShopSeparatorsAcrossEntryPoints() {
        String shop = "小果Fresh·水果·果切(南门店)";
        for (String price : new String[] {"¥17.4", "￥１７．４", "¥17\n.\n4", "17 · 4", "¥17。4",
                "¥17•4", "Y17∙4", "¥17‧4", "¥17⋅4", "￥17.40"}) {
            String body = "订单已送达\n感谢你对淘宝闪购的信任，期待再次光临\n送至 示例酒店(测试店)8楼\n"
                    + "联系商家\n其他服务 坏单包退，号码保护 >\n闪购 小果Fresh • 水果 · 果切（南门店） ›\nx1\n"
                    + "价格明细 总优惠¥24 实付款" + price + "\n收货地址 示例酒店(测试店)8楼\n"
                    + "送达时间 尽快送达\n配送方式 蓝骑士专送\n订单信息";
            AutoBillParser.Result draft = AutoBillParser.parse(body);
            assertEquals(price, 1740, draft.cents);
            assertEquals(shop, draft.merchant);
            for (PaymentPage page : new PaymentPage[]{PaymentPage.parse(PaymentPage.TAOBAO, body),
                    FloatingBill.parse(PaymentPage.TAOBAO, body), PaymentWindowText.parse(PaymentPage.TAOBAO, body)}) {
                assertNotNull(price, page);
                assertEquals(price, 1740, page.bill.cents);
                assertEquals(shop, page.bill.merchant);
                assertEquals(Arrays.asList(shop), page.bill.merchantSuggestions);
            }
        }
    }

    @Test public void integersRequireActualDecimalEvidence() {
        String order = "订单已送达\n闪购 星巴克(示例店) 商家自配送\n价格明细 总优惠¥24 实付款¥174\n订单信息";
        PaymentPage page = PaymentWindowText.parse(PaymentPage.TAOBAO, order);
        assertNotNull(page);
        assertEquals(17400, page.bill.cents);
        assertEquals(Arrays.asList("星巴克(示例店)", "星巴克"), page.bill.merchantSuggestions);
        assertEquals(17400, FloatingBill.parse(PaymentPage.TAOBAO, order).bill.cents);
        assertEquals(17400, AutoBillParser.parse(order).cents);
        assertEquals(117400, AutoBillParser.parse(order.replace("¥174", "¥1,174")).cents);
    }

    @Test public void incompleteTotalsNeverBecomeAChargeForTheFirstDigitOrAnItem() {
        for (String broken : new String[]{"1Z4", "1O4", "17 4", "17\n4", "17.4O", "1 74"}) {
            String body = "订单已送达\n闪购 春风果切(北门店)\n单品实付 ¥8\n价格明细 总优惠¥24 实付款¥"
                    + broken + "\n订单信息";
            assertEquals(broken, 0, AutoBillParser.parse(body).cents);
            assertNull(broken, PaymentPage.parse(PaymentPage.TAOBAO, body));
            assertNull(broken, FloatingBill.parse(PaymentPage.TAOBAO, body));
            assertNull(broken, PaymentWindowText.parse(PaymentPage.TAOBAO, body));
        }
    }

    @Test public void noChargeFromPromotionPriceAndNoStoreFromDeliveryOrPersonalLabels() {
        String noStore = PREFIX + "闪购\n商家自配送\n共3件\n收货地址\n春风路便利店\n配送骑手\n外卖骑手";
        assertNull(PaymentWindowText.parse(PaymentPage.TAOBAO, noStore));
        assertNull(FloatingBill.parse(PaymentPage.TAOBAO, noStore));
        assertTrue(MerchantSuggestions.names(noStore).isEmpty());
        assertTrue(MerchantSuggestions.names("备注\n瑞幸咖啡\n商品名称\n拿铁咖啡").isEmpty());
        assertNull(PaymentPage.parse(PaymentPage.TAOBAO, OCR + "\n已退款"));
    }
}
