package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CashDeckTest {
    @Test public void expandedLabelsStayTappableThroughoutTheDrag() {
        assertEquals(1f, CashDeck.labelScale(0), 0f);
        assertEquals(.82f, CashDeck.labelScale(1), .001f);
        for (float reveal : new float[]{0f, .25f, .5f, 1f}) {
            for (float y : new float[]{452, 475, 505, 633, 698}) {
                float displayed = 698 + (y - 698) * CashDeck.labelScale(reveal);
                assertEquals(y, CashDeck.labelY(displayed, reveal), .001f);
            }
        }
    }

    @Test public void nineHundredsAndTwentyHundredsAreDrawnInFull() {
        for (int count = 1; count <= 20; count++) {
            check("CNY", count * 10_000L, count);
            check("CNY", -count * 10_000L, count);
        }
    }

    @Test public void mixedYuanIncludesEverySmallerNoteAndCoin() {
        check("CNY", 24_120, 2, 2, 1, 2);
        check("CNY", 94_524, 9, 2, 1, 2, 2);
        check("CNY", 199_999, 19, 1, 2, 1, 4, 1, 4, 1, 2);
        check("CNY", 499, 4, 1, 4, 1, 2);
        check("CNY", 0);
    }

    @Test public void theLimitOnlyAffectsThePileAndKeepsTheExactTotals() {
        check("CNY", 200_001, 20, 1);
        check("CNY", 210_000, 20);
        check("CNY", 1_000_000, 20);
        check("CNY", 1_286_068, 20, 1, 1, 1, 1, 1, 1, 1);
        for (long cents : new long[]{210_000, 1_000_000, Long.MAX_VALUE, Long.MIN_VALUE}) {
            CashBreakdown.Piece hundreds = CashBreakdown.of("CNY", cents).pieces.get(0);
            assertEquals(20, CashDeck.visibleCopies("CNY", hundreds, 0));
            assertEquals(Math.abs(cents / 10_000), hundreds.count);
        }
    }

    @Test public void otherCurrenciesKeepTheirPreviousLimits() {
        check("USD", 90_000, 4);
        check("USD", 49, 1, 2, 3);
        check("JPY", 900_000, 1, 2);
    }

    private static void check(String currency, long cents, int... expected) {
        CashBreakdown cash = CashBreakdown.of(currency, cents);
        assertEquals(expected.length, cash.pieces.size());
        for (int i = 0; i < expected.length; i++) {
            CashBreakdown.Piece piece = cash.pieces.get(i);
            assertEquals(piece.label, expected[i], CashDeck.visibleCopies(currency, piece, i));
        }
    }
}
