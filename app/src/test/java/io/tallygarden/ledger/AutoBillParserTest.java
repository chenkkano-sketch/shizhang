package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class AutoBillParserTest {
    @Test public void weChatPayAndTransfers() {
        expect("微信支付\n支付成功\n￥ 38.00\n商户名称：小区超市\n支付方式 零钱\n剩余余额 ¥300", 3800, "小区超市", false);
        expect("账单详情\n蜜雪冰城\n− 8.50\n当前状态 支付成功\n交易单号 420000123456789", 850, "蜜雪冰城", false);
        expect("收款到账\n￥\n8.88\n交易对方\n小张\n转账备注\n周末聚餐", 888, "周末聚餐", true);
        expect("付款金额(元)\n１２．５\n商品\n早餐\n添加备注", 1250, "早餐", false);
        expect("付款成功\n50元\n收款方 兰州拉面\n对方已收款", 5000, "兰州拉面", false);
        expect("微信收款助手\n微信收款8.00元\n付款方备注：奶茶", 800, "奶茶", true);
        expect("付款给 小林 ￥18.88", 1888, "小林", false);
        expect("转账-转给李四\n-60.00\n收款方式：零钱", 6000, "李四", false);
    }

    @Test public void alipayPaymentsAndRefunds() {
        expect("账单详情\n支付宝\n-18.90\n交易成功\n商品说明 瑞幸咖啡\n付款方式 花呗", 1890, "瑞幸咖啡", false);
        expect("收款成功\n+¥1,234.50\n付款方：李四\n时间 2026/02/01 16:53:21", 123450, "李四", true);
        expect("退款成功\n退款金额：￥45\n原价 59.99\n商品名称 水杯", 4500, "水杯", true);
        expect("支付宝\n付款金额 20.00\n收款方：麦当劳\n备注：工作午餐", 2000, "工作午餐", false);
        expect("支付成功\n¥12.00\n退款金额 ¥1.20\n备注 附加服务", 1200, "附加服务", false);
        expect("金额：￥0.01\n商 户 名 称 Coffee Republic", 1, "Coffee Republic", false);
        expect("交易成功\n-30.00\n付款方式 信用卡 -1234\n商品说明 公交充值", 3000, "公交充值", false);
    }

    @Test public void taobaoPricesAndDiscounts() {
        expect("淘宝订单详情\n棉花旗舰店 >\n¥128.00\n运费 ¥5.00\n优惠 -¥20.00\n合计 ¥133\n实付款 ¥113", 11300, "棉花旗舰店", false);
        expect("应付 152.00 优惠金额 -30.50 实 付 ￥ １ ２ １ ． ５ ０\n商品 洗衣液", 12150, "洗衣液", false);
        expect("商品总价 ¥29.9\n店铺优惠\n-¥10.00\n实付金额\n19.90\n商家名称：橙子店", 1990, "橙子店", false);
        expect("已付款\n实付 0.00\n原价￥9.90\n合计￥9.90", 0, "", false);
        expect("合计¥18.00\n实付¥16.80\n支付金额¥16.80", 1680, "", false);
        expect("合计¥18.00\n满减 ¥3.80\n应付¥14.20", 1420, "", false);
        expect("应付:1,000元\n商品名称：蓝牙耳机", 100000, "蓝牙耳机", false);
        expect("￥29.90\n¥29.90", 2990, "", false);
    }

    @Test public void taobaoFlashOrderUsesShopAndOrderTotal() {
        // ML Kit joins the shop badges with the title and can misread the price-details label.
        expect("商家正在备餐\n改订单信息 联系商家 催一下 取消订单 开发票\n"
                + "闪购南城烧鹅(春风路店)> |闪购专送\n"
                + "【收藏领券0元购】肉卷 实付¥0.55\n【大师研发】卤肉饭 实付¥16.23\n"
                + "打包费 ¥2\n配送费 实付¥0\n价格榕明细へ 总优惠¥16.12 实付¥18.78\n"
                + "总价 ¥34.9\n商品优惠 -¥2.12\n配送费优惠 -¥4.0\n红包/抵用券 -¥10.0\n"
                + "备注 依据餐量提供餐具修改\n订单信息", 1878, "南城烧鹅(春风路店)", false);
        expect("淘宝闪购 青禾小馆 › 闪购专送\n套餐 实付 ¥29\n配送费 实付 ¥2\n"
                + "价格明细\n总优惠 ¥5\n实付 ¥31\n备注 少放辣 | 修改", 3100, "青禾小馆", false);
        expect("闪购 青禾小馆 >\n套餐 实付 ¥13\n价格明细 总优惠 ¥5 实付\n¥25", 2500, "青禾小馆", false);
    }

    @Test public void taobaoFlashShopBadgesCanBeSplitOrMissing() {
        expect("闪 购 茶 饮 （ 东 门 店 ） 〉 闪 购 专 送\n实付 8.9", 890, "茶饮(东门店)", false);
        expect("闪购\n小面馆（北街店） >\n闪购专送\n实付 ¥15\n备注\n无需餐具 修改", 1500, "小面馆(北街店)", false);
        expect("M Stand > 闪购专送\n实付 ¥20", 2000, "M Stand", false);
        expect("闪购\nM Stand >\n闪购专送\n实付 ¥20", 2000, "M Stand", false);
        expect("闪购\n鲜果屋\n闪购专送\n实付 ¥20", 2000, "鲜果屋", false);
        expect("淘宝闪购订单详情\n联系商家\n小面馆(北街店) >\n实付 ¥15\n备注 无需餐具", 1500, "小面馆(北街店)", false);
        expect("闪购小满茶饮(西湖店) >\n实付 ¥12\n备注 依据餐量提供餐具", 1200, "小满茶饮(西湖店)", false);
        expect("闪购 鲜果屋 闪购专送\n鲜果 实付 ¥10\n鲜奶 实付 ¥5", 0, "鲜果屋", false);
    }

    @Test public void taobaoFlashIgnoresControlsAndPreservesOtherPaymentRemarks() {
        expect("淘宝闪购\n商家正在备餐\n送至 春风路\n联系商家 取消订单\n闪购专送\n"
                + "【套餐】午饭\n实付 ¥22\n备注 依据餐量提供餐具 | 修改", 2200, "", false);
        expect("闪购\n【新品】鸡腿饭\n实付 18\n订单信息", 1800, "", false);
        expect("淘宝闪购\n商家正在备餐 >\n闪购专送\n实付 18", 1800, "", false);
        expect("淘宝闪购\n送至 春风路便利店\n闪购专送\n实付 ¥20", 2000, "", false);
        expect("淘宝闪购\n送至 春风路(便利店)\n闪购 青禾小馆 > 闪购专送\n实付 ¥20", 2000, "青禾小馆", false);
        expect("支付成功\n交易对方：淘宝闪购\n实付 ¥21\n备注：团队午餐", 2100, "团队午餐", false);
        expect("账单详情\n淘宝闪购\n-21.00\n交易备注：食堂 购买餐具", 2100, "食堂 购买餐具", false);
        expect("实付 ¥13\n总优惠 ¥5 实付 ¥25", 0, "", false);
    }

    @Test public void ignoresUnrelatedNumbersAndAmbiguousPrices() {
        expect(null, 0, "", false);
        expect("  \n\r ", 0, "", false);
        expect("付款时间\n2026.11.02 12:34\n订单号 202611021234567899\n尾号 1234", 0, "", false);
        expect("余额 ¥600.00\n银行卡尾号1234\n折扣 -30.5元\n运费:￥8.00", 0, "", false);
        expect("订单金额 2026-12-12\n应付 12:30\n折扣 85%", 0, "", false);
        expect("商户号 123456789\n交易单号 12345\n流水号 23456789", 0, "", false);
        expect("¥19.00\n¥29.00\n¥59.00", 0, "", false);
        expect("备注 13800138000\n支付金额 ¥50", 5000, "", false);
        expect("备注：138 0013 8000\n实付 8.90", 890, "", false);
        expect("支付金额 48.00 USD\n实付 48 美元", 0, "", false);
    }

    @Test public void respectsEditorAmountLimitAndPrecision() {
        expect("支付金额 ￥999,999,999.99", 99_999_999_999L, "", false);
        expect("支付金额 ￥1,000,000,000.00", 0, "", false);
        expect("¥88.999\n¥99,99\n¥12.34%", 0, "", false);
    }

    private static void expect(String text, long cents, String remark, boolean income) {
        AutoBillParser.Result result = AutoBillParser.parse(text);
        assertEquals(text, cents, result.cents);
        assertEquals(text, remark, result.remark);
        assertEquals(text, income, result.income);
    }
}
