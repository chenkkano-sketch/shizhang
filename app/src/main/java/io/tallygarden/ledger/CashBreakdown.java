package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Cash equivalents of the displayed magnitude. The ledger keeps hundredths even for yen and won. */
final class CashBreakdown {
    static final class Piece {
        final int cents;
        final long count;
        final boolean coin;
        final String label;

        private Piece(int cents, long count, boolean coin, String label) {
            this.cents = cents;
            this.count = count;
            this.coin = coin;
            this.label = label;
        }
    }

    private static final CashBreakdown EMPTY = new CashBreakdown(Collections.emptyList(), 0);
    private static final Map<String, Piece[]> FACES = new HashMap<>();

    static {
        // Notes in whole units, then coins in hundredths, both largest first.
        register("CNY", new int[]{100, 50, 20, 10, 5}, 100, 50, 10, 5, 2, 1);
        register("USD", new int[]{100, 50, 20, 10, 5, 2, 1}, 50, 25, 10, 5, 1);
        register("EUR", new int[]{200, 100, 50, 20, 10, 5}, 200, 100, 50, 20, 10, 5, 2, 1);
        register("GBP", new int[]{50, 20, 10, 5}, 200, 100, 50, 20, 10, 5, 2, 1);
        register("HKD", new int[]{1000, 500, 100, 50, 20, 10}, 500, 200, 100, 50, 20, 10);
        register("TWD", new int[]{2000, 1000, 500, 200, 100}, 5000, 2000, 1000, 500, 100);
        register("JPY", new int[]{10000, 5000, 2000, 1000}, 50000, 10000, 5000, 1000, 500, 100);
        register("KRW", new int[]{50000, 10000, 5000, 1000}, 50000, 10000, 5000, 1000, 500, 100);
        register("CAD", new int[]{100, 50, 20, 10, 5}, 200, 100, 25, 10, 5);
        register("TRY", new int[]{200, 100, 50, 20, 10, 5}, 100, 50, 25, 10, 5, 1);
    }

    private static void register(String currency, int[] notes, int... coins) {
        Piece[] faces = new Piece[notes.length + coins.length];
        for (int i = 0; i < faces.length; i++) {
            boolean coin = i >= notes.length;
            int cents = coin ? coins[i - notes.length] : notes[i] * 100;
            faces[i] = new Piece(cents, 1, coin, label(currency, cents));
        }
        FACES.put(currency, faces);
    }

    private static String label(String currency, int cents) {
        if ("CNY".equals(currency)) {
            if (cents >= 100) return cents / 100 + "元";
            return cents >= 10 ? cents / 10 + "角" : cents + "分";
        }
        if (cents >= 100) return ExchangeRates.symbol(currency) + cents / 100;
        if ("GBP".equals(currency)) return cents + "p";
        if ("TRY".equals(currency)) return cents + "kr";
        return cents + "¢";
    }

    final List<Piece> pieces;
    final long remainderCents;

    private CashBreakdown(List<Piece> pieces, long remainderCents) {
        this.pieces = Collections.unmodifiableList(pieces);
        this.remainderCents = remainderCents;
    }

    static boolean supports(String currency) {
        return FACES.containsKey(currency);
    }

    static CashBreakdown of(String currency, long cents) {
        Piece[] faces = FACES.get(currency);
        if (faces == null || cents == 0) return EMPTY;
        List<Piece> pieces = new ArrayList<>(faces.length);
        for (Piece face : faces) {
            // Divide before taking the magnitude so Long.MIN_VALUE is safe too.
            long count = Math.abs(cents / face.cents);
            if (count == 0) continue;
            pieces.add(count == 1 ? face : new Piece(face.cents, count, face.coin, face.label));
            cents %= face.cents;
            if (cents == 0) break;
        }
        return new CashBreakdown(pieces, Math.abs(cents));
    }
}
