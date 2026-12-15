package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Random;

/** A reflowable printed slip. The shadow, perforations and tear lines share the same paper outline. */
final class PaperReceipt extends LinearLayout {
    private static final DateTimeFormatter SERIAL_DATE = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT);
    private final float unit;
    private final boolean dark;
    private final int ink, secondary, edge;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path paper = new Path();
    private final BitmapShader fibers;
    private Shader surface, folds;
    private View perforation;
    private int lastCut = -1;
    private String serial;

    private PaperReceipt(Context host) {
        super(host);
        unit = ReceiptRow.unit(host);
        dark = ThemeColors.dark(host);
        ink = dark ? 0xfff2efe3 : 0xff272521;
        secondary = dark ? 0xffc5c1b6 : 0xff645f57;
        edge = px(18);
        fibers = new BitmapShader(grain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        setWillNotDraw(false);
        setOrientation(VERTICAL);
        setPadding(edge + px(20), edge + px(19), edge + px(20), edge + px(21));
        if (Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null);

    }

    PaperReceipt(Context host, String type, String title, String date, String status, boolean settled,
                 LocalDate day, long id) {
        this(host);
        serial = (day == null ? "" : day.format(SERIAL_DATE)) + String.format(Locale.ROOT, "%06d", Math.max(0, id));
        TextView masthead = print("盔盔记账  /  " + type, 12, secondary, 600);
        masthead.setGravity(Gravity.CENTER);
        masthead.setLetterSpacing(.15f);
        addView(masthead, new LayoutParams(-1, -2));
        divider(true, 8, 6);

        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout heading = new LinearLayout(host);
        heading.setOrientation(VERTICAL);
        TextView name = print(title, 22, ink, 800);
        if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
        heading.addView(name, new LayoutParams(-1, -2));
        if (date != null && !date.isEmpty()) {
            TextView time = print(date, 12, secondary, 400);
            time.setTypeface(Typeface.MONOSPACE);
            LayoutParams size = new LayoutParams(-1, -2);
            size.topMargin = px(5);
            heading.addView(time, size);
        }
        head.addView(heading, new LayoutParams(0, -2, 1));
        LayoutParams stamp = new LayoutParams(px(69), px(69));
        stamp.leftMargin = px(5);
        head.addView(new Seal(host, status, settled), stamp);
        addView(head, new LayoutParams(-1, -2));
        divider(false, 5, 8);
    }

    void addTo(LinearLayout column, int outerPadding) {
        LayoutParams size = new LayoutParams(-1, -2);
        size.gravity = Gravity.CENTER_HORIZONTAL;
        boolean continuation = column.getChildCount() > 0 && column.getChildAt(column.getChildCount() - 1) instanceof PaperReceipt;
        size.setMargins(-outerPadding, continuation ? -px(15) : px(1), -outerPadding, 0);
        column.addView(this, size);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int cap = px(432);
        if (MeasureSpec.getSize(widthMeasureSpec) > cap) widthMeasureSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private TextView print(String value, float size, int color, int weight) {
        TextView text = new TextView(getContext());
        text.setText(ThemeColors.mask(getContext(), value));
        text.setIncludeFontPadding(false);
        text.setTextColor(color);
        text.setTypeface(ReferenceAssets.text(getContext(), weight));
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, unit * size * getResources().getConfiguration().fontScale);
        return text;
    }

    LinearLayout line(String label) {
        LinearLayout row = new LinearLayout(getContext());
        row.setMinimumHeight(px(26));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(3), 0, px(3));
        TextView key = print(label, 13, secondary, 400);
        key.setPadding(0, 0, px(9), 0);
        row.addView(key, new LayoutParams(-2, -2));
        addView(row, new LayoutParams(-1, -2));
        return row;
    }

    void pair(String label, String value) {
        TextView result = print(value, 13.5f, ink, 500);
        result.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        result.setFontFeatureSettings("tnum");
        line(label).addView(result, new LayoutParams(0, -2, 1));
    }

    void total(String key, String value) {
        perforation = divider(false, 10, 8);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = print(key, 15, ink, 700);
        label.setPadding(0, 0, px(6), 0);
        row.addView(label, new LayoutParams(-2, -2));
        TextView amount = print(value, 28, ink, 800);
        amount.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        amount.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        amount.setMaxLines(1);
        amount.setAutoSizeTextTypeUniformWithConfiguration(px(10), Math.max(px(28), (int) amount.getTextSize()),
                Math.max(1, px(.5f)), TypedValue.COMPLEX_UNIT_PX);
        row.addView(amount, new LayoutParams(0, px(40), 1));
        addView(row, new LayoutParams(-1, -2));
    }

    void finish() {
        divider(true, 8, 12);
        // Print marks on both sides of the personal copy leave the scanner's quiet zones blank.
        LinearLayout stub = new LinearLayout(getContext());
        stub.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(getContext());
        logo.setImageResource(R.drawable.ic_launcher_monochrome);
        logo.setColorFilter(secondary);
        logo.setScaleX(1.8f);
        logo.setScaleY(1.8f);
        logo.setAlpha(.81f);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        stub.setClipChildren(false);
        stub.addView(logo, new LayoutParams(px(36), px(36)));
        LinearLayout number = new LinearLayout(getContext());
        number.setOrientation(VERTICAL);
        number.setGravity(Gravity.CENTER);
        int width = Math.min(px(190), px(128 + 5 * serial.length()));
        number.addView(new Barcode(getContext(), serial, ink), new LayoutParams(width, px(26)));
        TextView code = print("NO. " + serial, 11, secondary, 500);
        code.setTypeface(Typeface.MONOSPACE);
        code.setGravity(Gravity.CENTER);
        code.setLetterSpacing(.10f);
        code.setMaxLines(1);
        code.setAutoSizeTextTypeUniformWithConfiguration(px(7), px(11), 1, TypedValue.COMPLEX_UNIT_PX);
        code.setContentDescription("本地凭条编号 " + serial);
        LayoutParams caption = new LayoutParams(-1, px(16));
        caption.topMargin = px(3);
        number.addView(code, caption);
        stub.addView(number, new LayoutParams(0, -2, 1));
        TextView copy = print("个人\n留存", 10, secondary, 600);
        copy.setGravity(Gravity.CENTER);
        copy.setLetterSpacing(.04f);
        copy.setAutoSizeTextTypeUniformWithConfiguration(px(7), px(10), 1, TypedValue.COMPLEX_UNIT_PX);
        android.graphics.drawable.GradientDrawable border = new android.graphics.drawable.GradientDrawable();
        border.setCornerRadius(px(3));
        border.setStroke(Math.max(1, px(.72f)), secondary);
        copy.setBackground(border);
        copy.setAlpha(.84f);
        LayoutParams mark = new LayoutParams(px(31), px(31));
        mark.leftMargin = px(5);
        stub.addView(copy, mark);
        addView(stub, new LayoutParams(-1, -2));
    }

    static PaperReceipt section(Context host, String name, String count, String summary) {
        PaperReceipt paper = new PaperReceipt(host);
        int margin = paper.edge + paper.px(16);
        paper.setPadding(margin, margin, margin, paper.edge + paper.px(12));
        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = paper.print(name, 16, paper.ink, 800);
        title.setLetterSpacing(.06f);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        head.addView(title, new LayoutParams(0, -2, 1));
        TextView quantity = paper.print(count, 12, paper.secondary, 600);
        quantity.setTypeface(Typeface.MONOSPACE);
        head.addView(quantity);
        paper.addView(head, new LayoutParams(-1, -2));
        if (!summary.isEmpty()) {
            TextView description = paper.print(summary, 12.5f, paper.secondary, 400);
            description.setPadding(0, paper.px(5), 0, 0);
            paper.addView(description, new LayoutParams(-1, -2));
        }
        paper.perforation = paper.divider(false, 11, 3);
        return paper;
    }

    void separator() {
        View line = divider(false, 1, 1);
        line.setAlpha(.33f);
    }

    private View divider(boolean solid, int before, int after) {
        View line = new View(getContext()) {
            @Override protected void onDraw(Canvas canvas) {
                brush.setShader(null);
                brush.setStyle(Paint.Style.STROKE);
                brush.setColor(solid ? ink : secondary);
                brush.setStrokeWidth(Math.max(1f, unit * .62f));
                float y = getHeight() * .5f;
                if (solid) {
                    canvas.drawLine(0, y - unit, getWidth(), y - unit, brush);
                    canvas.drawLine(0, y + unit, getWidth(), y + unit, brush);
                } else {
                    int count = Math.max(1, Math.round(getWidth() / (6 * unit)));
                    float step = getWidth() / (float) count;
                    for (int i = 0; i < count; i++) {
                        canvas.drawLine(i * step, y, (i + .57f) * step, y, brush);
                    }
                }
            }
        };
        LayoutParams size = new LayoutParams(-1, px(solid ? 3 : 2));
        size.setMargins(0, px(before), 0, px(after));
        addView(line, size);
        return line;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int cut = perforation == null ? -1 : (perforation.getTop() + perforation.getBottom()) / 2;
        if (!changed && lastCut == cut && surface != null) return;
        lastCut = cut;
        float left = edge, right = r - l - edge, top = edge, bottom = b - t - edge;
        float radius = px(5);
        int teeth = Math.max(1, Math.round((right - left) / (6f * unit)));
        float step = (right - left) / teeth;
        paper.rewind();
        paper.moveTo(left, top);
        for (int i = 0; i < teeth; i++) {
            paper.lineTo(left + (i + .5f) * step, top + step * .42f);
            paper.lineTo(left + (i + 1) * step, top);
        }
        if (cut > 0) {
            paper.lineTo(right, cut - radius);
            paper.arcTo(right - radius, cut - radius, right + radius, cut + radius, -90, -180, false);
        }
        paper.lineTo(right, bottom);
        for (int i = 0; i < teeth; i++) {
            paper.lineTo(right - (i + .5f) * step, bottom - step * .42f);
            paper.lineTo(right - (i + 1) * step, bottom);
        }
        if (cut > 0) {
            paper.lineTo(left, cut + radius);
            paper.arcTo(left - radius, cut - radius, left + radius, cut + radius, 90, -180, false);
        }
        paper.close();
        surface = new LinearGradient(left, top, right, top, dark
                ? new int[]{0xff302f30, 0xff353537, 0xff323235, 0xff303033, 0xff343436, 0xff2b2b2e}
                : new int[]{0xfff2efe6, 0xfffffdf6, 0xfffcfaf4, 0xfffaf8f0, 0xfffffdf6, 0xffeeeae0},
                new float[]{0, .04f, .31f, .71f, .965f, 1}, Shader.TileMode.CLAMP);
        folds = new LinearGradient(left, top, left + unit * 13, bottom,
                new int[]{0x1fffffff, 0x00ffffff, 0x00000000, 0x070c0810, 0x3bffffff,
                        0x00ffffff, 0x00000000, 0x050c0810, 0x26ffffff, 0x00ffffff, 0x08000000},
                new float[]{0, .06f, .28f, .344f, .35f, .377f, .63f, .71f, .715f, .75f, 1}, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        brush.setStyle(Paint.Style.FILL);
        brush.setShader(null);
        brush.setColor(dark ? 0xff313133 : 0xfffcfaf4);
        brush.setShadowLayer(unit * 7f, 0, unit * 4f, dark ? 0x73000000 : 0x36241609);
        canvas.drawPath(paper, brush);
        brush.setShadowLayer(unit * 1.3f, 0, unit * .8f, 0x2125160b);
        canvas.drawPath(paper, brush);
        brush.clearShadowLayer();
        brush.setShader(surface);
        canvas.drawPath(paper, brush);
        brush.setShader(folds);
        brush.setAlpha(dark ? 46 : 205);
        canvas.drawPath(paper, brush);
        brush.setShader(fibers);
        brush.setAlpha(255);
        canvas.drawPath(paper, brush);
        brush.setShader(null);
    }

    private static Bitmap grain() {
        int size = 128;
        Bitmap tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Random random = new Random(43);
        int[] pixels = new int[size * size];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = random.nextInt(10) << 24 | (random.nextBoolean() ? 0x00352417 : 0x00ffffff);
        }
        tile.setPixels(pixels, 0, size, 0, 0, size, size);
        return tile;
    }

    private int px(float value) { return Math.round(value * unit); }

    private final class Seal extends View {
        private final String label;
        private final Paint stamp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path star = new Path();

        Seal(Context host, String label, boolean settled) {
            super(host);
            this.label = label;
            setContentDescription(label);
            stamp.setColor(settled ? (dark ? 0xe379dac3 : 0xe01a7566) : (dark ? 0xe5ff9585 : 0xe2b63c2f));
            stamp.setTypeface(ReferenceAssets.text(host, 800));
            stamp.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < 10; i++) {
                double angle = Math.PI * (.2 * i - .5);
                float radius = i % 2 == 0 ? 4.7f : 2.15f;
                float x = (float) Math.cos(angle) * radius;
                float y = (float) Math.sin(angle) * radius - 16;
                if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
            }
            star.close();
        }

        @Override protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(getWidth() * .5f, getHeight() * .5f);
            float scale = Math.min(getWidth(), getHeight()) / 68f;
            canvas.scale(scale, scale);
            canvas.rotate(-12f);
            stamp.setStyle(Paint.Style.STROKE);
            stamp.setStrokeWidth(1.45f);
            canvas.drawCircle(0, 0, 31, stamp);
            stamp.setStrokeWidth(.7f);
            canvas.drawCircle(0, 0, 28.4f, stamp);
            canvas.drawLine(-24, -9, 24, -9, stamp);
            canvas.drawLine(-24, 9, 24, 9, stamp);
            stamp.setStyle(Paint.Style.FILL);
            canvas.drawPath(star, stamp);
            canvas.drawCircle(-10, -16, 1.1f, stamp);
            canvas.drawCircle(10, -16, 1.1f, stamp);
            stamp.setTextSize(14f);
            if (stamp.measureText(label) > 49) stamp.setTextSize(14f * 49 / stamp.measureText(label));
            canvas.drawText(label, 0, -(stamp.ascent() + stamp.descent()) / 2, stamp);
            stamp.setTextSize(6.8f);
            canvas.drawText("盔盔记账", 0, 19.2f, stamp);
            canvas.restoreToCount(save);
        }
    }

    /** Code 39 bars encode only the local receipt number printed below. No balance or account identifiers. */
    private static final class Barcode extends View {
        private static final int[] PATTERNS = {0x034, 0x121, 0x061, 0x160, 0x031, 0x130, 0x070, 0x025, 0x124, 0x064};
        private final String serial;
        private final Paint bars = new Paint();

        Barcode(Context context, String serial, int color) {
            super(context);
            this.serial = serial;
            bars.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float unit = getWidth() / (float) ((serial.length() + 2) * 16 - 1);
            int position = 0;
            for (int i = -1; i <= serial.length(); i++) {
                int code = i < 0 || i == serial.length() ? 0x094 : PATTERNS[serial.charAt(i) - '0'];
                for (int bit = 8; bit >= 0; bit--) {
                    int end = position + ((code & (1 << bit)) != 0 ? 3 : 1);
                    if ((bit & 1) == 0) {
                        canvas.drawRect(Math.round(position * unit), 0, Math.round(end * unit), getHeight(), bars);
                    }
                    position = end;
                }
                position++;
            }
        }
    }
}
