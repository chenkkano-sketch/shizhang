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
import android.view.WindowInsets;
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
    private final boolean predictive;
    private OnBackInvokedCallback back;
    private FrameLayout veil;
    private View sheet, menu;
    private VelocityTracker velocity;
    private float downX, downY, startOffset;
    private boolean dragging, closing;
    private int edge;
    private boolean swiping;
    private float edgeX, edgeY, edgeStart;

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
        predictive = Build.VERSION.SDK_INT >= 34 && ThemeColors.settings(context)
                .getBoolean(ReplicaSettings.PREDICTIVE_BACK, true);
    }

    @Override protected void onStart() {
        super.onStart();
        if (Build.VERSION.SDK_INT >= 33) {
            // This window belongs to a service, not the activity behind the transaction.
            back = Build.VERSION.SDK_INT >= 34 && predictive ? new GestureBack() : this::goBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
        }
    }

    private boolean keyboardVisible() {
        if (Build.VERSION.SDK_INT < 30 || sheet == null) return false;
        WindowInsets insets = sheet.getRootWindowInsets();
        return insets != null && insets.isVisible(WindowInsets.Type.ime());
    }

    private void goBack() {
        if (closing || dismissMenu()) return;
        if (Build.VERSION.SDK_INT >= 30 && keyboardVisible() && sheet.getWindowInsetsController() != null) {
            sheet.getWindowInsetsController().hide(WindowInsets.Type.ime());
            sheet.clearFocus();
            return;
        }
        cancel();
    }

    private boolean canPreview() {
        return predictive && !closing && sheet != null && menu == null && !keyboardVisible()
                && ValueAnimator.areAnimatorsEnabled();
    }

    private void preview(float start, float fraction) {
        sheet.setTranslationY(start + (sheet.getHeight() - start) * PageHost.previewFraction(fraction));
    }

    // Keep the API 34 types out of the callback used on older versions.
    @android.annotation.TargetApi(34)
    private final class GestureBack implements OnBackAnimationCallback {
        private float start;
        private boolean active;

        @Override public void onBackStarted(BackEvent event) {
            edge = 0;
            swiping = false;
            active = canPreview();
            if (!active) return;
            sheet.animate().cancel();
            start = sheet.getTranslationY();
        }

        @Override public void onBackProgressed(BackEvent event) {
            if (active && !closing) preview(start, event.getProgress());
        }

        @Override public void onBackCancelled() {
            if (active && !closing) settle(false, 150);
            active = false;
        }

        @Override public void onBackInvoked() {
            active = false;
            goBack();
        }
    }

    @Override protected void onStop() {
        if (Build.VERSION.SDK_INT >= 33 && back != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            back = null;
        }
        releaseDrag();
        edge = 0;
        swiping = false;
        dismissMenu();
        if (sheet != null) sheet.animate().cancel();
        super.onStop();
    }

    void showSheet(View panel, FrameLayout.LayoutParams placement, View handle) {
        sheet = panel;
        veil = new FrameLayout(getContext()) {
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

    void showMenu(View content) {
        if (closing || veil == null) return;
        dismissMenu();
        menu = content;
        sheet.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        veil.addView(menu, new FrameLayout.LayoutParams(-1, -1));
    }

    boolean dismissMenu() {
        if (menu == null) return false;
        veil.removeView(menu);
        menu = null;
        sheet.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        return true;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (closing) return true;
        if (sheet != null && edgeSwipe(event)) return true;
        return super.dispatchTouchEvent(event);
    }

    // Some navigation modes deliver ordinary touch events to the accessibility window.
    // Only take over a clearly inward stroke. A tap, scroll or the title grip still works.
    private boolean edgeSwipe(MotionEvent event) {
        int action = event.getActionMasked();
        // Dialog receives window coordinates. Its content may be narrower or inset
        // from the left by the device's navigation / cutout policy.
        View decor = getWindow().getDecorView();
        int width = decor.getWidth();
        if (action == MotionEvent.ACTION_DOWN) {
            edgeX = event.getX();
            edgeY = event.getY();
            float left = 40 * density, right = left;
            WindowInsets insets = decor.getRootWindowInsets();
            if (Build.VERSION.SDK_INT >= 30 && insets != null) {
                android.graphics.Insets gestures = insets.getInsets(WindowInsets.Type.systemGestures());
                left = Math.max(left, gestures.left + slop);
                right = Math.max(right, gestures.right + slop);
            }
            float limit = width * .13f;
            edge = edgeX < Math.min(left, limit) ? 1 : edgeX > width - Math.min(right, limit) ? -1 : 0;
            swiping = false;
            return false;
        }
        if (edge == 0) return false;
        float dx = (event.getX() - edgeX) * edge;
        float dy = Math.abs(event.getY() - edgeY);
        if (!swiping && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            // A thumb often drifts vertically at first. Wait for a clear direction
            // and include the final sample when the system coalesces a fast swipe.
            if (dx <= slop || dx < dy * 1.2f) {
                if (action == MotionEvent.ACTION_UP || dx < -slop || (dy > 2 * slop && dy > dx)) edge = 0;
                return false;
            }
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            swiping = true;
            edgeStart = sheet.getTranslationY();
            if (canPreview()) sheet.animate().cancel();
        }
        if (action == MotionEvent.ACTION_MOVE && swiping) {
            if (canPreview()) preview(edgeStart, (dx - slop) / Math.max(1f, width * .55f));
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            edge = 0;
            if (!swiping) return false;
            swiping = false;
            boolean far = dx >= Math.min(width * .16f, 64 * density);
            boolean flick = dx >= 36 * density && event.getEventTime() - event.getDownTime() < 250;
            if (action == MotionEvent.ACTION_UP && (far || flick)) goBack();
            else if (menu == null) settle(false, 150);
            return true;
        }
        return swiping;
    }

    // Dialog also calls cancel() for legacy Back. Service shutdown still dismisses immediately.
    @Override public void cancel() {
        if (closing || dismissMenu()) return;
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
