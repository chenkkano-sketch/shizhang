package io.tallygarden.ledger;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Review the exact append set and optionally link each payment method to a CNY account. */
final class BillImportDialog {
    private final Activity host;
    private final LedgerModal modal;
    private LedgerModal accountPicker;
    private final List<Ledger.Account> choices = new ArrayList<>();
    private final Map<String, Long> mapping = new HashMap<>();

    void show(Runnable dismissed) {
        modal.setOnDismissListener(dialog -> dismissed.run());
        modal.show();
    }

    void dismiss() {
        if (accountPicker != null) accountPicker.dismiss();
        modal.dismiss();
    }

    BillImportDialog(Activity host, BillImport bill, List<Ledger.Account> accounts, boolean demo,
                     Consumer<Map<String, Long>> save) {
        this.host = host;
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

        choices.add(Ledger.UNASSIGNED);
        for (Ledger.Account account : accounts) if ("CNY".equals(account.currency)) choices.add(account);
        if (choices.size() == 1 || bill.methods.size() > 64) {
            message("收支将记入「未指定账户」，不影响钱包余额。", modal.muted);
        } else {
            modal.body.addView(modal.text("记入账户", 15, modal.ink, true), spaced(16));
            message("可选人民币账户，未指定时不影响钱包余额。", modal.muted);
            for (Map.Entry<String, Integer> item : bill.methods.entrySet()) {
                method(item.getKey(), item.getValue());
            }
        }
        modal.actions("取消", "导入 " + bill.rows.size() + " 笔", false, () -> {
            modal.dismiss();
            save.accept(new HashMap<>(mapping));
        });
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

    private void method(String method, int count) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(modal.dp(52));
        row.setBackground(modal.press(modal.tile, 15));
        row.setPadding(modal.dp(12), modal.dp(8), modal.dp(10), modal.dp(8));
        String label = method.isEmpty() ? "未注明支付方式" : method;
        TextView name = modal.text(label + "  ·  " + count + " 笔", 14, modal.ink, false);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView selected = modal.text(Ledger.UNASSIGNED_ACCOUNT_NAME, 14, modal.accent, true);
        selected.setMaxWidth(modal.dp(122));
        selected.setSingleLine();
        selected.setEllipsize(TextUtils.TruncateAt.END);
        selected.setPadding(modal.dp(6), 0, 0, 0);
        row.addView(selected);
        row.addView(modal.icon("\uea61", 18, modal.accent));
        row.setOnClickListener(view -> {
            LedgerModal picker = new LedgerModal(host, "选择记入账户");
            for (Ledger.Account account : choices) {
                boolean checked = account.id == mapping.getOrDefault(method, Ledger.UNASSIGNED_ACCOUNT);
                String title = account.name + (account.trackBalance ? "" : "（不计余额）");
                TextView option = picker.text(title, 15, checked ? picker.accent : picker.ink, checked);
                option.setGravity(Gravity.CENTER_VERTICAL);
                option.setMinHeight(picker.dp(50));
                option.setPadding(picker.dp(12), picker.dp(8), picker.dp(12), picker.dp(8));
                option.setSelected(checked);
                option.setBackground(picker.press(checked ? picker.tint : picker.paper, 14));
                option.setOnClickListener(item -> {
                    mapping.put(method, account.id);
                    selected.setText(account.name);
                    picker.dismiss();
                });
                picker.body.addView(option, new LinearLayout.LayoutParams(-1, -2));
            }
            picker.cancelAction("取消");
            accountPicker = picker;
            picker.setOnDismissListener(dialog -> accountPicker = null);
            picker.show();
        });
        modal.body.addView(row, spaced(7));
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = modal.dp(top);
        return size;
    }
}
