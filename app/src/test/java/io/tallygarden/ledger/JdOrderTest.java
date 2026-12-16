package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class JdOrderTest {
    private static final String ITEMS = "已准时送达\n自营 京东\n到手¥7.9\n数量 ×1 ¥11.9\n2元券\n"
            + "到手¥28.11\n数量 ×1 ¥35.9\n2元券\n";
    private static final String CLIPPED = "实付款 共减¥11.83 合计¥5.97 >";
    private static final String COMPLETE = "实付款 共减¥11.83 合计¥35.97 >";

    @Test public void croppedReadingOrIndependentBreakdownMustAgreeWithVisibleTailAndInk() {
        assertEquals(COMPLETE, JdOrder.verify("", CLIPPED, 2, "35.97"));
        assertEquals(COMPLETE, JdOrder.verify(ITEMS, CLIPPED, 2, ""));
        assertEquals(COMPLETE, JdOrder.verify(ITEMS, CLIPPED, 2, "３５ · ９７"));
        assertEquals("", JdOrder.verify(ITEMS, CLIPPED, 2, "55.97"));
        assertEquals("", JdOrder.verify(ITEMS, CLIPPED, 2, "35.98"));
        assertEquals("", JdOrder.verify("", CLIPPED, 2, "35.98"));
        assertEquals("", JdOrder.verify("运费 ¥3\n" + ITEMS, CLIPPED, 2, ""));
        assertEquals("", JdOrder.verify(ITEMS.replace("×1", "×2"), CLIPPED, 2, ""));
        assertEquals("合计¥128.50", JdOrder.verify("", "合计¥28.50", 3, "128.50"));
        assertEquals(CLIPPED, JdOrder.verify("", CLIPPED, 1, "35.97"));
        assertEquals(COMPLETE, JdOrder.verify("", COMPLETE, 2, "5.97"));
    }

    @Test public void contradictoryTextAloneCannotAuthorizeAPrice() {
        assertNull(ScreenshotBill.parse(ITEMS + CLIPPED, true));
        assertNull(FloatingBill.parse(FloatingBill.JD, ITEMS + CLIPPED));
        assertEquals(597, ScreenshotBill.parse(CLIPPED, true).draft.cents);
        assertEquals(3597, ScreenshotBill.parse(ITEMS + COMPLETE, true).draft.cents);
        assertEquals(3597, ScreenshotBill.parse(COMPLETE.replace("35.97", "3\n5.97"), true).draft.cents);
    }

    @Test public void locateMixedSizeDigitsWithoutCurrencyOrArrow() {
        int w = 172, h = 72;
        int[] ink = new int[w * h];
        Arrays.fill(ink, 0xffffffff);
        // Synthetic components with a shared baseline, never a stored receipt.
        for (int[] block : new int[][]{{3, 24, 20}, {32, 32, 19}, {58, 32, 19},
                {81, 5, 5}, {90, 24, 15}, {110, 24, 15}, {143, 18, 11}}) {
            for (int y = 56 - block[1]; y < 56; y++)
                Arrays.fill(ink, w * y + block[0], w * y + block[0] + block[2], 0xff161616);
        }
        ReceiptDecimal.Ink box = ReceiptDecimal.totalBox(ink, w, h);
        assertNotNull(box);
        assertEquals(2, box.wholeDigits);
        assertEquals(32, box.left);
        assertEquals(124, box.right);
        assertNull(ReceiptDecimal.totalBox(new int[w * h], w, h));
    }
}
