package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "zh-rCN-w390dp-h840dp-420dpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class BookingMotionTest {
    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    private static Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static View find(View v, String description) {
        if (description.equals(v.getContentDescription())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) v;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View result = find(parent.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void fullPreviewReversesOnEitherSideAndHandsOffToNewWalletAfterLayout() {
        try (ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = activity.get();
            PageHost pages = new PageHost(host);
            host.setContentView(pages);
            FrameLayout previous = new FrameLayout(host), current = new FrameLayout(host);
            pages.show(previous, "wallet", 0, true);
            idle(80);
            pages.show(current, "settings", 1, false);
            idle(500);
            int width = pages.getWidth();
            assertTrue(width > 0);
            for (boolean right : new boolean[]{true, false}) {
                assertTrue(pages.begin("wallet", right));
                pages.seek(.7f);
                idle(20);
                assertEquals(right ? -width : width, current.getTranslationX(), .01f);
                assertEquals(0, previous.getTranslationX(), .01f);
                assertEquals(width, previous.getWidth());
                pages.seek(.12f);
                assertTrue(Math.abs(current.getTranslationX()) < width);
                pages.cancelPreview();
                idle(300);
                assertEquals(1, pages.getChildCount());
                assertSame(current, pages.getChildAt(0));
                assertEquals(0, current.getTranslationX(), .01f);
            }
            assertTrue(pages.begin("wallet", false));
            pages.seek(1);
            FrameLayout fresh = new FrameLayout(host);
            pages.show(fresh, "wallet", -1, true);
            assertSame(pages, previous.getParent());
            assertSame(fresh, pages.getChildAt(0));
            idle(350);
            assertTrue(fresh.isLaidOut());
            assertEquals(1, pages.getChildCount());
            assertSame(fresh, pages.getChildAt(0));
        }
    }

    @Test public void walletReturnsToExactScrollPositionOnFirstDraw() throws Exception {
        try (Ledger ledger = new Ledger(RuntimeEnvironment.getApplication())) {
            for (int i = 0; i < 10; i++) ledger.saveAccount(0, "测试账户" + i, 12000);
        }
        try (ActivityController<MainActivity> ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity host = ctrl.get();
            Method select = MainActivity.class.getDeclaredMethod("selectTab", int.class);
            select.setAccessible(true);
            select.invoke(host, 3);
            idle(800);
            ScrollView wallet = (ScrollView) field(host, "scroll");
            wallet.scrollTo(0, 420);
            idle(80);
            int position = wallet.getScrollY();
            assertTrue(position > 0);
            View settings = find(wallet, "设置");
            assertNotNull(settings);
            settings.performClick();
            idle(600);
            OnBackAnimationCallback back = (OnBackAnimationCallback) field(host, "backCallback");
            back.onBackStarted(new BackEvent(0, 770, 0, BackEvent.EDGE_LEFT));
            back.onBackProgressed(new BackEvent(520, 770, .85f, BackEvent.EDGE_LEFT));
            idle(80);
            assertEquals(position, wallet.getScrollY());
            assertTrue(wallet.isAttachedToWindow());
            back.onBackInvoked();
            ScrollView replacement = (ScrollView) field(host, "scroll");
            int[] first = {-1};
            replacement.getViewTreeObserver().addOnPreDrawListener(() -> {
                if (first[0] < 0) first[0] = replacement.getScrollY();
                return true;
            });
            idle(420);
            assertEquals(position, first[0]);
            assertEquals(position, replacement.getScrollY());
            assertFalse(wallet.isAttachedToWindow());
            assertEquals(1, ((PageHost) field(host, "pageHost")).getChildCount());
        }
    }

    @Test public void debtFormsShareTheEditorBackButtonAndDismissWithoutSaving() {
        try (ActivityController<Activity> ctrl = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = ctrl.get();
            DebtPages debts = new DebtPages(host, Collections.emptyList(), Collections.emptyList(), null);
            DebtPages.Debt loan = new DebtPages.Debt(1, "借款", DebtPages.LOAN, "CNY", "", "",
                    89000, 30000, 10000, 5, null, LocalDate.now());
            for (DebtPages.Debt debt : new DebtPages.Debt[]{null, loan}) {
                debts.edit(debt);
                idle(300);
                Dialog dialog = ShadowDialog.getLatestDialog();
                View back = find(dialog.getWindow().getDecorView(), "返回");
                assertTrue(back instanceof GlassSurface);
                assertEquals(back.getHeight(), back.getWidth());
                assertTrue(back.getWidth() > 0);
                View arrow = ((GlassSurface) back).getChildAt(0);
                assertEquals(back.getWidth() / 2f, arrow.getX() + arrow.getWidth() / 2f, 1f);
                assertTrue(arrow.getWidth() < back.getWidth() / 2);
                back.performClick();
                idle(300);
                assertFalse(dialog.isShowing());
            }
        }
    }

    private static int[] cash(CashDeck deck, CashDeck.Page page, float shine) {
        Bitmap bitmap = Bitmap.createBitmap(1000, 735, Bitmap.Config.ARGB_8888);
        deck.draw(new Canvas(bitmap), page, 0, shine, 1, 0, 0, 0, 1000);
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        bitmap.recycle();
        return pixels;
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void moneyGlimmerKeepsEveryOutlineTextAndBackgroundPixelFixed() {
        CashDeck deck = new CashDeck(RuntimeEnvironment.getApplication(), "CNY", false);
        for (long cents : new long[]{37688, 38}) {
            CashDeck.Page page = deck.new Page(cents, String.valueOf(cents / 100), ".88", "支出", "测试", "");
            int[] before = cash(deck, page, 0), during = cash(deck, page, .5f);
            int lit = 0;
            for (int i = 0; i < before.length; i++) {
                assertEquals(Color.alpha(before[i]), Color.alpha(during[i]));
                if (i >= 430000 || Color.alpha(before[i]) == 0) assertEquals(before[i], during[i]);
                if (before[i] != during[i]) lit++;
            }
            assertTrue(lit > 1000);
            assertArrayEquals(before, cash(deck, page, 1));
        }
    }
}
