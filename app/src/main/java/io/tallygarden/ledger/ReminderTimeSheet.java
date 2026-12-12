package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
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
    private final Dialog dialog;
    private final LinearLayout panel;
    private final IntConsumer confirmed;
    private final int paper, surface, selected, selectedInk, ink, muted, blue;
    private final int screenWidth, screenHeight;
    private final boolean dark, twelveHour;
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
        screenWidth = host.getResources().getConfiguration().screenWidthDp;
        screenHeight = host.getResources().getConfiguration().screenHeightDp;
        dark = ThemeColors.dark(host);
        paper = dark ? 0xff27272e : 0xffe8e7ef;
        surface = dark ? 0xff33333b : 0xffe2e2e9;
        selected = dark ? 0xff334777 : 0xffd9e2ff;
        selectedInk = dark ? 0xffd9e2ff : 0xff2f4277;
        ink = dark ? 0xffe8e7ef : 0xff1b1b1d;
        muted = dark ? 0xffbebdc6 : 0xff45454d;
        blue = dark ? 0xffa9c7ff : 0xff0a63e0;
        dialog = new Dialog(host);
        panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(24), dp(24), dp(24), dp(24));
        panel.setBackground(round(paper, 28));
    }

    private void open() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        render();
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(.32f);
        boolean lightStatusBar = !dark && !twelveHour;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = window.getInsetsController();
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            if (bars != null) bars.setSystemBarsAppearance(lightStatusBar ? light : 0, light);
        } else {
            window.getDecorView().setSystemUiVisibility(lightStatusBar ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0);
        }
        resize();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private void render() {
        panel.removeAllViews();
        panel.setFocusableInTouchMode(true);
        panel.requestFocus();
        TextView heading = text(twelveHour ? "几点" : "几点提醒", 14, ink);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, dp(20)));

        LinearLayout numbers = new LinearLayout(host);
        numbers.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams numbersSize = new LinearLayout.LayoutParams(-1, -2);
        numbersSize.topMargin = dp(keyboard || twelveHour ? 20 : 12);
        panel.addView(numbers, numbersSize);
        if (twelveHour) addPeriodChoices(numbers);
        View separator = new Separator();
        if (keyboard) {
            hourInput = addInput(numbers, hourText(), "小时", EditorInfo.IME_ACTION_NEXT);
            numbers.addView(separator, new LinearLayout.LayoutParams(dp(24), dp(72)));
            minuteInput = addInput(numbers, twoDigits(minute), "分钟", EditorInfo.IME_ACTION_DONE);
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
        } else {
            hourLabel = addNumber(numbers, false);
            numbers.addView(separator, new LinearLayout.LayoutParams(dp(24), dp(80)));
            minuteLabel = addNumber(numbers, true);
            int diameter = Math.max(112, Math.min(256, Math.min(width() - 56, screenHeight - 250)));
            dial = new Dial();
            LinearLayout.LayoutParams dialSize = new LinearLayout.LayoutParams(dp(diameter), dp(diameter));
            dialSize.topMargin = dp(screenHeight >= 520 ? 40 : 14);
            panel.addView(dial, dialSize);
            refreshNumbers();
        }

        LinearLayout actions = new LinearLayout(host);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionSize = new LinearLayout.LayoutParams(-1, dp(48));
        int actionGap = keyboard ? 30 : twelveHour ? 4 : 12;
        actionSize.topMargin = dp(actionGap);
        panel.addView(actions, actionSize);
        View inputMode = new ModeIcon();
        inputMode.setContentDescription(keyboard ? "时钟输入" : "键盘输入");
        if (keyboard) inputMode.setBackground(new RippleDrawable(ColorStateList.valueOf(0x180a63e0),
                new InsetDrawable(round(surface, 20), dp(4)), null));
        else inputMode.setBackground(new RippleDrawable(ColorStateList.valueOf(0x180a63e0), null, round(Color.WHITE, 24)));
        inputMode.setOnClickListener(view -> changeInputMode());
        actions.addView(inputMode, new LinearLayout.LayoutParams(dp(48), dp(48)));
        actions.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        addAction(actions, "取消", dialog::dismiss);
        addAction(actions, "确定", this::submit);
    }

    private TextView addNumber(LinearLayout numbers, boolean minuteSide) {
        TextView label = text("", 60, ink);
        label.setOnClickListener(view -> selectSide(minuteSide));
        numbers.addView(label, new LinearLayout.LayoutParams(0, dp(80), 1));
        return label;
    }

    private void addPeriodChoices(LinearLayout numbers) {
        LinearLayout group = new LinearLayout(host);
        group.setOrientation(LinearLayout.VERTICAL);
        int border = dark ? 0xff96959f : 0xff757780;
        GradientDrawable outline = round(paper, 8);
        outline.setStroke(dp(1), border);
        group.setBackground(outline);
        group.setPadding(dp(1), dp(1), dp(1), dp(1));
        group.setClipToOutline(true);
        morningLabel = text("上午", 16, muted);
        afternoonLabel = text("下午", 16, muted);
        morningLabel.setOnClickListener(view -> selectPeriod(false));
        afternoonLabel.setOnClickListener(view -> selectPeriod(true));
        group.addView(morningLabel, new LinearLayout.LayoutParams(-1, 0, 1));
        View separator = new View(host);
        separator.setBackgroundColor(border);
        group.addView(separator, new LinearLayout.LayoutParams(-1, dp(1)));
        group.addView(afternoonLabel, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(52), dp(keyboard ? 72 : 80));
        size.rightMargin = dp(12);
        numbers.addView(group, size);
        refreshPeriod();
    }

    private void selectPeriod(boolean afternoon) {
        hour = hourOfDay(hour, afternoon);
        refreshPeriod();
        if (!keyboard) refreshNumbers();
    }

    private void refreshPeriod() {
        boolean afternoon = hour >= 12;
        stylePeriod(morningLabel, !afternoon);
        stylePeriod(afternoonLabel, afternoon);
    }

    private void stylePeriod(TextView label, boolean active) {
        label.setSelected(active);
        if (active) {
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(dark ? 0xff593d5a : 0xfffdd7fa);
            float top = label == morningLabel ? dp(7) : 0;
            float bottom = label == afternoonLabel ? dp(7) : 0;
            fill.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            label.setBackground(fill);
        } else {
            label.setBackground(null);
        }
        label.setTextColor(active ? (dark ? 0xfffdd7fa : 0xff593d5a) : muted);
    }

    private EditText addInput(LinearLayout numbers, String value, String description, int imeAction) {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        numbers.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        EditText field = new EditText(host);
        field.setText(value);
        field.setTextColor(ink);
        field.setTextSize(48);
        field.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        field.setGravity(Gravity.CENTER);
        field.setPadding(0, 0, 0, dp(8));
        field.setIncludeFontPadding(false);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        field.setSelectAllOnFocus(true);
        field.setContentDescription(description);
        field.setImeOptions(imeAction);
        field.setBackground(inputBackground(false));
        field.setOnFocusChangeListener((view, focused) -> field.setBackground(inputBackground(focused)));
        column.addView(field, new LinearLayout.LayoutParams(-1, dp(72)));
        TextView label = text(description, 12, muted);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(0, dp(8), 0, 0);
        column.addView(label, new LinearLayout.LayoutParams(-1, dp(26)));
        return field;
    }

    private GradientDrawable inputBackground(boolean focused) {
        GradientDrawable background = round(surface, 8);
        if (focused) background.setStroke(dp(2), blue);
        return background;
    }

    private void addAction(LinearLayout actions, String caption, Runnable action) {
        TextView button = text(caption, 14, blue);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTranslationX(dp(4));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x180a63e0), null, round(Color.WHITE, 24)));
        button.setOnClickListener(view -> action.run());
        actions.addView(button, new LinearLayout.LayoutParams(dp(72), -1));
    }

    private void changeInputMode() {
        if (keyboard) {
            readInput(false);
            InputMethodManager input = host.getSystemService(InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(panel.getWindowToken(), 0);
        }
        keyboard = !keyboard;
        render();
        resize();
    }

    private void submit() {
        if (keyboard && !readInput(true)) return;
        dialog.dismiss();
        confirmed.accept(hour * 60 + minute);
    }

    private boolean readInput(boolean showError) {
        int selectedHour = readNumber(hourInput, twelveHour ? 1 : 0, twelveHour ? 12 : 23, showError);
        int selectedMinute = readNumber(minuteInput, 0, 59, showError);
        if (selectedHour < 0 || selectedMinute < 0) return false;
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
        if (showError) input.setError("请输入 " + min + "–" + max + " 的数字");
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
        label.setSelected(active);
        label.setBackground(round(active ? selected : surface, 8));
        label.setTextColor(active ? selectedInk : ink);
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(host);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        return label;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    private int width() {
        return Math.min(keyboard && !twelveHour ? 296 : 328, screenWidth - 32);
    }

    private void resize() {
        Window window = dialog.getWindow();
        if (window != null) window.setLayout(dp(width()), WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private static String twoDigits(int value) {
        return String.format(Locale.ROOT, "%02d", value);
    }

    private final class Separator extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Separator() {
            super(host);
            paint.setColor(ink);
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f;
            float center = getHeight() / 2f + dp(7);
            float half = dp(3);
            float gap = dp(12);
            canvas.drawRect(x - half, center - gap - half, x + half, center - gap + half, paint);
            canvas.drawRect(x - half, center + gap - half, x + half, center + gap + half, paint);
        }
    }

    private final class Dial extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dial() {
            super(host);
            setWillNotDraw(false);
            updateTicks();
        }

        void updateTicks() {
            removeAllViews();
            int count = minuteMode || twelveHour ? 12 : 24;
            for (int index = 0; index < count; index++) {
                int value = minuteMode ? index * 5 : index;
                int label = twelveHour && !minuteMode ? clockHour(value) : value;
                TextView tick = text(minuteMode || label == 0 ? twoDigits(label) : String.valueOf(label), 17, ink);
                tick.setContentDescription(label + (minuteMode ? "分" : "点"));
                tick.setOnClickListener(view -> changeDial(value, true));
                addView(tick, new FrameLayout.LayoutParams(dp(42), dp(42)));
            }
            refreshSelection();
        }

        void refreshSelection() {
            int selectedValue = minuteMode ? minute : twelveHour ? hour % 12 : hour;
            for (int index = 0; index < getChildCount(); index++) {
                int value = minuteMode ? index * 5 : index;
                boolean active = value == selectedValue;
                TextView tick = (TextView) getChildAt(index);
                tick.setTextColor(active ? Color.WHITE : ink);
                tick.setSelected(active);
            }
            invalidate();
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            float center = getWidth() / 2f;
            int half = Math.min(dp(42), getWidth() / 5) / 2;
            for (int index = 0; index < getChildCount(); index++) {
                double angle = FULL_CIRCLE * (index % 12) / 12;
                float radius = index >= 12 ? center * .5625f : center * .78125f;
                int x = Math.round(center + radius * (float) Math.sin(angle));
                int y = Math.round(center - radius * (float) Math.cos(angle));
                getChildAt(index).layout(x - half, y - half, x + half, y + half);
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float center = getWidth() / 2f;
            paint.setColor(surface);
            canvas.drawCircle(center, center, center, paint);
            int value = minuteMode ? minute : hour;
            int steps = minuteMode ? 60 : 12;
            double angle = FULL_CIRCLE * (value % steps) / steps;
            float radius = !twelveHour && !minuteMode && hour >= 12 ? center * .5625f : center * .78125f;
            float x = center + radius * (float) Math.sin(angle);
            float y = center - radius * (float) Math.cos(angle);
            paint.setStrokeWidth(dp(2));
            paint.setColor(blue);
            canvas.drawLine(center, center, x, y, paint);
            canvas.drawCircle(center, center, dp(4), paint);
            canvas.drawCircle(x, y, center * .1875f, paint);
            if (minuteMode && minute % 5 != 0) {
                paint.setColor(Color.WHITE);
                canvas.drawCircle(x, y, dp(2), paint);
            }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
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
            if (!twelveHour && !minuteMode && radius < center * .671875f) value += 12;
            if (radius > dp(4)) changeDial(value, action == MotionEvent.ACTION_UP);
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }

    private final class ModeIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ModeIcon() {
            super(host);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.translate((getWidth() - dp(22)) / 2f, (getHeight() - dp(22)) / 2f);
            canvas.scale(dp(22) / 24f, dp(22) / 24f);
            paint.setColor(ink);
            paint.setStrokeWidth(1.9f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            if (keyboard) {
                canvas.drawCircle(12, 12, 8.5f, paint);
                canvas.drawLine(12, 7, 12, 12, paint);
                canvas.drawLine(12, 12, 15, 14, paint);
            } else {
                canvas.drawRoundRect(2.5f, 5.5f, 21.5f, 18.5f, 1.6f, 1.6f, paint);
                for (int row = 8; row <= 12; row += 4) {
                    for (int x = 6; x <= 18; x += 4) canvas.drawPoint(x, row + 1, paint);
                }
                canvas.drawLine(8, 15.5f, 16, 15.5f, paint);
            }
            canvas.restore();
        }
    }
}
