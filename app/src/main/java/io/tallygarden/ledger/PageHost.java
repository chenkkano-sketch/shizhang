package io.tallygarden.ledger;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.LinkedHashMap;
import java.util.Map;

/** Shows the previous page without changing the current route, focus or data until Back is committed. */
final class PageHost extends FrameLayout {
    private static final PathInterpolator EASE = new PathInterpolator(.2f, .78f, .24f, 1f);
    // Only screens on the way back are needed. Never persist screenshots of a ledger.
    private final Map<String, View> history = new LinkedHashMap<String, View>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, View> eldest) {
            return size() > 6;
        }
    };
    private View current, lower, upper;
    private ValueAnimator motion;
    private String route, previewRoute;
    private boolean tracking;
    private float progress;
    private int edge = 1;

    PageHost(Context context) {
        super(context);
    }

    void clearHistory() {
        history.clear();
    }

    void remember(String key, View page) {
        if (page != null && android.os.Build.VERSION.SDK_INT >= 34) history.put(key, page);
    }

    void tab(String key) {
        route = key;
        history.remove(key);
    }

    boolean tracking() {
        return tracking;
    }

    void show(FrameLayout page, String key, int direction, boolean keepPreview) {
        float from = tracking && direction < 0 ? progress : 0f;
        int side = tracking ? edge : 1;
        // Keep the already-visible wallet attached while fresh balances, insets and the
        // scroll offset are laid out underneath it. Never reuse its data as the live book.
        boolean handoff = keepPreview && tracking && direction < 0 && key.equals(previewRoute)
                && lower == history.get(key) && getWidth() > 0 && ValueAnimator.areAnimatorsEnabled();
        if (handoff) tracking = false;
        else finish();
        View old = current;
        if (old != null) {
            old.setOnApplyWindowInsetsListener(null);
            old.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            ((ViewGroup) old).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            old.clearFocus();
            if (direction > 0 && !key.equals(route)) remember(route, old);
        }
        current = page;
        tab(key);
        addView(page, direction < 0 ? 0 : -1, new LayoutParams(-1, -1));
        if (old == null || direction == 0 || getWidth() == 0 || !ValueAnimator.areAnimatorsEnabled()) {
            if (old != null) removeView(old);
            return;
        }
        edge = side;
        upper = direction > 0 ? page : old;
        if (!handoff) lower = direction > 0 ? old : page;
        position(direction > 0 ? 1f : from);
        // Start when the new layout is ready, not while its rows are still being created.
        page.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                page.getViewTreeObserver().removeOnPreDrawListener(this);
                if (current == page && upper != null && !tracking) {
                    if (handoff && from >= 1f) {
                        // Draw the replacement behind the preview for one complete frame.
                        postOnAnimation(() -> {
                            if (current == page && upper == old && !tracking) finish();
                        });
                    } else {
                        animateTo(direction > 0 ? 0f : 1f, direction > 0 ? 320 : Math.round(265 - from * 120));
                    }
                }
                return true;
            }
        });
    }

    boolean begin(String destination, boolean right) {
        finish();
        View prior = history.get(destination);
        if (current == null || prior == null || prior.getParent() != null || getWidth() == 0) return false;
        tracking = true;
        previewRoute = destination;
        edge = right ? -1 : 1;
        lower = prior;
        upper = current;
        prior.setVisibility(VISIBLE);
        prior.setAlpha(1f);
        prior.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(prior, 0, new LayoutParams(-1, -1));
        position(0);
        return true;
    }

    // Leave room at the end of a swipe to inspect the whole destination before lifting.
    // The mapping is reversible so dragging back still restores the exact starting page.
    static float previewFraction(float fraction) {
        float t = Math.max(0, Math.min(1, fraction / .60f));
        return t * (2 - t);
    }

    void seek(float fraction) {
        if (tracking) position(previewFraction(fraction));
    }

    void cancelPreview() {
        if (!tracking) return;
        tracking = false;
        animateTo(0, 178);
    }

    private void position(float amount) {
        progress = amount;
        upper.setTranslationX(edge * getWidth() * amount);
        lower.setTranslationX(-edge * getWidth() * .14f * (1 - amount));
        invalidate();
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long time) {
        boolean drawn = super.drawChild(canvas, child, time);
        if (child == lower) canvas.drawColor(Math.round(40 * (1 - progress)) << 24);
        return drawn;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return upper != null || super.onInterceptTouchEvent(event);
    }

    private void animateTo(float target, int duration) {
        if (target == progress || !ValueAnimator.areAnimatorsEnabled()) {
            finish();
            return;
        }
        motion = ValueAnimator.ofFloat(progress, target);
        motion.setDuration(duration);
        motion.setInterpolator(EASE);
        motion.addUpdateListener(frame -> position((float) frame.getAnimatedValue()));
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (motion == animation) {
                    motion = null;
                    finish();
                }
            }
        });
        motion.start();
    }

    void finish() {
        if (motion != null) {
            ValueAnimator running = motion;
            motion = null;
            running.cancel();
        }
        if (upper != null) {
            if (upper != current) removeView(upper);
            if (lower != current) removeView(lower);
            upper.setTranslationX(0f);
            lower.setTranslationX(0f);
        }
        upper = lower = null;
        previewRoute = null;
        tracking = false;
        invalidate();
    }
}
