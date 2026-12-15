package io.tallygarden.ledger;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongUnaryOperator;

/** A refund is a new positive posting to the original account, never a change to the charge. */
final class Refunds {
    final Ledger.Entry charge;
    final List<Ledger.Entry> history = new ArrayList<>();
    private long returned, baseReturned, accountReturned;

    static boolean eligible(Ledger.Entry entry) {
        return entry != null && entry.id > 0 && entry.nativeCents < 0 && entry.cents <= 0
                && entry.accountCents <= 0 && entry.transfer == 0 && entry.refundOf == 0;
    }

    Refunds(Ledger.Entry charge, List<Ledger.Entry> entries) {
        this.charge = charge;
        for (Ledger.Entry row : entries) if (row.refundOf == charge.id) add(row);
    }

    private void add(Ledger.Entry row) {
        history.add(row);
        returned += row.nativeCents;
        baseReturned += row.cents;
        accountReturned += row.accountCents;
    }

    long returned() { return returned; }
    long remaining() { return -charge.nativeCents - returned; }

    String status() {
        return returned == 0 ? "未退款" : remaining() == 0 ? "全额退款" : "部分退款";
    }

    static String deletionMessage(Ledger.Entry source, List<Ledger.Entry> entries) {
        int count = 0;
        if (source != null && source.id != 0) {
            for (Ledger.Entry row : entries) if (row.refundOf == source.id) count++;
        }
        if (count == 0) return "删除后账户余额会跟着变回去。";
        return "这笔账单和关联的 " + count + " 笔退款记录会一起删除，账户余额将同步恢复。";
    }

    // Use the booked exchange rates. Allocate the exact remaining cents on the final refund.
    static long share(long value, long amount, long remaining) {
        if (amount == remaining) return value;
        return BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(amount))
                .divide(BigDecimal.valueOf(remaining), 0, RoundingMode.HALF_EVEN).longValueExact();
    }

    // Convert a charge once. Independently rounding each credit can leave a fully refunded account a cent short.
    static Map<Long, Long> revalue(List<Ledger.Entry> entries, long accountId, LongUnaryOperator convert) {
        Map<Long, Long> result = new HashMap<>();
        Map<Long, List<Ledger.Entry>> credits = new HashMap<>();
        for (Ledger.Entry row : entries) {
            if (row.account != accountId) continue;
            if (row.refundOf == 0) result.put(row.id, convert.applyAsLong(row.cents));
            else credits.computeIfAbsent(row.refundOf, ignored -> new ArrayList<>()).add(row);
        }
        if (credits.isEmpty()) return result;
        for (Ledger.Entry source : entries) {
            List<Ledger.Entry> refunds = credits.get(source.id);
            if (refunds == null) continue;
            refunds.sort(java.util.Comparator.comparingLong(entry -> entry.id));
            long outstanding = -source.nativeCents, value = -result.get(source.id);
            for (Ledger.Entry refund : refunds) {
                long part = share(value, refund.nativeCents, outstanding);
                result.put(refund.id, part);
                outstanding -= refund.nativeCents;
                value -= part;
            }
        }
        return result;
    }

    Ledger.Entry create(long amount, LocalDate day, LocalTime time, String note) {
        if (!eligible(charge)) throw new IllegalArgumentException("只有已记账的支出可以登记退款");
        if (amount <= 0) throw new IllegalArgumentException("退款金额必须大于零");
        if (amount > remaining()) throw new IllegalArgumentException("退款金额不能超过可退金额");
        if (day.isBefore(charge.date)) throw new IllegalArgumentException("退款日期不能早于原账单");
        long base = share(-charge.cents - baseReturned, amount, remaining());
        long account = share(-charge.accountCents - accountReturned, amount, remaining());
        return new Ledger.Entry(0, base, charge.account, 0, day, "退款", note, time, 0, amount, charge.currency,
                account, charge.appName, charge.appIcon, "", charge.id);
    }

    static void validateLinks(List<Ledger.Entry> entries) throws IOException {
        Map<Long, Refunds> groups = new HashMap<>();
        for (Ledger.Entry row : entries) {
            if (row.refundOf != 0) groups.put(row.refundOf, null);
        }
        if (groups.isEmpty()) return;
        for (Ledger.Entry row : entries) {
            if (groups.containsKey(row.id) && eligible(row)) groups.put(row.id, new Refunds(row, java.util.Collections.emptyList()));
        }
        for (Ledger.Entry row : entries) {
            if (row.refundOf == 0) continue;
            Refunds group = groups.get(row.refundOf);
            if (group == null || row.transfer != 0 || row.rule != 0 || row.account != group.charge.account
                    || !row.currency.equals(group.charge.currency) || row.date.isBefore(group.charge.date)
                    || row.nativeCents <= 0 || row.nativeCents > group.remaining()
                    || row.cents < 0 || row.cents > -group.charge.cents - group.baseReturned
                    || row.accountCents < 0 || row.accountCents > -group.charge.accountCents - group.accountReturned) {
                throw new IOException("退款记录与原账单不匹配或超过可退金额");
            }
            group.add(row);
        }
        for (Refunds group : groups.values()) {
            if (group.remaining() == 0 && (group.baseReturned != -group.charge.cents
                    || group.accountReturned != -group.charge.accountCents)) {
                throw new IOException("全额退款与原账单的折算金额不一致");
            }
        }
    }
}
