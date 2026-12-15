package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class CategoryPages {
    private static final int WHITE = 0xfffefefe;
    private final int paper, card, ink, grey, light, blue, red;
    static final int[] COLORS = {
            0xffe66212, 0xffc28408, 0xffd87651, 0xff9c6a50, 0xffe94549, 0xffe0457b, 0xff8958fb, 0xff695acc, 0xff526af2,
            0xff2a7fec, 0xff0097cd, 0xff0b90ae, 0xff08a0a3, 0xff1ba16b, 0xff16a34a, 0xff609e17, 0xff64748b, 0xff929398
    };

    private final Activity host;
    private final CategoryCatalog catalog;
    private final Ledger ledger;
    private final CategoryCatalog.Item parent;
    private final Runnable afterChange;
    private final float scale;
    private final boolean dark;
    private Dialog page;
    private boolean income;
    private FrameLayout surface;
    private LinearLayout undoBanner;
    private ScrollView scroll;
    private LinearLayout items;

    static Dialog show(Activity host, Ledger ledger, boolean income, Runnable afterChange) {
        return new CategoryPages(host, ledger, income, null, afterChange).open();
    }

    static void create(Activity host, boolean income, CategoryCatalog.Item parent, Consumer<CategoryCatalog.Item> onSaved) {
        CategoryPages categories = new CategoryPages(host, null, income, parent, null);
        categories.new Editor(null, onSaved).open();
    }

    private CategoryPages(Activity host, Ledger ledger, boolean income, CategoryCatalog.Item parent, Runnable afterChange) {
        this.host = host;
        this.catalog = new CategoryCatalog(host);
        this.ledger = ledger;
        this.income = income;
        this.parent = parent;
        this.afterChange = afterChange;
        dark = ThemeColors.dark(host);
        paper = dark ? 0xff0d0d0f : 0xfff1f1f3;
        card = dark ? 0xff1c1c1f : WHITE;
        ink = dark ? 0xfff2f2f4 : 0xff1c1c1e;
        grey = dark ? 0xffb4b4bc : 0xff6c6d73;
        light = dark ? 0xff303035 : 0xffefeff2;
        blue = dark ? 0xff70acff : 0xff0b63de;
        red = dark ? 0xffff827a : 0xffbb3f12;
        scale = Math.min(LedgerModal.hostWidth(host), host.getResources().getDisplayMetrics().heightPixels) / 1080f;
    }

    private Dialog open() {
        page = new Dialog(host, dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        ScrollView screen = new ScrollView(host);
        screen.setBackgroundColor(paper);
        screen.setVerticalScrollBarEnabled(false);
        screen.setOverScrollMode(View.OVER_SCROLL_NEVER);
        screen.setClipToPadding(false);
        scroll = screen;
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        screen.addView(content, new ScrollView.LayoutParams(-1, -2));
        add(content, header(), 102, 54, 138);
        TextView title = text(parent == null ? "分类管理" : "二级分类", 90, ink, true);
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER_VERTICAL);
        add(content, title, 38, 68, 120);
        String hint = parent == null ? "点分类编辑，点「二级」管理子分类。按住右侧把手拖动排序。"
                : parent.hidden ? "一级分类已隐藏，恢复后才能在记账时选择这些二级分类。"
                : "记账时可只选一级分类。点二级分类编辑，按住右侧把手拖动排序。";
        TextView intro = text(hint, 41, grey, false);
        intro.setGravity(Gravity.TOP);
        intro.setLineSpacing(px(10), 1f);
        add(content, intro, 22, 68, -2);
        if (parent == null) {
            LinearLayout.LayoutParams modeSize = new LinearLayout.LayoutParams(px(474), px(138));
            modeSize.setMargins(px(48), px(39), 0, 0);
            content.addView(new Segments(), modeSize);
        } else {
            LinearLayout path = row();
            path.addView(badge(parent), new LinearLayout.LayoutParams(px(88), px(88)));
            TextView name = text((income ? "收入" : "支出") + "  /  " + parent.name, 46, ink, true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            pad(name, 26, 0, 0, 0);
            path.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            add(content, path, 44, 68, 99);
        }
        items = column();
        items.setClipChildren(false);
        items.setClipToPadding(false);
        add(content, items, 47, 48, -2);
        add(content, new View(host), 0, 0, 44);
        renderItems();
        surface = new FrameLayout(host);
        surface.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        page.setContentView(surface);
        Window window = page.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(paper));
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(paper);
            int icons = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(icons | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        }
        surface.setBackgroundColor(paper);
        DialogMotion.page(page, surface);
        page.show();
        if (window != null) window.setLayout(-1, -1);
        if (Build.VERSION.SDK_INT >= 30) {
            screen.setOnApplyWindowInsetsListener((target, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                target.setPadding(bars.left, Math.max(0, bars.top - px(72)), bars.right, bars.bottom);
                return insets;
            });
            screen.requestApplyInsets();
        }
        return page;
    }

    private View header() {
        LinearLayout header = row();
        header.addView(roundGlass("back", "返回", page::dismiss), new LinearLayout.LayoutParams(px(138), px(138)));
        header.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        header.addView(roundGlass("add", parent == null ? "新增一级分类" : "新增二级分类", () -> edit(null)),
                new LinearLayout.LayoutParams(px(138), px(138)));
        return header;
    }

    private String newCategoryTitle() {
        if (parent != null) return "新增二级分类";
        return income ? "新增收入分类" : "新增支出分类";
    }

    private View roundGlass(String glyph, String description, Runnable action) {
        float density = host.getResources().getDisplayMetrics().density;
        GlassSurface surface = new GlassSurface(host, px(69) / density);
        surface.setTint(0xf6ffffff);
        surface.setBackground(shape(card, 70));
        surface.setElevation(px(14));
        surface.addView(new Symbol(glyph, ink), new FrameLayout.LayoutParams(px(62), px(62), Gravity.CENTER));
        surface.setContentDescription(description);
        surface.setOnClickListener(view -> action.run());
        return surface;
    }

    private void renderItems() {
        items.removeAllViews();
        List<CategoryCatalog.Item> visible = new ArrayList<>(), hidden = new ArrayList<>();
        Map<String, Integer> childCounts = new HashMap<>();
        String scope = parent == null ? "" : parent.id;
        for (CategoryCatalog.Item item : catalog.all(income)) {
            if (item.parentId.equals(scope)) (item.hidden ? hidden : visible).add(item);
            if (parent == null && !item.parentId.isEmpty()) childCounts.merge(item.parentId, 1, Integer::sum);
        }
        // The draggable container only holds visible siblings. The add button and hidden
        // section must never affect the drop index, even when scrolling at the edges.
        LinearLayout rows = column();
        rows.setClipChildren(false);
        add(items, rows, 0, 0, -2);
        for (CategoryCatalog.Item item : visible) {
            LinearLayout row = categoryRow(item, childCounts.getOrDefault(item.id, 0));
            add(rows, row, rows.getChildCount() == 0 ? 0 : 30, 0, 192);
            if (visible.size() > 1) attachDragHandle(rows, row, item, visible);
        }
        add(items, addCategoryRow(), visible.isEmpty() ? 0 : 30, 0, 192);
        if (!hidden.isEmpty()) {
            add(items, text("已隐藏 · 记账时不显示", 40, grey, true), 70, 18, -2);
            for (CategoryCatalog.Item item : hidden) {
                add(items, categoryRow(item, childCounts.getOrDefault(item.id, 0)), 30, 0, 192);
            }
        }
    }

    private View addCategoryRow() {
        LinearLayout entry = row();
        pad(entry, 37, 0, 38, 0);
        entry.setBackground(touch(card, 72));
        entry.setElevation(px(13));
        FrameLayout plus = new FrameLayout(host);
        plus.setBackground(shape(light, 34));
        plus.addView(new Symbol("add", blue), new FrameLayout.LayoutParams(px(72), px(72), Gravity.CENTER));
        entry.addView(plus, new LinearLayout.LayoutParams(px(130), px(130)));
        LinearLayout names = column();
        add(names, text(newCategoryTitle(), 48, ink, true), 0, 0, -2);
        add(names, text("自定义名称、图标和颜色", 38, grey, false), 14, 0, -2);
        LinearLayout.LayoutParams nameSize = new LinearLayout.LayoutParams(0, -2, 1);
        nameSize.leftMargin = px(37);
        entry.addView(names, nameSize);
        entry.addView(new Symbol("next", grey), new LinearLayout.LayoutParams(px(67), px(68)));
        entry.setOnClickListener(view -> edit(null));
        return entry;
    }

    private int usage(CategoryCatalog.Item item) {
        return parent == null ? ledger.categoryUsage(income, item.name)
                : ledger.subcategoryUsage(income, parent.name, item.name);
    }

    private Symbol badge(CategoryCatalog.Item item) {
        Symbol symbol = new Symbol(item.icon, item.color);
        GradientDrawable glyphSurface = shape(item.background, 29);
        glyphSurface.setStroke(Math.max(1, px(2)), 0x22818187);
        symbol.setBackground(glyphSurface);
        return symbol;
    }

    private LinearLayout categoryRow(CategoryCatalog.Item item, int childCount) {
        LinearLayout entry = row();
        pad(entry, 40, 0, 20, 0);
        entry.setBackground(touch(card, 72));
        entry.setElevation(px(13));
        entry.setTag(item.id);
        entry.setOnClickListener(view -> edit(item));
        Symbol symbol = badge(item);
        entry.addView(symbol, new LinearLayout.LayoutParams(px(114), px(114)));
        LinearLayout names = column();
        TextView label = text(item.name, 49, ink, true);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(label);
        add(names, text("记过 " + usage(item) + " 笔", 38, grey, false), 16, 0, -2);
        LinearLayout.LayoutParams labelSize = new LinearLayout.LayoutParams(0, -2, 1);
        labelSize.setMargins(px(34), 0, px(16), 0);
        entry.addView(names, labelSize);
        if (parent == null) {
            LinearLayout children = row();
            children.setGravity(Gravity.CENTER);
            children.setBackground(touch(dark ? 0xff203657 : 0xffedf4ff, 55));
            children.addView(text("二级 " + childCount, 39, blue, true));
            children.addView(new Symbol("next", blue), new LinearLayout.LayoutParams(px(44), px(44)));
            children.setContentDescription("管理" + item.name + "的二级分类，共" + childCount + "个");
            children.setOnClickListener(view -> new CategoryPages(host, ledger, income, item, this::rerender).open());
            entry.addView(children, new LinearLayout.LayoutParams(px(240), px(112)));
        }
        if (item.hidden) {
            symbol.setAlpha(.52f);
            label.setAlpha(.65f);
            TextView restore = text("恢复", 40, blue, true);
            restore.setGravity(Gravity.CENTER);
            restore.setBackground(touch(card, 55));
            restore.setContentDescription("恢复" + item.name);
            restore.setOnClickListener(view -> changeVisibility(item.id, false, null));
            entry.addView(restore, new LinearLayout.LayoutParams(px(146), px(128)));
        }
        return entry;
    }

    private void attachDragHandle(LinearLayout rows, LinearLayout row, CategoryCatalog.Item item,
                                  List<CategoryCatalog.Item> visible) {
        int source = rows.indexOfChild(row);
        Symbol handle = new Symbol("drag", 0xff929399);
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        handle.setContentDescription("拖动排序 " + item.name);
        row.addView(handle, new LinearLayout.LayoutParams(px(146), -1));
        IntConsumer move = destination -> {
            if (source == destination) return;
            catalog.move(income, item.id, visible.get(destination).id, destination > source);
            rerender();
        };
        handle.setOnClickListener(view -> LedgerModal.reorder(host, item.name, source, visible.size(), move));
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float start;
            private WalletReorder.Drag drag;

            @Override public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    start = event.getRawY();
                    rows.requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_MOVE && drag == null
                        && Math.abs(event.getRawY() - start) > ViewConfiguration.get(host).getScaledTouchSlop()) {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    int step = rows.getChildAt(1).getTop() - rows.getChildAt(0).getTop();
                    drag = new WalletReorder.Drag(rows, source, step, start, px(30));
                }
                if (drag != null) {
                    if (drag.update(event)) {
                        int destination = drag.finish();
                        drag = null;
                        move.accept(destination);
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    rows.requestDisallowInterceptTouchEvent(false);
                    if (action == MotionEvent.ACTION_UP) view.performClick();
                }
                return true;
            }
        });
    }

    private void rerender() {
        int position = scroll.getScrollY();
        renderItems();
        scroll.post(() -> scroll.scrollTo(0, position));
        if (afterChange != null) afterChange.run();
    }

    private void showCategoryNotice(String message, Runnable undo) {
        if (undoBanner != null) surface.removeView(undoBanner);
        LinearLayout banner = row();
        undoBanner = banner;
        banner.setBackground(shape(card, 100));
        banner.setMinimumHeight(px(181));
        pad(banner, 44, 30, 22, 30);
        WalletArtwork.shadow(banner, px(100), 0, px(28), 0xff75757e);
        View icon;
        if (undo == null) {
            icon = new Symbol("confirmation", 0xff128142);
        } else {
            WalletArtwork.Icon eye = new WalletArtwork.Icon(host, "eye", 0xff128142, 1f, false);
            eye.setAlternate(true);
            eye.setScaleX(-1f);
            icon = eye;
        }
        LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(px(64), px(64));
        badge.rightMargin = px(31);
        banner.addView(icon, badge);
        TextView copy = text(message, 45, ink, true);
        copy.setLineSpacing(px(8), 1f);
        banner.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        if (undo != null) {
            TextView action = text("撤销", 44, blue, true);
            action.setGravity(Gravity.CENTER);
            action.setBackground(touch(card, 55));
            action.setOnClickListener(view -> undo.run());
            banner.addView(action, new LinearLayout.LayoutParams(px(153), px(111)));
        }
        WindowInsets insets = surface.getRootWindowInsets();
        int top = insets == null ? px(72) : Build.VERSION.SDK_INT >= 30
                ? insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top
                : insets.getSystemWindowInsetTop();
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        bounds.setMargins(px(72), top + px(26), px(72), 0);
        banner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        surface.addView(banner, bounds);
        banner.postDelayed(() -> clearUndoBanner(banner), 4_000);
    }

    private void clearUndoBanner(LinearLayout banner) {
        if (undoBanner != banner) return;
        surface.removeView(banner);
        undoBanner = null;
    }

    private void changeVisibility(String id, boolean hidden, Runnable onSaved) {
        try {
            CategoryCatalog.Item current = catalog.find(income, id);
            if (current == null || current.hidden == hidden) return;
            catalog.setHidden(income, current, hidden);
            if (onSaved != null) onSaved.run();
            rerender();
            if (hidden) {
                int usage = usage(current);
                String retention = usage > 0 ? "，原有 " + usage + " 笔账照常显示" : "";
                showCategoryNotice("已隐藏「" + current.name + "」" + retention,
                        () -> changeVisibility(current.id, false, null));
            } else {
                showCategoryNotice("已恢复「" + current.name + "」", null);
            }
        } catch (IllegalArgumentException failure) {
            Toast.makeText(host, failure.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void edit(CategoryCatalog.Item existing) {
        new Editor(existing, saved -> {
            rerender();
            if (existing == null) {
                View added = items.findViewWithTag(saved.id);
                if (added != null) added.post(() -> {
                    added.requestRectangleOnScreen(new android.graphics.Rect(0, 0, added.getWidth(), added.getHeight()));
                    added.announceForAccessibility("已新增" + saved.name);
                });
            }
        }).open();
    }

    private final class Editor {
        private final CategoryCatalog.Item old;
        private final Consumer<CategoryCatalog.Item> onSaved;
        private final Dialog popup = new Dialog(host);
        private final LinearLayout colorGrid = column();
        private EditText name;
        private FieldError nameError;
        private FrameLayout sample;
        private TextView sampleName, foregroundChoice, backgroundChoice;
        private String icon;
        private boolean pickedIcon;
        private int color, background;
        private final int initialColor;

        Editor(CategoryCatalog.Item existing, Consumer<CategoryCatalog.Item> onSaved) {
            old = existing;
            this.onSaved = onSaved;
            icon = existing == null ? "tag" : existing.icon;
            initialColor = existing != null ? existing.color : parent == null ? 0xff138a72 : parent.color;
            color = initialColor;
            background = existing == null ? Color.WHITE : existing.background;
        }

        private String title() {
            if (old == null) return newCategoryTitle();
            return parent == null ? "编辑一级分类" : "编辑二级分类";
        }

        void open() {
            LinearLayout panel = column();
            panel.setBackground(shape(card, 88));
            panel.setClipToOutline(true);
            pad(panel, 60, 48, 60, 0);
            View handle = new View(host);
            handle.setBackground(shape(0xff64666b, 7));
            LinearLayout.LayoutParams handleSize = new LinearLayout.LayoutParams(px(96), px(12));
            handleSize.gravity = Gravity.CENTER_HORIZONTAL;
            panel.addView(handle, handleSize);
            TextView title = text(title(), 54, ink, true);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
            add(panel, title, 34, 0, 98);
            if (parent != null) {
                TextView path = text((income ? "收入" : "支出") + "  /  " + parent.name, 39, grey, false);
                path.setGravity(Gravity.CENTER);
                path.setSingleLine();
                path.setEllipsize(TextUtils.TruncateAt.END);
                add(panel, path, 0, 0, 62);
            }
            ScrollView form = new ScrollView(host);
            form.setVerticalScrollBarEnabled(false);
            form.setVerticalFadingEdgeEnabled(true);
            form.setFadingEdgeLength(px(42));
            form.setOverScrollMode(View.OVER_SCROLL_NEVER);
            form.setClipToPadding(false);
            panel.addView(form, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout fields = column();
            fields.setClipChildren(false);
            fields.setClipToPadding(false);
            form.addView(fields, new ScrollView.LayoutParams(-1, -2));
            sample = new FrameLayout(host);
            sample.setElevation(px(24));
            sample.setContentDescription("更换分类图标");
            sample.setOnClickListener(view -> chooseIcon());
            boolean compact = host.getWindow().getDecorView().getHeight() < px(1680);
            int badgeSize = px(compact ? 132 : 192);
            LinearLayout.LayoutParams sampleSize = new LinearLayout.LayoutParams(badgeSize, badgeSize);
            sampleSize.setMargins(0, px(compact ? 15 : 34), 0, 0);
            sampleSize.gravity = Gravity.CENTER_HORIZONTAL;
            fields.addView(sample, sampleSize);
            sampleName = text("", 45, ink, true);
            sampleName.setGravity(Gravity.CENTER);
            sampleName.setSingleLine();
            sampleName.setEllipsize(TextUtils.TruncateAt.END);
            if (!compact) add(fields, sampleName, 25, 0, 68);
            add(fields, text("分类名称", 40, grey, true), compact ? 16 : 36, 13, 55);
            name = new EditText(host);
            name.setContentDescription("分类名称");
            name.setSingleLine(true);
            name.setInputType(InputType.TYPE_CLASS_TEXT);
            name.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(45));
            name.setTextColor(ink);
            name.setHintTextColor(0xff92939a);
            name.setHint(parent != null ? "输入二级分类名称（最多 24 个字）" :
                    income ? "例如稿费、红包（最多 24 个字）" : "例如宠物、房贷、奶茶（最多 24 个字）");
            name.setText(old == null ? "" : old.name);
            name.setBackground(shape(light, 42));
            pad(name, 39, 0, 34, 0);
            name.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                    updatePreviewName();
                    updateHeading(form, title);
                }
                @Override public void afterTextChanged(Editable text) {}
            });
            form.setOnScrollChangeListener((view, x, y, previousX, previousY) -> updateHeading(form, title));
            add(fields, name, 23, 0, 144);
            nameError = new FieldError(fields, name);
            LinearLayout picker = row();
            picker.setBackground(touch(light, 42));
            pad(picker, 39, 0, 32, 0);
            picker.addView(text("更换图标", 44, ink, true));
            TextView sources = text("图标库、相册、文字", 38, grey, false);
            sources.setGravity(Gravity.END);
            pad(sources, 0, 0, 16, 0);
            picker.addView(sources, new LinearLayout.LayoutParams(0, -2, 1));
            picker.addView(new Symbol("next", grey), new LinearLayout.LayoutParams(px(48), px(48)));
            picker.setOnClickListener(view -> chooseIcon());
            add(fields, picker, 27, 0, 144);
            foregroundChoice = colorRow(fields, "图标颜色", true);
            add(fields, colorGrid, 8, 0, -2);
            backgroundChoice = colorRow(fields, "图标底色", false);
            if (old != null) {
                int count = usage(old);
                boolean hasChildren = parent == null && !catalog.children(income, old.id).isEmpty();
                if (count > 0 || hasChildren || old.builtIn) {
                    String message = count > 0 ? "已有 " + count + " 笔账使用这个分类，更名会同步更新这些账。"
                            : hasChildren ? "还有二级分类，暂时无法删除。" : "内置分类可以隐藏，无法删除。";
                    if (hasChildren && !old.hidden) message += "隐藏后，下属二级分类也会一起隐藏。";
                    TextView note = text(message, 38, grey, false);
                    note.setLineSpacing(px(7), 1f);
                    add(fields, note, 42, 13, -2);
                } else {
                    add(fields, option("删除分类", this::confirmRemoval, true), 36, 0, 124);
                }
            }
            add(fields, new View(host), 0, 0, 24);
            TextView save = option("保存", this::save, false);
            save.setTextColor(card);
            save.setBackground(touch(ink, 76));
            LinearLayout footer = row();
            if (old != null) {
                TextView visibility = option(old.hidden ? "恢复" : "隐藏",
                        () -> changeVisibility(old.id, !old.hidden, popup::dismiss), !old.hidden);
                visibility.setTextColor(old.hidden ? blue : red);
                footer.addView(visibility, new LinearLayout.LayoutParams(px(252), -1));
            } else {
                footer.addView(option("取消", popup::dismiss, false), new LinearLayout.LayoutParams(px(252), -1));
            }
            footer.addView(new View(host), new LinearLayout.LayoutParams(px(27), 1));
            footer.addView(save, new LinearLayout.LayoutParams(0, -1, 1));
            add(panel, footer, 28, 0, 150);
            add(panel, new View(host), 0, 0, 48);
            preview();
            panel.setFocusableInTouchMode(true);
            popup.requestWindowFeature(Window.FEATURE_NO_TITLE);
            popup.setContentView(panel);
            popup.setCanceledOnTouchOutside(true);
            Window window = popup.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setDimAmount(.34f);
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            }
            DialogMotion.sheet(popup, panel);
            popup.show();
            if (window != null) {
                window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                window.setLayout(-1, Math.min(px(old == null ? 1800 : 1930),
                        host.getWindow().getDecorView().getHeight() - px(48)));
                WindowManager.LayoutParams attrs = window.getAttributes();
                attrs.y = 0;
                window.setAttributes(attrs);
            }
            panel.requestFocus();
        }

        private TextView option(String title, Runnable action, boolean warning) {
            TextView view = text(title, 44, warning ? red : ink, true);
            view.setGravity(Gravity.CENTER);
            view.setBackground(touch(light, 76));
            view.setOnClickListener(clicked -> action.run());
            return view;
        }

        private TextView colorRow(LinearLayout fields, String title, boolean foreground) {
            LinearLayout line = row();
            line.setBackground(touch(card, 34));
            pad(line, 14, 0, 20, 0);
            line.addView(text(title, 42, ink, true));
            TextView value = text("", 38, blue, false);
            value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            value.setCompoundDrawablePadding(px(16));
            line.addView(value, new LinearLayout.LayoutParams(0, -1, 1));
            line.addView(new Symbol("next", grey), new LinearLayout.LayoutParams(px(48), px(48)));
            line.setOnClickListener(v -> CategoryColorPicker.show(host, title, CategoryIcons.base(icon),
                    background, image() ? CategoryIcons.foreground(icon) : Integer.valueOf(color), foreground, chosen -> {
                        if (foreground) chooseInk(chosen);
                        else {
                            background = chosen;
                            preview();
                        }
                    }));
            add(fields, line, foreground ? 18 : 0, 0, 115);
            return value;
        }

        private void colorValue(TextView value, Integer chosen) {
            value.setText(chosen == null ? "原色  ·  自定义" : CategoryIcons.hex(chosen) + "  ·  自定义");
            GradientDrawable dot = chosen == null ? null : shape(chosen, 22);
            if (dot != null) {
                dot.setBounds(0, 0, px(43), px(43));
                dot.setStroke(Math.max(1, px(2)), 0x55919198);
            }
            value.setCompoundDrawables(null, null, dot, null);
        }

        private boolean image() {
            return CategoryIcons.base(icon).startsWith(FrequentApps.IMAGE);
        }

        private void chooseInk(Integer chosen) {
            color = chosen == null ? initialColor : chosen;
            if (image()) icon = CategoryIcons.tinted(icon, chosen);
            preview();
        }

        private void chooseIcon() {
            // A new category's placeholder tag should not open the picker halfway down in “其他”.
            CategoryIcons.show(host, old == null && !pickedIcon ? null : CategoryIcons.base(icon), color, background, selected -> {
                if (!popup.isShowing()) return;
                icon = selected;
                pickedIcon = true;
                preview();
            });
        }

        private void preview() {
            GradientDrawable badge = shape(background, 49);
            badge.setStroke(Math.max(1, px(3)), 0x26818187);
            sample.setBackground(badge);
            sample.removeAllViews();
            sample.addView(new Symbol(icon, color), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            Integer current = image() ? CategoryIcons.foreground(icon) : Integer.valueOf(color);
            colorValue(foregroundChoice, current);
            colorValue(backgroundChoice, background);
            updatePreviewName();
            colorGrid.removeAllViews();
            for (int initial = 0; initial < COLORS.length; initial += 9) {
                LinearLayout row = row();
                for (int index = initial; index < initial + 9; index++) {
                    int value = COLORS[index];
                    boolean active = current != null && value == current;
                    Symbol swatch = new Symbol(active ? "dotSelected" : "dot", value);
                    swatch.setContentDescription("颜色 " + (index + 1));
                    swatch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    if (active) {
                        GradientDrawable ring = shape(card, 50);
                        ring.setStroke(px(6), ink);
                        swatch.setBackground(ring);
                    }
                    swatch.setOnClickListener(view -> chooseInk(value));
                    addSquare(row, swatch, 95);
                }
                add(colorGrid, row, initial == 0 ? 0 : 21, 0, 98);
            }
        }

        private void updatePreviewName() {
            String value = name.getText().toString().trim();
            sampleName.setText(value.isEmpty() ? "起个名字" : value);
            sampleName.setTextColor(value.isEmpty() ? 0xff92939a : ink);
        }

        private void updateHeading(ScrollView form, TextView heading) {
            if (old == null) return;
            boolean compact = sampleName.getBottom() > 0 && form.getScrollY() >= sampleName.getBottom() - px(18);
            String label = name.getText().toString().trim();
            heading.setText(compact && !label.isEmpty() ? label : title());
        }

        private void addSquare(LinearLayout row, View square, int size) {
            FrameLayout cell = new FrameLayout(host);
            cell.addView(square, new FrameLayout.LayoutParams(px(size), px(Math.min(size, 104)), Gravity.CENTER));
            row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }

        private void save() {
            String chosen = name.getText().toString().trim();
            String id = old == null ? null : old.id;
            boolean hidden = old != null && old.hidden;
            CategoryCatalog.Item saved;
            try {
                saved = catalog.saveItem(income, parent == null ? "" : parent.id, id, chosen,
                        icon, color, background, hidden, old == null ? null : (from, to) -> {
                            if (parent == null) ledger.renameCategory(income, from, to);
                            else ledger.renameSubcategory(income, parent.name, from, to);
                        });
            } catch (IllegalArgumentException failure) {
                nameError.show(failure.getMessage());
                return;
            } catch (SQLiteException failure) {
                Toast.makeText(host, "暂时无法更新已有流水，请重试", Toast.LENGTH_SHORT).show();
                return;
            }
            popup.dismiss();
            onSaved.accept(saved);
        }

        private void confirmRemoval() {
            LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除「" + old.name + "」？",
                    "删除后无法恢复。暂时不用的分类可以先隐藏。", "保留", "删除", () -> {
                        try {
                            if (usage(old) > 0) throw new IllegalArgumentException("已有流水使用这个分类，可以先隐藏");
                            if (!income && BookExtras.usesCategory(ledger.extras(), old)) {
                                throw new IllegalArgumentException("随手记正在使用这个分类，请先修改模板");
                            }
                            catalog.remove(income, old.id);
                            popup.dismiss();
                            rerender();
                        } catch (IllegalArgumentException failure) {
                            Toast.makeText(host, failure.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
        }
    }

    private final class Segments extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextView expense, revenue;
        private float position;
        private ValueAnimator transition;

        Segments() {
            super(host);
            setWillNotDraw(false);
            setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable rim = shape(dark ? card : 0xfff7f7f8, 72);
            rim.setStroke(px(11), card);
            setBackground(rim);
            setElevation(px(15));
            pad(this, 12, 12, 12, 12);
            expense = text("支出", 47, income ? grey : ink, true);
            revenue = text("收入", 47, income ? ink : grey, true);
            for (TextView label : new TextView[]{expense, revenue}) {
                label.setGravity(Gravity.CENTER);
                addView(label, new LayoutParams(0, -1, 1));
            }
            position = income ? 1f : 0f;
            expense.setSelected(!income);
            revenue.setSelected(income);
            expense.setOnClickListener(view -> select(false));
            revenue.setOnClickListener(view -> select(true));
        }

        private void select(boolean next) {
            if (income == next) return;
            if (undoBanner != null) clearUndoBanner(undoBanner);
            income = next;
            expense.setTextColor(next ? grey : ink);
            expense.setSelected(!next);
            revenue.setTextColor(next ? ink : grey);
            revenue.setSelected(next);
            if (transition != null) transition.cancel();
            transition = ValueAnimator.ofFloat(position, next ? 1f : 0f);
            transition.setDuration(250);
            transition.setInterpolator(new OvershootInterpolator(.8f));
            transition.addUpdateListener(animator -> {
                position = (float) animator.getAnimatedValue();
                invalidate();
            });
            transition.start();
            renderItems();
            scroll.scrollTo(0, 0);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float pad = px(12), width = (getWidth() - pad * 2) / 2f;
            float left = pad + width * position;
            paint.setColor(dark ? 0xff414146 : WHITE);
            canvas.drawRoundRect(left, pad, left + width, getHeight() - pad, px(58), px(58), paint);
        }
    }

    private final class Symbol extends View {
        private final String glyph;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Symbol(String glyph, int color) {
            super(host);
            this.glyph = glyph;
            this.color = color;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            if (glyph.equals("dot") || glyph.equals("dotSelected")) {
                paint.setColor(color);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, size * .34f, paint);
                if (glyph.equals("dotSelected")) {
                    paint.setColor(WHITE);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(px(4));
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    path.rewind();
                    path.moveTo(getWidth() * .365f, getHeight() * .51f);
                    path.lineTo(getWidth() * .465f, getHeight() * .61f);
                    path.lineTo(getWidth() * .65f, getHeight() * .426f);
                    canvas.drawPath(path, paint);
                }
                return;
            }
            if (!glyph.equals("back") && !glyph.equals("next") && !glyph.equals("add") && !glyph.equals("drag")) {
                if (!glyph.equals("confirmation")) size *= .69f;
                float x = (getWidth() - size) / 2f, y = (getHeight() - size) / 2f;
                TransactionEditor.drawGlyph(canvas, glyph, paint, color, x, y, size);
                return;
            }
            canvas.save();
            size *= glyph.equals("drag") ? .55f : .8f;
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 24, size / 24);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.15f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            path.rewind();
            if (glyph.equals("back")) {
                path.moveTo(21, 12); path.lineTo(3, 12); path.lineTo(11, 4);
                path.moveTo(3, 12); path.lineTo(11, 20);
            } else if (glyph.equals("next")) {
                path.moveTo(8, 4); path.lineTo(16, 12); path.lineTo(8, 20);
            } else if (glyph.equals("add")) {
                path.moveTo(3, 12); path.lineTo(21, 12);
                path.moveTo(12, 3); path.lineTo(12, 21);
            } else {
                paint.setStyle(Paint.Style.FILL);
                for (int y : new int[]{4, 12, 20}) {
                    canvas.drawCircle(8.5f, y, 2.15f, paint);
                    canvas.drawCircle(15.5f, y, 2.15f, paint);
                }
            }
            canvas.drawPath(path, paint);
            canvas.restore();
        }
    }

    static boolean drawExtraGlyph(Canvas canvas, String name, Paint paint, int color, float x, float y, float size) {
        if (CategoryIcons.draw(canvas, name, paint, color, x, y, size)) return true;
        Path path = new Path();
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(size / 24f, size / 24f);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.85f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        boolean drawn = true;
        switch (name) {
            case "confirmation":
                canvas.drawCircle(12, 12, 10.1f, paint);
                polygon(path, 8.4f, 12, 11, 14.7f, 15.6f, 10.1f);
                break;
            case "tag":
                polygon(path, 3, 4, 11, 4, 21, 13, 21, 16, 16, 21, 13, 21, 3, 12, 3, 4);
                canvas.drawCircle(7.6f, 8.1f, 1.1f, paint);
                break;
            case "drink":
                polygon(path, 6, 3, 18, 3, 18, 8, 16, 15, 16, 21, 8, 21, 8, 15, 6, 8, 6, 3);
                polygon(path, 6, 8, 18, 8);
                break;
            case "pizza":
                path.moveTo(12, 3); path.lineTo(21, 20);
                path.quadTo(12, 24, 3, 20); path.close();
                path.moveTo(5.4f, 17.4f); path.quadTo(12, 20.1f, 18.4f, 17.4f);
                canvas.drawPoint(12, 10, paint);
                canvas.drawPoint(8.5f, 15, paint);
                canvas.drawPoint(15.5f, 15, paint);
                break;
            case "burger":
                path.moveTo(4, 10); path.quadTo(6, 4.4f, 12, 4.4f);
                path.quadTo(18, 4.4f, 20, 10); path.close();
                path.moveTo(4, 16); path.lineTo(20, 16);
                path.quadTo(19.3f, 20, 16.5f, 20); path.lineTo(7.5f, 20); path.quadTo(4.7f, 20, 4, 16);
                polygon(path, 4, 13, 20, 13);
                break;
            case "bread":
                path.moveTo(5, 19); path.lineTo(5, 10);
                path.cubicTo(1, 6, 4, 4, 8, 4);
                path.lineTo(16, 4); path.cubicTo(20, 4, 23, 6, 19, 10);
                path.lineTo(19, 19); path.quadTo(19, 21, 17, 21); path.lineTo(7, 21); path.quadTo(5, 21, 5, 19);
                break;
            case "soup":
                path.moveTo(3, 11); path.lineTo(21, 11); path.quadTo(19, 17, 16, 18);
                path.lineTo(16, 21); path.lineTo(8, 21); path.lineTo(8, 18); path.quadTo(5, 17, 3, 11);
                steam(path, 8); steam(path, 12); steam(path, 16);
                break;
            case "popsicle":
                canvas.drawRoundRect(7, 3, 17, 17, 5, 5, paint);
                polygon(path, 12, 18, 12, 22);
                polygon(path, 7, 11, 17, 7);
                polygon(path, 7, 15, 17, 11);
                break;
            case "cake":
                canvas.drawRoundRect(3, 10, 21, 20, 2, 2, paint);
                path.moveTo(3, 15); path.quadTo(6, 17, 9, 14); path.quadTo(12, 12, 15, 15);
                path.quadTo(17, 17, 21, 14);
                path.moveTo(12, 4); path.quadTo(16, 9.5f, 12, 9.5f); path.quadTo(8, 9.5f, 12, 4);
                break;
            case "candy":
                path.moveTo(6, 13); path.lineTo(13, 6); path.quadTo(15, 4, 17, 6); path.lineTo(19, 8);
                path.quadTo(21, 10, 19, 12); path.lineTo(12, 19); path.quadTo(10, 21, 8, 19);
                path.lineTo(6, 17); path.quadTo(4, 15, 6, 13);
                polygon(path, 7, 19, 4, 22, 2, 20, 4, 17);
                polygon(path, 17, 5, 20, 2, 22, 4, 20, 7);
                break;
            case "wine":
                path.moveTo(7, 3); path.lineTo(17, 3); path.lineTo(18, 10);
                path.cubicTo(18, 17, 6, 17, 6, 10); path.close();
                polygon(path, 12, 16, 12, 22);
                polygon(path, 8, 22, 16, 22);
                path.moveTo(6, 11); path.quadTo(8, 9, 12, 11); path.quadTo(16, 13, 18, 11);
                break;
            case "cookie":
                polygon(path, 4, 5, 9, 2, 14, 3, 17, 7, 21, 9, 21, 14, 19, 19, 15, 22, 9, 21, 4, 18, 2, 13, 4, 5);
                canvas.drawPoint(9, 7, paint);
                canvas.drawPoint(13, 11, paint);
                canvas.drawPoint(8, 14, paint);
                canvas.drawPoint(15, 17, paint);
                break;
            case "car":
                polygon(path, 3, 17, 3, 11, 6, 6, 15, 6, 20, 11, 22, 13, 22, 17, 19, 17);
                polygon(path, 8, 17, 14, 17);
                polygon(path, 3, 11, 20, 11);
                polygon(path, 11, 6, 11, 11);
                canvas.drawCircle(6, 17, 2, paint);
                canvas.drawCircle(17, 17, 2, paint);
                break;
            case "fuel":
                path.moveTo(3, 20); path.lineTo(3, 5); path.quadTo(3, 3, 5, 3);
                path.lineTo(12, 3); path.quadTo(14, 3, 14, 5); path.lineTo(14, 20);
                polygon(path, 2, 21, 15, 21);
                polygon(path, 3, 10, 14, 10);
                path.moveTo(14, 11); path.lineTo(17, 11); path.lineTo(17, 17);
                path.quadTo(17, 20, 20, 19); path.lineTo(20, 10); path.lineTo(18, 7);
                break;
            case "train":
                path.moveTo(3, 5); path.lineTo(14, 5); path.quadTo(21, 6, 22, 13);
                path.quadTo(22, 16, 19, 16); path.lineTo(3, 16); path.close();
                polygon(path, 3, 11, 21, 11);
                polygon(path, 8, 5, 8, 11);
                polygon(path, 13, 5, 13, 11);
                polygon(path, 3, 20, 21, 20);
                break;
            default:
                drawn = false;
                break;
        }
        if (drawn) canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
        return drawn;
    }

    private static void polygon(Path path, float... points) {
        path.moveTo(points[0], points[1]);
        for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
    }

    private static void steam(Path path, int x) {
        path.moveTo(x, 8);
        path.quadTo(x - 2, 5, x, 3);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(host);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(host);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView text(String text, int size, int color, boolean weight) {
        TextView view = new TextView(host);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setTypeface(Typeface.create(weight ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    private void add(LinearLayout parent, View view, int top, int sides, int height) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, height < 0 ? height : px(height));
        size.setMargins(px(sides), px(top), px(sides), 0);
        parent.addView(view, size);
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(px(left), px(top), px(right), px(bottom));
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setCornerRadius(px(radius));
        result.setColor(color);
        return result;
    }

    private Drawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x1989878c), shape(color, radius), shape(WHITE, radius));
    }

    private int px(int original) {
        return Math.round(original * scale);
    }
}
