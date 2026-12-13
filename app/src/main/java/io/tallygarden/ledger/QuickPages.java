package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.TypefaceSpan;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

final class QuickPages {
    private static final int INK = 0xff1b1b1d;
    private static final int MUTED = 0xff66666d;
    private static final int WHITE = 0xfffefefe;
    private static final int PANEL = 0xffefeff1;
    private static final int BLUE = 0xff0865df;
    private static final int RED = 0xffb94037;
    static final class Template {
        final String id;
        final String name;
        final long cents;
        final String currency;
        final String category;
        final String categoryId;
        final long accountId;
        final String merchant;
        final String appName, appIcon;
        final String originalRow;

        Template(String id, String name, long cents, String currency, String category, long accountId, String merchant) {
            this(id, name, cents, currency, category, accountId, merchant, LedgerBackup.categoryId(category), "", "", null);
        }

        Template(String id, String name, long cents, String currency, String category, long accountId, String merchant,
                 String categoryId, String appName, String appIcon, String originalRow) {
            this.id = id;
            this.name = name;
            this.cents = cents;
            this.currency = currency;
            this.category = category;
            this.categoryId = categoryId;
            this.accountId = accountId;
            this.merchant = merchant;
            this.appName = appName;
            this.appIcon = appIcon;
            this.originalRow = originalRow;
        }
    }

    interface Actions {
        void use(Template template);
        void save(Template template);
        void remove(Template template);
        void reorder(List<Template> order);
        void addAccount(Consumer<Ledger.Account> created);
        default void restore(Template template, int position) { save(template); }
    }

    private final Activity host;
    private final List<Template> templates;
    private final List<Ledger.Account> accounts;
    private final List<CategoryCatalog.Item> expenseCategories;
    private final Actions actions;
    private LinearLayout managementRows;
    private int dragPreviewTarget;

    QuickPages(Activity host, List<Template> templates, List<Ledger.Account> accounts, Actions actions) {
        this.host = host;
        expenseCategories = new CategoryCatalog(host).items(false);
        this.templates = new ArrayList<>(templates.size());
        for (Template template : templates) this.templates.add(resolveCategory(template));
        this.accounts = new ArrayList<>(accounts);
        this.actions = actions;
    }

    private Template resolveCategory(Template template) {
        CategoryCatalog.Item category = findCategory(template.categoryId, template.category);
        if (category == null || (category.id.equals(template.categoryId) && category.name.equals(template.category))) return template;
        return new Template(template.id, template.name, template.cents, template.currency, category.name,
                template.accountId, template.merchant, category.id, template.appName, template.appIcon, template.originalRow);
    }

    private CategoryCatalog.Item findCategory(String id, String name) {
        for (CategoryCatalog.Item item : expenseCategories) if (item.id.equals(id)) return item;
        for (CategoryCatalog.Item item : expenseCategories) if (item.name.equals(name)) return item;
        return null;
    }

    boolean hasTemplates() {
        return !templates.isEmpty();
    }

    View strip() {
        if (templates.isEmpty()) return overviewInvitation();
        HorizontalScrollView scroll = new HorizontalScrollView(host);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        LinearLayout line = row();
        padding(line, 16, 0, 11, 2);
        line.setClipChildren(false);
        for (Template item : templates) {
            LinearLayout tile = row();
            tile.setBackground(shape(WHITE, 18));
            tile.setElevation(dp(3));
            padding(tile, 12, 8, 14, 8);
            tile.addView(icon(item), new LinearLayout.LayoutParams(dp(33), dp(33)));
            gap(tile, 12);
            LinearLayout label = column();
            TextView title = text(item.name, 15, INK, true);
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setMaxWidth(dp(115));
            add(label, title, 0, -2);
            TextView detail = text(ExchangeRates.format(item.cents, item.currency)
                    + " · " + accountName(item.accountId), 12, MUTED, false);
            detail.setSingleLine();
            detail.setEllipsize(TextUtils.TruncateAt.END);
            detail.setMaxWidth(dp(166));
            add(label, detail, 4, -2);
            tile.addView(label);
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-2, dp(58));
            bounds.rightMargin = dp(10);
            line.addView(tile, bounds);
            tile.setOnClickListener(view -> persist(() -> actions.use(item)));
            tile.setOnLongClickListener(view -> { edit(item); return true; });
        }
        scroll.addView(line);
        return scroll;
    }

    private View overviewInvitation() {
        boolean dark = ThemeColors.dark(host);
        LinearLayout tile = row();
        tile.setBackground(shape(WHITE, 24));
        if (!dark) WalletArtwork.shadow(tile, dp(24), 0, dp(7), 0xffaaaab0);
        padding(tile, 16, 8, 16, 8);
        View coffee = new QuickIcon(host, "cup", dark ? 0xff3a2923 : 0xfff5e8e1,
                dark ? 0xffff9b6e : 0xffb74c2a);
        tile.addView(coffee, new LinearLayout.LayoutParams(dp(44), dp(44)));
        gap(tile, 13);
        LinearLayout description = column();
        add(description, text("随手买的小东西？", 16, INK, true), 0, -2);
        TextView message = text("咖啡、矿泉水设好金额和付款账户，以后点一下就记一笔", 13, MUTED, false);
        message.setLineSpacing(dp(3), 1f);
        add(description, message, 4, -2);
        tile.addView(description, new LinearLayout.LayoutParams(0, -2, 1));
        TextView plus = text("+", 25, MUTED, false);
        plus.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        tile.addView(plus, new LinearLayout.LayoutParams(dp(21), -2));
        tile.setContentDescription("添加随手记");
        tile.setOnClickListener(view -> edit(null));
        return tile;
    }

    void management(LinearLayout parent, Runnable back) {
        LinearLayout content = column();
        padding(content, 16, 10, 16, 30);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        LinearLayout heading = row();
        padding(heading, 2, 0, 2, 0);
        View backButton = circleGlass("back", "返回", back);
        heading.addView(backButton, new LinearLayout.LayoutParams(dp(46), dp(46)));
        heading.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        View plus = circleGlass("plus", "添加随手记", () -> edit(null));
        heading.addView(plus, new LinearLayout.LayoutParams(dp(46), dp(46)));
        add(content, heading, 0, 46);
        TextView title = text("随手记", 33, INK, true);
        padding(title, 6, 0, 6, 0);
        add(content, title, 19, -2);
        TextView intro = text("常买的小东西设好金额和付款账户，在概览点一下就记一笔。点一项可编辑，点右侧图标可直接删除，按住把手拖动排序。", 14, MUTED, false);
        intro.setLineSpacing(dp(3), 1);
        padding(intro, 6, 0, 6, 0);
        add(content, intro, 10, -2);
        managementRows = column();
        managementRows.setClipChildren(false);
        managementRows.setClipToPadding(false);
        managementRows.setOnDragListener(this::reorderDrag);
        add(content, managementRows, 0, -2);
        add(parent, content, 0, -2);
        renderManagementRows();
    }

    private void renderManagementRows() {
        managementRows.removeAllViews();
        if (templates.isEmpty()) {
            TextView empty = text("还没有随手记", 15, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            add(managementRows, empty, 22, 64);
            add(managementRows, button("＋  添加随手记", BLUE, WHITE, () -> edit(null)), 9, 48);
        } else {
            for (int i = 0; i < templates.size(); i++) {
                add(managementRows, templateRow(templates.get(i), i), i == 0 ? 21 : 10, 62);
            }
        }
    }

    private View templateRow(Template item, int position) {
        LinearLayout card = row();
        card.setBackground(shape(WHITE, 24));
        WalletArtwork.shadow(card, dp(24), 0, dp(8), 0xffa4a4aa);
        padding(card, 15, 8, 8, 8);
        card.addView(icon(item), new LinearLayout.LayoutParams(dp(36), dp(36)));
        gap(card, 13);
        LinearLayout info = column();
        TextView name = text("", 16, INK, true);
        withAmount(name, item.name + " ", item.cents, item.currency, "", 900);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        add(info, name, 0, -2);
        TextView detail = text(item.category + " · " + accountName(item.accountId), 13, MUTED, false);
        detail.setSingleLine();
        detail.setEllipsize(TextUtils.TruncateAt.END);
        add(info, detail, 4, -2);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(tool("edit", "编辑 " + item.name, MUTED, () -> edit(item)),
                new LinearLayout.LayoutParams(dp(40), -1));
        card.addView(tool("trash", "删除 " + item.name, RED, () -> remove(item)),
                new LinearLayout.LayoutParams(dp(40), -1));
        View reorder = tool("drag", "拖动排序 " + item.name, 0xff939399, () -> reorderMenu(item, position));
        card.addView(reorder, new LinearLayout.LayoutParams(dp(28), -1));
        card.setOnClickListener(view -> edit(item));
        reorder.setOnLongClickListener(view -> card.startDragAndDrop(ClipData.newPlainText("", ""),
                new View.DragShadowBuilder(card) {
                    @Override public void onProvideShadowMetrics(Point size, Point touch) {
                        super.onProvideShadowMetrics(size, touch);
                        touch.set(size.x - dp(22), size.y / 2);
                    }
                }, item, 0));
        return card;
    }

    private boolean reorderDrag(View view, DragEvent event) {
        if (!(event.getLocalState() instanceof Template)) return false;
        Template item = (Template) event.getLocalState();
        int from = templates.indexOf(item);
        int count = managementRows.getChildCount();
        if (from < 0 || from >= count) return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                dragPreviewTarget = from;
                managementRows.getChildAt(from).setAlpha(0f);
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                int target = targetIndex(event.getY(), from);
                if (target != dragPreviewTarget) {
                    dragPreviewTarget = target;
                    previewOrder(from, target);
                }
                return true;
            case DragEvent.ACTION_DROP:
                int to = targetIndex(event.getY(), from);
                if (to != from) moveTo(item, to);
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                for (int i = 0; i < count; i++) {
                    View card = managementRows.getChildAt(i);
                    card.animate().cancel();
                    card.setAlpha(1f);
                    card.setTranslationY(0f);
                }
                return true;
            default:
                return true;
        }
    }

    private int targetIndex(float y, int source) {
        int target = 0;
        for (int index = 0; index < managementRows.getChildCount(); index++) {
            View card = managementRows.getChildAt(index);
            if (index != source && y > (card.getTop() + card.getBottom()) * .5f) target++;
        }
        return target;
    }

    private void previewOrder(int from, int to) {
        for (int index = 0; index < managementRows.getChildCount(); index++) {
            if (index == from) continue;
            int position = index;
            if (index > from && index <= to) position--;
            else if (index < from && index >= to) position++;
            View card = managementRows.getChildAt(index);
            float offset = managementRows.getChildAt(position).getTop() - card.getTop();
            if (Math.abs(offset - card.getTranslationY()) > dp(1)) card.animate().translationY(offset).setDuration(150).start();
        }
    }

    private void reorderMenu(Template item, int index) {
        LedgerModal.reorder(host, item.name, index, templates.size(), destination -> moveTo(item, destination));
    }

    private void moveTo(Template item, int destination) {
        List<Template> ordered = new ArrayList<>(templates);
        if (!ordered.remove(item)) return;
        ordered.add(Math.min(destination, ordered.size()), item);
        if (persist(() -> actions.reorder(ordered))) {
            templates.clear();
            templates.addAll(ordered);
            if (managementRows != null) managementRows.post(this::renderManagementRows);
        }
    }

    private boolean remove(Template item) {
        int position = 0;
        while (position < templates.size() && !templates.get(position).id.equals(item.id)) position++;
        int index = position == templates.size() ? 0 : position;
        if (!persist(() -> actions.remove(item))) return false;
        FrameLayout overlay = host.findViewById(android.R.id.content);
        if (overlay == null) return true;
        LinearLayout popup = row();
        popup.setBackground(shape(WHITE, 27));
        WalletArtwork.shadow(popup, dp(27), 0, dp(16), 0xff93939c);
        padding(popup, 13, 5, 12, 5);
        View trash = new ToolIcon(host, "trash", ThemeColors.text(host, RED));
        trash.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        popup.addView(trash, new LinearLayout.LayoutParams(dp(24), -1));
        gap(popup, 7);
        TextView removed = text("已删掉随手记「" + item.name + "」", 14, INK, true);
        removed.setSingleLine(true);
        removed.setEllipsize(TextUtils.TruncateAt.END);
        popup.addView(removed, new LinearLayout.LayoutParams(0, -2, 1));
        TextView undo = text("撤销", 15, BLUE, true);
        undo.setGravity(Gravity.CENTER);
        undo.setOnClickListener(view -> {
            overlay.removeView(popup);
            persist(() -> actions.restore(item, index));
        });
        popup.addView(undo, new LinearLayout.LayoutParams(dp(47), -1));
        WindowInsets insets = host.getWindow().getDecorView().getRootWindowInsets();
        int top = 0;
        if (insets != null) top = Build.VERSION.SDK_INT >= 30
                ? insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top
                : insets.getSystemWindowInsetTop();
        int screen = host.getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(Math.min(dp(282), screen - dp(32)), dp(50),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        size.topMargin = top + dp(8);
        popup.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        overlay.addView(popup, size);
        popup.postDelayed(() -> overlay.removeView(popup), 4_000);
        return true;
    }

    private boolean persist(Runnable update) {
        try {
            update.run();
            return true;
        } catch (IllegalArgumentException error) {
            Toast.makeText(host, error.getMessage(), Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private View circleGlass(String icon, String description, Runnable action) {
        GlassSurface surface = new GlassSurface(host, 23);
        surface.setTint(ThemeColors.surface(host, 0xf5ffffff));
        surface.setBackground(shape(WHITE, 23));
        WalletArtwork.shadow(surface, dp(23), 0, dp(12), 0xff96969d);
        surface.addView(new ToolIcon(host, icon, ThemeColors.text(host, INK)),
                new FrameLayout.LayoutParams(-1, -1));
        surface.setContentDescription(description);
        surface.setOnClickListener(view -> action.run());
        return surface;
    }

    private View tool(String icon, String name, int color, Runnable tap) {
        View view = new ToolIcon(host, icon, ThemeColors.text(host, color));
        view.setContentDescription(name);
        view.setOnClickListener(hit -> tap.run());
        return view;
    }

    void edit(Template existing) {
        new Editor(existing).show();
    }

    private final class Editor {
        private final Template existing;
        private final Dialog dialog = new Dialog(host);
        private final int accent = ThemeColors.dark(host) ? 0xff5b9dff : BLUE;
        private final EditText name;
        private FieldError nameError;
        private String merchant, appName, appIcon;
        private final List<CategoryCatalog.Item> visibleExpenses = new ArrayList<>();
        private LinearLayout preview;
        private TextView amountValue;
        private LinearLayout categories;
        private TextView chosenSeller, chosenApp;
        private FrequentAppStrip appStrip;
        private QuickFlow methods;
        private long accountId, cents;
        private String currency;
        private CategoryCatalog.Item category;

        Editor(Template existing) {
            this.existing = existing;
            for (CategoryCatalog.Item item : expenseCategories) if (!item.hidden) visibleExpenses.add(item);
            Ledger.Account defaultAccount = defaultAccount();
            accountId = existing != null ? existing.accountId : defaultAccount != null ? defaultAccount.id : 0;
            currency = existing != null ? existing.currency : defaultAccount != null ? defaultAccount.currency
                    : ThemeColors.settings(host).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
            cents = existing == null ? 0 : existing.cents;
            category = existing == null ? preferredCategory() : findCategory(existing.categoryId, existing.category);
            if (category == null) {
                String id = existing == null ? "other" : existing.categoryId;
                String label = existing == null ? "其他" : existing.category;
                category = new CategoryCatalog.Item(id, label, "other", 0xff818389, false, false);
            }
            name = field(existing == null ? "" : existing.name, "留空用商家或分类名", InputType.TYPE_CLASS_TEXT, 40);
            merchant = existing == null ? "" : existing.merchant;
            appName = existing == null ? "" : existing.appName;
            appIcon = existing == null ? "" : existing.appIcon;
        }

        private Ledger.Account defaultAccount() {
            for (int i = templates.size() - 1; i >= 0; i--) {
                for (Ledger.Account account : accounts) if (account.id == templates.get(i).accountId) return account;
            }
            return accounts.isEmpty() ? null : accounts.get(0);
        }

        private CategoryCatalog.Item preferredCategory() {
            CategoryCatalog.Item first = null;
            for (CategoryCatalog.Item item : expenseCategories) {
                if (item.hidden) continue;
                if (item.id.equals("drink")) return item;
                if (first == null) first = item;
            }
            return first;
        }

        void show() {
            ScrollView scroll = new ScrollView(host);
            QuickSheet sheet = new QuickSheet(scroll, dialog::cancel);
            padding(sheet, 0, 22, 0, 0);
            GradientDrawable background = shape(WHITE, 0);
            float radius = dp(28);
            background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
            sheet.setBackground(background);
            View handle = new View(host);
            handle.setBackground(shape(ThemeColors.text(host, MUTED), 8));
            LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(32), dp(4));
            grip.gravity = Gravity.CENTER_HORIZONTAL;
            grip.bottomMargin = dp(10);
            sheet.addView(handle, grip);
            scroll.setFillViewport(false);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setClipToPadding(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout fields = column();
            fields.setClipChildren(false);
            fields.setClipToPadding(false);
            padding(fields, 20, 10, 20, 16);
            scroll.addView(fields);
            sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

            TextView caption = text(existing == null ? "添加随手记" : "编辑随手记", 19, INK, true);
            caption.setGravity(Gravity.CENTER);
            add(fields, caption, 0, 30);
            preview = row();
            preview.setBackground(shape(WHITE, 18));
            WalletArtwork.shadow(preview, dp(18), 0, dp(8), 0xffa7a7ad);
            preview.setMinimumHeight(dp(54));
            padding(preview, 12, 7, 13, 7);
            LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(-2, -2);
            previewSize.gravity = Gravity.CENTER_HORIZONTAL;
            previewSize.topMargin = dp(12);
            fields.addView(preview, previewSize);

            addField(fields, "名字", name);
            nameError = new FieldError(fields, name);
            addLabel(fields, "每次花多少");
            LinearLayout amountButton = row();
            amountButton.setBackground(shape(PANEL, 17));
            padding(amountButton, 15, 0, 10, 0);
            amountValue = text("", 16, MUTED, false);
            amountButton.addView(amountValue, new LinearLayout.LayoutParams(0, -2, 1));
            amountButton.addView(tool("edit", "填写金额", MUTED, this::showAmount),
                    new LinearLayout.LayoutParams(dp(28), -1));
            amountButton.setOnClickListener(view -> showAmount());
            add(fields, amountButton, 9, 52);
            addLabel(fields, "分类");
            categories = horizontalChoices(fields);
            addPlatforms(fields);
            chosenSeller = selectionRow(fields, "商家", () -> chooseSeller(""), this::showCustomSeller,
                    () -> AppIconPicker.forMerchant(host, merchant, item -> chooseSeller(item.name)));
            showSelection(chosenSeller, "商家", merchant);
            addLabel(fields, "用什么付");
            methods = new QuickFlow();
            add(fields, methods, 8, -2);
            bindChoices(true);
            updatePreview();
            name.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) { updatePreview(); }
                @Override public void afterTextChanged(android.text.Editable value) {}
            });
            int primary = ThemeColors.dark(host) ? BLUE : INK;
            TextView save = button("保存", WHITE, primary, this::save);
            save.setBackground(shape(primary, 28));
            if (existing == null) {
                add(fields, save, 22, 54);
            } else {
                LinearLayout footer = row();
                TextView delete = button("删除", ThemeColors.dark(host) ? 0xffff7368 : 0xffc0392f,
                        Color.TRANSPARENT, () -> {
                            if (remove(existing)) dialog.dismiss();
                        });
                footer.addView(delete, new LinearLayout.LayoutParams(dp(64), -1));
                LinearLayout.LayoutParams saveSize = new LinearLayout.LayoutParams(0, -1, 1);
                saveSize.setMarginStart(dp(8));
                footer.addView(save, saveSize);
                add(fields, footer, 22, 54);
            }

            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(sheet);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setGravity(Gravity.BOTTOM);
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND
                        | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                window.setDimAmount(.32f);
                window.setStatusBarColor(Color.TRANSPARENT);
                window.setNavigationBarColor(Color.TRANSPARENT);
                window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | (ThemeColors.dark(host) ? 0
                        : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
                if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            }
            sheet.setFocusableInTouchMode(true);
            sheet.requestFocus();
            dialog.show();
            if (window != null) {
                int screen = host.getWindow().getDecorView().getHeight();
                if (screen == 0) screen = host.getResources().getDisplayMetrics().heightPixels;
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, Math.round(screen * .975f));
            }
            if (Build.VERSION.SDK_INT >= 30) {
                scroll.setOnApplyWindowInsetsListener((target, insets) -> {
                    int bottom = insets.getInsets(WindowInsets.Type.navigationBars() | WindowInsets.Type.ime()).bottom;
                    target.setPadding(0, 0, 0, bottom);
                    return insets;
                });
                scroll.requestApplyInsets();
            }
        }

        private EditText field(String initial, String hint, int type, int limit) {
            EditText edit = new EditText(host);
            edit.setSingleLine(true);
            edit.setEllipsize(TextUtils.TruncateAt.END);
            edit.setTextSize(15);
            edit.setTextColor(ThemeColors.text(host, INK));
            edit.setHintTextColor(ThemeColors.text(host, 0xff929398));
            edit.setInputType(type);
            edit.setTypeface(ReferenceAssets.text(host, 400));
            edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
            edit.setText(initial);
            edit.setHint(hint);
            edit.setBackground(shape(PANEL, 15));
            padding(edit, 13, 6, 13, 6);
            return edit;
        }

        private void addField(LinearLayout parent, String caption, EditText field) {
            addLabel(parent, caption);
            add(parent, field, 9, 48);
        }

        private void addLabel(LinearLayout list, String caption) {
            TextView title = text(caption, 14, MUTED, true);
            padding(title, 4, 0, 0, 0);
            add(list, title, 14, -2);
        }

        private LinearLayout horizontalChoices(LinearLayout list) {
            HorizontalScrollView scrolling = new HorizontalScrollView(host);
            scrolling.setHorizontalScrollBarEnabled(false);
            scrolling.setClipToPadding(false);
            LinearLayout options = row();
            scrolling.addView(options);
            add(list, scrolling, 9, 40);
            return options;
        }

        private TextView selectionRow(LinearLayout fields, String label, Runnable clear, Runnable input, Runnable pick) {
            LinearLayout header = row();
            padding(header, 4, 0, 0, 0);
            header.addView(text(label, 14, MUTED, true));
            gap(header, 8);
            TextView selected = text("", 13, INK, true);
            selected.setSingleLine();
            selected.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            selected.setGravity(Gravity.CENTER_VERTICAL);
            selected.setOnClickListener(v -> clear.run());
            header.addView(selected, new LinearLayout.LayoutParams(0, -1, 1));
            if (input != null) {
                header.addView(button("手动输入", accent, Color.TRANSPARENT, input),
                        new LinearLayout.LayoutParams(-2, -1));
            }
            TextView all = button("全部 ›", accent, Color.TRANSPARENT, pick);
            all.setContentDescription("选择" + label);
            header.addView(all, new LinearLayout.LayoutParams(-2, -1));
            add(fields, header, 6, 44);
            return selected;
        }

        private void showSelection(TextView view, String label, String value) {
            view.setText(value.isEmpty() ? "" : value + "  ×");
            view.setContentDescription(value.isEmpty() ? null : "清除" + label + value);
            view.setVisibility(value.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        }

        private void addPlatforms(LinearLayout fields) {
            chosenApp = selectionRow(fields, "消费平台", () -> choosePlatform(null), null,
                    () -> AppIconPicker.forApp(host, appName, this::choosePlatform));
            showSelection(chosenApp, "消费平台", appName);

            if (FrequentApps.OFF.equals(FrequentApps.mode(host))) return;
            List<FrequentApps.Item> apps = new FrequentApps(host).items();
            if (apps.isEmpty()) return;
            int inset = fields.getPaddingLeft();
            appStrip = new FrequentAppStrip(host, apps, host.getResources().getDisplayMetrics().density / 3f,
                    inset, ThemeColors.dark(host),
                    app -> choosePlatform(app.name.equals(appName) && app.iconKey.equals(appIcon) ? null : app));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(76));
            size.leftMargin = size.rightMargin = -inset;
            fields.addView(appStrip, size);
            appStrip.highlight(appName, accent);
        }

        private void choosePlatform(FrequentApps.Item app) {
            appName = app == null ? "" : app.name;
            appIcon = app == null ? "" : app.iconKey;
            showSelection(chosenApp, "消费平台", appName);
            if (appStrip != null) appStrip.highlight(appName, accent);
            updatePreview();
        }

        private void bindChoices(boolean revealCategory) {
            categories.removeAllViews();
            methods.removeAllViews();
            for (CategoryCatalog.Item kind : visibleExpenses) {
                boolean active = kind.id.equals(category.id);
                int iconColor = active ? WHITE : MUTED;
                View chip = choice(kind.name, categoryMark(kind.icon, iconColor, 17), active, () -> {
                    category = kind;
                    bindChoices(false);
                    updatePreview();
                });
                addChip(categories, chip);
                if (active && revealCategory) chip.addOnLayoutChangeListener((v, left, top, right, bottom,
                        oldLeft, oldTop, oldRight, oldBottom) -> {
                    HorizontalScrollView scroll = (HorizontalScrollView) categories.getParent();
                    if (left < scroll.getScrollX() || right > scroll.getScrollX() + scroll.getWidth()) {
                        scroll.scrollTo((left + right - scroll.getWidth()) / 2, 0);
                    }
                });
            }
            List<Ledger.Account> ordered = new ArrayList<>(accounts);
            if (ordered.isEmpty()) {
                methods.addView(firstPaymentAccount(), new ViewGroup.LayoutParams(-1, dp(86)));
                return;
            }
            ordered.sort(java.util.Comparator.comparingInt(account -> paymentPosition(account.name)));
            for (Ledger.Account account : ordered) {
                methods.addView(paymentChoice(account.name, paymentBadge(account), account.id == accountId,
                        () -> selectPayment(account)), new ViewGroup.LayoutParams(-2, dp(40)));
            }
            View add = new ToolIcon(host, "plus", ThemeColors.text(host, MUTED), 16);
            methods.addView(paymentChoice("新账户", add, false, this::addPaymentAccount),
                    new ViewGroup.LayoutParams(-2, dp(40)));
        }

        private View firstPaymentAccount() {
            boolean dark = ThemeColors.dark(host);
            LinearLayout invitation = row();
            invitation.setBackground(shape(dark ? 0xff263446 : 0xffe0e9f4, 25));
            padding(invitation, 14, 7, 14, 7);
            View plus = new ToolIcon(host, "plus", ThemeColors.text(host, BLUE), 18);
            plus.setBackground(shape(dark ? 0xff364b68 : 0xffc1d3ea, 12));
            invitation.addView(plus, new LinearLayout.LayoutParams(dp(38), dp(38)));
            gap(invitation, 12);
            LinearLayout message = column();
            add(message, text("先添加一个付款账户", 15, BLUE, true), 0, -2);
            TextView detail = text("添加微信、支付宝、银行卡或花呗，添加完自动选中", 13, MUTED, false);
            detail.setLineSpacing(dp(2), 1f);
            add(message, detail, 3, -2);
            invitation.addView(message, new LinearLayout.LayoutParams(0, -2, 1));
            View next = new ToolIcon(host, "next", ThemeColors.text(host, BLUE), 19);
            invitation.addView(next, new LinearLayout.LayoutParams(dp(21), dp(29)));
            invitation.setOnClickListener(view -> addPaymentAccount());
            return invitation;
        }

        private void addPaymentAccount() {
            actions.addAccount(added -> {
                if (added == null || !dialog.isShowing() || host.isFinishing() || host.isDestroyed()) return;
                accounts.removeIf(account -> account.id == added.id);
                accounts.add(added);
                selectPayment(added);
            });
        }

        private void selectPayment(Ledger.Account account) {
            accountId = account.id;
            currency = account.currency;
            bindChoices(false);
            updatePreview();
        }

        private void chooseSeller(String vendor) {
            merchant = vendor;
            showSelection(chosenSeller, "商家", merchant);
            updatePreview();
        }

        private void showCustomSeller() {
            LedgerModal.edit(host, "商家", "输入商家名称", merchant, 80, "确定",
                    value -> chooseSeller(value.trim()));
        }

        private void addChip(LinearLayout row, View chip) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -1);
            params.rightMargin = dp(8);
            row.addView(chip, params);
        }

        private void updatePreview() {
            String title = displayName();
            preview.removeAllViews();
            preview.addView(icon(new Template("", title, cents, currency, category.name, accountId,
                    merchant, category.id, appName, appIcon, null)), new LinearLayout.LayoutParams(dp(33), dp(33)));
            gap(preview, 11);
            LinearLayout info = column();
            TextView primary = text(title, 15, INK, true);
            primary.setSingleLine();
            primary.setEllipsize(TextUtils.TruncateAt.END);
            primary.setMaxWidth(dp(210));
            add(info, primary, 0, -2);
            TextView secondary = text("", 13, MUTED, false);
            String payment = accounts.isEmpty() ? "账户已删" : accountName(accountId);
            withAmount(secondary, "", cents, currency, " · " + payment, 700);
            if (accounts.stream().noneMatch(account -> account.id == accountId)) {
                SpannableString missingAccount = new SpannableString(secondary.getText());
                missingAccount.setSpan(new android.text.style.ForegroundColorSpan(ThemeColors.text(host, RED)),
                        missingAccount.length() - payment.length(), missingAccount.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                secondary.setText(missingAccount);
            }
            secondary.setSingleLine(true);
            secondary.setEllipsize(TextUtils.TruncateAt.END);
            secondary.setMaxWidth(dp(210));
            add(info, secondary, 2, -2);
            preview.addView(info);
            amountValue.setText(cents == 0 ? "点这里填金额"
                    : ThemeColors.mask(host, ExchangeRates.format(cents, currency)));
            amountValue.setTextColor(ThemeColors.text(host, cents == 0 ? 0xff929398 : INK));
            amountValue.setTypeface(cents == 0 ? ReferenceAssets.text(host, 400) : ReferenceAssets.numbers(host, 800));
        }

        private String displayName() {
            String label = name.getText().toString().trim();
            if (!label.isEmpty()) return label;
            return merchant.isEmpty() ? category.name : merchant;
        }

        private void showAmount() {
            WalletInputSheet.amount(host, "每次花多少", currency, cents, value -> {
                cents = value;
                updatePreview();
            });
        }

        private void save() {
            String label = displayName();
            if (label.isEmpty()) {
                nameError.show("请输入随手记名称");
                return;
            }
            if (cents <= 0) {
                Toast.makeText(host, "金额必须大于零", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean existingAccount = false;
            for (Ledger.Account account : accounts) if (account.id == accountId) existingAccount = true;
            if (!existingAccount) {
                Toast.makeText(host, "请选择记账账户", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                actions.save(new Template(existing == null ? UUID.randomUUID().toString() : existing.id, label,
                        cents, currency, category.name, accountId, merchant, category.id, appName, appIcon,
                        existing == null ? null : existing.originalRow));
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                Toast.makeText(host, error.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private LinearLayout choice(String value, View mark, boolean selected, Runnable tap) {
        LinearLayout chip = row();
        padding(chip, mark == null ? 15 : 8, 0, 14, 0);
        int active = ThemeColors.dark(host) ? 0xff364b68 : INK;
        chip.setBackground(shape(selected ? active : PANEL, 23));
        if (mark != null) {
            chip.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));
            gap(chip, 6);
        }
        TextView title = text(value, 15, selected ? WHITE : INK, selected);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMaxWidth(dp(210));
        chip.addView(title);
        chip.setSelected(selected);
        chip.setContentDescription(value);
        chip.setOnClickListener(view -> tap.run());
        return chip;
    }

    private LinearLayout paymentChoice(String value, View mark, boolean selected, Runnable tap) {
        LinearLayout chip = choice(value, mark, selected, tap);
        padding(chip, 7, 0, 10, 0);
        TextView label = (TextView) chip.getChildAt(chip.getChildCount() - 1);
        label.setTypeface(ReferenceAssets.text(host, 500));
        return chip;
    }

    private View categoryMark(String glyph, int color, int symbolSize) {
        View mark = new View(host) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override protected void onDraw(Canvas canvas) {
                float size = Math.min(Math.min(getWidth(), getHeight()), dp(symbolSize));
                float x = (getWidth() - size) / 2f, y = (getHeight() - size) / 2f;
                if (!CategoryPages.drawExtraGlyph(canvas, glyph, paint, color, x, y, size)) {
                    TransactionEditor.drawGlyph(canvas, glyph, paint, color, x, y, size);
                }
            }
        };
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return mark;
    }

    private static int paymentPosition(String name) {
        if (name.equals("支付宝")) return 0;
        if (name.equals("微信")) return 1;
        if (name.contains("招商")) return 2;
        if (name.contains("工行") || name.contains("工商")) return 3;
        if (name.contains("Plasma")) return 4;
        return 8;
    }

    private ImageView paymentBadge(Ledger.Account account) {
        ImageView badge = new ImageView(host);
        badge.setImageDrawable(WalletArtwork.accountIcon(host, account, account.name));
        badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return badge;
    }

    private final class QuickFlow extends ViewGroup {
        QuickFlow() {
            super(host);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int x = 0, rowHeight = 0, y = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                measureChild(child, widthSpec, heightSpec);
                if (x != 0 && x + child.getMeasuredWidth() > width) {
                    y += rowHeight + dp(8);
                    rowHeight = x = 0;
                }
                rowHeight = Math.max(rowHeight, child.getMeasuredHeight());
                x += child.getMeasuredWidth() + dp(8);
            }
            setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(y + rowHeight, heightSpec));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int x = 0, rowHeight = 0, y = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int childWidth = child.getMeasuredWidth(), childHeight = child.getMeasuredHeight();
                if (x != 0 && x + childWidth > width) {
                    y += rowHeight + dp(8);
                    rowHeight = x = 0;
                }
                child.layout(x, y, x + childWidth, y + childHeight);
                rowHeight = Math.max(rowHeight, childHeight);
                x += childWidth + dp(8);
            }
        }
    }

    private static final class ToolIcon extends View {
        private final String symbol;
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        ToolIcon(Activity context, String symbol, int color) {
            this(context, symbol, color, 21);
        }

        ToolIcon(Activity context, String symbol, int color, int size) {
            super(context);
            this.symbol = symbol;
            this.size = size;
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.75f);
            paint.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onDraw(Canvas canvas) {
            float diameter = Math.min(Math.min(getWidth(), getHeight()), size * getResources().getDisplayMetrics().density);
            int saved = canvas.save();
            canvas.translate((getWidth() - diameter) / 2, (getHeight() - diameter) / 2);
            canvas.scale(diameter / 24, diameter / 24);
            switch (symbol) {
                case "back":
                    lines(canvas, 10, 5, 3, 12, 10, 19); lines(canvas, 3, 12, 21, 12);
                    break;
                case "next":
                    lines(canvas, 9, 5, 16, 12, 9, 19);
                    break;
                case "plus":
                    lines(canvas, 4, 12, 20, 12); lines(canvas, 12, 4, 12, 20);
                    break;
                case "trash":
                    lines(canvas, 4, 7, 20, 7);
                    lines(canvas, 6, 7, 7, 21, 17, 21, 18, 7);
                    lines(canvas, 9, 7, 9, 3, 15, 3, 15, 7);
                    lines(canvas, 10, 11, 10, 17);
                    lines(canvas, 14, 11, 14, 17);
                    break;
                case "drag":
                    paint.setStyle(Paint.Style.FILL);
                    for (int x = 9; x <= 15; x += 6) for (int y = 5; y <= 19; y += 7) {
                        canvas.drawCircle(x, y, 1.85f, paint);
                    }
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "edit":
                    lines(canvas, 5, 19, 5, 15, 16, 4, 20, 8, 9, 19, 5, 19);
                    lines(canvas, 13, 7, 17, 11);
                    break;
                case "meal":
                    lines(canvas, 7, 4, 7, 10, 9, 12, 9, 20);
                    lines(canvas, 9, 4, 9, 11, 11, 10, 11, 4);
                    lines(canvas, 18, 20, 18, 4, 15, 7, 14, 13, 18, 13);
                    break;
                case "cup":
                    canvas.drawRoundRect(4, 10, 16, 20, 4, 4, paint);
                    canvas.drawArc(13, 11, 21, 18, -83, 168, false, paint);
                    lines(canvas, 8, 7, 7, 5, 8, 3);
                    lines(canvas, 12, 7, 11, 5, 12, 3);
                    break;
                case "bus":
                    canvas.drawRoundRect(2, 6, 22, 17, 3, 3, paint);
                    lines(canvas, 2, 12, 22, 12); lines(canvas, 9, 7, 9, 11); lines(canvas, 15, 7, 15, 11);
                    canvas.drawCircle(7, 18, 2, paint); canvas.drawCircle(18, 18, 2, paint);
                    break;
                case "bag":
                    canvas.drawRoundRect(5, 9, 19, 21, 3, 3, paint);
                    canvas.drawArc(9, 3, 15, 14, 180, 180, false, paint);
                    break;
                case "basket":
                    lines(canvas, 4, 10, 6, 19, 18, 19, 20, 10, 4, 10);
                    lines(canvas, 8, 11, 10, 5); lines(canvas, 16, 11, 14, 5);
                    break;
                default:
                    canvas.drawRoundRect(5, 5, 19, 19, 4, 4, paint);
                    canvas.drawCircle(12, 12, 2.2f, paint);
                    break;
            }
            canvas.restoreToCount(saved);
        }

        private void lines(Canvas canvas, float... coordinates) {
            path.reset();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
            canvas.drawPath(path, paint);
        }
    }

    private String accountName(long id) {
        for (Ledger.Account account : accounts) if (account.id == id) return account.name;
        return "未选账户";
    }

    private View icon(Template template) {
        String brand = template.merchant + template.name;
        Bitmap logo = ReferenceAssets.appIcon(host, template.appName, template.appIcon);
        if (logo == null) logo = ReferenceAssets.merchantIcon(host, template.merchant);
        if (logo != null) {
            FrequentAppIcon image = new FrequentAppIcon(host);
            image.bindBitmap(logo);
            if (template.appName.isEmpty()) image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            else image.setContentDescription("消费平台" + template.appName);
            return image;
        }
        if (brand.contains("瑞幸") || (template.name.equals("咖啡") && template.categoryId.equals("drink"))) {
            return new QuickIcon(host, "coffee", 0xff233681);
        }
        if (brand.contains("星巴克")) return new QuickIcon(host, "cup", 0xff008865);
        switch (template.categoryId) {
            case "drink": return new QuickIcon(host, "cup", 0xffa77960);
            case "daily": return new QuickIcon(host, "basket", 0xff239d69);
            case "transport": return new QuickIcon(host, "metro", 0xff3180df);
            case "food": return new QuickIcon(host, "food", 0xffe57e39);
            case "shopping": return new QuickIcon(host, "bag", 0xff8d70ba);
            default: break;
        }
        CategoryCatalog.Item category = findCategory(template.categoryId, template.category);
        if (category != null) {
            View mark = categoryMark(category.icon, Color.WHITE, 19);
            mark.setBackground(shape(category.color, 8));
            return mark;
        }
        return new QuickIcon(host, "bolt", 0xff528984);
    }

    private void withAmount(TextView view, String before, long cents, String currency, String after, int weight) {
        String amount = ThemeColors.mask(host, ExchangeRates.format(cents, currency));
        SpannableString line = new SpannableString(before + amount + after);
        if (Build.VERSION.SDK_INT >= 28) line.setSpan(new TypefaceSpan(ReferenceAssets.numbers(host, weight)),
                before.length(), before.length() + amount.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(line);
    }

    private int dp(float value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(host);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View view, int top, int height) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        size.topMargin = dp(top);
        parent.addView(view, size);
    }

    private void gap(LinearLayout row, int size) {
        row.addView(new View(host), new LinearLayout.LayoutParams(dp(size), 1));
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(host);
        view.setText(ThemeColors.mask(host, value));
        view.setTextColor(ThemeColors.text(host, color));
        view.setTextSize(size);
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(host, bold ? 700 : 400));
        return view;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(ThemeColors.surface(host, color));
        result.setCornerRadius(dp(radius));
        return result;
    }

    private TextView button(String label, int color, int background, Runnable tap) {
        TextView button = text(label, 15, color, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(shape(background, 16));
        padding(button, 10, 5, 10, 5);
        button.setOnClickListener(view -> tap.run());
        return button;
    }

    private static final class QuickIcon extends View {
        private final String symbol;
        private final int color;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lines = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        QuickIcon(Activity context, String symbol, int color) {
            this(context, symbol, color, WHITE);
        }

        QuickIcon(Activity context, String symbol, int color, int ink) {
            super(context);
            this.symbol = symbol;
            this.color = color;
            lines.setColor(ink);
            lines.setStrokeWidth(1.6f);
            lines.setStrokeJoin(Paint.Join.ROUND);
            lines.setStrokeCap(Paint.Cap.ROUND);
            lines.setStyle(Paint.Style.STROKE);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            canvas.scale(getWidth() / 32f, getHeight() / 32f);
            fill.setColor(color);
            canvas.drawRoundRect(0, 0, 32, 32, 7, 7, fill);
            switch (symbol) {
                case "coffee": coffee(canvas); break;
                case "cup": cup(canvas); break;
                case "food": food(canvas); break;
                case "metro": metro(canvas); break;
                case "bag": bag(canvas); break;
                case "basket": basket(canvas); break;
                default: bolt(canvas); break;
            }
            canvas.restoreToCount(save);
        }

        private void coffee(Canvas canvas) {
            fill.setColor(0xff52a5ed);
            canvas.drawRoundRect(0, 23, 32, 32, 7, 7, fill);
            fill.setColor(WHITE);
            path.reset();
            path.moveTo(10, 24);
            path.cubicTo(12, 17, 13, 14, 18, 12);
            path.lineTo(22, 12);
            path.quadTo(21, 17, 16, 17);
            path.quadTo(14, 20, 17, 24);
            path.close();
            canvas.drawPath(path, fill);
            path.reset();
            path.moveTo(19, 12);
            path.cubicTo(12, 10, 7, 7, 6, 2);
            path.moveTo(18, 11);
            path.cubicTo(11, 9, 3, 7, 3, 3);
            path.moveTo(18, 11);
            path.cubicTo(24, 10, 28, 7, 29, 3);
            path.moveTo(19, 10);
            path.cubicTo(24, 8, 25, 5, 25, 2);
            canvas.drawPath(path, lines);
        }

        private void cup(Canvas canvas) {
            path.reset();
            path.moveTo(9, 14); path.lineTo(21, 14); path.lineTo(21, 18);
            path.cubicTo(21, 25, 9, 25, 9, 18); path.close();
            path.moveTo(21, 15); path.cubicTo(26, 14, 26, 21, 21, 21);
            path.moveTo(13, 11); path.cubicTo(11, 9, 15, 9, 13, 7);
            path.moveTo(18, 11); path.cubicTo(17, 9, 20, 9, 18, 7);
            canvas.drawPath(path, lines);
        }

        private void food(Canvas canvas) {
            canvas.drawOval(18, 6, 25, 18, lines);
            canvas.drawLine(21.5f, 18, 21.5f, 26, lines);
            canvas.drawLine(11, 6, 11, 26, lines);
            path.reset();
            path.moveTo(7, 6); path.lineTo(7, 12);
            path.cubicTo(7, 16, 15, 16, 15, 12); path.lineTo(15, 6);
            canvas.drawPath(path, lines);
        }

        private void metro(Canvas canvas) {
            canvas.drawRoundRect(8, 5, 24, 23, 3, 3, lines);
            canvas.drawLine(8, 14, 24, 14, lines);
            canvas.drawCircle(12, 18.5f, 1, lines);
            canvas.drawCircle(20, 18.5f, 1, lines);
            canvas.drawLine(12, 23, 9, 27, lines);
            canvas.drawLine(20, 23, 23, 27, lines);
        }

        private void bag(Canvas canvas) {
            canvas.drawRoundRect(7, 11, 25, 26, 3, 3, lines);
            canvas.drawArc(11, 5, 21, 15, 180, 180, false, lines);
        }

        private void basket(Canvas canvas) {
            path.reset();
            path.moveTo(8, 13); path.lineTo(10, 22);
            path.quadTo(11, 24, 13, 24);
            path.lineTo(19, 24);
            path.quadTo(22, 24, 22, 21);
            path.lineTo(24, 13);
            path.close();
            canvas.drawPath(path, lines);
            canvas.drawLine(13, 14, 14, 9, lines);
            canvas.drawLine(19, 14, 18, 9, lines);
            canvas.drawCircle(16, 18.5f, 1.7f, lines);
        }

        private void bolt(Canvas canvas) {
            path.reset();
            path.moveTo(18, 5); path.lineTo(9, 17); path.lineTo(16, 17);
            path.lineTo(13, 27); path.lineTo(23, 14); path.lineTo(16, 14); path.close();
            canvas.drawPath(path, lines);
        }
    }
}
