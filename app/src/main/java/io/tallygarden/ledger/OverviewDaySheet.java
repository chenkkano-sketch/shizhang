package io.tallygarden.ledger;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Receipt list presented over the selected overview ticket. */
final class OverviewDaySheet extends Dialog {
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff66676c;
    private static final int PAPER = 0xfff2f2f5;
    private static final int DARK_PAPER = 0xff17171b;
    private static final int ENTER_MILLIS = 490;
    private static final LinearInterpolator LINEAR = new LinearInterpolator();
    private static final PathInterpolator ENTER = new PathInterpolator(.16f, .43f, .50f, 1f);
    private static final PathInterpolator DAY_SCRIM_ENTER = new PathInterpolator(.225f, 0f, .225f, .70f);
    private static final PathInterpolator RETURN = new PathInterpolator(.21f, .72f, .32f, 1.02f);
    private static final PathInterpolator EXIT = new PathInterpolator(.36f, 0f, .72f, .72f);
    private static final PathInterpolator EXIT_TO_RECEIPT = new PathInterpolator(.34f, .03f, .64f, .77f);
    private static final PathInterpolator EXIT_TO_DAY_RECEIPT = new PathInterpolator(.43f, .003f, .807f, .292f);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA);

    private final Activity host;
    private final Predicate<Ledger.Entry> filter;
    private final boolean daySheet;
    private final boolean report;
    private final BiFunction<Ledger.Entry, Runnable, ReceiptRow> walletRows;
    private final Supplier<JSONObject> receiptSource;
    private final Supplier<List<Ledger.Entry>> entries;
    private final Supplier<List<Ledger.Account>> accounts;
    private final Consumer<Ledger.Entry> editEntry;
    private final ExchangeRates rates;
    private final String baseCurrency;
    private final float unit;
    private final float scrimOpacity;
    private final boolean dark;
    private final int paper;
    private final FrameLayout root;
    private final View scrim;
    private final Panel panel;
    private final LinearLayout footer, rows;
    private final TextView total, summary;
    private final ScrollView scroll;
    private final View scroller;
    private final ListView walletHistory;

    private List<Ledger.Entry> lastEntries;
    private List<Ledger.Account> lastAccounts;
    private ValueAnimator motion;
    private boolean closing;
    private int barInset;

    static void show(Activity host, LocalDate date, Supplier<List<Ledger.Entry>> entries,
                     Supplier<List<Ledger.Account>> accounts, Supplier<JSONObject> receiptSource,
                     Runnable addEntry, Consumer<Ledger.Entry> editEntry) {
        String title = date.format(DAY).replace("星期", "周");
        new OverviewDaySheet(host, title, entry -> date.equals(entry.date), entries, accounts,
                receiptSource, addEntry, editEntry, null).show();
    }

    static void showReport(Activity host, String title, List<Ledger.Entry> entries, List<Ledger.Account> accounts,
                           JSONObject originalTransactions, Consumer<Ledger.Entry> openEntry) {
        new OverviewDaySheet(host, title, entry -> true, () -> entries, () -> accounts,
                () -> originalTransactions, null, openEntry, null).show();
    }

    static void showWalletHistory(Activity host, String title, List<Ledger.Entry> entries,
                                  Consumer<Ledger.Entry> openEntry,
                                  BiFunction<Ledger.Entry, Runnable, ReceiptRow> walletRows) {
        new OverviewDaySheet(host, title, entry -> true, () -> entries, Collections::emptyList,
                () -> null, null, openEntry, walletRows).show();
    }

    private OverviewDaySheet(Activity host, String headingText, Predicate<Ledger.Entry> filter,
                             Supplier<List<Ledger.Entry>> entries,
                             Supplier<List<Ledger.Account>> accounts, Supplier<JSONObject> receiptSource, Runnable addEntry,
                             Consumer<Ledger.Entry> editEntry,
                             BiFunction<Ledger.Entry, Runnable, ReceiptRow> walletRows) {
        super(host, android.R.style.Theme_Material_Light_NoActionBar);
        this.host = host;
        this.filter = filter;
        this.receiptSource = receiptSource;
        this.walletRows = walletRows;
        daySheet = addEntry != null;
        report = !daySheet && walletRows == null;
        scrimOpacity = daySheet ? .32f : .33f;
        this.entries = entries;
        this.accounts = accounts;
        this.editEntry = editEntry;
        this.dark = ThemeColors.dark(host);
        paper = dark ? DARK_PAPER : PAPER;
        unit = ReceiptRow.unit(host);
        rates = new ExchangeRates(host);
        String requestedCurrency = ThemeColors.settings(host).getString("base_currency", "CNY");
        baseCurrency = rates.hasRate(requestedCurrency) ? requestedCurrency : "CNY";

        root = new FrameLayout(host);
        scrim = new View(host);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0);
        scrim.setOnClickListener(view -> close());
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        panel = new Panel();
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setBackground(roundTop(paper, 29));
        panel.setVisibility(View.INVISIBLE);
        if (Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle(headingText);
        FrameLayout.LayoutParams panelSize = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        panelSize.topMargin = px(67);
        root.addView(panel, panelSize);

        FrameLayout gripArea = new FrameLayout(host);
        gripArea.setContentDescription(walletRows != null ? "关闭账户流水" : report ? "关闭账单明细" : "关闭当天账单");
        gripArea.setOnClickListener(view -> close());
        View grip = new View(host);
        grip.setBackground(round(dark ? 0xff939399 : 0xff66676b, 3));
        FrameLayout.LayoutParams gripSize = new FrameLayout.LayoutParams(px(32), px(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        gripSize.topMargin = px(22);
        gripArea.addView(grip, gripSize);
        panel.addView(gripArea, new LinearLayout.LayoutParams(-1, px(46)));

        LinearLayout heading = new LinearLayout(host);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(px(22), px(4), px(22), px(10));
        LinearLayout headingLine = new LinearLayout(host);
        headingLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(headingText, 18f, INK, addEntry == null ? 700 : 600);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTranslationY(-px(1));
        headingLine.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        total = label("", 16, INK, 700);
        total.setTypeface(ReferenceAssets.numbers(host, 700));
        total.setMaxWidth(px(160));
        total.setGravity(Gravity.END);
        total.setTranslationY(px(1.5f));
        headingLine.addView(total);
        heading.addView(headingLine, new LinearLayout.LayoutParams(-1, px(23)));
        summary = label("", 13.25f, MUTED, 400);
        summary.setTranslationY(-px(1));
        LinearLayout.LayoutParams summarySize = new LinearLayout.LayoutParams(-1, -2);
        summarySize.topMargin = px(6);
        heading.addView(summary, summarySize);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, px(62)));

        scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, 0, 0, px(5));
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        walletHistory = walletRows == null ? null : new ListView(host);
        if (walletHistory != null) {
            walletHistory.setDivider(null);
            walletHistory.setVerticalScrollBarEnabled(false);
            walletHistory.setOverScrollMode(View.OVER_SCROLL_NEVER);
            walletHistory.setClipToPadding(false);
        }
        scroller = walletHistory == null ? scroll : walletHistory;
        panel.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));

        footer = new LinearLayout(host);
        footer.setPadding(px(16), px(6), px(16), px(14));
        footer.setBackgroundColor(paper);
        LinearLayout add = new LinearLayout(host);
        add.setGravity(Gravity.CENTER);
        add.setBackground(round(dark ? 0xffeeeeef : INK, 28));
        int actionInk = dark ? INK : Color.WHITE;
        add.addView(new Mark("add", actionInk), new LinearLayout.LayoutParams(px(22), px(22)));
        TextView addLabel = label("记一笔", 16, actionInk, 700);
        addLabel.setTextColor(actionInk);
        LinearLayout.LayoutParams addLabelSize = new LinearLayout.LayoutParams(-2, -2);
        addLabelSize.leftMargin = px(7);
        add.addView(addLabel, addLabelSize);
        if (daySheet) {
            add.setOnClickListener(view -> {
                if (closing) return;
                closing = true;
                dismiss();
                addEntry.run();
            });
        }
        add.setContentDescription("记一笔");
        press(add, .975f);
        footer.addView(add, new LinearLayout.LayoutParams(-1, px(54)));
        if (addEntry != null) panel.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setOwnerActivity(host);
        setContentView(root);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | (dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                    | (!dark && addEntry == null ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0));
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController controller = window.getInsetsController();
                int appearance = dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                        | (addEntry == null ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0);
                if (controller != null) controller.setSystemBarsAppearance(appearance,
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
            FrameLayout.LayoutParams placement = (FrameLayout.LayoutParams) panel.getLayoutParams();
            int topMargin = Math.max(px(67), top + px(27));
            if (placement.topMargin != topMargin) {
                placement.topMargin = topMargin;
                panel.setLayoutParams(placement);
            }
            barInset = bottom;
            panel.setPadding(left, 0, right, report ? px(28) + bottom : 0);
            footer.setPadding(px(16), px(6), px(16), px(14) + bottom);
            if (walletHistory != null) walletHistory.setPadding(0, 0, 0, px(14) + bottom);
            fitReportHeight();
            return insets;
        });
        if (report) root.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> fitReportHeight());
        refresh();
    }

    @Override public void show() {
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (panel.getHeight() == 0) return;
                panel.removeOnLayoutChangeListener(this);
                if (closing) return;
                placement(panel.getHeight());
                panel.setVisibility(View.VISIBLE);
                move(0, ENTER_MILLIS, 0, ENTER, false, daySheet ? DAY_SCRIM_ENTER : null);
            }
        });
        super.show();
        Window window = getWindow();
        if (window != null) window.setLayout(-1, -1);
        root.requestApplyInsets();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !closing) refresh();
    }

    @Override public void onBackPressed() {
        close();
    }

    @Override public void dismiss() {
        cancelMotion();
        super.dismiss();
    }

    private void refresh() {
        List<Ledger.Entry> currentEntries = entries.get();
        List<Ledger.Account> currentAccounts = accounts.get();
        if (currentEntries == lastEntries && currentAccounts == lastAccounts) return;
        lastEntries = currentEntries;
        lastAccounts = currentAccounts;
        if (walletHistory != null) {
            showWalletRows(currentEntries);
            return;
        }
        int scrollPosition = scroll.getScrollY();
        rows.removeAllViews();

        Map<Long, Ledger.Entry> transferTargets = new HashMap<>();
        if (!report) {
            for (Ledger.Entry entry : currentEntries) {
                if (entry.transfer != 0 && entry.nativeCents >= 0 && filter.test(entry)) {
                    transferTargets.put(entry.transfer, entry);
                }
            }
        }
        List<Ledger.Entry> dayEntries = new ArrayList<>();
        for (Ledger.Entry entry : currentEntries) {
            if (!filter.test(entry)) continue;
            if (entry.transfer == 0 || (entry.nativeCents < 0 && !"还款".equals(entry.category)
                    && transferTargets.containsKey(entry.transfer))) dayEntries.add(entry);
        }
        dayEntries.sort(Comparator.comparing((Ledger.Entry entry) -> entry.time).thenComparingLong(entry -> entry.id).reversed());
        Map<Long, Ledger.Account> accountsById = new HashMap<>();
        Map<Long, Bitmap> accountImages = new HashMap<>();
        for (Ledger.Account account : currentAccounts) accountsById.put(account.id, account);
        CategoryCatalog catalog = new CategoryCatalog(host);
        CashflowTotals totals = new CashflowTotals(rates, dayEntries);
        JSONObject originalTransactions = dayEntries.isEmpty() ? null : receiptSource.get();
        for (Ledger.Entry entry : dayEntries) {
            Runnable open = () -> openReceipt(entry);
            ReceiptRow receipt;
            if (entry.transfer != 0) {
                Ledger.Entry target = transferTargets.get(entry.transfer);
                String route = accountName(accountsById, entry.account) + " → " + accountName(accountsById, target.account);
                receipt = ReceiptRow.calendarTransfer(host, entry, route, open);
            } else {
                CategoryCatalog.Item category = catalog.find(entry.nativeCents > 0, entry.displayCategory());
                Ledger.Account account = accountsById.get(entry.account);
                if (!accountImages.containsKey(entry.account)) {
                    accountImages.put(entry.account, WalletArtwork.accountImage(host, account));
                }
                receipt = new ReceiptRow(host, entry, category, account == null ? null : account.name,
                        accountImages.get(entry.account), open, report, originalTransactions);
            }
            if (!report) receipt.useDaySheetPress();
            rows.addView(receipt, new LinearLayout.LayoutParams(-1, ReceiptRow.height(host)));
        }

        boolean paid = totals.expense.signum() > 0, received = totals.income.signum() > 0;
        String details = totals.count + " 笔";
        if (!report && paid) details += " · 支出 " + aggregate(totals.expense);
        if (!report && received) details += " · 收入 " + aggregate(totals.income);
        total.setText(aggregate(paid ? totals.expense : totals.income));
        summary.setText(details);
        if (dayEntries.isEmpty()) {
            TextView empty = label("这一天还没有记账", 15, MUTED, 400);
            empty.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, px(79));
            size.setMargins(px(16), px(5), px(16), 0);
            empty.setBackground(round(dark ? 0xff24242a : 0xfffafafd, 21));
            rows.addView(empty, size);
        }
        if (scrollPosition != 0) scroll.post(() -> scroll.scrollTo(0, scrollPosition));
        fitReportHeight();
    }

    private void showWalletRows(List<Ledger.Entry> entries) {
        CashflowTotals totals = new CashflowTotals(rates, entries);
        total.setText(aggregate(totals.income.add(totals.expense)));
        summary.setText(entries.size() + " 笔");
        walletHistory.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Ledger.Entry getItem(int position) { return entries.get(position); }
            @Override public long getItemId(int position) { return getItem(position).id; }
            @Override public boolean hasStableIds() { return true; }
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                Ledger.Entry entry = getItem(position);
                ReceiptRow receipt = walletRows.apply(entry, () -> openReceipt(entry));
                receipt.setLayoutParams(new AbsListView.LayoutParams(-1, ReceiptRow.height(host)));
                receipt.useDaySheetPress();
                return receipt;
            }
        });
    }

    private void openReceipt(Ledger.Entry entry) {
        if (closing) return;
        closing = true;
        if (daySheet && entry.transfer == 0) {
            move(panel.getHeight(), OverviewEntryDetail.receiptDuration(host, 200), EXIT_TO_DAY_RECEIPT, true);
            editEntry.accept(entry);
            return;
        }
        editEntry.accept(entry);
        move(panel.getHeight(), 400, 72, EXIT_TO_RECEIPT, true);
    }

    private static String accountName(Map<Long, Ledger.Account> accounts, long id) {
        if (id == Ledger.UNASSIGNED_ACCOUNT) return Ledger.UNASSIGNED_ACCOUNT_NAME;
        Ledger.Account account = accounts.get(id);
        return account == null ? "账户" : account.name;
    }

    private void fitReportHeight() {
        if (!report) return;
        FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) panel.getLayoutParams();
        int viewport = root.getHeight() > 0 ? root.getHeight() : host.getResources().getDisplayMetrics().heightPixels;
        int rowsHeight = Math.max(1, rows.getChildCount()) * ReceiptRow.height(host);
        int preferred = px(141) + rowsHeight + barInset;
        int height = Math.min(Math.max(1, viewport - size.topMargin), preferred);
        if (size.height != height) {
            size.height = height;
            panel.setLayoutParams(size);
        }
    }

    private String aggregate(BigDecimal cents) {
        return ThemeColors.mask(host, ExchangeRates.format(rates.displayCents(cents, baseCurrency), baseCurrency));
    }

    private void close() {
        if (closing) return;
        closing = true;
        if (panel.getHeight() <= 0 || panel.getVisibility() != View.VISIBLE) {
            dismiss();
        } else {
            int duration = Math.round(245 * (1 - dragFraction()));
            move(panel.getHeight(), Math.max(105, duration), EXIT, true);
        }
    }

    private void placement(float offset) {
        panel.setTranslationY(offset);
        scrim.setAlpha(scrimAt(offset));
    }

    private float scrimAt(float offset) {
        float progress = fractionFor(offset);
        return scrimOpacity * (1 - progress * progress * progress);
    }

    private float dragFraction() {
        return fractionFor(panel.getTranslationY());
    }

    private float fractionFor(float offset) {
        return Math.min(1, Math.max(0, offset / Math.max(1, panel.getHeight())));
    }

    private void returnToRest() {
        int duration = Math.round(155 + 155 * dragFraction());
        move(0, duration, RETURN, false);
    }

    private void move(float target, int duration, PathInterpolator curve, boolean dismissAtEnd) {
        move(target, duration, 0, curve, dismissAtEnd);
    }

    private void move(float target, int duration, int delay, PathInterpolator curve, boolean dismissAtEnd) {
        move(target, duration, delay, curve, dismissAtEnd, null);
    }

    private void move(float target, int duration, int delay, PathInterpolator curve, boolean dismissAtEnd,
                      PathInterpolator scrimCurve) {
        cancelMotion();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            placement(target);
            if (dismissAtEnd) dismiss();
            return;
        }
        float start = panel.getTranslationY();
        float startingScrim = scrim.getAlpha();
        float scrimCorrection = startingScrim - scrimAt(start);
        motion = ValueAnimator.ofFloat(0, 1);
        motion.setDuration(duration);
        motion.setStartDelay(delay);
        motion.setInterpolator(LINEAR);
        motion.addUpdateListener(animation -> {
            float elapsed = (float) animation.getAnimatedValue();
            float travel = curve.getInterpolation(elapsed);
            float offset = start + (target - start) * travel;
            panel.setTranslationY(offset);
            float opacity;
            if (scrimCurve == null) {
                opacity = scrimAt(offset) + scrimCorrection * (1 - travel);
            } else {
                // The backdrop fades on a separate clock from the rising receipt sheet.
                opacity = startingScrim + (scrimOpacity - startingScrim) * scrimCurve.getInterpolation(elapsed);
            }
            scrim.setAlpha(Math.max(0, Math.min(scrimOpacity, opacity)));
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                motion = null;
                if (dismissAtEnd) dismiss();
            }
        });
        motion.start();
    }

    private void cancelMotion() {
        if (motion != null) {
            motion.removeAllListeners();
            motion.cancel();
            motion = null;
        }
    }

    private final class Panel extends LinearLayout {
        private final int slop = ViewConfiguration.get(host).getScaledTouchSlop();
        private float downX, downY, dragStart, lastY, speed;
        private long lastTime;
        private float startOffset;
        private boolean dragging, startedInList;

        Panel() { super(host); }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    dragging = false;
                    startedInList = event.getY() >= scroller.getTop() && event.getY() < scroller.getBottom();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (beginDrag(event)) return true;
                    break;
                default: break;
            }
            return super.onInterceptTouchEvent(event);
        }

        private boolean beginDrag(MotionEvent event) {
            float dy = event.getRawY() - downY;
            if (closing || dy <= slop || dy <= Math.abs(event.getRawX() - downX)
                    || (startedInList && scroller.canScrollVertically(-1))) return false;
            cancelMotion();
            dragging = true;
            dragStart = downY + slop;
            startOffset = getTranslationY();
            lastY = event.getRawY();
            lastTime = event.getEventTime();
            speed = 0;
            placement(startOffset + Math.max(0, lastY - dragStart));
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) return beginDrag(event) || super.onTouchEvent(event);
                    float y = event.getRawY();
                    long time = event.getEventTime();
                    if (time > lastTime) speed = (y - lastY) * 1000 / (time - lastTime);
                    lastY = y;
                    lastTime = time;
                    placement(Math.min(getHeight(), Math.max(0, startOffset + y - dragStart)));
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        dragging = false;
                        boolean fling = event.getEventTime() - lastTime < 100 && speed > px(700);
                        if (dragFraction() > .5f || fling) close();
                        else returnToRest();
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        returnToRest();
                        return true;
                    }
                    break;
                default: break;
            }
            return super.onTouchEvent(event);
        }
    }

    private final class Mark extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String glyph;
        private final int color;

        Mark(String glyph, int color) {
            super(host);
            this.glyph = glyph;
            this.color = color;
        }

        @Override protected void onDraw(Canvas canvas) {
            TransactionEditor.drawGlyph(canvas, glyph, brush, color, 0, 0, getWidth());
        }
    }

    private TextView label(String value, float size, int color, int weight) {
        TextView text = new TextView(host);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size) * host.getResources().getConfiguration().fontScale);
        text.setTextColor(ThemeColors.text(host, color));
        text.setTypeface(ReferenceAssets.text(host, weight));
        text.setIncludeFontPadding(false);
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    private void press(View view, float scale) {
        view.setOnTouchListener((target, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    target.animate().scaleX(scale).scaleY(scale).setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    target.animate().scaleX(1).scaleY(1).setDuration(170).setInterpolator(ENTER).start();
                    break;
                default: break;
            }
            return false;
        });
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable result = new GradientDrawable();
        result.setCornerRadius(px(radius));
        result.setColor(color);
        return result;
    }

    private GradientDrawable roundTop(int color, float radius) {
        GradientDrawable result = new GradientDrawable();
        int corner = px(radius);
        result.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
        result.setColor(color);
        return result;
    }

    private int px(float value) {
        return Math.round(unit * value);
    }
}
