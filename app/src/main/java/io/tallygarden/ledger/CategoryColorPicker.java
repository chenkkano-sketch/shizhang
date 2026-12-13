package io.tallygarden.ledger;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** A local draft shared by the preview, HSV controls, presets and RGB field. */
final class CategoryColorPicker {
    private final LedgerModal modal;
    private final float[] hsv = new float[3];
    private final View preview;
    private final GradientDrawable chip;
    private final Ramp plane, hue;
    private final EditText hex;
    private final View[] swatches = new View[CategoryPages.COLORS.length];
    private final TextView reset;
    private boolean original, updating;
    private int value;

    static void show(Activity host, String title, String icon, int background, Integer foreground,
                     boolean editingForeground, Consumer<Integer> onPick) {
        new CategoryColorPicker(host, title, icon, background, foreground, editingForeground, onPick).modal.show();
    }

    private CategoryColorPicker(Activity host, String title, String icon, int background, Integer foreground,
                                boolean editingForeground, Consumer<Integer> onPick) {
        modal = new LedgerModal(host, title);
        CategoryIcons.initialize(host);
        boolean photo = icon.startsWith(FrequentApps.IMAGE);
        int contrast = CategoryIcons.contrast(background);
        original = editingForeground && foreground == null;
        value = editingForeground ? (foreground == null ? contrast : foreground) : background;
        Color.colorToHSV(value, hsv);

        LinearLayout header = row(host);
        preview = new View(host) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                int bg = editingForeground ? background : value;
                Integer fg = editingForeground ? selection() : foreground;
                float side = getWidth(), radius = side * .25f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(bg);
                canvas.drawRoundRect(0, 0, side, side, radius, radius, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(modal.dp(1));
                paint.setColor(modal.dark ? 0x44ffffff : 0x22000000);
                canvas.drawRoundRect(0, 0, side, side, radius, radius, paint);
                float size = side * .69f;
                String key = fg == null || !photo ? icon : CategoryIcons.tinted(icon, fg);
                TransactionEditor.drawGlyph(canvas, key, paint, fg == null ? CategoryIcons.contrast(bg) : fg,
                        (side - size) / 2, (side - size) / 2, size);
            }
        };
        preview.setContentDescription("分类图标预览");
        int side = modal.dp(modal.compact ? 50 : 58);
        header.addView(preview, new LinearLayout.LayoutParams(side, side));
        LinearLayout field = row(host);
        field.setBackground(modal.round(modal.tile, 16));
        field.setPadding(modal.dp(12), 0, modal.dp(12), 0);
        field.addView(modal.text("色值", 14, modal.muted, false));
        hex = new EditText(host);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setSingleLine(true);
        hex.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        hex.setSelectAllOnFocus(true);
        hex.setContentDescription("十六进制色值");
        hex.setHintTextColor(modal.muted);
        hex.setBackground(null);
        hex.setTypeface(Typeface.MONOSPACE);
        hex.setTextSize(16);
        hex.setTextColor(modal.ink);
        hex.setGravity(Gravity.CENTER);
        field.addView(hex, new LinearLayout.LayoutParams(0, -1, 1));
        chip = modal.round(value, 11);
        chip.setStroke(modal.dp(1), 0x40919197);
        View dot = new View(host);
        dot.setBackground(chip);
        field.addView(dot, new LinearLayout.LayoutParams(modal.dp(22), modal.dp(22)));
        field.setOnClickListener(v -> modal.focus(hex));
        LinearLayout.LayoutParams fieldSize = new LinearLayout.LayoutParams(0, modal.dp(48), 1);
        fieldSize.leftMargin = modal.dp(12);
        header.addView(field, fieldSize);
        modal.body.addView(header);
        FieldError error = new FieldError(modal.body, hex);

        plane = new Ramp(host, false);
        hue = new Ramp(host, true);
        LinearLayout.LayoutParams area = new LinearLayout.LayoutParams(-1, modal.dp(modal.compact ? 112 : 148));
        area.topMargin = modal.dp(12);
        modal.body.addView(plane, area);
        modal.body.addView(hue, new LinearLayout.LayoutParams(-1, modal.dp(40)));
        LinearLayout options = row(host);
        options.addView(modal.text("常用颜色", 14, modal.muted, true), new LinearLayout.LayoutParams(0, -2, 1));
        reset = modal.text(editingForeground ? "恢复原色" : "恢复白底", 14, modal.accent, true);
        reset.setGravity(Gravity.CENTER);
        reset.setOnClickListener(v -> {
            if (!editingForeground) {
                select(Color.WHITE, true);
                return;
            }
            original = true;
            value = contrast;
            Color.colorToHSV(value, hsv);
            refresh(true);
        });
        if (!editingForeground || photo) options.addView(reset, new LinearLayout.LayoutParams(modal.dp(86), -1));
        modal.body.addView(options, new LinearLayout.LayoutParams(-1, modal.dp(38)));

        LinearLayout presets = null;
        for (int i = 0; i < swatches.length; i++) {
            if (i % 9 == 0) {
                presets = row(host);
                modal.body.addView(presets, new LinearLayout.LayoutParams(-1, modal.dp(modal.compact ? 32 : 38)));
            }
            int color = CategoryPages.COLORS[i];
            View swatch = new View(host) {
                final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas canvas) {
                    float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(color);
                    canvas.drawCircle(x, y, r * .68f, paint);
                    if (isSelected()) {
                        paint.setColor(modal.ink);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(modal.dp(1.5f));
                        canvas.drawCircle(x, y, r * .88f, paint);
                    }
                }
            };
            swatch.setContentDescription("常用颜色 " + CategoryIcons.hex(color));
            swatch.setOnClickListener(v -> select(color, true));
            swatches[i] = swatch;
            presets.addView(swatch, new LinearLayout.LayoutParams(0, -1, 1));
        }
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (updating) return;
                String digits = text.toString().trim();
                if (digits.startsWith("#")) digits = digits.substring(1);
                if (digits.matches("[0-9a-fA-F]{6}")) select(0xff000000 | Integer.parseInt(digits, 16), false);
            }
        });
        modal.actions("取消", "确定", false, () -> {
            String input = hex.getText().toString().trim();
            if (!(original && input.isEmpty()) && !input.matches("#?[0-9a-fA-F]{6}")) {
                error.show("请输入六位色值，例如 #16A34A");
                return;
            }
            modal.dismiss();
            onPick.accept(selection());
        });
        refresh(true);
    }

    private static LinearLayout row(Activity host) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        return row;
    }

    private Integer selection() {
        return original ? null : value;
    }

    private void select(int color, boolean syncHex) {
        original = false;
        value = color;
        Color.colorToHSV(color, hsv);
        refresh(syncHex);
    }

    private void refresh(boolean syncHex) {
        if (reset.getBackground() == null || reset.isSelected() != original) {
            reset.setSelected(original);
            reset.setBackground(modal.press(original ? modal.tint : Color.TRANSPARENT, 16));
            hex.setHint(original ? "原色" : "#RRGGBB");
        }
        if (syncHex) {
            updating = true;
            hex.setText(original ? "" : CategoryIcons.hex(value));
            updating = false;
        }
        chip.setColor(value);
        for (int i = 0; i < swatches.length; i++) swatches[i].setSelected(!original && CategoryPages.COLORS[i] == value);
        preview.invalidate();
        plane.invalidate();
        hue.invalidate();
    }

    private final class Ramp extends View {
        private final boolean spectrum;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float edge = modal.dp(9);
        private Shader colors, shade;
        private float previousHue = -1;

        Ramp(Activity host, boolean spectrum) {
            super(host);
            this.spectrum = spectrum;
            setContentDescription(spectrum ? "色相" : "饱和度和明度");
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (spectrum) {
                colors = new LinearGradient(edge, 0, w - edge, 0, new int[]{Color.RED, Color.YELLOW,
                        Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED}, null, Shader.TileMode.CLAMP);
            } else {
                shade = new LinearGradient(0, edge, 0, h - edge, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP);
                previousHue = -1;
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float y = spectrum ? h / 2 - modal.dp(7) : 0;
            float radius = spectrum ? modal.dp(7) : modal.dp(14);
            if (!spectrum && previousHue != hsv[0]) {
                previousHue = hsv[0];
                int pure = Color.HSVToColor(new float[]{hsv[0], 1, 1});
                colors = new LinearGradient(edge, 0, w - edge, 0, Color.WHITE, pure, Shader.TileMode.CLAMP);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(colors);
            // Extend each end color to the rim so the selection ring stays on the surface.
            canvas.drawRoundRect(0, y, w, h - y, radius, radius, paint);
            if (!spectrum) {
                paint.setShader(shade);
                canvas.drawRoundRect(0, y, w, h - y, radius, radius, paint);
            }
            paint.setShader(null);
            float cx = edge + (w - 2 * edge) * (spectrum ? hsv[0] / 360 : hsv[1]);
            float cy = spectrum ? h / 2 : edge + (h - 2 * edge) * (1 - hsv[2]);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0x66000000);
            paint.setStrokeWidth(modal.dp(4));
            canvas.drawCircle(cx, cy, modal.dp(7), paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(modal.dp(2));
            canvas.drawCircle(cx, cy, modal.dp(7), paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                getParent().requestDisallowInterceptTouchEvent(false);
                if (action == MotionEvent.ACTION_CANCEL) return true;
            }
            float x = fraction(event.getX(), getWidth());
            if (spectrum) {
                hsv[0] = x * 359.99f;
                if (original) { hsv[1] = .8f; hsv[2] = .9f; }
            } else {
                hsv[1] = x;
                hsv[2] = 1 - fraction(event.getY(), getHeight());
            }
            original = false;
            value = Color.HSVToColor(hsv);
            refresh(true);
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        private float fraction(float coordinate, int extent) {
            return Math.min(1, Math.max(0, (coordinate - edge) / (extent - 2 * edge)));
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }
    }
}
