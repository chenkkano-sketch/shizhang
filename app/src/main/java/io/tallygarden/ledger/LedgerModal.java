package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Common window, typography and controls for short tasks within a ledger page. */
final class LedgerModal extends Dialog {
    enum Mark {
        DELETE("\ueb41", true), REPLACE("\uea06", true), STOP("\uea6a", true), UNDO("\ueb77", true),
        POST("\uedfa", false), LOCATION("\ueae8", false), HIDDEN("\uecf0", false),
        RELEASE("\ueb13", false), EXPORT("\uede9", false);

        final String glyph;
        final boolean destructive;

        Mark(String glyph, boolean destructive) {
            this.glyph = glyph;
            this.destructive = destructive;
        }
    }

    private final Context host;
    private final LinearLayout panel, content;
    final LinearLayout body;
    final boolean dark, compact;
    final int ink, muted, paper, tile, accent, primary, tint, danger;

    LedgerModal(Context host, String title) {
        this(host, title, true);
    }

    LedgerModal(Context host, String title, boolean wrapInScrollView) {
        super(host);
        this.host = host;
        dark = ThemeColors.dark(host);
        compact = host.getResources().getConfiguration().screenHeightDp < 630;
        ink = ThemeColors.text(host, 0xff1b1b1d);
        muted = dark ? 0xffb4b4bc : 0xff62636b;
        paper = ThemeColors.surface(host, 0xfffefefe);
        tile = dark ? 0xff303035 : 0xffefeff3;
        accent = ThemeColors.text(host, 0xff0966e9);
        primary = dark ? 0xff1669de : 0xff0966e9;
        tint = dark ? 0xff203657 : 0xffe8f1ff;
        danger = dark ? 0xffff827a : 0xffc3312b;

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setTitle(title);
        setCanceledOnTouchOutside(true);
        panel = column();
        panel.setBackground(round(paper, 30));
        panel.setClipToOutline(true);
        panel.setPadding(dp(18), dp(compact ? 14 : 22), dp(18), dp(compact ? 14 : 18));
        if (Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle(title);

        content = column();
        if (wrapInScrollView) {
            ScrollView scroll = new ScrollView(host);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setDefaultFocusHighlightEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        } else {
            // A scrolling grid manages its own viewport, with its search field pinned above it.
            panel.addView(content, new LinearLayout.LayoutParams(-1, -2, 1));
        }
        TextView heading = text(title, 19, ink, true);
        heading.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        body = column();
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2, wrapInScrollView ? 0 : 1);
        size.topMargin = dp(compact ? 10 : 14);
        content.addView(body, size);
        setContentView(panel);

        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(dark ? .49f : .34f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setWindowAnimations(R.style.LedgerModalMotion);
        window.setLayout(Math.min(dp(372), hostWidth(host) - dp(36)), -2);
    }

    static int hostWidth(Context host) {
        if (host instanceof Activity) {
            int width = ((Activity) host).getWindow().getDecorView().getWidth();
            if (width > 0) return width;
        }
        return host.getResources().getDisplayMetrics().widthPixels;
    }

    @Override public void show() {
        if (host instanceof AutoBookingOverlay) {
            ((AutoBookingOverlay) host).showChild(this, super::show);
            return;
        }
        if (host instanceof Activity) {
            Activity activity = (Activity) host;
            if (activity.isFinishing() || activity.isDestroyed()) return;
        }
        super.show();
    }

    static void confirm(Context host, Mark mark, String title, String message,
                        String cancel, String confirm, Runnable done) {
        LedgerModal modal = new LedgerModal(host, title);
        modal.describe(mark, message);
        modal.actions(cancel, confirm, mark.destructive, () -> {
            modal.dismiss();
            done.run();
        });
        modal.show();
    }

    void describe(Mark mark, String message) {
        TextView symbol = icon(mark.glyph, 29, mark.destructive ? danger : accent);
        symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        symbol.setBackground(round(mark.destructive ? dark ? 0xff472827 : 0xffffece9 : tint, 19));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(dp(56), dp(56));
        box.gravity = Gravity.CENTER_HORIZONTAL;
        box.bottomMargin = dp(14);
        content.addView(symbol, 0, box);
        if (message == null || message.isEmpty()) {
            body.setVisibility(View.GONE);
            return;
        }
        TextView detail = text(message, 15, muted, false);
        detail.setGravity(Gravity.CENTER);
        detail.setLineSpacing(dp(3), 1);
        detail.setPadding(dp(5), 0, dp(5), dp(3));
        body.addView(detail, new LinearLayout.LayoutParams(-1, -2));
    }

    static LedgerModal progress(Activity host, String title) {
        LedgerModal modal = new LedgerModal(host, title);
        modal.setCanceledOnTouchOutside(false);
        modal.setCancelable(false);
        ProgressBar indicator = new ProgressBar(host);
        indicator.setIndeterminateTintList(ColorStateList.valueOf(modal.accent));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(modal.dp(32), modal.dp(32));
        size.gravity = Gravity.CENTER_HORIZONTAL;
        size.bottomMargin = modal.dp(6);
        modal.body.addView(indicator, size);
        modal.show();
        return modal;
    }

    static void edit(Context host, String title, String hint, String initial, int limit,
                     String submit, Consumer<String> done) {
        LedgerModal modal = new LedgerModal(host, title);
        EditText field = new EditText(host);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        modal.styleInput(field);
        field.setHint(hint);
        field.setContentDescription(title);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Math.max(limit, initial.length()))});
        field.setText(initial);
        field.setSelection(field.length());
        modal.body.addView(field, new LinearLayout.LayoutParams(-1, -2));
        FieldError error = new FieldError(modal.body, field);
        Runnable save = () -> {
            if (!modal.isShowing()) return;
            try {
                done.accept(field.getText().toString());
                modal.dismiss();
            } catch (IllegalArgumentException invalid) {
                error.show(invalid.getMessage());
            }
        };
        modal.actions("取消", submit, false, save);
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            save.run();
            return true;
        });
        field.requestFocus();
        modal.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        modal.show();
    }

    static void reorder(Activity host, String title, int index, int count, IntConsumer move) {
        if (count < 2) return;
        LedgerModal modal = new LedgerModal(host, title);
        if (index > 0) modal.moveChoice("上移一位", false, () -> move.accept(index - 1));
        if (index + 1 < count) modal.moveChoice("下移一位", true, () -> move.accept(index + 1));
        modal.cancelAction("取消");
        modal.show();
    }

    private void moveChoice(String label, boolean down, Runnable move) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setBackground(press(tile, 17));
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView arrow = icon("\uea25", 21, accent);
        if (down) arrow.setRotation(180);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView name = text(label, 16, ink, false);
        name.setPadding(dp(12), 0, 0, 0);
        row.addView(name);
        row.setOnClickListener(v -> {
            dismiss();
            move.run();
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        if (body.getChildCount() > 0) size.topMargin = dp(7);
        body.addView(row, size);
    }

    TextView actions(String cancel, String confirm, boolean destructive, Runnable onConfirm) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER);
        row.setBaselineAligned(false);
        row.setPadding(0, dp(compact ? 12 : 18), 0, 0);
        TextView back = button(cancel, ink, tile, this::cancel);
        TextView ok = button(confirm, Color.WHITE, destructive ? 0xffce372f : primary, onConfirm);
        boolean stack = Math.max(back.getPaint().measureText(cancel), ok.getPaint().measureText(confirm))
                + dp(20) > (getWindow().getAttributes().width - dp(46)) / 2f;
        if (stack) {
            row.setOrientation(LinearLayout.VERTICAL);
            row.addView(ok, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = dp(8);
            row.addView(back, size);
        } else {
            row.addView(back, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
            size.leftMargin = dp(10);
            row.addView(ok, size);
        }
        panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return ok;
    }

    void cancelAction(String label) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(12);
        panel.addView(button(label, accent, tint, this::cancel), size);
    }

    void extraAction(String title, Runnable action) {
        TextView link = button(title, muted, Color.TRANSPARENT, () -> {
            dismiss();
            action.run();
        });
        panel.addView(link, new LinearLayout.LayoutParams(-1, -2));
        panel.setPadding(dp(18), panel.getPaddingTop(), dp(18), dp(6));
    }

    private TextView button(String label, int color, int fill, Runnable action) {
        TextView view = text(label, 16, color, true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(8), dp(9), dp(8), dp(9));
        view.setBackground(press(fill, 26));
        view.setOnClickListener(v -> { if (isShowing()) action.run(); });
        return view;
    }

    void focus(EditText field) {
        field.requestFocus();
        field.post(() -> {
            if (!field.isAttachedToWindow() || !field.hasFocus()) return;
            InputMethodManager ime = host.getSystemService(InputMethodManager.class);
            if (ime != null) ime.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    void styleInput(EditText input) {
        input.setTypeface(ReferenceAssets.text(host, 500));
        input.setTextSize(16);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setHighlightColor(dark ? 0x665b9dff : 0x330966e9);
        input.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        input.setMinHeight(dp(52));
        input.setBackground(round(tile, 16));
        input.setPadding(dp(15), dp(10), dp(15), dp(10));
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    TextView text(String value, float sp, int color, boolean bold) {
        TextView label = new TextView(host);
        label.setText(value);
        label.setTypeface(ReferenceAssets.text(host, bold ? 700 : 400));
        label.setTextSize(sp);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        return label;
    }

    TextView icon(String glyph, int sizeDp, int color) {
        TextView label = text(glyph, sizeDp, color, false);
        label.setTypeface(ReferenceAssets.icons(host));
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    GradientDrawable round(int argb, float radiusDp) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(argb);
        background.setCornerRadius(dp(radiusDp));
        return background;
    }

    RippleDrawable press(int argb, float radiusDp) {
        int ripple = dark || argb == primary ? 0x39ffffff : 0x210b2448;
        return new RippleDrawable(ColorStateList.valueOf(ripple), round(argb, radiusDp), round(Color.WHITE, radiusDp));
    }

    int dp(float value) {
        return Math.round(host.getResources().getDisplayMetrics().density * value);
    }
}
