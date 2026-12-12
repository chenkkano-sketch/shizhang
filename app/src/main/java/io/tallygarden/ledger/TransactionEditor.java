package io.tallygarden.ledger;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteConstraintException;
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
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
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
        final int color, top, bottom;

        Category(String name, String icon, int color, int top, int bottom) {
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

    private final Activity host;
    private final List<Ledger.Account> accounts;
    private final Supplier<List<Ledger.Entry>> history;
    private final Ledger.Entry existing;
    private final SaveAction onSave;
    private final Runnable onDelete;
    private final Consumer<TransferDraft> onTransfer;
    private final LongUnaryOperator balances;
    private final Dialog dialog;
    private final float scale;
    private int mode;
    private Category category;
    private LocalDate date;
    private LocalTime time;
    private long accountId, destinationId;
    private long repaymentAccountId;
    private DebtPages.Debt repaymentDebt;
    private DebtPaymentAction onDebtPayment;
    private ExchangeRates paymentRates;
    private long repaymentRemaining;
    private String repaymentMemo = "";
    private final String merchant, originalRemark;
    private String amount = "";
    private final List<AmountTerm> amountTerms = new ArrayList<>();
    private Hero hero;
    private ModeGlass segment;
    private TextView categoryName, amountValue, expressionValue, repaymentEquivalent, dateValue, accountValue;
    private EditText noteValue;
    private LinearLayout numberKeys;
    private LinearLayout detailGroup;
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
        return new TransactionEditor(host, accounts, existing, defaultDay, receipt, onSave, onDelete, onTransfer,
                linkedAccountId, balances, EXPENSE, Collections::emptyList).open();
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

    private TransactionEditor(Activity host, List<Ledger.Account> accounts, Ledger.Entry existing, LocalDate defaultDay,
                              ReceiptPresentation receipt, SaveAction onSave, Runnable onDelete, Consumer<TransferDraft> onTransfer,
                              long linkedAccountId, LongUnaryOperator balances, int presetMode,
                              Supplier<List<Ledger.Entry>> history) {
        this.host = host;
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
        this.dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
        int width = host.getWindow().getDecorView().getWidth();
        this.scale = (width > 0 ? width : host.getResources().getDisplayMetrics().widthPixels) / 1080f;
        boolean isTransfer = existing != null && existing.transfer != 0;
        this.mode = existing == null ? presetMode : isTransfer ? TRANSFER : existing.nativeCents > 0 ? INCOME : EXPENSE;
        this.category = mode == TRANSFER ? TRANSFER_CATEGORY : existing == null ? defaultCategory() : findCategory(existing.displayCategory());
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
        long remembered = host.getPreferences(Activity.MODE_PRIVATE).getLong("editor-account", 0);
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
        if (accountId <= 0) return;
        host.getPreferences(Activity.MODE_PRIVATE).edit().putLong("editor-account", accountId).apply();
    }

    private Dialog open() {
        LinearLayout root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(PAPER);
        hero = new Hero();
        root.addView(hero, new LinearLayout.LayoutParams(-1, px(741)));
        addHeroContent();
        categoryScroll = new ScrollView(host);
        categoryScroll.setVerticalScrollBarEnabled(false);
        categoryScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        categoryGrid = column();
        categoryGrid.setClipChildren(false);
        categoryGrid.setClipToPadding(false);
        categoryScroll.addView(categoryGrid, new ScrollView.LayoutParams(-1, -2));
        root.addView(categoryScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(detailRow(), new LinearLayout.LayoutParams(-1, px(172)));
        numberKeys = keypad();
        root.addView(numberKeys);
        root.requestFocus();
        refreshCategoryGrid();
        refreshHero(false);
        refreshDetails();
        refreshAmount();

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(PAPER);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        }
        dialog.show();
        if (window != null) window.setLayout(-1, -1);
        attachInsets(root);
        return dialog;
    }

    private void attachInsets(LinearLayout root) {
        if (Build.VERSION.SDK_INT < 30) return;
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
            numberKeys.setVisibility(keyboard > bars.bottom ? View.GONE : View.VISIBLE);
            root.setPadding(bars.left, 0, bars.right, Math.max(bars.bottom, keyboard));
            int offset = Math.max(0, bars.top - px(72));
            if (statusOffset != offset) {
                statusOffset = offset;
                hero.getLayoutParams().height = px(741) + offset;
                for (int index = 0; index < hero.getChildCount(); index++) hero.getChildAt(index).setTranslationY(offset);
                hero.requestLayout();
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    private void addHeroContent() {
        GlassButton close = new GlassButton("close");
        close.setContentDescription("关闭");
        close.setOnClickListener(view -> dialog.dismiss());
        place(hero, close, 48, 102, 138, 138);
        if (existing != null && onDelete != null) {
            GlassButton delete = new GlassButton("trash");
            delete.setContentDescription("删除记录");
            delete.setOnClickListener(view -> confirmDelete());
            place(hero, delete, 897, 102, 138, 138);
        }
        if (repaymentDebt == null) {
            segment = new ModeGlass();
            place(hero, segment, 237, 102, 618, 138);
        } else {
            LinearLayout badge = new LinearLayout(host) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF bounds = new RectF();

                @Override protected void onDraw(Canvas canvas) {
                    bounds.set(px(1), px(1), getWidth() - px(1), getHeight() - px(1));
                    drawGlass(canvas, bounds, paint, .30f);
                }
            };
            badge.setWillNotDraw(false);
            badge.setGravity(Gravity.CENTER);
            badge.addView(new Glyph("debt-payment", Color.WHITE), new LinearLayout.LayoutParams(px(68), px(68)));
            badge.addView(text("还款", 46, Color.WHITE, true));
            place(hero, badge, 398, 102, 284, 138);
        }
        heroGlyph = new Glyph(category.icon, Color.WHITE);
        place(hero, heroGlyph, 474, 270, 132, 132);
        categoryName = text("", 44, Color.WHITE, true);
        categoryName.setGravity(Gravity.CENTER);
        place(hero, categoryName, 40, 415, 1000, 67);
        amountValue = text("", 135, Color.WHITE, true);
        amountValue.setTypeface(ReferenceAssets.numbers(host, 900));
        amountValue.setFontFeatureSettings("tnum");
        amountValue.setGravity(Gravity.CENTER);
        amountValue.setSingleLine();
        amountValue.setAutoSizeTextTypeUniformWithConfiguration(px(58), px(135), 1, TypedValue.COMPLEX_UNIT_PX);
        place(hero, amountValue, 65, 484, 950, 165);
        expressionValue = text("", 24, 0xe7ffffff, false);
        expressionValue.setGravity(Gravity.CENTER);
        expressionValue.setSingleLine();
        expressionValue.setEllipsize(TextUtils.TruncateAt.START);
        place(hero, expressionValue, 50, repaymentDebt == null ? 640 : 619, 980, 52);
        if (repaymentDebt != null) {
            repaymentEquivalent = text("", 41, Color.WHITE, false);
            repaymentEquivalent.setGravity(Gravity.CENTER);
            place(hero, repaymentEquivalent, 50, 636, 980, 64);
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
        mode = next;
        category = mode == TRANSFER ? TRANSFER_CATEGORY : defaultCategory();
        segment.moveTo(next);
        refreshHero(true);
        refreshCategoryGrid();
        refreshDetails();
    }

    private Category[] availableCategories() {
        List<Category> categories = new ArrayList<>();
        for (CategoryCatalog.Item item : new CategoryCatalog(host).visible(mode == INCOME)) categories.add(convert(item));
        return categories.toArray(new Category[0]);
    }

    private Category convert(CategoryCatalog.Item item) {
        Category[] originals = mode == INCOME ? INCOME_CATEGORIES : EXPENSE_CATEGORIES;
        for (Category category : originals) {
            if (category.name.equals(item.name) && category.icon.equals(item.icon) && category.color == item.color) return category;
        }
        int top = (int) new ArgbEvaluator().evaluate(.52f, item.color, 0xff18141b);
        int bottom = (int) new ArgbEvaluator().evaluate(.30f, item.color, 0xff18141b);
        return new Category(item.name, item.icon, item.color, top, bottom);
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
        for (CategoryCatalog.Item item : new CategoryCatalog(host).items(mode == INCOME)) {
            if (item.name.equals(name)) return convert(item);
        }
        if (name.equals("健康")) {
            return new Category(name, "health", 0xffe94556, 0xff7a303c, 0xffa64454);
        }
        return new Category(name, "other", 0xff818389, 0xff51525a, 0xff6d7079);
    }

    private void refreshHero(boolean animate) {
        boolean brand = !merchant.isEmpty() && mode != TRANSFER;
        String brandTitle = brand ? ReferenceAssets.brandTitle(merchant) : "";
        int top = category.top;
        int bottom = category.bottom;
        if (brandTitle.equals("滴滴出行")) {
            top = 0xff654729;
            bottom = 0xff744e2d;
        } else if (brandTitle.equals("淘宝")) {
            top = 0xff70432d;
            bottom = 0xff824c32;
        }
        hero.updateColors(top, bottom, animate);
        categoryName.setText(repaymentDebt != null ? category.name
                : mode == TRANSFER ? transferTitle() : brand ? category.name + " · " + brandTitle : category.name);
        heroGlyph.type = category.icon;
        heroGlyph.logo = brand ? ReferenceAssets.brand(host, merchant) : null;
        int[] face = heroGlyph.logo == null
                ? new int[]{brighten(category.color), category.color} : new int[]{Color.WHITE, Color.WHITE};
        heroGlyph.setBackground(shape(face, 34, Color.WHITE, 9));
        heroGlyph.invalidate();
        if (animate) {
            heroGlyph.setScaleX(.90f);
            heroGlyph.setScaleY(.90f);
            heroGlyph.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(1.6f)).setDuration(240).start();
        }
    }

    private int brighten(int value) {
        return (int) new ArgbEvaluator().evaluate(.11f, value, Color.WHITE);
    }

    private void refreshCategoryGrid() {
        categoryGrid.removeAllViews();
        if (mode == TRANSFER) {
            buildTransferPicker();
            return;
        }
        pad(categoryGrid, 48, 47, 48, 18);
        List<Category> categories = new ArrayList<>(Arrays.asList(availableCategories()));
        boolean hasCategory = categories.stream().anyMatch(item -> item.name.equals(category.name));
        if (!hasCategory) categories.add(category);
        int total = categories.size() + 1;
        for (int start = 0; start < total; start += 5) {
            LinearLayout row = row();
            row.setClipChildren(false);
            for (int index = start; index < start + 5; index++) {
                View cell = new View(host);
                if (index < categories.size()) cell = categoryCell(categories.get(index));
                else if (index < total) cell = addCategoryCell();
                row.addView(cell, new LinearLayout.LayoutParams(0, px(258), 1));
            }
            categoryGrid.addView(row);
        }
    }

    private View categoryCell(Category item) {
        boolean selected = item.name.equals(category.name);
        LinearLayout cell = column();
        cell.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false);
        Glyph icon = new Glyph(item.icon, selected ? Color.WHITE : item.color);
        icon.setBackground(shape(selected ? item.color : WHITE, 48));
        if (selected) {
            icon.setElevation(px(20));
            if (Build.VERSION.SDK_INT >= 28) {
                icon.setOutlineAmbientShadowColor(item.color);
                icon.setOutlineSpotShadowColor(item.color);
            }
        }
        cell.addView(icon, new LinearLayout.LayoutParams(px(151), px(151)));
        TextView title = text(item.name, 37, selected ? INK : SECONDARY, selected);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(-1, px(58));
        titleSize.topMargin = px(16);
        cell.addView(title, titleSize);
        cell.setContentDescription(item.name);
        cell.setSelected(selected);
        cell.setOnClickListener(view -> {
            if (!selected) {
                category = item;
                int offset = categoryScroll.getScrollY();
                refreshHero(true);
                refreshCategoryGrid();
                categoryScroll.post(() -> categoryScroll.scrollTo(0, offset));
            }
        });
        pressScale(cell, .93f);
        return cell;
    }

    private Set<String> customCategoryNames() {
        return new TreeSet<>(host.getPreferences(Activity.MODE_PRIVATE)
                .getStringSet("editor-custom-categories-" + mode, java.util.Collections.emptySet()));
    }

    private View addCategoryCell() {
        LinearLayout cell = column();
        cell.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        Glyph icon = new Glyph("add", SECONDARY);
        GradientDrawable border = shape(PAPER, 48);
        border.setStroke(px(4), 0xffdadadd);
        icon.setBackground(border);
        cell.addView(icon, new LinearLayout.LayoutParams(px(151), px(151)));
        TextView name = text("自定义", 37, SECONDARY, false);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, px(58));
        size.topMargin = px(16);
        cell.addView(name, size);
        cell.setContentDescription("新增分类");
        cell.setOnClickListener(view -> createCategory());
        return cell;
    }

    private void createCategory() {
        EditText input = new EditText(host);
        input.setHint("分类名称");
        input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        pad(input, 48, 20, 48, 20);
        AlertDialog popup = new AlertDialog.Builder(host).setTitle("新增分类").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("完成", null).show();
        popup.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError("请输入分类名称");
                return;
            }
            boolean existingCategory = Arrays.stream(availableCategories()).anyMatch(item -> item.name.equals(name));
            if (!existingCategory) {
                try {
                    new CategoryCatalog(host).save(mode == INCOME, null, name, "other", 0xff818389, false);
                } catch (IllegalArgumentException error) {
                    input.setError(error.getMessage());
                    return;
                }
            }
            category = findCategory(name);
            popup.dismiss();
            refreshHero(true);
            refreshCategoryGrid();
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
        badge.setBackground(shape(category.color, 17));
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
                amountTerms.clear();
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

    private View detailRow() {
        LinearLayout group = row();
        detailGroup = group;
        pad(group, 41, 0, 41, 14);
        accountValue = detail("wallet", "", () -> selectAccount(false));
        dateValue = detail("calendar", "", this::pickDate);
        noteValue = new EditText(host);
        noteValue.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        noteValue.setSingleLine(true);
        noteValue.setTextColor(INK);
        noteValue.setHintTextColor(0xff7c7d81);
        noteValue.setHint("备注");
        noteValue.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(43));
        noteValue.setIncludeFontPadding(false);
        noteValue.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        noteValue.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        noteValue.setBackground(touch(WHITE, 70));
        String initialNote = repaymentDebt == null ? originalRemark : repaymentMemo;
        noteValue.setText(initialNote);
        noteValue.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Math.max(80, initialNote.length()))});
        noteValue.setSelectAllOnFocus(true);
        noteValue.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        noteValue.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            hideNoteInput();
            return true;
        });
        noteValue.setContentDescription("备注");
        pad(noteValue, 43, 0, 33, 0);
        dateValue.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        group.addView(accountValue);
        group.addView(dateValue);
        group.addView(noteValue);
        return group;
    }

    private LinearLayout.LayoutParams detailSize(int width, int margin) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, px(120), width);
        size.leftMargin = px(margin);
        return size;
    }

    private TextView detail(String icon, String value, Runnable action) {
        TextView widget = text(value, 43, INK, true);
        widget.setGravity(Gravity.CENTER);
        widget.setSingleLine(true);
        widget.setEllipsize(TextUtils.TruncateAt.END);
        widget.setAutoSizeTextTypeUniformWithConfiguration(px(24), px(43), 1, TypedValue.COMPLEX_UNIT_PX);
        pad(widget, 28, 0, 28, 0);
        if (icon != null) {
            Drawable image = new LineDrawable(icon, SECONDARY);
            image.setBounds(0, 0, px(53), px(53));
            widget.setCompoundDrawables(image, null, null, null);
            widget.setCompoundDrawablePadding(px(12));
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
        accountValue.setLayoutParams(detailSize(280, 0));
        dateValue.setLayoutParams(detailSize(mode == TRANSFER ? 372 : !relative.isEmpty() ? 371 : 435,
                mode == TRANSFER ? 0 : 23));
        noteValue.setLayoutParams(detailSize(mode == TRANSFER ? 602 : !relative.isEmpty() ? 300 : 236, 23));
        detailGroup.requestLayout();
        accountValue.setText(title);
        accountValue.setContentDescription(linked ? "账户 " + title : title);
        Drawable mark = linked ? WalletArtwork.accountIcon(host, findAccount(accountId), title) : new LineDrawable("wallet", INK);
        mark.setBounds(0, 0, px(61), px(61));
        accountValue.setCompoundDrawables(mark, null, null, null);
        dateValue.setText(timeDisplay);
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
        Dialog prompt = new Dialog(host);
        LinearLayout panel = column();
        panel.setBackground(shape(WHITE, 86));
        panel.setClipToOutline(true);
        pad(panel, 36, 30, 36, 22);
        View handle = new View(host);
        handle.setBackground(shape(0xffdddddf, 7));
        LinearLayout.LayoutParams handleSize = new LinearLayout.LayoutParams(px(108), px(12));
        handleSize.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(handle, handleSize);
        String header = repaymentDebt != null ? "从哪个账户还"
                : mode != TRANSFER ? "账户" : destination ? "转入账户" : "转出账户";
        TextView title = text(header, 50, INK, true);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(-1, px(143)));
        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout menu = column();
        scroll.addView(menu, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        for (Ledger.Account account : accounts) {
            boolean selection = account.id == (destination ? destinationId : accountId);
            LinearLayout item = row();
            pad(item, 36, 0, 42, 0);
            item.setBackground(touch(selection ? 0xfff0f0f3 : WHITE, 54));
            TextView icon = mark(account, account.name, 96);
            item.addView(icon, new LinearLayout.LayoutParams(px(96), px(96)));
            TextView name = text(account.name, 48, INK, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameSize = new LinearLayout.LayoutParams(0, -2, 1);
            nameSize.leftMargin = px(35);
            item.addView(name, nameSize);
            TextView value = text(balanceText(account.id), 40, SECONDARY, true);
            item.addView(value);
            Glyph check = new Glyph("check", 0xff0863de);
            check.setVisibility(selection ? View.VISIBLE : View.INVISIBLE);
            LinearLayout.LayoutParams checkSize = new LinearLayout.LayoutParams(px(68), px(72));
            checkSize.leftMargin = px(10);
            item.addView(check, checkSize);
            item.setSelected(selection);
            item.setContentDescription(account.name + " " + balanceText(account.id));
            item.setOnClickListener(view -> {
                if (destination) destinationId = account.id;
                else {
                    accountId = account.id;
                    rememberAccount();
                }
                refreshDetails();
                refreshAmount();
                if (mode == TRANSFER) {
                    if (repaymentDebt == null) categoryName.setText(transferTitle());
                    refreshCategoryGrid();
                }
                prompt.dismiss();
            });
            LinearLayout.LayoutParams itemSize = new LinearLayout.LayoutParams(-1, px(168));
            itemSize.bottomMargin = px(18);
            menu.addView(item, itemSize);
        }
        showPopup(prompt, panel, 1020, Math.min(1260, 218 + accounts.size() * 186), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 30);
    }

    private void pickDate() {
        if (existing != null && existing.rule != 0) return;
        new DateSheet().open();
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

    private void showPopup(Dialog popup, View panel, int width, int height, int gravity, int offset) {
        popup.requestWindowFeature(Window.FEATURE_NO_TITLE);
        popup.setContentView(panel);
        popup.setCanceledOnTouchOutside(true);
        Window window = popup.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.34f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        popup.show();
        if (window != null) {
            window.setLayout(px(width), Math.min(px(height), host.getWindow().getDecorView().getHeight() - px(144)));
            window.setGravity(gravity);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.y = px(offset);
            window.setAttributes(attrs);
        }
    }

    private final class DateSheet {
        private final Dialog popup = new Dialog(host);
        private final int background = 0xffe8e7ef;
        private final int accent = 0xff0a63e0;
        private final int inputErrorColor = 0xffba1a1a;
        private final DateTimeFormatter dateLabel = DateTimeFormatter.ofPattern("M月d日EEE", Locale.SIMPLIFIED_CHINESE);
        private final DateTimeFormatter inputFormat = DateTimeFormatter.ofPattern("uuuu/M/d", Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT);
        private final LinearLayout panel = column();
        private final LinearLayout controls = row();
        private final LinearLayout calendar = column();
        private final TextView heading = text("", 100, SECONDARY, false);
        private final ScrollView days = new ScrollView(host);
        private final GridView years = new GridView(host);
        private final View yearHeaderLine = dateDivider();
        private final View yearFooterLine = dateDivider();
        private final View yearFooterGap = new View(host);
        private final LocalDate firstDate = LocalDate.of(date.getYear() - 5, 1, 1);
        private final LocalDate dateLimit = LocalDate.now().plusYears(1);
        private final LocalDate lastDate = date.isAfter(dateLimit) ? date : dateLimit;
        private final int firstYear = firstDate.getYear();
        private final int lastYear = lastDate.getYear();
        private LocalDate picked = date;
        private YearMonth month = YearMonth.from(date);
        private boolean yearMode;
        private EditText input;
        private TextView floatingLabel, inputError;

        void open() {
            preparePanel(panel);
            panel.addView(dateHeader(heading, false), new LinearLayout.LayoutParams(-1, px(357)));
            panel.addView(dateDivider(), new LinearLayout.LayoutParams(-1, px(3)));
            panel.addView(controls, new LinearLayout.LayoutParams(-1, px(155)));
            panel.addView(yearHeaderLine, new LinearLayout.LayoutParams(-1, px(3)));
            FrameLayout body = new FrameLayout(host);
            days.setVerticalScrollBarEnabled(false);
            days.setOverScrollMode(View.OVER_SCROLL_NEVER);
            days.addView(calendar, new ScrollView.LayoutParams(-1, -2));
            body.addView(days, new FrameLayout.LayoutParams(-1, -1));
            body.addView(years, new FrameLayout.LayoutParams(-1, -1));
            panel.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
            panel.addView(yearFooterLine, new LinearLayout.LayoutParams(-1, px(3)));
            panel.addView(yearFooterGap, new LinearLayout.LayoutParams(-1, px(41)));
            panel.addView(dateActions(this::confirmDate), new LinearLayout.LayoutParams(-1, px(161)));
            prepareYears();
            update();
            showPopup(popup, panel, 984, 1704, Gravity.CENTER, 0);
        }

        private void preparePanel(LinearLayout content) {
            content.setBackground(shape(background, 84));
            content.setClipToOutline(true);
        }

        private LinearLayout dateHeader(TextView dateHeading, boolean textMode) {
            LinearLayout top = column();
            pad(top, 72, 41, 62, 0);
            TextView label = text("记到哪天", 42, SECONDARY, false);
            label.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(label, new LinearLayout.LayoutParams(-1, px(73)));
            LinearLayout summary = row();
            dateHeading.setSingleLine(true);
            dateHeading.setTextScaleX(.92f);
            dateHeading.setAutoSizeTextTypeUniformWithConfiguration(px(59), px(100), 1, TypedValue.COMPLEX_UNIT_PX);
            summary.addView(dateHeading, new LinearLayout.LayoutParams(0, -2, 1));
            Glyph toggle = new Glyph(textMode ? "calendar" : "edit", SECONDARY);
            float iconScale = textMode ? 1.55f : 1.42f;
            toggle.setScaleX(iconScale);
            toggle.setScaleY(iconScale);
            if (textMode) toggle.setTranslationY(px(5));
            toggle.setContentDescription(textMode ? "切换到日历" : "输入日期");
            toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            toggle.setOnClickListener(view -> { if (textMode) showCalendar(); else typeDate(); });
            summary.addView(toggle, new LinearLayout.LayoutParams(px(92), px(100)));
            LinearLayout.LayoutParams summarySize = new LinearLayout.LayoutParams(-1, px(153));
            summarySize.topMargin = px(54);
            top.addView(summary, summarySize);
            return top;
        }

        private View dateDivider() {
            View divider = new View(host);
            divider.setBackgroundColor(0xffd5d4db);
            return divider;
        }

        private void confirmDate() {
            popup.dismiss();
            updateDateAndTime(picked);
        }

        private LinearLayout dateActions(Runnable confirmed) {
            LinearLayout actions = row();
            actions.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            pad(actions, 20, 0, 48, 0);
            actions.addView(dateAction("取消", popup::dismiss), new LinearLayout.LayoutParams(px(285), px(125)));
            actions.addView(dateAction("确定", confirmed), new LinearLayout.LayoutParams(px(145), px(125)));
            return actions;
        }

        private TextView dateAction(String text, Runnable action) {
            TextView button = text(text, 43, accent, false);
            button.setGravity(Gravity.CENTER);
            button.setBackground(touch(background, 50));
            button.setOnClickListener(view -> action.run());
            return button;
        }

        private void update() {
            heading.setText(picked.format(dateLabel));
            controls.removeAllViews();
            pad(controls, 36, 0, 36, 0);
            controls.setBackgroundColor(yearMode ? 0xffe2e2e9 : background);
            controls.getLayoutParams().height = px(yearMode ? 177 : 155);
            controls.requestLayout();
            String caret = yearMode ? "  ▴" : "  ▾";
            TextView caption = text(month.getYear() + "年" + month.getMonthValue() + "月" + caret, 45, SECONDARY, false);
            pad(caption, 36, 0, 0, 0);
            caption.setGravity(Gravity.CENTER_VERTICAL);
            if (yearMode) caption.setTranslationY(-px(12));
            caption.setOnClickListener(view -> {
                yearMode = !yearMode;
                update();
            });
            controls.addView(caption, new LinearLayout.LayoutParams(0, -1, 1));
            int visible = yearMode ? View.VISIBLE : View.GONE;
            years.setVisibility(visible);
            yearHeaderLine.setVisibility(visible);
            yearFooterLine.setVisibility(visible);
            yearFooterGap.setVisibility(visible);
            days.setVisibility(yearMode ? View.GONE : View.VISIBLE);
            if (yearMode) {
                ((BaseAdapter) years.getAdapter()).notifyDataSetChanged();
                int row = (month.getYear() - firstYear + 5) / 3;
                if (row > 3) years.setSelection((row - 3) * 3);
                return;
            }
            controls.addView(monthArrow(false), new LinearLayout.LayoutParams(px(145), -1));
            controls.addView(monthArrow(true), new LinearLayout.LayoutParams(px(145), -1));
            calendar.removeAllViews();
            pad(calendar, 36, 0, 36, 0);
            showDays();
            days.scrollTo(0, 0);
        }

        private void showDays() {
            LinearLayout weekdays = row();
            for (String name : new String[]{"一", "二", "三", "四", "五", "六", "日"}) {
                TextView label = text(name, 47, INK, false);
                label.setGravity(Gravity.CENTER);
                weekdays.addView(label, new LinearLayout.LayoutParams(0, px(145), 1));
            }
            calendar.addView(weekdays);
            int leading = month.atDay(1).getDayOfWeek().getValue() - 1;
            for (int first = 1 - leading; first <= month.lengthOfMonth(); first += 7) {
                LinearLayout week = row();
                for (int day = first; day < first + 7; day++) {
                    FrameLayout cell = new FrameLayout(host);
                    if (day > 0 && day <= month.lengthOfMonth()) {
                        LocalDate date = month.atDay(day);
                        boolean allowed = allowedDate(date);
                        boolean selected = date.equals(picked);
                        int tint = selected ? WHITE : allowed ? INK : 0xffacadba;
                        TextView number = text(Integer.toString(day), 50, tint, false);
                        number.setGravity(Gravity.CENTER);
                        if (selected) {
                            GradientDrawable border = shape(accent, 53);
                            border.setStroke(px(3), WHITE);
                            number.setBackground(border);
                        } else {
                            number.setBackground(touch(background, 53));
                        }
                        number.setSelected(selected);
                        number.setEnabled(allowed);
                        number.setContentDescription(date.getMonthValue() + "月" + day + "日");
                        if (allowed) {
                            number.setOnClickListener(view -> {
                                picked = date;
                                update();
                            });
                        }
                        cell.addView(number, new FrameLayout.LayoutParams(px(106), px(106), Gravity.CENTER));
                    }
                    week.addView(cell, new LinearLayout.LayoutParams(0, px(145), 1));
                }
                calendar.addView(week);
            }
        }

        private TextView monthArrow(boolean next) {
            YearMonth edge = YearMonth.from(next ? lastDate : firstDate);
            boolean enabled = !month.equals(edge);
            TextView button = text(next ? "›" : "‹", 75, enabled ? SECONDARY : 0xffacadba, false);
            button.setGravity(Gravity.CENTER);
            button.setTranslationX(px(24));
            button.setContentDescription(next ? "下个月" : "上个月");
            button.setEnabled(enabled);
            button.setOnClickListener(view -> {
                month = month.plusMonths(next ? 1 : -1);
                update();
            });
            return button;
        }

        private void prepareYears() {
            int leadingYear = firstYear - 5;
            years.setNumColumns(3);
            years.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            years.setVerticalScrollBarEnabled(false);
            years.setOverScrollMode(View.OVER_SCROLL_NEVER);
            years.setSelector(new ColorDrawable(Color.TRANSPARENT));
            pad(years, 36, 24, 36, 0);
            years.setAdapter(new BaseAdapter() {
                @Override public int getCount() { return lastYear + 7 - leadingYear; }
                @Override public Integer getItem(int index) { return leadingYear + index; }
                @Override public long getItemId(int index) { return getItem(index); }
                @Override public boolean areAllItemsEnabled() { return false; }
                @Override public boolean isEnabled(int index) { return allowedYear(getItem(index)); }

                @Override public View getView(int index, View recycled, ViewGroup parent) {
                    FrameLayout item = (FrameLayout) recycled;
                    if (item == null) {
                        item = new FrameLayout(host);
                        item.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, px(156)));
                        TextView label = text("", 50, SECONDARY, false);
                        label.setGravity(Gravity.CENTER);
                        item.addView(label, new FrameLayout.LayoutParams(px(214), px(106), Gravity.CENTER));
                    }
                    int year = getItem(index);
                    boolean enabled = allowedYear(year);
                    boolean active = year == picked.getYear();
                    TextView label = (TextView) item.getChildAt(0);
                    label.setText(year + "年");
                    label.setTextColor(active ? WHITE : enabled ? SECONDARY : 0xffacadba);
                    label.setEnabled(enabled);
                    label.setSelected(active);
                    item.setContentDescription(year + "年");
                    item.setSelected(active);
                    GradientDrawable fill = shape(active ? accent : background, 53);
                    if (active) fill.setStroke(px(3), WHITE);
                    label.setBackground(fill);
                    return item;
                }
            });
            years.setOnItemClickListener((grid, view, index, itemId) -> {
                int year = leadingYear + index;
                if (!allowedYear(year)) return;
                YearMonth selectedMonth = month.withYear(year);
                LocalDate next = selectedMonth.atDay(Math.min(picked.getDayOfMonth(), selectedMonth.lengthOfMonth()));
                picked = next.isAfter(lastDate) ? lastDate : next;
                month = YearMonth.from(picked);
                yearMode = false;
                update();
            });
        }

        private boolean allowedYear(int year) {
            return year >= firstYear && year <= lastYear;
        }

        private boolean allowedDate(LocalDate value) {
            return !value.isBefore(firstDate) && !value.isAfter(lastDate);
        }

        private void typeDate() {
            LinearLayout content = column();
            preparePanel(content);
            content.addView(dateHeader(text(picked.format(dateLabel), 100, SECONDARY, false), true),
                    new LinearLayout.LayoutParams(-1, px(357)));
            content.addView(dateDivider(), new LinearLayout.LayoutParams(-1, px(3)));
            FrameLayout inputBox = new FrameLayout(host);
            input = new EditText(host);
            input.setText(picked.format(DateTimeFormatter.ofPattern("uuuu/MM/dd", Locale.ROOT)));
            input.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
            input.setSingleLine(true);
            input.setTextColor(INK);
            input.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(50));
            input.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            input.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            input.setIncludeFontPadding(false);
            input.setHighlightColor(0x550a63e0);
            input.setContentDescription("输入日期");
            input.setSelectAllOnFocus(true);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            pad(input, 48, 0, 48, 0);
            inputBox.addView(input, inputLocation(64, 164, 72, 72));
            floatingLabel = text("输入日期", 36, accent, false);
            floatingLabel.setGravity(Gravity.CENTER_VERTICAL);
            floatingLabel.setBackgroundColor(background);
            floatingLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            pad(floatingLabel, 13, 0, 13, 0);
            inputBox.addView(floatingLabel, inputLocation(42, 44, 108, 0));
            inputError = text("", 36, inputErrorColor, false);
            inputError.setGravity(Gravity.CENTER_VERTICAL);
            inputError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            inputBox.addView(inputError, inputLocation(208, 54, 120, 72));
            content.addView(inputBox, new LinearLayout.LayoutParams(-1, px(289)));
            content.addView(dateActions(this::confirmTypedDate), new LinearLayout.LayoutParams(-1, px(161)));
            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                    if (inputError.length() > 0) showInputError("");
                }
                @Override public void afterTextChanged(Editable value) { }
            });
            input.setOnEditorActionListener((field, action, event) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                confirmTypedDate();
                return true;
            });
            showInputError("");
            changeContent(content, 810);
            input.requestFocus();
            input.selectAll();
        }

        private FrameLayout.LayoutParams inputLocation(int top, int height, int left, int right) {
            FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(right == 0 ? -2 : -1, px(height));
            size.topMargin = px(top);
            size.leftMargin = px(left);
            size.rightMargin = px(right);
            return size;
        }

        private void showInputError(String error) {
            boolean invalid = !error.isEmpty();
            int tint = invalid ? inputErrorColor : accent;
            int top = invalid ? 34 : 64;
            GradientDrawable outline = shape(background, 12);
            outline.setStroke(px(6), tint);
            input.setBackground(outline);
            pad(input, 48, 0, 48, 0);
            input.setLayoutParams(inputLocation(top, 164, 72, 72));
            floatingLabel.setTextColor(tint);
            floatingLabel.setLayoutParams(inputLocation(top - 22, 44, 108, 0));
            inputError.setText(error);
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                GradientDrawable cursor = shape(tint, 0);
                cursor.setSize(px(5), px(69));
                input.setTextCursorDrawable(cursor);
            }
        }

        private LocalDate typedDate() {
            try {
                return LocalDate.parse(input.getText().toString().trim(), inputFormat);
            } catch (DateTimeParseException wrongDate) {
                return null;
            }
        }

        private void confirmTypedDate() {
            LocalDate typed = typedDate();
            if (typed == null) {
                showInputError("格式无效。");
            } else if (!allowedDate(typed)) {
                showInputError("超出范围。");
            } else {
                picked = typed;
                hideDateKeyboard();
                confirmDate();
            }
        }

        private void showCalendar() {
            LocalDate typed = typedDate();
            if (typed != null && allowedDate(typed)) {
                picked = typed;
                month = YearMonth.from(typed);
            }
            hideDateKeyboard();
            yearMode = false;
            changeContent(panel, 1704);
            update();
        }

        private void hideDateKeyboard() {
            InputMethodManager manager = host.getSystemService(InputMethodManager.class);
            if (manager != null) manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }

        private void changeContent(LinearLayout content, int height) {
            Window window = popup.getWindow();
            if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            popup.setContentView(content);
            if (window != null) window.setLayout(px(984),
                    Math.min(px(height), host.getWindow().getDecorView().getHeight() - px(144)));
        }
    }

    private void hideNoteInput() {
        InputMethodManager input = host.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(noteValue.getWindowToken(), 0);
        noteValue.clearFocus();
    }

    private void editTransferNote() {
        EditText input = new EditText(host);
        String note = noteValue.getText().toString();
        input.setText(note);
        input.setHint("写点什么");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        input.setSelection(input.length());
        pad(input, 50, 30, 50, 30);
        AlertDialog prompt = new AlertDialog.Builder(host).setTitle("备注").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("完成", (popup, index) -> {
                    String edited = input.getText().toString();
                    if (!edited.equals(note)) noteValue.setText(edited.trim());
                }).create();
        input.requestFocus();
        Window window = prompt.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        prompt.show();
    }

    private LinearLayout keypad() {
        LinearLayout pad = column();
        pad(pad, 40, 0, 40, 35);
        String[][] keys = {{"1", "2", "3", "退格"}, {"4", "5", "6", "+"}, {"7", "8", "9", "−"}, {".", "0", "再记", "完成"}};
        for (int row = 0; row < keys.length; row++) {
            LinearLayout line = row();
            for (int col = 0; col < keys[row].length; col++) {
                String key = keys[row][col];
                View value = key(key, col == 3 || row == 3 && col == 2);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, px(139), 1);
                size.leftMargin = col == 0 ? 0 : px(21);
                line.addView(value, size);
            }
            LinearLayout.LayoutParams height = new LinearLayout.LayoutParams(-1, -2);
            height.topMargin = row == 0 ? 0 : px(20);
            pad.addView(line, height);
        }
        return pad;
    }

    private View key(String name, boolean operation) {
        boolean done = name.equals("完成");
        View button;
        if (name.equals("退格") || name.equals("+") || name.equals("−")) {
            button = new Glyph(name.equals("退格") ? "backspace" : name.equals("+") ? "add" : "minus", INK);
            button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            button.setContentDescription(name.equals("+") ? "加" : name.equals("−") ? "减" : "退格");
        } else {
            int size = name.equals("再记") || done ? 50 : 72;
            TextView label = text(name, size, done ? WHITE : INK, true);
            label.setGravity(Gravity.CENTER);
            if (name.equals(".")) label.setContentDescription("小数点");
            button = label;
        }
        button.setBackground(touch(done ? INK : operation ? KEY_GREY : WHITE, 49));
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
                } else if (!amountTerms.isEmpty()) {
                    amount = amountTerms.remove(amountTerms.size() - 1).operand;
                }
                break;
            case "+":
            case "−":
                int sign = key.equals("+") ? 1 : -1;
                if (amount.isEmpty()) {
                    if (!amountTerms.isEmpty()) amountTerms.get(amountTerms.size() - 1).sign = sign;
                } else {
                    long next = result();
                    if (Math.abs(next) > 99_999_999_999L) {
                        Toast.makeText(host, "金额超出范围", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    amountTerms.add(new AmountTerm(amount, next, sign));
                    amount = "";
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
        String number = amount.endsWith(".") ? amount.substring(0, amount.length() - 1) : amount;
        long typed = number.isEmpty() || number.equals("-") ? 0 : Ledger.parseCents(number);
        if (amountTerms.isEmpty()) return typed;
        AmountTerm previous = amountTerms.get(amountTerms.size() - 1);
        return previous.total + previous.sign * typed;
    }

    private void refreshAmount() {
        boolean calculating = !amountTerms.isEmpty();
        long total = calculating ? result() : 0;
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
        StringBuilder expression = new StringBuilder();
        for (AmountTerm term : amountTerms) expression.append(term.operand).append(term.sign > 0 ? " + " : " − ");
        expressionValue.setText(calculating ? expression.append(amount).toString().trim() : "");
        if (repaymentEquivalent != null) {
            String debtCurrency = repaymentDebt.currency;
            repaymentEquivalent.setText(currency.equals(debtCurrency) || !paymentRates.hasRate(currency)
                    || !paymentRates.hasRate(debtCurrency)
                    ? "" : "≈ " + ExchangeRates.format(paymentRates.convert(calculating ? total : result(), currency, debtCurrency), debtCurrency));
            FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) repaymentEquivalent.getLayoutParams();
            int top = px(calculating ? 667 : 636);
            if (position.topMargin != top) {
                position.topMargin = top;
                repaymentEquivalent.setLayoutParams(position);
            }
        }
    }

    private static final class AmountTerm {
        final String operand;
        final long total;
        int sign;

        AmountTerm(String operand, long total, int sign) {
            this.operand = operand;
            this.total = total;
            this.sign = sign;
        }
    }

    private String repaymentLabel(String value) {
        int dot = value.indexOf('.');
        String integer = dot < 0 ? value : value.substring(0, dot);
        String fraction = dot < 0 ? "" : value.substring(dot + 1);
        return NumberFormat.getIntegerInstance(Locale.US).format(Long.parseLong(integer)) + "."
                + (fraction + "00").substring(0, 2);
    }

    private void save(boolean again) {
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
                long signed = mode == INCOME ? cents : -cents;
                long savedAccount = accountId == 0 ? Ledger.UNASSIGNED_ACCOUNT : accountId;
                String savedCategory = existing != null && category.name.equals(existing.displayCategory()) ? existing.category : category.name;
                String storedNote = existing != null && existing.id != 0 && note.equals(originalRemark)
                        ? existing.note : ReferenceAssets.merchantNote(merchant, note);
                if (storedNote.length() > BACKUP_NOTE_LIMIT) {
                    int end = Math.min(note.length(), BACKUP_NOTE_LIMIT);
                    if (end < note.length() && Character.isHighSurrogate(note.charAt(end - 1))) end--;
                    storedNote = note.substring(0, end);
                }
                onSave.save(new Ledger.Entry(existing == null ? 0 : existing.id, signed,
                        savedAccount, existing == null ? 0 : existing.rule, date, savedCategory,
                        storedNote, time, 0, signed, amountCurrency(), signed), merchant, note);
            }
            rememberAccount();
            boolean keepOpen = again && (existing == null || existing.id == 0)
                    && (repaymentDebt == null || repaymentRemaining > 0);
            if (keepOpen) {
                amount = "";
                amountTerms.clear();
                noteValue.setText("");
                refreshAccountsAfterSave();
                refreshAmount();
            } else {
                dialog.dismiss();
            }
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
        }
    }

    private void showSaveNotice(String kind, long cents, boolean keepOpen) {
        Window window = keepOpen ? dialog.getWindow() : host.getWindow();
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
        new AlertDialog.Builder(host).setTitle("删除这笔流水？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (confirm, index) -> {
                    onDelete.run();
                    dialog.dismiss();
                }).show();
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

    private void pressScale(View view, float pressed) {
        view.setOnTouchListener((target, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                target.animate().scaleX(pressed).scaleY(pressed).setDuration(105).start();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                target.animate().scaleX(1f).scaleY(1f).setDuration(170).setInterpolator(new OvershootInterpolator(1.4f)).start();
            }
            return false;
        });
    }

    private final class Hero extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path receipt = new Path();
        private int top, bottom;
        private ValueAnimator colors;

        Hero() {
            super(host);
            setWillNotDraw(false);
        }

        void updateColors(int newTop, int newBottom, boolean animate) {
            if (colors != null) colors.cancel();
            if (!animate) {
                top = newTop;
                bottom = newBottom;
                invalidate();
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
                top = (int) evaluator.evaluate(progress, start, newTop);
                bottom = (int) evaluator.evaluate(progress, finish, newBottom);
                invalidate();
                segment.invalidate();
            });
            colors.start();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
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
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (getHeight() == 0) return;
            paint.setShader(new LinearGradient(0, 0, 0, getHeight(), top, bottom, Shader.TileMode.CLAMP));
            canvas.drawPath(receipt, paint);
            paint.setShader(null);
        }
    }

    private final class ModeGlass extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final RectF selection = new RectF();
        private final TextView[] choices = new TextView[3];
        private float pointerDown, position = mode;
        private boolean dragged;
        private ValueAnimator slide;

        ModeGlass() {
            super(host);
            setWillNotDraw(false);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            pad(this, 12, 0, 12, 0);
            String[] names = {"支出", "收入", "转账"};
            for (int index = 0; index < names.length; index++) {
                final int destination = index;
                TextView choice = text(names[index], 45, Color.WHITE, true);
                choice.setGravity(Gravity.CENTER);
                choice.setOnClickListener(view -> switchMode(destination));
                choices[index] = choice;
                addView(choice, new LayoutParams(0, -1, 1));
            }
            updateLabels(mode);
        }

        void moveTo(int next) {
            if (slide != null) slide.cancel();
            slide = ValueAnimator.ofFloat(position, next);
            slide.setDuration(285);
            slide.setInterpolator(new OvershootInterpolator(1.07f));
            slide.addUpdateListener(animator -> {
                position = (float) animator.getAnimatedValue();
                updateLabels(Math.round(position));
                invalidate();
            });
            slide.start();
        }

        private void updateLabels(int selected) {
            for (int index = 0; index < choices.length; index++) {
                choices[index].setTextColor(index == selected ? INK : Color.WHITE);
                choices[index].setSelected(index == selected);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            bounds.set(px(1), px(1), getWidth() - px(1), getHeight() - px(1));
            drawGlass(canvas, bounds, paint, dragged ? .35f : .27f);
            float step = (getWidth() - px(24)) / 3f;
            float left = px(12) + position * step;
            paint.setShader(new RadialGradient(left + step / 2, bounds.top + px(8), px(144),
                    new int[]{dragged ? 0x48ffffff : 0x2affffff, 0x00ffffff}, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(bounds, bounds.height() / 2, bounds.height() / 2, paint);
            paint.setShader(null);
            float inset = dragged ? px(7) : px(12);
            selection.set(left, inset, left + step, getHeight() - inset);
            paint.setColor(WHITE);
            canvas.drawRoundRect(selection, selection.height() / 2f, selection.height() / 2f, paint);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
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

        @Override
        public boolean onTouchEvent(MotionEvent event) {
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
            } else {
                updateLabels(Math.round(position));
                invalidate();
            }
            return true;
        }
    }

    private final class GlassButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final String symbol;

        GlassButton(String symbol) {
            super(host);
            this.symbol = symbol;
            setClickable(true);
            pressScale(this, .92f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            bounds.set(px(1), px(1), getWidth() - px(1), getHeight() - px(1));
            drawGlass(canvas, bounds, paint, .33f);
            float size = px(60);
            drawGlyph(canvas, symbol, paint, Color.WHITE, (getWidth() - size) / 2, (getHeight() - size) / 2, size);
        }
    }

    private void drawGlass(Canvas canvas, RectF bounds, Paint paint, float translucent) {
        float radius = bounds.height() / 2;
        paint.setStyle(Paint.Style.FILL);
        int colorA = glassTint(hero.top, translucent);
        int colorB = glassTint(hero.bottom, translucent * .66f);
        paint.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                colorA, colorB, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(bounds, radius, radius, paint);
        paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                new int[]{0xb4ffffff, 0x10ffeded, 0x00ffffff, 0x09ffeded, 0x8ffff6f3},
                new float[]{0, .075f, .22f, .93f, 1}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(bounds, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(px(3));
        paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, 0xeaffffff, 0x94ffdbe9, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(bounds, radius, radius, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private int glassTint(int base, float light) {
        float[] hsv = new float[3];
        Color.colorToHSV(base, hsv);
        hsv[1] *= .89f;
        hsv[2] = Math.min(1f, hsv[2] + light * .55f);
        return Color.HSVToColor(hsv);
    }

    private final class Glyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF logoBounds = new RectF();
        private final Path logoClip = new Path();
        private final int color;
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
                int inset = px(9);
                logoBounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
                logoClip.rewind();
                logoClip.addRoundRect(logoBounds, px(24), px(24), Path.Direction.CW);
                canvas.save();
                canvas.clipPath(logoClip);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(logo, null, logoBounds, paint);
                canvas.restore();
                return;
            }
            float width = Math.min(getWidth(), getHeight()) * .51f;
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
