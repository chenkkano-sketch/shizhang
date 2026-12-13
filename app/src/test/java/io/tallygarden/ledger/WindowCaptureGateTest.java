package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;

import static io.tallygarden.ledger.PaymentPage.*;
import static org.junit.Assert.*;

public final class WindowCaptureGateTest {
    @Test public void flashOrderSignalIsBoundToTheNextTaobaoWindow() {
        WindowCaptureGate gate = new WindowCaptureGate();
        assertFalse(WindowCaptureGate.flashList("淘宝闪购\n首页\n配送费"));
        assertFalse(WindowCaptureGate.flashList("全部订单\n待付款\n待收货\n实付款"));
        assertTrue(WindowCaptureGate.flashList("全部订单\n闪购\n已完成\n含配送费\n实付款"));
        gate.event(TAOBAO, 7, false, true, 1000);
        assertFalse(gate.fromFlashList(8, 1050));
        gate.sawFlashList(7, 1500);
        assertFalse(gate.fromFlashList(7, 2000));
        assertTrue(gate.fromFlashList(8, 2000));
        assertFalse(gate.fromFlashList(8, 17000));
        gate.sawFlashList(7, 19000);
        gate.event(WECHAT, 8, false, true, 19100);
        assertFalse(gate.fromFlashList(8, 19200));
        gate.sawFlashList(7, 20000);
        gate.cancel();
        assertFalse(gate.fromFlashList(8, 20010));
    }

    @Test public void wechatReceiptNeedsBothDetailLinkAndMonetaryFields() {
        assertTrue(WindowCaptureGate.receipt(Arrays.asList("支付凭证", "门店", "￥", "3.80", "账单详情", "服务"), null));
        assertTrue(WindowCaptureGate.receipt(Arrays.asList("门店", "¥ 3.80", "账单详情"), null));
        assertTrue(WindowCaptureGate.receipt(Arrays.asList("支付凭证, 青禾商店, ￥, 3.80, 账单详情, 支付方式"), null));
        assertTrue(WindowCaptureGate.receipt(Arrays.asList(), "支付凭证，￥3.80，账单详情"));
        assertFalse(WindowCaptureGate.receipt(Arrays.asList("朋友", "明天见", "账单详情"), null));
        assertFalse(WindowCaptureGate.receipt(Arrays.asList("朋友", "￥", "8.00", "看看账单详情"), null));
        assertFalse(WindowCaptureGate.receipt(Arrays.asList("门店", "￥", "3.80", "去付款"), null));
        assertFalse(WindowCaptureGate.receipt(Arrays.asList("门店", "3.80", "账单详情"), null));
    }
    @Test public void onlyDetailTitlesWithinTheMatchingAppAreSignals() {
        assertTrue(WindowCaptureGate.title(WECHAT, "账单详情"));
        assertTrue(WindowCaptureGate.title(ALIPAY, "支付宝交易详情"));
        assertTrue(WindowCaptureGate.title(MEITUAN, "订单详情"));
        assertTrue(WindowCaptureGate.title(TAOBAO, "订单详情"));
        assertTrue(WindowCaptureGate.title(ELEME, "外卖订单详情"));
        assertFalse(WindowCaptureGate.title(WECHAT, "全部账单"));
        assertFalse(WindowCaptureGate.title(WECHAT, "请发账单详情给我"));
        assertFalse(WindowCaptureGate.title(WECHAT, "订单详情"));
        assertFalse(WindowCaptureGate.title("example.app", "订单详情"));
        assertFalse(WindowCaptureGate.title(TAOBAO, null));
    }

    @Test public void noTitleCarryoverToAnotherScreenOrAfterTimeout() {
        WindowCaptureGate gate = new WindowCaptureGate();
        gate.event(WECHAT, 5, true, true, 5000);
        gate.event(WECHAT, 5, false, false, 5150);
        assertTrue(gate.hasTitle(5150));
        assertFalse(gate.hasTitle(9000));
        gate.event(WECHAT, 5, true, true, 10000);
        gate.event(WECHAT, 6, false, false, 10100);
        assertFalse(gate.hasTitle(10100));
        gate.event(WECHAT, 6, true, true, 10200);
        gate.event(ALIPAY, 6, false, false, 10300);
        assertFalse(gate.hasTitle(10300));
        gate.event(ALIPAY, 6, true, true, 10350);
        gate.event(ALIPAY, 6, false, true, 10400);
        assertFalse(gate.hasTitle(10400));
        gate.event(ALIPAY, 6, true, true, 10500);
        gate.cancel();
        assertFalse(gate.hasTitle(10600));
        assertEquals(-1, gate.delay(10600));
    }

    @Test public void oneRetryThenQuietDespiteRepeatedContentEvents() {
        WindowCaptureGate gate = new WindowCaptureGate();
        gate.event(TAOBAO, 1, false, false, 100);
        assertEquals(0, gate.delay(500));
        gate.captured(500);
        assertEquals(2000, gate.delay(900));
        gate.event(TAOBAO, 1, false, false, 2000);
        assertEquals(0, gate.delay(2900));
        gate.captured(2900);
        for (long now = 3500; now < 18000; now += 1000) {
            gate.event(TAOBAO, 1, false, false, now);
            assertEquals(-1, gate.delay(now));
        }
        gate.event(TAOBAO, 1, false, true, 18000);
        assertEquals(0, gate.delay(18100));
        gate.captured(18100);
        gate.cancel();
        gate.event(ALIPAY, 2, true, true, 18200);
        assertTrue(gate.delay(18200) > 0);
    }
}
