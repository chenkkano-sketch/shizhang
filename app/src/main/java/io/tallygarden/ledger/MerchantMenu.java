package io.tallygarden.ledger;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;

/** An anchored dropdown inside the service window, with manual entry always in reach. */
final class MerchantMenu extends FrameLayout {
    private final ScreenshotReviewDialog dialog;
    private final View anchor;
    private final String selected;
    private final Consumer<String> choose;
    private final LinearLayout panel, list;
    private final TextView placeholder;
    private final int ink, muted, accent;
    private final int[] location = new int[2];
    private int top;

    MerchantMenu(ScreenshotReviewDialog dialog, View anchor, String selected, List<String> names,
                 Consumer<String> choose, Runnable manual) {
        super(anchor.getContext());
        this.dialog = dialog;
        this.anchor = anchor;
        this.selected = MerchantCorrections.key(selected);
        this.choose = choose;
        ink = ThemeColors.text(getContext(), 0xff191a1e);
        muted = ThemeColors.text(getContext(), 0xff6a6e76);
        accent = ThemeColors.dark(getContext()) ? 0xff81b9ff : 0xff0966d7;
        setBackgroundColor(0x14000000);
        setOnClickListener(v -> dialog.dismissMenu());
        panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setElevation(dp(12));
        GradientDrawable paper = new GradientDrawable();
        paper.setColor(ThemeColors.surface(getContext(), Color.WHITE));
        paper.setCornerRadius(dp(18));
        panel.setBackground(paper);
        panel.setClipToOutline(true);
        addView(panel);
        ScrollView scroll = new ScrollView(getContext());
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
        scroll.setScrollBarSize(dp(2));
        scroll.setPadding(0, dp(9), dp(7), dp(5));
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(8));
        list = new LinearLayout(getContext());
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        section("当前页面", names);
        placeholder = label("正在读取最近商家…", 13, muted, false);
        list.addView(placeholder, new LinearLayout.LayoutParams(-1, dp(40)));
        View line = new View(getContext());
        line.setBackgroundColor((ink & 0xffffff) | 0x1c000000);
        panel.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
        LinearLayout footer = new LinearLayout(getContext());
        footer.addView(button(selected.isEmpty() ? "手动填写" : "手动修改", accent, manual),
                new LinearLayout.LayoutParams(0, -1, 1));
        if (!selected.isEmpty()) {
            footer.addView(button("清空商家", muted, () -> choose.accept("")),
                    new LinearLayout.LayoutParams(-2, -1));
        }
        panel.addView(footer, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    void showRecent(List<String> recent) {
        if (getParent() == null) return;
        list.removeView(placeholder);
        section("最近使用", recent);
        if (list.getChildCount() == 0) {
            placeholder.setText("暂无候选商家，可以手动填写");
            list.addView(placeholder, new LinearLayout.LayoutParams(-1, dp(46)));
        }
    }

    private void section(String title, List<String> names) {
        if (names.isEmpty()) return;
        TextView heading = label(title, 13, muted, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        list.addView(heading, new LinearLayout.LayoutParams(-1, dp(34)));
        for (String name : names) {
            boolean active = selected.equals(MerchantCorrections.key(name));
            TextView item = button(name, active ? accent : ink, () -> choose.accept(name));
            item.setSingleLine(false);
            item.setMaxLines(2);
            item.setMinHeight(dp(48));
            item.setPadding(dp(17), dp(6), dp(10), dp(6));
            item.setSelected(active);
            if (active) item.setText("✓   " + name);
            item.setContentDescription(name);
            list.addView(item, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView row = new TextView(getContext());
        row.setText(text);
        row.setTextSize(size);
        row.setTextColor(color);
        row.setTypeface(ReferenceAssets.text(getContext(), bold ? 600 : 400));
        row.setSingleLine();
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setPadding(dp(17), 0, dp(17), 0);
        return row;
    }

    private TextView button(String title, int color, Runnable action) {
        TextView row = label(title, 15, color, false);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1c7a8da9), null, new ColorDrawable(Color.WHITE)));
        row.setOnClickListener(v -> {
            if (dialog.dismissMenu()) action.run();
        });
        return row;
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        anchor.getLocationInWindow(location);
        int bottom = location[1] + anchor.getHeight();
        getLocationInWindow(location);
        top = Math.max(dp(12), Math.min(height - dp(188), bottom - location[1] + dp(4)));
        int cardWidth = Math.max(0, Math.min(dp(320), width - dp(32)));
        int cardHeight = Math.max(0, Math.min(dp(350), height - top - dp(32)));
        panel.measure(MeasureSpec.makeMeasureSpec(cardWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cardHeight, MeasureSpec.AT_MOST));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int left = (getWidth() - panel.getMeasuredWidth()) / 2;
        panel.layout(left, top, left + panel.getMeasuredWidth(), top + panel.getMeasuredHeight());
    }
}
