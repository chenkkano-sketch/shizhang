package io.tallygarden.ledger;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

final class LedgerPages {
    private static final float REFERENCE_SCALE = 11f / 12f;
    private static final int INK = 0xff19191d;
    private static final int MUTED = 0xff68676d;
    private static final int WHITE = 0xfffcfbfd;
    private static final int BLUE = 0xff0879df;
    private static final int GREEN = 0xff158258;
    private static final String[] WEEKDAYS = {"一", "二", "三", "四", "五", "六", "日"};
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA);

    private final Context context;
    private final List<Ledger.Entry> entries;
    private final List<Ledger.Account> accounts;
    private final List<Ledger.Rule> rules;
    private final boolean demo;
    private final JSONObject originalTransactions;
    private final ExchangeRates displayRates;
    private final String displayCurrency;
    private final Map<Long, Ledger.Account> accountsById = new HashMap<>();
    private final Map<Long, Bitmap> accountImages = new HashMap<>();

    LedgerPages(Context context, List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules) {
        this(context, entries, accounts, rules, false);
    }

    LedgerPages(Context context, List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules, boolean demo) {
        this(context, entries, accounts, rules, demo, null);
    }

    LedgerPages(Context context, List<Ledger.Entry> entries, List<Ledger.Account> accounts, List<Ledger.Rule> rules,
                boolean demo, JSONObject originalTransactions) {
        this.context = context;
        this.entries = entries;
        this.accounts = accounts;
        this.rules = rules;
        this.demo = demo;
        this.originalTransactions = originalTransactions;
        displayRates = new ExchangeRates(context);
        String requested = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        displayCurrency = displayRates.hasRate(requested) ? requested : "CNY";
        for (Ledger.Account account : accounts) accountsById.put(account.id, account);
    }

    void calendar(LinearLayout parent, YearMonth month, LocalDate selected,
                  IntConsumer shiftMonth, Consumer<LocalDate> selectDay, Runnable addEntry,
                  Consumer<Ledger.Entry> editEntry, Consumer<Ledger.Occurrence> postOccurrence,
                  Runnable showYear, View backdrop) {
        boolean dark = ThemeColors.dark(context);
        List<Ledger.Entry> monthEntries = inMonth(month);
        CashflowTotals total = new CashflowTotals(displayRates, monthEntries);
        Map<LocalDate, CashflowTotals> dayTotals = new HashMap<>();
        Map<LocalDate, List<Ledger.Entry>> byDate = new HashMap<>();
        Map<Long, Ledger.Entry> transferSources = new HashMap<>();
        Map<Long, Ledger.Entry> transferTargets = new HashMap<>();
        Set<Long> shownTransfers = new HashSet<>();
        for (Ledger.Entry entry : entries) {
            if (entry.transfer == 0) continue;
            (entry.nativeCents < 0 ? transferSources : transferTargets).put(entry.transfer, entry);
        }
        for (Ledger.Entry entry : monthEntries) {
            if (entry.transfer == 0) {
                dayTotals.computeIfAbsent(entry.date, key -> new CashflowTotals(displayRates)).accept(entry);
                byDate.computeIfAbsent(entry.date, key -> new ArrayList<>()).add(entry);
            } else if (shownTransfers.add(entry.transfer)) {
                Ledger.Entry source = transferSources.get(entry.transfer);
                Ledger.Entry visible = source != null && YearMonth.from(source.date).equals(month) ? source : entry;
                byDate.computeIfAbsent(visible.date, key -> new ArrayList<>()).add(visible);
            }
        }
        for (List<Ledger.Entry> rows : byDate.values()) rows.sort(Comparator.comparing((Ledger.Entry entry) -> entry.time)
                .thenComparingLong(entry -> entry.id).reversed());

        LocalDate today = LocalDate.now();
        LocalDate firstDay = month.atDay(1);
        LocalDate lastDay = month.atEndOfMonth();
        LocalDate forecastStart = firstDay.isBefore(today) ? today : firstDay;
        List<Ledger.Occurrence> upcoming = forecastStart.isAfter(lastDay) ? Collections.emptyList()
                : Ledger.upcoming(rules, entries, forecastStart, lastDay);
        Map<LocalDate, List<Ledger.Occurrence>> upcomingDates = new HashMap<>();
        for (Ledger.Occurrence item : upcoming) {
            upcomingDates.computeIfAbsent(item.date, key -> new ArrayList<>()).add(item);
        }

        CalendarSurface calendar = new CalendarSurface();
        LinearLayout stack = column();
        calendar.addView(stack, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout front = column();
        pad(front, 23, 17, 18, 0);
        add(stack, front, 0, -2);
        LinearLayout controls = row();
        controls.setClipChildren(false);
        TextView title = text(month.getMonthValue() + "月", 40, Color.WHITE, true);
        title.setTypeface(ReferenceAssets.text(context, 700));
        controls.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        GlassSurface year = calendarButton(centered("年", 18, Color.WHITE, true), "年视图", backdrop, false, showYear);
        controls.addView(year, new LinearLayout.LayoutParams(dp(62), dp(50)));
        View addIcon = new WalletArtwork.Icon(context, "add", Color.WHITE, .43f, false);
        GlassSurface plus = calendarButton(addIcon, "记一笔", backdrop, false, addEntry);
        LinearLayout.LayoutParams plusLayout = new LinearLayout.LayoutParams(dp(50), dp(50));
        plusLayout.leftMargin = dp(11);
        plusLayout.rightMargin = dp(1);
        controls.addView(plus, plusLayout);
        add(front, controls, 0, 53);

        LinearLayout monthHeadline = row();
        String yearLabel = month.getYear() == LocalDate.now().getYear() ? "" : month.getYear() + "年 · ";
        monthHeadline.addView(text(yearLabel + total.count + " 笔 · 支出", 15, 0xddffffff, false),
                new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout weatherContent = row();
        weatherContent.setGravity(Gravity.CENTER);
        TextView weatherLabel = centered("", 14, Color.WHITE, true);
        weatherLabel.setSingleLine();
        weatherLabel.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable weatherShell = new GradientDrawable();
        weatherShell.setColor(dark ? 0x40ced4e0 : 0x42e7f1ff);
        weatherShell.setCornerRadius(dp(40));
        weatherShell.setStroke(dp(.8f), dark ? 0x2bdde6f0 : 0x32ffffff);
        FrameLayout weather = new FrameLayout(context);
        weather.setBackground(new RippleDrawable(ColorStateList.valueOf(0x18ffffff), weatherShell, shape(Color.WHITE, 40)));
        weather.setContentDescription("天气");
        if (!DemoMode.enabled(context)) weather.setOnClickListener(view -> WeatherSheet.show((Activity) context, demo));
        weatherContent.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        weather.addView(weatherContent, new FrameLayout.LayoutParams(-1, -1));
        monthHeadline.addView(weather, new LinearLayout.LayoutParams(dp(106), dp(32)));
        add(front, monthHeadline, 15, -2);
        LinearLayout balanceRow = row();
        balanceRow.setGravity(Gravity.BOTTOM);
        TextView spent = largeAmount(total.expense, 40, Color.WHITE);
        balanceRow.addView(spent, new LinearLayout.LayoutParams(0, -2, 1));
        TextView received = text("收入 " + money(total.income), 15, 0xeeffffff, true);
        pad(received, 0, 0, 0, 5);
        balanceRow.addView(received);
        add(front, balanceRow, 0, -2);
        LinearLayout dayHeading = row();
        pad(dayHeading, 22, 0, 22, 0);
        TextView dayHeader = text("", 21, INK, true);
        LinearLayout dayWeather = row();
        LinearLayout.LayoutParams dayWeatherSize = new LinearLayout.LayoutParams(-2, dp(23));
        dayWeatherSize.leftMargin = dp(8);
        dayWeather.setBackground(shape(dark ? 0xff292c34 : 0xfff0f0f3, 14));
        pad(dayWeather, 7, 0, 7, 0);
        if (!DemoMode.enabled(context)) dayWeather.setOnClickListener(view -> WeatherSheet.show((Activity) context, demo));
        TextView dayAmount = text("", 16, MUTED, false);
        dayAmount.setTypeface(ReferenceAssets.numbers(context, 700));
        dayHeading.addView(dayHeader, new LinearLayout.LayoutParams(-2, -2));
        dayHeading.addView(dayWeather, dayWeatherSize);
        dayHeading.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        dayHeading.addView(dayAmount, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout daySheet = column();
        CategoryCatalog catalog = new CategoryCatalog(context);
        Consumer<LocalDate> showDay = day -> {
            dayHeader.setText(day.format(DAY).replace("星期", "周") + (day.equals(LocalDate.now()) ? " · 今天" : ""));
            calendar.selectWeatherDay(day);
            showDayReceipts(dayAmount, daySheet, day, byDate.get(day), upcomingDates.get(day),
                    transferSources, transferTargets, catalog, addEntry, editEntry, postOccurrence);
        };
        LiquidCalendar pool = new LiquidCalendar(month, selected, dayTotals, upcomingDates, shiftMonth, selectDay, showDay);
        calendar.bindWeather(weather, weatherContent, weatherLabel, pool.pool, dayWeather, backdrop, () -> {
            year.refreshBackdrop();
            plus.refreshBackdrop();
        });
        showDay.accept(selected);
        addPadded(stack, pool, dark ? 10 : 13, pool.preferredHeight(), 15);
        add(parent, calendar, 0, -2);
        add(parent, dayHeading, 30, -2);
        add(parent, daySheet, 11, -2);

        LinearLayout summary = column();
        pad(summary, 22, 0, 22, 0);
        summary.addView(headingRow(month.getMonthValue() + "月流水", text(total.count + " 笔", 16, MUTED, false)));
        TextView monthlyTotals = text("支出 " + money(total.expense) + "  ·  收入 " + money(total.income)
                + "  ·  结余 " + money(total.income.subtract(total.expense)), 15, MUTED, false);
        monthlyTotals.setLineSpacing(dp(4), 1f);
        add(summary, monthlyTotals, 9, -2);
        add(parent, summary, 22, -2);
        if (!upcoming.isEmpty()) {
            BigDecimal due = BigDecimal.ZERO;
            for (Ledger.Occurrence occurrence : upcoming) due = due.add(occurrenceAmount(occurrence));
            LinearLayout dueHeading = row();
            pad(dueHeading, 22, 0, 22, 0);
            dueHeading.addView(text("本月还要扣", 16, MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
            dueHeading.addView(text(money(due), 15, MUTED, true));
            add(parent, dueHeading, 30, -2);
            LinearLayout open = column();
            for (Ledger.Occurrence occurrence : upcoming) {
                addReceiptRow(open, calendarOccurrence(occurrence, catalog, postOccurrence));
            }
            add(parent, open, 9, -2);
        }
    }

    private BigDecimal occurrenceAmount(Ledger.Occurrence occurrence) {
        Ledger.Rule rule = occurrence.rule;
        return displayRates.exactCny(rule.nativeCents, rule.currency, rule.cents).abs();
    }

    private ReceiptRow calendarOccurrence(Ledger.Occurrence occurrence, CategoryCatalog catalog,
                                          Consumer<Ledger.Occurrence> open) {
        Ledger.Rule rule = occurrence.rule;
        String account = rule.alias.isEmpty() ? accountName(rule.account) : rule.alias;
        String subtitle = occurrence.date.getMonthValue() + "月" + occurrence.date.getDayOfMonth() + "日";
        String nativeAmount = rule.currency.equals(displayCurrency) ? "" : money(Math.abs(rule.nativeCents), rule.currency);
        CategoryCatalog.Item category = catalog.find(rule.nativeCents > 0, rule.category);
        return ReceiptRow.calendarOccurrence(context, occurrence, category, account, accountImage(rule.account), subtitle,
                money(occurrenceAmount(occurrence)), nativeAmount, () -> open.accept(occurrence));
    }

    private void showDayReceipts(TextView amount, LinearLayout sheet, LocalDate date,
                                 List<Ledger.Entry> dateEntries, List<Ledger.Occurrence> pending,
                                 Map<Long, Ledger.Entry> transferSources, Map<Long, Ledger.Entry> transferTargets,
                                 CategoryCatalog catalog,
                                 Runnable addEntry, Consumer<Ledger.Entry> editEntry,
                                 Consumer<Ledger.Occurrence> postOccurrence) {
        CashflowTotals totals = new CashflowTotals(displayRates);
        if (dateEntries != null) for (Ledger.Entry entry : dateEntries) totals.accept(entry);
        BigDecimal displayed = totals.expense.signum() > 0 ? totals.expense : totals.income;
        amount.setText(displayed.signum() > 0 ? ThemeColors.mask(context, money(displayed)) : "");
        sheet.removeAllViews();
        if ((dateEntries == null || dateEntries.isEmpty()) && (pending == null || pending.isEmpty())) {
            boolean future = date.isAfter(LocalDate.now());
            LinearLayout empty = row();
            empty.setGravity(Gravity.CENTER);
            GradientDrawable outline = new GradientDrawable();
            outline.setCornerRadius(dp(22));
            outline.setStroke(dp(1), ThemeColors.dark(context) ? 0xff34343c : 0x2b65717d);
            empty.setBackground(outline);
            empty.addView(text(future ? "这天没有待扣账单" : "这天还没有记账", 16, MUTED, false));
            if (!future) {
                TextView add = text("＋ 记一笔", 16, BLUE, true);
                pad(add, 22, 16, 10, 16);
                add.setOnClickListener(view -> addEntry.run());
                empty.addView(add);
            }
            addPadded(sheet, empty, 2, 86, 17);
            return;
        }
        if (dateEntries != null) {
            for (Ledger.Entry entry : dateEntries) {
                CategoryCatalog.Item category = catalog.forEntry(entry);
                if (entry.transfer == 0) {
                    addReceiptRow(sheet, new ReceiptRow(context, entry, category, accountName(entry.account), accountImage(entry.account),
                            () -> editEntry.accept(entry), false, originalTransactions));
                } else {
                    Ledger.Entry source = transferSources.get(entry.transfer);
                    Ledger.Entry target = transferTargets.get(entry.transfer);
                    String route = source == null || target == null ? accountName(entry.account)
                            : accountName(source.account) + " → " + accountName(target.account);
                    addReceiptRow(sheet, ReceiptRow.calendarTransfer(context, entry, route, () -> editEntry.accept(entry)));
                }
            }
        }
        if (pending != null) {
            for (Ledger.Occurrence occurrence : pending) {
                addReceiptRow(sheet, calendarOccurrence(occurrence, catalog, postOccurrence));
            }
        }
    }

    private void addReceiptRow(LinearLayout sheet, ReceiptRow row) {
        sheet.addView(row, new LinearLayout.LayoutParams(-1, ReceiptRow.height(context)));
    }

    private final class CalendarSurface extends FrameLayout {
        private final WeatherStore weatherStore = WeatherStore.open(context);
        private final Runnable refreshTimer = this::refreshWeather;
        private Runnable unsubscribe;
        private View weatherButton;
        private LinearLayout weatherContent;
        private TextView weatherBadge;
        private Pool liquid;
        private LinearLayout dayWeather;
        private LocalDate weatherDay;
        private PageBackdrop weatherBackground;
        private WeatherEffect.Atmosphere atmosphere;

        CalendarSurface() {
            super(context);
        }

        void bindWeather(View button, LinearLayout currentWeather, TextView badge, Pool pool, LinearLayout dayBadge,
                View backdrop, Runnable refreshControls) {
            weatherButton = button;
            weatherContent = currentWeather;
            weatherBadge = badge;
            liquid = pool;
            dayWeather = dayBadge;
            if (backdrop instanceof PageBackdrop && backdrop.getParent() instanceof FrameLayout) {
                weatherBackground = (PageBackdrop) backdrop;
                FrameLayout scene = (FrameLayout) backdrop.getParent();
                atmosphere = new WeatherEffect.Atmosphere(context, ThemeColors.dark(context), () -> {
                    weatherBackground.invalidate();
                    refreshControls.run();
                });
                scene.addView(atmosphere, scene.indexOfChild(backdrop) + 1, new FrameLayout.LayoutParams(-1, -2));
                weatherBackground.setCalendarAtmosphere(atmosphere);
            }
            showWeatherState(weatherStore.state());
        }

        void selectWeatherDay(LocalDate day) {
            weatherDay = day;
            showDayWeather(weatherStore.state());
        }

        private void showDayWeather(WeatherStore.State state) {
            if (dayWeather == null) return;
            dayWeather.setVisibility(GONE);
            if (!state.enabled || weatherDay == null || weatherDay.isBefore(LocalDate.now())) return;
            WeatherStore.Forecast forecast = demo && state.city == null ? WeatherSheet.sampleForecast() : state.forecast;
            if (forecast == null) return;
            for (WeatherStore.Day day : forecast.days) {
                if (!day.date.equals(weatherDay) || !Double.isFinite(day.low) || !Double.isFinite(day.high)) continue;
                dayWeather.removeAllViews();
                View icon = new WeatherGlyph(context, WeatherSheet.icon(day.condition, true), 0xff3888d8);
                dayWeather.addView(icon, new LinearLayout.LayoutParams(dp(14), dp(14)));
                TextView range = text(Math.round(day.low) + "°/" + Math.round(day.high) + "°", 12, MUTED, false);
                pad(range, 3, 0, 0, 0);
                dayWeather.addView(range);
                dayWeather.setContentDescription(day.condition.label + " " + range.getText());
                dayWeather.setVisibility(VISIBLE);
                break;
            }
        }

        private void showWeatherState(WeatherStore.State state) {
            if (weatherBadge == null || liquid == null) return;
            weatherButton.setVisibility(state.enabled ? VISIBLE : GONE);
            WeatherStore.Condition condition = WeatherStore.Condition.UNKNOWN;
            boolean daylight = true;
            if (state.enabled) {
                if (state.city != null) {
                    if (state.forecast != null) {
                        weatherBadge.setText(Math.round(state.forecast.temperature)
                                + "° · " + state.city.name);
                        condition = state.forecast.condition;
                        daylight = state.forecast.dayTime;
                    } else {
                        weatherBadge.setText(state.city.name);
                    }
                } else if (demo) {
                    weatherBadge.setText(Math.round(WeatherSheet.sampleForecast().temperature) + "° · 武汉");
                    condition = WeatherStore.Condition.CLOUD;
                    daylight = false;
                } else {
                    weatherBadge.setText("天气");
                }
                if (state.preview != WeatherStore.Preview.REAL_TIME) {
                    condition = state.preview.condition;
                    daylight = state.preview.dayTime;
                    weatherBadge.setText("预览 · " + state.preview.label);
                }
                weatherContent.removeAllViews();
                View icon = new WeatherGlyph(context, WeatherSheet.icon(condition, daylight), Color.WHITE);
                weatherContent.addView(icon, new LinearLayout.LayoutParams(dp(18), dp(18)));
                LinearLayout.LayoutParams labelSize = new LinearLayout.LayoutParams(-2, -2);
                labelSize.leftMargin = dp(4);
                weatherContent.addView(weatherBadge, labelSize);
                weatherButton.setContentDescription("查看天气 · " + weatherBadge.getText());
            }
            liquid.weather(condition, daylight);
            if (atmosphere != null) atmosphere.update(condition, daylight);
            showDayWeather(state);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (weatherBackground != null) weatherBackground.setCalendarAtmosphere(atmosphere);
            unsubscribe = weatherStore.subscribe(this::showWeatherState);
            refreshWeather();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (isAttachedToWindow()) refreshWeather();
        }

        private void refreshWeather() {
            removeCallbacks(refreshTimer);
            if (getWindowVisibility() != VISIBLE) return;
            weatherStore.refresh(false);
            postDelayed(refreshTimer, 15 * 60_000L);
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(refreshTimer);
            if (unsubscribe != null) unsubscribe.run();
            if (atmosphere != null) {
                atmosphere.update(WeatherStore.Condition.UNKNOWN, true);
                weatherBackground.setCalendarAtmosphere(null);
            }
            super.onDetachedFromWindow();
        }
    }

    void calendarYear(LinearLayout parent, int year, YearMonth activeMonth, Runnable back, IntConsumer changeYear,
                      Consumer<YearMonth> selectMonth, View backdrop) {
        Map<Integer, CashflowTotals> months = new HashMap<>();
        Map<LocalDate, Long> expenses = new HashMap<>();
        CashflowTotals sum = new CashflowTotals(displayRates);
        for (Ledger.Entry entry : entries) {
            if (entry.date.getYear() == year) {
                months.computeIfAbsent(entry.date.getMonthValue(), key -> new CashflowTotals(displayRates)).accept(entry);
                sum.accept(entry);
                if (entry.cents < 0 && entry.transfer == 0) expenses.merge(entry.date, -entry.cents, Long::sum);
            }
        }
        LinearLayout front = column();
        pad(front, 19, 13, 19, 16);
        LinearLayout controls = row();
        View backIcon = new WalletArtwork.Icon(context, "back", Color.WHITE, .42f, false);
        GlassSurface returnButton = calendarButton(backIcon, "返回", backdrop, true, back);
        controls.addView(returnButton, new LinearLayout.LayoutParams(dp(50), dp(50)));
        controls.addView(new View(context), new LinearLayout.LayoutParams(0, 0, 1));
        View previousIcon = new WalletArtwork.Icon(context, "forward", Color.WHITE, .36f, false);
        previousIcon.setRotation(90);
        View nextIcon = new WalletArtwork.Icon(context, "forward", Color.WHITE, .36f, false);
        nextIcon.setRotation(-90);
        GlassSurface previous = calendarButton(previousIcon, "上一年", backdrop, true,
                () -> changeYear.accept(-1));
        GlassSurface next = calendarButton(nextIcon, "下一年", backdrop, true,
                () -> changeYear.accept(1));
        controls.addView(previous, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout.LayoutParams nextLayout = new LinearLayout.LayoutParams(dp(50), dp(50));
        nextLayout.leftMargin = dp(12);
        controls.addView(next, nextLayout);
        add(front, controls, 0, 51);
        LinearLayout summary = column();
        pad(summary, 4, 0, 3, 0);
        TextView yearTitle = text(year + "年", 40, Color.WHITE, true);
        yearTitle.setTypeface(ReferenceAssets.text(context, 700));
        add(summary, yearTitle, 0, -2);
        add(summary, text("全年 " + sum.count + " 笔 · 支出", 15, 0xddffffff, false), 16, -2);
        LinearLayout moneyRow = row();
        moneyRow.setGravity(Gravity.BOTTOM);
        moneyRow.addView(largeAmount(sum.expense, 40, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        TextView annualIncome = text("收入 " + money(sum.income), 15, 0xeeffffff, false);
        pad(annualIncome, 0, 0, 0, 5);
        moneyRow.addView(annualIncome);
        add(summary, moneyRow, 0, -2);
        add(front, summary, 18, -2);
        add(parent, front, 0, -2);
        BigDecimal peakExpense = BigDecimal.ZERO;
        for (CashflowTotals subtotal : months.values()) peakExpense = peakExpense.max(subtotal.expense);
        int activeMonthInk = ThemeColors.dark(context) ? 0xffff695c : 0xffef392d;
        int monthNumber = 1;
        for (int band = 0; band < 4; band++) {
            LinearLayout three = row();
            for (int slot = 0; slot < 3; slot++) {
                YearMonth item = YearMonth.of(year, monthNumber++);
                CashflowTotals subtotal = months.get(item.getMonthValue());
                LinearLayout tile = surface(0xf9ffffff, 22, 11);
                pad(tile, 11, 11, 11, 5);
                boolean selectedMonth = item.equals(activeMonth);
                GradientDrawable tileBackground = shape(0xf8ffffff, 22);
                if (selectedMonth) tileBackground.setStroke(dp(1.6f), activeMonthInk);
                tile.setBackground(touch(tileBackground, 22));
                tile.setSelected(selectedMonth);
                add(tile, text(item.getMonthValue() + "月", 19, selectedMonth ? activeMonthInk : INK, true), 0, -2);
                add(tile, new Heatmap(item, expenses), 9, 68);
                add(tile, text(subtotal == null ? "—" : money(subtotal.expense), 14, INK, true), 5, -2);
                View track = new View(context);
                GradientDrawable rail = shape(0xffe5e5e5, 3);
                if (subtotal != null && peakExpense.signum() > 0 && subtotal.expense.signum() > 0) {
                    ClipDrawable share = new ClipDrawable(shape(0xff5956d9, 3), Gravity.START, ClipDrawable.HORIZONTAL);
                    track.setBackground(new LayerDrawable(new Drawable[]{rail, share}));
                    share.setLevel(subtotal.expense.divide(peakExpense, MathContext.DECIMAL64).movePointRight(4).intValue());
                } else {
                    track.setBackground(rail);
                }
                add(tile, track, 6, 3);
                tile.setOnClickListener(view -> selectMonth.accept(item));
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(151), 1);
                if (slot > 0) cell.leftMargin = dp(11);
                three.addView(tile, cell);
            }
            addPadded(parent, three, band == 0 ? 25 : 11, -2, 17);
        }
        add(parent, new View(context), 0, 44);
    }

    private final class Heatmap extends View {
        private final YearMonth month;
        private final Map<LocalDate, Long> expense;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Heatmap(YearMonth month, Map<LocalDate, Long> expense) {
            super(context);
            this.month = month;
            this.expense = expense;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
            float stepX = getWidth() / 7f;
            float stepY = getHeight() / 5.65f;
            float radius = Math.min(dp(3), stepX / 4);
            for (int day = 1; day <= month.lengthOfMonth(); day++) {
                int cell = day - 1 + offset;
                long value = expense.getOrDefault(month.atDay(day), 0L);
                int tint = value >= 23000 ? 0xff5556bd : value >= 10000 ? 0xff8a8bd4 : value > 0 ? 0xffacaee5 : 0xffd9d9d9;
                paint.setColor(tint);
                canvas.drawCircle((cell % 7 + .5f) * stepX, (cell / 7 + .5f) * stepY, radius, paint);
            }
        }
    }

    private GlassSurface calendarButton(View label, String description, View backdrop, boolean neutral, Runnable action) {
        GlassSurface chip = new GlassSurface(context, 40);
        boolean dark = ThemeColors.dark(context);
        int tint = neutral ? (dark ? 0x16a4a8b4 : 0x42d4d8df) : (dark ? 0x168596ab : 0x54b8d3eb);
        chip.setTint(tint);
        chip.setOptics(4.5f, 5.5f);
        chip.setThickness(.78f);
        chip.setRimWidth(dark ? .96f : .70f);
        chip.setBackdrop(backdrop);
        chip.setSoftShadow(4.5f, dark ? Color.BLACK : 0xff293a50);
        chip.setContentDescription(description);
        chip.setOnClickListener(view -> action.run());
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        chip.addView(label, new FrameLayout.LayoutParams(-1, -1));
        return chip;
    }

    private TextView largeAmount(BigDecimal cents, int size, int color) {
        return largeAmount(displayRates.displayCents(cents, displayCurrency), size, color, displayCurrency);
    }

    private TextView largeAmount(long cents, int size, int color, String currency) {
        TextView amount = text("", size, color, true);
        amount.setTypeface(ReferenceAssets.numbers(context, 900));
        amount.setText(amountLabel(cents, currency));
        matchOneLine(amount, size * .62f, size);
        return amount;
    }

    private CharSequence amountLabel(long cents, String currency) {
        if (ThemeColors.hidden(context)) return "••••";
        String number = money(cents, currency);
        SpannableString formatted = new SpannableString(number);
        int decimal = number.lastIndexOf('.');
        int symbolEnd = ExchangeRates.symbol(currency).length() + (cents < 0 ? 1 : 0);
        formatted.setSpan(new RelativeSizeSpan(.53f), 0, symbolEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        formatted.setSpan(new RelativeSizeSpan(.58f), decimal, number.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return formatted;
    }

    private void matchOneLine(TextView view, float minimum, float maximum) {
        view.setMaxLines(1);
        view.setHorizontallyScrolling(false);
        view.setAutoSizeTextTypeUniformWithConfiguration(Math.round(minimum * REFERENCE_SCALE),
                Math.round(maximum * REFERENCE_SCALE), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    void report(LinearLayout parent, YearMonth month, boolean annual, YearMonth animateFrom, boolean fromAnnual,
                IntConsumer shiftMonth, Consumer<Boolean> setMode, long budget, Runnable editBudget, View backdrop,
                Consumer<Ledger.Entry> openReceipt, Runnable openBills, LongConsumer openWalletAccount, JSONObject archive) {
        boolean dark = ThemeColors.dark(context);
        int incomeColor = dark ? 0xff4cd483 : GREEN;
        LocalDate today = LocalDate.now();
        boolean monthToDate = !annual && month.equals(YearMonth.from(today));
        YearMonth first = annual ? YearMonth.of(month.getYear(), 1) : month;
        YearMonth last = annual ? YearMonth.of(month.getYear(), 12) : month;
        LocalDate from = first.atDay(1);
        LocalDate until = last.atEndOfMonth();
        boolean futurePeriod = today.isBefore(from);
        List<Ledger.Entry> filtered = inReportPeriod(month, annual);
        CashflowTotals totals = new CashflowTotals(displayRates, filtered);
        String period = reportPeriodLabel(month, annual, today);
        LinearLayout heading = row();
        heading.setClipChildren(false);
        heading.setClipToPadding(false);
        TextView title = text("报告", 36, INK, true);
        title.setTypeface(ReferenceAssets.text(context, 700));
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(new ReportSwitcher(annual, setMode, backdrop), new LinearLayout.LayoutParams(dp(135), dp(50)));
        addPadded(parent, heading, 13, 50, 17);
        pad(title, 7, 0, 0, 0);

        LinearLayout pager = row();
        View previous = new ReportArrow(false);
        previous.setContentDescription(annual ? "上一年" : "上个月");
        previous.setOnClickListener(v -> shiftMonth.accept(annual ? -12 : -1));
        View next = new ReportArrow(true);
        next.setContentDescription(annual ? "下一年" : "下个月");
        next.setOnClickListener(v -> shiftMonth.accept(annual ? 12 : 1));
        pager.addView(previous, new LinearLayout.LayoutParams(dp(52), -1));
        pager.addView(centered(period, 19, INK, true), new LinearLayout.LayoutParams(0, -1, 1));
        pager.addView(next, new LinearLayout.LayoutParams(dp(52), -1));
        addPadded(parent, pager, 15, 46, 17);

        LinearLayout summary = reportSurface();
        pad(summary, 18, 18, 18, 17);
        add(summary, text(period + "支出", 16, MUTED, false), 0, -2);
        LinearLayout figures = row();
        TextView spend = largeAmount(totals.expense, 40, INK);
        if (animateFrom != null && !ThemeColors.hidden(context) && ValueAnimator.areAnimatorsEnabled()) {
            CashflowTotals previousTotals = new CashflowTotals(displayRates, inReportPeriod(animateFrom, fromAnnual));
            animateReportAmount(spend, previousTotals.expense, totals.expense);
        }
        figures.addView(spend, new LinearLayout.LayoutParams(0, -2, 1));
        if (!annual && !futurePeriod) {
            List<Ledger.Entry> previousEntries = inMonth(month.minusMonths(1));
            if (monthToDate) previousEntries.removeIf(entry -> entry.date.getDayOfMonth() > today.getDayOfMonth());
            BigDecimal prior = new CashflowTotals(displayRates, previousEntries).expense;
            if (prior.signum() > 0 || totals.expense.signum() > 0) {
                BigDecimal variation = totals.expense.subtract(prior);
                boolean lower = variation.signum() <= 0;
                int deltaInk = lower ? incomeColor : dark ? 0xffff9259 : 0xffb84b1c;
                int deltaSurface = lower ? (dark ? 0xff25332c : 0xffe6f2e9)
                        : (dark ? 0xff322825 : 0xfff8e9e2);
                TextView delta = pill((lower ? "↘ " : "↗ ") + money(variation.abs())
                                + (monthToDate ? " 较上月同期" : " 较上月"),
                        deltaInk, deltaSurface, null);
                pad(delta, 11, 5, 11, 5);
                figures.addView(delta, new LinearLayout.LayoutParams(-2, -2));
            }
        }
        float fontScale = context.getResources().getConfiguration().fontScale;
        add(summary, figures, 0, Math.round(48 * Math.max(1f, fontScale)));
        BigDecimal pending = scheduledExpense(from, until, today);
        if (pending.signum() > 0) {
            TextView projection = text("还有 " + money(pending) + " 周期账单要扣，预计共 "
                    + money(totals.expense.add(pending)), 14, MUTED, false);
            matchOneLine(projection, 9, 14);
            add(summary, projection, 2, -2);
        }
        LocalDate seen = today.isBefore(until) ? today : until;
        long days = Math.max(1, seen.toEpochDay() - from.toEpochDay() + 1);
        LinearLayout metrics = row();
        addReportMetric(metrics, "收入", money(totals.income), totals.income.signum() > 0 ? incomeColor : INK);
        addReportMetric(metrics, "结余", money(totals.income.subtract(totals.expense)), INK);
        addReportMetric(metrics, "日均支出", money(totals.expense.divide(BigDecimal.valueOf(days), MathContext.DECIMAL128)), INK);
        add(summary, metrics, 14, -2);
        addPadded(parent, summary, 9, -2, 17);

        if (!annual && (budget > 0 || editBudget != null)) {
            int remainingDays = monthToDate ? month.lengthOfMonth() - today.getDayOfMonth() + 1 : 0;
            addPadded(parent, budgetCard(totals.expense, budget, remainingDays, futurePeriod, editBudget), 15, -2, 17);
        }
        LinearLayout graph = reportSurface();
        LinearLayout line = row();
        boolean darkChart = !annual && ThemeColors.dark(context);
        line.addView(text(annual ? "每月收支" : "近 6 个月", 18, INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        int legendSpacing = annual ? 9 : 13;
        addChartLegend(line, "支出", darkChart ? 0xff8088f2 : annual ? 0xff5e60d2 : 0xff5b63d6, false, legendSpacing);
        addChartLegend(line, "预计", darkChart ? 0xff6e8adf : 0xff8c9cff, true, legendSpacing);
        addChartLegend(line, "收入", darkChart ? 0xff47b675 : 0xff42a771, false, legendSpacing);
        add(graph, line, 0, -2);
        YearMonth chartStart = annual ? first : month.minusMonths(5);
        add(graph, new HistoryChart(chartStart, annual ? 12 : 6, !annual), 16, annual ? 185 : 183);
        addPadded(parent, graph, 15, -2, 17);

        LinearLayout categoryCard = reportCategories(filtered, totals.expense, period, openReceipt);
        addPadded(parent, categoryCard, 15, -2, 17);
        ReportInsights.append(parent, displayRates, displayCurrency, entries, rules, accounts, month, annual, budget,
                archive, openReceipt, openBills, openWalletAccount);
    }

    static String reportPeriodLabel(YearMonth month, boolean annual, LocalDate today) {
        String year = month.getYear() + "年";
        if (annual) return year;
        String label = month.getMonthValue() + "月";
        return month.getYear() == today.getYear() ? label : year + label;
    }

    private List<Ledger.Entry> inReportPeriod(YearMonth month, boolean annual) {
        if (!annual) return inMonth(month);
        List<Ledger.Entry> within = new ArrayList<>();
        for (Ledger.Entry entry : entries) {
            if (entry.date.getYear() == month.getYear()) within.add(entry);
        }
        return within;
    }

    private void animateReportAmount(TextView label, BigDecimal oldExpense, BigDecimal newExpense) {
        long start = displayRates.displayCents(oldExpense, displayCurrency);
        long end = displayRates.displayCents(newExpense, displayCurrency);
        if (start == end) return;
        ValueAnimator count = ValueAnimator.ofFloat(0f, 1f);
        count.setDuration(740);
        count.setInterpolator(new PathInterpolator(.19f, .79f, .26f, 1f));
        count.addUpdateListener(frame -> {
            double portion = (float) frame.getAnimatedValue();
            long value = portion >= 1 ? end : Math.round(start * (1 - portion) + end * portion);
            label.setText(amountLabel(value, displayCurrency));
        });
        label.setText(amountLabel(start, displayCurrency));
        label.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { count.start(); }
            @Override public void onViewDetachedFromWindow(View view) {
                count.cancel();
                view.removeOnAttachStateChangeListener(this);
            }
        });
    }

    private LinearLayout reportCategories(List<Ledger.Entry> filtered, BigDecimal total, String period,
                                          Consumer<Ledger.Entry> openReceipt) {
        LinearLayout card = reportSurface();
        LinearLayout heading = row();
        heading.addView(text("花在哪儿", 18, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        Map<String, ReportCategory> groups = new LinkedHashMap<>();
        for (Ledger.Entry entry : filtered) {
            if (entry.nativeCents < 0 && entry.transfer == 0) {
                ReportCategory group = groups.computeIfAbsent(entry.displayCategory(), ReportCategory::new);
                group.amount = group.amount.subtract(displayRates.exactCny(entry.nativeCents, entry.currency, entry.cents));
                group.entries.add(entry);
            }
        }
        if (groups.isEmpty() || total.signum() <= 0) {
            add(card, heading, 0, -2);
            add(card, text("这个时段还没有支出", 14, MUTED, false), 12, -2);
            return card;
        }
        heading.addView(text("点分类看明细", 13, MUTED, false));
        add(card, heading, 0, -2);
        List<ReportCategory> ranked = new ArrayList<>(groups.values());
        ranked.sort(Comparator.comparing((ReportCategory group) -> group.amount).reversed());
        CategoryCatalog categories = new CategoryCatalog(context);
        for (ReportCategory group : ranked) {
            group.weight = group.amount.divide(total, MathContext.DECIMAL64).floatValue();
            CategoryCatalog.Item category = categories.find(false, group.name);
            group.color = reportCategoryColor(category);
        }
        LinearLayout body = row();
        CategoryRing ring = new CategoryRing(ranked);
        body.addView(ring, new LinearLayout.LayoutParams(0, dp(149), .9f));
        LinearLayout legend = column();
        LinearLayout.LayoutParams legendPlacement = new LinearLayout.LayoutParams(0, -2, 1f);
        legendPlacement.leftMargin = dp(15);
        body.addView(legend, legendPlacement);
        int displayed = Math.min(7, ranked.size());
        for (int index = 0; index < displayed; index++) addCategoryLegend(legend, ranked.get(index), period, openReceipt);
        if (displayed < ranked.size()) {
            TextView more = text("还有 " + (ranked.size() - displayed) + " 个分类", 13, MUTED, false);
            more.setGravity(Gravity.CENTER_VERTICAL);
            add(legend, more, 0, 29);
        }
        add(card, body, 13, -2);
        return card;
    }

    private void addCategoryLegend(LinearLayout legend, ReportCategory group, String period,
                                   Consumer<Ledger.Entry> openReceipt) {
        LinearLayout item = row();
        View dot = new View(context);
        dot.setBackground(shape(group.color, 8));
        item.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        TextView name = text(group.name, 14, INK, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams namePlacement = new LinearLayout.LayoutParams(0, -2, 1);
        namePlacement.leftMargin = dp(8);
        item.addView(name, namePlacement);
        TextView amount = text(money(group.amount), 14, INK, true);
        amount.setTypeface(ReferenceAssets.numbers(context, 800));
        item.addView(amount);
        item.setFocusable(true);
        item.setOnClickListener(view -> OverviewDaySheet.showReport((Activity) context,
                group.name + " · " + period, group.entries, accounts, originalTransactions, openReceipt));
        add(legend, item, 0, 29);
    }

    private static int reportCategoryColor(CategoryCatalog.Item category) {
        if (category == null) return 0xff818389;
        if (!category.builtIn) return category.color;
        switch (category.id) {
            case "housing": return 0xff0e959b;
            case "food": return 0xfff07827;
            case "subscription": return 0xffdb7953;
            case "daily": return 0xff1d9963;
            case "shopping": return 0xffdf4078;
            case "telecom": return 0xff4e65e9;
            case "transport": return 0xff2b7de7;
            default: return category.color;
        }
    }

    private static final class ReportCategory {
        final String name;
        final List<Ledger.Entry> entries = new ArrayList<>();
        BigDecimal amount = BigDecimal.ZERO;
        float weight;
        int color;

        ReportCategory(String name) { this.name = name; }
    }

    private final class CategoryRing extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF outline = new RectF();
        private final List<ReportCategory> groups;
        private final String percentage;

        CategoryRing(List<ReportCategory> groups) {
            super(context);
            this.groups = groups;
            percentage = Math.round(groups.get(0).weight * 100) + "%";
            setContentDescription(groups.get(0).name + "占支出" + percentage);
        }

        @Override protected void onDraw(Canvas canvas) {
            float diameter = Math.min(getWidth(), getHeight());
            float stroke = diameter * .151f;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float radius = (diameter - stroke) / 2f;
            outline.set(cx - radius, cy - radius, cx + radius, cy + radius);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(stroke);
            float angle = -90;
            for (ReportCategory group : groups) {
                float sweep = 360 * group.weight;
                float gap = groups.size() == 1 ? 0 : Math.min(2.05f, sweep * .45f);
                brush.setColor(group.color);
                canvas.drawArc(outline, angle + gap / 2, sweep - gap, false, brush);
                angle += sweep;
            }
            brush.setStyle(Paint.Style.FILL);
            brush.setTextAlign(Paint.Align.CENTER);
            brush.setTypeface(ReferenceAssets.numbers(context, 900));
            brush.setTextSize(diameter * .167f);
            brush.setColor(ThemeColors.text(context, INK));
            canvas.drawText(percentage, cx, cy - diameter * .004f, brush);
            brush.setTypeface(ReferenceAssets.text(context, 400));
            brush.setTextSize(diameter * .088f);
            brush.setColor(ThemeColors.text(context, MUTED));
            canvas.drawText(groups.get(0).name, cx, cy + diameter * .154f, brush);
        }
    }

    private BigDecimal scheduledExpense(LocalDate from, LocalDate until, LocalDate today) {
        if (until.isBefore(today) || from.isAfter(today)) return BigDecimal.ZERO;
        return CashflowTotals.scheduledExpense(displayRates, Ledger.upcoming(rules, entries, today, until));
    }

    private LinearLayout reportSurface() {
        LinearLayout card = surface(Color.WHITE, 27, 18);
        if (!ThemeColors.dark(context)) {
            card.setElevation(dp(4));
            if (Build.VERSION.SDK_INT >= 28) {
                card.setOutlineAmbientShadowColor(0xffafb2bc);
                card.setOutlineSpotShadowColor(0xffabaeb9);
            }
        }
        return card;
    }

    private void addReportMetric(LinearLayout row, String title, String value, int color) {
        LinearLayout column = column();
        add(column, text(title, 13, MUTED, false), 0, -2);
        add(column, text(value, 16, color, true), 5, -2);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void addChartLegend(LinearLayout root, String name, int tint, boolean pattern, int spacing) {
        View dot = new View(context);
        dot.setBackground(shape(tint, 3));
        if (pattern) dot = new MiniTrack(tint, 1, true);
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(11), dp(11));
        mark.leftMargin = dp(spacing);
        root.addView(dot, mark);
        TextView label = text(name, 13, MUTED, false);
        pad(label, 4, 0, 0, 0);
        root.addView(label);
    }

    private LinearLayout budgetCard(BigDecimal expense, long total, int remainingDays,
                                    boolean futurePeriod, Runnable editBudget) {
        LinearLayout card = reportSurface();
        if (total <= 0) {
            add(card, headingRow("预算", pill("设置预算", BLUE, 0xffecf3fe, editBudget)), 0, -2);
            return card;
        }
        long ratio = Math.round(expense.doubleValue() * 100.0 / total);
        BigDecimal available = BigDecimal.valueOf(total).subtract(expense);
        boolean exceeded = available.signum() < 0;
        boolean dark = ThemeColors.dark(context);
        int color = exceeded ? (dark ? 0xffff9259 : 0xffbc430e) : (dark ? 0xff8088f2 : 0xff6465d6);
        LinearLayout label = row();
        label.addView(text("预算", 17, INK, true));
        TextView monthly = text("  " + money(total) + "/月", 14, MUTED, false);
        label.addView(monthly, new LinearLayout.LayoutParams(0, -2, 1));
        label.addView(text(ratio + "%", 18, color, true));
        add(card, label, 0, -2);
        float fraction = Math.max(0, Math.min(1, expense.floatValue() / total));
        add(card, new MiniTrack(color, fraction, false), 10, 11);
        String remainder;
        if (exceeded) remainder = "超出 " + money(available.abs());
        else if (futurePeriod) remainder = "每月预算 " + money(total);
        else if (remainingDays > 0) remainder = "还剩 " + money(available.abs());
        else remainder = "省下 " + money(available.abs());
        if (!exceeded && remainingDays > 0) {
            remainder += " · 每天可花 " + money(available.divide(BigDecimal.valueOf(remainingDays), MathContext.DECIMAL128));
        }
        add(card, text(remainder, 15,
                exceeded ? color : MUTED, false), 8, -2);
        if (editBudget != null) card.setOnClickListener(view -> editBudget.run());
        return card;
    }

    private final class ReportArrow extends View {
        private final boolean forward;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chevron = new Path();

        ReportArrow(boolean forward) {
            super(context);
            this.forward = forward;
            paint.setColor(ThemeColors.text(context, MUTED));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() * .5f, y = getHeight() * .5f;
            float dx = (forward ? 1 : -1) * dp(3.4f);
            float dy = dp(6.8f);
            chevron.rewind();
            chevron.moveTo(x - dx, y - dy);
            chevron.lineTo(x + dx, y);
            chevron.lineTo(x - dx, y + dy);
            canvas.drawPath(chevron, paint);
        }
    }

    private final class ReportSwitcher extends GlassSurface {
        private final View thumb;
        private final TextView left;
        private final TextView right;
        private final boolean annual;
        private final Consumer<Boolean> setMode;
        private float downX;
        private boolean dragging;
        private boolean switching;

        ReportSwitcher(boolean annual, Consumer<Boolean> setMode, View backdrop) {
            super(context, 23);
            this.annual = annual;
            this.setMode = setMode;
            boolean dark = ThemeColors.dark(context);
            setOptics(5, 8);
            setTint(dark ? 0x834c495d : 0xb3ffffff);
            setThickness(1.28f);
            setBackdrop(backdrop);
            setSoftShadow(8, 0xff5d5668);
            thumb = new View(context);
            thumb.setBackground(shape(dark ? 0xff3a3a40 : Color.WHITE, 40));
            thumb.setElevation(dp(5));
            addView(thumb, new FrameLayout.LayoutParams(dp(63), dp(42), Gravity.TOP | Gravity.LEFT));
            thumb.setTranslationY(dp(4));
            thumb.setTranslationX(dp(annual ? 68 : 4));
            LinearLayout buttons = row();
            buttons.setElevation(dp(6));
            left = centered("月", 18, annual ? MUTED : INK, true);
            right = centered("年", 18, annual ? INK : MUTED, true);
            left.setSelected(!annual);
            right.setSelected(annual);
            buttons.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
            buttons.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
            addView(buttons, new FrameLayout.LayoutParams(-1, -1));
            left.setOnClickListener(view -> switchTo(false));
            right.setOnClickListener(view -> switchTo(true));
        }

        private void switchTo(boolean target) {
            if (switching) return;
            if (target == annual) {
                thumb.animate().translationX(dp(target ? 68 : 4)).setDuration(135).start();
                return;
            }
            switching = true;
            left.setTextColor(ThemeColors.text(context, target ? MUTED : INK));
            right.setTextColor(ThemeColors.text(context, target ? INK : MUTED));
            thumb.animate().translationX(dp(target ? 68 : 4)).setDuration(180)
                    .withEndAction(() -> setMode.accept(target)).start();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                dragging = false;
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                    && !switching && Math.abs(event.getX() - downX) > dp(7)) {
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                moveThumb(event.getX());
                return true;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!dragging) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                moveThumb(event.getX());
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (event.getActionMasked() == MotionEvent.ACTION_UP) moveThumb(event.getX());
                boolean selectYear = event.getActionMasked() == MotionEvent.ACTION_CANCEL
                        ? annual : thumb.getTranslationX() > dp(36);
                dragging = false;
                switchTo(selectYear);
            }
            return true;
        }

        private void moveThumb(float x) {
            float start = dp(annual ? 68 : 4);
            thumb.setTranslationX(Math.max(dp(4), Math.min(dp(68), start + x - downX)));
        }
    }

    private final class MiniTrack extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int tint, track;
        private final float fraction;
        private final boolean stripes;

        MiniTrack(int tint, float fraction, boolean stripes) {
            super(context);
            this.tint = tint;
            track = ThemeColors.dark(context) ? 0xff333336 : 0xfff0eff4;
            this.fraction = fraction;
            this.stripes = stripes;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            paint.setColor(track);
            canvas.drawRoundRect(0, 0, width, height, height / 2, height / 2, paint);
            if (fraction <= 0) return;
            paint.setColor(tint);
            if (stripes) {
                drawStripes(canvas, paint, new RectF(0, 0, width * fraction, height), height / 3);
            } else {
                int checkpoint = canvas.save();
                canvas.clipRect(0, 0, width * fraction, height);
                canvas.drawRoundRect(0, 0, width, height, height / 2, height / 2, paint);
                canvas.restoreToCount(checkpoint);
            }
        }
    }

    private void drawStripes(Canvas canvas, Paint paint, RectF bounds, float radius) {
        Path clip = new Path();
        clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
        int saved = canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(bounds, paint);
        int tint = paint.getColor();
        paint.setColor(0xb8ffffff);
        paint.setStrokeWidth(dp(1.4f));
        for (float step = bounds.left - bounds.height(); step < bounds.right; step += dp(4)) {
            canvas.drawLine(step, bounds.bottom, step + bounds.height(), bounds.top, paint);
        }
        paint.setColor(tint);
        canvas.restoreToCount(saved);
    }

    private final class HistoryChart extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int track = ThemeColors.dark(context) ? 0xff28282a : 0xfff5f5f5;
        private final RectF column = new RectF();
        private final Path forecastOutline = new Path();
        private final int slots;
        private final boolean monthly;
        private final boolean darkMonth;
        private final double[] expenses, incomes, forecast;
        private final String[] amounts, months;
        private final Typeface numbers = ReferenceAssets.numbers(context, 700);
        private final Typeface regular = ReferenceAssets.text(context, 400);
        private final Typeface bold = ReferenceAssets.text(context, 700);
        private final int ink = ThemeColors.text(context, INK), muted = ThemeColors.text(context, MUTED);
        private final double peak;
        private ValueAnimator animator;
        private float rise = 1;

        HistoryChart(YearMonth start, int slots, boolean monthly) {
            super(context);
            this.slots = slots;
            this.monthly = monthly;
            darkMonth = monthly && ThemeColors.dark(context);
            expenses = new double[slots];
            incomes = new double[slots];
            forecast = new double[slots];
            amounts = new String[slots];
            months = new String[slots];
            // Bucket the displayed history in a single pass. Only the bar heights
            // change during the animation, so calculate labels and FX just once.
            CashflowTotals[] values = new CashflowTotals[slots];
            for (int i = 0; i < slots; i++) values[i] = new CashflowTotals(displayRates);
            for (Ledger.Entry entry : entries) {
                int index = (entry.date.getYear() - start.getYear()) * 12
                        + entry.date.getMonthValue() - start.getMonthValue();
                if (index >= 0 && index < slots) values[index].accept(entry);
            }
            double largest = 1;
            LocalDate today = LocalDate.now();
            boolean showAmounts = monthly && !ThemeColors.hidden(context);
            for (int index = 0; index < slots; index++) {
                YearMonth period = start.plusMonths(index);
                BigDecimal future = scheduledExpense(period.atDay(1), period.atEndOfMonth(), today);
                CashflowTotals sums = values[index];
                expenses[index] = sums.expense.doubleValue();
                incomes[index] = sums.income.doubleValue();
                forecast[index] = future.doubleValue();
                largest = Math.max(largest, Math.max(incomes[index], expenses[index] + forecast[index]));
                months[index] = period.getMonthValue() + "月";
                if (showAmounts && (sums.expense.signum() > 0 || future.signum() > 0)) {
                    long visible = displayRates.displayCents(sums.expense.add(future), displayCurrency);
                    amounts[index] = visible >= 1_000_000
                            ? String.format(Locale.US, "%.1f万", visible / 1_000_000.0)
                            : String.format(Locale.US, "%,.0f", BigDecimal.valueOf(visible, 2));
                }
            }
            peak = largest;
            setContentDescription(monthly ? "近六个月的收支柱形图" : "一至十二月的收支柱形图");
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            animator = ValueAnimator.ofFloat(.12f, 1);
            animator.setDuration(420);
            animator.addUpdateListener(value -> {
                rise = (float) value.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (animator != null) animator.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            float cell = getWidth() / (float) slots;
            float end = getHeight() - dp(19);
            float high = Math.max(1, end - dp(19));
            float bar = cell * .43f;
            float rounding = bar * .36f;
            float income = cell * (monthly ? .15f : .16f);
            paint.setTextSize(dp(13));
            paint.setTextAlign(Paint.Align.CENTER);
            for (int index = 0; index < slots; index++) {
                float x = (index + .18f) * cell;
                boolean active = !monthly || index == slots - 1;
                paint.setColor(track);
                canvas.drawRoundRect(x, end - high, x + bar, end, rounding, rounding, paint);
                float spendTop = end - (float) (high * expenses[index] / peak * rise);
                float futureTop = spendTop - (float) (high * forecast[index] / peak * rise);
                float incomeTop = end - (float) (high * incomes[index] / peak * rise);
                boolean hasForecast = forecast[index] > 0;
                if (hasForecast) {
                    column.set(x, futureTop, x + bar, end);
                    paint.setColor(darkMonth ? 0xff6e8adf : 0xff8097f0);
                    drawStripes(canvas, paint, column, rounding);
                }
                if (expenses[index] > 0) {
                    int expenseColor = darkMonth ? (active ? 0xff8088f2 : 0xff4b508f)
                            : monthly ? (active ? 0xff5b63d6 : 0xff9ea4e6) : 0xff5e60d2;
                    paint.setColor(expenseColor);
                    if (hasForecast) {
                        forecastOutline.rewind();
                        forecastOutline.addRoundRect(column, rounding, rounding, Path.Direction.CW);
                        int clip = canvas.save();
                        canvas.clipPath(forecastOutline);
                        canvas.drawRect(x, spendTop, x + bar, end, paint);
                        canvas.restoreToCount(clip);
                    } else {
                        canvas.drawRoundRect(x, spendTop, x + bar, end, rounding, rounding, paint);
                    }
                }
                if (incomes[index] > 0) {
                    int incomeColor = darkMonth ? (active ? 0xff47b675 : 0xff34714f)
                            : monthly ? (active ? 0xff53b779 : 0xff9fd7b5) : 0xff55b37c;
                    paint.setColor(incomeColor);
                    float i = x + bar + cell * (monthly ? .035f : .08f);
                    canvas.drawRoundRect(i, incomeTop, i + income, end, income / 2, income / 2, paint);
                }
                if (amounts[index] != null) {
                    paint.setColor(active ? ink : muted);
                    paint.setTypeface(numbers);
                    canvas.drawText(amounts[index], x + bar / 2, futureTop - dp(5), paint);
                }
                paint.setColor(monthly && active ? ink : muted);
                paint.setTypeface(monthly && active ? bold : regular);
                canvas.drawText(months[index], x + bar * .72f, getHeight() - dp(2), paint);
            }
        }

    }

    void wallet(LinearLayout parent, Runnable addAccount, Consumer<Ledger.Account> editAccount,
                Consumer<List<Long>> saveOrder, Runnable settings,
                long selectedAccount, LongConsumer selectAccount, AccountDetails.Actions detailActions,
                List<DebtPages.Debt> debtRecords, Runnable refreshPage, Runnable refractionRefresh) {
        LocalDate today = LocalDate.now();
        SharedPreferences preferences = DemoMode.storage(context, "ledger-display");
        String base = ThemeColors.settings(context).getString("base_currency", "CNY");
        ExchangeRates rates = new ExchangeRates(context);
        WalletProjection projection = new WalletProjection(accounts, entries, rules, today, rates);
        Map<Long, Long> balances = projection.balances;
        Map<Long, Ledger.Occurrence> nearest = projection.nearest;
        Map<Long, PendingBalance> shortages = projection.shortages;
        BigDecimal shortfallInBase = BigDecimal.ZERO;
        int deficitCount = 0;
        for (Ledger.Account account : accounts) {
            PendingBalance shortfall = shortages.get(account.id);
            if (shortfall == null) continue;
            BigDecimal rate = rates.relative(account.currency, base);
            if (rate == null) continue;
            shortfallInBase = shortfallInBase.add(rate.multiply(BigDecimal.valueOf(shortfall.amount)));
            deficitCount++;
        }
        WalletNetAssets assets = projection.netAssets(accounts, debtRecords, rates, base);
        long net = assets.cents;
        long deficitAmount = shortfallInBase.setScale(0, java.math.RoundingMode.HALF_EVEN).longValue();
        final int deficits = deficitCount;
        final int missingRates = assets.missingRates;

        LinearLayout header = column();
        pad(header, 24, 0, 20, 0);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        LinearLayout navigation = row();
        navigation.setClipChildren(false);
        navigation.setClipToPadding(false);
        TextView title = walletLabel("钱包", 37, INK, 700);
        title.setTranslationY(dp(1));
        navigation.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        View gear = walletButton("settings", "设置", settings);
        navigation.addView(gear, new LinearLayout.LayoutParams(dp(50), dp(50)));
        View plus = walletButton("add", "新建账户", addAccount);
        LinearLayout.LayoutParams newButton = new LinearLayout.LayoutParams(dp(50), dp(50));
        newButton.leftMargin = dp(13);
        navigation.addView(plus, newButton);
        add(header, navigation, 0, 50);

        LinearLayout detail = column();
        AccountDetails[] activeDetails = new AccountDetails[1];
        LongConsumer showDetail = id -> {
            detail.removeAllViews();
            activeDetails[0] = null;
            Ledger.Account focused = accounts.stream().filter(account -> account.id == id).findFirst().orElse(null);
            if (focused == null || detailActions == null) return;
            activeDetails[0] = new AccountDetails(context, focused, balances.getOrDefault(id, 0L), entries, rules,
                    originalTransactions, this::accountName, detailActions, refractionRefresh);
            activeDetails[0].build(detail);
        };
        LinearLayout label = row();
        LinearLayout visible = walletChip("净资产", null, 16, MUTED, Color.TRANSPARENT, 0, false);
        WalletArtwork.Icon eye = new WalletArtwork.Icon(context, "eye", ThemeColors.text(context, MUTED), .98f, false);
        LinearLayout.LayoutParams eyeSize = new LinearLayout.LayoutParams(dp(17), dp(17));
        eyeSize.leftMargin = dp(8);
        visible.addView(eye, eyeSize);
        label.addView(visible, new LinearLayout.LayoutParams(-2, -1));
        label.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout restore = walletChip("贴回膜", "film", 14, MUTED, 0xcfffffff, 26, true);
        label.addView(restore, new LinearLayout.LayoutParams(-2, dp(26)));
        add(header, label, 11, 25);
        LinearLayout amount = row();
        amount.setClipChildren(false);
        amount.setClipToPadding(false);
        TextView netValue = largeAmount(0, 41, INK, base);
        netValue.setTypeface(ReferenceAssets.numbers(context, 900));
        netValue.setGravity(Gravity.CENTER_VERTICAL);
        netValue.addOnAttachStateChangeListener(new WalletTotalOnReturn(netValue, net, base, preferences));
        int filmInk = ThemeColors.dark(context) ? 0xff858b96 : 0xff9a9fa9;
        LinearLayout prompt = walletChip("滑动撕膜查看", "film", 14, filmInk, Color.TRANSPARENT, 0, false);
        ((LinearLayout.LayoutParams) prompt.getChildAt(0).getLayoutParams()).rightMargin = dp(9);
        WalletTotalFilm netAmount = new WalletTotalFilm(netValue, amountLabel(net, base), prompt, false);
        amount.addView(netAmount, new LinearLayout.LayoutParams(0, dp(57), 1));
        String unit = "按" + ExchangeRates.currencyName(base) + "算";
        LinearLayout mode = walletChip(unit, null, 14, MUTED,
                ThemeColors.dark(context) ? 0xff393a44 : 0xffd1d6e1, 30, true);
        mode.setContentDescription(unit);
        WalletArtwork.Icon chevron = new WalletArtwork.Icon(context, "forward", ThemeColors.text(context, MUTED), 1, false);
        LinearLayout.LayoutParams chevronSize = new LinearLayout.LayoutParams(dp(13), dp(13));
        chevronSize.leftMargin = dp(6);
        mode.addView(chevron, chevronSize);
        LinearLayout.LayoutParams modeBounds = new LinearLayout.LayoutParams(-2, dp(33));
        modeBounds.setMarginEnd(dp(4));
        amount.addView(mode, modeBounds);
        TextView count = walletLabel("", 16, MUTED, 400);
        matchOneLine(count, 11, 16);
        String netSymbol = ExchangeRates.symbol(base);
        SpannableString maskedNet = new SpannableString(netSymbol + "••••");
        maskedNet.setSpan(new RelativeSizeSpan(.53f), 0, netSymbol.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        maskedNet.setSpan(new RelativeSizeSpan(.76f), netSymbol.length(), maskedNet.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        Runnable updateRestore = () -> restore.setVisibility(netAmount.peeled || hasPeeledCard(preferences)
                ? View.VISIBLE : View.INVISIBLE);
        AccountStack stack = new AccountStack(accounts, balances, nearest, shortages, rates, base, preferences, editAccount, saveOrder,
                selectedAccount, id -> {
                    selectAccount.accept(id);
                    showDetail.accept(id);
                }, () -> {
                    updateRestore.run();
                    if (activeDetails[0] != null) activeDetails[0].refreshMaskedAmounts();
                },
                refractionRefresh);
        bindWalletPress(restore, () -> {
            netAmount.restore();
            stack.restoreFilm();
        });
        netAmount.onChange = () -> {
            boolean global = ThemeColors.hidden(context);
            boolean hide = global || preferences.getBoolean("wallet-hidden", false) && !netAmount.peeled;
            boolean cover = hide && !global && WalletArtwork.Film.enabled(context);
            netAmount.display(cover, hide ? maskedNet : netAmount.revealed);
            visible.setContentDescription(global ? "已藏起全部金额" : hide ? "显示净资产" : "隐藏净资产");
            eye.setAlternate(hide);
            count.setText(walletTotalsLine(deficits, deficitAmount, missingRates, base, hide));
            updateRestore.run();
        };
        bindWalletPress(mode, () -> BaseCurrencySheet.show((Activity) context, base, code -> {
            if (code.equals(base)) return;
            ThemeColors.settings(context).edit().putString(ReplicaSettings.BASE_CURRENCY, code).apply();
            refreshPage.run();
        }));
        bindWalletPress(visible, () -> {
            if (ThemeColors.hidden(context)) {
                LedgerModal.confirm((Activity) context, LedgerModal.Mark.HIDDEN, "已开启「藏起全部金额」",
                        "关闭后，各页面会恢复各自的金额显示设置。也可以在「设置 › 外观」中更改。",
                        "保持隐藏", "关闭全局隐藏", () -> {
                            ThemeColors.settings(context).edit().putBoolean(ReplicaSettings.HIDE_AMOUNTS, false).apply();
                            refreshPage.run();
                        });
                return;
            }
            boolean hide = netAmount.peeled || !preferences.getBoolean("wallet-hidden", false);
            preferences.edit().putBoolean("wallet-hidden", hide).apply();
            netAmount.reset();
            refractionRefresh.run();
        });
        add(header, amount, 1, 43);

        netAmount.reset();
        add(header, count, 4, -2);
        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        add(parent, header, 0, -2);
        boolean empty = accounts.isEmpty();
        LinearLayout.LayoutParams cardStack = new LinearLayout.LayoutParams(-1, empty ? dp(192) : -2);
        cardStack.setMargins(dp(17), dp(19), dp(empty ? 17 : 1), 0);
        parent.addView(empty ? firstAccountCard(addAccount) : stack, cardStack);
        add(parent, detail, 0, -2);
        if (selectedAccount > 0) showDetail.accept(selectedAccount);
    }

    private LinearLayout firstAccountCard(Runnable addAccount) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER);
        pad(card, 26, 14, 26, 14);
        card.setBackground(shape(WHITE, 26));
        WalletArtwork.shadow(card, dp(26), 0, dp(8), 0xff787c89);
        boolean dark = ThemeColors.dark(context);
        WalletArtwork.Icon symbol = new WalletArtwork.Icon(context, "card", dark ? 0xffaaaab0 : 0xff62646b, 1f, false);
        card.addView(symbol, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView title = walletLabel("添加第一个账户", 18, INK, 700);
        title.setGravity(Gravity.CENTER);
        add(card, title, 11, -2);
        TextView caption = walletLabel("储蓄卡、信用卡、支付宝、微信、Apple Store 区服…", 14, MUTED, 400);
        caption.setGravity(Gravity.CENTER);
        caption.setLineSpacing(dp(3), 1);
        add(card, caption, 5, -2);
        bindWalletPress(card, addAccount);
        return card;
    }

    /** Cards and the net total share the same drag, curl, release and return motion. */
    abstract static class PeelSurface extends FrameLayout {
        private static final int FILM_RETURN_MS = 270;
        private static final int FILM_RESTORE_MS = 350;
        private static final float FILM_COMMIT_FRACTION = .615f;
        private final PathInterpolator filmReturn = new PathInterpolator(.20f, .60f, .30f, 1f);
        private final PathInterpolator filmRestore = new PathInterpolator(.19f, .46f, .35f, 1f);
        private final Runnable filmFrame = this::advanceFilm;
        private long filmStartedAt;
        private float initialPeel, initialPull;
        final int touchSlop;
        private final float layoutScale;
        WalletArtwork.Film film;
        int peelPointer = -1;
        float startX, startY, peelProgress, pullHeight, filmDeparture = -1f;
        boolean peeled;
        private boolean mayPeel, peeling, manualRestore;

        PeelSurface(Context context, float layoutScale) {
            super(context);
            this.layoutScale = layoutScale;
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        final int dp(float value) {
            return Math.round(value * layoutScale * getResources().getDisplayMetrics().density);
        }

        abstract void drawFilmFrame();
        abstract void commitPeel(boolean remove);
        void onPeelTap() {}

        final boolean beginPeel(MotionEvent event, boolean grip) {
            startX = event.getX();
            startY = event.getY();
            peelPointer = event.getPointerId(0);
            mayPeel = true;
            if (grip) holdForPeel(true);
            return true;
        }

        final void settleFilm(float target, boolean restore) {
            removeCallbacks(filmFrame);
            if (peelProgress == target || !ValueAnimator.areAnimatorsEnabled()) {
                finishFilmAnimation(target);
                return;
            }
            initialPeel = peelProgress;
            initialPull = pullHeight;
            manualRestore = restore;
            filmDeparture = target == 1f ? 0f : -1f;
            filmStartedAt = SystemClock.uptimeMillis();
            advanceFilm();
        }

        private void advanceFilm() {
            boolean departing = filmDeparture >= 0f;
            int duration = departing ? WalletArtwork.Film.DEPARTURE_MS : manualRestore ? FILM_RESTORE_MS : FILM_RETURN_MS;
            float elapsed = (SystemClock.uptimeMillis() - filmStartedAt) / (float) duration;
            if (elapsed >= 1f || !ValueAnimator.areAnimatorsEnabled()) {
                finishFilmAnimation(departing ? 1f : 0f);
                return;
            }
            if (departing) {
                filmDeparture = elapsed;
            } else {
                float remaining = 1f - (manualRestore ? filmRestore : filmReturn).getInterpolation(elapsed);
                peelProgress = initialPeel * remaining;
                pullHeight = initialPull * remaining;
            }
            drawFilmFrame();
            postOnAnimation(filmFrame);
        }

        private void finishFilmAnimation(float target) {
            peelProgress = target;
            pullHeight = 0f;
            filmDeparture = -1f;
            drawFilmFrame();
        }

        final boolean handlePeel(MotionEvent event, int action) {
            int index = event.findPointerIndex(peelPointer);
            if (action == MotionEvent.ACTION_CANCEL || index < 0 || event.getPointerCount() != 1) {
                finishPeel(false);
                return true;
            }
            if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP) return true;
            float left = startX - event.getX(index);
            float rise = event.getY(index) - startY;
            if (action == MotionEvent.ACTION_MOVE && mayPeel && !peeling) {
                float vertical = Math.abs(rise);
                if (left > touchSlop && left > vertical * 1.18f) {
                    removeCallbacks(filmFrame);
                    filmDeparture = -1f;
                    peeling = true;
                    holdForPeel(true);
                } else if (vertical > touchSlop && vertical >= left * .85f || left < -touchSlop) {
                    mayPeel = false;
                    holdForPeel(false);
                }
            }
            if (peeling) {
                float travel = Math.min(film.faceWidth(), Math.max(dp(104), startX));
                peelProgress = Math.min(.97f, Math.max(0f, left / Math.max(1f, travel)));
                float liftLimit = Math.min(dp(55), film.getHeight() * .25f);
                pullHeight = Math.max(-liftLimit, Math.min(liftLimit, rise));
                drawFilmFrame();
            }
            if (action == MotionEvent.ACTION_UP) {
                boolean tap = mayPeel && !peeling && Math.hypot(left, rise) <= touchSlop;
                finishPeel(peeling && peelProgress >= FILM_COMMIT_FRACTION);
                if (tap) onPeelTap();
            }
            return true;
        }

        final void updateGripExclusion(boolean active, int edgeSpace) {
            if (Build.VERSION.SDK_INT < 29 || getHeight() <= 0) return;
            if (!active) {
                setSystemGestureExclusionRects(java.util.Collections.emptyList());
                return;
            }
            int middle = getHeight() / 2;
            setSystemGestureExclusionRects(java.util.Collections.singletonList(
                    new Rect(getWidth() - edgeSpace - dp(22), middle - dp(23), getWidth(), middle + dp(23))));
        }

        private void finishPeel(boolean remove) {
            if (peeling) commitPeel(remove);
            peelPointer = -1;
            peeling = false;
            mayPeel = false;
            holdForPeel(false);
        }

        private void holdForPeel(boolean hold) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(hold);
        }

        final void cancelPeel() {
            removeCallbacks(filmFrame);
            if (peelPointer != -1) holdForPeel(false);
            peelPointer = -1;
            peeling = mayPeel = false;
            filmDeparture = -1f;
            pullHeight = 0f;
        }

        @Override protected void onDetachedFromWindow() {
            cancelPeel();
            super.onDetachedFromWindow();
        }
    }

    /** A peel reveals the total for this visit only. The eye controls the saved preference. */
    static final class WalletTotalFilm extends PeelSurface {
        private final FrameLayout cover = new FrameLayout(getContext());
        private final Path coveredArea = new Path();
        private final CharSequence revealed;
        private final TextView amount;
        private CharSequence restingText;
        private boolean sealed;
        private final boolean compact;
        Runnable onChange;

        WalletTotalFilm(TextView amount, CharSequence revealed, View prompt, boolean compact) {
            super(amount.getContext(), compact ? 1f : REFERENCE_SCALE);
            Context context = getContext();
            this.amount = amount;
            this.revealed = revealed;
            this.compact = compact;
            setClipChildren(false);
            addView(amount, new LayoutParams(-1, -1));

            int height = dp(compact ? 27 : 47), edge = dp(compact ? 9 : 18);
            int inset = dp(compact ? 0 : 6);
            film = WalletArtwork.Film.forNetAssets(context, height, edge);
            if (compact) film.useMiniGrip();
            cover.addView(new WalletArtwork.NetAssetCover(context), new LayoutParams(-1, -1));
            LayoutParams promptBounds = new LayoutParams(-2, -1, Gravity.START);
            promptBounds.setMarginStart(dp(compact ? 7 : 16));
            cover.addView(prompt, promptBounds);
            LayoutParams face = new LayoutParams(-1, height, Gravity.CENTER_VERTICAL);
            face.rightMargin = inset + edge;
            addView(cover, face);
            LayoutParams layer = new LayoutParams(-1, height, Gravity.CENTER_VERTICAL);
            layer.rightMargin = inset;
            addView(film, layer);
            setOnClickListener(view -> {
                if (sealed && !ThemeColors.hidden(context)) commitPeel(true);
            });
        }

        void display(boolean covered, CharSequence text) {
            sealed = covered;
            restingText = text;
            amount.setText(text);
            amount.setVisibility(covered ? INVISIBLE : VISIBLE);
            amount.setImportantForAccessibility(covered ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            cover.setVisibility(covered ? VISIBLE : INVISIBLE);
            setClickable(covered);
            setContentDescription(covered ? "撕膜查看净资产" : null);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!sealed) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                return beginPeel(event, event.getX() >= film.faceWidth() - dp(24));
            }
            return peelPointer != -1 && handlePeel(event, event.getActionMasked());
        }

        @Override void commitPeel(boolean remove) {
            if (remove && !ThemeColors.hidden(getContext())) {
                peeled = true;
                onChange.run();
            }
            settleFilm(peeled ? 1f : 0f, false);
        }

        @Override void onPeelTap() {
            if (compact) performClick();
        }

        @Override void drawFilmFrame() {
            boolean showingFilm = sealed || filmDeparture >= 0f;
            film.setVisibility(showingFilm ? VISIBLE : INVISIBLE);
            film.update(peelProgress, pullHeight, true, filmDeparture);
            if (!sealed) return;
            boolean lifting = peelProgress > .004f;
            if (lifting != (amount.getVisibility() == VISIBLE)) {
                amount.setText(lifting ? revealed : restingText);
                amount.setVisibility(lifting ? VISIBLE : INVISIBLE);
            }
            // Cut both layers along the same diagonal as the raised edge of the film.
            if (lifting) {
                coveredArea.rewind();
                coveredArea.moveTo(0, 0);
                coveredArea.lineTo(film.exposedFrom(-film.getTop()), 0);
                coveredArea.lineTo(film.exposedFrom(getHeight() - film.getTop()), getHeight());
                coveredArea.lineTo(0, getHeight());
                coveredArea.close();
            }
            invalidate();
        }

        @Override protected boolean drawChild(Canvas canvas, View child, long time) {
            if (!sealed || peelProgress <= .004f || child == film) return super.drawChild(canvas, child, time);
            int save = canvas.save();
            if (child == cover) canvas.clipPath(coveredArea);
            else canvas.clipOutPath(coveredArea);
            boolean drawn = super.drawChild(canvas, child, time);
            canvas.restoreToCount(save);
            return drawn;
        }

        void restore() {
            if (!peeled) return;
            peeled = false;
            onChange.run();
            settleFilm(0f, true);
        }

        void reset() {
            cancelPeel();
            peeled = false;
            peelProgress = 0f;
            onChange.run();
            drawFilmFrame();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility != VISIBLE && onChange != null) reset();
        }

        @Override protected void onDetachedFromWindow() {
            reset();
            super.onDetachedFromWindow();
        }
    }

    private final class WalletTotalOnReturn implements View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener {
        private static final int COUNT_MS = 470;
        private final TextView amount;
        private final long total;
        private final String currency;
        private final SharedPreferences preferences;
        private final PathInterpolator countCurve = new PathInterpolator(.02f, 1f, 0f, 1f);
        private final Runnable countFrame = this::updateCount;
        private final int[] amountPosition = new int[2], viewportPosition = new int[2];
        private View viewport;
        private ViewTreeObserver observer;
        private long countStartedAt, amountReturnedAt;
        private boolean above;

        WalletTotalOnReturn(TextView amount, long total, String currency, SharedPreferences preferences) {
            this.amount = amount;
            this.total = total;
            this.currency = currency;
            this.preferences = preferences;
        }

        @Override public void onViewAttachedToWindow(View view) {
            android.view.ViewParent parent = view.getParent();
            while (parent != null && !(parent instanceof ScrollView)) parent = parent.getParent();
            if (!(parent instanceof ScrollView)) return;
            viewport = (View) parent;
            observer = viewport.getViewTreeObserver();
            observer.addOnScrollChangedListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            if (observer != null && observer.isAlive()) observer.removeOnScrollChangedListener(this);
            observer = null;
            viewport = null;
            amount.removeCallbacks(countFrame);
        }

        @Override public void onScrollChanged() {
            if (viewport == null || amount.getHeight() == 0) return;
            amount.getLocationInWindow(amountPosition);
            viewport.getLocationInWindow(viewportPosition);
            boolean pastAmount = amountPosition[1] + amount.getHeight() <= viewportPosition[1];
            if (pastAmount) {
                if (above) return;
                above = true;
                amountReturnedAt = 0L;
                amount.removeCallbacks(countFrame);
                if (!hidden()) amount.setText(amountLabel(total, currency));
                return;
            }
            if (!above) return;
            long now = SystemClock.uptimeMillis();
            if (amountReturnedAt == 0L) amountReturnedAt = now;
            if (viewport.getScrollY() == 0) {
                above = false;
                if (total == 0 || hidden() || !ValueAnimator.areAnimatorsEnabled()) return;
                long leadIn = Math.max(COUNT_MS * 55 / 100, Math.min(COUNT_MS * 64 / 100, now - amountReturnedAt));
                countStartedAt = now - leadIn;
                updateCount();
            }
        }

        private void updateCount() {
            if (hidden()) return;
            float elapsed = (SystemClock.uptimeMillis() - countStartedAt) / (float) COUNT_MS;
            if (elapsed >= 1f || !ValueAnimator.areAnimatorsEnabled()) {
                amount.setText(amountLabel(total, currency));
                return;
            }
            double fraction = countCurve.getInterpolation(elapsed);
            amount.setText(amountLabel(Math.round(total * fraction), currency));
            amount.postOnAnimation(countFrame);
        }

        private boolean hidden() {
            return preferences.getBoolean("wallet-hidden", false) || ThemeColors.hidden(context);
        }
    }

    private boolean hasPeeledCard(SharedPreferences preferences) {
        if (!WalletArtwork.Film.enabled(context) || ThemeColors.hidden(context)) return false;
        for (Ledger.Account account : accounts) {
            if (account.trackBalance && preferences.getBoolean("wallet-peeled-" + account.id, false)) return true;
        }
        return false;
    }

    private View walletButton(String icon, String label, Runnable action) {
        WalletArtwork.Icon button = new WalletArtwork.Icon(context, icon, ThemeColors.text(context, INK), .42f, true);
        WalletArtwork.shadow(button, dp(26), 0, dp(12), 0xff56657f);
        bindWalletPress(button, action);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        button.setContentDescription(label);
        return button;
    }

    private LinearLayout walletChip(String label, String icon, float size, int tint, int surface, int radius, boolean bold) {
        LinearLayout chip = row();
        chip.setGravity(Gravity.CENTER);
        if (surface != Color.TRANSPARENT) {
            pad(chip, 11, 0, 11, 0);
            chip.setBackground(shape(surface, radius));
        }
        if (icon != null) {
            LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(dp(14), dp(14));
            iconSize.rightMargin = dp(5);
            chip.addView(new WalletArtwork.Icon(context, icon, ThemeColors.text(context, tint), 1, false), iconSize);
        }
        TextView title = walletLabel(label, size, tint, bold ? 600 : 400);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        chip.addView(title, new LinearLayout.LayoutParams(-2, -2));
        return chip;
    }

    private TextView walletLabel(String value, float size, int tint, int weight) {
        TextView label = text(value, size, tint, false);
        label.setTypeface(ReferenceAssets.text(context, weight));
        return label;
    }

    private void bindWalletPress(View target, Runnable action) {
        target.setOnClickListener(view -> action.run());
        target.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: WalletArtwork.press(view, true); break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: WalletArtwork.press(view, false); break;
                default: break;
            }
            return false;
        });
    }

    private CharSequence walletTotalsLine(int deficits, long debt, int incomplete, String currency, boolean hidden) {
        String detail = accounts.size() + " 个账户";
        if (incomplete > 0) detail += " · " + incomplete + " 个账户缺汇率";
        if (deficits <= 0) return detail;
        detail += " · " + deficits + " 张扣账单不够";
        if (hidden) return detail;
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(detail + " · 缺口 ");
        int start = text.length();
        text.append(ThemeColors.mask(context, money(debt, currency)));
        int warning = ThemeColors.dark(context) ? 0xffff9259 : 0xffba4307;
        text.setSpan(new android.text.style.ForegroundColorSpan(warning), start, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    static Long convertible(ExchangeRates rates, long amount, String from, String to) {
        try {
            return rates.convert(amount, from, to);
        } catch (IllegalArgumentException | ArithmeticException ignored) {
            return null;
        }
    }

    static final class WalletProjection {
        final Map<Long, Long> balances = new HashMap<>();
        final Map<Long, Ledger.Occurrence> nearest = new HashMap<>();
        final Map<Long, PendingBalance> shortages = new HashMap<>();

        WalletProjection(List<Ledger.Account> accounts, List<Ledger.Entry> entries,
                List<Ledger.Rule> rules, LocalDate today, ExchangeRates rates) {
            Map<Long, Ledger.Account> accountsById = new HashMap<>();
            for (Ledger.Account account : accounts) {
                accountsById.put(account.id, account);
                balances.put(account.id, Ledger.accountBalance(account, entries, today));
            }
            Map<Long, Long> projected = new HashMap<>(balances);
            LocalDate forecastEnd = YearMonth.from(today).plusMonths(1).atEndOfMonth();
            for (Ledger.Occurrence due : Ledger.upcoming(rules, entries, today, forecastEnd)) {
                Ledger.Account account = accountsById.get(due.rule.account);
                if (account == null || !account.trackBalance) continue;
                if (due.rule.nativeCents < 0) nearest.putIfAbsent(account.id, due);
                Long amount = convertible(rates, due.rule.nativeCents, due.rule.currency, account.currency);
                if (amount == null) continue;
                long remaining = projected.get(account.id) + amount;
                projected.put(account.id, remaining);
                if (amount >= 0 || remaining >= 0) continue;
                PendingBalance first = shortages.get(account.id);
                if (first == null) shortages.put(account.id, new PendingBalance(due.date, -remaining, due.rule));
                else if (first.amount < -remaining) shortages.put(account.id, new PendingBalance(first.date, -remaining, first.rule));
            }
        }

        WalletNetAssets netAssets(List<Ledger.Account> accounts, List<DebtPages.Debt> debts,
                                  ExchangeRates rates, String currency) {
            BigDecimal net = BigDecimal.ZERO;
            int missingRates = 0;
            for (Ledger.Account account : accounts) {
                if (!account.trackBalance) continue;
                BigDecimal rate = rates.relative(account.currency, currency);
                if (rate == null) missingRates++;
                else net = net.add(rate.multiply(BigDecimal.valueOf(balances.getOrDefault(account.id, 0L))));
            }
            for (DebtPages.Debt debt : debts) {
                long owed = debt.remaining();
                if (owed == 0) continue;
                BigDecimal rate = rates.relative(debt.currency, currency);
                if (rate == null) missingRates++;
                else net = net.subtract(rate.multiply(BigDecimal.valueOf(owed)));
            }
            return new WalletNetAssets(net.setScale(0, java.math.RoundingMode.HALF_EVEN).longValue(), missingRates);
        }
    }

    static final class WalletNetAssets {
        final long cents;
        final int missingRates;

        WalletNetAssets(long cents, int missingRates) {
            this.cents = cents;
            this.missingRates = missingRates;
        }
    }

    static final class PendingBalance {
        final LocalDate date;
        final long amount;
        final Ledger.Rule rule;

        PendingBalance(LocalDate date, long amount, Ledger.Rule rule) {
            this.date = date;
            this.amount = amount;
            this.rule = rule;
        }
    }

    /** Visual order only. The account list and the drag handles stay in their saved order. */
    static final class WalletStackOrder {
        private final int[] ranks;
        private int open = -1;

        WalletStackOrder(int count) {
            ranks = new int[count];
        }

        int selected() { return open; }
        int rank(int index) { return ranks[index]; }

        void toggle(int clicked) {
            if (open == clicked) {
                open = -1;
                return;
            }
            if (open < 0) {
                // First opening leaves the other cards in their original order, back to front.
                for (int i = 0; i < ranks.length; i++) ranks[i] = i > clicked ? i - 1 : i;
            } else {
                // Move the outgoing card behind the pile. Advance only the cards behind the tap.
                int slot = ranks[clicked];
                for (int i = 0; i < ranks.length; i++) {
                    if (ranks[i] < slot) ranks[i]++;
                }
                ranks[open] = 0;
            }
            open = clicked;
            ranks[open] = ranks.length - 1;
        }
    }

    private final class AccountStack extends FrameLayout {
        private static final int STACK_TRANSITION_MS = 520;
        private static final int CARD_SWITCH_MS = 560;
        private static final int HEIGHT = 226;
        private static final int PEEK = 83;
        private static final float COMPACT_PEEK = 13.35f;
        private static final int COMPACT_HEIGHT = 68;
        private final List<WalletCard> cards = new ArrayList<>();
        private final SharedPreferences preferences;
        private final Consumer<List<Long>> saveOrder;
        private final LongConsumer selection;
        private final Runnable filmChanged, refractionRefresh;
        private ValueAnimator expansion;
        private final WalletStackOrder order;
        private WalletReorder.Drag drag;
        private int dragSource, anchorOffset;
        private float downY;

        AccountStack(List<Ledger.Account> accounts, Map<Long, Long> balances, Map<Long, Ledger.Occurrence> nearest,
                     Map<Long, PendingBalance> shortages, ExchangeRates rates, String base,
                     SharedPreferences preferences, Consumer<Ledger.Account> edit, Consumer<List<Long>> saveOrder,
                     long selectedAccount, LongConsumer selection, Runnable filmChanged, Runnable refractionRefresh) {
            super(context);
            this.preferences = preferences;
            this.saveOrder = saveOrder;
            this.selection = selection;
            order = new WalletStackOrder(accounts.size());
            this.filmChanged = filmChanged;
            this.refractionRefresh = refractionRefresh;
            setClipChildren(false);
            setClipToPadding(false);
            for (int index = 0; index < accounts.size(); index++) {
                Ledger.Account account = accounts.get(index);
                if (account.id == selectedAccount) order.toggle(index);
                final int position = index;
                long balance = balances.getOrDefault(account.id, 0L);
                Long equivalent = account.currency.equals(base) ? null : convertible(rates, balance, account.currency, base);
                WalletCard card = new WalletCard(account, balance, index,
                        preferences, equivalent == null ? "" : "≈ " + money(equivalent, base),
                        nearest.get(account.id), shortages.get(account.id), () -> toggle(position),
                        filmChanged, refractionRefresh);
                card.setOnLongClickListener(view -> {
                    if (view.isPressed() && cards.size() > 1 && card.startsOnHeader()) beginDrag(position);
                    else edit.accept(account);
                    return true;
                });
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, dp(HEIGHT));
                params.topMargin = dp(PEEK * index);
                addView(card, params);
                cards.add(card);
            }
            layoutCards();
        }

        private void layoutCards() {
            setMinimumHeight(0);
            for (int index = 0; index < cards.size(); index++) {
                WalletCard card = cards.get(index);
                CardPose position = pose(index);
                applyPose(card, position);
                focus(index, false);
            }
        }

        private void focus(int index, boolean holdReadout) {
            int open = order.selected();
            WalletCard card = cards.get(index);
            boolean selected = index == open;
            card.setFocusedCard(selected, selected || open < 0 && index == cards.size() - 1, holdReadout);
            // Android uses Z for both drawing and hit testing. Keep the foremost header tappable.
            card.setTranslationZ(selected ? dp(4) : open < 0 ? 0 : dp(2) * order.rank(index) / (float) cards.size());
        }

        private void beginDrag(int position) {
            if (expansion != null) expansion.cancel();
            dragSource = position;
            int step = dp(PEEK);
            anchorOffset = position * step - cards.get(position).getTop();
            // Keep the scroll range stable while showing only the account headers.
            setMinimumHeight(Math.max(getHeight(), step * (cards.size() - 1) + dp(HEIGHT)));
            for (int i = 0; i < cards.size(); i++) {
                WalletCard card = cards.get(i);
                card.setFocusedCard(false, false, false);
                card.setTranslationZ(0);
                applyPose(card, new CardPose(i * step, dp(74), 0, 0f, 1f));
            }
            drag = new WalletReorder.Drag(this, position, step, downY, dp(88));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (drag != null && anchorOffset != 0) {
                drag.anchor(anchorOffset);
                anchorOffset = 0;
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (drag == null) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) downY = event.getRawY();
                return super.dispatchTouchEvent(event);
            }
            if (drag.update(event)) {
                int target = drag.finish();
                drag = null;
                // Clear the card's original touch target without also opening its details.
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                if (target == dragSource) {
                    layoutCards();
                } else {
                    List<Long> order = WalletReorder.ids(accounts);
                    order.add(target, order.remove(dragSource));
                    saveOrder.accept(order);
                }
            }
            return true;
        }

        private void toggle(int clicked) {
            if (expansion != null) expansion.cancel();
            int outgoing = order.selected();
            order.toggle(clicked);
            int incoming = order.selected();
            boolean switching = outgoing >= 0 && incoming >= 0;
            boolean closing = incoming < 0;
            int duration = switching ? CARD_SWITCH_MS : STACK_TRANSITION_MS;
            List<CardPose> from = new ArrayList<>(cards.size());
            List<CardPose> to = new ArrayList<>(cards.size());
            for (int index = 0; index < cards.size(); index++) {
                WalletCard card = cards.get(index);
                FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) card.getLayoutParams();
                from.add(new CardPose(layout.topMargin, layout.height, layout.leftMargin, card.compact, card.overlap));
                to.add(pose(index));
                focus(index, card.focusedCard || card.outgoingReadout);
            }
            selection.accept(closing ? 0 : cards.get(incoming).accountId);
            expansion = ValueAnimator.ofFloat(0, 1)
                    .setDuration(Math.round(duration / WalletArtwork.animatorScale(context)));
            expansion.setInterpolator(new LinearInterpolator());
            expansion.addUpdateListener(animator -> {
                float elapsed = (float) animator.getAnimatedValue() * duration;
                float phase = elapsed >= duration ? 1f : springTravel(elapsed, switching);
                float appearance = Math.max(0f, Math.min(1f, phase));
                float readout = Math.max(0f, 1f - (elapsed - 55f) / (switching ? 80f : 125f));
                for (int index = 0; index < cards.size(); index++) {
                    CardPose start = from.get(index), end = to.get(index);
                    WalletCard card = cards.get(index);
                    float stretch = appearance;
                    if (switching && index == incoming) {
                        float unraised = 1f - appearance;
                        stretch = 1f - unraised * unraised * (1f - .45f * Math.min(1f, appearance * 10f));
                    }
                    applyPose(card, new CardPose(lerp(start.top, end.top, phase),
                            lerp(start.height, end.height, stretch), lerp(start.inset, end.inset, appearance),
                            start.compact + (end.compact - start.compact) * appearance,
                            start.overlap + (end.overlap - start.overlap) * appearance));
                    card.fadeOutgoingReadout(Math.min(1f, readout));
                    // As the fan opens, subsequent cards cover the preceding ones from the first crossing.
                    if (closing) {
                        card.setElevation(dp(10) * (.12f + .88f * appearance));
                    } else if (switching && index == outgoing) {
                        card.setElevation(dp(10) * .12f);
                    }
                }
                refractionRefresh.run();
            });
            expansion.start();
        }

        private float springTravel(float milliseconds, boolean switching) {
            double seconds = milliseconds / 1000.0;
            double damping = 12.0;
            double frequency = 8.4;
            double initialSpeed = switching ? 8.3 : 8.0;
            double angle = frequency * seconds;
            return (float) (1.0 - Math.exp(-damping * seconds)
                    * (Math.cos(angle) + (damping - initialSpeed) / frequency * Math.sin(angle)));
        }

        private CardPose pose(int index) {
            int selection = order.selected();
            if (selection < 0) return new CardPose(dp(PEEK * index), dp(HEIGHT), 0, 0f,
                    index == cards.size() - 1 ? 0f : 1f);
            if (index == selection) return new CardPose(0, dp(HEIGHT), 0, 0f, 0f);
            int rank = order.rank(index);
            return new CardPose(dp(HEIGHT + 23 + rank * COMPACT_PEEK), dp(COMPACT_HEIGHT),
                    dp(Math.max(11, 29 - rank * 3.6f)), 1f, 0f);
        }

        private void applyPose(WalletCard card, CardPose pose) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
            if (params.topMargin != pose.top || params.height != pose.height || params.leftMargin != pose.inset) {
                params.topMargin = pose.top;
                params.height = pose.height;
                params.leftMargin = pose.inset;
                params.rightMargin = pose.inset;
                card.setLayoutParams(params);
            }
            card.setStackAppearance(pose.compact, pose.overlap);
        }

        private int lerp(int from, int to, float fraction) {
            return from + Math.round((to - from) * fraction);
        }

        void restoreFilm() {
            SharedPreferences.Editor editor = preferences.edit();
            for (WalletCard card : cards) {
                editor.remove(card.filmKey);
                card.restore();
            }
            editor.apply();
            filmChanged.run();
        }

        @Override protected void onDetachedFromWindow() {
            if (drag != null) {
                drag.finish();
                drag = null;
            }
            if (expansion != null) expansion.cancel();
            super.onDetachedFromWindow();
        }
    }

    private static final class CardPose {
        final int top;
        final int height;
        final int inset;
        final float compact, overlap;

        CardPose(int top, int height, int inset, float compact, float overlap) {
            this.top = top;
            this.height = height;
            this.inset = inset;
            this.compact = compact;
            this.overlap = overlap;
        }
    }

    private final class WalletCard extends PeelSurface {
        private final long accountId;
        private final String filmKey, balanceKey;
        private final WalletArtwork.Card material;
        private final WalletArtwork.Icon balanceEye;
        private final LinearLayout nameRow, balanceLabel, peelHint, readout;
        private final View badge;
        private final FrameLayout information, balanceValue;
        private final TextView name, amount, equivalentAmount, shortageLabel, creditStatus;
        private final boolean tracksBalance;
        private final boolean filmEnabled;
        private final boolean credit;
        private final boolean printedBank;
        private final CharSequence actualAmount;
        private final String equivalent, shortage, maskedShortage;
        private final SharedPreferences prefs;
        private final Runnable filmChanged, refractionRefresh;
        private final int edgeSpace;
        private final Rect readoutClip = new Rect(), hintClip = new Rect();
        private float compact, overlap;
        private boolean focusedCard, fullCard, outgoingReadout;
        private float outgoingReadoutAlpha = 1f;

        WalletCard(Ledger.Account account, long balance, int index, SharedPreferences prefs,
                   String equivalent, Ledger.Occurrence nearest, PendingBalance shortfall, Runnable toggle,
                   Runnable filmChanged, Runnable refractionRefresh) {
            super(LedgerPages.this.context, REFERENCE_SCALE);
            this.prefs = prefs;
            this.filmChanged = filmChanged;
            this.refractionRefresh = refractionRefresh;
            accountId = account.id;
            tracksBalance = account.trackBalance;
            filmEnabled = tracksBalance && WalletArtwork.Film.enabled(context) && !ThemeColors.hidden(context);
            credit = account.isCredit();
            this.equivalent = equivalent;
            filmKey = "wallet-peeled-" + account.id;
            balanceKey = "wallet-balance-hidden-" + account.id;
            peeled = filmEnabled && prefs.getBoolean(filmKey, false);
            peelProgress = filmEnabled && !peeled ? 0f : 1f;
            boolean dark = ThemeColors.dark(context);
            CardFace face = CardFace.of(account);
            printedBank = face != null && face.image != 0;
            WalletArtwork.Palette palette = face == null ? WalletArtwork.palette(account.name, account.icon, index,
                    account.color, account.colorEnd, account.darkText, dark) : WalletArtwork.printed(face);
            boolean pale = palette.darkText;
            int foreground = pale ? 0xff262d42 : Color.WHITE;
            int soft = pale ? (printedBank ? 0xff374666 : 0xff657185) : 0xedffffff;
            int radius = dp(printedBank ? 20 : 30);
            edgeSpace = dp(16);
            setClipChildren(false);
            setClipToPadding(false);
            WalletArtwork.shadow(this, radius, edgeSpace, dp(14), dark ? Color.BLACK : palette.surface[1]);

            material = new WalletArtwork.Card(context, palette, radius, edgeSpace);
            material.setPrint(face, CardPrint.Mode.WALLET);
            material.setClassicBank(account.type);
            addView(material, new LayoutParams(-1, -1));

            LinearLayout body = column();
            pad(body, 21, 19, 21, 0);
            LayoutParams bodyLayout = new LayoutParams(-1, -2, Gravity.TOP);
            bodyLayout.rightMargin = edgeSpace;
            addView(body, bodyLayout);
            nameRow = row();
            badge = accountBadge(account);
            nameRow.addView(badge, new LinearLayout.LayoutParams(dp(37), dp(37)));
            name = walletLabel(account.name, 20, foreground, 700);
            pad(name, 11, 0, 4, 0);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            nameRow.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView annotation = walletLabel(walletAnnotation(account), 15, soft, 400);
            annotation.setSingleLine();
            annotation.setMaxWidth(dp(104));
            annotation.setEllipsize(TextUtils.TruncateAt.END);
            nameRow.addView(annotation);
            body.addView(nameRow, new LinearLayout.LayoutParams(-1, -2));

            information = new FrameLayout(context);
            information.setClipChildren(false);
            information.setClipToPadding(false);
            LayoutParams infoLayout = new LayoutParams(-1, dp(printedBank ? 91 : 103), Gravity.BOTTOM);
            infoLayout.setMargins(dp(21), 0, edgeSpace + dp(21), dp(printedBank ? 12 : 19));
            addView(information, infoLayout);
            LinearLayout details = column();
            details.setClipChildren(false);
            information.addView(details, new LayoutParams(-1, -1));

            String balanceLabelText = credit ? "欠款" : "余额";
            balanceLabel = walletChip(tracksBalance ? balanceLabelText : "仅记录流水", null, 14, soft,
                    Color.TRANSPARENT, 0, false);
            balanceLabel.setGravity(Gravity.CENTER_VERTICAL);
            balanceEye = new WalletArtwork.Icon(context, "eye", soft, 1, false);
            if (tracksBalance) {
                LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(dp(15), dp(15));
                markSize.leftMargin = dp(5);
                balanceLabel.addView(balanceEye, markSize);
                WalletArtwork.Icon filmMark = new WalletArtwork.Icon(context, "film", soft, 1, false);
                balanceLabel.addView(filmMark, new LinearLayout.LayoutParams(markSize));
                bindWalletPress(balanceLabel, this::changeBalanceVisibility);
            }
            LinearLayout.LayoutParams balanceLayout = new LinearLayout.LayoutParams(-2, dp(18));
            if (printedBank) {
                // Leave the top half to the issuer's wordmark and chip.
                LinearLayout identity = row();
                TextView customName = walletLabel(account.name, 16, foreground, 700);
                customName.setSingleLine();
                customName.setEllipsize(TextUtils.TruncateAt.END);
                identity.addView(customName, new LinearLayout.LayoutParams(0, -2, 1));
                TextView tail = walletLabel(walletAnnotation(account), 13, soft, 500);
                tail.setSingleLine();
                tail.setMaxWidth(dp(105));
                tail.setEllipsize(TextUtils.TruncateAt.END);
                pad(tail, 5, 0, 12, 0);
                identity.addView(tail);
                identity.addView(balanceLabel, balanceLayout);
                add(details, identity, 0, 21);
            } else {
                details.addView(balanceLabel, balanceLayout);
            }

            balanceValue = new FrameLayout(context);
            balanceValue.setClipChildren(false);
            add(details, balanceValue, printedBank ? 1 : 3, printedBank ? 38 : 43);
            readout = row();
            balanceValue.addView(readout, new LayoutParams(-1, dp(51), Gravity.CENTER_VERTICAL));
            amount = largeAmount(credit ? Math.max(0, -balance) : balance, printedBank ? 39 : 49, foreground, account.currency);
            amount.setTypeface(ReferenceAssets.numbers(context, 900));
            actualAmount = amount.getText();
            readout.addView(amount, new LinearLayout.LayoutParams(0, -1, 1));
            amount.setGravity(Gravity.CENTER_VERTICAL);
            equivalentAmount = walletLabel("", 14, soft, 400);
            equivalentAmount.setSingleLine();
            readout.addView(equivalentAmount, new LinearLayout.LayoutParams(-2, -2));

            int filmInk = pale ? 0xff394f88 : 0xf5ffffff;
            String peelPrompt = "滑动撕膜查看" + balanceLabelText;
            peelHint = walletChip(peelPrompt, "back", 14, filmInk, Color.TRANSPARENT, 0, false);
            pad(peelHint, 13, 0, 14, 0);
            GradientDrawable hint = shape(pale ? 0x325778c2 : 0x26ffffff, 12);
            hint.setStroke(dp(1), pale ? 0x446380c4 : 0x59ffffff);
            peelHint.setBackground(hint);
            LayoutParams hintSize = new LayoutParams(-2, dp(35));
            hintSize.topMargin = dp(printedBank ? 1 : 2);
            balanceValue.addView(peelHint, hintSize);
            if (filmEnabled) {
                peelHint.setContentDescription(peelPrompt);
                peelHint.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View host,
                                android.view.accessibility.AccessibilityNodeInfo node) {
                        super.onInitializeAccessibilityNodeInfo(host, node);
                        node.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, "撕膜"));
                        node.setClickable(true);
                    }

                    @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle args) {
                        if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK && !peeled && fullCard) {
                            commitPeel(true);
                            return true;
                        }
                        return super.performAccessibilityAction(host, action, args);
                    }
                });
                peelHint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            }

            LinearLayout footer = row();
            String summary = shortfall == null ? "" : shortDate(shortfall.date) + "不足";
            shortage = shortfall == null ? "" : summary + " · 差 " + money(shortfall.amount, account.currency);
            maskedShortage = shortfall == null ? "" : summary;
            LinearLayout shortageChip = walletChip("", "warning", 13, dark ? 0xffd36c42 : 0xffb8400a,
                    0xfaffe8d9, 26, true);
            if (dark) {
                GradientDrawable cardWarning = new GradientDrawable();
                cardWarning.setColor(0xfff8e8e0);
                cardWarning.setCornerRadius(dp(26));
                shortageChip.setBackground(cardWarning);
            }
            shortageLabel = (TextView) shortageChip.getChildAt(1);
            if (credit && tracksBalance) {
                LocalDate due = account.cardTerms.nextDueDate(LocalDate.now());
                LinearLayout date = walletChip(due == null ? "没填还款日" : shortDate(due) + "还款", "due",
                        13, foreground, 0x31ffffff, 27, true);
                footer.addView(date, new LinearLayout.LayoutParams(-2, dp(30)));
            } else if (shortfall != null) {
                footer.addView(shortageChip, new LinearLayout.LayoutParams(-2, dp(30)));
            } else if (nearest != null) {
                LinearLayout enough = walletChip(printedBank ? "够扣到下月底" : "账单够扣到下月底",
                        "enough", 13, foreground, 0x31ffffff, 27, true);
                footer.addView(enough, new LinearLayout.LayoutParams(-2, dp(30)));
            } else if (tracksBalance) {
                footer.addView(walletLabel("暂无待扣账单", 13, soft, 400));
            }
            String nextPayment = "";
            if (!credit && nearest != null) {
                boolean repeatsDate = shortfall != null && nearest.date.equals(shortfall.date);
                String schedule = repeatsDate ? "" : shortDate(nearest.date) + " · ";
                nextPayment = (printedBank && !schedule.isEmpty() ? "" : "下一笔 ") + schedule
                        + BillEditor.serviceTitle(nearest.rule);
            }
            TextView upcoming = walletLabel(nextPayment, 12, soft, 400);
            creditStatus = upcoming;
            matchOneLine(upcoming, 10, 12);
            upcoming.setEllipsize(TextUtils.TruncateAt.END);
            upcoming.setGravity(Gravity.END);
            pad(upcoming, 7, 0, 0, 0);
            footer.addView(upcoming, new LinearLayout.LayoutParams(0, -2, 1));
            add(details, footer, printedBank ? 1 : 8, 30);
            if (printedBank && (face.rightMark() || face == CardFace.WORLD)) {
                // Some issuers print their network on the left. Keep that corner clear.
                information.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                    int reserve = Math.round((r - l) * .26f);
                    int left = face == CardFace.WORLD ? reserve : 0;
                    int right = face.rightMark() ? reserve : 0;
                    footer.setPadding(left, 0, right, 0);
                    balanceValue.setPadding(left, 0, right, 0);
                });
            }
            if (face == null && account.cardTerms.mark != null) {
                LayoutParams markLayout = new LayoutParams(dp(45), dp(28), Gravity.TOP | Gravity.END);
                markLayout.topMargin = -dp(8);
                information.addView(WalletArtwork.cardMark(context, account.cardTerms.mark), markLayout);
            }

            film = new WalletArtwork.Film(context, radius, edgeSpace, palette);
            material.setFilm(film);
            addView(film, new LayoutParams(-1, -1));
            updateBalance();
            setContentDescription(account.name + "，" + walletAnnotation(account));
            setOnClickListener(view -> toggle.run());
        }

        boolean startsOnHeader() {
            return startY >= nameRow.getTop() - touchSlop && startY <= nameRow.getBottom() + touchSlop;
        }

        void restore() {
            if (!peeled) return;
            peeled = false;
            updateBalance();
            updateGestureExclusion();
            settleFilm(0f, true);
        }

        void setFocusedCard(boolean selected, boolean full, boolean holdReadout) {
            if (focusedCard != selected || fullCard != full) {
                focusedCard = selected;
                fullCard = full;
                setSelected(selected);
                material.setFocusedShadow(selected);
                updateBalance();
            }
            outgoingReadoutAlpha = !full && outgoingReadout ? information.getAlpha() : 1f;
            outgoingReadout = !full && holdReadout;
            information.setAlpha(outgoingReadoutAlpha);
            information.setVisibility(full || outgoingReadout ? VISIBLE : INVISIBLE);
            information.setImportantForAccessibility(full ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            syncFilm();
            updateGestureExclusion();
        }

        void fadeOutgoingReadout(float alpha) {
            if (!outgoingReadout) return;
            information.setAlpha(outgoingReadoutAlpha * alpha);
            if (alpha == 0f) {
                outgoingReadout = false;
                information.setVisibility(INVISIBLE);
            }
        }

        void setStackAppearance(float value, float overlapped) {
            compact = value;
            overlap = overlapped;
            setElevation(dp(focusedCard ? 17 : 10) * (1 - .88f * value));
            material.setStackAppearance(value, overlapped);
            film.setStackAppearance(value, overlapped);
            if (printedBank) {
                nameRow.setAlpha(Math.max(value, overlapped));
                nameRow.setImportantForAccessibility(nameRow.getAlpha() == 0f
                        ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            }
            int diameter = dp(37 - 3 * value);
            LinearLayout.LayoutParams badgeParams = (LinearLayout.LayoutParams) badge.getLayoutParams();
            if (diameter != badgeParams.width) {
                badgeParams.width = diameter;
                badgeParams.height = diameter;
                badge.setLayoutParams(badgeParams);
            }
            setTextSize(name, 20 - value);
        }

        private void updateBalance() {
            boolean hide = ThemeColors.hidden(context) || prefs.getBoolean(balanceKey, false);
            boolean sealed = filmEnabled && !peeled;
            amount.setText(hide ? "••••" : actualAmount);
            equivalentAmount.setText(hide || credit ? "" : equivalent);
            shortageLabel.setText(hide || sealed ? maskedShortage : shortage);
            if (credit) creditStatus.setText(sealed && !printedBank ? "保护膜已覆盖欠款" : "");
            if (tracksBalance) {
                balanceEye.setAlternate(hide);
                String balanceLabelText = credit ? "欠款" : "余额";
                balanceLabel.setContentDescription(sealed ? balanceLabelText : (hide ? "显示" : "隐藏") + balanceLabelText);
                balanceLabel.setClickable(!sealed);
            }
            syncFilm();
        }

        private void changeBalanceVisibility() {
            if (!fullCard || (filmEnabled && !peeled)) return;
            if (ThemeColors.hidden(context)) {
                android.widget.Toast.makeText(context, "请先在「设置 › 外观」中关闭「藏起全部金额」",
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            boolean hide = prefs.getBoolean(balanceKey, false);
            prefs.edit().putBoolean(balanceKey, !hide).apply();
            updateBalance();
            filmChanged.run();
        }

        @Override void drawFilmFrame() {
            syncFilm();
            refractionRefresh.run();
        }

        @Override void commitPeel(boolean remove) {
            if (peeled != remove) {
                peeled = remove;
                SharedPreferences.Editor edit = prefs.edit().putBoolean(filmKey, remove);
                if (remove) edit.remove(balanceKey);
                edit.apply();
                updateBalance();
                updateGestureExclusion();
                filmChanged.run();
            }
            settleFilm(remove ? 1f : 0f, false);
        }

        private void syncFilm() {
            float departure = fullCard && filmEnabled ? filmDeparture : -1f;
            material.setReleasePhase(WalletArtwork.Film.highlightPhase(departure));
            film.update(peelProgress, pullHeight, fullCard && filmEnabled, departure);
            material.refreshFilm();
            boolean sealed = filmEnabled && !peeled;
            boolean lifting = sealed && peelProgress > .004f;
            readout.setVisibility(tracksBalance && (!sealed || lifting) ? VISIBLE : INVISIBLE);
            peelHint.setVisibility(sealed ? VISIBLE : INVISIBLE);
            if (lifting) {
                float y = information.getTop() + balanceValue.getTop() + balanceValue.getHeight() * .5f;
                int split = Math.round(film.exposedFrom(y)) - information.getLeft() - balanceValue.getLeft()
                        - balanceValue.getPaddingLeft();
                int from = Math.max(0, Math.min(readout.getWidth(), split));
                int until = Math.max(0, Math.min(peelHint.getWidth(), split));
                readoutClip.set(from, 0, readout.getWidth(), readout.getHeight());
                hintClip.set(0, 0, until, peelHint.getHeight());
                readout.setClipBounds(readoutClip);
                peelHint.setClipBounds(hintClip);
            } else {
                readout.setClipBounds(null);
                peelHint.setClipBounds(null);
            }
            if (tracksBalance) {
                balanceEye.setVisibility(sealed ? GONE : VISIBLE);
                balanceLabel.getChildAt(2).setVisibility(sealed ? VISIBLE : GONE);
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            updateGestureExclusion();
        }

        private void updateGestureExclusion() {
            updateGripExclusion(fullCard && filmEnabled && !peeled, edgeSpace);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                startX = event.getX();
                startY = event.getY();
                int cardWidth = getWidth() - edgeSpace;
                boolean grip = startX >= cardWidth - dp(24) && Math.abs(startY - getHeight() * .5f) <= dp(26);
                int promptY = information.getTop() + balanceValue.getTop() + balanceValue.getHeight() / 2;
                boolean prompt = Math.abs(startY - promptY) <= dp(23);
                if (fullCard && filmEnabled && !peeled && (grip || prompt)) {
                    return beginPeel(event, grip);
                }
                if (startX >= cardWidth) return false;
                WalletArtwork.pressCard(this, true);
            }
            if (peelPointer != -1) return handlePeel(event, action);
            if (action == MotionEvent.ACTION_MOVE && isPressed()
                    && Math.hypot(startX - event.getX(), event.getY() - startY) > touchSlop) {
                WalletArtwork.pressCard(this, false);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                WalletArtwork.pressCard(this, false);
            }
            return super.dispatchTouchEvent(event);
        }
    }

    private static String shortDate(LocalDate date) {
        return date.getMonthValue() + "月" + date.getDayOfMonth() + "日";
    }

    private View accountBadge(Ledger.Account account) {
        String icon = account.icon.isEmpty() ? account.name : account.icon;
        if (!icon.startsWith("content:")) {
            android.graphics.Bitmap exact = ReferenceAssets.brand(context, icon);
            if (exact != null) return new View(context) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                private final Path window = new Path();
                private final RectF image = new RectF();

                @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
                    float radius = Math.min(w, h) * .5f;
                    float rim = radius * .14f;
                    window.rewind();
                    window.addCircle(w / 2f, h / 2f, radius - rim, Path.Direction.CW);
                    image.set(rim, rim, w - rim, h - rim);
                }

                @Override protected void onDraw(Canvas canvas) {
                    paint.setColor(Color.WHITE);
                    canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) * .5f, paint);
                    int state = canvas.save();
                    canvas.clipPath(window);
                    canvas.drawBitmap(exact, null, image, paint);
                    canvas.restoreToCount(state);
                }
            };
            String brand;
            switch (icon) {
                case "cmb":
                case "招商银行": brand = "招商银行"; break;
                case "icbc":
                case "工行信用卡": brand = "工行信用卡"; break;
                case "alipay":
                case "支付宝": brand = "支付宝"; break;
                case "wechat":
                case "微信": brand = "微信"; break;
                case "plasma":
                case "Plasma 卡": brand = "Plasma"; break;
                case "appstore":
                case "美国区":
                case "土耳其区": brand = "美国区"; break;
                default: return new MerchantBadge(icon);
            }
            ImageView badge = new ImageView(context);
            badge.setBackground(shape(Color.WHITE, 40));
            pad(badge, 3, 3, 3, 3);
            badge.setImageDrawable(new TransactionEditor.AccountDrawable(brand));
            badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return badge;
        }

        ImageView photo = new ImageView(context);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setBackground(shape(Color.WHITE, 40));
        photo.setClipToOutline(true);
        photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Bitmap image = WalletArtwork.accountPhoto(context, icon, dp(58));
        if (image == null) return new MerchantBadge(account.name);
        photo.setImageBitmap(image);
        return photo;
    }

    private String walletAnnotation(Ledger.Account account) {
        if (!account.type.isEmpty() || !account.suffix.isEmpty()) {
            if (account.type.isEmpty()) return account.suffix;
            if (account.suffix.isEmpty()) return account.type;
            return account.type + " · " + account.suffix;
        }
        String name = account.name;
        if (demo && name.contains("招商")) return "储蓄卡 · 3321";
        if (demo && (name.contains("工行") || name.contains("工商"))) return "信用卡 · 8806";
        if (demo && name.contains("Plasma")) return "虚拟卡 · 0427";
        if (demo && (name.contains("Apple") || name.contains("美国") || name.contains("土耳其"))) return "Apple Store";
        if (name.contains("现金")) return "现金";
        return "钱包";
    }

    private final class MerchantBadge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String label;
        private final String identifier;
        private final Bitmap logo;
        private final RectF logoBounds = new RectF(0, 0, 48, 48);
        private final Path logoClip = new Path();

        MerchantBadge(String label) {
            super(context);
            this.label = label;
            identifier = label.toLowerCase(Locale.ROOT);
            logo = ReferenceAssets.brand(context, label);
            logoClip.addRoundRect(logoBounds, 12, 12, Path.Direction.CW);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            int save = canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 48, size / 48);
            if (logo != null) {
                canvas.clipPath(logoClip);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(logo, null, logoBounds, paint);
                canvas.restoreToCount(save);
                return;
            }
            switch (identifier) {
                case "telegram": telegram(canvas); break;
                case "gemini": gemini(canvas); break;
                case "火山引擎": flame(canvas); break;
                case "cloudflare": cloud(canvas, 0xffec8d24); break;
                case "icloud+": cloud(canvas, 0xff4faeef); break;
                case "chatgpt": orbital(canvas); break;
                case "github": cat(canvas); break;
                case "招商银行": merchant(canvas, 0xffc70f2d, "M", true); break;
                case "工行信用卡": merchant(canvas, 0xffc80512, "工", true); break;
                case "支付宝": merchant(canvas, 0xff1275ed, "支", false); break;
                case "微信": wechat(canvas); break;
                case "plasma 卡": plasma(canvas); break;
                case "土耳其区":
                case "apple card": merchant(canvas, 0xff4c8fc7, "A", false); break;
                case "现金": merchant(canvas, 0xff4e9f72, "¥", false); break;
                default: merchant(canvas, 0xff6e7ba9, label.isEmpty() ? "记" : label.substring(0, 1), false);
            }
            canvas.restoreToCount(save);
        }

        private void disk(Canvas canvas, int tint, boolean whiteRim) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            if (whiteRim) {
                paint.setColor(Color.WHITE);
                canvas.drawCircle(24, 24, 23.7f, paint);
            }
            paint.setColor(tint);
            canvas.drawCircle(24, 24, whiteRim ? 19.8f : 22f, paint);
        }

        private void merchant(Canvas canvas, int tint, String letter, boolean ring) {
            disk(canvas, tint, true);
            paint.setColor(Color.WHITE);
            if (ring) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f);
                canvas.drawCircle(24, 24, 15, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(30);
            canvas.drawText(letter, 24, 24 - (paint.ascent() + paint.descent()) / 2, paint);
        }

        private void telegram(Canvas canvas) {
            disk(canvas, 0xff04a4d9, false);
            paint.setColor(0xfff9fdff);
            path.rewind();
            path.moveTo(9, 22);
            path.lineTo(39, 11);
            path.lineTo(32, 36);
            path.lineTo(22, 28);
            path.lineTo(18, 32);
            path.lineTo(19, 25);
            path.lineTo(34, 15);
            path.lineTo(15, 25);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void gemini(Canvas canvas) {
            paint.setShader(new LinearGradient(7, 6, 38, 41,
                    new int[]{0xfff36560, 0xffedc646, 0xff327aee, 0xff1db66b},
                    new float[]{0, .38f, .63f, 1}, Shader.TileMode.CLAMP));
            path.rewind();
            path.moveTo(24, 2);
            path.quadTo(27, 19, 45, 24);
            path.quadTo(27, 28, 24, 46);
            path.quadTo(20, 29, 2, 24);
            path.quadTo(20, 19, 24, 2);
            path.close();
            canvas.drawPath(path, paint);
            paint.setShader(null);
        }

        private void flame(Canvas canvas) {
            paint.setColor(0xfff06020);
            path.rewind();
            path.moveTo(25, 2);
            path.cubicTo(30, 15, 18, 16, 17, 26);
            path.cubicTo(12, 24, 10, 20, 12, 16);
            path.cubicTo(3, 27, 10, 46, 23, 46);
            path.cubicTo(19, 41, 20, 35, 25, 30);
            path.cubicTo(26, 38, 33, 41, 29, 46);
            path.cubicTo(41, 41, 42, 20, 33, 16);
            path.cubicTo(32, 10, 28, 4, 25, 2);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void cloud(Canvas canvas, int tint) {
            paint.setColor(tint);
            canvas.drawCircle(24, 20, 12, paint);
            canvas.drawCircle(12, 25, 8, paint);
            canvas.drawCircle(36, 25, 8, paint);
            canvas.drawRoundRect(4, 24, 44, 35, 6, 6, paint);
        }

        private void orbital(Canvas canvas) {
            paint.setColor(0xff293942);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.4f);
            for (int turn = 0; turn < 6; turn++) {
                canvas.save();
                canvas.rotate(turn * 60, 24, 24);
                canvas.drawRoundRect(17, 3, 32, 34, 7, 7, paint);
                canvas.restore();
            }
            paint.setStyle(Paint.Style.FILL);
        }

        private void cat(Canvas canvas) {
            disk(canvas, 0xff17191f, false);
            paint.setColor(0xfff6faff);
            path.rewind();
            path.moveTo(11, 19);
            path.lineTo(11, 11);
            path.lineTo(18, 14);
            path.quadTo(24, 11, 30, 14);
            path.lineTo(36, 11);
            path.lineTo(36, 20);
            path.cubicTo(42, 32, 30, 33, 28, 35);
            path.lineTo(28, 43);
            path.lineTo(21, 43);
            path.lineTo(21, 37);
            path.quadTo(13, 37, 10, 31);
            path.quadTo(16, 34, 19, 33);
            path.quadTo(7, 29, 11, 19);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void wechat(Canvas canvas) {
            disk(canvas, 0xff25cf72, true);
            paint.setColor(Color.WHITE);
            canvas.drawOval(9, 12, 31, 29, paint);
            canvas.drawOval(20, 20, 39, 34, paint);
            path.rewind();
            path.moveTo(13, 25); path.lineTo(12, 31); path.lineTo(20, 28); path.close();
            path.moveTo(34, 31); path.lineTo(38, 36); path.lineTo(38, 29); path.close();
            canvas.drawPath(path, paint);
            paint.setColor(0xff25cf72);
            canvas.drawCircle(16, 19, 1.5f, paint);
            canvas.drawCircle(23, 19, 1.5f, paint);
            canvas.drawCircle(26.5f, 25.5f, 1.3f, paint);
            canvas.drawCircle(33, 25.5f, 1.3f, paint);
        }

        private void plasma(Canvas canvas) {
            disk(canvas, 0xff282421, true);
            paint.setColor(0xfffdfbf8);
            paint.setStrokeWidth(.9f);
            for (int index = 0; index < 32; index++) {
                double start = index * Math.PI / 16;
                double end = start + .46;
                canvas.drawLine(24 + 7 * (float) Math.cos(start), 24 + 7 * (float) Math.sin(start),
                        24 + 15 * (float) Math.cos(end), 24 + 15 * (float) Math.sin(end), paint);
            }
        }
    }

    private LinearLayout headingRow(String label, View action) {
        LinearLayout heading = row();
        heading.addView(text(label, 20, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) heading.addView(action);
        return heading;
    }

    private LinearLayout lineRow(String label, String detail, String value, int color, Runnable tap) {
        LinearLayout row = row();
        pad(row, 10, 9, 10, 9);
        row.setMinimumHeight(dp(51));
        LinearLayout labels = column();
        add(labels, text(label, 15, INK, true), 0, -2);
        if (!detail.isEmpty()) add(labels, text(detail, 12, MUTED, false), 4, -2);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (!value.isEmpty()) {
            TextView amount = text(value, 15, color, true);
            row.addView(amount, new LinearLayout.LayoutParams(-2, -2));
        }
        if (tap != null) {
            row.setBackground(touch(shape(Color.TRANSPARENT, 10), 10));
            row.setOnClickListener(view -> tap.run());
        }
        return row;
    }

    private final class LiquidCalendar extends FrameLayout {
        private final Pool pool;
        private final LocalDate start;
        private final int weeks;
        private final IntConsumer shiftMonth;
        private final Consumer<LocalDate> selectDay;
        private final Consumer<LocalDate> showDay;
        private final Map<LocalDate, CalendarCell> cells = new HashMap<>();
        private final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        private float downX;
        private float downY;
        private boolean scrubbing;
        private boolean swipingMonth;
        private LocalDate scrubbed;
        private LocalDate activeDay;
        private final Runnable beginScrub = () -> {
            scrubbing = true;
            getParent().requestDisallowInterceptTouchEvent(true);
            previewDayAt(downX, downY);
        };

        LiquidCalendar(YearMonth month, LocalDate selected, Map<LocalDate, CashflowTotals> dayTotals,
                       Map<LocalDate, List<Ledger.Occurrence>> upcoming,
                       IntConsumer shiftMonth, Consumer<LocalDate> selectDay, Consumer<LocalDate> showDay) {
            super(context);
            this.shiftMonth = shiftMonth;
            this.selectDay = selectDay;
            this.showDay = showDay;
            activeDay = selected;
            LocalDate first = month.atDay(1);
            start = first.minusDays(first.getDayOfWeek().getValue() - 1);
            weeks = (first.getDayOfWeek().getValue() - 1 + month.lengthOfMonth() + 6) / 7;
            setClipChildren(false);
            setClipToPadding(false);

            pool = new Pool();
            addView(pool, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout dates = column();
            pad(dates, 8, 11, 8, 21);
            FrameLayout.LayoutParams dateLayout = new FrameLayout.LayoutParams(-1, -2);
            addView(dates, dateLayout);
            LinearLayout weekdays = row();
            boolean dark = ThemeColors.dark(context);
            for (String name : WEEKDAYS) {
                TextView day = centered(name, 14, 0xff5f6c74, false);
                if (dark) day.setTextColor(0xff81858d);
                weekdays.addView(day, new LinearLayout.LayoutParams(0, dp(30), 1));
            }
            dates.addView(weekdays);
            LocalDate today = LocalDate.now();
            for (int week = 0; week < weeks; week++) {
                LinearLayout weekRow = row();
                for (int weekday = 0; weekday < 7; weekday++) {
                    LocalDate date = start.plusDays(7L * week + weekday);
                    View cell = new View(context);
                    if (YearMonth.from(date).equals(month)) {
                        CalendarCell actual = new CalendarCell(date, dayTotals.get(date), upcoming.get(date),
                                date.equals(today), date.equals(selected), this::selectInPlace);
                        cells.put(date, actual);
                        cell = actual;
                    }
                    weekRow.addView(cell, new LinearLayout.LayoutParams(0, dp(54), 1));
                }
                dates.addView(weekRow);
            }
        }

        int preferredHeight() {
            return 62 + weeks * 54;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                scrubbing = false;
                swipingMonth = false;
                pool.ripple(downX, downY);
                postDelayed(beginScrub, 210);
            } else if (action == MotionEvent.ACTION_MOVE) {
                trackDrag(event.getX(), event.getY());
            }

            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(beginScrub);
                boolean released = action == MotionEvent.ACTION_UP;
                if (scrubbing) {
                    if (released) previewDayAt(event.getX(), event.getY());
                    finishScrub();
                } else if (released && swipingMonth && Math.abs(event.getX() - downX) > dp(40)) {
                    shiftMonth.accept(event.getX() < downX ? 1 : -1);
                }
            }
            return handled;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            return (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                    && (scrubbing || swipingMonth);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return true;
        }

        private void trackDrag(float x, float y) {
            if (scrubbing) {
                previewDayAt(x, y);
            } else if (!swipingMonth) {
                float horizontal = Math.abs(x - downX);
                float vertical = Math.abs(y - downY);
                if (horizontal > touchSlop && horizontal > vertical * 1.35f) {
                    swipingMonth = true;
                    removeCallbacks(beginScrub);
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else if (vertical > touchSlop) {
                    removeCallbacks(beginScrub);
                }
            }
        }

        private void selectInPlace(LocalDate date) {
            if (date.equals(activeDay)) return;
            CalendarCell previous = cells.get(activeDay);
            if (previous != null) previous.setSelected(false);
            activeDay = date;
            cells.get(date).setSelected(true);
            selectDay.accept(date);
            showDay.accept(date);
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(beginScrub);
            super.onDetachedFromWindow();
        }

        private void previewDayAt(float x, float y) {
            float innerWidth = getWidth() - dp(16);
            int column = (int) Math.floor((x - dp(8)) * 7 / innerWidth);
            int row = (int) Math.floor((y - dp(41)) / dp(54));
            if (row < 0 || row >= weeks || column < 0 || column >= 7) return;
            LocalDate date = start.plusDays(7L * row + column);
            CalendarCell cell = cells.get(date);
            if (cell == null || date.equals(scrubbed)) return;
            CalendarCell previous = cells.get(scrubbed != null ? scrubbed : activeDay);
            if (previous != null && previous != cell) previous.setSelected(false);
            scrubbed = date;
            cell.setSelected(true);
            cell.showSelectionUnderline(false);
            showDay.accept(date);
            pool.ripple(x, y);
        }

        private void finishScrub() {
            if (scrubbed == null) return;
            activeDay = scrubbed;
            cells.get(activeDay).showSelectionUnderline(true);
            selectDay.accept(activeDay);
            scrubbed = null;
        }
    }

    private final class CalendarCell extends FrameLayout {
        private final boolean dark;
        private final int regularStrength;
        private final View tile;
        private final View underline;

        CalendarCell(LocalDate date, CashflowTotals totals, List<Ledger.Occurrence> bills, boolean today,
                     boolean selected, Consumer<LocalDate> tap) {
            super(context);
            dark = ThemeColors.dark(context);
            regularStrength = bills != null ? 0xd8 : totals != null ? 0x83 : 0x3b;
            LinearLayout chip = column();
            tile = chip;
            chip.setGravity(Gravity.CENTER);
            chip.setRotation((date.getDayOfMonth() % 5 - 2) * 1.2f);
            FrameLayout.LayoutParams chipLayout = new FrameLayout.LayoutParams(dp(selected ? 45 : 42), dp(42), Gravity.CENTER);
            addView(chip, chipLayout);
            int currentDayInk = dark ? 0xffff5b53 : 0xffdf2c21;
            int regularInk = dark ? 0xffcfd1d7 : 0xff454b52;
            TextView number = centered(String.valueOf(date.getDayOfMonth()), 18, today ? currentDayInk : regularInk, true);
            number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (bills == null) {
                number.setTypeface(ReferenceAssets.numbers(context, today ? 800 : 700));
                chip.addView(number, new LinearLayout.LayoutParams(-1, dp(23)));
                if (totals != null && (totals.expense.signum() > 0 || totals.income.signum() > 0)) {
                    boolean incomeOnly = totals.expense.signum() == 0;
                    long visible = displayRates.displayCents(incomeOnly ? totals.income : totals.expense, displayCurrency);
                    String amount = (incomeOnly ? "+" : "") + shortMoney(visible);
                    if (ThemeColors.hidden(context)) amount = "••••";
                    TextView summary = centered(amount, 11, incomeOnly ? GREEN : 0xff565b65, false);
                    if (dark) summary.setTextColor(incomeOnly ? 0xff48d98c : 0xffa3a3aa);
                    summary.setSingleLine(true);
                    summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    chip.addView(summary, new LinearLayout.LayoutParams(-1, dp(13)));
                }
            } else {
                if (bills.size() > 1) {
                    Ledger.Rule behind = bills.get(0).rule;
                    FrameLayout.LayoutParams badgeLayout = new FrameLayout.LayoutParams(dp(37), dp(37), Gravity.CENTER);
                    MerchantBadge extra = new MerchantBadge(behind.service.isEmpty() ? behind.name : behind.service);
                    extra.setBackground(shape(0xd8f0faff, 10));
                    extra.setPadding(dp(3), dp(3), dp(3), dp(3));
                    extra.setTranslationX(-dp(4));
                    extra.setTranslationY(-dp(2));
                    extra.setRotation(-10f);
                    addView(extra, 0, badgeLayout);
                }
                Ledger.Rule top = bills.get(bills.size() - 1).rule;
                MerchantBadge badge = new MerchantBadge(top.service.isEmpty() ? top.name : top.service);
                chip.addView(badge, new LinearLayout.LayoutParams(dp(33), dp(33)));
            }
            underline = new View(context);
            underline.setBackground(shape(dark ? 0xffff5b53 : 0xffdb3b28, 3));
            FrameLayout.LayoutParams ul = new FrameLayout.LayoutParams(dp(24), dp(4), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            underline.setElevation(dp(4));
            underline.setRotation(-3);
            addView(underline, ul);
            setContentDescription(date.format(DAY) + (totals == null ? "" : "，" + totals.count + "笔")
                    + (bills == null ? "" : "，" + bills.size() + "笔待扣账单"));
            setSelected(selected);
            setOnClickListener(view -> tap.accept(date));
        }

        @Override
        public void setSelected(boolean selected) {
            super.setSelected(selected);
            if (tile != null && underline != null) {
                if (dark) {
                    tile.setBackground(nightTile(selected));
                } else if (selected) {
                    GradientDrawable raised = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                            new int[]{0xf9f4fbff, 0xcbe5f0f8});
                    raised.setCornerRadius(dp(15));
                    raised.setStroke(dp(2), 0xddffffff);
                    tile.setBackground(raised);
                } else {
                    tile.setBackground(shape(Color.argb(regularStrength, 240, 250, 255), 13));
                }
                FrameLayout.LayoutParams dimensions = (FrameLayout.LayoutParams) tile.getLayoutParams();
                dimensions.width = dp(selected ? 45 : 42);
                tile.setLayoutParams(dimensions);
                tile.setElevation(dp(selected ? 3 : 0));
                showSelectionUnderline(selected);
            }
        }

        void showSelectionUnderline(boolean visible) {
            underline.setVisibility(visible ? VISIBLE : INVISIBLE);
        }

        private GradientDrawable nightTile(boolean selected) {
            if (!selected) return shape(Color.argb(regularStrength, 66, 69, 77), 13);
            GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xee3b3e46, 0xe625272d});
            surface.setCornerRadius(dp(13));
            surface.setStroke(dp(.7f), 0x996e737d);
            return surface;
        }
    }

    private static String shortMoney(long amount) {
        if (amount >= 100000) return String.format(Locale.US, "%.1fk", amount / 100000.0);
        return String.valueOf(Math.round(amount / 100.0));
    }

    private final class Pool extends View {
        private final boolean dark = ThemeColors.dark(context);
        private final float density = context.getResources().getDisplayMetrics().density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final Path crop = new Path();
        private final Path wallMask = new Path();
        private final Path fallbackPattern = new Path();
        private final Rect visibleBounds = new Rect();
        private final ViewTreeObserver.OnScrollChangedListener restartWhenVisible = () -> {
            if (getLocalVisibleRect(visibleBounds)) invalidate();
        };
        private final long origin = android.os.SystemClock.uptimeMillis();
        private final WeatherEffect weatherEffect = new WeatherEffect(density);
        private Shader caustics;
        private Shader reflectedWall;
        private Shader wash, glow, rim;
        private ValueAnimator wave;
        private float rippleX;
        private float rippleY;
        private float progress = 1;

        Pool() {
            super(context);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    caustics = new RuntimeShader(WATER_SHADER);
                } catch (IllegalArgumentException error) {
                    android.util.Log.w("CalendarPool", "Using compatibility water rendering", error);
                }
                if (!dark) {
                    try {
                        reflectedWall = new RuntimeShader(POOL_WALL_SHADER);
                    } catch (IllegalArgumentException error) {
                        android.util.Log.w("CalendarPool", "Using compatibility pool edge", error);
                    }
                }
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getViewTreeObserver().addOnScrollChangedListener(restartWhenVisible);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            if (width <= 0 || height <= 0) return;
            weatherEffect.resize(width, height);
            wash = new LinearGradient(0, 0, dark ? width * .68f : width * .27f, height,
                    dark ? new int[]{0xff272a32, 0xff21242b, 0xff191b20, 0xff121215}
                            : new int[]{0xff8aa7c1, 0xffacc4da, 0xffdbe8f3, 0xfff8fcff},
                    new float[]{0, .28f, .7f, 1}, Shader.TileMode.CLAMP);
            glow = new RadialGradient(width * .27f, height * .09f, width * .76f,
                    dark ? new int[]{0x175a6173, 0x005a6173} : new int[]{0x4affffff, 0x00ffffff},
                    null, Shader.TileMode.CLAMP);
            rim = new LinearGradient(0, 0, 0, height,
                    dark ? new int[]{0x70888c95, 0x7090949d, 0x597c8089, 0x617e8286}
                            : new int[]{0xffffffff, 0xf1edf7ff, 0xdad6e9ff, 0xffffffff}, null, Shader.TileMode.CLAMP);
            if (Build.VERSION.SDK_INT >= 33 && reflectedWall != null) {
                float corner = dp(42), inset = density * 15.5f;
                RuntimeShader wall = (RuntimeShader) reflectedWall;
                wall.setFloatUniform("resolution", width, height);
                wall.setFloatUniform("corner", corner);
                wall.setFloatUniform("density", density);
                wallMask.rewind();
                wallMask.setFillType(Path.FillType.EVEN_ODD);
                wallMask.addRoundRect(0, 0, width, height, corner, corner, Path.Direction.CW);
                if (width > inset * 2 && height > inset * 2) {
                    float insideCorner = Math.max(0f, corner - inset);
                    wallMask.addRoundRect(inset, inset, width - inset, height - inset,
                            insideCorner, insideCorner, Path.Direction.CW);
                }
            }
            fallbackPattern.rewind();
            for (int index = 0; index < 11; index++) {
                float y = (float) height * index / 10f;
                fallbackPattern.moveTo(0, y);
                fallbackPattern.cubicTo(width * .26f, y - height * .08f, width * .57f, y + height * .08f,
                        width, y - height * .1f);
            }
            for (int index = 0; index < 8; index++) {
                float x = (float) width * index / 7f;
                fallbackPattern.moveTo(x, 0);
                fallbackPattern.cubicTo(x - width * .13f, height * .26f, x + width * .18f, height * .73f,
                        x - width * .08f, height);
            }
        }

        @Override protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnScrollChangedListener(restartWhenVisible);
            if (wave != null) wave.cancel();
            super.onDetachedFromWindow();
        }

        void ripple(float x, float y) {
            if (wave != null) wave.cancel();
            rippleX = x;
            rippleY = y;
            wave = ValueAnimator.ofFloat(0, 1);
            wave.setDuration(670);
            wave.addUpdateListener(animator -> {
                progress = (float) animator.getAnimatedValue();
                invalidate();
            });
            wave.start();
        }

        void weather(WeatherStore.Condition condition, boolean daylight) {
            weatherEffect.weather(condition, daylight);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            if (width <= 0 || height <= 0) return;
            float radius = dp(42);
            bounds.set(0, 0, width, height);
            crop.rewind();
            crop.addRoundRect(bounds, radius, radius, Path.Direction.CW);
            int saved = canvas.save();
            canvas.clipPath(crop);
            paint.setColor(Color.WHITE);
            paint.setShader(wash);
            canvas.drawRect(bounds, paint);
            paint.setShader(glow);
            canvas.drawRect(bounds, paint);
            float elapsed = (android.os.SystemClock.uptimeMillis() - origin) / 1000f;
            boolean animatedWater = Build.VERSION.SDK_INT >= 33 && caustics != null && canvas.isHardwareAccelerated();
            if (animatedWater) {
                RuntimeShader shader = (RuntimeShader) caustics;
                shader.setFloatUniform("resolution", width, height);
                shader.setFloatUniform("phase", elapsed);
                shader.setFloatUniform("touch", rippleX, rippleY);
                shader.setFloatUniform("wave", progress);
                shader.setFloatUniform("strength", dark ? .10f : 1f);
                paint.setShader(caustics);
                canvas.drawRect(bounds, paint);
            } else {
                drawFallbackCaustics(canvas);
            }
            weatherEffect.draw(canvas, width, height, elapsed);
            if ((animatedWater || weatherEffect.isMoving()) && getWindowVisibility() == VISIBLE
                    && getLocalVisibleRect(visibleBounds)) postInvalidateDelayed(32);
            if (progress < 1) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(Color.argb(Math.round((1 - progress) * (dark ? 96 : 150)), 255, 255, 255));
                canvas.drawCircle(rippleX, rippleY, dp(4) + progress * width * .85f, paint);
                paint.setColor(Color.argb(Math.round((1 - progress) * 68), 118, 149, 187));
                canvas.drawCircle(rippleX, rippleY, dp(7) + progress * width * .81f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            canvas.restoreToCount(saved);
            if (animatedWater && reflectedWall != null) {
                paint.setColor(Color.WHITE);
                paint.setShader(reflectedWall);
                canvas.drawPath(wallMask, paint);
                paint.setShader(null);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(Color.WHITE);
            paint.setShader(rim);
            paint.setStrokeWidth(dp(dark ? 1.25f : 3.5f));
            float edgeInset = dp(dark ? 1.5f : 3);
            bounds.inset(edgeInset, edgeInset);
            canvas.drawRoundRect(bounds, radius, radius, paint);
            paint.setShader(null);
            paint.setColor(dark ? 0x4a6c707b : 0x99ffffff);
            paint.setStrokeWidth(dp(dark ? 1.15f : 2));
            float innerInset = dp(dark ? 5.8f : 4);
            bounds.inset(innerInset, innerInset);
            float innerRadius = radius - dp(dark ? 7 : 6);
            canvas.drawRoundRect(bounds, innerRadius, innerRadius, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawFallbackCaustics(Canvas canvas) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(dark ? 0x12777b86 : 0x78ffffff);
            canvas.drawPath(fallbackPattern, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private static final String WATER_SHADER = String.join("\n",
            "uniform float2 resolution;",
            "uniform float phase;",
            "uniform float2 touch;",
            "uniform float wave;",
            "uniform float strength;",
            "float2 seed(float2 p) {",
            "  return fract(sin(float2(dot(p,float2(127.1,311.7)),dot(p,float2(269.5,183.3))))*43758.5453);",
            "}",
            "half4 main(float2 px) {",
            "  float2 q=px/resolution.x;",
            "  float2 delta=(px-touch)/resolution.x;",
            "  float r=length(delta);",
            "  float distance=(r-wave*.92)*13.;",
            "  float ripple=sin((r-wave*.92)*55.)*exp(-distance*distance)*(1.-wave);",
            "  q+=delta/max(r,.025)*ripple*.022;",
            "  q+=float2(sin(q.y*12.+q.x*9.+phase*.83),sin(q.x*16.-q.y*7.+phase*.65))*.037;",
            "  q+=float2(sin(q.y*30.-q.x*12.-phase*.53),sin(q.x*31.+q.y*14.+phase*.49))*.014;",
            "  bool lightPool = strength > .5;",
            "  float floorDepth = clamp(px.y / resolution.y, 0., 1.);",
            "  if (lightPool) {",
            "    q.x = .5 + (q.x - .5) * mix(.96, 1.14, floorDepth);",
            "    q.y *= 1. + .18 * floorDepth;",
            "  }",
            "  q*=lightPool ? 10.5 : 9.1;",
            "  float2 cell=floor(q);",
            "  float2 uv=fract(q);",
            "  float best=7.;",
            "  float next=7.;",
            "  for (int iy=-1;iy<=1;iy++) {",
            "    for (int ix=-1;ix<=1;ix++) {",
            "      float2 n=float2(float(ix),float(iy));",
            "      float2 random=seed(cell+n);",
            "      float2 point=.5+.36*sin(phase*.61+6.2831*random);",
            "      float2 v=n+point-uv;",
            "      float d=dot(v,v);",
            "      if(d<best){next=best;best=d;}else{next=min(next,d);}",
            "    }",
            "  }",
            "  float gap=next-best;",
            "  if (lightPool) {",
            "    float deep = smoothstep(.16, .94, floorDepth);",
            "    float intensity = .84 + .16 * sin(q.x * 1.43 + q.y * .7 + phase * .62);",
            "    float line = exp(-gap * gap * 305.);",
            "    float halo = exp(-gap * gap * 39.);",
            "    float echoDistance = (gap - .092) * 16.;",
            "    float echo = exp(-echoDistance * echoDistance);",
            "    float focus = .46 + .54 * deep;",
            "    float brightness = min(.97, focus * intensity * ((.62 + .16 * deep) * line",
            "                           + (.23 + .08 * deep) * halo + (.025 + .09 * deep) * echo));",
            "    float troughDistance = (gap - .17) * 10.;",
            "    float trough = (.021 + .035 * deep) * exp(-troughDistance * troughDistance) * (1. - brightness);",
            "    half3 reflected = half3(.96, .995, 1.) * half(brightness)",
            "                    + half3(.45, .63, .77) * half(trough);",
            "    return half4(reflected, half(brightness + trough));",
            "  }",
            "  float core=exp(-gap*gap*230.);",
            "  float glow=exp(-gap*gap*27.);",
            "  float light=.73+.27*sin(q.x*1.43+q.y*.7+phase*.62);",
            "  float amount=(.57*core+.24*glow)*light*strength;",
            "  return half4(half3(.96,.99,1.)*half(amount),half(amount));",
            "}");

    private static final String POOL_WALL_SHADER = String.join("\n",
            "uniform float2 resolution;",
            "uniform float corner;",
            "uniform float density;",
            "half4 main(float2 px) {",
            "  float2 inset = abs(px - resolution * .5) - (resolution * .5 - corner);",
            "  float edge = max(0., corner - length(max(inset, 0.)) - min(max(inset.x, inset.y), 0.));",
            "  float band = edge / density;",
            "  float deep = smoothstep(.24, .96, px.y / resolution.y);",
            "  float lip = .90 * exp(-band / .88);",
            "  float edgeDistance = (band - 4.05) / mix(4.35, 7.55, deep);",
            "  float bevel = (.52 + .46 * deep) * exp(-edgeDistance * edgeDistance);",
            "  float shoulder = (.10 + .27 * deep) * exp(-band / 7.9);",
            "  float alpha = (1. - (1. - lip) * (1. - bevel) * (1. - shoulder))",
            "                * (1. - smoothstep(10., 15.5, band));",
            "  half3 reflected = mix(half3(.93, .982, 1.), half3(1.), half(deep));",
            "  return half4(reflected * half(alpha), half(alpha));",
            "}");

    private List<Ledger.Entry> inMonth(YearMonth month) {
        List<Ledger.Entry> result = new ArrayList<>();
        for (Ledger.Entry entry : entries) {
            if (entry.date.getYear() == month.getYear() && entry.date.getMonthValue() == month.getMonthValue()) result.add(entry);
        }
        return result;
    }

    private String accountName(long id) {
        if (id == Ledger.UNASSIGNED_ACCOUNT) return Ledger.UNASSIGNED_ACCOUNT_NAME;
        Ledger.Account account = accountsById.get(id);
        return account == null ? "账户" : account.name;
    }

    private Bitmap accountImage(long id) {
        if (!accountImages.containsKey(id)) accountImages.put(id, WalletArtwork.accountImage(context, accountsById.get(id)));
        return accountImages.get(id);
    }

    private String money(long cents) {
        return money(displayRates.convert(cents, "CNY", displayCurrency), displayCurrency);
    }

    private String money(BigDecimal cents) {
        return ThemeColors.mask(context, money(displayRates.displayCents(cents, displayCurrency), displayCurrency));
    }

    private static String money(long cents, String currency) {
        return ExchangeRates.format(cents, currency);
    }

    private String signedMoney(long cents) {
        return cents > 0 ? "+" + money(cents) : money(cents);
    }

    private int dp(float value) {
        return Math.round(value * REFERENCE_SCALE * context.getResources().getDisplayMetrics().density);
    }

    private static void setTextSize(TextView view, float size) {
        view.setTextSize(size * REFERENCE_SCALE);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(ThemeColors.mask(context, value));
        setTextSize(view, size);
        view.setTextColor(ThemeColors.text(context, color));
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(context, bold ? 600 : 400));
        return view;
    }

    private TextView centered(String value, float size, int color, boolean bold) {
        TextView view = text(value, size, color, bold);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private LinearLayout row() {
        LinearLayout result = new LinearLayout(context);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    private void add(LinearLayout parent, View child, int top, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    private void addPadded(LinearLayout parent, View child, int top, int height, int side) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        params.setMargins(dp(side), dp(top), dp(side), 0);
        parent.addView(child, params);
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(ThemeColors.surface(context, color));
        result.setCornerRadius(dp(radius));
        return result;
    }

    private GradientDrawable gradient(int[] colors, float radius) {
        GradientDrawable result = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        result.setCornerRadius(dp(radius));
        return result;
    }

    private RippleDrawable touch(Drawable background, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x1519191d), background, shape(Color.WHITE, radius));
    }

    private LinearLayout surface(int color, float radius, int inset) {
        LinearLayout card = column();
        card.setBackground(shape(color, radius));
        pad(card, inset, inset, inset, inset);
        return card;
    }

    private TextView pill(String label, int tint, int background, Runnable tapped) {
        TextView button = centered(label, 14, tint, true);
        pad(button, 13, 7, 13, 7);
        button.setBackground(touch(shape(background, 30), 30));
        if (tapped != null) button.setOnClickListener(view -> tapped.run());
        return button;
    }

}
