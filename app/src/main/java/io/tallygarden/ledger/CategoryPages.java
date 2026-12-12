package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.database.sqlite.SQLiteException;
import android.content.res.ColorStateList;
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
import android.text.InputFilter;
import android.text.InputType;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

final class CategoryPages {
    interface Rename {
        void apply(boolean income, String from, String to);
    }

    interface Count {
        int get(boolean income, String name);
    }

    private static final int PAPER = 0xfff1f1f3, WHITE = 0xfffefefe, INK = 0xff1c1c1e;
    private static final int GREY = 0xff6c6d73, LIGHT = 0xffefeff2, BLUE = 0xff0b63de, RED = 0xffbb3f12;
    private static final String[][] ICONS = {
            {"tag", "meal", "coffee", "drink", "pizza", "burger", "bag", "basket", "game", "paw", "phone", "health"},
            {"bread", "soup", "popsicle", "cake", "candy", "wine", "home", "study", "gift", "bills", "award", "case"},
            {"cookie", "bus", "car", "fuel", "train", "plane", "calendar", "trend", "return", "other"}
    };
    private static final String[][] ICON_NAMES = {
            {"标签", "餐具", "咖啡", "饮品", "披萨", "汉堡", "购物袋", "菜篮", "游戏", "宠物", "手机", "医疗"},
            {"面包", "碗", "冰棒", "蛋糕", "糖果", "红酒", "房屋", "学习", "礼物", "钞票", "奖杯", "公文包"},
            {"饼干", "公交", "汽车", "加油站", "列车", "飞机", "日历", "折线", "退款", "更多"}
    };
    private static final int[] COLORS = {
            0xffe66212, 0xffc28408, 0xffd87651, 0xff9c6a50, 0xffe94549, 0xffe0457b, 0xff8958fb, 0xff695acc, 0xff526af2,
            0xff2a7fec, 0xff0097cd, 0xff0b90ae, 0xff08a0a3, 0xff1ba16b, 0xff16a34a, 0xff609e17, 0xff64748b, 0xff929398
    };

    private final Activity host;
    private final CategoryCatalog catalog;
    private final Rename onRename;
    private final Runnable afterChange;
    private final Count counts;
    private final Dialog page;
    private final float scale;
    private boolean income;
    private FrameLayout surface;
    private LinearLayout undoBanner;
    private ScrollView scroll;
    private LinearLayout items;
    private Segments modes;

    static Dialog show(Activity host, CategoryCatalog catalog, Rename rename, Runnable afterChange) {
        return show(host, catalog, rename, afterChange, (income, name) -> 0);
    }

    static Dialog show(Activity host, CategoryCatalog catalog, Rename rename, Runnable afterChange, Count counts) {
        return new CategoryPages(host, catalog, rename, afterChange, counts).open();
    }

    private CategoryPages(Activity host, CategoryCatalog catalog, Rename onRename, Runnable afterChange, Count counts) {
        this.host = host;
        this.catalog = catalog;
        this.onRename = onRename;
        this.afterChange = afterChange;
        this.counts = counts;
        this.page = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
        int width = host.getWindow().getDecorView().getWidth();
        scale = (width > 0 ? width : host.getResources().getDisplayMetrics().widthPixels) / 1080f;
    }

    private Dialog open() {
        ScrollView screen = new ScrollView(host);
        screen.setBackgroundColor(PAPER);
        screen.setVerticalScrollBarEnabled(false);
        screen.setOverScrollMode(View.OVER_SCROLL_NEVER);
        screen.setClipToPadding(false);
        scroll = screen;
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        screen.addView(content, new ScrollView.LayoutParams(-1, -2));
        add(content, header(), 102, 54, 138);
        TextView title = text("分类", 97, INK, true);
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER_VERTICAL);
        add(content, title, 58, 68, 124);
        TextView intro = text("记一笔时选的分类。点一下改名字、图标和颜色，按住右边的把手拖动排顺序；用不上的可以藏起来，以前记的账照常显示。",
                41, GREY, false);
        intro.setGravity(Gravity.TOP);
        intro.setLineSpacing(px(10), 1f);
        add(content, intro, 25, 68, 185);
        modes = new Segments();
        LinearLayout.LayoutParams modeSize = new LinearLayout.LayoutParams(px(474), px(138));
        modeSize.setMargins(px(48), px(45), 0, 0);
        content.addView(modes, modeSize);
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
            window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(PAPER);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        }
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
        header.addView(roundGlass("add", "添加分类", () -> edit(null)), new LinearLayout.LayoutParams(px(138), px(138)));
        return header;
    }

    private View roundGlass(String glyph, String description, Runnable action) {
        float density = host.getResources().getDisplayMetrics().density;
        GlassSurface surface = new GlassSurface(host, px(69) / density);
        surface.setTint(0xf6ffffff);
        surface.setBackground(shape(WHITE, 70));
        surface.setElevation(px(14));
        surface.addView(new Symbol(glyph, INK), new FrameLayout.LayoutParams(px(62), px(62), Gravity.CENTER));
        surface.setContentDescription(description);
        surface.setOnClickListener(view -> action.run());
        return surface;
    }

    private void renderItems() {
        items.removeAllViews();
        List<CategoryCatalog.Item> visible = new ArrayList<>(), hidden = new ArrayList<>();
        for (CategoryCatalog.Item item : catalog.items(income)) {
            (item.hidden ? hidden : visible).add(item);
        }
        for (int index = 0; index < visible.size(); index++) {
            add(items, categoryRow(visible.get(index), index, visible), index == 0 ? 0 : 30, 0, 192);
        }
        add(items, addCategoryRow(), 30, 0, 192);
        if (!hidden.isEmpty()) {
            add(items, text("藏起来的（记一笔时不出现）", 40, GREY, true), 70, 18, -2);
            for (int index = 0; index < hidden.size(); index++) {
                add(items, categoryRow(hidden.get(index), -1, visible), index == 0 ? 36 : 30, 0, 192);
            }
        }
    }

    private View addCategoryRow() {
        LinearLayout entry = row();
        pad(entry, 37, 0, 38, 0);
        entry.setBackground(touch(WHITE, 72));
        entry.setElevation(px(13));
        FrameLayout plus = new FrameLayout(host);
        plus.setBackground(shape(LIGHT, 34));
        plus.addView(new Symbol("add", GREY), new FrameLayout.LayoutParams(px(72), px(72), Gravity.CENTER));
        entry.addView(plus, new LinearLayout.LayoutParams(px(130), px(130)));
        LinearLayout names = column();
        add(names, text(income ? "新加一个收入分类" : "新加一个支出分类", 48, INK, true), 0, 0, -2);
        add(names, text("名字、图标、颜色自己定", 38, GREY, false), 14, 0, -2);
        LinearLayout.LayoutParams nameSize = new LinearLayout.LayoutParams(0, -2, 1);
        nameSize.leftMargin = px(37);
        entry.addView(names, nameSize);
        entry.addView(new Symbol("next", GREY), new LinearLayout.LayoutParams(px(67), px(68)));
        entry.setOnClickListener(view -> edit(null));
        return entry;
    }

    private View categoryRow(CategoryCatalog.Item item, int index, List<CategoryCatalog.Item> visible) {
        LinearLayout entry = row();
        pad(entry, 45, 0, 29, 0);
        entry.setBackground(touch(WHITE, 72));
        entry.setElevation(px(13));
        Symbol symbol = new Symbol(item.icon, WHITE);
        GradientDrawable glyphSurface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{blendAgainstWhite(item.color, .88f), item.color});
        glyphSurface.setCornerRadius(px(24));
        symbol.setBackground(glyphSurface);
        entry.addView(symbol, new LinearLayout.LayoutParams(px(114), px(114)));
        LinearLayout names = column();
        TextView label = text(item.name, 49, INK, true);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(label);
        TextView usage = text("记过 " + counts.get(income, item.name) + " 笔", 38, GREY, false);
        add(names, usage, 18, 0, -2);
        LinearLayout.LayoutParams labelSize = new LinearLayout.LayoutParams(0, -2, 1);
        labelSize.leftMargin = px(46);
        entry.addView(names, labelSize);
        if (item.hidden) {
            symbol.setAlpha(.52f);
            label.setAlpha(.65f);
            TextView restore = text("恢复", 40, BLUE, true);
            restore.setGravity(Gravity.CENTER);
            restore.setBackground(touch(LIGHT, 55));
            restore.setOnClickListener(view -> changeVisibility(income, item.id, false, null));
            entry.addView(restore, new LinearLayout.LayoutParams(px(168), px(104)));
            entry.setOnClickListener(view -> edit(item));
            return entry;
        }
        Symbol drag = new Symbol("drag", 0xff929399);
        drag.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        drag.setContentDescription("排序 " + item.name);
        entry.addView(drag, new LinearLayout.LayoutParams(px(98), px(102)));
        entry.setOnClickListener(view -> edit(item));
        drag.setOnClickListener(view -> reorderMenu(item, index, visible));
        drag.setOnLongClickListener(view -> beginDrag(entry, item));
        drag.setOnTouchListener(new HandleTouch(entry, item));
        entry.setOnDragListener((target, event) -> {
            Object data = event.getLocalState();
            if (!(data instanceof String) || item.id.equals(data)) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    entry.setBackground(shape(LIGHT, 72));
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    entry.setBackground(touch(WHITE, 72));
                    return true;
                case DragEvent.ACTION_DROP:
                    catalog.move(income, (String) data, item.id, event.getY() > entry.getHeight() / 2f);
                    rerender();
                    return true;
                default: return true;
            }
        });
        return entry;
    }

    private boolean beginDrag(View row, CategoryCatalog.Item item) {
        row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        return row.startDragAndDrop(ClipData.newPlainText("category", ""), new View.DragShadowBuilder(row), item.id, 0);
    }

    private final class HandleTouch implements View.OnTouchListener {
        private final View row;
        private final CategoryCatalog.Item item;
        private float down;
        private boolean started;

        HandleTouch(View row, CategoryCatalog.Item item) {
            this.row = row;
            this.item = item;
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                down = event.getRawY();
                started = false;
                view.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !started && Math.abs(event.getRawY() - down) > px(23)) {
                started = beginDrag(row, item);
                return started;
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                view.getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        }
    }

    private void reorderMenu(CategoryCatalog.Item item, int index, List<CategoryCatalog.Item> visible) {
        int length = visible.size();
        String[] options = index == 0 ? new String[]{"下移"} : index == length - 1 ? new String[]{"上移"} : new String[]{"上移", "下移"};
        if (length == 1) return;
        new AlertDialog.Builder(host).setTitle(item.name).setItems(options, (dialog, position) -> {
            boolean down = options[position].equals("下移");
            CategoryCatalog.Item target = visible.get(index + (down ? 1 : -1));
            catalog.move(income, item.id, target.id, down);
            rerender();
        }).setNegativeButton("取消", null).show();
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
        banner.setBackground(shape(WHITE, 100));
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
        TextView copy = text(message, 45, INK, true);
        copy.setLineSpacing(px(8), 1f);
        banner.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        if (undo != null) {
            TextView action = text("撤销", 44, BLUE, true);
            action.setGravity(Gravity.CENTER);
            action.setBackground(touch(WHITE, 55));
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

    private void changeVisibility(boolean wasIncome, String id, boolean hidden, Runnable onSaved) {
        try {
            for (CategoryCatalog.Item current : catalog.items(wasIncome)) {
                if (!current.id.equals(id) || current.hidden == hidden) continue;
                catalog.setHidden(wasIncome, current, hidden);
                if (onSaved != null) onSaved.run();
                rerender();
                if (hidden) {
                    int usage = counts.get(wasIncome, current.name);
                    String retention = usage > 0 ? "，以前记的 " + usage + " 笔账照常显示" : "";
                    showCategoryNotice("「" + current.name + "」藏起来了" + retention,
                            () -> changeVisibility(wasIncome, current.id, false, null));
                } else {
                    showCategoryNotice("「" + current.name + "」回来了，记一笔时又能选", null);
                }
                break;
            }
        } catch (IllegalArgumentException failure) {
            Toast.makeText(host, failure.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void edit(CategoryCatalog.Item existing) {
        new Editor(existing).open();
    }

    private final class Editor {
        private final CategoryCatalog.Item old;
        private final Dialog popup = new Dialog(host);
        private final LinearLayout iconGrid = column(), colorGrid = column();
        private HorizontalScrollView iconScroller;
        private EditText name;
        private FrameLayout sample;
        private TextView sampleName;
        private String icon;
        private int color;

        Editor(CategoryCatalog.Item existing) {
            old = existing;
            icon = existing == null ? "tag" : existing.icon;
            color = existing == null ? 0xffc28408 : existing.color;
        }

        void open() {
            LinearLayout panel = column();
            panel.setBackground(shape(WHITE, 88));
            panel.setClipToOutline(true);
            pad(panel, 60, 66, 60, 0);
            View handle = new View(host);
            handle.setBackground(shape(0xff64666b, 7));
            LinearLayout.LayoutParams handleSize = new LinearLayout.LayoutParams(px(96), px(12));
            handleSize.gravity = Gravity.CENTER_HORIZONTAL;
            panel.addView(handle, handleSize);
            TextView title = text(old == null ? income ? "新加收入分类" : "新加支出分类" : "编辑分类", 54, INK, true);
            title.setGravity(Gravity.CENTER);
            add(panel, title, 55, 0, 103);
            ScrollView form = new ScrollView(host);
            form.setVerticalScrollBarEnabled(false);
            form.setOverScrollMode(View.OVER_SCROLL_NEVER);
            form.setClipToPadding(false);
            panel.addView(form, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout fields = column();
            fields.setClipChildren(false);
            fields.setClipToPadding(false);
            form.addView(fields, new ScrollView.LayoutParams(-1, -2));
            sample = new FrameLayout(host);
            sample.setElevation(px(24));
            LinearLayout.LayoutParams sampleSize = new LinearLayout.LayoutParams(px(192), px(192));
            sampleSize.setMargins(0, px(34), 0, 0);
            sampleSize.gravity = Gravity.CENTER_HORIZONTAL;
            fields.addView(sample, sampleSize);
            sampleName = text("", 45, INK, true);
            sampleName.setGravity(Gravity.CENTER);
            add(fields, sampleName, 25, 0, 68);
            add(fields, text("名字", 40, GREY, true), 51, 13, 55);
            name = new EditText(host);
            name.setSingleLine(true);
            name.setInputType(InputType.TYPE_CLASS_TEXT);
            name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(old == null ? 6 : Math.max(6, old.name.length()))});
            name.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(45));
            name.setTextColor(INK);
            name.setHintTextColor(0xff92939a);
            name.setHint(income ? "比如：稿费、红包（最多 6 个字）" : "比如：宠物、房贷、奶茶（最多 6 个字）");
            name.setText(old == null ? "" : old.name);
            name.setBackground(shape(LIGHT, 42));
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
            add(fields, text("颜色", 40, GREY, true), 48, 13, 61);
            add(fields, colorGrid, 30, 0, -2);
            add(fields, text("图标（左右滑看更多）", 40, GREY, true), 62, 13, 62);
            iconScroller = new HorizontalScrollView(host);
            iconScroller.setHorizontalScrollBarEnabled(false);
            iconScroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
            iconScroller.addView(iconGrid, new FrameLayout.LayoutParams(-2, -2));
            add(fields, iconScroller, 18, 0, -2);
            if (old != null) {
                int usage = counts.get(income, old.name);
                if (usage > 0 && !old.hidden) {
                    TextView note = text("记过 " + usage + " 笔，不能删；不想再用就藏起来，以前的账照常显示。", 38, GREY, false);
                    note.setLineSpacing(px(7), 1f);
                    add(fields, note, 44, 0, -2);
                }
                if (!old.builtIn && usage == 0) add(fields, option("删除分类", this::confirmRemoval, true), 19, 0, 116);
            }
            TextView save = option("保存", this::save, false);
            save.setTextColor(WHITE);
            if (old != null) {
                LinearLayout footer = row();
                TextView visibility = option(old.hidden ? "恢复" : "藏起来",
                        () -> changeVisibility(income, old.id, !old.hidden, popup::dismiss), !old.hidden);
                visibility.setTextColor(old.hidden ? BLUE : 0xffce3528);
                visibility.setBackground(touch(WHITE, 82));
                save.setBackground(touch(INK, 82));
                LinearLayout.LayoutParams visibilitySize = new LinearLayout.LayoutParams(px(old.hidden ? 192 : 216), -1);
                visibilitySize.rightMargin = px(26);
                footer.addView(visibility, visibilitySize);
                footer.addView(save, new LinearLayout.LayoutParams(0, -1, 1));
                add(fields, footer, 70, 0, 162);
                add(fields, new View(host), 0, 0, 53);
            } else {
                save.setBackground(touch(INK, 65));
                add(fields, save, 70, 0, 139);
                add(fields, new View(host), 0, 0, 42);
            }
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
            popup.show();
            if (window != null) {
                window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                window.setLayout(-1, Math.min(px(1872), host.getWindow().getDecorView().getHeight() - px(48)));
                WindowManager.LayoutParams attrs = window.getAttributes();
                attrs.y = 0;
                window.setAttributes(attrs);
            }
            panel.requestFocus();
        }

        private TextView option(String title, Runnable action, boolean warning) {
            TextView view = text(title, 40, warning ? RED : INK, true);
            view.setGravity(Gravity.CENTER);
            view.setBackground(touch(LIGHT, 65));
            view.setOnClickListener(clicked -> action.run());
            return view;
        }

        private void preview() {
            GradientDrawable badge = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{blendAgainstWhite(color, .84f), color});
            badge.setCornerRadius(px(49));
            badge.setStroke(px(13), WHITE);
            sample.setBackground(badge);
            sample.removeAllViews();
            sample.addView(new Symbol(icon, WHITE), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            updatePreviewName();
            int scrollX = iconScroller.getScrollX();
            iconGrid.removeAllViews();
            colorGrid.removeAllViews();
            for (int line = 0; line < ICONS.length; line++) {
                LinearLayout row = row();
                for (int index = 0; index < ICONS[line].length; index++) {
                    String key = ICONS[line][index];
                    Symbol choice = new Symbol(key, key.equals(icon) ? WHITE : GREY);
                    choice.setContentDescription(ICON_NAMES[line][index]);
                    choice.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    choice.setBackground(touch(key.equals(icon) ? color : LIGHT, 43));
                    choice.setOnClickListener(view -> { icon = key; preview(); });
                    LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(px(132), px(132));
                    slot.setMargins(px(14), 0, px(14), 0);
                    row.addView(choice, slot);
                }
                add(iconGrid, row, line == 0 ? 0 : 30, 0, 132);
            }
            if (scrollX > 0) iconScroller.post(() -> iconScroller.scrollTo(scrollX, 0));
            for (int initial = 0; initial < COLORS.length; initial += 9) {
                LinearLayout row = row();
                for (int index = initial; index < initial + 9; index++) {
                    int value = COLORS[index];
                    Symbol swatch = new Symbol(value == color ? "dotSelected" : "dot", value);
                    swatch.setContentDescription("颜色 " + (index + 1));
                    swatch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    if (value == color) {
                        GradientDrawable ring = shape(WHITE, 50);
                        ring.setStroke(px(6), INK);
                        swatch.setBackground(ring);
                    }
                    swatch.setOnClickListener(view -> { color = value; preview(); });
                    addSquare(row, swatch, 95);
                }
                add(colorGrid, row, initial == 0 ? 0 : 21, 0, 98);
            }
        }

        private void updatePreviewName() {
            String value = name.getText().toString().trim();
            sampleName.setText(value.isEmpty() ? "起个名字" : value);
            sampleName.setTextColor(value.isEmpty() ? 0xff92939a : INK);
        }

        private void updateHeading(ScrollView form, TextView heading) {
            if (old == null) return;
            boolean compact = sampleName.getBottom() > 0 && form.getScrollY() >= sampleName.getBottom() - px(18);
            String label = name.getText().toString().trim();
            heading.setText(compact && !label.isEmpty() ? label : "编辑分类");
        }

        private void addSquare(LinearLayout row, View square, int size) {
            FrameLayout cell = new FrameLayout(host);
            cell.addView(square, new FrameLayout.LayoutParams(px(size), px(Math.min(size, 104)), Gravity.CENTER));
            row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }

        private void save() {
            String chosen = name.getText().toString().trim();
            boolean mode = income;
            try {
                catalog.save(mode, old == null ? null : old.id, chosen, icon, color, old != null && old.hidden,
                        onRename == null ? null : (from, to) -> onRename.apply(mode, from, to));
                popup.dismiss();
                rerender();
            } catch (IllegalArgumentException failure) {
                name.setError(failure.getMessage());
            } catch (SQLiteException failure) {
                Toast.makeText(host, "暂时无法更新已有流水，请重试", Toast.LENGTH_SHORT).show();
            }
        }

        private void confirmRemoval() {
            new AlertDialog.Builder(host).setTitle("删除这个分类？")
                    .setMessage("已有流水仍保留原来的分类名称。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> {
                        try {
                            catalog.remove(income, old.id);
                            popup.dismiss();
                            rerender();
                        } catch (IllegalArgumentException failure) {
                            Toast.makeText(host, failure.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    }).show();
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
            GradientDrawable rim = shape(0xfff7f7f8, 72);
            rim.setStroke(px(11), WHITE);
            setBackground(rim);
            setElevation(px(15));
            pad(this, 12, 12, 12, 12);
            expense = text("支出", 47, INK, true);
            revenue = text("收入", 47, GREY, true);
            for (TextView label : new TextView[]{expense, revenue}) {
                label.setGravity(Gravity.CENTER);
                addView(label, new LayoutParams(0, -1, 1));
            }
            expense.setSelected(true);
            expense.setOnClickListener(view -> select(false));
            revenue.setOnClickListener(view -> select(true));
        }

        private void select(boolean next) {
            if (income == next) return;
            income = next;
            expense.setTextColor(next ? GREY : INK);
            expense.setSelected(!next);
            revenue.setTextColor(next ? INK : GREY);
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
            paint.setColor(WHITE);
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
                if (!glyph.equals("confirmation")) size *= .57f;
                float x = (getWidth() - size) / 2f, y = (getHeight() - size) / 2f;
                if (!drawExtraGlyph(canvas, glyph, paint, color, x, y, size)) {
                    TransactionEditor.drawGlyph(canvas, glyph, paint, color, x, y, size);
                }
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

    private static int blendAgainstWhite(int color, float saturation) {
        return Color.rgb(255 - (int) ((255 - Color.red(color)) * saturation),
                255 - (int) ((255 - Color.green(color)) * saturation), 255 - (int) ((255 - Color.blue(color)) * saturation));
    }
}
