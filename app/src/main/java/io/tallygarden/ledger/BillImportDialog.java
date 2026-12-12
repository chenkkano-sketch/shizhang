package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Assign every receipt before committing the selected accounts and their entries together. */
final class BillImportDialog {
    private final Activity host;
    private final LedgerModal modal;
    private final BillImport bill;
    private final BillAccounts targets;
    private LedgerModal accountPicker;
    private Dialog editor;
    private final Map<String, TextView> selections = new HashMap<>();
    private TextView hint, confirm;

    void show(Runnable dismissed) {
        modal.setOnDismissListener(dialog -> dismissed.run());
        modal.show();
    }

    void dismiss() {
        if (editor != null) editor.dismiss();
        if (accountPicker != null) accountPicker.dismiss();
        modal.dismiss();
    }

    BillImportDialog(Activity host, BillImport bill, List<Ledger.Account> accounts, boolean demo,
                     Consumer<Map<String, Ledger.Account>> save) {
        this.host = host;
        this.bill = bill;
        targets = new BillAccounts(bill.methods.keySet(), accounts);
        modal = new LedgerModal(host, bill.source.label + "账单预览");
        List<String> skipped = new ArrayList<>();
        if (bill.duplicates > 0) skipped.add(bill.duplicates + " 笔重复");
        if (bill.neutral > 0) skipped.add(bill.neutral + " 笔不计收支");
        if (bill.unfinished > 0) skipped.add(bill.unfinished + " 笔状态未确认");
        if (bill.invalid > 0) skipped.add(bill.invalid + " 笔格式异常");
        String reason = skipped.isEmpty() ? "" : "已跳过 " + String.join("，", skipped);
        if (bill.rows.isEmpty()) {
            modal.describe(LedgerModal.Mark.POST, "没有可新增的收支" + (reason.isEmpty() ? "" : "\n" + reason));
            modal.cancelAction("知道了");
            return;
        }

        String dates = bill.first.equals(bill.last) ? bill.first.toString() : bill.first + " 至 " + bill.last;
        TextView range = modal.text(dates, 14, modal.muted, false);
        range.setGravity(Gravity.CENTER);
        modal.body.addView(range);
        LinearLayout totals = new LinearLayout(host);
        totals.setOrientation(LinearLayout.VERTICAL);
        totals.setBackground(modal.round(modal.tile, 17));
        totals.setPadding(modal.dp(14), modal.dp(8), modal.dp(14), modal.dp(8));
        total(totals, "收入", bill.incomeCount, bill.incomeCents);
        total(totals, "支出", bill.expenseCount, bill.expenseCents);
        modal.body.addView(totals, spaced(12));
        if (!reason.isEmpty()) message(reason, modal.muted);
        if (bill.source == BillImport.Source.ALIPAY) {
            message("同一时段请只导入记账本或交易流水中的一种，避免重复记账。", modal.muted);
        }
        if (demo) message("当前账本含示例数据。如需清空示例，请在导入前操作，以免一起删除导入的流水。", modal.danger);

        modal.body.addView(modal.text("记入账户", 15, modal.ink, true), spaced(16));
        hint = modal.text("", 13, modal.muted, false);
        hint.setLineSpacing(modal.dp(2), 1);
        modal.body.addView(hint, spaced(6));
        confirm = modal.actions("取消", importLabel(), false, () -> {
            if (targets.remaining() == bill.methods.size()) {
                pick(bill.methods.size() == 1 ? bill.methods.keySet().iterator().next() : null);
                return;
            }
            for (String method : bill.methods.keySet()) {
                if (targets.selected(method) == null) {
                    pick(method);
                    return;
                }
            }
            save.accept(targets.confirmed());
        });
        if (bill.methods.size() > 1) method(null, "全部流水");
        showMethods(new ArrayList<>(bill.methods.keySet()), 0);
    }

    private String importLabel() {
        return "导入 " + bill.rows.size() + " 笔";
    }

    private void total(LinearLayout totals, String title, int count, long cents) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(modal.dp(34));
        row.addView(modal.text(title + "  " + count + " 笔", 14, modal.muted, false),
                new LinearLayout.LayoutParams(0, -2, 1));
        String money = ThemeColors.mask(host, ExchangeRates.format(cents, "CNY"));
        TextView value = modal.text(money, 17, modal.ink, true);
        value.setTypeface(ReferenceAssets.numbers(host, 700));
        row.addView(value);
        totals.addView(row);
    }

    private void message(String text, int color) {
        TextView message = modal.text(text, 13, color, false);
        message.setLineSpacing(modal.dp(2), 1);
        modal.body.addView(message, spaced(8));
    }

    private void showMethods(List<String> methods, int start) {
        int end = Math.min(methods.size(), start + 12);
        for (int i = start; i < end; i++) {
            String method = methods.get(i);
            method(method, label(method) + "  ·  " + bill.methods.get(method) + " 笔");
        }
        if (end < methods.size()) {
            TextView more = modal.text("显示更多支付方式（剩余 " + (methods.size() - end) + " 种）", 14, modal.accent, true);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(modal.dp(46));
            more.setOnClickListener(v -> {
                modal.body.removeView(more);
                showMethods(methods, end);
            });
            modal.body.addView(more, spaced(4));
        }
        refresh();
    }

    private static String label(String method) {
        if (method == null) return "全部流水";
        return method.isEmpty() ? "未注明支付方式" : method;
    }

    private void method(String method, String label) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(modal.dp(48));
        row.setBackground(modal.press(method == null ? modal.tint : modal.tile, 15));
        row.setPadding(modal.dp(12), modal.dp(8), modal.dp(10), modal.dp(8));
        TextView name = modal.text(label, 14, modal.ink, method == null);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView selected = modal.text("", 14, modal.accent, true);
        selections.put(method, selected);
        selected.setMaxWidth(modal.dp(140));
        selected.setSingleLine();
        selected.setEllipsize(TextUtils.TruncateAt.END);
        selected.setPadding(modal.dp(6), 0, 0, 0);
        row.addView(selected);
        row.addView(modal.icon("\uea61", 18, modal.accent));
        row.setOnClickListener(view -> pick(method));
        modal.body.addView(row, spaced(7));
    }

    private void refresh() {
        int remaining = targets.remaining();
        boolean empty = targets.choices().isEmpty();
        confirm.setText(remaining == 0 ? importLabel() : empty ? "新建账户" : "选择账户");
        if (empty) hint.setText("还没有人民币账户。新建账户后，确认导入时一起保存。");
        else if (remaining == 0) hint.setText("导入后，已开启余额跟踪的账户会自动更新。");
        else if (remaining < bill.methods.size()) hint.setText(host.getString(R.string.bill_accounts_remaining, remaining));
        else hint.setText(bill.methods.size() > 1 ? "可统一记入一个人民币账户，也可按支付方式分别设置。" : "请选择或新建人民币账户。");
        for (Map.Entry<String, TextView> entry : selections.entrySet()) {
            String method = entry.getKey();
            Ledger.Account account = targets.selected(method);
            String value;
            if (account != null) value = (account.id == 0 ? "新建 · " : "") + account.name;
            else if (method == null && remaining == 0) value = "已分别设置";
            else if (method == null && remaining < bill.methods.size()) value = "统一设置";
            else if (empty) value = "＋ 新建账户";
            else value = method == null || bill.methods.size() == 1 ? "选择或新建账户" : "选择账户";
            entry.getValue().setText(value);
        }
    }

    private void pick(String method) {
        if (targets.choices().isEmpty()) {
            create(method);
            return;
        }
        LedgerModal picker = new LedgerModal(host, "选择记入账户");
        TextView scope = picker.text(method == null ? "应用到全部支付方式" : label(method), 14, picker.muted, false);
        scope.setMaxLines(2);
        scope.setEllipsize(TextUtils.TruncateAt.END);
        scope.setGravity(Gravity.CENTER);
        picker.body.addView(scope);
        TextView add = picker.text("＋ 新建账户", 15, picker.accent, true);
        add.setGravity(Gravity.CENTER);
        add.setMinHeight(picker.dp(48));
        add.setBackground(picker.press(picker.tint, 14));
        add.setOnClickListener(view -> {
            picker.dismiss();
            create(method);
        });
        picker.body.addView(add, spaced(10));
        Ledger.Account current = targets.selected(method);
        for (Ledger.Account account : targets.choices()) {
            boolean checked = account == current;
            String suffix = TextUtils.isEmpty(account.suffix) ? "" : " · " + account.suffix;
            String title = account.name + suffix + (account.id == 0 ? "（待创建）" : "") + (account.trackBalance ? "" : "（不计余额）");
            TextView option = picker.text(title, 15, checked ? picker.accent : picker.ink, checked);
            option.setGravity(Gravity.CENTER_VERTICAL);
            option.setMinHeight(picker.dp(50));
            option.setPadding(picker.dp(12), picker.dp(8), picker.dp(12), picker.dp(8));
            option.setSelected(checked);
            option.setBackground(picker.press(checked ? picker.tile : picker.paper, 14));
            option.setOnClickListener(item -> {
                targets.choose(method, account);
                refresh();
                picker.dismiss();
            });
            picker.body.addView(option, spaced(2));
        }
        picker.cancelAction("取消");
        accountPicker = picker;
        picker.setOnDismissListener(dialog -> accountPicker = null);
        picker.show();
    }

    private void create(String method) {
        editor = AccountEditor.forImport(host, bill.source, method, draft -> {
            targets.add(draft);
            targets.choose(method, draft);
            refresh();
        });
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = modal.dp(top);
        return size;
    }
}
