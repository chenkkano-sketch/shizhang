package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class MerchantSuggestionsTest {
    private static PaymentPage order(String app, String lines) {
        PaymentPage result = FloatingBill.parse(app, "订单详情\n已完成\n" + lines + "\n实付金额 ¥27.30");
        assertNotNull(lines, result);
        assertEquals(2730, result.bill.cents);
        return result;
    }

    @Test public void moreStoreFieldsAndSplitBranchesAcrossAllFiveApps() {
        for (String app : FloatingBill.PACKAGES) {
            for (String label : new String[]{"商户简称", "卖家昵称", "收款方全称", "店铺名", "门店名", "商家信息", "收款商户名称"}) {
                PaymentPage p = order(app, label + "：\n青禾茶馆\n（春风路店）");
                assertEquals(app + " " + label, "青禾茶馆(春风路店)", p.bill.merchant);
                assertEquals(Collections.singletonList(p.bill.merchant), p.bill.merchantSuggestions);
            }
        }
        assertEquals("青禾茶馆(春风路店)", order(FloatingBill.JD, "商 户 简 称 青禾茶馆(春风\n路店) >").bill.merchant);
        assertEquals("Coffee Republic", order(FloatingBill.PDD, "店铺名 Coffee Republic 进入店铺").bill.merchant);
    }

    @Test public void twoStoresStayChoicesAndDoNotSupplyDefaults() {
        for (String lines : new String[]{"甲旗舰店 >\n乙旗舰店 ›", "店铺名：甲旗舰店\n店铺名：乙旗舰店"}) {
            PaymentPage p = order(PaymentPage.TAOBAO, lines);
            assertEquals("", p.bill.merchant);
            assertEquals(Arrays.asList("甲旗舰店", "乙旗舰店"), p.bill.merchantSuggestions);
        }
    }

    @Test public void headingWithoutShopSuffixIsOptionalAndDeduplicated() {
        PaymentPage p = order(FloatingBill.PDD, "南城小厨 ›\n南 城 小 厨\n进入店铺\n好时光\n联系卖家");
        assertEquals("", p.bill.merchant);
        assertEquals(Arrays.asList("南城小厨", "好时光"), p.bill.merchantSuggestions);
        assertEquals(Collections.singletonList("青禾茶馆"), MerchantSuggestions.names("订单详情\n青禾茶馆 >\n青 禾 茶 馆"));
    }

    @Test public void sensitiveOrUnrelatedFieldsCannotAppearInTheMenu() {
        String lines = "收货地址\n春风路便利店\n联系人\n李小馆\n送至\n春风超市\n备注\n小区超市\n"
                + "商品名称\n拿铁咖啡\n订单号 1234567890987\n商家电话 138****0000\n门店名称：春风路18号便利店\n"
                + "卖家昵称：13700000000\n我的订单 >\n查看评价 >\n配送至 春风便利店\n适用门店 >\n发票 ›\n"
                + "支付方式\n余额\n订单信息\n评价\n入账时间\n京东\n联系商家\n收款商家：支付宝\n进店";
        assertEquals(Collections.emptyList(), MerchantSuggestions.names(lines));
        assertTrue(FloatingBill.names("登录\n青禾小馆 >").isEmpty());
        assertTrue(FloatingBill.names("全部订单\n青禾小馆 >").isEmpty());
    }

    @Test public void namesAcrossSupplementaryReadsAreBoundedAndOnlyForMatchingPayments() {
        PaymentPage original = order(FloatingBill.JD, "订单编号 111111111");
        String other = "订单详情\n店铺名称：南城小厨\n实付金额 ¥27.30\n订单编号 222222222";
        assertSame(original, FloatingBill.combine(FloatingBill.JD, original, other));
        String matching = other.replace("222222222", "111111111");
        assertSame(original, FloatingBill.combine(FloatingBill.JD, original, matching.replace("27.30", "19.99")));
        PaymentPage combined = FloatingBill.combine(FloatingBill.JD, original, matching);
        assertEquals(2730, combined.bill.cents);
        assertEquals("", combined.bill.merchant);
        assertEquals(Collections.singletonList("南城小厨"), combined.bill.merchantSuggestions);
        StringBuilder lines = new StringBuilder();
        for (char name = 'A'; name <= 'Z'; name++) lines.append(name).append("咖啡馆 >\n");
        List<String> choices = MerchantSuggestions.names(lines.toString());
        assertEquals(8, choices.size());
        assertEquals("A咖啡馆", choices.get(0));
    }

    @Test public void screenshotEnrichmentKeepsIndependentRemarkAndAmount() {
        String text = "账单详情\n支付成功 ¥32\n收款单位：青禾书局\n备注：工作用书";
        AutoBillParser.Result result = MerchantSuggestions.enrich(PaymentPage.normalize(text), AutoBillParser.parse(text));
        assertEquals(3200, result.cents);
        assertEquals("工作用书", result.remark);
        assertEquals("青禾书局", result.merchant);
    }
}
