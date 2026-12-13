package io.tallygarden.ledger;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;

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
        private final StringBuilder text = new StringBuilder();
        private int remaining = 320;
        private String last = "";
        private boolean sensitive;
        private int activeId = -1;

        Scan(String pkg, int window) {
            this.pkg = pkg;
            this.window = window;
        }

        @Override public void run() {
            long start = SystemClock.uptimeMillis();
            PaymentPage result = null;
            boolean candidate = false, empty = false, list = false, menu = false;
            try {
                if (current == this && service.pagesReady() && sameWindow(true) && current == this) {
                    String visible = text.toString();
                    PaymentPage page = PaymentPage.parse(pkg, visible);
                    if (current == this && service.pagesReady() && sameWindow(false)
                            && SystemClock.uptimeMillis() - start < 3000) {
                        result = page;
                        if (page == null && !sensitive && activeId >= 0 && AutoBooking.windowOcr(service)) {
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
            text.setLength(0);
            last = "";
            PaymentPage draft = result;
            boolean checkImage = candidate, missingText = empty, flashList = list, menuOnly = menu;
            main.post(() -> {
                if (current != this) return;
                nextScan = start + 1_200;
                scans++;
                if (missingText) blanks++;
                long now = SystemClock.uptimeMillis();
                if (flashList) gate.sawFlashList(activeId, now);
                if (draft == null && (checkImage || ((missingText || menuOnly) && gate.hasTitle(now)))) {
                    candidates++;
                    long delay = gate.delay(now);
                    if (delay == 0) {
                        captures++;
                        gate.captured(now);
                        PaymentWindowOcr.read(service, activeId, this::allowed, this::recognized);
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
            if (current != this || !AutoBooking.windowOcr(service) || !service.pagesReady()) return false;
            try {
                return activeId >= 0 && sameWindow(false);
            } catch (RuntimeException unavailable) {
                return false;
            }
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

        private boolean sameWindow(boolean read) {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root == null) return false;
            try {
                if (!TextUtils.equals(pkg, root.getPackageName()) || root.isPassword()) return false;
                if (!read) return root.getWindowId() == activeId;
                activeId = root.getWindowId();
                return (window < 0 || window == activeId) && collect(root, 0);
            } finally {
                root.recycle();
            }
        }

        private boolean collect(AccessibilityNodeInfo node, int depth) {
            if (current != this || depth > 40 || --remaining < 0 || node.isPassword()) return false;
            if (node.isEditable() || (node.getPackageName() != null && !TextUtils.equals(pkg, node.getPackageName()))) {
                if (node.isVisibleToUser() && (node.isFocused() || !node.isEditable())) sensitive = true;
                return true;
            }
            if (node.isVisibleToUser()) {
                CharSequence value = node.getText();
                if (TextUtils.isEmpty(value)) value = node.getContentDescription();
                if (value != null && value.length() <= 1024) {
                    String line = value.toString().trim();
                    if (!line.isEmpty() && !line.equals(last)) {
                        text.append(line).append('\n');
                        last = line;
                        if (text.length() > 12_000) return false;
                    }
                }
            }
            int count = node.getChildCount();
            if (count > remaining) return false;
            for (int index = 0; index < count; index++) {
                if (current != this) return false;
                AccessibilityNodeInfo child = node.getChild(index);
                if (child == null) continue;
                try {
                    if (!collect(child, depth + 1)) return false;
                } finally {
                    child.recycle();
                }
            }
            return true;
        }
    }
}
