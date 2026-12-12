package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

final class LedgerSwitch extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean dark;
    private final int ink;
    private final float border;
    private boolean checked;
    private float position;
    private ValueAnimator motion;

    LedgerSwitch(Context context, boolean checked, boolean allowed) {
        super(context);
        this.checked = checked;
        dark = ThemeColors.dark(context);
        ink = ThemeColors.text(context, 0xff1c1c1e);
        border = 2 * getResources().getDisplayMetrics().density;
        position = checked ? 1 : 0;
        setEnabled(allowed);
    }

    boolean isChecked() { return checked; }

    void setChecked(boolean checked) {
        if (this.checked == checked) return;
        this.checked = checked;
        if (motion != null) motion.cancel();
        motion = ValueAnimator.ofFloat(position, checked ? 1 : 0);
        motion.setDuration(135);
        motion.addUpdateListener(animator -> {
            position = (float) animator.getAnimatedValue();
            invalidate();
        });
        motion.start();
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth(), height = getHeight(), radius = height / 2;
        boolean allowed = isEnabled();
        int track = checked ? ink : allowed ? (dark ? 0xff414149 : 0xffe0e1e9)
                : (dark ? 0xff2a2a30 : 0xfff8f8f9);
        int stroke = checked ? ink : allowed ? 0xff767984 : dark ? 0xff48484d : 0xffdddddf;
        int knob = checked ? (dark ? 0xff222225 : 0xfffefefe)
                : allowed ? 0xff777985 : dark ? 0xff5a5a63 : 0xffa8a8a9;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        canvas.drawRoundRect(0, 0, width, height, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(border);
        paint.setColor(stroke);
        float inset = border / 2;
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius - inset, radius - inset, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(knob);
        canvas.drawCircle(radius + position * (width - height), radius, height * (.25f + .125f * position), paint);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) motion.cancel();
        position = checked ? 1 : 0;
        super.onDetachedFromWindow();
    }
}
