package io.tallygarden.ledger;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Application;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAccessibilityService;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.io.IOException;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Runs the actual service, overlays, SQLite and activity against synthetic Android windows. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "zh-rCN-w390dp-h840dp-420dpi",
        shadows = {AutoBookingServiceTest.Windows.class, AutoBookingServiceTest.ScreenshotOcr.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class AutoBookingServiceTest {
    // Substitute only the native image reader. Run the real worker, parser, prompt and editor.
    @Implements(value = AutoBillOcr.class, isInAndroidSdk = false)
    public static class ScreenshotOcr {
        static AutoBillOcr.Reading reading;
        static Uri image;
        static int calls;

        @Implementation protected static AutoBillOcr.Reading recognize(Context context, Uri uri) throws IOException {
            calls++;
            image = uri;
            if (reading == null) throw new IOException("unreadable");
            return reading;
        }
    }

    @Implements(AccessibilityService.class)
    public static class Windows extends ShadowAccessibilityService {
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        int captures, disabled, reads;
        AccessibilityService.TakeScreenshotCallback pending;

        @Implementation protected AccessibilityServiceInfo getServiceInfo() { return info; }
        @Implementation protected void setServiceInfo(AccessibilityServiceInfo changed) { info = changed; }
        @Implementation protected void disableSelf() { disabled++; }

        @Implementation protected AccessibilityNodeInfo getRootInActiveWindow(int flags) {
            assertEquals(0, flags);
            return super.getRootInActiveWindow();
        }

        @Override @Implementation protected AccessibilityNodeInfo getRootInActiveWindow() {
            reads++;
            return super.getRootInActiveWindow();
        }

        @Implementation protected void takeScreenshotOfWindow(int id, Executor executor,
                                                              AccessibilityService.TakeScreenshotCallback callback) {
            assertEquals(42, id);
            captures++;
            pending = callback;
        }
    }

    private static final String PAYMENT = "账单详情\n青禾茶馆\n支出21.79元\n支付成功\n支付时间\n"
            + "2025-05-06 12:30:01\n付款方式\n余额\n商品说明\n春茶";
    private static final String ORDER = "订单详情\n已完成\n店铺名称\n青禾文具店\n商品总额 ¥45.00\n"
            + "优惠 ¥10.00\n实付金额 ¥35.00\n下单时间 2025-11-07 21:26:09";
    private static final String MISREAD = "订单已送达\n闪购 瑞咖啡(春风广场店) › 商家自配送\n"
            + "共3件\n价格明细 总优惠¥20.2 实付¥29.8\n订单信息";
    private Application app;
    private ServiceController<AutoBookingService> controller;
    private AutoBookingService service;
    private SharedPreferences prefs;
    private Windows windows;
    private Ledger ledger;

    @Before public void setup() {
        ScreenshotOcr.calls = 0;
        ScreenshotOcr.reading = null;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        Shadows.shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(false);
        prefs = AutoBooking.servicePreferences(app);
        controller = Robolectric.buildService(AutoBookingService.class).create();
        service = controller.get();
        windows = Shadow.extract(service);
        ledger = new Ledger(app);
        service.onServiceConnected();
    }

    @After public void tearDown() {
        controller.destroy();
        ledger.close();
        idle(50);
    }

    private static Object field(Object owner, String name) {
        try {
            Field value = owner.getClass().getDeclaredField(name);
            value.setAccessible(true);
            return value.get(owner);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    private void flush(String name, int ms) {
        idle(ms);
        Object feature = field(service, name);
        if (feature != null) {
            Handler worker = (Handler) field(feature, "worker");
            Shadows.shadowOf(worker.getLooper()).idle();
        }
        idle(60);
    }

    private void flag(String key, boolean on) {
        prefs.edit().putBoolean(key, on).apply();
        idle(30);
    }

    private void window(String pkg, String text) {
        AccessibilityWindowInfo window = AccessibilityWindowInfo.obtain();
        Shadows.shadowOf(window).setId(42);
        AccessibilityNodeInfo root = AccessibilityNodeInfo.obtain();
        Shadows.shadowOf(root).setAccessibilityWindowInfo(window);
        root.setPackageName(pkg);
        root.setVisibleToUser(true);
        for (String line : text.split("\n")) {
            AccessibilityNodeInfo child = AccessibilityNodeInfo.obtain();
            child.setPackageName(pkg);
            child.setVisibleToUser(true);
            child.setText(line);
            Shadows.shadowOf(root).addChild(child);
        }
        windows.setRootInActiveWindow(root);
    }

    private void event(String pkg) {
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        event.setPackageName(pkg);
        event.setEventTime(SystemClock.uptimeMillis());
        service.onAccessibilityEvent(event);
        event.recycle();
    }

    private void automatic() {
        flag(AutoBooking.ACTIVE, true);
        window(PaymentPage.ALIPAY, PAYMENT);
        event(PaymentPage.ALIPAY);
        flush("pages", 1400);
        assertNotNull(prompt());
    }

    private AutoBookingPrompt prompt() { return (AutoBookingPrompt) field(service, "prompt"); }
    private AutoBookingOverlay booking() { return (AutoBookingOverlay) field(service, "booking"); }
    private TextView notice() { return (TextView) field(service, "expenseNotice"); }
    private View review() {
        Dialog dialog = (Dialog) field(booking(), "dialog");
        assertTrue(dialog.isShowing());
        return dialog.getWindow().getDecorView();
    }

    private FloatingBall showBall(String pkg, String text) {
        window(pkg, text);
        flag(AutoBooking.FLOATING, true);
        event(pkg);
        flush("floating", 150);
        FloatingBall ball = (FloatingBall) field(field(service, "floating"), "ball");
        assertNotNull(ball.getParent());
        return ball;
    }

    private static View find(View view, String text) {
        if (text.equals(view.getContentDescription()) || (view instanceof TextView
                && text.equals(((TextView) view).getText().toString()))) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), text);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static View click(View view, String label) {
        View button = find(view, label);
        assertNotNull(label, button);
        while (!button.isClickable() && button.getParent() instanceof View) button = (View) button.getParent();
        assertTrue(button.performClick());
        idle(150);
        return button;
    }

    private void enableScreenshots() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        flag(AutoBooking.ENABLED, true);
        assertTrue(AutoBookingService.isWatchingScreenshots());
    }

    // Leave completion queued on the main thread so that cancellation races are deterministic.
    private void publish(long id, String text, boolean restored) throws Exception {
        ScreenshotOcr.reading = text == null ? null : new AutoBillOcr.Reading(text, restored);
        ScreenshotObserver.Listener listener = (ScreenshotObserver.Listener) field(field(service, "observer"), "listener");
        listener.published(id);
        ((Future<?>) field(field(service, "request"), "work")).get(5, TimeUnit.SECONDS);
        assertEquals(ScreenshotObserver.imageUri(id), ScreenshotOcr.image);
    }

    @Test public void screenshotPreviewAndUnrelatedImagesStaySilentButManualTestWorks() throws Exception {
        enableScreenshots();
        AccessibilityEvent preview = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        preview.setPackageName("com.miui.screenshot");
        preview.setClassName("android.widget.RelativeLayout");
        preview.setEventTime(SystemClock.uptimeMillis());
        service.onAccessibilityEvent(preview);
        preview.recycle();
        assertNull(prompt());
        assertEquals(0, ScreenshotOcr.calls);
        publish(51, "本局胜利\n积分 +120\n用时 12:35", false);
        idle(100);
        assertFalse(AutoBookingService.lastCaptureTime().isEmpty());
        assertNull(prompt());
        publish(52, null, false);
        idle(100);
        assertNull(prompt());
        assertNull(booking());
        assertNull(ShadowToast.getTextOfLatestToast());
        AutoBookingService.testPrompt(app);
        click(prompt(), "知道了");
        assertEquals(2, ScreenshotOcr.calls);
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void screenshotReadsOnceAndRequiresAnExplicitChoice() throws Exception {
        enableScreenshots();
        publish(60, ORDER, false);
        assertNull(prompt());
        idle(100);
        assertNotNull(prompt());
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
        click(prompt(), "否");
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
        publish(61, ORDER, false);
        idle(100);
        click(prompt(), "是");
        assertNotNull(find(review(), "商家  青禾文具店"));
        assertTrue(ledger.entries().isEmpty());
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        assertEquals(-3500, ledger.entries().get(0).cents);
        assertEquals(2, ScreenshotOcr.calls);
    }

    @Test public void screenshotLateResultsLoseToNewerImagesLockAndRevocation() throws Exception {
        enableScreenshots();
        publish(70, ORDER, false);
        publish(71, "无关截图", false);
        idle(100);
        assertNull(prompt());
        publish(72, ORDER, false);
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(true);
        idle(100);
        assertNull(prompt());
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(false);
        publish(73, ORDER, false);
        service.onInterrupt();
        idle(100);
        assertNull(prompt());
        publish(74, ORDER, false);
        flag(AutoBooking.ENABLED, false);
        assertNull(prompt());
        assertFalse(AutoBookingService.isWatchingScreenshots());
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void screenshotMerchantOnlyAndJdTotalBothOpenForReview() throws Exception {
        enableScreenshots();
        MerchantCorrections.setQuickEnabled(app, true);
        publish(90, "商户名称：青禾书局", false);
        idle(100);
        click(prompt(), "是");
        assertNotNull(find(review(), "商家  青禾书局"));
        assertNull(field(booking(), "cleanup"));
        booking().close();
        publish(91, "已签收\n自营 京东\n到手¥7.9\n到手¥28.11\n实付款 共减¥11.83 合计¥35.97 >\n全部订单信息", false);
        idle(100);
        click(prompt(), "是");
        assertTrue(ledger.entries().isEmpty());
        click(review(), "完成");
        assertEquals(-3597, ledger.entries().get(0).cents);
    }

    @Test public void screenshotNonBillDoesNotHideBallOrDisplaceAPayment() throws Exception {
        enableScreenshots();
        FloatingBall ball = showBall(PaymentPage.ALIPAY, PAYMENT);
        publish(100, "游戏结算\n得分 +120", false);
        idle(100);
        assertNotNull(ball.getParent());
        assertNull(prompt());
        automatic();
        AutoBookingPrompt payment = prompt();
        ((ScreenshotObserver.Listener) field(field(service, "observer"), "listener")).published(101);
        assertSame(payment, prompt());
        assertEquals(1, ScreenshotOcr.calls);
        click(payment, "忽略");
    }

    @Test public void screenshotQuickSaveRequiresConfirmationAndUncorrectedAmount() throws Exception {
        enableScreenshots();
        String shop = "青禾小馆";
        String text = "商户名称：" + shop + "\n实付 ¥18.50";
        long account = ledger.accounts().get(0).id;
        for (int i = 0; i < 2; i++) {
            ledger.saveTransaction(new Ledger.Entry(0, -100, account, 0, LocalDate.now(), "餐饮", shop), shop, "");
        }
        MerchantCorrections.update(ledger, shop, "drink", account);
        MerchantCorrections.setQuickEnabled(app, true);
        publish(80, text, true);
        idle(100);
        click(prompt(), "是");
        assertNotNull(review());
        booking().close();
        publish(81, text, false);
        idle(100);
        assertEquals(2, ledger.entries().size());
        click(prompt(), "是");
        assertNull(booking());
        assertEquals(3, ledger.entries().size());
        assertEquals(1, ledger.entries().stream().filter(e -> e.cents == -1850).count());
    }

    @Test public void screenshotLegacyPermissionNeedsFreshOptIn() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        flag("enabled", true);
        assertFalse(AutoBooking.enabled(app));
        assertFalse(AutoBookingService.isWatchingScreenshots());
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            View modal = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertNotNull(find(modal, "继续使用截屏自动记账？"));
            assertFalse(AutoBooking.enabled(app));
            click(modal, "同意并开启");
            assertTrue(AutoBookingService.isWatchingScreenshots());
            assertFalse(AutoBooking.takeLegacyScreenshotSetting(app));
        }
    }

    @Test public void screenshotDecliningUpgradeLeavesRecognitionOff() {
        flag("enabled", true);
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            click(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "暂不开启");
            assertFalse(AutoBooking.enabled(app));
            assertFalse(AutoBooking.takeLegacyScreenshotSetting(app));
        }
    }

    @Test public void confirmCommitsExactlyOnceAndSurvivesReopen() {
        automatic();
        assertTrue(ledger.entries().isEmpty());
        assertNotNull(find(prompt(), "2025-05-06  ·  其他  ·  日常账户"));
        View button = click(prompt(), "记账");
        button.performClick();
        event(PaymentPage.ALIPAY);
        flush("pages", 1500);
        assertNull(prompt());
        assertNull(booking());
        assertTrue(notice().getText().toString().contains("2025-05-06"));
        assertTrue(notice().getText().toString().contains("21.79"));
        try (Ledger reopened = new Ledger(app)) {
            List<Ledger.Entry> entries = reopened.entries();
            assertEquals(1, entries.size());
            Ledger.Entry saved = entries.get(0);
            assertEquals(-2179, saved.cents);
            assertEquals("支付宝", saved.appName);
            assertEquals("青禾茶馆 · 春茶", saved.note);
            assertEquals("12:30:01", saved.time.toString());
            assertEquals(LocalDate.of(2025, 5, 6), saved.date);
            assertEquals(saved.date, AutoBooking.takeRecordedDay(app));
            assertNull(AutoBooking.takeRecordedDay(app));
        }
    }

    @Test public void editWaitsForDoneAndReviewSavesSameFields() {
        automatic();
        click(prompt(), "修改");
        assertTrue(ledger.entries().isEmpty());
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        assertEquals(-2179, ledger.entries().get(0).cents);
        assertEquals(LocalDate.of(2025, 5, 6), AutoBooking.takeRecordedDay(app));
        assertNotNull(notice());
    }

    private ScreenshotReviewDialog reviewDialog() {
        return (ScreenshotReviewDialog) field(booking(), "dialog");
    }

    private void swipe(float start, float travel, float vertical, int endAction) {
        idle(350);
        ScreenshotReviewDialog dialog = reviewDialog();
        View root = review();
        assertTrue(root.getWidth() > 0);
        long now = SystemClock.uptimeMillis();
        int[] actions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, endAction};
        for (int i = 0; i < actions.length; ++i) {
            MotionEvent e = MotionEvent.obtain(now, now + 140L * i, actions[i],
                    root.getWidth() * (start + i * travel / 2),
                    root.getHeight() * (.58f + i * vertical / 2), 0);
            dialog.dispatchTouchEvent(e);
            e.recycle();
        }
        idle(400);
    }

    @Test public void leftEdgeCancelsEditedPaymentWithoutSaving() {
        automatic();
        click(prompt(), "修改");
        swipe(.01f, .42f, 0, MotionEvent.ACTION_UP);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
        assertNull(notice());
    }

    @Test public void leftEdgeFromInsetWithInitialDriftWorksOverFloatingKeypad() {
        showBall(FloatingBill.JD, ORDER).performClick();
        flush("floating", 150);
        idle(350);
        ScreenshotReviewDialog dialog = reviewDialog();
        View root = review();
        float density = root.getResources().getDisplayMetrics().density;
        float slop = android.view.ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
        float x = Math.min(root.getWidth() * .1f, density * 33);
        float y = root.getHeight() * .84f;
        long start = SystemClock.uptimeMillis();
        int[] actions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP};
        float[] xs = {x, x + slop, x + root.getWidth() * .2f, x + root.getWidth() * .34f};
        for (int i = 0; i < actions.length; i++) {
            MotionEvent event = MotionEvent.obtain(start, start + i * 45L, actions[i], xs[i], y + (i == 0 ? 0 : slop * 1.1f), 0);
            dialog.dispatchTouchEvent(event);
            event.recycle();
        }
        idle(400);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void shortFastLeftSwipeWithoutIntermediateMoveClosesMenuThenSheet() throws Exception {
        automatic();
        click(prompt(), "修改");
        openMenu();
        ScreenshotReviewDialog dialog = reviewDialog();
        View root = review();
        for (int pass = 0; pass < 2; pass++) {
            long start = SystemClock.uptimeMillis();
            for (int i = 0; i < 2; i++) {
                MotionEvent event = MotionEvent.obtain(start, start + i * 96L,
                        i == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP,
                        root.getWidth() * (.01f + .28f * i), root.getHeight() * .65f, 0);
                dialog.dispatchTouchEvent(event);
                event.recycle();
            }
            idle(400);
            assertNull(field(dialog, "menu"));
            assertEquals(pass == 0, dialog.isShowing());
            assertTrue(ledger.entries().isEmpty());
        }
    }

    @Test public void rightEdgeCancelsFloatingReviewEvenWithPreviewsOff() {
        ThemeColors.settings(app).edit().putBoolean(ReplicaSettings.PREDICTIVE_BACK, false).apply();
        showBall(FloatingBill.JD, ORDER).performClick();
        flush("floating", 150);
        swipe(.99f, -.4f, 0, MotionEvent.ACTION_UP);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void cancelledShortVerticalAndInteriorGesturesKeepDraft() {
        showBall(FloatingBill.JD, ORDER).performClick();
        flush("floating", 150);
        swipe(.01f, .54f, 0, MotionEvent.ACTION_CANCEL);
        swipe(.99f, -.09f, 0, MotionEvent.ACTION_UP);
        swipe(.01f, .05f, -.21f, MotionEvent.ACTION_UP);
        swipe(.25f, .48f, 0, MotionEvent.ACTION_UP);
        assertEquals(0, ((View) field(reviewDialog(), "sheet")).getTranslationY(), .1f);
        click(review(), "完成");
        assertEquals(-3500, ledger.entries().get(0).cents);
    }

    @Test public void systemBackFullyRevealsUnderlyingWindowAndIsReversible() {
        automatic();
        click(prompt(), "修改");
        idle(350);
        ScreenshotReviewDialog dialog = reviewDialog();
        View sheet = (View) field(dialog, "sheet");
        assertTrue(sheet.getHeight() > 0);
        OnBackAnimationCallback back = (OnBackAnimationCallback) field(dialog, "back");
        back.onBackStarted(new BackEvent(1, 500, 0f, BackEvent.EDGE_LEFT));
        back.onBackProgressed(new BackEvent(430, 500, .75f, BackEvent.EDGE_LEFT));
        assertEquals(sheet.getHeight(), sheet.getTranslationY(), .1f);
        back.onBackCancelled();
        idle(350);
        assertEquals(0, sheet.getTranslationY(), .1f);
        assertTrue(dialog.isShowing());
        back.onBackInvoked();
        idle(350);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
    }

    private void openMenu() throws Exception {
        click(review(), "选择商家");
        ((Future<?>) field(booking(), "merchantWork")).get(5, TimeUnit.SECONDS);
        idle(160);
        assertNotNull(field(reviewDialog(), "menu"));
    }

    private void typeMerchant(String name) throws Exception {
        openMenu();
        click(review(), "手动修改");
        Dialog child = (Dialog) field(booking(), "child");
        android.widget.EditText input = (android.widget.EditText) child.getCurrentFocus();
        assertNotNull(input);
        input.setText(name);
        click(child.getWindow().getDecorView(), "完成");
        assertNotNull(find(review(), "商家  " + name));
    }

    @Test public void learnsShortBrandFromFloatingSelectionAndAppliesBeforePaymentPrompt() throws Exception {
        String raw = "瑞咖啡(春风广场店)";
        showBall(PaymentPage.TAOBAO, MISREAD).performClick();
        flush("floating", 180);
        assertNotNull(find(review(), "商家  " + raw));
        openMenu();
        assertNotNull(find(review(), "瑞幸咖啡(春风广场店)"));
        click(review(), "瑞幸咖啡");
        assertTrue(MerchantNames.list(ledger).isEmpty());
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        try (Ledger reopened = new Ledger(app)) {
            assertEquals("瑞幸咖啡", MerchantNames.lookup(reopened.getReadableDatabase(), " 瑞 咖啡 （春风广场店）"));
            assertEquals("瑞咖啡(北门店)", MerchantNames.lookup(reopened.getReadableDatabase(), "瑞咖啡(北门店)"));
        }
        MerchantCorrections.update(ledger, "瑞幸咖啡", "drink", ledger.accounts().get(0).id);
        flag(AutoBooking.ACTIVE, true);
        window(PaymentPage.TAOBAO, MISREAD.replace("29.8", "12.9"));
        event(PaymentPage.TAOBAO);
        flush("pages", 1500);
        assertNotNull(prompt());
        assertNotNull(find(prompt(), "瑞幸咖啡"));
        assertNull(find(prompt(), raw));
        click(prompt(), "记账");
        assertEquals(2, ledger.entries().size());
        Ledger.Entry saved = ledger.entries().stream().filter(e -> e.cents == -1290).findFirst().get();
        assertEquals("瑞幸咖啡", saved.note);
        assertEquals("咖啡饮品", saved.category);
        assertEquals(1, MerchantNames.list(ledger).size());
    }

    @Test public void manualTypoEditLearnsOnlyOnSuccessfulSaveAndCanBeRevised() throws Exception {
        String source = PAYMENT.replace("青禾茶馆", "瑞咖啡");
        flag(AutoBooking.ACTIVE, true);
        window(PaymentPage.ALIPAY, source);
        event(PaymentPage.ALIPAY);
        flush("pages", 1500);
        click(prompt(), "修改");
        typeMerchant("瑞幸咖啡");
        assertTrue(MerchantNames.list(ledger).isEmpty());
        ledger.getWritableDatabase().execSQL("CREATE TRIGGER fail_rule BEFORE INSERT ON ledger_extras "
                + "WHEN NEW.key GLOB 'merchant.*' BEGIN SELECT RAISE(ABORT,'simulated failure'); END");
        click(review(), "完成");
        assertTrue(ledger.entries().isEmpty());
        assertTrue(MerchantNames.list(ledger).isEmpty());
        ledger.getWritableDatabase().execSQL("DROP TRIGGER fail_rule");
        click(review(), "完成");
        assertEquals("瑞幸咖啡", MerchantNames.lookup(ledger.getReadableDatabase(), "瑞咖啡"));
        assertEquals(ReferenceAssets.merchantNote("瑞幸咖啡", "春茶"), ledger.entries().get(0).note);
        // The next payment should be opened manually. An automatic prompt hides the ball.
        flag(AutoBooking.ACTIVE, false);
        showBall(PaymentPage.ALIPAY, source.replace("21.79", "11.98")).performClick();
        flush("floating", 180);
        assertNotNull(find(review(), "商家  瑞幸咖啡"));
        assertNotNull(find(review(), "支付宝  ·  已修正店名"));
        typeMerchant("瑞幸咖啡店");
        click(review(), "完成");
        assertEquals("瑞幸咖啡店", MerchantNames.lookup(ledger.getReadableDatabase(), "瑞咖啡"));
        assertEquals("瑞幸咖啡", MerchantNames.lookup(ledger.getReadableDatabase(), "瑞幸咖啡"));
        assertEquals(1, MerchantNames.list(ledger).size());
    }

    @Test public void cancellingClearingAndDisablingDoNotCreateOrRewriteCorrections() throws Exception {
        showBall(PaymentPage.TAOBAO, MISREAD).performClick();
        flush("floating", 180);
        typeMerchant("瑞幸咖啡");
        swipe(.01f, .43f, 0, MotionEvent.ACTION_UP);
        assertTrue(ledger.entries().isEmpty());
        assertTrue(MerchantNames.list(ledger).isEmpty());
        MerchantNames.put(ledger.getWritableDatabase(), new MerchantNames.Change("瑞咖啡(春风广场店)", "瑞幸咖啡"));
        MerchantCorrections.setEnabled(app, false);
        showBall(PaymentPage.TAOBAO, MISREAD).performClick();
        flush("floating", 180);
        assertNotNull(find(review(), "商家  瑞咖啡(春风广场店)"));
        typeMerchant("改名测试");
        click(review(), "完成");
        assertEquals("瑞幸咖啡", MerchantNames.list(ledger).get(0).target);
        MerchantCorrections.setEnabled(app, true);
        showBall(PaymentPage.TAOBAO, MISREAD).performClick();
        flush("floating", 180);
        assertNotNull(find(review(), "商家  瑞幸咖啡"));
        openMenu();
        click(review(), "清空商家");
        click(review(), "完成");
        assertEquals("瑞幸咖啡", MerchantNames.list(ledger).get(0).target);
        MerchantCorrections.clear(ledger);
        assertTrue(MerchantNames.list(ledger).isEmpty());
        assertEquals(2, ledger.entries().size());
    }

    @Test public void restoringOriginalSpellingUndoesCorrectionAndAgainStartsWithNoSource() throws Exception {
        String original = "瑞咖啡(春风广场店)";
        MerchantNames.put(ledger.getWritableDatabase(), new MerchantNames.Change(original, "瑞幸咖啡"));
        showBall(PaymentPage.TAOBAO, MISREAD).performClick();
        flush("floating", 180);
        openMenu();
        click(review(), original);
        assertNotNull(find(review(), "淘宝闪购  ·  保存后取消纠错"));
        click(review(), "再记");
        assertTrue(MerchantNames.list(ledger).isEmpty());
        assertNull(((TransactionEditor) field(booking(), "editor")).merchantReading());
        assertEquals(original, ledger.entries().get(0).note);
        assertEquals(1, ledger.entries().size());
        booking().close();
    }

    @Test public void correctedPromptPreservesProductEvenIfItEqualsCorrectedMerchant() {
        MerchantNames.put(ledger.getWritableDatabase(), new MerchantNames.Change("青禾茶馆", "春茶"));
        automatic();
        assertNotNull(find(prompt(), "春茶"));
        click(prompt(), "记账");
        Ledger.Entry saved = ledger.entries().get(0);
        ReceiptPresentation receipt = ReceiptPresentation.from(app, saved, LedgerBackup.retainedTransactions(ledger.extras()));
        assertEquals("春茶", receipt.merchant);
        assertEquals("春茶", receipt.remark);
    }

    @Test public void flashOrderShopAndBrandCanBeChosenAndSaved() throws Exception {
        String order = "订单已送达\n实付满15即可计入任务进度\n闪购 瑞幸咖啡（春风广场店） › 商家自配送"
                + "\n共3件\n价格明细 总优惠¥20.2 实付¥29.8\n订单信息";
        showBall(PaymentPage.TAOBAO, order).performClick();
        flush("floating", 180);
        assertEquals(0, windows.captures);
        assertNotNull(find(review(), "商家  瑞幸咖啡(春风广场店)"));
        openMenu();
        assertNotNull(find(review(), "瑞幸咖啡(春风广场店)"));
        click(review(), "瑞幸咖啡");
        assertNotNull(find(review(), "商家  瑞幸咖啡"));
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        Ledger.Entry entry = ledger.entries().get(0);
        assertEquals("瑞幸咖啡", entry.note);
        assertEquals(-2980, entry.cents);
    }

    @Test public void flashOrderPaidPriceSurvivesPromptAndConfirmation() {
        flag(AutoBooking.ACTIVE, true);
        window(PaymentPage.TAOBAO, "订单已送达\n感谢你对淘宝闪购的信任\n其他服务 坏单包退，号码保护 >\n"
                + "闪购 小果Fresh·水果·果切(南门店) ›\nx1\n价格明细 总优惠¥24 实付款¥17.4\n订单信息");
        event(PaymentPage.TAOBAO);
        flush("pages", 1400);
        assertNotNull(prompt());
        assertNotNull(find(prompt(), "小果Fresh·水果·果切(南门店)"));
        click(prompt(), "记账");
        assertEquals(1, ledger.entries().size());
        assertEquals(-1740, ledger.entries().get(0).cents);
        assertEquals("小果Fresh·水果·果切(南门店)", ledger.entries().get(0).note);
    }

    @Test public void menuUsesPageChoicesAndBackDismissesOnlyTheMenu() throws Exception {
        String order = "订单详情\n已完成\n南城小厨 ›\n草木茶坊 ›\n商品名称：春茶\n实付金额 ¥18.80";
        showBall(FloatingBill.PDD, order).performClick();
        flush("floating", 200);
        assertEquals(0, windows.captures);
        assertNotNull(find(review(), "选择商家  ·  2 个候选"));
        openMenu();
        assertNotNull(find(review(), "当前页面"));
        assertNotNull(find(review(), "草木茶坊"));
        ((OnBackInvokedCallback) field(reviewDialog(), "back")).onBackInvoked();
        idle(220);
        assertNull(field(reviewDialog(), "menu"));
        openMenu();
        swipe(.99f, -.5f, 0, MotionEvent.ACTION_UP);
        assertNull(field(reviewDialog(), "menu"));
        openMenu();
        click(review(), "南城小厨");
        assertNotNull(find(review(), "商家  南城小厨"));
        assertTrue(ledger.entries().isEmpty());
        click(review(), "完成");
        assertEquals(-1880, ledger.entries().get(0).cents);
        assertEquals(ReferenceAssets.merchantNote("南城小厨", "春茶"), ledger.entries().get(0).note);
    }

    @Test public void menuPrioritizesSamePlatformSkipsFreeTextAndAppliesRememberedCategory() throws Exception {
        long account = ledger.accounts().get(0).id;
        ledger.bookInCurrency("CNY", -1200, account, LocalDate.now(), "其他", "", "仅备注咖啡店", "支付宝", "alipay");
        ledger.bookInCurrency("CNY", -1000, account, LocalDate.now(), "其他", "另一家商店", "", "淘宝", "taobao");
        ledger.bookInCurrency("CNY", -500, account, LocalDate.now().minusDays(1), "其他", "常去茶馆", "", "支付宝", "alipay");
        ledger.bookInCurrency("CNY", -300, account, LocalDate.now().minusDays(2), "其他", "常 去 茶 馆", "", "支付宝", "alipay");
        MerchantCorrections.update(ledger, "常去茶馆", "drink", account);
        flag(AutoBooking.ACTIVE, true);
        window(PaymentPage.ALIPAY, PAYMENT.replace("青禾茶馆\n", ""));
        event(PaymentPage.ALIPAY);
        flush("pages", 1400);
        click(prompt(), "修改");
        openMenu();
        assertNotNull(find(review(), "最近使用"));
        View first = find(review(), "常去茶馆");
        assertTrue(first.getTop() < find(review(), "另一家商店").getTop());
        assertNull(find(review(), "常 去 茶 馆"));
        assertNull(find(review(), "仅备注咖啡店"));
        click(review(), "常去茶馆");
        assertNotNull(find(review(), "商家  常去茶馆"));
        assertEquals(4, ledger.entries().size());
        click(review(), "完成");
        assertEquals(5, ledger.entries().size());
        Ledger.Entry entry = ledger.entries().stream().filter(e -> e.cents == -2179).findFirst().get();
        assertEquals("咖啡饮品", entry.category);
        assertEquals(ReferenceAssets.merchantNote("常去茶馆", "春茶"), entry.note);
    }

    @Test public void extraDescriptionNeverChangesAmountAndAgainDropsOldSuggestions() throws Exception {
        FloatingBall ball = showBall(FloatingBill.JD, "订单详情\n商品信息\n实付 ¥15.00");
        AccessibilityNodeInfo link = AccessibilityNodeInfo.obtain();
        link.setPackageName(FloatingBill.JD);
        link.setVisibleToUser(true);
        link.setText("进店");
        link.setContentDescription("青禾茶馆 >\n实付 ¥700.00");
        Shadows.shadowOf(service.getRootInActiveWindow()).addChild(link);
        ball.performClick();
        flush("floating", 180);
        assertEquals(0, windows.captures);
        openMenu();
        click(review(), "青禾茶馆");
        click(review(), "再记");
        assertEquals(-1500, ledger.entries().get(0).cents);
        assertNotNull(find(review(), "选择或填写商家"));
        openMenu();
        assertNull(find(review(), "当前页面"));
        assertNotNull(find(review(), "最近使用"));
    }

    @Test public void fallbackAfterFailedImagePreservesNamesEvenWithoutPrice() throws Exception {
        showBall(FloatingBill.PDD, "订单详情\n青禾小厨 >").performClick();
        flush("floating", 180);
        assertEquals(1, windows.captures);
        windows.pending.onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW);
        flush("floating", 180);
        openMenu();
        click(review(), "青禾小厨");
        assertNotNull(find(review(), "商家  青禾小厨"));
        openMenu();
        click(review(), "清空商家");
        assertNotNull(find(review(), "选择商家  ·  1 个候选"));
        click(review(), "完成");
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void merchantOnlyTimeoutDoesNotLoseAmountOrAcceptLateImage() throws Exception {
        showBall(FloatingBill.JD, "订单详情\n已完成\n实付款 ¥22.00").performClick();
        flush("floating", 120);
        assertEquals(1, windows.captures);
        idle(1900);
        openMenu();
        assertNotNull(find(review(), "暂无候选商家，可以手动填写"));
        click(review(), "手动填写");
        Dialog child = (Dialog) field(booking(), "child");
        assertTrue(child.isShowing());
        child.cancel();
        idle(160);
        windows.pending.onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW);
        flush("floating", 160);
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        assertEquals(-2200, ledger.entries().get(0).cents);
    }

    @Test public void confirmationRespectsRememberedDefaultsAndHiddenAmounts() {
        ledger.saveAccount(0, "随身零钱", 10000);
        long account = ledger.accounts().get(1).id;
        MerchantCorrections.update(ledger, "青禾茶馆", "drink", account);
        ThemeColors.settings(app).edit().putBoolean(ReplicaSettings.HIDE_AMOUNTS, true).apply();
        automatic();
        assertNotNull(find(prompt(), "2025-05-06  ·  咖啡饮品  ·  随身零钱"));
        assertNull(find(prompt(), "支出 " + ExchangeRates.format(2179, "CNY")));
        click(prompt(), "记账");
        assertFalse(notice().getText().toString().contains("21.79"));
        assertEquals("咖啡饮品", ledger.entries().get(0).category);
        assertEquals(account, ledger.entries().get(0).account);
    }

    @Test public void confirmationWhenLedgerKeepsFocusRefreshesWithoutReopening() {
        ledger.saveAccount(0, "零钱", 2000);
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity host = activity.get();
            activity.windowFocusChanged(true);
            assertTrue(((List<?>) field(host, "entries")).isEmpty());
            automatic();
            click(prompt(), "记账");
            assertEquals(1, ((List<?>) field(host, "entries")).size());
            assertEquals(LocalDate.of(2025, 5, 6), field(host, "overviewDay"));
            assertNull(AutoBooking.takeRecordedDay(app));
        }
    }

    @Test public void ignoredTimedOutOrCancelledDraftCannotCommit() {
        automatic();
        click(prompt(), "忽略");
        idle(121000);
        automatic();
        idle(12000);
        assertNull(prompt());
        idle(121000);
        automatic();
        click(prompt(), "修改");
        booking().close();
        assertTrue(ledger.entries().isEmpty());
        assertNull(AutoBooking.takeRecordedDay(app));
        assertNull(notice());
    }

    @Test public void databaseFailureKeepsFormAndNeverClaimsSuccess() {
        ledger.getWritableDatabase().execSQL("CREATE TRIGGER reject_insert BEFORE INSERT ON entries "
                + "BEGIN SELECT RAISE(ABORT,'simulated failure'); END");
        automatic();
        click(prompt(), "记账");
        assertNotNull(review());
        assertNull(notice());
        assertNull(AutoBooking.takeRecordedDay(app));
        assertTrue(ledger.entries().isEmpty());
        ledger.getWritableDatabase().execSQL("DROP TRIGGER reject_insert");
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
    }

    @Test public void coldLaunchAndResumeRefreshOverviewAndCalendar() {
        automatic();
        click(prompt(), "记账");
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity host = activity.get();
            LocalDate day = LocalDate.of(2025, 5, 6);
            assertEquals(day, field(host, "overviewDay"));
            assertEquals(day, field(host, "selectedDay"));
            assertEquals(YearMonth.from(day), field(host, "month"));
            assertEquals(1, ((List<?>) field(host, "entries")).size());
            activity.pause();
            window(PaymentPage.ALIPAY, PAYMENT.replace("2025-05-06", "2025-07-01").replace("21.79", "90.12"));
            event(PaymentPage.ALIPAY);
            flush("pages", 1500);
            click(prompt(), "记账");
            activity.resume();
            assertEquals(2, ((List<?>) field(host, "entries")).size());
            assertEquals(LocalDate.of(2025, 7, 1), field(host, "overviewDay"));
            assertEquals(YearMonth.of(2025, 7), field(host, "month"));
        }
    }

    @Test public void floatingAloneNoPhotosNoBackgroundReadTapAndSave() {
        assertFalse(AutoBooking.anyEnabled(app));
        FloatingBall ball = showBall(FloatingBill.JD, ORDER);
        assertEquals(FloatingBill.PACKAGES, Arrays.asList(windows.info.packageNames));
        assertFalse(AutoBookingService.isWatchingPages());
        assertFalse(AutoBooking.hasImages(app));
        assertEquals("监听中", AutoBooking.status(app));
        assertEquals(0, windows.reads);
        assertEquals(0, windows.captures);
        ball.performClick();
        ball.performClick();
        flush("floating", 150);
        assertNull(ball.getParent());
        assertNull(prompt());
        assertNotNull(review());
        assertTrue(ledger.entries().isEmpty());
        assertEquals(0, windows.captures);
        click(review(), "完成");
        assertEquals(1, ledger.entries().size());
        Ledger.Entry saved = ledger.entries().get(0);
        assertEquals("京东", saved.appName);
        assertEquals("购物", saved.category);
        assertEquals(-3500, saved.cents);
        assertEquals("2025-11-07", saved.date.toString());
        flush("floating", 200);
        assertNotNull(ball.getParent());
        window("another.app", "unrelated");
        flush("floating", 600);
        assertNull(ball.getParent());
        flag(AutoBooking.FLOATING, false);
        assertFalse(AutoBookingService.isWatching());
        assertEquals(1, windows.disabled);
    }

    @Test public void jdFloatingReadsGroupedSpokenTotalInALargeOrderWindow() {
        FloatingBall ball = showBall(FloatingBill.JD, "完成\n已签收\n店铺名称 青禾文具店\n全部订单信息");
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        for (int i = 0; i < 330; i++) {
            AccessibilityNodeInfo spacer = AccessibilityNodeInfo.obtain();
            spacer.setPackageName(FloatingBill.JD);
            Shadows.shadowOf(root).addChild(spacer);
        }
        AccessibilityNodeInfo summary = AccessibilityNodeInfo.obtain();
        summary.setVisibleToUser(true);
        summary.setPackageName(FloatingBill.JD);
        summary.setText("实付款");
        summary.setContentDescription("共减￥11.83，合计￥35.97");
        Shadows.shadowOf(root).addChild(summary);
        ball.performClick();
        flush("floating", 200);
        assertEquals(0, windows.captures);
        assertTrue(ledger.entries().isEmpty());
        click(review(), "完成");
        assertEquals("京东", ledger.entries().get(0).appName);
        assertEquals(-3597, ledger.entries().get(0).cents);
    }

    @Test public void staleWindowAndRevokedOptionDiscardLateImage() {
        FloatingBall ball = showBall(FloatingBill.PDD, "订单详情");
        ball.performClick();
        flush("floating", 100);
        assertEquals(1, windows.captures);
        window("another.app", "outside");
        windows.pending.onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW);
        flush("floating", 150);
        assertNull(booking());
        assertNull(ball.getParent());
        ball = showBall(FloatingBill.PDD, "订单详情");
        ball.performClick();
        flush("floating", 100);
        assertEquals(2, windows.captures);
        flag(AutoBooking.FLOATING, false);
        windows.pending.onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW);
        idle(200);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void protectedPageFallsBackToManualReviewAndLockClosesIt() {
        FloatingBall ball = showBall(FloatingBill.PDD, "订单详情");
        ball.performClick();
        flush("floating", 100);
        windows.pending.onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW);
        flush("floating", 120);
        click(review(), "完成");
        assertTrue(ledger.entries().isEmpty());
        assertNotNull(booking());
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        idle(100);
        assertFalse(AutoBookingService.isWatching());
        assertNull(booking());
        assertNull(ball.getParent());
    }

    @Test public void loginAndPasswordFieldsNeverTriggerImageRead() {
        FloatingBall ball = showBall(PaymentPage.ALIPAY, "登录\n输入验证码\n支付金额 ¥98.00");
        ball.performClick();
        flush("floating", 120);
        assertEquals(0, windows.captures);
        click(review(), "完成");
        assertTrue(ledger.entries().isEmpty());
        booking().close();
        ball = showBall(FloatingBill.JD, ORDER);
        AccessibilityNodeInfo password = AccessibilityNodeInfo.obtain();
        password.setPassword(true);
        Shadows.shadowOf(service.getRootInActiveWindow()).addChild(password);
        ball.performClick();
        flush("floating", 120);
        assertEquals(0, windows.captures);
        click(review(), "完成");
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void presentationModeClosesBallAndResumesWithSameOptIn() {
        FloatingBall ball = showBall(FloatingBill.JD, ORDER);
        DemoMode.prepare(app);
        DemoMode.setEnabled(app, true);
        AutoBookingService.onDemoModeChanged();
        assertNull(ball.getParent());
        assertFalse(AutoBookingService.isWatching());
        assertFalse(AutoBooking.floating(app));
        assertTrue(prefs.getBoolean(AutoBooking.FLOATING, false));
        DemoMode.setEnabled(app, false);
        AutoBookingService.onDemoModeChanged();
        flush("floating", 150);
        assertTrue(AutoBookingService.isWatchingFloating());
        assertEquals(0, windows.disabled);
        assertTrue(ledger.entries().isEmpty());
    }

    @Test public void automaticPromptAndBallNeverOverlap() {
        FloatingBall ball = showBall(PaymentPage.ALIPAY, PAYMENT);
        automatic();
        assertNull(ball.getParent());
        click(prompt(), "忽略");
        flush("floating", 200);
        assertNotNull(ball.getParent());
        flag(AutoBooking.ACTIVE, false);
        assertTrue(AutoBookingService.isWatchingFloating());
        ball.performClick();
        flush("floating", 120);
        assertNotNull(review());
        flag(AutoBooking.FLOATING, false);
        assertNull(booking());
        assertTrue(ledger.entries().isEmpty());
    }

    private static void gesture(View ball, int action, int x, int y) {
        MotionEvent touch = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, x, y, 0);
        ball.onTouchEvent(touch);
        touch.recycle();
    }

    @Test public void edgeDragNarrowsWindowAndFirstTapOnlyExpands() {
        FloatingBall ball = showBall(FloatingBill.JD, ORDER);
        WindowManager.LayoutParams params = (WindowManager.LayoutParams) field(ball, "params");
        int width = params.width;
        assertTrue(params.x > width);
        gesture(ball, MotionEvent.ACTION_DOWN, 10, 200);
        gesture(ball, MotionEvent.ACTION_MOVE, 10, 450);
        gesture(ball, MotionEvent.ACTION_UP, 10, 450);
        assertEquals(width, params.width);
        for (int dx : new int[]{200, -2000}) {
            gesture(ball, MotionEvent.ACTION_DOWN, 10, 200);
            gesture(ball, MotionEvent.ACTION_MOVE, 10 + dx, 200);
            gesture(ball, MotionEvent.ACTION_UP, 10 + dx, 200);
            assertTrue(params.width < width / 2);
            assertEquals("展开记账悬浮球", ball.getContentDescription());
            if (dx < 0) assertEquals(0, params.x);
            ball.performClick();
            flush("floating", 160);
            assertEquals(width, params.width);
            assertNull(booking());
            assertEquals(0, windows.reads);
        }
    }
}
