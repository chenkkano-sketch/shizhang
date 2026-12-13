package io.tallygarden.ledger;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import io.tallygarden.ledger.MerchantCorrections.Rule;

/** The toolbar, query and counts stay fixed while the merchant list scrolls. */
final class MerchantCorrectionSettings {
    private static final int[] LETTER_COLORS = {0x2c60bf, 0x9c4c22, 0x187566, 0x7441b0, 0xa34268};
    private final Activity host;
    private final boolean dark;
    private final int panel, ink, muted, danger;
    private final Rules adapter = new Rules();
    private final EditText search;
    private final TextView empty, clear, reset, count;
    private final ListView list;
    private Data data;

    private static final class Item {
        final String key;
        Rule rule;

        Item(Rule rule) {
            this.rule = rule;
            key = MerchantCorrections.key(rule.merchant);
        }
    }

    private static final class Data {
        final Map<String, String> categories = new LinkedHashMap<>();
        final Map<Long, String> accounts = new LinkedHashMap<>();
        final List<Item> items = new ArrayList<>();

        Data(Activity host) {
            for (CategoryCatalog.Item item : new CategoryCatalog(host).visible(false)) categories.put(item.id, item.name);
            try (Ledger ledger = new Ledger(host)) {
                for (Ledger.Account account : ledger.accounts()) {
                    if ("CNY".equals(account.currency)) accounts.put(account.id, account.name);
                }
                accounts.put(Ledger.UNASSIGNED_ACCOUNT, Ledger.UNASSIGNED_ACCOUNT_NAME);
                for (Rule rule : MerchantCorrections.list(ledger)) items.add(new Item(rule));
            }
        }
    }

    MerchantCorrectionSettings(Activity host) {
        this.host = host;
        dark = ThemeColors.dark(host);
        panel = ThemeColors.surface(host, 0xfffdfdfd);
        ink = ThemeColors.text(dark, 0xff1c1c1e);
        muted = ThemeColors.text(dark, 0xff64666d);
        danger = dark ? 0xffff827a : 0xffc3312b;
        search = new EditText(host);
        list = new ListView(host);
        reset = icon("\uea6a", 21);
        count = text("", 14, muted, 500);
        clear = text("清空全部", 14, danger, 500);
        empty = text("正在读取商家记忆…", 15, muted, 400);
    }

    void show(LinearLayout parent) {
        LinearLayout field = new LinearLayout(host);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(round(panel, 24));
        field.addView(icon("\ueb1c", 21), new LinearLayout.LayoutParams(dp(48), dp(48)));
        search.setSingleLine();
        search.setBackground(null);
        search.setPadding(0, dp(10), 0, dp(10));
        search.setTypeface(ReferenceAssets.text(host, 400));
        search.setTextSize(16);
        search.setTextColor(ink);
        search.setHintTextColor(muted);
        search.setHint("搜索商家");
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setOnEditorActionListener((view, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        field.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        reset.setVisibility(View.INVISIBLE);
        reset.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        reset.setContentDescription("清空搜索词");
        reset.setOnClickListener(view -> search.setText(""));
        field.addView(reset, new LinearLayout.LayoutParams(dp(48), dp(48)));
        parent.addView(field, spaced(16));

        LinearLayout summary = new LinearLayout(host);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        count.setPadding(dp(9), 0, 0, 0);
        summary.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        clear.setVisibility(View.INVISIBLE);
        clear.setMinHeight(dp(48));
        clear.setPadding(dp(9), 0, dp(9), 0);
        clear.setGravity(Gravity.CENTER);
        clear.setOnClickListener(view -> {
            hideKeyboard();
            LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "清空全部商家记忆？",
                    "将删除全部 " + data.items.size() + " 条商家记忆，已保存的流水会保留。",
                    "取消", "清空全部", () -> {
                        if (change(MerchantCorrections::clear)) {
                            data.items.clear();
                            search.setText("");
                        }
                    });
        });
        summary.addView(clear, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(summary, spaced(0));

        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(6));
        list.setOnItemClickListener((view, row, position, id) -> {
            hideKeyboard();
            edit(adapter.getItem(position));
        });
        parent.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(dp(4), 1);
        empty.setPadding(dp(20), 0, dp(20), dp(32));
        parent.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                reset.setVisibility(text.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                adapter.filter();
                list.setSelection(0);
            }
        });
        parent.setFocusableInTouchMode(true);
        parent.requestFocus();

        new Thread(() -> {
            try {
                Data loaded = new Data(host);
                host.runOnUiThread(() -> {
                    if (host.isDestroyed() || host.isFinishing() || list.getParent() == null) return;
                    data = loaded;
                    adapter.filter();
                });
            } catch (IllegalArgumentException | SQLiteException error) {
                host.runOnUiThread(() -> empty.setText("暂时无法读取商家记忆，请稍后再试。"));
            }
        }, "merchant-memory").start();
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    private boolean change(Consumer<Ledger> update) {
        try (Ledger ledger = new Ledger(host)) {
            update.accept(ledger);
            return true;
        } catch (IllegalArgumentException | SQLiteException error) {
            Toast.makeText(host, error instanceof IllegalArgumentException ? error.getMessage() : "暂时无法修改商家记忆",
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private final class Rules extends BaseAdapter {
        private final List<Item> matches = new ArrayList<>();

        void filter() {
            if (data == null) return;
            String query = MerchantCorrections.key(search.getText().toString());
            matches.clear();
            for (Item item : data.items) {
                if (item.key.contains(query)) matches.add(item);
            }
            int total = data.items.size();
            count.setText(query.isEmpty() ? "已记住 " + total + " 家" : "找到 " + matches.size() + " 家 · 共 " + total + " 家");
            clear.setVisibility(total == 0 ? View.INVISIBLE : View.VISIBLE);
            empty.setText(total > 0 ? "没有找到匹配的商家" : MerchantCorrections.enabled(host)
                    ? "暂无商家记忆。通过主动识别或截屏记账保存一笔带商家名称的支出，分类和账户就会出现在这里。"
                    : "暂无商家记忆。开启「自动修正」后，保存支出时就能记住商家的分类和账户。");
            notifyDataSetChanged();
        }

        @Override public int getCount() { return matches.size(); }
        @Override public Item getItem(int position) { return matches.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            MerchantRow row = recycled == null ? new MerchantRow() : (MerchantRow) recycled;
            row.bind(getItem(position).rule);
            return row;
        }
    }

    private final class MerchantRow extends LinearLayout {
        final TextView badge = text("", 19, ink, 700);
        final TextView name = text("", 16, ink, 600);
        final TextView detail = text("", 13, muted, 400);

        MerchantRow() {
            super(host);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(73));
            setPadding(dp(14), dp(11), dp(12), dp(11));
            setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x16000000),
                    round(panel, 20), null));
            badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            badge.setGravity(Gravity.CENTER);
            badge.setClipToOutline(true);
            addView(badge, new LinearLayout.LayoutParams(dp(42), dp(42)));
            LinearLayout labels = new LinearLayout(host);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setPadding(dp(12), 0, dp(7), 0);
            for (TextView label : new TextView[]{name, detail}) {
                label.setMaxLines(2);
                label.setEllipsize(TextUtils.TruncateAt.END);
                labels.addView(label, spaced(label == name ? 0 : 4));
            }
            addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            addView(icon("\uea61", 17), new LinearLayout.LayoutParams(dp(18), dp(24)));
        }

        void bind(Rule rule) {
            name.setText(rule.merchant);
            detail.setText(data.categories.getOrDefault(rule.categoryId, "分类不可用")
                    + " · " + data.accounts.getOrDefault(rule.accountId, "账户不可用"));
            Bitmap logo = ReferenceAssets.merchantIcon(host, rule.merchant);
            if (logo != null) {
                badge.setText("");
                badge.setBackground(round(Color.WHITE, 12));
                badge.setForeground(new BitmapDrawable(getResources(), logo));
            } else {
                int color = LETTER_COLORS[Math.floorMod(rule.merchant.hashCode(), LETTER_COLORS.length)];
                badge.setForeground(null);
                badge.setBackground(round((dark ? 0x66000000 : 0x1c000000) | color, 12));
                badge.setTextColor(dark ? 0xfff5f5f6 : 0xff000000 | color);
                badge.setText(rule.merchant.isEmpty() ? "店"
                        : rule.merchant.substring(0, rule.merchant.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT));
            }
        }
    }

    private TextView text(String value, int size, int color, int weight) {
        TextView label = new TextView(host);
        label.setText(value);
        label.setTypeface(ReferenceAssets.text(host, weight));
        label.setIncludeFontPadding(false);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private TextView icon(String glyph, int size) {
        TextView icon = text(glyph, size, muted, 400);
        icon.setTypeface(ReferenceAssets.icons(host));
        icon.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        icon.setGravity(Gravity.CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) { return Math.round(host.getResources().getDisplayMetrics().density * value); }

    private void edit(Item item) {
        Rule rule = item.rule;
        LedgerModal editor = new LedgerModal(host, "修改商家记忆");
        TextView name = editor.text(rule.merchant, 16, editor.ink, true);
        name.setGravity(Gravity.CENTER);
        editor.body.addView(name, spaced(0));
        Choice<String> category = new Choice<>(editor, "支出分类", data.categories, rule.categoryId);
        Choice<Long> account = new Choice<>(editor, "人民币账户", data.accounts, rule.accountId);
        TextView remove = editor.text("删除这条记忆", 15, editor.danger, true);
        remove.setGravity(Gravity.CENTER);
        remove.setMinHeight(editor.dp(48));
        remove.setBackground(editor.press(Color.TRANSPARENT, 14));
        remove.setOnClickListener(view -> LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除这条记忆？",
                "将忘记「" + rule.merchant + "」的分类和账户，已保存的流水会保留。", "取消", "删除", () -> {
                    if (change(ledger -> MerchantCorrections.remove(ledger, rule.merchant))) {
                        data.items.remove(item);
                        adapter.filter();
                        editor.dismiss();
                    }
                }));
        editor.body.addView(remove, spaced(8));
        editor.actions("取消", "保存", false, () -> {
            if (!data.categories.containsKey(category.selected)) category.choose();
            else if (!data.accounts.containsKey(account.selected)) account.choose();
            else if (change(ledger -> MerchantCorrections.update(ledger, rule.merchant, category.selected, account.selected))) {
                item.rule = new Rule(rule.merchant, category.selected, account.selected);
                adapter.filter();
                editor.dismiss();
            }
        });
        editor.show();
    }

    private final class Choice<T> {
        final String title;
        final Map<T, String> items;
        final TextView value;
        T selected;

        Choice(LedgerModal editor, String title, Map<T, String> items, T current) {
            this.title = title;
            this.items = items;
            selected = current;
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(editor.dp(52));
            row.setPadding(editor.dp(14), editor.dp(10), editor.dp(12), editor.dp(10));
            row.setBackground(editor.press(editor.tile, 16));
            row.addView(editor.text(title, 15, editor.ink, false));
            value = editor.text(items.getOrDefault(current, "请重新选择"), 15, editor.accent, true);
            value.setGravity(Gravity.END);
            value.setPadding(editor.dp(8), 0, editor.dp(4), 0);
            row.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
            TextView chevron = editor.icon("\uea61", 18, editor.accent);
            chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(chevron);
            row.setOnClickListener(view -> choose());
            editor.body.addView(row, spaced(10));
        }

        void choose() {
            LedgerModal picker = new LedgerModal(host, "选择" + title);
            for (Map.Entry<T, String> entry : items.entrySet()) {
                boolean active = entry.getKey().equals(selected);
                TextView option = picker.text(entry.getValue(), 16, active ? picker.accent : picker.ink, active);
                option.setMinimumHeight(picker.dp(50));
                option.setGravity(Gravity.CENTER_VERTICAL);
                option.setPadding(picker.dp(14), picker.dp(8), picker.dp(14), picker.dp(8));
                option.setBackground(picker.press(active ? picker.tint : Color.TRANSPARENT, 15));
                option.setSelected(active);
                option.setOnClickListener(view -> {
                    selected = entry.getKey();
                    value.setText(entry.getValue());
                    picker.dismiss();
                });
                picker.body.addView(option, spaced(0));
            }
            picker.cancelAction("取消");
            picker.show();
        }
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }
}
