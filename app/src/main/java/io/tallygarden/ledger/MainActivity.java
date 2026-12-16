package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteConstraintException;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.net.Uri;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff0f0f2, WHITE = 0xfffefefe, INK = 0xff1b1b1d;
    private static final int MUTED = 0xff65666d;
    private static final int GREEN = 0xff147b38, PALE = 0xffefeff2, BLUE = 0xff0966e9;
    private static final String BUDGET_CENTS = "budget_cents", BUDGET_CURRENCY = "budget_currency";

    private static final String[] TABS = {"概览", "日历", "报告", "钱包"};
    private static final DateTimeFormatter FULL_DAY = DateTimeFormatter.ofPattern("EEE · M月d日", Locale.CHINA);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final int OVERVIEW_HEADER_HEIGHT = 94;
    private static final int OVERVIEW_DRAWER_INSET_DP = 34;
    private static final int OVERVIEW_DRAWER_GAP_DP = 17;
    private static final int NAV_HEIGHT = 64;

    private static final int EXPORT_BACKUP = 410, IMPORT_BACKUP = 411;
    private static final int IMPORT_WECHAT = 412, IMPORT_ALIPAY = 413;
    private static final ExecutorService BACKUP_IO = Executors.newSingleThreadExecutor();
    private enum Screen { PRIMARY, SEARCH, ASSISTANT, SETTINGS, YEAR, BILLS, QUICK, DEBTS, DEBT_DETAIL }

    private Ledger ledger;
    private boolean presenting;
    private static final String STATE_PRESENTING = "presenting";
    private ExchangeRates rates;
    private ReplicaSettings.Page settingsPage = ReplicaSettings.Page.ROOT;
    private long selectedWalletAccountId;
    private int walletScrollPosition;
    private int overviewScrollPosition;
    private int pageMotion;
    private boolean switchingPrimaryTab;
    private LocalDate selectedDay;
    private LocalDate overviewDay;
    private LocalDate overviewToday;
    private final BroadcastReceiver dateChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (advanceOverviewToday()) render();
        }
    };
    private YearMonth month, reportMonth, previousReportMonth;
    private int calendarYear;
    private boolean previousAnnualReport;
    private int tab;
    private Screen screen = Screen.PRIMARY;
    private final ArrayDeque<Screen> screenHistory = new ArrayDeque<>();
    private OnBackInvokedCallback backCallback;
    private SearchPage.State searchState = new SearchPage.State();
    private long currentDebtId;
    private boolean annualReport;
    private int[] overviewPalette;
    private FrameLayout root, outgoingTabScene;
    private PageHost pageHost;
    private BackdropScene scene;
    private ValueAnimator tabSceneAnimator;
    private Runnable tabSceneCompletion;
    private LinearLayout navigationBar;
    private PageBackdrop backdrop;
    private PageScroll scroll;
    private NavigationTabs navLens;
    private GlassSurface searchLens;
    private GlassSurface.SceneSample navigationSample;
    private TextView overviewTitle, overviewDate;
    private LinearLayout overviewLabels, previousOverviewLabels;
    private OverviewPanel overviewDrawer;
    private OverviewHero overviewHero;
    private OverviewPanel retainedDrawer;
    private Map<String, ?> overviewDisplay;
    private View overviewHeader;
    private ValueAnimator drawerAnimator;
    private int drawerSettleTarget;
    private LedgerModal importProgress;
    private BillImportDialog billPreview;
    private boolean openedReminderPermission;
    private List<Ledger.Entry> entries;
    private List<Ledger.Account> accounts;
    private List<Ledger.Rule> rules;
    private JSONObject primaryArchive;
    private boolean primaryDemo, resumed;
    private final SharedPreferences.OnSharedPreferenceChangeListener bookingChanges = (prefs, key) -> {
        // A non-focusable payment prompt can commit without a pause or a focus change.
        if (AutoBooking.PENDING_DAY.equals(key) && prefs.contains(key) && hasWindowFocus()) {
            getWindow().getDecorView().post(() -> {
                if (!isFinishing() && !isDestroyed() && hasWindowFocus() && followAutoBooking()) render();
            });
        }
    };

    @Override
    public void onCreate(Bundle saved) {
        presenting = DemoMode.enabled(this);
        boolean changedBook = saved != null && presenting != saved.getBoolean(STATE_PRESENTING, false);
        if (changedBook) saved = null;
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        ledger = new Ledger(this, presenting);
        rates = new ExchangeRates(this);
        boolean newDemoWorkbook = ledger.initializeDemo(LocalDate.now());
        selectedDay = LocalDate.now();
        overviewDay = selectedDay;
        overviewToday = selectedDay;
        month = YearMonth.from(selectedDay);
        reportMonth = month;
        if (saved != null) {
            tab = saved.getInt("tab");
            selectedDay = LocalDate.parse(saved.getString("day"));
            month = YearMonth.parse(saved.getString("month"));
            overviewDay = LocalDate.parse(saved.getString("overview", selectedDay.toString()));
            if (overviewDay.toString().equals(saved.getString("overviewToday"))) overviewDay = overviewToday;
            reportMonth = YearMonth.parse(saved.getString("report", month.toString()));
            annualReport = saved.getBoolean("annual");
            overviewScrollPosition = saved.getInt("overviewScroll", saved.getBoolean("drawer") ? -1 : 0);
            selectedWalletAccountId = saved.getLong("walletAccount", 0);
            walletScrollPosition = saved.getInt("walletScroll", 0);
            screen = Screen.valueOf(saved.getString("screen", Screen.PRIMARY.name()));
            settingsPage = ReplicaSettings.Page.valueOf(saved.getString("settingsPage", ReplicaSettings.Page.ROOT.name()));
            ArrayList<String> history = saved.getStringArrayList("screenHistory");
            if (history != null) for (String page : history) screenHistory.addLast(Screen.valueOf(page));
            currentDebtId = saved.getLong("debtDetail");
            searchState.query = saved.getString("searchQuery", "");
            searchState.selected = saved.getInt("searchSelected");
            searchState.first = saved.getInt("searchFirst");
            searchState.offset = saved.getInt("searchOffset");
            searchState.originScroll = saved.getInt("searchOriginScroll");
            searchState.focus = false;
        }
        if (changedBook) {
            // Don't replay a private search, selected account or navigation history into another book.
            screen = Screen.SETTINGS;
            settingsPage = ReplicaSettings.Page.DATA;
        } else if (!presenting && saved == null && LedgerReminders.isReminderIntent(getIntent())) {
            screen = Screen.BILLS;
        }
        followAutoBooking();
        render();
        if (AutoBooking.takeLegacyScreenshotSetting(this)) {
            LedgerModal.confirm(this, LedgerModal.Mark.POST, "继续使用截屏自动记账？",
                    "截屏记账已暂停。为了减少无关提示，新版会在询问前读取截图。\n\n" + AutoBooking.SCREENSHOT_DISCLOSURE,
                    "暂不开启", "同意并开启", () -> {
                        AutoBooking.setScreenshots(this, true);
                        if (screen == Screen.SETTINGS) render();
                    });
        } else if (!presenting && newDemoWorkbook && saved == null) {
            root.post(() -> LedgerReminders.requestFirstRunPermission(this));
        }
        if (saved != null && scroll != null && (screen != Screen.PRIMARY || tab != 0)) {
            int savedScroll = saved.getInt("pageScroll");
            ScrollView target = scroll;
            if (savedScroll > 0) target.post(() -> target.scrollTo(0, savedScroll));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putBoolean(STATE_PRESENTING, presenting);
        out.putInt("tab", tab);
        out.putString("day", selectedDay.toString());
        out.putString("month", month.toString());
        out.putString("overview", overviewDay.toString());
        out.putString("overviewToday", overviewToday.toString());
        out.putString("report", reportMonth.toString());
        out.putBoolean("annual", annualReport);
        out.putInt("overviewScroll", overviewScrollPosition);
        out.putLong("walletAccount", selectedWalletAccountId);
        out.putInt("walletScroll", walletScrollPosition);
        out.putString("screen", screen.name());
        out.putString("settingsPage", settingsPage.name());
        ArrayList<String> history = new ArrayList<>(screenHistory.size());
        for (Screen page : screenHistory) history.add(page.name());
        out.putStringArrayList("screenHistory", history);
        out.putLong("debtDetail", currentDebtId);
        out.putInt("pageScroll", scroll == null ? 0 : scroll.getScrollY());
        out.putString("searchQuery", searchState.query);
        out.putInt("searchSelected", searchState.selected);
        out.putInt("searchFirst", searchState.first);
        out.putInt("searchOffset", searchState.offset);
        out.putInt("searchOriginScroll", searchState.originScroll);
        super.onSaveInstanceState(out);
    }

    @Override protected void onRestoreInstanceState(Bundle state) {
        if (state.getBoolean(STATE_PRESENTING, false) == presenting) super.onRestoreInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        if (pageHost != null) {
            pageHost.finish();
            pageHost.clearHistory();
        }
        if (outgoingTabScene != null) finishTabScene(outgoingTabScene);
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        if (drawerAnimator != null) drawerAnimator.cancel();
        if (importProgress != null) importProgress.dismiss();
        if (billPreview != null) billPreview.dismiss();
        ledger.close();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter changes = new IntentFilter(Intent.ACTION_DATE_CHANGED);
        changes.addAction(Intent.ACTION_TIME_CHANGED);
        changes.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(dateChanges, changes, RECEIVER_NOT_EXPORTED);
        else registerReceiver(dateChanges, changes);
        if (presenting != DemoMode.enabled(this)) {
            recreate();
            return;
        }
        AutoBookingService.refreshPermissions();
        AutoBooking.servicePreferences(this).registerOnSharedPreferenceChangeListener(bookingChanges);
        boolean refreshBooking = followAutoBooking() || resumed && screen == Screen.SETTINGS
                && (settingsPage == ReplicaSettings.Page.AUTO_BOOKING
                || settingsPage == ReplicaSettings.Page.STABILITY
                || settingsPage == ReplicaSettings.Page.ROOT);
        if (resumed) primaryArchive = null;
        resumed = true;
        boolean posted = prefs().getBoolean(ReplicaSettings.AUTO_POST, true) && ledger.postDue(LocalDate.now()) > 0;
        if (advanceOverviewToday() || posted || refreshBooking) render();
        LedgerReminders.reschedule(this);
        if (openedReminderPermission) {
            openedReminderPermission = false;
            if (screen == Screen.SETTINGS && settingsPage == ReplicaSettings.Page.REMINDERS) render();
        }
        if (networkEnabled() && prefs().getBoolean(ReplicaSettings.AUTO_UPDATE_RATES, false)
                && !LocalDate.now().toString().equals(prefs().getString("fx_refresh_attempt", ""))) {
            refreshRates(false);
        }
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode active = display.getMode();
        Display.Mode preferred = active;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() == active.getPhysicalWidth()
                    && mode.getPhysicalHeight() == active.getPhysicalHeight()
                    && mode.getRefreshRate() > preferred.getRefreshRate()) preferred = mode;
        }
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        if (attributes.preferredDisplayModeId != preferred.getModeId()) {
            attributes.preferredDisplayModeId = preferred.getModeId();
            getWindow().setAttributes(attributes);
        }
    }

    @Override
    protected void onPause() {
        AutoBooking.servicePreferences(this).unregisterOnSharedPreferenceChangeListener(bookingChanges);
        unregisterReceiver(dateChanges);
        super.onPause();
    }

    private boolean advanceOverviewToday() {
        LocalDate today = LocalDate.now();
        if (today.equals(overviewToday)) return false;
        // Follow today across midnight, but keep a date the user was browsing.
        if (overviewDay.equals(overviewToday)) overviewDay = today;
        overviewToday = today;
        return screen == Screen.PRIMARY && tab == 0;
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && followAutoBooking()) render();
    }

    private boolean followAutoBooking() {
        if (presenting) return false;
        LocalDate saved = AutoBooking.takeRecordedDay(this);
        if (saved == null) return false;
        // Keep the current tab or settings screen. Both date views must agree when reopened.
        primaryArchive = null;
        retainedDrawer = null;
        if (pageHost != null) pageHost.clearHistory();
        overviewDay = selectedDay = saved;
        month = YearMonth.from(saved);
        return true;
    }

    // Legacy devices call this directly. updateBackNavigation also registers it with Android 13+.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        if (screen == Screen.SETTINGS && settingsPage != ReplicaSettings.Page.ROOT) {
            backFromSettings();
            return;
        }
        if (screen != Screen.PRIMARY) {
            closeScreen();
        } else if (tab != 0) {
            selectTab(0);
        } else {
            super.onBackPressed();
        }
    }

    private void updateBackNavigation() {
        if (Build.VERSION.SDK_INT < 33) return;
        OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
        if (backCallback != null) {
            dispatcher.unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
        // Leave the root gesture to Android, including its predictive home animation.
        if (screen == Screen.PRIMARY && tab == 0) return;
        // Search closes together with its keyboard in one gesture.
        int priority = screen == Screen.SEARCH ? OnBackInvokedDispatcher.PRIORITY_OVERLAY
                : OnBackInvokedDispatcher.PRIORITY_DEFAULT;
        backCallback = Build.VERSION.SDK_INT >= 34 && prefs().getBoolean(ReplicaSettings.PREDICTIVE_BACK, true)
                ? new GestureBack() : this::onBackPressed;
        dispatcher.registerOnBackInvokedCallback(priority, backCallback);
    }

    private String route(Screen page, ReplicaSettings.Page settings, int section) {
        if (page == Screen.PRIMARY) return "tab/" + section;
        return page == Screen.SETTINGS ? "settings/" + settings.name() : page.name();
    }

    private ReplicaSettings.Page parentSetting() {
        if (settingsPage == ReplicaSettings.Page.STABILITY || merchantMemoryPage())
            return ReplicaSettings.Page.AUTO_BOOKING;
        if (settingsPage == ReplicaSettings.Page.CHANGELOG || settingsPage == ReplicaSettings.Page.LICENSES)
            return ReplicaSettings.Page.ABOUT;
        return settingsPage == ReplicaSettings.Page.ROOT || screenHistory.peek() == Screen.SEARCH
                ? null : ReplicaSettings.Page.ROOT;
    }

    private String backDestination() {
        if (screen == Screen.PRIMARY) return route(Screen.PRIMARY, settingsPage, 0);
        if (screen == Screen.SETTINGS && parentSetting() != null)
            return route(screen, parentSetting(), tab);
        return route(screenHistory.isEmpty() ? Screen.PRIMARY : screenHistory.peek(), settingsPage, tab);
    }

    @android.annotation.TargetApi(34)
    private final class GestureBack implements android.window.OnBackAnimationCallback {
        @Override public void onBackStarted(android.window.BackEvent event) {
            if (!ValueAnimator.areAnimatorsEnabled() || pageHost == null) return;
            if (outgoingTabScene != null) finishTabScene(outgoingTabScene);
            pageHost.begin(backDestination(), event.getSwipeEdge() == android.window.BackEvent.EDGE_RIGHT);
        }

        @Override public void onBackProgressed(android.window.BackEvent event) {
            pageHost.seek(event.getProgress());
        }

        @Override public void onBackCancelled() {
            pageHost.cancelPreview();
        }

        @Override public void onBackInvoked() {
            onBackPressed();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!presenting && LedgerReminders.isReminderIntent(intent)) open(Screen.BILLS);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == AutoBooking.IMAGES_REQUEST) {
            AutoBookingService.refreshPermissions();
            if (screen == Screen.SETTINGS) render();
            if (AutoBooking.enabled(this) && AutoBooking.hasImages(this) && !AutoBooking.serviceEnabled(this)) {
                AutoBooking.openAccessibility(this);
            }
            return;
        }
        if (request == LedgerReminders.PERMISSION_REQUEST) {
            LedgerReminders.reschedule(this);
            if (screen == Screen.SETTINGS) render();
        }
        WeatherSheet.onLocationPermissionResult(request, results);
    }

    private void render() {
        render(false);
    }

    private boolean merchantMemoryPage() {
        return screen == Screen.SETTINGS && settingsPage == ReplicaSettings.Page.MERCHANT_MEMORY;
    }

    private void render(boolean readOnlyNavigation) {
        if (presenting != DemoMode.enabled(this)) return;
        if (drawerAnimator != null && drawerAnimator.isRunning()) {
            overviewScrollPosition = drawerSettleTarget;
            drawerAnimator.cancel();
        }
        int direction = pageMotion;
        pageMotion = 0;
        boolean wallet = screen == Screen.PRIMARY && tab == 3;
        boolean report = screen == Screen.PRIMARY && tab == 2;
        boolean calendar = screen == Screen.PRIMARY && tab == 1;
        boolean edgeContent = wallet || report || calendar || screen == Screen.BILLS;
        boolean withNav = screen == Screen.PRIMARY;
        boolean reuseNav = switchingPrimaryTab && withNav && navLens != null;
        switchingPrimaryTab = false;
        boolean mainOverview = withNav && tab == 0;
        boolean openingFromOverview = direction > 0 && overviewHeader != null
                && (screen == Screen.BILLS || screen == Screen.QUICK);
        boolean returningToOverview = direction < 0 && mainOverview;
        // Only navigation can keep the displayed book. Edits and lifecycle refreshes reload it.
        boolean reuseBook = readOnlyNavigation || reuseNav || openingFromOverview
                || (returningToOverview && retainedDrawer != null);
        if (!merchantMemoryPage() && (primaryArchive == null || !reuseBook)) {
            retainedDrawer = null;
            overviewDisplay = null;
            entries = ledger.entries();
            accounts = ledger.accounts();
            rules = ledger.rules();
            boolean needsArchive = withNav || screen == Screen.SEARCH || screen == Screen.ASSISTANT;
            primaryArchive = needsArchive ? ledger.extras() : null;
            primaryDemo = needsArchive && ledger.hasDemoData();
        } else if (overviewDrawer != null) {
            retainedDrawer = overviewDrawer;
            overviewDisplay = DemoMode.storage(this, "ledger-display").getAll();
        }
        if (outgoingTabScene != null) finishTabScene(outgoingTabScene);
        BackdropScene outgoing = reuseNav ? scene : null;
        String destination = route(screen, settingsPage, tab);
        if (outgoing != null) {
            pageHost.finish();
            if (overviewHeader != null) pageHost.remember(route(Screen.PRIMARY, settingsPage, 0), outgoing);
            pageHost.tab(destination);
        }
        if (outgoing == null) {
            root = new FrameLayout(this);
            root.setClipChildren(false);
            navigationBar = null;
            navigationSample = null;
            navLens = null;
            searchLens = null;
        }
        scene = new BackdropScene();
        root.addView(scene, 0, new FrameLayout.LayoutParams(-1, -1));
        overviewPalette = null;
        backdrop = new PageBackdrop(this, palette());
        if (calendar) backdrop.setCalendarMonth(month.getMonthValue());
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        overviewHeader = null;
        overviewDrawer = null;

        LinearLayout content = column();
        View insetTarget;
        if (merchantMemoryPage()) {
            // Keep the toolbar and search fixed. Only the merchant list owns vertical scrolling.
            scroll = null;
            scene.addView(content, new FrameLayout.LayoutParams(-1, -1));
            buildSettings(content);
            insetTarget = content;
        } else if (screen == Screen.SEARCH || screen == Screen.ASSISTANT) {
            scroll = null;
            scene.addView(content, new FrameLayout.LayoutParams(-1, -1));
            JSONObject originalTransactions = LedgerBackup.retainedTransactions(primaryArchive);
            if (screen == Screen.SEARCH) {
                new SearchPage(this, entries, accounts, rules, originalTransactions, searchState, new SearchPage.Actions() {
                    @Override public void close() { closeScreen(); }
                    @Override public void entry(Ledger.Entry entry) { openReceipt(entry); }
                    @Override public void bill(Ledger.Rule rule, Ledger.Occurrence next) {
                        if (next != null) openOccurrence(next);
                        else if (!rule.active) showBillDetails(billState(rule, null, null));
                        else editRule(rule);
                    }
                    @Override public void add(BillEditor.Preset preset) {
                        BillEditor.showService(MainActivity.this, accounts, preset, MainActivity.this::saveRule);
                    }
                    @Override public void action(SearchPage.Action action) { searchAction(action); }
                }).show(content);
            } else {
                new AuxPages(this, entries, accounts, rules, budget(), originalTransactions).assistant(content, this::closeScreen, backdrop);
            }
            insetTarget = content;
        } else {
            PageScroll pageScroll = new PageScroll(wallet);
            scroll = pageScroll;
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            if (mainOverview) {
                buildOverview(content);
                pageScroll.drawer = overviewDrawer;
                pageScroll.hero = overviewHero;
                pageScroll.restoreDrawerPosition = overviewScrollPosition;
                // Measure the deck first. Its transparent touch area in the scroll layer then
                // reserves the exact same height, including any extra room for cash.
                FrameLayout body = new FrameLayout(this);
                body.addView(overviewHero, new FrameLayout.LayoutParams(-1, -2));
                body.addView(pageScroll, new FrameLayout.LayoutParams(-1, -1));
                scene.addView(body, new FrameLayout.LayoutParams(-1, -1));
                insetTarget = body;
                addOverviewHeader();
            } else {
                scene.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
                insetTarget = scroll;
                buildPage(content);
            }
            View topFade = null;
            if (edgeContent) {
                topFade = new View(this);
                int tint = calendar ? palette()[0] & 0x00ffffff : ThemeColors.dark(this) ? 0x00242431
                        : wallet ? PageBackdrop.WALLET[0] & 0x00ffffff : report ? 0x00e3e0f3 : 0x00f0f0f2;
                topFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0xff000000 | tint, 0xed000000 | tint, tint}));
                topFade.setAlpha(0f);
                topFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                scene.addView(topFade, new FrameLayout.LayoutParams(-1, dp(36), Gravity.TOP));
            }
            View statusFade = topFade;
            if (wallet) {
                scene.addView(pageScroll.pullViewport, new FrameLayout.LayoutParams(-1, -1));
            }
            scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
                if (statusFade != null) statusFade.setAlpha(Math.min(1f, y / (float) dp(38)));
                refreshNavigation();
                if (wallet && v == scroll) walletScrollPosition = y;
                if (mainOverview && v == scroll && pageScroll.drawerStops != null) {
                    overviewScrollPosition = pageScroll.drawerStops.save(y);
                }
            });
        }
        if (reuseNav) navLens.commitSelection(tab);
        else if (withNav) addNavigation();
        if (outgoing != null) {
            outgoing.acceptsInput = false;
            outgoing.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            outgoing.clearFocus();
            outgoing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            navigationSample.setScenes(scene, outgoing);
        }
        backdrop.setRefreshListener(this::refreshSceneGlass);
        applyInsets(root, insetTarget, mainOverview, edgeContent ? content : null, wallet ? 14 : report || calendar ? 0 : 10);
        if (outgoing == null) {
            if (pageHost == null) {
                pageHost = new PageHost(this);
                setContentView(pageHost);
            }
            pageHost.show(root, destination, direction, wallet);
        }
        updateBackNavigation();
        root.requestApplyInsets();
        updateSystemBars();
        if (outgoing != null) {
            animateTabScene(outgoing);
        }
    }

    private void animateTabScene(FrameLayout outgoing) {
        FrameLayout incoming = scene;
        outgoingTabScene = outgoing;
        incoming.setAlpha(1f);
        if (!ValueAnimator.areAnimatorsEnabled()) {
            finishTabScene(outgoing);
            return;
        }
        if (tab == 0) {
            // Start the fade on the first drawable frame, including after a book refresh.
            ViewTreeObserver observer = incoming.getViewTreeObserver();
            observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    observer.removeOnPreDrawListener(this);
                    if (outgoingTabScene == outgoing && scene == incoming) startTabFade(outgoing);
                    return true;
                }
            });
        } else {
            startTabFade(outgoing);
        }
    }

    private void startTabFade(FrameLayout outgoing) {
        FrameLayout incoming = scene;
        boolean enteringOverview = tab == 0;
        boolean enteringCalendar = tab == 1;
        // Keep the incoming page opaque and fade the obsolete page above it.
        float initialAlpha = enteringOverview ? .08f : enteringCalendar ? .16f : .54f;
        float animatorScale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : android.provider.Settings.Global.getFloat(getContentResolver(),
                        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        // Match the measured crossfade clock on enabled animations, including devices using a half-duration scale.
        long duration = enteringCalendar ? 190 : Math.round(240f / Math.max(.1f, animatorScale));
        outgoing.setAlpha(1f - initialAlpha);
        tabSceneAnimator = ValueAnimator.ofFloat(1f - initialAlpha, 0f).setDuration(duration);
        tabSceneAnimator.setInterpolator(enteringOverview ? new PathInterpolator(.24f, .38f, .26f, 1f)
                : enteringCalendar ? new PathInterpolator(.22f, .61f, .29f, 1f)
                : new PathInterpolator(.11f, .72f, .20f, .85f));
        tabSceneAnimator.addUpdateListener(animation -> {
            if (tabSceneAnimator != animation) return;
            outgoing.setAlpha((float) animation.getAnimatedValue());
            refreshNavigation();
        });
        tabSceneAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (tabSceneAnimator == animation) finishTabScene(outgoing);
            }
        });
        tabSceneCompletion = () -> finishTabScene(outgoing);
        incoming.postOnAnimationDelayed(tabSceneCompletion, Math.round(duration * animatorScale) + 60L);
        tabSceneAnimator.start();
    }

    private void finishTabScene(FrameLayout outgoing) {
        if (outgoingTabScene != outgoing) return;
        outgoingTabScene = null;
        ValueAnimator animator = tabSceneAnimator;
        tabSceneAnimator = null;
        if (tabSceneCompletion != null) {
            scene.removeCallbacks(tabSceneCompletion);
            tabSceneCompletion = null;
        }
        if (animator != null && animator.isStarted()) animator.cancel();
        navigationSample.setScenes(scene, null);
        outgoing.setAlpha(0f);
        outgoing.setVisibility(View.GONE);
        root.removeView(outgoing);
        scene.invalidate();
        root.invalidate();
        refreshNavigation();
    }

    private void buildPage(LinearLayout content) {
        JSONObject archive = screen == Screen.PRIMARY ? primaryArchive : null;
        LedgerPages pages = new LedgerPages(this, entries, accounts, rules, archive == null ? ledger.hasDemoData() : primaryDemo,
                LedgerBackup.retainedTransactions(archive));
        switch (screen) {
            case PRIMARY:
                if (tab == 1) {
                    pages.calendar(content, month, selectedDay, this::changeMonth, day -> selectedDay = day,
                            () -> editEntry(null), this::openReceipt, this::openOccurrence, () -> open(Screen.YEAR), backdrop);
                } else if (tab == 2) {
                    YearMonth from = previousReportMonth;
                    previousReportMonth = null;
                    pages.report(content, reportMonth, annualReport, from, previousAnnualReport,
                            change -> changeReport(reportMonth.plusMonths(change), annualReport),
                            mode -> changeReport(reportMonth, mode), budget(), this::editBudget, backdrop,
                            this::openReceipt, () -> open(Screen.BILLS), this::showWalletAccount, archive);
                } else if (tab == 3) {
                    if (selectedWalletAccountId != 0
                            && accounts.stream().noneMatch(account -> account.id == selectedWalletAccountId)) {
                        selectedWalletAccountId = 0;
                    }
                    BookExtras walletExtras = new BookExtras(ledger, rates, accounts, entries, archive);
                    List<DebtPages.Debt> debtRows = walletExtras.debts();
                    JSONObject walletTransactions = LedgerBackup.retainedTransactions(archive);
                    LinearLayout debts = column();
                    pages.wallet(content, () -> editAccount(null), this::editAccount, this::saveWalletOrder, this::openSettings,
                            selectedWalletAccountId, id -> {
                                selectedWalletAccountId = id;
                                debts.setVisibility(id == 0 ? View.VISIBLE : View.GONE);
                            }, new AccountDetails.Actions() {
                                @Override public void recurring(Ledger.Account account) {
                                    BillEditor.showForAccount(MainActivity.this, accounts, account.id, MainActivity.this::saveRule);
                                }
                                @Override public void sortAccounts() {
                                    WalletReorder.show(MainActivity.this, accounts, MainActivity.this::saveWalletOrder);
                                }
                                @Override public void repay(Ledger.Account account) { repayCredit(account); }
                                @Override public void adjustBalance(Ledger.Account account) { adjustAccountBalance(account); }
                                @Override public void editAccount(Ledger.Account account) { MainActivity.this.editAccount(account); }
                                @Override public void openEntry(Ledger.Entry entry) { openReceipt(entry); }
                                @Override public String debtTitle(Ledger.Entry source) {
                                    DebtPages.Debt debt = findDebt(debtRows, walletExtras.internalIdForPayment(source));
                                    return debt == null ? "" : debt.name;
                                }
                                @Override public boolean isCreditRepayment(Ledger.Entry source) {
                                    return OverviewEntryDetail.isCreditRepayment(source, transferCompanion(source),
                                            accounts, walletTransactions);
                                }
                            }, debtRows, this::render, this::refreshNavigation);
                    buildWalletDebts(debts, debtRows);
                    debts.setVisibility(selectedWalletAccountId <= 0 ? View.VISIBLE : View.GONE);
                    add(content, debts, 0);
                }
                add(content, new View(this), 0, tab == 2 ? 112 : 88);
                break;
            case YEAR:
                pages.calendarYear(content, calendarYear, month, this::closeScreen, change -> {
                    calendarYear += change;
                    render(true);
                }, period -> {
                    month = period;
                    selectedDay = calendarLandingDay(period);
                    closeScreen();
                }, backdrop);
                break;
            case SETTINGS: buildSettings(content); break;
            case BILLS: buildBills(content); break;
            case QUICK: buildQuick(content); break;
            case DEBTS: buildDebts(content); break;
            case DEBT_DETAIL: buildDebtDetail(content); break;
            default: throw new IllegalStateException("Unexpected page " + screen);
        }
    }

    private void applyInsets(FrameLayout frame, View target, boolean overview, View edgeContent, int edgeGap) {
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            int keyboard;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets system = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = system.top;
                bottom = system.bottom;
                keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getStableInsetBottom();
                keyboard = insets.getSystemWindowInsetBottom();
            }
            if (target instanceof PageScroll) ((PageScroll) target).setPullStatusInset(top);
            FrameLayout.LayoutParams content = (FrameLayout.LayoutParams) target.getLayoutParams();
            int topMargin = edgeContent == null
                    ? top + (overview ? dp(OVERVIEW_HEADER_HEIGHT - OverviewHero.TOP_INTERACTION_INSET_DP) : 0) : 0;
            if (edgeContent != null) {
                int edgeTop = top + dp(edgeGap);
                if (edgeContent.getPaddingTop() != edgeTop) {
                    edgeContent.setPadding(edgeContent.getPaddingLeft(), edgeTop,
                            edgeContent.getPaddingRight(), edgeContent.getPaddingBottom());
                }
            }
            int bottomMargin = screen == Screen.ASSISTANT || screen == Screen.SEARCH || merchantMemoryPage()
                    ? Math.max(bottom, keyboard) : bottom;
            if (content.topMargin != topMargin || content.bottomMargin != bottomMargin) {
                content.topMargin = topMargin;
                content.bottomMargin = bottomMargin;
                target.setLayoutParams(content);
            }
            if (overviewHeader != null) {
                FrameLayout.LayoutParams header = (FrameLayout.LayoutParams) overviewHeader.getLayoutParams();
                if (header.topMargin != top) {
                    header.topMargin = top;
                    overviewHeader.setLayoutParams(header);
                }
            }
            if (navigationBar != null) {
                View navigation = navigationBar;
                FrameLayout.LayoutParams nav = (FrameLayout.LayoutParams) navigation.getLayoutParams();
                int navBottom = Math.max(bottom + dp(5), dp(10));
                if (nav.bottomMargin != navBottom) {
                    nav.bottomMargin = navBottom;
                    navigation.setLayoutParams(nav);
                    refreshNavigation();
                }
            }
            return insets;
        });
    }

    private int[] palette() {
        if (screen == Screen.DEBT_DETAIL) {
            DebtPages.Debt debt = currentDebt();
            if (debt != null) return DebtPages.detailPalette(debt);
        }
        boolean dark = ThemeColors.dark(this);
        if (screen == Screen.PRIMARY && tab == 0) {
            if (overviewPalette != null) return overviewPalette;
            return dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM;
        }
        if (dark) {
            if (screen == Screen.PRIMARY) {
                switch (tab) {
                    case 1: return PageBackdrop.DARK_CALENDAR;
                    case 2: return PageBackdrop.DARK_REPORT;
                    case 3: return PageBackdrop.DARK_WALLET;
                }
            }
            return PageBackdrop.DARK_NEUTRAL;
        }
        if (screen == Screen.DEBTS) return PageBackdrop.ASSISTANT;
        if (screen == Screen.ASSISTANT) return PageBackdrop.ASSISTANT;
        if (screen == Screen.YEAR) return PageBackdrop.CALENDAR_YEAR;
        if (screen != Screen.PRIMARY) return PageBackdrop.NEUTRAL;
        switch (tab) {
            case 1: return PageBackdrop.CALENDAR;
            case 2: return PageBackdrop.REPORT;
            default: return PageBackdrop.WALLET;
        }
    }

    private void updateSystemBars() {
        boolean dark = ThemeColors.dark(this);
        boolean lightIndicators = dark || screen == Screen.YEAR || screen == Screen.DEBT_DETAIL
                || (screen == Screen.PRIMARY && tab < 2 && (tab != 0 || !overviewHero.lightCashBackground()));
        View windowRoot = root;
        windowRoot.post(() -> {
            if (root != windowRoot) return;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = windowRoot.getWindowInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    int color = dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    if (!lightIndicators) color |= WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    controller.setSystemBarsAppearance(color, mask);
                }
            } else {
                getWindow().setStatusBarColor(palette()[0]);
                getWindow().setNavigationBarColor(dark ? PageBackdrop.DARK_NEUTRAL[0] : PAPER);
                int flags = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                if (!lightIndicators) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        });
    }

    private void addOverviewHeader() {
        LinearLayout header = row();
        // Let the circular glass buttons cast their shadows into the header margins.
        header.setClipChildren(false);
        header.setClipToPadding(false);
        header.setGravity(Gravity.TOP);
        padding(header, 22, 13, 16, 0);
        FrameLayout titleStack = new FrameLayout(this);
        titleStack.setPivotX(0);
        titleStack.setPivotY(0);
        titleStack.setClipChildren(false);
        titleStack.setClipToPadding(false);
        previousOverviewLabels = overviewLabelColumn();
        previousOverviewLabels.setVisibility(View.INVISIBLE);
        previousOverviewLabels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        titleStack.addView(previousOverviewLabels, new FrameLayout.LayoutParams(-1, -2));
        overviewLabels = overviewLabelColumn();
        overviewTitle = (TextView) overviewLabels.getChildAt(0);
        overviewDate = (TextView) overviewLabels.getChildAt(1);
        titleStack.addView(overviewLabels, new FrameLayout.LayoutParams(-1, -2));
        header.addView(titleStack, new LinearLayout.LayoutParams(0, -2, 1));
        int iconInk = overviewHero.lightCashBackground() ? 0xff222630 : Color.WHITE;
        GlassSurface assistant = glassButton("assistant", "助手", iconInk, 46, this::openAssistant);
        assistant.styleControl(iconInk == Color.WHITE);
        assistant.setTint(overviewGlassTint());
        assistant.setBackdrop(backdrop);
        header.addView(assistant);
        space(header, 14);
        GlassSurface add = glassButton("add", "记一笔", iconInk, 46, () -> editEntry(null));
        add.styleControl(iconInk == Color.WHITE);
        add.setTint(overviewGlassTint());
        add.setBackdrop(backdrop);
        header.addView(add);
        overviewHeader = header;
        scene.addView(header, new FrameLayout.LayoutParams(-1, dp(OVERVIEW_HEADER_HEIGHT), Gravity.TOP));
        updateOverviewTitle(false);
    }

    private LinearLayout overviewLabelColumn() {
        LinearLayout title = column();
        boolean light = overviewHero.lightCashBackground();
        TextView heading = label("", 35, light ? 0xff17181c : Color.WHITE, true);
        heading.setTypeface(ReferenceAssets.text(this, 700));
        heading.setTranslationY(-dp(5));
        TextView date = label("", 15, light ? 0xff515661 : 0xfff5efec, true);
        date.setTypeface(ReferenceAssets.text(this, 500));
        date.setTranslationY(-dp(12));
        title.addView(heading);
        add(title, date, 5);
        return title;
    }

    private int overviewDrawerTint() {
        return ThemeColors.dark(this) ? OverviewPalette.shade(overviewPalette[1], 24, 39)
                : OverviewPalette.shade(overviewPalette[1], 220, 247);
    }

    private int overviewGlassTint() {
        if (overviewHero.lightCashBackground()) return 0x6fffffff;
        if (ThemeColors.dark(this)) return 0x16ffffff;
        return 0x44000000 | (OverviewPalette.shade(overviewPalette[1], 170, 247) & 0x00ffffff);
    }

    private void updateOverviewTitle(boolean animated) {
        long days = ChronoUnit.DAYS.between(overviewDay, LocalDate.now());
        String heading = days == 0 ? "今天" : days == 1 ? "昨天" : days == -1 ? "明天"
                : days > 0 ? days + " 天前" : -days + " 天后";
        if (animated && ValueAnimator.areAnimatorsEnabled()) {
            LinearLayout previous = previousOverviewLabels;
            previous.animate().cancel();
            overviewLabels.animate().cancel();
            ((TextView) previous.getChildAt(0)).setText(overviewTitle.getText());
            ((TextView) previous.getChildAt(1)).setText(overviewDate.getText());
            previous.setVisibility(View.VISIBLE);
            previous.setAlpha(overviewLabels.getAlpha());
            previous.setTranslationY(overviewLabels.getTranslationY());
            previous.animate().translationY(dp(15)).alpha(0).setDuration(184)
                    .withEndAction(() -> previous.setVisibility(View.INVISIBLE)).start();
            overviewLabels.setAlpha(.44f);
            overviewLabels.setTranslationY(-dp(6));
            overviewLabels.animate().translationY(0).alpha(1).setDuration(168)
                    .setInterpolator(new PathInterpolator(.19f, .72f, .22f, 1f)).start();
        }
        overviewTitle.setText(heading);
        overviewDate.setText(overviewDay.format(FULL_DAY));
    }

    private void setOverviewDay(LocalDate date, OverviewHero hero) {
        if (hero == null || hero != overviewHero || overviewHeader == null) return;
        boolean changed = !date.equals(overviewDay);
        overviewDay = date;
        if (changed) updateOverviewTitle(true);
        int[] nextPalette = hero.backdropPalette(date);
        if (java.util.Arrays.equals(overviewPalette, nextPalette)) return;
        overviewPalette = nextPalette;
        backdrop.moveTo(overviewPalette);
        if (Build.VERSION.SDK_INT < 30) getWindow().setStatusBarColor(overviewPalette[0]);
        if (overviewDrawer != null) overviewDrawer.setDrawerTint(overviewDrawerTint());
        if (overviewHeader instanceof LinearLayout) {
            LinearLayout header = (LinearLayout) overviewHeader;
            for (int i = 0; i < header.getChildCount(); i++) {
                View child = header.getChildAt(i);
                if (child instanceof GlassSurface) {
                    GlassSurface lens = (GlassSurface) child;
                    lens.setTint(overviewGlassTint());
                    lens.refreshBackdrop();
                }
            }
        }
    }

    private void addNavigation() {
        LinearLayout bar = row();
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        navigationBar = bar;
        // Preserve the edges of vertical bars and marks underneath the shared rail.
        navigationSample = new GlassSurface.SceneSample(bar, scene, 4.4f, .76f, true);
        NavigationTabs tabs = new NavigationTabs();
        navLens = tabs;
        tabs.setBackdropSample(navigationSample);
        tabs.movingLens.setBackdropSample(navigationSample);
        bar.addView(tabs, new LinearLayout.LayoutParams(0, dp(NAV_HEIGHT), 1));
        space(bar, 12);
        searchLens = glassButton("search", "搜索流水", INK, NAV_HEIGHT, () -> open(Screen.SEARCH));
        searchLens.setBackdropSample(navigationSample);
        searchLens.setTint(0x20ffffff);
        searchLens.setOptics(4.2f, 11.5f);
        searchLens.setThickness(1.08f);
        searchLens.setRimWidth(.68f);
        searchLens.setWhiteRim(1f);
        searchLens.setColorDetail(.55f);
        searchLens.setLowerRim(.22f);
        boolean dark = ThemeColors.dark(this);
        searchLens.setSoftShadow(dark ? 2.5f : 4.5f, dark ? Color.BLACK : 0xff5e5a66);
        bar.addView(searchLens);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, dp(NAV_HEIGHT), Gravity.BOTTOM);
        placement.setMargins(dp(16), 0, dp(16), dp(10));
        root.addView(bar, placement);
    }

    private void refreshNavigation() {
        if (navLens != null) {
            navLens.refreshBackdrop();
            navLens.movingLens.refreshBackdrop();
        }
        if (searchLens != null) searchLens.refreshBackdrop();
    }

    private final class BackdropScene extends FrameLayout {
        private boolean acceptsInput = true;

        BackdropScene() {
            super(MainActivity.this);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return acceptsInput && super.dispatchTouchEvent(event);
        }

        @Override public void onDescendantInvalidated(View child, View target) {
            super.onDescendantInvalidated(child, target);
            if (navigationSample != null && navigationSample.affectsSample(this, target)) refreshNavigation();
        }
    }

    private void refreshSceneGlass() {
        refreshNavigation();
        if (overviewHeader instanceof LinearLayout) {
            LinearLayout header = (LinearLayout) overviewHeader;
            for (int i = 0; i < header.getChildCount(); i++) {
                View child = header.getChildAt(i);
                if (child instanceof GlassSurface) ((GlassSurface) child).refreshBackdrop();
            }
        }
    }

    private final class PageScroll extends ScrollView {
        private static final float WALLET_PULL_DIAMETER_DP = 41f;
        private float lastY;
        private OverviewPanel drawer;
        private OverviewHero hero;
        private OverviewDrawer drawerStops;
        private int restoreDrawerPosition;
        private int restoreWalletOffset;
        private int interruptedTarget = -1;
        private final Runnable finishCashFling = this::finishCashFling;
        private VelocityTracker drawerVelocity;
        private boolean drawerDragged;
        private final Path drawerViewport = new Path();
        private final float[] drawerCorners = new float[8];
        private final FrameLayout pullViewport;
        private final WalletArtwork.PullIndicator pullIndicator;
        private final PathInterpolator pullRelease = new PathInterpolator(.18f, .72f, .28f, 1f);
        private final Runnable restHeldWallet = this::restHeldWallet;
        private ValueAnimator walletRecovery;
        private int walletPointer = -1;
        private float walletStartX, walletStartY, walletPull, walletLastDelta;
        private boolean walletStartsAtTop, walletFlingToTop;

        PageScroll(boolean wallet) {
            super(MainActivity.this);
            restoreWalletOffset = wallet ? walletScrollPosition : 0;
            java.util.Arrays.fill(drawerCorners, 0, 4, dp(OverviewPanel.DRAWER_RADIUS_DP));
            pullViewport = wallet ? new FrameLayout(MainActivity.this) : null;
            int pullSize = dp(WALLET_PULL_DIAMETER_DP);
            pullIndicator = wallet ? new WalletArtwork.PullIndicator(MainActivity.this, pullSize, dp(5)) : null;
            if (pullViewport != null) {
                pullViewport.setClipToPadding(true);
                pullViewport.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                pullViewport.addView(pullIndicator,
                        new FrameLayout.LayoutParams(pullSize, pullSize, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            }
        }

        private void setPullStatusInset(int inset) {
            if (pullViewport != null && pullViewport.getPaddingTop() != inset) {
                pullViewport.setPadding(0, inset, 0, 0);
            }
        }

        private int pinnedDrawerOffset() {
            return drawer == null ? -1 : getScrollY() + dp(OVERVIEW_DRAWER_INSET_DP) - drawer.getTop();
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int saved = drawerStops == null ? restoreDrawerPosition : drawerStops.save(getScrollY());
            super.onLayout(changed, left, top, right, bottom);
            // Restore before the first draw. Posting this produces one frame at the top
            // when a freshly loaded wallet replaces the page visible under the gesture.
            if (restoreWalletOffset > 0 && getHeight() > 0) {
                scrollTo(0, restoreWalletOffset);
                restoreWalletOffset = 0;
                if (this == scroll) walletScrollPosition = getScrollY();
            }
            if (drawer == null) return;
            int pinned = drawer.getTop() - dp(OVERVIEW_DRAWER_INSET_DP);
            if (drawerStops == null || drawerStops.rest != hero.cashTravel() || drawerStops.pinned != pinned) {
                drawerStops = new OverviewDrawer(hero.cashTravel(), pinned);
                scrollTo(0, drawerStops.restore(saved));
                if (this == scroll) overviewScrollPosition = drawerStops.save(getScrollY());
            }
            updateDrawer();
        }

        private void updateDrawer() {
            drawer.setPinnedOffset(Math.max(0, pinnedDrawerOffset()));
            if (hero.showsCash()) {
                hero.setDrawerScroll(getScrollY());
                if (hero == overviewHero && overviewLabels != null) {
                    View labels = (View) overviewLabels.getParent();
                    float size = 1f - .18f * hero.cashReveal();
                    labels.setScaleX(size);
                    labels.setScaleY(size);
                }
                drawer.setCashReveal(getScrollY(), hero.cashTravel());
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (pinnedDrawerOffset() < 0) {
                super.dispatchDraw(canvas);
                return;
            }
            int save = canvas.save();
            int left = getScrollX();
            int top = getScrollY();
            drawerViewport.rewind();
            drawerViewport.addRoundRect(left, top + dp(OVERVIEW_DRAWER_INSET_DP),
                    left + getWidth(), top + getHeight(), drawerCorners, Path.Direction.CW);
            canvas.clipPath(drawerViewport);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (drawer != null && action == MotionEvent.ACTION_DOWN) {
                if (pinnedDrawerOffset() >= 0 && event.getY() < dp(OVERVIEW_DRAWER_INSET_DP)) return false;
                // Stop an in-flight snap before the next gesture computes its first delta.
                removeCallbacks(finishCashFling);
                interruptedTarget = -1;
                if (drawerAnimator != null && drawerAnimator.isRunning()) {
                    interruptedTarget = drawerStops.restore(drawerSettleTarget);
                    drawerAnimator.cancel();
                }
                releaseDrawerVelocity();
                drawerVelocity = VelocityTracker.obtain();
                drawerDragged = false;
            }
            if (drawerVelocity != null) drawerVelocity.addMovement(event);
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || !handled) {
                releaseDrawerVelocity();
                if (interruptedTarget >= 0 && !drawerDragged && this == scroll) {
                    animateDrawerTo(this, interruptedTarget);
                }
                interruptedTarget = -1;
            }
            return handled;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                lastY = event.getY();
                if (pullIndicator != null) beginWalletTouch(event);
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            View content = getChildAt(0);
            if (content == null) return super.onTouchEvent(event);
            if (pullIndicator != null) return onWalletTouch(event, content);
            int action = event.getActionMasked();
            int before = getScrollY();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    lastY = event.getY();
                    content.animate().cancel();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float delta = event.getY() - lastY;
                    lastY = event.getY();
                    float previous = content.getTranslationY();
                    boolean overscroll = (delta > 0 && !canScrollVertically(-1))
                            || (delta < 0 && !canScrollVertically(1));
                    if (overscroll || previous != 0f) {
                        content.animate().cancel();
                        float next = previous + delta * .25f;
                        if (!overscroll && Math.signum(next) != Math.signum(previous)) next = 0f;
                        content.setTranslationY(Math.max(-dp(18), Math.min(dp(18), next)));
                        refreshNavigation();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (content.getTranslationY() != 0f) {
                        content.animate().translationY(0f).setDuration(235)
                                .setInterpolator(new PathInterpolator(.18f, .74f, .24f, 1))
                                .setUpdateListener(animator -> refreshNavigation()).start();
                    }
                    if (settleDraggedDrawer(event)) return true;
                    break;
                default: break;
            }
            boolean handled = super.onTouchEvent(event);
            if (drawer != null && action == MotionEvent.ACTION_MOVE && getScrollY() != before) drawerDragged = true;
            return handled;
        }

        private boolean settleDraggedDrawer(MotionEvent event) {
            if (drawerStops == null || !drawerDragged) return false;
            int position = getScrollY();
            if (position <= 0 || position >= drawerStops.pinned) return false;

            float velocity = 0;
            if (drawerVelocity != null && event.getActionMasked() == MotionEvent.ACTION_UP) {
                drawerVelocity.computeCurrentVelocity(1000);
                velocity = drawerVelocity.getYVelocity(event.getPointerId(0));
            }
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.onTouchEvent(cancel);
            cancel.recycle();
            animateDrawerTo(this, drawerStops.settle(position, velocity));
            return true;
        }

        private void releaseDrawerVelocity() {
            if (drawerVelocity == null) return;
            drawerVelocity.recycle();
            drawerVelocity = null;
        }

        // A fling released deep in the list can coast past the pinned stop after ACTION_UP.
        // Let ScrollView finish before snapping, so the panel never rests half faded.
        private void finishCashFling() {
            if (this != scroll || drawerVelocity != null || drawerAnimator != null && drawerAnimator.isRunning()) return;
            int y = getScrollY();
            if (y > 0 && y < drawerStops.pinned && y != drawerStops.rest) {
                animateDrawerTo(this, drawerStops.settle(y, 0));
            }
        }

        private void beginWalletTouch(MotionEvent event) {
            removeCallbacks(restHeldWallet);
            walletPointer = event.getPointerId(0);
            walletStartX = event.getX();
            walletStartY = lastY = event.getY();
            walletPull = walletLastDelta = 0f;
            walletStartsAtTop = getScrollY() == 0;
            walletFlingToTop = false;
            if (walletRecovery != null) {
                walletRecovery.cancel();
                walletRecovery = null;
            }
            View content = getChildAt(0);
            if (content != null) {
                content.animate().cancel();
                content.setTranslationY(0f);
            }
            pullIndicator.update(0, 0, 0);
        }

        private boolean onWalletTouch(MotionEvent event, View content) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && walletPointer == -1) beginWalletTouch(event);
            if (action == MotionEvent.ACTION_UP) {
                walletFlingToTop = getScrollY() > 0 && walletLastDelta > 0f && event.getY() > walletStartY;
            }
            int before = getScrollY();
            boolean handled = super.onTouchEvent(event);
            int pointer = event.findPointerIndex(walletPointer);
            if (action == MotionEvent.ACTION_MOVE && pointer >= 0) {
                float x = event.getX(pointer), y = event.getY(pointer);
                float delta = y - lastY;
                walletLastDelta = delta;
                lastY = y;
                if (getScrollY() == 0 && Math.abs(y - walletStartY) > Math.abs(x - walletStartX) * 1.12f
                        && (walletPull > 0f || delta > before)) {
                    walletPull = Math.max(0f, walletPull + delta - before);
                    drawWalletPull(content);
                } else if (walletPull > 0f) {
                    walletPull = 0f;
                    drawWalletPull(content);
                } else if ((delta < 0 && !canScrollVertically(1)) || content.getTranslationY() < 0) {
                    float next = content.getTranslationY() + delta * .25f;
                    content.setTranslationY(Math.max(-dp(18), Math.min(0, next)));
                    refreshNavigation();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == walletPointer) {
                boolean refresh = action == MotionEvent.ACTION_UP && walletStartsAtTop && walletPull >= dp(108);
                walletPointer = -1;
                removeCallbacks(restHeldWallet);
                content.animate().cancel();
                settleWalletPull(content, walletPull > 0f);
                walletPull = 0f;
                if (refresh) refreshRates(false);
            }
            return handled;
        }

        private void drawWalletPull(View content) {
            float shift = walletStartsAtTop ? Math.min(dp(11), Math.max(0f, walletPull - dp(102)) * .24f)
                    : Math.min(dp(30), walletPull * .215f);
            removeCallbacks(restHeldWallet);
            content.animate().cancel();
            content.setTranslationY(shift);
            if (walletStartsAtTop) {
                float center = Math.min(dp(72), (walletPull - dp(55)) * .74f);
                pullIndicator.update(center, center > -dp(WALLET_PULL_DIAMETER_DP * .5f) ? 1f : 0f,
                        Math.min(1f, walletPull / dp(135)));
                if (shift > 0f) postDelayed(restHeldWallet, 80L);
            }
            refreshNavigation();
        }

        private void restHeldWallet() {
            View content = getChildAt(0);
            if (walletPointer == -1 || content == null) return;
            content.animate().translationY(0f).setDuration(120).setInterpolator(pullRelease)
                    .setUpdateListener(frame -> refreshNavigation()).start();
        }

        private void settleWalletPull(View content, boolean releasedPull) {
            float shift = content.getTranslationY();
            float size = pullIndicator.getVisibility() == View.VISIBLE ? pullIndicator.getScaleX() : 0f;
            float center = pullIndicator.getTranslationY() + pullIndicator.getHeight() * .5f;
            if (shift == 0f && size == 0f) return;
            if (walletRecovery != null) walletRecovery.cancel();
            if (!ValueAnimator.areAnimatorsEnabled()) {
                content.setTranslationY(0f);
                pullIndicator.update(0, 0, 0);
                refreshNavigation();
                return;
            }
            boolean settlingBody = releasedPull && shift > dp(3);
            boolean crossedTop = settlingBody && !walletStartsAtTop;
            int hold = settlingBody ? (crossedTop ? 240 : 220) : 0;
            int release = settlingBody ? (crossedTop ? 630 : 420) : 240;
            int duration = hold + release;
            double restDecay = Math.exp(-4d);
            ValueAnimator recovery = ValueAnimator.ofFloat(0f, duration).setDuration(duration);
            walletRecovery = recovery;
            recovery.setInterpolator(input -> input);
            recovery.addUpdateListener(frame -> {
                float elapsed = (float) frame.getAnimatedValue();
                float phase = Math.max(0f, Math.min(1f, (elapsed - hold) / release));
                float remainder = settlingBody
                        ? (float) ((Math.exp(-4d * phase) - restDecay) / (1d - restDecay))
                        : 1f - pullRelease.getInterpolation(phase);
                content.setTranslationY(shift * remainder);
                if (size > 0f) {
                    float spinner = pullRelease.getInterpolation(Math.min(1f, elapsed / 240f));
                    pullIndicator.update(center + (-dp(22) - center) * spinner, spinner < 1f ? size : 0f, spinner);
                }
                if (elapsed == duration && walletRecovery == recovery) walletRecovery = null;
                refreshNavigation();
            });
            recovery.start();
        }

        @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) {
            super.onScrollChanged(x, y, oldX, oldY);
            if (drawer != null) updateDrawer();
            if (drawerStops != null && drawerStops.rest > 0 && drawerVelocity == null
                    && (drawerAnimator == null || !drawerAnimator.isRunning())) {
                removeCallbacks(finishCashFling);
                if (y > 0 && y < drawerStops.pinned && y != drawerStops.rest) postDelayed(finishCashFling, 100);
            }
            if (pullIndicator == null || y != 0 || oldY <= 0 || !walletFlingToTop || walletPointer != -1) return;
            walletFlingToTop = false;
            View content = getChildAt(0);
            if (content != null && ValueAnimator.areAnimatorsEnabled()) {
                content.setTranslationY(dp(3));
                settleWalletPull(content, false);
            }
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(finishCashFling);
            removeCallbacks(restHeldWallet);
            if (walletRecovery != null) walletRecovery.cancel();
            releaseDrawerVelocity();
            super.onDetachedFromWindow();
        }
    }

    private GlassSurface glassButton(String name, String accessibility, int color, int size, Runnable action) {
        GlassSurface button = new GlassSurface(this, size / 2f);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        button.setContentDescription(accessibility);
        button.setOnClickListener(v -> action.run());
        button.setOptics(5, 9.5f);
        button.setThickness(1.12f);
        boolean overview = screen == Screen.PRIMARY && tab == 0 && size != NAV_HEIGHT;
        if (overview) button.setRimWidth(ThemeColors.dark(this) ? .78f : .88f);
        Icon icon = new Icon(name, ThemeColors.text(this, color));
        int glyph = size == NAV_HEIGHT ? 27 : 24;
        button.addView(icon, new FrameLayout.LayoutParams(dp(glyph), dp(glyph), Gravity.CENTER));
        button.setSoftShadow(overview ? 6.5f : 8f, 0xff514656);
        return button;
    }

    private final class NavigationTabs extends GlassSurface {
        private static final int LIFT_HEIGHT = 67;
        private final String[] iconNames = {"overview", "calendar", "report", "wallet"};
        private final LinearLayout labels;
        private final View selectedPlate;
        private final GlassSurface movingLens;
        private final LinearLayout movingLabel;
        private final FrameLayout movingGlyph;
        private final TextView movingText;
        private final Icon[] navIcons = new Icon[TABS.length];
        private final TextView[] navLabels = new TextView[TABS.length];
        private final int touchSlop = ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
        private final int ink = ThemeColors.text(MainActivity.this, INK);
        private final int blue = ThemeColors.text(MainActivity.this, BLUE);
        private float downX, downY, pointerX, pointerY, dragOffset, center, lift;
        private boolean touching, dragging, raisedByHold;
        private int preview = tab;
        private ValueAnimator movement;
        private final Runnable raiseSelection = this::beginHold;

        NavigationTabs() {
            super(MainActivity.this, NAV_HEIGHT / 2f);
            boolean dark = ThemeColors.dark(MainActivity.this);
            setClipToPadding(false);
            setTint(0x18ffffff);
            setOptics(4.3f, 12f);
            setThickness(1.1f);
            setRimWidth(.78f);
            setWhiteRim(1f);
            setColorDetail(.72f);
            setPressGain(.28f);
            setSoftShadow(dark ? 3.5f : 7f, dark ? Color.BLACK : 0xff615e66);
            selectedPlate = new View(MainActivity.this);
            selectedPlate.setBackground(shape(dark ? 0x389b9bad : 0x1961616b, 26));
            FrameLayout.LayoutParams highlight = new FrameLayout.LayoutParams(1, -1);
            highlight.setMargins(0, dp(6), 0, dp(6));
            addView(selectedPlate, highlight);
            labels = row();
            padding(labels, 4, 0, 4, 0);
            addView(labels, new FrameLayout.LayoutParams(-1, -1));
            for (int index = 0; index < TABS.length; index++) {
                int destination = index;
                LinearLayout item = column();
                item.setGravity(Gravity.CENTER);
                item.setContentDescription(TABS[index]);
                item.setSelected(tab == index);
                Icon glyph = new Icon(iconNames[index], tab == index ? blue : ink);
                navIcons[index] = glyph;
                item.addView(glyph, new LinearLayout.LayoutParams(dp(23), dp(23)));
                TextView text = label(TABS[index], 10.8f, tab == index ? blue : ink, true);
                text.setTypeface(ReferenceAssets.text(MainActivity.this, 700));
                text.setGravity(Gravity.CENTER);
                text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                navLabels[index] = text;
                add(item, text, 3);
                item.setOnClickListener(v -> settle(destination, true));
                labels.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
            }

            movingLens = new GlassSurface(MainActivity.this, LIFT_HEIGHT / 2f);
            movingLens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            movingLens.setTint(0x27ffffff);
            movingLens.setOptics(5f, 11.4f);
            movingLens.setThickness(1.41f);
            movingLens.setRimWidth(.87f);
            movingLens.setWhiteRim(.82f, .40f);
            movingLens.setColorDetail(.45f);
            movingLens.setLowerRim(.35f);
            movingLens.setSoftShadow(4.5f, dark ? Color.BLACK : 0xff565161);
            movingLabel = column();
            movingLabel.setGravity(Gravity.CENTER);
            movingGlyph = new FrameLayout(MainActivity.this);
            movingLabel.addView(movingGlyph, new LinearLayout.LayoutParams(dp(30), dp(30)));
            movingText = label(TABS[tab], 12.6f, blue, true);
            movingText.setTypeface(ReferenceAssets.text(MainActivity.this, 700));
            movingText.setGravity(Gravity.CENTER);
            add(movingLabel, movingText, 3);
            movingLens.addView(movingLabel, new FrameLayout.LayoutParams(-1, -1));
            movingLens.refractForeground(labels, movingLabel);
            addView(movingLens, new FrameLayout.LayoutParams(1, dp(LIFT_HEIGHT), Gravity.CENTER_VERTICAL));
            movingLens.setVisibility(INVISIBLE);
            updatePreview(tab);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = Math.max(1, (MeasureSpec.getSize(widthSpec) - dp(8)) / TABS.length);
            selectedPlate.getLayoutParams().width = width;
            movingLens.getLayoutParams().width = Math.round(width * 1.44f);
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            positionLens(centerOf(tab), 0f);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            pointerX = event.getX();
            pointerY = event.getY();
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = pointerX;
                downY = pointerY;
                dragging = false;
                touching = true;
                if (targetTab(downX) == tab) postDelayed(raiseSelection, 32);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touching = false;
                removeCallbacks(raiseSelection);
            }
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_DOWN && !handled) {
                touching = false;
                removeCallbacks(raiseSelection);
            }
            if (!touching && raisedByHold) settle(tab, false);
            return handled;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
            float horizontal = Math.abs(pointerX - downX);
            float vertical = Math.abs(pointerY - downY);
            if (horizontal > touchSlop && horizontal > vertical * 1.2f) {
                removeCallbacks(raiseSelection);
                stopMovement();
                dragOffset = targetTab(downX) == tab ? center - downX : 0f;
                dragging = true;
                return true;
            }
            if (vertical > touchSlop) {
                removeCallbacks(raiseSelection);
                if (raisedByHold) settle(tab, false);
            }
            return false;
        }

        private void beginHold() {
            if (!touching || dragging || !ValueAnimator.areAnimatorsEnabled()) return;
            stopMovement();
            raisedByHold = true;
            updatePreview(tab);
            float startLift = lift;
            float start = center;
            movement = ValueAnimator.ofFloat(0f, 1f).setDuration(132);
            movement.setInterpolator(new PathInterpolator(.15f, .75f, .24f, 1f));
            movement.addUpdateListener(animation -> {
                float phase = (float) animation.getAnimatedValue();
                positionLens(start + (centerOf(tab) - start) * phase, startLift + (1f - startLift) * phase);
            });
            movement.start();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        float targetX = pointerX + dragOffset;
                        float boundedX = Math.max(centerOf(0), Math.min(centerOf(TABS.length - 1), targetX));
                        float centerX = boundedX + Math.max(-dp(7), Math.min(dp(7), (targetX - boundedX) * .18f));
                        int destination = targetTab(centerX);
                        if (destination != preview) {
                            updatePreview(destination);
                            if (vibration()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                        float dragLift = Math.min(1f, .58f + Math.abs(pointerX - downX) / dp(29f));
                        positionLens(centerX, Math.max(lift, dragLift));
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        int destination = targetTab(pointerX + dragOffset);
                        dragging = false;
                        settle(destination, true);
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        settle(tab, false);
                    }
                    return true;
                default: break;
            }
            return super.onTouchEvent(event);
        }

        private int targetTab(float x) {
            return Math.min(TABS.length - 1, Math.max(0, (int) ((x - dp(4)) / Math.max(1, itemWidth()))));
        }

        private int itemWidth() {
            return selectedPlate.getLayoutParams().width;
        }

        private float centerOf(int destination) {
            return dp(4) + (destination + .5f) * itemWidth();
        }

        private void updatePreview(int destination) {
            if (destination == preview && movingGlyph.getChildCount() > 0) return;
            preview = destination;
            for (int i = 0; i < navIcons.length; i++) {
                int color = i == destination ? blue : ink;
                navIcons[i].setColor(color);
                navLabels[i].setTextColor(color);
            }
            movingGlyph.removeAllViews();
            Icon glyph = new Icon(iconNames[destination], blue);
            glyph.setScaleX(1.10f);
            glyph.setScaleY(1.10f);
            movingGlyph.addView(glyph, new FrameLayout.LayoutParams(-1, -1));
            movingText.setText(TABS[destination]);
            movingLens.refreshForeground();
        }

        private void commitSelection(int destination) {
            for (int i = 0; i < TABS.length; i++) labels.getChildAt(i).setSelected(i == destination);
            if (preview != destination || movement == null || !movement.isRunning()) {
                stopMovement();
                updatePreview(destination);
                positionLens(centerOf(destination), 0f);
            }
        }

        private void positionLens(float centerX, float amount) {
            center = centerX;
            lift = amount;
            selectedPlate.setTranslationX(centerX - itemWidth() * .5f);
            selectedPlate.setAlpha(1f - amount);
            movingLens.setVisibility(amount > 0f ? VISIBLE : INVISIBLE);
            if (amount <= 0f) return;
            movingLens.setTranslationX(centerX - movingLens.getLayoutParams().width * .5f);
            movingLens.setScaleX(.8f + amount * .2f);
            movingLens.setScaleY(.81f + amount * .19f);
            movingLens.setAlpha(Math.min(1f, amount * 2f));
            movingLens.setElevation(dp(1.5f + amount * 3f));
            movingLens.setThickness(1.10f + amount * .31f);
            float glassX = movingLens.getWidth() * .5f + (pointerX - centerX) / movingLens.getScaleX();
            float glassY = movingLens.getHeight() * .5f + (pointerY - getHeight() * .5f) / movingLens.getScaleY();
            movingLens.setGesturePressure(glassX, glassY, touching ? amount * .72f : 0f);
            float labelOffset = (centerOf(preview) - centerX) * .50f;
            movingLabel.setTranslationX(Math.max(-dp(19), Math.min(dp(19), labelOffset)));
        }

        private void stopMovement() {
            if (movement != null) {
                movement.cancel();
                movement = null;
            }
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(raiseSelection);
            stopMovement();
            super.onDetachedFromWindow();
        }

        private void settle(int destination, boolean activate) {
            stopMovement();
            raisedByHold = false;
            boolean changed = activate && destination != tab;
            if (!changed && lift <= 0f && center == centerOf(destination)) return;
            updatePreview(destination);
            if (!ValueAnimator.areAnimatorsEnabled()) {
                positionLens(centerOf(destination), 0f);
                if (activate && destination != tab) selectTab(destination);
                return;
            }
            float start = center;
            float startLift = lift;
            movement = ValueAnimator.ofFloat(0f, 1f);
            movement.setDuration(265);
            movement.setInterpolator(fraction -> fraction);
            movement.addUpdateListener(frame -> {
                if (navLens != this) return;
                float elapsed = frame.getAnimatedFraction();
                float travel = Math.min(1f, elapsed / .72f);
                float eased = 1f - (1f - travel) * (1f - travel) * (1f - travel);
                float amount;
                if (changed && startLift < .15f) {
                    amount = elapsed < .25f ? startLift + (1f - startLift) * elapsed / .25f
                            : (1f - elapsed) / .75f;
                } else {
                    float drop = Math.max(0f, (elapsed - .12f) / .88f);
                    amount = startLift * (1f - drop * drop);
                }
                positionLens(start + (centerOf(destination) - start) * eased, amount);
            });
            movement.start();
            if (changed) selectTab(destination);
        }
    }

    private void openAssistant() {
        open(Screen.ASSISTANT);
    }

    private void open(Screen page) {
        if (screen != page) {
            screenHistory.push(screen);
            pageMotion = 1;
            if (page == Screen.SEARCH) {
                searchState = new SearchPage.State();
                if (scroll != null) searchState.originScroll = scroll.getScrollY();
            }
            if (page == Screen.YEAR) calendarYear = month.getYear();
        }
        screen = page;
        render(page == Screen.SEARCH || page == Screen.ASSISTANT || page == Screen.YEAR);
    }

    private void closeScreen() {
        boolean leavingSearch = screen == Screen.SEARCH;
        boolean readOnlyNavigation = leavingSearch || screen == Screen.ASSISTANT || screen == Screen.YEAR;
        if (leavingSearch) {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        }
        screen = screenHistory.isEmpty() ? Screen.PRIMARY : screenHistory.pop();
        pageMotion = -1;
        render(readOnlyNavigation);
        // Overview and wallet already keep their scroll positions across renders.
        if (leavingSearch && screen == Screen.PRIMARY && (tab == 1 || tab == 2)) {
            ScrollView target = scroll;
            int offset = searchState.originScroll;
            if (offset > 0) target.post(() -> target.scrollTo(0, offset));
        }
    }

    private void selectTab(int destination) {
        boolean preview = pageHost != null && pageHost.tracking();
        if (screen != Screen.PRIMARY || preview) pageMotion = -1;
        switchingPrimaryTab = !preview && screen == Screen.PRIMARY && navLens != null && tab != destination;
        tab = destination;
        screenHistory.clear();
        screen = Screen.PRIMARY;
        render();
    }

    private void showWalletAccount(long accountId) {
        selectedWalletAccountId = accountId;
        walletScrollPosition = 0;
        selectTab(3);
    }

    private void searchAction(SearchPage.Action shortcut) {
        switch (shortcut) {
            case EXPENSE: editNew(0); break;
            case INCOME: editNew(1); break;
            case TRANSFER: editNew(2); break;
            case BILLS: open(Screen.BILLS); break;
            case ADD_BILL: editRule(null); break;
            case CALENDAR: selectTab(1); break;
            case REPORTS: selectTab(2); break;
            case WALLET: selectTab(3); break;
            case DEBTS: open(Screen.DEBTS); break;
            case BUDGET: editBudget(); break;
            case CATEGORIES: settingsAction(ReplicaSettings.Action.OPEN_CATEGORIES, null); break;
            case SETTINGS: openSettings(); break;
            case ASSISTANT: openAssistant(); break;
            case AI_SETTINGS: openSearchSettings(ReplicaSettings.Page.ASSISTANT); break;
            case RATES: openSearchSettings(ReplicaSettings.Page.EXCHANGE); break;
            case NETWORK: openSearchSettings(ReplicaSettings.Page.NETWORK); break;
            case REMINDERS: openSearchSettings(ReplicaSettings.Page.REMINDERS); break;
            case AUTO_BOOKING: openSearchSettings(ReplicaSettings.Page.AUTO_BOOKING); break;
            case DATA: openSearchSettings(ReplicaSettings.Page.DATA); break;
            case APPEARANCE: openSearchSettings(ReplicaSettings.Page.APPEARANCE); break;
            default: throw new IllegalStateException("Unknown shortcut " + shortcut);
        }
    }

    private void openSearchSettings(ReplicaSettings.Page page) {
        settingsPage = page;
        open(Screen.SETTINGS);
    }


    private void buildOverview(LinearLayout parent) {
        LocalDate today = LocalDate.now();
        // The wallet can change its eye/film state without rebuilding the book.
        if (retainedDrawer != null && overviewHero.canReuse(overviewDay, today)
                && overviewDisplay.equals(DemoMode.storage(this, "ledger-display").getAll())
                && overviewHero.getParent() instanceof ViewGroup && retainedDrawer.getParent() instanceof ViewGroup) {
            overviewDrawer = retainedDrawer;
            ((ViewGroup) overviewHero.getParent()).removeView(overviewHero);
            ((ViewGroup) overviewDrawer.getParent()).removeView(overviewDrawer);
            overviewPalette = overviewHero.backdropPalette(overviewDay);
            overviewDrawer.setDrawerTint(overviewDrawerTint());
        } else {
            createOverview(today);
        }
        retainedDrawer = null;
        overviewDisplay = null;
        backdrop.apply(overviewPalette, true);
        add(parent, overviewHero.scrollSpace(scroll), 0);
        add(parent, overviewDrawer, OVERVIEW_DRAWER_GAP_DP);
    }

    private void createOverview(LocalDate today) {
        JSONObject original = LedgerBackup.retainedTransactions(primaryArchive);
        int clearance = dp(NAV_HEIGHT + 10 + OverviewPanel.CASH_HANDLE_DP + OVERVIEW_DRAWER_GAP_DP);
        OverviewHero hero = new OverviewHero(this, clearance, overviewDay, entries, original,
                Ledger.upcoming(rules, entries, today, today.plusDays(60)), (source, day) -> setOverviewDay(day, source));
        hero.inheritPapers(overviewHero);
        overviewHero = hero;
        hero.setHapticFeedbackEnabled(vibration());
        overviewDay = hero.selectedDate();
        overviewPalette = hero.backdropPalette(overviewDay);
        hero.setOnDatePreviewListener(day -> setOverviewDay(day, hero));
        hero.setOnTicketClickListener(day -> {
            overviewDay = day;
            if (hero.hasEntriesOn(day)) {
                OverviewDaySheet.show(this, day, () -> entries, () -> accounts, this::receiptSource, () -> editEntry(null),
                        entry -> openReceipt(entry, OverviewEntryDetail.OpeningSource.DAY_SHEET));
                return;
            }
            Ledger.Occurrence upcoming = hero.upcomingOn(day);
            if (upcoming == null) editEntry(null);
            else openOccurrence(upcoming);
        });
        BookExtras extras = new BookExtras(ledger, rates, accounts, entries, primaryArchive);
        QuickPages quick = quickPages(extras);
        overviewDrawer = new OverviewPanel(this, primaryDemo, hero.showsCash(), overviewDrawerTint(), budget(),
                entries, accounts, rules, extras.debts(), original, new OverviewPanel.Actions() {
            @Override public void toggleDrawer() { animateDrawer(); }
            @Override public void clearDemo() {
                if (presenting) openSearchSettings(ReplicaSettings.Page.DATA);
                else confirmClearDemo();
            }
            @Override public void budget() { editBudget(); }
            @Override public boolean hasQuickTemplates() { return quick.hasTemplates(); }
            @Override public View quickStrip() { return quick.strip(); }
            @Override public void quickManager() { open(Screen.QUICK); }
            @Override public void amountVisibility() {
                prefs().edit().putBoolean(ReplicaSettings.HIDE_AMOUNTS, !ThemeColors.hidden(MainActivity.this)).apply();
                render();
            }
            @Override public void wallet(long accountId) {
                if (accountId != 0) selectedWalletAccountId = accountId;
                selectTab(3);
            }
            @Override public void report() { selectTab(2); }
            @Override public void bills() { open(Screen.BILLS); }
            @Override public void calendar() { selectTab(1); }
            @Override public void openRecent(Ledger.Entry entry) { openReceipt(entry, OverviewEntryDetail.OpeningSource.RECENT); }
            @Override public void openUpcoming(Ledger.Occurrence occurrence) { openOccurrence(occurrence); }
            @Override public void addFirstEntry() { editEntry(null); }
            @Override public void addBill() { editRule(null); }
        });
    }

    private void animateDrawer() {
        if (scroll == null || scroll.drawerStops == null) return;
        scroll.interruptedTarget = -1;
        animateDrawerTo(scroll, scroll.drawerStops.tap(scroll.getScrollY()));
    }

    private void animateDrawerTo(PageScroll target, int to) {
        if (target != scroll) return;
        if (drawerAnimator != null) drawerAnimator.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            target.scrollTo(0, to);
            return;
        }
        drawerSettleTarget = target.drawerStops.save(to);
        drawerAnimator = ValueAnimator.ofInt(target.getScrollY(), to);
        drawerAnimator.setDuration(320);
        drawerAnimator.setInterpolator(new PathInterpolator(.21f, .88f, .25f, 1f));
        drawerAnimator.addUpdateListener(frame -> target.scrollTo(0, (int) frame.getAnimatedValue()));
        drawerAnimator.start();
    }

    private void changeMonth(int shift) {
        month = month.plusMonths(shift);
        selectedDay = calendarLandingDay(month);
        pageMotion = shift;
        render(true);
    }

    private void changeReport(YearMonth period, boolean annual) {
        previousReportMonth = reportMonth;
        previousAnnualReport = annualReport;
        reportMonth = period;
        annualReport = annual;
        render(true);
    }

    private LocalDate calendarLandingDay(YearMonth period) {
        LocalDate today = LocalDate.now();
        return YearMonth.from(today).equals(period) ? today : period.atDay(1);
    }

    private void secondaryTitle(LinearLayout parent, String title, String actionIcon, String actionName, Runnable action) {
        padding(parent, 16, 10, 16, 26);
        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        LinearLayout bar = row();
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        padding(bar, 2, 0, 2, 0);
        bar.addView(billHeaderButton("back", "返回", this::closeScreen));
        TextView heading = label(title, 22, INK, true);
        padding(heading, 14, 0, 0, 0);
        heading.setTypeface(ReferenceAssets.text(this, 700));
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) bar.addView(billHeaderButton(actionIcon, actionName, action));
        add(parent, bar, 0);
        gap(parent, 20);
    }

    private View billHeaderButton(String icon, String caption, Runnable action) {
        WalletArtwork.Icon button = new WalletArtwork.Icon(this, icon, ThemeColors.text(this, INK), .42f, true);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        WalletArtwork.shadow(button, dp(23), 0, dp(9), ThemeColors.dark(this) ? Color.BLACK : 0xff9b9ca8);
        button.setContentDescription(caption);
        button.setOnClickListener(view -> action.run());
        button.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) WalletArtwork.press(view, true);
            else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                WalletArtwork.press(view, false);
            }
            return false;
        });
        return button;
    }

    private void buildBills(LinearLayout parent) {
        secondaryTitle(parent, "周期账单", "add", "添加周期账单", () -> editRule(null));
        LocalDate today = LocalDate.now();
        Map<Long, Ledger.Occurrence> next = new HashMap<>();
        for (Ledger.Occurrence occurrence : Ledger.upcoming(rules, entries, YearMonth.from(today).atDay(1), today.plusYears(2))) {
            next.putIfAbsent(occurrence.rule.id, occurrence);
        }
        List<Ledger.Rule> outgoing = new ArrayList<>(), incoming = new ArrayList<>(), paused = new ArrayList<>(), cancelled = new ArrayList<>();
        for (Ledger.Rule rule : rules) {
            if (rule.status == Ledger.Rule.Status.CANCELLED) cancelled.add(rule);
            else if (rule.status == Ledger.Rule.Status.PAUSED) paused.add(rule);
            else (rule.nativeCents > 0 ? incoming : outgoing).add(rule);
        }
        Comparator<Ledger.Rule> byDate = Comparator.comparing(rule -> next.containsKey(rule.id)
                ? next.get(rule.id).date : rule.start.isAfter(today) ? rule.start : LocalDate.MAX);
        outgoing.sort(byDate);
        incoming.sort(byDate);
        add(parent, billsSummary(outgoing), 0);
        if (rules.isEmpty()) {
            gap(parent, 16);
            empty(parent, "点击右上角添加周期账单。");
            return;
        }
        addBillGroup(parent, "在扣", outgoing, next, today);
        addBillGroup(parent, "在收", incoming, next, today);
        addBillGroup(parent, "已暂停", paused, next, today);
        addBillGroup(parent, "已取消", cancelled, next, today);
    }

    private LinearLayout billsSummary(List<Ledger.Rule> outgoing) {
        String currency = prefs().getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        if (!rates.hasRate(currency)) currency = "CNY";
        BigDecimal annual = BigDecimal.ZERO;
        for (Ledger.Rule rule : outgoing) {
            BigDecimal amount = rates.exactCny(rule.nativeCents, rule.currency, rule.cents).abs();
            annual = annual.add(amount.multiply(BigDecimal.valueOf(rule.paymentsPerYear())));
        }
        LinearLayout summary = column();
        summary.setBackground(shape(WHITE, 24));
        summary.setClipToPadding(false);
        WalletArtwork.shadow(summary, dp(24), 0, dp(6), ThemeColors.dark(this) ? Color.BLACK : 0xffa0a1ab);
        padding(summary, 18, 16, 16, 15);
        add(summary, label("每月固定支出", 15, MUTED, false), 0);
        BigDecimal monthly = annual.divide(BigDecimal.valueOf(12), MathContext.DECIMAL128);
        String formatted = ThemeColors.mask(this, ExchangeRates.format(rates.displayCents(monthly, currency), currency));
        SpannableString amount = new SpannableString(formatted);
        int decimal = formatted.lastIndexOf('.');
        if (decimal > 0) {
            amount.setSpan(new RelativeSizeSpan(.55f), 0, ExchangeRates.symbol(currency).length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            amount.setSpan(new RelativeSizeSpan(.57f), decimal, formatted.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView figure = label("", 33, INK, true);
        figure.setText(amount);
        figure.setTypeface(ReferenceAssets.numbers(this, 900));
        add(summary, figure, -1);
        String annualAmount = ThemeColors.mask(this, ExchangeRates.format(rates.displayCents(annual, currency), currency));
        add(summary, label(outgoing.size() + " 个在扣 · 一年约 " + annualAmount,
                13.5f, MUTED, false), -2);
        View divider = new View(this);
        divider.setBackgroundColor(ThemeColors.dark(this) ? 0xff38383d : 0xffececee);
        LinearLayout.LayoutParams dividerSize = new LinearLayout.LayoutParams(-1, dp(1));
        dividerSize.topMargin = dp(10);
        dividerSize.rightMargin = -dp(8);
        summary.addView(divider, dividerSize);
        LinearLayout autoPost = row();
        LinearLayout copy = column();
        TextView autoTitle = label("到期自动记一笔", 16, INK, true);
        autoTitle.setTypeface(ReferenceAssets.text(this, 500));
        add(copy, autoTitle, 0);
        add(copy, label("每一期到了日期，自动记成一笔支出或收入（从开始记账那天算起）", 13, MUTED, false), 0);
        LinearLayout.LayoutParams copySize = new LinearLayout.LayoutParams(0, -2, 1);
        copySize.setMarginEnd(dp(9));
        autoPost.addView(copy, copySize);
        LedgerSwitch toggle = new LedgerSwitch(this, prefs().getBoolean(ReplicaSettings.AUTO_POST, true), true);
        toggle.setContentDescription("到期自动记一笔");
        toggle.setOnClickListener(view -> {
            boolean enabled = !toggle.isChecked();
            toggle.setChecked(enabled);
            prefs().edit().putBoolean(ReplicaSettings.AUTO_POST, enabled).apply();
            if (enabled && ledger.postDue(LocalDate.now()) > 0) render();
            LedgerReminders.reschedule(this);
        });
        autoPost.addView(toggle, new LinearLayout.LayoutParams(dp(52), dp(32)));
        add(summary, autoPost, 10);
        return summary;
    }

    private void addBillGroup(LinearLayout parent, String title, List<Ledger.Rule> group,
                              Map<Long, Ledger.Occurrence> upcoming, LocalDate today) {
        if (group.isEmpty()) return;
        LinearLayout heading = row();
        padding(heading, 8, 0, 8, 0);
        heading.addView(label(title, 14, MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(label(group.size() + " 个", 14, MUTED, false));
        add(parent, heading, 22);
        LinearLayout list = column();
        list.setBackground(shape(WHITE, 23));
        list.setClipToOutline(true);
        for (Ledger.Rule rule : group) {
            if (list.getChildCount() != 0) addBillDivider(list, 0);
            Ledger.Occurrence upcomingBill = upcoming.get(rule.id);
            LinearLayout item = row();
            padding(item, 17, 0, 14, 0);
            ImageView icon = new ImageView(this);
            Bitmap bitmap = ReferenceAssets.brand(this, rule.service, rule.name, rule.alias);
            if (bitmap != null) icon.setImageBitmap(bitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            icon.setBackground(shape(PALE, 9));
            icon.setClipToOutline(true);
            if (rule.status == Ledger.Rule.Status.CANCELLED) icon.setAlpha(.55f);
            item.addView(bitmap == null ? new Icon("calendar", MUTED) : icon,
                    new LinearLayout.LayoutParams(dp(36), dp(36)));
            space(item, 15);
            LinearLayout description = column();
            String name = rule.alias.isEmpty() ? rule.name : rule.name + " · " + rule.alias;
            TextView nameLabel = billLine(name, 17, INK, true);
            nameLabel.setTypeface(ReferenceAssets.text(this, 500));
            add(description, nameLabel, 0);
            String due = billFrequency(rule.frequency);
            if (upcomingBill != null) {
                long wait = ChronoUnit.DAYS.between(today, upcomingBill.date);
                due += wait < 0 ? " · 已到期 " + upcomingBill.date.format(SHORT_DAY)
                        : " · 下次 " + upcomingBill.date.format(SHORT_DAY) + "（" + (wait == 0 ? "今天" : wait + " 天后") + "）";
            } else if (rule.status == Ledger.Rule.Status.CANCELLED) {
                due = rule.endDate == null ? "已取消" : "已取消 · " + rule.endDate.plusDays(1).format(SHORT_DAY)
                        + (rule.nativeCents > 0 ? "起不再收" : "起不再扣");
            } else if (rule.status == Ledger.Rule.Status.PAUSED) {
                due = "已暂停";
            }
            add(description, billLine(due, 12, MUTED, false), 2);
            item.addView(description, new LinearLayout.LayoutParams(0, -2, 1));
            space(item, 7);
            LinearLayout balance = column();
            TextView value = billLine((rule.nativeCents > 0 ? "+" : "") + ExchangeRates.format(Math.abs(rule.nativeCents), rule.currency),
                    16, rule.nativeCents > 0 ? GREEN : INK, true);
            value.setTypeface(ReferenceAssets.numbers(this, 700));
            value.setGravity(Gravity.END);
            add(balance, value, 0);
            TextView account = billLine(accountName(rule.account), 12, MUTED, false);
            account.setGravity(Gravity.END);
            add(balance, account, 2);
            item.addView(balance, new LinearLayout.LayoutParams(-2, -2));
            item.setOnClickListener(view -> {
                if (upcomingBill != null) openOccurrence(upcomingBill);
                else if (!rule.active) showBillDetails(billState(rule, null, null));
                else editRule(rule);
            });
            add(list, item, 0, 69);
        }
        add(parent, list, 7);
    }

    private TextView billLine(String value, int size, int color, boolean strong) {
        TextView line = label(value, size, color, strong);
        line.setSingleLine(true);
        line.setEllipsize(TextUtils.TruncateAt.END);
        return line;
    }

    private void addBillDivider(LinearLayout group, int margin) {
        View line = new View(this);
        line.setBackgroundColor(ThemeColors.dark(this) ? 0xff38383d : 0xffe7e7e8);
        add(group, line, margin, 1);
    }

    private static String billFrequency(String period) {
        switch (period) {
            case "WEEKLY": return "每周";
            case "QUARTERLY": return "每季度";
            case "SEMIANNUAL": return "每半年";
            case "YEARLY": return "每年";
            default: return "每月";
        }
    }

    private void buildQuick(LinearLayout parent) {
        quickPages().management(parent, this::closeScreen, backdrop);
    }

    private BookExtras bookExtras() {
        return new BookExtras(ledger, rates, accounts, entries);
    }

    private QuickPages quickPages() {
        BookExtras extras = primaryArchive == null ? bookExtras()
                : new BookExtras(ledger, rates, accounts, entries, primaryArchive);
        return quickPages(extras);
    }

    private QuickPages quickPages(BookExtras extras) {
        return new QuickPages(this, extras.templates(), accounts, new QuickPages.Actions() {
            @Override public void use(QuickPages.Template template) {
                if (accounts.stream().noneMatch(account -> account.id == template.accountId)) {
                    quickPages().edit(template);
                    return;
                }
                String remark = template.merchant.isEmpty() ? template.name : "";
                ledger.bookInCurrency(template.currency, -template.cents, template.accountId,
                        LocalDate.now(), template.category, template.merchant, remark, template.appName, template.appIcon, template.subcategory);
                render();
                Toast.makeText(MainActivity.this, "已记一笔", Toast.LENGTH_SHORT).show();
            }
            @Override public void save(QuickPages.Template template) {
                if (!rates.hasRate(template.currency)) throw new IllegalArgumentException("请先设置 " + template.currency + " 的汇率");
                bookExtras().saveTemplate(template);
                render();
            }
            @Override public void remove(QuickPages.Template template) {
                bookExtras().removeTemplate(template);
                render();
            }
            @Override public void restore(QuickPages.Template template, int position) {
                BookExtras current = bookExtras();
                List<QuickPages.Template> templates = current.templates();
                templates.removeIf(item -> item.id.equals(template.id));
                templates.add(Math.max(0, Math.min(position, templates.size())), template);
                current.writeTemplates(templates);
                render();
            }
            @Override public void reorder(List<QuickPages.Template> templates) {
                bookExtras().writeTemplates(templates);
                primaryArchive = null;
            }
            @Override public void addAccount(Consumer<Ledger.Account> created) {
                editAccount(null, created);
            }
        });
    }

    private void saveWalletOrder(List<Long> order) {
        try {
            ledger.reorderAccounts(order);
            selectedWalletAccountId = 0;
        } catch (IllegalArgumentException error) {
            Toast.makeText(this, error.getMessage(), Toast.LENGTH_SHORT).show();
        }
        render();
    }

    private void buildWalletDebts(LinearLayout parent, List<DebtPages.Debt> rows) {
        debtPages(rows).preview(parent);
        LinearLayout panel = row();
        panel.setGravity(Gravity.TOP);
        padding(panel, 5, 0, 5, 12);
        WalletArtwork.Icon information = new WalletArtwork.Icon(this, "info", ThemeColors.text(this, MUTED), 1f, false);
        panel.addView(information, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView caption = label("长按账户名称可上下拖动排序。点开卡片可查看流水、添加周期账单，或点「排序」调整所有账户的顺序。"
                + "余额不符时可用「调余额」校正。信用卡显示欠款，从其他账户转入即可还款。"
                + "不跟踪余额的账户只记录流水。", 14, MUTED, false);
        caption.setLineSpacing(dp(5), 1);
        LinearLayout.LayoutParams copy = new LinearLayout.LayoutParams(0, -2, 1);
        copy.setMarginStart(dp(11));
        panel.addView(caption, copy);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(16), dp(18), dp(16), 0);
        parent.addView(panel, params);
    }

    private void buildDebts(LinearLayout parent) {
        debtPages().list(parent, this::closeScreen, backdrop);
    }

    private void buildDebtDetail(LinearLayout parent) {
        BookExtras book = bookExtras();
        DebtPages.Debt debt = findDebt(book.debts(), currentDebtId);
        if (debt == null) {
            buildDebts(parent);
            return;
        }
        debtPages().detail(parent, debt, book.debtHistory(debt), this::closeScreen, backdrop);
    }

    private DebtPages.Debt findDebt(List<DebtPages.Debt> debts, long id) {
        for (DebtPages.Debt item : debts) if (item.id == id) return item;
        return null;
    }

    private DebtPages.Debt currentDebt() {
        return findDebt(bookExtras().debts(), currentDebtId);
    }

    private void openLinkedDebt(Ledger.Entry entry) {
        long id = bookExtras().internalIdForPayment(entry);
        if (id != 0) {
            if (screen == Screen.DEBT_DETAIL && currentDebtId == id) return;
            currentDebtId = id;
            open(Screen.DEBT_DETAIL);
        } else {
            Toast.makeText(this, "这笔历史还款的欠款已经归档", Toast.LENGTH_LONG).show();
        }
    }

    private DebtPages debtPages() {
        return debtPages(bookExtras().debts());
    }

    private DebtPages debtPages(List<DebtPages.Debt> rows) {
        DebtPages pages = new DebtPages(this, rows, accounts, new DebtPages.Actions() {
            @Override public void openList() { open(Screen.DEBTS); }
            @Override public void openDebt(DebtPages.Debt debt) {
                currentDebtId = debt.id;
                open(Screen.DEBT_DETAIL);
            }
            @Override public void save(DebtPages.Debt debt) {
                if (!rates.hasRate(debt.currency)) throw new IllegalArgumentException("请先填写 " + debt.currency + " 的汇率");
                bookExtras().saveDebt(debt);
                render();
            }
            @Override public void remove(DebtPages.Debt debt) {
                bookExtras().removeDebt(debt);
                if (screen == Screen.DEBT_DETAIL) closeScreen();
                else render();
            }
            @Override public void pay(DebtPages.Debt debt, long cents, long accountId, LocalDate date, String note) {
                bookExtras().pay(debt, cents, accountId, date, note);
                render();
            }
            @Override public void enterRepayment(DebtPages.Debt debt) {
                editDebtPayment(debt.id, null, false);
            }
            @Override public void openPayment(Ledger.Entry entry) {
                openReceipt(entry);
            }
            @Override public void adjust(DebtPages.Debt debt, long remaining) {
                bookExtras().adjustDebt(debt, remaining);
                render();
            }
        });
        int creditCount = 0;
        long creditCents = 0;
        String base = baseCurrency();
        for (Ledger.Account account : accounts) {
            if (!account.type.contains("信用") && !account.name.contains("信用")) continue;
            long balance = Ledger.accountBalance(account, entries, LocalDate.now());
            if (balance < 0 && rates.hasRate(account.currency)) {
                creditCount++;
                creditCents += rates.convert(-balance, account.currency, base);
            }
        }
        return pages.setSummary(base, creditCount, creditCents,
                (currency, cents) -> rates.hasRate(currency) ? rates.convert(cents, currency, base) : null);
    }

    private void editDebtPayment(long debtId, Ledger.Entry previous, boolean editing) {
        BookExtras book = bookExtras();
        DebtPages.Debt debt = findDebt(book.debts(), debtId);
        if (debt == null || (!editing && debt.remaining() == 0)) {
            Toast.makeText(this, debt == null ? "欠款已移除" : "这笔欠款已经还清", Toast.LENGTH_SHORT).show();
            return;
        }
        if (accounts.isEmpty()) {
            Toast.makeText(this, "请先添加付款账户", Toast.LENGTH_SHORT).show();
            return;
        }
        List<BookExtras.DebtPayment> history = book.debtHistory(debt);
        long rememberedAccount = previous != null ? previous.account : history.stream()
                .filter(payment -> payment.entry != null && payment.entry.account > 0)
                .mapToLong(payment -> payment.entry.account).findFirst().orElse(0);
        long fundingAccount = accounts.stream().anyMatch(account -> account.id == rememberedAccount) ? rememberedAccount
                : accounts.stream().filter(account -> account.name.equals("支付宝")).findFirst().orElse(accounts.get(0)).id;
        long previousDebtAmount = editing ? history.stream().filter(payment -> payment.entry != null
                && payment.entry.id == previous.id).mapToLong(payment -> payment.amount).findFirst().orElse(0) : 0;
        TransactionEditor.showDebtPayment(this, accounts, debt, fundingAccount, previous, editing, previousDebtAmount,
                this::accountBalance, rates, (amount, account, date, time, note) -> {
                    BookExtras current = bookExtras();
                    DebtPages.Debt target = findDebt(current.debts(), debtId);
                    if (target == null) throw new IllegalArgumentException("欠款已移除");
                    long remaining = current.payFromAccount(target, editing ? previous : null, amount, account, date, time, note);
                    render();
                    return remaining;
                });
    }

    private void openCategories() {
        CategoryPages.show(this, ledger, false, this::render);
    }

    private int categoryCount() {
        CategoryCatalog catalog = new CategoryCatalog(this);
        return catalog.all(false).size() + catalog.all(true).size();
    }

    private void openSettings() {
        settingsPage = ReplicaSettings.Page.ROOT;
        open(Screen.SETTINGS);
    }

    private void buildSettings(LinearLayout parent) {
        new ReplicaSettings(this, prefs(), page -> {
            if (page != settingsPage) pageMotion = 1;
            settingsPage = page;
            render();
        }, this::backFromSettings, this::settingsAction, this::settingsValue).build(parent, settingsPage, backdrop);
    }

    private void backFromSettings() {
        if (merchantMemoryPage()) {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        }
        ReplicaSettings.Page parent = parentSetting();
        if (parent == null) {
            closeScreen();
            return;
        }
        settingsPage = parent;
        pageMotion = -1;
        render();
    }

    private SharedPreferences prefs() {
        return ThemeColors.settings(this);
    }

    private String baseCurrency() {
        String selected = prefs().getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        return rates.hasRate(selected) ? selected : "CNY";
    }

    private boolean networkEnabled() {
        return prefs().getBoolean(ReplicaSettings.NETWORK_ENABLED, false);
    }

    private String settingsValue(String key) {
        if (key.startsWith("rate:")) return rates.rateLabel(key.substring(5), baseCurrency());
        switch (key) {
            case "budget": {
                MonthlyBudget budget = storedBudget();
                if (budget.cents == 0) return "未设置";
                String currency = budgetDisplayCurrency(budget);
                return ThemeColors.mask(this, ExchangeRates.format(budget.inCurrency(rates, currency), currency));
            }
            case "category_count": return Integer.toString(categoryCount());
            case "rules_count": return Long.toString(rules.stream().filter(rule -> rule.active).count());
            case "bill_start": return ledgerStart().format(DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.CHINA));
            case "reminder_time": return LedgerReminders.timeLabel(this);
            case "reminder_default_days": return LedgerReminders.daysLabel(LedgerReminders.defaultDays(this));
            case "reminder_allowed": return Boolean.toString(LedgerReminders.notificationsAllowed(this));
            case "reminder_status": return LedgerReminders.statusLabel(this);
            case "rate_status": return rates.updatedLabel();
            case "demo": return Boolean.toString(ledger.hasDemoData());
            case "version":
                try {
                    return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (android.content.pm.PackageManager.NameNotFoundException unexpected) {
                    return "";
                }
            case "backup_status": return prefs().getString("last_backup", "");
            default: return "";
        }
    }

    private void settingsAction(ReplicaSettings.Action action, String arg) {
        switch (action) {
            case EDIT_BUDGET: editBudget(); break;
            case OPEN_CATEGORIES: openCategories(); break;
            case OPEN_BILLS: open(Screen.BILLS); break;
            case EDIT_START_DATE: editLedgerStart(); break;
            case REMINDER_TIME: LedgerReminders.editTime(this, this::render); break;
            case REMINDER_TEST: LedgerReminders.sendTest(this); break;
            case REMINDER_PERMISSION:
                openedReminderPermission = true;
                LedgerReminders.requestPermission(this);
                break;
            case REMINDER_EXACT_PERMISSION:
                openedReminderPermission = true;
                LedgerReminders.requestExactAlarms(this);
                break;
            case UPDATE_RATES: refreshRates(true); break;
            case MANUAL_RATE: editRate(arg); break;
            case EXPORT_BACKUP: requestBackup(true); break;
            case IMPORT_BACKUP: requestBackup(false); break;
            case IMPORT_WECHAT: requestBill(IMPORT_WECHAT); break;
            case IMPORT_ALIPAY: requestBill(IMPORT_ALIPAY); break;
            case CLEAR_DEMO: confirmClearDemo(); break;
            case SWITCH_DEMO: switchDemo(Boolean.parseBoolean(arg)); break;
            case TEST_AI: testAssistant(); break;
            case PREFERENCE_CHANGED: preferenceChanged(arg); break;
            default: break;
        }
    }

    private void preferenceChanged(String key) {
        if (ReplicaSettings.PREDICTIVE_BACK.equals(key)) updateBackNavigation();
        if (ReplicaSettings.HIDE_AMOUNTS.equals(key) || ReplicaSettings.FILM_ENABLED.equals(key)) {
            pageHost.clearHistory();
        }
        if (ReplicaSettings.WEATHER_ENABLED.equals(key)) {
            WeatherStore.setEnabled(this, prefs().getBoolean(key, true));
        } else if (ReplicaSettings.REMINDER_ENABLED.equals(key)) {
            LedgerReminders.setEnabled(this, prefs().getBoolean(key, true));
        } else if (ReplicaSettings.AUTO_POST.equals(key) && prefs().getBoolean(key, true)) {
            ledger.postDue(LocalDate.now());
            LedgerReminders.reschedule(this);
        } else if (ReplicaSettings.THEME.equals(key) || ReplicaSettings.HIDE_AMOUNTS.equals(key)
                || ReplicaSettings.BASE_CURRENCY.equals(key)) {
            render();
        }
    }

    private LocalDate ledgerStart() {
        String saved = prefs().getString("ledger_start", "");
        if (!saved.isEmpty()) {
            try { return LocalDate.parse(saved); } catch (java.time.format.DateTimeParseException ignored) {}
        }
        return entries.isEmpty() ? LocalDate.now() : entries.get(entries.size() - 1).date;
    }

    private void editLedgerStart() {
        LedgerDatePicker.show(this, "开始记账日期", ledgerStart(), date -> {
            prefs().edit().putString("ledger_start", date.toString()).apply();
            ledger.automaticFrom(date);
            if (prefs().getBoolean(ReplicaSettings.AUTO_POST, true)) ledger.postDue(LocalDate.now());
            LedgerReminders.reschedule(this);
            render();
        });
    }

    private void refreshRates(boolean feedback) {
        if (!networkEnabled()) {
            if (feedback) {
                settingsPage = ReplicaSettings.Page.NETWORK;
                render();
            }
            return;
        }
        prefs().edit().putString("fx_refresh_attempt", LocalDate.now().toString()).apply();
        rates.refresh(notice -> {
            if (isDestroyed()) return;
            if (feedback) Toast.makeText(this, notice, Toast.LENGTH_SHORT).show();
            if (prefs().getBoolean(ReplicaSettings.AUTO_POST, true)) ledger.postDue(LocalDate.now());
            render();
        }, message -> {
            if (feedback && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void editRate(String code) {
        String base = baseCurrency();
        if (!ExchangeRates.supports(code) || base.equals(code)) return;
        BigDecimal current = rates.relative(code, base);
        String heading = "1 " + ExchangeRates.currencyName(code) + " = ? " + ExchangeRates.currencyName(base);
        WalletInputSheet.rate(this, heading, base, current, value -> {
            if (current != null && !value.isEmpty() && current.compareTo(new BigDecimal(value)) == 0) return;
            rates.setManual(code, base, value);
            render();
        });
    }

    private long budget() {
        return storedBudget().inCurrency(rates, "CNY");
    }

    private MonthlyBudget storedBudget() {
        boolean demo = primaryArchive == null ? ledger.hasDemoData() : primaryDemo;
        return new MonthlyBudget(prefs().getLong(BUDGET_CENTS, demo ? 1200000 : 0),
                prefs().getString(BUDGET_CURRENCY, "CNY"));
    }

    private boolean vibration() {
        return prefs().getBoolean(ReplicaSettings.VIBRATION, true);
    }

    private String budgetDisplayCurrency(MonthlyBudget budget) {
        return rates.hasRate(budget.currency) ? baseCurrency() : budget.currency;
    }

    private void editBudget() {
        MonthlyBudget budget = storedBudget();
        String currency = budgetDisplayCurrency(budget);
        long current = budget.inCurrency(rates, currency);
        WalletInputSheet.amount(this, "每月预算（填 0 不设预算）", currency, current, amount -> {
            if (amount != current) prefs().edit().putLong(BUDGET_CENTS, amount).putString(BUDGET_CURRENCY, currency).apply();
            render();
        });
    }

    static final class MonthlyBudget {
        final long cents;
        final String currency;

        MonthlyBudget(long cents, String currency) {
            this.cents = cents;
            this.currency = currency;
        }

        long inCurrency(ExchangeRates rates, String target) {
            if (cents == 0 || currency.equals(target)) return cents;
            if (!rates.hasRate(currency) || !rates.hasRate(target)) return 0;
            try {
                return rates.convert(cents, currency, target);
            } catch (ArithmeticException overflow) {
                return 0;
            }
        }

        void toBackup(JSONObject settings) throws org.json.JSONException {
            settings.put("budget", BigDecimal.valueOf(cents, 2)).put("budgetCurrency", currency);
        }

        static MonthlyBudget fromBackup(JSONObject settings, String fallbackCurrency) {
            try {
                long cents = new BigDecimal(settings.get("budget").toString()).movePointRight(2)
                        .setScale(0, java.math.RoundingMode.HALF_EVEN).longValueExact();
                String code = settings.optString("budgetCurrency", fallbackCurrency);
                if (cents >= 0 && code.matches("[A-Z][A-Z0-9]{2,11}")) return new MonthlyBudget(cents, code);
            } catch (RuntimeException | org.json.JSONException ignored) {}
            return null;
        }
    }

    private void switchDemo(boolean next) {
        if (importProgress != null || next == presenting || presenting != DemoMode.enabled(this)) return;
        if (!next) {
            commitDemoSwitch(false);
            return;
        }
        importProgress = LedgerModal.progress(this, "正在准备独立的示例账本…");
        BACKUP_IO.execute(() -> {
            try {
                DemoMode.prepare(getApplicationContext());
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    if (finishBillProgress()) demoSwitchFailed();
                });
                return;
            }
            runOnUiThread(() -> {
                if (finishBillProgress()) commitDemoSwitch(true);
            });
        });
    }

    private void commitDemoSwitch(boolean next) {
        if (isFinishing() || isDestroyed() || isChangingConfigurations()) return;
        try {
            DemoMode.setEnabled(this, next);
        } catch (RuntimeException failure) {
            demoSwitchFailed();
            return;
        }
        AutoBookingService.onDemoModeChanged();
        LedgerReminders.onDemoModeChanged(this);
        // Drop the previous view hierarchy, cached account views and their callbacks together.
        recreate();
    }

    private void demoSwitchFailed() {
        render();
        Toast.makeText(this, "未能切换账本，当前账本已保留", Toast.LENGTH_LONG).show();
    }

    private void confirmClearDemo() {
        if (presenting) return;
        confirmDataChange("清空示例数据？", "会删除全部流水（包括自己添加和导入的记录）、账户、周期账单、欠款、随手记和预算。"
                + "其余设置和汇率保留。", "清空", this::clearInitialDemo);
    }

    private void clearInitialDemo() {
        if (presenting || DemoMode.enabled(this)) return;
        LocalDate today = LocalDate.now();
        try {
            if (!ledger.clearDemo(today)) return;
        } catch (RuntimeException error) {
            Toast.makeText(this, "无法清空示例数据", Toast.LENGTH_LONG).show();
            return;
        }
        SharedPreferences.Editor preferences = prefs().edit().remove(BUDGET_CENTS).remove(BUDGET_CURRENCY);
        preferences.putString("ledger_start", today.toString()).apply();
        resetWalletForWorkbook();
        overviewScrollPosition = 0;
        LedgerReminders.resetForWorkbook(this);
        if (screen == Screen.SETTINGS && settingsPage == ReplicaSettings.Page.DATA) render();
        else selectTab(0);
        showDataConfirmation("已清空，先在钱包里添加账户，再记第一笔吧");
    }

    private void resetWalletForWorkbook() {
        selectedWalletAccountId = 0;
        walletScrollPosition = 0;
        prefs().edit().remove("editor-account").apply();
        SharedPreferences display = DemoMode.storage(this, "ledger-display");
        SharedPreferences.Editor states = display.edit();
        for (String key : display.getAll().keySet()) {
            if (key.startsWith("wallet-peeled-") || key.startsWith("wallet-balance-hidden-")) states.remove(key);
        }
        states.apply();
    }

    private void showDataConfirmation(String message) {
        FrameLayout parent = root;
        LinearLayout notice = new LinearLayout(this);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setPadding(dp(16), dp(9), dp(16), dp(9));
        notice.setMinimumHeight(dp(44));
        notice.setBackground(shape(WHITE, 32));
        notice.setElevation(dp(14));
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        int green = ThemeColors.text(this, GREEN);
        TextView check = label("✓", 12, GREEN, true);
        check.setGravity(Gravity.CENTER);
        check.setIncludeFontPadding(false);
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(1.5f), green);
        check.setBackground(ring);
        notice.addView(check, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView body = label(message, 14, INK, true);
        body.setMaxWidth(getResources().getDisplayMetrics().widthPixels - dp(84));
        LinearLayout.LayoutParams textSize = new LinearLayout.LayoutParams(-2, -2);
        textSize.leftMargin = dp(10);
        notice.addView(body, textSize);
        WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
        int status = insets == null ? 0 : insets.getSystemWindowInsetTop();
        if (insets != null && Build.VERSION.SDK_INT >= 30) {
            status = insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
        }
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        position.topMargin = status + dp(8);
        parent.addView(notice, position);
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        if (animate) {
            notice.setAlpha(0f);
            notice.setTranslationY(-dp(10));
            notice.animate().alpha(1f).translationY(0f).setDuration(170).start();
        }
        notice.postDelayed(() -> {
            if (animate) notice.animate().alpha(0f).translationY(-dp(8)).setDuration(180)
                    .withEndAction(() -> parent.removeView(notice)).start();
            else parent.removeView(notice);
        }, 2400);
    }

    private void confirmDataChange(String title, String message, String action, Runnable confirm) {
        LedgerModal.confirm(this, LedgerModal.Mark.REPLACE, title, message, "取消", action, confirm);
    }

    private void testAssistant() {
        if (!networkEnabled()) {
            settingsPage = ReplicaSettings.Page.NETWORK;
            render();
            return;
        }
        Toast.makeText(this, "正在测试连接…", Toast.LENGTH_SHORT).show();
        AiGateway.testConnection(this, response -> {
            if (!isDestroyed()) Toast.makeText(this, "AI 服务连接成功", Toast.LENGTH_SHORT).show();
        }, message -> {
            if (!isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void requestBill(int request) {
        if (presenting) return;
        String[] types = request == IMPORT_WECHAT
                ? new String[]{"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/vnd.ms-excel", "application/octet-stream", "application/zip"}
                : new String[]{"text/csv", "text/comma-separated-values", "application/csv", "text/plain",
                        "application/vnd.ms-excel", "application/octet-stream"};
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, types);
        try {
            startActivityForResult(picker, request);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(this, "无法打开系统文件选择器", Toast.LENGTH_LONG).show();
        }
    }

    private void requestBackup(boolean export) {
        if (presenting) return;
        Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        if (export) {
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(Intent.EXTRA_TITLE, backupFilename());
        } else {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
        }
        startActivityForResult(intent, export ? EXPORT_BACKUP : IMPORT_BACKUP);
    }

    private String backupFilename() {
        String date = java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        return getString(R.string.app_name) + "备份-" + date + ".json";
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (presenting != DemoMode.enabled(this)) return;
        if (presenting && (request == ScreenshotFolder.REQUEST || request == EXPORT_BACKUP || request == IMPORT_BACKUP
                || request == IMPORT_WECHAT || request == IMPORT_ALIPAY)) return;
        if (request == ScreenshotFolder.REQUEST) {
            if (result == RESULT_OK && data != null) ScreenshotFolder.authorize(this, data.getData());
            if (screen == Screen.SETTINGS) render();
            return;
        }
        if (AccountEditor.handleActivityResult(this, request, result, data)) return;
        if (CategoryIcons.onActivityResult(this, request, result, data)) return;
        if (FrequentAppSettings.onActivityResult(this, request, result, data)) return;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == EXPORT_BACKUP) exportBackup(data.getData());
        if (request == IMPORT_BACKUP) readBackup(data.getData());
        if (request == IMPORT_WECHAT) readBill(BillImport.Source.WECHAT, data.getData());
        if (request == IMPORT_ALIPAY) readBill(BillImport.Source.ALIPAY, data.getData());
    }

    private void readBill(BillImport.Source source, Uri uri) {
        if (importProgress != null) return;
        importProgress = LedgerModal.progress(this, "正在读取" + source.label + "账单…");
        BACKUP_IO.execute(() -> {
            BillImport bill;
            try (InputStream input = getContentResolver().openInputStream(uri);
                 Ledger worker = new Ledger(getApplicationContext(), presenting)) {
                if (input == null) throw new IOException();
                bill = BillImport.read(source, input, worker.importedBillKeys());
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!finishBillProgress()) return;
                    String hint = error instanceof BillImport.InvalidFile ? error.getMessage()
                            : "无法读取账单，请选择" + source.label + "导出的 " + source.format + " 文件，压缩包请先解压";
                    Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
                });
                return;
            }
            runOnUiThread(() -> {
                if (!finishBillProgress()) return;
                billPreview = new BillImportDialog(this, bill, ledger.accounts(), ledger.hasDemoData(),
                        mapping -> saveBills(bill, mapping));
                billPreview.show(() -> billPreview = null);
            });
        });
    }

    private void saveBills(BillImport bill, Map<String, Ledger.Account> mapping) {
        if (importProgress != null) return;
        importProgress = LedgerModal.progress(this, "正在导入" + bill.source.label + "账单…");
        BACKUP_IO.execute(() -> {
            int added;
            try (Ledger worker = new Ledger(getApplicationContext(), presenting)) {
                added = worker.importBills(bill, mapping);
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    if (!finishBillProgress()) return;
                    String message = error instanceof SQLiteConstraintException ? "请检查新账户是否与已有账户重名"
                            : error instanceof IllegalArgumentException ? error.getMessage() : "导入失败，账本未更改";
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
                return;
            }
            runOnUiThread(() -> {
                if (!finishBillProgress()) return;
                if (billPreview != null) billPreview.dismiss();
                render();
                showDataConfirmation(added == 0 ? "没有新的流水" : "已导入 " + added + " 笔" + bill.source.label + "账单");
            });
        });
    }

    private boolean finishBillProgress() {
        if (isDestroyed() || isFinishing()) return false;
        importProgress.dismiss();
        importProgress = null;
        return true;
    }

    private LedgerBackup.Snapshot currentBackup() throws org.json.JSONException {
        List<Ledger.Account> wallet = ledger.accounts();
        List<FrequentApps.Item> apps = new FrequentApps(this).items();
        JSONObject settings = new JSONObject()
                .put("network", networkEnabled())
                .put("fxAuto", prefs().getBoolean(ReplicaSettings.AUTO_UPDATE_RATES, false))
                .put("haptics", vibration())
                .put("defaultRemind", LedgerReminders.defaultDays(this))
                .put("notifyMinutes", LedgerReminders.minutes(this))
                .put("billReminder", LedgerReminders.enabled(this))
                .put("autoRecord", prefs().getBoolean(ReplicaSettings.AUTO_POST, true))
                .put("checkUpdates", prefs().getBoolean(ReplicaSettings.LEGACY_CHECK_UPDATES, false))
                .put("hideAmounts", ThemeColors.hidden(this))
                .put("realMoney", prefs().getBoolean(ReplicaSettings.REAL_MONEY, false))
                .put("cardFilm", prefs().getBoolean(ReplicaSettings.FILM_ENABLED, true))
                .put("weatherEnabled", prefs().getBoolean(ReplicaSettings.WEATHER_ENABLED, true))
                .put("frequentAppsMode", FrequentApps.mode(this))
                .put("frequentApps", FrequentApps.encode(apps))
                .put(MerchantCorrections.BACKUP, MerchantCorrections.backup(MerchantCorrections.list(ledger), wallet))
                .put(MerchantNames.BACKUP, MerchantNames.backup(MerchantNames.list(ledger)))
                .put("theme", prefs().getString(ReplicaSettings.THEME, "system"));
        storedBudget().toBackup(settings);
        AiGateway.writeBackupSettings(this, settings);
        JSONObject extras = bookExtras().exportExtras();
        extras.put("replicaCategories", new CategoryCatalog(this).backup());
        extras.put("since", ledgerStart().atStartOfDay().toString());
        LedgerBackup.Snapshot snapshot = new LedgerBackup.Snapshot(wallet, ledger.entries(), ledger.rules(),
                extras, settings, rates.archive(baseCurrency()), ledger.hasDemoData());
        ReceiptIcons.backup(ledger, snapshot, apps);
        return snapshot;
    }

    private void exportBackup(Uri destination) {
        final LedgerBackup.Snapshot snapshot;
        try {
            snapshot = currentBackup();
        } catch (Exception invalid) {
            android.util.Log.w("LedgerBackup", "Could not prepare backup", invalid);
            Toast.makeText(this, "无法准备账本备份", Toast.LENGTH_LONG).show();
            return;
        }
        String filename = backupFilename();
        BACKUP_IO.execute(() -> {
            Uri target = destination;
            boolean downloads = target == null;
            try {
                if (downloads) {
                    if (Build.VERSION.SDK_INT < 29) throw new java.io.IOException("请先选择备份位置");
                    android.content.ContentValues values = new android.content.ContentValues();
                    values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json");
                    values.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
                    target = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (target == null) throw new java.io.IOException("无法创建下载文件");
                }
                try (OutputStream output = getContentResolver().openOutputStream(target, "wt")) {
                    if (output == null) throw new java.io.IOException("无法打开备份文件");
                    LedgerBackup.write(output, snapshot);
                }
                if (downloads) {
                    android.content.ContentValues ready = new android.content.ContentValues();
                    ready.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
                    if (getContentResolver().update(target, ready, null, null) != 1) {
                        throw new java.io.IOException("无法发布下载文件");
                    }
                }
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    Toast.makeText(this, downloads ? "已保存到下载" : "已导出账本备份", Toast.LENGTH_SHORT).show();
                    prefs().edit().putString("last_backup", LocalDate.now().format(SHORT_DAY)).apply();
                    if (screen == Screen.SETTINGS) render();
                });
            } catch (Exception failure) {
                android.util.Log.w("LedgerBackup", "Could not write backup", failure);
                if (downloads && target != null) {
                    try { getContentResolver().delete(target, null, null); }
                    catch (RuntimeException ignored) { }
                }
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (!downloads && failure instanceof SecurityException && Build.VERSION.SDK_INT >= 29) {
                        LedgerModal.confirm(this, LedgerModal.Mark.EXPORT, "所选位置无法写入",
                                "可将账本备份文件保存到下载文件夹。", "取消", "保存到下载", () -> exportBackup(null));
                    } else Toast.makeText(this, "导出失败，请检查目标位置", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void readBackup(Uri source) {
        BACKUP_IO.execute(() -> {
            try (InputStream input = getContentResolver().openInputStream(source)) {
                if (input == null) throw new java.io.IOException("无法打开文件");
                LedgerBackup.Snapshot snapshot = LedgerBackup.read(input, rates);
                JSONObject categories = snapshot.extras.optJSONObject("replicaCategories");
                if (categories != null) CategoryCatalog.validateSnapshot(categories);
                if (snapshot.settings.has("frequentApps")) {
                    FrequentApps.validateBackup(snapshot.settings.getJSONArray("frequentApps"));
                }
                ReceiptIcons.validate(snapshot);
                runOnUiThread(() -> {
                    if (isDestroyed() || DemoMode.enabled(this)) return;
                    confirmDataChange("导入数据？", "当前的流水、账户、周期账单、欠款和设置会被这个文件里的数据替换。"
                            + "导入前会在本机另存一份现在的数据。", "导入", () -> backupThenRestore(snapshot));
                });
            } catch (Exception invalid) {
                runOnUiThread(() -> {
                    if (!isDestroyed()) Toast.makeText(this, "备份格式无效或内容不完整", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void backupThenRestore(LedgerBackup.Snapshot incoming) {
        if (importProgress != null || presenting || DemoMode.enabled(this)) return;
        LedgerBackup.Snapshot previous;
        try {
            previous = currentBackup();
        } catch (RuntimeException | org.json.JSONException error) {
            Toast.makeText(this, "无法备份当前账本，导入已停止", Toast.LENGTH_LONG).show();
            return;
        }
        importProgress = LedgerModal.progress(this, "正在备份当前账本…");
        BACKUP_IO.execute(() -> {
            try {
                writePreImportBackup(previous);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    importProgress.dismiss();
                    importProgress = null;
                    restoreBackup(incoming);
                });
            } catch (Exception error) {
                android.util.Log.w("LedgerBackup", "Could not save pre-import backup", error);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    importProgress.dismiss();
                    importProgress = null;
                    Toast.makeText(this, "无法备份当前账本，导入已停止", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void writePreImportBackup(LedgerBackup.Snapshot previous) throws IOException {
        File directory = getNoBackupFilesDir();
        File current = new File(directory, "ledger-before-import.json");
        File draft = File.createTempFile("ledger-before-import-", ".json", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(draft)) {
                LedgerBackup.write(output, previous);
                output.getFD().sync();
            }
            Files.move(draft.toPath(), current.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            try { Files.deleteIfExists(draft.toPath()); }
            catch (IOException ignored) { }
        }
    }

    private void restoreBackup(LedgerBackup.Snapshot snapshot) {
        JSONObject settings = snapshot.settings;
        int reminderDays = settings.optInt("defaultRemind", LedgerReminders.defaultDays(this));
        if (reminderDays < -1 || (reminderDays > 1 && reminderDays != 3 && reminderDays != 7)) {
            reminderDays = LedgerReminders.defaultDays(this);
        }
        int reminderMinutes = settings.optInt("notifyMinutes", LedgerReminders.minutes(this));
        if (reminderMinutes < 0 || reminderMinutes >= 24 * 60) reminderMinutes = LedgerReminders.minutes(this);
        try {
            ledger.replaceAll(snapshot, LocalDate.now());
            resetWalletForWorkbook();
            rates.restore(snapshot.fx);
            JSONObject categories = snapshot.extras.optJSONObject("replicaCategories");
            if (categories != null) new CategoryCatalog(this).restore(categories);
            SharedPreferences.Editor edit = prefs().edit();
            String selected = snapshot.fx.optString("base", "CNY");
            if (snapshot.fx.opt("base") instanceof String && rates.hasRate(selected)) {
                edit.putString(ReplicaSettings.BASE_CURRENCY, selected);
            }
            edit.remove(BUDGET_CENTS).remove(BUDGET_CURRENCY);
            MonthlyBudget budget = MonthlyBudget.fromBackup(settings, selected);
            if (budget != null) {
                edit.putLong(BUDGET_CENTS, budget.cents).putString(BUDGET_CURRENCY, budget.currency);
            }
            restoreBoolean(edit, settings, "network", ReplicaSettings.NETWORK_ENABLED);
            restoreBoolean(edit, settings, "fxAuto", ReplicaSettings.AUTO_UPDATE_RATES);
            restoreBoolean(edit, settings, "haptics", ReplicaSettings.VIBRATION);
            restoreBoolean(edit, settings, "autoRecord", ReplicaSettings.AUTO_POST);
            restoreBoolean(edit, settings, "checkUpdates", ReplicaSettings.LEGACY_CHECK_UPDATES);
            restoreBoolean(edit, settings, "hideAmount", ReplicaSettings.HIDE_AMOUNTS);
            restoreBoolean(edit, settings, "hideAmounts", ReplicaSettings.HIDE_AMOUNTS);
            restoreBoolean(edit, settings, "realMoney", ReplicaSettings.REAL_MONEY);
            restoreBoolean(edit, settings, "cardFilm", ReplicaSettings.FILM_ENABLED);
            restoreBoolean(edit, settings, "weatherEnabled", ReplicaSettings.WEATHER_ENABLED);
            if (settings.has("frequentApps")) {
                new FrequentApps(this).save(FrequentApps.decode(settings.getJSONArray("frequentApps")));
                edit.putString(FrequentApps.MODE, FrequentApps.normalizeMode(settings.optString("frequentAppsMode")));
            }
            String theme = settings.optString("theme", "");
            if ("system".equals(theme) || "light".equals(theme) || "dark".equals(theme)) {
                edit.putString(ReplicaSettings.THEME, theme);
            }
            edit.putBoolean(ReplicaSettings.AI_ONLINE, false);
            String start = snapshot.extras.optString("since", "");
            if (start.length() >= 10) {
                try { edit.putString("ledger_start", LocalDate.parse(start.substring(0, 10)).toString()); }
                catch (java.time.format.DateTimeParseException ignored) { edit.remove("ledger_start"); }
            } else edit.remove("ledger_start");
            edit.apply();
            AiGateway.restoreBackupSettings(this, settings);
            if (settings.opt("weatherEnabled") instanceof Boolean) {
                WeatherStore.setEnabled(this, prefs().getBoolean(ReplicaSettings.WEATHER_ENABLED, true));
            }
            if (settings.opt("billReminder") instanceof Boolean) {
                LedgerReminders.setEnabled(this, settings.optBoolean("billReminder"));
            }
            LedgerReminders.setDefaultDays(this, reminderDays);
            LedgerReminders.setMinutes(this, reminderMinutes);
            LedgerReminders.resetForWorkbook(this);
            selectTab(0);
            Toast.makeText(this, "已导入备份", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException | org.json.JSONException error) {
            Toast.makeText(this, "导入失败，请检查备份资料", Toast.LENGTH_LONG).show();
        }
    }

    private static void restoreBoolean(SharedPreferences.Editor editor, JSONObject settings, String field, String key) {
        Object value = settings.opt(field);
        if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
    }


    private void postOccurrence(Ledger.Occurrence item) {
        if (item.rule.account == Ledger.UNASSIGNED_ACCOUNT) {
            Toast.makeText(this, "请先为账单选择账户", Toast.LENGTH_SHORT).show();
            editRule(item.rule);
            return;
        }
        String amount = ThemeColors.hidden(this) ? "••••" : ExchangeRates.format(item.rule.nativeCents, item.rule.currency);
        String detail = item.rule.name + "  " + amount + "\n" + item.date.format(SHORT_DAY) + " · " + accountName(item.rule.account);
        LedgerModal.confirm(this, LedgerModal.Mark.POST, "确认入账", detail, "取消", "入账", () -> {
            try {
                boolean posted = ledger.post(item);
                if (posted) confirmHaptic();
                LedgerReminders.reschedule(this);
                render();
                Toast.makeText(this, posted ? "已入账" : "这笔计划已入账", Toast.LENGTH_SHORT).show();
            } catch (IllegalArgumentException error) {
                Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
            } catch (SQLiteConstraintException error) {
                render();
                Toast.makeText(this, "这笔计划已入账或已移除", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String accountName(long id) {
        if (id == Ledger.UNASSIGNED_ACCOUNT) return Ledger.UNASSIGNED_ACCOUNT_NAME;
        for (Ledger.Account account : accounts) if (account.id == id) return account.name;
        return "账户";
    }

    private LocalDate editorDay() {
        if (screen == Screen.PRIMARY && tab == 0) return overviewDay;
        return screen == Screen.PRIMARY && tab == 1 ? selectedDay : LocalDate.now();
    }

    private JSONObject receiptSource() {
        return LedgerBackup.retainedTransactions(ledger.extras());
    }

    private void openReceipt(Ledger.Entry entry) {
        openReceipt(entry, OverviewEntryDetail.OpeningSource.DEFAULT);
    }

    private void openReceipt(Ledger.Entry entry, OverviewEntryDetail.OpeningSource source) {
        JSONObject archive = ledger.extras();
        if (entry.transfer != 0 || "还款".equals(entry.category)) {
            BookExtras book = new BookExtras(ledger, rates, accounts, entries, archive);
            Ledger.Entry payment = debtPaymentSource(book, entry);
            if (payment != null && openRepaymentReceipt(book, payment)) return;
        }
        JSONObject original = LedgerBackup.retainedTransactions(archive);
        OverviewEntryDetail.show(this, entry, () -> entries, accounts, rules, original, this::receiptSource, this::receiptPalette, this::repeatEntry,
                this::editEntry, this::deleteEntry, this::openReceipt, this::openLinkedBill, refundActions, source);
    }

    private final RefundSheet.Actions refundActions = new RefundSheet.Actions() {
        @Override public void post(Ledger.Entry source, long expectedRemaining, long amount, LocalDate day, String note) {
            ledger.refund(source, expectedRemaining, amount, day, note);
            confirmHaptic();
            render();
        }

        @Override public void undo(Ledger.Entry credit) {
            if (credit.refundOf == 0) return;
            deleteEntry(credit);
            confirmHaptic();
        }
    };

    private Ledger.Entry debtPaymentSource(BookExtras book, Ledger.Entry entry) {
        if (book.internalIdForPayment(entry) != 0) return entry;
        Ledger.Entry companion = transferCompanion(entry);
        return companion != null && book.internalIdForPayment(companion) != 0 ? companion : null;
    }

    private boolean openRepaymentReceipt(BookExtras book, Ledger.Entry entry) {
        long debtId = book.internalIdForPayment(entry);
        DebtPages.Debt debt = findDebt(book.debts(), debtId);
        if (debt == null) return false;
        List<BookExtras.DebtPayment> history = book.debtHistory(debt);
        long debtAmount = history.stream().filter(payment -> payment.entry != null && payment.entry.id == entry.id)
                .mapToLong(payment -> payment.amount).findFirst().orElse(0);
        OverviewEntryDetail.showDebtPayment(this, entry, debt, debtAmount, () -> entries, accounts,
                () -> editDebtPayment(debt.id, entry, false), () -> editDebtPayment(debt.id, entry, true),
                () -> deleteEntry(entry), () -> openLinkedDebt(entry), this::openReceipt, history);
        return true;
    }

    private int[] receiptPalette(Ledger.Entry entry, JSONObject original) {
        boolean dark = ThemeColors.dark(this);
        Bitmap icon = ReferenceAssets.appIcon(this, entry.appName, entry.appIcon);
        if (icon != null) return OverviewPalette.backdrop(ReferenceAssets.iconColor(icon, 0xff818389), dark);
        ReceiptPresentation presentation = ReceiptPresentation.from(this, entry, original);
        int categoryColor = presentation.categoryBackdropColor(this, entry);
        if (categoryColor != 0) return PageBackdrop.categoryReceiptColors(categoryColor, dark);
        String merchant = presentation.merchant.toLowerCase(Locale.ROOT);
        return entry.transfer != 0 ? dark ? PageBackdrop.DARK_TRANSFER_RECEIPT : PageBackdrop.TRANSFER_RECEIPT
                : merchant.contains("didi") || merchant.contains("滴滴")
                ? dark ? PageBackdrop.DARK_GOLD : PageBackdrop.OVERVIEW_GOLD
                : "居住".equals(entry.category) ? dark ? PageBackdrop.DARK_HOUSING_RECEIPT : PageBackdrop.HOUSING_RECEIPT
                : merchant.contains("telegram") ? dark ? PageBackdrop.DARK_COOL : PageBackdrop.OVERVIEW_COOL
                : overviewHero != null ? overviewHero.backdropPalette(entry.date)
                : dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM;
    }

    private void openLinkedBill(Ledger.Entry payment) {
        Ledger.Rule rule = findBill(payment.rule);
        if (rule != null) showBillDetails(billState(rule, null, payment));
    }

    private void undoPaidOccurrence(Ledger.Occurrence occurrence, Ledger.Entry payment) {
        boolean income = payment.nativeCents > 0;
        String action = income ? "撤销已收" : "撤销已扣";
        LedgerModal.confirm(this, LedgerModal.Mark.UNDO, action + "？",
                occurrence.rule.name + " · " + occurrence.date.format(SHORT_DAY) + "\n"
                        + Refunds.deletionMessage(payment, entries), "返回", action, () -> {
                    deleteEntry(payment);
                    openOccurrence(occurrence);
                });
    }

    private void openOccurrence(Ledger.Occurrence occurrence) {
        Ledger.Rule rule = findBill(occurrence.rule.id);
        if (rule != null) showBillDetails(billState(rule, rule.active ? occurrence : null, null));
    }

    private Ledger.Rule findBill(long id) {
        for (Ledger.Rule rule : rules) if (rule.id == id) return rule;
        return null;
    }

    private OverviewEntryDetail.BillState billState(Ledger.Rule rule, Ledger.Occurrence focused, Ledger.Entry posted) {
        LocalDate today = LocalDate.now();
        if (!rule.active && posted == null) {
            for (Ledger.Entry entry : entries) {
                if (entry.rule == rule.id) {
                    posted = entry;
                    break;
                }
            }
        }
        LocalDate first = today;
        if (posted != null && !posted.date.isBefore(today)) first = posted.date.plusDays(1);
        List<Ledger.Occurrence> due = Ledger.upcoming(Collections.singletonList(rule), entries, first, first.plusYears(2));
        LocalDate upcoming = due.isEmpty() ? null : due.get(0).date;
        LocalDate date = posted != null ? posted.date : focused != null ? focused.date : upcoming != null ? upcoming : rule.start;
        return new OverviewEntryDetail.BillState(new Ledger.Occurrence(rule, date), posted, upcoming);
    }

    private void showBillDetails(OverviewEntryDetail.BillState state) {
        boolean dark = ThemeColors.dark(this);
        int[] colors;
        Ledger.Rule rule = state.occurrence.rule;
        if ("netflix".equals(ReferenceAssets.brandKey(this, rule.service))) {
            colors = dark ? new int[]{0xff391c23, 0xff612d39, 0xff9b565c, 0xff693744}
                    : new int[]{0xff6f2e2d, 0xffad4c50, 0xffdb8084, 0xffed969b};
        } else if (state.posted != null) {
            colors = receiptPalette(state.posted, LedgerBackup.retainedTransactions(ledger.extras()));
        } else colors = dark ? PageBackdrop.DARK_COOL : PageBackdrop.OVERVIEW_COOL;
        OverviewEntryDetail.showBill(this, state, () -> entries, accounts, colors, refundActions, new OverviewEntryDetail.BillActions() {
            @Override public void post(Ledger.Occurrence occurrence) { postOccurrence(occurrence); }
            @Override public void undo(Ledger.Occurrence occurrence, Ledger.Entry entry) { undoPaidOccurrence(occurrence, entry); }
            @Override public void edit(Ledger.Rule rule) { editRule(rule); }
            @Override public OverviewEntryDetail.BillState changeStatus(Ledger.Rule rule, Ledger.Rule.Status status) {
                if (status == Ledger.Rule.Status.CANCELLED) ledger.cancelRule(rule.id, LocalDate.now().minusDays(1));
                else ledger.setRuleActive(rule.id, status == Ledger.Rule.Status.ACTIVE);
                LedgerReminders.reschedule(MainActivity.this);
                render();
                Ledger.Rule updated = findBill(rule.id);
                return updated == null ? null : billState(updated, null, null);
            }
            @Override public OverviewEntryDetail.BillState history(Ledger.Entry entry) {
                Ledger.Rule current = findBill(entry.rule);
                return current == null ? null : billState(current, null, entry);
            }
        });
    }

    private void repeatEntry(Ledger.Entry entry) {
        Ledger.Entry other = transferCompanion(entry);
        Ledger.Entry source = other != null && other.nativeCents < 0 ? other : entry;
        Ledger.Entry target = source == entry ? other : entry;
        long linkedAccount = target == null ? 0 : target.account;
        LocalDate today = LocalDate.now();
        JSONObject original = receiptSource();
        ReceiptPresentation receipt = ReceiptPresentation.from(this, source, original);
        boolean repayment = OverviewEntryDetail.isCreditRepayment(source, target, accounts, original);
        Ledger.Entry draft = new Ledger.Entry(0, source.cents, source.account, 0, today,
                source.displayCategory(), receipt.merchant, LocalTime.now().withSecond(0).withNano(0), entry.transfer,
                source.nativeCents, source.currency, source.accountCents, source.appName, source.appIcon, source.subcategory);
        TransactionEditor.show(this, accounts, draft, today, source.transfer == 0 ? receipt.withoutRemark() : null,
                this::saveEditedEntry, null,
                transfer -> saveTransfer(0, transfer, repayment && transfer.destinationAccount == linkedAccount),
                linkedAccount, this::accountBalance);
    }

    private void deleteEntry(Ledger.Entry entry) {
        ledger.deleteEntry(entry.id);
        LedgerReminders.reschedule(this);
        render();
    }

    private void editEntry(Ledger.Entry existing) {
        if (existing != null && existing.refundOf != 0) {
            openReceipt(existing);
            return;
        }
        if (existing == null) {
            editNew(0);
            return;
        }
        Ledger.Entry other = transferCompanion(existing);
        if (existing.transfer != 0 || "还款".equals(existing.category)) {
            BookExtras book = bookExtras();
            Ledger.Entry payment = debtPaymentSource(book, existing);
            if (payment != null) {
                editDebtPayment(book.internalIdForPayment(payment), payment, true);
                return;
            }
            if (existing.transfer != 0 && other == null) {
                openLinkedDebt(existing);
                return;
            }
        }
        Ledger.Entry source = other != null && other.nativeCents < 0 ? other : existing;
        Ledger.Entry target = source == existing ? other : existing;
        long linkedAccount = target == null ? 0 : target.account;
        JSONObject original = receiptSource();
        ReceiptPresentation receipt = source.transfer == 0
                ? ReceiptPresentation.from(this, source, original) : null;
        boolean repayment = OverviewEntryDetail.isCreditRepayment(source, target, accounts, original);
        TransactionEditor.show(this, accounts, source, editorDay(), receipt, this::saveEditedEntry,
                () -> deleteEntry(existing), draft -> saveTransfer(existing.transfer, draft, repayment),
                linkedAccount, this::accountBalance, () -> entries);
    }

    private Ledger.Entry transferCompanion(Ledger.Entry entry) {
        if (entry.transfer != 0) {
            for (Ledger.Entry candidate : entries) {
                if (candidate.transfer == entry.transfer && candidate.id != entry.id) return candidate;
            }
        }
        return null;
    }

    private void editNew(int mode) {
        TransactionEditor.showNew(this, accounts, () -> entries, editorDay(), mode, 0, this::saveEditedEntry,
                draft -> saveTransfer(0, draft), this::accountBalance);
    }

    private void repayCredit(Ledger.Account account) {
        TransactionEditor.showRepayment(this, accounts, LocalDate.now(), account.id, this::saveEditedEntry,
                draft -> saveTransfer(0, draft, draft.destinationAccount == account.id), this::accountBalance);
    }

    private void saveEditedEntry(Ledger.Entry entry, String merchant, String remark) {
        ledger.saveTransaction(entry, merchant, remark);
        afterEntrySave(entry.date);
    }

    private void saveTransfer(long id, TransactionEditor.TransferDraft draft) {
        saveTransfer(id, draft, false);
    }

    private void saveTransfer(long id, TransactionEditor.TransferDraft draft, boolean repayment) {
        ledger.saveTransfer(id, draft.cents, draft.sourceAccount, draft.destinationAccount,
                draft.date, draft.time, draft.note, repayment);
        afterEntrySave(draft.date);
    }

    private void afterEntrySave(LocalDate date) {
        confirmHaptic();
        if (screen == Screen.PRIMARY && tab == 0) overviewDay = date;
        if (screen == Screen.PRIMARY && tab == 1) {
            selectedDay = date;
            month = YearMonth.from(date);
        }
        render();
    }

    private void confirmHaptic() {
        if (!vibration()) return;
        int effect = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY;
        getWindow().getDecorView().performHapticFeedback(effect);
    }

    private long accountBalance(long id) {
        for (Ledger.Account account : accounts) {
            if (account.id == id) return Ledger.accountBalance(account, entries, LocalDate.now());
        }
        return 0;
    }


    private void editAccount(Ledger.Account account) {
        editAccount(account, null);
    }

    private void editAccount(Ledger.Account account, Consumer<Ledger.Account> created) {
        String deletionMessage = "";
        if (account != null) {
            long records = entries.stream().filter(item -> item.account == account.id).count();
            long recurring = rules.stream().filter(rule -> rule.account == account.id).count();
            if (records > 0 || recurring > 0) {
                deletionMessage = "有" + records + " 笔流水、" + recurring + " 个周期账单用这个账户。"
                        + "删除后流水会保留（只是不再计入任何余额），周期账单会变成「未指定账户」。";
            }
        }
        int walletPosition = account == null ? 0 : accounts.indexOf(account);
        AccountEditor.show(this, account, account == null ? 0 : accountBalance(account.id), walletPosition, draft -> {
            if (!rates.hasRate(draft.currency)) throw new IllegalArgumentException("请先在汇率设置中填写 " + draft.currency + " 的汇率");
            long savedId = ledger.saveAccountInCurrency(draft.account(), draft.currentBalance, LocalDate.now());
            render();
            if (created != null) created.accept(ledger.account(savedId));
        }, account == null ? null : () -> detachWalletAccount(account.id), deletionMessage);
    }

    private void detachWalletAccount(long id) {
        ledger.detachAccount(id);
        DemoMode.storage(this, "ledger-display").edit().remove("wallet-peeled-" + id)
                .remove("wallet-balance-hidden-" + id).apply();
        if (prefs().getLong("editor-account", 0) == id) prefs().edit().remove("editor-account").apply();
        if (selectedWalletAccountId == id) selectedWalletAccountId = 0;
        LedgerReminders.reschedule(this);
        render();
    }

    private void adjustAccountBalance(Ledger.Account account) {
        long balance = accountBalance(account.id);
        if (account.isCredit()) {
            WalletInputSheet.amount(this, "当前欠款", account.currency, Math.max(0, -balance), debt -> {
                ledger.saveAccountInCurrency(account, -debt, LocalDate.now());
                render();
            });
            return;
        }
        WalletInputSheet.balance(this, account.name + " 现在的余额", account.currency, balance, value -> {
            ledger.saveAccountInCurrency(account, value, LocalDate.now());
            render();
        });
    }

    private void editRule(Ledger.Rule rule) {
        BillEditor.show(this, accounts, rule, this::saveRule, rule == null ? null : () -> {
            ledger.deleteRule(rule.id);
            LedgerReminders.reschedule(this);
            render();
        });
    }

    private void saveRule(Ledger.Rule draft) {
        ledger.saveRule(draft);
        if (prefs().getBoolean(ReplicaSettings.AUTO_POST, true)) ledger.postDue(LocalDate.now());
        LedgerReminders.reschedule(this);
        render();
    }

    private void itemRow(LinearLayout root, String title, String detail, String amount, int amountColor, Runnable click) {
        LinearLayout item = row();
        item.setBackground(touch(WHITE, 12));
        padding(item, 4, 10, 4, 10);
        LinearLayout caption = column();
        TextView name = label(title, 16, INK, true);
        caption.addView(name);
        add(caption, label(detail, 12, MUTED, false), 2);
        item.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        space(item, 8);
        item.addView(label(amount, 15, amountColor, true));
        item.setOnClickListener(v -> click.run());
        root.addView(item);
    }

    private void empty(LinearLayout parent, String message) {
        LinearLayout panel = card(WHITE);
        panel.addView(label(message, 14, MUTED, false));
        add(parent, panel, 0);
    }

    private static String money(long cents) {
        return (cents < 0 ? "−¥" : "¥") + String.format(Locale.US, "%,.2f", java.math.BigDecimal.valueOf(cents, 2).abs());
    }

    private static String decimal(long cents) {
        return java.math.BigDecimal.valueOf(cents, 2).toPlainString();
    }

    private TextView label(String value, float size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(ThemeColors.mask(this, value));
        text.setTextColor(ThemeColors.text(this, color));
        text.setTextSize(size);
        text.setIncludeFontPadding(false);
        text.setTypeface(ReferenceAssets.text(this, bold ? 600 : 400));
        return text;
    }

    private LinearLayout card(int color) {
        LinearLayout panel = column();
        panel.setBackground(shape(color, 19));
        padding(panel, 16, 16, 16, 16);
        return panel;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(ThemeColors.surface(this, color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private RippleDrawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x24316958), shape(color, radius), shape(Color.WHITE, radius));
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private void add(LinearLayout parent, View child, int margin) {
        add(parent, child, margin, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void add(LinearLayout parent, View child, int margin, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }

    private void gap(LinearLayout parent, int size) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(size)));
    }

    private void space(LinearLayout parent, int size) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(dp(size), 1));
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class Icon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Rect glyphBounds = new Rect();
        private final String name;
        private final String glyph;

        Icon(String name, int color) {
            super(MainActivity.this);
            this.name = name;
            paint.setColor(color);
            String tabler = tablerGlyph(name);
            paint.setTypeface(ReferenceAssets.icons(MainActivity.this));
            paint.setTextSize(24);
            glyph = tabler != null && paint.hasGlyph(tabler) ? tabler : null;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.05f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24, size / 24);
            if (glyph != null) {
                paint.setStyle(Paint.Style.FILL);
                paint.getTextBounds(glyph, 0, glyph.length(), glyphBounds);
                canvas.drawText(glyph, 12f - glyphBounds.exactCenterX(), 12f - glyphBounds.exactCenterY(), paint);
                canvas.restore();
                return;
            }
            switch (name) {
                case "add":
                    canvas.drawLine(5, 12, 19, 12, paint);
                    canvas.drawLine(12, 5, 12, 19, paint);
                    break;
                case "search":
                    canvas.drawCircle(10, 10, 5.5f, paint);
                    canvas.drawLine(14.5f, 14.5f, 20, 20, paint);
                    break;
                case "back":
                    poly(canvas, 12, 6, 6, 12, 12, 18);
                    canvas.drawLine(6, 12, 20, 12, paint);
                    break;
                case "next":
                    poly(canvas, 9, 5, 16, 12, 9, 19);
                    break;
                case "overview":
                    canvas.drawRoundRect(2, 3, 8, 9, 1.3f, 1.3f, paint);
                    canvas.drawRoundRect(2, 14, 8, 20, 1.3f, 1.3f, paint);
                    canvas.drawLine(12, 4, 21, 4, paint);
                    canvas.drawLine(12, 8, 18, 8, paint);
                    canvas.drawLine(12, 15, 21, 15, paint);
                    canvas.drawLine(12, 19, 18, 19, paint);
                    break;
                case "calendar":
                    canvas.drawRoundRect(3, 5, 21, 21, 3, 3, paint);
                    canvas.drawLine(3, 10, 21, 10, paint);
                    canvas.drawLine(8, 3, 8, 7, paint);
                    canvas.drawLine(16, 3, 16, 7, paint);
                    canvas.drawLine(8, 14, 8, 18, paint);
                    canvas.drawLine(12, 14, 12, 18, paint);
                    canvas.drawLine(16, 14, 16, 18, paint);
                    break;
                case "report":
                    poly(canvas, 3, 20, 3, 13, 9, 13, 9, 5, 15, 5, 15, 9, 21, 9, 21, 20, 3, 20);
                    canvas.drawLine(9, 13, 9, 20, paint);
                    canvas.drawLine(15, 9, 15, 20, paint);
                    break;
                case "wallet":
                    canvas.drawRoundRect(3, 6, 20, 20, 3, 3, paint);
                    canvas.drawRoundRect(14, 10, 22, 16, 2, 2, paint);
                    canvas.drawPoint(17, 13, paint);
                    break;
                case "assistant":
                    canvas.drawRoundRect(6, 4, 18, 12, 2, 2, paint);
                    canvas.drawLine(12, 2, 12, 4, paint);
                    canvas.drawPoint(9.5f, 8, paint);
                    canvas.drawPoint(14.5f, 8, paint);
                    canvas.drawRoundRect(9, 12, 15, 19, 1.5f, 1.5f, paint);
                    canvas.drawLine(9, 14, 5, 16, paint);
                    canvas.drawLine(15, 14, 19, 16, paint);
                    canvas.drawLine(9, 18, 9, 22, paint);
                    canvas.drawLine(15, 18, 15, 22, paint);
                    break;
                case "warning":
                    poly(canvas, 12, 3, 22, 20, 2, 20, 12, 3);
                    canvas.drawLine(12, 10, 12, 14, paint);
                    canvas.drawPoint(12, 17, paint);
                    break;
                case "globe":
                    canvas.drawCircle(12, 12, 9, paint);
                    canvas.drawOval(8, 3, 16, 21, paint);
                    canvas.drawLine(4, 9, 20, 9, paint);
                    canvas.drawLine(4, 15, 20, 15, paint);
                    break;
                case "spark":
                    poly(canvas, 10, 4, 12, 9, 17, 11, 12, 13, 10, 18, 8, 13, 3, 11, 8, 9, 10, 4);
                    canvas.drawLine(19, 3, 19, 7, paint);
                    canvas.drawLine(17, 5, 21, 5, paint);
                    canvas.drawLine(19, 16, 19, 20, paint);
                    canvas.drawLine(17, 18, 21, 18, paint);
                    break;
                case "money":
                    canvas.drawCircle(12, 12, 9, paint);
                    canvas.drawLine(12, 6, 12, 18, paint);
                    poly(canvas, 15, 8, 10, 8, 9, 10, 11, 12, 14, 12, 15, 14, 14, 16, 9, 16);
                    break;
                case "database":
                    canvas.drawOval(4, 3, 20, 9, paint);
                    canvas.drawLine(4, 6, 4, 18, paint);
                    canvas.drawLine(20, 6, 20, 18, paint);
                    canvas.drawArc(4, 10, 20, 16, 0, 180, false, paint);
                    canvas.drawArc(4, 15, 20, 21, 0, 180, false, paint);
                    break;
                case "device":
                    canvas.drawRoundRect(5, 2, 16, 22, 2.4f, 2.4f, paint);
                    canvas.drawPoint(10.5f, 18, paint);
                    poly(canvas, 21, 6, 19, 9, 21, 12, 19, 15, 21, 18);
                    break;
                default:
                    throw new IllegalStateException("Unknown icon " + name);
            }
            canvas.restore();
        }

        private String tablerGlyph(String icon) {
            switch (icon) {
                case "overview": return "\uef40";
                case "report": return "\uea59";
                case "wallet": return "\ueb75";
                case "search": return "\ueb1c";
                case "assistant": return "\uf00b";
                case "add": return "\ueb0b";
                case "back": return "\uea19";
                case "next": return "\uea61";
                default: return null;
            }
        }

        private void poly(Canvas canvas, float... coordinates) {
            path.rewind();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
            canvas.drawPath(path, paint);
        }
    }

}
