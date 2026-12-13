package io.tallygarden.ledger;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;

/** Short-lived prompt suppression, including a wallet and the matching delivery order. */
final class PaymentPageHistory {
    private static final long INTERVAL_MS = 120_000;
    private final Deque<Seen> recent = new ArrayDeque<>();

    private static final class Seen {
        final long shown, cents;
        final String source, platform;
        final LocalDateTime time;
        final int order, shop;

        Seen(PaymentPage page, long now) {
            shown = now;
            source = page.source;
            platform = page.platform;
            time = page.time;
            cents = page.bill.cents;
            order = page.orderHash;
            shop = MerchantCorrections.key(page.bill.merchant).hashCode();
        }

        boolean matches(Seen other) {
            if (cents != other.cents) return false;
            boolean sameApp = source.equals(other.source);
            if (sameApp && order != 0 && other.order != 0) return order == other.order;
            if (time != null && other.time != null && !time.equals(other.time)) {
                // A store's 下单时间 can precede the wallet's 支付时间.
                if (sameApp || !platform.equals(other.platform)
                        || Duration.between(time, other.time).abs().toMillis() > INTERVAL_MS) return false;
            }
            if (shop != 0 && other.shop != 0) return shop == other.shop;
            return sameApp && (time != null && time.equals(other.time) || shop == other.shop);
        }
    }

    boolean offer(PaymentPage page, long now) {
        while (!recent.isEmpty() && now - recent.getFirst().shown >= INTERVAL_MS) recent.removeFirst();
        Seen next = new Seen(page, now);
        for (Seen item : recent) if (item.matches(next)) return false;
        if (recent.size() == 32) recent.removeFirst();
        recent.addLast(next);
        return true;
    }
}
