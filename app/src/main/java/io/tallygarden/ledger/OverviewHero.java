package io.tallygarden.ledger;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.ScrollView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Draws the layered receipt fan and its horizontal date selector in a shared
 * coordinate system. The host supplies the full-bleed overview background.
 */
final class OverviewHero extends View {
    static final int TOP_INTERACTION_INSET_DP = 32;
    private static final int CACHED_DAYS = 14;
    private static final float WIDTH = 1000f;
    private static final float HEIGHT = 915f;
    private static final float CENTER = WIDTH / 2f;
    private static final float TICKET_TOP = 27f;
    private static final float TICKET_BOTTOM = 655f;
    private static final float RULER_TOP = 755f;
    private static final float PERFORATION = 423f;
    private static final float DATE_STEP = 122f;
    private static final float DECK_STEP = WIDTH * .31f;
    private static final float DECK_FLING_SECONDS = .286f;
    private static final float MAX_DECK_FLING = 3f;
    private static final float MAX_SPARSE_REBOUND_DAYS = .08f;
    private static final long ORDINARY_REBOUND_DURATION_MS = 380L;
    private static final float PAPER_LEFT = 240f;
    private static final float PAPER_TOP = 0f;
    private static final float PAPER_WIDTH = 520f;
    private static final float PAPER_HEIGHT = 712f;
    private static final float DECK_PIVOT = TICKET_BOTTOM + 3;
    private static final float TICKET_HALF_WIDTH = 205f;
    private static final float[] CARD_ANGLES = {0, 2.76f, 6.8f, 8.8f, 10.8f, 13.2f, 15.6f, 17.8f, 20f, 22f, 24f};
    private static final float[] CARD_EXTRA_HALF_WIDTHS = {0, 0, 12.7f, 14.5f, 16.2f, 12.7f, 9.2f, 8.2f, 7f, 6f, 5f};
    private static final int INK = 0xff1d1b19;
    private static final int MUTED = 0xff696463;
    private static final int NEEDLE = 0xffe73d35;

    private static final DateTimeFormatter TICKET_DATE =
            DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA);
    private static final DashPathEffect TEAR_LINE = new DashPathEffect(new float[]{17, 13}, 0);
    private static final DashPathEffect EMPTY_BADGE_LINE = new DashPathEffect(new float[]{13, 12}, 0);
    private static final PathInterpolator DRAG_SETTLE = new PathInterpolator(.19f, .78f, .26f, 1f);
    private static final PathInterpolator DECK_SETTLE = new PathInterpolator(.16f, .14f, .40f, .91f);
    private static final TimeInterpolator SPARSE_DECK_SETTLE = sparseDeckInterpolator();

    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF paperBounds = new RectF(PAPER_LEFT, PAPER_TOP,
            PAPER_LEFT + PAPER_WIDTH, PAPER_TOP + PAPER_HEIGHT);
    private final Bitmap[] papers = new Bitmap[Paper.values().length];
    private int paperWidth;
    private final LruCache<String, TicketColors> badgeColors = new LruCache<>(64);
    private final TicketColors emptyColors;
    private final LruCache<Long, Receipt> receipts = new LruCache<>(CACHED_DAYS);
    private final Map<Long, List<Ledger.Entry>> entriesByDay = new HashMap<>();
    // Ruler ticks only need the index. Resolve amounts and merchant badges for dates near the deck.
    private final LruCache<Long, Day> summaries = new LruCache<Long, Day>(CACHED_DAYS) {
        @Override protected Day create(Long date) {
            List<Ledger.Entry> entries = entriesByDay.get(date);
            if (entries == null) return null;
            Day summary = new Day();
            for (Ledger.Entry entry : entries) summary.add(entry);
            return summary;
        }
    };
    private final Map<Long, List<Ledger.Occurrence>> upcoming = new HashMap<>();
    private final LruCache<Long, Badge> scheduledBadges = new LruCache<Long, Badge>(CACHED_DAYS) {
        @Override protected Badge create(Long day) {
            List<Ledger.Occurrence> due = upcoming.get(day);
            if (due == null) return null;
            Ledger.Rule first = due.get(0).rule;
            return new Badge(first.name, first.category, first.nativeCents > 0, first.service, null);
        }
    };
    private final List<Long> receiptDays = new ArrayList<>();
    private final CategoryCatalog categories;
    private final NumberFormat integerFormat = NumberFormat.getIntegerInstance(Locale.US);
    private final BiConsumer<OverviewHero, LocalDate> onDateChanged;
    private final int touchSlop;
    private final int topInteractionInset;
    private final long today = LocalDate.now().toEpochDay();
    private final boolean dark, hidden;
    private final Typeface regular, medium, semibold, number, fraction, rulerRegular, rulerSelected;
    private final ExchangeRates rates;
    private final String baseCurrency;
    private final CashDeck cash;
    private final int drawerClearance;
    private int cashTravel, cashExpansion;
    private ValueAnimator entrance, legendAnimator, cashSheen;
    private float entryProgress = 1, labelProgress, shineProgress;
    private boolean numericLegend, entered;
    private Consumer<LocalDate> onTicketClick;
    private Consumer<LocalDate> onDatePreview;

    private LocalDate selectedDate;
    private final Shader fanShadow;
    private float contentOpacity = 1f;
    private float datePosition;
    private ValueAnimator settle;
    private long settleTargetDay;
    private boolean settlingDeck;
    private ValueAnimator pressAnimator;
    private VelocityTracker velocity;
    private long lastHaptic;
    private int activePointer = MotionEvent.INVALID_POINTER_ID;
    private float downX;
    private float downY;
    private float downPosition;
    private float downDeckPosition;
    private long cancelTouchDay;
    private final JSONObject originalTransactions;
    private float ticketPress;
    private boolean dragging;
    private boolean rulerTouch;
    private boolean suppressTicketClick;
    private final Runnable showTicketPress = () -> animatePress(true);

    OverviewHero(Context context, int drawerClearance, LocalDate date, List<Ledger.Entry> entries, JSONObject originalTransactions,
            List<Ledger.Occurrence> projections, BiConsumer<OverviewHero, LocalDate> onDateChanged) {
        super(context);
        this.drawerClearance = drawerClearance;
        this.originalTransactions = originalTransactions;
        this.onDateChanged = onDateChanged;
        dark = ThemeColors.dark(context);
        emptyColors = new TicketColors(dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM, dark);
        hidden = ThemeColors.hidden(context);
        regular = ReferenceAssets.text(context, 400);
        medium = ReferenceAssets.text(context, 500);
        semibold = ReferenceAssets.text(context, 600);
        number = ReferenceAssets.numbers(context, 900);
        fraction = ReferenceAssets.numbers(context, 800);
        rulerRegular = ReferenceAssets.numbers(context, 600);
        rulerSelected = ReferenceAssets.numbers(context, 700);
        categories = new CategoryCatalog(context);
        rates = new ExchangeRates(context);
        baseCurrency = currentCurrency();
        cash = useCash() ? new CashDeck(context, baseCurrency, dark) : null;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        topInteractionInset = Math.round(TOP_INTERACTION_INSET_DP * getResources().getDisplayMetrics().density);
        for (Ledger.Entry entry : entries) {
            if (entry.transfer != 0) continue;
            entriesByDay.computeIfAbsent(entry.date.toEpochDay(), key -> new ArrayList<>(4)).add(entry);
        }
        for (Ledger.Occurrence occurrence : projections) {
            upcoming.computeIfAbsent(occurrence.date.toEpochDay(), key -> new ArrayList<>()).add(occurrence);
        }
        refreshReceiptDays();
        fanShadow = new RadialGradient(CENTER, 603, 435,
                new int[]{0x56362722, 0x27362722, 0x00362722},
                new float[]{0f, .57f, 1f}, Shader.TileMode.CLAMP);
        selectedDate = LocalDate.ofEpochDay(nearestDay(positionOf(date.toEpochDay())));
        datePosition = positionOf(selectedDate.toEpochDay());
        setClickable(true);
        setFocusable(true);
        updateAccessibility();
    }

    void setOnTicketClickListener(Consumer<LocalDate> listener) {
        onTicketClick = listener;
    }

    void setOnDatePreviewListener(Consumer<LocalDate> listener) {
        onDatePreview = listener;
    }

    LocalDate selectedDate() {
        return selectedDate;
    }

    private String currentCurrency() {
        String selected = ThemeColors.settings(getContext()).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        return rates.hasRate(selected) ? selected : "CNY";
    }

    private boolean useCash() {
        return !hidden && ThemeColors.settings(getContext()).getBoolean(ReplicaSettings.REAL_MONEY, false)
                && CashBreakdown.supports(baseCurrency);
    }

    boolean lightCashBackground() {
        return cash != null && !dark;
    }

    boolean showsCash() {
        return cash != null;
    }

    boolean canReuse(LocalDate date, LocalDate currentDay) {
        return today == currentDay.toEpochDay() && dark == ThemeColors.dark(getContext())
                && hidden == ThemeColors.hidden(getContext()) && settle == null
                && baseCurrency.equals(currentCurrency()) && (cash != null) == useCash()
                && selectedDate.equals(date) && datePosition == positionOf(date.toEpochDay());
    }

    private void refreshReceiptDays() {
        receiptDays.clear();
        receiptDays.addAll(entriesByDay.keySet());
        for (Long day : upcoming.keySet()) {
            if (!entriesByDay.containsKey(day)) receiptDays.add(day);
        }
        if (!entriesByDay.containsKey(today) && !upcoming.containsKey(today)) receiptDays.add(today);
        Collections.sort(receiptDays);
    }

    boolean hasEntriesOn(LocalDate day) {
        return entriesByDay.containsKey(day.toEpochDay());
    }

    Ledger.Occurrence upcomingOn(LocalDate day) {
        List<Ledger.Occurrence> schedule = upcoming.get(day.toEpochDay());
        return schedule == null ? null : schedule.get(0);
    }

    int[] backdropPalette(LocalDate day) {
        long id = day.toEpochDay();
        if (id != today && !entriesByDay.containsKey(id) && !upcoming.containsKey(id)) {
            long nearby = nearestDay(positionOf(id));
            if (Math.abs(nearby - id) > 1) {
                return lightCashBackground() ? CASH_IDLE
                        : dark ? PageBackdrop.DARK_OVERVIEW_IDLE : PageBackdrop.OVERVIEW_IDLE;
            }
            id = nearby;
        }
        TicketColors colors = colorsFor(id);
        return lightCashBackground() ? colors.lightCash : colors.backdrop;
    }

    private static final int[] CASH_IDLE = {0xfff8fafc, 0xffe8ebf0, 0xffdee3eb, 0xffd6dbe1};

    private TicketColors colorsFor(long day) {
        Day summary = summaries.get(day);
        Badge badge = summary == null ? scheduledBadges.get(day) : summary.featured.get(0).badge;
        if (badge == null) return emptyColors;
        TicketColors cached = badgeColors.get(badge.identity);
        if (cached != null) return cached;
        Bitmap icon = badge.icon();
        int accent = icon == null ? badge.color : ReferenceAssets.iconColor(icon, badge.color);
        TicketColors result = new TicketColors(OverviewPalette.backdrop(accent, dark), dark);
        badgeColors.put(badge.identity, result);
        return result;
    }

    private static final class TicketColors {
        final int[] backdrop, lightCash;
        final PorterDuffColorFilter front, back;

        TicketColors(int[] backdrop, boolean dark) {
            this.backdrop = backdrop;
            lightCash = new int[]{OverviewPalette.shade(backdrop[0], 243, 251),
                    OverviewPalette.shade(backdrop[1], 220, 240),
                    OverviewPalette.shade(backdrop[2], 205, 227),
                    OverviewPalette.shade(backdrop[3], 194, 221)};
            // Reuse the two neutral paper textures, including their shadow and perforations.
            front = new PorterDuffColorFilter(OverviewPalette.shade(backdrop[1], dark ? 209 : 240, 255),
                    PorterDuff.Mode.MULTIPLY);
            back = new PorterDuffColorFilter(OverviewPalette.shade(backdrop[1], dark ? 155 : 201, 255),
                    PorterDuff.Mode.MULTIPLY);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredWidth = getResources().getDisplayMetrics().widthPixels;
        int width = resolveSize(desiredWidth, widthMeasureSpec);
        int height = topInteractionInset + Math.round(width * HEIGHT / WIDTH);
        cashTravel = 0;
        if (cash != null && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int available = MeasureSpec.getSize(heightMeasureSpec) - drawerClearance;
            // Very short windows (landscape, split screen) need the full height for legibility.
            if (available >= Math.round(276 * getResources().getDisplayMetrics().density)) {
                cashTravel = OverviewDrawer.cashTravel(available, height);
                height = available;
            }
        }
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    int cashTravel() {
        return cashTravel;
    }

    void setDrawerScroll(int y) {
        int expansion = Math.max(0, cashTravel - y);
        if (cashExpansion == expansion) return;
        cashExpansion = expansion;
        invalidate();
    }

    float cashReveal() {
        return cashTravel == 0 ? 0f : (float) cashExpansion / cashTravel;
    }

    // The ruler keeps its hit area. Only the legend and caption use the reduced text scale.
    private float contentY(float y) {
        return (y - topInteractionInset - cashExpansion) * HEIGHT
                / Math.max(1, getHeight() - topInteractionInset - cashTravel);
    }

    // The deck is measured before the scroll layer. Leave an unpainted hit area over its
    // exposed part so ScrollView still arbitrates vertical swipes and cancels pending taps.
    View scrollSpace(ScrollView scroll) {
        View space = new View(getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                setMeasuredDimension(OverviewHero.this.getMeasuredWidth(), OverviewHero.this.getMeasuredHeight());
            }

            @Override public boolean onTouchEvent(MotionEvent event) {
                float offset = scroll.getScrollY() - scroll.getChildAt(0).getTranslationY();
                event.offsetLocation(0, -offset);
                try {
                    boolean wasDragging = dragging;
                    boolean handled = handleGesture(event);
                    if (dragging != wasDragging) scroll.requestDisallowInterceptTouchEvent(dragging);
                    return handled;
                } finally {
                    event.offsetLocation(0, offset);
                }
            }
        };
        space.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return space;
    }

    // Share only artwork, never a previous day's amounts or denomination counts.
    void inheritPapers(OverviewHero previous) {
        if (previous == null || previous.getContext() != getContext() || previous.dark != dark) return;
        if (cash != null) cash.inheritArtwork(previous.cash);
        if (getWidth() != 0 && getWidth() != previous.paperWidth) return;
        paperWidth = previous.paperWidth;
        System.arraycopy(previous.papers, 0, papers, 0, papers.length);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (width == paperWidth) return;
        java.util.Arrays.fill(papers, null);
        paperWidth = width;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (entered || !hasLegend()) return;
        entered = true;
        animateCashIn();
    }

    private void animateCashIn() {
        if (entrance != null) entrance.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            entryProgress = 1;
            invalidate();
            return;
        }
        entrance = ValueAnimator.ofFloat(0, 1);
        entrance.setDuration(525);
        entrance.setInterpolator(null);
        entrance.addUpdateListener(frame -> {
            entryProgress = (float) frame.getAnimatedValue();
            invalidate();
        });
        entrance.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getWidth() <= 0 || getHeight() <= topInteractionInset) return;
        int save = canvas.save();
        canvas.translate(0, topInteractionInset);
        float scaleY = (getHeight() - topInteractionInset - cashTravel) / HEIGHT;
        if (cash != null) {
            int pile = canvas.save();
            // Scale the artwork uniformly so coins stay round even on short phones.
            canvas.translate((getWidth() - WIDTH * scaleY) * .5f, 0);
            canvas.scale(scaleY, scaleY);
            drawCash(canvas, cashExpansion / scaleY, getWidth() / scaleY);
            canvas.restoreToCount(pile);
            canvas.translate(0, cashExpansion);
        }
        canvas.scale(getWidth() / WIDTH, scaleY);
        if (cash == null) drawDeck(canvas);
        drawRuler(canvas, dateAt(datePosition));
        canvas.restoreToCount(save);
    }

    private void drawCash(Canvas canvas, float extra, float viewport) {
        float center = deckPosition(datePosition);
        int left = Math.max(0, (int) Math.floor(center));
        int right = Math.min(receiptDays.size() - 1, (int) Math.ceil(center));
        for (int slot = left; slot <= right; slot++) {
            float offset = slot - center;
            if (Math.abs(offset) >= .99f) continue;
            CashDeck.Page page = receipt(receiptDays.get(slot)).cashPage;
            if (page != null) {
                cash.draw(canvas, page, offset, shineProgress, entryProgress, labelProgress, extra, cashReveal(), viewport);
            } else {
                // No money to depict. Keep the original empty-day action or exact sub-coin receipt.
                int save = canvas.save();
                canvas.translate(offset * 965, extra * .5f);
                canvas.rotate(offset * 9, CENTER, DECK_PIVOT);
                drawDeckCard(canvas, slot, 0);
                canvas.restoreToCount(save);
            }
        }
    }

    private void drawDeck(Canvas canvas) {
        float center = deckPosition(datePosition);
        int left = Math.max(0, (int) Math.ceil(center - 5));
        int right = Math.min(receiptDays.size() - 1, (int) Math.floor(center + 5));
        if (left < right) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(fanShadow);
            paint.setAlpha(255);
            int shadow = canvas.save();
            canvas.scale(1, .51f, CENTER, 603);
            canvas.drawCircle(CENTER, 603, 435, paint);
            canvas.restoreToCount(shadow);
            paint.setShader(null);
        }
        while (left <= right) {
            int slot = center - left >= right - center ? left++ : right--;
            drawDeckCard(canvas, slot, slot - center);
        }
    }

    private void drawDeckCard(Canvas canvas, int slot, float offset) {
        float distance = Math.abs(offset);
        float opacity = clamp01((5 - distance) * 1.35f);
        if (opacity == 0) return;
        float angle = Math.signum(offset) * fanProfile(CARD_ANGLES, distance);
        float widthScale = 1 + fanProfile(CARD_EXTRA_HALF_WIDTHS, distance) / TICKET_HALF_WIDTH;
        float rear = clamp01(distance);
        float follow = clamp01(1 - distance * 1.4f);
        float bottom = distance * 7;
        int save = canvas.save();
        canvas.rotate(angle, CENTER, DECK_PIVOT);
        canvas.translate(0, bottom + ticketPress * follow * 5);
        canvas.scale(widthScale - ticketPress * follow * .029f,
                1 - rear * .051f - ticketPress * follow * .029f, CENTER, DECK_PIVOT);

        float strength = 1 - smoothstep(distance * 1.57f);
        long day = receiptDays.get(slot);
        TicketColors colors = colorsFor(day);
        if (strength < .996f) {
            paint.setAlpha(Math.round(255 * opacity));
            paint.setColorFilter(colors.back);
            canvas.drawBitmap(paper(Paper.BACK), null, paperBounds, paint);
            paint.setColorFilter(null);
        }
        if (strength > 0) {
            Receipt receipt = receipt(day);
            paint.setAlpha(Math.round(255 * strength));
            paint.setColorFilter(colors.front);
            canvas.drawBitmap(paper(Paper.FRONT), null, paperBounds, paint);
            paint.setColorFilter(null);
            contentOpacity = strength;
            if (receipt.badge == null) drawEmptyBadge(canvas);
            else {
                paint.setAlpha(Math.round(255 * contentOpacity));
                canvas.drawBitmap(receipt.badge, CENTER - 150, 38, paint);
            }
            drawReceiptText(canvas, receipt);
            contentOpacity = 1;
        }
        canvas.restoreToCount(save);
    }

    private static float fanProfile(float[] values, float distance) {
        float step = distance * 2;
        int start = Math.min(values.length - 2, (int) step);
        return values[start] + (values[start + 1] - values[start]) * (step - start);
    }

    private Bitmap paper(Paper tone) {
        Bitmap image = papers[tone.ordinal()];
        if (image != null) return image;
        float resolution = Math.min(getWidth(), 1200) / WIDTH;
        image = Bitmap.createBitmap(Math.round(PAPER_WIDTH * resolution),
                Math.round(PAPER_HEIGHT * resolution), Bitmap.Config.ARGB_8888);
        Canvas surface = new Canvas(image);
        surface.scale(resolution, resolution);
        surface.translate(-PAPER_LEFT, -PAPER_TOP);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        int start = dark ? tone.darkTop : tone.top;
        int end = dark ? tone.darkBottom : tone.bottom;
        ink.setShader(new LinearGradient(295, TICKET_TOP, 705, TICKET_BOTTOM, start, end, Shader.TileMode.CLAMP));
        boolean front = tone == Paper.FRONT;
        Path outline = receiptPath(295, TICKET_TOP, 705, TICKET_BOTTOM, 73, PERFORATION, 22);
        ink.setShadowLayer(front ? 18 : 11, 1, front ? 13 : 8, dark ? 0x70201613 : 0x602b221e);
        surface.drawPath(outline, ink);
        if (!front) {
            ink.setShader(null);
            ink.clearShadowLayer();
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.25f);
            ink.setColor(dark ? 0x24544e57 : 0x45fffdf7);
            surface.drawPath(outline, ink);
        }
        papers[tone.ordinal()] = image;
        return image;
    }

    private void drawEmptyBadge(Canvas canvas) {
        paint.setStrokeWidth(5.2f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        ink(0xff909094);
        paint.setPathEffect(EMPTY_BADGE_LINE);
        canvas.drawRoundRect(CENTER - 79, 83, CENTER + 79, 240, 41, 41, paint);
        paint.setPathEffect(null);
        paint.setStrokeWidth(6.3f);
        ink(0xff646469);
        canvas.drawLine(CENTER - 22, 161, CENTER + 22, 161, paint);
        canvas.drawLine(CENTER, 139, CENTER, 183, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawReceiptText(Canvas canvas, Receipt receipt) {
        setText(42, receipt.empty || receipt.pending ? medium : semibold, INK);
        drawTrackedTitle(canvas, receipt);
        setText(34, regular, MUTED);
        drawCondensed(canvas, receipt.date, CENTER, 371, 344);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(dark ? 0xff595452 : 0xffcbc5c1);
        paint.setAlpha(Math.round(255 * contentOpacity));
        paint.setPathEffect(TEAR_LINE);
        canvas.drawLine(337, PERFORATION, 666, PERFORATION, paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);

        drawAmount(canvas, receipt);
        if (!receipt.caption.isEmpty()) {
            setText(34, regular, MUTED);
            drawCondensed(canvas, receipt.caption, CENTER, 594, 343);
        }
    }

    private void drawAmount(Canvas canvas, Receipt receipt) {
        int color = receipt.empty ? 0xff909094 : INK;
        float baseline = receipt.pending && receipt.caption.isEmpty() ? 565f : 538f;
        if (hidden) {
            setText(65, number, color);
            canvas.drawText("••••", CENTER, baseline, paint);
            return;
        }
        String symbol = ExchangeRates.symbol(baseCurrency);
        setText(43, fraction, color);
        float symbolWidth = paint.measureText(symbol);
        setText(76, number, color);
        float integerWidth = paint.measureText(receipt.integer);
        setText(43, fraction, color);
        float decimalWidth = paint.measureText(receipt.decimal);
        float width = symbolWidth + integerWidth + decimalWidth;
        int save = canvas.save();
        canvas.scale(Math.min(1, 329 / width), 1, CENTER, baseline);
        paint.setTextAlign(Paint.Align.LEFT);
        float left = CENTER - width / 2;
        canvas.drawText(symbol, left, baseline, paint);
        paint.setTypeface(number);
        paint.setTextSize(76);
        canvas.drawText(receipt.integer, left + symbolWidth, baseline, paint);
        paint.setTypeface(fraction);
        paint.setTextSize(43);
        canvas.drawText(receipt.decimal, left + symbolWidth + integerWidth, baseline, paint);
        canvas.restoreToCount(save);
    }

    private void drawRuler(Canvas canvas, long day) {
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.ROUND);
        long first = (day - today) * 5 - 24;
        long last = (day - today) * 5 + 24;
        for (long tick = first; tick <= last; tick++) {
            float x = CENTER + (tick / 5f - datePosition) * DATE_STEP;
            if (x < 5 || x > WIDTH - 5) continue;
            float opacity = edgeOpacity(x);
            boolean major = tick % 5 == 0;
            paint.setStrokeWidth(major ? 5.3f : 3.3f);
            paint.setColor(rulerColor((major ? .92f : .44f) * opacity));
            canvas.drawLine(x, RULER_TOP, x, RULER_TOP + (major ? 48 : 24), paint);
        }

        paint.setStrokeWidth(7.7f);
        paint.setColor(NEEDLE);
        canvas.drawLine(CENTER, cash == null ? TICKET_BOTTOM + 8 : 725, CENTER, RULER_TOP + 58, paint);

        for (long date = day - 5; date <= day + 5; date++) {
            float x = CENTER + (positionOf(date) - datePosition) * DATE_STEP;
            if (x < -29 || x > WIDTH + 29) continue;
            float opacity = edgeOpacity(x);
            boolean selected = date == day;
            LocalDate labelDate = LocalDate.ofEpochDay(date);
            String caption = labelDate.getDayOfMonth() == 1
                    ? labelDate.getMonthValue() + "月"
                    : Integer.toString(labelDate.getDayOfMonth());
            Typeface rulerTypeface = labelDate.getDayOfMonth() == 1 ? regular
                    : (selected ? rulerSelected : rulerRegular);
            setText(43 - 5 * cashReveal(), rulerTypeface, rulerColor((selected ? 1 : .93f) * opacity));
            canvas.drawText(caption, x, 868, paint);
            if (date == today) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3.5f);
                canvas.drawCircle(x, 895, 9.1f, paint);
                paint.setStyle(Paint.Style.FILL);
            } else if (entriesByDay.containsKey(date)) {
                paint.setColor(rulerColor(.86f * opacity));
                canvas.drawCircle(x, 895, 6.2f, paint);
            } else if (upcoming.containsKey(date)) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                canvas.drawCircle(x, 895, 6.5f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    private static float edgeOpacity(float x) {
        return Math.max(.12f, Math.min(1, Math.min(x, WIDTH - x) / 285f));
    }

    private static float clamp01(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private static float smoothstep(float value) {
        float t = clamp01(value);
        return t * t * (3 - 2 * t);
    }

    private int rulerColor(float opacity) {
        return lightCashBackground() ? Color.argb(Math.round(255 * opacity), 54, 62, 76)
                : Color.argb(Math.round(255 * opacity), 255, 248, 238);
    }

    private Receipt receipt(long day) {
        Receipt cached = receipts.get(day);
        if (cached != null) return cached;
        Day summary = summaries.get(day);
        List<Ledger.Occurrence> due = upcoming.get(day);
        LocalDate date = LocalDate.ofEpochDay(day);
        Receipt receipt;
        if (summary != null) {
            int count = summary.visibleCount();
            String merchant = summary.merchant();
            String title = count == 1 ? merchant : merchant + " 等 " + count + " 笔";
            boolean income = cash != null && summary.totals.expenses == 0;
            long amount = rates.displayCents(income ? summary.totals.income : summary.totals.expense, baseCurrency);
            String caption = count > 1 && cash == null ? count + " 笔" : "";
            CashDeck.Page alternate = null;
            if (!income && summary.totals.income.signum() > 0) {
                long earned = hidden ? 0 : rates.displayCents(summary.totals.income, baseCurrency);
                caption = hidden ? "收入 ••••" : "收入 +" + ExchangeRates.format(earned, baseCurrency);
                if (cash != null && amount > 0 && earned > 0) {
                    int incomes = summary.totals.count - summary.totals.expenses;
                    CashDeck.Page page = cash.new Page(earned, integerFormat.format(earned / 100), decimals(earned),
                            "收入", "共 " + incomes + " 笔", "⇄   支出 " + ExchangeRates.format(amount, baseCurrency));
                    if (page.hasCash()) alternate = page;
                }
            }
            receipt = new Receipt(title, date.format(TICKET_DATE), amount, caption, summary.badges(),
                    false, income, alternate);
        } else if (due != null) {
            Ledger.Rule first = due.get(0).rule;
            String title = first.name + (due.size() > 1 ? " 等 " + due.size() + " 笔" : "");
            BigDecimal amount = BigDecimal.ZERO;
            for (Ledger.Occurrence occurrence : due) {
                Ledger.Rule rule = occurrence.rule;
                amount = amount.add(rates.exactCny(rule.nativeCents, rule.currency, rule.cents).abs());
            }
            String caption = due.size() == 1 && !first.currency.equals(baseCurrency)
                    ? (hidden ? "••••" : ExchangeRates.format(Math.abs(first.nativeCents), first.currency)) : "";
            receipt = new Receipt(title, date.format(TICKET_DATE) + " · 待扣", rates.displayCents(amount, baseCurrency), caption,
                    Collections.singletonList(scheduledBadges.get(day)), true, false, null);
        } else {
            receipt = new Receipt("今天还没记账", date.format(TICKET_DATE), 0, "点一下，记一笔", null, false, false, null);
        }
        receipts.put(day, receipt);
        return receipt;
    }

    private static String decimals(long amount) {
        long remainder = amount % 100;
        return (remainder < 10 ? ".0" : ".") + remainder;
    }

    private void setText(float size, Typeface typeface, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(size);
        paint.setTypeface(typeface);
        ink(color);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    private void ink(int color) {
        paint.setColor(ThemeColors.text(dark, color));
        paint.setAlpha(Math.round(paint.getAlpha() * contentOpacity));
    }

    private void drawCondensed(Canvas canvas, String text, float x, float baseline, float width) {
        float measured = paint.measureText(text);
        int save = canvas.save();
        canvas.scale(Math.min(1, width / measured), 1, x, baseline);
        canvas.drawText(text, x, baseline, paint);
        canvas.restoreToCount(save);
    }

    private void drawTrackedTitle(Canvas canvas, Receipt receipt) {
        // The deck uses a fixed drawing coordinate system. Measure each cached title once
        // with the active typeface, even when the card rotates or scales during a swipe.
        if (receipt.titleLayout == null) receipt.titleLayout = new TitleLayout(receipt.title, receipt.pending, paint);
        TitleLayout title = receipt.titleLayout;
        int save = canvas.save();
        canvas.scale(title.scale, 1, CENTER, 315);
        paint.setTextAlign(Paint.Align.LEFT);
        for (int start = 0; start < title.text.length();) {
            int end = start + Character.charCount(title.text.codePointAt(start));
            canvas.drawText(title.text, start, end, title.left[start], 315, paint);
            start = end;
        }
        canvas.restoreToCount(save);
    }

    private static final class TitleLayout {
        final String text;
        final float scale;
        final float[] left;

        TitleLayout(String title, boolean pending, TextPaint paint) {
            float tracking = pending ? 1f : 2.4f;
            text = TextUtils.ellipsize(title, paint, pending ? 382f : 343f, TextUtils.TruncateAt.END).toString();
            float width = paint.measureText(text) + (text.codePointCount(0, text.length()) - 1) * tracking;
            scale = width > 0 ? Math.min(1, (pending ? 356f : 345f) / width) : 1;
            left = new float[text.length()];
            float x = CENTER - width / 2;
            for (int start = 0; start < text.length();) {
                int end = start + Character.charCount(text.codePointAt(start));
                left[start] = x;
                x += paint.measureText(text, start, end) + tracking;
                start = end;
            }
        }
    }

    private static Path receiptPath(float left, float top, float right, float bottom, float corner,
            float notch, float radius) {
        Path path = new Path();
        path.moveTo(left + corner, top);
        path.lineTo(right - corner, top);
        path.arcTo(right - corner * 2, top, right, top + corner * 2, -90, 90, false);
        path.lineTo(right, notch - radius);
        path.arcTo(right - radius, notch - radius, right + radius, notch + radius, -90, -180, false);
        path.lineTo(right, bottom - corner);
        path.arcTo(right - corner * 2, bottom - corner * 2, right, bottom, 0, 90, false);
        path.lineTo(left + corner, bottom);
        path.arcTo(left, bottom - corner * 2, left + corner * 2, bottom, 90, 90, false);
        path.lineTo(left, notch + radius);
        path.arcTo(left - radius, notch - radius, left + radius, notch + radius, 90, -180, false);
        path.lineTo(left, top + corner);
        path.arcTo(left, top, left + corner * 2, top + corner * 2, 180, 90, false);
        path.close();
        return path;
    }

    private Bitmap renderMerchant(List<Badge> badges) {
        Bitmap bitmap = Bitmap.createBitmap(296, 272, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (badges.size() > 2) {
            int back = canvas.save();
            canvas.rotate(-25, 133, 126);
            drawBadgeTile(canvas, ink, 48, 22, 157, badges.get(2));
            canvas.restoreToCount(back);
        }
        if (badges.size() > 1) {
            int middle = canvas.save();
            canvas.rotate(-13, 138, 124);
            drawBadgeTile(canvas, ink, 58, 29, 153, badges.get(1));
            canvas.restoreToCount(middle);
        }
        drawBadgeTile(canvas, ink, 69, 41, 163, badges.get(0));
        return bitmap;
    }

    private void drawBadgeTile(Canvas canvas, Paint ink, float left, float top, float size, Badge badge) {
        float right = left + size;
        float bottom = top + size;
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(dark ? 0xff3a3638 : 0xfffffdfb);
        ink.setShadowLayer(18, 0, 12, 0x51402a1d);
        canvas.drawRoundRect(left, top, right, bottom, 46, 46, ink);
        ink.clearShadowLayer();

        RectF inside = new RectF(left + 11, top + 11, right - 11, bottom - 11);
        Bitmap brand = badge.icon();
        if (brand != null) {
            int save = canvas.save();
            Path clip = new Path();
            clip.addRoundRect(inside, 32, 32, Path.Direction.CW);
            canvas.clipPath(clip);
            ink.setAlpha(255);
            canvas.drawBitmap(brand, null, inside, ink);
            canvas.restoreToCount(save);
            return;
        }

        ink.setColor(badge.background);
        canvas.drawRoundRect(inside, 32, 32, ink);
        float glyphSize = inside.width() * .74f;
        TransactionEditor.drawGlyph(canvas, badge.glyph, ink, badge.color,
                inside.centerX() - glyphSize * .5f, inside.centerY() - glyphSize * .5f, glyphSize);
    }

    // Direct touches on the background (for example above a pinned panel) aren't card taps.
    @Override public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    private boolean handleGesture(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float area = contentY(event.getY());
                if (area > HEIGHT - 4) return false;
                cancelTouchDay = settle == null ? selectedDate.toEpochDay() : nearestDay(datePosition);
                rulerTouch = area >= RULER_TOP - 20;
                suppressTicketClick = !rulerTouch && settle != null && settlingDeck
                        && Math.abs(positionOf(settleTargetDay) - datePosition) > MAX_SPARSE_REBOUND_DAYS;
                if (!suppressTicketClick) cancelSettle();
                activePointer = event.getPointerId(0);
                downX = event.getX();
                downY = event.getY();
                downPosition = datePosition;
                downDeckPosition = deckPosition(datePosition);
                dragging = false;
                if (!rulerTouch && !suppressTicketClick) {
                    if (hasLegend()) {
                        if (CashDeck.labelY(area, cashReveal()) < 416) shineCash();
                    }
                    else postDelayed(showTicketPress, ViewConfiguration.getTapTimeout());
                }
                velocity = VelocityTracker.obtain();
                velocity.addMovement(event);
                return true;
            case MotionEvent.ACTION_MOVE:
                int pointer = event.findPointerIndex(activePointer);
                if (pointer < 0) return false;
                float dx = event.getX(pointer) - downX;
                float dy = event.getY(pointer) - downY;
                if (velocity != null) velocity.addMovement(event);
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    if (suppressTicketClick) {
                        downPosition = datePosition;
                        downDeckPosition = deckPosition(datePosition);
                        cancelSettle();
                    }
                    dragging = true;
                    stopShine();
                    animatePress(false);
                }
                if (dragging) {
                    moveToDragPosition(dx);
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == activePointer) {
                    releaseTouch();
                    animateTo(nearestDay(datePosition));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (activePointer == MotionEvent.INVALID_POINTER_ID) return false;
                boolean completedDrag = dragging;
                boolean releasedDeck = completedDrag && !rulerTouch;
                boolean blockedClick = suppressTicketClick;
                float travel = event.getX() - downX;
                if (completedDrag) moveToDragPosition(travel);
                long destination = completedDrag ? settleDay(event, travel) : selectedDate.toEpochDay();
                releaseTouch();
                if (completedDrag) {
                    animateTo(destination, releasedDeck);
                } else if (Math.abs(event.getY() - downY) <= touchSlop
                        && Math.abs(event.getX() - downX) <= touchSlop) {
                    if (rulerTouch) {
                        float baseX = event.getX() * WIDTH / getWidth();
                        animateTo(nearestDay(datePosition + (baseX - CENTER) / DATE_STEP));
                    } else if (!blockedClick && !handleCashTap()) {
                        performClick();
                    }
                } else {
                    animateTo(nearestDay(datePosition));
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (activePointer == MotionEvent.INVALID_POINTER_ID) return false;
                stopShine();
                releaseTouch();
                if (cancelTouchDay != selectedDate.toEpochDay() || datePosition != positionOf(cancelTouchDay)) {
                    animateTo(cancelTouchDay);
                }
                return true;
            default:
                return activePointer != MotionEvent.INVALID_POINTER_ID;
        }
    }

    private void moveToDragPosition(float travel) {
        float position = rulerTouch ? downPosition - travel * rulerDaysPerPixel()
                : datePositionAtDeck(downDeckPosition - travel * cardsPerPixel());
        moveRuler(resistBounds(position), true);
    }

    private boolean hasLegend() {
        return cash != null && receipt(nearestDay(datePosition)).cashPage != null;
    }

    private boolean handleCashTap() {
        if (!hasLegend()) return false;
        float y = CashDeck.labelY(contentY(downY), cashReveal());
        if (y >= 416 && y < 535) {
            toggleLegend();
            return true;
        }
        return y >= 642 && toggleFlow();
    }

    private boolean toggleFlow() {
        if (cash == null) return false;
        long day = nearestDay(datePosition);
        Receipt r = receipt(day);
        if (r.alternate == null) return false;
        cancelSettle();
        CashDeck.Page current = r.cashPage;
        r.cashPage = r.alternate;
        r.alternate = current;
        commitDate(day);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        animateCashIn();
        return true;
    }

    private void toggleLegend() {
        cancelSettle();
        commitDate(nearestDay(datePosition));
        numericLegend = !numericLegend;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (legendAnimator != null) legendAnimator.cancel();
        float target = numericLegend ? 1 : 0;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            labelProgress = target;
            invalidate();
            return;
        }
        legendAnimator = ValueAnimator.ofFloat(labelProgress, target);
        legendAnimator.setDuration(195);
        legendAnimator.addUpdateListener(frame -> {
            labelProgress = (float) frame.getAnimatedValue();
            invalidate();
        });
        legendAnimator.start();
    }

    private void shineCash() {
        stopShine();
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        cashSheen = ValueAnimator.ofFloat(0, 1);
        cashSheen.setDuration(510);
        cashSheen.setInterpolator(null);
        cashSheen.addUpdateListener(frame -> {
            shineProgress = (float) frame.getAnimatedValue();
            invalidate();
        });
        cashSheen.start();
    }

    private void stopShine() {
        if (cashSheen == null) return;
        cashSheen.cancel();
        cashSheen = null;
        shineProgress = 0;
        invalidate();
    }

    private void animatePress(boolean pressed) {
        if (!pressed) removeCallbacks(showTicketPress);
        float target = pressed ? 1f : 0f;
        if (pressAnimator != null) pressAnimator.cancel();
        if (ticketPress == target) return;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            ticketPress = target;
            invalidate();
            return;
        }
        pressAnimator = ValueAnimator.ofFloat(ticketPress, target);
        pressAnimator.setDuration(pressed ? 95 : 175);
        pressAnimator.setInterpolator(DRAG_SETTLE);
        pressAnimator.addUpdateListener(frame -> {
            ticketPress = (float) frame.getAnimatedValue();
            invalidate();
        });
        pressAnimator.start();
    }

    private void releaseTouch() {
        activePointer = MotionEvent.INVALID_POINTER_ID;
        dragging = false;
        suppressTicketClick = false;
        animatePress(false);
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
    }

    private long settleDay(MotionEvent event, float travel) {
        float speed = 0;
        if (velocity != null) {
            velocity.addMovement(event);
            velocity.computeCurrentVelocity(1000);
            speed = velocity.getXVelocity(activePointer);
            if (Math.abs(speed) < getResources().getDisplayMetrics().density * 118) speed = 0;
        }
        if (rulerTouch) {
            float drift = -speed * rulerDaysPerPixel() * .19f;
            return nearestDay(datePosition + Math.max(-12, Math.min(12, drift)));
        }
        if (cash != null) {
            // An ordinary flick advances one day. Reserve multi-day travel for a deliberate long drag.
            float drag = travel * cardsPerPixel();
            float projected = drag + Math.max(-.78f, Math.min(.78f, speed * cardsPerPixel() * .15f));
            float limit = Math.max(1, Math.round(Math.abs(drag)));
            return dayAtDeck(downDeckPosition - Math.max(-limit, Math.min(limit, projected)));
        }
        float drift = Math.max(-MAX_DECK_FLING,
                Math.min(MAX_DECK_FLING, speed * cardsPerPixel() * DECK_FLING_SECONDS));
        return dayAtDeck(downDeckPosition - travel * cardsPerPixel() - drift);
    }

    private float rulerDaysPerPixel() {
        return WIDTH / (DATE_STEP * getWidth());
    }

    private float cardsPerPixel() {
        return WIDTH / ((cash == null ? DECK_STEP : 540f) * getWidth());
    }

    private float resistBounds(float position) {
        float min = positionOf(receiptDays.get(0));
        float max = positionOf(receiptDays.get(receiptDays.size() - 1));
        float edge = Math.max(min, Math.min(max, position));
        float overscroll = position - edge;
        return edge + 2.2f * overscroll / (2.2f + Math.abs(overscroll));
    }

    private float positionOf(long day) {
        return day - today;
    }

    private long dateAt(float position) {
        return today + Math.round(position);
    }

    private float deckPosition(float position) {
        int match = Collections.binarySearch(receiptDays, today + (long) Math.floor(position));
        if (match >= 0 && positionOf(receiptDays.get(match)) == position) return match;
        int upper = match < 0 ? -match - 1 : match + 1;
        if (upper == 0) return Math.max(-.32f, (position - positionOf(receiptDays.get(0))) * .15f);
        if (upper == receiptDays.size()) {
            float edge = positionOf(receiptDays.get(upper - 1));
            return upper - 1 + Math.min(.32f, (position - edge) * .15f);
        }
        float from = positionOf(receiptDays.get(upper - 1));
        float to = positionOf(receiptDays.get(upper));
        return upper - 1 + (position - from) / (to - from);
    }

    private float datePositionAtDeck(float position) {
        int last = receiptDays.size() - 1;
        if (position <= 0) return positionOf(receiptDays.get(0)) + position;
        if (position >= last) return positionOf(receiptDays.get(last)) + position - last;
        int left = (int) position;
        float from = positionOf(receiptDays.get(left));
        float to = positionOf(receiptDays.get(left + 1));
        return from + (to - from) * (position - left);
    }

    private long nearestDay(float position) {
        return dayAtDeck(deckPosition(position));
    }

    private long dayAtDeck(float position) {
        int slot = Math.round(position);
        return receiptDays.get(Math.max(0, Math.min(receiptDays.size() - 1, slot)));
    }

    private void moveRuler(float position, boolean haptic) {
        long day = dateAt(position);
        boolean changed = day != dateAt(datePosition);
        datePosition = position;
        if (haptic && changed) {
            long now = SystemClock.uptimeMillis();
            if (now - lastHaptic >= 68L) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                lastHaptic = now;
            }
        }
        if (changed && onDatePreview != null) onDatePreview.accept(LocalDate.ofEpochDay(day));
        invalidate();
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (onTicketClick == null) return false;
        long day = nearestDay(datePosition);
        cancelSettle();
        commitDate(day);
        onTicketClick.accept(LocalDate.ofEpochDay(day));
        return true;
    }

    private void animateTo(long date) {
        animateTo(date, false);
    }

    private void animateTo(long date, boolean releasedDeck) {
        cancelSettle();
        float target = positionOf(date);
        if (Math.abs(datePosition - target) < .002f || !ValueAnimator.areAnimatorsEnabled()) {
            commitDate(date);
            return;
        }
        float deckStart = deckPosition(datePosition);
        float deckTarget = deckPosition(target);
        boolean deckMotion = releasedDeck && deckStart >= 0 && deckStart <= receiptDays.size() - 1;
        boolean sparseLanding = cash == null && deckMotion && crossesSparseLanding(deckStart, Math.round(deckTarget));
        boolean settleInDeck = deckMotion && !sparseLanding;
        float from = settleInDeck ? deckStart : datePosition;
        float to = settleInDeck ? deckTarget : target;
        float remaining = Math.abs(datePosition - target);
        long duration = sparseLanding ? 1120L : releasedDeck
                ? Math.min(550L, 498L + Math.round(remaining * 28))
                : Math.min(530L, 168L + Math.round(remaining * 33));
        TimeInterpolator interpolation = sparseLanding ? SPARSE_DECK_SETTLE : releasedDeck ? DECK_SETTLE : DRAG_SETTLE;
        float remainingCards = Math.abs(deckStart - deckTarget);
        if (cash != null && releasedDeck) {
            duration = 270L + Math.round(Math.min(1, remainingCards) * 145);
            interpolation = DRAG_SETTLE;
        } else if (settleInDeck && remainingCards > 1.35f && remainingCards < MAX_DECK_FLING) {
            long approach = duration + Math.min(120L, Math.round((remainingCards - 1.35f) * 100));
            float reboundDays = Math.min(.022f, (remainingCards - 1.35f) * .019f);
            long reboundDuration = reboundDays >= .005f ? ORDINARY_REBOUND_DURATION_MS : 0L;
            float halfCard = Math.copySign(.5f, deckTarget - deckStart);
            float daysPerCard = 2f * Math.abs(datePositionAtDeck(deckTarget + halfCard) - target);
            float rebound = reboundDays / (daysPerCard * remainingCards);
            interpolation = ordinaryDeckInterpolator(duration, approach, reboundDuration, rebound);
            duration = approach + reboundDuration;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        settle = animator;
        settleTargetDay = date;
        settlingDeck = releasedDeck;
        animator.setDuration(duration);
        animator.setInterpolator(interpolation);
        animator.addUpdateListener(value -> {
            float frame = (float) value.getAnimatedValue();
            if (sparseLanding && (frame - target) * (from - target) < 0) {
                frame = target + Math.max(-MAX_SPARSE_REBOUND_DAYS, Math.min(MAX_SPARSE_REBOUND_DAYS, frame - target));
            }
            moveRuler(settleInDeck ? datePositionAtDeck(frame) : frame, true);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (settle != animation) return;
                settle = null;
                commitDate(date);
            }
        });
        animator.start();
    }

    private boolean crossesSparseLanding(float start, int target) {
        if (Math.abs(start - target) <= 1f) return false;
        int neighbor = target + (start > target ? 1 : -1);
        return Math.abs(receiptDays.get(neighbor) - receiptDays.get(target)) >= 4;
    }

    private static TimeInterpolator ordinaryDeckInterpolator(long baseDuration, long approach,
            long reboundDuration, float rebound) {
        float startOfTail = baseDuration * .8f;
        long extension = approach - baseDuration;
        return progress -> {
            float elapsed = progress * (approach + reboundDuration);
            if (elapsed < approach) {
                float tail = (elapsed - startOfTail) / (approach - startOfTail);
                return DECK_SETTLE.getInterpolation((elapsed - extension * smoothstep(tail)) / baseDuration);
            }
            float time = clamp01((elapsed - approach) / Math.max(1, reboundDuration));
            float weight = 4 * time * (1 - time);
            return 1 + rebound * weight * weight;
        };
    }

    private static TimeInterpolator sparseDeckInterpolator() {
        // Ease through the dates first, then allow a small rebound around the selected tick.
        Path path = new Path();
        path.moveTo(0, 0);
        path.cubicTo(.298f, .244f, .062f, .848f, .57f, 1f);
        path.cubicTo(.589f, 1.0027f, .624f, 1.0051f, .65f, 1.0051f);
        path.cubicTo(.76f, 1.0051f, .89f, 1.0015f, 1f, 1f);
        PathInterpolator settle = new PathInterpolator(path);
        return progress -> {
            float middle = clamp01((progress - .145f) / .26f);
            float weight = 4f * middle * (1f - middle);
            return settle.getInterpolation(progress - .028f * weight * weight);
        };
    }

    private void cancelSettle() {
        if (settle == null) return;
        ValueAnimator animator = settle;
        settle = null;
        animator.cancel();
    }

    private void commitDate(long date) {
        boolean previewChanged = dateAt(datePosition) != date;
        datePosition = positionOf(date);
        LocalDate target = LocalDate.ofEpochDay(date);
        boolean changed = !target.equals(selectedDate);
        selectedDate = target;
        updateAccessibility();
        invalidate();
        if (changed) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        if ((changed || previewChanged) && onDateChanged != null) onDateChanged.accept(this, target);
    }

    private void updateAccessibility() {
        Day summary = summaries.get(selectedDate.toEpochDay());
        Ledger.Occurrence scheduled = upcomingOn(selectedDate);
        String body = summary != null ? summary.visibleCount() + " 笔流水"
                : scheduled != null ? scheduled.rule.name + " 待扣" : "没有流水，记一笔";
        if (cash != null) {
            Receipt selected = receipt(selectedDate.toEpochDay());
            if (selected.cashPage != null) body = selected.cashPage.description;
            else if (!selected.empty) body += "，" + ExchangeRates.symbol(baseCurrency) + selected.integer + selected.decimal;
        }
        setContentDescription(selectedDate.format(TICKET_DATE) + "，" + body);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node) {
        super.onInitializeAccessibilityNodeInfo(node);
        node.setScrollable(true);
        node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (hasLegend()) {
            if (receipt(nearestDay(datePosition)).alternate != null) {
                node.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.cash_switch_flow, "切换收入和支出"));
            }
            node.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    numericLegend ? AccessibilityNodeInfo.ACTION_COLLAPSE : AccessibilityNodeInfo.ACTION_EXPAND,
                    numericLegend ? "显示钱币缩略图" : "显示文字面额"));
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == R.id.cash_switch_flow) return toggleFlow();
        if (action == (numericLegend ? AccessibilityNodeInfo.ACTION_COLLAPSE : AccessibilityNodeInfo.ACTION_EXPAND)
                && hasLegend()) {
            toggleLegend();
            return true;
        }
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            return advance(-1);
        }
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
            return advance(1);
        }
        return super.performAccessibilityAction(action, arguments);
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return advance(key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
        }
        return super.onKeyDown(key, event);
    }

    private boolean advance(int direction) {
        int slot = (int) Math.floor(deckPosition(datePosition) + .5f) + direction;
        if (slot < 0 || slot >= receiptDays.size()) return false;
        animateTo(receiptDays.get(slot));
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSettle();
        stopShine();
        releaseTouch();
        if (entrance != null) entrance.cancel();
        if (legendAnimator != null) legendAnimator.cancel();
        entryProgress = 1;
        labelProgress = numericLegend ? 1 : 0;
        if (pressAnimator != null) pressAnimator.cancel();
        ticketPress = 0;
        super.onDetachedFromWindow();
    }

    private final class Receipt {
        final String title, date, integer, decimal, caption;
        TitleLayout titleLayout;
        final Bitmap badge;
        CashDeck.Page cashPage, alternate;
        final boolean empty, pending;

        Receipt(String title, String date, long amount, String caption, List<Badge> badges,
                boolean pending, boolean income, CashDeck.Page alternate) {
            this.title = title;
            this.date = date;
            integer = integerFormat.format(amount / 100);
            decimal = decimals(amount);
            empty = badges == null;
            this.pending = pending;
            CashDeck.Page page = cash == null || empty ? null : cash.new Page(amount, integer, decimal,
                    pending ? "待扣" : income ? "收入" : "支出", title, alternate == null ? caption : "⇄   " + caption);
            cashPage = page != null && page.hasCash() ? page : null;
            this.alternate = cashPage == null ? null : alternate;
            this.caption = page != null && amount > 0 && cashPage == null && caption.isEmpty()
                    ? "无对应现金面额" : caption;
            badge = empty || cashPage != null ? null : renderMerchant(badges);
        }
    }

    private final class Day {
        final CashflowTotals totals = new CashflowTotals(rates);
        final List<FeaturedEntry> featured = new ArrayList<>(3);

        void add(Ledger.Entry entry) {
            totals.accept(entry);
            ReceiptPresentation presentation = ReceiptPresentation.from(getContext(), entry, originalTransactions);
            Badge badge = new Badge(presentation.title, entry.displayCategory(), entry.nativeCents > 0,
                    presentation.merchant, entry);
            FeaturedEntry candidate = new FeaturedEntry(entry, badge,
                    rates.exactCny(entry.nativeCents, entry.currency, entry.cents).abs());
            for (int index = 0; index < featured.size(); index++) {
                FeaturedEntry existing = featured.get(index);
                if (!badge.identity.equals(existing.badge.identity)) continue;
                if (!comesBefore(candidate, existing)) return;
                featured.remove(index);
                break;
            }
            int index = 0;
            while (index < featured.size() && !comesBefore(candidate, featured.get(index))) index++;
            if (index < 3) featured.add(index, candidate);
            if (featured.size() > 3) featured.remove(3);
        }

        private boolean comesBefore(FeaturedEntry candidate, FeaturedEntry current) {
            boolean candidateExpense = candidate.entry.nativeCents < 0;
            boolean currentExpense = current.entry.nativeCents < 0;
            if (candidateExpense != currentExpense) return candidateExpense;
            int valueOrder = candidate.amount.compareTo(current.amount);
            if (valueOrder != 0) return valueOrder > 0;
            int timeOrder = candidate.entry.time.compareTo(current.entry.time);
            return timeOrder > 0 || (timeOrder == 0 && candidate.entry.id > current.entry.id);
        }

        int visibleCount() {
            return totals.expenses == 0 ? totals.count : totals.expenses;
        }

        String merchant() {
            return featured.get(0).badge.title;
        }

        List<Badge> badges() {
            List<Badge> result = new ArrayList<>(featured.size());
            for (FeaturedEntry item : featured) result.add(item.badge);
            return result;
        }

    }

    private static final class FeaturedEntry {
        final Ledger.Entry entry;
        final Badge badge;
        final BigDecimal amount;

        FeaturedEntry(Ledger.Entry entry, Badge badge, BigDecimal amount) {
            this.entry = entry;
            this.badge = badge;
            this.amount = amount;
        }
    }

    private enum Paper {
        FRONT(0xfffcfcfc, 0xfff7f7f7, 0xff393939, 0xff282828),
        BACK(0xffefefef, 0xffd5d5d5, 0xff595959, 0xff424242);

        final int top, bottom, darkTop, darkBottom;

        Paper(int top, int bottom, int darkTop, int darkBottom) {
            this.top = top;
            this.bottom = bottom;
            this.darkTop = darkTop;
            this.darkBottom = darkBottom;
        }
    }

    private final class Badge {
        final String title, merchant, glyph, identity;
        final Ledger.Entry entry;
        final int color, background;
        final boolean hasIcon;

        Badge(String title, String category, boolean income, String merchant, Ledger.Entry entry) {
            this.title = title;
            this.merchant = merchant;
            this.entry = entry;
            CategoryCatalog.Item item = entry == null ? categories.find(income, category) : categories.forEntry(entry);
            color = item == null ? 0xff818389 : item.color;
            background = item == null ? Color.WHITE : item.background;
            glyph = item == null ? "other" : item.icon;
            String key = entry != null && !entry.appIcon.isEmpty() ? entry.appIcon
                    : ReferenceAssets.merchantIconKey(getContext(), merchant, title);
            hasIcon = key != null;
            identity = hasIcon ? "brand/" + key : "category/" + glyph + "/" + color + "/" + background;
        }

        Bitmap icon() {
            return hasIcon ? ReferenceAssets.receiptIcon(getContext(), entry, merchant, title) : null;
        }
    }
}
