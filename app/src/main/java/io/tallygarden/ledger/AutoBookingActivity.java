package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Private, translucent task. Dismissing the editor returns to the app that was on screen. */
public final class AutoBookingActivity extends Activity {
    private static final ExecutorService OCR = Executors.newSingleThreadExecutor();
    // MainActivity may have been paused with an older snapshot of the current book.
    static int revision;
    private Future<?> work;
    private Dialog editor;
    private Ledger ledger;
    private List<Ledger.Entry> entries;

    @Override public SharedPreferences getPreferences(int mode) {
        // Use the same category and account preferences as the regular editor.
        return ThemeColors.settings(getApplicationContext());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri screenshot = getIntent().getData();
        if (screenshot == null || !AutoBooking.enabled(this) || !AutoBooking.hasImages(this)) {
            finish();
            return;
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        View progress = progressView();
        setContentView(progress);
        work = OCR.submit(() -> {
            AutoBillParser.Result result;
            try {
                result = AutoBillParser.parse(AutoBillOcr.recognize(getApplicationContext(), screenshot));
            } catch (IOException | IllegalArgumentException unavailable) {
                result = new AutoBillParser.Result(0, "", false);
            }
            AutoBillParser.Result draft = result;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!AutoBooking.enabled(this) || !AutoBooking.hasImages(this)) {
                    finish();
                    return;
                }
                progress.setVisibility(View.GONE);
                showEditor(draft);
            });
        });
    }

    private View progressView() {
        FrameLayout shade = new FrameLayout(this);
        shade.setBackgroundColor(0x33000000);
        shade.setOnClickListener(view -> finish());
        LinearLayout message = new LinearLayout(this);
        message.setGravity(Gravity.CENTER);
        int unit = Math.round(8 * getResources().getDisplayMetrics().density);
        message.setPadding(2 * unit, 2 * unit, 2 * unit, 2 * unit);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(3 * unit);
        background.setColor(ThemeColors.surface(this, Color.WHITE));
        message.setBackground(background);
        message.addView(new ProgressBar(this), new LinearLayout.LayoutParams(3 * unit, 3 * unit));
        TextView label = new TextView(this);
        label.setText("正在本机识别截屏…");
        label.setTextColor(ThemeColors.text(this, 0xff1b1b1d));
        label.setPadding(unit, 0, 0, 0);
        message.addView(label);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        position.bottomMargin = 8 * unit;
        shade.addView(message, position);
        return shade;
    }

    private void showEditor(AutoBillParser.Result draft) {
        ledger = new Ledger(this);
        entries = ledger.entries();
        List<Ledger.Account> accounts = ledger.accounts();
        long remembered = getPreferences(MODE_PRIVATE).getLong("editor-account", 0);
        long accountId = Ledger.UNASSIGNED_ACCOUNT;
        for (Ledger.Account account : accounts) {
            if (!"CNY".equals(account.currency)) continue;
            if (accountId == Ledger.UNASSIGNED_ACCOUNT) accountId = account.id;
            if (account.id == remembered) {
                accountId = account.id;
                break;
            }
        }
        editor = TransactionEditor.showRecognized(this, accounts, () -> entries, draft, accountId,
                (entry, merchant, remark) -> {
                    ledger.saveTransaction(entry, merchant, remark);
                    saved();
                }, transfer -> {
                    ledger.saveTransfer(0, transfer.cents, transfer.sourceAccount, transfer.destinationAccount,
                            transfer.date, transfer.time, transfer.note);
                    saved();
                }, id -> {
                    for (Ledger.Account account : accounts) {
                        if (account.id == id) return Ledger.accountBalance(account, entries, LocalDate.now());
                    }
                    return 0;
                });
        editor.setOnDismissListener(dialog -> finish());
        if (draft.cents == 0) {
            Toast.makeText(this, "未能确定金额，请手动填写并核对备注", Toast.LENGTH_LONG).show();
        }
    }

    private void saved() {
        revision++;
        entries = ledger.entries();
    }

    @Override protected void onDestroy() {
        if (work != null) work.cancel(true);
        if (editor != null) {
            editor.setOnDismissListener(null);
            editor.dismiss();
        }
        if (ledger != null) ledger.close();
        super.onDestroy();
    }
}
