package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Keeps one MediaStore listener across app switches and hosts the consent overlay. */
public final class AutoBookingService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    // All service, settings and overlay callbacks run on the main thread.
    private static WeakReference<AutoBookingService> connected = new WeakReference<>(null);
    private static WeakReference<Runnable> statusListener = new WeakReference<>(null);
    private HandlerThread thread;
    private ScreenshotObserver observer;
    private AutoBookingPrompt prompt;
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
            Toast.makeText(host, "请检查照片访问权限，并重新开启拾账无障碍服务", Toast.LENGTH_LONG).show();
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

    // No accessibility events are requested. Screenshots come only from the media library.
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    private boolean ready() {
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
            observer = new ScreenshotObserver(getApplicationContext(), new Handler(thread.getLooper()), this::ask);
            notifyStatus();
        } catch (SecurityException | IllegalArgumentException denied) {
            stopWatching();
        }
    }

    private void ask(Uri screenshot) {
        if (!ready()) return;
        if (prompt != null) prompt.dismiss();
        boolean test = screenshot == null;
        if (!test) {
            lastCapture = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            notifyStatus();
        }
        prompt = new AutoBookingPrompt(this, test, accepted -> {
            prompt = null;
            if (test || !accepted || !ready()) return;
            Intent open = new Intent(this, AutoBookingActivity.class).setData(screenshot)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            try {
                startActivity(open);
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(this, "系统未允许打开拾账，请检查后台弹窗设置", Toast.LENGTH_LONG).show();
            }
        });
        prompt.show();
    }

    private void stopWatching() {
        if (observer != null) {
            observer.close();
            observer = null;
            notifyStatus();
        }
        if (prompt != null) prompt.dismiss();
    }

    @Override public void onInterrupt() {
        if (prompt != null) prompt.dismiss();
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
