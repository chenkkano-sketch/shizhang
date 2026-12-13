package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Two independent opt-ins share one prompt and one editable review at a time. */
public final class AutoBookingService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String PREVIEW_PACKAGE = "com.miui.screenshot";
    private static final int PAGE_EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED | AccessibilityEvent.TYPE_VIEW_SCROLLED;
    // All service, settings and overlay callbacks run on the main thread.
    private static WeakReference<AutoBookingService> connected = new WeakReference<>(null);
    private static WeakReference<Runnable> statusListener = new WeakReference<>(null);
    private HandlerThread thread;
    private ScreenshotObserver observer;
    private PaymentPageReader pages;
    private PaymentPageHistory history;
    private boolean pageOverlay;
    private AutoBookingPrompt prompt;
    private ScreenshotRequest request;
    private AutoBookingOverlay booking;
    private String lastCapture = "";

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) stopWatching();
            else updateWatcher();
        }
    };

    static boolean isWatching() {
        return isWatchingScreenshots() || isWatchingPages();
    }

    static boolean isWatchingPages() {
        AutoBookingService service = connected.get();
        return service != null && service.pages != null;
    }

    static boolean isWatchingScreenshots() {
        AutoBookingService service = connected.get();
        return service != null && service.observer != null;
    }

    // Only invoked by the explicit “打开最近任务” button. The user controls the lock.
    static boolean openRecents() {
        AutoBookingService service = connected.get();
        return service != null && AutoBooking.anyEnabled(service) && service.performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    static void onStatusChanged(Runnable listener) {
        statusListener = new WeakReference<>(listener);
    }

    private static void notifyStatus() {
        Runnable listener = statusListener.get();
        if (listener != null) listener.run();
    }

    static String lastCaptureTime() {
        AutoBookingService service = connected.get();
        return service == null ? "" : service.lastCapture;
    }

    static void refreshPermissions() {
        AutoBookingService service = connected.get();
        if (service != null) service.updateWatcher();
    }

    static void testPrompt(Context host) {
        AutoBookingService service = connected.get();
        if (service == null || (!service.ready() && !service.pagesReady())) {
            Toast.makeText(host, "请检查自动记账设置，并重新开启「" + host.getString(R.string.auto_booking_service)
                    + "」", Toast.LENGTH_LONG).show();
            return;
        }
        service.ask(null);
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        if (connected.get() != this) {
            connected = new WeakReference<>(this);
            AutoBooking.preferences(this).registerOnSharedPreferenceChangeListener(this);
            IntentFilter events = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            events.addAction(Intent.ACTION_SCREEN_ON);
            events.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, events, RECEIVER_NOT_EXPORTED);
            else registerReceiver(screen, events);
        }
        configureEvents();
        updateWatcher();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (!AutoBooking.ENABLED.equals(key) && !AutoBooking.ACTIVE.equals(key)) return;
        configureEvents();
        updateWatcher();
        if (!AutoBooking.anyEnabled(this)) disableSelf();
    }

    private void configureEvents() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        List<String> packages = new ArrayList<>();
        info.eventTypes = 0;
        if (AutoBooking.enabled(this)) {
            packages.add(PREVIEW_PACKAGE);
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        }
        if (AutoBooking.active(this)) {
            packages.addAll(PaymentPage.PACKAGES);
            info.eventTypes |= PAGE_EVENTS;
        }
        info.packageNames = packages.toArray(new String[0]);
        setServiceInfo(info);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        long age = SystemClock.uptimeMillis() - event.getEventTime();
        if (age < 0 || age > 3000) return;
        String pkg = event.getPackageName().toString();
        if (!PREVIEW_PACKAGE.equals(pkg)) {
            if (pages != null && prompt == null && booking == null && (event.getEventType() & PAGE_EVENTS) != 0
                    && PaymentPage.PACKAGES.contains(pkg) && pagesReady()) {
                pages.changed(pkg, event.getWindowId());
            }
            return;
        }
        // HyperOS previews carry no consent to read either a window or an image.
        if (observer == null || pageOverlay || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || !TextUtils.equals(event.getClassName(), "android.widget.RelativeLayout") || !ready()) return;
        long preview = System.currentTimeMillis() - age;
        if (request != null && request.samePreview(preview)) return;
        if (booking != null) {
            // A second preview makes a pending match ambiguous. Keep the first draft editable.
            booking.stopWaiting();
            return;
        }
        ask(ScreenshotRequest.preview(preview, request));
        observer.checkPreview();
    }

    boolean ready() {
        return AutoBooking.enabled(this) && AutoBooking.hasImages(this) && unlocked();
    }

    boolean pagesReady() {
        return AutoBooking.active(this) && unlocked();
    }

    private boolean unlocked() {
        return getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private void updateWatcher() {
        if (!unlocked() || !AutoBooking.anyEnabled(this)) {
            stopWatching();
            return;
        }
        boolean hadPages = pages != null, hadObserver = observer != null;
        if (!AutoBooking.active(this)) {
            stopPages();
            if (pageOverlay) dismissOverlays();
        } else if (pages == null) {
            history = new PaymentPageHistory();
            pages = new PaymentPageReader(this, this::offerPage);
        }
        if (!ready()) {
            stopScreenshots();
            if (hadObserver && !pageOverlay) dismissOverlays();
        } else if (observer == null) {
            startScreenshots();
        }
        if (hadPages != (pages != null) || hadObserver != (observer != null)) notifyStatus();
    }

    private void startScreenshots() {
        if (thread == null) {
            thread = new HandlerThread("ScreenshotObserver");
            thread.start();
        }
        try {
            observer = new ScreenshotObserver(getApplicationContext(), new Handler(thread.getLooper()), this::published);
        } catch (SecurityException | IllegalArgumentException denied) {
            stopScreenshots();
        }
    }

    private void offerPage(PaymentPage page) {
        if (pages == null || prompt != null || booking != null || !pagesReady()
                || !history.offer(page, SystemClock.elapsedRealtime())) return;
        pages.cancel();
        pageOverlay = true;
        prompt = new AutoBookingPrompt(this, page, accepted -> {
            prompt = null;
            if (!accepted || !pagesReady()) {
                pageOverlay = false;
                return;
            }
            booking = new AutoBookingOverlay(this, () -> {
                booking = null;
                pageOverlay = false;
            });
            booking.showPage(page);
        });
        prompt.show();
    }

    private void published(long id, long takenAt) {
        if (pageOverlay || !ready()) return;
        long now = System.currentTimeMillis();
        if (request != null && request.attach(id, takenAt, now)) {
            // A declined or expired prompt stays dismissed even when the file arrives later.
            if (booking != null) booking.recognize(ScreenshotObserver.imageUri(id));
            return;
        }
        if (request != null && request.awaitingPublication(now)) {
            if (request.tooEarly(takenAt)) return;
            if (takenAt == 0 && prompt == null) {
                // Never apply consent to an undated row or reopen a dismissed preview for it.
                request = null;
                if (booking != null) booking.stopWaiting();
                return;
            }
        }
        if (booking == null) ask(ScreenshotRequest.published(now, id));
    }

    private void ask(ScreenshotRequest capture) {
        if (booking != null || (capture != null && !ready())) return;
        if (pages != null) pages.cancel();
        if (prompt != null) prompt.dismiss();
        boolean test = capture == null;
        if (!test) {
            request = capture;
            lastCapture = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            notifyStatus();
        }
        prompt = new AutoBookingPrompt(this, test, accepted -> {
            prompt = null;
            if (test || !accepted) return;
            if (!ready()) {
                Toast.makeText(this, "请解锁手机并检查自动记账和照片访问权限", Toast.LENGTH_LONG).show();
                return;
            }
            // A background startActivity can be silently dropped even after a tap on the prompt.
            booking = new AutoBookingOverlay(this, () -> booking = null);
            booking.show(ScreenshotObserver.imageUri(capture.mediaId()));
        });
        prompt.show();
    }

    private void stopWatching() {
        boolean watching = observer != null || pages != null;
        stopPages();
        stopScreenshots();
        dismissOverlays();
        if (watching) notifyStatus();
    }

    private void stopPages() {
        if (pages != null) pages.close();
        pages = null;
        history = null;
    }

    private void stopScreenshots() {
        request = null;
        if (observer != null) {
            observer.close();
            observer = null;
        }
    }

    @Override public void onInterrupt() {
        if (pages != null) pages.cancel();
        dismissOverlays();
    }

    private void dismissOverlays() {
        if (prompt != null) prompt.dismiss();
        if (booking != null) booking.close();
    }

    private void disconnect() {
        stopWatching();
        if (connected.get() == this) {
            connected.clear();
            unregisterReceiver(screen);
            AutoBooking.preferences(this).unregisterOnSharedPreferenceChangeListener(this);
        }
        if (thread != null) thread.quitSafely();
        thread = null;
    }

    @Override public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }
}
