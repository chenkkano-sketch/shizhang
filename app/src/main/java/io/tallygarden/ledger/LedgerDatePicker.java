package io.tallygarden.ledger;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;

final class LedgerDatePicker {
    private enum Mode { DAYS, MONTHS, YEARS }
    private static final DateTimeFormatter SUMMARY = DateTimeFormatter.ofPattern("uuuu年M月d日 EEE", Locale.CHINA);
    private static final DateTimeFormatter EDIT = DateTimeFormatter.ofPattern("uuuu/MM/dd", Locale.ROOT);
    private final Activity host;
    private final LedgerModal modal;
    private final PickerDates dates;
    private final Consumer<LocalDate> done;
    private final LocalDate today = LocalDate.now();
    private Mode mode = Mode.DAYS;
    private int firstYear;
    private EditText input;
    private FieldError error;

    static void show(Activity host, String title, LocalDate initial, Consumer<LocalDate> done) {
        show(host, title, initial, LocalDate.of(Math.min(1900, initial.getYear()), 1, 1),
                LocalDate.of(Math.max(2100, initial.getYear()), 12, 31), done);
    }

    static void show(Activity host, String title, LocalDate initial, LocalDate min, LocalDate max,
                     Consumer<LocalDate> done) {
        new LedgerDatePicker(host, title, new PickerDates(initial, min, max), done);
    }

    private LedgerDatePicker(Activity host, String title, PickerDates dates, Consumer<LocalDate> done) {
        this.host = host;
        this.dates = dates;
        this.done = done;
        modal = new LedgerModal(host, title);
        modal.actions("取消", "确定", false, this::confirm);
        calendar();
        modal.show();
    }

    private void confirm() {
        if (!modal.isShowing() || (input != null && !readInput(true))) return;
        modal.dismiss();
        done.accept(dates.selected);
    }

    private void calendar() {
        modal.body.removeAllViews();
        LinearLayout top = row(46);
        LinearLayout summary = new LinearLayout(host);
        summary.setBaselineAligned(false);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setBackground(modal.press(modal.tile, 16));
        summary.setPadding(modal.dp(12), 0, modal.dp(10), 0);
        String value = dates.selected.format(SUMMARY);
        TextView label = cell(value, 16, modal.ink, true);
        summary.addView(label, new LayoutParams(0, -1, 1));
        summary.addView(modal.icon("\ueb04", 18, modal.muted), new LayoutParams(modal.dp(24), -1));
        summary.setContentDescription(value + "，输入日期");
        summary.setOnClickListener(v -> edit());
        top.addView(summary, new LayoutParams(0, -1, 1));
        if (dates.allows(today)) {
            TextView shortcut = cell("今天", 15, modal.accent, true);
            shortcut.setBackground(modal.press(modal.tint, 16));
            shortcut.setOnClickListener(v -> select(today));
            LayoutParams params = new LayoutParams(modal.dp(58), -1);
            params.leftMargin = modal.dp(8);
            top.addView(shortcut, params);
        }

        LinearLayout nav = row(modal.compact ? 48 : 54);
        arrow(nav, -1);
        if (mode == Mode.YEARS) {
            int end = Math.min(firstYear + 11, dates.max.getYear());
            selector(nav, firstYear + " – " + end + "年", Mode.YEARS);
        } else {
            selector(nav, dates.month.getYear() + "年", Mode.YEARS);
            selector(nav, dates.month.getMonthValue() + "月", Mode.MONTHS);
        }
        arrow(nav, 1);
        if (mode == Mode.DAYS) days();
        else choices();
    }

    private void selector(LinearLayout nav, String value, Mode next) {
        LinearLayout button = new LinearLayout(host);
        button.setBaselineAligned(false);
        button.setGravity(Gravity.CENTER);
        button.setBackground(modal.press(Color.TRANSPARENT, 16));
        boolean expanded = mode == next;
        int color = expanded ? modal.accent : modal.ink;
        TextView title = cell(value, 16, color, true);
        title.setMaxWidth(Math.max(modal.dp(45), (modal.getWindow().getAttributes().width - modal.dp(124))
                / (mode == Mode.YEARS ? 1 : 2) - modal.dp(20)));
        button.addView(title, new LayoutParams(-2, -1));
        button.addView(modal.icon(expanded ? "\uea62" : "\uea5f", 17, color), new LayoutParams(modal.dp(20), -1));
        String action = expanded ? "返回日历" : next == Mode.YEARS ? "选择年份" : "选择月份";
        button.setContentDescription(value + "，" + action);
        button.setOnClickListener(v -> {
            mode = expanded ? Mode.DAYS : next;
            int min = dates.min.getYear();
            firstYear = min + (dates.month.getYear() - min) / 12 * 12;
            calendar();
        });
        nav.addView(button, new LayoutParams(0, modal.dp(44), 1));
    }

    private void arrow(LinearLayout nav, int step) {
        boolean forward = step > 0;
        TextView arrow = modal.icon(forward ? "\uea61" : "\uea60", 22, modal.ink);
        arrow.setBackground(modal.press(Color.TRANSPARENT, 22));
        YearMonth next = dates.month.plusMonths(mode == Mode.MONTHS ? step * 12 : step);
        boolean enabled;
        if (mode == Mode.YEARS) {
            enabled = forward ? firstYear + 12 <= dates.max.getYear() : firstYear > dates.min.getYear();
            arrow.setContentDescription(forward ? "下一组年份" : "上一组年份");
        } else if (mode == Mode.MONTHS) {
            enabled = next.getYear() >= dates.min.getYear() && next.getYear() <= dates.max.getYear();
            arrow.setContentDescription(forward ? "下一年" : "上一年");
        } else {
            enabled = dates.allows(next);
            arrow.setContentDescription(forward ? "下个月" : "上个月");
        }
        if (enabled) arrow.setOnClickListener(v -> {
            if (mode == Mode.YEARS) firstYear += step * 12;
            else dates.browse(next);
            calendar();
        });
        arrow.setEnabled(enabled);
        if (!enabled) arrow.setAlpha(.24f);
        nav.addView(arrow, new LayoutParams(modal.dp(44), modal.dp(44)));
    }

    private void days() {
        LinearLayout labels = row(26);
        for (String day : new String[]{"一", "二", "三", "四", "五", "六", "日"}) {
            labels.addView(cell(day, 13, modal.muted, false), new LayoutParams(0, -1, 1));
        }
        LocalDate first = dates.month.atDay(1);
        int offset = first.getDayOfWeek().getValue() - 1;
        int weeks = offset + dates.month.lengthOfMonth() > 35 ? 6 : 5;
        for (int week = 0; week < weeks; week++) {
            LinearLayout row = row((modal.compact ? 216 : 240) / weeks);
            for (int column = 0; column < 7; column++) {
                LocalDate date = first.plusDays(week * 7 + column - offset);
                boolean current = dates.month.equals(YearMonth.from(date));
                boolean selected = date.equals(dates.selected);
                boolean now = today.equals(date);
                TextView day = cell(String.valueOf(date.getDayOfMonth()), 16,
                        selected ? Color.WHITE : now ? modal.accent : current ? modal.ink : modal.muted, false);
                day.setTypeface(ReferenceAssets.numbers(host, selected || now ? 900 : 700));
                day.setContentDescription(date.format(SUMMARY) + (now ? "，今天" : ""));
                day.setSelected(selected);
                if (now && !selected) {
                    GradientDrawable highlight = modal.round(modal.tint, 13);
                    highlight.setStroke(modal.dp(1), modal.accent);
                    day.setBackground(highlight);
                } else day.setBackground(modal.press(selected ? modal.primary : Color.TRANSPARENT, 13));
                boolean allowed = dates.allows(date);
                day.setEnabled(allowed);
                if (!allowed) day.setAlpha(.28f);
                else {
                    if (!current && !selected && !now) day.setAlpha(.6f);
                    day.setOnClickListener(v -> select(date));
                }
                row.addView(day, spaced(1, 2));
            }
        }
    }

    private void choices() {
        boolean years = mode == Mode.YEARS;
        for (int group = 0; group < 4; group++) {
            LinearLayout row = row(modal.compact ? 60 : 66);
            for (int column = 0; column < 3; column++) {
                int index = group * 3 + column;
                int value = years ? firstYear + index : index + 1;
                YearMonth month = years ? dates.month.withYear(value) : dates.month.withMonth(value);
                boolean allowed = years ? value <= dates.max.getYear() : dates.allows(month);
                boolean selected = years ? value == dates.month.getYear() : dates.month.equals(month);
                TextView cell = cell(value + (years ? "年" : "月"), 16, selected ? Color.WHITE : modal.ink, true);
                cell.setBackground(modal.press(selected ? modal.primary : modal.tile, 15));
                cell.setSelected(selected);
                cell.setEnabled(allowed);
                if (allowed) cell.setOnClickListener(v -> {
                    dates.selectMonth(month);
                    mode = Mode.DAYS;
                    calendar();
                });
                else cell.setAlpha(.28f);
                row.addView(cell, spaced(4, 7));
            }
        }
    }

    private void select(LocalDate date) {
        dates.select(date);
        mode = Mode.DAYS;
        calendar();
    }

    private void edit() {
        modal.body.removeAllViews();
        input = new EditText(host);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setContentDescription("输入日期");
        input.setText(dates.selected.format(EDIT));
        input.setSelectAllOnFocus(true);
        modal.styleInput(input);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            confirm();
            return true;
        });
        LinearLayout line = row(52);
        line.addView(input, new LayoutParams(0, -1, 1));
        TextView back = modal.icon("\uea53", 24, modal.accent);
        back.setContentDescription("返回日历");
        back.setBackground(modal.press(modal.tint, 16));
        back.setOnClickListener(v -> {
            readInput(false);
            InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
            input = null;
            error = null;
            mode = Mode.DAYS;
            calendar();
        });
        LayoutParams size = new LayoutParams(modal.dp(52), -1);
        size.leftMargin = modal.dp(8);
        line.addView(back, size);
        String range = dates.min.format(EDIT) + " – " + dates.max.format(EDIT);
        TextView hint = modal.text(range, 13, modal.muted, false);
        hint.setPadding(modal.dp(6), modal.dp(8), 0, 0);
        modal.body.addView(hint);
        error = new FieldError(modal.body, input);
        modal.focus(input);
    }

    private boolean readInput(boolean validate) {
        LocalDate date = PickerDates.parse(input.getText().toString());
        if (date != null && dates.allows(date)) {
            dates.select(date);
            return true;
        }
        if (validate) error.show(date == null ? "请输入有效日期，例如 " + dates.selected.format(EDIT)
                : "日期超出可选范围");
        return false;
    }

    private TextView cell(String value, int size, int color, boolean bold) {
        TextView label = modal.text(value, size, color, bold);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        // Keep the full date legible even when a narrow window and a large font coincide.
        label.setAutoSizeTextTypeUniformWithConfiguration(modal.dp(11),
                Math.max(modal.dp(12), Math.round(label.getTextSize())), 1, TypedValue.COMPLEX_UNIT_PX);
        return label;
    }

    private LinearLayout row(int height) {
        LinearLayout line = new LinearLayout(host);
        line.setBaselineAligned(false);
        line.setGravity(Gravity.CENTER);
        modal.body.addView(line, new LayoutParams(-1, modal.dp(height)));
        return line;
    }

    private LayoutParams spaced(int horizontal, int vertical) {
        LayoutParams size = new LayoutParams(0, -1, 1);
        int x = modal.dp(horizontal), y = modal.dp(vertical);
        size.setMargins(x, y, x, y);
        return size;
    }
}
