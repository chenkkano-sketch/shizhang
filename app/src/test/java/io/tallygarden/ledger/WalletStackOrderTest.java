package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class WalletStackOrderTest {
    @Test public void frontTapCyclesEveryAccountBeforeReturningToTheFirst() {
        LedgerPages.WalletStackOrder stack = new LedgerPages.WalletStackOrder(7);
        stack.toggle(5);
        for (int expected : new int[]{6, 4, 3, 2, 1, 0, 5, 6}) {
            int outgoing = stack.selected();
            assertEquals(5, stack.rank(expected));
            stack.toggle(expected);
            assertEquals(expected, stack.selected());
            assertEquals(0, stack.rank(outgoing));
        }
    }

    @Test public void selectingAnExposedEdgeKeepsOtherCardsInOrderAndClosingResetsThePile() {
        LedgerPages.WalletStackOrder stack = new LedgerPages.WalletStackOrder(5);
        stack.toggle(3);
        stack.toggle(1);
        checkOrder(stack, 3, 0, 2, 4, 1);
        stack.toggle(1);
        assertEquals(-1, stack.selected());
        stack.toggle(1);
        checkOrder(stack, 0, 2, 3, 4, 1);
    }

    @Test public void singleCardCanCloseAndTwoCardsCanAlternate() {
        LedgerPages.WalletStackOrder one = new LedgerPages.WalletStackOrder(1);
        one.toggle(0);
        assertEquals(0, one.selected());
        one.toggle(0);
        assertEquals(-1, one.selected());
        LedgerPages.WalletStackOrder two = new LedgerPages.WalletStackOrder(2);
        two.toggle(0);
        two.toggle(1);
        checkOrder(two, 0, 1);
        two.toggle(0);
        checkOrder(two, 1, 0);
    }

    private static void checkOrder(LedgerPages.WalletStackOrder stack, int... expected) {
        for (int i = 0; i < expected.length; i++) assertEquals(i, stack.rank(expected[i]));
        assertEquals(expected[expected.length - 1], stack.selected());
    }
}
