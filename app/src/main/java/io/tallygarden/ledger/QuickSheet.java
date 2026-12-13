package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Pull down to cancel an unsaved quick-entry editor. */
final class QuickSheet extends LinearLayout {
    private static final PathInterpolator SETTLE = new PathInterpolator(.2f, .8f, .2f, 1);
    private final ScrollView scroll;
    private final Runnable cancel;
    private final int slop;
    private final float density;
    private boolean fromGrip, pending, closing;
    private float downX, downY, offset;
    private VelocityTracker drag;

    QuickSheet(ScrollView scroll, Runnable cancel) {
        super(scroll.getContext());
        this.scroll = scroll;
        this.cancel = cancel;
        slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        density = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (closing) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                fromGrip = event.getY() < scroll.getTop();
                // Scrolling back to the first field should never discard the editor in the same swipe.
                pending = fromGrip || !scroll.canScrollVertically(-1);
                break;
            case MotionEvent.ACTION_MOVE:
                return beginDrag(event);
            case MotionEvent.ACTION_POINTER_DOWN:
                pending = false;
                break;
        }
        return false;
    }

    private boolean beginDrag(MotionEvent event) {
        if (!pending) return false;
        float dx = Math.abs(event.getRawX() - downX);
        float dy = event.getRawY() - downY;
        if (Math.max(dx, Math.abs(dy)) <= slop) return false;
        // Lock the first direction. A horizontal picker may reach its edge before the finger lifts.
        pending = false;
        if (dy <= dx || !fromGrip && scroll.canScrollVertically(-1)) return false;
        animate().cancel();
        offset = getTranslationY();
        drag = VelocityTracker.obtain();
        track(event);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (closing) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (drag == null) beginDrag(event); // Touch began in the non-clickable grip area.
                else track(event);
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                pending = false;
                if (drag != null) settle(false);
                break;
            case MotionEvent.ACTION_UP:
                if (drag != null) {
                    track(event);
                    drag.computeCurrentVelocity(1000);
                    float speed = drag.getYVelocity() / density;
                    float dy = event.getRawY() - downY;
                    boolean far = dy >= Math.min(getHeight() * .22f, 120 * density);
                    boolean fling = dy >= 32 * density && speed > 800;
                    settle(fling || (far && speed > -800));
                }
                break;
        }
        return true;
    }

    private void track(MotionEvent event) {
        // The sheet itself moves, so measure speed in screen coordinates as in screenshot review.
        MotionEvent raw = MotionEvent.obtain(event);
        raw.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
        drag.addMovement(raw);
        raw.recycle();
        setTranslationY(Math.max(0, offset + event.getRawY() - downY - slop));
    }

    private void settle(boolean close) {
        release();
        closing = close;
        float target = close ? getHeight() : 0;
        if (!ValueAnimator.areAnimatorsEnabled() || getTranslationY() == target) {
            setTranslationY(target);
            if (close) cancel.run();
            return;
        }
        animate().translationY(target).setDuration(180).setInterpolator(SETTLE)
                .withEndAction(close ? cancel : null).start();
    }

    private void release() {
        if (drag != null) drag.recycle();
        drag = null;
        pending = false;
    }

    @Override protected void onDetachedFromWindow() {
        animate().cancel();
        release();
        super.onDetachedFromWindow();
    }
}
