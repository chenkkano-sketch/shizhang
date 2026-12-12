package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteConstraintException;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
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
import android.view.View;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AccountEditor {
    private static final int PAPER = 0xfff1f1f3, INK = 0xff1c1c1e, WHITE = 0xfffefefe;
    private static final int CHIP = 0xffefeff2, GREY = 0xff68696e, HINT = 0xff94959a;
    private static final int BLUE = 0xff1065da;
    private static final int PHOTO_REQUEST = 5172;
    private static final Pattern BILL_CARD = Pattern.compile("^(.+?)(?:储蓄卡|借记卡|信用卡)?[（(]([0-9]{4})[)）]$");
    private static final Map<Activity, WeakReference<AccountEditor>> OPEN_EDITORS = new WeakHashMap<>();
    private static final String[][] TYPES = {
            {"储蓄卡", "信用卡", "花呗白条"}, {"借记卡", "虚拟卡", "Apple Store"}, {"钱包", "其他"}
    };
    private static final String[][] CURRENCIES = {
            {"CNY", "USD", "EUR"}, {"GBP", "HKD", "TWD"}, {"JPY", "KRW"}, {"CAD", "TRY"}
    };
    private static final String[][] CRYPTO = {{"USDT", "USDC", "BTC", "ETH"}, {"SOL", "BNB"}};
    private static final String[][] CURRENCY_LABELS = {
            {"CNY", "¥ 人民币", "¥"}, {"USD", "$ 美元", "$"}, {"EUR", "€ 欧元", "€"},
            {"GBP", "£ 英镑", "£"}, {"HKD", "HK$ 港币", "HK$"}, {"TWD", "NT$ 新台币", "NT$"},
            {"JPY", "JP¥ 日元", "JP¥"}, {"KRW", "₩ 韩元", "₩"}, {"CAD", "CA$ 加拿大元", "CA$"},
            {"TRY", "₺ 土耳其里拉", "₺"}
    };
    private static final String[][] ICONS = {
            {"招商银行", "工行信用卡", "建设银行", "农业银行", "邮储银行"},
            {"支付宝", "微信", "QQ", "G Pay", "VISA"},
            {"Mastercard", "京东金融", "OKX", "Plasma", "App Store"}
    };
    private static final int[][] PALETTES = {
            {0xff4551a7, 0xff5566cc, 0xff27338a}, {0xffba2441, 0xffd8344b, 0xff8c1226},
            {0xff2375df, 0xff3a8dff, 0xff1556d4}, {0xff169c69, 0xff2bc36b, 0xff0b8f45},
            {0xff29292f, 0xff403d46, 0xff15131a}, {0xffdc792e, 0xffffad59, 0xffb94216},
            {0xffe7edee, 0xffddf4ee, 0xffe6e0fa}, {0xfff2e9ed, 0xfffbe7de, 0xffe7e3fb},
            {0xff744da0, 0xff4050e3, 0xff16249f}, {0xff597679, 0xff403d46, 0xff15131a}
    };

    static final class Draft {
        final long id, opening, currentBalance;
        final String name, type, suffix, currency, icon;
        final int color;
        final boolean trackBalance;
        final Integer colorEnd;
        final Boolean darkText;
        final Ledger.CardTerms cardTerms;

        Draft(long id, long opening, long currentBalance, String name, String type, String suffix, String currency, String icon,
              int color, boolean trackBalance, Integer colorEnd, Boolean darkText, Ledger.CardTerms cardTerms) {
            this.id = id;
            this.opening = opening;
            this.currentBalance = currentBalance;
            this.name = name;
            this.type = type;
            this.suffix = suffix;
            this.currency = currency;
            this.icon = icon;
            this.color = color;
            this.trackBalance = trackBalance;
            this.colorEnd = colorEnd;
            this.darkText = darkText;
            this.cardTerms = cardTerms;
        }

        Ledger.Account account() {
            return new Ledger.Account(id, name, opening, type, suffix, currency, icon, color, trackBalance,
                    colorEnd, darkText, cardTerms);
        }
    }

    private final Activity host;
    private final Ledger.Account existing;
    private final Consumer<Draft> onSave;
    private final Runnable onDelete;
    private final String deletionMessage;
    private final Dialog dialog;
    private final float scale;
    private final long startingBalance;
    private final int walletPosition;
    private final Map<String, TextView> typeChips = new HashMap<>(), currencyChips = new HashMap<>();
    private final Map<String, FrameLayout> iconPills = new HashMap<>();
    private final Map<Integer, View> swatches = new HashMap<>();
    private String type, currency, icon;
    private String importName, importSuffix = "";
    private int color;
    private boolean trackBalance;
    private Integer colorEnd;
    private Boolean darkText;
    private String cardMark;
    private Long creditLimit;
    private Integer creditDueDay;
    private long balance;
    private EditText nameField, suffixField;
    private FieldError nameError, suffixError;
    private PreviewCard preview;
    private LinearLayout balanceRow, limitRow, dueRow;
    private TextView balanceHeading, trackingTitle, trackingHelp, balanceLabel, balanceValue, limitValue, dueValue, paletteHint;
    private Toggle toggle;

    static Dialog show(Activity host, Ledger.Account account, Consumer<Draft> onSave) {
        return show(host, account, onSave, null);
    }

    static Dialog show(Activity host, Ledger.Account account, Consumer<Draft> onSave, Runnable onDelete) {
        return show(host, account, account == null ? 0 : account.opening, onSave, onDelete);
    }

    static Dialog show(Activity host, Ledger.Account account, long balance, Consumer<Draft> onSave, Runnable onDelete) {
        return show(host, account, balance, onSave, onDelete, "");
    }

    static Dialog show(Activity host, Ledger.Account account, long balance, Consumer<Draft> onSave,
                       Runnable onDelete, String deletionMessage) {
        return show(host, account, balance, 0, onSave, onDelete, deletionMessage);
    }

    static Dialog show(Activity host, Ledger.Account account, long balance, int walletPosition, Consumer<Draft> onSave,
                       Runnable onDelete, String deletionMessage) {
        return new AccountEditor(host, account, balance, walletPosition, onSave, onDelete, deletionMessage).open();
    }

    static Dialog forImport(Activity host, BillImport.Source source, String method, Consumer<Ledger.Account> select) {
        AccountEditor editor = new AccountEditor(host, null, 0, 0, draft -> select.accept(draft.account()), null, "");
        boolean wallet = method == null || method.isEmpty() || method.startsWith("零钱") || method.startsWith("余额");
        editor.importName = wallet ? source.label + (method == null || method.isEmpty() ? "钱包" : method) : method;
        if (wallet) editor.type = "钱包";
        else if (method.contains("信用卡")) editor.type = "信用卡";
        else if (method.contains("借记卡")) editor.type = "借记卡";
        else if (method.contains("花呗") || method.contains("白条")) editor.type = "花呗白条";
        editor.icon = source.label;
        for (String bank : ICONS[0]) if (editor.importName.contains(bank)) editor.icon = bank;
        Matcher card = BILL_CARD.matcher(editor.importName);
        if (!wallet && card.matches()) {
            editor.importName = card.group(1).trim();
            editor.importSuffix = card.group(2);
        }
        int[] palette = PALETTES[source == BillImport.Source.WECHAT ? 3 : 2];
        editor.color = palette[1];
        editor.colorEnd = palette[2];
        return editor.open();
    }

    static boolean handleActivityResult(Activity host, int requestCode, int resultCode, Intent data) {
        if (requestCode != PHOTO_REQUEST) return false;
        WeakReference<AccountEditor> reference = OPEN_EDITORS.get(host);
        AccountEditor editor = reference == null ? null : reference.get();
        if (editor == null || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        try {
            host.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Some document providers grant only a temporary read permission.
        }
        editor.icon = uri.toString();
        editor.refreshAppearance();
        return true;
    }

    private AccountEditor(Activity host, Ledger.Account account, long initialBalance, int walletPosition, Consumer<Draft> onSave,
                          Runnable onDelete, String deletionMessage) {
        this.host = host;
        this.existing = account;
        this.onSave = onSave;
        this.onDelete = onDelete;
        this.deletionMessage = deletionMessage;
        this.balance = initialBalance;
        this.startingBalance = initialBalance;
        this.walletPosition = walletPosition;
        int width = host.getWindow().getDecorView().getWidth();
        this.scale = (width > 0 ? width : host.getResources().getDisplayMetrics().widthPixels) / 1080f;
        this.type = account == null ? "储蓄卡" : fallback(account.type, "储蓄卡");
        this.currency = account == null ? "CNY" : fallback(account.currency, "CNY");
        this.icon = account == null ? ICONS[0][0] : fallback(account.icon, inferIcon(account.name));
        if (account == null) {
            int[] first = PALETTES[1];
            this.color = first[1];
            this.colorEnd = first[2];
            this.darkText = false;
        } else {
            this.color = account.color;
            this.colorEnd = account.colorEnd;
            this.darkText = account.darkText;
            this.cardMark = account.cardTerms.mark;
            this.creditLimit = account.cardTerms.limit;
            this.creditDueDay = account.cardTerms.dueDay;
        }
        this.trackBalance = account == null || account.trackBalance;
        this.dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
    }

    private Dialog open() {
        ScrollView scroll = new ScrollView(host);
        scroll.setBackgroundColor(PAPER);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setFocusableInTouchMode(true);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        add(content, header(), 102, 0, 138);
        preview = new PreviewCard(false);
        add(content, preview, 54, 48, 528);
        add(content, fields(), 54, 48, -2);
        add(content, button(importName == null ? "保存" : "使用此账户", 46, WHITE, INK, 75, this::save), 60, 48, 168);
        if (existing != null && onDelete != null) {
            add(content, button("删除账户", 44, 0xffb83227, Color.TRANSPARENT, 40, this::delete), 19, 48, 107);
        }
        add(content, new View(host), 0, 0, 38);
        refreshAppearance();
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(PAPER);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        }
        dialog.setOnDismissListener(popup -> OPEN_EDITORS.remove(host));
        dialog.show();
        OPEN_EDITORS.put(host, new WeakReference<>(this));
        if (window != null) window.setLayout(-1, -1);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int bottom = Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                view.setPadding(bars.left, 0, bars.right, bottom);
                content.setPadding(0, Math.max(0, bars.top - px(72)), 0, 0);
                return insets;
            });
            scroll.requestApplyInsets();
        }
        content.requestFocus();
        return dialog;
    }

    private View header() {
        LinearLayout row = row();
        pad(row, 54, 0, 54, 0);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        float density = host.getResources().getDisplayMetrics().density;
        GlassSurface back = new GlassSurface(host, px(69) / density);
        back.setTint(0xf2ffffff);
        back.setSoftShadow(px(24) / density, 0xff514656);
        back.setContentDescription("返回");
        back.setOnClickListener(view -> dialog.dismiss());
        Mark arrow = new Mark("back", INK);
        back.addView(arrow, new FrameLayout.LayoutParams(px(59), px(59), Gravity.CENTER));
        row.addView(back, new LinearLayout.LayoutParams(px(138), px(138)));
        TextView title = text(importName != null ? "新建账户" : existing == null ? "添加账户" : "编辑账户", 53, INK, true);
        title.setTypeface(ReferenceAssets.text(host, 700));
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(-2, -2);
        titleSize.leftMargin = px(45);
        row.addView(title, titleSize);
        if (importName != null) {
            row.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
            row.addView(button("使用此账户", 40, WHITE, BLUE, 64, this::save),
                    new LinearLayout.LayoutParams(px(286), px(122)));
        }
        return row;
    }

    private View fields() {
        LinearLayout body = column();
        body.setBackground(shape(WHITE, 76));
        body.setElevation(px(10));
        pad(body, 48, 48, 48, 48);
        String name = existing == null ? "" : existing.name;
        nameField = edit(importName == null ? name : importName, "名称，比如「招商银行」「美国区」", false, 30);
        if (importName != null) nameField.setSelectAllOnFocus(true);
        suffixField = edit(existing == null ? importSuffix : fallback(existing.suffix, ""), "卡号后四位（可不填）", true, 4);
        add(body, nameField, 0, 0, 168);
        nameError = new FieldError(body, nameField);
        add(body, suffixField, 30, 0, 168);
        suffixError = new FieldError(body, suffixField);
        nameField.addTextChangedListener(observe(() -> preview.update()));
        suffixField.addTextChangedListener(observe(() -> preview.update()));
        section(body, "类型", 45);
        add(body, chips(TYPES, typeChips, false), 36, 0, -2);
        if (importName == null) {
            section(body, "币种", 45);
            add(body, chips(CURRENCIES, currencyChips, true), 36, 0, -2);
            TextView subtitle = text("虚拟币", 36, GREY, false);
            add(body, subtitle, 47, 8, 58);
            add(body, chips(CRYPTO, currencyChips, true), 18, 0, -2);
        } else {
            section(body, "币种　¥ 人民币", 45);
            add(body, text("确认导入时才会创建这个账户。", 36, GREY, false), 14, 0, -2);
        }
        balanceHeading = section(body, "余额", 45);
        add(body, balanceFields(), 49, 0, -2);
        add(body, titledAction("图标", null, "相册选图", "photo", this::pickPhoto), 45, 0, 80);
        add(body, icons(), 38, 0, -2);
        LinearLayout paletteHeading = titledAction("卡面", "配 香槟珍珠膜", "预览贴膜", "layers", this::previewFoil);
        paletteHint = (TextView) paletteHeading.getChildAt(1);
        add(body, paletteHeading, 47, 0, 80);
        add(body, palette(), 31, 0, -2);
        return body;
    }

    private View chips(String[][] labels, Map<String, TextView> views, boolean money) {
        LinearLayout rows = column();
        for (String[] line : labels) {
            LinearLayout row = row();
            for (String key : line) {
                String label = money ? currencyLabel(key, 1) : key;
                TextView chip = button(label, 44, INK, CHIP, 60, () -> {
                    if (money) {
                        if (!currency.equals(key)) {
                            ExchangeRates rates = new ExchangeRates(host);
                            if (balance != 0 && rates.hasRate(currency) && rates.hasRate(key)) {
                                balance = rates.convert(balance, currency, key);
                            }
                            currency = key;
                        }
                    } else {
                        if (key.equals("Apple Store") && !type.equals(key)) trackBalance = false;
                        if (existing == null && Ledger.Account.isCreditType(key) && !Ledger.Account.isCreditType(type)) {
                            balance = Math.min(0, balance);
                        }
                        type = key;
                    }
                    refreshAppearance();
                });
                int width = Math.round(chip.getPaint().measureText(label)) + px(86);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, px(120));
                if (row.getChildCount() > 0) params.leftMargin = px(24);
                row.addView(chip, params);
                views.put(key, chip);
            }
            add(rows, row, rows.getChildCount() == 0 ? 0 : 24, 0, 120);
        }
        return rows;
    }

    private View balanceFields() {
        LinearLayout content = column();
        LinearLayout track = row();
        LinearLayout wording = column();
        trackingTitle = text("", 44, INK, true);
        wording.addView(trackingTitle);
        trackingHelp = text("", 36, GREY, false);
        trackingHelp.setLineSpacing(px(9), 1);
        add(wording, trackingHelp, 7, 0, -2);
        track.addView(wording, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = new Toggle();
        toggle.setContentDescription("跟踪余额");
        toggle.setOnClickListener(view -> {
            trackBalance = !trackBalance;
            refreshAppearance();
            toggle.animate().scaleX(.93f).scaleY(.93f).setDuration(80).withEndAction(() ->
                    toggle.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
        });
        LinearLayout.LayoutParams switchSize = new LinearLayout.LayoutParams(px(156), px(100));
        switchSize.setMargins(px(45), 0, px(12), 0);
        track.addView(toggle, switchSize);
        content.addView(track);
        balanceLabel = text("", 45, GREY, false);
        balanceValue = text("", 50, INK, true);
        balanceValue.setTypeface(ReferenceAssets.numbers(host, 800));
        balanceRow = settingsRow(balanceLabel, balanceValue, this::editBalance);
        add(content, balanceRow, 30, 0, 156);
        limitValue = text("", 50, INK, true);
        limitValue.setTypeface(ReferenceAssets.numbers(host, 800));
        limitRow = settingsRow(text("信用额度", 45, GREY, false), limitValue, () ->
                WalletInputSheet.amount(host, "信用额度（填 0 = 不填）", currency, creditLimit == null ? 0 : creditLimit,
                        value -> {
                            creditLimit = value == 0 ? null : value;
                            refreshAppearance();
                        }));
        add(content, limitRow, 24, 0, 156);
        dueValue = text("", 50, INK, true);
        dueRow = settingsRow(text("还款日", 45, GREY, false), dueValue, () ->
                WalletInputSheet.dueDay(host, creditDueDay, day -> {
                    creditDueDay = day;
                    refreshAppearance();
                }));
        add(content, dueRow, 24, 0, 156);
        return content;
    }

    private LinearLayout settingsRow(TextView label, TextView value, Runnable action) {
        LinearLayout field = row();
        pad(field, 48, 0, 54, 0);
        field.setBackground(touch(CHIP, 48));
        field.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        field.addView(value);
        Mark arrow = new Mark("next", HINT);
        LinearLayout.LayoutParams arrowSize = new LinearLayout.LayoutParams(px(42), px(42));
        arrowSize.leftMargin = px(21);
        field.addView(arrow, arrowSize);
        field.setOnClickListener(view -> action.run());
        return field;
    }

    private LinearLayout titledAction(String heading, String hint, String action, String icon, Runnable clicked) {
        LinearLayout row = row();
        TextView title = text(heading, 41, GREY, true);
        row.addView(title);
        if (hint != null) {
            LinearLayout.LayoutParams hintSize = new LinearLayout.LayoutParams(-2, -2);
            hintSize.leftMargin = px(25);
            row.addView(text(hint, 35, HINT, false), hintSize);
        }
        row.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout capsule = row();
        capsule.setBackground(touch(CHIP, 42));
        pad(capsule, 28, 0, 28, 0);
        capsule.addView(new Mark(icon, GREY), new LinearLayout.LayoutParams(px(42), px(42)));
        TextView caption = text(action, 37, GREY, false);
        LinearLayout.LayoutParams captionSize = new LinearLayout.LayoutParams(-2, -2);
        captionSize.leftMargin = px(12);
        capsule.addView(caption, captionSize);
        capsule.setContentDescription(action);
        capsule.setOnClickListener(view -> clicked.run());
        row.addView(capsule, new LinearLayout.LayoutParams(-2, px(75)));
        return row;
    }

    private View icons() {
        LinearLayout pages = row();
        int firstPage = 0;
        for (String name : ICONS[2]) {
            if (name.equals(normalizeIcon(icon))) firstPage = 1;
        }
        final int openingPage = firstPage;
        HorizontalScrollView rail = new HorizontalScrollView(host) {
            private float touchStart;
            private int startPage;
            private boolean first = true;

            @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                super.onSizeChanged(w, h, oldW, oldH);
                if (w == 0) return;
                int page = first ? openingPage : oldW == 0 ? 0 : Math.round((float) getScrollX() / oldW);
                first = false;
                for (int p = 0; p < pages.getChildCount(); p++) {
                    View child = pages.getChildAt(p);
                    LinearLayout.LayoutParams width = (LinearLayout.LayoutParams) child.getLayoutParams();
                    if (width.width != w) {
                        width.width = w;
                        child.setLayoutParams(width);
                    }
                }
                post(() -> scrollTo(page * w, 0));
            }

            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    touchStart = event.getX();
                    startPage = getWidth() == 0 ? 0 : Math.round((float) getScrollX() / getWidth());
                }
                boolean handled = super.dispatchTouchEvent(event);
                if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && getWidth() > 0) {
                    float delta = touchStart - event.getX();
                    int current = Math.round((float) getScrollX() / getWidth());
                    int target = action == MotionEvent.ACTION_UP && Math.abs(delta) > px(108)
                            ? Math.max(0, Math.min(pages.getChildCount() - 1, startPage + (delta > 0 ? 1 : -1))) : current;
                    post(() -> smoothScrollTo(target * getWidth(), 0));
                }
                return handled;
            }
        };
        rail.setHorizontalScrollBarEnabled(false);
        rail.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rail.addView(pages, new FrameLayout.LayoutParams(-2, px(333)));
        LinearLayout page = null;
        for (int index = 0; index < ICONS.length; index++) {
            if (index % 2 == 0) {
                page = column();
                pages.addView(page, new LinearLayout.LayoutParams(px(888), -1));
            }
            LinearLayout row = row();
            for (String mark : ICONS[index]) {
                FrameLayout slot = new FrameLayout(host);
                FrameLayout disc = new FrameLayout(host);
                disc.addView(new Logo(mark), new FrameLayout.LayoutParams(px(123), px(123), Gravity.CENTER));
                slot.addView(disc, new FrameLayout.LayoutParams(px(150), px(150), Gravity.CENTER));
                slot.setContentDescription(mark);
                slot.setOnClickListener(view -> {
                    icon = mark;
                    refreshAppearance();
                });
                iconPills.put(mark, disc);
                row.addView(slot, new LinearLayout.LayoutParams(0, px(154), 1));
            }
            add(page, row, page.getChildCount() == 0 ? 0 : 25, 0, 154);
        }
        return rail;
    }

    private View palette() {
        LinearLayout rows = column();
        for (int first = 0; first < PALETTES.length; first += 4) {
            LinearLayout line = row();
            for (int col = 0; col < 4; col++) {
                int index = first + col;
                FrameLayout item = new FrameLayout(host);
                if (index < PALETTES.length) {
                    int[] palette = PALETTES[index];
                    int value = palette[0];
                    String mark = paletteMark(value);
                    item.setContentDescription(mark == null ? "卡面颜色 " + (index + 1)
                            : mark.equals("visa") ? "Visa 卡面" : "Mastercard 卡面");
                    if (mark != null) {
                        FrameLayout.LayoutParams markSize = new FrameLayout.LayoutParams(px(81), px(53),
                                Gravity.BOTTOM | Gravity.END);
                        markSize.setMargins(0, 0, px(14), px(10));
                        item.addView(WalletArtwork.cardMark(host, mark), markSize);
                    }
                    item.setOnClickListener(view -> {
                        color = palette[1];
                        colorEnd = palette[2];
                        darkText = WalletArtwork.palette("", "", 0, color, colorEnd, null).darkText;
                        cardMark = mark;
                        refreshAppearance();
                    });
                    swatches.put(value, item);
                }
                LinearLayout.LayoutParams swatchSize = new LinearLayout.LayoutParams(px(164), px(111));
                swatchSize.leftMargin = col == 0 ? 0 : px(35);
                line.addView(item, swatchSize);
            }
            add(rows, line, rows.getChildCount() == 0 ? 0 : 30, 0, 111);
        }
        return rows;
    }

    private void refreshAppearance() {
        refreshChips(typeChips, type);
        refreshChips(currencyChips, currency);
        for (Map.Entry<String, FrameLayout> entry : iconPills.entrySet()) {
            boolean selected = entry.getKey().equals(normalizeIcon(icon));
            GradientDrawable border = shape(WHITE, 80);
            if (selected) border.setStroke(px(6), BLUE);
            entry.getValue().setBackground(border);
            entry.getValue().setSelected(selected);
        }
        for (Map.Entry<Integer, View> entry : swatches.entrySet()) {
            int key = entry.getKey();
            int[] palette = colors(key);
            WalletArtwork.Palette swatch = WalletArtwork.palette("", "", 0, palette[1], palette[2], null);
            GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR, swatch.surface);
            surface.setCornerRadius(px(30));
            boolean selected = java.util.Objects.equals(cardMark, paletteMark(key))
                    && (key == color || palette[1] == color && (colorEnd == null || palette[2] == colorEnd));
            if (selected) surface.setStroke(px(7), BLUE);
            entry.getValue().setBackground(surface);
            entry.getValue().setSelected(selected);
        }
        boolean credit = Ledger.Account.isCreditType(type);
        suffixField.setVisibility(type.equals("Apple Store") ? View.GONE : View.VISIBLE);
        if (suffixField.getVisibility() == View.GONE) suffixError.clear();
        balanceHeading.setText(credit ? "欠款与额度" : "余额");
        trackingTitle.setText(credit ? "跟踪欠款" : "跟踪余额");
        if (importName != null) trackingHelp.setText(trackBalance
                ? "请填写第一笔导入流水发生前的金额，导入后会自动计算收支。"
                : "只记录收支，不计入账户余额。");
        else trackingHelp.setText(credit ? "刷这张卡记支出时欠款自动增加，还款时减少；欠款会算进「欠款」和净资产"
                : "记账时余额自动增减，还会推演哪天不够扣账单；绑卡自动扣的可以关掉");
        toggle.setContentDescription(trackingTitle.getText());
        toggle.setSelected(trackBalance);
        toggle.invalidate();
        balanceRow.setVisibility(trackBalance ? View.VISIBLE : View.GONE);
        if (importName == null) balanceLabel.setText(credit ? "当前欠款" : "当前余额");
        else balanceLabel.setText(credit ? "期初欠款" : "期初余额");
        balanceValue.setText(money(credit ? Math.max(0, -balance) : balance, false));
        limitRow.setVisibility(credit ? View.VISIBLE : View.GONE);
        limitValue.setText(creditLimit == null || creditLimit == 0 ? "未设置" : money(creditLimit, false));
        dueRow.setVisibility(credit ? View.VISIBLE : View.GONE);
        dueValue.setText(creditDueDay == null || creditDueDay == 0 ? "不设" : "每月 " + creditDueDay + " 日");
        boolean smokeFilm = "mastercard".equals(cardMark) || color == PALETTES[4][0] || color == PALETTES[4][1];
        boolean blueFilm = color == PALETTES[6][1] || color == PALETTES[7][1];
        paletteHint.setText(smokeFilm ? "配 钛雾烟银膜" : blueFilm ? "配 出厂雾蓝膜" : "配 香槟珍珠膜");
        if (preview != null) preview.update();
    }

    private void refreshChips(Map<String, TextView> views, String value) {
        for (Map.Entry<String, TextView> entry : views.entrySet()) {
            boolean active = entry.getKey().equals(value);
            entry.getValue().setTextColor(active ? WHITE : INK);
            entry.getValue().setBackground(touch(active ? INK : CHIP, 60));
            entry.getValue().setSelected(active);
        }
    }

    private void editBalance() {
        if (Ledger.Account.isCreditType(type)) {
            WalletInputSheet.amount(host, balanceLabel.getText().toString(), currency, Math.max(0, -balance), value -> {
                balance = -value;
                refreshAppearance();
            });
            return;
        }
        WalletInputSheet.balance(host, balanceLabel.getText().toString(), currency, balance, value -> {
            balance = value;
            refreshAppearance();
        });
    }

    private void pickPhoto() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            host.startActivityForResult(intent, PHOTO_REQUEST);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(host, "当前设备没有可用的照片选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void previewFoil() {
        Dialog overlay = new Dialog(host);
        PreviewCard card = new PreviewCard(true);
        card.update();
        card.setOnClickListener(view -> overlay.dismiss());
        overlay.requestWindowFeature(Window.FEATURE_NO_TITLE);
        overlay.setContentView(card);
        overlay.setCanceledOnTouchOutside(true);
        Window window = overlay.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.45f);
        }
        overlay.show();
        if (window != null) window.setLayout(px(984), px(528));
        card.setScaleX(.88f);
        card.setScaleY(.88f);
        card.animate().scaleX(1).scaleY(1).setDuration(270).start();
    }

    private void save() {
        try {
            String name = nameField.getText().toString().trim();
            String suffix = type.equals("Apple Store") ? "" : suffixField.getText().toString().trim();
            if (name.isEmpty()) {
                nameError.show("请输入账户名称");
                return;
            }
            if (!suffix.isEmpty() && !suffix.matches("[0-9]{4}")) {
                suffixError.show("请输入四位数字");
                return;
            }
            long opening = existing == null ? balance : Math.addExact(existing.opening, Math.subtractExact(balance, startingBalance));
            String region = existing == null ? null : existing.cardTerms.region;
            Ledger.CardTerms terms = new Ledger.CardTerms(cardMark, region, creditLimit, creditDueDay);
            onSave.accept(new Draft(existing == null ? 0 : existing.id, opening, balance,
                    name, type, suffix, currency, icon, color, trackBalance, colorEnd, darkText, terms));
            dialog.dismiss();
            if (importName == null) Toast.makeText(host, "已保存", Toast.LENGTH_SHORT).show();
        } catch (SQLiteConstraintException error) {
            nameError.show("账户名称已存在");
        } catch (IllegalArgumentException error) {
            if (importName != null) nameError.show(error.getMessage());
            else Toast.makeText(host, fallback(error.getMessage(), "请检查账户资料"), Toast.LENGTH_LONG).show();
        } catch (ArithmeticException error) {
            Toast.makeText(host, "请检查账户余额", Toast.LENGTH_SHORT).show();
        }
    }

    private void delete() {
        LedgerModal prompt = new LedgerModal(host, "删除这个账户？");
        prompt.describe(LedgerModal.Mark.DELETE, deletionMessage.isEmpty() ? existing.name : deletionMessage);
        prompt.actions("保留", "删除", true, () -> {
            try {
                onDelete.run();
                prompt.dismiss();
                dialog.dismiss();
            } catch (IllegalArgumentException | SQLiteConstraintException error) {
                Toast.makeText(host, "无法删除这个账户，请重试", Toast.LENGTH_LONG).show();
            }
        });
        prompt.show();
    }

    private EditText edit(String value, String hint, boolean digits, int maxLength) {
        EditText field = new EditText(host);
        field.setTextColor(INK);
        field.setHintTextColor(HINT);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(46));
        field.setInputType(digits ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        field.setTypeface(digits ? ReferenceAssets.numbers(host, 600) : ReferenceAssets.text(host, 400));
        field.setSingleLine(true);
        field.setBackground(shape(CHIP, 48));
        pad(field, 48, 0, 48, 0);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        field.setText(value);
        field.setHint(hint);
        return field;
    }

    private TextWatcher observe(Runnable update) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { update.run(); }
            @Override public void afterTextChanged(Editable value) {}
        };
    }

    private TextView section(LinearLayout parent, String title, int spacing) {
        TextView heading = text(title, 42, GREY, true);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        add(parent, heading, spacing, 0, 57);
        return heading;
    }

    private TextView button(String title, int size, int foreground, int background, int radius, Runnable action) {
        TextView value = text(title, size, foreground, true);
        value.setGravity(Gravity.CENTER);
        value.setBackground(touch(background, radius));
        value.setOnClickListener(view -> action.run());
        return value;
    }

    private TextView text(String title, int size, int color, boolean bold) {
        TextView text = new TextView(host);
        text.setTextColor(color);
        text.setText(title);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        text.setTypeface(ReferenceAssets.text(host, bold ? 600 : 400));
        text.setIncludeFontPadding(false);
        return text;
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

    private void add(LinearLayout parent, View child, int gap, int sides, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : px(height));
        params.setMargins(px(sides), px(gap), px(sides), 0);
        parent.addView(child, params);
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(px(left), px(top), px(right), px(bottom));
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(px(radius));
        return drawable;
    }

    private Drawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x18898487), shape(color, radius), shape(Color.WHITE, radius));
    }

    private static String currencyLabel(String code, int column) {
        for (String[] item : CURRENCY_LABELS) if (item[0].equals(code)) return item[column];
        return code;
    }

    private String money(long cents, boolean compact) {
        String symbol = currencyLabel(currency, 2);
        if (symbol.equals(currency)) symbol += " ";
        String number = String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents, 2).abs());
        return (cents < 0 ? (compact ? "−" : "-") : "") + symbol + number;
    }

    private static String fallback(String value, String defaultValue) {
        return value == null || value.isEmpty() ? defaultValue : value;
    }

    private static String inferIcon(String name) {
        for (String[] row : ICONS) for (String mark : row) if (name.contains(mark)) return mark;
        return name.isEmpty() ? ICONS[0][0] : name;
    }

    private static String normalizeIcon(String value) {
        switch (value.toLowerCase(Locale.ROOT).replace(" ", "")) {
            case "cmb": return "招商银行";
            case "icbc": return "工行信用卡";
            case "alipay": return "支付宝";
            case "wechat": return "微信";
            case "ccb": return "建设银行";
            case "abc": return "农业银行";
            case "psbc": return "邮储银行";
            case "mastercard": return "Mastercard";
            case "googlepay":
            case "gpay": return "G Pay";
            case "visa": return "VISA";
            case "jdfinance": return "京东金融";
            case "okx": return "OKX";
            case "plasma": return "Plasma";
            case "appstore": return "App Store";
            default: return value;
        }
    }

    private static int[] colors(int key) {
        if (key == 0) return PALETTES[1];
        for (int[] item : PALETTES) if (item[0] == key || item[1] == key) return item;
        int brighter = Color.rgb(Math.min(255, Color.red(key) + 35), Math.min(255, Color.green(key) + 35),
                Math.min(255, Color.blue(key) + 35));
        int darker = Color.rgb(Color.red(key) * 3 / 4, Color.green(key) * 3 / 4, Color.blue(key) * 3 / 4);
        return new int[]{key, brighter, darker};
    }

    private static String paletteMark(int key) {
        if (key == PALETTES[8][0]) return "visa";
        if (key == PALETTES[9][0]) return "mastercard";
        return null;
    }

    private int px(int pixels) {
        return Math.round(pixels * scale);
    }

    private final class PreviewCard extends FrameLayout {
        private final WalletArtwork.Card texture;
        private final FrameLayout pictogram;
        private final ImageView network;
        private final TextView name, product, balanceTitle, amount;
        private String shownIcon;

        PreviewCard(boolean film) {
            super(host);
            setClipToOutline(true);
            WalletArtwork.shadow(this, px(79), 0, px(42), color);
            texture = new WalletArtwork.Card(host, null, px(79), 0);
            addView(texture, new FrameLayout.LayoutParams(-1, -1));
            if (film) {
                float density = host.getResources().getDisplayMetrics().density;
                GlassSurface overlay = new GlassSurface(host, px(79) / density);
                overlay.setBackdrop(texture);
                overlay.setTint(0x58fff5fc);
                overlay.setOptics(8f, 13f);
                addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            }
            pictogram = new FrameLayout(host);
            pictogram.setBackground(shape(WHITE, 56));
            pictogram.setClipToOutline(true);
            place(pictogram, 57, 51, 102, 102);
            name = text("", 55, WHITE, true);
            name.setGravity(Gravity.CENTER_VERTICAL);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            place(name, 190, 61, 451, 85);
            product = text("", 40, WHITE, false);
            product.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            product.setSingleLine(true);
            product.setEllipsize(TextUtils.TruncateAt.END);
            place(product, 597, 60, 332, 85);
            network = WalletArtwork.cardMark(host, cardMark);
            place(network, 805, 271, 124, 76);
            balanceTitle = text("余额", 39, WHITE, false);
            balanceTitle.setGravity(Gravity.CENTER_VERTICAL);
            place(balanceTitle, 57, 306, 296, 60);
            amount = text("", 96, WHITE, true);
            amount.setTypeface(ReferenceAssets.numbers(host, 900));
            amount.setGravity(Gravity.CENTER_VERTICAL);
            amount.setSingleLine(true);
            amount.setAutoSizeTextTypeUniformWithConfiguration(px(42), px(96), 1, TypedValue.COMPLEX_UNIT_PX);
            place(amount, 57, 358, 840, 126);
        }

        void update() {
            String title = nameField == null ? "" : nameField.getText().toString().trim();
            WalletArtwork.Palette palette = WalletArtwork.palette(title, icon, walletPosition, color, colorEnd, darkText);
            texture.setPalette(palette);
            if (Build.VERSION.SDK_INT >= 28) {
                setOutlineAmbientShadowColor(palette.surface[1]);
                setOutlineSpotShadowColor(palette.surface[1]);
            }
            String digits = suffixField == null || type.equals("Apple Store") ? "" : suffixField.getText().toString().trim();
            name.setText(title.isEmpty() ? "账户名称" : title);
            product.setText(type + (digits.isEmpty() ? "" : " · " + digits));
            boolean light = palette.darkText;
            int main = light ? INK : WHITE;
            int soft = light ? 0xaa25313b : 0xd9ffffff;
            name.setTextColor(title.isEmpty() ? (light ? 0x8e25313b : 0x8cffffff) : main);
            product.setTextColor(soft);
            boolean credit = Ledger.Account.isCreditType(type);
            balanceTitle.setText(trackBalance ? credit ? "欠款" : "余额" : "不跟踪余额");
            balanceTitle.setTextColor(soft);
            amount.setTextColor(main);
            amount.setVisibility(trackBalance ? View.VISIBLE : View.INVISIBLE);
            WalletArtwork.setCardMark(network, cardMark);
            String formatted = trackBalance ? money(credit ? Math.max(0, -balance) : balance, true) : "不计余额";
            SpannableString display = new SpannableString(formatted);
            if (trackBalance) {
                int digit = 0;
                while (digit < formatted.length() && !Character.isDigit(formatted.charAt(digit))) digit++;
                if (digit > 0) display.setSpan(new RelativeSizeSpan(.57f), 0, digit, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int dot = formatted.lastIndexOf('.');
                if (dot > digit) display.setSpan(new RelativeSizeSpan(.55f), dot, display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                display.setSpan(new RelativeSizeSpan(.6f), 0, display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            amount.setText(display);
            if (!icon.equals(shownIcon)) {
                shownIcon = icon;
                pictogram.removeAllViews();
                View face;
                if (icon.startsWith("content:")) {
                    ImageView photo = new ImageView(host);
                    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    photo.setBackground(shape(CHIP, 40));
                    photo.setClipToOutline(true);
                    android.graphics.Bitmap image = WalletArtwork.accountPhoto(host, icon, 256);
                    photo.setImageBitmap(image);
                    face = image == null ? new Logo(inferIcon(title)) : photo;
                } else {
                    face = new Logo(icon);
                }
                pictogram.addView(face, new FrameLayout.LayoutParams(px(79), px(79), Gravity.CENTER));
            }
        }

        private void place(View view, int x, int y, int width, int height) {
            FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(px(width), px(height));
            bounds.leftMargin = px(x);
            bounds.topMargin = px(y);
            addView(view, bounds);
        }
    }

    private final class Toggle extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Toggle() {
            super(host);
        }

        @Override protected void onDraw(Canvas canvas) {
            float radius = getHeight() / 2f;
            paint.setColor(trackBalance ? INK : 0xffc5c5ca);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            paint.setColor(WHITE);
            canvas.drawCircle(trackBalance ? getWidth() - radius : radius, radius, radius - px(13), paint);
        }
    }

    private final class Logo extends View {
        private final String label;
        private final Drawable known;
        private final android.graphics.Bitmap original;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF bounds = new RectF();

        Logo(String name) {
            super(host);
            label = normalizeIcon(name);
            original = ReferenceAssets.brand(host, label.equals("G Pay") ? "googlepay" : label);
            boolean direct = label.contains("招商") || label.contains("工行") || label.contains("支付宝")
                    || label.contains("微信") || label.contains("Plasma") || label.equals("美国区");
            known = direct ? new TransactionEditor.AccountDrawable(label) : null;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            int size = Math.min(getWidth(), getHeight());
            if (original != null) {
                int state = canvas.save();
                path.rewind();
                path.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW);
                canvas.clipPath(path);
                bounds.set(0, 0, size, size);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(original, null, bounds, paint);
                canvas.restoreToCount(state);
                return;
            }
            if (known != null) {
                known.setBounds(0, 0, size, size);
                known.draw(canvas);
                return;
            }
            canvas.save();
            canvas.scale(size / 100f, size / 100f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(WHITE);
            canvas.drawCircle(50, 50, 48, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(0xffe3e3e3);
            canvas.drawCircle(50, 50, 48, paint);
            paint.setStyle(Paint.Style.FILL);
            switch (label) {
                case "建设银行":
                    paint.setColor(0xff005aa5);
                    canvas.drawCircle(50, 50, 34, paint);
                    paint.setColor(WHITE);
                    path.rewind();
                    path.moveTo(50, 33); path.lineTo(67, 50); path.lineTo(50, 67); path.lineTo(33, 50); path.close();
                    canvas.drawPath(path, paint);
                    paint.setStrokeWidth(4);
                    canvas.drawLine(54, 14, 83, 44, paint);
                    canvas.drawLine(65, 12, 91, 37, paint);
                    break;
                case "农业银行":
                    paint.setColor(0xff40a39b);
                    canvas.drawCircle(50, 50, 37, paint);
                    paint.setColor(WHITE);
                    canvas.drawCircle(50, 50, 26, paint);
                    paint.setStrokeWidth(6);
                    paint.setColor(0xff40a39b);
                    canvas.drawLine(45, 14, 45, 84, paint);
                    canvas.drawLine(55, 14, 55, 84, paint);
                    canvas.drawLine(34, 51, 66, 51, paint);
                    break;
                case "邮储银行":
                    paint.setColor(0xff10684f);
                    paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD_ITALIC));
                    label(canvas, "邮", 59, 73);
                    break;
                case "QQ":
                    paint.setColor(0xff1c1b1b);
                    canvas.drawOval(25, 15, 75, 84, paint);
                    paint.setColor(WHITE);
                    canvas.drawOval(34, 43, 66, 81, paint);
                    paint.setColor(0xfff23b35);
                    canvas.drawRoundRect(24, 46, 76, 54, 4, 4, paint);
                    paint.setColor(0xfff1b826);
                    canvas.drawOval(41, 34, 59, 42, paint);
                    break;
                case "G Pay":
                    paint.setColor(0xff4e5662);
                    paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                    label(canvas, "G Pay", 26, 60);
                    break;
                case "VISA":
                    paint.setColor(0xff1432b7);
                    canvas.drawCircle(50, 50, 49, paint);
                    paint.setColor(WHITE);
                    paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD_ITALIC));
                    label(canvas, "VISA", 29, 61);
                    break;
                default:
                    paint.setColor(0xff6e7892);
                    canvas.drawCircle(50, 50, 45, paint);
                    paint.setColor(WHITE);
                    paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                    label(canvas, label.isEmpty() ? "账" : label.substring(0, label.offsetByCodePoints(0, 1)), 45, 66);
                    break;
            }
            canvas.restore();
        }

        private void label(Canvas canvas, String word, float size, float baseline) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(size);
            canvas.drawText(word, 50, baseline, paint);
        }

    }

    private final class Mark extends View {
        private final String type;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Mark(String type, int color) {
            super(host);
            this.type = type;
            this.color = color;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24f, size / 24f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.85f);
            paint.setColor(color);
            path.rewind();
            switch (type) {
                case "back":
                    path.moveTo(20, 12); path.lineTo(4, 12); path.lineTo(11, 5);
                    path.moveTo(4, 12); path.lineTo(11, 19);
                    break;
                case "next":
                    path.moveTo(9, 5); path.lineTo(16, 12); path.lineTo(9, 19);
                    break;
                case "photo":
                    canvas.drawRoundRect(new RectF(2.5f, 3, 20, 19.5f), 3, 3, paint);
                    canvas.drawCircle(8, 8, 1, paint);
                    path.moveTo(4, 16); path.lineTo(9, 11); path.lineTo(14, 15);
                    path.moveTo(18, 17); path.lineTo(22, 17);
                    path.moveTo(20, 15); path.lineTo(20, 19);
                    break;
                case "layers":
                    path.moveTo(3, 21); path.lineTo(3, 4); path.lineTo(21, 4); path.lineTo(21, 13);
                    path.lineTo(14, 21); path.close();
                    path.moveTo(14, 20); path.lineTo(14, 13); path.lineTo(20, 13);
                    break;
                default:
                    break;
            }
            canvas.drawPath(path, paint);
            canvas.restore();
        }
    }
}
