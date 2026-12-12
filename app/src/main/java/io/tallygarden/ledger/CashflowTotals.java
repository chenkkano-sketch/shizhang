package io.tallygarden.ledger;

import java.math.BigDecimal;

/** Accumulates amounts in CNY cents, retaining fractional cents until display. */
final class CashflowTotals {
    private final ExchangeRates rates;
    BigDecimal expense = BigDecimal.ZERO;
    BigDecimal income = BigDecimal.ZERO;
    int expenses;
    int count;

    CashflowTotals(ExchangeRates rates) {
        this.rates = rates;
    }

    CashflowTotals(ExchangeRates rates, Iterable<Ledger.Entry> entries) {
        this(rates);
        for (Ledger.Entry entry : entries) accept(entry);
    }

    void accept(Ledger.Entry entry) {
        if (entry.transfer != 0) return;
        count++;
        BigDecimal amount = rates.exactCny(entry.nativeCents, entry.currency, entry.cents);
        if (amount.signum() < 0) {
            expenses++;
            expense = expense.subtract(amount);
        } else {
            income = income.add(amount);
        }
    }

    static BigDecimal scheduledExpense(ExchangeRates rates, Iterable<Ledger.Occurrence> upcoming) {
        BigDecimal total = BigDecimal.ZERO;
        for (Ledger.Occurrence occurrence : upcoming) {
            Ledger.Rule rule = occurrence.rule;
            if (rule.nativeCents < 0) {
                total = total.subtract(rates.exactCny(rule.nativeCents, rule.currency, rule.cents));
            }
        }
        return total;
    }
}
