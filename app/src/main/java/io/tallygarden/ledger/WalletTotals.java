package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Current balances only. Unused credit and future scheduled transactions are not cash. */
final class WalletTotals {
    enum Metric {
        NET("净资产"), ASSETS("总资产"), LIABILITIES("总负债");

        final String label;

        Metric(String label) {
            this.label = label;
        }

        Metric next() {
            return this == NET ? ASSETS : this == ASSETS ? LIABILITIES : NET;
        }

        static Metric restore(String key) {
            for (Metric metric : values()) if (metric.name().equals(key)) return metric;
            return NET;
        }
    }

    private final long assets, liabilities;
    private final int missingAssets, missingLiabilities;

    WalletTotals(List<Ledger.Account> accounts, Map<Long, Long> balances, List<DebtPages.Debt> debts,
                 Function<String, BigDecimal> quote) {
        BigDecimal positive = BigDecimal.ZERO, owing = BigDecimal.ZERO;
        int unknownAssets = 0, unknownDebts = 0;
        for (Ledger.Account account : accounts) {
            if (!account.trackBalance) continue;
            long balance = balances.getOrDefault(account.id, 0L);
            if (balance == 0) continue;
            BigDecimal rate = quote.apply(account.currency);
            if (rate == null) {
                if (balance > 0) unknownAssets++;
                else unknownDebts++;
            } else if (balance > 0) {
                positive = positive.add(rate.multiply(BigDecimal.valueOf(balance)));
            } else {
                owing = owing.subtract(rate.multiply(BigDecimal.valueOf(balance)));
            }
        }
        // Debts here are standalone records. Credit card balances were counted above.
        for (DebtPages.Debt debt : debts) {
            long remaining = debt.remaining();
            if (remaining == 0) continue;
            BigDecimal rate = quote.apply(debt.currency);
            if (rate == null) unknownDebts++;
            else owing = owing.add(rate.multiply(BigDecimal.valueOf(remaining)));
        }
        // Round each side once so all three displayed amounts reconcile to the cent.
        assets = positive.setScale(0, RoundingMode.HALF_EVEN).longValue();
        liabilities = owing.setScale(0, RoundingMode.HALF_EVEN).longValue();
        missingAssets = unknownAssets;
        missingLiabilities = unknownDebts;
    }

    long value(Metric metric) {
        if (metric == Metric.ASSETS) return assets;
        if (metric == Metric.LIABILITIES) return liabilities;
        return assets - liabilities;
    }

    int missing(Metric metric) {
        if (metric == Metric.ASSETS) return missingAssets;
        if (metric == Metric.LIABILITIES) return missingLiabilities;
        return missingAssets + missingLiabilities;
    }
}
