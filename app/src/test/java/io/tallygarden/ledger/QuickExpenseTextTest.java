package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.*;

public final class QuickExpenseTextTest {
    private static final String STORE = "商户名称 青禾小馆\n";
    private static final String TOLL = "全部账单\n东城高速\n−3.80\n当前状态 支付成功\n支付时间 2025年1月1日 08:00:00\n"
            + "商品 ETC通行费代扣\n商户全称 东城高速收费中心\n支付方式 零钱\n发起群收款";
    private static final String ALI = "账单详情 全部账单\n淘宝闪购\n-18.78\n交易成功\n付款方式 储蓄卡\n"
            + "商品说明 南城烧鹅(春风路店)外卖订单\n支付奖励 立即领取2积分\n计入收支\nAA收款";
    private static final String PICKUP = "订单详情\n已完成\n取单码\n1234\n汉堡王（晴川广场店） >\n联系 地址\n"
            + "商品明细\n双人餐 ¥96.5 ¥49.9\n实付 ¥49.9\n订单信息\n付款方式 微信支付\n再来一单";
    private static final String ITEMS = "商家正在备餐\n改订单信息 联系商家 取消订单 开发票\n闪购 南城烧鹅(春风路店) > 闪购专送\n"
            + "肉卷 实付 ¥0.55\n卤肉饭 实付 ¥16.23\n打包费 ¥2\n配送费 实付 ¥0\n";
    private static final String FLASH = ITEMS + "价格明细 ∧ 总优惠 ￥16.12 实付 ￥18.78\n总价 ￥34.9\n订单信息";
    private static final String SHOP = "待发货\n青禾服饰旗舰店 直播中 >\n保暖上衣 ￥178\n实付价 ¥137.16 价格明细\n"
            + "更换款式 加入购物车 退款\n商品总价 ¥178\n店铺优惠 -¥13\n平台优惠 -¥27.84\n共减¥40.84 优惠解析 实付款 ￥137.16\n订单信息";

    @Test public void recognizesFiveVerifiedExpensesDespiteButtonsAndDiscounts() {
        for (String text : new String[] {TOLL, ALI, PICKUP, FLASH, SHOP}) {
            assertTrue(text, eligible(text));
            assertFalse(text, eligible(text + "\n退款成功"));
            assertFalse(text, eligible(text + "\n" + text));
        }
        assertTrue(eligible(ITEMS + "价格明细 总优惠 实付\n￥16.12 ￥18.78"));
        assertFalse(eligible(ITEMS));
        assertFalse(eligible(ITEMS + "价格明细 总优惠 实付\n￥16.12"));
        assertFalse(eligible(SHOP.replace("实付款", "合计")));
        assertFalse(eligible(PICKUP.replace("实付", "原价")));
    }

    @Test public void allowsUnambiguousReceiptsAndMerchantExpenses() {
        for (String text : new String[] {
                "微信支付\n支付成功\n￥38.00\n商户名称：小区超市\n支付方式 零钱\n剩余余额 ¥300",
                "付款成功\n50元\n收款方 兰州拉面\n对方已收款",
                "支付成功 ¥15\n备注：同事聚餐\n商户名称\n小区餐厅\n商品名称：冰咖啡",
                "淘宝订单详情\n棉花旗舰店 >\n¥128.00\n运费 ¥5.00\n优惠 -¥20.00\n合计 ¥133\n实付款 ¥113",
                "商品总价 ¥29.9\n店铺优惠\n-¥10.00\n实付金额\n19.90\n商家名称：橙子店",
                "实付 ¥25\n商 户 名 称 Coffee Republic",
                "已使用\n单人套餐 ¥88\n免预约 实付 ¥83 〉\n春风小馆(北门店)\n营业中 09:00-21:00\n团购详情",
                "青禾便利店\n实付 ¥20.00", STORE + "实 付 ￥１ ８ ．７ ８", STORE + "支出金额：￥1,234.56",
                STORE + "支出18.78元", STORE + "支出 -¥19.20", STORE + "已支付\n¥30.50"
        }) assertTrue(text, eligible(text));
    }

    @Test public void keepsAmbiguousAmountsMerchantsAndListsForReview() {
        assertFalse(QuickExpenseText.eligible(null, null));
        assertFalse(QuickExpenseText.eligible(TOLL, null));
        assertFalse(QuickExpenseText.eligible(null, AutoBillParser.parse(TOLL)));
        assertFalse(QuickExpenseText.eligible(ALI, AutoBillParser.parse(TOLL)));
        assertFalse(QuickExpenseText.eligible(TOLL, new AutoBillParser.Result(380, "", true, "东城高速")));
        assertFalse(QuickExpenseText.eligible(TOLL, new AutoBillParser.Result(123, "", false, "东城高速")));
        for (String text : new String[] {
                "商家名称：未知商户\n实付 ¥20", "实付 ¥25\n商品说明 小区超市", "商户全称 青禾小馆…\n实付 ¥25",
                "甲旗舰店 >\n乙旗舰店 >\n合计实付 ¥25", "送至\n青禾便利店\n实付款 ¥25",
                "闪购 青禾小馆 > 闪购专送\n小面 实付 ¥20", "商品明细\n拿铁咖啡\n实付 ¥20",
                STORE + "实付¥20\n实付¥20", STORE + "实付¥20\n支付金额 ¥19", STORE + "实付¥20\n¥19",
                STORE + "实付¥20\n另一家小店 ¥25", STORE + "实付¥20\n支出 -¥19",
                STORE + "支出 20\n-19.00", STORE + "实付 ¥137 16", STORE + "支付成功\n¥20\n¥19",
                STORE + "价格明细\n配送费\n实付 ¥3", STORE + "实付¥0", STORE + "实付¥1.234",
                STORE + "付款金额 ¥19.90", STORE + "应付 ¥20", STORE + "¥19.90", STORE + "合计 ¥29",
                STORE + "实付价 ¥30", STORE + "单品 实付 ¥30", STORE + "预计实付 ¥30"
        }) assertFalse(text, eligible(text));
    }

    @Test public void blocksOtherDirectionsUnpaidStatesAndForeignCurrencies() {
        for (String status : new String[] {
                "待付款", "未支付", "确认支付", "去付款", "立即支付", "支付失败", "已取消", "订单取消",
                "退款中", "订单已退款", "退款金额 ￥1", "收款成功", "收入", "转账", "转给某人", "+￥20",
                "交易关闭", "购物车", "加入购物车", "商品详情", "提交订单", "立即购买", "已关闭",
                "全部订单", "账单列表", "交易列表", "本月支出", "登录密码", "港币", "USD", "欧元", "JPY"
        }) assertFalse(status, eligible(STORE + "实付 ¥18.78\n" + status));
    }

    private static boolean eligible(String text) {
        return QuickExpenseText.eligible(text, AutoBillParser.parse(text));
    }
}
