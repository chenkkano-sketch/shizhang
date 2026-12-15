package io.tallygarden.ledger;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;

import java.time.LocalDate;

/** Device permissions and opt-in stay separate from imported ledger preferences. */
final class AutoBooking {
    private static final String SETTINGS = "auto_booking";
    static final int IMAGES_REQUEST = 415;
    static final String ENABLED = "enabled";
    static final String ACTIVE = "recognize_payment_pages";
    static final String WINDOW_OCR = "payment_window_ocr";
    static final String FLOATING = "floating_bill";
    static final String PENDING_DAY = "last_saved_day";

    // The service can save with the activity paused, still in focus, or not running at all.
    // Only a committed entry gets a landing date. Consume it once, even across a cold start.
    static void recorded(Context context, LocalDate day) {
        servicePreferences(context).edit().putLong(PENDING_DAY, day.toEpochDay()).apply();
    }

    static LocalDate takeRecordedDay(Context context) {
        if (DemoMode.enabled(context)) return null;
        SharedPreferences prefs = servicePreferences(context);
        if (!prefs.contains(PENDING_DAY)) return null;
        long day = prefs.getLong(PENDING_DAY, 0);
        prefs.edit().remove(PENDING_DAY).apply();
        return LocalDate.ofEpochDay(day);
    }

    static SharedPreferences preferences(Context context) {
        return DemoMode.storage(context, SETTINGS);
    }

    // A service that connects during a demonstration still needs the real opt-in listener afterwards.
    static SharedPreferences servicePreferences(Context context) {
        return DemoMode.storage(context, SETTINGS, false);
    }

    static boolean enabled(Context context) {
        return !DemoMode.enabled(context) && servicePreferences(context).getBoolean(ENABLED, false);
    }

    static boolean active(Context context) {
        return !DemoMode.enabled(context) && servicePreferences(context).getBoolean(ACTIVE, false);
    }

    static boolean windowOcr(Context context) {
        return Build.VERSION.SDK_INT >= 34 && active(context)
                && servicePreferences(context).getBoolean(WINDOW_OCR, false);
    }

    static boolean floating(Context context) {
        return !DemoMode.enabled(context) && servicePreferences(context).getBoolean(FLOATING, false);
    }

    static boolean anyEnabled(Context context) {
        return enabled(context) || active(context) || floating(context);
    }

    static boolean serviceEnabled(Context context) {
        if (AutoBookingService.isWatching()) return true;
        AccessibilityManager manager = context.getSystemService(AccessibilityManager.class);
        ComponentName expected = new ComponentName(context, AutoBookingService.class);
        for (AccessibilityServiceInfo service : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            ServiceInfo info = service.getResolveInfo().serviceInfo;
            if (expected.equals(new ComponentName(info.packageName, info.name))) return true;
        }
        return false;
    }

    static String status(Context context) {
        if (DemoMode.enabled(context)) return "已暂停";
        if (!anyEnabled(context)) return "已关闭";
        if (!serviceEnabled(context)) return "待授权";
        boolean watching = AutoBookingService.isWatching();
        if (enabled(context) && !hasImages(context)) return watching ? "部分开启" : "待授权";
        if (!watching) return "未连接";
        if ((enabled(context) && !AutoBookingService.isWatchingScreenshots())
                || (active(context) && !AutoBookingService.isWatchingPages())
                || (floating(context) && !AutoBookingService.isWatchingFloating())) return "部分开启";
        return "监听中";
    }

    static void openAccessibility(Activity host) {
        open(host, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                "请在系统无障碍设置中开启「" + host.getString(R.string.auto_booking_service) + "」");
    }

    static void openAppSettings(Activity host) {
        open(host, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", host.getPackageName(), null)),
                "请在系统设置中允许「" + host.getString(R.string.app_name) + "」访问所有照片");
    }

    private static void open(Activity host, Intent intent, String fallback) {
        try {
            host.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(host, fallback, Toast.LENGTH_LONG).show();
        }
    }

    private static String imagesPermission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    static boolean hasImages(Context context) {
        return context.checkSelfPermission(imagesPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean partialImages(Context context) {
        return Build.VERSION.SDK_INT >= 34 && !hasImages(context) && context.checkSelfPermission(
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
    }

    static void requestImages(Activity host) {
        if (hasImages(host) || (preferences(host).getBoolean("asked", false)
                && !host.shouldShowRequestPermissionRationale(imagesPermission()))) {
            openAppSettings(host);
            return;
        }
        preferences(host).edit().putBoolean("asked", true).apply();
        String[] permissions = Build.VERSION.SDK_INT >= 34
                ? new String[]{imagesPermission(), Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}
                : new String[]{imagesPermission()};
        host.requestPermissions(permissions, IMAGES_REQUEST);
    }
}
