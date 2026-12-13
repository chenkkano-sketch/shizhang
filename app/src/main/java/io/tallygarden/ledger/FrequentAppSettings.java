package io.tallygarden.ledger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import io.tallygarden.ledger.FrequentApps.Item;

/** Edits the shared platform shortcuts without changing any saved transactions. */
final class FrequentAppSettings {
    private static final int PICK_ICON = 5173;
    private static final WeakHashMap<Activity, WeakReference<Editor>> PICKERS = new WeakHashMap<>();

    private final Activity host;
    private final FrequentApps store;
    private final LedgerModal modal;
    private final LinearLayout rows;
    private final TextView hint;
    private List<Item> apps;

    FrequentAppSettings(Activity host) {
        this.host = host;
        store = new FrequentApps(host);
        apps = store.items();
        modal = new LedgerModal(host, "管理常用平台");
        hint = modal.text("", 13, modal.muted, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 0, 0, modal.dp(12));
        modal.body.addView(hint);
        rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        modal.body.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        modal.actions("完成", "新增平台", false, () -> new Editor(null).show());
    }

    void show(Runnable refresh) {
        render();
        modal.setOnDismissListener(ignored -> {
            if (!host.isFinishing() && !host.isDestroyed()) refresh.run();
        });
        modal.show();
    }

    private void render() {
        rows.removeAllViews();
        hint.setText(apps.isEmpty() ? "添加常用平台，记账时可直接选用平台图标"
                : apps.size() == 1 ? "点按修改平台名称和图标" : "点按修改名称和图标，拖动右侧排序");
        for (Item app : apps) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(modal.dp(12), 0, 0, 0);
            row.setBackground(modal.press(modal.tile, 16));
            row.setOnClickListener(v -> new Editor(app).show());
            FrequentAppIcon badge = badge(48);
            badge.bind(app);
            row.addView(badge);
            TextView label = modal.text(app.name, 16, modal.ink, true);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(modal.dp(11), 0, modal.dp(8), 0);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, modal.dp(62));
            size.bottomMargin = modal.dp(6);
            rows.addView(row, size);
            if (apps.size() > 1) {
                WalletReorder.attachHandle(host, modal, rows, row, app.name, apps, this::saveOrder);
            }
        }
    }

    private void saveOrder() {
        try {
            store.save(apps);
        } catch (IllegalArgumentException error) {
            apps = store.items();
            render();
            toast(error.getMessage());
        }
    }

    private void replace(Item original, Item next) {
        List<Item> updated = new ArrayList<>(apps);
        if (next == null) updated.remove(original);
        else if (original == null) updated.add(next);
        else updated.set(updated.indexOf(original), next);
        store.save(updated);
        apps = updated;
        render();
        if (original == null) {
            View added = rows.getChildAt(rows.getChildCount() - 1);
            added.post(() -> added.requestRectangleOnScreen(new android.graphics.Rect(0, 0,
                    added.getWidth(), added.getHeight())));
        }
    }

    static boolean onActivityResult(Activity host, int request, int result, Intent data) {
        if (request != PICK_ICON) return false;
        WeakReference<Editor> pending = PICKERS.remove(host);
        Editor editor = pending == null ? null : pending.get();
        if (editor != null && editor.dialog.isShowing() && result == Activity.RESULT_OK && data != null) {
            editor.importImage(data.getData());
        }
        return true;
    }

    private final class Editor {
        private final Item original;
        private final LedgerModal dialog;
        private final FrequentAppIcon preview = badge(80);
        private final EditText name = new EditText(host);
        private final FieldError error;
        private final TextView library, photo, save;
        private String icon = "", suggestedName = "";

        Editor(Item app) {
            original = app;
            dialog = new LedgerModal(host, app == null ? "新增常用平台" : "编辑常用平台");
            LinearLayout header = new LinearLayout(host);
            header.setGravity(Gravity.CENTER_VERTICAL);
            preview.setOnClickListener(v -> chooseIcon());
            preview.setContentDescription("选择平台图标");
            header.addView(preview);
            LinearLayout options = new LinearLayout(host);
            options.setOrientation(LinearLayout.VERTICAL);
            options.setPadding(dialog.dp(16), 0, 0, 0);
            library = button("选择内置图标", dialog.accent, dialog.tint, this::chooseIcon);
            photo = button("从相册导入", dialog.ink, dialog.tile, this::pickImage);
            options.addView(library, spaced(0));
            options.addView(photo, spaced(6));
            header.addView(options, new LinearLayout.LayoutParams(0, -2, 1));
            dialog.body.addView(header);

            dialog.styleInput(name);
            name.setHint("平台名称");
            name.setContentDescription("平台名称");
            name.setSingleLine();
            name.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            dialog.body.addView(name, spaced(14));
            error = new FieldError(dialog.body, name);

            if (app == null) {
                preview.setBackground(dialog.round(dialog.tile, 18));
                preview.setImageResource(android.R.drawable.ic_menu_gallery);
                preview.setColorFilter(dialog.muted);
                preview.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            } else {
                name.setText(app.name);
                name.setSelection(name.length());
                setIcon(app);
                dialog.body.addView(button("删除常用平台", dialog.danger, Color.TRANSPARENT,
                        this::confirmDelete), spaced(8));
            }
            save = dialog.actions("取消", "保存", false, this::submit);
        }

        void show() {
            dialog.show();
        }

        private void submit() {
            if (icon.isEmpty()) {
                toast("请选择内置图标或从相册导入");
                return;
            }
            try {
                replace(original, new Item(name.getText().toString(), icon));
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                error.show(invalid.getMessage());
            }
        }

        private void confirmDelete() {
            LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除「" + original.name + "」？",
                    "从常用平台中移除，已保存的流水会保留。", "取消", "删除", () -> {
                        replace(original, null);
                        dialog.dismiss();
                    });
        }

        private void setIcon(Item app) {
            icon = app.icon;
            preview.setBackground(null);
            preview.setImageDrawable(null);
            preview.bind(app);
            error.clear();
        }

        private void chooseIcon() {
            AppIconPicker.forSettings(host, icon, app -> {
                setIcon(app);
                // Keep a name the user typed when they try a different icon.
                if (original == null) {
                    String value = name.getText().toString().trim();
                    if (value.isEmpty() || value.equals(suggestedName)) {
                        suggestedName = app.name;
                        name.setText(app.name);
                        name.setSelection(name.length());
                    }
                }
            });
        }

        private void pickImage() {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                PICKERS.put(host, new WeakReference<>(this));
                host.startActivityForResult(intent, PICK_ICON);
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                PICKERS.remove(host);
                toast("当前设备无法打开图片选择器");
            }
        }

        private void importImage(Uri uri) {
            importing(true);
            new Thread(() -> {
                try {
                    String image = FrequentApps.importIcon(host.getApplicationContext(), uri);
                    host.runOnUiThread(() -> {
                        if (!dialog.isShowing() || host.isDestroyed()) return;
                        importing(false);
                        setIcon(new Item("", image));
                    });
                } catch (RuntimeException invalid) {
                    // A document provider can disappear while the selected image is being decoded.
                    String message = invalid instanceof IllegalArgumentException
                            ? invalid.getMessage() : "无法读取图片，请换一张试试";
                    host.runOnUiThread(() -> {
                        if (!dialog.isShowing() || host.isDestroyed()) return;
                        importing(false);
                        toast(message);
                    });
                }
            }, "frequent-app-icon").start();
        }

        private void importing(boolean busy) {
            photo.setText(busy ? "正在导入…" : "从相册导入");
            for (View view : new View[]{photo, preview, library, save}) {
                view.setEnabled(!busy);
                view.setAlpha(busy ? .55f : 1f);
            }
        }
    }

    private FrequentAppIcon badge(int dp) {
        FrequentAppIcon image = new FrequentAppIcon(host);
        image.setLayoutParams(new LinearLayout.LayoutParams(modal.dp(dp), modal.dp(dp)));
        return image;
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = modal.dp(top);
        return params;
    }

    private TextView button(String text, int color, int fill, Runnable action) {
        TextView button = modal.text(text, 15, color, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(modal.dp(48));
        button.setBackground(modal.press(fill, 15));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void toast(String message) {
        Toast.makeText(host, message, Toast.LENGTH_SHORT).show();
    }
}
