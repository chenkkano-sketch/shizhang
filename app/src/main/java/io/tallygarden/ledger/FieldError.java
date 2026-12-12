package io.tallygarden.ledger;

import android.graphics.Rect;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Inline validation, including inside a scrolling editor with the keyboard open. */
final class FieldError {
    private final EditText field;
    private final TextView label;

    FieldError(LinearLayout parent, EditText field) {
        this.field = field;
        label = new TextView(field.getContext());
        label.setTypeface(ReferenceAssets.text(field.getContext(), 500));
        label.setTextSize(13);
        label.setTextColor(ThemeColors.dark(field.getContext()) ? 0xffff827a : 0xffc3312b);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        int gap = Math.round(6 * field.getResources().getDisplayMetrics().density);
        label.setPadding(gap, gap, gap, 0);
        clear();
        parent.addView(label, new LinearLayout.LayoutParams(-1, -2));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { clear(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    void clear() {
        label.setVisibility(View.GONE);
    }

    void show(String message) {
        field.requestFocus();
        label.setVisibility(View.VISIBLE);
        label.setText(message);
        label.post(() -> label.requestRectangleOnScreen(new Rect(0, 0, label.getWidth(), label.getHeight())));
    }
}
