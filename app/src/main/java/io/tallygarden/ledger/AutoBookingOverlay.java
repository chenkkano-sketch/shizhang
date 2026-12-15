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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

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
    private Future<?> merchantWork;
    private Ledger ledger;
    private List<Ledger.Entry> entries;
    private TransactionEditor editor;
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

    PaymentPage preparePage(PaymentPage page) {
        return page.withBill(prepareEditor(page.bill, page));
    }

    String paymentSummary() { return editor.paymentSummary(); }

    void confirmPage(PaymentPage page, boolean save) {
        if (closed || !service.pagesReady()) {
            close();
            return;
        }
        if (save) {
            try {
                editor.saveConfirmedPayment(page.bill);
                close();
                return;
            } catch (IllegalArgumentException | SQLiteException failed) {
                Toast.makeText(this, "账单未保存，请核对后重试", Toast.LENGTH_LONG).show();
            }
        }
        if (showDialog(page.source)) editor.showReview(dialog);
    }

    void showFloating(PaymentPage page) {
        showEditor(page.bill, page, false);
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
                AutoBillOcr.Reading reading = AutoBillOcr.recognize(getApplicationContext(), screenshot);
                String text = reading.text;
                result = AutoBillParser.parse(text);
                eligible = !reading.restoredDecimal && quickAtPrompt && MerchantCorrections.quickEnabled(this)
                        && QuickExpenseText.eligible(text, result);
                // Additional names are for review. They must never qualify an uncertain quick save.
                AutoBillParser.Result enriched = MerchantSuggestions.enrich(PaymentPage.normalize(text), result);
                eligible &= enriched.merchant.equals(result.merchant);
                result = enriched;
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

    private List<Ledger.Entry> entries() {
        if (entries == null) entries = ledger.entries();
        return entries;
    }

    void recentMerchants(String platform, boolean income, List<String> shown, Consumer<List<String>> ready) {
        if (closed) return;
        if (merchantWork != null) merchantWork.cancel(true);
        Context app = getApplicationContext();
        merchantWork = OCR.submit(() -> {
            List<String> names;
            try (Ledger book = new Ledger(app, false)) {
                names = MerchantSuggestions.recent(book.entries(), LedgerBackup.retainedTransactions(book.extras()),
                        platform, income, shown);
            } catch (SQLiteException | IllegalStateException unavailable) {
                names = Collections.emptyList();
            }
            List<String> recent = names;
            main.post(() -> {
                if (!closed && !DemoMode.enabled(this)) ready.accept(recent);
            });
        });
    }

    private AutoBillParser.Result prepareEditor(AutoBillParser.Result raw, PaymentPage page) {
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        ledger = new Ledger(this, false);
        AutoBillParser.Result draft = MerchantCorrections.enabled(this)
                ? MerchantNames.apply(ledger.getReadableDatabase(), raw) : raw;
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
        editor = TransactionEditor.recognized(this, accounts, this::entries, draft, raw, page, accountId,
                (entry, merchant, remark) -> {
                    checkOpen();
                    ledger.saveRecognizedTransaction(entry, merchant, remark, editor.merchantReading());
                    saved(entry.date, entry.nativeCents > 0 ? "收入" : "支出",
                            Math.abs(entry.nativeCents), entry.currency);
                }, transfer -> {
                    checkOpen();
                    ledger.saveTransfer(0, transfer.cents, transfer.sourceAccount, transfer.destinationAccount,
                            transfer.date, transfer.time, transfer.note);
                    saved(transfer.date, "转账", transfer.cents, ledger.account(transfer.sourceAccount).currency);
                }, id -> {
                    for (Ledger.Account account : accounts) {
                        if (account.id == id) return Ledger.accountBalance(account, entries(), LocalDate.now());
                    }
                    return 0;
                });
        return draft;
    }

    private void checkOpen() {
        if (closed || DemoMode.enabled(this)) throw new IllegalArgumentException("记账已取消");
    }

    private void showEditor(AutoBillParser.Result draft, PaymentPage page, boolean clearExpense) {
        if (closed || ledger != null) return;
        if (!(page == null ? service.ready() : service.floatingReady())) {
            close();
            return;
        }
        try {
            draft = prepareEditor(draft, page);
        } catch (SQLiteException error) {
            Toast.makeText(this, "暂时无法打开账本，请稍后重试", Toast.LENGTH_LONG).show();
            close();
            return;
        }
        if (quickAtPrompt && clearExpense && MerchantCorrections.quickEnabled(this)) {
            boolean committed = false;
            try {
                committed = editor.tryQuickSave(ledger, draft);
            } catch (IllegalArgumentException | SQLiteException error) {
                Toast.makeText(this, "一键记账失败，请核对后保存", Toast.LENGTH_SHORT).show();
            }
            if (committed) {
                saved(LocalDate.now(), "支出", draft.cents, "CNY");
                close();
                return;
            }
        }
        if (page != null && !showDialog(page.source)) return;
        editor.showReview(dialog);
        if (draft.cents == 0) {
            Toast.makeText(this, "未能确定金额，请手动填写并核对商家和备注", Toast.LENGTH_LONG).show();
        }
    }

    private void saved(LocalDate date, String kind, long cents, String currency) {
        entries = null;
        AutoBooking.recorded(this, date);
        service.showSavedNotice(date, kind, cents, currency);
        // The first successful save consumes this screenshot, even when “再记” keeps the form open.
        ScreenshotCleanup target = cleanup;
        cleanup = null;
        if (target != null) {
            Context app = getApplicationContext();
            OCR.execute(() -> ScreenshotFolder.deleteUnchanged(app, target));
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacks(waitTimeout);
        if (work != null) work.cancel(true);
        if (merchantWork != null) merchantWork.cancel(true);
        if (child != null) child.dismiss();
        dialog.setOnDismissListener(null);
        dialog.dismiss();
        if (ledger != null) ledger.close();
        onClosed.run();
    }
}
