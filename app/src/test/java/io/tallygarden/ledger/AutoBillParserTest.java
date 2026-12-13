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

    @Test public void taobaoFlashOrderUsesSummaryAndShopHeader() {
        String text = "订单已送达\n申请售后 再买一单 评价 联系商家 联系骑士 更多\n评价得120淘金币\n"
                + "多单挑战 剩4天21时54分\n已下满90元可抽奖2次\n实付满15即可计入任务进度\n101.2/105元 去抽奖\n"
                + "闪购 茉莉奶白(南城春风广场店) › 闪购准时达\n"
                + "针王葡萄(首创)-大杯 | 纸杯出品 实付 ¥11.84\n大杯 | 纸杯出品/少冰/五分糖 ¥23\n× 1\n"
                + "香芋咸酪乳 实付 ¥12.36\n正常冰 | 推荐/七分糖/无需加料 ¥24\n× 1\n"
                + "打包费 ¥2\n配送费 实付 ¥0\n¥2.9\n价格明细 ∧ 总优惠 ¥25.7 实付 ¥26.2\n"
                + "总价 ¥51.9\n配送费优惠 -¥2.9\n红包/抵用券 -¥22.8\n收货信息\n备注 依据餐量提供餐具";
        AutoBillParser.Result result = AutoBillParser.parse(text);
        assertEquals(2620, result.cents);
        assertEquals(false, result.income);
        assertEquals("茉莉奶白(南城春风广场店)", result.merchant);
        assertEquals(result.merchant, result.remark);
        AutoBillParser.Result spaced = AutoBillParser.parse("闪 购 茉 莉 奶 白 （ 南 城 春 风 广 场 店 ）   闪 购 准 时 达\n"
                + "实 付 ¥ 11 · 84\n实 付 ¥ 12 · 36\n配 送 费 实 付 ¥ 0\n"
                + "价 格 明 细    总 优 惠 ¥ 257 实 付 ¥ 26 · 2\n总 价 ¥ 51 · 9");
        assertEquals(2620, spaced.cents);
        assertEquals(result.merchant, spaced.merchant);
    }

    @Test public void splitSummaryAndShopStayDistinctFromProducts() {
        String items = "淘宝闪购\n茶 语（北 门 店） >\n闪购准时达\n实付￥11.84\n实付￥12.36\n配送费 实付￥0\n";
        for (String summary : new String[] {
                "价格 明细\n总 优惠 ￥25.7 实 付\n￥ 26.20",
                "价格明细 总优惠 实付\n￥25.7 ￥26.2",
                "总优惠 实付 ￥25.7 ￥26.2",
                "价格明细\n总优惠\n￥\n25.7\n实付\n￥\n２６．２",
                "总优惠 ￥25.7 实付Y26.2",
                "总优惠 -￥25.7 实付 ¥26\n.2",
                "价格明细\n实付 26。2",
                "订单实付：￥26.2",
                "实付款 26.20元"
        }) {
            AutoBillParser.Result result = AutoBillParser.parse(items + summary);
            assertEquals(summary, 2620, result.cents);
            assertEquals(summary, "茶语(北门店)", result.merchant);
        }
        assertEquals(0, AutoBillParser.parse(items).cents);
        assertEquals(0, AutoBillParser.parse(items + "总优惠¥2 实付¥0\n原价¥42").cents);
        assertEquals(0, AutoBillParser.parse(items + "总优惠¥2 实付¥18\n总优惠¥2 实付¥12").cents);
        assertEquals(0, AutoBillParser.parse(items + "实付款￥18\n实付款￥12").cents);
        assertEquals(0, AutoBillParser.parse("价格明细 总优惠 实付\n￥25.7").cents);
        assertEquals(2620, AutoBillParser.parse("实付款￥11.84\n实付款￥12.36\n价格明细 实付￥26.20").cents);
        assertEquals(0, AutoBillParser.parse("打包费 ¥2\n配送费 实付 ¥1.5\n已下满90元\n实付满15元即可计入任务进度").cents);
    }

    @Test public void meituanDealUsesPaidPriceAndStoreCard() {
        String text = "已使用\n单人·老北京涮肉自助 > ¥88\n周一至周日 · 到店吃 x1\n"
                + "随时退 · 过期自动退 · 免预约 实付 ¥83 〉\n已使用 (1) 查看详情 >\n"
                + "黄金会员\n本单成长值 +83\n当前成长值1926，保级截止时间：2026年12月31日\n"
                + "评价有礼 写评价赢红包或抵现积分\n评分\n很糟 较差 一般 还行 很棒\n"
                + "春熹·老北京鲜切涮肉自助（南城东...\n营业中 11:00-16:00，17:00-22:00\n"
                + "距你 8.8km 导航 联系商家\n3 家适用门店 >\n安心吃保障 美团·保险 抢50元券\n团购详情";
        AutoBillParser.Result result = AutoBillParser.parse(text);
        assertEquals(8300, result.cents);
        assertEquals(false, result.income);
        assertEquals("春熹·老北京鲜切涮肉自助(南城东…)", result.merchant);
        assertEquals(result.merchant, result.remark);

        AutoBillParser.Result changed = AutoBillParser.parse(text.replace("¥83", "\n￥82.50")
                .replace("+83", "+910").replace("南城东...", "北门店）"));
        assertEquals(8250, changed.cents);
        assertEquals(false, changed.income);
        assertEquals("春熹·老北京鲜切涮肉自助(北门店)", changed.merchant);
        AutoBillParser.Result missing = AutoBillParser.parse(text.replace("实付 ¥83 〉", ""));
        assertEquals(0, missing.cents);
        assertEquals(false, missing.income);
        assertEquals(result.merchant, missing.merchant);
        assertEquals("", AutoBillParser.parse(text.replace("春熹·老北京鲜切涮肉自助（南城东...", "")).merchant);
    }

    @Test public void meituanSpacedAndSplitCardLabels() {
        String deal = "团 购 详 情\n实 付 ￥ 83\n本 单 成 长 值 + 180\n";
        String hours = "\nO 营 业 中 11 ： 00 一 16 ： 00\n距 你 8.8 km 导 航 联 系 商 家\n3 家 适 用 门 店 >";
        expect(deal + "春 熹 老 北 京 鲜 切 涮 肉 自 助 （ 南 城 东 一" + hours,
                8300, "春熹老北京鲜切涮肉自助(南城东…)", false);
        assertEquals("春熹·涮肉自助(南门店)", AutoBillParser.parse(deal + "春 熹 · 涮 肉 自 助\n（南门店）" + hours).merchant);
        assertEquals("竹林火锅", AutoBillParser.parse(deal + "竹林火锅 营业中 09:00-22:00\n导航 联系商家").merchant);
        assertEquals("小蓝餐厅", AutoBillParser.parse(deal + "小蓝餐厅\n距你 800 米 导航 联系商家").merchant);
        assertEquals("", AutoBillParser.parse(deal + "3家适用门店 >\n联系商家").merchant);
        expect("美团券\n¥88\n本单成长值 +83\n抢50元券", 0, "", false);
        expect("美团券\n实付 ¥88\n实付 ¥76\n当前成长值 1926", 0, "", false);
    }

    @Test public void merchantIsIndependentOfRemarksAndProducts() {
        AutoBillParser.Result bill = AutoBillParser.parse("支付成功 ¥15\n备注：同事聚餐\n商户名称\n小区餐厅\n商品名称：冰咖啡");
        assertEquals("小区餐厅", bill.merchant);
        assertEquals("同事聚餐", bill.remark);
        assertEquals("Coffee Republic", AutoBillParser.parse("实付 ¥25\n商 户 名 称 Coffee Republic").merchant);
        assertEquals("橙子旗舰店", AutoBillParser.parse("淘宝订单详情\n橙子旗舰店 >\n实付款 ¥113").merchant);
        for (String header : new String[]{"闪购 茉莉奶白 〉 闪购准时达", "茉莉奶白 > 闪购准时达",
                "闪购\n茉莉奶白\n闪购准时达", "闪购 茉莉奶白 》"}) {
            assertEquals(header, "茉莉奶白", AutoBillParser.parse(header + "\n拿铁咖啡\n实付¥15\n美式咖啡\n实付¥10\n订单实付¥25").merchant);
        }
        assertEquals("", AutoBillParser.parse("实付 ¥25\n备注\n小区超市\n商品名称\n拿铁咖啡").merchant);
        assertEquals("", AutoBillParser.parse("付款成功 ¥25\n联系商家\n店铺\n进店\n申请售后\n收货信息 小区超市").merchant);
        assertEquals("", AutoBillParser.parse("甲旗舰店 >\n乙旗舰店 >\n合计实付 ¥25").merchant);
    }

    @Test public void paymentDetailsPreferDisplayNameAndDeliveryStore() {
        AutoBillParser.Result toll = AutoBillParser.parse("全部账单\n东城高速\n−3.80\n当前状态 支付成功\n"
                + "支付时间 2026年01月01日 12:00:00\n商品 ETC通行费代扣\n商户全称 东城高速信联支付有限公司电子收费中\n"
                + "心\n收单机构 财付通支付科技有限公司\n支付方式 零钱");
        assertEquals(380, toll.cents);
        assertEquals(false, toll.income);
        assertEquals("东城高速", toll.merchant);
        assertEquals("ETC通行费代扣", toll.remark);

        AutoBillParser.Result meal = AutoBillParser.parse("账单详情 全部账单\n淘宝闪购\n-18.78\n交易成功\n"
                + "付款方式 储蓄卡(0000)\n商品说明 南城烧鹅(春风路店)外卖订单\n支付奖励 立即领取2积分\n备注 添加");
        assertEquals(1878, meal.cents);
        assertEquals(false, meal.income);
        assertEquals("南城烧鹅(春风路店)", meal.merchant);
        assertEquals("南城烧鹅(春风路店)外卖订单", meal.remark);
    }

    @Test public void orderDetailsIgnoreContactInfoAndBadges() {
        AutoBillParser.Result pickup = AutoBillParser.parse("订单详情\n已完成\n取单码\n1234\n汉堡王（晴川广场店） >\n"
                + "联系 地址\n商品明细\n【双人餐】随心搭7件 ¥96.5 ¥49.9\n实付 ¥49.9\n订单信息\n付款方式 微信支付\n手机号 138****0000");
        assertEquals(4990, pickup.cents);
        assertEquals("汉堡王(晴川广场店)", pickup.merchant);

        for (String header : new String[] {"闪购 南城烧鹅(春风路店) > |闪购专送", "闪购\n南城烧鹅(春风路店)\n闪购专送"}) {
            AutoBillParser.Result flash = AutoBillParser.parse("商家正在备餐\n送至 春风路便利店\n联系商家 取消订单\n" + header
                    + "\n肉卷 实付￥0.55\n卤肉饭 实付￥16.23\n打包费￥2\n配送费 实付￥0\n价格明细 总优惠￥16.12 实付￥18.78\n"
                    + "总价￥34.9\n红包/抵用券 -￥10.0\n备注 依据餐量提供餐具 修改");
            assertEquals(1878, flash.cents);
            assertEquals("南城烧鹅(春风路店)", flash.merchant);
            assertEquals(flash.merchant, flash.remark);
        }

        AutoBillParser.Result shop = AutoBillParser.parse("待发货\n送至 春风路便利店\n青禾服饰旗舰店 直播中 >\n"
                + "保暖上衣 ¥178\n实付价 ¥137.16 价格明细\n商品总价 ¥178\n店铺优惠 -¥13\n平台优惠 -¥27.84\n"
                + "共减¥40.84 优惠解析 实付款¥137.16\n订单信息");
        assertEquals(13716, shop.cents);
        assertEquals("青禾服饰旗舰店", shop.merchant);
        assertEquals("", AutoBillParser.parse("送至 春风路便利店\n实付款 ¥15\n备注 陈 138****0000").remark);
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
