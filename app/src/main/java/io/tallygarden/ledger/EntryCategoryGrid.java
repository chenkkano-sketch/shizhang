package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Five columns with the selected parent's optional choices immediately below its row. */
final class EntryCategoryGrid extends LinearLayout {
    private static final int INK = 0xff28282e, GREY = 0xff62636b, COLUMNS = 5;
    private final float scale;
    private final Consumer<CategoryCatalog.Item> pick, create;
    private View selectedRow, selectedChildRow, childPanel;

    EntryCategoryGrid(Context host, float scale, CategoryCatalog catalog, boolean income,
                      CategoryCatalog.Item parent, CategoryCatalog.Item child, boolean expanded,
                      Consumer<CategoryCatalog.Item> pick, Consumer<CategoryCatalog.Item> create) {
        super(host);
        this.scale = scale;
        this.pick = pick;
        this.create = create;
        setOrientation(VERTICAL);
        setPadding(px(19), px(12), px(19), px(12));
        List<CategoryCatalog.Item> roots = catalog.visible(income);
        Set<String> withChildren = new HashSet<>();
        List<CategoryCatalog.Item> children = new ArrayList<>();
        for (CategoryCatalog.Item item : catalog.all(income)) {
            if (item.parentId.isEmpty() || item.hidden) continue;
            withChildren.add(item.parentId);
            if (item.parentId.equals(parent.id)) children.add(item);
        }
        // An existing receipt may have used a category that has since been hidden.
        if (roots.stream().noneMatch(item -> item.id.equals(parent.id))) roots.add(parent);
        if (child != null && children.stream().noneMatch(item -> item.id.equals(child.id))) children.add(child);
        for (int offset = 0; offset <= roots.size(); offset += COLUMNS) {
            LinearLayout row = new LinearLayout(host);
            addView(row, new LayoutParams(-1, px(175)));
            for (int i = offset; i < offset + COLUMNS; i++) {
                View tile;
                if (i < roots.size()) {
                    CategoryCatalog.Item item = roots.get(i);
                    boolean selected = item.id.equals(parent.id);
                    if (selected) selectedRow = row;
                    tile = cell(item, false, selected, withChildren.contains(item.id), () -> pick.accept(item));
                } else if (i == roots.size()) {
                    tile = cell(null, false, false, false, () -> create.accept(null));
                } else tile = new View(host);
                row.addView(tile, new LayoutParams(0, -1, 1));
            }
            if (selectedRow == row && expanded && (!parent.id.isEmpty() || child != null)) {
                addChildren(parent, child, children);
            }
        }
    }

    private void addChildren(CategoryCatalog.Item parent, CategoryCatalog.Item chosen,
                             List<CategoryCatalog.Item> children) {
        LinearLayout panel = new LinearLayout(getContext());
        childPanel = panel;
        panel.setOrientation(VERTICAL);
        panel.setBackground(round(tint(parent.color, .064f), 34));
        panel.setPadding(0, px(6), 0, px(6));
        LayoutParams layout = new LayoutParams(-1, -2);
        layout.bottomMargin = px(6);
        addView(panel, layout);
        if (children.isEmpty()) {
            TextView add = new TextView(getContext());
            add.setText("＋  新增二级分类");
            add.setTextColor(readable(parent.color));
            add.setGravity(Gravity.CENTER);
            add.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(38));
            add.setContentDescription("新增二级分类");
            add.setOnClickListener(v -> create.accept(parent));
            panel.addView(add, new LayoutParams(-1, px(111)));
            return;
        }
        int count = children.size() + (parent.id.isEmpty() ? 0 : 1);
        for (int offset = 0; offset < count; offset += COLUMNS) {
            LinearLayout row = new LinearLayout(getContext());
            panel.addView(row, new LayoutParams(-1, px(154)));
            for (int i = offset; i < offset + COLUMNS; i++) {
                View tile;
                if (i < children.size()) {
                    CategoryCatalog.Item item = children.get(i);
                    boolean selected = chosen != null && item.id.equals(chosen.id);
                    if (selected) selectedChildRow = row;
                    tile = cell(item, true, selected, false, () -> pick.accept(item));
                } else if (i < count) {
                    tile = cell(null, true, false, false, () -> create.accept(parent));
                } else tile = new View(getContext());
                row.addView(tile, new LayoutParams(0, -1, 1));
            }
        }
    }

    // A row can move when the previous panel closes. Scroll only as far as needed
    // to keep the selection and the first row of its children in the viewport.
    void revealIn(ScrollView scroll) {
        addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                removeOnLayoutChangeListener(this);
                if (selectedRow == null) return;
                int top = selectedRow.getTop();
                int bottom = selectedRow.getBottom();
                if (selectedChildRow != null) bottom = childPanel.getTop() + selectedChildRow.getBottom();
                else if (childPanel != null) bottom = Math.min(childPanel.getBottom(), childPanel.getTop() + px(160));
                int available = scroll.getHeight();
                int target = Math.min(scroll.getScrollY(), Math.max(0, top - px(21)));
                scroll.scrollTo(0, Math.max(target, bottom + px(19) - available));
            }
        });
    }

    private View cell(CategoryCatalog.Item item, boolean child, boolean selected, boolean more, Runnable action) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setClipChildren(false);
        cell.setGravity(Gravity.CENTER);
        String title = item == null ? "新增" : item.name;
        int color = item == null ? GREY : item.color;
        int side = child ? 86 : 104;
        View badge = new Badge(item == null ? "add" : item.icon, color, item == null ? Color.WHITE : item.background, child, selected, more);
        cell.addView(badge, new LayoutParams(px(side), px(side)));
        TextView label = new TextView(getContext());
        label.setText(title);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        label.setTextColor(selected ? readable(color) : item == null ? GREY : INK);
        label.setTypeface(Typeface.create("sans-serif", selected ? Typeface.BOLD : Typeface.NORMAL));
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(child ? 34 : 36));
        label.setPadding(px(4), 0, px(4), 0);
        LayoutParams size = new LayoutParams(-1, px(48));
        size.topMargin = px(4);
        cell.addView(label, size);
        cell.setSelected(selected);
        cell.setContentDescription(item == null ? child ? "新增二级分类" : "新增一级分类"
                : child ? "二级分类 " + title + (selected ? "，再次点按取消" : "") : title);
        cell.setOnClickListener(v -> action.run());
        TransactionEditor.pressScale(cell, .93f);
        return cell;
    }

    private final class Badge extends View {
        final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        final String key;
        final int color, background;
        final boolean child, active, more;

        Badge(String key, int color, int background, boolean child, boolean active, boolean more) {
            super(EntryCategoryGrid.this.getContext());
            this.key = key;
            this.color = color;
            this.background = background;
            this.child = child;
            this.active = active;
            this.more = more;
        }

        @Override protected void onDraw(Canvas canvas) {
            float center = getWidth() / 2f;
            brush.setStyle(Paint.Style.FILL);
            brush.setColor(background);
            canvas.drawCircle(center, center, center, brush);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(px(active ? 5 : 2));
            brush.setColor(active ? readable(color) : child ? 0x0d42434b : 0xffeeeeef);
            canvas.drawCircle(center, center, center - brush.getStrokeWidth() / 2f, brush);
            float size = getWidth() * (child ? .70f : .65f);
            float offset = center - size / 2;
            TransactionEditor.drawGlyph(canvas, key, brush, color, offset, offset, size);
            if (more || child && active) {
                float pos = center * 1.70f;
                float radius = center * (child ? .34f : .32f);
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(Color.WHITE);
                canvas.drawCircle(pos, pos, radius + px(4), brush);
                brush.setColor(active ? readable(color) : 0xffa4a6ad);
                canvas.drawCircle(pos, pos, radius, brush);
                brush.setColor(Color.WHITE);
                if (child) {
                    TransactionEditor.drawGlyph(canvas, "check", brush, Color.WHITE,
                            pos - radius * .72f, pos - radius * .72f, radius * 1.44f);
                } else {
                    for (int i = -1; i <= 1; i++) canvas.drawCircle(pos + i * radius * .48f, pos, radius * .13f, brush);
                }
            }
        }
    }

    private static int tint(int color, float mix) {
        return Color.rgb(255 - Math.round((255 - Color.red(color)) * mix),
                255 - Math.round((255 - Color.green(color)) * mix),
                255 - Math.round((255 - Color.blue(color)) * mix));
    }

    private static int readable(int color) {
        float factor = Color.luminance(color) > .45f ? .5f : .8f;
        return Color.rgb((int) (Color.red(color) * factor), (int) (Color.green(color) * factor),
                (int) (Color.blue(color) * factor));
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(px(radius));
        return background;
    }

    private int px(int value) { return Math.round(value * scale); }
}
