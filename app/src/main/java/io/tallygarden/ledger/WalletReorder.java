package io.tallygarden.ledger;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Shared vertical reordering with handles and edge scrolling for lists and the wallet stack. */
final class WalletReorder {
    static List<Long> ids(List<Ledger.Account> accounts) {
        List<Long> result = new ArrayList<>(accounts.size());
        for (Ledger.Account account : accounts) result.add(account.id);
        return result;
    }

    static void show(Activity host, List<Ledger.Account> accounts, Consumer<List<Long>> save) {
        if (accounts.size() < 2) {
            Toast.makeText(host, "添加第二个账户后就可以排序了", Toast.LENGTH_SHORT).show();
            return;
        }
        LedgerModal modal = new LedgerModal(host, "资产排序");
        List<Long> original = ids(accounts);
        List<Long> order = new ArrayList<>(original);
        TextView caption = modal.text("拖动右侧把手，调整钱包中的账户顺序", 13, modal.muted, false);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, 0, 0, modal.dp(12));
        modal.body.addView(caption);
        LinearLayout rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        modal.body.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        for (Ledger.Account account : accounts) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(modal.dp(12), 0, 0, 0);
            row.setBackground(modal.round(modal.tile, 16));
            ImageView badge = new ImageView(host);
            badge.setImageDrawable(WalletArtwork.accountIcon(host, account, account.name));
            row.addView(badge, new LinearLayout.LayoutParams(modal.dp(32), modal.dp(32)));
            TextView name = modal.text(account.name, 16, modal.ink, false);
            name.setTypeface(ReferenceAssets.text(host, 600));
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(modal.dp(10), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, modal.dp(56));
            bounds.bottomMargin = modal.dp(6);
            rows.addView(row, bounds);
            attachHandle(host, modal, rows, row, account.name, order, null);
        }
        modal.actions("取消", "完成", false, () -> {
            modal.dismiss();
            if (!order.equals(original)) save.accept(order);
        });
        modal.show();
    }

    static <T> void attachHandle(Activity host, LedgerModal modal, LinearLayout rows, LinearLayout row,
                                 String label, List<T> order, Runnable changed) {
        View handle = new View(host) {
            private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override protected void onDraw(Canvas canvas) {
                dots.setColor(modal.muted);
                float gap = modal.dp(7);
                for (int i = -1; i <= 1; i++) {
                    float y = getHeight() / 2f + i * gap;
                    canvas.drawCircle((getWidth() - gap) / 2, y, gap * .27f, dots);
                    canvas.drawCircle((getWidth() + gap) / 2, y, gap * .27f, dots);
                }
            }
        };
        handle.setContentDescription("拖动排序 " + label);
        row.addView(handle, new LinearLayout.LayoutParams(modal.dp(54), -1));
        IntConsumer move = target -> {
            int source = rows.indexOfChild(row);
            if (source == target) return;
            order.add(target, order.remove(source));
            rows.removeView(row);
            rows.addView(row, target);
            if (changed != null) changed.run();
        };
        handle.setOnClickListener(view -> LedgerModal.reorder(host, label, rows.indexOfChild(row),
                rows.getChildCount(), move));
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float start;
            private Drag drag;

            @Override public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    start = event.getRawY();
                    rows.requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_MOVE && drag == null
                        && Math.abs(event.getRawY() - start) > ViewConfiguration.get(host).getScaledTouchSlop()) {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    LinearLayout.LayoutParams bounds = (LinearLayout.LayoutParams) row.getLayoutParams();
                    drag = new Drag(rows, rows.indexOfChild(row), row.getHeight() + bounds.bottomMargin, start, 0);
                }
                if (drag != null) {
                    if (drag.update(event)) {
                        int destination = drag.finish();
                        drag = null;
                        move.accept(destination);
                    }
                } else if (action == MotionEvent.ACTION_UP) {
                    view.performClick();
                }
                return true;
            }
        });
    }

    static final class Drag {
        private final ViewGroup rows;
        private final View held;
        private final ScrollView scroll;
        private final int source, step, bottomInset, originalScroll;
        private final float startY;
        private final int[] location = new int[2];
        private final Runnable scrollFrame = this::scrollAtEdge;
        private int startScroll, target;
        private float rawY;

        Drag(ViewGroup rows, int source, int step, float rawY, int bottomInset) {
            this.rows = rows;
            this.source = target = source;
            this.step = step;
            this.startY = this.rawY = rawY;
            this.bottomInset = bottomInset;
            held = rows.getChildAt(source);
            held.setTranslationZ(step);
            rows.requestDisallowInterceptTouchEvent(true);
            ViewParent parent = rows.getParent();
            while (parent != null && !(parent instanceof ScrollView)) parent = parent.getParent();
            scroll = (ScrollView) parent;
            originalScroll = startScroll = scroll == null ? 0 : scroll.getScrollY();
        }

        // An expanded account can move back to its original slot when the stack fans out.
        void anchor(int offset) {
            if (scroll == null) return;
            scroll.scrollBy(0, offset);
            startScroll = scroll.getScrollY();
            place();
        }

        boolean update(MotionEvent event) {
            rows.removeCallbacks(scrollFrame);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
                target = source;
                return true;
            }
            rawY = event.getRawY();
            place();
            if (action == MotionEvent.ACTION_MOVE && scroll != null) rows.postOnAnimation(scrollFrame);
            return action == MotionEvent.ACTION_UP;
        }

        private void scrollAtEdge() {
            if (!rows.isAttachedToWindow()) return;
            scroll.getLocationOnScreen(location);
            float y = rawY - location[1];
            float top = scroll.getPaddingTop() + step * .75f;
            float bottom = scroll.getHeight() - scroll.getPaddingBottom() - bottomInset - step * .75f;
            float distance = y < top ? y - top : y > bottom ? y - bottom : 0;
            if (distance == 0) return;
            // The wallet continues below the last account. Stop before scrolling into the debt list.
            if (bottomInset > 0 && (distance < 0 && target == 0
                    || distance > 0 && target == rows.getChildCount() - 1)) return;
            int before = scroll.getScrollY();
            int speed = Math.max(1, Math.round(Math.min(step, Math.abs(distance)) * .14f));
            scroll.scrollBy(0, distance < 0 ? -speed : speed);
            if (before == scroll.getScrollY()) return;
            place();
            rows.postOnAnimation(scrollFrame);
        }

        private void place() {
            float delta = rawY - startY + (scroll == null ? 0 : scroll.getScrollY() - startScroll);
            float offset = Math.max(-source * step, Math.min(delta, (rows.getChildCount() - source - 1) * step));
            held.setTranslationY(offset);
            int next = source + Math.round(offset / step);
            if (next == target) return;
            target = next;
            for (int i = 0; i < rows.getChildCount(); i++) {
                if (i == source) continue;
                int shift = i > source && i <= target ? -step : i < source && i >= target ? step : 0;
                rows.getChildAt(i).animate().translationY(shift).setDuration(135).start();
            }
        }

        int finish() {
            rows.removeCallbacks(scrollFrame);
            rows.requestDisallowInterceptTouchEvent(false);
            if (target == source && scroll != null) scroll.scrollTo(0, originalScroll);
            held.setTranslationZ(0);
            for (int i = 0; i < rows.getChildCount(); i++) {
                View row = rows.getChildAt(i);
                row.animate().cancel();
                row.setTranslationY(0);
            }
            return target;
        }
    }
}
