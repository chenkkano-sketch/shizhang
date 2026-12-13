package io.tallygarden.ledger;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.function.Consumer;

/** Coalesce UI events and read a bounded snapshot off the service's main thread. */
final class PaymentPageReader {
    private final AutoBookingService service;
    private final Consumer<PaymentPage> onPage;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("PaymentPageReader");
    private final Handler worker;
    private volatile Scan current;
    private long nextScan;
    private boolean pending;

    PaymentPageReader(AutoBookingService service, Consumer<PaymentPage> onPage) {
        this.service = service;
        this.onPage = onPage;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    // Only copy the package name and window ID. The framework reuses the original event.
    void changed(String pkg, int window) {
        if (current != null && current.pkg.equals(pkg) && current.window == window) {
            pending = true;
            return;
        }
        cancel();
        current = new Scan(pkg, window);
        long at = Math.max(nextScan, SystemClock.uptimeMillis() + 350);
        worker.postAtTime(current, at);
    }

    void cancel() {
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

        Scan(String pkg, int window) {
            this.pkg = pkg;
            this.window = window;
        }

        @Override public void run() {
            long start = SystemClock.uptimeMillis();
            PaymentPage result = null;
            try {
                if (current == this && service.pagesReady() && sameWindow(true) && current == this) {
                    PaymentPage page = PaymentPage.parse(pkg, text.toString());
                    if (page != null && current == this && service.pagesReady() && sameWindow(false)
                            && SystemClock.uptimeMillis() - start < 3000) result = page;
                }
            } catch (IllegalStateException | SecurityException | IllegalArgumentException | IndexOutOfBoundsException unavailable) {
                // The view or permission can disappear between node queries.
            }
            text.setLength(0);
            last = "";
            PaymentPage draft = result;
            main.post(() -> {
                if (current != this) return;
                current = null;
                nextScan = start + 1_200;
                if (pending) changed(pkg, window);
                if (draft != null) onPage.accept(draft);
            });
        }

        private boolean sameWindow(boolean read) {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root == null) return false;
            try {
                return TextUtils.equals(pkg, root.getPackageName()) && (window < 0 || root.getWindowId() == window)
                        && (!read || collect(root, 0));
            } finally {
                root.recycle();
            }
        }

        private boolean collect(AccessibilityNodeInfo node, int depth) {
            if (current != this || depth > 40 || --remaining < 0 || node.isPassword()) return false;
            if (node.isEditable() || (node.getPackageName() != null && !TextUtils.equals(pkg, node.getPackageName()))) {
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
