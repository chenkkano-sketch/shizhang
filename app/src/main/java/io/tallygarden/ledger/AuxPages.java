package io.tallygarden.ledger;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

final class AuxPages {
    private static final int WHITE = 0xfffdfdfd;
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff66676d;
    private static final int PLACEHOLDER = 0xff92939a;
    private static final String GREETING = "想查哪笔账？试试「最近7天外卖花了多少」，再追问「上周呢」或「最大的一笔」。";
    private static final ExecutorService QUERIES = Executors.newSingleThreadExecutor();

    private final Context context;
    private final LedgerAssistant assistant;
    private Future<?> query;

    AuxPages(Context context, List<Ledger.Entry> entries, List<Ledger.Account> accounts,
            List<Ledger.Rule> rules, long budgetCents, JSONObject retainedTransactions) {
        this.context = context;
        ExchangeRates rates = new ExchangeRates(context);
        String preferred = ThemeColors.settings(context).getString(ReplicaSettings.BASE_CURRENCY, "CNY");
        assistant = new LedgerAssistant(entries, accounts, rules, budgetCents, retainedTransactions,
                rates::rate, rates.hasRate(preferred) ? preferred : "CNY");
    }

    void assistant(LinearLayout parent, Runnable back, View backdrop) {
        AiGateway.Config aiConfig = AiGateway.config(context);
        boolean cloud = aiConfig.keyPresent && ThemeColors.settings(context).getBoolean(ReplicaSettings.AI_ONLINE, false)
                && ThemeColors.settings(context).getBoolean(ReplicaSettings.NETWORK_ENABLED, false);
        parent.setFocusableInTouchMode(true);
        // The header and composer are siblings of the clipped message viewport.
        LinearLayout screen = column();
        parent.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout header = row();
        header.setGravity(Gravity.TOP);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        padding(header, 16, 10, 16, 8);
        GlassSurface goBack = new GlassSurface(context, 24);
        goBack.styleControl(false);
        goBack.setBackdrop(backdrop);
        goBack.setContentDescription("返回");
        Icon arrow = new Icon("back", INK);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        goBack.addView(arrow, new FrameLayout.LayoutParams(-1, -1));
        header.addView(goBack, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout title = column();
        TextView heading = text("助手", 20, INK, true);
        heading.setTypeface(ReferenceAssets.text(context, 700));
        title.addView(heading);
        title.setTranslationY(-dp(2));
        TextView online = text(cloud ? AiGateway.providerLabel(aiConfig.provider) + " · 联网问答"
                : "本机问答 · 不联网", 13, MUTED, false);
        online.setLetterSpacing(.026f);
        LinearLayout.LayoutParams detail = new LinearLayout.LayoutParams(-2, -2);
        detail.topMargin = dp(1);
        title.addView(online, detail);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.setMarginStart(dp(14));
        header.addView(title, titleParams);
        screen.addView(header);

        ListView messages = new ListView(context) {
            @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                // Keep the latest reply above the IME unless the reader scrolled back.
                boolean pinned = height < oldHeight && getChildCount() > 0
                        && getLastVisiblePosition() == getCount() - 1
                        && getChildAt(getChildCount() - 1).getBottom() <= oldHeight + dp(4);
                super.onSizeChanged(width, height, oldWidth, oldHeight);
                if (pinned) setSelectionFromTop(getCount() - 1, 0);
            }
        };
        messages.setDivider(null);
        messages.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        messages.setVerticalScrollBarEnabled(false);
        messages.setOverScrollMode(View.OVER_SCROLL_NEVER);
        messages.setClipChildren(true);
        messages.setClipToPadding(true);
        messages.setFocusable(false);
        Transcript thread = new Transcript();
        messages.setAdapter(thread);
        screen.addView(messages, new LinearLayout.LayoutParams(-1, 0, 1));
        messages.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) {
                if (query != null) query.cancel(true);
            }
        });

        HorizontalScrollView hints = new HorizontalScrollView(context);
        hints.setHorizontalScrollBarEnabled(false);
        hints.setClipToPadding(false);
        LinearLayout questions = row();
        padding(questions, 16, 0, 16, 0);
        hints.addView(questions, new HorizontalScrollView.LayoutParams(-2, dp(44)));
        screen.addView(hints, new LinearLayout.LayoutParams(-1, dp(44)));

        LinearLayout composer = row();
        padding(composer, 16, 10, 16, 12);
        EditText field = input("问问你的账本...", 16, EditorInfo.IME_ACTION_SEND);
        field.setLetterSpacing(.033f);
        padding(field, 18, 0, 16, 0);
        field.setBackground(round(WHITE, 28));
        softShadow(field, 5);
        composer.addView(field, new LinearLayout.LayoutParams(0, dp(52), 1));
        Icon send = new Icon("send", Color.WHITE);
        send.setBackground(ripple(0x44ffffff, INK, 26));
        send.setContentDescription("发送");
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(52), dp(52));
        sendParams.setMarginStart(dp(10));
        composer.addView(send, sendParams);
        screen.addView(composer);

        goBack.setOnClickListener(view -> {
            hideKeyboard(field);
            back.run();
        });
        Consumer<String> ask = question -> {
            String trimmed = question.trim();
            if (trimmed.isEmpty() || !send.isEnabled()) return;
            field.setText("");
            hideKeyboard(field);
            parent.requestFocus();
            send.setEnabled(false);
            send.setAlpha(.5f);
            thread.ask(messages, trimmed);
            Handler main = messages.getHandler();
            query = QUERIES.submit(() -> {
                LedgerAssistant.Reply reply = localReply(trimmed);
                if (Thread.currentThread().isInterrupted()) return;
                main.post(() -> {
                    if (!messages.isAttachedToWindow()) return;
                    Consumer<String> finish = response -> {
                        if (!messages.isAttachedToWindow()) return;
                        thread.reply(messages, response);
                        send.setEnabled(true);
                        send.setAlpha(1f);
                    };
                    if (!cloud || reply.aggregate == null) {
                        finish.accept(reply.text);
                        return;
                    }
                    if (!reply.aggregate.isEmpty()) thread.reply(messages, reply.text + "\n\n正在联网分析…");
                    AiGateway.answer(context, aiConfig, trimmed, reply.aggregate, finish,
                            error -> finish.accept(error + "。\n\n" + reply.text));
                });
            });
        };
        send.setOnClickListener(view -> ask.accept(field.getText().toString()));
        field.setOnEditorActionListener((view, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEND && (event == null || event.getKeyCode() != KeyEvent.KEYCODE_ENTER
                    || event.getAction() != KeyEvent.ACTION_DOWN)) return false;
            ask.accept(field.getText().toString());
            return true;
        });
        for (String item : new String[]{"这个月花了多少？", "预算还剩多少？", "钱都花哪了？",
                "今天花了多少？", "还有哪些固定支出？", "账户余额多少？"}) {
            TextView suggestion = text(item, 14, INK, true);
            padding(suggestion, 15, 0, 15, 0);
            suggestion.setLetterSpacing(.012f);
            suggestion.setGravity(Gravity.CENTER);
            suggestion.setSingleLine(true);
            suggestion.setBackground(ripple(0x1a000000, WHITE, 24, 0xffe8e8e9));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(44));
            params.setMarginEnd(dp(8));
            questions.addView(suggestion, params);
            suggestion.setOnClickListener(view -> ask.accept(item));
        }
        parent.requestFocus();
    }

    private LedgerAssistant.Reply localReply(String question) {
        try {
            return assistant.answer(question, LocalDate.now());
        } catch (RuntimeException failure) {
            // A failed worker must still complete the pending row and unlock the composer.
            return LedgerAssistant.Reply.local("这次没能完成查询，请换个说法再试。");
        }
    }

    // A turn is always a question followed by one reply. Updating the placeholder
    // keeps the same row and doesn't remeasure the entire conversation.
    private final class Transcript extends BaseAdapter {
        private final List<String> rows = new ArrayList<>();

        Transcript() { rows.add(GREETING); }

        void ask(ListView list, String question) {
            rows.add(ThemeColors.mask(context, question));
            rows.add("正在查账…");
            notifyDataSetChanged();
            list.setSelectionFromTop(rows.size() - 1, 0);
        }

        void reply(ListView list, String answer) {
            int last = rows.size() - 1;
            boolean following = list.getLastVisiblePosition() >= last || !list.canScrollVertically(1);
            rows.set(last, ThemeColors.mask(context, answer));
            notifyDataSetChanged();
            if (following) list.setSelectionFromTop(last, 0);
        }

        @Override public int getCount() { return rows.size(); }
        @Override public String getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return position % 2; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            FrameLayout row = (FrameLayout) recycled;
            if (row == null) {
                boolean outgoing = getItemViewType(position) == 1;
                row = new FrameLayout(context);
                padding(row, 16, 5, 16, 5);
                row.setClipToPadding(false);
                TextView bubble = text("", 15.25f, outgoing ? Color.WHITE : INK, false);
                padding(bubble, 15, 12, 15, 13);
                bubble.setLetterSpacing(.025f);
                bubble.setLineSpacing(dp(1), 1f);
                GradientDrawable shape = round(outgoing ? INK : WHITE, 20);
                float corner = dp(20), tail = dp(6);
                shape.setCornerRadii(new float[]{corner, corner, corner, corner,
                        outgoing ? tail : corner, outgoing ? tail : corner,
                        outgoing ? corner : tail, outgoing ? corner : tail});
                bubble.setBackground(shape);
                if (!outgoing) softShadow(bubble, 5);
                row.addView(bubble, new FrameLayout.LayoutParams(-2, -2, outgoing ? Gravity.END : Gravity.START));
            }
            TextView bubble = (TextView) row.getChildAt(0);
            int width = parent.getWidth() > 0 ? parent.getWidth() : parent.getMeasuredWidth();
            if (width > 0) bubble.setMaxWidth(Math.round(width * .8f));
            bubble.setText(getItem(position));
            return row;
        }
    }

    private void hideKeyboard(EditText input) {
        InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    private EditText input(String placeholder, float size, int action) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
        input.setTextSize(size);
        input.setTypeface(ReferenceAssets.text(context, 400));
        input.setTextColor(ThemeColors.text(context, INK));
        input.setHintTextColor(PLACEHOLDER);
        input.setHint(placeholder);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setIncludeFontPadding(false);
        input.setBackgroundColor(Color.TRANSPARENT);
        padding(input, 0, 0, 0, 0);
        return input;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(ThemeColors.mask(context, value));
        view.setTextSize(size);
        view.setTextColor(ThemeColors.text(context, color));
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(context, bold ? 600 : 400));
        return view;
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private LinearLayout row() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        return group;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ThemeColors.surface(context, color));
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable ripple(int ripple, int background, int radius) {
        return ripple(ripple, background, radius, Color.TRANSPARENT);
    }

    private RippleDrawable ripple(int ripple, int background, int radius, int border) {
        GradientDrawable surface = round(background, radius);
        if (border != Color.TRANSPARENT) surface.setStroke(dp(1), border);
        return new RippleDrawable(ColorStateList.valueOf(ripple), surface, round(Color.WHITE, radius));
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private void softShadow(View view, float depth) {
        view.setElevation(dp(depth));
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(0x42000000);
            view.setOutlineSpotShadowColor(0x35000000);
        }
    }

    private int dp(float points) {
        return Math.round(points * context.getResources().getDisplayMetrics().density);
    }

    private final class Icon extends View {
        private final String shape;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(String shape, int color) {
            super(context);
            this.shape = shape;
            ink.setColor(color);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.8f);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = Math.min(Math.min(getWidth(), getHeight()), dp(24));
            int save = canvas.save();
            canvas.translate((getWidth() - width) / 2, (getHeight() - width) / 2);
            canvas.scale(width / 24, width / 24);
            switch (shape) {
                case "back":
                    poly(canvas, 11, 6.4f, 5.4f, 12, 11, 17.6f);
                    canvas.drawLine(5.8f, 12, 19, 12, ink);
                    break;
                case "send":
                    poly(canvas, 6, 11.3f, 12, 5.3f, 18, 11.3f);
                    canvas.drawLine(12, 5.8f, 12, 19.2f, ink);
                    break;
                default:
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void poly(Canvas canvas, float... points) {
            path.reset();
            path.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
            canvas.drawPath(path, ink);
        }
    }
}
