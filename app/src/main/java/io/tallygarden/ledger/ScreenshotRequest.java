package io.tallygarden.ledger;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;

/** Screen one published screenshot without reserving a window or opening the ledger. */
final class ScreenshotRequest {
    private static final ExecutorService OCR = Executors.newSingleThreadExecutor();
    private final Future<?> work;
    private volatile boolean cancelled;

    ScreenshotRequest(AutoBookingService service, long id, BiConsumer<ScreenshotBill, ScreenshotCleanup> done) {
        Handler main = new Handler(Looper.getMainLooper());
        Context app = service.getApplicationContext();
        Uri image = ScreenshotObserver.imageUri(id);
        work = OCR.submit(() -> {
            ScreenshotBill bill = null;
            ScreenshotCleanup source = null;
            try {
                if (!cancelled && service.ready()) source = ScreenshotFolder.identify(app, image);
                if (!cancelled && service.ready()) {
                    AutoBillOcr.Reading reading = AutoBillOcr.recognize(app, image);
                    if (cancelled) return;
                    bill = ScreenshotBill.parse(reading.text,
                            !reading.restoredDecimal && MerchantCorrections.quickEnabled(app));
                }
            } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError unavailable) {
                // An unreadable image or unavailable model should never interrupt the foreground app.
            }
            ScreenshotBill result = bill;
            ScreenshotCleanup original = source;
            main.post(() -> {
                // Cancellation can race a completed recognition already posted to the main thread.
                if (!cancelled) done.accept(result, original);
            });
        });
    }

    void cancel() {
        cancelled = true;
        work.cancel(true);
    }
}
