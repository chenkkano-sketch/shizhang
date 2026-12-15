package io.tallygarden.ledger;

import android.app.Activity;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Records money that has already arrived. No payment SDK or network request is involved. */
final class RefundSheet {
    interface Actions {
        void post(Ledger.Entry source, long expectedRemaining, long amount, LocalDate day, String note);
        void undo(Ledger.Entry credit);
    }

    private final LedgerModal modal;
    private final Refunds refunds;
    private final EditText amount;
    private final TextView preview;
    private LocalDate day = LocalDate.now();
    private boolean all;

    RefundSheet(Activity host, Refunds refunds, String account, Actions actions, Runnable refresh) {
        this.refunds = refunds;
        modal = new LedgerModal(host, refunds.returned() == 0 ? "登记退款" : "继续退款");
        String left = display(refunds.remaining());
        TextView limit = modal.text("可退 " + left + "  ·  退回 " + account, 14, modal.muted, false);
        limit.setGravity(Gravity.CENTER);
        add(limit, 0);
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        amount = new EditText(host);
        modal.styleInput(amount);
        amount.setSingleLine(true);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        amount.setHint("退款金额 " + refunds.charge.currency);
        amount.setContentDescription("本次退款金额，" + refunds.charge.currency);
        line.addView(amount, new LinearLayout.LayoutParams(0, -2, 1));
        TextView full = modal.text(refunds.returned() == 0 ? "全额退" : "退剩余", 15, modal.accent, true);
        full.setGravity(Gravity.CENTER);
        full.setBackground(modal.press(modal.tint, 15));
        LinearLayout.LayoutParams quick = new LinearLayout.LayoutParams(modal.dp(78), modal.dp(52));
        quick.leftMargin = modal.dp(8);
        line.addView(full, quick);
        add(line, 14);
        FieldError error = new FieldError(modal.body, amount);
        preview = modal.text("", 13, modal.muted, false);
        preview.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(preview, 8);
        amount.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                all = false;
                amount.setHint("退款金额 " + refunds.charge.currency);
                update();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        full.setOnClickListener(view -> {
            if (ThemeColors.hidden(host)) {
                amount.setText("");
                amount.setHint("已选全部可退金额");
            } else {
                amount.setText(BigDecimal.valueOf(refunds.remaining(), 2).toPlainString());
                amount.selectAll();
            }
            all = true;
            update();
        });
        update();

        DateTimeFormatter date = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);
        TextView when = modal.text("到账日期    " + day.format(date) + "  ›", 15, modal.ink, false);
        when.setGravity(Gravity.CENTER_VERTICAL);
        when.setPadding(modal.dp(15), modal.dp(12), modal.dp(12), modal.dp(12));
        when.setMinimumHeight(modal.dp(48));
        when.setBackground(modal.press(modal.tile, 15));
        when.setOnClickListener(v -> LedgerDatePicker.show(host, "退款到账日期", day, refunds.charge.date, LocalDate.now(), next -> {
            day = next;
            when.setText("到账日期    " + day.format(date) + "  ›");
        }));
        add(when, 12);
        EditText note = new EditText(host);
        modal.styleInput(note);
        note.setSingleLine(true);
        note.setHint("退款备注（选填）");
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        note.setImeOptions(EditorInfo.IME_ACTION_DONE);
        add(note, 8);
        add(modal.text("只记录已到账的退款，不会向支付平台发起申请。", 13, modal.muted, false), 12);

        modal.actions("取消", "确认登记", false, () -> {
            try {
                long cents = readAmount();
                actions.post(refunds.charge, refunds.remaining(), cents, day, note.getText().toString().trim());
            } catch (IllegalArgumentException invalid) {
                error.show(invalid.getMessage());
                return;
            }
            modal.dismiss();
            refresh.run();
        });
        modal.show();
    }

    private long readAmount() {
        if (all) return refunds.remaining();
        String value = amount.getText().toString().trim().replace(',', '.');
        if (value.isEmpty()) throw new IllegalArgumentException("请输入金额，或选择退回全部可退金额");
        long cents = Ledger.parseCents(value.startsWith(".") ? "0" + value : value);
        if (cents <= 0) throw new IllegalArgumentException("退款金额必须大于零");
        if (cents > refunds.remaining()) throw new IllegalArgumentException("退款金额超过可退金额");
        return cents;
    }

    private void update() {
        try {
            long cents = readAmount();
            preview.setTextColor(modal.accent);
            preview.setText((cents == refunds.remaining() ? "全额退款" : "部分退款")
                    + "  ·  退后实付 " + display(refunds.remaining() - cents));
        } catch (IllegalArgumentException invalid) {
            boolean empty = amount.length() == 0;
            preview.setTextColor(empty ? modal.muted : modal.danger);
            preview.setText(empty ? "部分退款可分多次登记" : invalid.getMessage());
        }
    }

    private String display(long cents) {
        return ThemeColors.mask(modal.getContext(), ExchangeRates.format(cents, refunds.charge.currency));
    }

    private void add(View child, int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = modal.dp(top);
        modal.body.addView(child, size);
    }
}
