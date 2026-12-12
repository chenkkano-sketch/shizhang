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
    private final List<Long> receiptDays = new ArrayList<>();
    private final Map<String, CategoryCatalog.Item> expenseCategories = new HashMap<>();
    private final Map<String, CategoryCatalog.Item> incomeCategories = new HashMap<>();
    private final NumberFormat integerFormat = NumberFormat.getIntegerInstance(Locale.US);
    private final BiConsumer<OverviewHero, LocalDate> onDateChanged;
    private final int touchSlop;
    private final int topInteractionInset;
    private final long today = LocalDate.now().toEpochDay();
    private final boolean dark, hidden;
    private final Typeface regular, medium, semibold, number, fraction, rulerRegular, rulerSelected;
    private final ExchangeRates rates;
    private final String baseCurrency;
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

    OverviewHero(Context context, LocalDate date, List<Ledger.Entry> entries, JSONObject originalTransactions,
            List<Ledger.Occurrence> projections, BiConsumer<OverviewHero, LocalDate> onDateChanged) {
        super(context);
        this.originalTransactions = originalTransactions;
        this.onDateChanged = onDateChanged;
        dark = ThemeColors.dark(context);
        hidden = ThemeColors.hidden(context);
        regular = ReferenceAssets.text(context, 400);
        medium = ReferenceAssets.text(context, 500);
        semibold = ReferenceAssets.text(context, 600);
        number = ReferenceAssets.numbers(context, 900);
        fraction = ReferenceAssets.numbers(context, 800);
        rulerRegular = ReferenceAssets.numbers(context, 600);
        rulerSelected = ReferenceAssets.numbers(context, 700);
        CategoryCatalog categories = new CategoryCatalog(context);
        for (CategoryCatalog.Item item : categories.items(false)) expenseCategories.put(item.name, item);
        for (CategoryCatalog.Item item : categories.items(true)) incomeCategories.put(item.name, item);
        rates = new ExchangeRates(context);
        String suggested = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        baseCurrency = rates.hasRate(suggested) ? suggested : "CNY";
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

    boolean canReuse(LocalDate date, LocalDate currentDay) {
        return today == currentDay.toEpochDay() && dark == ThemeColors.dark(getContext())
                && hidden == ThemeColors.hidden(getContext()) && settle == null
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
                return dark ? PageBackdrop.DARK_OVERVIEW_IDLE : PageBackdrop.OVERVIEW_IDLE;
            }
            id = nearby;
        }
        if (id == today && !entriesByDay.containsKey(id) && !upcoming.containsKey(id)) {
            return dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM;
        }
        Day payments = summaries.get(id);
        if (payments == null) {
            String service = ruleIdentity(upcoming.get(id).get(0).rule);
            if (service.startsWith("icloud")) {
                return dark ? PageBackdrop.DARK_OVERVIEW_BLUE : PageBackdrop.OVERVIEW_BLUE;
            }
            if (service.startsWith("gemini") || service.startsWith("google ai pro")) {
                return dark ? PageBackdrop.DARK_OVERVIEW_INDIGO : PageBackdrop.OVERVIEW_INDIGO;
            }
            if (service.equals("x") || service.startsWith("x 订阅")) {
                return dark ? PageBackdrop.DARK_OVERVIEW_SLATE : PageBackdrop.OVERVIEW_SLATE;
            }
            if (coolService(service)) return dark ? PageBackdrop.DARK_COOL : PageBackdrop.OVERVIEW_COOL;
            if (service.startsWith("cloudflare") || service.startsWith("workers")) {
                return dark ? PageBackdrop.DARK_GOLD : PageBackdrop.OVERVIEW_GOLD;
            }
            return dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM;
        }
        String merchant = payments.merchant();
        if (merchant.contains("滴滴")) return dark ? PageBackdrop.DARK_GOLD : PageBackdrop.OVERVIEW_GOLD;
        if (coolMerchant(merchant)) {
            return dark ? PageBackdrop.DARK_COOL : PageBackdrop.OVERVIEW_COOL;
        }
        return dark ? PageBackdrop.DARK_WARM : PageBackdrop.OVERVIEW_WARM;
    }

    private static boolean coolMerchant(String merchant) {
        return merchant.contains("盒马") || merchant.contains("山姆")
                || coolService(merchant.toLowerCase(Locale.ROOT));
    }

    private static String ruleIdentity(Ledger.Rule rule) {
        return (rule.service.isEmpty() ? rule.name : rule.service).toLowerCase(Locale.ROOT);
    }

    private static boolean coolService(String service) {
        return service.startsWith("telegram") || service.startsWith("icloud")
                || service.startsWith("gemini") || service.startsWith("google ai pro");
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredWidth = getResources().getDisplayMetrics().widthPixels;
        int width = resolveSize(desiredWidth, widthMeasureSpec);
        int height = topInteractionInset + Math.round(width * HEIGHT / WIDTH);
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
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

    // Only share the unprinted paper textures. The first layout checks the new view's width.
    void inheritPapers(OverviewHero previous) {
        if (previous == null || previous.getContext() != getContext() || previous.dark != dark) return;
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
    protected void onDraw(Canvas canvas) {
        if (getWidth() <= 0 || getHeight() <= topInteractionInset) return;
        int save = canvas.save();
        canvas.translate(0, topInteractionInset);
        canvas.scale(getWidth() / WIDTH, (getHeight() - topInteractionInset) / HEIGHT);
        drawDeck(canvas);
        drawRuler(canvas, dateAt(datePosition));
        canvas.restoreToCount(save);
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
        if (strength < .996f) {
            long day = receiptDays.get(slot);
            Day summary = summaries.get(day);
            List<Ledger.Occurrence> schedule = upcoming.get(day);
            Paper tint = tintOf(summary, schedule);
            boolean subduedPaper = summary != null && (tint == Paper.SKY || tint == Paper.AQUA || tint == Paper.LILAC);
            float subdued = subduedPaper ? smoothstep((distance - 3.15f) / .95f) : 0;
            paint.setAlpha(Math.round(255 * opacity));
            if (subdued < 1) canvas.drawBitmap(paper(tint), null, paperBounds, paint);
            if (subdued > 0) {
                paint.setAlpha(Math.round(255 * opacity * subdued));
                canvas.drawBitmap(paper(offset < 0 ? Paper.MIST : Paper.SAGE), null, paperBounds, paint);
            }
        }
        if (strength > 0) {
            Receipt receipt = receipt(receiptDays.get(slot));
            paint.setAlpha(Math.round(255 * strength));
            canvas.drawBitmap(paper(receipt.cool ? Paper.FRONT_COOL : Paper.FRONT), null, paperBounds, paint);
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
        boolean front = tone == Paper.FRONT || tone == Paper.FRONT_COOL;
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

    private static Paper tintOf(Day summary, List<Ledger.Occurrence> schedule) {
        if (summary != null) return Paper.forMerchant(summary.merchant(), summary.category());
        if (schedule == null) return Paper.PEACH;
        Ledger.Rule rule = schedule.get(0).rule;
        return Paper.forService(ruleIdentity(rule), rule.category);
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
        drawTrackedTitle(canvas, receipt.title, receipt.pending);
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
            paint.setColor(whiteWithAlpha((major ? .92f : .44f) * opacity));
            canvas.drawLine(x, RULER_TOP, x, RULER_TOP + (major ? 48 : 24), paint);
        }

        paint.setStrokeWidth(7.7f);
        paint.setColor(NEEDLE);
        canvas.drawLine(CENTER, TICKET_BOTTOM + 8, CENTER, RULER_TOP + 58, paint);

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
            setText(43, rulerTypeface, whiteWithAlpha((selected ? 1 : .93f) * opacity));
            canvas.drawText(caption, x, 868, paint);
            if (date == today) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3.5f);
                canvas.drawCircle(x, 895, 9.1f, paint);
                paint.setStyle(Paint.Style.FILL);
            } else if (entriesByDay.containsKey(date)) {
                paint.setColor(whiteWithAlpha(.86f * opacity));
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

    private static int whiteWithAlpha(float opacity) {
        return Color.argb(Math.round(255 * opacity), 255, 248, 238);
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
            String caption = summary.totals.income.signum() > 0
                    ? "收入 " + (hidden ? "••••" : "+" + ExchangeRates.format(
                            rates.displayCents(summary.totals.income, baseCurrency), baseCurrency))
                    : count > 1 ? count + " 笔" : "";
            receipt = new Receipt(title, date.format(TICKET_DATE),
                    rates.displayCents(summary.totals.expense, baseCurrency), caption,
                    renderMerchant(summary.badges()), false, coolMerchant(merchant));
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
                    renderMerchant(Collections.singletonList(new Badge(first.name, first.category,
                            first.nativeCents > 0, first.service))),
                    true, coolService(ruleIdentity(first)));
        } else {
            receipt = new Receipt("今天还没记账", date.format(TICKET_DATE), 0, "点一下，记一笔", null, false, false);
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
        paint.setColor(ThemeColors.text(getContext(), color));
        paint.setAlpha(Math.round(paint.getAlpha() * contentOpacity));
    }

    private void drawCondensed(Canvas canvas, String text, float x, float baseline, float width) {
        float measured = paint.measureText(text);
        int save = canvas.save();
        canvas.scale(Math.min(1, width / measured), 1, x, baseline);
        canvas.drawText(text, x, baseline, paint);
        canvas.restoreToCount(save);
    }

    private void drawTrackedTitle(Canvas canvas, String title, boolean pending) {
        float tracking = pending ? 1f : 2.4f;
        String trimmed = TextUtils.ellipsize(title, paint, pending ? 382f : 343f, TextUtils.TruncateAt.END).toString();
        float textWidth = paint.measureText(trimmed) + (trimmed.codePointCount(0, trimmed.length()) - 1) * tracking;
        int save = canvas.save();
        canvas.scale(Math.min(1, (pending ? 356f : 345f) / textWidth), 1, CENTER, 315);
        paint.setTextAlign(Paint.Align.LEFT);
        float left = CENTER - textWidth / 2;
        for (int start = 0; start < trimmed.length();) {
            int end = start + Character.charCount(trimmed.codePointAt(start));
            canvas.drawText(trimmed, start, end, left, 315, paint);
            left += paint.measureText(trimmed, start, end) + tracking;
            start = end;
        }
        canvas.restoreToCount(save);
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
        Bitmap brand = ReferenceAssets.brand(getContext(), badge.service, badge.title);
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

        CategoryCatalog.Item category = (badge.income ? incomeCategories : expenseCategories).get(badge.category);
        int color = category == null ? 0xff818389 : category.color;
        ink.setShader(new LinearGradient(inside.left, inside.top, inside.right, inside.bottom,
                color, colorWithShade(color), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(inside, 32, 32, ink);
        ink.setShader(null);
        float glyphSize = inside.width() * .54f;
        TransactionEditor.drawGlyph(canvas, category == null ? "other" : category.icon, ink, Color.WHITE,
                inside.centerX() - glyphSize * .5f, inside.centerY() - glyphSize * .5f, glyphSize);
    }

    private static int colorWithShade(int color) {
        return Color.rgb((int) (Color.red(color) * .90f),
                (int) (Color.green(color) * .90f), (int) (Color.blue(color) * .90f));
    }

    // Direct touches on the background (for example above a pinned panel) aren't card taps.
    @Override public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    private boolean handleGesture(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float area = (event.getY() - topInteractionInset) * HEIGHT / Math.max(1, getHeight() - topInteractionInset);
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
                    postDelayed(showTicketPress, ViewConfiguration.getTapTimeout());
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
                    } else if (!blockedClick) {
                        performClick();
                    }
                } else {
                    animateTo(nearestDay(datePosition));
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (activePointer == MotionEvent.INVALID_POINTER_ID) return false;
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
        float drift = Math.max(-MAX_DECK_FLING,
                Math.min(MAX_DECK_FLING, speed * cardsPerPixel() * DECK_FLING_SECONDS));
        return dayAtDeck(downDeckPosition - travel * cardsPerPixel() - drift);
    }

    private float rulerDaysPerPixel() {
        return WIDTH / (DATE_STEP * getWidth());
    }

    private float cardsPerPixel() {
        return WIDTH / (DECK_STEP * getWidth());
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
        boolean sparseLanding = deckMotion && crossesSparseLanding(deckStart, Math.round(deckTarget));
        boolean settleInDeck = deckMotion && !sparseLanding;
        float from = settleInDeck ? deckStart : datePosition;
        float to = settleInDeck ? deckTarget : target;
        float remaining = Math.abs(datePosition - target);
        long duration = sparseLanding ? 1120L : releasedDeck
                ? Math.min(550L, 498L + Math.round(remaining * 28))
                : Math.min(530L, 168L + Math.round(remaining * 33));
        TimeInterpolator interpolation = sparseLanding ? SPARSE_DECK_SETTLE : releasedDeck ? DECK_SETTLE : DRAG_SETTLE;
        float remainingCards = Math.abs(deckStart - deckTarget);
        if (settleInDeck && remainingCards > 1.35f && remainingCards < MAX_DECK_FLING) {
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
        setContentDescription(selectedDate.format(TICKET_DATE) + "，" + body);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node) {
        super.onInitializeAccessibilityNodeInfo(node);
        node.setScrollable(true);
        node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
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
        releaseTouch();
        if (pressAnimator != null) pressAnimator.cancel();
        ticketPress = 0;
        super.onDetachedFromWindow();
    }

    private final class Receipt {
        final String title, date, integer, decimal, caption;
        final Bitmap badge;
        final boolean empty, pending, cool;

        Receipt(String title, String date, long amount, String caption, Bitmap badge, boolean pending, boolean cool) {
            this.title = title;
            this.date = date;
            integer = integerFormat.format(amount / 100);
            decimal = decimals(amount);
            this.caption = caption;
            this.badge = badge;
            empty = badge == null;
            this.pending = pending;
            this.cool = cool;
        }
    }

    private final class Day {
        final CashflowTotals totals = new CashflowTotals(rates);
        final List<FeaturedEntry> featured = new ArrayList<>(3);

        void add(Ledger.Entry entry) {
            totals.accept(entry);
            ReceiptPresentation presentation = ReceiptPresentation.from(getContext(), entry, originalTransactions);
            String brand = ReferenceAssets.brandKey(getContext(), presentation.merchant);
            if (brand == null) brand = ReferenceAssets.brandKey(getContext(), presentation.title);
            boolean income = entry.nativeCents > 0;
            CategoryCatalog.Item category = (income ? incomeCategories : expenseCategories).get(entry.displayCategory());
            String identity = brand != null ? "brand/" + brand
                    : "category/" + (category == null ? "other" : category.icon + "/" + category.color);
            FeaturedEntry candidate = new FeaturedEntry(entry, identity, presentation.title, brand == null ? "" : brand,
                    rates.exactCny(entry.nativeCents, entry.currency, entry.cents).abs());
            for (int index = 0; index < featured.size(); index++) {
                FeaturedEntry existing = featured.get(index);
                if (!identity.equals(existing.identity)) continue;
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

        String category() {
            return featured.get(0).entry.displayCategory();
        }

        String merchant() {
            return featured.get(0).title;
        }

        List<Badge> badges() {
            List<Badge> result = new ArrayList<>(featured.size());
            for (FeaturedEntry item : featured) {
                result.add(new Badge(item.title, item.entry.displayCategory(), item.entry.nativeCents > 0, item.brand));
            }
            return result;
        }

    }

    private static final class FeaturedEntry {
        final Ledger.Entry entry;
        final String identity, title, brand;
        final BigDecimal amount;

        FeaturedEntry(Ledger.Entry entry, String identity, String title, String brand, BigDecimal amount) {
            this.entry = entry;
            this.identity = identity;
            this.title = title;
            this.brand = brand;
            this.amount = amount;
        }
    }

    private enum Paper {
        SAND(0xfff5e8cc, 0xffd9c6a5, 0xff62604b, 0xff423d32),
        AQUA(0xffc4e6e8, 0xff9fc7cc, 0xff354e52, 0xff25363a),
        MINT(0xffc3eadf, 0xffa1ccbf, 0xff375650, 0xff273d38),
        PEACH(0xfff1d8c8, 0xffdcb9a9, 0xff604b46, 0xff43302e),
        PETAL(0xfff3d9d0, 0xffdfbab1, 0xff634a48, 0xff432f31),
        SKY(0xffc7e2ed, 0xffa5c7d7, 0xff40535c, 0xff2d3c4a),
        LILAC(0xffcdd4ee, 0xffa7b4d7, 0xff414862, 0xff333647),
        SEA_BLUE(0xffc0dbe8, 0xff95b9d1, 0xff3c5262, 0xff263a4d),
        POWDER_BLUE(0xffd1e0f1, 0xffa6b8d5, 0xff414d69, 0xff2b384e),
        SILVER(0xffe1e3e7, 0xffb7bbc3, 0xff4c505b, 0xff363a43),
        SLATE_BLUE(0xffbbc9d9, 0xff8b9db4, 0xff414c5c, 0xff2c3642),
        SAGE(0xffc9cec3, 0xffaab5ac, 0xff47544b, 0xff363e36),
        MIST(0xffc9ceca, 0xffa9b5b6, 0xff465459, 0xff353e43),
        FRONT(0xfffcf8f6, 0xfff7f0eb, 0xff3b3736, 0xff242020),
        FRONT_COOL(0xfff6fafb, 0xffedf3f6, 0xff292d35, 0xff23272f);

        final int top, bottom, darkTop, darkBottom;

        Paper(int top, int bottom, int darkTop, int darkBottom) {
            this.top = top;
            this.bottom = bottom;
            this.darkTop = darkTop;
            this.darkBottom = darkBottom;
        }

        static Paper forMerchant(String merchant, String category) {
            String label = merchant.toLowerCase(Locale.ROOT);
            if (label.contains("gemini") || label.startsWith("google ai pro")) return LILAC;
            if (coolMerchant(merchant)) return SKY;
            if (label.startsWith("spotify") || label.startsWith("chatgpt")) return MINT;
            if (label.contains("claude") || label.contains("淘宝")) return PETAL;
            if (label.contains("滴滴") || label.contains("cloudflare")) return SAND;
            switch (category) {
                case "交通": case "出行": return SKY;
                case "日用": case "运动": case "健康": return AQUA;
                case "咖啡饮品": case "医疗": return LILAC;
                case "办公": case "工资": return SAGE;
                case "住宅": case "居住": return AQUA;
                default: return PEACH;
            }
        }

        static Paper forService(String service, String category) {
            if (service.startsWith("telegram")) return SEA_BLUE;
            if (service.equals("github") || service.startsWith("copilot")) return SILVER;
            if (service.equals("chinamobile") || service.equals("chinatelecom") || service.equals("chinaunicom")) {
                return POWDER_BLUE;
            }
            if (service.equals("x") || service.startsWith("x 订阅")) return SLATE_BLUE;
            return forMerchant(service, category);
        }
    }

    private static final class Badge {
        final String title, category, service;
        final boolean income;

        Badge(String title, String category, boolean income, String service) {
            this.title = title;
            this.category = category;
            this.income = income;
            this.service = service;
        }
    }
}
