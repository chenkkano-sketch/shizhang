package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.function.BooleanSupplier;

/** Dialog pages slide over the actual calling window, so cancelling a swipe preserves all edits. */
final class DialogMotion {
    private DialogMotion() {}

    static void page(Dialog dialog, View content) {
        page(dialog, content, () -> true);
    }

    static void page(Dialog dialog, View content, BooleanSupplier exitsPage) {
        configure(dialog, content, false, exitsPage);
    }

    static void sheet(Dialog dialog, View content) {
        configure(dialog, content, true, () -> true);
    }

    private static void configure(Dialog dialog, View content, boolean sheet, BooleanSupplier exitsPage) {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(!ValueAnimator.areAnimatorsEnabled() ? 0
                : sheet ? R.style.LedgerSheetMotion : R.style.LedgerPageMotion);
        predictive(dialog, content, sheet, exitsPage);
    }

    static void predictive(Dialog dialog, View content, boolean sheet, BooleanSupplier exitsPage) {
        if (Build.VERSION.SDK_INT < 34 || !ThemeColors.settings(content.getContext())
                .getBoolean(ReplicaSettings.PREDICTIVE_BACK, true)) return;
        content.addOnAttachStateChangeListener(new Gesture(dialog, content, sheet, exitsPage));
    }

    @android.annotation.TargetApi(34)
    private static final class Gesture implements OnBackAnimationCallback, View.OnAttachStateChangeListener {
        private final Dialog dialog;
        private final View page;
        private final boolean sheet;
        private final BooleanSupplier exitsPage;
        private boolean active;
        private int side;

        Gesture(Dialog dialog, View page, boolean sheet, BooleanSupplier exitsPage) {
            this.dialog = dialog;
            this.page = page;
            this.sheet = sheet;
            this.exitsPage = exitsPage;
        }

        @Override public void onViewAttachedToWindow(View view) {
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            dialog.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(this);
            active = false;
            page.animate().cancel();
        }

        @Override public void onBackStarted(BackEvent event) {
            active = ValueAnimator.areAnimatorsEnabled() && exitsPage.getAsBoolean();
            if (!active) return;
            page.animate().cancel();
            side = event.getSwipeEdge() == BackEvent.EDGE_RIGHT ? -1 : 1;
        }

        @Override public void onBackProgressed(BackEvent event) {
            if (!active) return;
            float distance = PageHost.previewFraction(event.getProgress());
            if (sheet) page.setTranslationY(page.getHeight() * distance);
            else page.setTranslationX(side * page.getWidth() * distance);
        }

        @Override public void onBackCancelled() {
            if (!active) return;
            active = false;
            page.animate().translationX(0).translationY(0).setDuration(180)
                    .setInterpolator(new PathInterpolator(.19f, .76f, .25f, 1f)).start();
        }

        @Override public void onBackInvoked() {
            if (!active) {
                dialog.cancel();
                return;
            }
            active = false;
            Window window = dialog.getWindow();
            if (window != null) window.setWindowAnimations(0);
            if (sheet ? page.getTranslationY() >= page.getHeight()
                    : Math.abs(page.getTranslationX()) >= page.getWidth()) {
                dialog.dismiss();
                return;
            }
            page.animate().translationX(sheet ? 0 : side * page.getWidth())
                    .translationY(sheet ? page.getHeight() : 0).setDuration(184)
                    .setInterpolator(new PathInterpolator(.22f, .68f, .33f, 1f))
                    .withEndAction(dialog::dismiss).start();
        }
    }
}
