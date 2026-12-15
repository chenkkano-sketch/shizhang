package io.tallygarden.ledger;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.io.PrintWriter;
import java.util.function.Consumer;

/** Coalesce UI events and read a bounded snapshot off the service's main thread. */
final class PaymentPageReader {
    private final AutoBookingService service;
    private final Consumer<PaymentPage> onPage;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("PaymentPageReader");
    private final Handler worker;
    private final WindowCaptureGate gate = new WindowCaptureGate();
    private volatile Scan current;
    private long nextScan;
    private boolean pending;
    private int events, titles, scans, blanks, candidates, captures, imagesRead, matches;

    void dump(PrintWriter writer) {
        writer.println("Recognition: events=" + events + " titles=" + titles + " scans=" + scans
                + " blank=" + blanks + " candidates=" + candidates + " requests=" + captures
                + PaymentWindowOcr.counters() + " recognized=" + imagesRead + " matches=" + matches);
    }

    PaymentPageReader(AutoBookingService service, Consumer<PaymentPage> onPage) {
        this.service = service;
        this.onPage = onPage;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    void changed(String pkg, int window) {
        changed(pkg, window, false, false);
    }

    boolean fromFlashList(int window) {
        return gate.fromFlashList(window, SystemClock.uptimeMillis());
    }

    void changed(String pkg, int window, boolean detailTitle, boolean navigation) {
        events++;
        if (detailTitle) titles++;
        long now = SystemClock.uptimeMillis();
        gate.event(pkg, window, detailTitle, navigation, now);
        if (current != null) {
            if (current.pkg.equals(pkg) && current.window == window && !navigation) {
                pending = true;
                return;
            }
            clearScan();
        }
        schedule(pkg, window, now + 350);
    }

    private void schedule(String pkg, int window, long at) {
        current = new Scan(pkg, window);
        worker.postAtTime(current, Math.max(nextScan, at));
    }

    void cancel() {
        gate.cancel();
        clearScan();
    }

    private void clearScan() {
        current = null;
        pending = false;
        worker.removeCallbacksAndMessages(null);
        main.removeCallbacksAndMessages(null);
    }

    void close() {
        cancel();
        thread.quitSafely();
    }

    private final class Scan implements Runnable {
        final String pkg;
        final int window;
        private PaymentWindow active;

        Scan(String pkg, int window) {
            this.pkg = pkg;
            this.window = window;
        }

        @Override public void run() {
            long start = SystemClock.uptimeMillis();
            PaymentPage result = null;
            boolean candidate = false, empty = false, list = false, menu = false;
            try {
                PaymentWindow.Snapshot snapshot = current == this && service.pagesReady()
                        ? PaymentWindow.read(service, pkg, window, () -> current == this) : null;
                if (snapshot != null && current == this) {
                    active = snapshot.window;
                    String visible = snapshot.visible();
                    PaymentPage page = PaymentPage.parse(pkg, visible);
                    if (current == this && service.pagesReady() && active.matches(PaymentWindow.active(service))
                            && SystemClock.uptimeMillis() - start < 3000) {
                        result = page == null || snapshot.sensitive ? page : page.withSuggestions(snapshot.additionalNames());
                        if (page == null && !snapshot.sensitive && active.id >= 0 && AutoBooking.windowOcr(service)) {
                            list = PaymentPage.TAOBAO.equals(pkg) && WindowCaptureGate.flashList(visible);
                            menu = PaymentPage.TAOBAO.equals(pkg) && visible.length() < 60
                                    && visible.contains("返回") && visible.contains("•••");
                            candidate = PaymentWindowText.candidate(pkg, visible);
                            empty = visible.isEmpty();
                        }
                    }
                }
            } catch (IllegalStateException | SecurityException | IllegalArgumentException | IndexOutOfBoundsException unavailable) {
                // The view or permission can disappear between node queries.
            }
            PaymentPage draft = result;
            boolean checkImage = candidate, missingText = empty, flashList = list, menuOnly = menu;
            main.post(() -> {
                if (current != this) return;
                nextScan = start + 1_200;
                scans++;
                if (missingText) blanks++;
                long now = SystemClock.uptimeMillis();
                if (flashList) gate.sawFlashList(active.id, now);
                if (draft == null && (checkImage || ((missingText || menuOnly) && gate.hasTitle(now)))) {
                    candidates++;
                    long delay = gate.delay(now);
                    if (delay == 0) {
                        captures++;
                        gate.captured(now);
                        PaymentWindowOcr.read(service, active.id, this::allowed, this::recognized);
                        return;
                    }
                    if (delay > 0) {
                        pending = false;
                        schedule(pkg, window, now + delay);
                        return;
                    }
                }
                finish(draft);
            });
        }

        private boolean allowed() {
            return current == this && AutoBooking.windowOcr(service) && service.pagesReady()
                    && active != null && active.id >= 0 && active.matches(PaymentWindow.active(service));
        }

        private void recognized(String imageText) {
            if (current != this) return;
            // The frame callback has just rechecked the window and opt-in.
            if (imageText.isEmpty()) {
                finish(null);
                return;
            }
            imagesRead++;
            worker.post(() -> {
                if (current != this) return;
                PaymentPage page = PaymentWindowText.parse(pkg, imageText);
                boolean valid = allowed();
                main.post(() -> {
                    if (current != this) return;
                    if (!valid || !AutoBooking.windowOcr(service) || !service.pagesReady()) {
                        finish(null);
                        return;
                    }
                    long now = SystemClock.uptimeMillis();
                    long delay = gate.delay(now);
                    if (page == null && delay >= 0) {
                        pending = false;
                        schedule(pkg, window, now + delay);
                    } else {
                        finish(page);
                    }
                });
            });
        }

        private void finish(PaymentPage draft) {
            current = null;
            if (pending) {
                pending = false;
                schedule(pkg, window, SystemClock.uptimeMillis() + 350);
            }
            if (draft != null) {
                matches++;
                onPage.accept(draft);
            }
        }
    }
}
