package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.*;

public final class ScreenshotBillTest {
    @Test public void ignoresEverydayScreenshotsAndGameScores() {
        for (String text : new String[] {
                null, "", "  \n", "12:34\n87%\n2026年12月16日", "19.90", "-28.50",
                "战斗胜利\n本局得分 +288\n合计 288\n恭喜升级", "游戏商店 >\n经验 +20\n余额 ¥500", "获得 100 元宝",
                "微信支付\n获得100元宝", "增加 20 元素伤害", "获得100元气值", "2026元旦", "2元券",
                "商户名称：未知商户", "商家名称：未填写",
                "游戏商城\n评分\n4.9", "聊天记录\n明天还你 20 元", "备注：青禾便利店",
                "商品名称：拿铁咖啡", "常用商家\n青禾咖啡", "商户名称\n暂无", "收货地址\n春风路便利店",
                "账单详情\n订单号 20261216112233\n支付时间 18:30", "余额 ¥600.00\n优惠 -¥30.5\n尾号 5678",
                "支付成功", "实付 ¥0.00", "￥19.90\n￥28.90"
        }) assertNull(text, ScreenshotBill.parse(text, true));
    }

    @Test public void acceptsClearAmountsWithoutAStoreAndContextualWalletNumbers() {
        for (String text : new String[] {
                "￥１８．５０", "18.50元", "CNY 18.50", "实付 18.50", "金额(元)\n18.50",
                "合计 18.50", "合计(元)\n18.50", "总计（元）：18.50",
                "支付成功\n18.50", "账单详情\n青禾书局\n−18.50\n交易成功", "战绩 +50\n¥18.50"
        }) {
            ScreenshotBill bill = ScreenshotBill.parse(text, true);
            assertNotNull(text, bill);
            assertEquals(text, 1850, bill.draft.cents);
            assertFalse(text, bill.quickEligible);
        }
        ScreenshotBill income = ScreenshotBill.parse("收款到账\n+¥18.50\n交易对方 小张", true);
        assertTrue(income.draft.income);
        assertFalse(income.quickEligible);
    }

    @Test public void jdOrderUsesTheFinalTotalEvenWhenOcrSplitsTheSummary() {
        // Only the price layout is needed here. Omit all recipient and order identifiers.
        String items = "完成\n已准时送达\n您的订单已签收\n自营 京东\n京东超市 到手¥7.9\n数量 ×1 ¥11.9\n2元券\n"
                + "评价晒单 退款/售后 加购物车\n京东超市 到手¥28.11\n数量 ×1 ¥35.9\n2元券\n";
        for (String summary : new String[] {
                "实付款 共减¥11.83 合计 ¥35.97 >",
                "实 付 款\n共 减 ¥ 11 · 83 合 计 ¥ 35 · 97 〉",
                "实付款\n共减\n¥11.83\n合计\n￥\n35.97",
                "实付款 共减 合计\n¥11.83 ¥35.97",
                "实付款\n共减\n合计\n¥11.83\n¥35.97",
                "商品总额 ¥47.80\n共减 ¥11.83\n合计 ¥35.97",
                "实付款 共减¥11.83 合计Y35.97",
                "合计 ¥47.80\n实付款 ¥35.97"
        }) {
            ScreenshotBill bill = ScreenshotBill.parse(items + summary + "\n支付方式 银行卡支付\n全部订单信息", true);
            assertNotNull(summary, bill);
            assertEquals(summary, 3597, bill.draft.cents);
            assertFalse(summary, bill.draft.income);
            assertFalse(summary, bill.quickEligible);
        }
        for (String partial : new String[]{"共减 ¥11.83", "实付款 共减 合计\n¥11.83",
                "商品合计 ¥47.80", "优惠合计 ¥11.83", "合计 ¥35 97 〉", "合计 ¥35.97\n合计 ¥12.50"}) {
            assertNull(partial, ScreenshotBill.parse(partial, true));
        }
    }

    @Test public void labeledMerchantAllowsManualAmountButNeverQuickSave() {
        for (String field : new String[] {"商户名称：", "商 户 名 称\n", "商家 ", "收款单位：", "店铺名："}) {
            ScreenshotBill bill = ScreenshotBill.parse(field + "青禾书局\n备注：工作用书", true);
            assertNotNull(field, bill);
            assertEquals("青禾书局", bill.draft.merchant);
            assertEquals("工作用书", bill.draft.remark);
            assertEquals(0, bill.draft.cents);
            assertFalse(bill.quickEligible);
        }
    }

    @Test public void quickSaveRequiresOriginalUnchangedMerchantAndExplicitPermission() {
        String text = "商户名称：青禾小馆\n实付 ¥18.50";
        assertTrue(ScreenshotBill.parse(text, true).quickEligible);
        assertFalse(ScreenshotBill.parse(text, false).quickEligible);
        String changed = "青禾便利店\n实付 ¥18.50\n收款单位：青禾书局";
        assertTrue(QuickExpenseText.eligible(changed, AutoBillParser.parse(changed)));
        ScreenshotBill updated = ScreenshotBill.parse(changed, true);
        assertEquals("青禾书局", updated.draft.merchant);
        assertFalse(updated.quickEligible);
        ScreenshotBill enriched = ScreenshotBill.parse("收款单位：青禾书局\n实付 ¥18.50", true);
        assertEquals("青禾书局", enriched.draft.merchant);
        assertFalse(enriched.quickEligible);
    }
}
