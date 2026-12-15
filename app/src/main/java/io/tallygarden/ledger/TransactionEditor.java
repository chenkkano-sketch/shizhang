package io.tallygarden.ledger;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteException;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongUnaryOperator;
import java.util.function.Supplier;

final class TransactionEditor {
    private static final int BACKUP_NOTE_LIMIT = 4096;
    private static final int INK = 0xff1c1c1e;
    private static final int SECONDARY = 0xff686a70;
    private static final int PAPER = 0xfff7f7f9;
    private static final int WHITE = 0xffffffff;
    private static final int KEY_GREY = 0xffe9e9ee;
    private static final String SAVE_NOTICE = "transaction-save-notice";
    private static final int EXPENSE = 0, INCOME = 1, TRANSFER = 2;
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE);

    private static final Category[] EXPENSE_CATEGORIES = {
            new Category("餐饮", "meal", 0xffe66212, 0xff884225, 0xffac602f),
            new Category("咖啡饮品", "coffee", 0xff9c6a50, 0xff684538, 0xffa86f59),
            new Category("交通", "bus", 0xff2a7fec, 0xff224c7a, 0xff336bb3),
            new Category("购物", "bag", 0xffe0457b, 0xff6f2d44, 0xff903655),
            new Category("日用", "basket", 0xff1ba16b, 0xff235b4b, 0xff2e7b5d),
            new Category("居住", "home", 0xff08a0a3, 0xff1f5d63, 0xff35838c),
            new Category("娱乐", "game", 0xff8854ec, 0xff4c366e, 0xff695098),
            new Category("宠物", "paw", 0xffe77a58, 0xff8a473a, 0xffb5695a),
            new Category("通讯", "phone", 0xff526af2, 0xff333f78, 0xff525eac),
            new Category("医疗", "health", 0xffe94556, 0xff7a303c, 0xffa64454),
            new Category("教育", "study", 0xffa068ce, 0xff603f79, 0xff825aa0),
            new Category("旅行", "plane", 0xff179a9b, 0xff1f5d62, 0xff3f8b91),
            new Category("订阅", "calendar", 0xff4d7bd6, 0xff384674, 0xff5270a2),
            new Category("人情", "gift", 0xffea7857, 0xff86463a, 0xffb46959),
            new Category("其他", "other", 0xff818389, 0xff51525a, 0xff6d7079)
    };
    private static final Category[] INCOME_CATEGORIES = {
            new Category("工资", "bills", 0xff16a34a, 0xff2a6840, 0xff286941),
            new Category("奖金", "award", 0xffc28408, 0xff80512c, 0xffa56c39),
            new Category("兼职", "case", 0xff0097cd, 0xff234e79, 0xff3c70ad),
            new Category("理财", "trend", 0xff8958fb, 0xff594375, 0xff7b60a2),
            new Category("红包", "gift", 0xffeb424d, 0xff772f3c, 0xff9a4655),
            new Category("退款", "return", 0xff64748b, 0xff434d66, 0xff5c6883),
            new Category("其他", "other", 0xff818389, 0xff51525a, 0xff6d7079)
    };
    private static final Category TRANSFER_CATEGORY = new Category("转账", "return", 0xff606f8c, 0xff3d485f, 0xff4a5670);

    static final class TransferDraft {
        final long cents, sourceAccount, destinationAccount;
        final LocalDate date;
        final LocalTime time;
        final String note;

        TransferDraft(long cents, long sourceAccount, long destinationAccount, LocalDate date, LocalTime time, String note) {
            this.cents = cents;
            this.sourceAccount = sourceAccount;
            this.destinationAccount = destinationAccount;
            this.date = date;
            this.time = time;
            this.note = note;
        }
    }

    private static final class Category {
        final String name, icon;
        final int color, top, bottom, background;

        Category(String name, String icon, int color, int top, int bottom) {
            this(name, icon, color, top, bottom, WHITE);
        }

        Category(String name, String icon, int color, int top, int bottom, int background) {
            this.background = background;
            this.name = name;
            this.icon = icon;
            this.color = color;
            this.top = top;
            this.bottom = bottom;
        }
    }

    @FunctionalInterface
    interface SaveAction {
        void save(Ledger.Entry entry, String merchant, String remark);
    }

    @FunctionalInterface
    interface DebtPaymentAction {
        long pay(long amount, long account, LocalDate date, LocalTime time, String note);
    }

    private final Context host;
    private final boolean demoBook;
    private final List<Ledger.Account> accounts;
    private final Supplier<List<Ledger.Entry>> history;
    private final Ledger.Entry existing;
    private final SaveAction onSave;
    private final Runnable onDelete;
    private final Consumer<TransferDraft> onTransfer;
    private final LongUnaryOperator balances;
    private Dialog dialog;
    private float scale;
    private int mode;
    private final CategoryCatalog catalog;
    private Category category;
    private CategoryCatalog.Item subcategory;
    private boolean expanded = true;
    private PlatformButton platformValue;
    private LocalDate date;
    private LocalTime time;
    private long accountId, destinationId;
    private long repaymentAccountId;
    private DebtPages.Debt repaymentDebt;
    private DebtPaymentAction onDebtPayment;
    private ExchangeRates paymentRates;
    private long repaymentRemaining;
    private String repaymentMemo = "";
    private final String originalRemark, originalMerchant;
    private String merchant, appName, appIcon;
    private TextView merchantLabel;
    private List<String> merchantSuggestions = Collections.emptyList();
    private MerchantNames.Change merchantReading;
    private String reviewNote = "";
    private String reviewSource;
    private TextView reviewTitle;
    private Category categoryBeforeCorrection;
    private long accountBeforeCorrection;
    private boolean pickedCategory, pickedAccount;
    private LinearLayout appBar;
    private FrequentAppStrip appStrip;
    private String amount = "";
    private final AmountExpression expression = new AmountExpression();
    private Hero hero;
    private FrameLayout heroContent, heroBar;
    private GlassSurface.SceneSample heroSample;
    private ModeGlass segment;
    private TextView categoryName, amountValue, expressionValue, repaymentEquivalent, dateValue, accountValue;
    private EditText noteValue;
    private LinearLayout numberKeys;
    private Glyph heroGlyph;
    private LinearLayout categoryGrid;
    private ScrollView categoryScroll;
    private int statusOffset;

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       SaveAction onSave, Runnable onDelete) {
        return show(host, accounts, existing, defaultDay, onSave, onDelete, null);
    }

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer) {
        return show(host, accounts, existing, defaultDay, onSave, onDelete, onTransfer, 0);
    }

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                       long linkedAccountId) {
        return show(host, accounts, existing, defaultDay, onSave, onDelete, onTransfer, linkedAccountId, null);
    }

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                       long linkedAccountId, LongUnaryOperator balances) {
        return show(host, accounts, existing, defaultDay, null, onSave, onDelete, onTransfer, linkedAccountId, balances);
    }

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       ReceiptPresentation receipt, SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                       long linkedAccountId, LongUnaryOperator balances) {
        return show(host, accounts, existing, defaultDay, receipt, onSave, onDelete, onTransfer, linkedAccountId,
                balances, Collections::emptyList);
    }

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                       ReceiptPresentation receipt, SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                       long linkedAccountId, LongUnaryOperator balances, Supplier<List<Ledger.Entry>> history) {
        return new TransactionEditor(host, accounts, existing, defaultDay, receipt, onSave, onDelete, onTransfer,
                linkedAccountId, balances, EXPENSE, history).open();
    }

    static Dialog showNew(Activity host, List<Ledger.Account> accounts, Supplier<List<Ledger.Entry>> history, LocalDate date,
                          int mode, long accountId, SaveAction onSave, Consumer<TransferDraft> onTransfer,
                          LongUnaryOperator balances) {
        return new TransactionEditor(host, accounts, null, date, null, onSave, null, onTransfer, accountId, balances,
                mode, history).open();
    }

    static Dialog showSeeded(Activity host, List<Ledger.Account> accounts, Ledger.Entry draft, SaveAction onSave,
                             Consumer<TransferDraft> onTransfer, LongUnaryOperator balances) {
        return show(host, accounts, draft, draft.date, onSave, null, onTransfer, 0, balances);
    }

    static TransactionEditor recognized(Context host, List<Ledger.Account> accounts,
                               Supplier<List<Ledger.Entry>> history,
                               AutoBillParser.Result result, AutoBillParser.Result raw, PaymentPage page, long accountId, SaveAction save,
                               Consumer<TransferDraft> transfer, LongUnaryOperator balances) {
        // Payment pages supply their own defaults. Do not read the entire history or infer a
        // category from an unrelated last purchase just to show a ten-second prompt.
        TransactionEditor editor = new TransactionEditor(host, accounts, null, LocalDate.now(), null, save, null,
                transfer, accountId, balances, result.income ? INCOME : EXPENSE,
                page == null ? history : Collections::emptyList);
        editor.reviewSource = page == null ? "截屏记账" : page.source;
        if (page != null) {
            if (page.time != null) {
                editor.date = page.time.toLocalDate();
                editor.time = page.time.toLocalTime();
            }
            FrequentApps.Item app = FrequentApps.find(host, page.platform);
            editor.appName = page.platform;
            editor.appIcon = app == null ? page.icon : app.iconKey;
            String categoryId = page.categoryId.isEmpty() ? "other" : page.categoryId;
            CategoryCatalog.Item item = editor.catalog.find(result.income, categoryId);
            if (item != null && !item.hidden) editor.category = editor.convert(item);
        }
        editor.merchant = result.merchant;
        editor.merchantReading = new MerchantNames.Change(raw.merchant, result.merchant);
        // Decide whether a note is a fallback before any personal spelling change.
        editor.reviewNote = raw.merchant.equals(raw.remark) ? "" : raw.remark;
        editor.merchantSuggestions = result.merchantSuggestions;
        editor.applyMerchantDefaults();
        if (result.cents > 0) editor.amount = BigDecimal.valueOf(result.cents, 2).toPlainString();
        return editor;
    }

    void showReview(ScreenshotReviewDialog window) {
        open(window);
        if (!reviewNote.isEmpty()) noteValue.setText(reviewNote);
    }

    String paymentSummary() {
        return date + "  ·  " + category.name + "  ·  " + accountName(accountId);
    }

    MerchantNames.Change merchantReading() { return merchantReading; }

    // The payment prompt already shows the amount, date, account and category. Only its
    // explicit 记账 action may take this path. Editing uses the very same prepared editor.
    void saveConfirmedPayment(AutoBillParser.Result result) {
        if (demoBook || DemoMode.enabled(host) || mode != EXPENSE || result.income
                || result.cents <= 0 || result.cents > 99_999_999_999L || !"CNY".equals(amountCurrency())) {
            throw new IllegalArgumentException("请核对金额和账户");
        }
        String note = reviewNote.trim();
        onSave.save(ordinaryEntry(result.cents, note), merchant, note);
        rememberAccount();
    }

    // Use the same prepared date, platform, category, account and note as pressing 完成.
    // Partial merchant defaults are useful suggestions, but cannot authorize a direct save.
    boolean tryQuickSave(Ledger ledger, AutoBillParser.Result result) {
        if (demoBook || DemoMode.enabled(host) || mode != EXPENSE || result.income
                || result.cents <= 0 || categoryBeforeCorrection == null
                || accountBeforeCorrection == 0 || !MerchantCorrections.quickEnabled(host)) return false;
        String note = reviewNote.trim();
        if (!QuickExpenseText.certainMerchant(merchant)
                || !ledger.trySaveQuickExpense(ordinaryEntry(result.cents, note), merchant, note, history.get(), merchantReading)) return false;
        rememberAccount();
        return true;
    }

    static Dialog showRepayment(Activity host, List<Ledger.Account> accounts, LocalDate date, long creditAccountId,
                                SaveAction onSave, Consumer<TransferDraft> onTransfer, LongUnaryOperator balances) {
        TransactionEditor editor = new TransactionEditor(host, accounts, null, date, null, onSave, null,
                onTransfer, 0, balances, TRANSFER, Collections::emptyList);
        editor.repaymentAccountId = creditAccountId;
        editor.destinationId = creditAccountId;
        editor.accountId = editor.repaymentSource(creditAccountId);
        return editor.open();
    }

    static Dialog showDebtPayment(Activity host, List<Ledger.Account> accounts, DebtPages.Debt debt, long fundingAccount,
                                  Ledger.Entry previous, boolean editing, long previousDebtAmount,
                                  LongUnaryOperator balances, ExchangeRates rates, DebtPaymentAction onPayment) {
        TransactionEditor editor = new TransactionEditor(host, accounts, editing ? previous : null, LocalDate.now(), null, null, null,
                null, fundingAccount, balances, TRANSFER, Collections::emptyList);
        editor.accountId = fundingAccount;
        editor.repaymentDebt = debt;
        editor.onDebtPayment = onPayment;
        editor.paymentRates = rates;
        editor.repaymentRemaining = debt.remaining() + (editing ? previousDebtAmount : 0);
        int background = DebtPages.detailPalette(debt)[0];
        editor.category = new Category("还款 · " + debt.name, "debt-" + DebtPages.badgeMark(debt),
                DebtPages.accent(debt), background, background);
        long amount = previous != null ? Math.abs(previous.accountCents)
                : debt.monthly > 0 ? Math.min(debt.monthly, debt.remaining()) : debt.remaining();
        if (previous != null && !previous.note.equals(debt.name + "还款")) editor.repaymentMemo = previous.note;
        editor.amount = editor.decimal(amount);
        return editor.open();
    }

    private TransactionEditor(Context host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                              ReceiptPresentation receipt, SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                              long linkedAccountId, LongUnaryOperator balances, int presetMode,
                              Supplier<List<Ledger.Entry>> history) {
        this.host = host;
        this.demoBook = DemoMode.enabled(host);
        this.catalog = new CategoryCatalog(host, demoBook);
        this.accounts = accounts;
        this.existing = existing;
        this.history = history;
        this.onSave = onSave;
        this.onDelete = onDelete;
        this.onTransfer = onTransfer;
        this.balances = balances != null ? balances : id -> {
            for (Ledger.Account account : accounts) if (account.id == id) return account.opening;
            return 0;
        };
        this.scale = LedgerModal.hostWidth(host) / 1080f;
        boolean isTransfer = existing != null && existing.transfer != 0;
        this.mode = existing == null ? presetMode : isTransfer ? TRANSFER : existing.nativeCents > 0 ? INCOME : EXPENSE;
        this.category = mode == TRANSFER ? TRANSFER_CATEGORY : existing == null ? defaultCategory() : findCategory(existing.displayCategory());
        if (!isTransfer && existing != null && !existing.subcategory.isEmpty()) {
            CategoryCatalog.Item stored = catalog.forEntry(existing);
            subcategory = stored != null && !stored.parentId.isEmpty() ? stored
                    : new CategoryCatalog.Item("", existing.subcategory, "other", category.color, false, false, "historical");
        }
        this.date = existing == null ? defaultDay : existing.date;
        this.time = existing == null ? LocalTime.now().withSecond(0).withNano(0) : existing.time;
        String storedNote = existing == null ? "" : existing.note;
        if (receipt != null && !isTransfer) {
            merchant = receipt.merchant;
            originalRemark = receipt.remark;
        } else {
            merchant = isTransfer ? "" : ReferenceAssets.entryMerchant(host, storedNote);
            originalRemark = ReferenceAssets.entryRemark(storedNote, merchant);
        }
        originalMerchant = merchant;
        appName = existing == null ? "" : existing.appName;
        appIcon = existing == null ? "" : existing.appIcon;
        if (existing != null && existing.nativeCents != 0) {
            amount = BigDecimal.valueOf(existing.nativeCents, 2).abs().toPlainString();
        }
        if (!accounts.isEmpty()) accountId = defaultAccount();
        if (existing != null && existing.account != 0) accountId = existing.account;
        if (existing == null && linkedAccountId != 0) accountId = linkedAccountId;
        for (Ledger.Account account : accounts) {
            if (account.id != accountId) {
                destinationId = account.id;
                break;
            }
        }
        if (isTransfer && linkedAccountId != 0) {
            if (existing.nativeCents < 0) {
                destinationId = linkedAccountId;
            } else {
                accountId = linkedAccountId;
                destinationId = existing.account;
            }
        }
    }

    private long defaultAccount() {
        long remembered = ThemeColors.settings(host).getLong("editor-account", 0);
        for (Ledger.Account account : accounts) if (account.id == remembered) return account.id;
        for (Ledger.Account account : accounts) if (account.name.equals("支付宝")) return account.id;
        return accounts.get(0).id;
    }

    private long repaymentSource(long creditAccountId) {
        long ordinary = 0, alternative = 0;
        for (Ledger.Account account : accounts) {
            if (account.id == creditAccountId) continue;
            if (alternative == 0) alternative = account.id;
            if (account.isCredit()) continue;
            if (account.id == accountId) return account.id;
            if (ordinary == 0) ordinary = account.id;
        }
        return ordinary == 0 ? alternative : ordinary;
    }

    private void rememberAccount() {
        if (accountId <= 0 || demoBook != DemoMode.enabled(host)) return;
        ThemeColors.settings(host).edit().putLong("editor-account", accountId).apply();
    }

    private Dialog open() {
        return open(null);
    }

    private Dialog open(ScreenshotReviewDialog reviewWindow) {
        // Automatic booking already has a visible, focusable overlay window.
        boolean bottomSheet = reviewWindow != null;
        dialog = bottomSheet ? reviewWindow : new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
        Window window = dialog.getWindow();
        int height = host.getResources().getDisplayMetrics().heightPixels;
        int status = Math.round(24 * host.getResources().getDisplayMetrics().density);
        int navigation = 0;
        // Older display metrics already exclude the navigation bar. Edge-to-edge window bounds do not.
        if (Build.VERSION.SDK_INT >= 30 && window != null) {
            android.view.WindowMetrics metrics = window.getWindowManager().getCurrentWindowMetrics();
            android.graphics.Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            height = metrics.getBounds().height();
            status = bars.top;
            navigation = bars.bottom;
        } else {
            Window source = host instanceof Activity ? ((Activity) host).getWindow() : window;
            WindowInsets insets = source == null ? null : source.getDecorView().getRootWindowInsets();
            if (insets != null) status = Math.max(status, insets.getStableInsetTop());
        }
        boolean allowPlatform = repaymentDebt == null && repaymentAccountId == 0
                && (existing == null || existing.transfer == 0 || existing.id == 0);
        String placement = allowPlatform ? FrequentApps.mode(host) : FrequentApps.OFF;
        List<FrequentApps.Item> apps = FrequentApps.OFF.equals(placement)
                ? Collections.emptyList() : new FrequentApps(host).items();
        boolean pinned = !apps.isEmpty() && FrequentApps.FIXED.equals(placement);
        int details = 257;
        int appHeight = 254, fade = 18;
        // Fit a parent and one row of children even with pinned platform shortcuts.
        int viewport = 396 + fade;
        int required = 741 + viewport + (pinned ? appHeight : 0) + details + 588;
        int available = height - navigation - 8; // rounding across individually scaled rows
        int headerClearance = bottomSheet ? 0 : 72;
        scale = Math.min(scale, Math.min(available / (float) required,
                (available - status) / (float) (required - headerClearance)));
        LinearLayout root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(PAPER);
        hero = new Hero();
        root.addView(hero, new LinearLayout.LayoutParams(-1, px(741)));
        heroContent = new FrameLayout(host);
        heroContent.setClipChildren(false);
        hero.addView(heroContent, new FrameLayout.LayoutParams(px(1080), -1, Gravity.CENTER_HORIZONTAL));
        addHeroContent(allowPlatform);
        categoryScroll = new ScrollView(host);
        categoryScroll.setVerticalScrollBarEnabled(false);
        categoryScroll.setVerticalFadingEdgeEnabled(true);
        categoryScroll.setFadingEdgeLength(px(fade));
        categoryScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        categoryGrid = column();
        categoryGrid.setClipChildren(false);
        categoryGrid.setClipToPadding(false);
        LinearLayout categoryContent = column();
        categoryContent.addView(categoryGrid, new LinearLayout.LayoutParams(-1, -2));
        categoryScroll.addView(categoryContent, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams gridSize = new LinearLayout.LayoutParams(-1, 0, 1);
        gridSize.setMargins(px(13), px(10), px(13), 0);
        root.addView(categoryScroll, gridSize);
        if (!apps.isEmpty()) {
            appBar = frequentAppBar(apps);
            (pinned ? root : categoryContent).addView(appBar, new LinearLayout.LayoutParams(-1, px(appHeight)));
        }
        LinearLayout.LayoutParams infoSize = new LinearLayout.LayoutParams(-1, px(details - 22));
        infoSize.setMargins(px(13), px(11), px(13), px(11));
        root.addView(detailRow(), infoSize);
        numberKeys = keypad();
        root.addView(numberKeys);
        root.requestFocus();
        refreshCategoryGrid();
        refreshHero(false);
        refreshDetails();
        refreshAmount();

        int topClearance = px(headerClearance);
        if (bottomSheet) {
            FrameLayout handle = new FrameLayout(host);
            View grip = new View(host);
            grip.setBackground(shape(0xe6ffffff, 6));
            place(handle, grip, 306, 15, 108, 12);
            reviewTitle = text("", 36, 0xeeffffff, true);
            reviewTitle.setGravity(Gravity.CENTER);
            refreshReviewTitle();
            place(handle, reviewTitle, 0, 34, 720, 56);
            place(heroContent, handle, 180, 0, 720, 102);
            root.setClickable(true);
            root.setBackground(shape(PAPER, 65));
            root.setClipToOutline(true);
            FrameLayout.LayoutParams sheet = new FrameLayout.LayoutParams(Math.min(LedgerModal.hostWidth(host), px(1296)), -1,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            sheet.topMargin = Math.min(height / 9, Math.max(0, available - px(required)));
            topClearance = sheet.topMargin;
            reviewWindow.showSheet(root, sheet, handle);
        } else {
            dialog.setContentView(root);
        }
        if (window != null) {
            if (!bottomSheet) window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(bottomSheet ? Color.TRANSPARENT : PAPER);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        }
        if (!bottomSheet) {
            DialogMotion.page(dialog, root);
            dialog.show();
        }
        if (window != null) window.setLayout(-1, -1);
        attachInsets(root, topClearance);
        return dialog;
    }

    private void attachInsets(LinearLayout root, int topClearance) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                numberKeys.setVisibility(keyboard > bars.bottom ? View.GONE : View.VISIBLE);
                root.setPadding(bars.left, 0, bars.right, Math.max(bars.bottom, keyboard));
                top = bars.top;
            } else {
                top = insets.getSystemWindowInsetTop();
            }
            int offset = Math.max(0, top - topClearance);
            if (statusOffset != offset) {
                statusOffset = offset;
                hero.getLayoutParams().height = px(741) + offset;
                heroContent.setTranslationY(offset);
                hero.refreshLenses();
                hero.requestLayout();
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    private void addHeroContent(boolean allowPlatform) {
        heroBar = new FrameLayout(host);
        heroBar.setClipChildren(false);
        heroBar.setClipToPadding(false);
        place(heroContent, heroBar, 0, 102, 1080, 138);
        heroSample = new GlassSurface.SceneSample(heroBar, hero.surface, 4.2f, .76f, true);
        GlassSurface close = glassButton("close", "关闭", dialog::dismiss);
        place(heroBar, close, 48, 0, 138, 138);
        if (existing != null && onDelete != null) {
            GlassSurface delete = glassButton("trash", "删除记录", this::confirmDelete);
            place(heroBar, delete, 897, 0, 138, 138);
        }
        if (repaymentDebt == null) {
            segment = new ModeGlass();
            place(heroBar, segment, 237, 0, 618, 138);
        } else {
            GlassSurface badge = new GlassSurface(host, 30);
            badge.styleControl(true);
            badge.setBackdropSample(heroSample);
            LinearLayout label = row();
            label.setGravity(Gravity.CENTER);
            label.addView(new Glyph("debt-payment", Color.WHITE), new LinearLayout.LayoutParams(px(68), px(68)));
            label.addView(text("还款", 46, Color.WHITE, true));
            badge.addView(label, new FrameLayout.LayoutParams(-1, -1));
            place(heroBar, badge, 398, 0, 284, 138);
        }
        heroGlyph = new Glyph(category.icon, Color.WHITE);
        if (allowPlatform) place(heroContent, heroGlyph, 480, 258, 120, 120);
        else place(heroContent, heroGlyph, 474, 270, 132, 132);
        categoryName = text("", 44, Color.WHITE, true);
        categoryName.setGravity(Gravity.CENTER);
        categoryName.setSingleLine();
        categoryName.setEllipsize(TextUtils.TruncateAt.END);
        if (allowPlatform) {
            place(heroContent, categoryName, 40, 381, 1000, 66);
            heroGlyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            heroGlyph.setOnClickListener(v -> pickApp());
            merchantLabel = text("", 36, 0xeaffffff, false);
            merchantLabel.setMaxWidth(px(994));
            merchantLabel.setSingleLine();
            merchantLabel.setEllipsize(TextUtils.TruncateAt.END);
            merchantLabel.setGravity(Gravity.CENTER);
            merchantLabel.setCompoundDrawablePadding(px(12));
            Drawable indicator = new LineDrawable(reviewSource == null ? "edit" : "dropdown", 0xeaffffff);
            indicator.setBounds(0, 0, px(36), px(36));
            merchantLabel.setCompoundDrawables(null, null, indicator, null);
            merchantLabel.setOnClickListener(v -> chooseMerchant());
            pad(merchantLabel, 28, 0, 28, 0);
            FrameLayout.LayoutParams label = new FrameLayout.LayoutParams(-2, px(100), Gravity.CENTER_HORIZONTAL);
            label.topMargin = px(431);
            heroContent.addView(merchantLabel, label);
        } else {
            place(heroContent, categoryName, 40, 415, 1000, 67);
        }
        amountValue = text("", 135, Color.WHITE, true);
        amountValue.setTypeface(ReferenceAssets.numbers(host, 900));
        amountValue.setFontFeatureSettings("tnum");
        amountValue.setGravity(Gravity.CENTER);
        amountValue.setSingleLine();
        amountValue.setAutoSizeTextTypeUniformWithConfiguration(px(58), px(135), 1, TypedValue.COMPLEX_UNIT_PX);
        place(heroContent, amountValue, 65, allowPlatform ? 514 : 484, 950, 165);
        expressionValue = text("", 24, 0xe7ffffff, false);
        expressionValue.setGravity(Gravity.CENTER);
        expressionValue.setSingleLine();
        expressionValue.setEllipsize(TextUtils.TruncateAt.START);
        place(heroContent, expressionValue, 50, allowPlatform ? 662 : repaymentDebt == null ? 640 : 619, 980, 52);
        if (repaymentDebt != null) {
            repaymentEquivalent = text("", 41, Color.WHITE, false);
            repaymentEquivalent.setGravity(Gravity.CENTER);
            place(heroContent, repaymentEquivalent, 50, 636, 980, 64);
        }
    }

    private void switchMode(int next) {
        if (existing != null && existing.id != 0 && (existing.transfer != 0) != (next == TRANSFER)) {
            segment.moveTo(mode);
            return;
        }
        if (mode == next) {
            segment.moveTo(next);
            return;
        }
        if (noteValue.hasFocus()) hideNoteInput();
        undoMerchantDefaults();
        mode = next;
        pickedCategory = false;
        subcategory = null;
        expanded = true;
        category = mode == TRANSFER ? TRANSFER_CATEGORY : defaultCategory();
        applyMerchantDefaults();
        segment.moveTo(next);
        refreshHero(true);
        refreshCategoryGrid();
        categoryScroll.scrollTo(0, 0);
        refreshDetails();
        refreshAmount();
    }

    private void applyMerchantDefaults() {
        if (reviewSource == null || mode != EXPENSE) return;
        MerchantCorrections.Rule rule = MerchantCorrections.lookup(host, merchant);
        if (rule == null) return;
        CategoryCatalog.Item item = rule.category(catalog.visible(false));
        if (item != null && subcategory == null && !pickedCategory) {
            categoryBeforeCorrection = category;
            category = convert(item);
        }
        long account = rule.account(accounts);
        if (account != 0 && !pickedAccount) {
            accountBeforeCorrection = accountId;
            accountId = account;
        }
    }

    // When the merchant changes, undo only suggestions the user hasn't replaced by hand.
    private void undoMerchantDefaults() {
        if (categoryBeforeCorrection != null) category = categoryBeforeCorrection;
        if (accountBeforeCorrection != 0) accountId = accountBeforeCorrection;
        categoryBeforeCorrection = null;
        accountBeforeCorrection = 0;
    }

    private void refreshReviewTitle() {
        if (reviewTitle == null) return;
        String applied = categoryBeforeCorrection != null
                ? (accountBeforeCorrection != 0 ? "分类和账户" : "分类")
                : accountBeforeCorrection != 0 ? "账户" : "";
        String status = applied.isEmpty() ? "请核对" : "已沿用" + applied;
        if (mode == EXPENSE && merchantReading != null && !merchantReading.source.isEmpty()
                && !merchant.isEmpty() && MerchantCorrections.enabled(host)) {
            if (!merchantReading.target.equals(merchant)) {
                boolean restore = MerchantCorrections.key(merchant).equals(MerchantCorrections.key(merchantReading.source));
                status = restore ? "保存后取消纠错" : "保存后记住店名";
            } else if (!merchantReading.source.equals(merchant)) {
                status = "已修正店名";
            }
        }
        reviewTitle.setText(host.getString(R.string.auto_booking_review_title, reviewSource, status));
    }

    private void chooseMerchant() {
        if (!(dialog instanceof ScreenshotReviewDialog) || !(host instanceof AutoBookingOverlay)) {
            editMerchant();
            return;
        }
        if (noteValue.hasFocus()) hideNoteInput();
        ScreenshotReviewDialog review = (ScreenshotReviewDialog) dialog;
        MerchantMenu menu = new MerchantMenu(review, merchantLabel, merchant, merchantSuggestions,
                name -> { if (!merchant.equals(name)) changeMerchant(name); }, this::editMerchant);
        review.showMenu(menu);
        ((AutoBookingOverlay) host).recentMerchants(appName, mode == INCOME, merchantSuggestions, menu::showRecent);
    }

    private void editMerchant() {
        if (noteValue.hasFocus()) hideNoteInput();
        LedgerModal.edit(host, "商家", "输入商家名称，可留空", merchant, 80, "完成", value -> {
            String name = value.trim();
            if (name.equals(merchant)) return;
            if (name.contains(" · ") || name.contains("\n") || name.contains("\r") || name.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("商家名称不能包含换行或分隔符「 · 」");
            }
            changeMerchant(name);
        });
    }

    private Category[] availableCategories() {
        List<Category> categories = new ArrayList<>();
        for (CategoryCatalog.Item item : catalog.visible(mode == INCOME)) categories.add(convert(item));
        return categories.toArray(new Category[0]);
    }

    private Category convert(CategoryCatalog.Item item) {
        Category[] originals = mode == INCOME ? INCOME_CATEGORIES : EXPENSE_CATEGORIES;
        for (Category category : originals) {
            if (category.color == item.color) {
                return new Category(item.name, item.icon, item.color, category.top, category.bottom, item.background);
            }
        }
        // Preserve hue while shading bright inks enough for the receipt's white type.
        float[] hsv = new float[3];
        Color.colorToHSV(item.color, hsv);
        hsv[1] *= .86f;
        hsv[2] = .22f + .55f * hsv[2];
        while (Color.luminance(Color.HSVToColor(hsv)) > .225f) hsv[2] -= .025f;
        int bottom = Color.HSVToColor(hsv);
        hsv[2] *= .78f;
        int top = Color.HSVToColor(hsv);
        return new Category(item.name, item.icon, item.color, top, bottom, item.background);
    }

    private Category defaultCategory() {
        Category[] choices = availableCategories();
        LocalDate today = LocalDate.now();
        boolean income = mode == INCOME;
        for (Ledger.Entry entry : history.get()) {
            if (entry.transfer != 0 || entry.nativeCents == 0 || entry.date.isAfter(today)
                    || (entry.nativeCents > 0) != income) continue;
            String category = entry.displayCategory();
            for (Category option : choices) if (option.name.equals(category)) return option;
        }
        String preferred = income ? "工资" : "餐饮";
        for (Category option : choices) if (option.name.equals(preferred)) return option;
        return choices.length == 0 ? (mode == INCOME ? INCOME_CATEGORIES[0] : EXPENSE_CATEGORIES[0]) : choices[0];
    }

    private Category findCategory(String name) {
        CategoryCatalog.Item item = catalog.parentNamed(mode == INCOME, name);
        if (item != null) return convert(item);
        if (name.equals("健康")) {
            return new Category(name, "health", 0xffe94556, 0xff7a303c, 0xffa64454);
        }
        return new Category(name, "other", 0xff818389, 0xff51525a, 0xff6d7079);
    }

    private void refreshHero(boolean animate) {
        boolean brand = !merchant.isEmpty() && mode != TRANSFER;
        boolean platform = !appName.isEmpty() && mode != TRANSFER;
        Category selected = subcategory == null ? category : convert(subcategory);
        hero.updateColors(selected.top, selected.bottom, animate);
        String path = subcategory == null ? category.name : category.name + " · " + subcategory.name;
        categoryName.setText(repaymentDebt != null ? category.name
                : mode == TRANSFER ? transferTitle() : path);
        Bitmap platformIcon = platform ? ReferenceAssets.appIcon(host, appName, appIcon) : null;
        if (platform && platformIcon == null) {
            FrequentApps.Item item = FrequentApps.find(host, appName);
            if (item != null) platformIcon = FrequentApps.bitmap(host, item);
        }
        if (platformValue != null) platformValue.bind(platformIcon);
        if (merchantLabel != null) {
            boolean editable = mode != TRANSFER;
            merchantLabel.setVisibility(editable ? View.VISIBLE : View.GONE);
            String empty = reviewSource == null ? "添加商家" : merchantSuggestions.isEmpty()
                    ? "选择或填写商家" : "选择商家  ·  " + merchantSuggestions.size() + " 个候选";
            merchantLabel.setText(brand ? "商家  " + merchant : empty);
            merchantLabel.setContentDescription(reviewSource == null
                    ? (brand ? "编辑商家 " + merchant : empty) : "选择商家");
            heroGlyph.setClickable(editable);
            heroGlyph.setContentDescription(editable ? platform ? "更换消费平台 " + appName : "选择消费平台" : null);
            refreshReviewTitle();
        }
        heroGlyph.type = selected.icon;
        heroGlyph.logo = repaymentDebt != null ? DebtPages.badgeLogo(host, DebtPages.badgeMark(repaymentDebt))
                : platformIcon;
        if (heroGlyph.logo == null && brand) heroGlyph.logo = ReferenceAssets.merchantIcon(host, merchant);
        heroGlyph.color = mode == TRANSFER ? WHITE : selected.color;
        int background = heroGlyph.logo != null ? WHITE : mode == TRANSFER ? selected.color : selected.background;
        heroGlyph.setBackground(shape(new int[]{background, background}, 34, WHITE, 9));
        heroGlyph.invalidate();
        if (animate) {
            heroGlyph.setScaleX(.90f);
            heroGlyph.setScaleY(.90f);
            heroGlyph.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(1.6f)).setDuration(240).start();
        }
    }

    private LinearLayout frequentAppBar(List<FrequentApps.Item> apps) {
        LinearLayout section = column();
        LinearLayout heading = row();
        pad(heading, 62, 0, 40, 0);
        heading.addView(text("常用平台", 38, SECONDARY, true));
        heading.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        TextView more = text("全部  ›", 36, SECONDARY, true);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("选择消费平台");
        more.setOnClickListener(v -> pickApp());
        heading.addView(more, new LinearLayout.LayoutParams(px(162), -1));
        section.addView(heading, new LinearLayout.LayoutParams(-1, px(90)));
        appStrip = new FrequentAppStrip(host, apps, scale, px(39), false, false,
                app -> selectApp(appName.equals(app.name) && appIcon.equals(app.iconKey) ? null : app));
        section.addView(appStrip, new LinearLayout.LayoutParams(-1, 0, 1));
        return section;
    }

    private void refreshFrequentApps() {
        if (appBar == null) return;
        appBar.setVisibility(mode == TRANSFER ? View.GONE : View.VISIBLE);
        if (mode == TRANSFER) return;
        appStrip.highlight(appName, subcategory == null ? category.color : subcategory.color);
    }

    private void pickApp() {
        if (mode == TRANSFER) return;
        if (noteValue.hasFocus()) hideNoteInput();
        AppIconPicker.forApp(host, appName, this::selectApp);
    }

    private void selectApp(FrequentApps.Item app) {
        if (mode == TRANSFER) return;
        if (noteValue.hasFocus()) hideNoteInput();
        appName = app == null ? "" : app.name;
        appIcon = app == null ? "" : app.iconKey;
        refreshFrequentApps();
        refreshHero(true);
    }

    private void changeMerchant(String name) {
        undoMerchantDefaults();
        merchant = name;
        applyMerchantDefaults();
        refreshHero(true);
        refreshCategoryGrid();
        if (reviewSource != null) {
            refreshDetails();
            refreshAmount();
        }
    }

    private void refreshCategoryGrid() {
        categoryGrid.removeAllViews();
        refreshFrequentApps();
        if (mode == TRANSFER) {
            categoryScroll.setClipToOutline(false);
            categoryScroll.setBackground(null);
            buildTransferPicker();
            return;
        }
        categoryScroll.setBackground(shape(WHITE, 32));
        categoryScroll.setClipToOutline(true);
        pad(categoryGrid, 0, 0, 0, 0);
        EntryCategoryGrid grid = new EntryCategoryGrid(host, scale, catalog, mode == INCOME, currentParent(),
                subcategory, expanded, this::selectCategory, this::createCategory);
        categoryGrid.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        grid.revealIn(categoryScroll);
    }

    private CategoryCatalog.Item currentParent() {
        CategoryCatalog.Item item = catalog.parentNamed(mode == INCOME, category.name);
        return item != null ? item : new CategoryCatalog.Item("", category.name, category.icon, category.color, false, false);
    }

    private void selectCategory(CategoryCatalog.Item item) {
        if (noteValue.hasFocus()) hideNoteInput();
        pickedCategory = true;
        categoryBeforeCorrection = null;
        if (item.parentId.isEmpty()) {
            expanded = !category.name.equals(item.name) || subcategory != null || !expanded;
            category = convert(item);
            subcategory = null;
        } else {
            expanded = true;
            subcategory = subcategory != null && subcategory.id.equals(item.id) ? null : item;
        }
        refreshHero(true);
        refreshCategoryGrid();
    }

    private void createCategory(CategoryCatalog.Item parent) {
        if (noteValue.hasFocus()) hideNoteInput();
        boolean income = mode == INCOME;
        if (host instanceof Activity) {
            CategoryPages.create((Activity) host, income, parent, this::selectCategory);
            return;
        }
        // The accessibility review overlay has no Activity to receive the photo picker result.
        LedgerModal.edit(host, parent == null ? "新增一级分类" : "新增二级分类", "分类名称", "", 24, "完成", name -> {
            CategoryCatalog.Item item = parent == null
                    ? catalog.save(income, null, name, "other", 0xff818389, false)
                    : catalog.saveChild(income, parent.id, null, name, "tag", parent.color, false, null);
            selectCategory(item);
        });
    }

    private void buildTransferPicker() {
        pad(categoryGrid, 48, 30, 48, 21);
        LinearLayout accountsRow = row();
        accountsRow.addView(transferAccount("从", accountId, false), new LinearLayout.LayoutParams(0, px(276), 1));
        Glyph arrow = new Glyph("next", SECONDARY);
        accountsRow.addView(arrow, new LinearLayout.LayoutParams(px(120), px(126)));
        View destination = repaymentDebt == null ? transferAccount("到", destinationId, true) : repaymentRecipient();
        accountsRow.addView(destination, new LinearLayout.LayoutParams(0, px(276), 1));
        categoryGrid.addView(accountsRow);
        if (repaymentDebt != null) {
            TextView hint = text("点右边的欠款卡片可填入全部欠款。还款不算支出，只减少账户余额和欠款。", 36,
                    SECONDARY, false);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = px(30);
            size.leftMargin = px(36);
            size.rightMargin = px(36);
            categoryGrid.addView(hint, size);
        }
    }

    private LinearLayout repaymentRecipient() {
        LinearLayout cell = column();
        pad(cell, 37, 44, 35, 0);
        cell.setBackground(touch(WHITE, 64));
        cell.addView(text("还给", 36, SECONDARY, false), new LinearLayout.LayoutParams(-1, px(46)));
        LinearLayout title = row();
        Glyph badge = new Glyph(category.icon, Color.WHITE);
        badge.logo = DebtPages.badgeLogo(host, DebtPages.badgeMark(repaymentDebt));
        badge.setBackground(shape(badge.logo == null ? category.color : Color.WHITE, 17));
        title.addView(badge, new LinearLayout.LayoutParams(px(61), px(61)));
        TextView name = text(repaymentDebt.name, 46, INK, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameSize = new LinearLayout.LayoutParams(0, px(74), 1);
        nameSize.leftMargin = px(28);
        title.addView(name, nameSize);
        cell.addView(title, new LinearLayout.LayoutParams(-1, px(84)));
        cell.addView(text("还欠 " + ExchangeRates.format(repaymentRemaining, repaymentDebt.currency),
                37, SECONDARY, true), new LinearLayout.LayoutParams(-1, px(55)));
        cell.setContentDescription("还给 " + repaymentDebt.name + "，填入剩余欠款");
        cell.setOnClickListener(view -> {
            try {
                String currency = amountCurrency();
                long full = paymentRates.convert(repaymentRemaining, repaymentDebt.currency, currency);
                if (full > 0 && paymentRates.convert(full, currency, repaymentDebt.currency) > repaymentRemaining) full--;
                amount = decimal(full);
                expression.clear();
                refreshAmount();
            } catch (IllegalArgumentException error) {
                Toast.makeText(host, error.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        pressScale(cell, .96f);
        return cell;
    }

    private String transferTitle() {
        return repaymentAccountId != 0 && destinationId == repaymentAccountId ? "还信用卡" : TRANSFER_CATEGORY.name;
    }

    private LinearLayout transferAccount(String title, long id, boolean destination) {
        LinearLayout cell = column();
        pad(cell, 37, 44, 35, 0);
        cell.setBackground(touch(WHITE, 64));
        TextView caption = text(title, 36, SECONDARY, false);
        cell.addView(caption, new LinearLayout.LayoutParams(-1, px(46)));
        LinearLayout titleRow = row();
        titleRow.addView(mark(findAccount(id), accountName(id), 72), new LinearLayout.LayoutParams(px(72), px(72)));
        TextView name = text(accountName(id), 46, INK, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setAutoSizeTextTypeUniformWithConfiguration(px(28), px(46), 1, TypedValue.COMPLEX_UNIT_PX);
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, px(74), 1);
        titleSize.leftMargin = px(25);
        titleRow.addView(name, titleSize);
        cell.addView(titleRow, new LinearLayout.LayoutParams(-1, px(84)));
        String captionText = balanceText(id);
        boolean debt = captionText.startsWith("欠 ");
        TextView balance = text(debt || captionText.equals("不计余额") ? captionText : "余额 " + captionText,
                37, SECONDARY, true);
        balance.setSingleLine(true);
        balance.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(balance, new LinearLayout.LayoutParams(-1, px(55)));
        cell.setContentDescription(title + " " + accountName(id));
        cell.setOnClickListener(view -> selectAccount(destination));
        pressScale(cell, .96f);
        return cell;
    }

    private final class PlatformButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF bounds = new RectF();
        private final Path clip = new Path();
        private final int[] tiles = {0xff3884ee, 0xffefa942, 0xff34b879, 0xffed6876};
        private Bitmap icon;

        PlatformButton() {
            super(host);
            setOnClickListener(view -> pickApp());
            pressScale(this, .90f);
        }

        void bind(Bitmap bitmap) {
            icon = bitmap;
            setContentDescription(appName.isEmpty() ? "选择消费平台" : "更换消费平台 " + appName);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float side = Math.min(Math.min(getWidth(), getHeight()) * .72f, px(79));
            float x = (getWidth() - side) * .5f, y = (getHeight() - side) * .5f;
            float radius = side * .22f;
            if (icon != null) {
                bounds.set(x, y, x + side, y + side);
                clip.rewind();
                clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
                int state = canvas.save();
                canvas.clipPath(clip);
                canvas.drawBitmap(icon, null, bounds, paint);
                canvas.restoreToCount(state);
                return;
            }
            // No platform selected. Show a small app grid without implying any specific purchase.
            for (int i = 0; i < tiles.length; i++) {
                float left = x + side * (.08f + .46f * (i % 2));
                float top = y + side * (.08f + .46f * (i / 2));
                paint.setColor(tiles[i]);
                canvas.drawRoundRect(left, top, left + .38f * side, top + .38f * side,
                        radius * .50f, radius * .50f, paint);
            }
            paint.setColor(Color.WHITE);
        }
    }

    private View detailRow() {
        LinearLayout details = column();
        details.setBackground(shape(WHITE, 32));
        pad(details, 18, 0, 18, 0);
        LinearLayout group = row();
        accountValue = detail("wallet", "", () -> selectAccount(false));
        dateValue = detail("calendar", "", this::pickDate);
        noteValue = new EditText(host);
        noteValue.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        noteValue.setSingleLine(true);
        noteValue.setTextColor(INK);
        noteValue.setHintTextColor(0xff7c7d81);
        noteValue.setHint("添加备注");
        noteValue.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(43));
        noteValue.setIncludeFontPadding(false);
        noteValue.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        noteValue.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        noteValue.setBackground(null);
        noteValue.setDefaultFocusHighlightEnabled(false);
        String initialNote = repaymentDebt == null ? originalRemark : repaymentMemo;
        noteValue.setText(initialNote);
        noteValue.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Math.max(80, initialNote.length()))});
        noteValue.setSelectAllOnFocus(false);
        noteValue.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        noteValue.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            hideNoteInput();
            return true;
        });
        noteValue.setContentDescription("备注");
        pad(noteValue, 29, 0, 29, 0);
        details.addView(noteValue, new LinearLayout.LayoutParams(-1, 0, 1));
        View divider = new View(host);
        divider.setBackgroundColor(0xffefeff2);
        details.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, px(2))));
        group.addView(dateValue, new LinearLayout.LayoutParams(0, -1, 1.08f));
        group.addView(accountValue, new LinearLayout.LayoutParams(0, -1, 1));
        platformValue = new PlatformButton();
        group.addView(platformValue, new LinearLayout.LayoutParams(px(142), -1));
        details.addView(group, new LinearLayout.LayoutParams(-1, 0, 1));
        return details;
    }

    private TextView detail(String icon, String value, Runnable action) {
        TextView widget = text(value, 39, INK, false);
        widget.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        widget.setSingleLine(true);
        widget.setEllipsize(TextUtils.TruncateAt.END);
        widget.setAutoSizeTextTypeUniformWithConfiguration(px(30), px(39), 1, TypedValue.COMPLEX_UNIT_PX);
        pad(widget, 29, 0, 6, 0);
        if (icon != null) {
            Drawable image = new LineDrawable(icon, SECONDARY);
            image.setBounds(0, 0, px(49), px(49));
            widget.setCompoundDrawables(image, null, null, null);
            widget.setCompoundDrawablePadding(px(18));
        }
        widget.setBackground(touch(WHITE, 70));
        widget.setOnClickListener(view -> action.run());
        pressScale(widget, .96f);
        return widget;
    }

    private void refreshDetails() {
        boolean linked = accountId > 0;
        String title = linked ? accountName(accountId) : "账户";
        LocalDate today = LocalDate.now();
        String relative = date.equals(today) ? "今天" : date.equals(today.minusDays(1)) ? "昨天"
                : date.equals(today.minusDays(2)) ? "前天" : "";
        String timeDisplay = relative.isEmpty() ? date.atTime(time).format(DATE_FORMAT)
                : relative + " " + time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
        accountValue.setVisibility(mode == TRANSFER ? View.GONE : View.VISIBLE);
        platformValue.setVisibility(mode == TRANSFER ? View.GONE : View.VISIBLE);
        accountValue.setText(title);
        accountValue.setContentDescription(linked ? "账户 " + title : title);
        Drawable mark = linked ? WalletArtwork.accountIcon(host, findAccount(accountId), title) : new LineDrawable("wallet", INK);
        mark.setBounds(0, 0, px(61), px(61));
        accountValue.setCompoundDrawables(mark, null, null, null);
        dateValue.setText(timeDisplay);
        dateValue.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        dateValue.setContentDescription("日期 " + timeDisplay);
        dateValue.setEnabled(existing == null || existing.rule == 0);
        noteValue.setFocusable(mode != TRANSFER);
        noteValue.setFocusableInTouchMode(mode != TRANSFER);
        noteValue.setCursorVisible(mode != TRANSFER);
        noteValue.setLongClickable(mode != TRANSFER);
        noteValue.setOnClickListener(mode == TRANSFER ? view -> editTransferNote() : null);
    }

    private String accountName(long id) {
        if (id == Ledger.UNASSIGNED_ACCOUNT) return Ledger.UNASSIGNED_ACCOUNT_NAME;
        Ledger.Account account = findAccount(id);
        return account == null ? "选择账户" : account.name;
    }

    private Ledger.Account findAccount(long id) {
        for (Ledger.Account account : accounts) {
            if (account.id == id) return account;
        }
        return null;
    }

    private String accountCurrency(long id) {
        for (Ledger.Account account : accounts) if (account.id == id) return account.currency;
        return "CNY";
    }

    private String amountCurrency() {
        if (existing != null && existing.account == accountId
                && (mode != TRANSFER || accountId == Ledger.UNASSIGNED_ACCOUNT)) {
            return existing.currency;
        }
        return accountCurrency(accountId);
    }

    private TextView mark(Ledger.Account account, String title, int size) {
        TextView view = text("", 28, INK, true);
        Drawable icon = WalletArtwork.accountIcon(host, account, title);
        icon.setBounds(0, 0, px(size), px(size));
        view.setCompoundDrawables(icon, null, null, null);
        return view;
    }

    private String balanceText(long id) {
        if (id == 0) return "¥0.00";
        if (id == Ledger.UNASSIGNED_ACCOUNT) return "不计余额";
        long cents = balances.applyAsLong(id);
        for (Ledger.Account account : accounts) if (account.id == id && !account.trackBalance) return "不计余额";
        return (cents < 0 ? "欠 " : "") + ExchangeRates.format(Math.abs(cents), accountCurrency(id));
    }

    private void selectAccount(boolean destination) {
        String header = repaymentDebt != null ? "从哪个账户还"
                : mode != TRANSFER ? "账户" : destination ? "转入账户" : "转出账户";
        LedgerModal prompt = new LedgerModal(host, header);
        boolean hideBalances = ThemeColors.hidden(host);
        for (Ledger.Account account : accounts) {
            boolean selection = account.id == (destination ? destinationId : accountId);
            LinearLayout item = row();
            item.setPadding(prompt.dp(12), prompt.dp(10), prompt.dp(12), prompt.dp(10));
            item.setMinimumHeight(prompt.dp(64));
            item.setBackground(prompt.press(selection ? prompt.tile : prompt.paper, 17));
            TextView icon = mark(account, account.name, 96);
            item.addView(icon, new LinearLayout.LayoutParams(px(96), px(96)));
            LinearLayout labels = column();
            labels.setPadding(prompt.dp(12), 0, prompt.dp(6), 0);
            TextView name = prompt.text(account.name, 16, prompt.ink, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(name);
            String balance = hideBalances && account.trackBalance ? "••••" : balanceText(account.id);
            labels.addView(prompt.text(balance, 13, prompt.muted, false));
            item.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            if (selection) item.addView(prompt.icon("\uea5e", 22, prompt.accent));
            item.setSelected(selection);
            item.setContentDescription(account.name + " " + balance);
            item.setOnClickListener(view -> {
                if (destination) destinationId = account.id;
                else {
                    accountId = account.id;
                    pickedAccount = true;
                    accountBeforeCorrection = 0;
                    refreshReviewTitle();
                    if (reviewSource == null) rememberAccount();
                }
                refreshDetails();
                refreshAmount();
                if (mode == TRANSFER) {
                    if (repaymentDebt == null) categoryName.setText(transferTitle());
                    refreshCategoryGrid();
                }
                prompt.dismiss();
            });
            prompt.body.addView(item, new LinearLayout.LayoutParams(-1, -2));
        }
        prompt.cancelAction("取消");
        prompt.show();
    }

    private void pickDate() {
        if (existing != null && existing.rule != 0) return;
        LocalDate limit = LocalDate.now().plusYears(1);
        LedgerDatePicker.show(host, "记到哪天", date, LocalDate.of(date.getYear() - 5, 1, 1),
                date.isAfter(limit) ? date : limit, this::updateDateAndTime);
    }

    private void updateDateAndTime(LocalDate nextDate) {
        date = nextDate;
        refreshDetails();
        int currentMinutes = time.getHour() * 60 + time.getMinute();
        ReminderTimeSheet.showEntry(host, currentMinutes, minutes -> {
            time = LocalTime.of(minutes / 60, minutes % 60);
            refreshDetails();
        });
    }

    private void hideNoteInput() {
        InputMethodManager input = host.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(noteValue.getWindowToken(), 0);
        noteValue.clearFocus();
    }

    private void editTransferNote() {
        String note = noteValue.getText().toString();
        LedgerModal.edit(host, "备注", "写点什么", note, 80, "完成", edited -> {
            if (!edited.equals(note)) noteValue.setText(edited.trim());
        });
    }

    private LinearLayout keypad() {
        LinearLayout pad = column();
        pad(pad, 13, 0, 13, 24);
        String[][] keys = {{"1", "2", "3", "退格"}, {"4", "5", "6", "+", "−"},
                {"7", "8", "9", "×", "÷"}, {"再记", "0", ".", "完成"}};
        for (int row = 0; row < keys.length; row++) {
            LinearLayout line = row();
            for (int col = 0; col < 4; col++) {
                View button;
                if (col == 3 && keys[row].length == 5) {
                    LinearLayout pair = row();
                    for (int i = 3; i < 5; i++) {
                        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -1, 1);
                        if (i == 4) half.leftMargin = px(6);
                        pair.addView(key(keys[row][i], true), half);
                    }
                    button = pair;
                } else button = key(keys[row][col], col == 3 || row == 3 && col == 0);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
                size.leftMargin = col == 0 ? 0 : px(12);
                line.addView(button, size);
            }
            LinearLayout.LayoutParams height = new LinearLayout.LayoutParams(-1, px(132));
            height.topMargin = row == 0 ? 0 : px(12);
            pad.addView(line, height);
        }
        return pad;
    }

    private View key(String name, boolean operation) {
        boolean done = name.equals("完成");
        View button;
        if (name.equals("退格")) {
            button = new Glyph("backspace", INK);
            button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            button.setContentDescription("退格");
        } else {
            int size = name.length() > 1 ? 45 : operation ? 55 : 61;
            TextView label = text(name, size, done ? WHITE : INK, done);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setGravity(Gravity.CENTER);
            if (name.equals(".")) label.setContentDescription("小数点");
            if (operation && name.length() == 1) {
                label.setContentDescription(name.equals("+") ? "加" : name.equals("−") ? "减" : name.equals("×") ? "乘" : "除");
            }
            button = label;
        }
        button.setBackground(touch(done ? INK : operation ? KEY_GREY : WHITE, 25));
        button.setOnClickListener(view -> {
            if (!done && !name.equals("再记")
                    && ThemeColors.settings(host).getBoolean(ReplicaSettings.VIBRATION, true)) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            handleKey(name);
        });
        pressScale(button, .92f);
        return button;
    }

    private void handleKey(String key) {
        switch (key) {
            case "完成": save(false); return;
            case "再记": save(true); return;
            case "退格":
                if (!amount.isEmpty()) {
                    amount = amount.substring(0, amount.length() - 1);
                } else if (!expression.isEmpty()) amount = expression.backspace();
                break;
            case "+":
            case "−":
            case "×":
            case "÷":
                try {
                    expression.operator(amount, key);
                    amount = "";
                } catch (IllegalArgumentException error) {
                    Toast.makeText(host, error.getMessage(), Toast.LENGTH_SHORT).show();
                }
                break;
            case ".":
                if (!amount.contains(".")) amount = (amount.isEmpty() ? "0" : amount) + ".";
                break;
            default:
                int decimalAt = amount.indexOf('.');
                if (decimalAt != -1 && amount.length() - decimalAt > 2) return;
                if (decimalAt == -1 && amount.length() - (amount.startsWith("-") ? 1 : 0) >= 9) return;
                amount = "0".equals(amount) ? key : amount + key;
                break;
        }
        refreshAmount();
    }

    private long result() {
        return expression.cents(amount);
    }

    private void refreshAmount() {
        boolean calculating = !expression.isEmpty();
        expressionValue.setText(expression.label(amount));
        long total;
        try {
            total = result();
        } catch (IllegalArgumentException error) {
            amountValue.setText("—");
            amountValue.setContentDescription(error.getMessage());
            expressionValue.setText(expression.label(amount) + "   " + error.getMessage());
            if (repaymentEquivalent != null) repaymentEquivalent.setText("");
            return;
        }
        String shown = calculating ? BigDecimal.valueOf(Math.abs(total), 2).toPlainString()
                : amount.isEmpty() ? "0.00" : amount;
        if (repaymentDebt != null) shown = repaymentLabel(shown);
        String currency = amountCurrency();
        String prefix = (calculating && total < 0 ? "-" : "") + ExchangeRates.symbol(currency);
        SpannableString text = new SpannableString(prefix + shown);
        text.setSpan(new RelativeSizeSpan(.51f), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int dot = shown.indexOf('.');
        if (dot >= 0) {
            text.setSpan(new RelativeSizeSpan(.51f), dot + prefix.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        amountValue.setText(text);
        amountValue.setContentDescription("金额 " + (calculating && total < 0 ? "-" : "") + shown);
        if (repaymentEquivalent != null) {
            String debtCurrency = repaymentDebt.currency;
            repaymentEquivalent.setText(currency.equals(debtCurrency) || !paymentRates.hasRate(currency)
                    || !paymentRates.hasRate(debtCurrency)
                    ? "" : "≈ " + ExchangeRates.format(paymentRates.convert(total, currency, debtCurrency), debtCurrency));
            FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) repaymentEquivalent.getLayoutParams();
            int top = px(calculating ? 667 : 636);
            if (position.topMargin != top) {
                position.topMargin = top;
                repaymentEquivalent.setLayoutParams(position);
            }
        }
    }

    private String repaymentLabel(String value) {
        int dot = value.indexOf('.');
        String integer = dot < 0 ? value : value.substring(0, dot);
        String fraction = dot < 0 ? "" : value.substring(dot + 1);
        return NumberFormat.getIntegerInstance(Locale.US).format(Long.parseLong(integer)) + "."
                + (fraction + "00").substring(0, 2);
    }

    private Ledger.Entry ordinaryEntry(long cents, String note) {
        long signed = mode == INCOME ? cents : -cents;
        long savedAccount = accountId == 0 ? Ledger.UNASSIGNED_ACCOUNT : accountId;
        String savedCategory = existing != null && category.name.equals(existing.displayCategory()) ? existing.category : category.name;
        String storedNote = existing != null && existing.id != 0 && note.equals(originalRemark) && merchant.equals(originalMerchant)
                ? existing.note : ReferenceAssets.merchantNote(merchant, note);
        if (storedNote.length() > BACKUP_NOTE_LIMIT) {
            int end = Math.min(note.length(), BACKUP_NOTE_LIMIT);
            if (end < note.length() && Character.isHighSurrogate(note.charAt(end - 1))) end--;
            storedNote = note.substring(0, end);
        }
        return new Ledger.Entry(existing == null ? 0 : existing.id, signed,
                savedAccount, existing == null ? 0 : existing.rule, date, savedCategory,
                storedNote, time, 0, signed, amountCurrency(), signed, appName, appIcon,
                subcategory == null ? "" : subcategory.name);
    }

    private void save(boolean again) {
        // A pending review may outlive the switch to a different book.
        if (demoBook != DemoMode.enabled(host) || demoBook && reviewSource != null) {
            dialog.dismiss();
            return;
        }
        try {
            long cents = result();
            if (cents == 0) throw new IllegalArgumentException("先输入金额");
            if (cents < 0 || cents > 99_999_999_999L) throw new IllegalArgumentException("请输入有效金额");
            String entered = noteValue.getText().toString();
            String note = entered.equals(originalRemark) ? entered : entered.trim();
            if (repaymentDebt != null) {
                if (accountId == 0) throw new IllegalArgumentException("请选择还款账户");
                repaymentRemaining = onDebtPayment.pay(cents, accountId, date, time, note);
            } else if (mode == TRANSFER) {
                if (accountId == 0) throw new IllegalArgumentException("请选择账户");
                if (onTransfer == null) throw new IllegalArgumentException("该记录无法转换为转账");
                boolean detached = accountId == Ledger.UNASSIGNED_ACCOUNT || destinationId == Ledger.UNASSIGNED_ACCOUNT;
                boolean updating = existing != null && existing.id != 0;
                if (destinationId == 0 || detached && !updating
                        || accountId == destinationId && accountId != Ledger.UNASSIGNED_ACCOUNT) {
                    throw new IllegalArgumentException("请选择两个不同账户");
                }
                onTransfer.accept(new TransferDraft(cents, accountId, destinationId, date, time, note));
            } else {
                onSave.save(ordinaryEntry(cents, note), merchant, note);
            }
            rememberAccount();
            boolean keepOpen = again && (existing == null || existing.id == 0)
                    && (repaymentDebt == null || repaymentRemaining > 0);
            if (keepOpen) {
                merchantReading = null;
                reviewNote = "";
                amount = "";
                expression.clear();
                noteValue.setText("");
                pickedCategory = pickedAccount = false;
                if (!appName.isEmpty() || !merchant.isEmpty() || !merchantSuggestions.isEmpty()) {
                    merchantSuggestions = Collections.emptyList();
                    appName = "";
                    appIcon = "";
                    merchant = "";
                    categoryBeforeCorrection = null;
                    accountBeforeCorrection = 0;
                    refreshHero(true);
                    refreshFrequentApps();
                }
                refreshAccountsAfterSave();
                refreshAmount();
            } else {
                dialog.dismiss();
            }
            if (host instanceof AutoBookingOverlay) return; // The service confirms the actual saved date and amount.
            if (repaymentDebt != null && existing == null) {
                showSaveNotice("还款", cents, keepOpen);
            } else if (mode != TRANSFER && (existing == null || existing.id == 0)) {
                showSaveNotice(mode == INCOME ? "收入" : "支出", cents, keepOpen);
            } else {
                Toast.makeText(host, "已保存", Toast.LENGTH_SHORT).show();
            }
        } catch (IllegalArgumentException error) {
            Toast.makeText(host, error.getMessage(), Toast.LENGTH_SHORT).show();
        } catch (SQLiteConstraintException error) {
            Toast.makeText(host, "保存失败，请检查记录是否重复", Toast.LENGTH_SHORT).show();
        } catch (SQLiteException error) {
            Toast.makeText(host, "账单未保存，请检查可用空间后重试", Toast.LENGTH_LONG).show();
        }
    }

    private void showSaveNotice(String kind, long cents, boolean keepOpen) {
        if (!keepOpen && !(host instanceof Activity)) {
            Toast.makeText(host, "已保存", Toast.LENGTH_SHORT).show();
            return;
        }
        Window window = keepOpen ? dialog.getWindow() : ((Activity) host).getWindow();
        if (window == null || !(window.getDecorView() instanceof FrameLayout)) return;
        FrameLayout decor = (FrameLayout) window.getDecorView();
        View previous = decor.findViewWithTag(SAVE_NOTICE);
        if (previous != null) decor.removeView(previous);
        LinearLayout notice = row();
        notice.setTag(SAVE_NOTICE);
        pad(notice, 44, 0, 48, 0);
        notice.setBackground(shape(0xf7ffffff, 68));
        notice.setElevation(px(22));
        Glyph check = new Glyph("check", 0xff15803d);
        check.setBackground(shape(new int[]{0xffffffff, 0xffffffff}, 26, 0xff15803d, 4));
        notice.addView(check, new LinearLayout.LayoutParams(px(49), px(49)));
        String amount = ThemeColors.mask(host, ExchangeRates.format(cents, amountCurrency()));
        TextView message = text("已记一笔 · " + kind + " " + amount, 43, INK, true);
        LinearLayout.LayoutParams caption = new LinearLayout.LayoutParams(-2, -2);
        caption.leftMargin = px(24);
        notice.addView(message, caption);
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-2, px(128), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        WindowInsets insets = decor.getRootWindowInsets();
        size.topMargin = (insets == null ? px(72) : insets.getSystemWindowInsetTop()) + px(25);
        decor.addView(notice, size);
        notice.postDelayed(() -> decor.removeView(notice), 2200);
    }

    private void refreshAccountsAfterSave() {
        refreshDetails();
        if (mode == TRANSFER) refreshCategoryGrid();
    }

    private void confirmDelete() {
        LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除这笔流水？", Refunds.deletionMessage(existing, history.get()),
                "保留", "删除", () -> {
                    if (demoBook == DemoMode.enabled(host)) onDelete.run();
                    dialog.dismiss();
                });
    }

    private String decimal(long cents) {
        return BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
    }

    private void place(FrameLayout root, View child, int x, int y, int w, int h) {
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(px(w), px(h));
        bounds.leftMargin = px(x);
        bounds.topMargin = px(y);
        root.addView(child, bounds);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(host);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(host);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(px(left), px(top), px(right), px(bottom));
    }

    private int px(int original) {
        return Math.round(original * scale);
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(px(radius));
        return background;
    }

    private GradientDrawable shape(int[] colors, int radius, int borderColor, int borderSize) {
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        background.setCornerRadius(px(radius));
        background.setStroke(px(borderSize), borderColor);
        return background;
    }

    private Drawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x16888484), shape(color, radius), shape(Color.WHITE, radius));
    }

    static void pressScale(View view, float pressed) {
        view.setOnTouchListener((target, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                target.animate().scaleX(pressed).scaleY(pressed).setDuration(105).start();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                target.animate().scaleX(1f).scaleY(1f).setDuration(170).setInterpolator(new OvershootInterpolator(1.4f)).start();
            }
            return false;
        });
    }

    /** Sample just the painted receipt, not the controls that sit on top of it. */
    private final class Hero extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path receipt = new Path();
        private final View surface;
        private int top, bottom;
        private ValueAnimator colors;

        Hero() {
            super(host);
            setClipChildren(false);
            surface = new View(host) {
                @Override protected void onDraw(Canvas canvas) {
                    if (getHeight() == 0) return;
                    paint.setShader(new LinearGradient(0, 0, getWidth() * .16f, getHeight(), top, bottom, Shader.TileMode.CLAMP));
                    canvas.drawPath(receipt, paint);
                    paint.setShader(new RadialGradient(getWidth() * .18f, getHeight() * .13f, getWidth() * .48f,
                            0x1dffefe8, 0x00ffefe8, Shader.TileMode.CLAMP));
                    canvas.drawPath(receipt, paint);
                    paint.setShader(null);
                }
            };
            addView(surface, new LayoutParams(-1, -1));
        }

        void refreshLenses() {
            if (heroBar == null) return;
            for (int i = 0; i < heroBar.getChildCount(); i++) {
                View child = heroBar.getChildAt(i);
                if (child instanceof GlassSurface) ((GlassSurface) child).refreshBackdrop();
            }
            if (segment != null) segment.lens.invalidate();
        }

        private void paintColors(int first, int last) {
            top = first;
            bottom = last;
            surface.invalidate();
            refreshLenses();
        }

        void updateColors(int newTop, int newBottom, boolean animate) {
            if (colors != null) colors.cancel();
            if (!animate || !ValueAnimator.areAnimatorsEnabled() || (newTop == top && newBottom == bottom)) {
                paintColors(newTop, newBottom);
                return;
            }
            ArgbEvaluator evaluator = new ArgbEvaluator();
            int start = top;
            int finish = bottom;
            colors = ValueAnimator.ofFloat(0, 1);
            colors.setDuration(335);
            colors.setInterpolator(new AccelerateDecelerateInterpolator());
            colors.addUpdateListener(animator -> {
                float progress = (float) animator.getAnimatedValue();
                paintColors((int) evaluator.evaluate(progress, start, newTop), (int) evaluator.evaluate(progress, finish, newBottom));
            });
            colors.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (colors != null) colors.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            receipt.rewind();
            receipt.moveTo(0, 0);
            receipt.lineTo(w, 0);
            receipt.lineTo(w, h);
            float tooth = w / 26f;
            for (int index = 25; index >= 0; index--) {
                receipt.lineTo((index + .5f) * tooth, h - px(18));
                receipt.lineTo(index * tooth, h);
            }
            receipt.close();
            refreshLenses();
        }
    }

    private GlassSurface glassButton(String glyph, String description, Runnable click) {
        GlassSurface button = new GlassSurface(host, 30);
        button.styleControl(true);
        button.setBackdropSample(heroSample);
        button.addView(new Glyph(glyph, Color.WHITE), new FrameLayout.LayoutParams(px(118), px(118), Gravity.CENTER));
        button.setContentDescription(description);
        button.setOnClickListener(v -> click.run());
        pressScale(button, .92f);
        return button;
    }

    /** A shared optical sample keeps the moving lens, rail and buttons in sync as the category changes. */
    private final class ModeGlass extends GlassSurface {
        private final TextView[] choices = new TextView[3];
        private final GlassSurface lens;
        private final TextView fallback;
        private final String[] names = {"支出", "收入", "转账"};
        private final int selectedInk;
        private float pointerDown, position = mode;
        private int highlighted = -1;
        private boolean dragged;
        private ValueAnimator slide;

        ModeGlass() {
            super(host, 30);
            styleControl(true);
            setPressGain(.30f);
            setBackdropSample(heroSample);
            setClipToPadding(false);
            LinearLayout labels = row();
            labels.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams track = new LayoutParams(-1, -1);
            track.setMargins(px(12), 0, px(12), 0);
            addView(labels, track);
            for (int index = 0; index < names.length; index++) {
                final int destination = index;
                TextView choice = text(names[index], 45, Color.WHITE, true);
                choice.setGravity(Gravity.CENTER);
                choice.setOnClickListener(view -> switchMode(destination));
                choices[index] = choice;
                labels.addView(choice, new LinearLayout.LayoutParams(0, -1, 1));
            }
            boolean dark = ThemeColors.dark(host);
            selectedInk = dark ? 0xffffffff : INK;
            lens = new GlassSurface(host, 30);
            lens.styleControl(false);
            lens.setTint(dark ? 0x9b232237 : 0xc0ffffff);
            lens.setThickness(1.32f);
            lens.setRimWidth(.84f);
            lens.setWhiteRim(.90f, .4f);
            lens.setSoftShadow(3.4f, dark ? Color.BLACK : 0xff433444);
            lens.setBackdropSample(heroSample);
            lens.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            fallback = text(names[mode], 46, selectedInk, true);
            fallback.setGravity(Gravity.CENTER);
            lens.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
            lens.refractForeground(labels, fallback, .91f);
            addView(lens, new LayoutParams(px(198), px(114), Gravity.CENTER_VERTICAL));
            positionLens();
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            positionLens();
        }

        void moveTo(int next) {
            if (slide != null) slide.cancel();
            if (!ValueAnimator.areAnimatorsEnabled() || position == next) {
                position = next;
                positionLens();
                return;
            }
            slide = ValueAnimator.ofFloat(position, next);
            slide.setDuration(288);
            slide.setInterpolator(new OvershootInterpolator(.8f));
            slide.addUpdateListener(animator -> {
                position = (float) animator.getAnimatedValue();
                positionLens();
            });
            slide.start();
        }

        private void positionLens() {
            int selected = Math.max(0, Math.min(2, Math.round(position)));
            if (selected != highlighted) {
                highlighted = selected;
                for (int index = 0; index < choices.length; index++) {
                    choices[index].setTextColor(index == selected ? selectedInk : Color.WHITE);
                    choices[index].setSelected(index == selected);
                }
                fallback.setText(names[selected]);
                lens.refreshForeground();
            }
            float step = (getWidth() - px(24)) / 3f;
            lens.setTranslationX(px(12) + position * step);
            lens.setScaleX(dragged ? 1.045f : 1f);
            lens.setScaleY(dragged ? 1.13f : 1f);
            lens.setGesturePressure(step * .5f, getHeight() * .4f, dragged ? .88f : 0);
            lens.invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            if (slide != null) slide.cancel();
            super.onDetachedFromWindow();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                pointerDown = event.getX();
                dragged = false;
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                    && Math.abs(event.getX() - pointerDown) > ViewConfiguration.get(host).getScaledTouchSlop()) {
                if (slide != null) slide.cancel();
                dragged = true;
                return true;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!dragged) return super.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                dragged = false;
                moveTo(mode);
                return true;
            }
            float relative = (event.getX() - px(12)) / ((getWidth() - px(24)) / 3f) - .5f;
            position = Math.max(0, Math.min(2, relative));
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                dragged = false;
                switchMode(Math.round(position));
            } else positionLens();
            return true;
        }
    }

    private final class Glyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF logoBounds = new RectF();
        private final Path logoClip = new Path();
        private int color;
        private String type;
        private Bitmap logo;

        Glyph(String type, int color) {
            super(host);
            this.type = type;
            this.color = color;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (logo != null) {
                int inset = Math.min(px(9), getWidth() / 14);
                logoBounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
                logoClip.rewind();
                float radius = Math.min(px(24), logoBounds.width() * .22f);
                logoClip.addRoundRect(logoBounds, radius, radius, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(logoClip);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(logo, null, logoBounds, paint);
                canvas.restore();
                return;
            }
            float width = Math.min(getWidth(), getHeight()) * (this == heroGlyph && mode != TRANSFER ? .68f : .51f);
            drawGlyph(canvas, type, paint, color, (getWidth() - width) / 2, (getHeight() - width) / 2, width);
        }
    }

    private static final class LineDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String type;
        private final int color;

        LineDrawable(String type, int color) {
            this.type = type;
            this.color = color;
        }

        @Override public void draw(Canvas canvas) {
            drawGlyph(canvas, type, paint, color, getBounds().left, getBounds().top, getBounds().width());
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class AccountDrawable extends Drawable {
        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Bitmap logo;
        private final Rect crop = new Rect();
        private final Path clip = new Path();

        AccountDrawable(String name) {
            this(null, name);
        }

        AccountDrawable(Context context, String name) {
            this(name, context == null ? null : ReferenceAssets.brand(context, name));
        }

        AccountDrawable(String name, Bitmap logo) {
            this.name = name;
            this.logo = logo;
            if (logo != null) {
                int side = Math.min(logo.getWidth(), logo.getHeight());
                int left = (logo.getWidth() - side) / 2, top = (logo.getHeight() - side) / 2;
                crop.set(left, top, left + side, top + side);
            }
        }

        @Override public void draw(Canvas canvas) {
            RectF bounds = new RectF(getBounds());
            if (logo != null) {
                clip.rewind();
                clip.addOval(bounds, Path.Direction.CW);
                int save = canvas.save();
                canvas.clipPath(clip);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(logo, crop, bounds, paint);
                canvas.restoreToCount(save);
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            int color = 0xff646e88;
            if (name.contains("支付宝")) color = 0xff1677ff;
            else if (name.contains("微信")) color = 0xff06cd64;
            else if (name.contains("招商")) color = 0xffd51339;
            else if (name.contains("工行")) color = 0xffc00017;
            else if (name.contains("Plasma")) color = 0xff231c1c;
            else if (name.equals("美国区")) color = 0xff17a5ed;
            paint.setColor(color);
            canvas.drawOval(bounds, paint);
            if (name.contains("支付宝")) {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                paint.setColor(Color.WHITE);
                paint.setTextSize(bounds.height() * .74f);
                canvas.drawText("支", bounds.centerX(), bounds.top + bounds.height() * .77f, paint);
            } else {
                if (drawAccountMark(canvas, bounds, color)) return;
                float size = bounds.width() * .68f;
                drawGlyph(canvas, "wallet", paint, Color.WHITE, bounds.centerX() - size / 2, bounds.centerY() - size / 2, size);
            }
        }

        private boolean drawAccountMark(Canvas canvas, RectF bounds, int background) {
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 100f, bounds.height() / 100f);
            paint.setColor(Color.WHITE);
            boolean handled = true;
            if (name.contains("招商")) {
                Path mark = new Path();
                mark.moveTo(9, 71); mark.lineTo(35, 13); mark.lineTo(50, 46);
                mark.lineTo(64, 15); mark.lineTo(91, 71); mark.lineTo(83, 82);
                mark.lineTo(17, 82); mark.close();
                canvas.drawPath(mark, paint);
                paint.setColor(background);
                Path cuts = new Path();
                cuts.moveTo(20, 69); cuts.lineTo(34, 39); cuts.lineTo(47, 69); cuts.close();
                cuts.moveTo(51, 69); cuts.lineTo(65, 38); cuts.lineTo(78, 69); cuts.close();
                canvas.drawPath(cuts, paint);
            } else if (name.contains("工行")) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(6);
                canvas.drawCircle(50, 50, 35, paint);
                line(canvas, paint, 32, 66, 32, 54, 46, 54, 46, 46, 32, 46, 32, 34, 48, 34);
                line(canvas, paint, 52, 34, 68, 34, 68, 46, 54, 46, 54, 54, 68, 54, 68, 66, 52, 66);
                line(canvas, paint, 33, 67, 47, 67);
            } else if (name.contains("微信")) {
                canvas.drawOval(12, 22, 68, 62, paint);
                canvas.drawOval(42, 42, 88, 77, paint);
                Path tail = new Path();
                tail.moveTo(22, 55); tail.lineTo(19, 67); tail.lineTo(34, 60); tail.close();
                tail.moveTo(75, 70); tail.lineTo(85, 80); tail.lineTo(83, 66); tail.close();
                canvas.drawPath(tail, paint);
                paint.setColor(background);
                canvas.drawCircle(30, 40, 3.1f, paint);
                canvas.drawCircle(46, 40, 3.1f, paint);
                canvas.drawCircle(57, 56, 2.7f, paint);
                canvas.drawCircle(72, 56, 2.7f, paint);
            } else if (name.contains("Plasma")) {
                paint.setStrokeWidth(1.3f);
                for (int index = 0; index < 30; index++) {
                    canvas.save();
                    canvas.rotate(index * 12f, 50, 50);
                    canvas.drawLine(61, 38, 86, 50, paint);
                    canvas.restore();
                }
            } else if (name.equals("美国区")) {
                paint.setStrokeWidth(8);
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(27, 74, 56, 27, paint);
                canvas.drawLine(45, 27, 73, 73, paint);
                canvas.drawLine(18, 60, 84, 60, paint);
            } else {
                handled = false;
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
            return handled;
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static void drawGlyph(Canvas canvas, String name, Paint paint, int color, float x, float y, float size) {
        if (name.startsWith("debt-")) {
            int state = canvas.save();
            canvas.translate(x, y);
            canvas.scale(size / 24f, size / 24f);
            DebtPages.drawMark(canvas, paint, name.substring(5), color);
            canvas.restoreToCount(state);
            return;
        }
        if (CategoryPages.drawExtraGlyph(canvas, name, paint, color, x, y, size)) return;
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(size / 24f, size / 24f);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.85f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        switch (name) {
            case "close":
                line(canvas, paint, 6, 6, 18, 18);
                line(canvas, paint, 6, 18, 18, 6);
                break;
            case "trash":
                line(canvas, paint, 4, 7, 20, 7);
                line(canvas, paint, 8, 7, 8, 4, 16, 4, 16, 7);
                line(canvas, paint, 6, 8, 7, 21, 17, 21, 18, 8);
                line(canvas, paint, 10, 11, 10, 17);
                line(canvas, paint, 14, 11, 14, 17);
                break;
            case "dropdown":
                line(canvas, paint, 5, 9, 12, 16, 19, 9);
                break;
            case "edit":
                line(canvas, paint, 3, 21, 4, 16, 17, 3, 21, 7, 8, 20, 3, 21);
                line(canvas, paint, 14, 6, 18, 10);
                break;
            case "check":
                line(canvas, paint, 2, 12, 9, 19, 22, 5);
                break;
            case "add":
                line(canvas, paint, 5, 12, 19, 12);
                line(canvas, paint, 12, 5, 12, 19);
                break;
            case "minus":
                line(canvas, paint, 5, 12, 19, 12);
                break;
            case "next":
                line(canvas, paint, 3, 12, 21, 12, 13, 4);
                line(canvas, paint, 21, 12, 13, 20);
                break;
            case "meal":
                line(canvas, paint, 6, 3, 6, 21);
                Path fork = new Path();
                fork.moveTo(2.5f, 3.5f); fork.lineTo(2.5f, 6.5f);
                fork.cubicTo(2.5f, 10, 9.5f, 10, 9.5f, 6.5f); fork.lineTo(9.5f, 3.5f);
                canvas.drawPath(fork, paint);
                Path knife = new Path();
                knife.moveTo(18, 21); knife.lineTo(18, 2.5f);
                knife.quadTo(13, 7, 13, 15); knife.lineTo(18, 15);
                canvas.drawPath(knife, paint);
                break;
            case "coffee":
                Path mug = new Path();
                mug.moveTo(3, 10); mug.lineTo(17, 10); mug.lineTo(17, 14);
                mug.quadTo(17, 21, 10, 21); mug.quadTo(3, 21, 3, 14); mug.close();
                mug.moveTo(17, 11); mug.cubicTo(23, 10, 23, 17, 16.5f, 17);
                mug.moveTo(7, 7.5f); mug.quadTo(4.5f, 5.2f, 7.5f, 2.8f);
                mug.moveTo(11, 7.5f); mug.quadTo(8.5f, 5.2f, 11.5f, 2.8f);
                canvas.drawPath(mug, paint);
                break;
            case "bus":
                Path bus = new Path();
                bus.moveTo(2, 17); bus.lineTo(2, 5);
                bus.quadTo(2, 4, 4, 4); bus.lineTo(16, 4); bus.quadTo(22, 4, 22, 12);
                bus.lineTo(22, 16); bus.lineTo(19.5f, 16);
                bus.moveTo(7.7f, 16); bus.lineTo(14.8f, 16);
                bus.moveTo(2, 10); bus.lineTo(16, 10); bus.lineTo(16, 4);
                bus.moveTo(7, 4); bus.lineTo(7, 10); bus.moveTo(11.5f, 4); bus.lineTo(11.5f, 10);
                canvas.drawPath(bus, paint);
                canvas.drawCircle(5.4f, 16.3f, 2.2f, paint);
                canvas.drawCircle(17.2f, 16.3f, 2.2f, paint);
                break;
            case "bag":
                Path bag = new Path();
                bag.moveTo(6, 7.5f); bag.lineTo(18, 7.5f);
                bag.quadTo(21, 7.5f, 20, 11); bag.lineTo(18.9f, 19);
                bag.quadTo(18.5f, 21, 16.5f, 21); bag.lineTo(7.5f, 21);
                bag.quadTo(5.5f, 21, 5.1f, 19); bag.lineTo(4, 11);
                bag.quadTo(3, 7.5f, 6, 7.5f); bag.close();
                bag.moveTo(9, 11); bag.lineTo(9, 6.3f);
                bag.cubicTo(9, 1.4f, 15, 1.4f, 15, 6.3f); bag.lineTo(15, 11);
                canvas.drawPath(bag, paint);
                break;
            case "basket":
                Path basket = new Path();
                basket.moveTo(5, 8); basket.lineTo(19, 8);
                basket.quadTo(22, 8, 21.1f, 12); basket.lineTo(20, 18);
                basket.quadTo(19.6f, 20, 17.6f, 20); basket.lineTo(6.4f, 20);
                basket.quadTo(4.4f, 20, 4, 18); basket.lineTo(2.9f, 12);
                basket.quadTo(2, 8, 5, 8); basket.close();
                canvas.drawPath(basket, paint);
                canvas.drawCircle(12, 14, 2.2f, paint);
                line(canvas, paint, 7, 10, 9, 4);
                line(canvas, paint, 17, 10, 15, 4);
                break;
            case "calendar":
                canvas.drawRoundRect(3, 5, 21, 21, 3, 3, paint);
                line(canvas, paint, 3, 10, 21, 10);
                line(canvas, paint, 8, 3, 8, 7);
                line(canvas, paint, 16, 3, 16, 7);
                break;
            case "wallet":
                canvas.drawRoundRect(3, 6, 20, 20, 3, 3, paint);
                canvas.drawRoundRect(13, 10, 22, 16, 2, 2, paint);
                canvas.drawPoint(16, 13, paint);
                break;
            case "bills":
                line(canvas, paint, 17, 8, 17, 5, 3, 5, 3, 15, 7, 15);
                canvas.drawRoundRect(7, 9, 22, 20, 1.4f, 1.4f, paint);
                canvas.drawCircle(14.5f, 14.5f, 2.2f, paint);
                break;
            case "award":
                Path trophy = new Path();
                trophy.moveTo(6.5f, 4); trophy.lineTo(17.5f, 4); trophy.lineTo(17.5f, 12);
                trophy.cubicTo(17.5f, 19, 6.5f, 19, 6.5f, 12); trophy.close();
                trophy.moveTo(6.5f, 7); trophy.cubicTo(1, 4.8f, 1, 12.6f, 6.5f, 11);
                trophy.moveTo(17.5f, 7); trophy.cubicTo(23, 4.8f, 23, 12.6f, 17.5f, 11);
                canvas.drawPath(trophy, paint);
                line(canvas, paint, 12, 17, 12, 22);
                line(canvas, paint, 8, 22, 16, 22);
                break;
            case "case":
                canvas.drawRoundRect(3, 7, 21, 21, 3, 3, paint);
                line(canvas, paint, 8, 7, 8, 3, 16, 3, 16, 7);
                Path flap = new Path();
                flap.moveTo(3, 13); flap.quadTo(12, 18, 21, 13);
                canvas.drawPath(flap, paint);
                canvas.drawPoint(12, 13, paint);
                break;
            case "trend":
                line(canvas, paint, 2, 18, 8, 12, 12, 16, 21, 7);
                line(canvas, paint, 14, 7, 21, 7, 21, 14);
                break;
            case "return":
                line(canvas, paint, 3, 7, 21, 7, 17, 3);
                line(canvas, paint, 21, 17, 3, 17, 7, 21);
                break;
            case "backspace":
                line(canvas, paint, 2, 12, 8, 6, 21, 6, 21, 18, 8, 18, 2, 12);
                line(canvas, paint, 12, 10, 16, 14);
                line(canvas, paint, 12, 14, 16, 10);
                break;
            case "home":
                line(canvas, paint, 2, 11, 12, 3, 22, 11);
                line(canvas, paint, 5, 10, 5, 21, 19, 21, 19, 10);
                line(canvas, paint, 10, 21, 10, 15, 14, 15, 14, 21);
                break;
            case "game":
                canvas.drawRoundRect(3, 6, 21, 18, 5, 5, paint);
                line(canvas, paint, 6, 12, 12, 12);
                line(canvas, paint, 9, 9, 9, 15);
                canvas.drawPoint(15, 11, paint);
                canvas.drawPoint(18, 14, paint);
                break;
            case "paw":
                canvas.drawOval(7, 12, 17, 20, paint);
                canvas.drawOval(3, 8, 7, 12, paint);
                canvas.drawOval(7, 4, 11, 9, paint);
                canvas.drawOval(13, 4, 17, 9, paint);
                canvas.drawOval(17, 8, 21, 12, paint);
                break;
            case "phone":
                canvas.drawRoundRect(6, 2, 18, 22, 3, 3, paint);
                line(canvas, paint, 10, 18, 14, 18);
                break;
            case "health":
                canvas.drawRoundRect(3, 3, 21, 21, 4, 4, paint);
                line(canvas, paint, 7, 12, 17, 12);
                line(canvas, paint, 12, 7, 12, 17);
                break;
            case "study":
                line(canvas, paint, 2, 9, 12, 4, 22, 9, 12, 14, 2, 9);
                line(canvas, paint, 6, 11, 6, 17, 12, 20, 18, 17, 18, 11);
                break;
            case "plane":
                line(canvas, paint, 3, 15, 9, 13, 12, 3, 14, 3, 14, 11, 20, 9, 22, 11, 14, 15, 14, 20, 12, 21, 9, 17, 4, 17, 3, 15);
                break;
            case "gift":
                canvas.drawRoundRect(3, 8, 21, 12, 2, 2, paint);
                line(canvas, paint, 5, 12, 5, 21, 19, 21, 19, 12);
                line(canvas, paint, 12, 8, 12, 21);
                canvas.drawOval(6, 4, 12, 8, paint);
                canvas.drawOval(12, 4, 18, 8, paint);
                break;
            default:
                canvas.drawCircle(12, 12, 9, paint);
                canvas.drawPoint(8, 12, paint);
                canvas.drawPoint(12, 12, paint);
                canvas.drawPoint(16, 12, paint);
                break;
        }
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private static void line(Canvas canvas, Paint paint, float... points) {
        Path path = new Path();
        path.moveTo(points[0], points[1]);
        for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
        canvas.drawPath(path, paint);
    }
}
