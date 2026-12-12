package io.tallygarden.ledger;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;

final class ReminderTimeSheet {
    private static final double FULL_CIRCLE = 2 * Math.PI;

    private final Activity host;
    private final LedgerModal modal;
    private final IntConsumer confirmed;
    private final boolean twelveHour;
    private final TextView error;
    private int hour, minute;
    private boolean minuteMode, keyboard;
    private TextView hourLabel, minuteLabel, morningLabel, afternoonLabel;
    private EditText hourInput, minuteInput;
    private Dial dial;

    static void show(Activity host, int minutes, IntConsumer confirmed) {
        new ReminderTimeSheet(host, minutes, false, confirmed).open();
    }

    static void showEntry(Activity host, int minutes, IntConsumer confirmed) {
        new ReminderTimeSheet(host, minutes, true, confirmed).open();
    }

    private ReminderTimeSheet(Activity host, int minutes, boolean twelveHour, IntConsumer confirmed) {
        this.host = host;
        this.twelveHour = twelveHour;
        this.confirmed = confirmed;
        hour = minutes / 60;
        minute = minutes % 60;
        modal = new LedgerModal(host, twelveHour ? "记账时间" : "提醒时间");
        error = modal.text("", 14, modal.danger, false);
        error.setGravity(Gravity.CENTER);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    private void open() {
        modal.body.setGravity(Gravity.CENTER_HORIZONTAL);
        modal.actions("取消", "确定", false, this::submit);
        render();
        modal.show();
    }

    private void render() {
        modal.body.removeAllViews();
        boolean wasMinuteMode = minuteMode;
        LinearLayout numbers = new LinearLayout(host);
        numbers.setGravity(Gravity.CENTER_VERTICAL);
        modal.body.addView(numbers, new LinearLayout.LayoutParams(-1, dp(modal.compact ? 58 : 72)));
        if (keyboard) {
            error.setVisibility(View.GONE);
            modal.body.addView(error, new LinearLayout.LayoutParams(-1, -2));
        }
        hourLabel = addNumber(numbers, false);
        TextView separator = modal.text(":", 32, modal.muted, true);
        separator.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 32);
        separator.setGravity(Gravity.CENTER);
        separator.setTypeface(ReferenceAssets.numbers(host, 900));
        separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        numbers.addView(separator, new LinearLayout.LayoutParams(dp(26), -1));
        minuteLabel = addNumber(numbers, true);

        LinearLayout controls = new LinearLayout(host);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tools = new LinearLayout.LayoutParams(-1, dp(48));
        tools.topMargin = dp(modal.compact ? 4 : 8);
        modal.body.addView(controls, tools);
        if (twelveHour) {
            morningLabel = periodChoice(controls, false);
            afternoonLabel = periodChoice(controls, true);
            refreshPeriod();
        } else {
            controls.addView(control("24 小时制", false), new LinearLayout.LayoutParams(dp(88), -1));
        }
        controls.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        TextView toggle = control(keyboard ? "切换表盘" : "键盘输入", true);
        toggle.setBackground(modal.press(Color.TRANSPARENT, 18));
        toggle.setOnClickListener(view -> changeInputMode());
        controls.addView(toggle, new LinearLayout.LayoutParams(dp(84), -1));

        if (keyboard) {
            hourInput = (EditText) hourLabel;
            minuteInput = (EditText) minuteLabel;
            hourInput.setOnEditorActionListener((field, action, event) -> {
                if (action != EditorInfo.IME_ACTION_NEXT) return false;
                minuteInput.requestFocus();
                return true;
            });
            minuteInput.setOnEditorActionListener((field, action, event) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                submit();
                return true;
            });
            modal.focus(wasMinuteMode ? minuteInput : hourInput);
        } else {
            dial = new Dial();
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = dp(8);
            modal.body.addView(dial, size);
            refreshNumbers();
        }
    }

    private TextView addNumber(LinearLayout row, boolean minutes) {
        TextView label;
        if (keyboard) {
            EditText field = new EditText(host);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_NUMBER);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
            field.setSelectAllOnFocus(true);
            field.setContentDescription(minutes ? "分钟" : "小时");
            field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI |
                    (minutes ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT));
            field.setText(minutes ? twoDigits(minute) : hourText());
            field.setTextColor(modal.ink);
            field.setPadding(0, 0, 0, 0);
            field.setBackground(modal.round(modal.tile, 18));
            field.setOnFocusChangeListener((view, focused) -> {
                GradientDrawable fill = modal.round(focused ? modal.tint : modal.tile, 18);
                if (focused) fill.setStroke(dp(1.5f), modal.accent);
                field.setBackground(fill);
                if (focused) minuteMode = minutes;
            });
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable value) { error.setVisibility(View.GONE); }
            });
            label = field;
        } else {
            label = modal.text("", 40, modal.ink, true);
            label.setOnClickListener(view -> selectSide(minutes));
        }
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, modal.compact ? 36 : 42);
        label.setTypeface(ReferenceAssets.numbers(host, 900));
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        row.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
        return label;
    }

    private TextView control(String text, boolean button) {
        TextView label = modal.text(text, 14, button ? modal.accent : modal.muted, button);
        label.setMaxLines(1);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(dp(17), label.getTextSize()));
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private TextView periodChoice(LinearLayout row, boolean afternoon) {
        TextView label = control(afternoon ? "下午" : "上午", true);
        label.setOnClickListener(view -> {
            hour = hourOfDay(hour, afternoon);
            refreshPeriod();
            if (!keyboard) refreshNumbers();
        });
        row.addView(label, new LinearLayout.LayoutParams(dp(58), dp(42)));
        return label;
    }

    private void refreshPeriod() {
        stylePeriod(morningLabel, hour < 12);
        stylePeriod(afternoonLabel, hour >= 12);
    }

    private void stylePeriod(TextView label, boolean active) {
        label.setSelected(active);
        label.setBackground(modal.press(active ? modal.tint : Color.TRANSPARENT, 22));
        label.setTextColor(active ? modal.accent : modal.muted);
    }

    private void changeInputMode() {
        if (keyboard) {
            readInput(false);
            InputMethodManager input = host.getSystemService(InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(modal.body.getWindowToken(), 0);
        }
        keyboard = !keyboard;
        render();
    }

    private void submit() {
        if (!modal.isShowing() || (keyboard && !readInput(true))) return;
        modal.dismiss();
        confirmed.accept(hour * 60 + minute);
    }

    private boolean readInput(boolean showError) {
        int selectedHour = readNumber(hourInput, twelveHour ? 1 : 0, twelveHour ? 12 : 23, showError);
        if (selectedHour < 0) return false;
        int selectedMinute = readNumber(minuteInput, 0, 59, showError);
        if (selectedMinute < 0) return false;
        hour = twelveHour ? hourOfDay(selectedHour, hour >= 12) : selectedHour;
        minute = selectedMinute;
        return true;
    }

    private int readNumber(EditText input, int min, int max, boolean showError) {
        String value = input.getText().toString();
        int number = -1;
        try {
            if (!value.isEmpty()) number = Integer.parseInt(value);
        } catch (NumberFormatException ignored) { }
        if (number >= min && number <= max) return number;
        if (showError) {
            error.setText(String.format(Locale.CHINA, "%s应在 %d 至 %d 之间", input.getContentDescription(), min, max));
            error.setVisibility(View.VISIBLE);
            input.requestFocus();
            input.selectAll();
            error.post(() -> error.requestRectangleOnScreen(new Rect(0, 0, error.getWidth(), error.getHeight())));
        }
        return -1;
    }

    private void selectSide(boolean selectMinute) {
        if (minuteMode == selectMinute) return;
        minuteMode = selectMinute;
        dial.updateTicks();
        refreshNumbers();
    }

    private void changeDial(int value, boolean complete) {
        if (twelveHour && !minuteMode) value = hourOfDay(value, hour >= 12);
        if (value != (minuteMode ? minute : hour)) {
            if (minuteMode) minute = value;
            else hour = value;
            dial.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            refreshNumbers();
        }
        if (complete && !minuteMode) selectSide(true);
    }

    private void refreshNumbers() {
        setNumber(hourLabel, hourText(), !minuteMode, "小时 " + (twelveHour ? clockHour(hour) : hour));
        setNumber(minuteLabel, twoDigits(minute), minuteMode, "分钟 " + minute);
        dial.refreshSelection();
    }

    private String hourText() {
        return twelveHour ? Integer.toString(clockHour(hour)) : twoDigits(hour);
    }

    private static int clockHour(int hour) {
        return (hour + 11) % 12 + 1;
    }

    private static int hourOfDay(int hour, boolean afternoon) {
        return hour % 12 + (afternoon ? 12 : 0);
    }

    private void setNumber(TextView label, String number, boolean active, String description) {
        label.setText(number);
        label.setContentDescription(description);
        if (label.getBackground() != null && label.isSelected() == active) return;
        label.setSelected(active);
        label.setBackground(modal.press(active ? modal.tint : modal.tile, 18));
        label.setTextColor(active ? modal.accent : modal.ink);
    }

    private int dp(float value) {
        return modal.dp(value);
    }

    private static String twoDigits(int value) {
        return String.format(Locale.ROOT, "%02d", value);
    }

    private final class Dial extends FrameLayout {
        private static final float OUTER = .80f, INNER = .49f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dial() {
            super(host);
            setWillNotDraw(false);
            setHapticFeedbackEnabled(ThemeColors.settings(host).getBoolean(ReplicaSettings.VIBRATION, true));
            updateTicks();
        }

        void updateTicks() {
            removeAllViews();
            int count = minuteMode || twelveHour ? 12 : 24;
            for (int index = 0; index < count; index++) {
                int value = minuteMode ? index * 5 : index;
                int label = twelveHour && !minuteMode ? clockHour(value) : value;
                TextView tick = modal.text(minuteMode || label == 0 ? twoDigits(label) : String.valueOf(label),
                        16, modal.ink, true);
                tick.setGravity(Gravity.CENTER);
                tick.setTypeface(ReferenceAssets.numbers(host, 800));
                tick.setTextSize(TypedValue.COMPLEX_UNIT_DIP, index >= 12 ? 14 : 16);
                tick.setContentDescription(label + (minuteMode ? "分" : "点"));
                tick.setOnClickListener(view -> changeDial(value, true));
                addView(tick, new FrameLayout.LayoutParams(dp(40), dp(40)));
            }
        }

        void refreshSelection() {
            int selectedValue = minuteMode ? minute : twelveHour ? hour % 12 : hour;
            for (int index = 0; index < getChildCount(); index++) {
                int value = minuteMode ? index * 5 : index;
                boolean active = value == selectedValue;
                TextView tick = (TextView) getChildAt(index);
                tick.setTextColor(active ? Color.WHITE : index >= 12 ? modal.muted : modal.ink);
                tick.setSelected(active);
            }
            invalidate();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int diameter = Math.min(MeasureSpec.getSize(widthSpec), dp(modal.compact ? 210 : 256));
            int exact = MeasureSpec.makeMeasureSpec(diameter, MeasureSpec.EXACTLY);
            super.onMeasure(exact, exact);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            float center = getWidth() / 2f;
            int half = dp(20);
            for (int index = 0; index < getChildCount(); index++) {
                double angle = FULL_CIRCLE * (index % 12) / 12;
                float radius = center * (index >= 12 ? INNER : OUTER);
                int x = Math.round(center + radius * (float) Math.sin(angle));
                int y = Math.round(center - radius * (float) Math.cos(angle));
                getChildAt(index).layout(x - half, y - half, x + half, y + half);
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float center = getWidth() / 2f;
            paint.setColor(modal.tile);
            canvas.drawCircle(center, center, center, paint);
            int value = minuteMode ? minute : hour;
            int steps = minuteMode ? 60 : 12;
            double angle = FULL_CIRCLE * (value % steps) / steps;
            boolean betweenTicks = minuteMode && minute % 5 != 0;
            boolean doubleRing = !twelveHour && !minuteMode;
            float radius = center * (betweenTicks ? .61f : doubleRing && hour >= 12 ? INNER : OUTER);
            float x = center + radius * (float) Math.sin(angle);
            float y = center - radius * (float) Math.cos(angle);
            paint.setStrokeWidth(dp(2));
            paint.setColor(modal.primary);
            // The hand for 00–11 stops short of the inner ring of hour labels.
            float hand = doubleRing && hour < 12 ? .43f : 1f;
            canvas.drawLine(center, center, center + hand * (x - center), center + hand * (y - center), paint);
            canvas.drawCircle(center, center, dp(4), paint);
            canvas.drawCircle(x, y, betweenTicks ? dp(5) : center * .146f, paint);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP) {
                return action == MotionEvent.ACTION_CANCEL;
            }
            float center = getWidth() / 2f;
            double dx = event.getX() - center;
            double dy = event.getY() - center;
            double radius = Math.hypot(dx, dy);
            int steps = minuteMode ? 60 : 12;
            double angle = Math.atan2(dx, -dy);
            int value = Math.floorMod((int) Math.round(angle * steps / FULL_CIRCLE), steps);
            if (!twelveHour && !minuteMode && radius < center * (INNER + OUTER) / 2) value += 12;
            if (radius > dp(4)) changeDial(value, action == MotionEvent.ACTION_UP);
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }
}
