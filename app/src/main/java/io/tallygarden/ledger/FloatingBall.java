package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;

/** One small, non-focusable window. Glass highlights never require sampling the app behind us. */
final class FloatingBall extends View {
    private final WindowManager windows;
    private final WindowManager.LayoutParams params;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path yuan = new Path();
    private final int slop;
    private final Runnable scan;
    private final Shader shadow, glass, rim;
    private final float density;
    private int width, height, startX, startY;
    private float downX, downY;
    private float horizontal = 1f, vertical = .55f;
    private boolean attached, collapsed, dragging, tracking, busy;

    FloatingBall(Context context, Runnable scan) {
        super(context);
        this.scan = scan;
        density = getResources().getDisplayMetrics().density;
        windows = context.getSystemService(WindowManager.class);
        params = new WindowManager.LayoutParams(dp(52), dp(52),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.setTitle(context.getString(R.string.app_name) + " · 悬浮球记账");
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setOnClickListener(view -> {
            if (busy || !attached) return;
            if (collapsed) {
                collapsed = false;
                place();
                pop();
            } else scan.run();
        });

        // Coordinates in dp around the centre of the lens. Keep the middle nearly clear.
        shadow = new RadialGradient(0, 1.5f, 24.5f,
                new int[]{0x00122d51, 0x00122d51, 0x36122d51, 0x00122d51},
                new float[]{0, .72f, .84f, 1}, Shader.TileMode.CLAMP);
        glass = new RadialGradient(0, 0, 21,
                new int[]{0x08e6faff, 0x0cffffff, 0x2685caff, 0x58efffff, 0x39609ee7},
                new float[]{0, .64f, .84f, .95f, 1}, Shader.TileMode.CLAMP);
        rim = new SweepGradient(0, 0, new int[]{
                0x90728bb9, 0xeaffffff, 0xa9a9edff, 0x637282be,
                0xd8d4ffff, 0xffffffff, 0x77a5cfff, 0x90728bb9
        }, new float[]{0, .12f, .23f, .42f, .54f, .64f, .82f, 1});
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        yuan.moveTo(-5.5f, -7.5f);
        yuan.lineTo(0, -.5f);
        yuan.lineTo(5.5f, -7.5f);
        yuan.moveTo(0, -.5f);
        yuan.lineTo(0, 8);
        yuan.moveTo(-5.2f, .3f);
        yuan.lineTo(5.2f, .3f);
        yuan.moveTo(-5.2f, 4.2f);
        yuan.lineTo(5.2f, 4.2f);
    }

    private int dp(float size) { return Math.round(density * size); }

    boolean show() {
        if (attached) return true;
        resize();
        try {
            windows.addView(this, params);
            attached = true;
            pop();
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException denied) {
            return false;
        }
    }

    void hide() {
        if (!attached) return;
        attached = tracking = dragging = busy = false;
        animate().cancel();
        setPressed(false);
        if (getParent() != null) windows.removeViewImmediate(this);
    }

    void resize() {
        DisplayMetrics display = getResources().getDisplayMetrics();
        width = display.widthPixels;
        height = display.heightPixels;
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
            android.graphics.Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            width = metrics.getBounds().width() - bars.left - bars.right;
            height = metrics.getBounds().height() - bars.top - bars.bottom;
        }
        tracking = dragging = false;
        place();
    }

    void busy(boolean value) {
        busy = value;
        describe();
        invalidate();
    }

    private void describe() {
        setContentDescription(collapsed ? "展开记账悬浮球" : busy ? "正在识别当前账单" : "识别当前账单，拖到屏幕边缘收起");
    }

    private void place() {
        // Shrink the actual touch window too. No invisible full-size button behind the white tab.
        params.width = dp(collapsed ? 22 : 52);
        int margin = collapsed ? 0 : dp(4);
        params.x = margin + Math.round(horizontal * Math.max(0, width - params.width - 2 * margin));
        params.y = dp(8) + Math.round(vertical * Math.max(0, height - params.height - dp(16)));
        describe();
        move();
    }

    private void move() {
        if (attached) windows.updateViewLayout(this, params);
        invalidate();
    }

    private void pop() {
        animate().cancel();
        setScaleX(.82f);
        setScaleY(.82f);
        animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(1.05f)).setDuration(210).start();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (busy) return true;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
            startX = params.x;
            startY = params.y;
            tracking = true;
            dragging = false;
            setPressed(true);
            animate().scaleX(.93f).scaleY(.93f).setDuration(95).start();
            return true;
        }
        if (!tracking) return true;
        float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            if (dx * dx + dy * dy > slop * slop) dragging = true;
            if (dragging) {
                if (!collapsed) params.x = Math.max(0, Math.min(width - params.width, startX + Math.round(dx)));
                params.y = Math.max(dp(8), Math.min(height - params.height - dp(8), startY + Math.round(dy)));
                move();
            }
            if (action == MotionEvent.ACTION_MOVE) return true;
        } else if (action != MotionEvent.ACTION_CANCEL && action != MotionEvent.ACTION_POINTER_DOWN) {
            return true;
        }
        tracking = false;
        setPressed(false);
        animate().scaleX(1).scaleY(1).setDuration(160).start();
        if (action == MotionEvent.ACTION_UP && !dragging) {
            performClick();
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            vertical = fraction(params.y - dp(8), height - params.height - dp(16));
            if (!collapsed) {
                int travel = width - params.width;
                // A vertical drag near an edge should only move the ball, not stow it.
                boolean left = params.x <= dp(3) && dx < -slop;
                boolean right = params.x >= travel - dp(3) && dx > slop;
                collapsed = left || right;
                horizontal = left ? 0 : right ? 1 : fraction(params.x - dp(4), travel - dp(8));
            }
        }
        place();
        return true;
    }

    private static float fraction(int value, int range) {
        return Math.max(0, Math.min(1, value / (float) Math.max(1, range)));
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        float centre = !collapsed ? getWidth() * .5f : horizontal == 0 ? dp(4) : getWidth() - dp(4);
        canvas.translate(centre, getHeight() * .5f);
        canvas.scale(density, density);
        if (collapsed) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x47204060);
            canvas.drawRoundRect(-3f, -18.5f, 3f, 19, 3, 3, paint);
            paint.setColor(0xfaffffff);
            canvas.drawRoundRect(-2, -18, 2, 18, 2, 2, paint);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(255);
            paint.setShader(shadow);
            canvas.drawCircle(0, 1.5f, 24.5f, paint);
            paint.setShader(glass);
            canvas.drawCircle(0, 0, 21, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setShader(null);
            paint.setColor(0x4c35517e);
            paint.setStrokeWidth(.8f);
            canvas.drawCircle(0, 0, 21.2f, paint);
            paint.setAlpha(255);
            paint.setShader(rim);
            paint.setStrokeWidth(1.5f);
            canvas.drawCircle(0, 0, 20.4f, paint);
            paint.setShader(null);
            paint.setColor(0xe0ffffff);
            canvas.drawArc(-18, -18, 18, 18, 209, 51, false, paint);
            paint.setColor(0x9effffff);
            canvas.drawArc(-18.6f, -18.6f, 18.6f, 18.6f, 30, 38, false, paint);
            paint.setStrokeWidth(3.2f);
            paint.setColor(0xbaffffff);
            canvas.drawPath(yuan, paint);
            paint.setStrokeWidth(1.8f);
            paint.setColor(0xcf214a77);
            canvas.drawPath(yuan, paint);
            if (busy) {
                paint.setStrokeWidth(2);
                paint.setColor(0xff087de7);
                canvas.drawArc(-19, -19, 19, 19, SystemClock.uptimeMillis() % 900 * .4f, 100, false, paint);
                if (ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation();
            }
        }
        canvas.restoreToCount(save);
    }
}
