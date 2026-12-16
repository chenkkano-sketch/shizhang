package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class ReceiptDecimalTest {
    private static final int W = 142, H = 60;
    private static final String ROW = "价格明细 总优惠¥24 实付款¥174";

    @Test public void onlyInspectUnpunctuatedPaidTotalsAtTheEndOfTheRow() {
        assertEquals("174", ReceiptDecimal.digits("", ROW));
        assertEquals("174", ReceiptDecimal.digits("实付款", "¥ 17 4"));
        assertEquals("3597", ReceiptDecimal.digits("", "实付款 共减¥11.83 合计¥3597"));
        assertEquals("3597", ReceiptDecimal.digits("合 计", "￥ 35 97"));
        String jd = "实付款 共减¥11.83 合计¥3597 〉";
        assertEquals("3597", ReceiptDecimal.digits("", jd));
        assertEquals("实付款 共减¥11.83 合计¥35.97 〉", ReceiptDecimal.insert(jd, "3597", 2));
        assertEquals("１７４", ReceiptDecimal.digits("", "实 付 款 ￥ １７４"));
        assertEquals("实付款￥１７.４", ReceiptDecimal.insert("实付款￥ １７４", "１７４", 1));
        assertEquals("¥17.4", ReceiptDecimal.insert("¥ 17 4", "174", 1));
        for (String row : new String[]{"优惠¥174", "支付时间 10:15:34", "实付满174", "商品 ¥174", "订单号 174",
                "实付款¥17.4", "实付 ¥17·4", "实付¥1,740", "实付¥174 共3件", "实付¥174元 优惠¥10"}) {
            assertEquals(row, "", ReceiptDecimal.digits("", row));
        }
    }

    private static void box(int[] pixels, int x, int y, int width, int height) {
        for (int i = y; i < y + height; i++) {
            Arrays.fill(pixels, i * W + x, i * W + x + width, 0xff151829);
        }
    }

    // The small mark underneath the horizontal overhang of the 7 does not have
    // a clear column to its left. This fixture contains no customer/order data.
    private static int[] integer() {
        int[] p = new int[W * H];
        Arrays.fill(p, 0xffffffff);
        box(p, 3, 20, 18, 30);
        box(p, 41, 10, 7, 40);
        box(p, 70, 10, 32, 6);
        box(p, 78, 15, 6, 35);
        box(p, 125, 10, 6, 40);
        box(p, 113, 10, 6, 24);
        box(p, 113, 33, 24, 6);
        return p;
    }

    private static int check(int[] p) { return ReceiptDecimal.places(p, W, H, 3); }

    @Test public void onlyOneBaselineMarkBetweenTheRecognizedDigitsCounts() {
        int[] p = integer();
        box(p, 95, 43, 7, 7);
        int places = check(p);
        assertEquals(1, places);
        String paid = ReceiptDecimal.insert(ROW, ReceiptDecimal.digits("", ROW), places);
        assertEquals("价格明细 总优惠¥24 实付款¥17.4", paid);
        assertEquals(1740, AutoBillParser.parse(paid).cents);
        p = integer();
        box(p, 55, 43, 7, 7);
        assertEquals(2, check(p));
    }

    @Test public void retainIntegerForNoiseForeignMarksAndAmbiguousInk() {
        assertEquals(0, check(integer()));
        assertEquals(17400, AutoBillParser.parse(ReceiptDecimal.insert(ROW, "174", 0)).cents);
        for (int[] mark : new int[][]{{95, 44, 1, 1}, {95, 26, 7, 7}, {89, 46, 18, 3},
                {95, 46, 6, 11}, {25, 43, 7, 7}}) {
            int[] p = integer();
            box(p, mark[0], mark[1], mark[2], mark[3]);
            assertEquals(0, check(p));
        }
        int[] p = integer();
        box(p, 55, 43, 7, 7);
        box(p, 95, 43, 7, 7);
        assertEquals(0, check(p));
    }
}
