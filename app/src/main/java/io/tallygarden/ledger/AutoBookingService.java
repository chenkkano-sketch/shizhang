package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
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

/** Keeps one MediaStore listener across app switches and hosts the screenshot UI. */
public final class AutoBookingService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    // All service, settings and overlay callbacks run on the main thread.
    private static WeakReference<AutoBookingService> connected = new WeakReference<>(null);
    private static WeakReference<Runnable> statusListener = new WeakReference<>(null);
    private HandlerThread thread;
    private ScreenshotObserver observer;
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
        AutoBookingService service = connected.get();
        return service != null && service.observer != null;
    }

    // Only invoked by the explicit “打开最近任务” button. The user controls the lock.
    static boolean openRecents() {
        AutoBookingService service = connected.get();
        return service != null && AutoBooking.enabled(service) && service.performGlobalAction(GLOBAL_ACTION_RECENTS);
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
        if (service == null || !service.ready()) {
            Toast.makeText(host, "请检查照片访问权限，并重新开启「" + host.getString(R.string.auto_booking_service)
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
        updateWatcher();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (!AutoBooking.ENABLED.equals(key)) return;
        updateWatcher();
        if (!AutoBooking.enabled(this)) disableSelf();
    }

    // HyperOS can show its preview before publishing the image. Only inspect the
    // screenshot component and window class, never the event text or window tree.
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (observer == null || event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || !TextUtils.equals(event.getPackageName(), "com.miui.screenshot")
                || !TextUtils.equals(event.getClassName(), "android.widget.RelativeLayout") || !ready()) return;
        long age = SystemClock.uptimeMillis() - event.getEventTime();
        if (age < 0 || age > 3000) return;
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
        return AutoBooking.enabled(this) && AutoBooking.hasImages(this)
                && getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private void updateWatcher() {
        if (!ready()) {
            stopWatching();
            return;
        }
        if (observer != null) return;
        if (thread == null) {
            thread = new HandlerThread("ScreenshotObserver");
            thread.start();
        }
        try {
            observer = new ScreenshotObserver(getApplicationContext(), new Handler(thread.getLooper()), this::published);
            notifyStatus();
        } catch (SecurityException | IllegalArgumentException denied) {
            stopWatching();
        }
    }

    private void published(long id, long takenAt) {
        if (!ready()) return;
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
        if (!ready() || booking != null) return;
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
        request = null;
        if (observer != null) {
            observer.close();
            observer = null;
            notifyStatus();
        }
        dismissOverlays();
    }

    @Override public void onInterrupt() {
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
