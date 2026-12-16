package io.tallygarden.ledger;

import android.app.Dialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.WindowManager;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** One accepted draft. Keep review and pickers on the service's window token. */
final class AutoBookingOverlay extends ContextThemeWrapper {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AutoBookingService service;
    private final Runnable onClosed;
    private final ScreenshotReviewDialog dialog;
    private ScreenshotCleanup cleanup;
    private Dialog child;
    private Future<?> merchantWork;
    private Ledger ledger;
    private List<Ledger.Entry> entries;
    private TransactionEditor editor;
    private boolean closed;

    AutoBookingOverlay(AutoBookingService service, Runnable onClosed) {
        super(service, R.style.AppTheme);
        this.service = service;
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

    void showScreenshot(AutoBillParser.Result draft, ScreenshotCleanup source, boolean quick) {
        if (draft.cents > 0) cleanup = source;
        showEditor(draft, null, quick);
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

    private List<Ledger.Entry> entries() {
        if (entries == null) entries = ledger.entries();
        return entries;
    }

    void recentMerchants(String platform, boolean income, List<String> shown, Consumer<List<String>> ready) {
        if (closed) return;
        if (merchantWork != null) merchantWork.cancel(true);
        Context app = getApplicationContext();
        merchantWork = IO.submit(() -> {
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
        if (clearExpense && MerchantCorrections.quickEnabled(this)) {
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
        if (!showDialog(page == null ? "截屏记账" : page.source)) return;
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
            IO.execute(() -> ScreenshotFolder.deleteUnchanged(app, target));
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        if (merchantWork != null) merchantWork.cancel(true);
        if (child != null) child.dismiss();
        dialog.setOnDismissListener(null);
        dialog.dismiss();
        if (ledger != null) ledger.close();
        onClosed.run();
    }
}
