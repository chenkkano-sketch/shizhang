package io.tallygarden.ledger;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewPropertyAnimator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The two perforated paper halves shared by date lists. */
final class ReceiptRow extends FrameLayout {
    static final int REPAYMENT_PURPLE = 0xff7061cf;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path main = new Path(), stub = new Path();
    private final LinearLayout left, right;
    private final int colorFrom, colorTo;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final int INK = 0xff1c1c1e, MUTED = 0xff66676c;
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface AMOUNT = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private static final PathInterpolator PRESS_IN = new PathInterpolator(.22f, .68f, .32f, 1f);
    private static final PathInterpolator PRESS_OUT = new PathInterpolator(.16f, .91f, .25f, 1f);
    private static final LruCache<String, Bitmap> SHADOWS = new LruCache<String, Bitmap>(5 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final Context context;
    private final boolean dark;
    private final float unit;
    private final int height, top, edge;
    private final float stubAngle = 2.1f;
    private float seam;
    private LinearGradient paperGradient, stubGradient;
    private Bitmap shadow;
    private boolean daySheetPress;
    private View postedStamp;

    ReceiptRow(Context context, Ledger.Entry entry, CategoryCatalog.Item category, String account, Bitmap accountIcon, Runnable open,
               boolean showDate, JSONObject originalTransactions) {
        this(context, entry, category, account, accountIcon, open, showDate, ReceiptPresentation.from(context, entry, originalTransactions));
    }

    private ReceiptRow(Context context, Ledger.Entry entry, CategoryCatalog.Item category, String account, Bitmap accountIcon, Runnable open,
                       boolean showDate, ReceiptPresentation presentation) {
        this(context, presentation.title, entry.transfer != 0 ? "转账" : entry.displayCategory(),
                entryMetadata(entry, showDate, presentation), category, account, accountIcon, signed(entry.nativeCents, entry.currency),
                entry.transfer != 0 ? "转账" : entry.displayCategory(), entry.nativeCents > 0 && entry.transfer == 0,
                open, presentation.merchant, false, false, false, false, entry);
    }

    private static String entryMetadata(Ledger.Entry entry, boolean showDate, ReceiptPresentation presentation) {
        String time = (showDate ? entry.date.getMonthValue() + "月" + entry.date.getDayOfMonth() + "日 " : "")
                + entry.time.format(TIME);
        String category = entry.transfer != 0 ? "转账" : entry.displayCategory();
        if (!presentation.remark.isEmpty() && !presentation.remark.equals(presentation.title)) {
            return time + " · " + presentation.remark;
        }
        return presentation.title.equals(category) ? time : time + " · " + category;
    }

    static ReceiptRow calendarTransfer(Context context, Ledger.Entry entry, String route, Runnable open) {
        return new ReceiptRow(context, "转账", "转账", entry.time.format(TIME) + " · " + route, null, null, null,
                ExchangeRates.format(Math.abs(entry.nativeCents), entry.currency), "转账", false, open, "", false, true, false);
    }

    static ReceiptRow calendarOccurrence(Context context, Ledger.Occurrence occurrence, CategoryCatalog.Item category,
                                         String account, Bitmap accountIcon, String date, String amount, String nativeAmount, Runnable open) {
        Ledger.Rule rule = occurrence.rule;
        return new ReceiptRow(context, rule.name, rule.category, date, category, account, accountIcon,
                amount, nativeAmount, false, open, rule.service, true, false, false);
    }

    static ReceiptRow overviewUpcoming(Context context, Ledger.Occurrence occurrence, CategoryCatalog.Item category,
                                       String account, Bitmap accountIcon, String date, String amount, String nativeAmount,
                                       boolean showAccountName, Runnable open) {
        Ledger.Rule rule = occurrence.rule;
        return new ReceiptRow(context, rule.name, rule.category, date, category, account, accountIcon,
                amount, nativeAmount, false, open, rule.service, showAccountName, false, false, true, null);
    }

    static ReceiptRow debtRepayment(Context context, DebtPages.Debt debt, BookExtras.DebtPayment payment,
                                    String accountName, Runnable open) {
        LocalDate today = LocalDate.now();
        String metadata = payment.date == null ? "日期未知" : today.equals(payment.date) ? "今天"
                : today.minusDays(1).equals(payment.date) ? "昨天" : DAY.format(payment.date);
        if (payment.time != null) metadata += " " + TIME.format(payment.time);
        if (accountName != null && !accountName.isEmpty()) metadata += " · " + accountName;
        else if (!payment.note.isEmpty()) metadata += " · " + payment.note;
        String value = payment.amount > 0 ? ExchangeRates.format(payment.amount, debt.currency) : "—";
        if (payment.amount == 0 && payment.entry != null && payment.entry.nativeCents != Long.MIN_VALUE
                && payment.entry.nativeCents != 0) {
            value = ExchangeRates.format(Math.abs(payment.entry.nativeCents), payment.entry.currency);
        }
        return new ReceiptRow(context, "还款 · " + debt.name, "还款", metadata, null, null, null,
                value, "还款", false, open, "", false, true, true);
    }

    static ReceiptRow walletHistory(Context context, Ledger.Entry entry, CategoryCatalog.Item category,
                                    String title, String metadata, String amount, String detail, String account,
                                    Bitmap accountIcon, String merchant, boolean showAccountName, Runnable open) {
        return history(context, entry, category, title, metadata, amount, detail, account, accountIcon, merchant,
                showAccountName, false, open);
    }

    static ReceiptRow overviewRecent(Context context, Ledger.Entry entry, CategoryCatalog.Item category,
                                     String title, String metadata, String amount, String detail, String account,
                                     Bitmap accountIcon, String merchant, Runnable open) {
        return history(context, entry, category, title, metadata, amount, detail, account, accountIcon, merchant,
                false, true, open);
    }

    private static ReceiptRow history(Context context, Ledger.Entry entry, CategoryCatalog.Item category,
                                      String title, String metadata, String amount, String detail, String account,
                                      Bitmap accountIcon, String merchant, boolean showAccountName, boolean overview, Runnable open) {
        boolean transfer = entry.transfer != 0;
        ReceiptRow row = new ReceiptRow(context, title, transfer ? detail : entry.displayCategory(), metadata,
                category, account, accountIcon, amount, detail, !transfer && entry.nativeCents > 0, open,
                merchant, showAccountName, transfer, transfer && "还款".equals(detail), overview, entry);
        if (!transfer && entry.rule != 0) {
            row.postedStamp = new PostedStamp(context, entry.date, entry.nativeCents > 0, row.unit, false);
            row.addView(row.postedStamp);
        }
        return row;
    }

    static View repaymentBadge(Context context, float unit) {
        return new RepaymentBadge(context, unit);
    }

    private ReceiptRow(Context context, String title, String categoryName, String metadataText, CategoryCatalog.Item category,
                       String account, Bitmap accountIcon, String value, String detail, boolean income, Runnable open, String service,
                       boolean showAccountName, boolean neutralAmount, boolean debtStyle) {
        this(context, title, categoryName, metadataText, category, account, accountIcon, value, detail, income, open,
                service, showAccountName, neutralAmount, debtStyle, false, null);
    }

    private ReceiptRow(Context context, String title, String categoryName, String metadataText, CategoryCatalog.Item category,
                       String account, Bitmap accountIcon, String value, String detail, boolean income, Runnable open, String service,
                       boolean showAccountName, boolean neutralAmount, boolean debtStyle, boolean overview, Ledger.Entry entry) {
        super(context);
        this.context = context;
        dark = ThemeColors.dark(context);
        unit = unit(context);
        height = px(80);
        top = px(5);
        edge = px(16);
        setWillNotDraw(false);
        setClipChildren(false);
        if (title.isEmpty()) title = categoryName;
        final String nameForAccessibility = title;
        String glyph = "转账".equals(categoryName) ? "return" : category == null ? "other" : category.icon;
        int color = debtStyle ? REPAYMENT_PURPLE : category == null ? 0xff75839b : category.color;
        String tintKey = entry != null && !entry.appIcon.isEmpty() ? entry.appIcon : service;
        int[] overviewTint = overview && !dark ? overviewTint(category, tintKey) : null;
        if (overviewTint != null) {
            colorFrom = overviewTint[0];
            colorTo = overviewTint[1];
        } else {
            colorFrom = debtStyle && !dark ? 0xfff5f4fb : tint(categoryName, color, tintKey);
            colorTo = debtStyle && !dark ? 0xffebe9f7 : blend(colorFrom, dark ? 0xff242435 : 0xffded8e8, dark ? .26f : .34f);
        }

        left = new LinearLayout(context);
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.setPadding(px(14), 0, px(overview ? 19 : 11), 0);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        View badge = debtStyle ? repaymentBadge(context, unit) : new ReceiptBadge(context, title, glyph, color, unit, service, entry);
        left.addView(badge, new LinearLayout.LayoutParams(px(48), px(48)));
        LinearLayout caption = new LinearLayout(context);
        caption.setOrientation(LinearLayout.VERTICAL);
        TextView name = label(title, 16, INK, BOLD);
        name.setTypeface(ReferenceAssets.text(context, 500));
        if (overview && showAccountName) name.setPadding(0, 0, px(4), 0);
        caption.addView(name, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout metadata = new LinearLayout(context);
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        TextView subtitle = label(metadataText, overview ? 12 : 13, MUTED, Typeface.DEFAULT);
        metadata.addView(subtitle, new LinearLayout.LayoutParams(-2, -2, 1));
        if (account != null) {
            ImageView accountMark = new ImageView(context);
            accountMark.setImageDrawable(accountIcon == null ? new TransactionEditor.AccountDrawable(context, account)
                    : new TransactionEditor.AccountDrawable(account, accountIcon));
            accountMark.setPadding(px(2.5f), px(2.5f), px(2.5f), px(2.5f));
            accountMark.setContentDescription(account);
            LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(px(24), px(24));
            markSize.leftMargin = px(overview ? 6.5f : 10.5f);
            if (showAccountName) {
                LinearLayout accountChip = new LinearLayout(context);
                accountChip.setGravity(Gravity.CENTER_VERTICAL);
                accountChip.setBackground(round(dark ? 0xff34343b : 0xffe8e8eb, 12));
                accountChip.addView(accountMark, new LinearLayout.LayoutParams(px(overview ? 24 : 23), px(24)));
                TextView nameOfAccount = label(account, overview ? 11.5f : 11, MUTED, Typeface.DEFAULT);
                nameOfAccount.setMaxWidth(px(66));
                nameOfAccount.setPadding(0, 0, px(overview ? 11 : 7), 0);
                accountChip.addView(nameOfAccount);
                LinearLayout.LayoutParams chipSize = new LinearLayout.LayoutParams(-2, px(24));
                chipSize.leftMargin = px(8);
                metadata.addView(accountChip, chipSize);
            } else {
                accountMark.setBackground(round(dark ? 0xff34343b : 0xffe8e8eb, 12));
                metadata.addView(accountMark, markSize);
            }
        }
        LinearLayout.LayoutParams metadataSize = new LinearLayout.LayoutParams(overview && account != null ? -1 : -2, px(25));
        metadataSize.topMargin = px(4);
        caption.addView(metadata, metadataSize);
        LinearLayout.LayoutParams captionSize = new LinearLayout.LayoutParams(0, -2, 1);
        captionSize.leftMargin = px(12);
        left.addView(caption, captionSize);
        addView(left);

        right = new LinearLayout(context);
        right.setGravity(Gravity.CENTER);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(px(7), 0, px(7), 0);
        int amountColor = neutralAmount ? MUTED : income ? (dark ? 0xff64d98d : 0xff14753b) : INK;
        TextView amount = label(ThemeColors.mask(context, value), 23, amountColor, AMOUNT);
        amount.setAutoSizeTextTypeUniformWithConfiguration(px(10), px(23), 1, TypedValue.COMPLEX_UNIT_PX);
        amount.setGravity(Gravity.CENTER);
        right.addView(amount, new LinearLayout.LayoutParams(-1, px(26)));
        TextView type = label(ThemeColors.mask(context, detail), 12, MUTED, Typeface.DEFAULT);
        type.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams typeSize = new LinearLayout.LayoutParams(-1, -2);
        typeSize.topMargin = px(1);
        if (!detail.isEmpty()) right.addView(type, typeSize);
        addView(right);
        setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription(nameForAccessibility + "，" + subtitle.getText()
                        + (account == null ? "" : "，" + account) + "，" + amount.getText());
                if (open != null) info.setClassName(android.widget.Button.class.getName());
            }
        });
        if (open == null) return;
        setOnClickListener(view -> open.run());
        setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                ViewPropertyAnimator press = animate();
                if (daySheetPress) {
                    press.cancel();
                    press.setStartDelay(130).setDuration(170).setInterpolator(PRESS_IN);
                } else {
                    press.setDuration(90);
                }
                press.scaleX(.975f).scaleY(.975f).start();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                ViewPropertyAnimator press = animate();
                if (daySheetPress) press.cancel();
                press.setStartDelay(0).scaleX(1).scaleY(1).setDuration(170).setInterpolator(PRESS_OUT).start();
            }
            return false;
        });
    }

    void useDaySheetPress() {
        daySheetPress = true;
    }

    private static final class RepaymentBadge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path glyph = new Path();
        private Shader fill;

        RepaymentBadge(Context context, float unit) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            GradientDrawable frame = new GradientDrawable();
            frame.setColor(ThemeColors.dark(context) ? 0xff36363c : Color.WHITE);
            frame.setCornerRadius(unit * 12);
            setBackground(frame);
            setElevation(unit * 5);
            glyph.moveTo(12, 18); glyph.lineTo(5, 18);
            glyph.quadTo(3, 18, 3, 16); glyph.lineTo(3, 7);
            glyph.quadTo(3, 5, 5, 5); glyph.lineTo(19, 5);
            glyph.quadTo(21, 5, 21, 7); glyph.lineTo(21, 12);
            glyph.moveTo(3, 10); glyph.lineTo(21, 10);
            glyph.moveTo(6, 14); glyph.lineTo(9, 14);
            glyph.moveTo(13, 18); glyph.lineTo(22, 18);
            glyph.moveTo(19, 15); glyph.lineTo(22, 18); glyph.lineTo(19, 21);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            if (width <= 0 || height <= 0) return;
            fill = new LinearGradient(0, 0, width, height, 0xff8475d6, REPAYMENT_PURPLE, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), inset = width * .075f, icon = width * .53f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(fill);
            canvas.drawRoundRect(inset, inset, width - inset, width - inset, width * .18f, width * .18f, paint);
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.save();
            canvas.translate((width - icon) * .5f, (width - icon) * .5f);
            canvas.scale(icon / 24f, icon / 24f);
            canvas.drawPath(glyph, paint);
            canvas.restore();
        }
    }

    static int height(Context context) {
        return Math.round(unit(context) * 98);
    }

    static float unit(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        int screen = context.getResources().getDisplayMetrics().widthPixels;
        if (context instanceof Activity) {
            int width = ((Activity) context).getWindow().getDecorView().getWidth();
            if (width > 0) screen = width;
        }
        return Math.min(density * 1.15f, screen / 360f);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int available = Math.max(0, width - edge * 2);
        int leftWidth = Math.round(available * .685f);
        int rightWidth = available - leftWidth + px(4);
        left.measure(MeasureSpec.makeMeasureSpec(leftWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        right.measure(MeasureSpec.makeMeasureSpec(rightWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        if (postedStamp != null) {
            int stampSpec = MeasureSpec.makeMeasureSpec(px(55), MeasureSpec.EXACTLY);
            postedStamp.measure(stampSpec, stampSpec);
        }
        setMeasuredDimension(width, MeasureSpec.getSize(heightSpec));
    }

    @Override protected void onLayout(boolean changed, int leftEdge, int topEdge, int rightEdge, int bottomEdge) {
        int split = edge + left.getMeasuredWidth();
        left.layout(edge, top, split, top + height);
        int stubTop = top + px(2);
        right.layout(split, stubTop, split + right.getMeasuredWidth(), stubTop + height);
        right.setPivotX(0);
        right.setPivotY(0);
        right.setRotation(stubAngle);
        if (postedStamp != null) {
            int size = postedStamp.getMeasuredWidth();
            int stampRight = split - px(10);
            int stampTop = top + (height - size) / 2;
            postedStamp.layout(stampRight - size, stampTop, stampRight, stampTop + size);
        }
    }

    @Override protected void onSizeChanged(int width, int viewHeight, int oldWidth, int oldHeight) {
        seam = edge + left.getMeasuredWidth();
        float far = width - edge + px(4);
        float bottom = top + height;
        float corner = px(21);
        float topCut = top + px(6);
        float bottomCut = bottom - px(7);
        float mainSeam = seam - px(2);
        float mainTopEdge = seam - px(8);
        float mainBottomEdge = seam - px(9.5f);
        float stubSeam = seam + px(2.5f);
        float stubTopEdge = seam + px(5);
        float stubBottomEdge = seam + px(8);
        main.rewind();
        main.moveTo(edge + corner, top);
        main.lineTo(mainTopEdge, top);
        main.cubicTo(mainTopEdge, top + px(3.5f), mainSeam - px(3), topCut, mainSeam, topCut);
        teeth(main, mainSeam, topCut, bottomCut, 0);
        main.cubicTo(mainSeam - px(4), bottomCut, mainBottomEdge, bottom - px(4), mainBottomEdge, bottom);
        main.lineTo(edge + corner, bottom);
        main.quadTo(edge, bottom, edge, bottom - corner);
        main.lineTo(edge, top + corner);
        main.quadTo(edge, top, edge + corner, top);
        main.close();

        stub.rewind();
        stub.moveTo(stubTopEdge, top);
        stub.lineTo(far - corner, top);
        stub.quadTo(far, top, far, top + corner);
        stub.lineTo(far, bottom - corner);
        stub.quadTo(far, bottom, far - corner, bottom);
        stub.lineTo(stubBottomEdge, bottom);
        stub.cubicTo(stubBottomEdge, bottom - px(4), stubSeam + px(4), bottomCut, stubSeam, bottomCut);
        // The offset of the lower stub shifts the perforation by one half tooth.
        teeth(stub, stubSeam, bottomCut, topCut, 1);
        stub.cubicTo(stubSeam + px(1.75f), topCut, stubTopEdge, top + px(3.5f), stubTopEdge, top);
        stub.close();
        paperGradient = new LinearGradient(edge, top, seam, bottom,
                dark ? 0xff2b2b30 : 0xffffffff, dark ? 0xff222228 : 0xfff6f6f8, Shader.TileMode.CLAMP);
        stubGradient = new LinearGradient(seam, top, far, bottom, colorFrom, colorTo, Shader.TileMode.CLAMP);
        shadow = shadowFor(width, viewHeight);
    }

    private Bitmap shadowFor(int width, int viewHeight) {
        if (width == 0 || viewHeight == 0) return null;
        String key = width + "/" + viewHeight + "/" + height + "/" + edge + "/" + dark;
        Bitmap cached = SHADOWS.get(key);
        if (cached != null) return cached;
        Bitmap result = Bitmap.createBitmap(width, viewHeight, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint blur = new Paint(Paint.ANTI_ALIAS_FLAG);
        blur.setColor(dark ? 0xff232327 : 0xfff1eff0);
        blur.setShadowLayer(px(dark ? 11 : 15), 0, px(6), dark ? 0x4e000000 : 0x2634303a);
        canvas.drawPath(main, blur);
        canvas.save();
        canvas.translate(0, px(2));
        canvas.rotate(stubAngle, seam, top);
        canvas.drawPath(stub, blur);
        canvas.restore();
        Paint falloff = new Paint();
        falloff.setShader(new LinearGradient(0, viewHeight - px(6), 0, viewHeight,
                Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        falloff.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawRect(0, viewHeight - px(6), width, viewHeight, falloff);
        SHADOWS.put(key, result);
        return result;
    }

    private void teeth(Path path, float x, float from, float to, int phase) {
        int steps = 24;
        for (int i = 1; i <= steps; i++) {
            float tooth = ((i + phase) & 1) == 0 ? 0 : px(3.25f);
            path.lineTo(x - tooth, from + (to - from) * i / steps);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        brush.setStyle(Paint.Style.FILL);
        if (shadow != null) canvas.drawBitmap(shadow, 0, 0, brush);
        brush.setShader(paperGradient);
        canvas.drawPath(main, brush);
        canvas.save();
        canvas.translate(0, px(2));
        canvas.rotate(stubAngle, seam, top);
        brush.setShader(stubGradient);
        canvas.drawPath(stub, brush);
        canvas.restore();
        brush.setShader(null);
    }

    private TextView label(String value, float size, int color, Typeface face) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size) * context.getResources().getConfiguration().fontScale);
        text.setTextColor(ThemeColors.text(context, color));
        text.setTypeface(face == AMOUNT ? ReferenceAssets.numbers(context, 800)
                : ReferenceAssets.text(context, face == BOLD ? 600 : 400));
        text.setIncludeFontPadding(false);
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setCornerRadius(px(radius));
        result.setColor(color);
        return result;
    }

    private int tint(String category, int color, String service) {
        if (dark) return blend(color, 0xff17171b, .80f);
        String brand = ReferenceAssets.brandKey(context, service);
        if (brand != null) {
            switch (brand) {
                case "taobao": return 0xfffff2e8;
                case "meituan": return 0xfffff9e5;
                case "mcdonalds": return 0xffffefed;
                case "telegram": return 0xffeaf8fe;
                case "gemini": return 0xffeff4fe;
            }
        }
        switch (category) {
            case "交通": return 0xfffcf5ec;
            case "日用": return 0xffeffdf6;
            case "餐饮": return 0xfffdf4ec;
            case "咖啡饮品": return 0xffeef2ff;
            default: return blend(color, 0xfffcfcff, .91f);
        }
    }

    private int[] overviewTint(CategoryCatalog.Item category, String service) {
        String brand = ReferenceAssets.brandKey(context, service);
        if ("eleme".equals(brand)) return new int[]{0xfff3f9fe, 0xffe8f0fa};
        if ("firecrawl".equals(brand)) return new int[]{0xfffff5f0, 0xfff7ecea};
        if ("cloudflare".equals(brand)) return new int[]{0xfffff6ee, 0xfff6ede7};
        if (category != null && "transport".equals(category.id)) return new int[]{0xfff3f8fe, 0xffe7eef9};
        return null;
    }

    private static int blend(int from, int to, float fraction) {
        float original = 1 - fraction;
        return Color.rgb(Math.round(Color.red(from) * original + Color.red(to) * fraction),
                Math.round(Color.green(from) * original + Color.green(to) * fraction),
                Math.round(Color.blue(from) * original + Color.blue(to) * fraction));
    }

    private static String signed(long cents, String currency) {
        String code = currency == null || currency.isEmpty() ? "CNY" : currency;
        String value = ExchangeRates.format(cents, code).replace('−', '-');
        return cents > 0 ? "+" + value : value;
    }

    private int px(float value) {
        return Math.round(unit * value);
    }
}
