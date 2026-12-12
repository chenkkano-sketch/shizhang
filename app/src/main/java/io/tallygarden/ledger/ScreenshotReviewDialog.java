package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/** Focusable screenshot window, including the progress view shown before review. */
final class ScreenshotReviewDialog extends Dialog {
    private static final PathInterpolator SETTLE = new PathInterpolator(.2f, .8f, .2f, 1);
    private final int slop;
    private final float density;
    private OnBackInvokedCallback back;
    private View sheet;
    private VelocityTracker velocity;
    private float downX, downY, startOffset;
    private boolean dragging, closing;

    ScreenshotReviewDialog(Context context) {
        super(context, android.R.style.Theme_Material_Light_NoActionBar);
        // Set the surface format before show(), while the progress view is still being built.
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(0);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        density = context.getResources().getDisplayMetrics().density;
    }

    @Override protected void onStart() {
        super.onStart();
        if (Build.VERSION.SDK_INT >= 33) {
            // Register on the overlay window. Leave the IME and any picker above it first in line.
            back = Build.VERSION.SDK_INT >= 34 ? new GestureBack() : this::cancel;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        }
    }

    // Keep the API 34 types out of the callback used on older versions.
    @android.annotation.TargetApi(34)
    private final class GestureBack implements OnBackAnimationCallback {
        private float start;

        @Override public void onBackStarted(BackEvent event) {
            if (closing || sheet == null) return;
            sheet.animate().cancel();
            start = sheet.getTranslationY();
        }

        @Override public void onBackProgressed(BackEvent event) {
            if (closing || sheet == null) return;
            float travel = Math.min(sheet.getHeight() * .22f, 144 * density);
            sheet.setTranslationY(Math.min(sheet.getHeight(), start + travel * event.getProgress()));
        }

        @Override public void onBackCancelled() {
            if (!closing && sheet != null) settle(false, 150);
        }

        @Override public void onBackInvoked() {
            cancel();
        }
    }

    @Override protected void onStop() {
        if (Build.VERSION.SDK_INT >= 33 && back != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            back = null;
        }
        releaseDrag();
        if (sheet != null) sheet.animate().cancel();
        super.onStop();
    }

    void showSheet(View panel, FrameLayout.LayoutParams placement, View handle) {
        sheet = panel;
        FrameLayout veil = new FrameLayout(getContext()) {
            @Override protected void dispatchDraw(Canvas canvas) {
                // A translucent surface may reuse the pixels vacated by the moving sheet.
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                super.dispatchDraw(canvas);
            }
        };
        veil.setOnClickListener(view -> cancel());
        veil.addView(panel, placement);
        // Only the grip and the title take drags. Categories, mode switch and keypad keep their gestures.
        handle.setOnTouchListener(this::pull);
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (view.getHeight() == 0) return;
                view.removeOnLayoutChangeListener(this);
                if (closing) return;
                view.setTranslationY(view.getHeight());
                settle(false, 260);
            }
        });
        setContentView(veil);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return closing || super.dispatchTouchEvent(event);
    }

    // Dialog also calls cancel() for legacy Back. Service shutdown still dismisses immediately.
    @Override public void cancel() {
        if (closing) return;
        closing = true;
        if (sheet == null || sheet.getHeight() == 0) {
            super.cancel();
            return;
        }
        float remaining = 1f - sheet.getTranslationY() / sheet.getHeight();
        settle(true, Math.round(85 + 75 * remaining));
    }

    private void settle(boolean close, int duration) {
        sheet.animate().cancel();
        float target = close ? sheet.getHeight() : 0;
        if (!ValueAnimator.areAnimatorsEnabled() || target == sheet.getTranslationY()) {
            sheet.setTranslationY(target);
            if (close) dismiss();
            return;
        }
        sheet.animate().translationY(target).setDuration(duration).setInterpolator(SETTLE)
                .withEndAction(close ? this::dismiss : null).start();
    }

    private boolean pull(View handle, MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            releaseDrag();
            downX = event.getRawX();
            downY = event.getRawY();
            velocity = VelocityTracker.obtain();
        } else if (velocity == null) {
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (dragging) settle(false, 180);
            releaseDrag();
            return true;
        }
        // The handle moves with the finger. Its local coordinates would give nearly zero velocity.
        MotionEvent raw = MotionEvent.obtain(event);
        raw.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
        velocity.addMovement(raw);
        raw.recycle();
        float dy = event.getRawY() - downY;
        if (!dragging && dy > slop && dy > Math.abs(event.getRawX() - downX)) {
            sheet.animate().cancel();
            dragging = true;
            startOffset = sheet.getTranslationY();
        }
        if (dragging) {
            sheet.setTranslationY(Math.max(0, Math.min(sheet.getHeight(), startOffset + dy - slop)));
        }
        if (action == MotionEvent.ACTION_UP) {
            if (dragging) {
                velocity.computeCurrentVelocity(1000);
                float speed = velocity.getYVelocity() / density;
                boolean far = dy >= Math.min(sheet.getHeight() * .22f, 120 * density);
                boolean fling = dy >= 32 * density && speed > 800;
                if (fling || (far && speed > -800)) cancel();
                else settle(false, 180);
            }
            releaseDrag();
        }
        return true;
    }

    private void releaseDrag() {
        if (velocity != null) velocity.recycle();
        velocity = null;
        dragging = false;
    }
}
