package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteException;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.Toast;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Set;

/** All enabled recognition paths share one prompt and one editable review at a time. */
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
    private FloatingBooking floating;
    private enum Overlay { PAYMENT, SCREENSHOT, FLOATING }
    private Overlay overlay;
    private AutoBookingPrompt prompt;
    private ScreenshotRequest request;
    private AutoBookingOverlay booking;
    private TextView expenseNotice;
    private Toast expenseToast;
    private final Runnable hideNotice = this::dismissExpenseNotice;
    private String lastCapture = "";
    private int pagePrompts;
    private long receiptUntil;
    private int clicks, receipts, webViews;

    // Android service diagnostics only. No page content, package names or ledger data.
    @Override protected void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        writer.println("Booking: active=" + (pages != null) + " assist=" + AutoBooking.windowOcr(this)
                + " floating=" + (floating != null)
                + " prompts=" + pagePrompts + " visible=" + (overlay == Overlay.PAYMENT && prompt != null)
                + " clicks=" + clicks + " receipts=" + receipts + " webViews=" + webViews);
        if (pages != null) pages.dump(writer);
    }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) stopWatching();
            else updateWatcher();
        }
    };

    static boolean isWatching() {
        return isWatchingScreenshots() || isWatchingPages() || isWatchingFloating();
    }

    static boolean isWatchingFloating() {
        AutoBookingService service = connected.get();
        return service != null && service.floating != null;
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

    static void onDemoModeChanged() {
        AutoBookingService service = connected.get();
        if (service == null) return;
        if (DemoMode.enabled(service)) service.lastCapture = "";
        // Reconfigure the live service without revoking the user's accessibility grant.
        service.configureEvents();
        service.updateWatcher();
    }

    static void testPrompt(Context host) {
        AutoBookingService service = connected.get();
        if (service == null || (!service.ready() && !service.pagesReady() && !service.floatingReady())) {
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
            AutoBooking.servicePreferences(this).registerOnSharedPreferenceChangeListener(this);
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
        if (!AutoBooking.ENABLED.equals(key) && !AutoBooking.ACTIVE.equals(key)
                && !AutoBooking.WINDOW_OCR.equals(key) && !AutoBooking.FLOATING.equals(key)) return;
        if (AutoBooking.WINDOW_OCR.equals(key) && pages != null) {
            receiptUntil = 0;
            pages.cancel();
        }
        configureEvents();
        updateWatcher();
        if (!DemoMode.enabled(this) && !AutoBooking.anyEnabled(this)) disableSelf();
    }

    private void configureEvents() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        Set<String> packages = new LinkedHashSet<>();
        info.eventTypes = 0;
        if (AutoBooking.enabled(this)) {
            packages.add(PREVIEW_PACKAGE);
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        }
        if (AutoBooking.active(this)) {
            packages.addAll(PaymentPage.PACKAGES);
            info.eventTypes |= PAGE_EVENTS;
            if (AutoBooking.windowOcr(this)) info.eventTypes |= AccessibilityEvent.TYPE_VIEW_CLICKED;
        }
        if (AutoBooking.floating(this)) {
            packages.addAll(FloatingBill.PACKAGES);
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        }
        info.packageNames = packages.toArray(new String[0]);
        setServiceInfo(info);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        long age = SystemClock.uptimeMillis() - event.getEventTime();
        if (age < 0 || age > 3000) return;
        String pkg = event.getPackageName().toString();
        if (floating != null && overlay == null && FloatingBill.PACKAGES.contains(pkg)) {
            if (event.isPassword()) floating.pause();
            else {
                floating.resume();
                floating.changed();
            }
        }
        if (floating != null && floating.busy()) return;
        if (!PREVIEW_PACKAGE.equals(pkg)) {
            if (pages == null || prompt != null || booking != null || !PaymentPage.PACKAGES.contains(pkg)
                    || !pagesReady()) return;
            int type = event.getEventType();
            boolean capture = AutoBooking.windowOcr(this);
            boolean click = type == AccessibilityEvent.TYPE_VIEW_CLICKED;
            if ((type & PAGE_EVENTS) == 0 && !(click && capture)) return;
            if (event.isPassword()) {
                receiptUntil = 0;
                pages.cancel();
                return;
            }
            boolean title = capture && detailTitle(pkg, event);
            if (capture && PaymentPage.TAOBAO.equals(pkg) && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && TextUtils.equals("com.taobao.themis.container.app.TMSActivity", event.getClassName())) {
                title |= pages.fromFlashList(event.getWindowId());
            }
            pages.changed(pkg, event.getWindowId(), title, click || type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                    || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
            return;
        }
        // HyperOS previews carry no consent to read either a window or an image.
        if (observer == null || (overlay != null && overlay != Overlay.SCREENSHOT)
                || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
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

    // A WeChat receipt click precedes two state changes into a blank WebView.
    // Retain only a deadline, never the clicked text, merchant or amount.
    private boolean detailTitle(String pkg, AccessibilityEvent event) {
        long now = SystemClock.uptimeMillis();
        if (!PaymentPage.WECHAT.equals(pkg) || now >= receiptUntil) receiptUntil = 0;
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            clicks++;
            receiptUntil = 0;
            if (PaymentPage.WECHAT.equals(pkg)
                    && WindowCaptureGate.receipt(event.getText(), event.getContentDescription())) {
                receipts++;
                receiptUntil = now + 2_500;
            }
            return false;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && TextUtils.equals("com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI", event.getClassName())) {
            webViews++;
            if (receiptUntil != 0) return true;
        }
        if (WindowCaptureGate.title(pkg, event.getContentDescription())) return true;
        for (CharSequence part : event.getText()) if (WindowCaptureGate.title(pkg, part)) return true;
        return false;
    }

    boolean ready() {
        return AutoBooking.enabled(this) && AutoBooking.hasImages(this) && unlocked();
    }

    boolean pagesReady() {
        return AutoBooking.active(this) && unlocked();
    }

    boolean floatingReady() {
        return AutoBooking.floating(this) && unlocked();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (floating != null) floating.resize();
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
        boolean hadPages = pages != null, hadObserver = observer != null, hadBall = floating != null;
        if (!AutoBooking.floating(this)) {
            stopFloating();
            if (overlay == Overlay.FLOATING) dismissOverlays();
        } else {
            if (floating == null) floating = new FloatingBooking(this, background());
            if (overlay == null) floating.resume();
        }
        if (!AutoBooking.active(this)) {
            stopPages();
            if (overlay == Overlay.PAYMENT) dismissOverlays();
        } else if (pages == null) {
            history = new PaymentPageHistory();
            pages = new PaymentPageReader(this, this::offerPage);
        }
        if (!ready()) {
            stopScreenshots();
            if (hadObserver && overlay == Overlay.SCREENSHOT) dismissOverlays();
        } else if (observer == null) {
            startScreenshots();
        }
        if (hadPages != (pages != null) || hadObserver != (observer != null) || hadBall != (floating != null)) notifyStatus();
    }

    private Looper background() {
        if (thread == null) {
            thread = new HandlerThread("AutoBooking");
            thread.start();
        }
        return thread.getLooper();
    }

    private void startScreenshots() {
        try {
            observer = new ScreenshotObserver(getApplicationContext(), new Handler(background()), this::published);
        } catch (SecurityException | IllegalArgumentException denied) {
            stopScreenshots();
        }
    }

    private void offerPage(PaymentPage page) {
        if (pages == null || overlay != null || (floating != null && floating.busy()) || !pagesReady()
                || !history.offer(page, SystemClock.elapsedRealtime())) return;
        startOverlay(Overlay.PAYMENT);
        booking = new AutoBookingOverlay(this, false, this::finishOverlay);
        PaymentPage reviewed;
        try {
            reviewed = booking.preparePage(page);
        } catch (SQLiteException error) {
            booking.close();
            Toast.makeText(this, "暂时无法打开账本，请稍后重试", Toast.LENGTH_LONG).show();
            return;
        }
        prompt = new AutoBookingPrompt(this, reviewed, booking.paymentSummary(), choice -> {
            prompt = null;
            if (choice == AutoBookingPrompt.Choice.DISMISS) booking.close();
            else booking.confirmPage(reviewed, choice == AutoBookingPrompt.Choice.SAVE);
        });
        prompt.show();
        if (prompt != null) pagePrompts++;
    }

    void beginFloatingRead() {
        receiptUntil = 0;
        if (pages != null) pages.cancel();
    }

    void reviewFloating(PaymentPage page) {
        if (floating == null || overlay != null || !floatingReady()) return;
        startOverlay(Overlay.FLOATING);
        // A manual read takes precedence over an automatic prompt for the same payment.
        if (history != null && page.bill.cents > 0) history.offer(page, SystemClock.elapsedRealtime());
        booking = new AutoBookingOverlay(this, false, this::finishOverlay);
        booking.showFloating(page);
    }

    private void startOverlay(Overlay source) {
        overlay = source;
        if (floating != null) floating.pause();
        if (pages != null) pages.cancel();
    }

    private void finishOverlay() {
        overlay = null;
        booking = null;
        prompt = null;
        if (floating != null && floatingReady()) floating.resume();
    }

    private void published(long id, long takenAt) {
        if ((overlay != null && overlay != Overlay.SCREENSHOT) || (floating != null && floating.busy()) || !ready()) return;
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
        if (prompt != null) prompt.dismiss();
        startOverlay(Overlay.SCREENSHOT);
        boolean test = capture == null;
        if (!test) {
            request = capture;
            lastCapture = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            notifyStatus();
        }
        boolean quick = MerchantCorrections.quickEnabled(this);
        prompt = new AutoBookingPrompt(this, test, accepted -> {
            prompt = null;
            if (test || !accepted) {
                finishOverlay();
                return;
            }
            if (!ready()) {
                finishOverlay();
                Toast.makeText(this, "请解锁手机并检查自动记账和照片访问权限", Toast.LENGTH_LONG).show();
                return;
            }
            // A background startActivity can be silently dropped even after a tap on the prompt.
            booking = new AutoBookingOverlay(this, quick, this::finishOverlay);
            booking.show(ScreenshotObserver.imageUri(capture.mediaId()));
        });
        prompt.show();
    }

    private void stopWatching() {
        boolean watching = observer != null || pages != null || floating != null;
        stopFloating();
        stopPages();
        stopScreenshots();
        dismissOverlays();
        if (watching) notifyStatus();
    }

    private void stopFloating() {
        if (floating != null) floating.pause();
        floating = null;
    }

    private void stopPages() {
        receiptUntil = 0;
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
        receiptUntil = 0;
        if (pages != null) pages.cancel();
        dismissOverlays();
        if (floating != null) floating.pause();
    }

    // Confirm only a committed write, without intercepting a tap or taking focus.
    void showSavedNotice(LocalDate date, String kind, long cents, String currency) {
        dismissExpenseNotice();
        if (DemoMode.enabled(this) || !unlocked()) return;
        String message = "已记" + kind + " " + ThemeColors.mask(this, ExchangeRates.format(cents, currency))
                + "  ·  " + (date.equals(LocalDate.now()) ? "今天" : date);
        int unit = Math.round(4 * getResources().getDisplayMetrics().density);
        TextView notice = new TextView(this);
        notice.setText("✓  " + message);
        notice.setTextSize(15);
        notice.setTextColor(ThemeColors.text(this, 0xff155d3b));
        notice.setTypeface(ReferenceAssets.text(this, 600));
        notice.setPadding(5 * unit, 3 * unit, 5 * unit, 3 * unit);
        notice.setElevation(3 * unit);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(8 * unit);
        background.setColor(ThemeColors.surface(this, 0xfff5fff8));
        notice.setBackground(background);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-2, -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = 5 * unit;
        try {
            getSystemService(WindowManager.class).addView(notice, params);
            expenseNotice = notice;
            notice.postDelayed(hideNotice, 2200);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException denied) {
            expenseToast = Toast.makeText(this, message, Toast.LENGTH_SHORT);
            expenseToast.show();
        }
    }

    private void dismissExpenseNotice() {
        if (expenseToast != null) {
            expenseToast.cancel();
            expenseToast = null;
        }
        if (expenseNotice == null) return;
        expenseNotice.removeCallbacks(hideNotice);
        if (expenseNotice.getParent() != null) getSystemService(WindowManager.class).removeViewImmediate(expenseNotice);
        expenseNotice = null;
    }

    private void dismissOverlays() {
        dismissExpenseNotice();
        if (prompt != null) prompt.dismiss();
        if (booking != null) booking.close();
    }

    private void disconnect() {
        stopWatching();
        if (connected.get() == this) {
            connected.clear();
            unregisterReceiver(screen);
            AutoBooking.servicePreferences(this).unregisterOnSharedPreferenceChangeListener(this);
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
