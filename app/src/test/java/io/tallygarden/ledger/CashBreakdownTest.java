package io.tallygarden.ledger;

import org.junit.Test;

import java.math.BigInteger;

import static org.junit.Assert.*;

public class CashBreakdownTest {
    @Test public void groupsTheReferenceAmountAndAddsChange() {
        CashBreakdown cash = CashBreakdown.of("CNY", 1_286_068);
        assertEquals(8, cash.pieces.size());
        piece(cash, 0, "100元", 128, false);
        piece(cash, 1, "50元", 1, false);
        piece(cash, 2, "10元", 1, false);
        piece(cash, 3, "5角", 1, true);
        piece(cash, 4, "1角", 1, true);
        piece(cash, 5, "5分", 1, true);
        piece(cash, 6, "2分", 1, true);
        piece(cash, 7, "1分", 1, true);
        assertEquals(0, cash.remainderCents);
    }

    @Test public void smallNegativeAmountsCanUseCoinsAlone() {
        CashBreakdown cash = CashBreakdown.of("CNY", -324);
        assertEquals(3, cash.pieces.size());
        piece(cash, 0, "1元", 3, true);
        piece(cash, 1, "1角", 2, true);
        piece(cash, 2, "2分", 2, true);
        piece(CashBreakdown.of("CNY", -1), 0, "1分", 1, true);
    }

    @Test public void localFaceValuesAndLabels() {
        CashBreakdown dollars = CashBreakdown.of("USD", 1025);
        piece(dollars, 0, "$10", 1, false);
        piece(dollars, 1, "25¢", 1, true);
        piece(CashBreakdown.of("EUR", 400), 0, "€2", 2, true);
        piece(CashBreakdown.of("GBP", 40), 0, "20p", 2, true);
        piece(CashBreakdown.of("HKD", 1000), 0, "HK$10", 1, false);
        piece(CashBreakdown.of("TWD", 5000), 0, "NT$50", 1, true);
        piece(CashBreakdown.of("JPY", 50_000), 0, "JP¥500", 1, true);
        piece(CashBreakdown.of("KRW", 5_000_000), 0, "₩50000", 1, false);
        piece(CashBreakdown.of("CAD", 200), 0, "CA$2", 1, true);
        piece(CashBreakdown.of("TRY", 75), 1, "25kr", 1, true);
    }

    @Test public void preservesSubCoinRemaindersWithoutRounding() {
        for (String code : new String[]{"JPY", "TWD", "KRW"}) {
            CashBreakdown cash = CashBreakdown.of(code, -99);
            assertTrue(cash.pieces.isEmpty());
            assertEquals(99, cash.remainderCents);
        }
        assertEquals(9, CashBreakdown.of("HKD", 109).remainderCents);
        assertEquals(4, CashBreakdown.of("CAD", -109).remainderCents);
    }

    @Test public void allFiatAmountsStayExactAndBoundedByNumberOfFaces() {
        for (String currency : ExchangeRates.FIAT) {
            assertTrue(currency, CashBreakdown.supports(currency));
            for (long amount : new long[]{Long.MIN_VALUE, -99_999_999_999L, -100, -1, 0, 1, 99, 100,
                    12345, 9876543210L, Long.MAX_VALUE}) {
                CashBreakdown cash = CashBreakdown.of(currency, amount);
                assertTrue(cash.remainderCents >= 0 && cash.remainderCents < 100);
                assertTrue(cash.pieces.size() <= 14);
                BigInteger sum = BigInteger.valueOf(cash.remainderCents);
                int previous = Integer.MAX_VALUE;
                for (CashBreakdown.Piece p : cash.pieces) {
                    assertTrue(p.count > 0 && p.cents > 0 && p.cents < previous);
                    previous = p.cents;
                    sum = sum.add(BigInteger.valueOf(p.cents).multiply(BigInteger.valueOf(p.count)));
                }
                assertEquals(currency, BigInteger.valueOf(amount).abs(), sum);
            }
        }
    }

    @Test public void avoidsFakeCashForZeroAssetsAndUnknownCurrencies() {
        assertTrue(CashBreakdown.of("CNY", 0).pieces.isEmpty());
        for (String code : ExchangeRates.ASSETS) {
            assertFalse(CashBreakdown.supports(code));
            assertTrue(CashBreakdown.of(code, 123).pieces.isEmpty());
        }
        assertFalse(CashBreakdown.supports(null));
        assertTrue(CashBreakdown.of("UNKNOWN", 200).pieces.isEmpty());
    }

    private static void piece(CashBreakdown cash, int index, String label, long count, boolean coin) {
        CashBreakdown.Piece p = cash.pieces.get(index);
        assertEquals(label, p.label);
        assertEquals(count, p.count);
        assertEquals(coin, p.coin);
    }
}
