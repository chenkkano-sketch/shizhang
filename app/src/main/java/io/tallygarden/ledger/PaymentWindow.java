package io.tallygarden.ledger;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;
import java.util.function.BooleanSupplier;

/** A window identity is safe to compare without walking the page or retaining its nodes. */
final class PaymentWindow {
    final String pkg;
    final int id;

    private PaymentWindow(String pkg, int id) {
        this.pkg = pkg;
        this.id = id;
    }

    static PaymentWindow active(AccessibilityService service) {
        try {
            // Avoid prefetching descendants just to decide whether to display the control.
            AccessibilityNodeInfo root = Build.VERSION.SDK_INT >= 33
                    ? service.getRootInActiveWindow(0) : service.getRootInActiveWindow();
            if (root == null) return null;
            try {
                CharSequence pkg = root.getPackageName();
                if (pkg == null || root.isPassword()) return null;
                return new PaymentWindow(pkg.toString(), root.getWindowId());
            } finally {
                root.recycle();
            }
        } catch (IllegalStateException | SecurityException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    boolean matches(PaymentWindow other) {
        return other != null && id == other.id && pkg.equals(other.pkg);
    }

    static Snapshot read(AccessibilityService service, String pkg, int window, BooleanSupplier current) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return null;
        try {
            int id = root.getWindowId();
            if (!TextUtils.equals(pkg, root.getPackageName()) || (window >= 0 && window != id)) return null;
            Snapshot snapshot = new Snapshot(new PaymentWindow(pkg, id));
            return snapshot.collect(root, 0, current) ? snapshot : null;
        } finally {
            root.recycle();
        }
    }

    /** Worker-local. Never use a truncated tree as evidence of a single payment. */
    static final class Snapshot {
        final PaymentWindow window;
        boolean sensitive;
        private final StringBuilder text = new StringBuilder();
        private final StringBuilder descriptions = new StringBuilder();
        private final StringBuilder spoken;
        private int remaining;
        private String last = "", lastSpoken = "";
        private boolean alternate;
        boolean missingChild;

        private Snapshot(PaymentWindow window) {
            this.window = window;
            // JD detail cards contain many decorative descendants. Only the tapped
            // JD window gets a larger budget, still bounded by the caller's deadline.
            spoken = FloatingBill.JD.equals(window.pkg) ? new StringBuilder() : null;
            remaining = spoken == null ? 320 : 1200;
        }

        String visible() { return text.toString(); }

        String jdSpoken() { return alternate ? spoken.toString() : ""; }

        List<String> additionalNames() { return MerchantSuggestions.names(descriptions.toString()); }

        private boolean collect(AccessibilityNodeInfo node, int depth, BooleanSupplier current) {
            if (!current.getAsBoolean() || depth > (spoken == null ? 40 : 64) || --remaining < 0 || node.isPassword()) return false;
            if (node.isEditable() || (node.getPackageName() != null && !TextUtils.equals(window.pkg, node.getPackageName()))) {
                if (node.isVisibleToUser() && (node.isFocused() || !node.isEditable())) sensitive = true;
                return true;
            }
            if (node.isVisibleToUser()) {
                CharSequence value = node.getText();
                CharSequence description = node.getContentDescription();
                if (TextUtils.isEmpty(value)) value = description;
                else if (!TextUtils.isEmpty(description) && !TextUtils.equals(value, description)
                        && description.length() <= 256 && descriptions.length() < 2048) {
                    // Shop hints never enter the primary price reading.
                    descriptions.append(description).append('\n');
                }
                if (spoken != null && value != null) {
                    if (value.length() > 12_000 || description != null && description.length() > 12_000) return false;
                    String label = value.toString().trim();
                    if (!TextUtils.isEmpty(description) && !TextUtils.equals(value, description)) {
                        label = FloatingBill.jdSpokenNode(label, description.toString().trim());
                        alternate = true;
                    }
                    if (!label.isEmpty() && !label.equals(lastSpoken)) {
                        spoken.append(label).append('\n');
                        lastSpoken = label;
                        if (spoken.length() > 12_000) return false;
                    }
                }
                if (value != null && (spoken != null || value.length() <= 1024)) {
                    String line = value.toString().trim();
                    if (!line.isEmpty() && !line.equals(last)) {
                        text.append(line).append('\n');
                        last = line;
                        if (text.length() > 12_000) return false;
                    }
                }
            }
            int count = node.getChildCount();
            if (count > remaining) return false;
            for (int index = 0; index < count; index++) {
                if (!current.getAsBoolean()) return false;
                AccessibilityNodeInfo child = node.getChild(index);
                if (child == null) {
                    missingChild = true;
                    continue;
                }
                try {
                    if (!collect(child, depth + 1, current)) return false;
                } finally {
                    child.recycle();
                }
            }
            return true;
        }
    }
}
