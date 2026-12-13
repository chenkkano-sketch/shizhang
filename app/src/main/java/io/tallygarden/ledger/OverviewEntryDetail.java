package io.tallygarden.ledger;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Full receipt reached when opening a day-sheet row. */
final class OverviewEntryDetail {
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff66676c;
    private static final int RED = 0xffed342c;
    private static final int[] CARD_REPAYMENT = {0xff362d70, 0xff5043a2, 0xff8d81d5, 0xff9f94de};
    private static final int[] DARK_CARD_REPAYMENT = {0xff241c49, 0xff382d6c, 0xff514391, 0xff312853};
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface AMOUNT = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("M月d日 EEE HH:mm", Locale.CHINA);
    private static final DateTimeFormatter FULL_WHEN = DateTimeFormatter.ofPattern("yyyy年M月d日 EEE HH:mm", Locale.CHINA);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);
    private static final DateTimeFormatter WEEK_DATE = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final PathInterpolator OPEN = new PathInterpolator(.24f, .24f, .31f, 1f);
    private static final PathInterpolator CLOSE = new PathInterpolator(.29f, .20f, .60f, 1f);
    private static final PathInterpolator OVERVIEW_RETURN = new PathInterpolator(.33f, .89f, .155f, .944f);
    private static final int OVERVIEW_RETURN_MILLIS = 360;
    private static final int RECENT_OPEN_MILLIS = 360;
    private static final int DAY_OPEN_MILLIS = 350;

    private final Activity host;
    private Ledger.Entry entry;
    private Ledger.Occurrence occurrence;
    private final Supplier<List<Ledger.Entry>> entries;
    private final List<Ledger.Account> accounts;
    private final List<Ledger.Rule> rules;
    private final Dialog dialog;
    private BillActions billActions;
    private final boolean dark;
    private boolean cool;
    private int[] defaultPalette;
    private BiFunction<Ledger.Entry, JSONObject, int[]> receiptPalette;
    private final float unit, density;
    private final ExchangeRates rates;
    private final String baseCurrency;
    private JSONObject originalTransactions;
    private final Supplier<JSONObject> receiptSource;
    private final int paper;
    private int tile, fieldMuted;
    private List<Ledger.Entry> loadedEntries;
    private Ledger.Entry transferSource, transferTarget;
    private Ledger.Entry postedEntry;
    private Ledger.Rule linkedRule;
    private DebtPages.Debt repaymentDebt;
    private long repaymentAmount;
    private Runnable openDebt;
    private List<BookExtras.DebtPayment> repayments;
    private LocalDate nextBillDate;
    private String title, category, account, amount, fieldAmount, date, description, chipText, merchant, remark;
    private boolean income, creditRepayment;
    private Runnable primaryAction, editAction, removeAction;
    private View billStatusNotice;
    private Consumer<Ledger.Entry> openRelated;
    private Consumer<Ledger.Entry> openBill;
    private PageBackdrop backdrop;
    private boolean regularReceipt, categoryBackdrop;
    private FrameLayout content;
    private View receiptScenery, paperLight;
    private ScrollView scroll;
    private LinearLayout column;
    private final List<View> receiptForeground = new ArrayList<>();
    private Ticket receiptTicket;
    private TextView receiptChip;
    private int receiptChipTextColor;
    private float receiptForegroundAlpha = 1f;
    private int extraTop;
    private boolean exiting;
    private ValueAnimator opening;
    private OpeningSource openingSource;
    private ValueAnimator returning;
    private View movingOverview, overviewReveal;
    private FrameLayout dayOverviewScenery;
    private float overviewBeforeMotion, overviewOffset;
    private int overviewRevealWidth;

    enum OpeningSource { DEFAULT, DAY_SHEET, RECENT }

    static void show(Activity host, Ledger.Entry entry, Supplier<List<Ledger.Entry>> entries,
                     List<Ledger.Account> accounts, List<Ledger.Rule> rules, JSONObject originalTransactions,
                     Supplier<JSONObject> receiptSource, BiFunction<Ledger.Entry, JSONObject, int[]> palette,
                     Consumer<Ledger.Entry> repeat, Consumer<Ledger.Entry> edit, Consumer<Ledger.Entry> delete,
                     Consumer<Ledger.Entry> related, Consumer<Ledger.Entry> openBill, OpeningSource source) {
        OverviewEntryDetail detail = new OverviewEntryDetail(host, entry, null, entries, accounts, rules,
                originalTransactions, receiptSource, palette.apply(entry, originalTransactions));
        detail.receiptPalette = palette;
        detail.primaryAction = () -> repeat.accept(detail.entry);
        detail.editAction = () -> edit.accept(detail.entry);
        detail.removeAction = () -> delete.accept(detail.entry);
        detail.openRelated = related;
        detail.openBill = openBill;
        detail.show(source);
    }

    interface BillActions {
        void post(Ledger.Occurrence occurrence);
        void undo(Ledger.Occurrence occurrence, Ledger.Entry entry);
        void edit(Ledger.Rule rule);
        BillState changeStatus(Ledger.Rule rule, Ledger.Rule.Status status);
        BillState history(Ledger.Entry entry);
    }

    static final class BillState {
        final Ledger.Occurrence occurrence;
        final Ledger.Entry posted;
        final LocalDate upcoming;

        BillState(Ledger.Occurrence occurrence, Ledger.Entry posted, LocalDate upcoming) {
            this.occurrence = occurrence;
            this.posted = posted;
            this.upcoming = upcoming;
        }
    }

    static void showDebtPayment(Activity host, Ledger.Entry entry, DebtPages.Debt debt, long debtAmount,
                                Supplier<List<Ledger.Entry>> entries, List<Ledger.Account> accounts,
                                Runnable repeat, Runnable edit, Runnable delete, Runnable openDebt,
                                Consumer<Ledger.Entry> related, List<BookExtras.DebtPayment> history) {
        int[] palette = DebtPages.detailPalette(debt);
        if (ThemeColors.dark(host)) palette = PageBackdrop.DARK_HOUSING_RECEIPT;
        OverviewEntryDetail detail = new OverviewEntryDetail(host, entry, null, entries, accounts, null,
                null, null, palette);
        detail.repaymentDebt = debt;
        detail.repaymentAmount = debtAmount;
        detail.repayments = history;
        detail.primaryAction = () -> detail.finish(repeat);
        detail.editAction = () -> detail.finish(edit);
        detail.removeAction = delete;
        detail.openDebt = openDebt;
        detail.openRelated = related;
        detail.show(OpeningSource.DEFAULT);
    }

    static void showBill(Activity host, BillState state, Supplier<List<Ledger.Entry>> entries,
                         List<Ledger.Account> accounts, int[] palette, BillActions actions) {
        OverviewEntryDetail detail = new OverviewEntryDetail(host, null, state.occurrence, entries, accounts,
                null, null, null, palette);
        detail.postedEntry = state.posted;
        detail.nextBillDate = state.upcoming;
        detail.billActions = actions;
        detail.editAction = () -> actions.edit(detail.occurrence.rule);
        detail.show(OpeningSource.DEFAULT);
    }

    private OverviewEntryDetail(Activity host, Ledger.Entry entry, Ledger.Occurrence occurrence,
                                Supplier<List<Ledger.Entry>> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules,
                                JSONObject originalTransactions, Supplier<JSONObject> receiptSource, int[] palette) {
        this.host = host;
        this.entry = entry;
        this.occurrence = occurrence;
        this.entries = entries;
        this.accounts = accounts;
        this.rules = rules;
        this.originalTransactions = originalTransactions;
        this.receiptSource = receiptSource;
        defaultPalette = palette;
        dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar) {
            @Override public void cancel() {
                close();
            }

            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                if (hasFocus && entry != null) refreshEntry();
            }
        };
        density = host.getResources().getDisplayMetrics().density;
        unit = ReceiptRow.unit(host);
        dark = ThemeColors.dark(host);
        paper = dark ? 0xff17171b : 0xfff2f2f5;
        rates = new ExchangeRates(host);
        String requestedCurrency = ThemeColors.settings(host).getString("base_currency", "CNY");
        baseCurrency = rates.hasRate(requestedCurrency) ? requestedCurrency : "CNY";
    }

    private void prepare() {
        transferSource = null;
        transferTarget = null;
        linkedRule = null;
        creditRepayment = false;
        boolean anonymous = false;
        long accountId;
        if (occurrence == null) {
            if (repaymentDebt != null) {
                prepareRepayment();
                return;
            }
            if (entry.transfer != 0) {
                prepareTransfer();
                return;
            }
            category = entry.categoryPath();
            ReceiptPresentation presentation = ReceiptPresentation.from(host, entry, originalTransactions);
            merchant = presentation.merchant;
            remark = presentation.remark;
            title = presentation.title;
            if (entry.rule != 0) {
                for (Ledger.Rule rule : rules) {
                    if (rule.id == entry.rule) {
                        linkedRule = rule;
                        break;
                    }
                }
            }
            income = entry.nativeCents > 0;
            anonymous = entry.rule == 0 && entry.appName.isEmpty() && merchant.isEmpty() && title.equals(category);
            String subtitle = category;
            if (anonymous) subtitle = income ? "收入" : "支出";
            prepareAmount(entry.nativeCents, entry.currency, entry.cents, subtitle);
            date = entry.date.atTime(entry.time).format(WHEN).replace("星期", "周");
            accountId = entry.account;
        } else {
            Ledger.Rule rule = occurrence.rule;
            category = rule.category;
            title = rule.name;
            income = rule.nativeCents > 0;
            if (postedEntry == null) {
                prepareAmount(rule.nativeCents, rule.currency, rule.cents, income ? "待入账" : "待扣");
            } else {
                prepareAmount(postedEntry.nativeCents, postedEntry.currency, postedEntry.cents, income ? "已收" : "已扣");
            }
            date = occurrence.date.format(WEEK_DATE).replace("星期", "周");
            accountId = rule.account;
        }
        account = accountName(accountId);
        if (occurrence == null) {
            String prefix = entry.rule != 0 ? "周期账单" : category;
            if (anonymous && income) prefix = "收入 · " + prefix;
            chipText = prefix + " · " + account;
        } else {
            Ledger.Rule rule = occurrence.rule;
            LocalDate upcoming = postedEntry == null ? occurrence.date : nextBillDate;
            if (rule.status == Ledger.Rule.Status.PAUSED) chipText = "已暂停";
            else if (rule.status == Ledger.Rule.Status.CANCELLED) {
                chipText = rule.endDate == null ? "已取消" : "已取消 · " + rule.endDate.format(SHORT_DATE)
                        + (income ? "起不再入账" : "起不再扣款");
            } else if (upcoming == null) chipText = income ? "已收" : "已扣";
            else {
                long days = ChronoUnit.DAYS.between(LocalDate.now(), upcoming);
                String distance = days == 0 ? "今天" : Math.abs(days) + (days > 0 ? " 天后" : " 天前");
                chipText = (income ? "下次入账 " : "下次扣款 ") + upcoming.format(SHORT_DATE) + " · " + distance;
            }
        }
    }

    private void prepareRepayment() {
        income = false;
        category = "还款";
        title = "还款 · " + repaymentDebt.name;
        merchant = "";
        remark = entry.note == null ? "" : entry.note;
        for (BookExtras.DebtPayment payment : repayments) {
            if (payment.entry != null && payment.entry.id == entry.id) {
                remark = payment.note;
                break;
            }
        }
        date = entry.date.atTime(entry.time).format(WHEN).replace("星期", "周");
        description = accountName(entry.account) + " → " + repaymentDebt.name;
        chipText = "还款 · " + description;
        fieldAmount = amount = repaymentAmount > 0 ? money(repaymentAmount, repaymentDebt.currency)
                : money(entry.nativeCents, entry.currency);
    }

    private String accountName(long id) {
        if (id == Ledger.UNASSIGNED_ACCOUNT) return Ledger.UNASSIGNED_ACCOUNT_NAME;
        Ledger.Account item = findAccount(id);
        return item == null ? "账户" : item.name;
    }

    private Ledger.Account findAccount(long id) {
        for (Ledger.Account item : accounts) if (item.id == id) return item;
        return null;
    }

    private void prepareTransfer() {
        for (Ledger.Entry item : loadedEntries) {
            if (item.transfer != entry.transfer) continue;
            if (item.nativeCents < 0 || item.cents < 0) transferSource = item;
            else transferTarget = item;
        }
        Ledger.Entry source = transferSource == null ? entry : transferSource;
        creditRepayment = isCreditRepayment(source, transferTarget, accounts, originalTransactions);
        category = title = creditRepayment ? "还款" : "转账";
        income = false;
        merchant = "";
        remark = ReceiptPresentation.from(host, source, originalTransactions).remark;
        date = source.date.atTime(source.time).format(WHEN).replace("星期", "周");
        if (transferSource != null && transferTarget != null) {
            chipText = accountName(transferSource.account) + " → " + accountName(transferTarget.account);
        } else chipText = title + " · " + accountName(source.account);
        prepareAmount(source.nativeCents, source.currency, source.cents, chipText);
        if (!creditRepayment) description = chipText;
    }

    static boolean isCreditRepayment(Ledger.Entry source, Ledger.Entry target, List<Ledger.Account> accounts,
                                     JSONObject originalTransactions) {
        if (source == null || target == null || source.transfer == 0 || source.transfer != target.transfer
                || source.id == target.id || source.nativeCents >= 0 || target.nativeCents < 0) return false;
        JSONObject saved = originalTransactions == null ? null : originalTransactions.optJSONObject(Long.toString(source.id));
        JSONObject raw = saved == null ? null : saved.optJSONObject("raw");
        if (raw != null && !raw.isNull("debtId") && !raw.optString("debtId").isEmpty()) return false;
        if (Ledger.marksRepayment(source) || Ledger.marksRepayment(target)) return true;
        if (raw == null || !"repay".equals(raw.optString("category"))) return false;
        if (target.account == Ledger.UNASSIGNED_ACCOUNT) return true;
        for (Ledger.Account account : accounts) if (account.id == target.account) return account.isCredit();
        return false;
    }

    private void prepareAmount(long nativeCents, String currency, long recordedCny, String sameCurrencyDescription) {
        String nativeAmount = money(nativeCents, currency);
        if (baseCurrency.equals(currency)) {
            amount = fieldAmount = nativeAmount;
            description = sameCurrencyDescription;
        } else {
            amount = converted(rates.exactCny(nativeCents, currency, recordedCny));
            fieldAmount = nativeAmount + "  ≈ " + amount;
            description = nativeAmount;
        }
    }

    private void applyPalette() {
        cool = Color.blue(defaultPalette[0]) > Color.red(defaultPalette[0]) + 9;
        if (regularReceipt) {
            // Let the receipt gradient show through while keeping text legible as the panel scrolls.
            int tint = dark ? OverviewPalette.shade(defaultPalette[0], 24, 42)
                    : OverviewPalette.shade(defaultPalette[0], 209, 248);
            tile = 0xcc000000 | (tint & 0x00ffffff);
            fieldMuted = dark ? 0xffc3c3cc : 0xff43444b;
            categoryBackdrop = ReceiptPresentation.from(host, entry, originalTransactions).categoryBackdropColor(host, entry) != 0;
            backdrop.setCategoryReceiptCurve(categoryBackdrop);
        } else {
            tile = dark ? 0xff242429 : 0xfffefefe;
            fieldMuted = MUTED;
        }
    }

    private void show(OpeningSource source) {
        openingSource = source;
        regularReceipt = occurrence == null && repaymentDebt == null && entry.transfer == 0;
        scroll = regularReceipt ? new ReceiptScrollView() : new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        FrameLayout root = new FrameLayout(host);
        content = root;
        FrameLayout scenery = new FrameLayout(host);
        if (!regularReceipt) scenery.setBackgroundColor(paper);
        backdrop = new PageBackdrop(host, defaultPalette);
        applyPalette();
        scenery.addView(backdrop, new FrameLayout.LayoutParams(-1, regularReceipt ? -1 : px(584)));
        root.addView(scenery, new FrameLayout.LayoutParams(-1, -1));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        loadedEntries = entries.get();
        populate();

        dialog.setOwnerActivity(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | (dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController bars = window.getInsetsController();
                if (bars != null) bars.setSystemBarsAppearance(dark ? 0
                                : WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            extraTop = Math.max(0, top - px(24));
            column.getChildAt(0).getLayoutParams().height = px(80) + extraTop;
            if (!regularReceipt) backdrop.getLayoutParams().height = px(584) + extraTop;
            column.setPadding(left, 0, right, px(regularReceipt ? 22 : 9) + bottom);
            column.requestLayout();
            return insets;
        });
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        receiptScenery = scenery;
        paperLight = animate && regularReceipt ? new View(host) : null;
        if (paperLight != null) {
            GradientDrawable light = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{paper, paper, paper & 0x00ffffff});
            paperLight.setBackground(light);
            paperLight.setAlpha(0f);
            paperLight.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(paperLight, 1, new FrameLayout.LayoutParams(-1, -1));
        }
        if (animate) {
            scenery.setAlpha(0f);
            scroll.setAlpha(0f);
            scroll.setTranslationX(px(regularReceipt ? 30 : 34));
        }
        dialog.setOnDismissListener(popup -> {
            stopOpening();
            stopOverviewReturn();
        });
        if (source == OpeningSource.RECENT && regularReceipt) {
            dialog.setOnKeyListener((popup, key, event) -> {
                if (key != KeyEvent.KEYCODE_BACK) return false;
                // Focus may enter the receipt after the Back key's down event.
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) close();
                return true;
            });
        }
        dialog.show();
        if (window != null) window.setLayout(-1, -1);
        root.requestApplyInsets();
        if (animate) {
            int overviewWidth = overviewWidth();
            boolean fromDaySheet = source == OpeningSource.DAY_SHEET;
            boolean overviewMotion = regularReceipt && (fromDaySheet || source == OpeningSource.RECENT)
                    && prepareOverviewMotion(overviewWidth / 3f, fromDaySheet);
            int overviewMillis = fromDaySheet ? DAY_OPEN_MILLIS : RECENT_OPEN_MILLIS;
            opening = ValueAnimator.ofFloat(0f, 1f);
            opening.setDuration(overviewMotion ? receiptDuration(host, overviewMillis) : regularReceipt ? 664 : 640);
            opening.setInterpolator(new LinearInterpolator());
            opening.addUpdateListener(frame -> {
                float elapsed = (float) frame.getAnimatedValue();
                if (overviewMotion) {
                    float milliseconds = elapsed * overviewMillis;
                    float departure = Math.min(1f, milliseconds / 112f);
                    placeOverview(overviewWidth / 3f * departure * departure * departure);
                    if (fromDaySheet) openDayOverview(milliseconds, elapsed);
                    else openRecentOverview(milliseconds);
                    return;
                }
                float slide = 1f - Math.max(0f, (elapsed - .075f) / .925f);
                if (paperLight == null) {
                    float uncovered = 1f - Math.max(0f, (elapsed - .11f) / .89f);
                    scenery.setAlpha(1f - uncovered * uncovered * uncovered);
                    scroll.setAlpha(1f - slide);
                    scroll.setTranslationX(px(34) * slide * slide);
                    return;
                }
                if (source == OpeningSource.DAY_SHEET) {
                    openFromDaySheet(elapsed, slide);
                    return;
                }
                float sceneryProgress = Math.min(1f, Math.max(0f, (elapsed - .10f) / .62f));
                float uncovered = 1f - sceneryProgress;
                scenery.setAlpha(1f - uncovered * uncovered * uncovered);
                if (source == OpeningSource.RECENT) {
                    openFromRecent(elapsed);
                    return;
                }

                // Light passes over the receipt backdrop as the previous page gives way.
                float washIn = Math.min(1f, Math.max(0f, (elapsed - .12f) / .23f));
                float washOut = Math.min(1f, Math.max(0f, (elapsed - .34f) / .61f));
                paperLight.setAlpha(.72f * washIn * washIn * (3f - 2f * washIn) * (1f - washOut));

                float face = Math.max(0f, (elapsed - .11f) / .89f);
                scroll.setAlpha((float) Math.pow(face, 1.21));
                scroll.setTranslationX(px(30) * slide * slide);
            });
            if (overviewMotion) {
                if (fromDaySheet) prepareDayOverviewScenery();
                else paperLight.setBackgroundColor(paper);
                opening.addListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        opening = null;
                        resetOverviewMotion();
                    }
                });
            }
            opening.start();
        }
    }

    private void openFromDaySheet(float elapsed, float slide) {
        float scenery = Math.min(1f, Math.max(0f, (elapsed - .12f) / .64f));
        receiptScenery.setAlpha(scenery * scenery);

        // Preserve the descending list beneath the receipt as the paper-toned light clears.
        float unlit = 1f - Math.min(1f, elapsed / .44f);
        float washOut = Math.min(1f, Math.max(0f, (elapsed - .44f) / .51f));
        paperLight.setAlpha(.51f * (1f - unlit * unlit * unlit) * (1f - washOut));

        float face = Math.min(1f, Math.max(0f, (elapsed - .07f) / .90f));
        scroll.setAlpha((float) Math.pow(face, 1.1));
        scroll.setTranslationX(px(30) * slide * slide);
    }

    private void openDayOverview(float milliseconds, float elapsed) {
        float scenery = Math.min(1f, Math.max(0f, (elapsed - .12f) / .64f));
        receiptScenery.setAlpha(scenery * scenery);
        dayOverviewScenery.setAlpha(Math.min(1f, Math.max(0f, (milliseconds - 68f) / 48f)));

        float lightIn = Math.min(1f, milliseconds / 85f);
        float lightOut = Math.min(1f, Math.max(0f, (milliseconds - 165f) / 168f));
        paperLight.setAlpha(.60f * (1f - (float) Math.pow(1f - lightIn, 1.45)) * (1f - lightOut));

        // The new paper becomes opaque while the print is still fading in.
        float surface = Math.min(1f, Math.max(0f, (milliseconds - 19f) / 158f));
        float ink = Math.min(1f, Math.max(0f, (milliseconds - 17f) / 291f));
        placeReceiptFace(surface, ink);
        float slide = 1f - Math.max(0f, (elapsed - .10f) / .90f);
        scroll.setTranslationX(px(34) * slide * slide);
    }

    private void placeReceiptFace(float surface, float ink) {
        float opacity = Math.max(surface, ink);
        scroll.setAlpha(opacity);
        float foreground = opacity > 0f ? ink / opacity : 0f;
        if (foreground == receiptForegroundAlpha) return;
        receiptForegroundAlpha = foreground;
        for (View view : receiptForeground) view.setAlpha(foreground);
        receiptTicket.invalidate();
        int textAlpha = Math.round(Color.alpha(receiptChipTextColor) * foreground);
        receiptChip.setTextColor((receiptChipTextColor & 0x00ffffff) | (textAlpha << 24));
    }

    private void addReceiptForeground(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) receiptForeground.add(group.getChildAt(i));
    }

    private void openFromRecent(float elapsed) {
        // The uncovered receipt uses the paper flash immediately on entering from the overview.
        float lightIn = Math.min(1f, elapsed / .16f);
        float lightOut = Math.min(1f, Math.max(0f, (elapsed - .16f) / .63f));
        paperLight.setAlpha(.70f * lightIn * (2f - lightIn) * (1f - lightOut));

        float face = Math.min(1f, elapsed / .89f);
        float slide = 1f - Math.min(1f, elapsed / .90f);
        scroll.setAlpha((float) Math.pow(face, 1.04));
        scroll.setTranslationX(px(30) * slide * slide);
    }

    private void openRecentOverview(float milliseconds) {
        float backdropIn = Math.min(1f, Math.max(0f, (milliseconds - 34f) / 180f));
        float hidden = 1f - backdropIn;
        receiptScenery.setAlpha(1f - hidden * hidden * hidden);
        float lightIn = Math.min(1f, milliseconds / 78f);
        float lightOut = Math.min(1f, Math.max(0f, (milliseconds - 107f) / 227f));
        paperLight.setAlpha(.76f * lightIn * (1f - lightOut));

        float surface = Math.min(1f, Math.max(0f, (milliseconds - 16f) / 81f));
        float inkIn = Math.min(1f, Math.max(0f, (milliseconds - 52f) / 296f));
        float ink = 1f - (float) Math.pow(1f - inkIn, 1.38);
        placeReceiptFace(surface, ink);
        float slide = 1f - Math.min(1f, milliseconds / 330f);
        scroll.setTranslationX(px(30) * slide * slide);
    }

    private void stopOpening() {
        if (opening == null) return;
        opening.removeAllListeners();
        opening.cancel();
        opening = null;
        resetOverviewMotion();
    }

    private void close() {
        if (exiting) return;
        exiting = true;
        float openingOffset = overviewOffset;
        stopOpening();
        if (content == null || !ValueAnimator.areAnimatorsEnabled()) {
            dialog.dismiss();
            return;
        }
        if (paperLight != null) {
            if (!returnToOverview(openingOffset)) returnReceipt();
            return;
        }
        content.animate().cancel();
        content.animate().alpha(0).translationX(px(15)).setDuration(235).setInterpolator(CLOSE)
                .withEndAction(dialog::dismiss).start();
    }

    private boolean returnToOverview(float openingOffset) {
        if (openingSource != OpeningSource.DAY_SHEET && openingSource != OpeningSource.RECENT) return false;
        int width = content.getWidth();
        if (width <= 0) return false;
        float startingScenery = receiptScenery.getAlpha();
        float startingFace = scroll.getAlpha();
        float startingLight = paperLight.getAlpha();
        float visible = Math.max(startingScenery, startingFace);
        if (visible + startingLight <= .03f) {
            dialog.dismiss();
            return true;
        }

        float overviewTravel = openingOffset > 0f ? openingOffset : width * visible / 3f;
        if (!prepareOverviewMotion(overviewTravel, openingSource == OpeningSource.DAY_SHEET && openingOffset > 0f)) {
            return false;
        }
        placeOverview(overviewTravel);
        View wash = new View(host);
        wash.setBackgroundColor(paper);
        wash.setAlpha(0f);
        content.addView(wash, content.indexOfChild(scroll), new FrameLayout.LayoutParams(-1, -1));

        float startingX = scroll.getTranslationX();
        returning = ValueAnimator.ofFloat(0f, OVERVIEW_RETURN_MILLIS);
        returning.setDuration(receiptDuration(host, OVERVIEW_RETURN_MILLIS));
        returning.setInterpolator(new LinearInterpolator());
        returning.addUpdateListener(frame -> {
            float elapsed = (float) frame.getAnimatedValue();
            placeOverview(overviewTravel * (1f - OVERVIEW_RETURN.getInterpolation(elapsed / OVERVIEW_RETURN_MILLIS)));

            float flight = Math.min(1f, elapsed / 108f);
            float departure = 1f - flight;
            float receiptOffset = width * .30f * flight * flight * flight;
            receiptScenery.setTranslationX(receiptOffset);
            receiptScenery.setAlpha(startingScenery * departure);
            scroll.setTranslationX(startingX + receiptOffset);
            scroll.setAlpha(startingFace * departure);
            paperLight.setAlpha(startingLight * departure);

            wash.setAlpha(Math.min(1f, visible + startingLight) * overviewWash(elapsed));
        });
        returning.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                returning = null;
                dialog.dismiss();
            }
        });
        returning.start();
        return true;
    }

    private int overviewWidth() {
        ViewGroup activityContent = host.findViewById(android.R.id.content);
        return activityContent == null ? 0 : activityContent.getWidth();
    }

    private boolean prepareOverviewMotion(float travel, boolean beneathDaySheet) {
        ViewGroup activityContent = host.findViewById(android.R.id.content);
        if (activityContent == null || activityContent.getChildCount() != 1 || travel <= 0f) return false;
        if (beneathDaySheet && !(activityContent instanceof FrameLayout)) return false;
        movingOverview = activityContent.getChildAt(0);
        overviewBeforeMotion = movingOverview.getTranslationX();
        overviewRevealWidth = (int) Math.ceil(travel);
        overviewReveal = new View(host);
        overviewReveal.setBackgroundColor(dark ? paper : Color.WHITE);
        overviewReveal.setPivotX(overviewRevealWidth);
        overviewReveal.setScaleX(0f);
        overviewReveal.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // The overview's revealed edge sits beneath the independent list while it drops away.
        FrameLayout revealParent = beneathDaySheet ? (FrameLayout) activityContent : content;
        revealParent.addView(overviewReveal, 0, new FrameLayout.LayoutParams(overviewRevealWidth, -1, Gravity.RIGHT));
        return true;
    }

    private void placeOverview(float offset) {
        overviewOffset = offset;
        movingOverview.setTranslationX(overviewBeforeMotion - offset);
        overviewReveal.setScaleX(offset / overviewRevealWidth);
    }

    private void prepareDayOverviewScenery() {
        FrameLayout activityContent = (FrameLayout) overviewReveal.getParent();
        dayOverviewScenery = new FrameLayout(host);
        dayOverviewScenery.setAlpha(0f);
        dayOverviewScenery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        PageBackdrop surface = new PageBackdrop(host, defaultPalette);
        surface.setCategoryReceiptCurve(categoryBackdrop);
        dayOverviewScenery.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        activityContent.addView(dayOverviewScenery, new FrameLayout.LayoutParams(-1, -1));
    }

    private void resetOverviewMotion() {
        if (movingOverview == null) return;
        movingOverview.setTranslationX(overviewBeforeMotion);
        if (overviewReveal.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) overviewReveal.getParent();
            parent.removeView(overviewReveal);
            if (dayOverviewScenery != null) parent.removeView(dayOverviewScenery);
        }
        movingOverview = null;
        overviewReveal = null;
        dayOverviewScenery = null;
        overviewOffset = 0f;
    }

    private static float overviewWash(float elapsed) {
        float paperIn = Math.min(1f, elapsed / 108f);
        float paperOut = Math.max(0f, Math.min(1f, (elapsed - 115f) / 224f));
        return .68f * paperIn * (1f - paperOut);
    }

    static int receiptDuration(Activity host, int milliseconds) {
        float scale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : Settings.Global.getFloat(host.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return Math.round(milliseconds / Math.max(.1f, scale));
    }

    private void stopOverviewReturn() {
        if (returning != null) {
            returning.removeAllListeners();
            returning.cancel();
            returning = null;
        }
        resetOverviewMotion();
    }

    private void returnReceipt() {
        float startingScenery = receiptScenery.getAlpha();
        float startingLight = paperLight.getAlpha();
        float startingFace = scroll.getAlpha();
        float startingX = scroll.getTranslationX();
        ValueAnimator returnMotion = ValueAnimator.ofFloat(0f, 1f).setDuration(660);
        returnMotion.setInterpolator(new LinearInterpolator());
        returnMotion.addUpdateListener(frame -> {
            float elapsed = (float) frame.getAnimatedValue();
            float retreat = Math.min(1f, elapsed / .19f);
            float slide = Math.min(1f, elapsed / .15f);
            scroll.setAlpha(startingFace * (1f - retreat * retreat));
            scroll.setTranslationX(startingX + px(62) * slide * slide * slide);

            float sceneryFade = Math.min(1f, elapsed / .17f);
            receiptScenery.setAlpha(startingScenery * (1f - sceneryFade));

            // The paper wash peaks as the receipt leaves, then clears over the previous page.
            float lightIn = Math.min(1f, elapsed / .13f);
            float lightOut = Math.min(1f, Math.max(0f, (elapsed - .16f) / .78f));
            float wash = .66f * lightIn * (float) Math.sqrt(lightIn);
            paperLight.setAlpha((startingLight + (1f - startingLight) * wash) * (1f - lightOut));
        });
        returnMotion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                dialog.dismiss();
            }
        });
        returnMotion.start();
    }

    private void populate() {
        boolean wasCreditRepayment = creditRepayment;
        prepare();
        if (wasCreditRepayment != creditRepayment) {
            backdrop.apply(creditRepayment ? (dark ? DARK_CARD_REPAYMENT : CARD_REPAYMENT) : defaultPalette);
        }
        receiptForeground.clear();
        receiptForegroundAlpha = 1f;
        column.removeAllViews();
        FrameLayout header = new FrameLayout(host);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        GlassSurface back = glass(backdrop, "back", "返回", this::close);
        GlassSurface editButton = glass(backdrop, "edit", "编辑", editAction);
        FrameLayout.LayoutParams backSize = new FrameLayout.LayoutParams(px(46), px(46), Gravity.START | Gravity.BOTTOM);
        backSize.leftMargin = px(16);
        header.addView(back, backSize);
        FrameLayout.LayoutParams editSize = new FrameLayout.LayoutParams(px(46), px(46), Gravity.END | Gravity.BOTTOM);
        editSize.rightMargin = px(16);
        header.addView(editButton, editSize);
        column.addView(header, new LinearLayout.LayoutParams(-1, px(80) + extraTop));
        receiptForeground.add(header);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            if (y < header.getHeight()) {
                back.refreshBackdrop();
                editButton.refreshBackdrop();
            }
        });

        FrameLayout ticketArea = new FrameLayout(host);
        TicketShadow shadow = new TicketShadow();
        ticketArea.addView(shadow, new FrameLayout.LayoutParams(px(270), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        receiptForeground.add(shadow);
        receiptTicket = new Ticket();
        ticketArea.addView(receiptTicket,
                new FrameLayout.LayoutParams(px(200), px(306), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        addReceiptForeground(receiptTicket);
        LinearLayout.LayoutParams ticketSize = new LinearLayout.LayoutParams(-1, px(342));
        ticketSize.topMargin = px(20);
        column.addView(ticketArea, ticketSize);

        TextView chip = label(chipText, 15, INK, MEDIUM);
        receiptChip = chip;
        receiptChipTextColor = chip.getCurrentTextColor();
        chip.setPadding(px(15), 0, px(15), 0);
        chip.setMaxWidth(px(328));
        int chipColor = regularReceipt ? tile
                : repaymentDebt != null ? (dark ? 0xff263d3f : 0xffe7f9f9)
                : creditRepayment ? (dark ? 0xff372e55 : 0xffedebf7)
                : entry != null && entry.transfer != 0 ? (dark ? 0xff292d36 : 0xffeeeff3)
                : dark ? 0xff302a26 : cool ? 0xffecf5fa : 0xfff9f0e6;
        chip.setBackground(round(chipColor, 18));
        LinearLayout.LayoutParams chipSize = new LinearLayout.LayoutParams(-2, px(35));
        chipSize.gravity = Gravity.CENTER_HORIZONTAL;
        chipSize.topMargin = -px(20);
        column.addView(chip, chipSize);

        LinearLayout actions = new LinearLayout(host);
        actions.setClipChildren(false);
        actions.setClipToPadding(false);
        if (occurrence == null) {
            addAction(actions, "return", "再记一笔", INK, primaryAction);
            addAction(actions, "edit", "编辑", INK, editAction);
            addAction(actions, "trash", "删除", RED, this::confirmDelete);
        } else {
            if (postedEntry != null) {
                addAction(actions, "undo", income ? "撤销已收" : "撤销已扣", INK,
                        () -> finish(() -> billActions.undo(occurrence, postedEntry)));
            } else if (occurrence.rule.active) {
                addAction(actions, "mark", income ? "标记已收" : "标记已扣", INK,
                        () -> finish(() -> billActions.post(occurrence)));
            }
            if (occurrence.rule.active) {
                addAction(actions, "pause", "暂停", INK, () -> changeBillStatus(Ledger.Rule.Status.PAUSED));
                addAction(actions, "cancel", "取消账单", RED, this::confirmBillCancellation);
            } else {
                addAction(actions, "resume", "恢复", INK, () -> changeBillStatus(Ledger.Rule.Status.ACTIVE));
            }
        }
        addInset(column, actions, 22, 64);
        for (int i = 0; i < actions.getChildCount(); i++) addReceiptForeground((ViewGroup) actions.getChildAt(i));

        LinearLayout fields = detailPanel();
        fields.setPadding(px(16), px(3), px(16), px(3));
        if (occurrence == null) {
            addField(fields, "金额", fieldAmount);
            if (repaymentDebt != null) addRepaymentFields(fields);
            else if (entry.transfer != 0) addTransferFields(fields);
            else {
                addField(fields, "类型", income ? "收入" : "支出");
                addField(fields, "分类", category);
                if (!entry.appName.isEmpty()) addField(fields, "消费平台", entry.appName);
                if (!merchant.isEmpty()) addField(fields, "商家", ReferenceAssets.merchantTitle(host, merchant));
                addAccountField(fields, "账户", entry.account);
                addField(fields, "时间", entry.date.atTime(entry.time).format(FULL_WHEN).replace("星期", "周"));
                if (linkedRule != null) addLinkedBillField(fields);
            }
            if (!remark.isEmpty()) addField(fields, "备注", remark);
        } else {
            addRuleFields(fields);
        }
        addInset(column, fields, 16, -2);
        addReceiptForeground(fields);
        int historyStart = column.getChildCount();
        if (repaymentDebt != null) addRepaymentHistory();
        else if (occurrence != null) addBillHistory();
        else if (entry.transfer != 0) addTransferHistory();
        else if (!merchant.isEmpty() || !entry.appName.isEmpty()) addOrderHistory();
        for (int i = historyStart; i < column.getChildCount(); i++) receiptForeground.add(column.getChildAt(i));
    }

    private LinearLayout detailPanel() {
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable surface = round(tile, 25);
        if (regularReceipt) surface.setStroke(Math.max(1, px(.7f)), dark ? 0x23ffffff : 0x65ffffff);
        panel.setBackground(surface);
        panel.setElevation(px(regularReceipt ? 1 : 2));
        return panel;
    }

    private void changeBillStatus(Ledger.Rule.Status status) {
        BillState next = billActions.changeStatus(occurrence.rule, status);
        if (next == null) return;
        applyBillState(next);
        String action = status == Ledger.Rule.Status.ACTIVE ? "已恢复"
                : status == Ledger.Rule.Status.PAUSED ? "已暂停" : "已取消";
        String glyph = status == Ledger.Rule.Status.ACTIVE ? "success" : status == Ledger.Rule.Status.PAUSED ? "pause" : "cancel";
        showBillStatusNotice(action + " " + occurrence.rule.name, glyph);
    }

    private void applyBillState(BillState next) {
        if (next == null || !dialog.isShowing()) return;
        occurrence = next.occurrence;
        postedEntry = next.posted;
        nextBillDate = next.upcoming;
        loadedEntries = entries.get();
        int offset = scroll.getScrollY();
        populate();
        scroll.post(() -> scroll.scrollTo(0, offset));
    }

    private void confirmBillCancellation() {
        String message = "从今天起不再自动记账，已经记下的流水会保留。";
        Ledger.Rule rule = occurrence.rule;
        String service = ReferenceAssets.brandKey(host, rule.service);
        Ledger.Account method = findAccount(rule.account);
        if ("netflix".equals(service) && method != null && "appstore".equals(ReferenceAssets.brandKey(host, method.icon))) {
            message += "\n\n这里只会停止「" + host.getString(R.string.app_name) + "」内的记账。请前往 Netflix 或 App Store 退订。";
        }
        LedgerModal.confirm(host, LedgerModal.Mark.STOP, "取消这个周期账单？", message,
                "再想想", "取消账单", () -> changeBillStatus(Ledger.Rule.Status.CANCELLED));
    }

    private void showBillStatusNotice(String message, String glyph) {
        FrameLayout parent = dialog.findViewById(android.R.id.content);
        if (parent == null) return;
        if (billStatusNotice != null) parent.removeView(billStatusNotice);
        LinearLayout notice = new LinearLayout(host);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setBackground(round(dark ? tile : 0xfff7e4e4, 24));
        notice.setPadding(px(14), 0, px(17), 0);
        int tint = "success".equals(glyph) ? 0xff16833e : "cancel".equals(glyph) ? RED : MUTED;
        notice.addView(new Mark(glyph, ThemeColors.text(host, tint)), new LinearLayout.LayoutParams(px(23), px(23)));
        TextView caption = label(message, 15, INK, MEDIUM);
        caption.setMaxWidth(px(235));
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-2, -2);
        text.leftMargin = px(6);
        notice.addView(caption, text);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        WindowInsets insets = parent.getRootWindowInsets();
        int top = 0;
        if (insets != null) top = Build.VERSION.SDK_INT >= 30 ? insets.getInsets(WindowInsets.Type.statusBars()).top
                : insets.getSystemWindowInsetTop();
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-2, px(44), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        size.topMargin = top + px(8);
        parent.addView(notice, size);
        billStatusNotice = notice;
        notice.postDelayed(() -> parent.removeView(notice), 2600);
    }

    private void addRepaymentFields(LinearLayout fields) {
        addField(fields, "类型", "还款（不算支出）");
        addAccountField(fields, "从", entry.account);
        LinearLayout row = fieldRow(fields, "还给");
        TextView value = label(repaymentDebt.name + "  ›", 16, 0xff0966e9, MEDIUM);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(view -> finish(openDebt));
        addField(fields, "时间", entry.date.atTime(entry.time).format(FULL_WHEN).replace("星期", "周"));
    }

    private void addTransferFields(LinearLayout fields) {
        addField(fields, "类型", creditRepayment ? "还款（不算支出）" : "转账");
        if (transferSource != null) addAccountField(fields, "转出", transferSource.account);
        if (transferTarget != null) {
            addAccountField(fields, "转入", transferTarget.account);
            if (!creditRepayment) {
                String currency = transferTarget.currency;
                for (Ledger.Account item : accounts) if (item.id == transferTarget.account) currency = item.currency;
                addField(fields, "到账", money(transferTarget.accountCents, currency));
            }
        }
        Ledger.Entry source = transferSource == null ? entry : transferSource;
        addField(fields, "时间", source.date.atTime(source.time).format(FULL_WHEN).replace("星期", "周"));
    }

    private void addLinkedBillField(LinearLayout fields) {
        LinearLayout row = fieldRow(fields, "周期账单");
        TextView value = label(linkedRule.name + "  ›", 16, 0xff0966e9, MEDIUM);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(view -> openBill.accept(entry));
    }

    private void refreshEntry() {
        List<Ledger.Entry> current = entries.get();
        if (current == loadedEntries) return;
        loadedEntries = current;
        for (Ledger.Entry item : current) {
            if (item.id == entry.id) {
                entry = item;
                if (receiptSource != null) originalTransactions = receiptSource.get();
                if (regularReceipt) {
                    defaultPalette = receiptPalette.apply(entry, originalTransactions);
                    backdrop.apply(defaultPalette);
                    applyPalette();
                }
                int offset = scroll.getScrollY();
                populate();
                scroll.post(() -> scroll.scrollTo(0, offset));
                return;
            }
        }
        dialog.dismiss();
    }

    private void addRuleFields(LinearLayout fields) {
        Ledger.Rule rule = occurrence.rule;
        addField(fields, "类型", income ? "周期收入" : "周期支出");
        addField(fields, "金额", fieldAmount);
        String frequency;
        switch (rule.frequency) {
            case "WEEKLY": frequency = "每周"; break;
            case "QUARTERLY": frequency = "每季度"; break;
            case "SEMIANNUAL": frequency = "每半年"; break;
            case "YEARLY": frequency = "每年"; break;
            default: frequency = "每月"; break;
        }
        BigDecimal monthly = rates.exactCny(rule.nativeCents, rule.currency, rule.cents)
                .multiply(BigDecimal.valueOf(rule.paymentsPerYear())).divide(BigDecimal.valueOf(12), MathContext.DECIMAL128);
        addField(fields, "周期", frequency);
        addField(fields, "月均", converted(monthly));
        addAccountField(fields, income ? "收款方式" : "支付方式", rule.account);
        addField(fields, "分类", category);
        addField(fields, "开始于", rule.start.format(FULL_DATE));
        BigDecimal paid = BigDecimal.ZERO;
        int count = 0;
        for (Ledger.Entry item : loadedEntries) {
            if (item.rule == rule.id) {
                paid = paid.add(rates.exactCny(item.nativeCents, item.currency, item.cents));
                count++;
            }
        }
        addField(fields, income ? "累计已收" : "累计已付", converted(paid) + " · " + count + " 次");
        boolean auto = ThemeColors.settings(host).getBoolean(ReplicaSettings.AUTO_POST, true);
        addField(fields, "自动记账", auto ? "到期自动记一笔" : "手动记账");
        String reminder = rule.reminderDays < 0 ? "不提醒"
                : (rule.reminderDays == 0 ? "当天 " : "提前 " + rule.reminderDays + " 天 ") + LedgerReminders.timeLabel(host);
        addField(fields, "提醒", reminder);
        if (!rule.note.isEmpty()) addField(fields, "备注", rule.note);
    }

    private void addAccountField(LinearLayout fields, String name, long id) {
        LinearLayout row = fieldRow(fields, name);
        View space = new View(host);
        row.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        String title = accountName(id);
        TextView chip = label(title, 12.5f, fieldMuted, MEDIUM);
        chip.setPadding(px(3), 0, px(8), 0);
        chip.setCompoundDrawablePadding(px(4));
        Drawable icon = WalletArtwork.accountIcon(host, findAccount(id), title);
        icon.setBounds(0, 0, px(18), px(18));
        chip.setCompoundDrawables(icon, null, null, null);
        chip.setBackground(round(regularReceipt ? (dark ? 0x16ffffff : 0x10000000)
                : dark ? 0xff35353a : 0xffefeff0, 13));
        row.addView(chip, new LinearLayout.LayoutParams(-2, px(24)));
    }

    private void addOrderHistory() {
        boolean byPlatform = merchant.isEmpty();
        String name = byPlatform ? entry.appName : ReferenceAssets.merchantTitle(host, merchant);
        List<Ledger.Entry> orders = new ArrayList<>();
        // Pin this receipt, then keep the ledger's newest-first order.
        orders.add(entry);
        for (Ledger.Entry item : loadedEntries) {
            if (item.id == entry.id || item.transfer != 0) continue;
            String key = byPlatform ? item.appName
                    : ReferenceAssets.merchantTitle(host, ReceiptPresentation.from(host, item, originalTransactions).merchant);
            if (name.equalsIgnoreCase(key)) orders.add(item);
        }

        BigDecimal spent = BigDecimal.ZERO, received = BigDecimal.ZERO;
        for (Ledger.Entry item : orders) {
            BigDecimal value = rates.exactCny(item.nativeCents, item.currency, item.cents);
            if (value.signum() < 0) spent = spent.subtract(value);
            else received = received.add(value);
        }
        LinearLayout panel = detailPanel();
        panel.setPadding(px(8), px(16), px(8), px(8));
        LinearLayout heading = new LinearLayout(host);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(px(8), 0, px(8), 0);
        TextView title = label(byPlatform ? "同平台订单" : "同商家订单", 17, INK, BOLD);
        title.setContentDescription(title.getText() + " · " + name);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView count = label("共 " + orders.size() + " 笔", 13, fieldMuted, MEDIUM);
        count.setPadding(px(9), px(3), px(9), px(3));
        count.setBackground(round(dark ? 0x19ffffff : 0x0f000000, 12));
        heading.addView(count);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        String summary = spent.signum() > 0 ? "累计支出 " + converted(spent) : "";
        if (received.signum() > 0) summary += (summary.isEmpty() ? "" : "    ") + "累计收入 " + converted(received);
        TextView totals = label(summary, 13, fieldMuted, MEDIUM);
        totals.setMaxLines(Integer.MAX_VALUE);
        totals.setGravity(Gravity.START);
        totals.setPadding(px(8), px(5), px(8), px(12));
        panel.addView(totals, new LinearLayout.LayoutParams(-1, -2));
        addOrderRows(panel, orders, 0);
        addInset(column, panel, 16, -2);
    }

    private void addOrderRows(LinearLayout panel, List<Ledger.Entry> orders, int start) {
        // Avoid inflating the whole history when a merchant has hundreds of orders.
        int end = Math.min(orders.size(), start == 0 ? 4 : start + 10);
        for (int i = start; i < end; i++) {
            panel.addView(orderRow(orders.get(i)), new LinearLayout.LayoutParams(-1, -2));
        }
        if (end == orders.size()) return;
        TextView more = label("查看更多（剩余 " + (orders.size() - end) + " 笔）", 14, fieldMuted, MEDIUM);
        more.setBackground(orderRipple());
        more.setOnClickListener(view -> {
            panel.removeView(more);
            addOrderRows(panel, orders, end);
        });
        panel.addView(more, new LinearLayout.LayoutParams(-1, px(48)));
    }

    private RippleDrawable orderRipple() {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x23ffffff : 0x14000000), null, round(Color.WHITE, 16));
    }

    private View orderRow(Ledger.Entry item) {
        boolean current = item.id == entry.id;
        boolean credit = item.nativeCents > 0;
        ReceiptPresentation info = ReceiptPresentation.from(host, item, originalTransactions);
        String category = item.categoryPath();
        CategoryCatalog.Item style = new CategoryCatalog(host).forEntry(item);
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(8), px(10), px(8), px(10));
        ReceiptBadge badge = new ReceiptBadge(host, info.title, style == null ? "other" : style.icon,
                style == null ? 0xff75839b : style.color, unit * .45f, info.merchant, item, style);
        row.addView(badge, new LinearLayout.LayoutParams(px(36), px(36)));

        boolean byPlatform = merchant.isEmpty();
        String platform = item.appName.isEmpty() ? accountName(item.account) : item.appName;
        String detail = byPlatform ? info.merchant.isEmpty() ? category : ReferenceAssets.merchantTitle(host, info.merchant)
                : category + " · " + platform;
        String when = item.date.format(item.date.getYear() == LocalDate.now().getYear() ? SHORT_DATE : FULL_DATE)
                + " " + item.time.format(TIME);
        LinearLayout caption = new LinearLayout(host);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(px(10), 0, px(6), 0);
        TextView name = label(detail, 15, INK, MEDIUM);
        name.setAutoSizeTextTypeUniformWithConfiguration(px(12), px(15), 1, TypedValue.COMPLEX_UNIT_PX);
        name.setGravity(Gravity.START);
        caption.addView(name, new LinearLayout.LayoutParams(-1, px(21)));
        String subtitle = byPlatform && !info.merchant.isEmpty() ? when + " · " + category : when;
        TextView date = label(subtitle, 12, fieldMuted, Typeface.DEFAULT);
        date.setGravity(Gravity.START);
        date.setPadding(0, px(4), 0, 0);
        caption.addView(date, new LinearLayout.LayoutParams(-1, -2));
        row.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));

        String signed = (credit ? "+" : "−") + money(item.nativeCents, item.currency);
        TextView value = label(signed, 17, credit ? (dark ? 0xff75dbb4 : 0xff116341) : INK, AMOUNT);
        value.setMaxWidth(px(124));
        value.setAutoSizeTextTypeUniformWithConfiguration(px(11), px(17), 1, TypedValue.COMPLEX_UNIT_PX);
        row.addView(value, new LinearLayout.LayoutParams(-2, px(28)));
        TextView marker = label(current ? "本笔" : "›", current ? 11 : 22, fieldMuted, MEDIUM);
        marker.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(marker, new LinearLayout.LayoutParams(px(31), -2));
        if (current) {
            row.setBackground(round(dark ? 0x21ffffff : 0x12000000, 16));
        } else {
            row.setBackground(orderRipple());
            row.setOnClickListener(view -> openRelated.accept(item));
        }
        row.setContentDescription((current ? "本笔，" : "") + subtitle + "，" + detail + "，" + signed);
        return row;
    }

    private void addTransferHistory() {
        if (transferSource == null || transferTarget == null) return;
        List<Ledger.Entry> history = new ArrayList<>();
        Set<Long> incoming = new HashSet<>();
        for (Ledger.Entry item : loadedEntries) {
            if (item.transfer != 0 && item.account == transferTarget.account && item.nativeCents > 0) {
                incoming.add(item.transfer);
            }
        }
        for (Ledger.Entry item : loadedEntries) {
            if (item.account == transferSource.account && item.nativeCents < 0 && incoming.contains(item.transfer)) {
                history.add(item);
            }
        }
        if (history.isEmpty()) return;
        history.sort(Comparator.comparing((Ledger.Entry item) -> item.date)
                .thenComparing(item -> item.time).thenComparingLong(item -> item.id));
        BigDecimal total = BigDecimal.ZERO;
        int selected = 0;
        List<HistoryTicket> tickets = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            Ledger.Entry item = history.get(i);
            boolean current = item.id == transferSource.id;
            if (current) selected = i;
            BigDecimal value = rates.exactCny(item.nativeCents, item.currency, item.cents);
            total = total.add(value.abs());
            tickets.add(new HistoryTicket(item.date, item.time, converted(value), current, () -> openRelated.accept(item)));
        }
        appendHistory("同样的转账", history.size() + " 笔 · " + converted(total), tickets, selected);
    }

    private void addRepaymentHistory() {
        if (repayments.isEmpty()) return;
        long total = 0;
        boolean partial = false;
        int selected = 0;
        List<HistoryTicket> tickets = new ArrayList<>();
        for (int i = repayments.size() - 1; i >= 0; i--) {
            BookExtras.DebtPayment payment = repayments.get(i);
            Ledger.Entry row = payment.entry;
            boolean current = row != null && row.id == entry.id;
            if (current) selected = tickets.size();
            total += payment.amount;
            partial |= payment.amount == 0;
            String value = payment.amount > 0 ? money(payment.amount, repaymentDebt.currency)
                    : row == null ? "—" : money(row.nativeCents, row.currency);
            Runnable open = row == null ? null : () -> openRelated.accept(row);
            tickets.add(new HistoryTicket(payment.date, payment.time, value, current, open));
        }
        String totalLabel = money(total, repaymentDebt.currency) + (partial ? " +" : "");
        appendHistory("还" + repaymentDebt.name + "的记录", repayments.size() + " 笔 · " + totalLabel, tickets, selected);
    }

    private void addBillHistory() {
        List<Ledger.Entry> payments = new ArrayList<>();
        for (Ledger.Entry item : loadedEntries) if (item.rule == occurrence.rule.id) payments.add(item);
        if (payments.isEmpty()) return;
        payments.sort(Comparator.comparing((Ledger.Entry item) -> item.date)
                .thenComparing(item -> item.time).thenComparingLong(item -> item.id));
        List<HistoryTicket> tickets = new ArrayList<>();
        int selected = -1;
        for (Ledger.Entry payment : payments) {
            boolean current = postedEntry != null && payment.id == postedEntry.id;
            if (current) selected = tickets.size();
            tickets.add(new HistoryTicket(payment.date, payment.time, money(payment.nativeCents, payment.currency), current,
                    () -> applyBillState(billActions.history(payment)), true));
        }
        appendHistory(income ? "入账记录" : "扣款记录", "", tickets, selected);
    }

    private void appendHistory(String headingText, String summary, List<HistoryTicket> history, int selected) {
        LinearLayout heading = new LinearLayout(host);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(px(6), 0, px(6), 0);
        TextView title = label(headingText, 18, INK, BOLD);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView count = label(summary, 14, MUTED, Typeface.DEFAULT);
        heading.addView(count);
        addInset(column, heading, 23, 31);

        HorizontalScrollView scroller = new HorizontalScrollView(host);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setClipToPadding(false);
        scroller.setPadding(px(16), 0, px(16), px(4));
        LinearLayout cards = new LinearLayout(host);
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        for (int i = 0; i < history.size(); i++) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(px(104), px(128));
            if (i > 0) size.leftMargin = px(10);
            cards.addView(history.get(i), size);
        }
        scroller.addView(cards, new HorizontalScrollView.LayoutParams(-2, -2));
        LinearLayout.LayoutParams stripSize = new LinearLayout.LayoutParams(-1, px(133));
        stripSize.topMargin = px(7);
        column.addView(scroller, stripSize);
        int index = selected;
        scroller.post(() -> scroller.scrollTo(Math.max(0, (index + 1) * px(114) - scroller.getWidth() + px(23)), 0));
    }

    private String money(long cents, String currency) {
        String code = currency == null || currency.isEmpty() ? "CNY" : currency;
        String formatted = ExchangeRates.format(cents, code);
        return ThemeColors.mask(host, formatted.startsWith("−") ? formatted.substring(1) : formatted);
    }

    private String converted(BigDecimal cents) {
        return money(rates.displayCents(cents, baseCurrency), baseCurrency);
    }

    private void addAction(LinearLayout row, String glyph, String caption, int color, Runnable action) {
        LinearLayout button = new LinearLayout(host);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setBackground(round(tile, 21));
        button.setElevation(px(3.5f));
        if (Build.VERSION.SDK_INT >= 28) {
            button.setOutlineAmbientShadowColor(0x583d322f);
            button.setOutlineSpotShadowColor(0x743d322f);
        }
        TextView text = label(caption, 13, color, MEDIUM);
        button.addView(new Mark(glyph, ThemeColors.text(host, color)), new LinearLayout.LayoutParams(px(24), px(24)));
        LinearLayout.LayoutParams textSize = new LinearLayout.LayoutParams(-2, -2);
        textSize.topMargin = px(4);
        button.addView(text, textSize);
        button.setOnClickListener(view -> action.run());
        button.setContentDescription(caption);
        button.setOnTouchListener((view, event) -> {
            if (!ValueAnimator.areAnimatorsEnabled()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(.973f).scaleY(.973f).translationZ(-px(1)).setDuration(95).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).translationZ(0).setDuration(175).setInterpolator(OPEN).start();
                    break;
            }
            return false;
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) size.leftMargin = px(10);
        row.addView(button, size);
    }

    private void addField(LinearLayout fields, String label, String value) {
        LinearLayout row = fieldRow(fields, label);
        TextView content = label(value, 16, INK, MEDIUM);
        content.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        content.setMaxLines(Integer.MAX_VALUE);
        content.setEllipsize(null);
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private LinearLayout fieldRow(LinearLayout fields, String caption) {
        if (fields.getChildCount() > 0) {
            View divider = new View(host);
            divider.setBackgroundColor(dark ? 0x23ffffff : 0x18000000);
            fields.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, px(.65f))));
        }
        LinearLayout row = new LinearLayout(host);
        row.setMinimumHeight(px(52));
        row.setPadding(0, px(9), 0, px(9));
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(caption, 15, fieldMuted, Typeface.DEFAULT);
        title.setMaxLines(2);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.addView(title, new LinearLayout.LayoutParams(px(69), -2));
        fields.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void addInset(LinearLayout column, View view, int top, int height) {
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, height < 0 ? height : px(height));
        placement.setMargins(px(16), px(top), px(16), 0);
        column.addView(view, placement);
    }

    private GlassSurface glass(View backdrop, String glyph, String caption, Runnable click) {
        GlassSurface button = new GlassSurface(host, px(23) / density);
        button.setTint(repaymentDebt != null ? (dark ? 0x46438488 : 0x438adde0)
                : creditRepayment ? (dark ? 0x526f63a7 : 0x6cb6aaff)
                : cool ? (dark ? 0x464b7c97 : 0x438ac9e6) : (dark ? 0x467e633e : 0x43e5bf98));
        button.setBackdrop(backdrop);
        button.setContentDescription(caption);
        button.setOnClickListener(v -> click.run());
        button.setSoftShadow(4.5f, repaymentDebt != null ? 0xff275f64
                : creditRepayment ? 0xff382c6d : cool ? 0xff234e65 : 0xff67432e);
        button.addView(new Mark(glyph, Color.WHITE), new FrameLayout.LayoutParams(px(21), px(21), Gravity.CENTER));
        return button;
    }

    private View repaymentBadge() {
        FrameLayout frame = new FrameLayout(host);
        frame.setBackground(round(dark ? 0xff36363c : Color.WHITE, 22));
        frame.setElevation(px(7));
        FrameLayout square = new FrameLayout(host);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff8576db, 0xff6c5ac5});
        fill.setCornerRadius(px(15));
        square.setBackground(fill);
        square.addView(new Mark("repayment", Color.WHITE),
                new FrameLayout.LayoutParams(px(40), px(40), Gravity.CENTER));
        frame.addView(square, new FrameLayout.LayoutParams(px(69), px(69), Gravity.CENTER));
        return frame;
    }

    private void finish(Runnable action) {
        dialog.dismiss();
        action.run();
    }

    private void confirmDelete() {
        LedgerModal.confirm(host, LedgerModal.Mark.DELETE, "删除这笔记录？", "删除后账户余额会跟着变回去。",
                "保留", "删除", () -> finish(removeAction));
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(px(radius));
        return shape;
    }

    private TextView label(CharSequence value, float size, int color, Typeface face) {
        TextView text = new TextView(host);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size) * host.getResources().getConfiguration().fontScale);
        text.setTypeface(face == AMOUNT ? ReferenceAssets.numbers(host, 900)
                : ReferenceAssets.text(host, face == BOLD ? 700 : face == MEDIUM ? 500 : 400));
        text.setTextColor(ThemeColors.text(host, color));
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        return text;
    }

    private int px(float value) {
        return Math.round(unit * value);
    }

    private final class ReceiptScrollView extends ScrollView {
        private final int touchSlop = ViewConfiguration.get(host).getScaledTouchSlop();
        private final float limit = px(29);
        private final float tension = px(74);
        private int pullPointer = -1;
        private float downX, downY, previousPull;
        private boolean pulling, resumedScroll;
        private ValueAnimator rebound;

        ReceiptScrollView() {
            super(host);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (pulling) releasePull();
                pulling = resumedScroll = false;
                pullPointer = getScrollY() == 0 && !exiting ? event.getPointerId(0) : -1;
                downX = event.getX();
                downY = event.getY();
            } else if (resumedScroll) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) resumedScroll = false;
                return super.onTouchEvent(event);
            } else if (pulling) {
                return movePull(event);
            } else if (action == MotionEvent.ACTION_MOVE && pullPointer >= 0) {
                int index = event.findPointerIndex(pullPointer);
                if (index < 0 || getScrollY() != 0 || exiting) {
                    pullPointer = -1;
                } else {
                    float horizontal = Math.abs(event.getX(index) - downX);
                    float vertical = event.getY(index) - downY;
                    if (vertical > touchSlop && vertical > horizontal) {
                        beginPull(event);
                        return movePull(event);
                    }
                    if (vertical < -touchSlop || horizontal > touchSlop) pullPointer = -1;
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                pullPointer = -1;
            }
            return super.dispatchTouchEvent(event);
        }

        private void beginPull(MotionEvent event) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            stopRebound();
            float stretch = Math.min(.999f, column.getTranslationY() / limit);
            previousPull = (float) (-tension * Math.log1p(-stretch));
            pulling = true;
        }

        private boolean movePull(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pulling = false;
                pullPointer = -1;
                releasePull();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                pullPointer = -1;
                releasePull();
            } else if (action == MotionEvent.ACTION_MOVE && pullPointer >= 0) {
                int index = event.findPointerIndex(pullPointer);
                if (index < 0) {
                    pullPointer = -1;
                    releasePull();
                    return true;
                }
                float distance = previousPull + event.getY(index) - downY;
                if (distance <= 0f) {
                    // Cross the resting boundary back into native scrolling without pressing a child.
                    pulling = false;
                    resumedScroll = true;
                    pullPointer = -1;
                    column.setTranslationY(0f);
                    MotionEvent down = MotionEvent.obtain(event);
                    down.setAction(MotionEvent.ACTION_DOWN);
                    down.offsetLocation(0f, -distance);
                    super.onTouchEvent(down);
                    down.recycle();
                    return super.onTouchEvent(event);
                }
                column.setTranslationY((float) (-limit * Math.expm1(-distance / tension)));
            }
            return true;
        }

        private void releasePull() {
            stopRebound();
            float stretch = column.getTranslationY();
            if (stretch <= 0f || !ValueAnimator.areAnimatorsEnabled()) {
                column.setTranslationY(0f);
                return;
            }
            rebound = ValueAnimator.ofFloat(0f, 280f);
            rebound.setDuration(receiptDuration(host, 280));
            rebound.setInterpolator(new LinearInterpolator());
            rebound.addUpdateListener(frame -> {
                float time = (float) frame.getAnimatedValue() / 44f;
                column.setTranslationY(stretch * (1f + time) * (float) Math.exp(-time));
            });
            rebound.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    column.setTranslationY(0f);
                    rebound = null;
                }
            });
            rebound.start();
        }

        private void stopRebound() {
            if (rebound == null) return;
            rebound.removeAllListeners();
            rebound.cancel();
            rebound = null;
        }

        @Override protected void onDetachedFromWindow() {
            stopRebound();
            column.setTranslationY(0f);
            super.onDetachedFromWindow();
        }
    }

    private void ticketOutline(Path outline, float left, float width, float height) {
        float seam = px(193);
        float radius = px(11);
        outline.rewind();
        outline.addRoundRect(new RectF(left, 0, left + width, height), px(33), px(33), Path.Direction.CW);
        Path cutouts = new Path();
        cutouts.addCircle(left, seam, radius, Path.Direction.CW);
        cutouts.addCircle(left + width, seam, radius, Path.Direction.CW);
        outline.op(cutouts, Path.Op.DIFFERENCE);
    }

    private final class TicketShadow extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();

        TicketShadow() {
            super(host);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            paint.setColor(paper);
            paint.setShadowLayer(px(23), 0, px(13), dark ? 0x69000000 : 0x51513828);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            float paperWidth = px(200);
            ticketOutline(outline, (width - paperWidth) / 2f, paperWidth, px(306));
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(outline, paint);
        }
    }

    private final class Ticket extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();
        private final DashPathEffect perforation = new DashPathEffect(new float[]{px(6), px(5)}, 0);
        private Shader background;

        Ticket() {
            super(host);
            setWillNotDraw(false);
            setClipChildren(false);
            CategoryCatalog catalog = new CategoryCatalog(host);
            CategoryCatalog.Item item = entry == null ? catalog.find(income, category) : catalog.forEntry(entry);
            boolean transfer = entry != null && entry.transfer != 0;
            String glyph = transfer ? "return"
                    : item != null ? item.icon : occurrence != null ? "calendar" : "other";
            int color = transfer ? 0xff697894 : item == null ? 0xff75839b : item.color;
            String service = occurrence != null ? occurrence.rule.service : merchant;
            View badge = repaymentDebt != null || creditRepayment
                    ? repaymentBadge() : new ReceiptBadge(host, title, glyph, color, unit, service, entry, transfer ? null : item);
            addCentered(badge, 80, 80, 26);
            TextView name = label(title, 20, INK, MEDIUM);
            name.setAutoSizeTextTypeUniformWithConfiguration(px(13), px(20), 1, TypedValue.COMPLEX_UNIT_PX);
            addCentered(name, 177, 30, 119);
            addCentered(label(date, 17.5f, MUTED, Typeface.DEFAULT), 177, 26, 148);

            SpannableString face = new SpannableString(amount);
            int firstDigit = 0;
            while (firstDigit < amount.length() && !Character.isDigit(amount.charAt(firstDigit))) firstDigit++;
            if (firstDigit > 0 && firstDigit < amount.length()) {
                face.setSpan(new RelativeSizeSpan(.56f), 0, firstDigit, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (Build.VERSION.SDK_INT >= 28) {
                    face.setSpan(new TypefaceSpan(ReferenceAssets.numbers(host, 800)), 0, firstDigit,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            int decimal = amount.lastIndexOf('.');
            if (decimal > 0) {
                face.setSpan(new RelativeSizeSpan(.56f), decimal, amount.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (Build.VERSION.SDK_INT >= 28) {
                    face.setSpan(new TypefaceSpan(ReferenceAssets.numbers(host, 800)), decimal, amount.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            TextView value = label(face, 37, transfer || repaymentDebt != null ? MUTED : INK, AMOUNT);
            value.setAutoSizeTextTypeUniformWithConfiguration(px(19), px(37), 1, TypedValue.COMPLEX_UNIT_PX);
            addCentered(value, 173, 48, 210);
            TextView detail = label(description, 16, MUTED, MEDIUM);
            if (transfer || repaymentDebt != null) {
                detail.setAutoSizeTextTypeUniformWithConfiguration(px(12), px(16), 1, TypedValue.COMPLEX_UNIT_PX);
            }
            addCentered(detail, 166, 26, 258);
            Ledger.Entry paid = postedEntry != null ? postedEntry : entry != null && entry.rule != 0 && !transfer ? entry : null;
            if (paid != null) {
                boolean ruleReceipt = postedEntry != null;
                PostedStamp stamp = new PostedStamp(host, paid.date, income, ruleReceipt ? unit * 1.25f : unit, true);
                int edge = px(ruleReceipt ? 87 : 61);
                FrameLayout.LayoutParams stampSize = new FrameLayout.LayoutParams(edge, edge, Gravity.TOP | Gravity.END);
                stampSize.rightMargin = px(ruleReceipt ? -7.5f : 5.5f);
                stampSize.topMargin = px(ruleReceipt ? 182 : 152);
                addView(stamp, stampSize);
            }
        }

        private void addCentered(View child, int width, int height, int top) {
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(px(width), px(height), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            params.topMargin = px(top);
            addView(child, params);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            ticketOutline(outline, 0f, width, height);
            boolean transfer = entry != null && entry.transfer != 0;
            background = new LinearGradient(0, 0, width, height,
                    dark ? 0xff323138 : repaymentDebt != null ? 0xfff5fbfb
                            : creditRepayment ? 0xfff9f8fd
                            : transfer ? 0xfff7f8fa : cool ? 0xfff5fafc : 0xfffbf9f7,
                    dark ? 0xff262528 : repaymentDebt != null ? 0xfff0f7f7
                            : creditRepayment ? 0xfff3f1f6
                            : transfer ? 0xfff0f0f2 : cool ? 0xffeff4f6 : 0xfff8f2ed, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(background);
            paint.setAlpha(255);
            canvas.drawPath(outline, paint);
            paint.setShader(null);
            paint.setColor(dark ? 0xff625e61 : repaymentDebt != null ? 0xffbac8c8 : 0xffc6c1bd);
            paint.setAlpha(Math.round(255f * receiptForegroundAlpha));
            paint.setPathEffect(perforation);
            paint.setStrokeWidth(px(1.3f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(px(20), px(193), getWidth() - px(20), px(193), paint);
            paint.setPathEffect(null);
        }
    }

    private final class HistoryTicket extends FrameLayout {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();

        HistoryTicket(LocalDate when, LocalTime time, String value, boolean current, Runnable open) {
            this(when, time, value, current, open, false);
        }

        HistoryTicket(LocalDate when, LocalTime time, String value, boolean current, Runnable open, boolean bill) {
            super(host);
            setWillNotDraw(false);
            if (bill) {
                brush.setColor(dark ? 0xff392c33 : cool ? 0xfff1f6fa : 0xfffbf0f1);
            } else if (repaymentDebt != null) {
                brush.setColor(dark ? (current ? 0xff2c4143 : 0xff243537)
                        : (current ? 0xffe6f9fa : 0xfff1fafa));
            } else if (creditRepayment) {
                brush.setColor(dark ? (current ? 0xff3a3155 : 0xff2f2945)
                        : (current ? 0xffeceafa : 0xfff5f4fb));
            } else {
                brush.setColor(dark ? (current ? 0xff393139 : 0xff2a2830)
                        : (current ? 0xfffaf1e6 : 0xfffcf7f2));
            }
            long days = when == null ? -1 : ChronoUnit.DAYS.between(when, LocalDate.now());
            String date = when == null ? "日期未知"
                    : days == 0 ? "今天" : days == 1 ? "昨天" : days == 2 ? "前天" : when.format(SHORT_DATE);
            addDetail(label(date, 15, INK, BOLD), 12, 22);
            String subtitle = bill ? (income ? "已收" : "已扣") : current ? "这一笔" : time == null ? "" : time.format(TIME);
            addDetail(label(subtitle, 12, MUTED, Typeface.DEFAULT), 35, 18);
            addDetail(label(value, 16, INK, AMOUNT), 86, 25);
            if (bill && when != null) {
                FrameLayout.LayoutParams side = new FrameLayout.LayoutParams(px(50), px(50), Gravity.BOTTOM | Gravity.END);
                side.bottomMargin = -px(10);
                side.rightMargin = -px(8);
                addView(new PostedStamp(host, when, income, unit * .65f, true), side);
            }
            if (!current && open != null) setOnClickListener(view -> open.run());
        }

        private void addDetail(View view, int top, int height) {
            FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, px(height));
            placement.setMargins(px(6), px(top), px(6), 0);
            addView(view, placement);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            Path paper = new Path();
            paper.addRoundRect(new RectF(0, 0, width, height), px(19), px(19), Path.Direction.CW);
            Path holes = new Path();
            holes.addCircle(0, px(54), px(7), Path.Direction.CW);
            holes.addCircle(width, px(54), px(7), Path.Direction.CW);
            outline.op(paper, holes, Path.Op.DIFFERENCE);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(outline, brush);
        }
    }

    private final class Mark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String glyph;
        private final int color;
        Mark(String glyph, int color) {
            super(host);
            this.glyph = glyph;
            this.color = color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            if (glyph.equals("back")) {
                canvas.save();
                canvas.rotate(180, getWidth() * .5f, getHeight() * .5f);
                TransactionEditor.drawGlyph(canvas, "next", paint, color, 0, 0, getWidth());
                canvas.restore();
            } else if (glyph.equals("cancel") || glyph.equals("pause") || glyph.equals("mark") || glyph.equals("undo")
                    || glyph.equals("resume") || glyph.equals("success")
                    || glyph.equals("return") || glyph.equals("edit") || glyph.equals("repayment")) {
                canvas.save();
                canvas.scale(getWidth() / 24f, getHeight() / 24f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(color);
                paint.setStrokeWidth(1.8f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                path.rewind();
                switch (glyph) {
                    case "repayment":
                        path.moveTo(12, 18); path.lineTo(5, 18);
                        path.quadTo(3, 18, 3, 16); path.lineTo(3, 7);
                        path.quadTo(3, 5, 5, 5); path.lineTo(19, 5);
                        path.quadTo(21, 5, 21, 7); path.lineTo(21, 12);
                        path.moveTo(3, 10); path.lineTo(21, 10);
                        path.moveTo(6, 14); path.lineTo(9, 14);
                        path.moveTo(13, 18); path.lineTo(22, 18);
                        path.moveTo(19, 15); path.lineTo(22, 18); path.lineTo(19, 21);
                        canvas.drawPath(path, paint);
                        break;
                    case "cancel":
                        canvas.drawCircle(12, 12, 8.6f, paint);
                        canvas.drawLine(10, 10, 14, 14, paint);
                        canvas.drawLine(14, 10, 10, 14, paint);
                        break;
                    case "pause":
                        canvas.drawRoundRect(6, 5, 10, 19, 1, 1, paint);
                        canvas.drawRoundRect(14, 5, 18, 19, 1, 1, paint);
                        break;
                    case "resume":
                        path.moveTo(7, 4); path.lineTo(20, 12); path.lineTo(7, 20); path.close();
                        canvas.drawPath(path, paint);
                        break;
                    case "success":
                        canvas.drawCircle(12, 12, 8.6f, paint);
                        path.moveTo(8, 12); path.lineTo(11, 15); path.lineTo(16, 9);
                        canvas.drawPath(path, paint);
                        break;
                    case "undo":
                        path.moveTo(9.2f, 5.5f);
                        path.lineTo(5.3f, 9.4f);
                        path.lineTo(9.2f, 13.3f);
                        path.moveTo(5.8f, 9.4f);
                        path.lineTo(15, 9.4f);
                        path.cubicTo(21, 9.4f, 21, 17.5f, 15, 17.5f);
                        canvas.drawPath(path, paint);
                        break;
                    case "return":
                        path.moveTo(4.5f, 12);
                        path.lineTo(4.5f, 9);
                        path.quadTo(4.5f, 6.5f, 7, 6.5f);
                        path.lineTo(19.5f, 6.5f);
                        path.moveTo(16.5f, 3.5f);
                        path.lineTo(19.5f, 6.5f);
                        path.lineTo(16.5f, 9.5f);
                        path.moveTo(19.5f, 12);
                        path.lineTo(19.5f, 15);
                        path.quadTo(19.5f, 17.5f, 17, 17.5f);
                        path.lineTo(4.5f, 17.5f);
                        path.moveTo(7.5f, 14.5f);
                        path.lineTo(4.5f, 17.5f);
                        path.lineTo(7.5f, 20.5f);
                        canvas.drawPath(path, paint);
                        break;
                    case "edit":
                        path.moveTo(8, 7.5f);
                        path.lineTo(6, 7.5f);
                        path.quadTo(4, 7.5f, 4, 9.5f);
                        path.lineTo(4, 19.5f);
                        path.quadTo(4, 21, 5.5f, 21);
                        path.lineTo(16, 21);
                        path.quadTo(18, 21, 18, 19);
                        path.lineTo(18, 17);
                        path.moveTo(9, 15.5f);
                        path.lineTo(9, 12.5f);
                        path.lineTo(18, 3.5f);
                        path.quadTo(19.5f, 2.1f, 21, 3.6f);
                        path.quadTo(22.5f, 5.1f, 20.9f, 6.7f);
                        path.lineTo(12, 15.5f);
                        path.close();
                        path.moveTo(16.5f, 5);
                        path.lineTo(19.5f, 8);
                        canvas.drawPath(path, paint);
                        break;
                    default:
                        for (int i = 0; i < 24; i++) {
                            double angle = i * Math.PI / 12;
                            float radius = i % 3 == 0 ? 8.8f : 8.1f;
                            float x = 12 + radius * (float) Math.cos(angle);
                            float y = 12 + radius * (float) Math.sin(angle);
                            if (i == 0) path.moveTo(x, y);
                            else path.lineTo(x, y);
                        }
                        path.close();
                        canvas.drawPath(path, paint);
                        canvas.drawLine(8.8f, 12, 11.1f, 14.3f, paint);
                        canvas.drawLine(11.1f, 14.3f, 15.4f, 9.9f, paint);
                        break;
                }
                canvas.restore();
            } else {
                TransactionEditor.drawGlyph(canvas, glyph, paint, color, 0, 0, getWidth());
            }
        }
    }
}
