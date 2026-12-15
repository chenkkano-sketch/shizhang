package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One eligible payment or order window. Never fall back to capturing the display. */
final class PaymentWindowOcr {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Process-local counts for service diagnostics. Never retain a frame or OCR text here.
    private static int frames, failures;

    static String counters() {
        return " frames=" + frames + " rejected=" + failures;
    }
    // If an earlier OCR task is still winding down, drop the new frame instead of queuing images.
    private static final Executor OCR = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>());

    private PaymentWindowOcr() {}

    static void read(AutoBookingService service, int windowId, BooleanSupplier allowed, Consumer<String> done) {
        MAIN.post(() -> {
            if (Build.VERSION.SDK_INT < 34 || windowId < 0) {
                done.accept("");
                return;
            }
            new Request(allowed, done).start(service, windowId);
        });
    }

    // Keep newer framework types out of the class loaded on Android 8–13.
    @TargetApi(34)
    private static final class Request implements AccessibilityService.TakeScreenshotCallback {
        private final Runnable timeout = () -> finish("");
        private BooleanSupplier allowed;
        private Consumer<String> done;

        Request(BooleanSupplier allowed, Consumer<String> done) {
            this.allowed = allowed;
            this.done = done;
        }

        void start(AutoBookingService service, int windowId) {
            if (!permitted()) {
                finish("");
                return;
            }
            MAIN.postDelayed(timeout, 3_000);
            try {
                service.takeScreenshotOfWindow(windowId, service.getMainExecutor(), this);
            } catch (RuntimeException | LinkageError unavailable) {
                finish("");
            }
        }

        @Override public void onFailure(int errorCode) {
            if (done != null) failures++;
            finish("");
        }

        @Override public void onSuccess(AccessibilityService.ScreenshotResult frame) {
            if (permitted()) {
                frames++;
                MAIN.removeCallbacks(timeout);
                MAIN.postDelayed(timeout, 12_000);
                try {
                    OCR.execute(() -> recognize(frame));
                    return;
                } catch (RuntimeException | OutOfMemoryError busy) {
                    // Ownership transfers to the worker only if submission succeeded.
                }
            }
            frame.getHardwareBuffer().close();
            finish("");
        }

        private void recognize(AccessibilityService.ScreenshotResult frame) {
            String result = "";
            try {
                Bitmap bitmap = copy(frame);
                if (bitmap != null) result = AutoBillOcr.recognize(bitmap).text;
            } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError unavailable) {
                // A failed optional capture must not interrupt the accessibility service.
            }
            String text = result;
            MAIN.post(() -> finish(permitted() ? text : ""));
        }

        private static Bitmap copy(AccessibilityService.ScreenshotResult frame) {
            try (HardwareBuffer buffer = frame.getHardwareBuffer()) {
                int width = buffer.getWidth(), height = buffer.getHeight();
                if (Math.min(width, height) < 32 || (long) width * height > 9_000_000) return null;
                Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, frame.getColorSpace());
                if (hardware == null) return null;
                try {
                    return hardware.copy(Bitmap.Config.ARGB_8888, true);
                } finally {
                    hardware.recycle();
                }
            }
        }

        private boolean permitted() {
            try {
                return allowed != null && allowed.getAsBoolean();
            } catch (RuntimeException unavailable) {
                return false;
            }
        }

        private void finish(String text) {
            if (done == null) return;
            MAIN.removeCallbacks(timeout);
            Consumer<String> callback = done;
            done = null;
            allowed = null;
            callback.accept(text);
        }
    }
}
