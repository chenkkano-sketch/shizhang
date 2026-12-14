package io.tallygarden.ledger;

import android.app.Dialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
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

/** One accepted draft. Keep progress, review and pickers on the service's window token. */
final class AutoBookingOverlay extends ContextThemeWrapper {
    private static final ExecutorService OCR = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AutoBookingService service;
    private final boolean quickAtPrompt;
    private final Runnable onClosed;
    private final ScreenshotReviewDialog dialog;
    private ScreenshotCleanup cleanup;
    private final Runnable waitTimeout = this::stopWaiting;
    private TextView progressLabel;
    private TextView manual;
    private Dialog child;
    private Future<?> work;
    private Ledger ledger;
    private List<Ledger.Entry> entries;
    private boolean closed;

    AutoBookingOverlay(AutoBookingService service, Runnable onClosed) {
        this(service, MerchantCorrections.quickEnabled(service), onClosed);
    }

    AutoBookingOverlay(AutoBookingService service, boolean quickAtPrompt, Runnable onClosed) {
        super(service, R.style.AppTheme);
        this.service = service;
        this.quickAtPrompt = quickAtPrompt;
        this.onClosed = onClosed;
        dialog = new ScreenshotReviewDialog(this);
        dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
        dialog.setOnDismissListener(ignored -> close());
    }

    void showPage(PaymentPage page) {
        showEditor(page.bill, page, QuickExpenseText.certainMerchant(page.bill.merchant));
    }

    void show(Uri screenshot) {
        Window window = dialog.getWindow();
        if (screenshot == null) {
            // Keep the system preview interactive while HyperOS finishes saving.
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
            window.setLayout(-2, -2);
        }
        dialog.setContentView(progressView(screenshot == null));
        if (!showDialog("截屏记账")) return;
        if (screenshot == null) {
            progressLabel.setText("正在等待系统保存截屏…");
            main.postDelayed(waitTimeout, 12_000);
        } else {
            recognize(screenshot);
        }
    }

    private boolean showDialog(String source) {
        dialog.setTitle(getString(R.string.app_name) + " · " + source);
        try {
            dialog.show();
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException denied) {
            Toast.makeText(this, "无法显示记账窗口，请重新开启「" + getString(R.string.auto_booking_service) + "」", Toast.LENGTH_LONG).show();
            close();
            return false;
        }
    }

    // Only the screenshot path creates a progress view and can accept a late image.
    private boolean awaitingScreenshot() {
        return !closed && progressLabel != null && work == null && ledger == null && dialog.isShowing();
    }

    void stopWaiting() {
        if (!awaitingScreenshot()) return;
        main.removeCallbacks(waitTimeout);
        showEditor(new AutoBillParser.Result(0, "", false), null, false);
    }

    void recognize(Uri screenshot) {
        if (!awaitingScreenshot()) return;
        main.removeCallbacks(waitTimeout);
        if (manual != null) manual.setVisibility(View.GONE);
        progressLabel.setText("正在本机识别截屏…");
        work = OCR.submit(() -> {
            ScreenshotCleanup source = ScreenshotFolder.identify(getApplicationContext(), screenshot);
            AutoBillParser.Result result;
            boolean eligible = false;
            try {
                String text = AutoBillOcr.recognize(getApplicationContext(), screenshot);
                result = AutoBillParser.parse(text);
                eligible = quickAtPrompt && MerchantCorrections.quickEnabled(this) && QuickExpenseText.eligible(text, result);
            } catch (IOException | RuntimeException | LinkageError unavailable) {
                // A missing device-specific ML Kit native library must still allow manual entry.
                result = new AutoBillParser.Result(0, "", false);
            }
            AutoBillParser.Result draft = result;
            boolean clearExpense = eligible;
            main.post(() -> {
                // Cancellation and a completed recognition can already be queued together.
                if (closed || !dialog.isShowing()) return;
                if (draft.cents > 0) cleanup = source;
                showEditor(draft, null, clearExpense);
            });
        });
    }

    void showChild(Dialog modal, Runnable show) {
        if (closed || !dialog.isShowing()) return;
        modal.getWindow().setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
        try {
            show.run();
            child = modal;
            modal.setOnDismissListener(ignored -> {
                if (child == modal) child = null;
            });
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException denied) {
            Toast.makeText(this, "无法显示弹窗，请重新开启「" + getString(R.string.auto_booking_service) + "」", Toast.LENGTH_LONG).show();
        }
    }

    private View progressView(boolean waiting) {
        FrameLayout shade = new FrameLayout(this);
        if (!waiting) {
            shade.setBackgroundColor(0x33000000);
            shade.setOnClickListener(view -> close());
        }
        LinearLayout message = new LinearLayout(this);
        message.setGravity(Gravity.CENTER);
        int unit = Math.round(8 * getResources().getDisplayMetrics().density);
        message.setPadding(2 * unit, 2 * unit, 2 * unit, 2 * unit);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(3 * unit);
        background.setColor(ThemeColors.surface(this, Color.WHITE));
        message.setBackground(background);
        message.addView(new ProgressBar(this), new LinearLayout.LayoutParams(3 * unit, 3 * unit));
        progressLabel = new TextView(this);
        progressLabel.setTextColor(ThemeColors.text(this, 0xff1b1b1d));
        progressLabel.setPadding(unit, 0, 0, 0);
        message.addView(progressLabel);
        if (waiting) {
            manual = new TextView(this);
            manual.setText("手动填写");
            manual.setTextColor(ThemeColors.text(this, 0xff0966e9));
            manual.setPadding(2 * unit, 0, 0, 0);
            manual.setGravity(Gravity.CENTER);
            manual.setMinHeight(6 * unit);
            manual.setOnClickListener(view -> stopWaiting());
            message.setPadding(2 * unit, unit, 2 * unit, unit);
            message.addView(manual);
        }
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        position.bottomMargin = 8 * unit;
        shade.addView(message, position);
        return shade;
    }

    private void showEditor(AutoBillParser.Result draft, PaymentPage page, boolean clearExpense) {
        if (closed || ledger != null) return;
        boolean ready = page == null ? service.ready() : service.pagesReady();
        if (!ready) {
            close();
            return;
        }
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        ledger = new Ledger(this);
        entries = ledger.entries();
        List<Ledger.Account> accounts = ledger.accounts();
        long remembered = ThemeColors.settings(this).getLong("editor-account", 0);
        long accountId = Ledger.UNASSIGNED_ACCOUNT;
        for (Ledger.Account account : accounts) {
            if (!"CNY".equals(account.currency)) continue;
            if (accountId == Ledger.UNASSIGNED_ACCOUNT) accountId = account.id;
            if (account.id == remembered) {
                accountId = account.id;
                break;
            }
        }
        TransactionEditor editor = TransactionEditor.recognized(this, accounts, () -> entries, draft, page, accountId,
                (entry, merchant, remark) -> {
                    if (closed || DemoMode.enabled(this)) return;
                    ledger.saveRecognizedTransaction(entry, merchant, remark);
                    saved(true);
                }, transfer -> {
                    if (closed || DemoMode.enabled(this)) return;
                    ledger.saveTransfer(0, transfer.cents, transfer.sourceAccount, transfer.destinationAccount,
                            transfer.date, transfer.time, transfer.note);
                    saved(true);
                }, id -> {
                    for (Ledger.Account account : accounts) {
                        if (account.id == id) return Ledger.accountBalance(account, entries, LocalDate.now());
                    }
                    return 0;
                });
        if (quickAtPrompt && clearExpense && MerchantCorrections.quickEnabled(this)) {
            boolean committed = false;
            try {
                committed = editor.tryQuickSave(ledger, draft);
            } catch (IllegalArgumentException | SQLiteException error) {
                Toast.makeText(this, "一键记账失败，请核对后保存", Toast.LENGTH_SHORT).show();
            }
            if (committed) {
                saved(false);
                close();
                service.showExpenseNotice(draft.cents);
                return;
            }
        }
        if (page != null && !showDialog(page.source)) return;
        editor.showReview(dialog, draft);
        if (draft.cents == 0) {
            Toast.makeText(this, "未能确定金额，请手动填写并核对商家和备注", Toast.LENGTH_LONG).show();
        }
    }

    private void saved(boolean refreshEditor) {
        // The first successful save consumes this screenshot, even when “再记” keeps the form open.
        ScreenshotCleanup target = cleanup;
        cleanup = null;
        if (target != null) {
            Context app = getApplicationContext();
            OCR.execute(() -> ScreenshotFolder.deleteUnchanged(app, target));
        }
        AutoBooking.revision++;
        if (refreshEditor) entries = ledger.entries();
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacks(waitTimeout);
        if (work != null) work.cancel(true);
        if (child != null) child.dismiss();
        dialog.setOnDismissListener(null);
        dialog.dismiss();
        if (ledger != null) ledger.close();
        onClosed.run();
    }
}
