package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class BillEditor {
    private static final int PAPER = 0xfff0f0f2;
    private static final int WHITE = 0xfffdfdfd;
    private static final int INK = 0xff1c1c1e;
    private static final int MUTED = 0xff64666c;
    private static final int GRAY = 0xffeeeeF0;
    private static final int BLUE = 0xff095ece;
    private static final int GREEN = 0xff167d3b;
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE", Locale.CHINA);

    private static final String[] FREQUENCY = {"MONTHLY", "QUARTERLY", "YEARLY", "WEEKLY", "SEMIANNUAL"};
    private static final String[] FREQUENCY_TITLES = {"每月", "每季度", "每年", "每周", "每半年"};
    private static final String[] CATEGORIES = {"AI 工具", "开发", "视频", "音乐", "游戏", "云与存储", "服务器与代理", "通讯", "社交", "效率", "学习", "其他"};
    private static final String[] INCOME_CATEGORIES = {"工资", "房租收入", "理财", "奖金", "其他"};
    private static final String[] REMINDERS = {"不提醒", "当天", "提前 1 天", "提前 3 天", "提前 7 天"};
    private static final int[] REMINDER_DAYS = {-1, 0, 1, 3, 7};
    private static final Currency[] FIAT = {
        new Currency("CNY", "¥ 人民币", "¥"), new Currency("USD", "$ 美元", "$"),
        new Currency("EUR", "€ 欧元", "€"), new Currency("GBP", "£ 英镑", "£"),
        new Currency("HKD", "HK$ 港币", "HK$"), new Currency("TWD", "NT$ 新台币", "NT$"),
        new Currency("JPY", "JP¥ 日元", "JP¥"), new Currency("KRW", "₩ 韩元", "₩"),
        new Currency("CAD", "CA$ 加拿大元", "CA$"), new Currency("TRY", "₺ 土耳其里拉", "₺")
    };
    private static final Currency[] CRYPTO = {
        new Currency("USDT", "USDT", "USDT "), new Currency("USDC", "USDC", "USDC "),
        new Currency("BTC", "BTC", "BTC "), new Currency("ETH", "ETH", "ETH "),
        new Currency("SOL", "SOL", "SOL "), new Currency("BNB", "BNB", "BNB ")
    };
    private static final Preset[] SERVICES = {
        new Preset("Claude", "AI 工具", "claude", 0xffab4424, new int[]{0xff713f2f, 0xff914e38, 0xffe0a08c},
                monthly("Claude Pro", 2000), monthly("Claude Max 5x", 10_000),
                monthly("Claude Max 20x", 20_000), yearly("Claude Pro 年付", 20_000)),
        new Preset("ChatGPT", "AI 工具", "chatgpt", 0xff0d7d68, new int[]{0xff2c6a5b, 0xff296c5b, 0xff8ce0cb},
                monthly("ChatGPT Plus", 2000), monthly("ChatGPT Pro", 20_000)),
        new Preset("Gemini", "AI 工具", "gemini", 0xff0b4ece, new int[]{0xff2f4671, 0xff3b5e9f, 0xff8ca9e0},
                monthly("Google AI Pro", 1999)),
        new Preset("Perplexity", "AI 工具", "perplexity", 0xff227e8b, new int[]{0xff2f6971, 0xff2c6b73, 0xff8cd6e0},
                monthly("Perplexity Pro", 2000), yearly("Perplexity Pro 年付", 20_000)),
        new Preset("Grok", "AI 工具", "grok", 0xff111111, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("SuperGrok", 3000)),
        new Preset("DeepSeek", "AI 工具", "deepseek", 0xff0125d5, new int[]{0xff2f3a71, 0xff4558b7, 0xff8d9ce1},
                monthly("DeepSeek API 充值", 5000, "CNY")),
        new Preset("Kimi", "AI 工具", "kimi"),
        new Preset("豆包", "AI 工具", "doubao"),
        new Preset("MiniMax", "AI 工具", "minimax", 0xffbf172f, new int[]{0xff712f38, 0xffa83f4d, 0xffe18d99},
                monthly("Coding Plan Starter", 1000), monthly("Coding Plan Plus", 2000)),
        new Preset("千问", "AI 工具", "qwen"),
        new Preset("智谱清言", "AI 工具", "zhipu"),
        new Preset("腾讯元宝", "AI 工具", "yuanbao"),
        new Preset("Cursor", "开发", "cursor", 0xff1b1b1b, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("Cursor Pro", 2000), yearly("Cursor Pro 年付", 19_200)),
        new Preset("GitHub", "开发", "github", 0xff3c4046, new int[]{0xff5a626d, 0xff697381, 0xffb7bdc6},
                monthly("Copilot Pro", 1000), monthly("GitHub Pro", 400), yearly("Copilot Pro 年付", 10_000)),
        new Preset("Cloudflare", "开发", "cloudflare", 0xffc06b25, new int[]{0xff806045, 0xff906847, 0xffe4ba98},
                monthly("Workers Paid", 500)),
        new Preset("Vercel", "开发", "vercel", 0xff111111, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("Vercel Pro", 2000)),
        new Preset("Firecrawl", "开发", "firecrawl", 0xffd75820, new int[]{0xff805745, 0xff9d644c, 0xffe4b098},
                monthly("Firecrawl Hobby", 1600)),
        new Preset("YouTube", "视频", "youtube", 0xffdb1c42, new int[]{0xff804551, 0xffb05366, 0xffe498a8},
                monthly("YouTube Premium", 1399)),
        new Preset("Netflix", "视频", "netflix", 0xffd3232c, new int[]{0xff804548, 0xffb05359, 0xffe4989d},
                monthly("Netflix 标准", 1799)),
        new Preset("Disney+", "视频", "disneyplus", 0xff285099, new int[]{0xff455b80, 0xff5171aa, 0xff98b4e4},
                monthly("Disney+ 标准", 1099)),
        new Preset("Prime Video", "视频", "primevideo", 0xff0074cc, new int[]{0xff2f5571, 0xff34658a, 0xff8dbde1},
                monthly("Prime Video", 899)),
        new Preset("Apple TV+", "视频", "appletv", 0xff1c1c1e, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("Apple TV+", 999)),
        new Preset("哔哩哔哩", "视频", "bilibili", 0xffd00640, new int[]{0xff712f42, 0xffa83f5d, 0xffe18da6},
                monthly("大会员", 2500, "CNY"), yearly("大会员 年付", 14_800, "CNY")),
        new Preset("腾讯视频", "视频", "tencentvideo", 0xffb75700, new int[]{0xff714f2f, 0xff835a31, 0xffe1b58d},
                monthly("VIP 会员", 3000, "CNY"), yearly("VIP 年付", 25_800, "CNY")),
        new Preset("爱奇艺", "视频", "iqiyi", 0xff008104, new int[]{0xff2f7131, 0xff296e2b, 0xff8de190},
                monthly("黄金 VIP", 3000, "CNY"), yearly("黄金 VIP 年付", 24_800, "CNY")),
        new Preset("优酷", "视频", "youku", 0xff087bb0, new int[]{0xff2f5d71, 0xff316a83, 0xff8dc7e1},
                monthly("VIP 会员", 3000, "CNY")),
        new Preset("芒果TV", "视频", "mgtv", 0xffc25100, new int[]{0xff714a2f, 0xff8a5834, 0xffe1b08d},
                monthly("VIP 会员", 2500, "CNY")),
        new Preset("HBO Max", "视频", "hbomax", 0xff1c1c3a, new int[]{0xff34346c, 0xff5757af, 0xffa0a0cf},
                monthly("HBO Max 标准", 1849)),
        new Preset("Spotify", "音乐", "spotify", 0xff2f9151, new int[]{0xff427a56, 0xff407c55, 0xff98e4b4},
                monthly("Spotify Premium", 1199)),
        new Preset("Apple Music", "音乐", "applemusic", 0xffd62038, new int[]{0xff80454d, 0xffb05360, 0xffe498a3},
                monthly("Apple Music 个人", 1100, "CNY")),
        new Preset("网易云音乐", "音乐", "neteasemusic", 0xffc01717, new int[]{0xff712f2f, 0xffa83f3f, 0xffe18d8d},
                monthly("黑胶 VIP", 1500, "CNY"), yearly("黑胶 VIP 年付", 15_800, "CNY")),
        new Preset("QQ 音乐", "音乐", "qqmusic", 0xff218253, new int[]{0xff2c6a4c, 0xff296e4d, 0xff8fe0b9},
                monthly("豪华绿钻", 1800, "CNY"), yearly("豪华绿钻 年付", 17_800, "CNY")),
        new Preset("酷狗音乐", "音乐", "kugou", 0xff0051d6, new int[]{0xff2f4871, 0xff3c63a1, 0xff8daee1},
                monthly("豪华 VIP", 1500, "CNY")),
        new Preset("汽水音乐", "音乐", "qishui"),
        new Preset("YouTube Music", "音乐", "youtubemusic", 0xffd6002b, new int[]{0xff712f3c, 0xffa83f54, 0xffe18d9f},
                monthly("YouTube Music Premium", 1099)),
        new Preset("Google Play Pass", "游戏", "googleplaypass", 0xff01875f, new int[]{0xff2c6a57, 0xff296e59, 0xff8de1c8},
                monthly("Play Pass", 499), yearly("Play Pass 年付", 2999)),
        new Preset("Xbox Game Pass", "游戏", "xbox", 0xff107c10, new int[]{0xff2f712f, 0xff296e29, 0xff8de18d},
                monthly("Game Pass Ultimate", 2999), monthly("Game Pass Essential", 999)),
        new Preset("PlayStation Plus", "游戏", "playstation", 0xff0070d1, new int[]{0xff2f5271, 0xff34628a, 0xff8dbae1},
                monthly("PS Plus Essential", 999), monthly("PS Plus Extra", 1499), yearly("PS Plus Essential 年付", 7999)),
        new Preset("Nintendo Switch Online", "游戏", "nintendo", 0xffd60011, new int[]{0xff712f34, 0xffa83f48, 0xffe18d94},
                yearly("个人会员 年付", 1999), yearly("高级会员 年付", 4999)),
        new Preset("Dropbox", "云与存储", "dropbox", 0xff0052d6, new int[]{0xff2f4871, 0xff3c63a1, 0xff8daee1},
                monthly("Dropbox Plus", 1199), yearly("Dropbox Plus 年付", 11_988)),
        new Preset("iCloud+", "云与存储", "icloud", 0xff277bd0, new int[]{0xff456380, 0xff4c749d, 0xff98bee4},
                monthly("iCloud+ 200GB", 2100, "CNY"), monthly("iCloud+ 2TB", 6800, "CNY")),
        new Preset("Google One", "云与存储", "googleone", 0xff145fc3, new int[]{0xff2f4c71, 0xff3a6399, 0xff8db1e1},
                monthly("Google One 2TB", 999), yearly("Google One 2TB 年付", 9999)),
        new Preset("百度网盘", "云与存储", "baidunetdisk", 0xff0076b7, new int[]{0xff2f5a71, 0xff316683, 0xff8dc4e1},
                monthly("超级会员", 3000, "CNY"), yearly("超级会员 年付", 29_800, "CNY")),
        new Preset("OneDrive", "云与存储", "onedrive", 0xff0e71c8, new int[]{0xff2f5271, 0xff34628a, 0xff8dbae1},
                monthly("OneDrive 100GB", 199)),
        new Preset("阿里云盘", "云与存储", "aliyundrive"),
        new Preset("夸克网盘", "云与存储", "quark"),
        new Preset("搬瓦工", "服务器与代理", "", 0xffa36b00, new int[]{0xff715a2f, 0xff755c2c, 0xffe1c48d},
                yearly("KVM 年付", 4999), yearly("CN2 GIA-E 年付", 16_999)),
        new Preset("IPRoyal", "服务器与代理", "iproyal"),
        new Preset("Vultr", "服务器与代理", "vultr"),
        new Preset("阿里云", "服务器与代理", "aliyun"),
        new Preset("腾讯云", "服务器与代理", "tencentcloud"),
        new Preset("中国移动", "通讯", "chinamobile", 0xff0078bc, new int[]{0xff2f5971, 0xff316683, 0xff8dc3e1},
                monthly("话费套餐", 5800, "CNY")),
        new Preset("中国电信", "通讯", "chinatelecom", 0xff0a55cc, new int[]{0xff2f4871, 0xff3c63a1, 0xff8daee1},
                monthly("宽带", 10_200, "CNY")),
        new Preset("中国联通", "通讯", "chinaunicom", 0xffd60024, new int[]{0xff712f3a, 0xffa83f51, 0xffe18d9c},
                monthly("话费套餐", 5900, "CNY")),
        new Preset("中国广电", "通讯", "chinabroadnet", 0xff00629b, new int[]{0xff2f5971, 0xff316583, 0xff8dc2e1},
                monthly("话费套餐", 5900, "CNY")),
        new Preset("RedPocket", "通讯", "redpocket", 0xffd60028, new int[]{0xff712f3b, 0xffa83f53, 0xffe18d9e},
                yearly("年付套餐", 3000)),
        new Preset("Telegram", "社交", "telegram", 0xff1a7aa7, new int[]{0xff2c5a6f, 0xff2f6781, 0xff8bc3df},
                monthly("Telegram Premium", 499)),
        new Preset("Discord", "社交", "discord", 0xff0f1fc7, new int[]{0xff2f3471, 0xff4a53bc, 0xff8d95e1},
                monthly("Nitro", 999)),
        new Preset("X", "社交", "x", 0xff111111, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("X Premium", 800)),
        new Preset("QQ", "社交", "qq", 0xff077ba7, new int[]{0xff2f5f71, 0xff2e667c, 0xff8dcbe1},
                monthly("超级会员", 2000, "CNY"), monthly("QQ 会员", 1000, "CNY")),
        new Preset("Linear", "效率", "linear", 0xff2f3ba7, new int[]{0xff2f3671, 0xff4a55bc, 0xff9199de},
                monthly("Linear Basic", 1000)),
        new Preset("Raycast", "效率", "raycast", 0xffdb1c1c, new int[]{0xff804545, 0xffb05353, 0xffe49898},
                monthly("Raycast Pro", 1000), yearly("Raycast Pro 年付", 9600)),
        new Preset("Notion", "效率", "notion", 0xff191919, new int[]{0xff494d57, 0xff5c616d, 0xffb1b5bd},
                monthly("Notion Plus", 1200), yearly("Notion Plus 年付", 12_000)),
        new Preset("Figma", "效率", "figma", 0xff5e00d6, new int[]{0xff4c2f71, 0xff7845b7, 0xffb28de1},
                monthly("Figma Professional", 1600)),
        new Preset("Adobe", "效率", "adobe", 0xffd60d00, new int[]{0xff71332f, 0xffa1433c, 0xffe1938d},
                monthly("Creative Cloud 摄影", 8800, "CNY")),
        new Preset("1Password", "效率", "onepassword", 0xff2e71ca, new int[]{0xff455f80, 0xff4f73a3, 0xff98b9e4},
                yearly("1Password 个人", 3588)),
        new Preset("RAR", "效率", "rar"),
        new Preset("Microsoft 365", "效率", "microsoft365", 0xff0f6cbd, new int[]{0xff2f5271, 0xff34628a, 0xff8dbae1},
                yearly("Microsoft 365 个人版", 39_800, "CNY")),
        new Preset("WPS", "效率", "wps"),
        new Preset("Canva", "效率", "canva", 0xff007f85, new int[]{0xff2c686a, 0xff296b6e, 0xff8ddee1},
                monthly("Canva Pro", 1500), yearly("Canva Pro 年付", 12_000)),
        new Preset("Duolingo", "学习", "duolingo", 0xff4f921d, new int[]{0xff597a42, 0xff5a7c40, 0xffb9e498},
                monthly("Super", 1299), yearly("Super 年付", 8499)),
        new Preset("微信读书", "学习", "weread", 0xff0e69c8, new int[]{0xff2f4f71, 0xff376392, 0xff8db6e1},
                monthly("付费会员卡", 1900, "CNY"), yearly("会员卡 年付", 16_800, "CNY")),
        new Preset("Keep", "学习", "keep", 0xff4b4062, new int[]{0xff4a3f61, 0xff6b5c8b, 0xffb2aac6},
                monthly("Keep 会员", 2500, "CNY"), yearly("Keep 会员 年付", 19_800, "CNY")),
        new Preset("知乎", "学习", "zhihu", 0xff0056d6, new int[]{0xff2f4971, 0xff3c64a1, 0xff8dafe1},
                monthly("盐选会员", 2500, "CNY")),
        new Preset("得到", "学习", "dedao"),
    };

    private final Activity host;
    private final List<Ledger.Account> accounts;
    private final Ledger.Rule original;
    private final Consumer<Ledger.Rule> onSave;
    private final Runnable onDelete;
    private final Dialog dialog;
    private final FrameLayout root;
    private final Backdrop backdrop;
    private final ExchangeRates rates;
    private ScrollView page;
    private boolean details;
    private String catalogQuery = "";
    private int catalogOffset;
    private boolean income;
    private LocalDate date;
    private long accountId;
    private long amount;
    private String name = "";
    private String memo = "";
    private String alias = "";
    private String category = "其他";
    private String frequency = FREQUENCY[0];
    private Currency currency = FIAT[0];
    private int reminderDays = 1;
    private Preset service;
    private TextView billValue, amountHint;
    private Wrap planOptions;
    private TextView paymentLabel;
    private TextView dueLabel, dueDate;
    private LinearLayout categoryHolder;
    private FrameLayout amountMask;
    private boolean openedFromService;

    static Dialog show(Activity host, List<Ledger.Account> accounts, Ledger.Rule rule,
            Consumer<Ledger.Rule> onSave, Runnable onDelete) {
        return new BillEditor(host, accounts, rule, onSave, onDelete).open(null);
    }

    static Dialog showForAccount(Activity host, List<Ledger.Account> accounts, long accountId, Consumer<Ledger.Rule> onSave) {
        BillEditor editor = new BillEditor(host, accounts, null, onSave, null);
        editor.accountId = accountId;
        return editor.open(null);
    }

    static Dialog showService(Activity host, List<Ledger.Account> accounts, Preset service, Consumer<Ledger.Rule> onSave) {
        return new BillEditor(host, accounts, null, onSave, null).open(service);
    }

    static List<Preset> findCatalogServices(String query) {
        List<Preset> result = new ArrayList<>();
        for (Preset preset : SERVICES) {
            if (preset.matches(query)) result.add(preset);
        }
        return result;
    }

    static String serviceTitle(Ledger.Rule rule) {
        Preset preset = findService(rule);
        return preset == null ? rule.name : preset.name;
    }

    static long annualPlanCents(Ledger.Rule rule) {
        if (!rule.frequency.equals("MONTHLY")) return 0;
        Preset service = findService(rule);
        if (service == null) return 0;
        String annualName = rule.name + " 年付";
        for (Plan plan : service.plans) {
            if (plan.frequency.equals("YEARLY") && plan.currency.equals(rule.currency)
                    && plan.name.equalsIgnoreCase(annualName)) return plan.cents;
        }
        return 0;
    }

    private static Preset findService(Ledger.Rule rule) {
        if (!rule.service.isEmpty()) {
            for (Preset preset : SERVICES) {
                if (preset.asset.equalsIgnoreCase(rule.service) || preset.name.equalsIgnoreCase(rule.service)) {
                    return preset;
                }
            }
        }
        if (rule.nativeCents > 0) return null;
        List<Preset> nameMatches = new ArrayList<>();
        List<Preset> termsMatches = new ArrayList<>();
        for (Preset preset : SERVICES) {
            if (preset.name.equals(rule.name)) return preset;
            for (Plan plan : preset.plans) {
                if (!plan.name.equals(rule.name)) continue;
                if (!nameMatches.contains(preset)) nameMatches.add(preset);
                if (plan.cents == -rule.nativeCents && plan.currency.equals(rule.currency)
                        && plan.frequency.equals(rule.frequency)) {
                    termsMatches.add(preset);
                    break;
                }
            }
        }
        if (nameMatches.size() == 1) return nameMatches.get(0);
        return termsMatches.size() == 1 ? termsMatches.get(0) : null;
    }

    private BillEditor(Activity host, List<Ledger.Account> accounts, Ledger.Rule rule,
            Consumer<Ledger.Rule> onSave, Runnable onDelete) {
        this.host = host;
        this.rates = new ExchangeRates(host);
        this.accounts = accounts;
        this.original = rule;
        this.onSave = onSave;
        this.onDelete = onDelete;
        this.date = rule == null ? LocalDate.now() : rule.start;
        if (!accounts.isEmpty()) accountId = accounts.get(0).id;
        if (rule != null) {
            income = rule.nativeCents > 0;
            accountId = rule.account;
            amount = Math.abs(rule.nativeCents);
            name = rule.name;
            memo = rule.note;
            alias = rule.alias;
            category = rule.category;
            frequency = rule.frequency;
            currency = findCurrency(rule.currency);
            reminderDays = rule.reminderDays;
            service = findService(rule);
        }
        dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar) {
            @Override public void cancel() { goBack(); }
        };
        root = new FrameLayout(host);
        backdrop = new Backdrop();
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
    }

    private Dialog open(Preset initialService) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        dialog.setContentView(root);
        openedFromService = initialService != null;
        if (openedFromService) begin(initialService, false);
        else if (original == null) showCatalog();
        else showDetails();
        DialogMotion.page(dialog, root, () -> amountMask == null && (!details || original != null || openedFromService));
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(-1, -1);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((target, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                if (page != null) page.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard));
                if (amountMask != null) amountMask.setPadding(bars.left, 0, bars.right, bars.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        refreshSystemBars();
        return dialog;
    }

    private void resetPage(boolean editing) {
        details = editing;
        backdrop.invalidate();
        if (page != null) root.removeView(page);
        page = new ScrollView(host);
        page.setVerticalScrollBarEnabled(false);
        page.setOverScrollMode(View.OVER_SCROLL_NEVER);
        page.setClipToPadding(false);
        page.setClipChildren(false);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        if (root.isAttachedToWindow()) {
            root.requestApplyInsets();
            refreshSystemBars();
            root.requestFocus();
        }
        page.setAlpha(0f);
        page.setTranslationY(dp(5));
        page.animate().alpha(1).translationY(0).setDuration(175).start();
    }

    private void refreshSystemBars() {
        Window window = dialog.getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = root.getWindowInsetsController();
            if (controller != null) {
                int indicator = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                controller.setSystemBarsAppearance(details ? 0 : indicator, indicator);
            }
        } else {
            window.setStatusBarColor(details ? 0xff444853 : PAPER);
            window.getDecorView().setSystemUiVisibility(details ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    private void goBack() {
        if (amountMask != null) {
            root.removeView(amountMask);
            amountMask = null;
        } else if (details && original == null && !openedFromService) {
            hideKeyboard();
            showCatalog();
        } else {
            dialog.dismiss();
        }
    }

    private void showCatalog() {
        resetPage(false);
        billValue = null;
        amountHint = null;
        planOptions = null;
        LinearLayout body = column();
        padding(body, 16, 10, 16, 28);
        page.addView(body, new ScrollView.LayoutParams(-1, -2));
        body.addView(backButton(false), new LinearLayout.LayoutParams(dp(46), dp(46)));

        TextView headline = text("添加周期账单", 32, INK, null);
        headline.setTypeface(ReferenceAssets.text(host, 600));
        padding(headline, 6, 0, 0, 0);
        add(body, headline, 18);
        TextView subtitle = text("选一个服务，常见套餐会自动填好", 15, MUTED, null);
        padding(subtitle, 6, 0, 0, 0);
        add(body, subtitle, 7);

        LinearLayout search = row();
        search.setBackground(round(WHITE, 26));
        softShadow(search, 9, 0x35000000);
        padding(search, 13, 0, 14, 0);
        search.addView(new Symbol("search", MUTED), new LinearLayout.LayoutParams(dp(23), dp(23)));
        EditText query = field("搜索 Claude、网盘、音乐...", catalogQuery, 16, INK, 0xff919299, false);
        LinearLayout.LayoutParams searchInput = new LinearLayout.LayoutParams(0, -1, 1);
        searchInput.setMarginStart(dp(7));
        search.addView(query, searchInput);
        search.setOnClickListener(view -> {
            query.requestFocus();
            InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
        });
        LinearLayout.LayoutParams searchPlacement = new LinearLayout.LayoutParams(-1, dp(50));
        searchPlacement.topMargin = dp(14);
        searchPlacement.leftMargin = -dp(2);
        body.addView(search, searchPlacement);

        LinearLayout choices = column();
        add(body, choices, 18);
        renderCatalog(choices, catalogQuery.trim());
        watch(query, value -> {
            catalogQuery = value;
            renderCatalog(choices, value.trim());
        });
        ScrollView target = page;
        target.post(() -> target.scrollTo(0, catalogOffset));
    }

    private void renderCatalog(LinearLayout choices, String query) {
        choices.removeAllViews();
        Preset custom = query.isEmpty() ? null : new Preset(query, "其他", "");
        String incomeTitle = custom == null ? "周期性收入（工资、房租、理财…）" : "添加周期收入「" + query + "」";
        String expenseTitle = custom == null ? "自定义支出（房租、保险…）" : "添加「" + query + "」";
        add(choices, catalogOption("trend", 0xffdbede4, GREEN, incomeTitle,
                "固定发薪、收租等，到期自动记入收入并计入余额推演", () -> begin(custom, true)), 0);
        add(choices, catalogOption("plus", GRAY, INK, expenseTitle,
                "目录里没有的服务，自己填名字和金额", () -> begin(custom, false)), 10);
        boolean found = false;
        String queryText = query.toLowerCase(Locale.ROOT);
        for (String group : CATEGORIES) {
            List<Preset> matches = new ArrayList<>();
            for (Preset preset : SERVICES) {
                if (preset.category.equals(group) && preset.matches(queryText)) {
                    matches.add(preset);
                }
            }
            if (matches.isEmpty()) continue;
            TextView heading = text(group, 17, MUTED, BOLD);
            padding(heading, 6, 0, 0, 0);
            add(choices, heading, 25);
            found = true;
            for (int start = 0; start < matches.size(); start += 4) {
                LinearLayout row = row();
                row.setGravity(Gravity.TOP);
                for (int offset = 0; offset < 4; offset++) {
                    int index = start + offset;
                    View cell = index >= matches.size() ? new View(host) : catalogCell(matches.get(index));
                    row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
                }
                LinearLayout.LayoutParams lineSize = new LinearLayout.LayoutParams(-1, -2);
                lineSize.setMargins(-dp(4), dp(14), -dp(4), 0);
                choices.addView(row, lineSize);
            }
        }
        if (!found && !query.isEmpty()) {
            TextView empty = text("目录里没找到，用上面的「自定义」添加", 14, MUTED, null);
            empty.setGravity(Gravity.CENTER);
            add(choices, empty, 36);
        }
    }

    private View catalogOption(String mark, int fill, int color, String headline, String subtitle, Runnable click) {
        LinearLayout row = row();
        padding(row, 14, 15, 14, 14);
        row.setBackground(ripple(WHITE, 24));
        softShadow(row, 8, 0x28000000);
        Symbol icon = new Symbol(mark, color);
        icon.setBackground(round(fill, 14));
        row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout copy = column();
        TextView heading = text(headline, 16, INK, BOLD);
        heading.setLineSpacing(dp(1), 1);
        copy.addView(heading);
        TextView sub = text(subtitle, 13, MUTED, null);
        sub.setLineSpacing(dp(1), 1);
        add(copy, sub, 3);
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(0, -2, 1);
        label.setMarginStart(dp(12));
        label.setMarginEnd(dp(4));
        row.addView(copy, label);
        row.addView(new Symbol("next", 0xff8e9096), new LinearLayout.LayoutParams(dp(24), dp(24)));
        row.setOnClickListener(view -> click.run());
        return row;
    }

    private View catalogCell(Preset item) {
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout icon = serviceIcon(item, false, 56);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView title = text(item.name, 13, INK, MEDIUM);
        title.setGravity(Gravity.CENTER);
        add(cell, title, 8);
        cell.setOnClickListener(view -> begin(item, false));
        return cell;
    }

    private void begin(Preset selected, boolean receive) {
        if (page != null) {
            catalogOffset = page.getScrollY();
            hideKeyboard();
        }
        service = selected;
        income = receive;
        Plan initial = selected != null && selected.plans.length != 0 ? selected.plans[0] : null;
        name = initial != null ? initial.name : selected == null ? "" : selected.name;
        alias = "";
        memo = "";
        category = receive ? "工资" : selected == null ? "其他" : selected.category;
        amount = initial == null ? 0 : initial.cents;
        currency = initial == null ? FIAT[0] : findCurrency(initial.currency);
        frequency = initial == null ? FREQUENCY[0] : initial.frequency;
        date = LocalDate.now();
        reminderDays = LedgerReminders.defaultDays(host);
        showDetails();
    }

    private void showDetails() {
        resetPage(true);
        planOptions = null;
        boolean hasPlans = service != null && service.plans.length != 0;
        LinearLayout body = column();
        page.addView(body, new ScrollView.LayoutParams(-1, -2));

        LinearLayout header = row();
        padding(header, 16, 10, 16, 0);
        header.addView(backButton(true), new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView title = text(original == null ? "新增周期账单" : "编辑周期账单", 18, Color.WHITE, BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.setMarginStart(dp(14));
        header.addView(title, titleParams);
        add(body, header, 0);

        FrameLayout logo = serviceIcon(service, income, 76);
        placeCenter(body, logo, 76, 76, 12);
        EditText billName = field("账单名称", name, hasPlans ? 25 : 24, Color.WHITE, 0xffa3a5ac, true);
        billName.setTypeface(ReferenceAssets.text(host, 700));
        billName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(35)});
        placeCenter(body, billName, -1, 38, 16);
        watch(billName, value -> {
            name = value;
            refreshPlans();
        });
        EditText nickname = field("账号 / 备注名（可不填）", alias, 15, Color.WHITE, 0xffe1e1e6, true);
        placeCenter(body, nickname, -1, 32, 7);
        watch(nickname, value -> alias = value);

        GlassSurface amountTile = new GlassSurface(host, 27);
        amountTile.setTint(hasPlans ? 0x77000000 | (accent() & 0x00ffffff) : 0x88414550);
        if (hasPlans) amountTile.setThickness(.77f);
        amountTile.setBackdrop(backdrop);
        amountTile.setOptics(6, 7);
        amountTile.setContentDescription("点按修改金额");
        LinearLayout amountCopy = column();
        amountCopy.setGravity(Gravity.CENTER);
        billValue = text("", 43, Color.WHITE, BOLD);
        billValue.setTypeface(ReferenceAssets.numbers(host, 900));
        billValue.setGravity(Gravity.CENTER);
        billValue.setSingleLine(true);
        billValue.setAutoSizeTextTypeUniformWithConfiguration(16, 43, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        amountCopy.addView(billValue, new LinearLayout.LayoutParams(-1, dp(53)));
        amountHint = text("", 13, 0xffe6e7ed, null);
        amountHint.setGravity(Gravity.CENTER);
        add(amountCopy, amountHint, 0);
        amountTile.addView(amountCopy, new FrameLayout.LayoutParams(-1, -1));
        amountTile.setOnClickListener(view -> showAmount());
        placeCenter(body, amountTile, hasPlans ? 184 : 132, 93, 7);
        updateAmount();

        LinearLayout panel = column();
        panel.setBackground(round(WHITE, 30));
        // Keep the scrolling date tiles inside the form's content margins.
        panel.setClipChildren(true);
        panel.setClipToPadding(true);
        padding(panel, 16, 33, 16, 20);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.setMargins(dp(12), dp(22), dp(12), 0);
        body.addView(panel, panelParams);

        if (hasPlans) {
            add(panel, heading("常见套餐"), 0);
            planOptions = new Wrap();
            for (Plan plan : service.plans) {
                String period = plan.frequency.equals("YEARLY") ? "/年" : "";
                Choice choice = new Choice(plan.name + " · " + ExchangeRates.format(plan.cents, plan.currency) + period, null);
                choice.setTag(plan);
                planOptions.addView(choice);
            }
            add(panel, planOptions, 10);
            refreshPlans();
        } else if (!Arrays.asList(SERVICES).contains(service)) {
            add(panel, heading("类型"), 0);
            choices(panel, new String[]{"周期支出", "周期收入"}, income ? 1 : 0, index -> {
                income = index == 1;
                backdrop.invalidate();
                if (income && !Arrays.asList(INCOME_CATEGORIES).contains(category)) category = "工资";
                if (!income && !Arrays.asList(CATEGORIES).contains(category)) category = "其他";
                paymentLabel.setText(income ? "入账账户" : "支付方式");
                dueLabel.setText(income ? "下次入账" : "下次扣款");
                refreshCategories();
            });
        }

        add(panel, heading("币种"), 13);
        Wrap fiat = currencyChoices(FIAT);
        Wrap crypto = currencyChoices(CRYPTO);
        Runnable refreshCurrency = () -> {
            updateCurrencyChips(fiat);
            updateCurrencyChips(crypto);
            updateAmount();
        };
        fiat.selection = refreshCurrency;
        crypto.selection = refreshCurrency;
        add(panel, fiat, 10);
        TextView tokens = text("虚拟币", 13, MUTED, MEDIUM);
        padding(tokens, 2, 0, 0, 0);
        add(panel, tokens, 15);
        add(panel, crypto, 9);

        add(panel, heading("周期"), 15);
        int freq = Arrays.asList(FREQUENCY).indexOf(frequency);
        Wrap cycleChoices = choices(panel, FREQUENCY_TITLES, Math.max(0, freq), index -> {
            frequency = FREQUENCY[index];
            refreshPlans();
        });
        if (planOptions != null) {
            for (int index = 0; index < planOptions.getChildCount(); index++) {
                Choice choice = (Choice) planOptions.getChildAt(index);
                choice.setOnClickListener(view -> {
                    Plan plan = (Plan) view.getTag();
                    amount = plan.cents;
                    currency = findCurrency(plan.currency);
                    frequency = plan.frequency;
                    billName.setText(plan.name);
                    for (int cycle = 0; cycle < cycleChoices.getChildCount(); cycle++) {
                        ((Choice) cycleChoices.getChildAt(cycle)).active(FREQUENCY[cycle].equals(frequency));
                    }
                    refreshCurrency.run();
                });
            }
        }

        dueLabel = heading(income ? "下次入账" : "下次扣款");
        LinearLayout dateHeader = row();
        dateHeader.setMinimumHeight(dp(44));
        dateHeader.addView(dueLabel, new LinearLayout.LayoutParams(0, -2, 1));
        dueDate = text("", 14, BLUE, MEDIUM);
        dateHeader.addView(dueDate);
        dateHeader.addView(new Symbol("next", BLUE), new LinearLayout.LayoutParams(dp(18), dp(18)));
        dateHeader.setBackground(ripple(Color.TRANSPARENT, 14));
        dateHeader.setOnClickListener(view -> openDatePicker());
        add(panel, dateHeader, 4);
        add(panel, dateStrip(), 0);

        paymentLabel = heading(income ? "入账账户" : "支付方式");
        add(panel, paymentLabel, 14);
        add(panel, paymentAccounts(), 10);

        add(panel, heading("分类"), 14);
        categoryHolder = column();
        add(panel, categoryHolder, 0);
        refreshCategories();

        add(panel, heading("提醒"), 14);
        int selected = 2;
        for (int index = 0; index < REMINDER_DAYS.length; index++) if (REMINDER_DAYS[index] == reminderDays) selected = index;
        choices(panel, REMINDERS, selected, index -> reminderDays = REMINDER_DAYS[index]);
        TextView reminder = text("提醒时间可在设置中调整", 13, MUTED, null);
        padding(reminder, 2, 0, 0, 0);
        add(panel, reminder, 10);

        add(panel, heading("备注"), 16);
        EditText notes = field("比如：学生优惠到 6 月", memo, 15, INK, 0xff919299, false);
        notes.setBackground(round(GRAY, 17));
        padding(notes, 16, 0, 16, 0);
        watch(notes, value -> memo = value);
        add(panel, notes, 10, 54);

        TextView save = text("保存账单", 18, Color.WHITE, BOLD);
        save.setGravity(Gravity.CENTER);
        save.setBackground(ripple(accent(), 29));
        softShadow(save, 12, 0x6a084fc4);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(-1, dp(58));
        saveParams.setMargins(dp(16), dp(20), dp(16), dp(onDelete == null ? 30 : 10));
        body.addView(save, saveParams);
        save.setOnClickListener(view -> save());
        if (onDelete != null) {
            TextView delete = text("删除账单", 15, 0xffc3352d, MEDIUM);
            delete.setGravity(Gravity.CENTER);
            add(body, delete, 0, 56);
            delete.setOnClickListener(view -> LedgerModal.confirm(host, LedgerModal.Mark.DELETE,
                    "删除这张周期账单？", original == null ? name : original.name, "保留", "删除", () -> {
                        dialog.dismiss();
                        onDelete.run();
                    }));
        }
    }

    private void save() {
        hideKeyboard();
        if (name.trim().isEmpty()) {
            toast("请输入账单名称");
            page.smoothScrollTo(0, 0);
            return;
        }
        if (amount <= 0) {
            toast("请输入大于零的金额");
            page.smoothScrollTo(0, 0);
            return;
        }
        if (accountId == 0) {
            toast("请先添加一个账户");
            return;
        }
        long signed = income ? amount : -amount;
        String serviceId = original == null ? "" : original.service;
        if (serviceId.isEmpty() && Arrays.asList(SERVICES).contains(service)) {
            serviceId = service.asset.isEmpty() ? service.name : service.asset;
        }
        Ledger.Rule bill = new Ledger.Rule(original == null ? 0 : original.id, signed, accountId, date, name.trim(),
                category, frequency, memo.trim(), currency.code, reminderDays, alias.trim(), signed,
                original == null ? Collections.emptySet() : original.skipped, serviceId,
                original == null ? Ledger.Rule.Status.ACTIVE : original.status,
                original == null ? null : original.endDate);
        try {
            onSave.accept(bill);
            dialog.dismiss();
        } catch (IllegalArgumentException error) {
            toast(error.getMessage());
        }
    }

    private void updateAmount() {
        if (billValue == null) return;
        String formatted = String.format(Locale.US, "%,.2f", BigDecimal.valueOf(amount, 2));
        billValue.setText(amountText(currency.symbol, formatted, true));
        if (amountHint != null) {
            boolean showConversion = service != null && service.plans.length != 0 && !currency.code.equals("CNY")
                    && rates.hasRate(currency.code);
            String converted = showConversion
                    ? "≈ " + ExchangeRates.format(rates.convert(amount, currency.code, "CNY"), "CNY") + " · " : "";
            amountHint.setText(converted + (showConversion ? "点按修改" : "点按修改金额"));
        }
        refreshPlans();
    }

    private void refreshPlans() {
        if (planOptions == null) return;
        for (int index = 0; index < planOptions.getChildCount(); index++) {
            Choice choice = (Choice) planOptions.getChildAt(index);
            Plan plan = (Plan) choice.getTag();
            choice.active(plan.cents == amount && plan.name.equals(name)
                    && plan.frequency.equals(frequency) && plan.currency.equals(currency.code));
        }
    }

    private int accent() {
        return service != null && service.plans.length != 0 ? service.color : BLUE;
    }

    private void refreshCategories() {
        categoryHolder.removeAllViews();
        String[] names = income ? INCOME_CATEGORIES : CATEGORIES;
        if (!Arrays.asList(names).contains(category)) {
            names = Arrays.copyOf(names, names.length + 1);
            names[names.length - 1] = category;
        }
        String[] options = names;
        choices(categoryHolder, options, Arrays.asList(options).indexOf(category), index -> category = options[index]);
    }

    private Wrap currencyChoices(Currency[] values) {
        Wrap group = new Wrap();
        for (Currency option : values) {
            Choice chip = new Choice(option.description, null);
            chip.setTag(option);
            chip.active(currency.code.equals(option.code));
            group.addView(chip);
            chip.setOnClickListener(view -> {
                currency = option;
                group.selection.run();
            });
        }
        return group;
    }

    private void updateCurrencyChips(Wrap group) {
        for (int index = 0; index < group.getChildCount(); index++) {
            Choice chip = (Choice) group.getChildAt(index);
            chip.active(currency.code.equals(((Currency) chip.getTag()).code));
        }
    }

    private Wrap paymentAccounts() {
        Wrap group = new Wrap();
        if (original != null && original.account == Ledger.UNASSIGNED_ACCOUNT) {
            addPaymentAccount(group, Ledger.UNASSIGNED_ACCOUNT_NAME, null, Ledger.UNASSIGNED_ACCOUNT);
        }
        for (Ledger.Account account : accounts) {
            addPaymentAccount(group, account.name, accountBadge(account), account.id);
        }
        return group;
    }

    private void addPaymentAccount(Wrap group, String name, View badge, long id) {
        Choice chip = new Choice(name, badge);
        chip.setTag(id);
        chip.active(id == accountId);
        group.addView(chip);
        chip.setOnClickListener(view -> {
            accountId = id;
            for (int index = 0; index < group.getChildCount(); index++) {
                Choice current = (Choice) group.getChildAt(index);
                current.active((long) current.getTag() == accountId);
            }
        });
    }

    private View accountBadge(Ledger.Account account) {
        ImageView badge = new ImageView(host);
        badge.setImageDrawable(WalletArtwork.accountIcon(host, account, account.name));
        return badge;
    }

    private HorizontalScrollView dateList;
    private LinearLayout dates;

    private View dateStrip() {
        dateList = new HorizontalScrollView(host);
        dateList.setHorizontalScrollBarEnabled(false);
        dateList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        dates = row();
        dateList.addView(dates, new HorizontalScrollView.LayoutParams(-2, dp(70)));
        refreshDates();
        return dateList;
    }

    private void refreshDates() {
        dueDate.setText(date.format(DateTimeFormatter.ofPattern("uuuu年M月d日", Locale.CHINA)));
        dates.removeAllViews();
        LocalDate today = LocalDate.now();
        LocalDate start = date.isBefore(today) ? date : today;
        long distance = date.toEpochDay() - start.toEpochDay();
        if (distance >= 63) start = date.minusDays(4);
        int tileWidth = dp(50);
        int gap = dp(8);
        for (int index = 0; index < 63; index++) {
            LocalDate candidate = start.plusDays(index);
            LinearLayout tile = column();
            tile.setGravity(Gravity.CENTER);
            boolean active = candidate.equals(date);
            TextView day = text(candidate.equals(today) ? "今天" : candidate.format(DAY), 12,
                    active ? Color.WHITE : MUTED, MEDIUM);
            day.setGravity(Gravity.CENTER);
            TextView numeral = text(Integer.toString(candidate.getDayOfMonth()), 19, active ? Color.WHITE : INK, BOLD);
            numeral.setGravity(Gravity.CENTER);
            tile.addView(day);
            add(tile, numeral, 5);
            tile.setBackground(ripple(active ? BLUE : GRAY, 18));
            tile.setContentDescription(candidate.toString());
            tile.setSelected(active);
            tile.setOnClickListener(view -> {
                date = candidate;
                refreshDates();
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(tileWidth, dp(70));
            size.setMarginEnd(gap);
            dates.addView(tile, size);
        }
        TextView choose = text("选日期", 12, MUTED, MEDIUM);
        choose.setGravity(Gravity.CENTER);
        choose.setBackground(ripple(GRAY, 18));
        choose.setOnClickListener(view -> openDatePicker());
        dates.addView(choose, new LinearLayout.LayoutParams(tileWidth, dp(70)));
        int chosenIndex = (int) (date.toEpochDay() - start.toEpochDay());
        dateList.post(() -> {
            int currentX = dateList.getScrollX();
            int step = tileWidth + gap;
            int location = step * chosenIndex;
            int right = location + tileWidth;
            if (location < currentX) dateList.scrollTo(location, 0);
            else if (right > currentX + dateList.getWidth()) dateList.scrollTo(location - step, 0);
        });
    }

    private void openDatePicker() {
        hideKeyboard();
        LedgerDatePicker.show(host, income ? "下次入账日期" : "下次扣款日期", date, selected -> {
            date = selected;
            refreshDates();
        });
    }

    private Wrap choices(LinearLayout parent, String[] labels, int selected, Consumer<Integer> action) {
        Wrap group = new Wrap();
        for (int index = 0; index < labels.length; index++) {
            int key = index;
            Choice chip = new Choice(labels[index], null);
            chip.active(index == selected);
            group.addView(chip);
            chip.setOnClickListener(view -> {
                for (int i = 0; i < group.getChildCount(); i++) ((Choice) group.getChildAt(i)).active(i == key);
                action.accept(key);
            });
        }
        add(parent, group, 10);
        return group;
    }

    private void showAmount() {
        hideKeyboard();
        if (amountMask != null) return;
        amountMask = new FrameLayout(host);
        amountMask.setBackgroundColor(0x4e000000);
        amountMask.setOnClickListener(view -> goBack());
        root.addView(amountMask, new FrameLayout.LayoutParams(-1, -1));
        root.requestApplyInsets();

        ScrollView sheet = new ScrollView(host);
        sheet.setVerticalScrollBarEnabled(false);
        sheet.setBackground(round(WHITE, 31));
        sheet.setClickable(true);
        int limit = Math.round(root.getHeight() * .88f);
        int sheetHeight = limit == 0 ? dp(514) : Math.min(dp(514), limit);
        amountMask.addView(sheet, new FrameLayout.LayoutParams(-1, sheetHeight, Gravity.BOTTOM));
        LinearLayout body = column();
        padding(body, 16, 0, 16, 16);
        sheet.addView(body, new ScrollView.LayoutParams(-1, -2));

        View handle = new View(host);
        handle.setBackground(round(MUTED, 2));
        placeCenter(body, handle, 32, 4, 22);
        TextView caption = text("金额", 14, MUTED, null);
        caption.setGravity(Gravity.CENTER);
        add(body, caption, 22, 23);
        TextView number = text("", 52, INK, BOLD);
        number.setGravity(Gravity.CENTER);
        number.setSingleLine(true);
        number.setAutoSizeTextTypeUniformWithConfiguration(18, 52, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        add(body, number, 15, 64);

        AmountDraft draft = new AmountDraft(amount);
        Runnable display = () -> number.setText(amountText(currency.symbol, draft.value, false));
        display.run();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "backspace"};
        for (int line = 0; line < 4; line++) {
            LinearLayout row = row();
            for (int column = 0; column < 3; column++) {
                String key = keys[line * 3 + column];
                View button;
                if (key.equals("backspace")) {
                    Symbol backspace = new Symbol(key, INK);
                    backspace.setContentDescription("删除数字");
                    backspace.setOnLongClickListener(view -> {
                        draft.value = "0";
                        draft.fresh = false;
                        display.run();
                        return true;
                    });
                    button = backspace;
                } else {
                    TextView digit = text(key, 26, INK, BOLD);
                    digit.setGravity(Gravity.CENTER);
                    button = digit;
                }
                button.setBackground(ripple(GRAY, 18));
                LinearLayout.LayoutParams measure = new LinearLayout.LayoutParams(0, dp(58), 1);
                if (column < 2) measure.setMarginEnd(dp(10));
                row.addView(button, measure);
                button.setOnClickListener(view -> {
                    draft.type(key);
                    display.run();
                });
            }
            add(body, row, line == 0 ? 16 : 10);
        }
        TextView done = text("完成", 18, Color.WHITE, BOLD);
        done.setGravity(Gravity.CENTER);
        done.setBackground(ripple(INK, 28));
        add(body, done, 14, 56);
        done.setOnClickListener(view -> {
            String numberText = draft.value.endsWith(".") ? draft.value + "0" : draft.value;
            amount = Ledger.parseCents(numberText);
            updateAmount();
            goBack();
        });
        sheet.setTranslationY(dp(35));
        sheet.animate().translationY(0).setDuration(200).start();
    }

    private static final class AmountDraft {
        String value;
        boolean fresh = true;

        AmountDraft(long cents) {
            value = BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
        }

        void type(String key) {
            if (key.equals("backspace")) {
                value = value.length() <= 1 ? "0" : value.substring(0, value.length() - 1);
                fresh = false;
                return;
            }
            if (fresh) {
                value = "0";
                fresh = false;
            }
            int dot = value.indexOf('.');
            if (key.equals(".")) {
                if (dot < 0) value += ".";
            } else if (dot >= 0) {
                if (value.length() - dot <= 2) value += key;
            } else if (value.equals("0")) {
                value = key;
            } else if (value.length() < 9) {
                value += key;
            }
        }
    }

    private CharSequence amountText(String symbol, String value, boolean compactDecimals) {
        SpannableString text = new SpannableString(symbol + value);
        text.setSpan(new RelativeSizeSpan(.56f), 0, symbol.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int point = value.indexOf('.');
        if (compactDecimals && point >= 0) {
            int offset = symbol.length() + point;
            text.setSpan(new RelativeSizeSpan(.56f), offset, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    private FrameLayout serviceIcon(Preset preset, boolean receive, int side) {
        FrameLayout frame = new FrameLayout(host);
        frame.setBackground(round(WHITE, side * .26f));
        softShadow(frame, 7, 0x56000000);
        int inset = dp(side * .07f);
        int fill = preset != null ? preset.color : receive ? GREEN : 0xff77787e;
        String mark = preset != null ? preset.glyph : receive ? "trend" : "自";
        Bitmap logo = preset == null ? ReferenceAssets.brand(host, name)
                : ReferenceAssets.brand(host, preset.asset, preset.name);
        View icon;
        if (logo == null) {
            icon = new Symbol(mark, mark.equals("chatgpt") ? INK : Color.WHITE, side * .75f);
            icon.setBackground(round(fill, side * .19f));
        } else {
            ImageView art = new ImageView(host);
            art.setImageBitmap(logo);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setBackground(round(WHITE, side * .19f));
            art.setClipToOutline(true);
            icon = art;
        }
        FrameLayout.LayoutParams area = new FrameLayout.LayoutParams(-1, -1);
        area.setMargins(inset, inset, inset, inset);
        frame.addView(icon, area);
        return frame;
    }

    private GlassSurface backButton(boolean dark) {
        GlassSurface button = new GlassSurface(host, 24);
        button.styleControl(false);
        button.setBackdrop(backdrop);
        button.setTint(dark ? 0x66878d99 : 0x9cffffff);
        Symbol icon = new Symbol("back", dark ? Color.WHITE : INK);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(icon, new FrameLayout.LayoutParams(-1, -1));
        button.setContentDescription("返回");
        button.setOnClickListener(view -> goBack());
        return button;
    }

    private final class Backdrop extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Shader shade;
        private int previousHeight;
        private int previousColor;

        Backdrop() {
            super(host);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!details) {
                canvas.drawColor(PAPER);
                return;
            }
            int color = 0xff434752;
            if (income) color = 0xff254b3b;
            else if (service != null) color = blend(service.color, 0xff24222a, .55f);
            int center = blend(color, 0xff7a808c, .38f);
            int bottom = 0xffa0a3ac;
            if (!income && service != null && service.palette != null) {
                color = service.palette[0];
                center = service.palette[1];
                bottom = service.palette[2];
            }
            if (shade == null || previousHeight != getHeight() || previousColor != color) {
                previousHeight = getHeight();
                previousColor = color;
                shade = new LinearGradient(0, 0, 0, Math.max(1, previousHeight),
                        new int[]{color, center, bottom, PAPER, PAPER},
                        new float[]{0f, .58f, .77f, .771f, 1f}, Shader.TileMode.CLAMP);
            }
            ink.setShader(shade);
            canvas.drawRect(0, 0, getWidth(), getHeight(), ink);
        }
    }

    private static int blend(int base, int overlay, float opacity) {
        return Color.rgb(Math.round(Color.red(base) + (Color.red(overlay) - Color.red(base)) * opacity),
                Math.round(Color.green(base) + (Color.green(overlay) - Color.green(base)) * opacity),
                Math.round(Color.blue(base) + (Color.blue(overlay) - Color.blue(base)) * opacity));
    }

    private final class Wrap extends ViewGroup {
        Runnable selection;

        Wrap() {
            super(host);
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int x = 0;
            int y = 0;
            int space = dp(8);
            int height = dp(40);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                if (x > 0 && x + child.getMeasuredWidth() > width) {
                    x = 0;
                    y += height + space;
                }
                x += child.getMeasuredWidth() + space;
            }
            setMeasuredDimension(width, getChildCount() == 0 ? 0 : y + height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int x = 0;
            int y = 0;
            int space = dp(8);
            int height = dp(40);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int measure = child.getMeasuredWidth();
                if (x > 0 && x + measure > width) {
                    x = 0;
                    y += height + space;
                }
                child.layout(x, y, x + measure, y + height);
                x += measure + space;
            }
        }
    }

    private final class Choice extends LinearLayout {
        private final TextView title;

        Choice(String value, View icon) {
            super(host);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);
            padding(this, icon == null ? 14 : 8, 0, 14, 0);
            if (icon != null) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(20), dp(20));
                size.setMarginEnd(dp(7));
                addView(icon, size);
            }
            title = text(value, 14.5f, INK, MEDIUM);
            title.setSingleLine(true);
            addView(title, new LinearLayout.LayoutParams(-2, -2));
            setContentDescription(value);
        }

        void active(boolean selected) {
            setSelected(selected);
            setBackground(ripple(selected ? accent() : GRAY, 20));
            title.setTextColor(selected ? Color.WHITE : INK);
        }
    }

    private final class Symbol extends View {
        private final String mark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float limit;

        Symbol(String mark, int color) {
            this(mark, color, 24);
        }

        Symbol(String mark, int color, float limit) {
            super(host);
            this.mark = mark;
            this.limit = limit;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = Math.min(dp(limit), Math.min(getWidth(), getHeight()));
            int save = canvas.save();
            canvas.translate((getWidth() - width) / 2f, (getHeight() - width) / 2f);
            canvas.scale(width / 24, width / 24);
            switch (mark) {
                case "back":
                    poly(canvas, 11, 6.4f, 5.4f, 12, 11, 17.6f);
                    canvas.drawLine(5.8f, 12, 19, 12, paint);
                    break;
                case "next":
                    poly(canvas, 9, 6, 15.5f, 12, 9, 18);
                    break;
                case "search":
                    canvas.drawCircle(10, 10, 6.9f, paint);
                    canvas.drawLine(15, 15, 20.7f, 20.7f, paint);
                    break;
                case "plus":
                    canvas.drawLine(5, 12, 19, 12, paint);
                    canvas.drawLine(12, 5, 12, 19, paint);
                    break;
                case "trend":
                    poly(canvas, 3.5f, 17, 9, 11, 13, 15, 21, 7);
                    poly(canvas, 14, 7, 21, 7, 21, 14);
                    break;
                case "backspace":
                    poly(canvas, 3, 12, 9, 6, 20, 6, 20, 18, 9, 18, 3, 12);
                    canvas.drawLine(11.5f, 10, 15.5f, 14, paint);
                    canvas.drawLine(15.5f, 10, 11.5f, 14, paint);
                    break;
                case "claude":
                    drawClaude(canvas);
                    break;
                case "chatgpt":
                    drawChatGpt(canvas);
                    break;
                case "gemini":
                    drawGemini(canvas);
                    break;
                case "perplexity":
                    poly(canvas, 5, 2, 5, 22, 12, 15.5f, 19, 22, 19, 2, 12, 8.5f, 5, 2);
                    poly(canvas, 2.5f, 8.5f, 21.5f, 8.5f, 21.5f, 18, 19, 18);
                    poly(canvas, 5, 18, 2.5f, 18, 2.5f, 8.5f);
                    canvas.drawLine(12, 2, 12, 22, paint);
                    break;
                default:
                    paint.setStyle(Paint.Style.FILL);
                    paint.setTypeface(BOLD);
                    paint.setTextSize(mark.length() > 1 ? 14 : 15);
                    paint.setTextAlign(Paint.Align.CENTER);
                    Paint.FontMetrics metrics = paint.getFontMetrics();
                    canvas.drawText(mark, 12, 12 - (metrics.ascent + metrics.descent) / 2, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void drawClaude(Canvas canvas) {
            paint.setStrokeWidth(1.7f);
            for (int ray = 0; ray < 12; ray++) {
                double angle = Math.PI * (ray * 30 + (ray % 3) * 4) / 180;
                float size = ray % 3 == 1 ? 10.6f : 9.8f;
                canvas.drawLine(12, 12, 12 + (float) Math.cos(angle) * size,
                        12 + (float) Math.sin(angle) * size, paint);
            }
            paint.setStrokeWidth(1.8f);
        }

        private void drawChatGpt(Canvas canvas) {
            paint.setStrokeWidth(1.3f);
            for (int section = 0; section < 6; section++) {
                int save = canvas.save();
                canvas.rotate(section * 60, 12, 12);
                path.reset();
                path.moveTo(12, 2.9f);
                path.cubicTo(9.6f, .4f, 5.4f, 1.6f, 4.7f, 4.9f);
                path.quadTo(4.4f, 6, 4.6f, 7.5f);
                path.lineTo(4.6f, 12.9f);
                path.lineTo(10.8f, 16.6f);
                path.lineTo(14.1f, 14.8f);
                canvas.drawPath(path, paint);
                canvas.restoreToCount(save);
            }
            paint.setStrokeWidth(1.8f);
        }

        private void drawGemini(Canvas canvas) {
            path.reset();
            path.moveTo(12, .7f);
            path.cubicTo(13.8f, 7.2f, 17, 10.3f, 23.3f, 12);
            path.cubicTo(16.7f, 13.8f, 13.8f, 17, 12, 23.3f);
            path.cubicTo(10.2f, 17, 7, 13.8f, .7f, 12);
            path.cubicTo(7, 10.3f, 10.3f, 7.2f, 12, .7f);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new SweepGradient(12, 12, new int[]{0xff488cf9, 0xff20c06e, 0xfffcd94e,
                    0xffff665e, 0xff488cf9}, new float[]{0f, .24f, .48f, .73f, 1f}));
            canvas.drawPath(path, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
        }

        private void poly(Canvas canvas, float... points) {
            path.reset();
            path.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
            canvas.drawPath(path, paint);
        }
    }

    private TextView heading(String label) {
        TextView title = text(label, 14, MUTED, BOLD);
        padding(title, 2, 0, 0, 0);
        return title;
    }

    private TextView text(String value, float size, int color, Typeface face) {
        TextView view = new TextView(host);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setTypeface(ReferenceAssets.text(host, face == BOLD ? 700 : face == MEDIUM ? 500 : 400));
        return view;
    }

    private EditText field(String hint, String value, float size, int color, int hintColor, boolean center) {
        EditText input = new EditText(host);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setTextSize(size);
        input.setTypeface(ReferenceAssets.text(host, 400));
        input.setTextColor(color);
        input.setHintTextColor(hintColor);
        input.setHint(hint);
        input.setIncludeFontPadding(false);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setGravity(Gravity.CENTER_VERTICAL | (center ? Gravity.CENTER_HORIZONTAL : Gravity.START));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        input.setText(value);
        padding(input, 0, 0, 0, 0);
        return input;
    }

    private static void watch(EditText field, Consumer<String> update) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                update.accept(value.toString());
            }
            @Override public void afterTextChanged(Editable value) {}
        });
    }

    private void hideKeyboard() {
        View input = dialog.getCurrentFocus();
        if (input == null) return;
        InputMethodManager keyboard = host.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
        root.requestFocus();
    }

    private void toast(String message) {
        Toast.makeText(host, message, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(host);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        return group;
    }

    private LinearLayout row() {
        LinearLayout group = new LinearLayout(host);
        group.setGravity(Gravity.CENTER_VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        return group;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private RippleDrawable ripple(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x20000000), round(color, radius), round(Color.WHITE, radius));
    }

    private void softShadow(View view, float depth, int tint) {
        view.setElevation(dp(depth));
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(tint);
            view.setOutlineSpotShadowColor(tint);
        }
    }

    private void add(LinearLayout group, View child, int margin) {
        add(group, child, margin, -2);
    }

    private void add(LinearLayout group, View child, int margin, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        params.topMargin = dp(margin);
        group.addView(child, params);
    }

    private void placeCenter(LinearLayout group, View child, int width, int height, int margin) {
        LinearLayout.LayoutParams measure = new LinearLayout.LayoutParams(width < 0 ? width : dp(width), dp(height));
        measure.gravity = Gravity.CENTER_HORIZONTAL;
        measure.topMargin = dp(margin);
        group.addView(child, measure);
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(float size) {
        return Math.round(size * host.getResources().getDisplayMetrics().density);
    }

    private static final class Currency {
        final String code, description, symbol;
        Currency(String code, String description, String symbol) {
            this.code = code;
            this.description = description;
            this.symbol = symbol;
        }
    }

    private static Currency findCurrency(String code) {
        for (Currency candidate : FIAT) if (candidate.code.equals(code)) return candidate;
        for (Currency candidate : CRYPTO) if (candidate.code.equals(code)) return candidate;
        return FIAT[0];
    }

    private static Plan monthly(String name, long cents) {
        return monthly(name, cents, "USD");
    }

    private static Plan monthly(String name, long cents, String currency) {
        return new Plan(name, cents, currency, "MONTHLY");
    }

    private static Plan yearly(String name, long cents) {
        return yearly(name, cents, "USD");
    }

    private static Plan yearly(String name, long cents, String currency) {
        return new Plan(name, cents, currency, "YEARLY");
    }

    private static final class Plan {
        final String name, currency, frequency;
        final long cents;

        Plan(String name, long cents, String currency, String frequency) {
            this.name = name;
            this.cents = cents;
            this.currency = currency;
            this.frequency = frequency;
        }
    }

    static final class Preset {
        final String name, category, asset, glyph;
        final int color;
        final int[] palette;
        final Plan[] plans;

        Preset(String name, String category, String asset) {
            this(name, category, asset, 0xff77787e, null);
        }

        Preset(String name, String category, String asset, int color, int[] palette, Plan... plans) {
            this.name = name;
            this.category = category;
            this.asset = asset;
            this.color = color;
            this.palette = palette;
            this.plans = plans;
            glyph = name.isEmpty() ? "自" : new String(Character.toChars(name.codePointAt(0)));
        }

        private boolean matches(String query) {
            if (name.toLowerCase(Locale.ROOT).contains(query) || asset.toLowerCase(Locale.ROOT).contains(query)
                    || category.toLowerCase(Locale.ROOT).contains(query)) return true;
            for (Plan plan : plans) {
                if (plan.name.toLowerCase(Locale.ROOT).contains(query)) return true;
            }
            return false;
        }

        String summary() {
            if (plans.length == 0) return category;
            Plan plan = plans[0];
            return plan.name + " · " + ExchangeRates.format(plan.cents, plan.currency);
        }
    }
}
