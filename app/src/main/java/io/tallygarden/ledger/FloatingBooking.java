package io.tallygarden.ledger;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/** Hosts the control only over a supported foreground window. Only a tap starts a read. */
final class FloatingBooking {
    private final AutoBookingService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler worker;
    private final FloatingBall ball;
    private final Runnable check = this::checkForeground;
    private PaymentWindow visible;
    private volatile Request reading;
    private boolean running, checking, scheduled;
    private int generation, retries;

    FloatingBooking(AutoBookingService service, Looper background) {
        this.service = service;
        worker = new Handler(background);
        ball = new FloatingBall(service, this::tap);
    }

    void resume() {
        if (running) return;
        running = true;
        changed();
    }

    void pause() {
        running = checking = scheduled = false;
        generation++;
        main.removeCallbacksAndMessages(null);
        worker.removeCallbacksAndMessages(null);
        reading = null;
        visible = null;
        ball.hide();
    }

    void resize() {
        if (visible != null) ball.resize();
    }

    boolean busy() { return reading != null; }

    void changed() {
        if (!running) return;
        retries = 2;
        if (!checking && visible == null && !scheduled) schedule(60);
    }

    private void schedule(int delay) {
        scheduled = true;
        main.postDelayed(check, delay);
    }

    private void checkForeground() {
        scheduled = false;
        if (!running || checking) return;
        int expected = generation;
        checking = true;
        worker.post(() -> {
            PaymentWindow window = PaymentWindow.active(service);
            main.post(() -> {
                if (expected != generation) return;
                checking = false;
                if (!service.floatingReady()) {
                    pause();
                    return;
                }
                if (reading != null && !reading.window.matches(window)) cancelRead();
                if (window == null || !FloatingBill.PACKAGES.contains(window.pkg)) {
                    visible = null;
                    ball.hide();
                    if (retries-- > 0) schedule(240);
                    return;
                }
                visible = window;
                retries = 0;
                if (!ball.show()) {
                    visible = null;
                    Toast.makeText(service, "无法显示悬浮球，请重新开启无障碍服务", Toast.LENGTH_LONG).show();
                    return;
                }
                // The package filter excludes exit events from the launcher and unrelated apps.
                // Recheck identity only while visible, without subscribing to those apps' events.
                schedule(450);
            });
        });
    }

    private void tap() {
        if (visible == null || reading != null || !service.floatingReady()) return;
        service.beginFloatingRead();
        Request request = new Request(visible);
        reading = request;
        ball.busy(true);
        main.postDelayed(request.timeout, 18_000);
        worker.post(request::read);
    }

    private void cancelRead() {
        if (reading == null) return;
        main.removeCallbacks(reading.timeout);
        reading = null;
        ball.busy(false);
    }

    private final class Request {
        final PaymentWindow window;
        PaymentPage original;
        List<String> names = Collections.emptyList();
        final Runnable timeout = () -> finish(original);

        Request(PaymentWindow window) { this.window = window; }

        boolean allowed() {
            return reading == this && service.floatingReady() && window.matches(PaymentWindow.active(service));
        }

        void read() {
            if (!allowed()) {
                main.post(this::discard);
                return;
            }
            long start = SystemClock.uptimeMillis();
            PaymentPage page = null;
            List<String> hints = Collections.emptyList();
            boolean capture = false, verifyTotal = false;
            try {
                PaymentWindow.Snapshot snapshot = PaymentWindow.read(service, window.pkg, window.id,
                        () -> reading == this && SystemClock.uptimeMillis() - start < 3_000);
                if (snapshot != null && !snapshot.sensitive && reading == this) {
                    String text = snapshot.visible();
                    boolean jd = FloatingBill.JD.equals(window.pkg);
                    String spoken = snapshot.jdSpoken();
                    boolean safe = jd ? FloatingBill.jdSafe(text) && FloatingBill.jdSafe(spoken)
                            : FloatingBill.mayCapture(text);
                    if (jd) {
                        if (safe && !snapshot.missingChild) page = FloatingBill.jdNodes(text, spoken);
                        verifyTotal = FloatingBill.verifyJdTotal(text, page) || FloatingBill.verifyJdTotal(spoken, page);
                    } else page = FloatingBill.parse(window.pkg, text);
                    if (safe) {
                        hints = snapshot.additionalNames();
                        if (page == null) hints = MerchantSuggestions.merge(
                                jd ? MerchantSuggestions.names(text) : FloatingBill.names(text), hints);
                    }
                    boolean missing = page == null || verifyTotal || (page.bill.merchant.isEmpty()
                            && page.bill.merchantSuggestions.isEmpty() && hints.isEmpty());
                    capture = missing && Build.VERSION.SDK_INT >= 34 && window.id >= 0 && FloatingBill.mayRead(text)
                            && (safe || PaymentPage.TAOBAO.equals(window.pkg) && TaobaoOrder.candidate(text));
                }
            } catch (RuntimeException unavailable) {
                // Never expand a failed or interrupted node read into a display-wide capture.
            }
            PaymentPage draft = page;
            List<String> choices = hints;
            boolean useImage = capture;
            boolean namesOnly = draft != null && !verifyTotal;
            main.post(() -> {
                if (reading != this) return;
                original = draft;
                names = choices;
                if (!useImage) {
                    finish(draft);
                    return;
                }
                if (namesOnly) {
                    main.removeCallbacks(timeout);
                    main.postDelayed(timeout, 1800);
                }
                PaymentWindowOcr.read(service, window.id, this::allowed, this::image);
            });
        }

        void image(String text) {
            if (reading != this) return;
            worker.post(() -> {
                if (reading != this) return;
                PaymentPage page = FloatingBill.combine(window.pkg, original, text);
                main.post(() -> finish(page));
            });
        }

        void discard() {
            if (reading != this) return;
            cancelRead();
            visible = null;
            ball.hide();
            changed();
        }

        void finish(PaymentPage page) {
            if (!allowed()) {
                discard();
                return;
            }
            cancelRead();
            service.reviewFloating((page == null ? FloatingBill.blank(window.pkg) : page).withSuggestions(names));
        }
    }
}
