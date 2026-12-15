package io.tallygarden.ledger;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;

/** Platform shortcuts shared by the transaction and quick-template editors. */
final class FrequentAppStrip extends HorizontalScrollView {
    private final LinearLayout cells;
    private final int ink, secondary;
    private final float scale;

    FrequentAppStrip(Context host, List<FrequentApps.Item> apps, float scale, int inset, boolean dark,
                     Consumer<FrequentApps.Item> select) {
        this(host, apps, scale, inset, dark, true, select);
    }

    FrequentAppStrip(Context host, List<FrequentApps.Item> apps, float scale, int inset, boolean dark, boolean captions,
                     Consumer<FrequentApps.Item> select) {
        super(host);
        this.scale = scale;
        ink = ThemeColors.text(dark, 0xff1c1c1e);
        secondary = ThemeColors.text(dark, 0xff686a70);
        setHorizontalScrollBarEnabled(false);
        setHorizontalFadingEdgeEnabled(true);
        setFadingEdgeLength(px(42));
        setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        cells = new LinearLayout(host);
        cells.setPadding(inset, 0, inset, 0);
        cells.setClipChildren(false);
        for (FrequentApps.Item app : apps) {
            LinearLayout cell = new LinearLayout(host);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setTag(app);
            cell.setGravity(captions ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER);
            cell.setClipChildren(false);
            cell.setPadding(0, captions ? px(16) : 0, 0, 0);
            FrequentAppIcon logo = new FrequentAppIcon(host);
            logo.bind(app);
            cell.addView(logo, new LinearLayout.LayoutParams(px(146), px(146)));
            if (captions) {
                TextView label = new TextView(host);
                label.setText(app.name);
                label.setTextColor(secondary);
                label.setIncludeFontPadding(false);
                label.setGravity(Gravity.CENTER);
                label.setSingleLine();
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setAutoSizeTextTypeUniformWithConfiguration(px(28), px(34), 1, TypedValue.COMPLEX_UNIT_PX);
                LinearLayout.LayoutParams caption = new LinearLayout.LayoutParams(px(180), px(56));
                caption.topMargin = px(2);
                cell.addView(label, caption);
            }
            cell.setOnClickListener(view -> select.accept(app));
            TransactionEditor.pressScale(cell, .92f);
            cells.addView(cell, new LinearLayout.LayoutParams(px(192), -1));
        }
        addView(cells, new LayoutParams(-2, -1));
    }

    void highlight(String appName, int color) {
        for (int i = 0; i < cells.getChildCount(); i++) {
            LinearLayout cell = (LinearLayout) cells.getChildAt(i);
            FrequentApps.Item app = (FrequentApps.Item) cell.getTag();
            boolean selected = app.name.equals(appName);
            boolean reveal = selected && !cell.isSelected();
            cell.setSelected(selected);
            cell.setContentDescription(selected ? "取消选择" + app.name : "选择" + app.name);
            ((FrequentAppIcon) cell.getChildAt(0)).setSelectionColor(selected ? color : 0);
            if (cell.getChildCount() > 1) ((TextView) cell.getChildAt(1)).setTextColor(selected ? ink : secondary);
            if (reveal) post(() -> {
                if (cell.isSelected() && (cell.getLeft() < getScrollX() || cell.getRight() > getScrollX() + getWidth())) {
                    scrollTo(cell.getLeft() - (getWidth() - cell.getWidth()) / 2, 0);
                }
            });
        }
    }

    private int px(int units) { return Math.round(units * scale); }
}
