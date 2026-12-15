package io.tallygarden.ledger;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class SearchPage {
    enum Action {
        EXPENSE, INCOME, TRANSFER, BILLS, ADD_BILL, CALENDAR, REPORTS, WALLET, DEBTS,
        BUDGET, CATEGORIES, SETTINGS, AUTO_BOOKING, AI_SETTINGS, ASSISTANT, RATES, NETWORK, REMINDERS, DATA, APPEARANCE
    }

    interface Actions {
        void close();
        void entry(Ledger.Entry entry);
        void bill(Ledger.Rule rule, Ledger.Occurrence next);
        void add(BillEditor.Preset preset);
        void action(Action action);
    }

    static final class State {
        String query = "";
        int selected, first, offset, originScroll;
        boolean focus = true;
    }

    private static final int WHITE = 0xfffdfdfd, INK = 0xff1c1c1e, MUTED = 0xff64666d;
    private static final int BLUE = 0xff0966e9, GREEN = 0xff167b40, ORANGE = 0xffbd4a25, INDIGO = 0xff565ddb;
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private static final Pattern AMOUNT = Pattern.compile("[+-]?[0-9]+(?:\\.[0-9]{1,2})?");
    private static final Pattern CURRENCY = Pattern.compile("[¥￥$€£₩₺]");
    private static final Shortcut[] SHORTCUTS = {
            new Shortcut(Action.EXPENSE, "记一笔支出", "", "add", BLUE, 0xffdfeaf8, true, "记账 消费 expense"),
            new Shortcut(Action.INCOME, "记一笔收入", "", "income", GREEN, 0xffe0eee4, true, "收款 income"),
            new Shortcut(Action.TRANSFER, "账户之间转账", "", "transfer", 0xff52647e, 0xffe9ebef, true, "transfer"),
            new Shortcut(Action.BILLS, "周期账单", "订阅、话费、房租、工资，到期自动记账", "repeat", ORANGE, 0xfff4e9e3, true, "订阅 subscription"),
            new Shortcut(Action.ADD_BILL, "添加周期账单", "", "bill", ORANGE, 0xfff4e9e3, true, "新增订阅"),
            new Shortcut(Action.CALENDAR, "打开日历", "", "calendar", 0xff525861, 0xffe8e9e9, true, "calendar"),
            new Shortcut(Action.REPORTS, "看报告和建议", "", "report", INDIGO, 0xffebebfa, true, "分析 report"),
            new Shortcut(Action.WALLET, "钱包与余额", "", "wallet", BLUE, 0xffe5edf9, true, "账户 wallet"),
            new Shortcut(Action.DEBTS, "欠款", "还欠多少、什么时候还、还一笔", "receipt", ORANGE, 0xfff4e9e3, true, "债务 负债"),
            new Shortcut(Action.BUDGET, "设每月预算", "", "target", INDIGO, 0xffebebfa, true, "预算 budget"),
            new Shortcut(Action.CATEGORIES, "分类设置", "设置 › 记账", "list", 0xff525861, 0xffe8e9e9, false, "类别 分类 分类管理 二级分类 图标 排序"),
            new Shortcut(Action.ASSISTANT, "问助手", "", "assistant", ORANGE, 0xfff4e9e3, true, "查账"),
            new Shortcut(Action.SETTINGS, "设置", "记账、提醒、联网、汇率、数据、外观", "settings", 0xff525861, 0xffe8e9e9, true, "settings"),
            new Shortcut(Action.AI_SETTINGS, "AI 助手设置", "设置 › AI 助手 · DeepSeek、Gemini、OpenAI 兼容",
                    "assistant", 0xff525861, 0xffe8e9e9, false, "deepseek gemini openai api kimi 千问 豆包 智谱 硅基流动"),
            new Shortcut(Action.RATES, "汇率设置", "设置 › 汇率", "currency", GREEN, 0xffe0eee4, false, "币种 外币 本位币"),
            new Shortcut(Action.NETWORK, "联网设置", "设置 › 联网", "world", BLUE, 0xffe5edf9, false, "网络 更新"),
            new Shortcut(Action.REMINDERS, "账单提醒", "设置 › 账单提醒", "bell", ORANGE, 0xfff4e9e3, false, "通知"),
            new Shortcut(Action.AUTO_BOOKING, "自动记账", "设置 › 自动记账", "receipt", BLUE, 0xffdfeaf8, false,
                    "主动识别 自动识别 画面辅助识别 画面识别 窗口识别 支付成功 微信支付 支付宝支付 美团外卖 淘宝闪购 饿了么 淘宝购物 淘宝订单 自动截屏 订单详情 弹窗 "
                    + "常用商家一键记账 快捷记账 快速保存 直接保存 两笔支出 "
                    + "截图 截屏 识别 全部应用 OCR 自动修正 自动纠正 店名纠错 商家纠错 管理商家记忆 商户 分类 资产账户 无障碍 记账后自动删除截图 稳定运行设置 允许后台运行 允许自启动 应用后台锁定 关闭省电模式 无限制"),
            new Shortcut(Action.DATA, "导入和导出数据", "设置 › 数据 · 微信和支付宝账单", "export", 0xff525861, 0xffe8e9e9, false,
                    "备份 恢复 微信账单导入 支付宝账单导入 导入微信账单 导入支付宝账单 CSV XLSX"),
            new Shortcut(Action.APPEARANCE, "外观设置", "设置 › 外观", "moon", INDIGO, 0xffebebfa, false, "深色 主题 天气 保护膜 真实钱币模式 纸币 硬币")
    };

    private final Activity host;
    private final List<Ledger.Entry> entries;
    private final List<Ledger.Rule> rules;
    private final Map<Long, Ledger.Occurrence> upcoming = new HashMap<>();
    private final Map<Long, Ledger.Entry> outgoingTransfers = new HashMap<>();
    private final Map<Long, String> accountNames = new HashMap<>();
    private final Map<Long, ReceiptPresentation> presentations = new HashMap<>();
    private final JSONObject originalTransactions;
    private final State state;
    private final Actions actions;
    private final ExchangeRates rates;
    private final String base;
    private final CategoryCatalog catalog;
    private final List<ResultRow> rows = new ArrayList<>();
    private final List<Integer> selectable = new ArrayList<>();
    private final ResultsAdapter adapter = new ResultsAdapter();
    private EditText input;
    private ListView list;
    private TextView empty;
    private View clear;

    SearchPage(Activity host, List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules,
               JSONObject originalTransactions, State state, Actions actions) {
        this.host = host;
        this.entries = entries;
        this.rules = rules;
        this.originalTransactions = originalTransactions;
        this.state = state;
        this.actions = actions;
        rates = new ExchangeRates(host);
        String preferred = ThemeColors.settings(host).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        base = rates.hasRate(preferred) ? preferred : "CNY";
        catalog = new CategoryCatalog(host);
        for (Ledger.Account account : accounts) accountNames.put(account.id, account.name);
        for (Ledger.Entry entry : entries) {
            if (entry.transfer != 0 && entry.nativeCents < 0) outgoingTransfers.put(entry.transfer, entry);
        }
        LocalDate today = LocalDate.now();
        for (Ledger.Occurrence occurrence : Ledger.upcoming(rules, entries, today, today.plusYears(2))) {
            upcoming.putIfAbsent(occurrence.rule.id, occurrence);
        }
    }

    void show(LinearLayout parent) {
        LinearLayout header = row();
        header.setClipChildren(false);
        header.setClipToPadding(false);
        header.setPadding(dp(17), dp(13), dp(16), 0);
        LinearLayout field = row();
        field.setBackground(round(ThemeColors.surface(host, WHITE), 32));
        field.setElevation(dp(9));
        if (Build.VERSION.SDK_INT >= 28) {
            field.setOutlineAmbientShadowColor(0xff8e8992);
            field.setOutlineSpotShadowColor(0xff8e8992);
        }
        field.setPadding(dp(17), 0, dp(12), 0);
        field.addView(new Mark("search", ThemeColors.text(host, MUTED), 22), new LinearLayout.LayoutParams(dp(25), dp(28)));
        input = new EditText(host);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setBackground(null);
        input.setPadding(0, 0, 0, 0);
        input.setTextSize(19 * (11f / 12f));
        input.setTypeface(ReferenceAssets.text(host, 400));
        input.setTextColor(ThemeColors.text(host, INK));
        input.setHintTextColor(0xff92939a);
        input.setHint("搜流水、平台、商家或金额");
        input.setContentDescription("搜流水、平台、商家或金额");
        input.setText(state.query);
        input.setSelection(input.length());
        LinearLayout.LayoutParams editable = new LinearLayout.LayoutParams(0, -1, 1);
        editable.leftMargin = dp(11);
        field.addView(input, editable);
        clear = new Mark("clear", 0xff92939a, 18);
        clear.setContentDescription("清空搜索词");
        clear.setOnClickListener(view -> input.setText(""));
        field.addView(clear, new LinearLayout.LayoutParams(dp(33), dp(45)));
        header.addView(field, new LinearLayout.LayoutParams(0, dp(59), 1));
        TextView cancel = text("取消", 17, BLUE, 500);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(8), 0, 0, 0);
        cancel.setOnClickListener(view -> actions.close());
        header.addView(cancel, new LinearLayout.LayoutParams(dp(62), dp(59)));
        parent.addView(header, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(host);
        list = new ListView(host);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setPadding(0, dp(14), 0, dp(21));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((view, row, position, id) -> activate(position));
        content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        empty = text("", 14, MUTED, 400);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(22), 0, dp(22), 0);
        content.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        parent.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        render();
        list.setSelectionFromTop(state.first, state.offset);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int scrollState) {}
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                View row = view.getChildAt(0);
                if (row == null) return;
                state.first = first;
                state.offset = row.getTop() - view.getPaddingTop();
            }
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                state.query = s.toString();
                state.selected = state.first = state.offset = 0;
                render();
                list.setSelection(0);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((view, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            submit();
            return true;
        });
        input.setOnKeyListener((view, code, event) -> {
            if (state.query.trim().isEmpty() || selectable.isEmpty()) return false;
            if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN
                    && code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    highlight(code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                } else {
                    submit();
                }
            }
            return true;
        });
        if (state.focus) {
            state.focus = false;
            input.requestFocus();
            input.post(() -> {
                if (input.isAttachedToWindow() && input.hasFocus()) {
                    InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
                    if (keyboard != null) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        } else {
            parent.setFocusableInTouchMode(true);
            parent.requestFocus();
        }
    }

    private void render() {
        rows.clear();
        selectable.clear();
        String query = state.query.trim();
        clear.setVisibility(query.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        if (query.isEmpty()) {
            section("快捷操作", commands("", true));
            transactions("");
        } else {
            String normalized = normalize(query);
            if (!normalized.isEmpty()) {
                section("操作", commands(normalized, false));
                transactions(normalized);
                bills(normalized);
                List<ResultRow> matches = new ArrayList<>();
                for (BillEditor.Preset preset : BillEditor.findCatalogServices(normalized)) {
                    matches.add(new ResultRow("添加 " + preset.name, ThemeColors.mask(host, preset.summary()), "",
                            preset.asset, "calendar", Color.WHITE, preset.color, () -> actions.add(preset)));
                }
                section("添加周期账单", matches);
            }
        }
        state.selected = Math.min(state.selected, Math.max(0, selectable.size() - 1));
        empty.setText("没有找到 「" + query + "」");
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private List<ResultRow> commands(String query, boolean initial) {
        List<ResultRow> matches = new ArrayList<>();
        for (Shortcut shortcut : SHORTCUTS) {
            if (initial ? shortcut.quick : matches(query, shortcut.name + " " + shortcut.keywords)) {
                matches.add(new ResultRow(shortcut.name, shortcut.detail, "", "", shortcut.glyph, shortcut.color,
                        shortcut.fill, () -> actions.action(shortcut.action)));
            }
        }
        return matches;
    }

    private void transactions(String query) {
        boolean recent = query.isEmpty();
        LocalDate today = LocalDate.now();
        List<ResultRow> result = new ArrayList<>();
        CashflowTotals totals = new CashflowTotals(rates);
        Set<Long> transfers = new HashSet<>();
        for (Ledger.Entry entry : entries) {
            ReceiptPresentation identity = presentation(entry);
            String account = accountNames.getOrDefault(entry.account, Ledger.UNASSIGNED_ACCOUNT_NAME);
            String haystack = identity.title + " " + identity.merchant + " " + entry.appName + " " + identity.remark + " "
                    + entry.categoryPath() + " " + account + " " + entry.date + " "
                    + entry.date.format(SHORT_DAY) + " " + entry.time.format(TIME) + " " + entry.currency + " "
                    + ExchangeRates.format(entry.nativeCents, entry.currency) + " " + entry.note;
            if (!recent && !matchesNativeAmount(query, entry.nativeCents, haystack)) continue;
            if (entry.transfer != 0 && !transfers.add(entry.transfer)) continue;
            Ledger.Entry item = outgoingTransfers.getOrDefault(entry.transfer, entry);
            identity = presentation(item);
            totals.accept(item);
            boolean transfer = item.transfer != 0;
            boolean income = item.nativeCents > 0 && !transfer;
            String category = transfer ? "转账" : item.categoryPath();
            CategoryCatalog.Item model = transfer ? null : catalog.forEntry(item);
            int ink = model == null ? 0xff7285a7 : model.color;
            String glyph = transfer ? "return" : model == null ? "other" : model.icon;
            String day = recent && item.date.equals(today) ? "今天"
                    : recent && item.date.equals(today.minusDays(1)) ? "昨天"
                    : recent && item.date.equals(today.minusDays(2)) ? "前天" : item.date.format(SHORT_DAY);
            String subtitle = day + " " + item.time.format(TIME) + " · " + category;
            if (!item.appName.isEmpty() && !item.appName.equals(identity.title)) subtitle += " · " + item.appName;
            if (!identity.remark.isEmpty() && !identity.remark.equals(identity.title)) subtitle += " · " + identity.remark;
            BigDecimal exact = rates.exactCny(item.nativeCents, item.currency, item.cents);
            String value = baseMoney(exact.abs());
            if (!transfer) value = (income ? "+" : "-") + value;
            value = ThemeColors.mask(host, value);
            String brand = identity.merchant.isEmpty() ? identity.title : identity.merchant;
            result.add(new ResultRow(identity.title, subtitle, value, brand, glyph, transfer ? Color.WHITE : ink,
                    transfer ? ink : model == null ? Color.WHITE : model.background,
                    () -> actions.entry(item), income ? GREEN : INK, item));
            if (recent && result.size() == 8) break;
        }
        String heading = "流水 · " + result.size() + " 笔";
        if (totals.expense.signum() > 0) heading += " · 支出 " + baseMoney(totals.expense);
        if (totals.income.signum() > 0) heading += " · 收入 " + baseMoney(totals.income);
        section(recent ? "最近记账" : ThemeColors.mask(host, heading), result);
    }

    private void bills(String query) {
        List<ResultRow> result = new ArrayList<>();
        for (Ledger.Rule rule : rules) {
            String service = BillEditor.serviceTitle(rule);
            String haystack = rule.name + " " + rule.alias + " " + rule.note + " " + service + " " + rule.service
                    + " " + rule.category + " " + rule.currency;
            if (!matches(query, haystack)) continue;
            Ledger.Occurrence next = upcoming.get(rule.id);
            String title = rule.alias.isEmpty() ? rule.name : rule.name + " · " + rule.alias;
            String detail = rule.status == Ledger.Rule.Status.CANCELLED ? "已取消"
                    : rule.active ? frequency(rule.frequency) : "已暂停";
            if (next != null) detail += " · 下次 " + next.date.format(SHORT_DAY);
            String brand = rule.service.isEmpty() ? service : rule.service;
            String amount = ThemeColors.mask(host, ExchangeRates.format(Math.abs(rule.nativeCents), rule.currency));
            result.add(new ResultRow(title, detail, amount, brand, "calendar", Color.WHITE, 0xff7285a7,
                    () -> actions.bill(rule, next)));
        }
        section("周期账单", result);
    }

    private void section(String title, List<ResultRow> items) {
        if (items.isEmpty()) return;
        rows.add(new ResultRow(title));
        for (int index = 0; index < items.size(); index++) {
            ResultRow row = items.get(index);
            row.first = index == 0;
            row.last = index + 1 == items.size();
            selectable.add(rows.size());
            rows.add(row);
        }
    }

    private void activate(int position) {
        ResultRow row = adapter.getItem(position);
        if (row.click == null) return;
        if (!state.query.trim().isEmpty()) state.selected = selectable.indexOf(position);
        state.first = list.getFirstVisiblePosition();
        View first = list.getChildAt(0);
        state.offset = first == null ? 0 : first.getTop() - list.getPaddingTop();
        adapter.notifyDataSetChanged();
        hideKeyboard();
        row.click.run();
    }

    private void highlight(int amount) {
        state.selected = Math.max(0, Math.min(selectable.size() - 1, state.selected + amount));
        int position = selectable.get(state.selected);
        adapter.notifyDataSetChanged();
        if (position < list.getFirstVisiblePosition() || position > list.getLastVisiblePosition()) {
            list.smoothScrollToPosition(position);
        }
    }

    private void submit() {
        if (state.query.trim().isEmpty() || selectable.isEmpty()) hideKeyboard();
        else activate(selectable.get(state.selected));
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    private ReceiptPresentation presentation(Ledger.Entry entry) {
        return presentations.computeIfAbsent(entry.id, id -> ReceiptPresentation.from(host, entry, originalTransactions));
    }

    private String baseMoney(BigDecimal cents) {
        return ExchangeRates.format(rates.displayCents(cents, base), base);
    }

    private static String frequency(String value) {
        switch (value) {
            case "WEEKLY": return "每周";
            case "QUARTERLY": return "每季度";
            case "SEMIANNUAL": return "每半年";
            case "YEARLY": return "每年";
            default: return "每月";
        }
    }

    private static boolean matchesNativeAmount(String query, long cents, String values) {
        if (!AMOUNT.matcher(query).matches()) return matches(query, values);
        BigDecimal requested = new BigDecimal(query);
        long actual = query.startsWith("-") || query.startsWith("+") ? cents : Math.abs(cents);
        return requested.compareTo(BigDecimal.valueOf(actual, 2)) == 0;
    }

    private static boolean matches(String query, String values) {
        String normalized = normalize(values);
        for (String token : query.split("\\s+")) if (!normalized.contains(token)) return false;
        return true;
    }

    private static String normalize(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace("−", "-").replace(",", "");
        return CURRENCY.matcher(normalized).replaceAll("").trim();
    }

    private final class ResultsAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public ResultRow getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return rows.get(position).click != null; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            FrameLayout frame = recycled instanceof FrameLayout ? (FrameLayout) recycled : new FrameLayout(host);
            frame.removeAllViews();
            ResultRow row = rows.get(position);
            if (row.click == null) {
                TextView heading = text(row.title, 15, MUTED, 700);
                heading.setGravity(Gravity.BOTTOM | Gravity.START);
                heading.setPadding(dp(24), 0, dp(17), dp(9));
                frame.addView(heading, new FrameLayout.LayoutParams(-1, -1));
                frame.setLayoutParams(new AbsListView.LayoutParams(-1, dp(position == 0 ? 44 : 45)));
                return frame;
            }
            boolean selected = !state.query.trim().isEmpty() && position == selectable.get(state.selected);
            frame.setLayoutParams(new AbsListView.LayoutParams(-1, dp(69.8f)));
            FrameLayout.LayoutParams groupSize = new FrameLayout.LayoutParams(-1, -1);
            groupSize.setMargins(dp(17), 0, dp(17), 0);
            FrameLayout group = new FrameLayout(host);
            group.setBackground(sectionBackground(row.first, row.last));
            frame.addView(group, groupSize);
            LinearLayout item = row();
            item.setPadding(dp(15), 0, dp(15), 0);
            if (selected) item.setBackground(round(ThemeColors.dark(host) ? 0xff253047 : 0xffeff5fc, 24));
            group.addView(item, new FrameLayout.LayoutParams(-1, -1));

            Bitmap logo = ReferenceAssets.receiptIcon(host, row.entry, row.brand);
            FrameLayout iconFrame = new FrameLayout(host);
            item.addView(iconFrame, new LinearLayout.LayoutParams(dp(44), dp(44)));
            FrameLayout.LayoutParams iconSize = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER);
            if (logo == null) {
                boolean category = row.entry != null && row.entry.transfer == 0;
                View mark = new Mark(row.glyph, category ? row.color : ThemeColors.text(host, row.color), category ? 26 : 21);
                mark.setBackground(round(category ? row.fill : ThemeColors.surface(host, row.fill), 10));
                iconFrame.addView(mark, iconSize);
            } else {
                ImageView icon = new ImageView(host);
                icon.setImageBitmap(logo);
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                icon.setBackground(round(ThemeColors.surface(host, WHITE), 10));
                icon.setClipToOutline(true);
                if (selected) iconFrame.setBackground(round(ThemeColors.surface(host, WHITE), 11));
                iconFrame.addView(icon, iconSize);
            }

            LinearLayout labels = new LinearLayout(host);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(row.title, 17.5f, INK, 500));
            if (!row.detail.isEmpty()) labels.addView(text(row.detail, 14, MUTED, 400));
            LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, -2, 1);
            titleSize.setMargins(dp(13), 0, dp(8), 0);
            item.addView(labels, titleSize);
            if (!row.amount.isEmpty()) {
                TextView figure = text(row.amount, 16, row.amountColor, 700);
                figure.setTypeface(ReferenceAssets.numbers(host, 700));
                item.addView(figure);
            }
            if (selected) {
                LinearLayout.LayoutParams arrowSize = new LinearLayout.LayoutParams(dp(21), dp(20));
                arrowSize.leftMargin = dp(8);
                item.addView(new Mark("enter", ThemeColors.text(host, BLUE), 14), arrowSize);
            }
            return frame;
        }
    }

    private GradientDrawable sectionBackground(boolean first, boolean last) {
        float top = first ? dp(24) : 0;
        float bottom = last ? dp(24) : 0;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ThemeColors.surface(host, WHITE));
        shape.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
        return shape;
    }

    private final class Mark extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();
        private final String glyph;
        private final Rect glyphBounds = new Rect();
        private final int color, size;

        Mark(String glyph, int color, int size) {
            super(host);
            this.glyph = glyph;
            this.color = color;
            this.size = dp(size);
        }

        @Override protected void onDraw(Canvas canvas) {
            if ("enter".equals(glyph) || "clear".equals(glyph) || "search".equals(glyph)) {
                drawControl(canvas);
            } else if ("income".equals(glyph) || "transfer".equals(glyph) || "repeat".equals(glyph)
                    || "bill".equals(glyph) || "receipt".equals(glyph)) {
                drawShortcut(canvas);
            } else {
                String symbol = tabler(glyph);
                brush.setTypeface(ReferenceAssets.icons(host));
                if (symbol != null && brush.hasGlyph(symbol)) {
                    brush.setColor(color);
                    brush.setStyle(Paint.Style.FILL);
                    brush.setTextSize(size * 1.26f);
                    brush.getTextBounds(symbol, 0, symbol.length(), glyphBounds);
                    canvas.drawText(symbol, getWidth() / 2f - glyphBounds.exactCenterX(),
                            getHeight() / 2f - glyphBounds.exactCenterY(), brush);
                } else {
                    TransactionEditor.drawGlyph(canvas, glyph, brush, color,
                            (getWidth() - size) / 2f, (getHeight() - size) / 2f, size);
                }
            }
        }

        private void drawShortcut(Canvas canvas) {
            int save = canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 24f, size / 24f);
            brush.setColor(color);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(1.7f);
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeJoin(Paint.Join.ROUND);
            switch (glyph) {
                case "income":
                    poly(canvas, 7, 15, 3, 15, 3, 6, 16, 6, 16, 9);
                    canvas.drawRoundRect(7.5f, 9.7f, 20.5f, 19, 1.2f, 1.2f, brush);
                    canvas.drawCircle(14, 14.5f, 2, brush);
                    break;
                case "transfer":
                    poly(canvas, 7, 10, 20, 10, 16, 6);
                    poly(canvas, 17, 14, 4, 14, 8, 18);
                    break;
                case "receipt":
                    poly(canvas, 6, 4, 18, 4, 18, 20, 15, 18, 12, 20, 9, 18, 6, 20, 6, 4);
                    canvas.drawLine(9, 9, 15, 9, brush);
                    canvas.drawLine(9, 13, 14, 13, brush);
                    break;
                default:
                    poly(canvas, 20, 9, 20, 5, 4.5f, 5, 4.5f, 20, 12, 20);
                    canvas.drawLine(4.5f, 10, 16, 10, brush);
                    canvas.drawLine(8.4f, 3.5f, 8.4f, 7, brush);
                    canvas.drawLine(15.4f, 3.5f, 15.4f, 7, brush);
                    if ("bill".equals(glyph)) {
                        canvas.drawLine(15, 17, 21, 17, brush);
                        canvas.drawLine(18, 14, 18, 20, brush);
                    } else {
                        canvas.drawArc(14, 14, 21, 21, -55, -282, false, brush);
                        poly(canvas, 19.4f, 13, 21, 15.4f, 18, 16.2f);
                    }
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void poly(Canvas canvas, float... coordinates) {
            outline.rewind();
            outline.moveTo(coordinates[0], coordinates[1]);
            for (int index = 2; index < coordinates.length; index += 2) outline.lineTo(coordinates[index], coordinates[index + 1]);
            canvas.drawPath(outline, brush);
        }

        private void drawControl(Canvas canvas) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = size * .46f;
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(Math.max(dp(1.6f), size * .088f));
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeJoin(Paint.Join.ROUND);
            brush.setColor(color);
            switch (glyph) {
                case "enter":
                    outline.rewind();
                    outline.moveTo(x + r * .7f, y - r * .76f);
                    outline.lineTo(x + r * .7f, y - r * .07f);
                    outline.quadTo(x + r * .7f, y + r * .4f, x + r * .26f, y + r * .4f);
                    outline.lineTo(x - r * .85f, y + r * .4f);
                    outline.moveTo(x - r * .36f, y - r * .09f);
                    outline.lineTo(x - r * .85f, y + r * .4f);
                    outline.lineTo(x - r * .36f, y + r * .89f);
                    canvas.drawPath(outline, brush);
                    break;
                case "clear":
                    canvas.drawCircle(x, y, r, brush);
                    canvas.drawLine(x - r * .24f, y - r * .24f, x + r * .24f, y + r * .24f, brush);
                    canvas.drawLine(x - r * .24f, y + r * .24f, x + r * .24f, y - r * .24f, brush);
                    break;
                default:
                    canvas.drawCircle(x - r * .14f, y - r * .14f, r * .7f, brush);
                    canvas.drawLine(x + r * .36f, y + r * .36f, x + r * .94f, y + r * .94f, brush);
            }
        }
    }

    private static String tabler(String glyph) {
        switch (glyph) {
            case "report": return "\uea59";
            case "wallet": return "\ueb75";
            case "target": return "\ueb23";
            case "list": return "\ueb6b";
            case "settings": return "\ueb20";
            case "assistant": return "\uf00b";
            case "currency": return "\ueb84";
            case "world": return "\ueb54";
            case "bell": return "\uea35";
            case "export": return "\uede1";
            case "moon": return "\ueaf8";
            default: return null;
        }
    }

    private TextView text(String value, float size, int color, int weight) {
        TextView text = new TextView(host);
        text.setText(value);
        text.setTextSize(size * (11f / 12f));
        text.setTextColor(ThemeColors.text(host, color));
        text.setTypeface(ReferenceAssets.text(host, weight));
        text.setIncludeFontPadding(false);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * (11f / 12f) * host.getResources().getDisplayMetrics().density);
    }

    private static final class Shortcut {
        final Action action;
        final String name, detail, glyph, keywords;
        final int color, fill;
        final boolean quick;

        Shortcut(Action action, String name, String detail, String glyph, int color, int fill, boolean quick, String keywords) {
            this.action = action;
            this.name = name;
            this.detail = detail;
            this.glyph = glyph;
            this.color = color;
            this.fill = fill;
            this.quick = quick;
            this.keywords = keywords;
        }
    }

    private static final class ResultRow {
        final String title, detail, amount, brand, glyph;
        final Ledger.Entry entry;
        final int color, fill, amountColor;
        final Runnable click;
        boolean first, last;

        ResultRow(String title) {
            this(title, "", "", "", "", 0, 0, null);
        }

        ResultRow(String title, String detail, String amount, String brand, String glyph, int color, int fill, Runnable click) {
            this(title, detail, amount, brand, glyph, color, fill, click, INK, null);
        }

        ResultRow(String title, String detail, String amount, String brand, String glyph, int color, int fill,
                  Runnable click, int amountColor, Ledger.Entry entry) {
            this.entry = entry;
            this.title = title;
            this.detail = detail;
            this.amount = amount;
            this.brand = brand;
            this.glyph = glyph;
            this.color = color;
            this.fill = fill;
            this.click = click;
            this.amountColor = amountColor;
        }
    }
}
