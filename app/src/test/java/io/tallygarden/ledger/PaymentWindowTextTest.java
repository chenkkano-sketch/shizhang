package io.tallygarden.ledger;

import org.junit.Test;

import static io.tallygarden.ledger.PaymentPage.*;
import static org.junit.Assert.*;

public final class PaymentWindowTextTest {
    private static final String TOLL = "全部账单\n东城高速\n− ３ ． ８ ０\n当 前 状 态 支 付 成 功\n"
            + "支付时间 2025年1月1日 08:00:00\n商品 ETC通行费代扣\n商户全称 东城高速收费中心\n支付方式 零钱";
    private static final String ALI = "账 单 详 情 全部账单\n淘宝闪购\n- 18 . 78\n交 易 成 功\n支付时间 2025-01-01 12:00:00\n"
            + "付款方式 储蓄卡\n商品说明 南城烧鹅(春风路店)外卖订单\n支付奖励 立即领取2积分\nAA收款";
    private static final String MEAL = "订单详情\n已完成\n取单码\n1234\n汉堡王（晴川广场店） >\n联系 地址\n"
            + "商品明细\n双人餐 ¥96.5 ¥49.9\n实 付 ￥４ ９ · ９\n订单信息\n付款方式 微信支付\n再来一单";
    private static final String ITEMS = "商家正在备餐\n改订单信息 联系商家 催一下 取消订单 开发票\n闪购 南城烧鹅(春风路店) > 闪购专送\n"
            + "肉卷 实付 ¥0.55\n卤肉饭 实付 ¥16.23\n打包费 ¥2\n配送费 实付 ¥0\n";
    private static final String FLASH = ITEMS + "价 格 明 细 ∧ 总 优 惠 ￥16.12 实 付 ￥ １ ８ ．７ ８\n总价 ￥34.9\n订单信息";
    private static final String SHOP = "待发货\n青禾服饰旗舰店 直播中 >\n商品总价 ￥178\n实付价 ¥137.16\n退款\n"
            + "店铺优惠 -¥13\n平台优惠 -¥27.84\n共减¥40.84 优惠解析 实 付 款 ￥137.16\n订单信息";

    @Test public void deliveredFlashOrderUsesSummaryEvenIfTheLogoIsNotText() {
        String delivered = "订单已送到指定位置\n肉卷 实付 ¥0.55\n卤肉饭 实付 ¥16.23\n配送费 实付¥0\n"
                + "价格明细 ∧ 总优惠￥16.12 实付￥18.78\n总价 ￥34.9\n商品优惠 -￥2.12\n订单信息";
        PaymentPage actual = check(TAOBAO, delivered, 1878, "");
        assertEquals("淘宝闪购", actual.source);
        assertNull(PaymentWindowText.parse(TAOBAO, delivered.replace("实付￥18.78", "")));
        assertNull(PaymentWindowText.parse(TAOBAO, delivered + "\n退款成功"));
        assertNull(PaymentWindowText.parse(TAOBAO, delivered.replace("已送到指定位置", "预计送到指定位置")));
    }

    @Test public void titleCanRequestAPictureButCannotCreateADraft() {
        for (String pkg : new String[] {WECHAT, ALIPAY}) {
            assertTrue(PaymentWindowText.candidate(pkg, "账单详情"));
            assertTrue(PaymentWindowText.candidate(pkg, "当前状态\n支付成功"));
            assertNull(PaymentWindowText.parse(pkg, "账单详情\n¥20"));
        }
        for (String pkg : new String[] {MEITUAN, WAIMAI, ELEME, TAOBAO}) {
            assertTrue(PaymentWindowText.candidate(pkg, "订单详情"));
            assertNull(PaymentWindowText.parse(pkg, "订单详情\n已完成\n¥49.9"));
        }
    }

    @Test public void checksEachPlatformWithOcrSpacingAndRealTotals() {
        PaymentPage toll = check(WECHAT, TOLL, 380, "东城高速");
        assertEquals("ETC通行费代扣", toll.bill.remark);
        assertEquals("淘宝闪购", check(ALIPAY, ALI, 1878, "南城烧鹅(春风路店)").platform);
        check(ALIPAY, ALI.replace("- 18 . 78", "支出１８.７８元").replace("交 易 成 功", "支付成功"), 1878, "南城烧鹅(春风路店)");
        for (String pkg : new String[] {MEITUAN, WAIMAI}) check(pkg, MEAL, 4990, "汉堡王(晴川广场店)");
        for (String pkg : new String[] {TAOBAO, ELEME}) {
            check(pkg, FLASH, 1878, "南城烧鹅(春风路店)");
            check(pkg, ITEMS + "总优惠 实付\n￥16.12 ￥18.78", 1878, "南城烧鹅(春风路店)");
        }
        check(TAOBAO, SHOP, 13716, "青禾服饰旗舰店");
    }

    @Test public void neverReadOrdinaryOrSensitivePages() {
        assertFalse(PaymentWindowText.candidate("other.package", TOLL));
        for (String pkg : PACKAGES) {
            for (String plain : new String[] {null, "", " \n", "首页\n微信支付\n全部账单\n支付管理",
                    "支付宝\n账单\n扫一扫\n收付款", "订单\n待发货\n待收货", "商家\n¥19.9\n去下单",
                    "我的订单\n等待评价\n全部订单", "支付成功了吗？\n完成", "支付成功了吗？\n付款方式是什么"}) {
                assertFalse(plain, PaymentWindowText.candidate(pkg, plain));
            }
            for (String risk : new String[] {"密码", "验 证 码", "登录", "聊天记录", "发送消息", "按住说话",
                    "提交订单", "确认付款", "去结算", "待支付", "已取消", "退款中", "已申请退款", "收款成功"}) {
                String text = risk + "\n" + (pkg.equals(WECHAT) || pkg.equals(ALIPAY) ? ALI : MEAL);
                assertFalse(risk, PaymentWindowText.candidate(pkg, text));
                assertNull(risk, PaymentWindowText.parse(pkg, text));
            }
        }
    }

    @Test public void listsAndItemPricesAreNotSinglePaidOrders() {
        String list = "全部订单\n待付款\n待发货\n待收货\n实付款 ¥19\n实付款 ¥25";
        assertTrue(PaymentWindowText.candidate(TAOBAO, list));
        assertNull(PaymentWindowText.parse(TAOBAO, list + "\n" + SHOP));
        assertNull(PaymentWindowText.parse(WECHAT, TOLL + "\n" + TOLL));
        assertNull(PaymentWindowText.parse(ALIPAY, ALI + "\n+18.78"));
        assertNull(PaymentWindowText.parse(MEITUAN, MEAL + "\n" + MEAL));
        assertNull(PaymentWindowText.parse(MEITUAN, MEAL.replace("实 付", "原价")));
        assertNull(PaymentWindowText.parse(MEITUAN, MEAL.replace("４ ９ · ９", "49 90")));
        assertNull(PaymentWindowText.parse(TAOBAO, SHOP.replace("实 付 款", "合计")));
        for (String pkg : new String[] {TAOBAO, ELEME}) {
            assertNull(PaymentWindowText.parse(pkg, ITEMS));
            assertNull(PaymentWindowText.parse(pkg, ITEMS + "总优惠 实付\n¥16.12"));
            assertNull(PaymentWindowText.parse(pkg, FLASH + "\n" + FLASH));
        }
    }

    private static PaymentPage check(String pkg, String text, long cents, String merchant) {
        assertTrue(pkg, PaymentWindowText.candidate(pkg, text));
        PaymentPage page = PaymentWindowText.parse(pkg, text);
        assertNotNull(pkg, page);
        assertEquals(cents, page.bill.cents);
        assertEquals(merchant, page.bill.merchant);
        return page;
    }
}
