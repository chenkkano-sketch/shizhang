package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import io.tallygarden.ledger.FrequentApps.Item;

/** Only the platform picker includes the user's platform shortcuts. */
final class AppIconPicker {
    private enum Purpose {
        ICON("内置图标", "图标"),
        PLATFORM("选择消费平台", "平台"),
        MERCHANT("选择商家", "商家");

        final String title, label;

        Purpose(String title, String label) {
            this.title = title;
            this.label = label;
        }
    }

    private static final String FAVORITES = "常用平台";
    private final Context host;
    private final LedgerModal picker;
    private final List<Item> favorites, catalog;
    private final Purpose purpose;
    private final String searchHint;

    static void forSettings(Context host, String icon, Consumer<Item> choose) {
        new AppIconPicker(host, Purpose.ICON).show(icon, choose);
    }

    /** Clearing an existing platform calls choose with null. Cancelling leaves the selection alone. */
    static void forApp(Context host, String appName, Consumer<Item> choose) {
        new AppIconPicker(host, Purpose.PLATFORM).show(appName, choose);
    }

    static void forMerchant(Context host, String merchant, Consumer<Item> choose) {
        new AppIconPicker(host, Purpose.MERCHANT).show(merchant, choose);
    }

    private AppIconPicker(Context host, Purpose purpose) {
        this.host = host;
        this.purpose = purpose;
        picker = new LedgerModal(host, purpose.title, false);
        searchHint = "搜索" + purpose.label + "名称或分组";
        favorites = purpose == Purpose.PLATFORM ? new FrequentApps(host).items() : java.util.Collections.emptyList();
        if (favorites.isEmpty()) {
            catalog = FrequentApps.catalog();
        } else {
            // An edited shortcut takes precedence over the same platform in the bundled catalog.
            Map<String, Item> platforms = new LinkedHashMap<>();
            for (Item item : favorites) platforms.put(item.name, item);
            for (Item item : FrequentApps.catalog()) platforms.putIfAbsent(item.name, item);
            catalog = new ArrayList<>(platforms.values());
        }
    }

    private void show(String selected, Consumer<Item> choose) {
        EditText search = new EditText(host);
        picker.styleInput(search);
        search.setSingleLine();
        search.setHint(searchHint);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        picker.body.addView(search, spaced(0));
        GridView grid = new GridView(host);
        Icons adapter = new Icons(selected);
        groupTabs(search, grid, adapter);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(picker.dp(72));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setGravity(Gravity.CENTER);
        grid.setVerticalSpacing(picker.dp(4));
        grid.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, picker.dp(416), 1);
        size.topMargin = picker.dp(6);
        picker.body.addView(grid, size);
        TextView empty = picker.text("没有找到匹配的" + purpose.label, 14, picker.muted, false);
        empty.setGravity(Gravity.CENTER);
        picker.body.addView(empty, new LinearLayout.LayoutParams(size));
        grid.setEmptyView(empty);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            Item app = adapter.getItem(position);
            choose.accept(app);
            picker.dismiss();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                adapter.filter(text.toString());
                grid.setSelection(0);
            }
        });
        if (purpose == Purpose.PLATFORM && !TextUtils.isEmpty(selected)) {
            picker.actions("取消", "清除平台", false, () -> {
                choose.accept(null);
                picker.dismiss();
            });
        } else {
            picker.cancelAction("取消");
        }
        picker.show();
    }

    private void groupTabs(EditText search, GridView grid, Icons adapter) {
        HorizontalScrollView scroll = new HorizontalScrollView(host);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(picker.dp(12));
        LinearLayout tabs = new LinearLayout(host);
        scroll.addView(tabs);
        picker.body.addView(scroll, spaced(10));
        List<String> labels = new ArrayList<>();
        labels.add("全部");
        if (!favorites.isEmpty()) labels.add(FAVORITES);
        labels.addAll(AppIconCatalog.GROUPS);
        for (String label : labels) {
            TextView tab = picker.text(label, 13, picker.ink, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(picker.dp(14), 0, picker.dp(14), 0);
            tab.setSingleLine();
            tab.setMinHeight(picker.dp(34));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
            if (tabs.getChildCount() > 0) size.leftMargin = picker.dp(7);
            tabs.addView(tab, size);
            styleTab(tab, tabs.getChildCount() == 1);
            tab.setOnClickListener(v -> {
                if (tab.isSelected()) return;
                for (int i = 0; i < tabs.getChildCount(); i++) {
                    TextView other = (TextView) tabs.getChildAt(i);
                    styleTab(other, other == tab);
                }
                adapter.group = tab == tabs.getChildAt(0) ? "" : label;
                search.setHint(adapter.group.isEmpty() ? searchHint : "在「" + label + "」中搜索");
                adapter.filter(search.getText().toString());
                grid.setSelection(0);
                scroll.smoothScrollTo(tab.getLeft() - (scroll.getWidth() - tab.getWidth()) / 2, 0);
            });
        }
    }

    private void styleTab(TextView tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(selected ? picker.paper : picker.ink);
        tab.setBackground(picker.press(selected ? picker.ink : picker.tile, 20));
    }

    private final class Icons extends BaseAdapter {
        private final List<Item> matches = new ArrayList<>(catalog);
        private final String selected;
        private String group = "";

        Icons(String selected) {
            this.selected = selected;
        }

        void filter(String value) {
            String query = value.trim().toLowerCase(Locale.ROOT);
            matches.clear();
            boolean onlyFavorites = FAVORITES.equals(group);
            for (Item item : onlyFavorites ? favorites : catalog) {
                String section = AppIconCatalog.groupOf(item.icon);
                if (!group.isEmpty() && !onlyFavorites && !group.equals(section)) continue;
                String label = item.name + " " + item.iconKey + " " + section;
                if (item.name.equalsIgnoreCase(query)) matches.add(0, item);
                else if (label.toLowerCase(Locale.ROOT).contains(query)) matches.add(item);
            }
            notifyDataSetChanged();
        }

        @Override public int getCount() { return matches.size(); }
        @Override public Item getItem(int position) { return matches.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout tile = (LinearLayout) recycled;
            if (tile == null) {
                tile = new LinearLayout(host);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(0, picker.dp(2), 0, 0);
                tile.addView(new FrequentAppIcon(host), new LinearLayout.LayoutParams(picker.dp(64), picker.dp(64)));
                TextView title = picker.text("", 12, picker.ink, false);
                title.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                title.setLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                tile.addView(title, spaced(1));
            }
            Item item = getItem(position);
            boolean active = (purpose == Purpose.ICON ? item.icon : item.name).equals(selected);
            tile.setContentDescription(active ? item.name + "，已选择" : item.name);
            tile.setBackground(picker.round(active ? picker.tint : Color.TRANSPARENT, 14));
            ((FrequentAppIcon) tile.getChildAt(0)).bind(item);
            ((TextView) tile.getChildAt(1)).setText(item.name);
            return tile;
        }
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = picker.dp(top);
        return params;
    }
}
