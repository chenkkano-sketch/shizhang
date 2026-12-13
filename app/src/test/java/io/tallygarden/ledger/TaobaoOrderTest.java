package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.*;

public final class TaobaoOrderTest {
    private static final String LIST = "全部订单\n待付款\n待发货\n待收货\n待评价\n"
            + "实付款 ¥137.16\n实付款 ¥25.00\n确认收货\n实付款 ¥36.00";
    private static final String ITEM = "待发货\n预计明天发货，后天送达\n送至 春风路便利店\n"
            + "陈 86-138****0000 号码保护中\n青禾内衣旗舰店 直播中 >\n保暖上衣 ¥178\n"
            + "实付价 ¥137.16 价格明细\n更换款式 加入购物车 退款\n";
    private static final String DETAIL = ITEM + "商品总价 共1件 ¥178\n店铺优惠 -¥13\n平台优惠 -¥27.84\n"
            + "共减¥40.84 优惠解析 > 实付款¥137.16\n订单信息 共5项 1234567890 复制\n订单保障\n催发货 修改地址";

    @Test public void underlyingListCanTriggerCheckingButNeverCreateADraft() {
        assertTrue(TaobaoOrder.candidate(LIST));
        assertTrue(TaobaoOrder.candidate(DETAIL));
        assertTrue(TaobaoOrder.candidate("订单详情\n待发货\n商品总价"));
        assertFalse(TaobaoOrder.candidate("全部订单\n待付款\n待发货\n待收货\n实付款 ¥137.16"));
        assertNull(TaobaoOrder.parse(LIST));
        assertNull(TaobaoOrder.parse(LIST + "\n" + DETAIL));
        assertNull(TaobaoOrder.parse("搜索订单\n" + DETAIL));
        assertNull(TaobaoOrder.parse("待 发 货\n待 收 货\n" + DETAIL));
        assertNull(TaobaoOrder.parse("待 付\n款\n" + DETAIL));
        assertNull(TaobaoOrder.parse("待发货\n实付款 ¥137.16\n确认收货"));
        assertNull(TaobaoOrder.parse(DETAIL + "\n实付款 ¥137.16"));
        assertNull(TaobaoOrder.parse(DETAIL + "\n实付款 ¥25.00"));
    }

    @Test public void neverCheckUnrelatedCheckoutOrSensitiveWindows() {
        assertFalse(TaobaoOrder.candidate(null));
        assertFalse(TaobaoOrder.candidate("淘宝\n购物车\n我的订单\n全部订单\n待付款 待发货 待收货"));
        assertFalse(TaobaoOrder.candidate("购物车\n商品总价 ¥178\n店铺优惠\n加入购物车"));
        assertFalse(TaobaoOrder.candidate("待付款\n订单信息\n实付款¥18"));
        for (String blocker : new String[]{"支 付 密 码", "验 证 码", "聊天记录", "按住说话", "发送消息",
                "确认订单", "提交订单", "立即支付", "去结算", "收银台"}) {
            assertFalse(blocker, TaobaoOrder.candidate(LIST + "\n" + blocker));
            assertFalse(blocker, TaobaoOrder.candidate(DETAIL + "\n" + blocker));
            assertNull(blocker, TaobaoOrder.parse(DETAIL + "\n" + blocker));
        }
    }

    @Test public void ocrRequiresWholeOrderTotalAndKeepsOnlyShop() {
        check(DETAIL);
        check(DETAIL.replace("待发货", "待 发 货").replace("青禾内衣旗舰店", "青 禾 内 衣 旗 舰 店")
                .replace("实付款¥137.16", "实 付 款 ￥ １ ３ ７ · １ ６"));
        check(DETAIL.replace("待发货", "待\n收货").replace("商品总价", "商 品\n总 价")
                .replace("实付款¥137.16", "实付\n款\n￥\n137\n.\n16").replace("订单信息", "订 单 信 息"));
        check(DETAIL.replace("待发货", "交易成功").replace("实付款¥137.16", "实付款 Y137。16"));
        check(DETAIL.replace("待发货", "等待卖家发货").replace("\n订单信息", " 订单信息"));
        PaymentPage unnamed = TaobaoOrder.parse(DETAIL.replace("青禾内衣旗舰店 直播中 >", ""));
        assertNotNull(unnamed);
        assertEquals("", unnamed.bill.merchant);
    }

    @Test public void noGuessingFromItemPricesRefundsOrIncompleteTotals() {
        assertNull(TaobaoOrder.parse(null));
        assertNull(TaobaoOrder.parse(ITEM));
        for (String state : new String[]{"", "待付款", "交易关闭", "已取消", "已退款", "退款成功", "退款中"}) {
            assertNull(state, TaobaoOrder.parse(DETAIL.replace("待发货", state)));
        }
        for (String amount : new String[]{"", "实付价 ¥137.16", "合计 ¥178", "实付款 ¥0", "实付款 -¥13",
                "实付款 ¥137.166", "实付款 ¥137 16", "实付款 ¥13,71", "实付款 ¥12.00 USD", "实付款 ¥12.5%"}) {
            assertNull(amount, TaobaoOrder.parse(DETAIL.replace("实付款¥137.16", amount)));
        }
        assertNull(TaobaoOrder.parse(DETAIL + "\n已申请退款"));
        assertNull(TaobaoOrder.parse(DETAIL + "\n退款中"));
        assertNull(TaobaoOrder.parse(DETAIL + "\n退款\n成功"));
        assertNull(TaobaoOrder.parse(DETAIL.replace("青禾内衣旗舰店", "建新路10号便民店")));
    }

    private static void check(String text) {
        PaymentPage page = TaobaoOrder.parse(text);
        assertNotNull(page);
        assertEquals("淘宝购物", page.source);
        assertEquals(13716, page.bill.cents);
        assertEquals("青禾内衣旗舰店", page.bill.merchant);
        assertEquals("", page.bill.remark);
        assertFalse(page.bill.income);
    }
}
