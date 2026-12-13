package io.tallygarden.ledger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import io.tallygarden.ledger.CategoryIconLibrary.Icon;

/** All category surfaces share these keys, including photos embedded in local backups. */
final class CategoryIcons {
    private static final String TEXT = "text:";
    private static final Pattern LEGACY = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]{0,31}");
    private static final int PICK_PHOTO = 5174;
    private static final WeakHashMap<Activity, WeakReference<CategoryIcons>> PENDING = new WeakHashMap<>();

    private static volatile Typeface lineFont;

    static void initialize(Context context) {
        if (lineFont == null) lineFont = context.getResources().getFont(R.font.category_lines);
    }

    // A custom photo retains the original data when a tint is applied, so it can be reset.
    private static final String TINT = "tint:";
    private static final int BASE_START = 12;

    static String base(String key) {
        return key.startsWith(TINT) ? key.substring(BASE_START) : key;
    }

    static Integer foreground(String key) {
        return key.startsWith(TINT) ? 0xff000000 | Integer.parseInt(key.substring(5, 11), 16) : null;
    }

    static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xffffff);
    }

    static String tinted(String key, Integer color) {
        return color == null ? base(key) : TINT + hex(color).substring(1) + ":" + base(key);
    }

    static int contrast(int background) {
        return Color.luminance(background) > .45f ? 0xff242529 : Color.WHITE;
    }

    static boolean valid(String key) {
        if (key == null) return false;
        if (key.startsWith(TINT)) {
            if (key.length() <= BASE_START || key.charAt(11) != ':' || !key.substring(5, 11).matches("[a-fA-F0-9]{6}")) return false;
            key = base(key);
            if (!key.startsWith(FrequentApps.IMAGE)) return false;
        }
        if (key.startsWith(CategoryIconLibrary.PICTURE)) return CategoryIconLibrary.find(key) != null;
        if (key.startsWith(FrequentApps.IMAGE)) return photo(key) != null;
        if (!key.startsWith(TEXT)) return LEGACY.matcher(key).matches();
        String text = key.substring(TEXT.length());
        if (text.isEmpty() || text.codePointCount(0, text.length()) > 2) return false;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            int type = Character.getType(c);
            if (Character.isISOControl(c) || Character.isSpaceChar(c) || Character.isWhitespace(c)
                    || type == Character.FORMAT || type == Character.SURROGATE
                    || i == 0 && (type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK)) return false;
            i += Character.charCount(c);
        }
        return true;
    }

    private static Bitmap photo(String key) {
        // A WebP payload starts with the base64 prefix for RIFF. A platform image:UUID
        // reference must never resolve to a cached photo in a category backup.
        if (!key.startsWith(FrequentApps.IMAGE + "UklGR")) return null;
        // The shared decoder checks data length, format and dimensions before allocation.
        return FrequentApps.customBitmap(key, () -> key);
    }

    /** Other controls in the ledger may still use their own canvas paths. */
    static boolean draw(Canvas canvas, String key, Paint paint, int color, float x, float y, float size) {
        if (key.startsWith(FrequentApps.IMAGE) || key.startsWith(TINT)) {
            Bitmap image = photo(base(key));
            if (image == null) return false;
            Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
            Integer tint = foreground(key);
            if (tint != null) {
                // Keep the original pixels so the user can remove the tint.
                picture.setColorFilter(new ColorMatrixColorFilter(new float[]{
                        .17f, .57f, .06f, 0, Color.red(tint) * .7f - 64,
                        .17f, .57f, .06f, 0, Color.green(tint) * .7f - 64,
                        .17f, .57f, .06f, 0, Color.blue(tint) * .7f - 64,
                        0, 0, 0, 1, 0
                }));
            }
            RectF bounds = new RectF(x, y, x + size, y + size);
            Path mask = new Path();
            mask.addRoundRect(bounds, size * .22f, size * .22f, Path.Direction.CW);
            int state = canvas.save();
            canvas.clipPath(mask);
            canvas.drawBitmap(image, null, bounds, picture);
            canvas.restoreToCount(state);
            return true;
        }
        boolean custom = key.startsWith(TEXT);
        Icon icon = custom ? null : CategoryIconLibrary.find(key);
        if (!custom && (icon == null || lineFont == null)) return false;
        String value = custom ? key.substring(TEXT.length()) : icon.glyph;
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        label.setColor(color);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(custom ? Typeface.DEFAULT_BOLD : lineFont);
        label.setTextSize(size * (custom ? .91f : 1f));
        float width = label.measureText(value);
        if (width > size) label.setTextSize(label.getTextSize() * size / width);
        canvas.drawText(value, x + size / 2f, y + (size - label.ascent() - label.descent()) / 2f, label);
        return true;
    }

    static void show(Activity host, String current, int color, int background, Consumer<String> onPick) {
        initialize(host);
        new CategoryIcons(host, current, color, background, onPick).open();
    }

    static boolean onActivityResult(Activity host, int request, int result, Intent data) {
        if (request != PICK_PHOTO) return false;
        WeakReference<CategoryIcons> pending = PENDING.remove(host);
        CategoryIcons picker = pending == null ? null : pending.get();
        if (picker != null && picker.dialog.isShowing() && result == Activity.RESULT_OK && data != null) {
            picker.importPhoto(data.getData());
        }
        return true;
    }

    private final Activity host;
    private final LedgerModal dialog;
    private final Consumer<String> onPick;
    private final String current;
    private final int color, background;
    private final GridView grid;
    private final Icons adapter = new Icons();
    private final LinearLayout groups;
    private final ScrollView rail;
    private final EditText search;
    private TextView album, letters;

    private CategoryIcons(Activity host, String current, int color, int background, Consumer<String> onPick) {
        this.host = host;
        this.current = current == null ? "" : current;
        this.color = color;
        this.background = background;
        this.onPick = onPick;
        dialog = new LedgerModal(host, "选择分类图标", false);
        search = new EditText(host);
        grid = new GridView(host);
        rail = new ScrollView(host);
        groups = new LinearLayout(host);
        groups.setOrientation(LinearLayout.VERTICAL);
    }

    private void open() {
        search.setSingleLine();
        dialog.styleInput(search);
        search.setHint("搜索图标或分组");
        search.setContentDescription("搜索分类图标");
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        FrameLayout field = new FrameLayout(host);
        search.setPaddingRelative(dialog.dp(13), 0, dialog.dp(40), 0);
        field.addView(search, new FrameLayout.LayoutParams(-1, dialog.dp(48)));
        TextView clear = dialog.text("×", 22, dialog.muted, false);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("清空搜索");
        clear.setVisibility(View.GONE);
        clear.setOnClickListener(v -> search.setText(""));
        field.addView(clear, new FrameLayout.LayoutParams(dialog.dp(42), -1, Gravity.END));
        dialog.body.addView(field);

        LinearLayout options = new LinearLayout(host);
        options.setBaselineAligned(false);
        album = option("从相册选择", current.startsWith(FrequentApps.IMAGE), this::pickPhoto);
        options.addView(album, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1);
        second.leftMargin = dialog.dp(8);
        letters = option("文字图标", current.startsWith(TEXT), this::editText);
        options.addView(letters, second);
        dialog.body.addView(options, spaced(-2));

        LinearLayout browser = new LinearLayout(host);
        rail.setVerticalScrollBarEnabled(false);
        rail.setVerticalFadingEdgeEnabled(true);
        rail.setFadingEdgeLength(dialog.dp(10));
        rail.addView(groups);
        addGroup("");
        for (String group : CategoryIconLibrary.GROUPS) addGroup(group);
        browser.addView(rail, new LinearLayout.LayoutParams(dialog.dp(56), -1));
        FrameLayout results = new FrameLayout(host);
        LinearLayout.LayoutParams pane = new LinearLayout.LayoutParams(0, -1, 1);
        pane.leftMargin = dialog.dp(7);
        browser.addView(results, pane);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dialog.dp(54));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setGravity(Gravity.CENTER);
        grid.setVerticalSpacing(dialog.dp(4));
        grid.setVerticalScrollBarEnabled(false);
        grid.setVerticalFadingEdgeEnabled(true);
        grid.setFadingEdgeLength(dialog.dp(14));
        results.addView(grid);
        TextView empty = dialog.text("没有找到图标\n试试其他关键词", 14, dialog.muted, false);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(dialog.dp(4), 1);
        results.addView(empty);
        grid.setEmptyView(empty);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> select(adapter.getItem(position).key));
        LinearLayout.LayoutParams viewport = spaced(dialog.dp(dialog.compact ? 280 : 374));
        viewport.weight = 1;
        dialog.body.addView(browser, viewport);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                clear.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
                filter("", text.toString());
            }
        });
        Icon initial = CategoryIconLibrary.find(current);
        filter(initial == null ? "" : initial.group, "");
        if (initial != null) grid.setSelection(adapter.items.indexOf(initial));
        dialog.cancelAction("取消");
        dialog.show();
    }

    private LinearLayout.LayoutParams spaced(int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height);
        params.topMargin = dialog.dp(10);
        return params;
    }

    private TextView option(String name, boolean selected, Runnable action) {
        TextView button = dialog.text(name, 14, selected ? dialog.paper : dialog.accent, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dialog.dp(44));
        button.setBackground(dialog.press(selected ? dialog.ink : dialog.tint, 14));
        button.setSelected(selected);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void addGroup(String name) {
        TextView tab = dialog.text(name.isEmpty() ? "全部" : name, 14, dialog.ink, true);
        tab.setTag(name);
        tab.setGravity(Gravity.CENTER);
        tab.setMinHeight(dialog.dp(42));
        tab.setOnClickListener(v -> {
            if (search.length() > 0) search.setText("");
            filter(name, "");
        });
        groups.addView(tab, new LinearLayout.LayoutParams(-1, -2));
    }

    private void filter(String group, String query) {
        for (int i = 0; i < groups.getChildCount(); i++) {
            TextView tab = (TextView) groups.getChildAt(i);
            boolean active = group.equals(tab.getTag());
            if (tab.isSelected() == active && tab.getBackground() != null) continue;
            tab.setSelected(active);
            tab.setTextColor(active ? dialog.paper : dialog.muted);
            tab.setBackground(dialog.press(active ? dialog.ink : Color.TRANSPARENT, 14));
            if (active) rail.post(() -> rail.smoothScrollTo(0, tab.getTop() - (rail.getHeight() - tab.getHeight()) / 2));
        }
        adapter.items = CategoryIconLibrary.search(group, query);
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
    }

    private void editText() {
        String value = current.startsWith(TEXT) ? current.substring(TEXT.length()) : "";
        LedgerModal.edit(host, "文字图标", "输入 1 至 2 个字，如「茶」", value, 4, "使用", input -> {
            String key = TEXT + input.trim();
            if (!valid(key)) throw new IllegalArgumentException("请输入 1 至 2 个字符，不含空格");
            select(key);
        });
    }

    private void pickPhoto() {
        PENDING.put(host, new WeakReference<>(this));
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                host.startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK_PHOTO);
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // The document picker also provides a temporary, single-file read grant.
            }
        }
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.startActivityForResult(intent, PICK_PHOTO);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            PENDING.remove(host);
            Toast.makeText(host, "当前设备无法打开图片选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void importPhoto(Uri source) {
        album.setEnabled(false);
        letters.setEnabled(false);
        album.setText("正在导入…");
        new Thread(() -> {
            try {
                String image = FrequentApps.importIcon(host.getApplicationContext(), source);
                if (!valid(image)) throw new IllegalArgumentException("无法读取图片");
                host.runOnUiThread(() -> select(image));
            } catch (RuntimeException invalid) {
                host.runOnUiThread(() -> {
                    if (!dialog.isShowing() || host.isDestroyed()) return;
                    album.setEnabled(true);
                    letters.setEnabled(true);
                    album.setText("从相册选择");
                    Toast.makeText(host, "无法读取图片，请换一张试试", Toast.LENGTH_SHORT).show();
                });
            }
        }, "category-thumbnail").start();
    }

    private void select(String key) {
        if (!dialog.isShowing() || host.isDestroyed() || host.isFinishing()) return;
        dialog.dismiss();
        onPick.accept(key);
    }

    private final class Icons extends BaseAdapter {
        List<Icon> items = java.util.Collections.emptyList();

        @Override public int getCount() { return items.size(); }
        @Override public Icon getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout tile = (LinearLayout) recycled;
            if (tile == null) {
                tile = new LinearLayout(host);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(0, dialog.dp(5), 0, dialog.dp(5));
                tile.addView(new Preview(), new LinearLayout.LayoutParams(dialog.dp(40), dialog.dp(40)));
                TextView name = dialog.text("", 12, dialog.ink, false);
                name.setSingleLine();
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setGravity(Gravity.CENTER);
                tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
            }
            Icon icon = getItem(position);
            boolean active = current.equals(icon.key);
            tile.setContentDescription(icon.name + (active ? "，已选择" : ""));
            GradientDrawable surface = dialog.round(active ? dialog.tint : Color.TRANSPARENT, 14);
            if (active) surface.setStroke(dialog.dp(1.5f), dialog.accent);
            tile.setBackground(surface);
            Preview preview = (Preview) tile.getChildAt(0);
            preview.icon = icon;
            preview.setBackground(dialog.round(background, 20));
            preview.invalidate();
            TextView title = (TextView) tile.getChildAt(1);
            title.setText(icon.name);
            title.setTextColor(active ? dialog.accent : dialog.ink);
            return tile;
        }
    }

    private final class Preview extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon icon;

        Preview() {
            super(host);
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight()) * .72f;
            TransactionEditor.drawGlyph(canvas, icon.key, paint, color,
                    (getWidth() - size) / 2, (getHeight() - size) / 2, size);
        }
    }
}
